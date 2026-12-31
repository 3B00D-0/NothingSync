package com.nothingsync.app.engine

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import com.nothingsync.app.data.ScreenEffectColor
import com.nothingsync.app.data.ScreenEffectStyle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Minimal, non-intrusive beat-synced screen overlay controller for notifications (zero flashlight).
 *
 * Uses a 100% click-through (`FLAG_NOT_TOUCHABLE | FLAG_NOT_FOCUSABLE`) WindowManager overlay
 * constrained to the top notch/status strip (or ultra-thin 2.5dp outer edge hairline) so it never
 * obscures apps, blocks typing, or clutters the center of the screen.
 */
class ScreenBeatOverlayController(context: Context) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

    private var overlayView: MinimalBeatOverlayView? = null

    private val _isOverlayActive = MutableStateFlow(false)
    val isOverlayActive: StateFlow<Boolean> = _isOverlayActive.asStateFlow()

    fun canDrawOverlay(): Boolean = Settings.canDrawOverlays(appContext)

    /**
     * Attaches the compact non-touchable overlay window on the main thread.
     * Returns false if SYSTEM_ALERT_WINDOW permission is not granted.
     */
    fun show(style: ScreenEffectStyle, color: ScreenEffectColor): Boolean {
        if (!canDrawOverlay() || windowManager == null) return false
        mainHandler.post {
            try {
                removeViewInternal()
                val view = MinimalBeatOverlayView(appContext, style, color)
                val density = appContext.resources.displayMetrics.density
                val heightPx = if (style.isFullScreenBounds) {
                    WindowManager.LayoutParams.MATCH_PARENT
                } else {
                    // Strictly compact top footprint (72dp max) clearing tall punch-hole cutouts
                    (72f * density).toInt()
                }

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    heightPx,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                        WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    x = 0
                    y = 0
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }

                windowManager.addView(view, params)
                overlayView = view
                _isOverlayActive.value = true
            } catch (_: Exception) {
                removeViewInternal()
            }
        }
        return true
    }

    /**
     * Drives the visual beat intensity in exact sync with FlashSegment ON/OFF transitions.
     */
    fun setBeat(on: Boolean) {
        mainHandler.post {
            overlayView?.setBeatActive(on)
        }
    }

    /**
     * Always removes the overlay safely. Must be called inside try/finally blocks.
     */
    fun hide() {
        mainHandler.post {
            removeViewInternal()
        }
    }

    private fun removeViewInternal() {
        val current = overlayView
        overlayView = null
        _isOverlayActive.value = false
        if (current != null) {
            current.cancelAnimations()
            try {
                windowManager?.removeViewImmediate(current)
            } catch (_: Exception) {
                try {
                    windowManager?.removeView(current)
                } catch (_: Exception) {}
            }
        }
    }
}

/**
 * Ultra-clean Nothing OS hardware-accelerated Canvas renderer for the 4 minimal screen effects.
 */
private class MinimalBeatOverlayView(
    context: Context,
    private val style: ScreenEffectStyle,
    private val effectColor: ScreenEffectColor
) : View(context) {

    private val density = resources.displayMetrics.density
    private var intensity: Float = 0f
    private var beatCount: Int = 0
    private var animator: ValueAnimator? = null

    private val primaryPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EE0A0A0A")
        style = Paint.Style.FILL
    }
    private val pillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val rectF = RectF()

    fun setBeatActive(active: Boolean) {
        if (active) beatCount++
        val target = if (active) 1f else 0f
        animator?.cancel()
        animator = ValueAnimator.ofFloat(intensity, target).apply {
            // Crisp snap-in (28ms) on beat onset, smooth clean Nothing decay (110ms) on release
            duration = if (active) 28L else 110L
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                intensity = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    fun cancelAnimations() {
        animator?.cancel()
        animator = null
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (intensity <= 0.01f && style != ScreenEffectStyle.GLYPH_PILL) return

        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val activeColor = if (effectColor == ScreenEffectColor.RED_WHITE && beatCount % 2 == 0) {
            effectColor.secondaryArgb
        } else {
            effectColor.primaryArgb
        }

        when (style) {
            ScreenEffectStyle.CAMERA_HALO -> drawCameraHalo(canvas, w, activeColor)
            ScreenEffectStyle.TOP_DOT_BAR -> drawTopDotBar(canvas, w, activeColor)
            ScreenEffectStyle.GLYPH_PILL -> drawMiniGlyphPill(canvas, w, activeColor)
            ScreenEffectStyle.EDGE_LINE -> drawEdgeLine(canvas, w, h, activeColor)
            ScreenEffectStyle.CORNER_ARCS -> drawCornerArcs(canvas, w, h, activeColor)
            ScreenEffectStyle.EDGE_DOTS -> drawEdgeDots(canvas, w, h, activeColor)
        }
    }

    /**
     * Resolves the top display cutout bounding rect on Android 9+ (center, left, right punch-hole,
     * waterdrop notch, or dynamic pill) so Top effects wrap ANY phone's real front camera accurately.
     */
    private fun findTopCameraCutoutRect(viewWidth: Float): android.graphics.Rect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return null
        val cutout = rootWindowInsets?.displayCutout ?: return null
        val topRects = cutout.boundingRects.filter { r ->
            r.width() > 0 && r.height() > 0 && r.top <= (60f * density)
        }
        if (topRects.isEmpty()) return null
        // Pick the cutout closest to top edge
        return topRects.minByOrNull { it.top }
            ?.takeIf { it.width() < viewWidth * 0.72f }
    }

    /**
     * 1. NOTCH HALO: Slim glowing halo + twin beat dots framing the exact front camera cutout
     * on any Android phone (waterdrop notch, center punch-hole, left/right punch-hole, or pill).
     */
    private fun drawCameraHalo(canvas: Canvas, w: Float, colorArgb: Int) {
        val cutout = findTopCameraCutoutRect(w)

        glowPaint.style = Paint.Style.STROKE
        glowPaint.strokeCap = Paint.Cap.ROUND
        glowPaint.strokeWidth = (6.8f * density) * (0.6f + 0.4f * intensity)
        glowPaint.color = withAlpha(colorArgb, (intensity * 90).toInt())

        primaryPaint.style = Paint.Style.STROKE
        primaryPaint.strokeCap = Paint.Cap.ROUND
        primaryPaint.strokeWidth = 2.6f * density
        primaryPaint.color = withAlpha(colorArgb, (intensity * 255).toInt())

        if (cutout != null) {
            val pad = 4.5f * density
            val left = (cutout.left - pad).coerceAtLeast(3f * density)
            val right = (cutout.right + pad).coerceAtMost(w - 3f * density)
            val top = (cutout.top - pad * 0.5f).coerceAtLeast(2f * density)
            val bottom = cutout.bottom + pad
            val isDetachedPunchHole = cutout.top > (5f * density)

            if (isDetachedPunchHole) {
                // Full crisp ring/pill wrapping punch-hole cameras (Samsung, Pixel, Xiaomi, OnePlus, Nothing)
                val rx = (bottom - top) / 2f
                rectF.set(left, top, right, bottom)
                canvas.drawRoundRect(rectF, rx, rx, glowPaint)
                canvas.drawRoundRect(rectF, rx, rx, primaryPaint)
            } else {
                // Sleek semicircular arc hugging top-edge waterdrop / teardrop notches (Oppo F11, etc.)
                val cx = (left + right) / 2f
                val r = maxOf((right - left) / 2f, (bottom - top) * 0.62f, 16f * density)
                rectF.set(cx - r, top - r * 0.35f, cx + r, top + r * 1.55f)
                canvas.drawArc(rectF, 15f, 150f, false, glowPaint)
                canvas.drawArc(rectF, 15f, 150f, false, primaryPaint)
            }

            // Flanking minimalist Nothing dots (only draw on sides with breathing room)
            primaryPaint.style = Paint.Style.FILL
            val dotY = (top + bottom) / 2f
            val dotR = (2.1f + 1.0f * intensity) * density
            val spread = (9f + 4f * intensity) * density
            if (left - spread > 8f * density) {
                canvas.drawCircle(left - spread, dotY, dotR, primaryPaint)
            }
            if (right + spread < w - 8f * density) {
                canvas.drawCircle(right + spread, dotY, dotR, primaryPaint)
            }
            return
        }

        // Classic fallback when phone reports no display cutout
        val cx = w / 2f
        val notchRadius = 18f * density
        val topY = 8f * density
        rectF.set(cx - notchRadius, topY - notchRadius * 0.45f, cx + notchRadius, topY + notchRadius * 1.55f)
        canvas.drawArc(rectF, 15f, 150f, false, glowPaint)
        canvas.drawArc(rectF, 15f, 150f, false, primaryPaint)

        primaryPaint.style = Paint.Style.FILL
        val dotOffset = notchRadius + 10f * density + (4f * density * intensity)
        val dotY = topY + notchRadius * 0.72f
        val dotR = (2.2f + 1.1f * intensity) * density
        canvas.drawCircle(cx - dotOffset, dotY, dotR, primaryPaint)
        canvas.drawCircle(cx + dotOffset, dotY, dotR, primaryPaint)
    }

    /**
     * 2. TOP DOTS: Sleek 4dp Nothing OS dot-matrix strip tucked along the very top edge.
     */
    private fun drawTopDotBar(canvas: Canvas, w: Float, colorArgb: Int) {
        val dotCount = 19
        val marginX = 36f * density
        val usableW = (w - marginX * 2f).coerceAtLeast(100f)
        val step = usableW / (dotCount - 1)
        val y = 9f * density
        val centerIdx = dotCount / 2

        primaryPaint.style = Paint.Style.FILL
        glowPaint.style = Paint.Style.FILL

        for (i in 0 until dotCount) {
            val distNorm = kotlin.math.abs(i - centerIdx).toFloat() / centerIdx
            // Dots radiate cleanly from center outward based on beat intensity
            val localAlpha = ((intensity * 1.35f) - distNorm * 0.55f).coerceIn(0f, 1f)
            if (localAlpha <= 0.02f) continue

            val cx = marginX + i * step
            val radius = (1.7f + 1.2f * localAlpha) * density
            val dotColor = if (i == centerIdx && effectColor == ScreenEffectColor.RED_WHITE) {
                effectColor.secondaryArgb
            } else {
                colorArgb
            }

            glowPaint.color = withAlpha(dotColor, (localAlpha * 75).toInt())
            canvas.drawCircle(cx, y, radius * 2.1f, glowPaint)

            primaryPaint.color = withAlpha(dotColor, (localAlpha * 255).toInt())
            canvas.drawCircle(cx, y, radius, primaryPaint)
        }
    }

    /**
     * 3. SIDE LINES: Hairline 2.5dp minimalist glow hugging only the left & right vertical edges.
     * Center 98% of the screen remains completely untouched and crystal clear.
     */
    private fun drawEdgeLine(canvas: Canvas, w: Float, h: Float, colorArgb: Int) {
        val lineW = 2.6f * density
        val glowW = 10f * density
        val padY = h * 0.14f
        val topY = padY
        val botY = h - padY

        val alphaPeak = (intensity * 240).toInt()
        val glowPeak = (intensity * 80).toInt()
        val transparent = withAlpha(colorArgb, 0)
        val midSolid = withAlpha(colorArgb, alphaPeak)
        val midGlow = withAlpha(colorArgb, glowPeak)

        primaryPaint.style = Paint.Style.FILL
        primaryPaint.shader = LinearGradient(
            0f, topY, 0f, botY,
            intArrayOf(transparent, midSolid, midSolid, transparent),
            floatArrayOf(0f, 0.25f, 0.75f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, topY, lineW, botY, primaryPaint)
        canvas.drawRect(w - lineW, topY, w, botY, primaryPaint)
        primaryPaint.shader = null

        glowPaint.style = Paint.Style.FILL
        glowPaint.shader = LinearGradient(
            0f, 0f, glowW, 0f,
            midGlow, transparent, Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, topY, glowW, botY, glowPaint)

        glowPaint.shader = LinearGradient(
            w - glowW, 0f, w, 0f,
            transparent, midGlow, Shader.TileMode.CLAMP
        )
        canvas.drawRect(w - glowW, topY, w, botY, glowPaint)
        glowPaint.shader = null
    }

    /**
     * 4. CORNERS: Ultra-minimal glowing rounded arcs hugging only the 4 corners of the display.
     */
    private fun drawCornerArcs(canvas: Canvas, w: Float, h: Float, colorArgb: Int) {
        val inset = 5f * density
        val arcSize = 46f * density
        val strokeCore = 2.8f * density
        val strokeGlow = 7.5f * density

        glowPaint.style = Paint.Style.STROKE
        glowPaint.strokeCap = Paint.Cap.ROUND
        glowPaint.strokeWidth = strokeGlow
        glowPaint.color = withAlpha(colorArgb, (intensity * 85).toInt())

        primaryPaint.style = Paint.Style.STROKE
        primaryPaint.strokeCap = Paint.Cap.ROUND
        primaryPaint.strokeWidth = strokeCore
        primaryPaint.color = withAlpha(colorArgb, (intensity * 255).toInt())

        val sweep = 74f * (0.65f + 0.35f * intensity)
        val padAngle = (90f - sweep) / 2f

        // Top-Left (180..270)
        rectF.set(inset, inset, inset + arcSize, inset + arcSize)
        canvas.drawArc(rectF, 180f + padAngle, sweep, false, glowPaint)
        canvas.drawArc(rectF, 180f + padAngle, sweep, false, primaryPaint)

        // Top-Right (270..360)
        rectF.set(w - inset - arcSize, inset, w - inset, inset + arcSize)
        canvas.drawArc(rectF, 270f + padAngle, sweep, false, glowPaint)
        canvas.drawArc(rectF, 270f + padAngle, sweep, false, primaryPaint)

        // Bottom-Right (0..90)
        rectF.set(w - inset - arcSize, h - inset - arcSize, w - inset, h - inset)
        canvas.drawArc(rectF, 0f + padAngle, sweep, false, glowPaint)
        canvas.drawArc(rectF, 0f + padAngle, sweep, false, primaryPaint)

        // Bottom-Left (90..180)
        rectF.set(inset, h - inset - arcSize, inset + arcSize, h - inset)
        canvas.drawArc(rectF, 90f + padAngle, sweep, false, glowPaint)
        canvas.drawArc(rectF, 90f + padAngle, sweep, false, primaryPaint)
    }

    /**
     * 5. EDGE DOTS: Minimalist Nothing dot-matrix pulses arranged cleanly along left & right bezels.
     */
    private fun drawEdgeDots(canvas: Canvas, w: Float, h: Float, colorArgb: Int) {
        val count = 13
        val padY = h * 0.20f
        val usableH = (h - padY * 2f).coerceAtLeast(120f)
        val step = usableH / (count - 1)
        val xInset = 5.5f * density
        val centerIdx = count / 2

        primaryPaint.style = Paint.Style.FILL
        glowPaint.style = Paint.Style.FILL

        for (i in 0 until count) {
            val distNorm = kotlin.math.abs(i - centerIdx).toFloat() / centerIdx
            val localAlpha = ((intensity * 1.35f) - distNorm * 0.55f).coerceIn(0f, 1f)
            if (localAlpha <= 0.02f) continue

            val cy = padY + i * step
            val r = (1.6f + 1.1f * localAlpha) * density
            val dotColor = if (i == centerIdx && effectColor == ScreenEffectColor.RED_WHITE) {
                effectColor.secondaryArgb
            } else {
                colorArgb
            }

            glowPaint.color = withAlpha(dotColor, (localAlpha * 75).toInt())
            primaryPaint.color = withAlpha(dotColor, (localAlpha * 255).toInt())

            // Left edge dot
            canvas.drawCircle(xInset, cy, r * 2.0f, glowPaint)
            canvas.drawCircle(xInset, cy, r, primaryPaint)

            // Right edge dot
            canvas.drawCircle(w - xInset, cy, r * 2.0f, glowPaint)
            canvas.drawCircle(w - xInset, cy, r, primaryPaint)
        }
    }

    /**
     * 6. MINI PILL: Compact floating dark pill (~88dp x 18dp) tucked right under the top notch
     * with 5 Nothing dot-matrix LEDs pulsing symmetrically on each beat.
     */
    private fun drawMiniGlyphPill(canvas: Canvas, w: Float, colorArgb: Int) {
        val pillW = 88f * density
        val pillH = 18f * density
        val left = (w - pillW) / 2f
        val cutoutBottom = findTopCameraCutoutRect(w)?.bottom?.toFloat() ?: 0f
        val top = maxOf(30f * density, cutoutBottom + 5f * density).coerceAtMost(50f * density)
        val corner = pillH / 2f

        rectF.set(left, top, left + pillW, top + pillH)
        canvas.drawRoundRect(rectF, corner, corner, pillBgPaint)

        pillStrokePaint.color = withAlpha(
            if (intensity > 0.2f) colorArgb else Color.parseColor("#2A2A2A"),
            (110 + intensity * 145).toInt().coerceIn(0, 255)
        )
        canvas.drawRoundRect(rectF, corner, corner, pillStrokePaint)

        val dots = 5
        val innerMargin = 16f * density
        val step = (pillW - innerMargin * 2f) / (dots - 1)
        val cy = top + pillH / 2f
        val centerIdx = 2

        primaryPaint.style = Paint.Style.FILL
        for (i in 0 until dots) {
            val cx = left + innerMargin + i * step
            val dist = kotlin.math.abs(i - centerIdx)
            val dotEnergy = (intensity * 1.25f - dist * 0.22f).coerceIn(0f, 1f)
            val r = (2.1f + 1.0f * dotEnergy) * density

            if (dotEnergy > 0.08f) {
                val dotColor = if (i == centerIdx && effectColor == ScreenEffectColor.RED_WHITE) {
                    effectColor.secondaryArgb
                } else {
                    colorArgb
                }
                primaryPaint.color = withAlpha(dotColor, (dotEnergy * 255).toInt())
            } else {
                primaryPaint.color = Color.parseColor("#2F2F2F")
            }
            canvas.drawCircle(cx, cy, r, primaryPaint)
        }
    }

    private fun withAlpha(colorArgb: Int, alpha: Int): Int =
        (colorArgb and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)
}
