package com.bishalaryal.nodepocket

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import kotlin.concurrent.thread

/** Locked design tokens from the approved mockup (see DESIGN.md). */
object Ui {
    val BG = Color.parseColor("#0B0E11")
    val SURFACE = Color.parseColor("#1A2027")
    val SURFACE2 = Color.parseColor("#242C34")
    val BORDER = Color.parseColor("#262F38")
    val TEXT = Color.parseColor("#F2F5F3")
    val MUTED = Color.parseColor("#9AA7A0")
    val GREEN = Color.parseColor("#2FBF71")
    val GREEN_LIGHT = Color.parseColor("#4ADE80")
    val ON_GREEN = Color.parseColor("#07130C")
    val AMBER = Color.parseColor("#FBBF24")
    val RED = Color.parseColor("#F87171")
}

enum class Screen { HOME, SETUP, PROJECT, PREVIEW, LOGS, SETTINGS, ABOUT }

class MainActivity : Activity() {

    private lateinit var content: FrameLayout
    private lateinit var titleView: TextView
    private lateinit var backBtn: TextView
    private lateinit var bottomNav: LinearLayout
    private val stack = ArrayList<Screen>()
    private var current: Screen = Screen.HOME
    private var webView: WebView? = null
    private var logTextView: TextView? = null
    private var setupStepView: TextView? = null
    private var setupProgress: ProgressBar? = null
    private var setupError: PlainError? = null
    private var lastSetupStep = "Preparing…"
    private var lastSetupPct = 0
    private var updateCheckedThisOpen = false

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LogStore.init(this)
        Runtime.reconcile()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(10), dp(16), dp(10))
        }
        backBtn = TextView(this).apply {
            text = "‹"
            textSize = 28f
            setTextColor(Ui.TEXT)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            setOnClickListener { goBack() }
            contentDescription = "Back"
        }
        titleView = TextView(this).apply {
            text = "NodePocket"
            textSize = 19f
            setTextColor(Ui.TEXT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        header.addView(backBtn)
        header.addView(titleView)
        root.addView(header)

        content = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        root.addView(content)

        bottomNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Ui.SURFACE)
            setPadding(dp(16), dp(6), dp(16), dp(10))
        }
        bottomNav.addView(navItem("Projects") { showRoot(Screen.HOME) })
        bottomNav.addView(navItem("Settings") { showRoot(Screen.SETTINGS) })
        root.addView(bottomNav)

        root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        setContentView(root)

        Runtime.onStateChanged = {
            runOnUiThread {
                syncService()
                if (current != Screen.PREVIEW && current != Screen.SETUP && current != Screen.LOGS) {
                    render()
                }
            }
        }
        LogStore.listener = {
            runOnUiThread {
                if (current == Screen.LOGS) logTextView?.text = LogStore.text()
            }
        }
        render()
        backgroundUpdateCheck()
    }

    override fun onResume() {
        super.onResume()
        Runtime.reconcile()
        if (current != Screen.PREVIEW && current != Screen.SETUP) render()
    }

    override fun onDestroy() {
        Runtime.onStateChanged = null
        LogStore.listener = null
        webView?.destroy()
        super.onDestroy()
    }

    // ------------------------------------------------------------ navigation

    private fun navigate(screen: Screen) {
        stack.add(current)
        current = screen
        render()
    }

    private fun showRoot(screen: Screen) {
        stack.clear()
        current = screen
        render()
    }

    /** One Back press = exactly one step back; only root Back exits. */
    private fun goBack() {
        if (current == Screen.PREVIEW && webView?.canGoBack() == true) {
            webView?.goBack()
            return
        }
        if (stack.isNotEmpty()) {
            current = stack.removeAt(stack.size - 1)
            render()
        } else {
            finish()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = goBack()

    // --------------------------------------------------------------- helpers

    private fun navItem(label: String, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, dp(10), 0, dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onClick() }
        }

    private fun rounded(color: Int, radius: Int = 16, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun text(s: String, size: Float = 15f, color: Int = Ui.TEXT, bold: Boolean = false) =
        TextView(this).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setLineSpacing(0f, 1.25f)
        }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Ui.SURFACE, 16, Ui.BORDER)
        setPadding(dp(16), dp(16), dp(16), dp(16))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun primaryButton(label: String, enabled: Boolean = true, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            textSize = 15f
            isAllCaps = false
            setTextColor(Ui.ON_GREEN)
            background = rounded(if (enabled) Ui.GREEN else Ui.SURFACE2, 14)
            isEnabled = enabled
            minHeight = dp(50)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnClickListener { onClick() }
        }

    private fun quietButton(label: String, enabled: Boolean = true, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            textSize = 15f
            isAllCaps = false
            setTextColor(if (enabled) Ui.TEXT else Ui.MUTED)
            background = rounded(Ui.SURFACE2, 14, Ui.BORDER)
            isEnabled = enabled
            minHeight = dp(50)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnClickListener { onClick() }
        }

    private fun spacer(h: Int = 8) = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(h))
    }

    private fun scrollPage(build: LinearLayout.() -> Unit): ScrollView {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(24))
        }
        col.build()
        return ScrollView(this).apply { addView(col) }
    }

    private fun statusLine(): Pair<String, Int> = when {
        Runtime.setupRunning -> "Setting up…" to Ui.AMBER
        !Runtime.isSetupDone(this) -> "Not set up yet" to Ui.MUTED
        Runtime.installRunning -> "Installing packages…" to Ui.AMBER
        Runtime.serverState == ServerState.RUNNING ->
            "Running · http://127.0.0.1:${Runtime.serverPort}/" to Ui.GREEN_LIGHT
        Runtime.serverState == ServerState.STARTING -> "Starting…" to Ui.AMBER
        Runtime.serverState == ServerState.ERROR -> "Error — see below" to Ui.RED
        else -> "Stopped" to Ui.MUTED
    }

    private fun errorCard(err: PlainError, col: LinearLayout) {
        val c = card()
        c.addView(text(err.title, 16f, Ui.RED, bold = true))
        c.addView(spacer(4))
        c.addView(text(err.detail, 14f, Ui.TEXT))
        when (err.action) {
            "Install packages" -> c.addView(primaryButton("Install packages") { doInstall() })
            "Use another port" -> c.addView(primaryButton("Use another port and run") {
                Runtime.startServer(this, Runtime.freePort())
            })
            "View logs" -> c.addView(quietButton("View logs") { navigate(Screen.LOGS) })
            "Retry" -> c.addView(quietButton("Retry") { render() })
        }
        col.addView(c)
    }

    // ---------------------------------------------------------------- render

    private fun render() {
        backBtn.visibility = if (stack.isEmpty()) View.INVISIBLE else View.VISIBLE
        bottomNav.visibility =
            if (current == Screen.HOME || current == Screen.SETTINGS) View.VISIBLE else View.GONE
        for (i in 0 until bottomNav.childCount) {
            val item = bottomNav.getChildAt(i) as TextView
            val active = (i == 0 && current == Screen.HOME) || (i == 1 && current == Screen.SETTINGS)
            item.setTextColor(if (active) Ui.GREEN_LIGHT else Ui.MUTED)
        }
        titleView.text = when (current) {
            Screen.HOME -> "NodePocket"
            Screen.SETUP -> "Set up Node.js"
            Screen.PROJECT -> "Express website"
            Screen.PREVIEW -> "Preview"
            Screen.LOGS -> "Logs"
            Screen.SETTINGS -> "Settings"
            Screen.ABOUT -> "About & licences"
        }
        content.removeAllViews()
        content.addView(when (current) {
            Screen.HOME -> homeScreen()
            Screen.SETUP -> setupScreen()
            Screen.PROJECT -> projectScreen()
            Screen.PREVIEW -> previewScreen()
            Screen.LOGS -> logsScreen()
            Screen.SETTINGS -> settingsScreen()
            Screen.ABOUT -> aboutScreen()
        })
    }

    private fun homeScreen(): View = scrollPage {
        val (status, color) = statusLine()
        addView(text("Build and test a Node.js website from your phone.", 20f, Ui.TEXT, bold = true))
        addView(spacer(4))
        addView(text("No computer. No terminal commands.", 15f, Ui.MUTED))
        addView(spacer(16))

        if (!Runtime.isSetupDone(this@MainActivity)) {
            val c = card()
            c.addView(text("First, set up Node.js", 16f, Ui.TEXT, bold = true))
            c.addView(spacer(4))
            c.addView(text(
                "NodePocket downloads a small Alpine Linux environment (about 4 MB), " +
                    "then installs Node.js and npm inside it. Total download is roughly " +
                    "40–60 MB and it uses about 200 MB of storage (estimates). " +
                    "Wi-Fi is recommended. After setup, running your website works offline.",
                14f, Ui.MUTED
            ))
            c.addView(primaryButton("Set up Node.js") {
                setupError = null
                navigate(Screen.SETUP)
                startSetup()
            })
            addView(c)
        } else {
            val env = card()
            env.addView(text("Node.js is ready", 16f, Ui.GREEN_LIGHT, bold = true))
            env.addView(spacer(4))
            env.addView(text(
                "Node ${Runtime.nodeVersion(this@MainActivity) ?: "?"} · " +
                    "npm ${Runtime.npmVersion(this@MainActivity) ?: "?"} · " +
                    "Alpine ${Runtime.ALPINE_VERSION}",
                14f, Ui.MUTED
            ))
            addView(env)

            if (!Runtime.projectExists(this@MainActivity)) {
                val c = card()
                c.addView(text("Create your first project", 16f, Ui.TEXT, bold = true))
                c.addView(spacer(4))
                c.addView(text(
                    "An Express website template, ready to install and run with taps only.",
                    14f, Ui.MUTED
                ))
                c.addView(primaryButton("Create Express website") {
                    Runtime.createExpressProject(this@MainActivity)
                    navigate(Screen.PROJECT)
                })
                addView(c)
            } else {
                val c = card()
                c.addView(text("Express website", 16f, Ui.TEXT, bold = true))
                c.addView(spacer(4))
                c.addView(text(status, 14f, color))
                c.addView(primaryButton("Open project") { navigate(Screen.PROJECT) })
                addView(c)
            }
        }

        val safety = card()
        safety.addView(text("Only run code you trust", 15f, Ui.AMBER, bold = true))
        safety.addView(spacer(4))
        safety.addView(text(
            "NodePocket runs project code on your phone with the app's own permissions. " +
                "The Linux layer (PRoot) is a compatibility tool, not a security sandbox.",
            13f, Ui.MUTED
        ))
        addView(safety)
    }

    private fun setupScreen(): View = scrollPage {
        val c = card()
        setupStepView = text(
            if (Runtime.isSetupDone(this@MainActivity)) "Setup complete" else lastSetupStep,
            16f, Ui.TEXT, bold = true
        )
        c.addView(setupStepView)
        c.addView(spacer(12))
        setupProgress = ProgressBar(
            this@MainActivity, null, android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = 100
            progress = if (Runtime.isSetupDone(this@MainActivity)) 100 else lastSetupPct
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(10)
            )
        }
        c.addView(setupProgress)
        c.addView(spacer(8))
        c.addView(text(
            "Steps: download Alpine → verify checksum → unpack → install Node.js/npm → test. " +
                "If it stops, your progress is saved and Retry continues.",
            13f, Ui.MUTED
        ))
        addView(c)

        setupError?.let { err ->
            val ec = card()
            ec.addView(text(err.title, 16f, Ui.RED, bold = true))
            ec.addView(spacer(4))
            ec.addView(text(err.detail, 14f, Ui.TEXT))
            ec.addView(primaryButton("Retry setup") {
                setupError = null
                render()
                startSetup()
            })
            addView(ec)
        }

        if (Runtime.isSetupDone(this@MainActivity) && !Runtime.setupRunning) {
            addView(primaryButton("Continue") { showRoot(Screen.HOME) })
        }
        addView(quietButton("View logs") { navigate(Screen.LOGS) })
    }

    private fun startSetup() {
        if (Runtime.setupRunning) return
        thread {
            try {
                Runtime.setup(this) { step, pct ->
                    lastSetupStep = step; lastSetupPct = pct
                    runOnUiThread {
                        setupStepView?.text = step
                        setupProgress?.progress = pct
                    }
                }
                runOnUiThread { if (current == Screen.SETUP) render() }
            } catch (e: PlainError) {
                setupError = e
                runOnUiThread { if (current == Screen.SETUP) render() }
            } catch (e: Exception) {
                setupError = PlainError("Setup failed", e.message ?: "Unknown error", "Retry")
                runOnUiThread { if (current == Screen.SETUP) render() }
            }
        }
    }

    private fun projectScreen(): View = scrollPage {
        val (status, color) = statusLine()
        val c = card()
        c.addView(text("Status", 13f, Ui.MUTED))
        c.addView(text(status, 17f, color, bold = true))
        c.addView(spacer(4))
        c.addView(text(
            if (Runtime.packagesInstalled(this@MainActivity))
                "Packages: installed (express)"
            else "Packages: not installed yet",
            14f, Ui.MUTED
        ))
        c.addView(text(
            "Golden path: Install packages → Run → Preview → Stop.",
            13f, Ui.MUTED
        ))
        addView(c)

        Runtime.serverError?.let { if (Runtime.serverState == ServerState.ERROR) errorCard(it, this) }

        val running = Runtime.serverState == ServerState.RUNNING
        val starting = Runtime.serverState == ServerState.STARTING
        addView(primaryButton(
            if (Runtime.installRunning) "Installing packages…" else "Install packages",
            enabled = !Runtime.installRunning && !running && !starting
        ) { doInstall() })

        if (running || starting) {
            addView(primaryButton("Stop server") {
                Runtime.stopServer(this@MainActivity)
                stopService(Intent(this@MainActivity, ServerService::class.java))
            })
        } else {
            addView(primaryButton("Run server") { doRun() })
        }
        addView(quietButton("Preview website", enabled = running) { navigate(Screen.PREVIEW) })
        addView(quietButton("Logs") { navigate(Screen.LOGS) })
        addView(spacer(8))
        addView(text(
            "The server listens only on this phone (127.0.0.1). " +
                "A notification keeps it running while you switch apps; it uses some battery.",
            13f, Ui.MUTED
        ))
    }

    private fun doInstall() {
        Runtime.installPackages(this) { err ->
            runOnUiThread {
                if (err != null) {
                    AlertDialog.Builder(this)
                        .setTitle(err.title)
                        .setMessage(err.detail)
                        .setPositiveButton("View logs") { _, _ -> navigate(Screen.LOGS) }
                        .setNegativeButton("Close", null)
                        .show()
                } else {
                    Toast.makeText(this, "Packages installed", Toast.LENGTH_SHORT).show()
                }
                if (current == Screen.PROJECT) render()
            }
        }
        if (current == Screen.PROJECT) render()
    }

    private fun doRun() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        Runtime.startServer(this)
        render()
    }

    private fun syncService() {
        when (Runtime.serverState) {
            ServerState.STARTING, ServerState.RUNNING -> {
                val intent = Intent(this, ServerService::class.java)
                    .putExtra(ServerService.EXTRA_PORT, Runtime.serverPort)
                try {
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(intent)
                    else startService(intent)
                } catch (e: Exception) { /* app in background; server still runs */ }
            }
            ServerState.STOPPED, ServerState.ERROR ->
                stopService(Intent(this, ServerService::class.java))
            else -> {}
        }
    }

    private fun previewScreen(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(16))
        }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        bar.addView(text("http://127.0.0.1:${Runtime.serverPort}/", 13f, Ui.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        bar.addView(TextView(this).apply {
            text = "Refresh"
            textSize = 14f
            setTextColor(Ui.GREEN_LIGHT)
            setPadding(dp(12), dp(10), dp(4), dp(10))
            setOnClickListener { webView?.reload() }
        })
        col.addView(bar)
        val wv = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webViewClient = WebViewClient()
            // No JavaScript bridge to Android APIs, by design.
            loadUrl("http://127.0.0.1:${Runtime.serverPort}/")
        }
        webView = wv
        col.addView(wv)
        return col
    }

    private fun logsScreen(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(16))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(quietButton("Copy log") {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("NodePocket log", LogStore.text()))
            Toast.makeText(this, "Log copied", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = dp(8) }
        })
        row.addView(quietButton("Clear") { LogStore.clear() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        col.addView(row)
        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = dp(12) }
            background = rounded(Color.parseColor("#101418"), 12, Ui.BORDER)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        logTextView = text(
            LogStore.text().ifEmpty { "No logs yet." }, 12f, Color.parseColor("#C8D2CB")
        ).apply { typeface = Typeface.MONOSPACE }
        scroll.addView(logTextView)
        col.addView(scroll)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return col
    }

    private fun settingsRow(
        col: LinearLayout, title: String, sub: String, onClick: (() -> Unit)? = null
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(12), dp(4), dp(12))
            if (onClick != null) setOnClickListener { onClick() }
        }
        row.addView(text(title, 15f, Ui.TEXT))
        if (sub.isNotEmpty()) row.addView(text(sub, 13f, Ui.MUTED))
        col.addView(row)
        col.addView(View(this).apply {
            setBackgroundColor(Ui.BORDER)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        })
    }

    private fun settingsScreen(): View = scrollPage {
        val envMb = Runtime.dirSize(Runtime.rootfs(this@MainActivity)) / (1024 * 1024)
        val projMb = Runtime.dirSize(Runtime.projectDir(this@MainActivity)) / (1024 * 1024)
        settingsRow(this, "App update",
            "Version ${Updater.currentVersion(this@MainActivity)} · tap to check GitHub") {
            Toast.makeText(this@MainActivity, "Checking for updates…", Toast.LENGTH_SHORT).show()
            thread {
                val info = Updater.check(this@MainActivity)
                runOnUiThread {
                    if (info != null) showUpdateCard(info)
                    else Toast.makeText(
                        this@MainActivity,
                        "No update found (or no internet / no release yet)",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
        settingsRow(this, "Environment",
            if (Runtime.isSetupDone(this@MainActivity))
                "Node ${Runtime.nodeVersion(this@MainActivity) ?: "?"} · npm " +
                    "${Runtime.npmVersion(this@MainActivity) ?: "?"} · Alpine ${Runtime.ALPINE_VERSION} · $envMb MB"
            else "Not set up yet")
        settingsRow(this, "Verify environment", "Runs node -v and npm -v again") {
            if (!Runtime.isSetupDone(this@MainActivity)) {
                Toast.makeText(this@MainActivity, "Set up Node.js first", Toast.LENGTH_SHORT).show()
            } else thread {
                try {
                    val (code, out) = Runtime.runGuest(this@MainActivity, "node -v && npm -v")
                    runOnUiThread {
                        Toast.makeText(
                            this@MainActivity,
                            if (code == 0) "OK: ${out.joinToString(" · ")}" else "Test failed — see Logs",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                } catch (e: Exception) {
                    runOnUiThread {
                        Toast.makeText(this@MainActivity, "Test failed — see Logs", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        settingsRow(this, "Project storage", "Express website · $projMb MB")
        settingsRow(this, "Reset environment",
            "Deletes Alpine + Node.js. Your project files stay.") {
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Reset environment?")
                .setMessage("Alpine Linux and Node.js will be deleted and setup will run again next time. Your project files are kept.")
                .setPositiveButton("Reset") { _, _ ->
                    thread {
                        Runtime.resetEnvironment(this@MainActivity)
                        runOnUiThread { showRoot(Screen.HOME) }
                    }
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        settingsRow(this, "About & licences", "Open source · GPL-3.0 · PRoot/Alpine/Node notices") {
            navigate(Screen.ABOUT)
        }
        addView(spacer(12))
        addView(text(
            "Uninstalling NodePocket deletes your projects unless you copy them out first. " +
                "NodePocket has no account, no ads and no tracking.",
            13f, Ui.MUTED
        ))
    }

    private fun aboutScreen(): View = scrollPage {
        addView(text(
            "NodePocket ${Updater.currentVersion(this@MainActivity)}\n\n" +
                "Free and open source under GPL-3.0-or-later.\n" +
                "Source: github.com/${Updater.REPO}\n\n" +
                "Built with:\n" +
                "• PRoot 5.1.107.106 (GPL-2.0) — Linux compatibility layer, not a sandbox\n" +
                "• libtalloc 2.6.0 (LGPL-3.0-or-later)\n" +
                "• libandroid-shmem 0.7 (BSD-3-Clause)\n" +
                "• Alpine Linux ${Runtime.ALPINE_VERSION} (downloaded at setup, checksum-verified)\n" +
                "• Node.js and npm (MIT, installed by Alpine at setup)\n" +
                "• Express template dependency (MIT, installed by npm)\n\n" +
                "Full notices are in THIRD_PARTY_NOTICES.md in the source repository.\n\n" +
                "Honest limits: this is for learning, building and testing — not production " +
                "hosting. Not every npm package works on Android, especially packages with " +
                "native binaries. Only run code you trust: project code runs with this " +
                "app's permissions.",
            14f, Ui.TEXT
        ))
    }

    // ---------------------------------------------------------------- updater

    private fun backgroundUpdateCheck() {
        if (updateCheckedThisOpen) return
        updateCheckedThisOpen = true
        thread {
            val info = Updater.check(this) // silent; null offline / no release
            if (info != null) runOnUiThread { showUpdateCard(info) }
        }
    }

    /** Fixed-size frosted glass card with swipeable feature list. */
    private fun showUpdateCard(info: UpdateInfo) {
        val dialog = Dialog(this)
        var index = 0
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.argb(235, 26, 32, 39), 20, Ui.BORDER)
            setPadding(dp(20), dp(20), dp(20), dp(16))
            layoutParams = ViewGroup.LayoutParams(dp(320), dp(420))
        }
        col.addView(text("Update available", 18f, Ui.TEXT, bold = true))
        col.addView(text("NodePocket ${info.version}", 14f, Ui.GREEN_LIGHT))
        col.addView(spacer(12))
        val feature = text("", 15f, Ui.TEXT).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            gravity = Gravity.CENTER_VERTICAL
        }
        val dots = text("", 12f, Ui.MUTED).apply { gravity = Gravity.CENTER }
        fun showFeature() {
            feature.text = info.features[index]
            dots.text = info.features.indices.joinToString(" ") {
                if (it == index) "●" else "○"
            }
        }
        var downX = 0f
        feature.setOnTouchListener { _, ev ->
            when (ev.action) {
                MotionEvent.ACTION_DOWN -> downX = ev.x
                MotionEvent.ACTION_UP -> {
                    val dx = ev.x - downX
                    if (dx < -40 && index < info.features.size - 1) { index++; showFeature() }
                    if (dx > 40 && index > 0) { index--; showFeature() }
                }
            }
            true
        }
        showFeature()
        col.addView(feature)
        col.addView(dots)
        col.addView(text("Swipe to see what's new", 12f, Ui.MUTED).apply {
            gravity = Gravity.CENTER
        })
        val progress = text("", 13f, Ui.MUTED)
        col.addView(progress)
        col.addView(primaryButton("Download and install") {
            Updater.downloadAndInstall(this, info,
                onProgress = { pct -> runOnUiThread { progress.text = "Downloading… $pct%" } },
                onError = { msg -> runOnUiThread { progress.text = msg } })
        })
        col.addView(quietButton("Later") { dialog.dismiss() })
        dialog.setContentView(col)
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
        dialog.show()
    }
}
