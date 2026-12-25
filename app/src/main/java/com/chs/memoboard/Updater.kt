package com.chs.memoboard

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** In-app updates from GitHub Releases, like the Mac app: the latest release's tag (e.g. v0.2) is compared
 *  with versionName, and its MemoBoard.apk asset is handed to the system installer. */
object Updater {
    const val REPO = "drchoi2019/memo-board-android"
    const val ASSET = "MemoBoard.apk"

    data class Release(val version: String, val notes: String, val url: String)

    fun currentVersion(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    /** true if a is newer than b, comparing dot-separated numbers. */
    fun isNewer(a: String, b: String): Boolean {
        val x = a.split('.').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val l = x.getOrElse(i) { 0 }
            val r = y.getOrElse(i) { 0 }
            if (l != r) return l > r
        }
        return false
    }

    private fun open(url: String, accept: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 60_000
            useCaches = false
            setRequestProperty("Accept", accept)
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }

    /** Call off the main thread. */
    fun latest(): Release {
        val c = open("https://api.github.com/repos/$REPO/releases/latest", "application/vnd.github+json")
        try {
            val code = c.responseCode
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.use { String(it.readBytes()) } ?: ""
            val obj = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            if (code !in 200..299) throw GitHub.HttpError(code, obj.optString("message").ifEmpty { "No release found" })
            val tag = obj.optString("tag_name").trimStart('v', 'V')
            val assets = obj.optJSONArray("assets")
            val url = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }
                .firstOrNull { it.optString("name") == ASSET }?.optString("browser_download_url")
                ?: throw IllegalStateException("Release $tag has no $ASSET")
            return Release(tag, obj.optString("body"), url)
        } finally {
            c.disconnect()
        }
    }

    /** Downloads the APK into the cache. Call off the main thread. */
    fun download(ctx: Context, rel: Release, progress: (Int) -> Unit): File {
        val dir = File(ctx.cacheDir, "update").apply { deleteRecursively(); mkdirs() }
        val out = File(dir, ASSET)
        var url = rel.url
        repeat(5) {
            val c = open(url, "application/octet-stream")
            c.instanceFollowRedirects = false
            try {
                val code = c.responseCode
                if (code in 300..399) { url = c.getHeaderField("Location") ?: throw IllegalStateException("Bad redirect"); return@repeat }
                if (code !in 200..299) throw GitHub.HttpError(code, "Download failed")
                val total = c.contentLengthLong
                c.inputStream.use { input ->
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var last = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            done += n
                            val pct = if (total > 0) (done * 100 / total).toInt() else -1
                            if (pct != last) { last = pct; if (pct >= 0) progress(pct) }
                        }
                    }
                }
                return out
            } finally {
                c.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    /** false when the user still has to allow installs from this app; the settings page is opened instead. */
    fun install(ctx: Context, apk: File): Boolean {
        if (!ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return false
        }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }
}
