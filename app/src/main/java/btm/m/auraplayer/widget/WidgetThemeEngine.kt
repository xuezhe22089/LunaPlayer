// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.widget

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Drawable
import androidx.compose.ui.graphics.toArgb
import btm.m.auraplayer.data.DesktopWidgetConfig
import btm.m.auraplayer.data.WidgetBackgroundMode
import btm.m.auraplayer.data.WidgetProgressStyle
import btm.m.auraplayer.data.WidgetStyle
import btm.m.auraplayer.playback.GlowProgressStyle
import btm.m.auraplayer.playback.MaterialPlayerBackground
import btm.m.auraplayer.playback.NowPlayingConfig
import btm.m.auraplayer.playback.PlayerTheme
import btm.m.auraplayer.ui.monetCorePalettes
import btm.m.auraplayer.ui.OklabThemeEngine
import btm.m.auraplayer.ui.toOneUiMonetTones
import com.materialkolor.dynamiccolor.ColorSpec
import com.materialkolor.hct.Hct
import com.materialkolor.palettes.CorePalettes
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.scheme.SchemeExpressive
import com.materialkolor.score.Score
import dev.pascal.oneuikit.MonetTones
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val DEFAULT_WIDGET_SEED = 0xFF6750A4.toInt()

internal data class WidgetThemeColors(
    val titleColor: Int,
    val artistColor: Int,
    val mutedColor: Int,
    val usesButtonContainers: Boolean,
    val playBgColor: Int,
    val playIconColor: Int,
    val playUsesSquircleWhenPaused: Boolean,
    val secondaryBgColor: Int,
    val secondaryIconColor: Int,
    val queueCardBgColor: Int,
    val placeholderBgColor: Int,
    val placeholderIconColor: Int,
    val coverCornerDp: Float,
    val isDarkSurface: Boolean,
)

internal data class WidgetStylePalette(
    val effectiveStyle: WidgetStyle,
    val effectiveBackground: WidgetBackgroundMode,
    val effectiveProgressStyle: WidgetProgressStyle,
    val effectiveGlowProgress: GlowProgressStyle,
    val isDarkSurface: Boolean,
    val titleColor: Int,
    val artistColor: Int,
    val mutedColor: Int,
    val accentColor: Int,
    val trackBgColor: Int,
    val waveFillColor: Int,
    val thumbFillColor: Int,
    val thumbStrokeColor: Int,
    val usesButtonContainers: Boolean,
    val secondaryIsCircle: Boolean,
    val playUsesSquircle: Boolean,
    val playBgColor: Int,
    val playIconColor: Int,
    val secondaryBgColor: Int,
    val secondaryIconColor: Int,
    val auxBgColor: Int,
    val auxIconColor: Int,
    val auxActiveIconColor: Int,
    val favBgColor: Int,
    val favIconColor: Int,
    val favActiveBgColor: Int,
    val favActiveIconColor: Int,
    val badgeBgColor: Int,
    val badgeTextColor: Int,
    val queueCardBgColor: Int,
    val queueCardBorderColor: Int,
    val queueLabelColor: Int,
    val queueSkipBgColor: Int,
    val queueSkipIconColor: Int,
    val borderColor: Int,
    val topSheenColor: Int,
    val surfaceGradStart: Int,
    val surfaceGradMid: Int,
    val surfaceGradEnd: Int,
    val glowOrbColor: Int,
    val placeholderBgColor: Int,
    val placeholderIconColor: Int,
    val cornerRadiusDp: Float,
    val coverCornerDp: Float,
)

internal object WidgetThemeEngine {
    private const val COLOR_WHITE = 0xFFFFFFFF.toInt()
    private const val COLOR_BLACK = 0xFF000000.toInt()

    fun extractMonetSeed(bitmap: Bitmap?): Int {
        if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0) return DEFAULT_WIDGET_SEED
        val pixels = ArrayList<Int>(4096)
        val w = bitmap.width
        val h = bitmap.height
        for (y in 0 until 64) {
            val py = (y * h / 64).coerceIn(0, h - 1)
            for (x in 0 until 64) {
                val px = (x * w / 64).coerceIn(0, w - 1)
                val pixel = bitmap.getPixel(px, py)
                if (((pixel ushr 24) and 0xFF) >= 128) {
                    pixels.add(pixel or 0xFF000000.toInt())
                }
            }
        }
        if (pixels.isEmpty()) return DEFAULT_WIDGET_SEED
        return Score.score(QuantizerCelebi.quantize(pixels.toIntArray(), 128), 1, DEFAULT_WIDGET_SEED, true)
            .firstOrNull() ?: DEFAULT_WIDGET_SEED
    }

    fun extractOklabSeed(bitmap: Bitmap?): Int =
        OklabThemeEngine.extractOklabSeed(bitmap, DEFAULT_WIDGET_SEED)

    fun resolveThemeColors(
        config: NowPlayingConfig,
        appDark: Boolean,
        seedArgb: Int,
        isPlaying: Boolean,
        useOklab: Boolean = false,
        paletteIndex: Int = 0,
    ): WidgetThemeColors {
        val palette = monetCorePalettes(seedArgb)
        val effectiveDark = config.resolveDarkTheme(appDark)
        val oklabScheme = if (useOklab) OklabThemeEngine.generateScheme(seedArgb, effectiveDark, paletteIndex) else null
        val oklabAmbient = if (useOklab) OklabThemeEngine.generatePlayerAmbient(seedArgb, effectiveDark, paletteIndex) else null
        return when (config.theme) {
            PlayerTheme.MATERIAL -> {
                if (oklabScheme != null) {
                    val title = oklabScheme.onSurface.toArgb()
                    val artist = lerpColor(oklabScheme.onSurfaceVariant.toArgb(), oklabScheme.primary.toArgb(), if (effectiveDark) 0.40f else 0.32f)
                    val muted = lerpColor(oklabScheme.onSurfaceVariant.toArgb(), oklabScheme.primary.toArgb(), 0.24f)
                    val playBg = if (isPlaying) oklabScheme.primary.toArgb() else oklabScheme.primaryContainer.toArgb()
                    val playIcon = if (isPlaying) oklabScheme.onPrimary.toArgb() else oklabScheme.onPrimaryContainer.toArgb()
                    val queueBg = if (config.materialBackground == MaterialPlayerBackground.MATERIAL) {
                        oklabScheme.surfaceContainerHigh.toArgb()
                    } else {
                        withAlpha(oklabScheme.surfaceContainerHigh.toArgb(), 0.84f)
                    }
                    WidgetThemeColors(
                        titleColor = title,
                        artistColor = artist,
                        mutedColor = muted,
                        usesButtonContainers = true,
                        playBgColor = playBg,
                        playIconColor = playIcon,
                        playUsesSquircleWhenPaused = !isPlaying,
                        secondaryBgColor = oklabScheme.secondaryContainer.toArgb(),
                        secondaryIconColor = oklabScheme.onSecondaryContainer.toArgb(),
                        queueCardBgColor = queueBg,
                        placeholderBgColor = oklabScheme.surfaceContainerHighest.toArgb(),
                        placeholderIconColor = oklabScheme.onSurfaceVariant.toArgb(),
                        coverCornerDp = 12f,
                        isDarkSurface = effectiveDark,
                    )
                } else {
                    val scheme = SchemeExpressive(Hct.fromInt(seedArgb), effectiveDark, 0.0, ColorSpec.SpecVersion.SPEC_2025)
                    val title = scheme.onSurface
                    val artist = lerpColor(scheme.onSurfaceVariant, scheme.primary, if (effectiveDark) 0.40f else 0.32f)
                    val muted = lerpColor(scheme.onSurfaceVariant, scheme.primary, 0.24f)
                    val playBg = if (isPlaying) scheme.primary else scheme.primaryContainer
                    val playIcon = if (isPlaying) scheme.onPrimary else scheme.onPrimaryContainer
                    val queueBg = if (config.materialBackground == MaterialPlayerBackground.MATERIAL) {
                        scheme.surfaceContainerHigh
                    } else {
                        withAlpha(scheme.surfaceContainerHigh, 0.84f)
                    }
                    WidgetThemeColors(
                        titleColor = title,
                        artistColor = artist,
                        mutedColor = muted,
                        usesButtonContainers = true,
                        playBgColor = playBg,
                        playIconColor = playIcon,
                        playUsesSquircleWhenPaused = !isPlaying,
                        secondaryBgColor = scheme.secondaryContainer,
                        secondaryIconColor = scheme.onSecondaryContainer,
                        queueCardBgColor = queueBg,
                        placeholderBgColor = scheme.surfaceContainerHighest,
                        placeholderIconColor = scheme.onSurfaceVariant,
                        coverCornerDp = 12f,
                        isDarkSurface = effectiveDark,
                    )
                }
            }

            PlayerTheme.ONE -> {
                val monet = oklabScheme?.toOneUiMonetTones() ?: MonetTones.fromSeed(seedArgb, effectiveDark)
                WidgetThemeColors(
                    titleColor = monet.text,
                    artistColor = monet.subText,
                    mutedColor = monet.subText,
                    usesButtonContainers = true,
                    playBgColor = monet.accentDeep,
                    playIconColor = monet.onAccent,
                    playUsesSquircleWhenPaused = !isPlaying,
                    secondaryBgColor = monet.cardAlt,
                    secondaryIconColor = monet.text,
                    queueCardBgColor = monet.card,
                    placeholderBgColor = monet.cardAlt,
                    placeholderIconColor = monet.subText,
                    coverCornerDp = 12f,
                    isDarkSurface = effectiveDark,
                )
            }

            PlayerTheme.FULLSCREEN -> {
                val fg = oklabAmbient?.activeInk?.toArgb()
                    ?: if (effectiveDark) COLOR_WHITE else palette.neutral.tone(10)
                val sub = oklabAmbient?.secondaryInk?.toArgb()
                    ?: if (effectiveDark) withAlpha(COLOR_WHITE, 0.82f) else withAlpha(fg, 0.78f)
                val muted = if (effectiveDark) withAlpha(fg, 0.68f) else withAlpha(fg, 0.64f)
                val cardAlpha = if (config.fullscreenGlass) 0.24f else 0.16f
                val cardBase = if (effectiveDark) COLOR_BLACK else COLOR_WHITE
                WidgetThemeColors(
                    titleColor = fg,
                    artistColor = sub,
                    mutedColor = muted,
                    usesButtonContainers = false,
                    playBgColor = 0,
                    playIconColor = fg,
                    playUsesSquircleWhenPaused = false,
                    secondaryBgColor = 0,
                    secondaryIconColor = fg,
                    queueCardBgColor = withAlpha(cardBase, cardAlpha + 0.14f),
                    placeholderBgColor = oklabAmbient?.surface?.toArgb() ?: palette.secondary.tone(if (effectiveDark) 24 else 88),
                    placeholderIconColor = withAlpha(fg, 0.72f),
                    coverCornerDp = 12f,
                    isDarkSurface = effectiveDark,
                )
            }

            PlayerTheme.AURORA,
            PlayerTheme.AURORA_BLUR,
            PlayerTheme.BLUR,
            PlayerTheme.COLOR,
            -> {
                val fg = oklabAmbient?.activeInk?.toArgb()
                    ?: if (effectiveDark) COLOR_WHITE else palette.neutral.tone(10)
                val sub = oklabAmbient?.secondaryInk?.toArgb()
                    ?: if (effectiveDark) withAlpha(COLOR_WHITE, 0.78f) else withAlpha(fg, 0.76f)
                val muted = if (effectiveDark) withAlpha(fg, 0.64f) else withAlpha(fg, 0.62f)
                WidgetThemeColors(
                    titleColor = fg,
                    artistColor = sub,
                    mutedColor = muted,
                    usesButtonContainers = false,
                    playBgColor = 0,
                    playIconColor = fg,
                    playUsesSquircleWhenPaused = false,
                    secondaryBgColor = 0,
                    secondaryIconColor = fg,
                    queueCardBgColor = withAlpha(fg, if (effectiveDark) 0.13f else 0.08f),
                    placeholderBgColor = oklabAmbient?.surface?.toArgb() ?: palette.secondary.tone(if (effectiveDark) 24 else 88),
                    placeholderIconColor = withAlpha(fg, 0.72f),
                    coverCornerDp = 12f,
                    isDarkSurface = effectiveDark,
                )
            }
        }
    }

    fun renderThemeBackgroundBitmap(
        widthPx: Int,
        heightPx: Int,
        artwork: Bitmap?,
        config: NowPlayingConfig,
        advancedMaterial: Boolean,
        appDark: Boolean,
        seedArgb: Int,
        useOklab: Boolean = false,
        paletteIndex: Int = 0,
    ): Bitmap {
        val w = widthPx.coerceAtLeast(32)
        val h = heightPx.coerceAtLeast(32)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val palette = monetCorePalettes(seedArgb)

        val isMaterial = config.theme == PlayerTheme.MATERIAL
        val isOne = config.theme == PlayerTheme.ONE
        val effectiveDark = config.resolveDarkTheme(appDark)
        val oklabScheme = if (useOklab) OklabThemeEngine.generateScheme(seedArgb, effectiveDark, paletteIndex) else null
        val oklabAmbient = if (useOklab) OklabThemeEngine.generatePlayerAmbient(seedArgb, effectiveDark, paletteIndex) else null
        val expressive = if (isMaterial && oklabScheme == null) {
            SchemeExpressive(Hct.fromInt(seedArgb), effectiveDark, 0.0, ColorSpec.SpecVersion.SPEC_2025)
        } else {
            null
        }
        val expressiveSurface = oklabScheme?.surface?.toArgb() ?: expressive?.surface
        val expressivePrimaryCont = oklabScheme?.primaryContainer?.toArgb() ?: expressive?.primaryContainer
        val expressiveSecondaryCont = oklabScheme?.secondaryContainer?.toArgb() ?: expressive?.secondaryContainer
        val expressiveTertiaryCont = oklabScheme?.tertiaryContainer?.toArgb() ?: expressive?.tertiaryContainer
        val oneUi = if (isOne) (oklabScheme?.toOneUiMonetTones() ?: MonetTones.fromSeed(seedArgb, effectiveDark)) else null

        val baseColor = when {
            isMaterial && config.materialBackground == MaterialPlayerBackground.MATERIAL && expressiveSurface != null -> expressiveSurface
            isOne && oneUi != null -> oneUi.background
            oklabAmbient != null -> oklabAmbient.surface.toArgb()
            else -> palette.secondary.tone(if (effectiveDark) 14 else 93)
        }
        canvas.drawColor(baseColor)

        if (!advancedMaterial) {
            if (isMaterial && config.materialBackground != MaterialPlayerBackground.MATERIAL && expressiveSurface != null) {
                val mix = (config.materialColorMix / 100f).coerceIn(0f, 1f)
                if (mix > 0.001f) {
                    canvas.drawColor(withAlpha(expressiveSurface, mix * 0.94f))
                }
            }
            return out
        }

        if (isMaterial && config.materialBackground == MaterialPlayerBackground.MATERIAL && expressiveSurface != null) {
            val mix = (config.materialColorMix / 100f).coerceIn(0f, 1f)
            val washStrength = 1f - mix * 0.92f
            if (washStrength > 0.005f) {
                val primaryAlpha = (if (effectiveDark) 0.36f else 0.48f) * washStrength
                val tertiaryAlpha = (if (effectiveDark) 0.30f else 0.42f) * washStrength
                val secondaryAlpha = (if (effectiveDark) 0.25f else 0.34f) * washStrength
                expressivePrimaryCont?.let { drawRadialOrb(canvas, w * 0.22f, h * 0.18f, max(w, h) * 0.90f, withAlpha(it, primaryAlpha)) }
                expressiveTertiaryCont?.let { drawRadialOrb(canvas, w * 0.78f, h * 0.78f, max(w, h) * 0.88f, withAlpha(it, tertiaryAlpha)) }
                expressiveSecondaryCont?.let { drawRadialOrb(canvas, w * 0.72f, h * 0.36f, max(w, h) * 0.68f, withAlpha(it, secondaryAlpha)) }
            }
        }

        if (isOne && oneUi != null) {
            drawRadialOrb(canvas, w * 0.50f, h * 0.22f, max(w, h) * 0.90f, withAlpha(oneUi.accent, if (effectiveDark) 0.18f else 0.12f))
            drawRadialOrb(canvas, w * 0.52f, h * 0.84f, max(w, h) * 0.85f, withAlpha(oneUi.chip, if (effectiveDark) 0.22f else 0.16f))
        }

        val showAurora = config.theme == PlayerTheme.AURORA ||
            config.theme == PlayerTheme.AURORA_BLUR ||
            (isMaterial && (config.materialBackground == MaterialPlayerBackground.AURORA || config.materialBackground == MaterialPlayerBackground.AURORA_BLUR))
        if (showAurora) {
            if (oklabAmbient != null) {
                canvas.drawColor(oklabAmbient.base.toArgb())
                drawRadialOrb(canvas, w * 0.24f, h * 0.24f, w * 0.85f, withAlpha(oklabAmbient.orbPrimary.toArgb(), 0.72f))
                drawRadialOrb(canvas, w * 0.78f, h * 0.50f, w * 0.85f, withAlpha(oklabAmbient.orbSecondary.toArgb(), 0.72f))
                drawRadialOrb(canvas, w * 0.38f, h * 0.84f, w * 0.85f, withAlpha(oklabAmbient.orbTertiary.toArgb(), 0.72f))
            } else if (!effectiveDark) {
                canvas.drawColor(palette.neutral.tone(96))
                drawRadialOrb(canvas, w * 0.24f, h * 0.24f, w * 0.85f, withAlpha(palette.primary.tone(84), 0.76f))
                drawRadialOrb(canvas, w * 0.78f, h * 0.50f, w * 0.85f, withAlpha(palette.secondary.tone(86), 0.76f))
                drawRadialOrb(canvas, w * 0.38f, h * 0.84f, w * 0.85f, withAlpha(palette.tertiary.tone(84), 0.76f))
            } else {
                drawAuroraBackground(canvas, w, h, palette)
            }
        }

        val showArtwork = config.theme == PlayerTheme.AURORA_BLUR ||
            config.theme == PlayerTheme.BLUR ||
            config.theme == PlayerTheme.FULLSCREEN ||
            (isMaterial && (config.materialBackground == MaterialPlayerBackground.BLUR || config.materialBackground == MaterialPlayerBackground.AURORA_BLUR))

        if (showArtwork && artwork != null && artwork.width > 0 && artwork.height > 0) {
            val flowing = config.theme == PlayerTheme.AURORA_BLUR ||
                (isMaterial && config.materialBackground == MaterialPlayerBackground.AURORA_BLUR)
            val fullscreen = config.theme == PlayerTheme.FULLSCREEN
            val scaledArt = cropCenterBitmap(artwork, w, h, overscan = if (fullscreen) 1.04f else 1.16f)
            val blurPx = if (fullscreen) {
                0
            } else {
                ((config.blurRadius / 48f) * (min(w, h) * 0.06f)).roundToInt().coerceIn(0, 28)
            }
            if (blurPx > 0) {
                stackBlurInPlace(scaledArt, blurPx)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            if (flowing) {
                paint.alpha = ((if (effectiveDark) 0.40f else 0.30f) * 255f).roundToInt()
            }
            canvas.drawBitmap(scaledArt, 0f, 0f, paint)
            scaledArt.recycle()

            val mix = (config.materialColorMix / 100f).coerceIn(0f, 1f)
            val scrimScale = if (isMaterial) 1f - mix * 0.6f else 1f
            val veilBase = if (effectiveDark) COLOR_BLACK else (expressiveSurface ?: oklabAmbient?.base?.toArgb() ?: palette.neutral.tone(96))
            if (fullscreen) {
                val gradientPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f,
                        0f,
                        0f,
                        h.toFloat(),
                        if (effectiveDark) {
                            intArrayOf(
                                withAlpha(COLOR_BLACK, 0.22f),
                                withAlpha(COLOR_BLACK, 0.34f),
                                withAlpha(COLOR_BLACK, 0.56f),
                            )
                        } else {
                            intArrayOf(
                                withAlpha(veilBase, 0.24f),
                                withAlpha(veilBase, 0.42f),
                                withAlpha(veilBase, 0.62f),
                            )
                        },
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), gradientPaint)
            } else {
                val scrimAlpha = scrimScale * if (effectiveDark) {
                    if (flowing) 0.14f else 0.18f
                } else {
                    if (flowing) 0.52f else 0.62f
                }
                canvas.drawColor(withAlpha(veilBase, scrimAlpha))
                val depthGradient = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f,
                        0f,
                        0f,
                        h.toFloat(),
                        intArrayOf(
                            0,
                            withAlpha(veilBase, scrimScale * if (effectiveDark) 0.16f else 0.14f),
                        ),
                        floatArrayOf(0.25f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), depthGradient)
            }
        } else if (config.theme == PlayerTheme.COLOR) {
            val orbTint = oklabAmbient?.orbPrimary?.toArgb()
                ?: palette.primary.tone(if (effectiveDark) 24 else 86)
            drawRadialOrb(canvas, w * 0.28f, h * 0.24f, max(w, h) * 0.78f, withAlpha(orbTint, 0.32f))
        }

        if (isMaterial && config.materialBackground != MaterialPlayerBackground.MATERIAL && expressiveSurface != null) {
            val mix = (config.materialColorMix / 100f).coerceIn(0f, 1f)
            if (mix > 0.001f) {
                canvas.drawColor(withAlpha(expressiveSurface, mix * 0.94f))
            }
        }

        return out
    }

    fun resolveStylePalette(
        widgetConfig: DesktopWidgetConfig,
        nowPlaying: NowPlayingConfig,
        appDark: Boolean,
        seedArgb: Int,
        isPlaying: Boolean,
        useOklab: Boolean = false,
        paletteIndex: Int = 0,
    ): WidgetStylePalette {
        val safe = widgetConfig.normalized()
        val effectiveStyle = safe.resolveEffectiveStyle(nowPlaying)
        val effectiveBg = safe.resolveEffectiveBackgroundMode(effectiveStyle)
        val effectiveProgress = safe.resolveEffectiveProgressStyle(effectiveStyle)
        val effectiveGlow = safe.resolveEffectiveGlowProgress(nowPlaying)
        val effectiveDark = safe.resolveDarkMode(nowPlaying, appDark)
        val palette = monetCorePalettes(seedArgb)
        val oklabScheme = if (useOklab) OklabThemeEngine.generateScheme(seedArgb, effectiveDark, paletteIndex) else null
        val oklabAmbient = if (useOklab) OklabThemeEngine.generatePlayerAmbient(seedArgb, effectiveDark, paletteIndex) else null
        val cornerDp = safe.cornerRadiusDp.toFloat()
        val coverCornerDp = safe.coverCornerRadiusDp.toFloat()

        return when (effectiveStyle) {
            WidgetStyle.MATERIAL -> {
                val scheme = if (oklabScheme == null) {
                    SchemeExpressive(Hct.fromInt(seedArgb), effectiveDark, 0.0, ColorSpec.SpecVersion.SPEC_2025)
                } else null
                val primary = oklabScheme?.primary?.toArgb() ?: scheme!!.primary
                val onPrimary = oklabScheme?.onPrimary?.toArgb() ?: scheme!!.onPrimary
                val primaryCont = oklabScheme?.primaryContainer?.toArgb() ?: scheme!!.primaryContainer
                val onPrimaryCont = oklabScheme?.onPrimaryContainer?.toArgb() ?: scheme!!.onPrimaryContainer
                val secondaryCont = oklabScheme?.secondaryContainer?.toArgb() ?: scheme!!.secondaryContainer
                val onSecondaryCont = oklabScheme?.onSecondaryContainer?.toArgb() ?: scheme!!.onSecondaryContainer
                val tertiary = oklabScheme?.tertiary?.toArgb() ?: scheme!!.tertiary
                val onTertiary = oklabScheme?.onTertiary?.toArgb() ?: scheme!!.onTertiary
                val surface = oklabScheme?.surface?.toArgb() ?: scheme!!.surface
                val surfaceHigh = oklabScheme?.surfaceContainerHigh?.toArgb() ?: scheme!!.surfaceContainerHigh
                val surfaceHighest = oklabScheme?.surfaceContainerHighest?.toArgb() ?: scheme!!.surfaceContainerHighest
                val onSurface = oklabScheme?.onSurface?.toArgb() ?: scheme!!.onSurface
                val onSurfaceVariant = oklabScheme?.onSurfaceVariant?.toArgb() ?: scheme!!.onSurfaceVariant

                val playBg = if (isPlaying) primary else primaryCont
                val playIcon = if (isPlaying) onPrimary else onPrimaryCont
                val gradStart = lerpColor(surfaceHigh, primaryCont, if (effectiveDark) 0.24f else 0.16f)
                val gradMid = surface
                val gradEnd = lerpColor(surface, if (effectiveDark) COLOR_BLACK else surfaceHighest, if (effectiveDark) 0.34f else 0.25f)

                WidgetStylePalette(
                    effectiveStyle = effectiveStyle,
                    effectiveBackground = effectiveBg,
                    effectiveProgressStyle = effectiveProgress,
                    effectiveGlowProgress = effectiveGlow,
                    isDarkSurface = effectiveDark,
                    titleColor = onSurface,
                    artistColor = lerpColor(onSurfaceVariant, primary, if (effectiveDark) 0.28f else 0.22f),
                    mutedColor = withAlpha(onSurfaceVariant, 0.80f),
                    accentColor = primary,
                    trackBgColor = withAlpha(if (effectiveDark) COLOR_BLACK else onSurface, if (effectiveDark) 0.32f else 0.16f),
                    waveFillColor = withAlpha(primary, 0.26f),
                    thumbFillColor = primary,
                    thumbStrokeColor = if (effectiveDark) COLOR_WHITE else surface,
                    usesButtonContainers = true,
                    secondaryIsCircle = false,
                    playUsesSquircle = true,
                    playBgColor = playBg,
                    playIconColor = playIcon,
                    secondaryBgColor = secondaryCont,
                    secondaryIconColor = onSecondaryCont,
                    auxBgColor = withAlpha(surfaceHighest, if (effectiveDark) 0.72f else 0.85f),
                    auxIconColor = onSurfaceVariant,
                    auxActiveIconColor = tertiary,
                    favBgColor = withAlpha(surfaceHighest, 0.78f),
                    favIconColor = onSurfaceVariant,
                    favActiveBgColor = tertiary,
                    favActiveIconColor = onTertiary,
                    badgeBgColor = tertiary,
                    badgeTextColor = onTertiary,
                    queueCardBgColor = withAlpha(secondaryCont, if (effectiveDark) 0.68f else 0.78f),
                    queueCardBorderColor = withAlpha(tertiary, 0.22f),
                    queueLabelColor = tertiary,
                    queueSkipBgColor = primaryCont,
                    queueSkipIconColor = onPrimaryCont,
                    borderColor = withAlpha(if (effectiveDark) onSurface else primary, if (effectiveDark) 0.14f else 0.16f),
                    topSheenColor = withAlpha(COLOR_WHITE, if (effectiveDark) 0.12f else 0.35f),
                    surfaceGradStart = gradStart,
                    surfaceGradMid = gradMid,
                    surfaceGradEnd = gradEnd,
                    glowOrbColor = withAlpha(primary, if (effectiveDark) 0.34f else 0.26f),
                    placeholderBgColor = surfaceHighest,
                    placeholderIconColor = onSurfaceVariant,
                    cornerRadiusDp = cornerDp,
                    coverCornerDp = coverCornerDp,
                )
            }

            WidgetStyle.ONE -> {
                val monet = oklabScheme?.toOneUiMonetTones() ?: MonetTones.fromSeed(seedArgb, effectiveDark)
                val gradStart = if (effectiveDark) lerpColor(monet.background, monet.card, 0.45f) else monet.card
                val gradMid = monet.background
                val gradEnd = if (effectiveDark) lerpColor(monet.background, COLOR_BLACK, 0.42f) else lerpColor(monet.background, monet.cardAlt, 0.35f)
                val favContainer = lerpColor(monet.cardAlt, monet.accentDeep, if (effectiveDark) 0.28f else 0.16f)

                WidgetStylePalette(
                    effectiveStyle = effectiveStyle,
                    effectiveBackground = effectiveBg,
                    effectiveProgressStyle = effectiveProgress,
                    effectiveGlowProgress = effectiveGlow,
                    isDarkSurface = effectiveDark,
                    titleColor = monet.text,
                    artistColor = monet.subText,
                    mutedColor = withAlpha(monet.subText, 0.82f),
                    accentColor = monet.accentDeep,
                    trackBgColor = withAlpha(if (effectiveDark) COLOR_WHITE else COLOR_BLACK, if (effectiveDark) 0.16f else 0.12f),
                    waveFillColor = withAlpha(monet.accentDeep, 0.24f),
                    thumbFillColor = monet.accentDeep,
                    thumbStrokeColor = if (effectiveDark) COLOR_WHITE else monet.card,
                    usesButtonContainers = true,
                    secondaryIsCircle = true,
                    playUsesSquircle = true,
                    playBgColor = monet.accentDeep,
                    playIconColor = monet.onAccent,
                    secondaryBgColor = monet.cardAlt,
                    secondaryIconColor = monet.text,
                    auxBgColor = monet.card,
                    auxIconColor = monet.subText,
                    auxActiveIconColor = monet.accentDeep,
                    favBgColor = monet.cardAlt,
                    favIconColor = monet.subText,
                    favActiveBgColor = favContainer,
                    favActiveIconColor = monet.accentDeep,
                    badgeBgColor = monet.cardAlt,
                    badgeTextColor = monet.accentDeep,
                    queueCardBgColor = monet.card,
                    queueCardBorderColor = withAlpha(monet.accentDeep, 0.16f),
                    queueLabelColor = monet.accentDeep,
                    queueSkipBgColor = monet.cardAlt,
                    queueSkipIconColor = monet.accentDeep,
                    borderColor = withAlpha(monet.accentDeep, if (effectiveDark) 0.16f else 0.14f),
                    topSheenColor = withAlpha(COLOR_WHITE, if (effectiveDark) 0.07f else 0.40f),
                    surfaceGradStart = gradStart,
                    surfaceGradMid = gradMid,
                    surfaceGradEnd = gradEnd,
                    glowOrbColor = withAlpha(monet.accent, if (effectiveDark) 0.22f else 0.16f),
                    placeholderBgColor = monet.cardAlt,
                    placeholderIconColor = monet.subText,
                    cornerRadiusDp = cornerDp,
                    coverCornerDp = coverCornerDp,
                )
            }

            WidgetStyle.BLUR, WidgetStyle.FOLLOW_PLAYER -> {
                val fg = oklabAmbient?.activeInk?.toArgb()
                    ?: if (effectiveDark) COLOR_WHITE else palette.neutral.tone(10)
                val sub = oklabAmbient?.secondaryInk?.toArgb()
                    ?: if (effectiveDark) withAlpha(COLOR_WHITE, 0.72f) else withAlpha(fg, 0.72f)
                val muted = withAlpha(fg, 0.56f)
                val accent = if (effectiveDark) {
                    oklabAmbient?.orbPrimary?.toArgb() ?: palette.primary.tone(80)
                } else {
                    palette.primary.tone(42)
                }
                val gradStart = if (effectiveDark) {
                    oklabAmbient?.orbPrimary?.toArgb()?.let { lerpColor(palette.neutral.tone(12), it, 0.42f) }
                        ?: palette.primary.tone(24)
                } else {
                    palette.primary.tone(88)
                }
                val gradMid = if (effectiveDark) {
                    palette.primary.tone(15)
                } else {
                    palette.neutral.tone(94)
                }
                val gradEnd = if (effectiveDark) {
                    palette.neutral.tone(9)
                } else {
                    palette.secondary.tone(88)
                }

                WidgetStylePalette(
                    effectiveStyle = WidgetStyle.BLUR,
                    effectiveBackground = effectiveBg,
                    effectiveProgressStyle = effectiveProgress,
                    effectiveGlowProgress = effectiveGlow,
                    isDarkSurface = effectiveDark,
                    titleColor = fg,
                    artistColor = sub,
                    mutedColor = muted,
                    accentColor = accent,
                    trackBgColor = withAlpha(fg, 0.22f),
                    waveFillColor = withAlpha(accent, 0.30f),
                    thumbFillColor = if (effectiveDark) COLOR_WHITE else accent,
                    thumbStrokeColor = if (effectiveDark) accent else COLOR_WHITE,
                    usesButtonContainers = false,
                    secondaryIsCircle = false,
                    playUsesSquircle = false,
                    playBgColor = 0,
                    playIconColor = fg,
                    secondaryBgColor = 0,
                    secondaryIconColor = withAlpha(fg, 0.90f),
                    auxBgColor = 0,
                    auxIconColor = withAlpha(fg, 0.62f),
                    auxActiveIconColor = accent,
                    favBgColor = 0,
                    favIconColor = withAlpha(fg, 0.74f),
                    favActiveBgColor = 0,
                    favActiveIconColor = accent,
                    badgeBgColor = withAlpha(fg, if (effectiveDark) 0.14f else 0.10f),
                    badgeTextColor = accent,
                    queueCardBgColor = withAlpha(fg, if (effectiveDark) 0.09f else 0.08f),
                    queueCardBorderColor = withAlpha(fg, if (effectiveDark) 0.11f else 0.10f),
                    queueLabelColor = withAlpha(fg, 0.60f),
                    queueSkipBgColor = 0,
                    queueSkipIconColor = withAlpha(fg, 0.80f),
                    borderColor = withAlpha(accent, if (effectiveDark) 0.20f else 0.18f),
                    topSheenColor = withAlpha(COLOR_WHITE, if (effectiveDark) 0.14f else 0.42f),
                    surfaceGradStart = gradStart,
                    surfaceGradMid = gradMid,
                    surfaceGradEnd = gradEnd,
                    glowOrbColor = withAlpha(accent, if (effectiveDark) 0.38f else 0.28f),
                    placeholderBgColor = oklabAmbient?.surface?.toArgb() ?: palette.secondary.tone(if (effectiveDark) 24 else 88),
                    placeholderIconColor = withAlpha(fg, 0.72f),
                    cornerRadiusDp = cornerDp,
                    coverCornerDp = coverCornerDp,
                )
            }
        }
    }

    fun renderStyledBackgroundBitmap(
        widthPx: Int,
        heightPx: Int,
        artwork: Bitmap?,
        widgetConfig: DesktopWidgetConfig,
        palette: WidgetStylePalette,
        advancedMaterial: Boolean,
        density: Float = 2f,
    ): Bitmap {
        val w = widthPx.coerceAtLeast(32)
        val h = heightPx.coerceAtLeast(32)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val safe = widgetConfig.normalized()
        val opacity = (safe.backgroundOpacityPercent / 100f).coerceIn(0.25f, 1f)
        val radiusPx = (safe.cornerRadiusDp * density).coerceIn(0f, min(w, h) / 2f)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val clipPath = Path().apply { addRoundRect(rect, radiusPx, radiusPx, Path.Direction.CW) }

        val saveCount = canvas.saveLayerAlpha(rect, (opacity * 255f).roundToInt().coerceIn(0, 255))
        canvas.clipPath(clipPath)

        // Base directional gradient (matches Stitch widget-s1 / s2 / s3).
        val gradPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                w * 0.85f,
                h.toFloat(),
                intArrayOf(palette.surfaceGradStart, palette.surfaceGradMid, palette.surfaceGradEnd),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(rect, gradPaint)

        if (advancedMaterial) {
            when (palette.effectiveBackground) {
                WidgetBackgroundMode.BLUR_COVER -> {
                    if (artwork != null && artwork.width > 0 && artwork.height > 0) {
                        val scaledArt = cropCenterBitmap(artwork, w, h, overscan = 1.18f)
                        val blurPx = ((safe.blurStrength / 100f) * (min(w, h) * 0.12f)).roundToInt().coerceIn(0, 30)
                        if (blurPx > 0) {
                            stackBlurInPlace(scaledArt, blurPx)
                        }
                        val artPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
                            alpha = ((if (palette.isDarkSurface) 0.56f else 0.42f) * 255f).roundToInt()
                        }
                        canvas.drawBitmap(scaledArt, 0f, 0f, artPaint)
                        scaledArt.recycle()

                        // Scrim for crisp text legibility.
                        val veil = if (palette.isDarkSurface) palette.surfaceGradEnd else palette.surfaceGradMid
                        val scrimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            shader = LinearGradient(
                                0f,
                                0f,
                                0f,
                                h.toFloat(),
                                intArrayOf(
                                    withAlpha(veil, if (palette.isDarkSurface) 0.28f else 0.48f),
                                    withAlpha(veil, if (palette.isDarkSurface) 0.54f else 0.68f),
                                ),
                                floatArrayOf(0f, 1f),
                                Shader.TileMode.CLAMP,
                            )
                        }
                        canvas.drawRect(rect, scrimPaint)
                    }
                    drawRadialOrb(canvas, w * 0.18f, h * 0.20f, max(w, h) * 0.68f, palette.glowOrbColor)
                }

                WidgetBackgroundMode.AURORA_GLOW -> {
                    drawRadialOrb(canvas, w * 0.20f, h * 0.18f, max(w, h) * 0.72f, palette.glowOrbColor)
                    drawRadialOrb(
                        canvas,
                        w * 0.82f,
                        h * 0.80f,
                        max(w, h) * 0.65f,
                        withAlpha(palette.accentColor, if (palette.isDarkSurface) 0.22f else 0.18f),
                    )
                }

                WidgetBackgroundMode.SOLID_TONAL, WidgetBackgroundMode.AUTO -> {
                    drawRadialOrb(
                        canvas,
                        w * 0.22f,
                        h * 0.16f,
                        max(w, h) * 0.60f,
                        withAlpha(palette.glowOrbColor, 0.45f),
                    )
                }
            }
        }

        // Subtle Stitch inner border highlight & top sheen.
        if (safe.borderHighlight) {
            val strokePx = max(1f, density * 0.9f)
            val borderRect = RectF(
                strokePx / 2f,
                strokePx / 2f,
                w - strokePx / 2f,
                h - strokePx / 2f,
            )
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = strokePx
                color = palette.borderColor
            }
            canvas.drawRoundRect(borderRect, (radiusPx - strokePx / 2f).coerceAtLeast(0f), (radiusPx - strokePx / 2f).coerceAtLeast(0f), borderPaint)

            val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f,
                    0f,
                    0f,
                    h * 0.28f,
                    intArrayOf(palette.topSheenColor, 0),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h * 0.28f, sheenPaint)
        }

        canvas.restoreToCount(saveCount)
        return out
    }

    fun renderProgressBarBitmap(
        widthPx: Int,
        heightPx: Int,
        progressFraction: Float,
        progressStyle: WidgetProgressStyle,
        palette: WidgetStylePalette,
        glowStyle: GlowProgressStyle = palette.effectiveGlowProgress,
    ): Bitmap {
        val w = widthPx.coerceAtLeast(48)
        val h = heightPx.coerceAtLeast(16)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val progress = progressFraction.coerceIn(0f, 1f)
        val thumbRadius = (h * 0.25f).coerceIn(4f, 10.5f)
        val padX = thumbRadius + 4f
        val trackStart = padX
        val trackEnd = (w - padX).coerceAtLeast(trackStart + 1f)
        val trackLen = trackEnd - trackStart
        val playX = trackStart + trackLen * progress
        val isLight = !palette.isDarkSurface

        if (glowStyle == GlowProgressStyle.HYPER) {
            val cy = h / 2f
            val thickness = (h * 0.22f).coerceIn(4f, 9f)
            val top = cy - thickness / 2f
            val r = thickness / 2f

            // Background track
            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.trackBgColor }
            canvas.drawRoundRect(RectF(trackStart, top, trackEnd, top + thickness), r, r, trackPaint)

            val rawFill = (playX - trackStart).coerceAtLeast(0f)
            if (rawFill > 1f) {
                val fillEnd = max(trackStart + rawFill, trackStart + thickness).coerceAtMost(trackEnd)
                val headX = (fillEnd - thickness * 0.2f).coerceIn(trackStart + r, trackEnd)
                val expandY = (h * 0.06f).coerceIn(1.5f, 3.5f)
                val blurPx = (h * 0.22f).coerceIn(4f, 10f)
                val auraStart = if (isLight) {
                    withAlpha(palette.accentColor, 0.30f)
                } else {
                    withAlpha(lerpColor(COLOR_WHITE, palette.accentColor, 0.35f), 0.24f)
                }
                val auraEnd = if (isLight) {
                    withAlpha(palette.accentColor, 0.76f)
                } else {
                    withAlpha(COLOR_WHITE, 0.76f)
                }

                // Soft luminous outer glow
                val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    maskFilter = BlurMaskFilter(blurPx, BlurMaskFilter.Blur.NORMAL)
                    shader = LinearGradient(
                        trackStart, cy, fillEnd, cy,
                        intArrayOf(auraStart, auraEnd),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRoundRect(
                    RectF(trackStart, top - expandY, fillEnd, top + thickness + expandY),
                    r + expandY,
                    r + expandY,
                    glowPaint,
                )

                // Bright elliptical head halo
                val haloColor = if (isLight) palette.accentColor else COLOR_WHITE
                val haloRadius = (h * 0.48f).coerceAtLeast(10f)
                canvas.save()
                canvas.translate(headX, cy)
                canvas.scale(1.45f, 0.72f)
                val haloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        0f, 0f, haloRadius,
                        intArrayOf(
                            withAlpha(haloColor, 0.66f),
                            withAlpha(lerpColor(haloColor, palette.accentColor, 0.45f), 0.22f),
                            0,
                        ),
                        floatArrayOf(0f, 0.55f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawCircle(0f, 0f, haloRadius, haloPaint)
                canvas.restore()

                // Luminous core gradient bar
                val coreStart = if (isLight) {
                    lerpColor(palette.accentColor, COLOR_WHITE, 0.16f)
                } else {
                    withAlpha(lerpColor(COLOR_WHITE, palette.accentColor, 0.18f), 0.88f)
                }
                val coreEnd = if (isLight) lerpColor(palette.accentColor, COLOR_WHITE, 0.62f) else COLOR_WHITE
                val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        trackStart, cy, fillEnd, cy,
                        intArrayOf(coreStart, coreEnd),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawRoundRect(RectF(trackStart, top, fillEnd, top + thickness), r, r, corePaint)
            }
            return out
        }

        if (glowStyle == GlowProgressStyle.ONE) {
            val baseY = h * 0.68f
            val amp = (h * 0.44f).coerceAtLeast(5f)
            val strokeW = (h * 0.12f).coerceIn(2.6f, 5f)

            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.trackBgColor
                strokeWidth = strokeW * 0.85f
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawLine(playX, baseY, trackEnd, baseY, trackPaint)

            if (playX > trackStart + 2f) {
                val wavePath = Path()
                val fillPath = Path()
                val span = playX - trackStart
                val steps = (span / 3f).roundToInt().coerceIn(18, 96)
                wavePath.moveTo(trackStart, baseY)
                fillPath.moveTo(trackStart, baseY)
                for (i in 1..steps) {
                    val t = i.toFloat() / steps
                    val x = trackStart + span * t
                    val envelope = sin(t * PI).toFloat().coerceAtLeast(0f)
                    val wave1 = (0.5f - 0.5f * kotlin.math.cos(t * 6.0 * PI)).toFloat()
                    val wave2 = (0.5f + 0.5f * sin(t * 11.0 * PI + 0.7)).toFloat()
                    val y = baseY - amp * envelope * (0.28f + 0.48f * wave1 + 0.24f * wave2)
                    wavePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
                fillPath.lineTo(playX, baseY)
                fillPath.close()

                // Luminous vertical gradient fill under the One wave
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    shader = LinearGradient(
                        0f, baseY - amp, 0f, baseY,
                        intArrayOf(withAlpha(palette.accentColor, 0.42f), withAlpha(palette.accentColor, 0.06f)),
                        floatArrayOf(0f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                }
                canvas.drawPath(fillPath, fillPaint)

                // Soft glowing aura along the wave crest
                val crestGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = withAlpha(if (isLight) palette.accentColor else lerpColor(palette.accentColor, COLOR_WHITE, 0.45f), 0.70f)
                    strokeWidth = strokeW * 2.2f
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                    maskFilter = BlurMaskFilter((h * 0.14f).coerceIn(3f, 7f), BlurMaskFilter.Blur.NORMAL)
                }
                canvas.drawPath(wavePath, crestGlowPaint)

                // Crisp core wave stroke
                val coreWavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = if (isLight) palette.accentColor else lerpColor(palette.accentColor, COLOR_WHITE, 0.28f)
                    strokeWidth = strokeW
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                canvas.drawPath(wavePath, coreWavePaint)
            }

            // Glowing thumb halo + crisp ringed thumb
            val thumbHalo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    playX, baseY, thumbRadius * 2.1f,
                    intArrayOf(withAlpha(palette.accentColor, 0.55f), 0),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawCircle(playX, baseY, thumbRadius * 2.1f, thumbHalo)
            canvas.drawCircle(playX, baseY, thumbRadius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.thumbStrokeColor })
            canvas.drawCircle(playX, baseY, (thumbRadius * 0.66f).coerceAtLeast(2f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = palette.thumbFillColor })
            return out
        }

        if (progressStyle == WidgetProgressStyle.WAVEFORM) {
            val baseY = h * 0.64f
            val amp = (h * 0.42f).coerceAtLeast(3f)
            val strokeW = (h * 0.14f).coerceIn(2.2f, 5f)

            // Inactive baseline.
            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.trackBgColor
                strokeWidth = strokeW * 0.85f
                strokeCap = Paint.Cap.ROUND
            }
            canvas.drawLine(trackStart, baseY, trackEnd, baseY, trackPaint)

            if (playX > trackStart + 1f) {
                val wavePath = Path()
                val fillPath = Path()
                val steps = ((playX - trackStart) / 3f).roundToInt().coerceIn(12, 96)
                val wavelength = (trackLen * 0.28f).coerceAtLeast(28f)
                wavePath.moveTo(trackStart, baseY)
                fillPath.moveTo(trackStart, baseY)
                for (i in 1..steps) {
                    val t = i.toFloat() / steps
                    val x = trackStart + (playX - trackStart) * t
                    // Smooth envelope that tapers cleanly to 0 at start and playhead.
                    val envelope = sin(t * PI).toFloat().coerceAtLeast(0f)
                    val crest = (0.5f - 0.5f * kotlin.math.cos((x - trackStart) * 2.0 * PI / wavelength)).toFloat()
                    val y = baseY - amp * envelope * (0.35f + 0.65f * crest)
                    wavePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
                fillPath.lineTo(playX, baseY)
                fillPath.close()

                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.FILL
                    color = palette.waveFillColor
                }
                canvas.drawPath(fillPath, fillPaint)

                val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = palette.accentColor
                    strokeWidth = strokeW
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                }
                canvas.drawPath(wavePath, activePaint)
            }

            // Ringed thumb at playhead.
            val thumbStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = palette.thumbStrokeColor
            }
            val thumbFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = palette.thumbFillColor
            }
            canvas.drawCircle(playX, baseY, thumbRadius, thumbStroke)
            canvas.drawCircle(playX, baseY, (thumbRadius * 0.68f).coerceAtLeast(2f), thumbFill)
        } else {
            val centerY = h / 2f
            val trackH = (h * 0.22f).coerceIn(3f, 8f)
            val halfH = trackH / 2f
            val trackRect = RectF(trackStart, centerY - halfH, trackEnd, centerY + halfH)
            val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = palette.trackBgColor
            }
            canvas.drawRoundRect(trackRect, halfH, halfH, trackPaint)

            if (playX > trackStart + 1f) {
                val activeRect = RectF(trackStart, centerY - halfH, playX, centerY + halfH)
                val activePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = palette.accentColor
                }
                canvas.drawRoundRect(activeRect, halfH, halfH, activePaint)
            }

            val thumbStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = palette.thumbStrokeColor
            }
            val thumbFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = palette.thumbFillColor
            }
            canvas.drawCircle(playX, centerY, thumbRadius, thumbStroke)
            canvas.drawCircle(playX, centerY, (thumbRadius * 0.66f).coerceAtLeast(2f), thumbFill)
        }
        return out
    }

    fun renderNextUpCardBitmap(
        widthPx: Int,
        heightPx: Int,
        cornerRadiusPx: Float,
        bgColor: Int,
        borderColor: Int,
        strokeWidthPx: Float = 1.5f,
    ): Bitmap {
        val w = widthPx.coerceAtLeast(32)
        val h = heightPx.coerceAtLeast(24)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val r = cornerRadiusPx.coerceIn(0f, min(w, h) / 2f)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = bgColor
        }
        canvas.drawRoundRect(rect, r, r, fillPaint)
        if (((borderColor ushr 24) and 0xFF) > 0) {
            val inset = strokeWidthPx / 2f
            val borderRect = RectF(inset, inset, w - inset, h - inset)
            val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = strokeWidthPx
                color = borderColor
            }
            canvas.drawRoundRect(borderRect, (r - inset).coerceAtLeast(0f), (r - inset).coerceAtLeast(0f), borderPaint)
        }
        return out
    }

    fun renderShapeBitmap(
        widthPx: Int,
        heightPx: Int,
        cornerRadiusPx: Float,
        fillColor: Int,
    ): Bitmap {
        val w = widthPx.coerceAtLeast(8)
        val h = heightPx.coerceAtLeast(8)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val r = cornerRadiusPx.coerceIn(0f, min(w, h) / 2f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = fillColor
        }
        canvas.drawRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, paint)
        return out
    }

    fun renderTintedIconBitmap(
        drawable: Drawable?,
        sizePx: Int,
        tintColor: Int,
    ): Bitmap {
        val s = sizePx.coerceAtLeast(16)
        val out = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        if (drawable == null) return out
        val canvas = Canvas(out)
        val copy = drawable.constantState?.newDrawable()?.mutate() ?: drawable.mutate()
        copy.colorFilter = PorterDuffColorFilter(tintColor, PorterDuff.Mode.SRC_IN)
        copy.setBounds(0, 0, s, s)
        copy.draw(canvas)
        return out
    }

    fun renderRoundedCoverBitmap(
        artwork: Bitmap?,
        widthPx: Int,
        heightPx: Int = widthPx,
        cornerRadiusPx: Float,
        placeholderBg: Int,
        placeholderIconColor: Int,
        brandDrawable: Drawable?,
    ): Bitmap {
        val w = widthPx.coerceAtLeast(24)
        val h = heightPx.coerceAtLeast(24)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val rect = RectF(0f, 0f, w.toFloat(), h.toFloat())
        val radius = cornerRadiusPx.coerceIn(0f, min(w, h) / 2f)
        val path = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(path)

        if (artwork != null && artwork.width > 0 && artwork.height > 0) {
            val cropped = cropCenterBitmap(artwork, w, h, overscan = 1.0f)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(cropped, 0f, 0f, paint)
            cropped.recycle()
        } else {
            canvas.drawColor(placeholderBg)
            if (brandDrawable != null) {
                val iconSize = (min(w, h) * 0.42f).roundToInt().coerceAtLeast(12)
                val left = (w - iconSize) / 2
                val top = (h - iconSize) / 2
                val copy = brandDrawable.mutate()
                copy.colorFilter = PorterDuffColorFilter(placeholderIconColor, PorterDuff.Mode.SRC_IN)
                copy.setBounds(left, top, left + iconSize, top + iconSize)
                copy.draw(canvas)
            }
        }
        canvas.restore()
        return out
    }

    private fun drawAuroraBackground(canvas: Canvas, w: Int, h: Int, palette: CorePalettes) {
        canvas.drawColor(palette.neutral.tone(8))
        val orbRadius = max(w, h) * 0.85f
        drawRadialOrb(canvas, w * 0.22f, h * 0.25f, orbRadius, withAlpha(palette.primary.tone(70), 0.72f))
        drawRadialOrb(canvas, w * 0.78f, h * 0.50f, orbRadius, withAlpha(palette.secondary.tone(70), 0.72f))
        drawRadialOrb(canvas, w * 0.38f, h * 0.85f, orbRadius, withAlpha(palette.tertiary.tone(70), 0.72f))
    }

    private fun drawRadialOrb(canvas: Canvas, cx: Float, cy: Float, radius: Float, centerColor: Int) {
        if (radius <= 1f) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx,
                cy,
                radius,
                centerColor,
                centerColor and 0x00FFFFFF,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, cy, radius, paint)
    }

    private fun cropCenterBitmap(source: Bitmap, targetW: Int, targetH: Int, overscan: Float): Bitmap {
        val out = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val srcW = source.width.toFloat().coerceAtLeast(1f)
        val srcH = source.height.toFloat().coerceAtLeast(1f)
        val scale = max(targetW / srcW, targetH / srcH) * overscan
        val drawW = srcW * scale
        val drawH = srcH * scale
        val left = (targetW - drawW) / 2f
        val top = (targetH - drawH) / 2f
        val dst = RectF(left, top, left + drawW, top + drawH)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        canvas.drawBitmap(source, null, dst, paint)
        return out
    }

    internal fun withAlpha(argb: Int, alphaFraction: Float): Int {
        val alphaChannel = (argb ushr 24) and 0xFF
        val a = (alphaChannel * alphaFraction.coerceIn(0f, 1f)).roundToInt().coerceIn(0, 255)
        return (argb and 0x00FFFFFF) or (a shl 24)
    }

    internal fun lerpColor(startArgb: Int, endArgb: Int, fraction: Float): Int {
        val t = fraction.coerceIn(0f, 1f)
        val sa = (startArgb ushr 24) and 0xFF
        val sr = (startArgb ushr 16) and 0xFF
        val sg = (startArgb ushr 8) and 0xFF
        val sb = startArgb and 0xFF
        val ea = (endArgb ushr 24) and 0xFF
        val er = (endArgb ushr 16) and 0xFF
        val eg = (endArgb ushr 8) and 0xFF
        val eb = endArgb and 0xFF
        val a = (sa + (ea - sa) * t).roundToInt().coerceIn(0, 255)
        val r = (sr + (er - sr) * t).roundToInt().coerceIn(0, 255)
        val g = (sg + (eg - sg) * t).roundToInt().coerceIn(0, 255)
        val b = (sb + (eb - sb) * t).roundToInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Fast O(N) software StackBlur for ARGB_8888 bitmaps. */
    private fun stackBlurInPlace(bitmap: Bitmap, radius: Int) {
        if (radius < 1) return
        val w = bitmap.width
        val h = bitmap.height
        val pix = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)

        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = radius + radius + 1

        val r = IntArray(wh)
        val g = IntArray(wh)
        val b = IntArray(wh)
        var rsum: Int
        var gsum: Int
        var bsum: Int
        var x: Int
        var y: Int
        var i: Int
        var p: Int
        var yp: Int
        var yi: Int
        var yw: Int
        val vmin = IntArray(max(w, h))

        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (idx in 0 until 256 * divsum) {
            dv[idx] = idx / divsum
        }

        yi = 0
        yw = 0
        val stack = Array(div) { IntArray(3) }
        var stackpointer: Int
        var stackstart: Int
        var sir: IntArray
        var rbs: Int
        val r1 = radius + 1
        var routsum: Int
        var goutsum: Int
        var boutsum: Int
        var rinsum: Int
        var ginsum: Int
        var binsum: Int

        y = 0
        while (y < h) {
            rinsum = 0; ginsum = 0; binsum = 0
            routsum = 0; goutsum = 0; boutsum = 0
            rsum = 0; gsum = 0; bsum = 0
            i = -radius
            while (i <= radius) {
                p = pix[yi + min(wm, max(i, 0))]
                sir = stack[i + radius]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rbs = r1 - abs(i)
                rsum += sir[0] * rbs
                gsum += sir[1] * rbs
                bsum += sir[2] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                i++
            }
            stackpointer = radius

            x = 0
            while (x < w) {
                r[yi] = dv[rsum]
                g[yi] = dv[gsum]
                b[yi] = dv[bsum]

                rsum -= routsum
                gsum -= goutsum
                bsum -= boutsum

                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]

                routsum -= sir[0]
                goutsum -= sir[1]
                boutsum -= sir[2]

                if (y == 0) {
                    vmin[x] = min(x + radius + 1, wm)
                }
                p = pix[yw + vmin[x]]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff

                rinsum += sir[0]
                ginsum += sir[1]
                binsum += sir[2]

                rsum += rinsum
                gsum += ginsum
                bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]

                routsum += sir[0]
                goutsum += sir[1]
                boutsum += sir[2]

                rinsum -= sir[0]
                ginsum -= sir[1]
                binsum -= sir[2]

                yi++
                x++
            }
            yw += w
            y++
        }

        x = 0
        while (x < w) {
            rinsum = 0; ginsum = 0; binsum = 0
            routsum = 0; goutsum = 0; boutsum = 0
            rsum = 0; gsum = 0; bsum = 0
            yp = -radius * w
            i = -radius
            while (i <= radius) {
                yi = max(0, yp) + x
                sir = stack[i + radius]
                sir[0] = r[yi]; sir[1] = g[yi]; sir[2] = b[yi]
                rbs = r1 - abs(i)
                rsum += r[yi] * rbs
                gsum += g[yi] * rbs
                bsum += b[yi] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                if (i < hm) yp += w
                i++
            }
            yi = x
            stackpointer = radius
            y = 0
            while (y < h) {
                pix[yi] = (0xff000000.toInt() and pix[yi]) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
                rsum -= routsum
                gsum -= goutsum
                bsum -= boutsum

                stackstart = stackpointer - radius + div
                sir = stack[stackstart % div]

                routsum -= sir[0]
                goutsum -= sir[1]
                boutsum -= sir[2]

                if (x == 0) {
                    vmin[y] = min(y + r1, hm) * w
                }
                p = x + vmin[y]
                sir[0] = r[p]; sir[1] = g[p]; sir[2] = b[p]

                rinsum += sir[0]
                ginsum += sir[1]
                binsum += sir[2]

                rsum += rinsum
                gsum += ginsum
                bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]

                routsum += sir[0]
                goutsum += sir[1]
                boutsum += sir[2]

                rinsum -= sir[0]
                ginsum -= sir[1]
                binsum -= sir[2]

                yi += w
                y++
            }
            x++
        }

        bitmap.setPixels(pix, 0, w, 0, 0, w, h)
    }
}
