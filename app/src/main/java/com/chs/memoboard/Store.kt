package com.chs.memoboard

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.io.File
import java.util.concurrent.Executors

/** All posts live on the phone first. Writes go to disk in order on one background thread. */
class Store(ctx: Context) {
    private val file = File(ctx.filesDir, "posts.json")
    private val pendingFile = File(ctx.filesDir, "pending_uploads.json")
    val attachDir: File = File(ctx.filesDir, "attachments").apply { mkdirs() }
    private val io = Executors.newSingleThreadExecutor()

    private val _posts = MutableStateFlow(loadPosts())
    val posts: StateFlow<List<Post>> = _posts.asStateFlow()

    private var pending: Set<String> = loadPending()

    private fun loadPosts(): List<Post> = runCatching {
        val a = JSONArray(file.readText())
        List(a.length()) { Post.fromJson(a.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun loadPending(): Set<String> =
        runCatching { JSONArray(pendingFile.readText()).strings().toSet() }.getOrDefault(emptySet())

    fun get(localId: String): Post? = _posts.value.find { it.localId == localId }

    @Synchronized
    fun update(change: (List<Post>) -> List<Post>) {
        val old = _posts.value
        val new = change(old)
        if (new === old) return
        _posts.value = new
        val text = JSONArray(new.map { it.toJson() }).toString()
        io.execute { writeAtomic(file, text) }
    }

    @Synchronized fun pendingUploads(): Set<String> = pending
    @Synchronized fun addPending(path: String) { pending = pending + path; savePending() }
    @Synchronized fun removePending(path: String) { pending = pending - path; savePending() }

    private fun savePending() {
        val text = JSONArray(pending.toList()).toString()
        io.execute { writeAtomic(pendingFile, text) }
    }

    private fun writeAtomic(target: File, text: String) {
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(target)
    }
}
