package com.chs.memoboard

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.text.Normalizer
import java.util.Random
import kotlin.math.ceil
import kotlin.math.sqrt

/**
 * Pocket TTS, a Korean model with 33 million parameters by ummjevel after Kyutai (CC-BY-4.0). It writes sound in frames
 * of 80 ms, each made from all before it. [voiceData] gives a voice: 224 numbers for each frame of a recording.
 */
class PocketTts(dir: File, private val voiceData: (String) -> ByteArray) : SpeechEngine {
    /** What the model remembers after a run; the tensors live until [result] is closed. */
    private class Step(val result: OrtSession.Result, val state: Map<String, OnnxTensor>) {
        fun tensor(name: String) = result.get(name).get() as OnnxTensor
    }

    private class StatePart(j: JSONObject) {
        val input: String = j.getString("input_name")
        val output: String = j.getString("output_name")
        val type: String = j.getString("dtype")
        val fill: String = j.getString("fill")
        val shape: LongArray = j.getJSONArray("shape").let { a -> LongArray(a.length()) { a.getLong(it) } }
    }

    override val sampleRate = 24_000
    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) }
    private val textEncoder = env.createSession(File(dir, "text_conditioner_int8.onnx").path, options)
    private val speaker = env.createSession(File(dir, "flow_lm_main_int8.onnx").path, options)
    private val flow = env.createSession(File(dir, "flow_lm_flow_int8.onnx").path, options)
    private val decoder = env.createSession(File(dir, "mimi_decoder_int8.onnx").path, options)
    private val tokenizer = Tokenizer(File(dir, "tokenizer.model").readBytes())
    private val respelling = KoreanRespelling(tokenizer.letters)
    private val speakerState: List<StatePart>
    private val decoderState: List<StatePart>
    private val voices = HashMap<String, Step>()
    private val noSequence = floats(FloatArray(0), 1, 0, LATENT)
    private val noText = floats(FloatArray(0), 1, 0, WIDTH)
    private val random = Random()

    init {
        val bundle = JSONObject(File(dir, "bundle.json").readText())
        fun parts(a: JSONArray) = List(a.length()) { StatePart(a.getJSONObject(it)) }
        speakerState = parts(bundle.getJSONArray("flow_lm_state_manifest"))
        decoderState = parts(bundle.getJSONArray("mimi_state_manifest"))
    }

    override fun close() {
        voices.values.forEach { it.result.close() }
        noSequence.close()
        noText.close()
        listOf(textEncoder, speaker, flow, decoder).forEach { it.close() }
        options.close()
    }

    override fun speak(text: String, voice: String): FloatArray {
        val spoken = clean(text)
        if (spoken.none { it.isLetterOrDigit() }) return FloatArray(0)
        val ids = tokenizer.encode(spoken)
        val start = voices.getOrPut(voice) { listen(voice) }

        val latents = ArrayList<FloatArray>()
        // The voice stays as it is for the next passage; every later step is closed once the next has used it.
        var step = OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1, ids.size.toLong())).use { tokens ->
            textEncoder.run(mapOf("token_ids" to tokens)).use { run(speaker, speakerState, start.state, noSequence, it.get(0) as OnnxTensor) }
        }
        try {
            var last = FloatArray(LATENT.toInt()) { Float.NaN } // marks the beginning
            val tail = (if (spoken.split(' ').size <= 4) 3 else 1) + 2
            val limit = ceil((ids.size / 3.0 + 2) * FRAMES_PER_SECOND).toInt()
            var end = -1
            for (i in 0 until limit) {
                val next = floats(last, 1, 1, LATENT).use { run(speaker, speakerState, step.state, it, noText) }
                step.result.close()
                step = next
                if (end < 0 && i >= FRAMES_BEFORE_END && step.tensor("eos_logit").floatBuffer.get(0) > END_THRESHOLD) end = i
                if (end >= 0 && i >= end + tail) break
                last = nextLatent(step.tensor("conditioning"))
                latents += last
            }
        } finally {
            step.result.close()
        }
        return decode(latents)
    }

    /** Takes in the voice to speak with. */
    private fun listen(voice: String): Step {
        val bytes = ByteBuffer.wrap(voiceData(voice)).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        val data = FloatArray(bytes.remaining()).also { bytes.get(it) }
        return withFreshState(speakerState) { fresh ->
            floats(data, 1, data.size / WIDTH, WIDTH).use { run(speaker, speakerState, fresh, noSequence, it) }
        }
    }

    private fun nextLatent(conditioning: OnnxTensor): FloatArray {
        val noise = FloatArray(LATENT.toInt()) { (random.nextGaussian() * NOISE).toFloat() }
        return floats(noise, 1, LATENT).use { x ->
            floats(floatArrayOf(0f), 1, 1).use { s ->
                floats(floatArrayOf(1f), 1, 1).use { t ->
                    flow.run(mapOf("c" to conditioning, "s" to s, "t" to t, "x" to x)).use { r ->
                        val direction = (r.get(0) as OnnxTensor).floatBuffer
                        FloatArray(noise.size) { noise[it] + direction.get(it) }
                    }
                }
            }
        }
    }

    private fun decode(latents: List<FloatArray>): FloatArray {
        val all = FloatArray(latents.size * LATENT.toInt())
        latents.forEachIndexed { i, l -> l.copyInto(all, i * l.size) }
        return withFreshState(decoderState) { fresh ->
            floats(all, 1, latents.size.toLong(), LATENT).use { decoder.run(fresh + ("latent" to it)) }.use { r ->
                val sound = (r.get("audio").get() as OnnxTensor).floatBuffer
                FloatArray(sound.remaining()).also { sound.get(it) }
            }
        }
    }

    private fun run(session: OrtSession, parts: List<StatePart>, state: Map<String, OnnxTensor>, sequence: OnnxTensor, text: OnnxTensor): Step {
        val r = session.run(state + mapOf("sequence" to sequence, "text_embeddings" to text))
        return Step(r, parts.associate { it.input to r.get(it.output).get() as OnnxTensor })
    }

    private fun <T> withFreshState(parts: List<StatePart>, use: (Map<String, OnnxTensor>) -> T): T {
        val state = parts.associate { part ->
            val size = part.shape.fold(1L) { a, b -> a * b }.toInt()
            val one = part.fill == "ones"
            part.input to when (part.type) {
                "float32" -> floats(FloatArray(size) { if (one) 1f else 0f }, *part.shape)
                "int64" -> OnnxTensor.createTensor(env, LongBuffer.wrap(LongArray(size) { if (one) 1 else 0 }), part.shape)
                "bool" -> OnnxTensor.createTensor(env, BooleanArray(size) { one })
                else -> throw IllegalStateException("Unknown state type ${part.type}")
            }
        }
        try {
            return use(state)
        } finally {
            state.values.forEach { it.close() }
        }
    }

    private fun floats(data: FloatArray, vararg shape: Long): OnnxTensor = OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape)

    /** The model knows Korean, Latin letters, digits and few signs. Others only confuse it. */
    internal fun clean(text: String): String {
        val sb = StringBuilder()
        for (c in Normalizer.normalize(text, Normalizer.Form.NFKC)) {
            sb.append(when {
                c == ':' || c == ';' -> ','
                c == '。' || c == '…' -> '.'
                c in tokenizer.letters || c in '가'..'힣' -> c
                c.uppercaseChar() in tokenizer.letters -> c.uppercaseChar()
                c == 'z' || c == 'Z' -> '지'
                c in "'\"’‘“”*`" -> continue
                else -> ' '
            })
        }
        val s = respelling.apply(sb.toString()).replace(Regex(" +([,.!?])"), "$1").replace(Regex("([,.])[,.]+"), "$1").replace(Regex(" +"), " ").trim()
        return if (s.isEmpty() || s.last() in ".!?") s else s.trimEnd(',', '-', ' ') + "."
    }

    internal fun tokens(cleaned: String): LongArray = tokenizer.encode(cleaned)

    /** Reads a SentencePiece byte-pair model: a protobuf whose field 1 holds the pieces (1: text, 2: score, 3: type). */
    private class Tokenizer(file: ByteArray) {
        private class Piece(val id: Int, val score: Float)

        private val pieces = HashMap<String, Piece>()
        /** Signs and letters the model has on their own. */
        val letters: Set<Char>

        init {
            var id = 0
            forEachField(ByteBuffer.wrap(file).order(ByteOrder.LITTLE_ENDIAN)) { field, value ->
                if (field == 1 && value is ByteBuffer) {
                    var text = ""
                    var score = 0f
                    var type = 1L
                    forEachField(value) { f, v ->
                        when (f) {
                            1 -> text = (v as ByteBuffer).let { b -> ByteArray(b.remaining()).also { b.get(it) } }.toString(Charsets.UTF_8)
                            2 -> score = v as Float
                            3 -> type = v as Long
                        }
                    }
                    if (type == 1L) pieces[text] = Piece(id, score)
                    id++
                }
            }
            letters = pieces.keys.filter { it.length == 1 && it != SPACE }.map { it[0] }.toSet()
        }

        /** Joins the pair with the best score, the first of equals, until none is left. */
        fun encode(text: String): LongArray {
            val parts = (SPACE + text.replace(" ", SPACE)).map { it.toString() }.toMutableList()
            while (true) {
                var best = -1
                var bestScore = Float.NEGATIVE_INFINITY
                for (i in 0 until parts.size - 1) {
                    val p = pieces[parts[i] + parts[i + 1]] ?: continue
                    if (p.score > bestScore) { best = i; bestScore = p.score }
                }
                if (best < 0) break
                parts[best] += parts.removeAt(best + 1)
            }
            return parts.mapNotNull { pieces[it]?.id?.toLong() }.toLongArray()
        }

        private fun forEachField(b: ByteBuffer, use: (Int, Any) -> Unit) {
            fun varint(): Long {
                var v = 0L
                var shift = 0
                while (true) {
                    val x = b.get().toLong()
                    v = v or ((x and 0x7f) shl shift)
                    if (x >= 0) return v
                    shift += 7
                }
            }
            while (b.hasRemaining()) {
                val key = varint().toInt()
                val value: Any = when (key and 7) {
                    0 -> varint()
                    1 -> b.getLong()
                    2 -> {
                        val n = varint().toInt()
                        val part = b.slice().order(ByteOrder.LITTLE_ENDIAN)
                        part.limit(n)
                        b.position(b.position() + n)
                        part
                    }
                    5 -> b.getFloat()
                    else -> throw IllegalStateException("Damaged tokenizer file")
                }
                use(key ushr 3, value)
            }
        }
    }

    private companion object {
        const val LATENT = 32L
        const val WIDTH = 224L
        const val FRAMES_PER_SECOND = 12.5
        const val FRAMES_BEFORE_END = 6
        const val END_THRESHOLD = -4f
        const val SPACE = "\u2581"
        val NOISE = sqrt(0.3)
    }
}
