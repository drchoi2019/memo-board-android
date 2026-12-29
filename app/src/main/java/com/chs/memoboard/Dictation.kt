package com.chs.memoboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.media.MediaRecorder
import android.os.SystemClock
import android.util.Base64
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** The word lists on this phone, shared with the Mac through [PATH] in the data repository.
 *  Which list is in use stays on the phone. */
class WordLists(ctx: Context) {
    private val file = File(ctx.filesDir, "wordlists.json")
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val io = Executors.newSingleThreadExecutor()

    /** Every list, deleted ones included: a deletion has to reach the other devices too. */
    private var all by mutableStateOf(WordList.merge(runCatching { fromJson(file.readText()) }.getOrDefault(emptyList()), emptyList()))
    private var currentId by mutableStateOf(sp.getString("wordList", "") ?: "")
    /** Called after an edit made here, to send it. */
    var onEdit: (() -> Unit)? = null

    val lists get() = all.filter { !it.deleted }
    val current get() = lists.let { l -> l.find { it.id == currentId } ?: l.first() }

    fun select(id: String) { currentId = id; sp.edit().putString("wordList", id).apply() }

    fun add(name: String) {
        val l = WordList(name = name, updated = System.currentTimeMillis())
        edit { it + l }
        select(l.id)
    }

    fun updateCurrent(name: String = current.name, text: String = current.text) {
        val c = current
        if (c.name == name && c.text == text) return
        edit { l -> l.map { if (it.id == c.id) it.copy(name = name, text = text, updated = System.currentTimeMillis()) else it } }
    }

    fun removeCurrent() {
        val c = current
        edit { l -> l.map { if (it.id == c.id) it.copy(text = "", deleted = true, updated = System.currentTimeMillis()) else it } }
    }

    @Synchronized
    private fun edit(change: (List<WordList>) -> List<WordList>) {
        all = WordList.merge(change(all), emptyList())
        dirty = true
        save()
        onEdit?.invoke()
    }

    private fun save() {
        val text = toJson(all)
        io.execute {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text)
            tmp.renameTo(file)
        }
    }

    /** The file's blob sha at the last sync, and whether something here has not been sent yet. */
    private var sha: String?
        get() = sp.getString("wordListsSha", null)
        set(v) = sp.edit().putString("wordListsSha", v).apply()
    private var dirty: Boolean
        get() = sp.getBoolean("wordListsDirty", true)
        set(v) = sp.edit().putBoolean("wordListsDirty", v).apply()

    /** What goes to GitHub: everything except an untouched starting list. */
    private val shared get() = all.filter { it.updated > 0 }.sortedBy { it.id }

    /** False when another device changed the file meanwhile and the sync should run again. The tree listing
     *  can lag behind a push, so the file itself is read before anything is merged or sent. */
    fun sync(gh: GitHub, treeSha: String?): Boolean {
        if (!dirty && treeSha == sha) return true
        val live = gh.file(PATH)
        // Never overwrite a file this version cannot read.
        val remote = live?.let { l ->
            runCatching { fromJson(l.second) }.getOrElse { throw IllegalStateException("$PATH cannot be read") }
        } ?: emptyList()
        val sent = synchronized(this) {
            val merged = WordList.merge(all, remote)
            if (merged != all) { all = merged; save() }
            shared
        }
        var newSha = live?.first
        if (sent != remote.sortedBy { it.id }) {
            dirty = true
            try {
                newSha = gh.put(PATH, toJson(sent).toByteArray(), live?.first, "Word lists")
            } catch (e: GitHub.HttpError) {
                if (e.code == 409 || e.code == 422) return false
                throw e
            }
        }
        synchronized(this) { sha = newSha; dirty = shared != sent }
        return true
    }

    companion object {
        const val PATH = "dictation/wordlists.json"

        private fun fromJson(s: String): List<WordList> {
            val a = JSONArray(s)
            return List(a.length()) { i ->
                val o = a.getJSONObject(i)
                WordList(o.getString("id"), o.getString("name"), o.optString("text"), o.optLong("updated", 1), o.optBoolean("deleted"))
            }
        }

        private fun toJson(l: List<WordList>): String = JSONArray(l.map {
            JSONObject().put("id", it.id).put("name", it.name).put("text", it.text).put("updated", it.updated).put("deleted", it.deleted)
        }).toString(2)
    }
}

/** Speech to text with Gemini. Call off the main thread. */
object Gemini {
    fun transcribe(audio: ByteArray, terms: List<String>, key: String): String {
        val config = JSONObject().put("languageCodes", JSONArray(listOf("ko-KR")))
        if (terms.isNotEmpty()) config.put("customVocabulary", JSONArray(terms.take(1000)))
        val part = JSONObject().put("inlineData",
            JSONObject().put("mimeType", "audio/m4a").put("data", Base64.encodeToString(audio, Base64.NO_WRAP)))
        val body = JSONObject()
            .put("contents", JSONArray().put(JSONObject().put("parts", JSONArray().put(part))))
            .put("generationConfig", JSONObject().put("audioTranscriptionConfig", config))

        val c = URL("https://generativelanguage.googleapis.com/v1beta/models/gemini-transcribe-1:generateContent")
            .openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 15_000
            c.readTimeout = 120_000
            c.doOutput = true
            c.setRequestProperty("x-goog-api-key", key)
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { String(it.readBytes()) } ?: ""
            val json = runCatching { JSONObject(text) }.getOrNull()
            if (code != 200 || json == null) {
                val msg = json?.optJSONObject("error")?.optString("message")?.ifEmpty { null } ?: "Unexpected response from Gemini."
                throw IOException((if (code == 429) "The usage limit was reached. Try again later.\n\n" else "") + "$msg (HTTP $code)")
            }
            val parts = json.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: JSONArray()
            return (0 until parts.length()).mapNotNull { i ->
                val p = parts.optJSONObject(i) ?: return@mapNotNull null
                (p.optJSONObject("audioTranscription") ?: p).optString("text").ifEmpty { null }
            }.joinToString(" ").trim()
        } finally {
            c.disconnect()
        }
    }
}

/** Record → Gemini → fix names → hand the text to the open editor. Call on the main thread. */
class Dictation(private val ctx: Context, private val words: WordLists) {
    enum class Phase { Idle, Recording, Transcribing }

    var phase by mutableStateOf(Phase.Idle)
        private set
    var seconds by mutableStateOf(0)
        private set
    /** Why the last request failed. The recording is kept until it is sent again or discarded. */
    var error by mutableStateOf<String?>(null)
        private set
    var hasKey by mutableStateOf(TokenStore.load(ctx, KEY) != null)
        private set
    /** Set by the open editor. Without one the text goes to the clipboard. */
    var onText: ((String) -> Unit)? = null

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val file = File(ctx.cacheDir, "dictation.m4a").apply { delete() }
    private var recorder: MediaRecorder? = null
    private var clock: Job? = null
    private var unsent: ByteArray? = null

    fun saveKey(key: String?) {
        TokenStore.save(ctx, key, KEY)
        hasKey = TokenStore.load(ctx, KEY) != null
    }

    /** Needs the microphone permission. */
    fun start() {
        if (phase != Phase.Idle || error != null) return
        val r = MediaRecorder(ctx)
        try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16_000)
            r.setAudioEncodingBitRate(32_000)
            r.setOutputFile(file)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            r.release()
            file.delete()
            toast("The microphone could not start recording.")
            return
        }
        recorder = r
        phase = Phase.Recording
        seconds = 0
        val began = SystemClock.elapsedRealtime()
        clock = scope.launch {
            while (seconds < MAX_SECONDS) {
                delay(250)
                seconds = ((SystemClock.elapsedRealtime() - began) / 1000).toInt()
            }
            finish()
        }
    }

    /** Stops recording and sends it. Does nothing when not recording. */
    fun finish() {
        if (phase != Phase.Recording) return
        val audio = stopRecorder()
        if (audio == null) { phase = Phase.Idle; return }
        unsent = audio
        send()
    }

    fun cancel() {
        if (phase != Phase.Recording) return
        stopRecorder()
        phase = Phase.Idle
    }

    fun retry() { error = null; send() }
    fun discard() { error = null; unsent = null }

    private fun stopRecorder(): ByteArray? {
        clock?.cancel()
        val r = recorder
        recorder = null
        // stop() throws when nothing was recorded yet.
        val ok = runCatching { r?.stop() }.isSuccess
        r?.release()
        val audio = if (ok) runCatching { file.readBytes() }.getOrNull() else null
        file.delete()
        return audio?.takeIf { it.isNotEmpty() }
    }

    private fun send() {
        val audio = unsent ?: return
        val key = TokenStore.load(ctx, KEY)
        if (key == null) { error = "Add a Gemini API key in Settings, then try again."; return }
        phase = Phase.Transcribing
        val book = WordBook(words.current.text)
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { Gemini.transcribe(audio, book.terms, key) } }
            phase = Phase.Idle
            r.onSuccess { text ->
                unsent = null
                if (text.isEmpty()) toast("No speech was recognized.") else deliver(book.corrected(text))
            }.onFailure { error = it.message ?: "Dictation failed" }
        }
    }

    private fun deliver(text: String) {
        val editor = onText
        if (editor != null) return editor(text)
        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Dictation", text))
        toast("The editor was closed. The dictated text is on the clipboard.")
    }

    private fun toast(s: String) = Toast.makeText(ctx, s, Toast.LENGTH_LONG).show()

    private companion object {
        const val KEY = "gemini_key"
        const val MAX_SECONDS = 15 * 60
    }
}
