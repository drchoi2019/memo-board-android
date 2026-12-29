package com.chs.memoboard

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer
import java.text.Normalizer
import java.util.Random

/** Supertonic 3 by Supertone (OpenRAIL-M), after Supertone's own Python code (supertonic 1.3.1, MIT). */
class Supertonic(private val dir: File) : SpeechEngine {
    override val sampleRate = SAMPLE_RATE

    private class Style(val ttl: FloatArray, val dp: FloatArray)

    private val env = OrtEnvironment.getEnvironment()
    private val options = OrtSession.SessionOptions().apply { setIntraOpNumThreads(4) } // the Pixel 9a has four fast cores
    private val durationPredictor = open("duration_predictor")
    private val textEncoder = open("text_encoder")
    private val vectorEstimator = open("vector_estimator")
    private val vocoder = open("vocoder")
    private val index: IntArray = JSONArray(File(dir, "unicode_indexer.json").readText()).let { a -> IntArray(a.length()) { a.getInt(it) } }
    private val styles = HashMap<String, Style>()
    private val random = Random()

    private fun open(name: String): OrtSession = env.createSession(File(dir, "$name.onnx").path, options)

    override fun close() {
        listOf(durationPredictor, textEncoder, vectorEstimator, vocoder).forEach { it.close() }
        options.close()
    }

    override fun speak(text: String, voice: String): FloatArray {
        val style = styles.getOrPut(voice) {
            val j = JSONObject(File(dir, "$voice.json").readText())
            Style(flat(j.getJSONObject("style_ttl").getJSONArray("data")), flat(j.getJSONObject("style_dp").getJSONArray("data")))
        }
        val ids = clean(text).map { index[it.code].toLong() }.filter { it >= 0 }.toLongArray()
        val n = ids.size.toLong()

        val held = ArrayList<AutoCloseable>()
        fun floats(data: FloatArray, vararg shape: Long): OnnxTensor =
            OnnxTensor.createTensor(env, FloatBuffer.wrap(data), shape).also { held += it }
        fun run(session: OrtSession, inputs: Map<String, OnnxTensor>): OnnxTensor =
            session.run(inputs).also { held += it }.get(0) as OnnxTensor
        try {
            val textIds = OnnxTensor.createTensor(env, LongBuffer.wrap(ids), longArrayOf(1, n)).also { held += it }
            val textMask = floats(FloatArray(ids.size) { 1f }, 1, 1, n)
            val ttl = floats(style.ttl, 1, 50, 256)
            val dp = floats(style.dp, 1, 8, 16)

            val seconds = run(durationPredictor, mapOf("text_ids" to textIds, "style_dp" to dp, "text_mask" to textMask)).floatBuffer.get(0) / SPEED
            val emb = run(textEncoder, mapOf("text_ids" to textIds, "style_ttl" to ttl, "text_mask" to textMask))

            val length = maxOf(1, ((seconds * SAMPLE_RATE).toInt() + SAMPLES_PER_STEP - 1) / SAMPLES_PER_STEP)
            val latentMask = floats(FloatArray(length) { 1f }, 1, 1, length.toLong())
            val steps = floats(floatArrayOf(STEPS.toFloat()), 1)
            var latent = floats(FloatArray(CHANNELS * length) { random.nextGaussian().toFloat() }, 1, CHANNELS.toLong(), length.toLong())
            for (step in 0 until STEPS) {
                latent = run(vectorEstimator, mapOf(
                    "noisy_latent" to latent, "text_emb" to emb, "style_ttl" to ttl, "text_mask" to textMask,
                    "latent_mask" to latentMask, "current_step" to floats(floatArrayOf(step.toFloat()), 1), "total_step" to steps,
                ))
            }
            val wave = run(vocoder, mapOf("latent" to latent)).floatBuffer
            return FloatArray(wave.remaining()).also { wave.get(it) }
        } finally {
            held.forEach { it.close() }
        }
    }

    /** All numbers in nested arrays, in order. */
    private fun flat(a: JSONArray): FloatArray {
        val out = ArrayList<Float>()
        fun add(x: JSONArray) {
            for (i in 0 until x.length()) x.optJSONArray(i)?.let { add(it) } ?: out.add(x.getDouble(i).toFloat())
        }
        add(a)
        return out.toFloatArray()
    }

    companion object {
        private const val SAMPLE_RATE = 44_100
        private const val SAMPLES_PER_STEP = 512 * 6
        private const val CHANNELS = 24 * 6
        private const val STEPS = 8
        private const val SPEED = 1.05f

        private val SIGNS = mapOf(
            '\u2013' to "-", '\u2011' to "-", '\u2014' to "-", '\u00af' to " ", '_' to " ",
            '\u201c' to "\"", '\u201d' to "\"", '\u2018' to "'", '\u2019' to "'", '\u00b4' to "'", '`' to "'",
            '[' to " ", ']' to " ", '|' to " ", '/' to " ", '#' to " ", '→' to " ", '←' to " ", '@' to " at ",
            '♡' to "", '©' to "", '\\' to "",
        )
        private val SPACE_BEFORE_SIGN = Regex(" ([,.!?;:'])")
        private val REPEATED_QUOTES = Regex("([\"'])\\1+")
        private val SPACES = Regex("\\s+")
        private val ENDING = Regex("[.!?;:,'\")\\]}…。」』】〉》›»]$")
        private val KOREAN = Regex("[가-힣]")

        private fun clean(text: String): String {
            val lang = if (KOREAN.containsMatchIn(text)) "ko" else "en"
            val sb = StringBuilder()
            for (c in Normalizer.normalize(text, Normalizer.Form.NFKD)) {
                // Emoji are surrogates or in this block.
                if (c.isSurrogate() || c in '\u2600'..'\u27bf') continue
                sb.append(SIGNS[c] ?: c)
            }
            var s = sb.toString()
            s = SPACE_BEFORE_SIGN.replace(s, "$1")
            s = REPEATED_QUOTES.replace(s, "$1")
            s = SPACES.replace(s, " ").trim()
            if (!ENDING.containsMatchIn(s)) s += "."
            return "<$lang>$s</$lang>"
        }
    }
}
