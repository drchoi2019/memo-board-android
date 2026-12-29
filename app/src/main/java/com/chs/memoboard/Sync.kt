package com.chs.memoboard

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Two-way sync between the phone and the repository.
 * Pull: fetch posts whose sha changed on GitHub (unless edited here).
 * Push: upload attachments, then changed/new/deleted posts, then rewrite posts/index.json.
 * If a post changed on both sides, the GitHub version stays and this phone's text becomes a new "(conflict)" post.
 */
class SyncEngine(private val ctx: Context, private val store: Store, private val words: WordLists) {
    val status = MutableStateFlow("")
    val busy = MutableStateFlow(false)

    private val running = AtomicBoolean(false)
    @Volatile private var again = false
    private val postPath = Regex("^posts/(\\d+)\\.md$")
    private val commentsPath = Regex("^comments/(\\d+)\\.json$")

    suspend fun sync() {
        withContext(Dispatchers.IO) {
            val token = TokenStore.load(ctx)
            if (token == null) { status.value = "Add a token in Settings to sync"; return@withContext }
            if (!running.compareAndSet(false, true)) { again = true; return@withContext }
            busy.value = true
            status.value = "Syncing…"
            try {
                cleanConflicts()
                val gh = GitHub(token)
                var rounds = 0
                do { again = false; runOnce(gh); rounds++ } while (again && rounds < 4)
                val waiting = store.posts.value.count { it.dirty } + store.pendingUploads().size
                status.value = if (waiting == 0) "Synced ${LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))}" else "$waiting waiting"
            } catch (e: GitHub.HttpError) {
                status.value = e.message ?: "Sync failed"
            } catch (e: IOException) {
                status.value = "Offline · saved on this phone"
            } catch (e: Exception) {
                status.value = "Sync error: ${e.message}"
            } finally {
                busy.value = false
                running.set(false)
            }
        }
    }

    /** A "(conflict)" copy whose text matches the post it was split from carries nothing new:
     *  drop it (and its file on GitHub). Copies that really differ are left alone. */
    private fun cleanConflicts() {
        val suffix = " (conflict)"
        fun norm(s: String) = s.replace("\r\n", "\n").trim()
        val live = store.posts.value.filter { !it.deleted }
        val gone = live.filter { c ->
            if (!c.title.endsWith(suffix)) return@filter false
            val base = c.title.dropLast(suffix.length)
            val text = norm(c.rest())
            live.any { it.localId != c.localId && it.title == base && norm(it.rest()) == text }
        }.map { it.localId }.toSet()
        if (gone.isEmpty()) return
        store.update { list ->
            list.mapNotNull { if (it.localId !in gone) it else if (it.id == null) null else it.copy(deleted = true, dirty = true) }
        }
    }

    private fun runOnce(gh: GitHub) {
        uploadAttachments(gh)
        val tree = gh.tree()
        val remote = HashMap<Int, String>()
        val remoteComments = HashMap<Int, String>()
        for ((path, sha) in tree) {
            postPath.find(path)?.let { remote[it.groupValues[1].toInt()] = sha }
            commentsPath.find(path)?.let { remoteComments[it.groupValues[1].toInt()] = sha }
        }
        pull(gh, remote)
        pullComments(gh, remoteComments)
        val changed = push(gh, remote, remoteComments)
        pushComments(gh, remoteComments)
        if (changed) writeIndex(gh, tree["posts/index.json"])
        if (!words.sync(gh, tree[WordLists.PATH])) again = true
    }

    private fun uploadAttachments(gh: GitHub) {
        for (path in store.pendingUploads()) {
            val f = File(store.attachDir, path.substringAfterLast('/'))
            if (!f.exists()) { store.removePending(path); continue }
            try {
                gh.put(path, f.readBytes(), null, "Add image $path")
            } catch (e: GitHub.HttpError) {
                if (e.code != 422) throw e   // 422: already uploaded
            }
            store.removePending(path)
        }
    }

    private fun pull(gh: GitHub, remote: Map<Int, String>) {
        for ((id, sha) in remote) {
            val local = store.posts.value.find { it.id == id }
            if (local != null && (local.sha == sha || local.dirty)) continue
            val p = FrontMatter.parse(gh.readBlob(sha))
            store.update { list ->
                val cur = list.find { it.id == id }
                if (cur?.dirty == true) return@update list
                val next = (cur ?: Post(localId = UUID.randomUUID().toString())).copy(
                    id = id, title = p.title, tags = p.tags, attachments = p.attachments, pinned = p.pinned,
                    archived = p.archived, body = p.body, created = p.created, updated = p.updated, sha = sha, dirty = false, deleted = false,
                )
                if (cur == null) list + next else list.map { if (it.localId == cur.localId) next else it }
            }
        }
        // Deleted on GitHub and untouched here → remove here too.
        store.update { list ->
            val kept = list.filterNot { it.id != null && it.id !in remote && !it.dirty }
            if (kept.size == list.size) list else kept
        }
    }

    /** Comments live in comments/{id}.json, one file per post. */
    private fun pullComments(gh: GitHub, remote: Map<Int, String>) {
        for (snap in store.posts.value) {
            val id = snap.id ?: continue
            if (snap.commentsDirty || snap.deleted) continue
            val rsha = remote[id]
            if (rsha == snap.commentsSha) continue
            val list = if (rsha == null) emptyList() else Comment.listFrom(gh.readBlob(rsha))
            store.update { all ->
                val cur = all.find { it.id == id } ?: return@update all
                if (cur.commentsDirty) all
                else all.map { if (it.id == id) it.copy(comments = list, commentsSha = rsha) else it }
            }
        }
    }

    private fun pushComments(gh: GitHub, remote: Map<Int, String>) {
        for (snap in store.posts.value.filter { it.commentsDirty && it.id != null && !it.deleted }) {
            val cur = store.get(snap.localId) ?: continue
            val id = cur.id ?: continue
            if (!cur.commentsDirty) continue
            val path = "comments/$id.json"
            val rsha = remote[id]
            var newSha: String? = null
            try {
                if (cur.comments.isEmpty()) {
                    if (rsha != null) gh.delete(path, rsha, "Comments $id: cleared")
                } else {
                    newSha = gh.put(path, Comment.listToJson(cur.comments).toByteArray(), rsha, "Comments $id")
                }
            } catch (e: GitHub.HttpError) {
                if (e.code != 409 && e.code != 422) throw e
                // Changed elsewhere: keep both sides' comments and try again next round.
                val other = if (rsha == null) emptyList() else runCatching { Comment.listFrom(gh.readBlob(rsha)) }.getOrDefault(emptyList())
                if (rsha != null) store.update { all ->
                    all.map { p ->
                        if (p.localId != cur.localId) p else {
                            val mine = p.comments.map { c -> c.id }.toSet()
                            p.copy(
                                comments = (p.comments + other.filterNot { c -> c.id in mine }).sortedBy { c -> c.created },
                                commentsSha = rsha,
                            )
                        }
                    }
                }
                again = true
                continue
            }
            val snapshot = cur.comments
            store.update { all ->
                all.map { if (it.localId != cur.localId) it else it.copy(commentsSha = newSha, commentsDirty = it.comments != snapshot) }
            }
        }
    }

    private fun push(gh: GitHub, remote: HashMap<Int, String>, remoteComments: HashMap<Int, String>): Boolean {
        var changed = false
        val usedIds = remote.keys.toMutableSet().apply { addAll(store.posts.value.mapNotNull { it.id }) }

        for (snap in store.posts.value.filter { it.dirty }) {
            val cur = store.get(snap.localId) ?: continue
            if (!cur.dirty) continue
            var rsha = cur.id?.let { remote[it] }

            if (cur.deleted) {
                if (cur.id != null && rsha != null) {
                    try {
                        gh.delete("posts/${cur.id}.md", rsha, "Delete post ${cur.id}")
                    } catch (e: GitHub.HttpError) {
                        if (e.code !in setOf(404, 409, 422)) throw e
                    }
                    remote.remove(cur.id)
                }
                // Its comments go too, or a later post given the same id would show them.
                val csha = cur.id?.let { remoteComments[it] }
                if (cur.id != null && csha != null) {
                    try {
                        gh.delete("comments/${cur.id}.json", csha, "Delete comments ${cur.id}")
                    } catch (e: GitHub.HttpError) {
                        if (e.code !in setOf(404, 409, 422)) throw e
                    }
                    remoteComments.remove(cur.id)
                }
                store.update { l -> l.filterNot { it.localId == cur.localId } }
                changed = true
                continue
            }

            val (title, rest) = FrontMatter.splitTitle(cur.body)
            if (title.isEmpty()) {
                if (cur.id == null) store.update { l -> l.filterNot { it.localId == cur.localId } }
                continue
            }

            // The tree listing can lag and still show the sha from before this phone's own last push,
            // so read the file itself before calling it a conflict.
            var otherSide = false
            if (cur.id != null && rsha != null && rsha != cur.sha) {
                val live = runCatching { gh.file("posts/${cur.id}.md") }.getOrNull()
                if (live != null) {
                    rsha = live.first
                    remote[cur.id] = live.first
                    otherSide = live.first != cur.sha && FrontMatter.parse(live.second).body != cur.body
                    if (!otherSide) store.update { l -> l.map { if (it.localId == cur.localId) it.copy(sha = live.first) else it } }
                }
            }

            if (otherSide) {
                // Changed on the web as well: keep the web version, save this phone's text as a new post.
                val copy = cur.copy(
                    localId = UUID.randomUUID().toString(), id = null, sha = null,
                    title = "$title (conflict)", body = "$title (conflict)\n\n$rest", dirty = true,
                )
                store.update { l -> l.map { if (it.localId == cur.localId) it.copy(dirty = false, sha = "") else it } + copy }
                again = true
                changed = true
                continue
            }

            val id = cur.id ?: ((usedIds.maxOrNull() ?: 0) + 1)
            usedIds += id
            val now = cur.updated.ifEmpty { isoNow() }
            val post = cur.copy(id = id, title = title, created = cur.created.ifEmpty { now }, updated = now)
            val newSha = try {
                gh.put("posts/$id.md", FrontMatter.serialize(post).toByteArray(), rsha,
                    "${if (rsha == null) "Add" else "Edit"} post $id: $title")
            } catch (e: GitHub.HttpError) {
                if (e.code == 409 || e.code == 422) { again = true; continue } else throw e
            }
            remote[id] = newSha
            store.update { l ->
                l.map { p ->
                    if (p.localId != cur.localId) p else {
                        val same = p.body == cur.body && p.tags == cur.tags && p.attachments == cur.attachments &&
                            p.pinned == cur.pinned && p.archived == cur.archived
                        p.copy(
                            id = id, title = if (same) title else p.title, created = post.created,
                            updated = if (same) now else p.updated, sha = newSha, dirty = !same || p.deleted,
                        )
                    }
                }
            }
            changed = true
        }
        return changed
    }

    private fun writeIndex(gh: GitHub, indexSha: String?) {
        val entries = store.posts.value.filter { it.id != null && !it.deleted && !it.archived }.sortedByDescending { it.id }
        val arr = JSONArray(entries.map { p ->
            val e = JSONObject()
                .put("id", p.id)
                .put("title", p.title.ifEmpty { FrontMatter.splitTitle(p.body).first })
                .put("tags", JSONArray(p.tags))
                .put("excerpt", p.excerpt())
                .put("created", p.created)
                .put("updated", p.updated)
            if (p.pinned) e.put("pinned", true)
            e
        })
        val bytes = (arr.toString(2) + "\n").toByteArray()
        try {
            gh.put("posts/index.json", bytes, indexSha, "Index (app)")
        } catch (e: GitHub.HttpError) {
            if (e.code != 409 && e.code != 422) throw e
            gh.put("posts/index.json", bytes, gh.tree()["posts/index.json"], "Index (app)")
        }
    }
}
