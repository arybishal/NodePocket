package com.bishalaryal.nodepocket

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.text.InputType
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.File
import kotlin.concurrent.thread

/**
 * Locked design tokens (see DESIGN.md).
 * Bishal orders 2026-12-27: complete minimalist redesign, Light + Dark +
 * System themes from one token system. Colour only as small accents.
 */
object Ui {
    var dark = false
    var BG = Color.parseColor("#FFFFFF")
    var SURFACE = Color.parseColor("#FFFFFF")
    var SURFACE2 = Color.parseColor("#F5F5F5")
    var BORDER = Color.parseColor("#E5E5E5")
    var TEXT = Color.parseColor("#111111")
    var MUTED = Color.parseColor("#666666")
    var BLACK = Color.parseColor("#111111")
    var ON_BLACK = Color.parseColor("#FFFFFF")
    var DISABLED_BG = Color.parseColor("#F0F0F0")
    var DISABLED_TEXT = Color.parseColor("#8A8A8A")
    var GREEN = Color.parseColor("#15803D")
    var AMBER = Color.parseColor("#B45309")
    var RED = Color.parseColor("#B91C1C")

    /** Frosted update-card colour, matched to the active theme. */
    fun cardColor(): Int =
        if (dark) Color.argb(242, 18, 18, 18) else Color.argb(242, 255, 255, 255)

    fun apply(darkTheme: Boolean) {
        dark = darkTheme
        if (darkTheme) {
            BG = Color.parseColor("#000000")
            SURFACE = Color.parseColor("#0A0A0A")
            SURFACE2 = Color.parseColor("#171717")
            BORDER = Color.parseColor("#262626")
            TEXT = Color.parseColor("#FFFFFF")
            MUTED = Color.parseColor("#A3A3A3")
            BLACK = Color.parseColor("#FFFFFF")   // primary button bg in dark
            ON_BLACK = Color.parseColor("#000000") // primary button text in dark
            DISABLED_BG = Color.parseColor("#1F1F1F")
            DISABLED_TEXT = Color.parseColor("#737373")
            GREEN = Color.parseColor("#4ADE80")
            AMBER = Color.parseColor("#FBBF24")
            RED = Color.parseColor("#F87171")
        } else {
            BG = Color.parseColor("#FFFFFF")
            SURFACE = Color.parseColor("#FFFFFF")
            SURFACE2 = Color.parseColor("#F5F5F5")
            BORDER = Color.parseColor("#E5E5E5")
            TEXT = Color.parseColor("#111111")
            MUTED = Color.parseColor("#666666")
            BLACK = Color.parseColor("#111111")
            ON_BLACK = Color.parseColor("#FFFFFF")
            DISABLED_BG = Color.parseColor("#F0F0F0")
            DISABLED_TEXT = Color.parseColor("#8A8A8A")
            GREEN = Color.parseColor("#15803D")
            AMBER = Color.parseColor("#B45309")
            RED = Color.parseColor("#B91C1C")
        }
    }
}

enum class Screen { HOME, SETUP, PROJECT, FILES, CODE, PREVIEW, LOGS, SETTINGS, ABOUT }

class MainActivity : Activity() {

    private lateinit var content: FrameLayout
    private lateinit var titleView: TextView
    private lateinit var backBtn: TextView
    private lateinit var bottomNav: LinearLayout
    private lateinit var navDivider: View
    private lateinit var rootView: LinearLayout
    private val stack = ArrayList<Screen>()
    private var current: Screen = Screen.HOME
    private var webView: WebView? = null
    private var logTextView: TextView? = null
    private var setupStepView: TextView? = null
    private var setupProgress: ProgressBar? = null
    private var setupError: PlainError? = null
    private var lastSetupStep = "Preparing…"
    private var lastSetupPct = 0
    private var lastUpdateCheckMs = 0L
    private var updateCheckRunning = false
    private var updateCardShowing = false
    private var updateCardShownFor: String? = null

    private var currentProjectId: String? = null
    private var filesRelPath = ""
    private var showNodeModules = false
    private var codeRelPath = ""
    private var codeOriginal = ""
    private var codeEditor: EditText? = null
    private var envRevealed = false
    private var wrapCode = false
    @Volatile private var importCancelled = false
    private val outdatedChecked = HashSet<String>()

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun currentProject(): Project? =
        ProjectStore.list(this).firstOrNull { it.id == currentProjectId }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LogStore.init(this)
        Runtime.reconcile()
        applyTheme()

        val root = LinearLayout(this).apply {
            this@MainActivity.rootView = this
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(6))
        }
        backBtn = TextView(this).apply {
            text = "‹"
            textSize = 28f
            setTextColor(Ui.TEXT)
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(dp(28), dp(44))
            setOnClickListener { goBack() }
            contentDescription = "Back"
        }
        titleView = TextView(this).apply {
            text = "NodePocket"
            textSize = 18f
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
            setBackgroundColor(Ui.BG)
            setPadding(dp(16), dp(2), dp(16), dp(8))
        }
        bottomNav.addView(navItem("Projects") { showRoot(Screen.HOME) })
        bottomNav.addView(navItem("Settings") { showRoot(Screen.SETTINGS) })
        navDivider = View(this).apply {
            setBackgroundColor(Ui.BORDER)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        }
        root.addView(navDivider)
        root.addView(bottomNav)

        root.setOnApplyWindowInsetsListener { v, insets ->
            v.setPadding(0, insets.systemWindowInsetTop, 0, insets.systemWindowInsetBottom)
            insets
        }
        setContentView(root)

        Runtime.onStateChanged = {
            runOnUiThread {
                syncService()
                if (current != Screen.PREVIEW && current != Screen.SETUP &&
                    current != Screen.LOGS && current != Screen.CODE
                ) render()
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
        // singleTop: reopening a live activity runs onResume, not onCreate.
        // Checking only in onCreate is why v0.1.0 missed the v0.2.0 card.
        backgroundUpdateCheck()
        if (current != Screen.PREVIEW && current != Screen.SETUP && current != Screen.CODE) render()
    }

    override fun onDestroy() {
        Runtime.onStateChanged = null
        LogStore.listener = null
        webView?.destroy()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- theme

    private fun themeMode(): String =
        getSharedPreferences("nodepocket", MODE_PRIVATE).getString("theme", "system")
            ?: "system"

    private fun themeLabel(): String = when (themeMode()) {
        "light" -> "Light"; "dark" -> "Dark"; else -> "System"
    }

    private fun isDarkTheme(): Boolean = when (themeMode()) {
        "light" -> false
        "dark" -> true
        else -> (resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    private fun applyTheme() {
        Ui.apply(isDarkTheme())
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = if (Ui.dark) 0
        else View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or
            View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
    }

    private fun setThemeMode(mode: String) {
        getSharedPreferences("nodepocket", MODE_PRIVATE).edit()
            .putString("theme", mode).apply()
        applyTheme()
        render() // immediate, state and server untouched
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
        if (current == Screen.CODE && codeEditor != null &&
            codeEditor!!.text.toString() != codeOriginal
        ) {
            AlertDialog.Builder(this)
                .setTitle("Unsaved changes")
                .setMessage("Save your changes to $codeRelPath before leaving?")
                .setPositiveButton("Save") { _, _ -> if (saveCode()) popBack() }
                .setNegativeButton("Discard") { _, _ -> popBack() }
                .setNeutralButton("Stay", null)
                .show()
            return
        }
        if (current == Screen.FILES && filesRelPath.isNotEmpty()) {
            filesRelPath = filesRelPath.substringBeforeLast('/', "")
            render()
            return
        }
        popBack()
    }

    private fun popBack() {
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

    private fun rounded(color: Int, radius: Int = 14, stroke: Int? = null): GradientDrawable =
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
            setLineSpacing(0f, 1.3f)
        }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Ui.SURFACE, 14, Ui.BORDER)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    /** Primary action: black button, white text. Disabled: light grey, readable. */
    private fun primaryButton(label: String, enabled: Boolean = true, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            textSize = 15f
            isAllCaps = false
            setTextColor(if (enabled) Ui.ON_BLACK else Ui.DISABLED_TEXT)
            background = rounded(if (enabled) Ui.BLACK else Ui.DISABLED_BG, 12)
            isEnabled = enabled
            minHeight = dp(50)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
            setOnClickListener { onClick() }
        }

    /** Secondary action: white, hairline border, black text. */
    private fun quietButton(label: String, enabled: Boolean = true, onClick: () -> Unit) =
        Button(this).apply {
            text = label
            textSize = 15f
            isAllCaps = false
            setTextColor(if (enabled) Ui.TEXT else Ui.DISABLED_TEXT)
            background = rounded(if (enabled) Ui.SURFACE else Ui.DISABLED_BG, 12, Ui.BORDER)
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
        return ScrollView(this).apply { setBackgroundColor(Ui.BG); addView(col) }
    }

    private fun projectStatus(p: Project): Pair<String, Int> = when {
        Runtime.installRunning && Runtime.installProjectId == p.id ->
            "Installing packages…" to Ui.AMBER
        Runtime.serverProjectId == p.id && Runtime.serverState == ServerState.RUNNING ->
            ("● Running · http://127.0.0.1:${Runtime.serverPort}/" +
                if (Sharing.state == ShareState.SHARING && Sharing.projectId == p.id)
                    " · sharing publicly" else "") to Ui.GREEN
        Runtime.serverProjectId == p.id && Runtime.serverState == ServerState.STARTING ->
            "Starting…" to Ui.AMBER
        Runtime.serverProjectId == p.id && Runtime.serverState == ServerState.ERROR ->
            "Error — open to see why" to Ui.RED
        else -> "Stopped" to Ui.MUTED
    }

    private fun errorCard(err: PlainError, col: LinearLayout, project: Project?) {
        val c = card()
        c.addView(text(err.title, 15f, Ui.RED, bold = true))
        c.addView(spacer(4))
        c.addView(text(err.detail, 14f, Ui.TEXT))
        when (err.action) {
            "Install packages" -> if (project != null)
                c.addView(primaryButton("Install packages") { doInstall(project) })
            "Use another port" -> if (project != null)
                c.addView(primaryButton("Use another port and run") {
                    Runtime.startServer(this, project, Runtime.freePort())
                })
            "View logs" -> c.addView(quietButton("View logs") { navigate(Screen.LOGS) })
            "Retry" -> c.addView(quietButton("Retry") { render() })
        }
        col.addView(c)
    }

    // ---------------------------------------------------------------- render

    private fun render() {
        // GONE (not INVISIBLE) so root titles align with the 16dp content grid.
        backBtn.visibility = if (stack.isEmpty()) View.GONE else View.VISIBLE
        val showNav = current == Screen.HOME || current == Screen.SETTINGS
        bottomNav.visibility = if (showNav) View.VISIBLE else View.GONE
        navDivider.visibility = bottomNav.visibility
        rootView.setBackgroundColor(Ui.BG)
        bottomNav.setBackgroundColor(Ui.BG)
        navDivider.setBackgroundColor(Ui.BORDER)
        titleView.setTextColor(Ui.TEXT)
        backBtn.setTextColor(Ui.TEXT)
        for (i in 0 until bottomNav.childCount) {
            val item = bottomNav.getChildAt(i) as TextView
            val active = (i == 0 && current == Screen.HOME) || (i == 1 && current == Screen.SETTINGS)
            item.setTextColor(if (active) Ui.TEXT else Ui.MUTED)
            item.typeface = Typeface.create(
                if (active) "sans-serif-medium" else "sans-serif", Typeface.NORMAL
            )
        }
        titleView.text = when (current) {
            Screen.HOME -> "NodePocket"
            Screen.SETUP -> "Set up Node.js"
            Screen.PROJECT -> currentProject()?.name ?: "Project"
            Screen.FILES -> "Files"
            Screen.CODE -> codeRelPath.substringAfterLast('/')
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
            Screen.FILES -> filesScreen()
            Screen.CODE -> codeScreen()
            Screen.PREVIEW -> previewScreen()
            Screen.LOGS -> logsScreen()
            Screen.SETTINGS -> settingsScreen()
            Screen.ABOUT -> aboutScreen()
        })
    }

    private fun homeScreen(): View = scrollPage {
        addView(text("Build and test a Node.js website from your phone.", 19f, Ui.TEXT, bold = true))
        addView(spacer(4))
        addView(text("No computer. No terminal commands.", 14f, Ui.MUTED))
        addView(spacer(16))

        if (!Runtime.isSetupDone(this@MainActivity)) {
            val c = card()
            c.addView(text("First, set up Node.js", 15f, Ui.TEXT, bold = true))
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
            addView(text(
                "Node ${Runtime.nodeVersion(this@MainActivity) ?: "?"} · " +
                    "npm ${Runtime.npmVersion(this@MainActivity) ?: "?"} · " +
                    "Alpine ${Runtime.ALPINE_VERSION}",
                13f, Ui.MUTED
            ))
            addView(spacer(12))
            val projects = ProjectStore.list(this@MainActivity)
            if (projects.isEmpty()) {
                addView(text(
                    "No projects yet. Create the Express template, or import a " +
                        "Node.js project folder you made somewhere else.",
                    14f, Ui.MUTED
                ))
                addView(spacer(8))
            }
            for (p in projects) {
                val (status, color) = projectStatus(p)
                val c = card()
                c.addView(text(p.name, 16f, Ui.TEXT, bold = true))
                c.addView(spacer(2))
                c.addView(text(
                    status + " · " + when {
                        !ProjectStore.packageJsonValid(p.dir) -> "package.json problem"
                        ProjectStore.packagesInstalled(p.dir) -> "packages installed"
                        else -> "packages not installed"
                    },
                    13f, color
                ))
                c.setOnClickListener { openProject(p) }
                addView(c)
            }
            addView(primaryButton("Import folder") { startImportPicker() })
            addView(quietButton("Create Express website") {
                val p = Runtime.createExpressProject(this@MainActivity)
                openProject(p)
            })
            addView(spacer(4))
            addView(text(
                "Import copies the folder into NodePocket (node_modules is skipped — " +
                    "tap Install packages after). Your original folder is not changed.",
                12f, Ui.MUTED
            ))
        }

        addView(spacer(12))
        addView(text("Only run code you trust", 14f, Ui.TEXT, bold = true))
        addView(spacer(2))
        addView(text(
            "NodePocket runs project code on your phone with the app's own permissions. " +
                "The Linux layer (PRoot) is a compatibility tool, not a security sandbox.",
            13f, Ui.MUTED
        ))
    }

    private fun openProject(p: Project) {
        currentProjectId = p.id
        filesRelPath = ""
        navigate(Screen.PROJECT)
        if (p.imported && !ProjectStore.trustShown(this, p.id)) {
            ProjectStore.markTrustShown(this, p.id)
            AlertDialog.Builder(this)
                .setTitle("Imported project")
                .setMessage(
                    "'${p.name}' was copied into NodePocket. Nothing runs until you " +
                        "tap Install packages or Run. Only run code you trust — it runs " +
                        "with this app's permissions."
                )
                .setPositiveButton("Got it", null)
                .show()
        }
        maybeCheckOutdated(p)
    }

    private fun maybeCheckOutdated(p: Project) {
        if (!Runtime.isSetupDone(this)) return
        if (!ProjectStore.packagesInstalled(p.dir)) return
        if (p.id in outdatedChecked) return
        outdatedChecked.add(p.id)
        Runtime.checkOutdated(this, p) {
            runOnUiThread { if (current == Screen.PROJECT) render() }
        }
    }

    // ---------------------------------------------------------------- import

    private fun startImportPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQ_IMPORT_FOLDER)
        } catch (e: Exception) {
            Toast.makeText(this, "No folder picker found on this phone", Toast.LENGTH_LONG).show()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_IMPORT_FOLDER || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        importCancelled = false
        val progressText = text("Copying project folder…", 15f, Ui.TEXT)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Importing folder")
            .setView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(24), dp(16), dp(24), dp(8))
                addView(progressText)
                addView(text(
                    "Copying into NodePocket. node_modules and .git are skipped.",
                    13f, Ui.MUTED
                ))
            })
            .setNegativeButton("Cancel") { _, _ -> importCancelled = true }
            .setCancelable(false)
            .show()
        thread {
            try {
                val result = Importer.importFolder(
                    this, uri, isCancelled = { importCancelled }
                ) { files, bytes ->
                    runOnUiThread {
                        progressText.text =
                            "Copying project folder… $files files, ${bytes / (1024 * 1024)} MB"
                    }
                }
                runOnUiThread {
                    dialog.dismiss()
                    Toast.makeText(
                        this,
                        "Imported '${result.project.name}' (${result.fileCount} files" +
                            (if (result.skippedNodeModules)
                                ", node_modules skipped — tap Install packages" else "") + ")",
                        Toast.LENGTH_LONG
                    ).show()
                    openProject(result.project)
                }
            } catch (e: PlainError) {
                runOnUiThread {
                    dialog.dismiss()
                    AlertDialog.Builder(this)
                        .setTitle(e.title)
                        .setMessage(e.detail)
                        .setPositiveButton("Close", null)
                        .show()
                    render()
                }
            }
        }
    }

    // ----------------------------------------------------------------- setup

    private fun setupScreen(): View = scrollPage {
        val c = card()
        setupStepView = text(
            if (Runtime.isSetupDone(this@MainActivity)) "Setup complete" else lastSetupStep,
            15f, Ui.TEXT, bold = true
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
            ec.addView(text(err.title, 15f, Ui.RED, bold = true))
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

    // --------------------------------------------------------------- project

    private fun projectScreen(): View {
        val p = currentProject() ?: return scrollPage {
            addView(text("This project no longer exists.", 15f, Ui.MUTED))
            addView(primaryButton("Back to projects") { showRoot(Screen.HOME) })
        }
        return scrollPage {
            val (status, color) = projectStatus(p)
            val installed = ProjectStore.packagesInstalled(p.dir)
            val pkgValid = ProjectStore.packageJsonValid(p.dir)
            val startCmd = ProjectStore.startCommand(p.dir)
            val isThisRunning = Runtime.serverProjectId == p.id &&
                (Runtime.serverState == ServerState.RUNNING ||
                    Runtime.serverState == ServerState.STARTING)
            val otherRunning = Runtime.serverProjectId != null &&
                Runtime.serverProjectId != p.id &&
                (Runtime.serverState == ServerState.RUNNING ||
                    Runtime.serverState == ServerState.STARTING)
            val installingThis = Runtime.installRunning && Runtime.installProjectId == p.id

            val c = card()
            c.addView(text("Status", 12f, Ui.MUTED))
            c.addView(text(status, 16f, color, bold = true))
            c.addView(spacer(4))
            c.addView(text(
                when {
                    !pkgValid -> "package.json is missing or invalid — fix it in Files. " +
                        "Install and Run are off until it is valid."
                    installed -> "Packages: installed"
                    else -> "Packages: not installed yet"
                },
                13f, Ui.MUTED
            ))
            if (startCmd != null) c.addView(text("Run command: $startCmd", 13f, Ui.MUTED))
            addView(c)

            Runtime.serverError?.let {
                if (Runtime.serverState == ServerState.ERROR &&
                    Runtime.serverProjectId == p.id
                ) errorCard(it, this, p)
            }

            // npm package updates: auto-shown, tap to install (never silent).
            val outdated = Runtime.cachedOutdated(p.id).orEmpty()
            if (installed && outdated.isNotEmpty() && !installingThis) {
                val uc = card()
                uc.addView(text(
                    "${outdated.size} package update${if (outdated.size == 1) "" else "s"} available",
                    15f, Ui.TEXT, bold = true
                ))
                uc.addView(spacer(4))
                for (o in outdated.take(10)) {
                    uc.addView(text(
                        "${o.name}: ${o.current} → ${o.latest}" +
                            if (o.beyondRange) " (new major, outside package.json range)" else "",
                        13f, Ui.MUTED
                    ))
                }
                if (outdated.size > 10)
                    uc.addView(text("…and ${outdated.size - 10} more", 13f, Ui.MUTED))
                uc.addView(spacer(4))
                uc.addView(text(
                    "Updates install only when you tap — nothing changes by itself.",
                    12f, Ui.MUTED
                ))
                val inRange = outdated.filter { !it.beyondRange }
                val beyond = outdated.filter { it.beyondRange }
                if (inRange.isNotEmpty()) {
                    uc.addView(primaryButton("Update packages") {
                        doUpdatePackages(p, emptyList())
                    })
                }
                if (beyond.isNotEmpty()) {
                    uc.addView(quietButton("Update all to latest (may break things)") {
                        AlertDialog.Builder(this@MainActivity)
                            .setTitle("Update to latest?")
                            .setMessage(
                                beyond.joinToString("\n") {
                                    "${it.name}: ${it.current} → ${it.latest}"
                                } + "\n\nThese are outside your package.json ranges and " +
                                    "may break your project. package.json will be changed."
                            )
                            .setPositiveButton("Update to latest") { _, _ ->
                                doUpdatePackages(p, beyond.map { it.name })
                            }
                            .setNegativeButton("Cancel", null)
                            .show()
                    })
                }
                addView(uc)
            } else if (installed && Runtime.outdatedChecking == p.id) {
                addView(text("Checking for package updates…", 12f, Ui.MUTED))
                addView(spacer(8))
            }

            if (otherRunning) {
                addView(text(
                    "'${Runtime.serverProjectName}' is running. Stop it before running " +
                        "another project — one server at a time.",
                    13f, Ui.AMBER
                ))
                addView(spacer(4))
            }

            // One primary action per state.
            when {
                installingThis -> addView(primaryButton("Installing packages…", enabled = false) {})
                !installed -> addView(primaryButton(
                    "Install packages", enabled = pkgValid && !Runtime.installRunning
                ) { doInstall(p) })
                isThisRunning -> addView(primaryButton("Stop server") { doStop() })
                else -> addView(primaryButton(
                    "Run server",
                    enabled = pkgValid && startCmd != null && !otherRunning && !Runtime.installRunning
                ) { doRun(p) })
            }
            if (installed && !isThisRunning && !installingThis) {
                addView(quietButton("Reinstall packages", enabled = !Runtime.installRunning) {
                    doInstall(p)
                })
            }
            if (isThisRunning && Runtime.serverState == ServerState.RUNNING) {
                addView(quietButton("Preview website") { navigate(Screen.PREVIEW) })
            }
            if (isThisRunning && Runtime.serverState == ServerState.RUNNING) {
                sharingCard(this, p)
            }
            addView(quietButton("Files") {
                filesRelPath = ""
                navigate(Screen.FILES)
            })
            addView(quietButton("Logs") { navigate(Screen.LOGS) })
            addView(spacer(8))
            addView(text(
                if (Sharing.state == ShareState.SHARING && Sharing.projectId == p.id)
                    "Sharing publicly: anyone with the link can open this website " +
                        "while your phone and internet stay on. It uses battery and data."
                else
                    "The server listens only on this phone (127.0.0.1) until you " +
                        "share it publicly. A notification keeps it running while " +
                        "you switch apps; it uses some battery.",
                12f, Ui.MUTED
            ))
            addView(spacer(16))
            addView(quietButton("Rename project") { renameProject(p) })
            addView(quietButton("Delete project", enabled = !isThisRunning) {
                if (isThisRunning) {
                    Toast.makeText(
                        this@MainActivity, "Stop the server first", Toast.LENGTH_SHORT
                    ).show()
                } else {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle("Delete '${p.name}'?")
                        .setMessage(
                            "The copy inside NodePocket will be deleted. " +
                                "Your original folder on the phone is not touched."
                        )
                        .setPositiveButton("Delete") { _, _ ->
                            thread {
                                ProjectStore.delete(this@MainActivity, p)
                                runOnUiThread { showRoot(Screen.HOME) }
                            }
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            })
        }
    }

    // ------------------------------------------------------- public sharing

    private fun sharingCard(col: LinearLayout, p: Project) {
        val mine = Sharing.projectId == p.id
        when {
            mine && Sharing.state == ShareState.SHARING && Sharing.link != null -> {
                val link = Sharing.link!!
                val c = card()
                c.addView(text("● Sharing publicly", 15f, Ui.GREEN, bold = true))
                c.addView(spacer(4))
                c.addView(text(link, 14f, Ui.TEXT).apply { setTextIsSelectable(true) })
                c.addView(spacer(4))
                c.addView(text(
                    "Anyone with this link can open your website from anywhere. " +
                        "It works while this phone and internet stay on, and the " +
                        "link changes every time you share." +
                        if (Sharing.passwordProtected) " Password protection is on." else "",
                    12f, Ui.MUTED
                ))
                Sharing.statusNote?.let {
                    c.addView(spacer(4))
                    c.addView(text(it, 12f, Ui.AMBER))
                }
                qrBitmap(link)?.let { bmp ->
                    val iv = ImageView(this).apply {
                        setImageBitmap(bmp)
                        contentDescription = "QR code for the public link"
                        layoutParams = LinearLayout.LayoutParams(dp(180), dp(180))
                            .apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = dp(12) }
                    }
                    c.addView(iv)
                    c.addView(text("Scan to open on another phone", 11f, Ui.MUTED)
                        .apply { gravity = Gravity.CENTER })
                }
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                row.addView(quietButton("Copy link") {
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("NodePocket public link", link))
                    Toast.makeText(this, "Link copied", Toast.LENGTH_SHORT).show()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    ).apply { rightMargin = dp(8) }
                })
                row.addView(quietButton("Share link") {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, link)
                    }
                    startActivity(Intent.createChooser(intent, "Share public link"))
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    )
                })
                c.addView(row)
                c.addView(spacer(8))
                c.addView(text(
                    "Visitor requests: ${Sharing.visitorCount}", 13f, Ui.TEXT, bold = true
                ))
                val log = Sharing.visitorLog.takeLast(5)
                if (log.isEmpty()) {
                    c.addView(text("No visitors yet.", 12f, Ui.MUTED))
                } else {
                    for (line in log) c.addView(text(line, 12f, Ui.MUTED).apply {
                        typeface = Typeface.MONOSPACE
                    })
                }
                c.addView(primaryButton("Stop sharing") { Sharing.stop() })
                col.addView(c)
            }
            mine && Sharing.state == ShareState.DOWNLOADING -> {
                val c = card()
                c.addView(text("Preparing to share", 15f, Ui.TEXT, bold = true))
                c.addView(spacer(4))
                c.addView(text(
                    (Sharing.statusNote ?: "Downloading the sharing tool…") +
                        " ${Sharing.downloadPct}%",
                    13f, Ui.MUTED
                ))
                c.addView(primaryButton("Cancel download") { Sharing.cancelDownload() })
                col.addView(c)
            }
            mine && Sharing.state == ShareState.STARTING -> {
                val c = card()
                c.addView(text("Creating your public link…", 15f, Ui.TEXT, bold = true))
                c.addView(spacer(4))
                c.addView(text(
                    Sharing.statusNote ?: "Connecting to the free tunnel service…",
                    13f, Ui.MUTED
                ))
                c.addView(primaryButton("Cancel") { Sharing.stop() })
                col.addView(c)
            }
            mine && Sharing.state == ShareState.ERROR && Sharing.error != null -> {
                errorCard(Sharing.error!!, col, p)
                col.addView(quietButton("Share publicly") { shareDialog(p) })
            }
            else -> {
                col.addView(quietButton("Share publicly") { shareDialog(p) })
            }
        }
    }

    /** Explanation + optional password. Sharing only ever starts from here. */
    private fun shareDialog(p: Project) {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(4))
        }
        layout.addView(text(
            "This creates a public link to your website. Anyone who has the " +
                "link can open it from any country, phone or network — they " +
                "install nothing.\n\n" +
                "• Your phone and internet must stay on; the website lives on " +
                "this phone.\n" +
                "• The link is new every time you share.\n" +
                "• It uses a free tunnel service (${Sharing.provider.displayName}): " +
                "no account, no cost, but no uptime promise — for testing and " +
                "sharing, not production hosting.\n" +
                "• Sharing uses battery and data." +
                if (!Sharing.provider.isToolReady(this))
                    "\n• First time only: downloads the sharing tool " +
                        "(${Sharing.provider.toolDownloadSize()}, checksum-verified)."
                else "",
            14f, Ui.TEXT
        ))
        val passwordInput = EditText(this).apply {
            hint = "Password for visitors"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(Ui.TEXT)
            visibility = View.GONE
        }
        val usePassword = CheckBox(this).apply {
            text = "Protect with a password"
            textSize = 15f
            setTextColor(Ui.TEXT)
            setOnCheckedChangeListener { _, checked ->
                passwordInput.visibility = if (checked) View.VISIBLE else View.GONE
            }
        }
        layout.addView(spacer(8))
        layout.addView(usePassword)
        layout.addView(passwordInput)
        val scroll = ScrollView(this).apply { addView(layout) }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Share publicly?")
            .setView(scroll)
            .setPositiveButton("Start sharing", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pw = if (usePassword.isChecked) passwordInput.text.toString() else null
                if (usePassword.isChecked && pw.isNullOrEmpty()) {
                    Toast.makeText(
                        this, "Type a password, or turn password protection off",
                        Toast.LENGTH_LONG
                    ).show()
                    return@setOnClickListener
                }
                dialog.dismiss()
                Sharing.start(this, p, pw)
            }
        }
        dialog.show()
    }

    /** QR bitmap with quiet zone; always black on white for scanning. */
    private fun qrBitmap(link: String): Bitmap? {
        val modules = QrCode.encode(link) ?: return null
        val quiet = 4
        val scale = 8
        val size = (modules.size + quiet * 2) * scale
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        for (y in modules.indices) for (x in modules.indices) {
            if (modules[y][x]) {
                for (dy in 0 until scale) for (dx in 0 until scale) {
                    bmp.setPixel((x + quiet) * scale + dx, (y + quiet) * scale + dy, Color.BLACK)
                }
            }
        }
        return bmp
    }

    private fun renameProject(p: Project) {
        val input = EditText(this).apply {
            setText(p.name)
            setTextColor(Ui.TEXT)
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle("Rename project")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    ProjectStore.saveMeta(this, p.copy(name = name))
                    render()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun doInstall(p: Project) {
        Runtime.installPackages(this, p) { err -> afterNpm(p, err, "Packages installed") }
        render()
    }

    private fun doUpdatePackages(p: Project, toLatest: List<String>) {
        Runtime.updatePackages(this, p, toLatest) { err ->
            afterNpm(p, err, "Packages updated")
            outdatedChecked.remove(p.id)
            maybeCheckOutdated(p)
        }
        render()
    }

    private fun afterNpm(p: Project, err: PlainError?, okMsg: String) {
        runOnUiThread {
            if (err != null) {
                AlertDialog.Builder(this)
                    .setTitle(err.title)
                    .setMessage(err.detail)
                    .setPositiveButton("View logs") { _, _ -> navigate(Screen.LOGS) }
                    .setNegativeButton("Close", null)
                    .show()
            } else {
                Toast.makeText(this, okMsg, Toast.LENGTH_SHORT).show()
            }
            if (current == Screen.PROJECT) render()
        }
    }

    private fun doRun(p: Project) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        Runtime.startServer(this, p)
        render()
    }

    private fun doStop() {
        Runtime.stopServer(this)
        stopService(Intent(this, ServerService::class.java))
        render()
    }

    private fun syncService() {
        when (Runtime.serverState) {
            ServerState.STARTING, ServerState.RUNNING -> {
                val intent = Intent(this, ServerService::class.java)
                    .putExtra(ServerService.EXTRA_PORT, Runtime.serverPort)
                    .putExtra(ServerService.EXTRA_PROJECT, Runtime.serverProjectName ?: "")
                    .putExtra(
                        ServerService.EXTRA_SHARING,
                        Sharing.state == ShareState.SHARING
                    )
                    .putExtra(ServerService.EXTRA_LINK, Sharing.link ?: "")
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

    // ----------------------------------------------------------------- files

    private fun filesScreen(): View {
        val p = currentProject() ?: return scrollPage {
            addView(text("This project no longer exists.", 15f, Ui.MUTED))
        }
        val dir = if (filesRelPath.isEmpty()) p.dir else File(p.dir, filesRelPath)
        return scrollPage {
            addView(text(
                p.name + if (filesRelPath.isEmpty()) "" else " / " + filesRelPath.replace('/', '›'),
                13f, Ui.MUTED
            ))
            addView(spacer(8))
            val entries = (dir.listFiles() ?: emptyArray())
                .filter { showNodeModules || it.name != "node_modules" }
                .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
            if (entries.isEmpty()) {
                addView(text("This folder is empty.", 14f, Ui.MUTED))
            }
            for (f in entries) {
                val row = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), dp(13), dp(4), dp(13))
                    setOnClickListener {
                        val rel = if (filesRelPath.isEmpty()) f.name
                        else "$filesRelPath/${f.name}"
                        if (f.isDirectory) {
                            filesRelPath = rel
                            render()
                        } else {
                            codeRelPath = rel
                            envRevealed = false
                            navigate(Screen.CODE)
                        }
                    }
                }
                row.addView(text(
                    if (f.isDirectory) "▸" else "·", 16f, Ui.MUTED
                ).apply {
                    layoutParams = LinearLayout.LayoutParams(dp(24), ViewGroup.LayoutParams.WRAP_CONTENT)
                })
                row.addView(text(f.name, 15f, Ui.TEXT).apply {
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(text(
                    if (f.isDirectory) "folder" else humanSize(f.length()),
                    12f, Ui.MUTED
                ))
                addView(row)
                addView(View(this@MainActivity).apply {
                    setBackgroundColor(Ui.BORDER)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
                    )
                })
            }
            addView(spacer(12))
            addView(quietButton(
                if (showNodeModules) "Hide node_modules" else "Show node_modules"
            ) {
                showNodeModules = !showNodeModules
                render()
            })
        }
    }

    private fun humanSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> "${bytes / 1024} KB"
        else -> "${bytes / (1024 * 1024)} MB"
    }

    // ------------------------------------------------------------------ code

    private fun codeScreen(): View {
        val p = currentProject()
        val file = if (p == null) null else File(p.dir, codeRelPath)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
            setPadding(dp(16), dp(4), dp(16), dp(16))
        }
        if (p == null || file == null || !file.exists()) {
            col.addView(text("This file no longer exists.", 15f, Ui.MUTED))
            return col
        }
        col.addView(text("$codeRelPath · ${humanSize(file.length())}", 12f, Ui.MUTED))
        col.addView(spacer(8))

        if (ImportLogic.isEnvFile(file.name) && !envRevealed) {
            col.addView(text(
                "This file may contain secrets, so it is hidden. " +
                    "Only reveal it if nobody is watching your screen.",
                14f, Ui.MUTED
            ))
            col.addView(primaryButton("Reveal file") {
                envRevealed = true
                render()
            })
            codeEditor = null
            return col
        }
        if (file.length() > 512 * 1024) {
            col.addView(text(
                "This file is ${humanSize(file.length())} — too big to open here. " +
                    "NodePocket opens text files up to 512 KB.",
                14f, Ui.MUTED
            ))
            codeEditor = null
            return col
        }
        val bytes = try { file.readBytes() } catch (e: Exception) { ByteArray(0) }
        if (bytes.take(8192).any { it == 0.toByte() }) {
            col.addView(text(
                "This looks like a binary file, not text, so it cannot be shown here.",
                14f, Ui.MUTED
            ))
            codeEditor = null
            return col
        }
        val content = String(bytes, Charsets.UTF_8)
        codeOriginal = content
        val editor = EditText(this).apply {
            setText(content)
            textSize = 13f
            typeface = Typeface.MONOSPACE
            setTextColor(Ui.TEXT)
            setBackgroundColor(Ui.BG)
            gravity = Gravity.TOP or Gravity.START
            setHorizontallyScrolling(!wrapCode)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        codeEditor = editor
        if (wrapCode) {
            col.addView(editor)
        } else {
            val hscroll = HorizontalScrollView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
                )
                addView(editor.apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
                    )
                })
            }
            col.addView(hscroll)
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(primaryButton("Save") {
            if (saveCode()) Toast.makeText(this, "Saved", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = dp(8) }
        })
        row.addView(quietButton(if (wrapCode) "No wrap" else "Wrap lines") {
            // Keep unsaved edits across the toggle.
            codeOriginal = editor.text.toString()
            wrapCode = !wrapCode
            render()
            codeEditor?.setText(codeOriginal)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        col.addView(row)
        return col
    }

    private fun saveCode(): Boolean {
        val p = currentProject() ?: return false
        val editor = codeEditor ?: return false
        return try {
            File(p.dir, codeRelPath).writeText(editor.text.toString())
            codeOriginal = editor.text.toString()
            LogStore.add("Saved $codeRelPath")
            true
        } catch (e: Exception) {
            Toast.makeText(this, "Could not save: ${e.message}", Toast.LENGTH_LONG).show()
            false
        }
    }

    // --------------------------------------------------------------- preview

    private fun previewScreen(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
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
            setTextColor(Ui.TEXT)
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
            setBackgroundColor(Ui.BG)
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
            background = rounded(Ui.SURFACE2, 12, Ui.BORDER)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        logTextView = text(LogStore.text().ifEmpty { "No logs yet." }, 12f, Ui.TEXT)
            .apply { typeface = Typeface.MONOSPACE }
        scroll.addView(logTextView)
        col.addView(scroll)
        scroll.post { scroll.fullScroll(View.FOCUS_DOWN) }
        return col
    }

    // -------------------------------------------------------------- settings

    private fun settingsRow(
        col: LinearLayout, title: String, sub: String, onClick: (() -> Unit)? = null
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(13), dp(4), dp(13))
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
        val projects = ProjectStore.list(this@MainActivity)
        val projMb = projects.sumOf { Runtime.dirSize(it.dir) } / (1024 * 1024)

        settingsRow(this, "Appearance", "Theme: ${themeLabel()} · tap to change") {
            val options = arrayOf("Light", "Dark", "System")
            val currentIdx = when (themeMode()) {
                "light" -> 0; "dark" -> 1; else -> 2
            }
            AlertDialog.Builder(this@MainActivity)
                .setTitle("Appearance")
                .setSingleChoiceItems(options, currentIdx) { dialog, which ->
                    setThemeMode(arrayOf("light", "dark", "system")[which])
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }
        settingsRow(this, "App update",
            "Version ${Updater.currentVersion(this@MainActivity)} · tap to check GitHub") {
            Toast.makeText(this@MainActivity, "Checking for updates…", Toast.LENGTH_SHORT).show()
            thread {
                val info = Updater.check(this@MainActivity, force = true)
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
        settingsRow(this, "Project storage",
            "${projects.size} project${if (projects.size == 1) "" else "s"} · $projMb MB")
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
                "• Express template dependency (MIT, installed by npm)\n" +
                "• cloudflared ${CloudflareQuickTunnel.VERSION} (Apache-2.0, " +
                "downloaded only when you first share publicly, checksum-verified)\n\n" +
                "Full notices are in THIRD_PARTY_NOTICES.md in the source repository.\n\n" +
                "Honest limits: this is for learning, building and testing — not production " +
                "hosting. Not every npm package works on Android, especially packages with " +
                "native binaries. Only run code you trust: project code runs with this " +
                "app's permissions.",
            14f, Ui.TEXT
        ))
    }

    // ---------------------------------------------------------------- updater

    /**
     * Silent update check on open AND resume. Throttled to once per
     * 15 minutes after a successful check, but a failed check (offline,
     * GitHub rate limit) retries after 2 minutes. Never shows the same
     * card twice in one session, never stacks dialogs.
     */
    private fun backgroundUpdateCheck() {
        val now = System.currentTimeMillis()
        if (updateCheckRunning || updateCardShowing) return
        if (now - lastUpdateCheckMs < updateCheckIntervalMs) return
        updateCheckRunning = true
        thread {
            val result = Updater.checkDetailed(this)
            updateCheckRunning = false
            lastUpdateCheckMs = System.currentTimeMillis()
            updateCheckIntervalMs = when (result) {
                is UpdateCheck.Failed -> 2 * 60 * 1000L
                else -> 15 * 60 * 1000L
            }
            if (result is UpdateCheck.Available &&
                result.info.version != updateCardShownFor
            ) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed && !updateCardShowing) {
                        updateCardShownFor = result.info.version
                        showUpdateCard(result.info)
                    }
                }
            }
        }
    }

    private var updateCheckIntervalMs = 0L

    /**
     * Update card (v0.3.1 redesign after Bishal's report): a real card with
     * an explicitly sized Dialog window, ALL features in a vertical scroll
     * list, and a fixed footer (Download and install / Later / Skip) that
     * long release notes can never push off-screen. In-app download shows
     * a progress bar with % and MB, can be cancelled, and errors offer a
     * plain retry. Used by both the background check and Settings.
     *
     * Root cause of the old one-line pill: the previous card set
     * layoutParams (320x440dp) on its content view but never called
     * dialog.window.setLayout(...). A Dialog window is not sized by its
     * content's layoutParams, so on Bishal's phone the window collapsed to
     * a narrow strip and the buttons were unreachable.
     */
    private fun showUpdateCard(info: UpdateInfo) {
        if (updateCardShowing) return
        updateCardShowing = true
        val dialog = Dialog(this)
        var download: Updater.DownloadHandle? = null
        dialog.setOnDismissListener {
            updateCardShowing = false
            download?.cancel()
        }

        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Ui.cardColor(), 20, Ui.BORDER)
            setPadding(dp(20), dp(20), dp(20), dp(16))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        col.addView(text("Update available", 17f, Ui.TEXT, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        val sizeNote = if (info.apkSize > 0)
            " · ${UpdateLogic.formatMb(info.apkSize)}" else ""
        col.addView(text(
            "NodePocket ${info.version} is ready to install$sizeNote.",
            13f, Ui.MUTED
        ).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        col.addView(text("What's new — scroll to read all", 12f, Ui.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
        })

        // Scrollable feature list: takes the flexible middle space only.
        val featureCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(10))
        }
        for (feature in info.features) {
            featureCol.addView(text("•  $feature", 14f, Ui.TEXT).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            })
        }
        val featureScroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            ).apply { topMargin = dp(8) }
            background = rounded(Ui.SURFACE2, 12, Ui.BORDER)
            isVerticalScrollBarEnabled = true
            addView(featureCol, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        col.addView(featureScroll)

        // Fixed footer: progress (hidden until downloading), primary, Later/Skip.
        val progressBar = ProgressBar(
            this, null, android.R.attr.progressBarStyleHorizontal
        ).apply {
            max = 100
            progress = 0
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(12) }
            visibility = View.GONE
        }
        val progressText = text("", 13f, Ui.MUTED).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
            visibility = View.GONE
        }
        col.addView(progressBar)
        col.addView(progressText)

        lateinit var primary: Button
        lateinit var cancelBtn: Button
        lateinit var laterBtn: Button
        lateinit var skipBtn: Button

        fun setBusy(busy: Boolean) {
            primary.isEnabled = !busy
            primary.setTextColor(if (busy) Ui.DISABLED_TEXT else Ui.ON_BLACK)
            primary.background = rounded(
                if (busy) Ui.DISABLED_BG else Ui.BLACK, 12)
            laterBtn.isEnabled = !busy
            skipBtn.isEnabled = !busy
            cancelBtn.visibility = if (busy) View.VISIBLE else View.GONE
        }

        lateinit var startDownload: () -> Unit
        startDownload = {
            progressBar.visibility = View.VISIBLE
            progressText.visibility = View.VISIBLE
            progressBar.progress = 0
            progressText.setTextColor(Ui.MUTED)
            progressText.text = "Starting download…"
            setBusy(true)
            download = Updater.downloadAndInstall(this, info,
                onProgress = { done, total ->
                    runOnUiThread {
                        progressBar.progress = UpdateLogic.percent(done, total)
                        progressText.text = UpdateLogic.progressLine(done, total)
                    }
                },
                onInstallerOpened = {
                    runOnUiThread {
                        setBusy(false)
                        progressText.setTextColor(Ui.MUTED)
                        progressText.text =
                            "Installer opened. Tap Install there to finish updating."
                        primary.text = "Download and install"
                    }
                },
                onNeedPermission = {
                    runOnUiThread {
                        setBusy(false)
                        progressText.setTextColor(Ui.MUTED)
                        progressText.text = "Downloaded and verified. Android needs " +
                            "your permission before NodePocket can install updates: " +
                            "tap Allow installs, turn it on, come back and tap " +
                            "Install update. The download is kept, so it will not " +
                            "download again."
                        primary.text = "Allow installs"
                        primary.setOnClickListener {
                            try {
                                startActivity(Updater.installPermissionIntent(this))
                            } catch (e: Exception) {
                                progressText.setTextColor(Ui.RED)
                                progressText.text = "Could not open Android settings. " +
                                    "Open Settings → Apps → NodePocket → Install " +
                                    "unknown apps, allow it, then tap Install update."
                            }
                            // Next tap installs (reusing the verified download).
                            primary.text = "Install update"
                            primary.setOnClickListener { startDownload() }
                        }
                    }
                },
                onCancelled = {
                    runOnUiThread {
                        setBusy(false)
                        progressBar.progress = 0
                        progressText.setTextColor(Ui.MUTED)
                        progressText.text = "Download cancelled. Nothing was installed."
                        primary.text = "Download and install"
                    }
                },
                onError = { msg ->
                    runOnUiThread {
                        setBusy(false)
                        progressText.setTextColor(Ui.RED)
                        progressText.text = msg
                        primary.text = "Try again"
                    }
                })
        }
        primary = primaryButton("Download and install") { startDownload() }
        col.addView(primary)

        cancelBtn = quietButton("Cancel download") { download?.cancel() }
        cancelBtn.visibility = View.GONE
        col.addView(cancelBtn)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        laterBtn = quietButton("Later") { dialog.dismiss() }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            ).apply { rightMargin = dp(8) }
        }
        skipBtn = quietButton("Skip this version") {
            Updater.skipVersion(this, info.version)
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(laterBtn)
        row.addView(skipBtn)
        col.addView(row)

        dialog.setContentView(col, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        dialog.show()
        // Explicit window size AFTER show(): this is the actual fix. The
        // window must not depend on content layoutParams to size itself.
        val metrics = resources.displayMetrics
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(
                UpdateLogic.cardWidthPx(metrics.widthPixels, metrics.density),
                UpdateLogic.cardHeightPx(metrics.heightPixels, metrics.density)
            )
            setGravity(Gravity.CENTER)
            setDimAmount(0.55f)
        }
    }

    companion object {
        private const val REQ_IMPORT_FOLDER = 41
    }
}
