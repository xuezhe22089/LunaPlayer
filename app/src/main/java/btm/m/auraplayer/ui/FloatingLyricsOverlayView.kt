// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.SystemClock
import android.text.TextPaint
import android.text.TextUtils
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewOutlineProvider
import btm.m.auraplayer.data.FloatingLyricsAlignment
import btm.m.auraplayer.data.FloatingLyricsBackgroundMaterial
import btm.m.auraplayer.data.FloatingLyricsColorMode
import btm.m.auraplayer.data.FloatingLyricsConfig
import btm.m.auraplayer.data.FloatingLyricsLineMode
import btm.m.auraplayer.data.FloatingLyricsStyle
import btm.m.auraplayer.data.FloatingLyricsSurfaceTone
import btm.m.auraplayer.lyrics.LyricLine
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

internal enum class FloatingLyricsControlAction {
    LOCK,
    PREV,
    PLAY_PAUSE,
    NEXT,
    FONT_DEC,
    FONT_INC,
    SETTINGS,
    CLOSE,
}

internal data class FloatingLyricsRenderState(
    val visible: Boolean = false,
    val isPlaying: Boolean = false,
    val accentArgb: Int = 0xFF7FA6F2.toInt(),
    val previewSurfaceArgb: Int? = null,
    val lineKey: String = "",
    val primaryText: String = "",
    val secondaryText: String = "",
    val secondaryIsTranslation: Boolean = false,
    val isFallbackTitle: Boolean = false,
    val activeLine: LyricLine? = null,
    val positionMs: Long = 0L,
    val positionAnchorElapsedMs: Long = 0L,
    val playbackSpeed: Float = 1f,
)

internal interface FloatingLyricsOverlayCallbacks {
    fun onControlAction(action: FloatingLyricsControlAction)
    fun onDragVerticalDelta(deltaYPx: Float)
    fun onDragFinished()
    fun onControlsExpandedChanged(expanded: Boolean)
    fun onBackgroundCardVisibilityChanged(visible: Boolean)
}

@SuppressLint("ViewConstructor")
internal class FloatingLyricsOverlayView(
    context: Context,
    private val callbacks: FloatingLyricsOverlayCallbacks,
) : View(context) {

    private val density = resources.displayMetrics.density
    private val fontScale = resources.configuration.fontScale.coerceIn(0.85f, 1.45f)
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()

    private var config = FloatingLyricsConfig()
    private var target = FloatingLyricsRenderState()

    // Smooth visual interpolation state (60/120Hz frame-independent)
    private var currentAlpha = 0f
    private var currentAccentArgb = 0xFF7FA6F2.toInt()
    private var controlsProgress = 0f
    private var glassPresence = 0f
    private var dragLiftProgress = 0f
    private var controlsExpanded = false
    private var isDragging = false
    private var reportedCardVisible = false

    // Line-switch transition state
    private var displayedLineKey = ""
    private var outgoingPrimary = ""
    private var outgoingSecondary = ""
    private var outgoingSecondaryIsTranslation = false
    private var lineTransitionStartMs = 0L
    private var lineTransitionProgress = 1f

    // Touch & button state
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawY = 0f
    private var pressedButtonIndex = -1
    private var rippleButtonIndex = -1
    private var rippleAlpha = 0f

    private var lastFrameNanos = 0L
    private var animating = false

    private val cardRect = RectF()
    private val outlineRect = RectF()
    private var outlineRadiusPx = 0f
    private val clipRect = RectF()
    private val buttonRects = Array(CONTROL_ACTIONS.size) { RectF() }
    private val iconPath = Path()
    private val edgeHighlightRenderer = FloatingLyricsEdgeHighlightRenderer()

    private val primaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 700, false)
    }
    private val primaryStrokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 700, false)
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val secondaryPaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 500, false)
    }
    private val secondaryStrokePaint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 500, false)
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val solidFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val iconStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val toolbarLabelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create(Typeface.DEFAULT, 700, false)
        textAlign = Paint.Align.CENTER
    }

    private val frameRunnable = Runnable {
        animating = false
        stepAnimation()
    }

    private val autoHideControlsRunnable = Runnable {
        if (controlsExpanded && !isDragging) {
            setControlsExpanded(false)
        }
    }

    init {
        setWillNotDraw(false)
        setLayerType(LAYER_TYPE_HARDWARE, null)
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val r = outlineRadiusPx.coerceAtLeast(0f)
                if (outlineRect.width() > 1f && outlineRect.height() > 1f) {
                    outline.setRoundRect(
                        outlineRect.left.roundToInt(),
                        outlineRect.top.roundToInt(),
                        outlineRect.right.roundToInt(),
                        outlineRect.bottom.roundToInt(),
                        r,
                    )
                } else {
                    outline.setRoundRect(0, 0, view.width, view.height, r)
                }
            }
        }
        clipToOutline = true
    }

    fun computeDesiredWindowHeightPx(cfg: FloatingLyricsConfig, includeToolbarSlot: Boolean): Int {
        val primaryPx = sp(cfg.fontSizeSp)
        primaryPaint.textSize = primaryPx
        val primaryFm = primaryPaint.fontMetrics
        val primaryLineH = primaryFm.descent - primaryFm.ascent
        val secondaryLineH = if (cfg.lineMode == FloatingLyricsLineMode.DUAL_LINE) {
            secondaryPaint.textSize = primaryPx * 0.78f
            val secondaryFm = secondaryPaint.fontMetrics
            (secondaryFm.descent - secondaryFm.ascent) + dp(4f)
        } else {
            0f
        }
        val topPad = dp(12f)
        val bottomPad = dp(11f)
        val toolbarBand = if (includeToolbarSlot) dp(TOOLBAR_HEIGHT_DP + 8f) else 0f
        return (topPad + primaryLineH + secondaryLineH + bottomPad + toolbarBand).roundToInt().coerceAtLeast(1)
    }

    fun isBackgroundCardExpectedVisible(): Boolean =
        config.style == FloatingLyricsStyle.FROSTED_GLASS || controlsExpanded || isDragging

    fun updateState(nextConfig: FloatingLyricsConfig, nextTarget: FloatingLyricsRenderState) {
        val prevLocked = config.locked
        config = nextConfig
        if (nextConfig.locked && controlsExpanded) {
            setControlsExpanded(false, notifyCallback = false)
        } else if (prevLocked && !nextConfig.locked) {
            scheduleAnimation()
        }

        val lineChanged = nextTarget.lineKey != displayedLineKey
        if (lineChanged) {
            if (displayedLineKey.isNotEmpty() && target.primaryText.isNotBlank()) {
                outgoingPrimary = target.primaryText
                outgoingSecondary = target.secondaryText
                outgoingSecondaryIsTranslation = target.secondaryIsTranslation
                lineTransitionStartMs = SystemClock.uptimeMillis()
                lineTransitionProgress = 0f
            } else {
                outgoingPrimary = ""
                outgoingSecondary = ""
                lineTransitionProgress = 1f
            }
            displayedLineKey = nextTarget.lineKey
        }

        target = nextTarget
        if (nextTarget.visible && visibility != VISIBLE) {
            visibility = VISIBLE
        }
        notifyCardVisibilityIfChanged()
        scheduleAnimation()
    }

    fun revealControlsTemporarily() {
        if (config.locked) return
        setControlsExpanded(true)
    }

    fun collapseControlsImmediately() {
        setControlsExpanded(false)
    }

    fun stopAnimating() {
        removeCallbacks(frameRunnable)
        removeCallbacks(autoHideControlsRunnable)
        animating = false
    }

    private fun notifyCardVisibilityIfChanged() {
        val nowVisible = target.visible && isBackgroundCardExpectedVisible()
        if (nowVisible != reportedCardVisible) {
            reportedCardVisible = nowVisible
            callbacks.onBackgroundCardVisibilityChanged(nowVisible)
        }
    }

    private fun setControlsExpanded(expanded: Boolean, notifyCallback: Boolean = true) {
        removeCallbacks(autoHideControlsRunnable)
        val changed = controlsExpanded != expanded
        controlsExpanded = expanded
        if (expanded) {
            postDelayed(autoHideControlsRunnable, CONTROLS_AUTO_HIDE_MS)
        }
        notifyCardVisibilityIfChanged()
        if (changed && notifyCallback) {
            callbacks.onControlsExpandedChanged(expanded)
        }
        scheduleAnimation()
    }

    private fun resetControlsAutoHideTimer() {
        if (controlsExpanded) {
            removeCallbacks(autoHideControlsRunnable)
            postDelayed(autoHideControlsRunnable, CONTROLS_AUTO_HIDE_MS)
        }
    }

    private fun scheduleAnimation() {
        if (!animating) {
            animating = true
            lastFrameNanos = System.nanoTime()
            postOnAnimation(frameRunnable)
        }
        invalidate()
    }

    private fun stepAnimation() {
        val nowNanos = System.nanoTime()
        val dt = ((nowNanos - lastFrameNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameNanos = nowNanos

        val targetAlpha = if (target.visible) 1f else 0f
        val alphaRate = if (target.visible) 14f else 11f
        currentAlpha = expLerp(currentAlpha, targetAlpha, alphaRate, dt)
        currentAccentArgb = lerpArgb(currentAccentArgb, target.accentArgb, 1f - exp(-9f * dt))

        val targetControls = if (controlsExpanded && !config.locked) 1f else 0f
        controlsProgress = expLerp(controlsProgress, targetControls, 15f, dt)

        val targetGlass = if (isBackgroundCardExpectedVisible()) 1f else 0f
        glassPresence = expLerp(glassPresence, targetGlass, 14f, dt)

        val targetLift = if (isDragging) 1f else 0f
        dragLiftProgress = expLerp(dragLiftProgress, targetLift, 18f, dt)

        if (rippleAlpha > 0.005f && pressedButtonIndex < 0) {
            rippleAlpha = expLerp(rippleAlpha, 0f, 12f, dt)
            if (rippleAlpha < 0.006f) {
                rippleAlpha = 0f
                rippleButtonIndex = -1
            }
        }

        if (lineTransitionProgress < 1f) {
            val elapsed = (SystemClock.uptimeMillis() - lineTransitionStartMs).coerceAtLeast(0L)
            lineTransitionProgress = (elapsed / LINE_TRANSITION_MS).coerceIn(0f, 1f)
            if (lineTransitionProgress >= 1f) {
                outgoingPrimary = ""
                outgoingSecondary = ""
            }
        }

        val alphaSettled = abs(currentAlpha - targetAlpha) < 0.004f
        val colorSettled = currentAccentArgb == target.accentArgb
        val controlsSettled = abs(controlsProgress - targetControls) < 0.004f
        val glassSettled = abs(glassPresence - targetGlass) < 0.004f
        val liftSettled = abs(dragLiftProgress - targetLift) < 0.004f
        val lineSettled = lineTransitionProgress >= 0.999f
        val rippleSettled = rippleAlpha <= 0.005f && pressedButtonIndex < 0

        if (alphaSettled) currentAlpha = targetAlpha
        if (controlsSettled) controlsProgress = targetControls
        if (glassSettled) glassPresence = targetGlass
        if (liftSettled) dragLiftProgress = targetLift

        if (currentAlpha <= 0.003f && !target.visible) {
            if (visibility != GONE) visibility = GONE
            return
        }

        invalidate()

        val needsContinuousSweep = target.visible &&
            target.isPlaying &&
            (
                (target.activeLine?.hasWordTiming() == true && config.wordByWordSweep) ||
                    isPrimaryTextOverflowing()
                )

        if (!alphaSettled || !colorSettled || !controlsSettled || !glassSettled || !liftSettled || !lineSettled || !rippleSettled || needsContinuousSweep) {
            animating = true
            postOnAnimation(frameRunnable)
        }
    }

    private fun isPrimaryTextOverflowing(): Boolean {
        val text = target.primaryText
        if (text.isEmpty() || width <= 0) return false
        val avail = (width - dp(36f)).coerceAtLeast(1f)
        primaryPaint.textSize = sp(config.fontSizeSp)
        return primaryPaint.measureText(text) > avail
    }

    private fun interpolatedPositionMs(): Long {
        if (!target.isPlaying || target.positionAnchorElapsedMs <= 0L) return target.positionMs
        val elapsed = (SystemClock.elapsedRealtime() - target.positionAnchorElapsedMs).coerceIn(0L, 10_000L)
        return (target.positionMs + (elapsed * target.playbackSpeed).roundToInt()).coerceAtLeast(0L)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (config.locked || !target.visible) return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawY = event.rawY
                isDragging = false
                pressedButtonIndex = findToolbarButtonAt(event.x, event.y)
                if (pressedButtonIndex >= 0) {
                    rippleButtonIndex = pressedButtonIndex
                    rippleAlpha = 1f
                    resetControlsAutoHideTimer()
                    scheduleAnimation()
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                if (!isDragging && (abs(dy) > touchSlop || abs(dx) > touchSlop * 1.25f)) {
                    isDragging = true
                    pressedButtonIndex = -1
                    performAuraHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    removeCallbacks(autoHideControlsRunnable)
                    notifyCardVisibilityIfChanged()
                    scheduleAnimation()
                }
                if (isDragging) {
                    val stepY = event.rawY - lastRawY
                    lastRawY = event.rawY
                    if (abs(stepY) > 0.25f) {
                        callbacks.onDragVerticalDelta(stepY)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (isDragging) {
                    isDragging = false
                    callbacks.onDragFinished()
                    if (controlsExpanded) resetControlsAutoHideTimer()
                    notifyCardVisibilityIfChanged()
                    scheduleAnimation()
                } else {
                    val hitIdx = findToolbarButtonAt(event.x, event.y)
                    if (pressedButtonIndex >= 0 && hitIdx == pressedButtonIndex) {
                        val action = CONTROL_ACTIONS[hitIdx]
                        performAuraHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        callbacks.onControlAction(action)
                        if (action != FloatingLyricsControlAction.LOCK && action != FloatingLyricsControlAction.CLOSE) {
                            resetControlsAutoHideTimer()
                        }
                    } else {
                        performAuraHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        setControlsExpanded(!controlsExpanded)
                    }
                }
                pressedButtonIndex = -1
                scheduleAnimation()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                if (isDragging) {
                    isDragging = false
                    callbacks.onDragFinished()
                    notifyCardVisibilityIfChanged()
                }
                pressedButtonIndex = -1
                scheduleAnimation()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun findToolbarButtonAt(x: Float, y: Float): Int {
        if (controlsProgress < 0.45f) return -1
        for (i in buttonRects.indices) {
            if (buttonRects[i].contains(x, y)) return i
        }
        return -1
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (currentAlpha <= 0.003f || width <= 0 || height <= 0) return

        val opacityFactor = (config.opacityPercent / 100f).coerceIn(0.35f, 1f)
        val masterAlpha = (currentAlpha * opacityFactor).coerceIn(0f, 1f)

        val primaryTextPx = sp(config.fontSizeSp)
        val secondaryTextPx = primaryTextPx * 0.78f
        primaryPaint.textSize = primaryTextPx
        primaryStrokePaint.textSize = primaryTextPx
        primaryStrokePaint.strokeWidth = dp(2.2f)
        secondaryPaint.textSize = secondaryTextPx
        secondaryStrokePaint.textSize = secondaryTextPx
        secondaryStrokePaint.strokeWidth = dp(1.7f)

        val primaryFm = primaryPaint.fontMetrics
        val primaryLineH = primaryFm.descent - primaryFm.ascent
        val dualLine = config.lineMode == FloatingLyricsLineMode.DUAL_LINE
        val secondaryFm = secondaryPaint.fontMetrics
        val secondaryLineH = if (dualLine) secondaryFm.descent - secondaryFm.ascent else 0f
        val lineGap = if (dualLine) dp(4f) else 0f

        val cardPadTop = dp(12f)
        val lyricsBlockHeight = primaryLineH + (if (dualLine) lineGap + secondaryLineH else 0f)

        // Lock cardRect 1:1 to the exact View/Dialog window bounds (0, 0, width, height) so
        // Window.setBackgroundBlurRadius NEVER mismatches or creates a double-height blur layer!
        cardRect.set(0f, 0f, width.toFloat(), height.toFloat())
        val cornerRadiusPx = dp(config.activeCornerRadiusDp().toFloat())
            .coerceAtMost(min(cardRect.width(), cardRect.height()) * 0.5f)
        syncOutlineIfChanged(cardRect, cornerRadiusPx)

        val darkSystem = isSystemDarkMode()
        val lightSurfaceActive = glassPresence > 0.45f && isActiveSurfaceLight(darkSystem)

        // 1. Background material (ZERO background gradients, ZERO height mismatch)
        if (glassPresence > 0.01f) {
            drawBackgroundMaterial(
                canvas = canvas,
                rect = cardRect,
                cornerRadiusPx = cornerRadiusPx,
                darkSystem = darkSystem,
                presenceAlpha = masterAlpha * glassPresence,
            )
        }

        // 2. Lyrics text region with smooth clip & cross-slide transitions
        val textPaddingH = dp(16f)
        val textLeft = cardRect.left + textPaddingH
        val textRight = cardRect.right - textPaddingH
        val textWidth = (textRight - textLeft).coerceAtLeast(1f)
        val lyricsTop = cardRect.top + cardPadTop
        val primaryBaseline = lyricsTop - primaryFm.ascent
        val secondaryBaseline = lyricsTop + primaryLineH + lineGap - secondaryFm.ascent

        clipRect.set(textLeft - dp(4f), cardRect.top + dp(3f), textRight + dp(4f), lyricsTop + lyricsBlockHeight + dp(6f))
        val saveTextClip = canvas.save()
        canvas.clipRect(clipRect)

        val posMs = interpolatedPositionMs()
        val t = easeOutCubic(lineTransitionProgress)

        if (outgoingPrimary.isNotEmpty() && lineTransitionProgress < 0.999f) {
            val outAlpha = masterAlpha * (1f - t)
            val outOffsetY = -dp(11f) * t
            val outScale = 1f - 0.04f * t
            if (outAlpha > 0.01f) {
                val saveOut = canvas.save()
                canvas.translate(0f, outOffsetY)
                canvas.scale(outScale, outScale, cardRect.centerX(), primaryBaseline)
                drawPrimaryLine(
                    canvas = canvas,
                    text = outgoingPrimary,
                    line = null,
                    posMs = posMs,
                    left = textLeft,
                    availWidth = textWidth,
                    baseline = primaryBaseline,
                    alpha = outAlpha,
                    isFallback = false,
                    onLightSurface = lightSurfaceActive,
                )
                if (dualLine && outgoingSecondary.isNotEmpty()) {
                    drawSecondaryLine(
                        canvas = canvas,
                        text = outgoingSecondary,
                        isTranslation = outgoingSecondaryIsTranslation,
                        left = textLeft,
                        availWidth = textWidth,
                        baseline = secondaryBaseline,
                        alpha = outAlpha,
                        onLightSurface = lightSurfaceActive,
                    )
                }
                canvas.restoreToCount(saveOut)
            }
        }

        val inAlpha = masterAlpha * (if (lineTransitionProgress < 1f) t else 1f)
        val inOffsetY = if (lineTransitionProgress < 1f) dp(12f) * (1f - t) else 0f
        val inScale = if (lineTransitionProgress < 1f) 0.96f + 0.04f * t else 1f
        if (inAlpha > 0.01f && target.primaryText.isNotEmpty()) {
            val saveIn = canvas.save()
            canvas.translate(0f, inOffsetY)
            canvas.scale(inScale, inScale, cardRect.centerX(), primaryBaseline)
            drawPrimaryLine(
                canvas = canvas,
                text = target.primaryText,
                line = target.activeLine,
                posMs = posMs,
                left = textLeft,
                availWidth = textWidth,
                baseline = primaryBaseline,
                alpha = inAlpha,
                isFallback = target.isFallbackTitle,
                onLightSurface = lightSurfaceActive,
            )
            if (dualLine && target.secondaryText.isNotEmpty()) {
                drawSecondaryLine(
                    canvas = canvas,
                    text = target.secondaryText,
                    isTranslation = target.secondaryIsTranslation,
                    left = textLeft,
                    availWidth = textWidth,
                    baseline = secondaryBaseline,
                    alpha = inAlpha,
                    onLightSurface = lightSurfaceActive,
                )
            }
            canvas.restoreToCount(saveIn)
        }
        canvas.restoreToCount(saveTextClip)

        // 3. Collapsible Aura Floating Control Toolbar
        if (controlsProgress > 0.03f && !config.locked) {
            val toolbarTop = lyricsTop + lyricsBlockHeight + dp(8f)
            drawControlToolbar(
                canvas = canvas,
                left = cardRect.left + dp(10f),
                right = cardRect.right - dp(10f),
                top = toolbarTop,
                bottom = cardRect.bottom - dp(5f),
                alpha = currentAlpha * controlsProgress,
                onLightSurface = lightSurfaceActive,
            )
        }
    }

    private fun syncOutlineIfChanged(rect: RectF, radius: Float) {
        if (
            abs(outlineRect.left - rect.left) > 0.5f ||
            abs(outlineRect.top - rect.top) > 0.5f ||
            abs(outlineRect.right - rect.right) > 0.5f ||
            abs(outlineRect.bottom - rect.bottom) > 0.5f ||
            abs(outlineRadiusPx - radius) > 0.5f
        ) {
            outlineRect.set(rect)
            outlineRadiusPx = radius
            invalidateOutline()
        }
    }

    private fun drawBackgroundMaterial(
        canvas: Canvas,
        rect: RectF,
        cornerRadiusPx: Float,
        darkSystem: Boolean,
        presenceAlpha: Float,
    ) {
        when (config.backgroundMaterial) {
            FloatingLyricsBackgroundMaterial.SOLID -> {
                val p = config.solidParams
                val baseRgb = resolveSurfaceRgb(p.tone, p.customColor, darkSystem)
                val fillAlpha = ((p.opacityPercent / 100f) * presenceAlpha).coerceIn(0f, 1f)
                solidFillPaint.color = withAlpha(baseRgb, fillAlpha)
                canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, solidFillPaint)

                if (p.borderOpacityPercent > 0) {
                    val borderBase = if (isColorLight(baseRgb)) Color.BLACK else Color.WHITE
                    borderPaint.strokeWidth = dp(0.9f)
                    borderPaint.color = withAlpha(borderBase, (p.borderOpacityPercent / 100f) * presenceAlpha)
                    canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, borderPaint)
                }
            }

            FloatingLyricsBackgroundMaterial.BLUR -> {
                val p = config.blurParams
                val baseRgb = resolveSurfaceRgb(p.tone, p.customColor, darkSystem)
                val fillAlpha = ((p.tintOpacityPercent / 100f) * presenceAlpha).coerceIn(0f, 0.9f)
                if (fillAlpha > 0.005f) {
                    solidFillPaint.color = withAlpha(baseRgb, fillAlpha)
                    canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, solidFillPaint)
                }

                if (p.borderOpacityPercent > 0) {
                    val borderBase = if (isColorLight(baseRgb)) Color.BLACK else Color.WHITE
                    borderPaint.strokeWidth = dp(0.9f)
                    borderPaint.color = withAlpha(borderBase, (p.borderOpacityPercent / 100f) * presenceAlpha)
                    canvas.drawRoundRect(rect, cornerRadiusPx, cornerRadiusPx, borderPaint)
                }

                // Crisp border-only diagonal rim highlight for Blur mode (zero interior wash)
                if (p.highlightPercent > 0) {
                    edgeHighlightRenderer.draw(
                        canvas = canvas,
                        rect = rect,
                        cornerRadiusPx = cornerRadiusPx,
                        density = density,
                        highlightPercent = p.highlightPercent,
                        masterAlpha = presenceAlpha,
                    )
                }
            }
        }

        // Subtle drag handle bar when controls are expanded or actively dragging
        val handleVisibility = max(controlsProgress, dragLiftProgress) * presenceAlpha
        if (handleVisibility > 0.05f) {
            val pillW = dp(30f)
            val pillH = dp(3f)
            val pillTop = rect.top + dp(5f)
            val handleBase = if (isActiveSurfaceLight(darkSystem)) Color.BLACK else Color.WHITE
            handlePaint.color = withAlpha(handleBase, handleVisibility * 0.34f)
            canvas.drawRoundRect(
                rect.centerX() - pillW / 2f,
                pillTop,
                rect.centerX() + pillW / 2f,
                pillTop + pillH,
                pillH / 2f,
                pillH / 2f,
                handlePaint,
            )
        }
    }

    private fun drawPrimaryLine(
        canvas: Canvas,
        text: String,
        line: LyricLine?,
        posMs: Long,
        left: Float,
        availWidth: Float,
        baseline: Float,
        alpha: Float,
        isFallback: Boolean,
        onLightSurface: Boolean,
    ) {
        val textWidth = primaryPaint.measureText(text)
        val hasWords = line != null && line.hasWordTiming() && config.wordByWordSweep
        val sungChars = if (hasWords) {
            line.sungCharProgress(posMs.toInt()).coerceIn(0f, text.length.toFloat())
        } else {
            text.length.toFloat()
        }
        val lineFraction = when {
            hasWords && text.isNotEmpty() -> (sungChars / text.length.toFloat()).coerceIn(0f, 1f)
            line != null && line.end > line.start -> {
                ((posMs - line.start).toFloat() / (line.end - line.start).toFloat()).coerceIn(0f, 1f)
            }
            else -> 0f
        }

        val startX = if (textWidth > availWidth) {
            val overflow = textWidth - availWidth
            val panFraction = ((lineFraction - 0.22f) / 0.62f).coerceIn(0f, 1f)
            left - overflow * smoothStep(panFraction)
        } else {
            when (config.alignment) {
                FloatingLyricsAlignment.LEFT -> left
                FloatingLyricsAlignment.CENTER -> left + (availWidth - textWidth) / 2f
                FloatingLyricsAlignment.RIGHT -> left + (availWidth - textWidth)
            }
        }

        val activeColor = resolvePrimaryActiveColor(isFallback, onLightSurface)
        val unsungBase = if (onLightSurface) 0xFF1A1E28.toInt() else Color.WHITE
        val unsungColor = withAlpha(unsungBase, alpha * 0.56f)
        val litColor = withAlpha(activeColor, alpha)

        // Text shadow / halo ONLY when config.textShadow is enabled (default OFF)
        if (config.textShadow) {
            val shadowBase = if (onLightSurface) Color.WHITE else 0xFF06080E.toInt()
            primaryStrokePaint.color = withAlpha(shadowBase, alpha * 0.56f)
            primaryStrokePaint.setShadowLayer(
                dp(4.8f),
                0f,
                dp(1.4f),
                Color.argb((alpha * 165f).roundToInt().coerceIn(0, 200), 0, 0, 0),
            )
            canvas.drawText(text, startX, baseline, primaryStrokePaint)
        }

        if (hasWords && sungChars < text.length.toFloat() && text.isNotEmpty()) {
            val whole = sungChars.toInt().coerceIn(0, text.length)
            val frac = (sungChars - whole).coerceIn(0f, 1f)
            val beforeWidth = if (whole > 0) primaryPaint.measureText(text, 0, whole) else 0f
            val charWidth = if (whole < text.length) primaryPaint.measureText(text, whole, whole + 1) else 0f
            val sweepX = startX + beforeWidth + charWidth * frac
            val feather = max(dp(10f), primaryPaint.textSize * 0.52f)
            primaryPaint.shader = LinearGradient(
                sweepX - feather * 0.5f,
                baseline,
                sweepX + feather * 0.5f,
                baseline,
                litColor,
                unsungColor,
                Shader.TileMode.CLAMP,
            )
            primaryPaint.color = Color.WHITE
        } else {
            primaryPaint.shader = null
            primaryPaint.color = litColor
        }

        if (config.textShadow) {
            primaryPaint.setShadowLayer(
                dp(4f),
                0f,
                dp(1.2f),
                Color.argb((alpha * 120f).roundToInt().coerceIn(0, 150), 0, 0, 0),
            )
        } else {
            primaryPaint.clearShadowLayer()
        }
        canvas.drawText(text, startX, baseline, primaryPaint)
        primaryPaint.shader = null
        primaryPaint.clearShadowLayer()
    }

    private fun drawSecondaryLine(
        canvas: Canvas,
        text: String,
        isTranslation: Boolean,
        left: Float,
        availWidth: Float,
        baseline: Float,
        alpha: Float,
        onLightSurface: Boolean,
    ) {
        val display = TextUtils.ellipsize(text, secondaryPaint, availWidth, TextUtils.TruncateAt.END).toString()
        val textWidth = secondaryPaint.measureText(display)
        val startX = when (config.alignment) {
            FloatingLyricsAlignment.LEFT -> left
            FloatingLyricsAlignment.CENTER -> left + (availWidth - textWidth) / 2f
            FloatingLyricsAlignment.RIGHT -> left + (availWidth - textWidth)
        }

        if (config.textShadow) {
            val shadowBase = if (onLightSurface) Color.WHITE else 0xFF06080E.toInt()
            secondaryStrokePaint.color = withAlpha(shadowBase, alpha * 0.46f)
            secondaryStrokePaint.setShadowLayer(
                dp(3.5f),
                0f,
                dp(1.1f),
                Color.argb((alpha * 140f).roundToInt().coerceIn(0, 175), 0, 0, 0),
            )
            canvas.drawText(display, startX, baseline, secondaryStrokePaint)
        }

        val secondaryBase = if (onLightSurface) 0xFF1A1E28.toInt() else Color.WHITE
        val secondaryAlpha = alpha * (if (isTranslation) 0.84f else 0.64f)
        secondaryPaint.color = withAlpha(secondaryBase, secondaryAlpha)
        if (config.textShadow) {
            secondaryPaint.setShadowLayer(
                dp(3f),
                0f,
                dp(1f),
                Color.argb((alpha * 110f).roundToInt().coerceIn(0, 140), 0, 0, 0),
            )
        } else {
            secondaryPaint.clearShadowLayer()
        }
        canvas.drawText(display, startX, baseline, secondaryPaint)
        secondaryPaint.clearShadowLayer()
    }

    private fun drawControlToolbar(
        canvas: Canvas,
        left: Float,
        right: Float,
        top: Float,
        bottom: Float,
        alpha: Float,
        onLightSurface: Boolean,
    ) {
        if (bottom <= top + dp(8f)) return

        val fgBase = if (onLightSurface) 0xFF141820.toInt() else Color.WHITE
        dividerPaint.color = withAlpha(fgBase, alpha * 0.14f)
        canvas.drawLine(left + dp(8f), top, right - dp(8f), top, dividerPaint)

        val rowTop = top + dp(3f)
        val rowHeight = (bottom - rowTop).coerceAtLeast(dp(24f))
        val slotW = (right - left) / CONTROL_ACTIONS.size.toFloat()
        val iconRadius = min(dp(8.5f), rowHeight * 0.29f)

        val iconColor = withAlpha(fgBase, alpha * 0.92f)
        val accentIconColor = withAlpha(resolvePrimaryActiveColor(false, onLightSurface), alpha)

        for (i in CONTROL_ACTIONS.indices) {
            val btnLeft = left + slotW * i
            val btnRight = btnLeft + slotW
            buttonRects[i].set(btnLeft, rowTop, btnRight, bottom)
            val cx = buttonRects[i].centerX()
            val cy = buttonRects[i].centerY()

            if (i == rippleButtonIndex && rippleAlpha > 0.01f) {
                val r = min(slotW, rowHeight) * 0.44f
                ripplePaint.color = withAlpha(fgBase, alpha * rippleAlpha * 0.22f)
                canvas.drawCircle(cx, cy, r, ripplePaint)
            }

            val action = CONTROL_ACTIONS[i]
            val tint = if (action == FloatingLyricsControlAction.PLAY_PAUSE) accentIconColor else iconColor
            drawToolbarIcon(canvas, action, cx, cy, iconRadius, tint)
        }
    }

    private fun drawToolbarIcon(
        canvas: Canvas,
        action: FloatingLyricsControlAction,
        cx: Float,
        cy: Float,
        r: Float,
        color: Int,
    ) {
        iconStrokePaint.color = color
        iconStrokePaint.strokeWidth = dp(1.7f)
        iconFillPaint.color = color

        when (action) {
            FloatingLyricsControlAction.LOCK -> {
                val bodyW = r * 1.45f
                val bodyH = r * 1.1f
                val bodyTop = cy - r * 0.1f
                canvas.drawRoundRect(
                    cx - bodyW / 2f,
                    bodyTop,
                    cx + bodyW / 2f,
                    bodyTop + bodyH,
                    dp(2.5f),
                    dp(2.5f),
                    iconStrokePaint,
                )
                val shackleR = r * 0.44f
                canvas.drawArc(
                    cx - shackleR,
                    bodyTop - shackleR * 1.55f,
                    cx + shackleR,
                    bodyTop + shackleR * 0.45f,
                    180f,
                    180f,
                    false,
                    iconStrokePaint,
                )
            }
            FloatingLyricsControlAction.PREV -> {
                val barX = cx - r * 0.62f
                canvas.drawLine(barX, cy - r * 0.65f, barX, cy + r * 0.65f, iconStrokePaint)
                iconPath.reset()
                iconPath.moveTo(cx + r * 0.68f, cy - r * 0.68f)
                iconPath.lineTo(cx - r * 0.36f, cy)
                iconPath.lineTo(cx + r * 0.68f, cy + r * 0.68f)
                iconPath.close()
                canvas.drawPath(iconPath, iconFillPaint)
            }
            FloatingLyricsControlAction.PLAY_PAUSE -> {
                if (target.isPlaying) {
                    val barW = r * 0.36f
                    val barH = r * 1.38f
                    val gap = r * 0.24f
                    canvas.drawRoundRect(cx - gap - barW, cy - barH / 2f, cx - gap, cy + barH / 2f, dp(1.5f), dp(1.5f), iconFillPaint)
                    canvas.drawRoundRect(cx + gap, cy - barH / 2f, cx + gap + barW, cy + barH / 2f, dp(1.5f), dp(1.5f), iconFillPaint)
                } else {
                    iconPath.reset()
                    iconPath.moveTo(cx - r * 0.45f, cy - r * 0.78f)
                    iconPath.lineTo(cx + r * 0.78f, cy)
                    iconPath.lineTo(cx - r * 0.45f, cy + r * 0.78f)
                    iconPath.close()
                    canvas.drawPath(iconPath, iconFillPaint)
                }
            }
            FloatingLyricsControlAction.NEXT -> {
                val barX = cx + r * 0.62f
                canvas.drawLine(barX, cy - r * 0.65f, barX, cy + r * 0.65f, iconStrokePaint)
                iconPath.reset()
                iconPath.moveTo(cx - r * 0.68f, cy - r * 0.68f)
                iconPath.lineTo(cx + r * 0.36f, cy)
                iconPath.lineTo(cx - r * 0.68f, cy + r * 0.68f)
                iconPath.close()
                canvas.drawPath(iconPath, iconFillPaint)
            }
            FloatingLyricsControlAction.FONT_DEC -> {
                toolbarLabelPaint.color = color
                toolbarLabelPaint.textSize = r * 1.48f
                val fm = toolbarLabelPaint.fontMetrics
                canvas.drawText("A-", cx, cy - (fm.ascent + fm.descent) / 2f, toolbarLabelPaint)
            }
            FloatingLyricsControlAction.FONT_INC -> {
                toolbarLabelPaint.color = color
                toolbarLabelPaint.textSize = r * 1.48f
                val fm = toolbarLabelPaint.fontMetrics
                canvas.drawText("A+", cx, cy - (fm.ascent + fm.descent) / 2f, toolbarLabelPaint)
            }
            FloatingLyricsControlAction.SETTINGS -> {
                canvas.drawCircle(cx, cy, r * 0.46f, iconStrokePaint)
                for (spoke in 0 until 6) {
                    val angle = Math.toRadians(spoke * 60.0)
                    val cosA = kotlin.math.cos(angle).toFloat()
                    val sinA = kotlin.math.sin(angle).toFloat()
                    canvas.drawLine(
                        cx + cosA * r * 0.52f,
                        cy + sinA * r * 0.52f,
                        cx + cosA * r * 0.92f,
                        cy + sinA * r * 0.92f,
                        iconStrokePaint,
                    )
                }
            }
            FloatingLyricsControlAction.CLOSE -> {
                val d = r * 0.64f
                canvas.drawLine(cx - d, cy - d, cx + d, cy + d, iconStrokePaint)
                canvas.drawLine(cx + d, cy - d, cx - d, cy + d, iconStrokePaint)
            }
        }
    }

    private fun resolvePrimaryActiveColor(isFallback: Boolean, onLightSurface: Boolean): Int {
        if (isFallback) return if (onLightSurface) 0xFF141820.toInt() else Color.WHITE
        return when (config.colorMode) {
            FloatingLyricsColorMode.CLASSIC_WHITE -> if (onLightSurface) 0xFF141820.toInt() else Color.WHITE
            FloatingLyricsColorMode.FOLLOW_COVER,
            FloatingLyricsColorMode.FOLLOW_THEME,
            FloatingLyricsColorMode.CUSTOM,
            -> if (onLightSurface) {
                blendArgb(currentAccentArgb, 0xFF101420.toInt(), 0.25f)
            } else {
                blendArgb(currentAccentArgb, Color.WHITE, 0.24f)
            }
        }
    }

    private fun isSystemDarkMode(): Boolean =
        (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun resolveSurfaceRgb(
        tone: FloatingLyricsSurfaceTone,
        customColor: Int,
        darkSystem: Boolean,
    ): Int {
        target.previewSurfaceArgb?.let { return it }
        return when (tone) {
            FloatingLyricsSurfaceTone.FOLLOW_SYSTEM -> if (darkSystem) 0xFF141720.toInt() else 0xFFF5F7FB.toInt()
            FloatingLyricsSurfaceTone.DARK -> 0xFF141720.toInt()
            FloatingLyricsSurfaceTone.LIGHT -> 0xFFF5F7FB.toInt()
            FloatingLyricsSurfaceTone.CUSTOM -> customColor
        }
    }

    private fun isActiveSurfaceLight(darkSystem: Boolean): Boolean = when (config.backgroundMaterial) {
        FloatingLyricsBackgroundMaterial.SOLID -> {
            val rgb = resolveSurfaceRgb(config.solidParams.tone, config.solidParams.customColor, darkSystem)
            config.solidParams.opacityPercent >= 45 && isColorLight(rgb)
        }
        FloatingLyricsBackgroundMaterial.BLUR -> {
            val rgb = resolveSurfaceRgb(config.blurParams.tone, config.blurParams.customColor, darkSystem)
            config.blurParams.tintOpacityPercent >= 40 && isColorLight(rgb)
        }
    }

    private fun isColorLight(argb: Int): Boolean {
        val r = Color.red(argb) / 255f
        val g = Color.green(argb) / 255f
        val b = Color.blue(argb) / 255f
        return (0.2126f * r + 0.7152f * g + 0.0722f * b) > 0.62f
    }

    private fun dp(value: Float): Float = value * density

    private fun sp(value: Float): Float = value * density * fontScale

    companion object {
        private const val TOOLBAR_HEIGHT_DP = 40f
        private const val CONTROLS_AUTO_HIDE_MS = 4_500L
        private const val LINE_TRANSITION_MS = 300f

        private val CONTROL_ACTIONS = arrayOf(
            FloatingLyricsControlAction.LOCK,
            FloatingLyricsControlAction.PREV,
            FloatingLyricsControlAction.PLAY_PAUSE,
            FloatingLyricsControlAction.NEXT,
            FloatingLyricsControlAction.FONT_DEC,
            FloatingLyricsControlAction.FONT_INC,
            FloatingLyricsControlAction.SETTINGS,
            FloatingLyricsControlAction.CLOSE,
        )
    }
}

private fun expLerp(current: Float, target: Float, rate: Float, dt: Float): Float {
    val factor = 1f - exp(-rate * dt)
    return current + (target - current) * factor
}

private fun easeOutCubic(t: Float): Float {
    val clamped = t.coerceIn(0f, 1f)
    return 1f - (1f - clamped).pow(3)
}

private fun smoothStep(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private fun withAlpha(argb: Int, alpha: Float): Int {
    val a = (alpha.coerceIn(0f, 1f) * 255f).roundToInt().coerceIn(0, 255)
    return (a shl 24) or (argb and 0x00FFFFFF)
}

private fun blendArgb(from: Int, to: Int, fraction: Float): Int {
    val t = fraction.coerceIn(0f, 1f)
    val sr = (from ushr 16) and 0xFF
    val sg = (from ushr 8) and 0xFF
    val sb = from and 0xFF
    val er = (to ushr 16) and 0xFF
    val eg = (to ushr 8) and 0xFF
    val eb = to and 0xFF
    val r = (sr + (er - sr) * t).roundToInt().coerceIn(0, 255)
    val g = (sg + (eg - sg) * t).roundToInt().coerceIn(0, 255)
    val b = (sb + (eb - sb) * t).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

private fun lerpArgb(start: Int, end: Int, fraction: Float): Int = blendArgb(start, end, fraction)
