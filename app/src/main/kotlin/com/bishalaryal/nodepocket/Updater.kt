package com.bishalaryal.nodepocket

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

data class UpdateInfo(
    val version: String,
    val features: List<String>,
    val apkUrl: String,
    val releaseUrl: String
)

/**
 * In-app updater against GitHub Releases (arybishal/NodePocket).
 * Background check on open is silent and never blocks offline use.
 * If the repo/release does not exist yet, checks fail gracefully.
 */
object Updater {
    const val REPO = "arybishal/NodePocket"
    const val LATEST_API = "https://api.github.com/repos/$REPO/releases/latest"

    fun currentVersion(ctx: Context): String =
        try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "0.1.0" }
        catch (e: Exception) { "0.1.0" }

    fun skipVersion(ctx: Context, version: String) {
        ctx.getSharedPreferences("nodepocket", Context.MODE_PRIVATE).edit()
            .putString("skipped-update", version).apply()
    }

    private fun skippedVersion(ctx: Context): String? =
        ctx.getSharedPreferences("nodepocket", Context.MODE_PRIVATE)
            .getString("skipped-update", null)

    /**
     * Returns UpdateInfo if a newer release exists, null otherwise.
     * Never throws. Background checks respect a skipped version;
     * a manual Settings check (force) ignores the skip.
     */
    fun check(ctx: Context, force: Boolean = false): UpdateInfo? {
        return try {
            val conn = URL(LATEST_API).openConnection() as HttpURLConnection
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "NodePocket-Updater")
            if (conn.responseCode != 200) { conn.disconnect(); return null }
            val body = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            val json = JSONObject(body)
            val tag = json.optString("tag_name").removePrefix("v")
            if (tag.isEmpty() || !isNewer(tag, currentVersion(ctx))) return null
            if (!force && tag == skippedVersion(ctx)) return null
            var apkUrl = ""
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    if (a.optString("name") == "NodePocket-v$tag.apk" ||
                        a.optString("name").endsWith(".apk")) {
                        apkUrl = a.optString("browser_download_url")
                        break
                    }
                }
            }
            if (apkUrl.isEmpty()) return null
            val notes = json.optString("body")
            val features = notes.lines()
                .map { it.trim().removePrefix("-").removePrefix("*").trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("SHA") }
                .take(12)
                .ifEmpty { listOf("A new version of NodePocket is ready.") }
            UpdateInfo(tag, features, apkUrl, json.optString("html_url"))
        } catch (e: Exception) {
            null
        }
    }

    fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split(".").map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val l = local.split(".").map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /** Download the APK into cache and open the system installer. */
    fun downloadAndInstall(
        ctx: Context, info: UpdateInfo,
        onProgress: (Int) -> Unit, onError: (String) -> Unit
    ) {
        thread {
            try {
                val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
                val apk = File(dir, "NodePocket-v${info.version}.apk")
                val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
                conn.connectTimeout = 20000
                conn.readTimeout = 60000
                conn.instanceFollowRedirects = true
                if (conn.responseCode != 200) throw Exception("Download failed (${conn.responseCode})")
                val total = conn.contentLengthLong
                conn.inputStream.use { ins ->
                    FileOutputStream(apk).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val r = ins.read(buf)
                            if (r < 0) break
                            out.write(buf, 0, r)
                            done += r
                            if (total > 0) onProgress((done * 100 / total).toInt())
                        }
                    }
                }
                conn.disconnect()
                val uri = Uri.parse("content://com.bishalaryal.nodepocket.files/updates/${apk.name}")
                val intent = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "application/vnd.android.package-archive")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(intent)
            } catch (e: Exception) {
                onError(e.message ?: "Update download failed")
            }
        }
    }
}

/** Minimal FileProvider (no AndroidX) serving only update APKs from cache. */
class UpdateFileProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun fileFor(uri: Uri): File? {
        val name = uri.lastPathSegment ?: return null
        if (name.contains("/") || name.contains("..") || !name.endsWith(".apk")) return null
        val dir = File(context!!.cacheDir, "updates")
        val f = File(dir, name)
        return if (f.canonicalPath.startsWith(dir.canonicalPath)) f else null
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val f = fileFor(uri) ?: return null
        return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String = "application/vnd.android.package-archive"
    override fun query(uri: Uri, p: Array<out String>?, s: String?, a: Array<out String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<out String>?): Int = 0
}
