package com.chs.memoboard

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.math.roundToInt

fun isoNow(): String = Instant.now().truncatedTo(ChronoUnit.MILLIS).toString()

/** A note only the owner writes under a post. Kept in comments/{id}.json, not in the post file. */
data class Comment(val id: String, val text: String, val created: String) {
    fun toJson(): JSONObject = JSONObject().put("id", id).put("text", text).put("created", created)

    companion object {
        fun fromJson(j: JSONObject) = Comment(j.optString("id"), j.optString("text"), j.optString("created"))

        /** The contents of comments/{id}.json. */
        fun listFrom(text: String): List<Comment> = runCatching {
            val a = JSONArray(text)
            List(a.length()) { fromJson(a.getJSONObject(it)) }
        }.getOrDefault(emptyList())

        fun listToJson(list: List<Comment>): String = JSONArray(list.map { it.toJson() }).toString(2) + "\n"
    }
}

/** Characters and 200-character sheets, the counts the Mac app shows. */
fun textCount(text: String): Pair<Int, Int> {
    val n = text.replace("\r\n", "\n").length
    return n to (n + 199) / 200
}

/** One memo. [localId] is the phone's key; [id] is the number on GitHub (posts/{id}.md), null until first upload. */
data class Post(
    val localId: String,
    val id: Int? = null,
    val title: String = "",
    val tags: List<String> = emptyList(),
    val attachments: List<String> = emptyList(),
    val pinned: Boolean = false,  // shown first in the list, like a notice
    val archived: Boolean = false, // moved to archive; deleting again removes it permanently
    val body: String = "",
    val created: String = "",
    val updated: String = "",
    val sha: String? = null,      // blob sha of posts/{id}.md as last synced
    val dirty: Boolean = false,   // changed on this phone, not yet on GitHub
    val deleted: Boolean = false, // deleted on this phone, not yet on GitHub
    val comments: List<Comment> = emptyList(),
    val commentsSha: String? = null,
    val commentsDirty: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("localId", localId)
        .put("id", id ?: JSONObject.NULL)
        .put("title", title)
        .put("tags", JSONArray(tags))
        .put("attachments", JSONArray(attachments))
        .put("pinned", pinned)
        .put("archived", archived)
        .put("body", body)
        .put("created", created)
        .put("updated", updated)
        .put("sha", sha ?: JSONObject.NULL)
        .put("dirty", dirty)
        .put("deleted", deleted)
        .put("comments", JSONArray(comments.map { it.toJson() }))
        .put("commentsSha", commentsSha ?: JSONObject.NULL)
        .put("commentsDirty", commentsDirty)

    companion object {
        fun fromJson(j: JSONObject) = Post(
            localId = j.getString("localId"),
            id = if (j.isNull("id")) null else j.getInt("id"),
            title = j.optString("title"),
            tags = j.optJSONArray("tags").strings(),
            attachments = j.optJSONArray("attachments").strings(),
            pinned = j.optBoolean("pinned"),
            archived = j.optBoolean("archived"),
            body = j.optString("body"),
            created = j.optString("created"),
            updated = j.optString("updated"),
            sha = if (j.isNull("sha")) null else j.optString("sha"),
            dirty = j.optBoolean("dirty"),
            deleted = j.optBoolean("deleted"),
            comments = j.optJSONArray("comments").let { a ->
                if (a == null) emptyList() else List(a.length()) { Comment.fromJson(a.getJSONObject(it)) }
            },
            commentsSha = if (j.isNull("commentsSha")) null else j.optString("commentsSha"),
            commentsDirty = j.optBoolean("commentsDirty"),
        )
    }
}

fun JSONArray?.strings(): List<String> = if (this == null) emptyList() else List(length()) { getString(it) }

/** Text under the title. Older posts kept the title apart, so only drop the first line when it is the title. */
fun Post.rest(): String {
    val (first, rest) = FrontMatter.splitTitle(body)
    return if (first.isNotEmpty() && first == title.trim()) rest else body
}

/** What the editor shows: the whole text, first line = title. */
fun Post.editorText(): String =
    if (title.isNotBlank() && FrontMatter.splitTitle(body).first != title.trim()) "$title\n\n$body" else body

fun Post.excerpt(): String = FrontMatter.excerpt(rest())

/** Same file format the web board reads and writes. */
object FrontMatter {
    data class Parsed(
        val title: String,
        val tags: List<String>,
        val attachments: List<String>,
        val pinned: Boolean,
        val archived: Boolean,
        val created: String,
        val updated: String,
        val body: String,
    )

    private val block = Regex("^---\\n([\\s\\S]*?)\\n---\\n?\\n?([\\s\\S]*)$")

    fun serialize(p: Post): String = buildString {
        append("---\n")
        append("title: ").append(JSONObject.quote(p.title)).append('\n')
        append("tags: ").append(JSONArray(p.tags).toString()).append('\n')
        if (p.attachments.isNotEmpty()) append("attachments: ").append(JSONArray(p.attachments).toString()).append('\n')
        if (p.pinned) append("pinned: true\n")
        if (p.archived) append("archived: true\n")
        append("created: ").append(p.created).append('\n')
        append("updated: ").append(p.updated).append('\n')
        append("---\n\n")
        append(p.body)
    }

    fun parse(raw: String): Parsed {
        val text = raw.replace("\r\n", "\n")
        val m = block.find(text) ?: return Parsed("", emptyList(), emptyList(), false, false, "", "", text)
        val meta = HashMap<String, String>()
        for (line in m.groupValues[1].split('\n')) {
            val i = line.indexOf(':')
            if (i < 0) continue
            meta[line.substring(0, i).trim()] = line.substring(i + 1).trim()
        }
        fun str(k: String): String {
            val v = meta[k] ?: return ""
            return if (v.startsWith("\"")) runCatching { JSONArray("[$v]").getString(0) }.getOrDefault(v) else v
        }
        fun list(k: String): List<String> {
            val v = meta[k] ?: return emptyList()
            return if (v.startsWith("[")) runCatching { JSONArray(v).strings() }.getOrDefault(emptyList()) else emptyList()
        }
        return Parsed(str("title"), list("tags"), list("attachments"), str("pinned") == "true",
            str("archived") == "true", str("created"), str("updated"), m.groupValues[2])
    }

    /** First non-empty line (the title) and the text after it. */
    fun splitTitle(text: String): Pair<String, String> {
        val lines = text.replace("\r\n", "\n").split('\n')
        val i = lines.indexOfFirst { it.isNotBlank() }
        if (i < 0) return "" to ""
        val rest = lines.drop(i + 1).joinToString("\n").replaceFirst(Regex("^\\s*\\n"), "")
        return lines[i].trim().take(100) to rest
    }

    fun excerpt(body: String): String = body
        .replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), " ")
        .replace(Regex("[#>*_`~\\[\\]()!-]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()
        .take(120)
}

/** Display settings, kept per device. */
class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    var fontSize by mutableFloatStateOf(sp.getFloat("fs", 18f))
        private set
    var lineHeight by mutableFloatStateOf(sp.getFloat("lh", 2f))
        private set
    var dark by mutableStateOf(sp.getBoolean("dark", false))
        private set
    var margin by mutableFloatStateOf(sp.getFloat("margin", 20f))   // side margin in dp
        private set
    var menuBottom by mutableStateOf(sp.getBoolean("menuBottom", false))
        private set
    var sortKey by mutableStateOf(sp.getString("sortKey", "updated") ?: "updated")   // "updated" or "title"
        private set
    var sortAsc by mutableStateOf(sp.getBoolean("sortAsc", false))
        private set

    /** The id of an AI voice for reading aloud, or empty for the phone's own. */
    var voice by mutableStateOf(sp.getString("voice", "") ?: "")
        private set

    fun setFont(v: Float) { fontSize = v.coerceIn(14f, 26f); sp.edit().putFloat("fs", fontSize).apply() }
    fun setLine(v: Float) { lineHeight = ((v * 10).roundToInt() / 10f).coerceIn(1.4f, 2.8f); sp.edit().putFloat("lh", lineHeight).apply() }
    fun useDark(v: Boolean) { dark = v; sp.edit().putBoolean("dark", v).apply() }
    fun changeMargin(v: Float) { margin = v.coerceIn(0f, 48f); sp.edit().putFloat("margin", margin).apply() }
    fun useMenuBottom(v: Boolean) { menuBottom = v; sp.edit().putBoolean("menuBottom", v).apply() }

    fun useVoice(v: String) { voice = v; sp.edit().putString("voice", v).apply() }

    /** Picking the key already in use flips the direction, like the Mac app. */
    fun sortBy(key: String) {
        if (sortKey == key) sortAsc = !sortAsc else { sortKey = key; sortAsc = key == "title" }
        sp.edit().putString("sortKey", sortKey).putBoolean("sortAsc", sortAsc).apply()
    }
}

/** GitHub token and Gemini key, encrypted with a key that never leaves the Android Keystore. */
object TokenStore {
    private const val ALIAS = "memoboard_token_key"
    private const val PREF = "token"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build()
        )
        return gen.generateKey()
    }

    fun save(ctx: Context, token: String?, name: String = PREF) {
        val sp = ctx.getSharedPreferences("secure", Context.MODE_PRIVATE)
        if (token.isNullOrBlank()) { sp.edit().remove(name).apply(); return }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val out = c.iv + c.doFinal(token.toByteArray())
        sp.edit().putString(name, Base64.encodeToString(out, Base64.NO_WRAP)).apply()
    }

    fun load(ctx: Context, name: String = PREF): String? {
        val s = ctx.getSharedPreferences("secure", Context.MODE_PRIVATE).getString(name, null) ?: return null
        return runCatching {
            val all = Base64.decode(s, Base64.NO_WRAP)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, all, 0, 12))
            String(c.doFinal(all, 12, all.size - 12))
        }.getOrNull()
    }
}
