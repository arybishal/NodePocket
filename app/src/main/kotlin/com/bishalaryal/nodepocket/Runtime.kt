package com.bishalaryal.nodepocket

import android.content.Context
import android.os.Process as AndroidProcess
import android.os.StatFs
import android.system.Os
import android.system.OsConstants
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.thread

/** Plain-language error shown to the user, with the next action. */
class PlainError(val title: String, val detail: String, val action: String? = null) :
    Exception("$title — $detail")

/** In-memory + file-backed log ring buffer shared by setup/install/server. */
object LogStore {
    private val lines = CopyOnWriteArrayList<String>()
    @Volatile var listener: (() -> Unit)? = null
    private var logFile: File? = null

    fun init(ctx: Context) {
        logFile = File(ctx.filesDir, "nodepocket.log")
        if (lines.isEmpty() && logFile?.exists() == true) {
            try {
                val saved = logFile!!.readLines().takeLast(500)
                lines.addAll(saved)
            } catch (e: Exception) { /* ignore */ }
        }
    }

    fun add(line: String) {
        val clean = line.replace(Regex("\u001B\\[[0-9;]*m"), "").trimEnd()
        if (clean.isEmpty()) return
        lines.add(clean)
        while (lines.size > 2000) lines.removeAt(0)
        try { logFile?.appendText(clean + "\n") } catch (e: Exception) { /* ignore */ }
        listener?.invoke()
    }

    fun text(): String = lines.joinToString("\n")
    fun lastLines(n: Int): List<String> = lines.takeLast(n)
    fun clear() {
        lines.clear()
        try { logFile?.writeText("") } catch (e: Exception) { /* ignore */ }
        listener?.invoke()
    }
}

enum class ServerState { STOPPED, STARTING, RUNNING, ERROR }

/**
 * Owns the PRoot + Alpine environment, setup, npm install and the server
 * process. All guest commands run through the bundled PRoot binary in
 * nativeLibraryDir. PRoot is a compatibility layer, NOT a security sandbox:
 * guest code runs with this app's UID and permissions.
 */
object Runtime {
    // Pinned Alpine release. Hash verified at build time from the official
    // .sha256 file on dl-cdn.alpinelinux.org (2026-12-27).
    const val ALPINE_VERSION = "3.24.4"
    const val ALPINE_URL =
        "https://dl-cdn.alpinelinux.org/alpine/v3.24/releases/aarch64/alpine-minirootfs-3.24.4-aarch64.tar.gz"
    const val ALPINE_SHA256 =
        "4b14c18f7e90a063b61462ea1462a5732c154bf6adad594974fe6487cd98a8de"
    const val MIN_FREE_BYTES = 500L * 1024 * 1024

    @Volatile var setupRunning = false
    @Volatile var installRunning = false
    @Volatile var serverState = ServerState.STOPPED
    @Volatile var serverPort = 0
    @Volatile var serverError: PlainError? = null
    @Volatile var serverProjectId: String? = null
    @Volatile var serverProjectName: String? = null
    @Volatile var installProjectId: String? = null
    @Volatile var onStateChanged: (() -> Unit)? = null

    private var serverProcess: java.lang.Process? = null
    private var serverPid = -1

    fun rootfs(ctx: Context) = File(ctx.filesDir, "rootfs")
    fun projectDir(ctx: Context) = File(ctx.filesDir, "projects/express-website")
    fun stateDir(ctx: Context) = File(ctx.filesDir, "state").apply { mkdirs() }
    private fun marker(ctx: Context, name: String) = File(stateDir(ctx), name)

    fun isSetupDone(ctx: Context): Boolean =
        marker(ctx, "setup-done").exists() && File(rootfs(ctx), "usr/bin/node").exists()

    fun nodeVersion(ctx: Context): String? =
        marker(ctx, "node-version").takeIf { it.exists() }?.readText()?.trim()
    fun npmVersion(ctx: Context): String? =
        marker(ctx, "npm-version").takeIf { it.exists() }?.readText()?.trim()
    fun projectExists(ctx: Context): Boolean = File(projectDir(ctx), "package.json").exists()
    fun packagesInstalled(ctx: Context): Boolean =
        File(projectDir(ctx), "node_modules/express/package.json").exists()

    fun freeBytes(ctx: Context): Long =
        StatFs(ctx.filesDir.absolutePath).availableBytes

    fun dirSize(f: File): Long {
        if (!f.exists()) return 0
        if (f.isFile) return f.length()
        var total = 0L
        f.walkTopDown().forEach { if (it.isFile) total += it.length() }
        return total
    }

    // ---------------------------------------------------------------- PRoot

    private fun prootCommand(
        ctx: Context, guestCmd: String, workDir: String,
        extraEnv: Map<String, String> = emptyMap(), bindDir: File? = null
    ): ProcessBuilder {
        val nativeDir = ctx.applicationInfo.nativeLibraryDir
        val args = ArrayList<String>()
        args += "$nativeDir/libproot.so"
        args += "--link2symlink"
        args += "-0" // fake root inside the guest
        args += "-r"; args += rootfs(ctx).absolutePath
        args += "-b"; args += "/dev"
        args += "-b"; args += "/proc"
        args += "-b"; args += "/sys"
        if (bindDir != null && bindDir.exists()) {
            args += "-b"; args += "${bindDir.absolutePath}:/root/project"
        }
        args += "-w"; args += workDir
        args += "/usr/bin/env"; args += "-i"
        args += "HOME=/root"
        args += "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
        args += "TERM=xterm"
        args += "LANG=C.UTF-8"
        for ((k, v) in extraEnv) args += "$k=$v"
        args += "/bin/sh"; args += "-lc"; args += guestCmd

        val pb = ProcessBuilder(args)
        val env = pb.environment()
        env.clear() // never leak LD_PRELOAD/CLASSPATH etc. into PRoot
        env["PROOT_LOADER"] = "$nativeDir/libprootloader.so"
        val tmp = File(ctx.filesDir, "tmp").apply { mkdirs() }
        env["PROOT_TMP_DIR"] = tmp.absolutePath
        env["LD_LIBRARY_PATH"] = nativeDir
        // Seccomp acceleration breaks on some Android kernels; ptrace-only is
        // slower but far more compatible.
        env["PROOT_NO_SECCOMP"] = "1"
        env["PATH"] = "/system/bin"
        env["TMPDIR"] = tmp.absolutePath
        pb.redirectErrorStream(true)
        return pb
    }

    /** Start a long-running guest process (server, tunnel). Caller owns it. */
    fun startGuestProcess(ctx: Context, guestCmd: String): java.lang.Process =
        prootCommand(ctx, guestCmd, workDir = "/root").start()

    /** Run a guest command to completion, streaming lines to the log. */
    fun runGuest(
        ctx: Context, guestCmd: String, workDir: String = "/root",
        extraEnv: Map<String, String> = emptyMap(), timeoutSec: Long = 900,
        bindDir: File? = null
    ): Pair<Int, List<String>> {
        LogStore.add("$ $guestCmd")
        val proc = prootCommand(ctx, guestCmd, workDir, extraEnv, bindDir).start()
        val out = CopyOnWriteArrayList<String>()
        val reader = thread {
            BufferedReader(InputStreamReader(proc.inputStream)).forEachLine {
                out.add(it); LogStore.add(it)
            }
        }
        val finished = proc.waitFor(timeoutSec, java.util.concurrent.TimeUnit.SECONDS)
        if (!finished) {
            killTree(pidOf(proc))
            proc.destroyForcibly()
            throw PlainError("It took too long", "The command did not finish in time. Check your internet and try again.", "Retry")
        }
        reader.join(3000)
        return proc.exitValue() to out.toList()
    }

    fun pidOf(proc: java.lang.Process): Int = try {
        val f = proc.javaClass.getDeclaredField("pid")
        f.isAccessible = true
        f.getInt(proc)
    } catch (e: Exception) { -1 }

    /** All descendant PIDs of [rootPid] via /proc ppid scan. */
    private fun descendants(rootPid: Int): List<Int> {
        if (rootPid <= 0) return emptyList()
        val ppid = HashMap<Int, Int>()
        File("/proc").listFiles()?.forEach { d ->
            val pid = d.name.toIntOrNull() ?: return@forEach
            try {
                val stat = File(d, "stat").readText()
                val afterComm = stat.substring(stat.lastIndexOf(')') + 2).split(' ')
                ppid[pid] = afterComm[1].toInt() // state, ppid
            } catch (e: Exception) { /* process gone */ }
        }
        val result = ArrayList<Int>()
        var frontier = listOf(rootPid)
        while (frontier.isNotEmpty()) {
            val next = ppid.filterValues { it in frontier }.keys.toList()
            result += next
            frontier = next
        }
        return result
    }

    /** SIGTERM the whole tree, grace period, then SIGKILL survivors. */
    fun killTree(rootPid: Int) {
        if (rootPid <= 0) return
        val tree = descendants(rootPid) + rootPid
        tree.forEach { try { AndroidProcess.sendSignal(it, 15) } catch (e: Exception) {} }
        Thread.sleep(1500)
        (descendants(rootPid) + rootPid).forEach {
            try { AndroidProcess.killProcess(it) } catch (e: Exception) {}
        }
    }

    // ---------------------------------------------------------------- Setup

    /**
     * Stages, each resumable: download (Range resume) -> SHA-256 verify ->
     * extract -> configure -> apk add nodejs npm -> health check.
     * A stage only counts as done when its marker/artifact really exists;
     * interruption never shows fake success.
     */
    fun setup(ctx: Context, onStep: (String, Int) -> Unit) {
        if (setupRunning) return
        setupRunning = true
        try {
            if (freeBytes(ctx) < MIN_FREE_BYTES) {
                throw PlainError(
                    "Not enough free space",
                    "NodePocket needs about 500 MB free for setup. Free some space and try again.",
                    "Retry"
                )
            }
            val tarball = File(ctx.filesDir, "alpine-minirootfs.tar.gz")
            if (!tarball.exists() || sha256(tarball) != ALPINE_SHA256) {
                onStep("Downloading Alpine Linux (about 4 MB)…", 10)
                downloadWithResume(ALPINE_URL, tarball) { pct ->
                    onStep("Downloading Alpine Linux… $pct%", 10 + pct / 5)
                }
                onStep("Checking the download is genuine (SHA-256)…", 32)
                val actual = sha256(tarball)
                if (actual != ALPINE_SHA256) {
                    tarball.delete()
                    throw PlainError(
                        "Download check failed",
                        "The downloaded file does not match the official Alpine checksum, so it was deleted. Try again on a stable connection.",
                        "Retry"
                    )
                }
            }
            if (!marker(ctx, "extracted").exists() || !File(rootfs(ctx), "bin/sh").exists()) {
                onStep("Unpacking the Linux environment…", 40)
                val tmpRoot = File(ctx.filesDir, "rootfs.tmp")
                deleteTreeNoFollow(tmpRoot)
                TarExtractor.extract(tarball, tmpRoot) { n ->
                    onStep("Unpacking the Linux environment… ($n files)", 40)
                }
                deleteTreeNoFollow(rootfs(ctx))
                if (!tmpRoot.renameTo(rootfs(ctx))) {
                    throw PlainError("Setup failed", "Could not finish unpacking. Try again.", "Retry")
                }
                marker(ctx, "extracted").writeText(ALPINE_VERSION)
            }
            onStep("Preparing network settings…", 55)
            configureRootfs(ctx)
            if (!File(rootfs(ctx), "usr/bin/node").exists() ||
                !File(rootfs(ctx), "usr/bin/npm").exists()
            ) {
                onStep("Installing Node.js and npm (biggest step, Wi-Fi helps)…", 60)
                val (code, _) = runGuest(
                    ctx,
                    "apk add --no-cache nodejs npm",
                    timeoutSec = 1200
                )
                if (code != 0) {
                    throw PlainError(
                        "Node.js install failed",
                        "Alpine could not install Node.js/npm. This is usually no internet or a slow connection. Your progress is saved — tap Retry to continue.",
                        "Retry"
                    )
                }
            }
            onStep("Testing Node.js and npm…", 92)
            val (code, out) = runGuest(ctx, "node -v && npm -v")
            val versions = out.map { it.trim() }.filter { it.matches(Regex("v?\\d+\\.\\d+\\.\\d+.*")) }
            if (code != 0 || versions.size < 2) {
                throw PlainError(
                    "Node.js test failed",
                    "Node.js was installed but did not answer the version test. Tap Retry; if it keeps failing, reset the environment in Settings.",
                    "Retry"
                )
            }
            marker(ctx, "node-version").writeText(versions[0])
            marker(ctx, "npm-version").writeText(versions[1])
            marker(ctx, "setup-done").writeText(ALPINE_VERSION)
            onStep("Done", 100)
            LogStore.add("Setup complete: Node ${versions[0]}, npm ${versions[1]}")
        } finally {
            setupRunning = false
            onStateChanged?.invoke()
        }
    }

    private fun configureRootfs(ctx: Context) {
        val etc = File(rootfs(ctx), "etc").apply { mkdirs() }
        File(etc, "resolv.conf").writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n")
        val hosts = File(etc, "hosts")
        val hostsText = if (hosts.exists()) hosts.readText() else ""
        if (!hostsText.contains("127.0.0.1")) {
            hosts.writeText("127.0.0.1 localhost\n::1 localhost\n" + hostsText)
        }
        File(etc, "apk/repositories").apply { parentFile?.mkdirs() }.writeText(
            "https://dl-cdn.alpinelinux.org/alpine/v3.24/main\n" +
                "https://dl-cdn.alpinelinux.org/alpine/v3.24/community\n"
        )
        File(rootfs(ctx), "root").mkdirs()
        File(rootfs(ctx), "tmp").mkdirs()
    }

    /** Delete a tree without following symlinks (rootfs has absolute guest symlinks). */
    fun deleteTreeNoFollow(f: File) {
        val isLink = try {
            (Os.lstat(f.absolutePath).st_mode and OsConstants.S_IFMT) == OsConstants.S_IFLNK
        } catch (e: Exception) { false }
        if (!isLink && f.isDirectory) f.listFiles()?.forEach { deleteTreeNoFollow(it) }
        f.delete()
    }

    fun resetEnvironment(ctx: Context) {
        stopServer(ctx)
        deleteTreeNoFollow(rootfs(ctx))
        deleteTreeNoFollow(File(ctx.filesDir, "rootfs.tmp"))
        File(ctx.filesDir, "alpine-minirootfs.tar.gz").delete()
        stateDir(ctx).listFiles()?.forEach { it.delete() }
        onStateChanged?.invoke()
    }

    private fun downloadWithResume(url: String, dest: File, onPct: (Int) -> Unit) {
        val part = File(dest.parentFile, dest.name + ".part")
        var existing = if (part.exists()) part.length() else 0L
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 60000
        if (existing > 0) conn.setRequestProperty("Range", "bytes=$existing-")
        try {
            val code = conn.responseCode
            if (code != 200 && code != 206) {
                throw PlainError(
                    "Download failed",
                    "The Alpine server answered with error $code. Check your internet and try again.",
                    "Retry"
                )
            }
            if (code == 200) existing = 0 // server ignored Range; start over
            val total = if (conn.contentLengthLong > 0) existing + conn.contentLengthLong else -1L
            conn.inputStream.use { ins ->
                FileOutputStream(part, existing > 0).use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = existing
                    while (true) {
                        val r = ins.read(buf)
                        if (r < 0) break
                        out.write(buf, 0, r)
                        done += r
                        if (total > 0) onPct((done * 100 / total).toInt())
                    }
                }
            }
        } catch (e: PlainError) {
            throw e
        } catch (e: Exception) {
            throw PlainError(
                "No internet connection",
                "Setup needs internet to download Alpine Linux and Node.js. Connect and tap Retry — the download resumes where it stopped.",
                "Retry"
            )
        } finally {
            conn.disconnect()
        }
        if (dest.exists()) dest.delete()
        if (!part.renameTo(dest)) throw PlainError("Download failed", "Could not save the download. Try again.", "Retry")
    }

    fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val r = ins.read(buf)
                if (r < 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    // -------------------------------------------------------------- Project

    fun createExpressProject(ctx: Context): Project {
        val existing = ProjectStore.list(ctx)
        val id = ImportLogic.uniqueId("express-website", existing.map { it.id }.toSet())
        val name = ImportLogic.uniqueName("Express website", existing.map { it.name }.toSet())
        val dir = File(ProjectStore.projectsRoot(ctx), id)
        File(dir, "public").mkdirs()
        File(dir, "package.json").writeText(Template.PACKAGE_JSON)
        File(dir, "server.js").writeText(Template.SERVER_JS)
        File(dir, "public/index.html").writeText(Template.INDEX_HTML)
        val project = Project(id, dir, name, imported = false)
        ProjectStore.saveMeta(ctx, project)
        LogStore.add("Created Express website project")
        onStateChanged?.invoke()
        return project
    }

    fun installPackages(ctx: Context, project: Project, onDone: (PlainError?) -> Unit) =
        npmCommand(ctx, project, "npm install --no-audit --no-fund", "Packages installed", onDone)

    /** npm update within package.json ranges, or explicit name@latest list. */
    fun updatePackages(
        ctx: Context, project: Project, toLatest: List<String>,
        onDone: (PlainError?) -> Unit
    ) {
        val cmd = if (toLatest.isEmpty()) "npm update --no-audit --no-fund"
        else "npm install --no-audit --no-fund " +
            toLatest.joinToString(" ") { ImportLogic.shellQuote("$it@latest") }
        npmCommand(ctx, project, cmd, "Packages updated", onDone)
    }

    private fun npmCommand(
        ctx: Context, project: Project, command: String, doneMsg: String,
        onDone: (PlainError?) -> Unit
    ) {
        if (installRunning) return
        installRunning = true
        installProjectId = project.id
        onStateChanged?.invoke()
        thread {
            var error: PlainError? = null
            try {
                if (freeBytes(ctx) < 200L * 1024 * 1024) {
                    throw PlainError("Not enough free space", "Installing packages needs about 200 MB free.", "Retry")
                }
                val (code, out) = runGuest(
                    ctx, command,
                    workDir = "/root/project", timeoutSec = 1200, bindDir = project.dir
                )
                if (code != 0) error = translateError(out.joinToString("\n"), "install")
                else LogStore.add(doneMsg)
            } catch (e: PlainError) {
                error = e
            } catch (e: Exception) {
                error = PlainError("Install failed", e.message ?: "Unknown error", "Retry")
            } finally {
                installRunning = false
                installProjectId = null
                outdatedCache.remove(project.id)
                onStateChanged?.invoke()
                onDone(error)
            }
        }
    }

    // ------------------------------------------------------- Package updates

    data class OutdatedPackage(
        val name: String, val current: String, val wanted: String, val latest: String
    ) {
        /** Latest is beyond the package.json range: needs explicit consent. */
        val beyondRange: Boolean get() = latest != wanted
    }

    private val outdatedCache =
        java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<OutdatedPackage>>>()
    @Volatile var outdatedChecking: String? = null

    fun cachedOutdated(projectId: String): List<OutdatedPackage>? =
        outdatedCache[projectId]?.second

    /**
     * Check npm for newer package versions. Cached 6 hours per project,
     * silent offline, never blocks Run/Preview. Result via callback on a
     * background thread; empty list means up to date or could not check.
     */
    fun checkOutdated(ctx: Context, project: Project, force: Boolean = false,
                      onDone: (List<OutdatedPackage>) -> Unit) {
        val cached = outdatedCache[project.id]
        if (!force && cached != null &&
            System.currentTimeMillis() - cached.first < 6 * 3600 * 1000L
        ) { onDone(cached.second); return }
        if (outdatedChecking == project.id) return
        outdatedChecking = project.id
        thread {
            var result: List<OutdatedPackage> = emptyList()
            try {
                val (_, out) = runGuest(
                    ctx, "npm outdated --json 2>/dev/null || true",
                    workDir = "/root/project", timeoutSec = 120, bindDir = project.dir
                )
                val jsonText = out.joinToString("\n").trim()
                val start = jsonText.indexOf('{')
                if (start >= 0) {
                    val json = org.json.JSONObject(jsonText.substring(start))
                    val list = ArrayList<OutdatedPackage>()
                    val keys = json.keys()
                    while (keys.hasNext()) {
                        val name = keys.next()
                        val o = json.optJSONObject(name) ?: continue
                        list += OutdatedPackage(
                            name,
                            o.optString("current", "?"),
                            o.optString("wanted", o.optString("latest", "?")),
                            o.optString("latest", "?")
                        )
                    }
                    result = list.sortedBy { it.name }
                }
                outdatedCache[project.id] = System.currentTimeMillis() to result
                if (result.isNotEmpty())
                    LogStore.add("${result.size} package update(s) available for ${project.name}")
            } catch (e: Exception) {
                // Offline or npm hiccup: stay silent, keep old cache.
                result = cached?.second ?: emptyList()
            } finally {
                outdatedChecking = null
                onStateChanged?.invoke()
                onDone(result)
            }
        }
    }

    // --------------------------------------------------------------- Server

    fun freePort(): Int = ServerSocket(0).use { it.localPort }

    fun startServer(ctx: Context, project: Project, preferredPort: Int = 0) {
        if (serverState == ServerState.STARTING || serverState == ServerState.RUNNING) return
        serverError = null
        serverProjectId = project.id
        serverProjectName = project.name
        serverState = ServerState.STARTING
        serverPort = if (preferredPort in 1024..65535) preferredPort else freePort()
        onStateChanged?.invoke()
        thread {
            try {
                val command = ProjectStore.startCommand(project.dir)
                    ?: throw PlainError(
                        "No start command found",
                        "This project has no start/dev script in package.json and no " +
                            "server.js, index.js or app.js. Add a start script, for " +
                            "example \"start\": \"node server.js\".",
                        "View logs"
                    )
                LogStore.add("Starting ${project.name}: $command on http://127.0.0.1:$serverPort/")
                val proc = prootCommand(
                    ctx, command, workDir = "/root/project", bindDir = project.dir,
                    extraEnv = mapOf(
                        "PORT" to serverPort.toString(),
                        "HOST" to "127.0.0.1",
                        "NODE_ENV" to "development"
                    )
                ).start()
                serverProcess = proc
                serverPid = pidOf(proc)
                thread {
                    BufferedReader(InputStreamReader(proc.inputStream)).forEachLine {
                        LogStore.add(it)
                    }
                }
                // Readiness probe: HTTP answer, process exit, or timeout.
                val deadline = System.currentTimeMillis() + 60000
                var ready = false
                while (System.currentTimeMillis() < deadline) {
                    if (!proc.isAlive) break
                    if (probe(serverPort)) { ready = true; break }
                    Thread.sleep(400)
                }
                if (ready) {
                    serverState = ServerState.RUNNING
                    LogStore.add("Server is running at http://127.0.0.1:$serverPort/")
                } else {
                    val tail = LogStore.lastLines(40).joinToString("\n")
                    serverError = if (!proc.isAlive) translateError(tail, "run")
                    else PlainError(
                        "Server did not answer on port $serverPort",
                        "The server started but did not reply at 127.0.0.1:$serverPort " +
                            "within 60 seconds. It may be using a different, fixed port " +
                            "in its code. NodePocket gives your project a PORT value — " +
                            "use process.env.PORT in your code (for example " +
                            "const PORT = process.env.PORT || 3000) and listen on " +
                            "127.0.0.1 or 0.0.0.0. The log may show the real port.",
                        "View logs"
                    )
                    if (proc.isAlive) killTree(serverPid)
                    serverState = ServerState.ERROR
                }
            } catch (e: PlainError) {
                serverError = e
                serverState = ServerState.ERROR
            } catch (e: Exception) {
                serverError = PlainError("Could not start the server", e.message ?: "Unknown error", "View logs")
                serverState = ServerState.ERROR
            }
            onStateChanged?.invoke()
        }
    }

    private fun probe(port: Int): Boolean = try {
        val conn = URL("http://127.0.0.1:$port/").openConnection() as HttpURLConnection
        conn.connectTimeout = 1500
        conn.readTimeout = 1500
        conn.requestMethod = "GET"
        val code = conn.responseCode
        conn.disconnect()
        code in 100..599
    } catch (e: Exception) { false }

    fun stopServer(ctx: Context) {
        Sharing.onServerStopped() // sharing never outlives the server
        val pid = serverPid
        val port = serverPort
        thread {
            if (pid > 0) killTree(pid)
            serverProcess?.destroyForcibly()
            serverProcess = null
            serverPid = -1
            // Verify the port is really free before saying Stopped.
            var free = port == 0
            val deadline = System.currentTimeMillis() + 5000
            while (!free && System.currentTimeMillis() < deadline) {
                free = try { ServerSocket(port).use { true } } catch (e: Exception) { false }
                if (!free) Thread.sleep(300)
            }
            serverState = ServerState.STOPPED
            LogStore.add(if (free) "Server stopped, port $port is free"
                         else "Server stopped (port $port may still be closing)")
            onStateChanged?.invoke()
        }
    }

    /** On reopen: never show fake Running for a dead process. */
    fun reconcile() {
        if ((serverState == ServerState.RUNNING || serverState == ServerState.STARTING) &&
            (serverProcess == null || !serverProcess!!.isAlive)
        ) {
            serverState = ServerState.STOPPED
            LogStore.add("Server was not running anymore; status corrected to Stopped")
        }
        Sharing.reconcile()
    }

    // --------------------------------------------------------- Error words

    fun translateError(raw: String, context: String): PlainError {
        val missing = Regex("Cannot find module '([^']+)'").find(raw)
        return when {
            raw.contains("EADDRINUSE") -> PlainError(
                "That port is already in use",
                "Another server is using port $serverPort. Use a different port and run again.",
                "Use another port"
            )
            missing != null -> PlainError(
                "A package is missing",
                "Your project needs the package '${missing.groupValues[1]}', which is not installed yet. Tap Install packages first.",
                "Install packages"
            )
            raw.contains("SyntaxError") -> PlainError(
                "There is a code mistake",
                "Node.js found a syntax error. The log shows the file and line number.",
                "View logs"
            )
            raw.contains("ENOSPC") -> PlainError(
                "Phone storage is full",
                "Free some space, then try again.",
                "Retry"
            )
            raw.contains("npm ERR! network") || raw.contains("ENOTFOUND") ||
                raw.contains("ETIMEDOUT") || raw.contains("ECONNRESET") -> PlainError(
                "No internet connection for npm",
                "npm could not reach the package registry. Check your connection and retry.",
                "Retry"
            )
            raw.contains("EACCES") || raw.contains("Permission denied") -> PlainError(
                "Android blocked that action",
                "The Linux environment hit an Android permission limit. The log has the detail.",
                "View logs"
            )
            context == "install" -> PlainError(
                "Package install failed",
                "npm reported an error. The log shows what happened; most often it is the internet connection.",
                "View logs"
            )
            else -> PlainError(
                "The server stopped with an error",
                "The log shows the reason in Node.js words.",
                "View logs"
            )
        }
    }
}
