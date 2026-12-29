package com.chs.memoboard

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

class AppState private constructor(context: Context) {
    val ctx: Context = context.applicationContext
    val store = Store(ctx)
    val prefs = Prefs(ctx)
    val words = WordLists(ctx)
    val dictation = Dictation(ctx, words)
    val sync = SyncEngine(ctx, store, words)
    val reader = Reader(ctx, prefs)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var hasToken by mutableStateOf(TokenStore.load(ctx) != null)
    /** Set by the open editor so the activity can save it when the app goes to the background. */
    var editorFlush: (() -> Unit)? = null
    private var delayed: Job? = null

    /** Names given to versions (commit sha → label), kept on this phone only. */
    private val labelsFile = File(ctx.filesDir, "version_labels.json")
    val versionLabels = mutableStateMapOf<String, String>().apply {
        runCatching { val j = JSONObject(labelsFile.readText()); for (k in j.keys()) put(k, j.getString(k)) }
    }

    init {
        words.onEdit = { requestSync(5000) }

        // Older builds stored a post's GitHub sha without its archived flag, and pull skips posts whose
        // sha matches. Once per data version, forget clean posts' shas so the next sync re-reads them.
        val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        if (sp.getInt("dataVersion", 0) < 2) {
            store.update { list -> list.map { if (!it.dirty && it.id != null) it.copy(sha = null) else it } }
            sp.edit().putInt("dataVersion", 2).apply()
        }
    }

    fun versionLabel(sha: String): String? = versionLabels[sha]?.trim()?.ifEmpty { null }

    /** An empty label removes it. */
    fun setVersionLabel(sha: String, text: String) {
        val t = text.trim()
        if (t.isEmpty()) versionLabels.remove(sha) else versionLabels[sha] = t
        val json = JSONObject(versionLabels.toMap()).toString()
        Thread { runCatching { labelsFile.writeText(json) } }.start()
    }

    /** Sync after [delayMs]. A sync already running is never cancelled; it just runs once more. */
    fun requestSync(delayMs: Long = 0) {
        delayed?.cancel()
        delayed = scope.launch {
            delay(delayMs)
            scope.launch { sync.sync() }
        }
    }

    /** Save editor text on the phone right away (first line = title). */
    fun saveLocal(localId: String, text: String, tags: List<String>, attachments: List<String>) {
        val title = FrontMatter.splitTitle(text).first
        store.update { list ->
            val cur = list.find { it.localId == localId }
            when {
                cur == null ->
                    if (text.isBlank()) list
                    else list + Post(localId, title = title, tags = tags, attachments = attachments, body = text,
                        created = isoNow(), updated = isoNow(), dirty = true)
                cur.body == text && cur.tags == tags && cur.attachments == attachments -> list
                else -> list.map {
                    if (it.localId == localId) it.copy(title = title, tags = tags, attachments = attachments, body = text,
                        updated = isoNow(), dirty = true) else it
                }
            }
        }
    }

    /** Add a note under a post. */
    fun addComment(localId: String, text: String) {
        val t = text.trim()
        if (t.isEmpty()) return
        store.update { list ->
            list.map {
                if (it.localId != localId) it
                else it.copy(comments = it.comments + Comment(UUID.randomUUID().toString(), t, isoNow()), commentsDirty = true)
            }
        }
        requestSync(1000)
    }

    fun deleteComment(localId: String, commentId: String) {
        store.update { list ->
            list.map {
                if (it.localId != localId) it
                else it.copy(comments = it.comments.filterNot { c -> c.id == commentId }, commentsDirty = true)
            }
        }
        requestSync(1000)
    }

    /** Pin or unpin: pinned posts sit at the top of the list everywhere (kept in the post's front matter). */
    fun togglePin(localId: String) {
        store.update { list -> list.map { if (it.localId == localId) it.copy(pinned = !it.pinned, dirty = true) else it } }
        requestSync(1000)
    }

    /** Change tags without opening the editor. */
    fun setTags(localId: String, tags: List<String>) {
        store.update { list ->
            val cur = list.find { it.localId == localId } ?: return@update list
            if (cur.tags == tags) list
            else list.map { if (it.localId == localId) it.copy(tags = tags, updated = isoNow(), dirty = true) else it }
        }
        requestSync(1000)
    }

    /** Bring an older version back as a new edit (it becomes the newest version after sync). */
    fun restore(localId: String, v: FrontMatter.Parsed) {
        val text = Post(localId = localId, title = v.title, body = v.body).editorText()
        store.update { list ->
            list.map {
                if (it.localId != localId) it
                else it.copy(title = FrontMatter.splitTitle(text).first, body = text, tags = v.tags,
                    attachments = v.attachments, updated = isoNow(), dirty = true)
            }
        }
        requestSync()
    }

    /** Every version of a post kept in the repository, newest first. Call off the main thread. */
    fun versions(p: Post): List<Version> =
        p.id?.let { GitHub(TokenStore.load(ctx)).commits("posts/$it.md") } ?: emptyList()

    /** A post as it was in one version. Call off the main thread. */
    fun versionText(p: Post, v: Version): FrontMatter.Parsed {
        val id = p.id ?: throw IllegalStateException("Not synced yet")
        return FrontMatter.parse(String(GitHub(TokenStore.load(ctx)).download("posts/$id.md", v.id)))
    }

    fun archive(localId: String) = setArchived(localId, true)
    fun unarchive(localId: String) = setArchived(localId, false)

    private fun setArchived(localId: String, on: Boolean) {
        store.update { list -> list.map { if (it.localId == localId) it.copy(archived = on, dirty = true) else it } }
        requestSync()
    }

    fun delete(localId: String) {
        store.update { list ->
            list.mapNotNull { if (it.localId != localId) it else if (it.id == null) null else it.copy(deleted = true, dirty = true) }
        }
        requestSync()
    }

    fun allTags(): List<Pair<String, Int>> {
        val count = HashMap<String, Int>()
        for (p in store.posts.value) if (!p.deleted && !p.archived) for (t in p.tags) count[t] = (count[t] ?: 0) + 1
        return count.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key to it.value }
    }


    /** Copy a picked image into the app (long side ≤ 2000px, JPEG) and queue it for upload. Returns its repo path. */
    fun importImage(uri: Uri): String {
        val cr = ctx.contentResolver
        val name = "${System.currentTimeMillis()}-${UUID.randomUUID().toString().take(5)}"
        val out: File
        if (cr.getType(uri) == "image/gif") {
            out = File(store.attachDir, "$name.gif")
            cr.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
        } else {
            var bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(cr, uri)) { decoder, info, _ ->
                val w = info.size.width
                val h = info.size.height
                val s = MAX_SIDE.toFloat() / maxOf(w, h)
                if (s < 1f) decoder.setTargetSize((w * s).roundToInt().coerceAtLeast(1), (h * s).roundToInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
            if (bmp.hasAlpha()) {   // JPEG has no transparency: put it on white
                val flat = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
                Canvas(flat).apply { drawColor(Color.WHITE); drawBitmap(bmp, 0f, 0f, null) }
                bmp.recycle()
                bmp = flat
            }
            out = File(store.attachDir, "$name.jpg")
            out.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
            bmp.recycle()
        }
        val path = "images/${out.name}"
        store.addPending(path)
        return path
    }

    /** Local copy of an attachment, downloading it the first time. */
    fun ensureLocal(path: String): File? {
        val f = File(store.attachDir, path.substringAfterLast('/'))
        if (f.exists() && f.length() > 0) return f
        val bytes = GitHub(TokenStore.load(ctx)).download(path)
        f.writeBytes(bytes)
        return f
    }

    companion object {
        const val MAX_SIDE = 2000
        @Volatile private var inst: AppState? = null
        fun get(ctx: Context): AppState = inst ?: synchronized(this) { inst ?: AppState(ctx).also { inst = it } }
    }
}

/** Read-aloud with an AI voice if one is chosen, otherwise with the phone's text-to-speech engine. Call on the main thread. */
class Reader(private val ctx: Context, private val prefs: Prefs) {
    val neural = NeuralVoice(ctx)
    val usesNeural get() = VoiceModel.of(prefs.voice)?.let { neural.isReady(it) } == true
    var speaking by mutableStateOf(false)
        private set
    private val main = Handler(Looper.getMainLooper())
    private var ready = false
    private var failed = false
    private var waiting: String? = null
    /** Counts the readings, so that late news of an old one is ignored. */
    private var session = 0
    private lateinit var tts: TextToSpeech

    private val audio = ctx.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        )
        .setOnAudioFocusChangeListener { if (it == AudioManager.AUDIOFOCUS_LOSS || it == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) stop() }
        .build()

    init {
        tts = TextToSpeech(ctx) { st -> main.post { onEngine(st == TextToSpeech.SUCCESS) } }
    }

    private fun onEngine(ok: Boolean) {
        ready = ok
        failed = !ok
        if (ok) {
            val ko = Locale.KOREAN
            tts.language = if (tts.isLanguageAvailable(ko) >= TextToSpeech.LANG_AVAILABLE) ko else Locale.getDefault()
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(id: String?) {}
                override fun onDone(id: String?) { main.post { if (id == "$session:$LAST") finish() } }
                @Deprecated("Deprecated in Java")
                override fun onError(id: String?) { main.post { if (isCurrent(id)) finish() } }
                override fun onStop(id: String?, interrupted: Boolean) { main.post { if (isCurrent(id)) finish() } }
            })
        }
        waiting?.let { waiting = null; speakWithPhone(it) }
    }

    private fun isCurrent(id: String?) = id != null && id.startsWith("$session:")

    /** [title] is what the notification shows. */
    fun speak(title: String, text: String) {
        stop()
        speaking = true
        audio.requestAudioFocus(focus)
        ctx.startService(Intent(ctx, ReadingService::class.java).putExtra(ReadingService.TITLE, title))
        if (usesNeural) {
            neural.play(text, prefs.voice) { rest -> if (rest == null) finish() else speakWithPhone(rest) }
        } else {
            speakWithPhone(text)
        }
    }

    private fun speakWithPhone(text: String) {
        if (failed) {
            Toast.makeText(ctx, "This phone has no working text-to-speech engine", Toast.LENGTH_LONG).show()
            return finish()
        }
        if (!ready) { waiting = text; return }
        val parts = chunks(text)
        if (parts.isEmpty()) return finish()
        parts.forEachIndexed { i, s ->
            tts.speak(s, if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null,
                "$session:" + if (i == parts.lastIndex) LAST else "part$i")
        }
    }

    fun stop() {
        waiting = null
        neural.stop()
        if (ready) tts.stop()
        if (speaking) finish()
    }

    private fun finish() {
        session++
        speaking = false
        audio.abandonAudioFocusRequest(focus)
        ctx.stopService(Intent(ctx, ReadingService::class.java))
    }

    /** Engines limit input length; split on lines, then hard-split anything still too long. */
    private fun chunks(text: String): List<String> {
        val max = 1000
        val out = mutableListOf<String>()
        val buf = StringBuilder()
        fun flush() { if (buf.isNotBlank()) out += buf.toString(); buf.clear() }
        for (line in text.split('\n')) {
            var l = line
            while (l.length > max) { flush(); out += l.substring(0, max); l = l.substring(max) }
            if (buf.length + l.length + 1 > max) flush()
            buf.append(l).append('\n')
        }
        flush()
        return out
    }

    private companion object { const val LAST = "last" }
}
