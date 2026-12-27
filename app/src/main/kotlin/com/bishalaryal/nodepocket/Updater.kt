package com.bishalaryal.nodepocket

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.Settings
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlin.concurrent.thread

data class UpdateInfo(
    val version: String,
    val features: List<String>,
    val apkUrl: String,
    val releaseUrl: String,
    /** Exact asset size from GitHub (0 if unknown); verified after download. */
    val apkSize: Long = 0,
    /** GitHub asset digest "sha256:<hex>" if published; verified if present. */
    val apkDigest: String = ""
)

/**
 * Pure, host-testable update-card logic: window sizing, feature parsing,
 * progress formatting. No Android calls, so it can be unit-tested on a JVM.
 *
 * Layout math (v0.3.1 fix): the card window is sized explicitly, never left
 * to content layoutParams. Width = min(92% of screen width, 360dp) so it is
 * a real card on phones and capped on tablets. Height = min(80% of screen
 * height, 560dp) with a floor of 320dp (or the 80% cap if that is smaller,
 * e.g. landscape) so header + scrollable features + fixed footer always fit
 * and buttons can never be pushed off-screen by long release notes.
 */
object UpdateLogic {
    fun cardWidthPx(screenWidthPx: Int, density: Float): Int {
        val cap = (360 * density).toInt()
        return minOf((screenWidthPx * 0.92f).toInt(), cap).coerceAtLeast(1)
    }

    fun cardHeightPx(screenHeightPx: Int, density: Float): Int {
        val cap = minOf((screenHeightPx * 0.80f).toInt(), (560 * density).toInt())
        val floor = minOf((320 * density).toInt(), cap)
        return cap.coerceAtLeast(floor).coerceAtLeast(1)
    }

    fun percent(done: Long, total: Long): Int =
        if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0

    fun formatMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 10) String.format("%.0f MB", mb)
        else String.format("%.1f MB", mb)
    }

    fun progressLine(done: Long, total: Long): String =
        if (total > 0)
            "Downloading… ${percent(done, total)}% · ${formatMb(done)} of ${formatMb(total)}"
        else "Downloading… ${formatMb(done)}"

    private fun cleanMarkdown(s: String): String = s
        .replace(Regex("\\[([^]]+)]\\([^)]*\\)"), "$1") // [text](url) -> text
        .replace("**", "").replace("__", "").replace("`", "")
        .replace(Regex("\\s+"), " ").trim()

    /**
     * Features from GitHub release notes: bullet lines first (wrapped
     * continuation lines are joined onto their bullet), so the card shows
     * whole features, not line fragments. Falls back to paragraphs.
     */
    fun parseFeatures(notes: String): List<String> {
        val bullets = ArrayList<StringBuilder>()
        var inFence = false
        for (raw in notes.lines()) {
            val line = raw.trimEnd()
            val t = line.trim()
            if (t.startsWith("```")) { inFence = !inFence; continue }
            if (inFence) continue
            val bullet = Regex("^[-*+]\\s+(.*)$").find(t)
            when {
                bullet != null -> bullets.add(StringBuilder(bullet.groupValues[1]))
                t.isEmpty() || t.startsWith("#") -> Unit
                // Indented continuation of the previous bullet.
                bullets.isNotEmpty() && (line.startsWith("  ") || line.startsWith("\t")) ->
                    bullets.last().append(' ').append(t)
                else -> Unit
            }
        }
        val fromBullets = bullets.map { cleanMarkdown(it.toString()) }
            .filter { it.isNotEmpty() && !it.startsWith("SHA-256", ignoreCase = true) }
            .take(20)
        if (fromBullets.isNotEmpty()) return fromBullets
        val paragraphs = notes.lines().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("```") }
            .map { cleanMarkdown(it) }
            .filter { it.isNotEmpty() }
            .take(20)
        return paragraphs.ifEmpty { listOf("A new version of NodePocket is ready.") }
    }
}

sealed class UpdateCheck {
    data class Available(val info: UpdateInfo) : UpdateCheck()
    object UpToDate : UpdateCheck()
    object Skipped : UpdateCheck()
    /** Network/GitHub failure: caller should retry sooner, not give up. */
    data class Failed(val reason: String) : UpdateCheck()
}

/**
 * In-app updater against GitHub Releases (arybishal/NodePocket).
 * Background check on open/resume is silent and never blocks offline use.
 * If the repo/release does not exist yet, checks fail gracefully.
 *
 * v0.1.0 lesson (2026-12-27): the installed v0.1.0 did not auto-show the
 * v0.2.0 card. That build only checked in onCreate; with singleTop launch
 * mode, reopening an app whose activity is still alive runs onResume, not
 * onCreate, so no check happened at all. Failures were also silent and
 * never retried. Now: check on resume too (throttled), log every result,
 * retry failures sooner, and prefer the exact APK asset name.
 *
 * v0.3.1 lesson (2026-12-27): the card itself rendered as a narrow
 * one-line pill on Bishal's phone, buttons unreachable. The card set
 * layoutParams on its content view but never sized the Dialog window;
 * a Dialog window does not take its size from content layoutParams, so
 * the window collapsed around the smallest child. MainActivity now sets
 * explicit window width/height (UpdateLogic.cardWidthPx/cardHeightPx).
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
     * Full check result. Never throws. Background checks respect a skipped
     * version; a manual Settings check (force) ignores the skip.
     */
    fun checkDetailed(ctx: Context, force: Boolean = false): UpdateCheck {
        return try {
            val conn = URL(LATEST_API).openConnection() as HttpURLConnection
            conn.connectTimeout = 10000
            conn.readTimeout = 10000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", "NodePocket-Updater")
            val code = conn.responseCode
            if (code != 200) {
                conn.disconnect()
                val reason = if (code == 403 || code == 429)
                    "GitHub rate limit (HTTP $code)" else "GitHub HTTP $code"
                LogStore.add("Update check failed: $reason")
                return UpdateCheck.Failed(reason)
            }
            val body = conn.inputStream.bufferedReader().readText()
            conn.disconnect()
            val json = JSONObject(body)
            val tag = json.optString("tag_name").removePrefix("v")
            if (tag.isEmpty() || !isNewer(tag, currentVersion(ctx))) {
                LogStore.add("Update check: up to date (${currentVersion(ctx)})")
                return UpdateCheck.UpToDate
            }
            if (!force && tag == skippedVersion(ctx)) {
                LogStore.add("Update check: v$tag available but skipped by user")
                return UpdateCheck.Skipped
            }
            // Prefer the exact asset name; only then any .apk asset.
            var apkUrl = ""
            var apkSize = 0L
            var apkDigest = ""
            var fallbackUrl = ""
            var fallbackSize = 0L
            var fallbackDigest = ""
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name")
                    if (name == "NodePocket-v$tag.apk") {
                        apkUrl = a.optString("browser_download_url")
                        apkSize = a.optLong("size")
                        apkDigest = a.optString("digest")
                    } else if (name.endsWith(".apk") && fallbackUrl.isEmpty()) {
                        fallbackUrl = a.optString("browser_download_url")
                        fallbackSize = a.optLong("size")
                        fallbackDigest = a.optString("digest")
                    }
                }
            }
            if (apkUrl.isEmpty()) {
                apkUrl = fallbackUrl; apkSize = fallbackSize; apkDigest = fallbackDigest
            }
            if (apkUrl.isEmpty()) {
                LogStore.add("Update check: v$tag has no APK asset")
                return UpdateCheck.Failed("release has no APK")
            }
            val features = UpdateLogic.parseFeatures(json.optString("body"))
            LogStore.add("Update check: v$tag available")
            UpdateCheck.Available(
                UpdateInfo(tag, features, apkUrl, json.optString("html_url"),
                    apkSize, apkDigest)
            )
        } catch (e: Exception) {
            LogStore.add("Update check failed: ${e.message ?: "no internet"}")
            UpdateCheck.Failed(e.message ?: "no internet")
        }
    }

    /** Returns UpdateInfo if a newer release exists, null otherwise. */
    fun check(ctx: Context, force: Boolean = false): UpdateInfo? =
        (checkDetailed(ctx, force) as? UpdateCheck.Available)?.info

    fun isNewer(remote: String, local: String): Boolean {
        val r = remote.split(".").map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val l = local.split(".").map { it.takeWhile { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }; val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    /** Handle for an in-flight update download; cancel() stops it cleanly. */
    class DownloadHandle {
        @Volatile var cancelled = false
            private set
        fun cancel() { cancelled = true }
    }

    /** True if Android will let this app open the installer (API 26+ gate). */
    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** Settings page where the user allows NodePocket to install updates. */
    fun installPermissionIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    private fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = ins.read(buf)
                if (r < 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Sanity-check a downloaded APK before handing it to the installer:
     * exact GitHub size (if known), SHA-256 digest (if published), and the
     * archive must really be this app at the expected newer version.
     * Returns a plain-language problem, or null if the file is good.
     */
    fun verifyApk(ctx: Context, info: UpdateInfo, apk: File): String? {
        if (!apk.isFile || apk.length() < 100_000)
            return "The downloaded file looks incomplete. Please try again."
        if (info.apkSize > 0 && apk.length() != info.apkSize)
            return "Download size did not match GitHub " +
                "(${UpdateLogic.formatMb(apk.length())} of " +
                "${UpdateLogic.formatMb(info.apkSize)}). Please try again."
        val expected = info.apkDigest.removePrefix("sha256:").trim().lowercase()
        if (expected.length == 64 && sha256Hex(apk) != expected)
            return "Checksum did not match GitHub, so the file was not " +
                "installed. Please try again."
        val archive = try {
            @Suppress("DEPRECATION")
            ctx.packageManager.getPackageArchiveInfo(
                apk.absolutePath, PackageManager.GET_META_DATA)
        } catch (e: Exception) { null }
            ?: return "The downloaded file is not a readable app package."
        if (archive.packageName != ctx.packageName)
            return "The downloaded file is a different app, so it was not installed."
        val archiveVersion = archive.versionName ?: ""
        if (archiveVersion != info.version)
            return "Downloaded version ($archiveVersion) is not the expected " +
                "${info.version}, so it was not installed."
        @Suppress("DEPRECATION")
        val archiveCode = archive.versionCode
        @Suppress("DEPRECATION")
        val currentCode = try {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionCode
        } catch (e: Exception) { 0 }
        if (archiveCode <= currentCode)
            return "The downloaded file is not newer than this version."
        return null
    }

    private fun launchInstaller(ctx: Context, apk: File) {
        val uri = Uri.parse(
            "content://com.bishalaryal.nodepocket.files/updates/${apk.name}")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
    }

    /**
     * Download the APK into cache (progress in bytes, cancellable), verify
     * it, then open the system installer. A previously downloaded, still
     * valid APK is reused, so returning from the install-permission
     * settings page does not re-download. Callbacks run on a worker thread;
     * the caller hops to the UI thread. Exactly one of onInstallerOpened /
     * onNeedPermission / onCancelled / onError fires.
     */
    fun downloadAndInstall(
        ctx: Context, info: UpdateInfo,
        onProgress: (done: Long, total: Long) -> Unit,
        onInstallerOpened: () -> Unit,
        onNeedPermission: () -> Unit,
        onCancelled: () -> Unit,
        onError: (String) -> Unit
    ): DownloadHandle {
        val handle = DownloadHandle()
        thread {
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            val apk = File(dir, "NodePocket-v${info.version}.apk")
            try {
                if (verifyApk(ctx, info, apk) != null) {
                    // Not a valid cached copy: download fresh to a temp file,
                    // so a cancelled/failed download never looks installable.
                    val tmp = File(dir, apk.name + ".part")
                    tmp.delete()
                    val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
                    conn.connectTimeout = 20000
                    conn.readTimeout = 60000
                    conn.instanceFollowRedirects = true
                    conn.setRequestProperty("User-Agent", "NodePocket-Updater")
                    if (conn.responseCode != 200)
                        throw Exception("Download failed (HTTP ${conn.responseCode}). " +
                            "Check your internet and try again.")
                    val total = when {
                        info.apkSize > 0 -> info.apkSize
                        else -> conn.contentLengthLong
                    }
                    var done = 0L
                    onProgress(0, total)
                    conn.inputStream.use { ins ->
                        FileOutputStream(tmp).use { out ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                if (handle.cancelled) break
                                val r = ins.read(buf)
                                if (r < 0) break
                                out.write(buf, 0, r)
                                done += r
                                onProgress(done, total)
                            }
                        }
                    }
                    conn.disconnect()
                    if (handle.cancelled) {
                        tmp.delete()
                        LogStore.add("Update download cancelled by user")
                        onCancelled()
                        return@thread
                    }
                    if (!tmp.renameTo(apk)) {
                        tmp.copyTo(apk, overwrite = true); tmp.delete()
                    }
                    val problem = verifyApk(ctx, info, apk)
                    if (problem != null) {
                        apk.delete()
                        LogStore.add("Update download rejected: $problem")
                        onError(problem)
                        return@thread
                    }
                    onProgress(apk.length(), apk.length())
                } else {
                    LogStore.add("Update APK already downloaded and verified; reusing it")
                    onProgress(apk.length(), apk.length())
                }
                if (!canInstall(ctx)) {
                    LogStore.add("Update ready but install permission not granted yet")
                    onNeedPermission()
                    return@thread
                }
                LogStore.add("Opening installer for NodePocket ${info.version}")
                launchInstaller(ctx, apk)
                onInstallerOpened()
            } catch (e: Exception) {
                if (handle.cancelled) {
                    File(dir, apk.name + ".part").delete()
                    onCancelled()
                } else {
                    LogStore.add("Update download failed: ${e.message}")
                    onError(e.message ?: "Update download failed. Please try again.")
                }
            }
        }
        return handle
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
