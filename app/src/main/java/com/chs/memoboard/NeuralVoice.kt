package com.chs.memoboard

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.Executors

class ModelFile(val path: String, val size: Long, val sha256: String) {
    val name = path.substringAfterLast('/')
}

/** A voice to choose; [id] is what the settings remember. */
class ModelVoice(val id: String, val label: String)

/** Text-to-speech models that run on the phone. Their files are downloaded once, on request. */
enum class VoiceModel(
    val title: String, private val folder: String, private val base: String,
    /** The most letters to read in one go. */
    val maxPassage: Int,
    val voices: List<ModelVoice>, private val files: List<ModelFile>,
) {
    POCKET(
        "Pocket TTS, Korean (37 MB)", "pocket-korean-33m",
        "https://huggingface.co/btxev3/pocket-tts-onnx/resolve/042402264d4543bf193bf3f1c6320679fc354674/korean-33m-ummjevel/", 75,
        listOf(ModelVoice("pocket_female", "Female"), ModelVoice("pocket_male", "Male")),
        listOf(
            ModelFile("text_conditioner_int8.onnx", 1039963, "f0513334b3d2a2f842ab52d045e21c7116d4b973f18e423a8ecb068105483080"),
            ModelFile("flow_lm_main_int8.onnx", 2780739, "190e47d7824cb9acad83c4f68e149e9d2247efe7bec8703057cde777cf3165fc"),
            ModelFile("flow_lm_flow_int8.onnx", 9963816, "1cf81cb00012ffd34db08d105f5274d060d13f5d1d202c4d35020aac203930de"),
            ModelFile("mimi_decoder_int8.onnx", 22693416, "b3077c6fb9befcca3518ab481f05725d2a439fc301f665fa6205a5afe78c68f9"),
            ModelFile("tokenizer.model", 63083, "930a09912fc1ef73f2cec8ab16ae3411cf4308b7e7ac7b477eb9a52d13034982"),
            ModelFile("bundle.json", 13120, "6c063b3d8cd1a8d169bba93ba173795a9690e996763134fa26a23f527f6102d2"),
        ),
    ) {
        override fun open(ctx: Context) = PocketTts(dir(ctx)) { voice -> ctx.assets.open("$voice.bin").use { it.readBytes() } }
    },
    SUPERTONIC(
        "Supertonic 3, 31 languages (400 MB)", "supertonic-3",
        "https://huggingface.co/Supertone/supertonic-3/resolve/724fb5abbf5502583fb520898d45929e62f02c0b/", 120,
        listOf("F1", "F2", "F3", "F4", "F5", "M1", "M2", "M3", "M4", "M5").map { ModelVoice(it, (if (it[0] == 'F') "Female " else "Male ") + it[1]) },
        listOf(
            ModelFile("onnx/duration_predictor.onnx", 3700147, "c3eb91414d5ff8a7a239b7fe9e34e7e2bf8a8140d8375ffb14718b1c639325db"),
            ModelFile("onnx/text_encoder.onnx", 36416150, "c7befd5ea8c3119769e8a6c1486c4edc6a3bc8365c67621c881bbb774b9902ff"),
            ModelFile("onnx/vector_estimator.onnx", 256534781, "883ac868ea0275ef0e991524dc64f16b3c0376efd7c320af6b53f5b780d7c61c"),
            ModelFile("onnx/vocoder.onnx", 101424195, "085de76dd8e8d5836d6ca66826601f615939218f90e519f70ee8a36ed2a4c4ba"),
            ModelFile("onnx/unicode_indexer.json", 277676, "9bf7346e43883a81f8645c81224f786d43c5b57f3641f6e7671a7d6c493cb24f"),
            ModelFile("voice_styles/F1.json", 292046, "bbdec6ee00231c2c742ad05483df5334cab3b52fda3ba38e6a07059c4563dbc2"),
            ModelFile("voice_styles/F2.json", 292423, "7c722c6a72707b1a77f035d67f0d1351ba187738e06f7683e8c72b1df3477fc6"),
            ModelFile("voice_styles/F3.json", 290794, "12f6ef2573baa2defa1128069cb59f203e3ab67c92af77b42df8a0e3a2f7c6ab"),
            ModelFile("voice_styles/F4.json", 291808, "c2fa764c1225a76dfc3e2c73e8aa4f70d9ee48793860eb34c295fff01c2e032b"),
            ModelFile("voice_styles/F5.json", 291479, "45966e73316415626cf41a7d1c6f3b4c70dbc1ba2bee5c1978ef0ce33244fc8d"),
            ModelFile("voice_styles/M1.json", 291748, "e35604687f5d23694b8e91593a93eec0e4eca6c0b02bb8ed69139ab2ea6b0a5b"),
            ModelFile("voice_styles/M2.json", 292055, "b76cbf62bac707c710cf0ae5aba5e31eea1a6339a9734bfae33ab98499534a50"),
            ModelFile("voice_styles/M3.json", 290198, "ea1ac35ccb91b0d7ecad533a2fbd0eec10c91513d8951e3b25fbba99954e159b"),
            ModelFile("voice_styles/M4.json", 291522, "ca8eefad4fcd989c9379032ff3e50738adc547eeb5e221b82593a6d7b3bac303"),
            ModelFile("voice_styles/M5.json", 291469, "dd22b92740314321f8ae11c5e87f8dd60d060f15dd3a632b5adf77f471f77af2"),
        ),
    ) {
        override fun open(ctx: Context) = Supertonic(dir(ctx))
    };

    abstract fun open(ctx: Context): SpeechEngine

    fun dir(ctx: Context) = File(ctx.filesDir, folder)

    fun isReady(ctx: Context): Boolean = files.all { File(dir(ctx), it.name).length() == it.size }

    /** Goes on from where a broken download stopped. Call off the main thread. */
    fun download(ctx: Context, progress: (Int) -> Unit) {
        val dir = dir(ctx).apply { mkdirs() }
        val total = files.sumOf { it.size }
        var done = 0L
        for (part in files) {
            val target = File(dir, part.name)
            if (target.length() != part.size) {
                val tmp = File(dir, part.name + ".part")
                fetch(part, tmp) { progress(((done + it) * 100 / total).toInt()) }
                if (tmp.length() < part.size) throw IOException("The connection was lost")
                if (sha256(tmp) != part.sha256) { tmp.delete(); throw IOException("${part.name} arrived damaged") }
                if (!tmp.renameTo(target)) throw IOException("Could not save ${part.name}")
            }
            done += part.size
            progress((done * 100 / total).toInt())
        }
    }

    private fun fetch(part: ModelFile, tmp: File, progress: (Long) -> Unit) {
        if (tmp.length() > part.size) tmp.delete()
        var have = tmp.length()
        if (have == part.size) return
        val c = URL(base + part.path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.setRequestProperty("Accept-Encoding", "identity")
            if (have > 0) c.setRequestProperty("Range", "bytes=$have-")
            val code = c.responseCode
            if (code !in 200..299) throw IOException("Download failed ($code)")
            val goesOn = code == HttpURLConnection.HTTP_PARTIAL
            if (!goesOn) have = 0
            c.inputStream.use { input ->
                FileOutputStream(tmp, goesOn).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        have += n
                        progress(have)
                    }
                }
            }
        } finally {
            c.disconnect()
        }
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun of(voice: String): VoiceModel? = entries.find { m -> m.voices.any { it.id == voice } }
    }
}

/** Reads with a model on the phone, making the next passages while one plays. Call on the main thread. */
class NeuralVoice(private val ctx: Context) {
    private val ready = mutableStateMapOf<VoiceModel, Boolean>().apply { VoiceModel.entries.forEach { put(it, it.isReady(ctx)) } }
    var downloading by mutableStateOf<VoiceModel?>(null)
        private set
    /** Percent of the download. */
    var progress by mutableIntStateOf(0)
        private set
    var message by mutableStateOf("")
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    /** The engine is only touched here. */
    private val worker = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private var engine: SpeechEngine? = null
    private var engineModel: VoiceModel? = null
    private var playing: Job? = null
    private var unloading: Job? = null

    fun isReady(model: VoiceModel) = ready[model] == true

    fun download(model: VoiceModel, onReady: () -> Unit) {
        if (downloading != null) return
        downloading = model
        progress = 0
        message = ""
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                var last = -1
                runCatching { model.download(ctx) { p -> if (p != last) { last = p; scope.launch { progress = p } } } }
            }
            downloading = null
            ready[model] = model.isReady(ctx)
            r.onSuccess { onReady() }.onFailure { message = "Download stopped: ${it.message}. Tap Download to go on." }
        }
    }

    fun delete(model: VoiceModel) {
        stop()
        ready[model] = false
        message = ""
        scope.launch {
            withContext(worker) {
                if (engineModel == model) closeEngine()
                model.dir(ctx).deleteRecursively()
            }
        }
    }

    /** On [worker] only. */
    private fun closeEngine() {
        engine?.close()
        engine = null
        engineModel = null
    }

    private fun engineFor(model: VoiceModel): SpeechEngine {
        engine?.let { if (engineModel == model) return it }
        closeEngine()
        return model.open(ctx).also { engine = it; engineModel = model }
    }

    /** [onEnd] gets null when all was read, or what is left if the voice failed. It is not called after [stop]. */
    fun play(text: String, voice: String, onEnd: (rest: String?) -> Unit) {
        stop()
        unloading?.cancel()
        val model = VoiceModel.of(voice) ?: return onEnd(text)
        val passages = passages(text, model.maxPassage)
        playing = scope.launch {
            var read = 0
            val error = try {
                withContext(Dispatchers.IO) { stream(model, passages, voice) { read = it } }
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                e
            }
            unloadLater()
            if (error != null) {
                Log.e("NeuralVoice", "reading failed", error)
                message = "This voice failed, so the phone voice went on: ${error.message ?: error.javaClass.simpleName}"
            }
            onEnd(if (error == null) null else passages.drop(read).joinToString("\n"))
        }
    }

    fun stop() {
        if (playing?.isActive == true) unloadLater()
        playing?.cancel()
        playing = null
    }

    /** The model takes a few hundred megabytes of memory. */
    private fun unloadLater() {
        unloading?.cancel()
        unloading = scope.launch {
            delay(60_000)
            withContext(worker) { closeEngine() }
        }
    }

    private suspend fun stream(model: VoiceModel, passages: List<String>, voice: String, onRead: (Int) -> Unit) = coroutineScope {
        val sounds = Channel<Pair<FloatArray, Int>>(2)
        launch(worker) {
            val e = engineFor(model)
            var took = 0.0
            var made = 0.0
            for (p in passages) {
                ensureActive()
                val start = System.nanoTime()
                val sound = e.speak(p, voice)
                took += (System.nanoTime() - start) / 1e9
                made += sound.size.toDouble() / e.sampleRate
                val times = made / took
                scope.launch { message = String.format(Locale.US, "Last reading: speech was made at %.1f× real time.", times) }
                sounds.send(sound to e.sampleRate)
            }
            sounds.close()
        }
        var track: AudioTrack? = null
        try {
            var count = 0
            for ((sound, rate) in sounds) {
                val t = track ?: newTrack(rate).also { track = it; it.play() }
                write(t, sound)
                write(t, FloatArray(rate * 3 / 10))
                onRead(++count)
            }
            // Once this much silence fits in, all the speech has left the buffer.
            track?.let { write(it, FloatArray(it.bufferSizeInFrames)) }
        } finally {
            track?.run { pause(); flush(); release() }
        }
    }

    /** In small pieces, so that stopping takes effect at once. */
    private suspend fun write(track: AudioTrack, sound: FloatArray) {
        var at = 0
        while (at < sound.size) {
            currentCoroutineContext().ensureActive()
            val n = track.write(sound, at, minOf(2048, sound.size - at), AudioTrack.WRITE_BLOCKING)
            if (n < 0) throw IOException("Audio output error $n")
            at += n
        }
    }

    private fun newTrack(rate: Int): AudioTrack {
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
            )
            .setAudioFormat(
                AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT).build()
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(maxOf(min, rate)) // at least a quarter of a second
            .build()
    }
}
