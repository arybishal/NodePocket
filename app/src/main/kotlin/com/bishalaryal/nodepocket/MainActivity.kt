package com.bishalaryal.nodepocket

import android.app.Activity
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.Typeface
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.webkit.WebResourceRequest
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.text.InputType
import android.widget.Button
import android.widget.ImageView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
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
    var DISABLED_TEXT = Color.parseColor("#595959")
    var GREEN = Color.parseColor("#15803D")
    var AMBER = Color.parseColor("#B45309")
    var RED = Color.parseColor("#B91C1C")
    val GLASS_BLUE = Color.parseColor("#0A84FF") // kit slider fill
    val GLASS_GREEN = Color.parseColor("#30C453") // kit switch on

    /** Frosted update-card colour, matched to the active theme. */
    fun cardColor(): Int = glassColor(GlassKind.DIALOG)

    // Liquid Glass v3 glass-style (Views equivalent, exact kit tokens;
    // see GlassStyle.kt + DESIGN.md). Surface base light #FAFAFA,
    // dark #121212. Labelled glass-style, never true refraction.
    var glassEnabled = true
    var glassIntensity = 1.0f

    private fun glassBase(): Int =
        if (dark) Color.parseColor("#121212") else Color.parseColor("#FAFAFA")

    fun glassColor(kind: GlassKind): Int {
        val base = if (kind == GlassKind.PRIMARY) BLACK else glassBase()
        val alpha = GlassLogic.alphaFor(
            kind, glassEnabled, android.os.Build.VERSION.SDK_INT)
        return Color.argb(
            GlassLogic.alphaByte(alpha),
            Color.red(base), Color.green(base), Color.blue(base))
    }

    fun glassBorderColor(): Int = if (dark)
        Color.argb(GlassLogic.alphaByte(GlassLogic.BORDER_ALPHA_DARK), 255, 255, 255)
    else
        Color.argb(GlassLogic.alphaByte(GlassLogic.BORDER_ALPHA_LIGHT), 0, 0, 0)

    fun glassRimColor(): Int = Color.argb(
        GlassLogic.alphaByte(GlassLogic.rimAlpha(glassEnabled, glassIntensity)),
        255, 255, 255)

    fun glassCardColor(): Int = glassColor(GlassKind.CARD)
    fun glassPanelColor(): Int = glassColor(GlassKind.PANEL)
    fun glassDialogColor(): Int = glassColor(GlassKind.DIALOG)
    fun glassNavColor(): Int = glassColor(GlassKind.SURFACE)
    fun glassBannerColor(): Int = glassColor(GlassKind.PANEL)
    fun glassPrimaryColor(): Int = glassColor(GlassKind.PRIMARY)
    fun glassQuietColor(): Int = glassColor(GlassKind.CHIP)
    fun glassChipColor(): Int = glassColor(GlassKind.CHIP)
    // Selected-tab indicator must read against the nav surface in BOTH
    // themes (v0.3.2: #FAFAFA@0.92 over #FAFAFA@0.62 was invisible in
    // Light). Kit contrast rule wins over the surface tint here:
    // dark tint on light, light tint on dark, same pill shape/border.
    fun glassIndicatorColor(): Int = if (dark)
        Color.argb(GlassLogic.alphaByte(0.20f), 255, 255, 255)
    else
        Color.argb(GlassLogic.alphaByte(0.12f), 0, 0, 0)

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
            DISABLED_TEXT = Color.parseColor("#A3A3A3")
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
            DISABLED_TEXT = Color.parseColor("#595959")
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
    private lateinit var headerView: LinearLayout
    private lateinit var backBtn: TextView
    private lateinit var bottomNav: LinearLayout
    private lateinit var navDivider: View
    private lateinit var rootView: FrameLayout
    private lateinit var banner: LinearLayout
    private lateinit var bannerText: TextView
    private var bannerToken = 0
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
        // Launch audit (Bishal: no error on app open): every init step is
        // guarded with a plain fallback; glass is pure drawing, applied
        // only through backgrounds after theme/prefs are safely loaded.
        try { LogStore.init(this) } catch (e: Exception) { /* log is optional */ }
        try { Runtime.reconcile() } catch (e: Exception) { /* state reconciles again on resume */ }
        try { applyTheme() } catch (e: Exception) { Ui.apply(false) }

        val root = FrameLayout(this).apply {
            this@MainActivity.rootView = this
            setBackgroundColor(Ui.BG)
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        root.addView(column)
        val header = LinearLayout(this).apply {
            this@MainActivity.headerView = this
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(56)
            setPadding(dp(8), dp(4), dp(16), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(16), dp(8), dp(16), dp(4)) }
        }
        backBtn = TextView(this).apply {
            text = "‹"
            textSize = 34f
            setTextColor(Ui.TEXT)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48))
            setOnClickListener { goBack() }
            contentDescription = "Back"
        }
        titleView = TextView(this).apply {
            text = "NodePocket"
            textSize = 20f
            setTextColor(Ui.TEXT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        header.addView(backBtn)
        header.addView(titleView)
        column.addView(header)

        content = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        column.addView(content)

        bottomNav = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = glassBackground(Ui.glassNavColor(), 999)
            setPadding(dp(6), dp(5), dp(6), dp(5))
            minimumHeight = dp(56)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(dp(16), dp(4), dp(16), dp(10)) }
        }
        bottomNav.addView(navItem("Projects", R.drawable.ic_nav_projects) { showRoot(Screen.HOME) })
        bottomNav.addView(navItem("Settings", R.drawable.ic_nav_settings) { showRoot(Screen.SETTINGS) })
        navDivider = View(this).apply {
            setBackgroundColor(Ui.BORDER)
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        }
        column.addView(navDivider)
        column.addView(bottomNav)
        root.addView(bannerView())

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
        try { Runtime.reconcile() } catch (e: Exception) { /* never crash on reopen */ }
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

    private fun themeMode(): String = try {
        getSharedPreferences("nodepocket", MODE_PRIVATE).getString("theme", "system")
            ?.takeIf { it == "light" || it == "dark" || it == "system" } ?: "system"
    } catch (e: Exception) { "system" }

    /** Glass prefs, corrupt/NaN-safe (launch audit). */
    private fun loadGlassPrefs() {
        try {
            val prefs = getSharedPreferences("nodepocket", MODE_PRIVATE)
            Ui.glassEnabled = prefs.getBoolean("glass_enabled", true)
            Ui.glassIntensity = GlassLogic.parseIntensity(
                prefs.getString("glass_intensity", null))
        } catch (e: Exception) {
            Ui.glassEnabled = true
            Ui.glassIntensity = 1.0f
        }
    }

    private fun saveGlassPrefs() {
        try {
            getSharedPreferences("nodepocket", MODE_PRIVATE).edit()
                .putBoolean("glass_enabled", Ui.glassEnabled)
                .putString("glass_intensity",
                    GlassLogic.clampIntensity(Ui.glassIntensity).toString())
                .apply()
        } catch (e: Exception) { /* setting simply does not persist */ }
    }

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
        loadGlassPrefs()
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
            showThemedDialog(
                "Unsaved changes",
                message = "Save your changes to $codeRelPath before leaving?",
                actions = listOf(
                    DialogAction("Save", primary = true) { d ->
                        d.dismiss(); if (saveCode()) popBack()
                    },
                    DialogAction("Discard") { d -> d.dismiss(); popBack() },
                    DialogAction("Stay")
                )
            )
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

    private fun navItem(label: String, iconRes: Int, onClick: () -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            minimumHeight = dp(46)
            setPadding(0, dp(4), 0, dp(4))
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            contentDescription = label
            addView(ImageView(this@MainActivity).apply {
                setImageResource(iconRes)
                layoutParams = LinearLayout.LayoutParams(dp(20), dp(20))
                contentDescription = null
            })
            addView(TextView(this@MainActivity).apply {
                text = label
                textSize = 11f
                gravity = Gravity.CENTER
            })
            foreground = clippedRipple(999)
            setOnClickListener { onClick() }
        }

    private fun rounded(color: Int, radius: Int = 14, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != null) setStroke(dp(1), stroke)
        }

    /** Single glass-style surface slot (Liquid Glass v3 tokens):
     *  translucent tint + 1dp border + specular rim, shadow 0.
     *  Pure drawing, safe before the first frame on every API level. */
    private fun glassBackground(
        color: Int, radius: Int = 20, stroke: Int? = Ui.glassBorderColor(),
        rim: Boolean = true
    ): GlassDrawable = GlassDrawable(
        color, dp(radius).toFloat(), stroke,
        if (rim) Ui.glassRimColor() else Color.TRANSPARENT,
        resources.displayMetrics.density
    )

    /** Touch ripple clipped to the surface shape (no stray circles). */
    private fun clippedRipple(radius: Int): RippleDrawable {
        val mask = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = dp(radius).toFloat()
        }
        val tint = if (Ui.dark) Color.argb(40, 255, 255, 255)
            else Color.argb(36, 0, 0, 0)
        return RippleDrawable(ColorStateList.valueOf(tint), null, mask)
    }

    private fun text(s: String, size: Float = 15f, color: Int = Ui.TEXT, bold: Boolean = false) =
        TextView(this).apply {
            text = s
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setLineSpacing(0f, 1.3f)
        }

    private fun card(panel: Boolean = false): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = glassBackground(
            if (panel) Ui.glassPanelColor() else Ui.glassCardColor(),
            if (panel) 24 else 20)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        foreground = clippedRipple(if (panel) 24 else 20)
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
            background = glassBackground(if (enabled) Ui.glassPrimaryColor() else Ui.DISABLED_BG, 999, null, rim = enabled)
            isEnabled = enabled
            stateListAnimator = null
            elevation = 0f
            foreground = clippedRipple(999)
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
            background = glassBackground(if (enabled) Ui.glassQuietColor() else Ui.DISABLED_BG, 999, rim = enabled)
            isEnabled = enabled
            stateListAnimator = null
            elevation = 0f
            foreground = clippedRipple(999)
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
        return ScrollView(this).apply {
            setBackgroundColor(Ui.BG)
            isFillViewport = true
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(col, ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }


    /** Header-only display name: stored project name is never changed. */
    private fun displayName(name: String): String = ImportLogic.displayName(name)

    // ------------------------------------------------------ in-app banner
    // System toasts cannot be themed (grey text, tiny icon), so every
    // in-app message uses this themed banner instead (v0.3.2, error 12/13).

    private fun bannerView(): LinearLayout {
        bannerText = text("", 14f, Ui.TEXT)
        banner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassBackground(Ui.glassBannerColor(), 999)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            visibility = View.GONE
            elevation = 0f
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            ).apply { setMargins(dp(16), 0, dp(16), dp(16)) }
            addView(bannerText.apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        return banner
    }

    private fun showBanner(message: String, long: Boolean = false) {
        bannerToken++
        val token = bannerToken
        bannerText.text = message
        banner.background = glassBackground(Ui.glassBannerColor(), 999)
        bannerText.setTextColor(Ui.TEXT)
        val navVisible = current == Screen.HOME || current == Screen.SETTINGS
        (banner.layoutParams as FrameLayout.LayoutParams).bottomMargin =
            if (navVisible) dp(84) else dp(16)
        banner.visibility = View.VISIBLE
        banner.bringToFront()
        Handler(Looper.getMainLooper()).postDelayed({
            if (token == bannerToken) banner.visibility = View.GONE
        }, if (long) 4500L else 2600L)
    }

    // ------------------------------------------------------ themed dialog
    // Every dialog uses this component (v0.3.2): platform AlertDialog
    // ignored the app theme (dark grey box, black text in Light theme).
    // One token system, rounded 20dp, explicit window size, gentle dim.

    private class DialogAction(
        val label: String,
        val primary: Boolean = false,
        val onClick: (Dialog) -> Unit = { it.dismiss() }
    )

    private fun showThemedDialog(
        title: String,
        message: String? = null,
        content: View? = null,
        actions: List<DialogAction>,
        cancelable: Boolean = true,
        contentMaxHeightDp: Int = 380
    ): Dialog {
        val dialog = Dialog(this)
        dialog.setCancelable(cancelable)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassBackground(Ui.glassDialogColor(), 20)
            setPadding(dp(20), dp(20), dp(20), dp(16))
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        col.addView(text(title, 17f, Ui.TEXT, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        })
        if (message != null) {
            col.addView(text(message, 14.5f, Ui.MUTED).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
            })
        }
        if (content != null) {
            val scroll = ScrollView(this).apply {
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(12) }
                addView(content, ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
            // Cap tall content so the card never exceeds ~80% of the screen;
            // the rest scrolls inside the card.
            val maxPx = minOf(dp(contentMaxHeightDp),
                (resources.displayMetrics.heightPixels * 0.55f).toInt())
            scroll.post {
                if (scroll.height > maxPx) {
                    scroll.layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, maxPx
                    ).apply { topMargin = dp(12) }
                }
            }
            col.addView(scroll)
        }
        col.addView(spacer(8))
        val primary = actions.firstOrNull { it.primary }
        val rest = actions.filter { it !== primary }
        if (primary != null) {
            col.addView(primaryButton(primary.label) { primary.onClick(dialog) })
        }
        if (rest.size == 1) {
            col.addView(quietButton(rest[0].label) { rest[0].onClick(dialog) })
        } else if (rest.size > 1) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rest.forEachIndexed { i, action ->
                row.addView(quietButton(action.label) { action.onClick(dialog) }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                    ).apply { if (i < rest.size - 1) rightMargin = dp(8) }
                })
            }
            col.addView(row)
        }
        dialog.setContentView(col, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        dialog.show()
        val metrics = resources.displayMetrics
        dialog.window?.apply {
            setBackgroundDrawableResource(android.R.color.transparent)
            setLayout(
                UpdateLogic.cardWidthPx(metrics.widthPixels, metrics.density),
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            setGravity(Gravity.CENTER)
            setDimAmount(0.45f)
        }
        return dialog
    }

    /** Radio dot drawn from theme tokens: ring + filled centre when selected. */
    private inner class RadioDot(private val selected: Boolean) : View(this@MainActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = minOf(width, height) / 2f - dp(2)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(2).toFloat()
            paint.color = if (selected) Ui.TEXT else Ui.MUTED
            canvas.drawCircle(cx, cy, r, paint)
            if (selected) {
                paint.style = Paint.Style.FILL
                paint.color = Ui.TEXT
                canvas.drawCircle(cx, cy, r * 0.45f, paint)
            }
        }
    }

    /** Themed single-choice dialog (Appearance picker): whole row tappable. */
    private fun showChoiceDialog(
        title: String, options: List<String>, selectedIndex: Int,
        onPick: (Int) -> Unit
    ) {
        lateinit var dialog: Dialog
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        options.forEachIndexed { i, option ->
            val selected = i == selectedIndex
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(52)
                setPadding(dp(12), dp(8), dp(12), dp(8))
                background = glassBackground(
                    if (selected) Ui.glassChipColor() else Ui.glassDialogColor(), 14,
                    if (selected) Ui.glassBorderColor() else null)
                isSelected = selected
                contentDescription = option + if (selected) ", selected" else ""
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(6) }
                setOnClickListener {
                    dialog.dismiss()
                    onPick(i)
                }
            }
            row.addView(RadioDot(selected).apply {
                layoutParams = LinearLayout.LayoutParams(dp(24), dp(24))
            })
            row.addView(text(option, 15.5f, Ui.TEXT, bold = selected).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ).apply { leftMargin = dp(12) }
            })
            col.addView(row)
        }
        dialog = showThemedDialog(
            title, content = col,
            actions = listOf(DialogAction("Cancel"))
        )
    }

    /** Themed text input for dialogs (rename, share password). */
    private fun themedInput(hintText: String, password: Boolean = false) = EditText(this).apply {
        hint = hintText
        setHintTextColor(Ui.MUTED)
        setTextColor(Ui.TEXT)
        textSize = 15.5f
        background = glassBackground(Ui.glassChipColor(), 14)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        minHeight = dp(50)
        if (password) inputType =
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    }

    /** Kit GlassSwitch values: track 51x31 pill, on #30C453@0.62,
     *  off neutral@0.34, thumb 27 white@0.94. Tap toggles. */
    private inner class GlassSwitchView(
        private var on: Boolean, private val onChange: (Boolean) -> Unit
    ) : View(this@MainActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        init {
            layoutParams = LinearLayout.LayoutParams(dp(51), dp(48))
            contentDescription = "Liquid Glass"
            setOnClickListener { on = !on; invalidate(); onChange(on) }
        }
        override fun onDraw(canvas: Canvas) {
            val track = android.graphics.RectF(0f, dp(8).toFloat(),
                dp(51).toFloat(), dp(39).toFloat())
            paint.style = Paint.Style.FILL
            paint.color = if (on) Color.argb(
                GlassLogic.alphaByte(if (Ui.glassEnabled) 0.62f else 1f),
                Color.red(Ui.GLASS_GREEN), Color.green(Ui.GLASS_GREEN), Color.blue(Ui.GLASS_GREEN))
            else Color.argb(
                GlassLogic.alphaByte(if (Ui.glassEnabled) 0.34f else 0.45f),
                Color.red(Ui.MUTED), Color.green(Ui.MUTED), Color.blue(Ui.MUTED))
            canvas.drawRoundRect(track, dp(16).toFloat(), dp(16).toFloat(), paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1).toFloat()
            paint.color = Color.argb(GlassLogic.alphaByte(0.45f), 255, 255, 255)
            canvas.drawRoundRect(track, dp(16).toFloat(), dp(16).toFloat(), paint)
            val cx = dp(2 + 13 + if (on) 20 else 0).toFloat()
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(
                GlassLogic.alphaByte(if (Ui.glassEnabled) 0.94f else 1f), 255, 255, 255)
            canvas.drawCircle(cx, dp(23).toFloat(), dp(13).toFloat(), paint)
            paint.style = Paint.Style.STROKE
            paint.color = Color.argb(GlassLogic.alphaByte(0.7f), 255, 255, 255)
            canvas.drawCircle(cx, dp(23).toFloat(), dp(13).toFloat(), paint)
        }
    }

    /** Kit GlassSlider values: 48dp tall, 6dp track, fill #0A84FF,
     *  thumb 26 white. Tap + drag, value 0.4-1.6. */
    private inner class GlassSliderView(
        private var value: Float, private val onChange: (Float) -> Unit
    ) : View(this@MainActivity) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        init {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
            contentDescription = "Glass intensity"
        }
        private fun fraction(): Float =
            (GlassLogic.clampIntensity(value) - 0.4f) / 1.2f
        override fun onDraw(canvas: Canvas) {
            val left = dp(13).toFloat(); val right = width - dp(13).toFloat()
            val cy = height / 2f
            paint.style = Paint.Style.FILL
            paint.color = Color.argb(GlassLogic.alphaByte(0.35f),
                Color.red(Ui.MUTED), Color.green(Ui.MUTED), Color.blue(Ui.MUTED))
            canvas.drawRoundRect(android.graphics.RectF(left, cy - dp(3), right, cy + dp(3)),
                dp(3).toFloat(), dp(3).toFloat(), paint)
            val x = left + (right - left) * fraction()
            paint.color = Ui.GLASS_BLUE
            canvas.drawRoundRect(android.graphics.RectF(left, cy - dp(3), x, cy + dp(3)),
                dp(3).toFloat(), dp(3).toFloat(), paint)
            paint.color = Color.WHITE
            canvas.drawCircle(x, cy, dp(13).toFloat(), paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = dp(1).toFloat()
            paint.color = Ui.BORDER
            canvas.drawCircle(x, cy, dp(13).toFloat(), paint)
        }
        override fun onTouchEvent(event: android.view.MotionEvent): Boolean {
            when (event.action) {
                android.view.MotionEvent.ACTION_DOWN,
                android.view.MotionEvent.ACTION_MOVE -> {
                    val left = dp(13).toFloat(); val right = width - dp(13).toFloat()
                    val f = ((event.x - left) / (right - left)).coerceIn(0f, 1f)
                    value = GlassLogic.clampIntensity(0.4f + f * 1.2f)
                    invalidate(); onChange(value)
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }

    private fun showGlassDialog() {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
        }
        row.addView(text("Liquid Glass", 15.5f, Ui.TEXT).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(GlassSwitchView(Ui.glassEnabled) { on ->
            Ui.glassEnabled = on; saveGlassPrefs(); render()
        })
        col.addView(row)
        val label = text(
            "Intensity ${String.format("%.1f", Ui.glassIntensity)}", 14f, Ui.MUTED)
        col.addView(label)
        col.addView(GlassSliderView(Ui.glassIntensity) { v ->
            Ui.glassIntensity = v; saveGlassPrefs()
            label.text = "Intensity ${String.format("%.1f", v)}"
            render()
        })
        col.addView(text(
            "Glass-style surfaces (translucent tint + rim). This Views app " +
                "does not do true refraction.", 13f, Ui.MUTED))
        showThemedDialog(
            "Liquid Glass", content = col,
            actions = listOf(DialogAction("Done", primary = true))
        )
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
        headerView.setPadding(
            if (stack.isEmpty()) dp(16) else dp(8), dp(4), dp(16), dp(4))
        val showNav = current == Screen.HOME || current == Screen.SETTINGS
        bottomNav.visibility = if (showNav) View.VISIBLE else View.GONE
        navDivider.visibility = bottomNav.visibility
        rootView.setBackgroundColor(Ui.BG)
        bottomNav.background = glassBackground(Ui.glassNavColor(), 999)
        navDivider.visibility = View.GONE
        headerView.background = glassBackground(Ui.glassNavColor(), 24)
        backBtn.background = if (stack.isEmpty()) null
            else glassBackground(Ui.glassChipColor(), 999)
        titleView.setTextColor(Ui.TEXT)
        backBtn.setTextColor(Ui.TEXT)
        for (i in 0 until bottomNav.childCount) {
            val item = bottomNav.getChildAt(i) as LinearLayout
            val active = (i == 0 && current == Screen.HOME) || (i == 1 && current == Screen.SETTINGS)
            val icon = item.getChildAt(0) as ImageView
            val label = item.getChildAt(1) as TextView
            icon.setColorFilter(if (active) Ui.TEXT else Ui.MUTED)
            label.setTextColor(if (active) Ui.TEXT else Ui.MUTED)
            label.typeface = Typeface.create(
                if (active) "sans-serif-medium" else "sans-serif", Typeface.NORMAL
            )
            item.isSelected = active
            item.background = if (active)
                glassBackground(Ui.glassIndicatorColor(), 999, null) else null
            label.textSize = 11f
        }
        // Keep the banner readable if the theme changed under it.
        banner.background = glassBackground(Ui.glassBannerColor(), 999)
        bannerText.setTextColor(Ui.TEXT)
        titleView.text = when (current) {
            Screen.HOME -> "NodePocket"
            Screen.SETUP -> "Set up Node.js"
            Screen.PROJECT -> currentProject()?.let { displayName(it.name) } ?: "Project"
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
                c.addView(text(displayName(p.name), 16f, Ui.TEXT, bold = true))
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

        // Flexible space: trust note sits at the bottom instead of a
        // large empty void under it (v0.3.2 screenshot).
        addView(View(this@MainActivity).apply {
            layoutParams = LinearLayout.LayoutParams(1, 0, 1f)
        })
        addView(spacer(12))
        val trust = card()
        trust.addView(text("Only run code you trust", 14f, Ui.TEXT, bold = true))
        trust.addView(spacer(2))
        trust.addView(text(
            "NodePocket runs project code on your phone with the app's own permissions. " +
                "The Linux layer (PRoot) is a compatibility tool, not a security sandbox.",
            13f, Ui.MUTED
        ))
        addView(trust)
    }

    private fun openProject(p: Project) {
        currentProjectId = p.id
        filesRelPath = ""
        navigate(Screen.PROJECT)
        if (p.imported && !ProjectStore.trustShown(this, p.id)) {
            ProjectStore.markTrustShown(this, p.id)
            showThemedDialog(
                "Imported project",
                message = "'${p.name}' was copied into NodePocket. Nothing runs until you " +
                    "tap Install packages or Run. Only run code you trust — it runs " +
                    "with this app's permissions.",
                actions = listOf(DialogAction("Got it", primary = true))
            )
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
            showBanner("No folder picker found on this phone", long = true)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_IMPORT_FOLDER || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        importCancelled = false
        val progressText = text("Copying project folder…", 15f, Ui.TEXT)
        val dialog = showThemedDialog(
            "Importing folder",
            content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                addView(progressText)
                addView(spacer(4))
                addView(text(
                    "Copying into NodePocket. node_modules and .git are skipped.",
                    13f, Ui.MUTED
                ))
            },
            actions = listOf(DialogAction("Cancel") { importCancelled = true }),
            cancelable = false
        )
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
                    openProject(result.project)
                    showBanner(
                        "Imported '${result.project.name}' (${result.fileCount} files" +
                            (if (result.skippedNodeModules)
                                ", node_modules skipped — tap Install packages" else "") + ")",
                        long = true
                    )
                }
            } catch (e: PlainError) {
                runOnUiThread {
                    dialog.dismiss()
                    showThemedDialog(
                        e.title, message = e.detail,
                        actions = listOf(DialogAction("Close", primary = true))
                    )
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
                        showThemedDialog(
                            "Update to latest?",
                            message = beyond.joinToString("\n") {
                                "${it.name}: ${it.current} → ${it.latest}"
                            } + "\n\nThese are outside your package.json ranges and " +
                                "may break your project. package.json will be changed.",
                            actions = listOf(
                                DialogAction("Update to latest", primary = true) { d ->
                                    d.dismiss(); doUpdatePackages(p, beyond.map { it.name })
                                },
                                DialogAction("Cancel")
                            )
                        )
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
                    showBanner("Stop the server first")
                } else {
                    showThemedDialog(
                        "Delete '${p.name}'?",
                        message = "The copy inside NodePocket will be deleted. " +
                            "Your original folder on the phone is not touched.",
                        actions = listOf(
                            DialogAction("Delete", primary = true) { d ->
                                d.dismiss()
                                thread {
                                    ProjectStore.delete(this@MainActivity, p)
                                    runOnUiThread { showRoot(Screen.HOME) }
                                }
                            },
                            DialogAction("Cancel")
                        )
                    )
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
                    showBanner("Link copied")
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
        val layout = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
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
            14.5f, Ui.MUTED
        ))
        val passwordInput = themedInput("Password for visitors", password = true).apply {
            visibility = View.GONE
        }
        var usePassword = false
        val checkBox = TextView(this).apply {
            text = ""
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(Ui.ON_BLACK)
            background = rounded(Ui.cardColor(), 6, Ui.MUTED)
            layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
        }
        val checkRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            contentDescription = "Protect with a password"
            addView(checkBox)
            addView(text("Protect with a password", 15.5f, Ui.TEXT).apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
                ).apply { leftMargin = dp(12) }
            })
            setOnClickListener {
                usePassword = !usePassword
                isSelected = usePassword
                checkBox.text = if (usePassword) "✓" else ""
                checkBox.background = if (usePassword) rounded(Ui.BLACK, 6)
                    else rounded(Ui.cardColor(), 6, Ui.MUTED)
                passwordInput.visibility = if (usePassword) View.VISIBLE else View.GONE
            }
        }
        val shareError = text("", 13.5f, Ui.RED).apply { visibility = View.GONE }
        layout.addView(spacer(8))
        layout.addView(checkRow)
        layout.addView(passwordInput)
        layout.addView(shareError)
        showThemedDialog(
            "Share publicly?",
            content = layout,
            actions = listOf(
                DialogAction("Start sharing", primary = true) { d ->
                    val pw = if (usePassword) passwordInput.text.toString() else null
                    if (usePassword && pw.isNullOrEmpty()) {
                        // Inline: a banner would hide behind this modal dialog.
                        shareError.text =
                            "Type a password, or turn password protection off."
                        shareError.visibility = View.VISIBLE
                        return@DialogAction
                    }
                    d.dismiss()
                    Sharing.start(this, p, pw)
                },
                DialogAction("Cancel")
            )
        )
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
        val input = themedInput("Project name").apply {
            setText(p.name)
            setSelection(text.length)
        }
        showThemedDialog(
            "Rename project", content = input,
            actions = listOf(
                DialogAction("Save", primary = true) { d ->
                    val name = input.text.toString().trim()
                    d.dismiss()
                    if (name.isNotEmpty()) {
                        ProjectStore.saveMeta(this, p.copy(name = name))
                        render()
                    }
                },
                DialogAction("Cancel")
            )
        )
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
                showThemedDialog(
                    err.title, message = err.detail,
                    actions = listOf(
                        DialogAction("View logs", primary = true) { d ->
                            d.dismiss(); navigate(Screen.LOGS)
                        },
                        DialogAction("Close")
                    )
                )
            } else {
                showBanner(okMsg)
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
            if (saveCode()) showBanner("Saved")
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
            showBanner("Could not save: ${e.message}", long = true)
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
            @Suppress("DEPRECATION")
            settings.allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            settings.allowUniversalAccessFromFileURLs = false
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.safeBrowsingEnabled = true
            webViewClient = object : WebViewClient() {
                // Preview is localhost-only: project pages cannot navigate
                // the WebView to external sites (v0.3.3 security audit).
                override fun shouldOverrideUrlLoading(
                    view: WebView?, request: WebResourceRequest?
                ): Boolean {
                    val url = request?.url?.toString() ?: return true
                    return !ImportLogic.isLocalPreviewUrl(url)
                }
                @Deprecated("Deprecated in Java")
                override fun shouldOverrideUrlLoading(
                    view: WebView?, url: String?
                ): Boolean = url == null || !ImportLogic.isLocalPreviewUrl(url)
            }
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
            showBanner("Log copied")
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
            background = glassBackground(Ui.glassChipColor(), 14)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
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
        col: LinearLayout, title: String, sub: String,
        divider: Boolean = true, onClick: (() -> Unit)? = null
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(52)
            setPadding(dp(2), dp(11), dp(2), dp(11))
            if (onClick != null) {
                foreground = clippedRipple(14)
                setOnClickListener { onClick() }
            }
        }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(text(title, 15f, Ui.TEXT))
        if (sub.isNotEmpty()) texts.addView(text(sub, 13f, Ui.MUTED))
        row.addView(texts)
        if (onClick != null) {
            row.addView(text("›", 22f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(28), dp(48))
            })
        }
        col.addView(row)
        if (divider) col.addView(View(this).apply {
            setBackgroundColor(Ui.BORDER)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1))
        })
    }

    private fun settingsSection(
        col: LinearLayout, label: String, build: LinearLayout.() -> Unit
    ) {
        col.addView(text(label, 12f, Ui.MUTED, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = dp(4); bottomMargin = dp(6) }
        })
        val c = card(panel = true)
        c.setPadding(dp(16), dp(4), dp(8), dp(4))
        c.build()
        col.addView(c)
    }

    // Storage sizes walk thousands of files: never on the UI thread
    // (v0.3.2 jank). Cached; computed once in background, then re-render.
    private var cachedEnvMb: Long? = null
    private var cachedProjMb: Long? = null
    private var sizesComputing = false

    private fun settingsScreen(): View = scrollPage {
        val projects = ProjectStore.list(this@MainActivity)
        if ((cachedEnvMb == null || cachedProjMb == null) && !sizesComputing) {
            sizesComputing = true
            thread {
                val env = try {
                    Runtime.dirSize(Runtime.rootfs(this@MainActivity)) / (1024 * 1024)
                } catch (e: Exception) { 0L }
                val proj = try {
                    ProjectStore.list(this@MainActivity)
                        .sumOf { Runtime.dirSize(it.dir) } / (1024 * 1024)
                } catch (e: Exception) { 0L }
                runOnUiThread {
                    cachedEnvMb = env; cachedProjMb = proj; sizesComputing = false
                    if (current == Screen.SETTINGS) render()
                }
            }
        }
        val envMb = cachedEnvMb
        val projMb = cachedProjMb

        settingsSection(this, "GENERAL") {
            settingsRow(this, "Appearance", "Theme: ${themeLabel()}") {
                val currentIdx = when (themeMode()) {
                    "light" -> 0; "dark" -> 1; else -> 2
                }
                showChoiceDialog(
                    "Appearance", listOf("Light", "Dark", "System"), currentIdx
                ) { which ->
                    setThemeMode(arrayOf("light", "dark", "system")[which])
                }
            }
            settingsRow(this, "Liquid Glass",
                if (Ui.glassEnabled)
                    "On · intensity ${String.format("%.1f", Ui.glassIntensity)}"
                else "Off") {
                showGlassDialog()
            }
            settingsRow(this, "App update",
                "Version ${Updater.currentVersion(this@MainActivity)} · check GitHub",
                divider = false) {
                showBanner("Checking for updates…")
                thread {
                    val info = Updater.check(this@MainActivity, force = true)
                    runOnUiThread {
                        if (info != null) showUpdateCard(info)
                        else showBanner(
                            "No update found (or no internet / no release yet)",
                            long = true)
                    }
                }
            }
        }
        settingsSection(this, "ENVIRONMENT") {
            settingsRow(this, "Node.js environment",
                if (Runtime.isSetupDone(this@MainActivity))
                    "Node ${Runtime.nodeVersion(this@MainActivity) ?: "?"} · npm " +
                        "${Runtime.npmVersion(this@MainActivity) ?: "?"} · " +
                        "Alpine ${Runtime.ALPINE_VERSION} · " + (envMb?.let { "$it MB" } ?: "…")
                else "Not set up yet")
            settingsRow(this, "Verify environment", "Runs node -v and npm -v again") {
                if (!Runtime.isSetupDone(this@MainActivity)) {
                    showBanner("Set up Node.js first")
                } else thread {
                    try {
                        val (code, out) =
                            Runtime.runGuest(this@MainActivity, "node -v && npm -v")
                        runOnUiThread {
                            showBanner(
                                if (code == 0) "OK: ${out.joinToString(" · ")}"
                                else "Test failed — see Logs",
                                long = true)
                        }
                    } catch (e: Exception) {
                        runOnUiThread {
                            showBanner("Test failed — see Logs", long = true)
                        }
                    }
                }
            }
            settingsRow(this, "Project storage",
                "${projects.size} project${if (projects.size == 1) "" else "s"} · " +
                    (projMb?.let { "$it MB" } ?: "…"),
                divider = false)
        }
        settingsSection(this, "MORE") {
            settingsRow(this, "Reset environment",
                "Deletes Alpine + Node.js. Your project files stay.") {
                showThemedDialog(
                    "Reset environment?",
                    message = "Alpine Linux and Node.js will be deleted and setup " +
                        "will run again next time. Your project files are kept.",
                    actions = listOf(
                        DialogAction("Reset", primary = true) { d ->
                            d.dismiss()
                            thread {
                                Runtime.resetEnvironment(this@MainActivity)
                                runOnUiThread { showRoot(Screen.HOME) }
                            }
                        },
                        DialogAction("Cancel")
                    )
                )
            }
            settingsRow(this, "About & licences",
                "Open source · GPL-3.0 · PRoot/Alpine/Node notices",
                divider = false) {
                navigate(Screen.ABOUT)
            }
        }
        // Flexible space pushes the footer to the bottom: no giant void,
        // the note + version sit anchored above the bottom nav.
        addView(View(this@MainActivity).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        })
        addView(text(
            "Uninstalling NodePocket deletes your projects unless you copy them out first. " +
                "NodePocket has no account, no ads and no tracking.",
            13f, Ui.MUTED
        ))
        addView(spacer(10))
        addView(text(
            "NodePocket ${Updater.currentVersion(this@MainActivity)} · open source",
            12f, Ui.MUTED
        ).apply { gravity = Gravity.CENTER })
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
            val result = try { Updater.checkDetailed(this) }
                catch (e: Exception) { UpdateCheck.Failed("check failed") }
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
            background = glassBackground(Ui.glassDialogColor(), 20)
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
            background = glassBackground(Ui.glassChipColor(), 14)
            isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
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
            primary.background = glassBackground(
                if (busy) Ui.DISABLED_BG else Ui.glassPrimaryColor(), 999,
                null, rim = !busy)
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
