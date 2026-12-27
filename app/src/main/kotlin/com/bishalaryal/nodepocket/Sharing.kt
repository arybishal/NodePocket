package com.bishalaryal.nodepocket

import android.content.Context
import android.system.Os
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

enum class ShareState { IDLE, DOWNLOADING, STARTING, SHARING, ERROR }

/**
 * A public-link tunnel provider. The relay is a free third-party service
 * (zero budget = we run no server), so the provider sits behind this small
 * interface: swapping relays later is a small change, not a rewrite.
 */
interface TunnelProvider {
    val displayName: String
    /** True when the tunnel tool is already on the phone and verified. */
    fun isToolReady(ctx: Context): Boolean
    /** Human size of the one-time tool download, e.g. "38 MB". */
    fun toolDownloadSize(): String
    /** Download + verify the tool. Throws PlainError with plain words. */
    fun downloadTool(ctx: Context, onProgress: (Int) -> Unit, isCancelled: () -> Boolean)
    /**
     * Start the tunnel to 127.0.0.1:[guardPort]. [protocol] is null for the
     * provider default or a fallback name ("http2"). Output lines go to
     * [onLine]; the public link is found with [parseLink].
     */
    fun start(ctx: Context, guardPort: Int, protocol: String?,
              onLine: (String) -> Unit): java.lang.Process
    fun parseLink(line: String): String?
}

/**
 * Cloudflare Quick Tunnel: free, no account, no domain, no open router
 * port. The link is random, changes every start, and has no uptime
 * guarantee — testing/demo use, never production hosting. cloudflared is
 * Apache-2.0 (see THIRD_PARTY_NOTICES.md); the binary is downloaded on
 * demand from Cloudflare's official GitHub release, pinned + SHA-256
 * verified, and run inside the PRoot guest where /etc/resolv.conf exists.
 */
object CloudflareQuickTunnel : TunnelProvider {
    override val displayName = "Cloudflare Quick Tunnel (free)"
    const val VERSION = "2026.12.2"
    const val URL =
        "https://github.com/cloudflare/cloudflared/releases/download/$VERSION/cloudflared-linux-arm64"
    const val SHA256 =
        "4dcab96c353485a9b7f3919c2762f2875560553469460c821a696b6f16e2d947"
    const val SIZE_BYTES = 38129246L

    private val linkRegex = Regex("https://[a-z0-9][a-z0-9-]*\\.trycloudflare\\.com")

    override fun toolDownloadSize(): String = "${SIZE_BYTES / (1024 * 1024)} MB"

    /** Guest path /usr/local/bin/cloudflared, written host-side into rootfs. */
    fun toolFile(ctx: Context) = File(Runtime.rootfs(ctx), "usr/local/bin/cloudflared")

    override fun isToolReady(ctx: Context): Boolean {
        val f = toolFile(ctx)
        return f.exists() && f.length() == SIZE_BYTES && Runtime.sha256(f) == SHA256
    }

    override fun downloadTool(
        ctx: Context, onProgress: (Int) -> Unit, isCancelled: () -> Boolean
    ) {
        if (Runtime.freeBytes(ctx) < 120L * 1024 * 1024) {
            throw PlainError(
                "Not enough free space",
                "The sharing tool needs about 40 MB. Free some space and try again.",
                "Retry"
            )
        }
        val dest = toolFile(ctx)
        dest.parentFile?.mkdirs()
        val part = File(dest.parentFile, "cloudflared.part")
        var existing = if (part.exists() && part.length() < SIZE_BYTES) part.length() else 0L
        if (existing == 0L && part.exists()) part.delete()
        val conn = URL(URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "NodePocket")
        if (existing > 0) conn.setRequestProperty("Range", "bytes=$existing-")
        try {
            val code = conn.responseCode
            if (code != 200 && code != 206) {
                throw PlainError(
                    "Download failed",
                    "GitHub answered with error $code while downloading the sharing " +
                        "tool. Check your internet and try again.",
                    "Retry"
                )
            }
            if (code == 200) existing = 0
            conn.inputStream.use { ins ->
                FileOutputStream(part, existing > 0).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = existing
                    while (true) {
                        if (isCancelled()) throw PlainError(
                            "Download cancelled",
                            "The sharing tool download was cancelled. Nothing was installed.",
                            "Retry"
                        )
                        val r = ins.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        done += r
                        onProgress((done * 100 / SIZE_BYTES).toInt().coerceIn(0, 100))
                    }
                }
            }
        } catch (e: PlainError) {
            throw e
        } catch (e: Exception) {
            throw PlainError(
                "No internet connection",
                "Downloading the sharing tool needs internet. Connect and try " +
                    "again — the download resumes where it stopped.",
                "Retry"
            )
        } finally {
            conn.disconnect()
        }
        if (part.length() != SIZE_BYTES || Runtime.sha256(part) != SHA256) {
            part.delete()
            throw PlainError(
                "Download check failed",
                "The sharing tool download does not match the official checksum, " +
                    "so it was deleted. Try again on a stable connection.",
                "Retry"
            )
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) {
            throw PlainError("Download failed", "Could not save the sharing tool. Try again.", "Retry")
        }
        try { Os.chmod(dest.absolutePath, 0b111101101) } catch (e: Exception) {} // 0755
        LogStore.add("Sharing tool ready: cloudflared $VERSION (checksum verified)")
    }

    override fun start(
        ctx: Context, guardPort: Int, protocol: String?,
        onLine: (String) -> Unit
    ): java.lang.Process {
        // Empty config + fresh HOME: no inherited named-tunnel config, ever.
        val proto = if (protocol == null) "" else " --protocol $protocol"
        val cmd = "mkdir -p /tmp/np-share-home && " +
            "HOME=/tmp/np-share-home /usr/local/bin/cloudflared tunnel " +
            "--config /dev/null --no-autoupdate$proto " +
            "--url http://127.0.0.1:$guardPort"
        LogStore.add("Starting public link tunnel (${protocol ?: "default protocol"})…")
        val proc = Runtime.startGuestProcess(ctx, cmd)
        thread(name = "tunnel-log") {
            try {
                BufferedReader(InputStreamReader(proc.inputStream)).forEachLine {
                    LogStore.add(it)
                    onLine(it)
                }
            } catch (e: Exception) { /* process ended */ }
        }
        return proc
    }

    override fun parseLink(line: String): String? = linkRegex.find(line)?.value
}

/**
 * Owns public sharing state: guard proxy + tunnel process, tied to the
 * running server. Never auto-shares; only an explicit tap starts it.
 * Stopping the server stops sharing. Dead tunnel = truthful error state,
 * never a fake live link.
 */
object Sharing {
    val provider: TunnelProvider = CloudflareQuickTunnel

    @Volatile var state = ShareState.IDLE
    @Volatile var link: String? = null
    @Volatile var projectId: String? = null
    @Volatile var error: PlainError? = null
    @Volatile var statusNote: String? = null
    @Volatile var passwordProtected = false
    @Volatile var downloadPct = 0

    private var guard: GuardProxy? = null
    private var tunnelProcess: java.lang.Process? = null
    private var tunnelPid = -1
    @Volatile private var cancelRequested = false
    @Volatile private var generation = 0
    private var lastNotifyMs = 0L

    val visitorCount: Int get() = guard?.requestCount ?: 0
    val visitorLog: List<String> get() = guard?.visitorLog?.toList() ?: emptyList()

    private fun notifyChanged(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotifyMs < 1000) return
        lastNotifyMs = now
        Runtime.onStateChanged?.invoke()
    }

    fun isSharingProject(id: String): Boolean =
        projectId == id && (state == ShareState.SHARING ||
            state == ShareState.STARTING || state == ShareState.DOWNLOADING)

    /**
     * Start sharing the running server. Downloads the tool first if needed.
     * Runs on a background thread; state changes notify the UI.
     */
    fun start(ctx: Context, project: Project, password: String?) {
        if (state == ShareState.DOWNLOADING || state == ShareState.STARTING ||
            state == ShareState.SHARING
        ) return
        if (Runtime.serverState != ServerState.RUNNING ||
            Runtime.serverProjectId != project.id
        ) {
            error = PlainError(
                "Server is not running",
                "Run the server first, then share it publicly.",
                null
            )
            state = ShareState.ERROR
            notifyChanged(force = true)
            return
        }
        val gen = ++generation
        cancelRequested = false
        error = null
        link = null
        statusNote = null
        projectId = project.id
        passwordProtected = !password.isNullOrEmpty()
        state = if (provider.isToolReady(ctx)) ShareState.STARTING else ShareState.DOWNLOADING
        downloadPct = 0
        notifyChanged(force = true)

        thread(name = "sharing-start") {
            try {
                if (!provider.isToolReady(ctx)) {
                    statusNote = "Downloading the sharing tool " +
                        "(${provider.toolDownloadSize()}, one time)…"
                    notifyChanged(force = true)
                    provider.downloadTool(ctx,
                        onProgress = { pct ->
                            downloadPct = pct
                            notifyChanged()
                        },
                        isCancelled = { cancelRequested || gen != generation })
                    if (gen != generation) return@thread
                    state = ShareState.STARTING
                    downloadPct = 100
                    notifyChanged(force = true)
                }
                startTunnel(ctx, project, password, gen)
            } catch (e: PlainError) {
                if (gen == generation) {
                    cleanupProcesses()
                    error = e
                    state = if (cancelRequested) ShareState.IDLE else ShareState.ERROR
                    statusNote = null
                    notifyChanged(force = true)
                }
            } catch (e: Exception) {
                if (gen == generation) {
                    cleanupProcesses()
                    error = PlainError(
                        "Sharing failed",
                        e.message ?: "Unknown error. The log may show more.",
                        "View logs"
                    )
                    state = ShareState.ERROR
                    statusNote = null
                    notifyChanged(force = true)
                }
            }
        }
    }

    private fun startTunnel(ctx: Context, project: Project, password: String?, gen: Int) {
        // Guard first: tunnel only ever points at the guard, never the app.
        val g = GuardProxy(Runtime.serverPort, password?.ifEmpty { null }) {
            notifyChanged() // visitor arrived (throttled)
        }
        val guardPort = g.start()
        guard = g

        var protocol: String? = null
        var attempt = 0
        while (true) {
            attempt++
            statusNote = if (attempt == 1) "Creating your public link…"
            else "First try did not connect. Retrying with the http2 protocol…"
            notifyChanged(force = true)

            val found = java.util.concurrent.atomic.AtomicReference<String?>(null)
            val proc = provider.start(ctx, guardPort, protocol) { line ->
                provider.parseLink(line)?.let { found.compareAndSet(null, it) }
            }
            tunnelProcess = proc
            tunnelPid = Runtime.pidOf(proc)

            val deadline = System.currentTimeMillis() + 30000
            while (System.currentTimeMillis() < deadline) {
                if (gen != generation || cancelRequested) {
                    killTunnel()
                    return
                }
                if (found.get() != null) break
                if (!proc.isAlive) break
                Thread.sleep(250)
            }
            val url = found.get()
            if (url != null && proc.isAlive) {
                link = url
                state = ShareState.SHARING
                statusNote = if (attempt > 1)
                    "Connected with the http2 protocol (your network blocked the first try)."
                else null
                LogStore.add("Public link is live: $url")
                notifyChanged(force = true)
                watchTunnel(proc, gen)
                return
            }
            // Failed attempt: kill and maybe retry once with http2.
            killTunnel()
            if (attempt == 1 && gen == generation && !cancelRequested) {
                protocol = "http2"
                continue
            }
            cleanupProcesses()
            if (gen == generation && !cancelRequested) {
                error = PlainError(
                    "Could not create a public link",
                    "The free tunnel service did not answer within 30 seconds " +
                        "(tried twice). This is usually no internet, or a network " +
                        "that blocks tunnels. Your website still works in Preview. " +
                        "Check your connection and try again; the log has the detail.",
                    "View logs"
                )
                state = ShareState.ERROR
                statusNote = null
                notifyChanged(force = true)
            }
            return
        }
    }

    /** If the tunnel dies while sharing, say so plainly and drop the link. */
    private fun watchTunnel(proc: java.lang.Process, gen: Int) {
        thread(name = "tunnel-watch") {
            try { proc.waitFor() } catch (e: Exception) {}
            if (gen == generation && state == ShareState.SHARING) {
                link = null
                cleanupGuard()
                error = PlainError(
                    "Public link stopped",
                    "The tunnel connection ended (internet change or the free " +
                        "service dropped it). Your server is still running — " +
                        "tap Share publicly to get a new link.",
                    "View logs"
                )
                state = ShareState.ERROR
                statusNote = null
                LogStore.add("Public link tunnel ended")
                notifyChanged(force = true)
            }
        }
    }

    fun cancelDownload() {
        cancelRequested = true
    }

    /** Stop sharing only; the server keeps running. */
    fun stop() {
        generation++
        cancelRequested = true
        killTunnel()
        guard?.stop()
        guard = null
        link = null
        error = null
        statusNote = null
        state = ShareState.IDLE
        LogStore.add("Public sharing stopped")
        notifyChanged(force = true)
    }

    /** Called when the server stops/dies: sharing must not outlive it. */
    fun onServerStopped() {
        if (state == ShareState.IDLE) return
        generation++
        cancelRequested = true
        killTunnel()
        guard?.closeNow()
        guard = null
        link = null
        statusNote = null
        state = ShareState.IDLE
        notifyChanged(force = true)
    }

    /** On reopen: never show a dead tunnel as live. */
    fun reconcile() {
        if (state == ShareState.SHARING &&
            (tunnelProcess == null || !tunnelProcess!!.isAlive ||
                Runtime.serverState != ServerState.RUNNING)
        ) {
            onServerStopped()
            error = PlainError(
                "Public link stopped",
                "Sharing is not running anymore. Tap Share publicly to get a new link.",
                null
            )
            state = ShareState.ERROR
            notifyChanged(force = true)
        }
    }

    private fun killTunnel() {
        val pid = tunnelPid
        if (pid > 0) thread { Runtime.killTree(pid) }
        try { tunnelProcess?.destroy() } catch (e: Exception) {}
        tunnelProcess = null
        tunnelPid = -1
    }

    private fun cleanupGuard() {
        guard?.closeNow()
        guard = null
    }

    private fun cleanupProcesses() {
        killTunnel()
        cleanupGuard()
        link = null
    }
}
