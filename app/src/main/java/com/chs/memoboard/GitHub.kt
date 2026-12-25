package com.chs.memoboard

import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** One commit that touched a file. */
data class Version(val id: String, val date: String, val message: String)

/** Minimal GitHub REST client for the memo-board repository. */
class GitHub(private val token: String?) {
    companion object {
        const val OWNER = "drchoi2019"
        const val REPO = "memo-board"
        const val BRANCH = "main"
        const val API = "https://api.github.com/repos/$OWNER/$REPO"
        const val RAW = "https://raw.githubusercontent.com/$OWNER/$REPO/$BRANCH/"
    }

    class HttpError(val code: Int, msg: String) : IOException("GitHub $code: $msg")

    private fun request(method: String, url: String, body: JSONObject? = null, accept: String = "application/vnd.github+json"): ByteArray {
        val c = URL(url).openConnection() as HttpURLConnection
        try {
            c.requestMethod = method
            c.connectTimeout = 15_000
            c.readTimeout = 30_000
            c.useCaches = false
            c.setRequestProperty("Accept", accept)
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val code = c.responseCode
            if (code !in 200..299) {
                val text = c.errorStream?.use { String(it.readBytes()) } ?: ""
                val msg = runCatching { JSONObject(text).optString("message") }.getOrNull()?.ifEmpty { null } ?: text.take(200)
                throw HttpError(code, msg)
            }
            return c.inputStream.use { it.readBytes() }
        } finally {
            c.disconnect()
        }
    }

    private fun json(method: String, url: String, body: JSONObject? = null) = JSONObject(String(request(method, url, body)))

    private fun jsonArray(url: String) = JSONArray(String(request("GET", url)))

    fun canPush(): Boolean = json("GET", API).optJSONObject("permissions")?.optBoolean("push") == true

    /** Every file on the branch: path → blob sha. One call. */
    fun tree(): Map<String, String> {
        val arr = json("GET", "$API/git/trees/$BRANCH?recursive=1").getJSONArray("tree")
        val out = HashMap<String, String>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (o.optString("type") == "blob") out[o.getString("path")] = o.getString("sha")
        }
        return out
    }

    fun readBlob(sha: String): String =
        String(Base64.decode(json("GET", "$API/git/blobs/$sha").getString("content"), Base64.DEFAULT))

    /** A file as it is on the branch now (sha, text), or null if it does not exist. */
    fun file(path: String): Pair<String, String>? = try {
        val o = json("GET", "$API/contents/$path?ref=$BRANCH")
        o.getString("sha") to String(Base64.decode(o.optString("content"), Base64.DEFAULT))
    } catch (e: HttpError) {
        if (e.code == 404) null else throw e
    }

    /** Create or replace a file; returns the new blob sha. */
    fun put(path: String, bytes: ByteArray, sha: String?, message: String): String {
        val body = JSONObject()
            .put("message", message)
            .put("content", Base64.encodeToString(bytes, Base64.NO_WRAP))
            .put("branch", BRANCH)
        if (sha != null) body.put("sha", sha)
        return json("PUT", "$API/contents/$path", body).getJSONObject("content").getString("sha")
    }

    fun delete(path: String, sha: String, message: String) {
        request("DELETE", "$API/contents/$path", JSONObject().put("message", message).put("sha", sha).put("branch", BRANCH))
    }

    /** Raw file bytes (attachments, or a file as it was in commit [ref]). Works without a token: the repository is public. */
    fun download(path: String, ref: String = BRANCH): ByteArray =
        if (token != null) request("GET", "$API/contents/$path?ref=$ref", accept = "application/vnd.github.raw+json")
        else request("GET", "https://raw.githubusercontent.com/$OWNER/$REPO/$ref/$path", accept = "*/*")

    /** Commits that touched a file, newest first. */
    fun commits(path: String): List<Version> {
        val arr = jsonArray("$API/commits?path=$path&sha=$BRANCH&per_page=100")
        return (0 until arr.length()).mapNotNull { i ->
            val c = arr.optJSONObject(i) ?: return@mapNotNull null
            val commit = c.optJSONObject("commit") ?: return@mapNotNull null
            val who = commit.optJSONObject("committer") ?: commit.optJSONObject("author")
            Version(
                id = c.optString("sha"),
                date = who?.optString("date") ?: "",
                message = commit.optString("message").substringBefore('\n'),
            )
        }
    }
}
