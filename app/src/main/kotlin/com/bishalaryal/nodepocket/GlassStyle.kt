package com.bishalaryal.nodepocket

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable

/**
 * Liquid Glass v3 (Mr. Pattern's kit, exact token values) adapted for a
 * plain-Views app. Kit rule R0 for Views: glass-style equivalent with the
 * SAME numeric values, labelled glass-style, never true refraction.
 * NodePocket has no recorded backdrop sibling (Compose topology), and
 * blurring a View blurs its own text, so surfaces are translucent tint +
 * 1dp border + specular rim. No real blur over WebView content, ever.
 */
enum class GlassKind { SURFACE, CARD, PANEL, CHIP, DIALOG, PRIMARY }

object GlassLogic {
    // Exact kit tokens — do not lighten or tune per app.
    const val SURFACE_ALPHA = 0.62f
    const val FALLBACK_ALPHA = 0.94f
    const val CARD_ALPHA = 0.96f
    const val PANEL_ALPHA = 0.92f
    const val CHIP_ALPHA = 0.94f
    const val DIALOG_ALPHA = 0.97f
    const val HIGHLIGHT_ALPHA = 0.35f
    const val RIM_ALPHA = 0.45f
    const val BORDER_ALPHA_DARK = 0.22f
    const val BORDER_ALPHA_LIGHT = 0.10f
    const val GLASS_OFF_ALPHA = 0.97f
    const val BLUR_RADIUS_DP = 10f
    const val BUTTON_BLUR_RADIUS_DP = 4f
    const val MIN_BLUR_API = 31
    const val MIN_LENS_API = 33

    fun clampIntensity(value: Float): Float =
        if (value.isNaN() || value.isInfinite()) 1.0f
        else value.coerceIn(0.4f, 1.6f)

    /** Parse a persisted intensity safely: corrupt values fall back to 1.0. */
    fun parseIntensity(raw: String?): Float =
        clampIntensity(raw?.toFloatOrNull() ?: 1.0f)

    fun tokenAlpha(kind: GlassKind): Float = when (kind) {
        GlassKind.SURFACE -> SURFACE_ALPHA
        GlassKind.CARD -> CARD_ALPHA
        GlassKind.PANEL -> PANEL_ALPHA
        GlassKind.CHIP -> CHIP_ALPHA
        GlassKind.DIALOG -> DIALOG_ALPHA
        GlassKind.PRIMARY -> PANEL_ALPHA
    }

    /**
     * Effective tint alpha. Glass off = 0.97 everywhere (kit). Below
     * API 31 the translucent surface falls back to FallbackAlpha; the
     * near-opaque kinds keep their token (already >= fallback).
     */
    fun alphaFor(kind: GlassKind, enabled: Boolean, apiLevel: Int): Float = when {
        !enabled -> GLASS_OFF_ALPHA
        apiLevel < MIN_BLUR_API && kind == GlassKind.SURFACE -> FALLBACK_ALPHA
        else -> tokenAlpha(kind)
    }

    /** Blur radius token scaled by intensity (kit: dp x intensity). */
    fun blurRadiusDp(kind: GlassKind, intensity: Float): Float {
        val base = if (kind == GlassKind.PRIMARY || kind == GlassKind.CHIP)
            BUTTON_BLUR_RADIUS_DP else BLUR_RADIUS_DP
        return (base * clampIntensity(intensity)).coerceAtLeast(0.1f)
    }

    /** Rim strength scales with intensity; exact 0.45 at default 1.0. */
    fun rimAlpha(enabled: Boolean, intensity: Float): Float =
        if (!enabled) 0f else (RIM_ALPHA * clampIntensity(intensity)).coerceAtMost(0.72f)

    fun alphaByte(alpha: Float): Int =
        (alpha.coerceIn(0f, 1f) * 255f + 0.5f).toInt().coerceIn(0, 255)
}

/**
 * Glass-style surface drawable: translucent tint fill, 1dp border,
 * specular rim (white, 1.5dp stroke, fading down the top edge), shadow 0.
 * Pure drawing — no RenderEffect, safe on every API level, cannot crash
 * the first frame.
 */
class GlassDrawable(
    private val fillColor: Int,
    private val radiusPx: Float,
    private val borderColor: Int?,
    private val rimColor: Int,
    private val density: Float
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = fillColor
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = density // 1dp
        if (borderColor != null) color = borderColor
    }
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * density
        color = rimColor
    }

    // Cached geometry/shader (v0.3.3 smoothness): zero allocation in draw.
    private val rect = RectF()
    private val borderRect = RectF()
    private val rimRect = RectF()
    private var rimShader: LinearGradient? = null
    private var radius = 0f

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        super.onBoundsChange(bounds)
        rect.set(bounds.left.toFloat(), bounds.top.toFloat(),
            bounds.right.toFloat(), bounds.bottom.toFloat())
        radius = radiusPx.coerceAtMost(minOf(rect.width(), rect.height()) / 2f)
        val bi = density / 2f
        borderRect.set(rect.left + bi, rect.top + bi, rect.right - bi, rect.bottom - bi)
        val ri = 1.5f * density / 2f + density * 0.5f
        rimRect.set(rect.left + ri, rect.top + ri, rect.right - ri, rect.bottom - ri)
        rimShader = if (android.graphics.Color.alpha(rimColor) > 0 && rect.height() > 0)
            LinearGradient(0f, rect.top, 0f, rect.top + rect.height() * 0.4f,
                rimColor, android.graphics.Color.argb(0, 255, 255, 255),
                Shader.TileMode.CLAMP)
        else null
    }

    override fun draw(canvas: Canvas) {
        if (rect.width() <= 0 || rect.height() <= 0) return
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        if (borderColor != null) {
            val r = (radius - density / 2f).coerceAtLeast(0f)
            canvas.drawRoundRect(borderRect, r, r, borderPaint)
        }
        val shader = rimShader
        if (shader != null) {
            rimPaint.shader = shader
            val r = (radius - (1.5f * density / 2f + density * 0.5f)).coerceAtLeast(0f)
            canvas.drawRoundRect(rimRect, r, r, rimPaint)
            rimPaint.shader = null
        }
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        borderPaint.alpha = alpha
        rimPaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        borderPaint.colorFilter = colorFilter
        rimPaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}
