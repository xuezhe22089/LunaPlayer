// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import kotlin.math.roundToInt

enum class FloatingLyricsStyle {
    FLOATING_TEXT,
    FROSTED_GLASS,
}

enum class FloatingLyricsBackgroundMaterial {
    SOLID,
    BLUR,
}

enum class FloatingLyricsSurfaceTone {
    FOLLOW_SYSTEM,
    DARK,
    LIGHT,
    CUSTOM,
}

enum class FloatingLyricsLineMode {
    DUAL_LINE,
    SINGLE_LINE,
}

enum class FloatingLyricsAlignment {
    CENTER,
    LEFT,
    RIGHT,
}

enum class FloatingLyricsColorMode {
    FOLLOW_COVER,
    FOLLOW_THEME,
    CLASSIC_WHITE,
    CUSTOM,
}

internal const val FLOATING_LYRICS_FONT_SIZE_MIN_SP = 13f
internal const val FLOATING_LYRICS_FONT_SIZE_MAX_SP = 28f
internal const val FLOATING_LYRICS_FONT_SIZE_DEFAULT_SP = 18f
internal const val FLOATING_LYRICS_OPACITY_MIN = 35
internal const val FLOATING_LYRICS_OPACITY_MAX = 100
internal const val FLOATING_LYRICS_DEFAULT_CUSTOM_COLOR = 0xFF7FA6F2.toInt()
internal const val FLOATING_LYRICS_DEFAULT_SOLID_COLOR = 0xFF151820.toInt()
internal const val FLOATING_LYRICS_DEFAULT_BLUR_COLOR = 0xFF14171F.toInt()
internal const val FLOATING_LYRICS_DEFAULT_VERTICAL_FRACTION = 0.14f

data class FloatingLyricsSolidParams(
    val tone: FloatingLyricsSurfaceTone = FloatingLyricsSurfaceTone.DARK,
    val customColor: Int = FLOATING_LYRICS_DEFAULT_SOLID_COLOR,
    val opacityPercent: Int = 82,
    val cornerRadiusDp: Int = 20,
    val borderOpacityPercent: Int = 14,
) {
    fun normalized(): FloatingLyricsSolidParams = copy(
        customColor = customColor or 0xFF000000.toInt(),
        opacityPercent = opacityPercent.coerceIn(15, 100),
        cornerRadiusDp = cornerRadiusDp.coerceIn(6, 32),
        borderOpacityPercent = borderOpacityPercent.coerceIn(0, 60),
    )
}

data class FloatingLyricsBlurParams(
    val tone: FloatingLyricsSurfaceTone = FloatingLyricsSurfaceTone.DARK,
    val customColor: Int = FLOATING_LYRICS_DEFAULT_BLUR_COLOR,
    val blurRadiusDp: Int = 24,
    val tintOpacityPercent: Int = 38,
    val highlightPercent: Int = 100,
    val cornerRadiusDp: Int = 22,
    val borderOpacityPercent: Int = 16,
) {
    fun normalized(): FloatingLyricsBlurParams = copy(
        customColor = customColor or 0xFF000000.toInt(),
        blurRadiusDp = blurRadiusDp.coerceIn(0, 48),
        tintOpacityPercent = tintOpacityPercent.coerceIn(0, 85),
        highlightPercent = highlightPercent.coerceIn(0, 200),
        cornerRadiusDp = cornerRadiusDp.coerceIn(6, 32),
        borderOpacityPercent = borderOpacityPercent.coerceIn(0, 60),
    )
}

data class FloatingLyricsConfig(
    val enabled: Boolean = false,
    val locked: Boolean = false,
    val style: FloatingLyricsStyle = FloatingLyricsStyle.FLOATING_TEXT,
    val backgroundMaterial: FloatingLyricsBackgroundMaterial = FloatingLyricsBackgroundMaterial.BLUR,
    val solidParams: FloatingLyricsSolidParams = FloatingLyricsSolidParams(),
    val blurParams: FloatingLyricsBlurParams = FloatingLyricsBlurParams(),
    val textShadow: Boolean = false,
    val lineMode: FloatingLyricsLineMode = FloatingLyricsLineMode.DUAL_LINE,
    val showTranslation: Boolean = true,
    val wordByWordSweep: Boolean = true,
    val alignment: FloatingLyricsAlignment = FloatingLyricsAlignment.CENTER,
    val colorMode: FloatingLyricsColorMode = FloatingLyricsColorMode.FOLLOW_COVER,
    val customColor: Int = FLOATING_LYRICS_DEFAULT_CUSTOM_COLOR,
    val fontSizeSp: Float = FLOATING_LYRICS_FONT_SIZE_DEFAULT_SP,
    val opacityPercent: Int = 96,
    val hideInApp: Boolean = true,
    val hideWhenPaused: Boolean = true,
    val hideInLandscape: Boolean = false,
    val verticalFraction: Float = FLOATING_LYRICS_DEFAULT_VERTICAL_FRACTION,
) {
    fun normalized(): FloatingLyricsConfig = copy(
        solidParams = solidParams.normalized(),
        blurParams = blurParams.normalized(),
        customColor = customColor or 0xFF000000.toInt(),
        fontSizeSp = snapHalf(fontSizeSp, FLOATING_LYRICS_FONT_SIZE_DEFAULT_SP)
            .coerceIn(FLOATING_LYRICS_FONT_SIZE_MIN_SP, FLOATING_LYRICS_FONT_SIZE_MAX_SP),
        opacityPercent = opacityPercent.coerceIn(FLOATING_LYRICS_OPACITY_MIN, FLOATING_LYRICS_OPACITY_MAX),
        verticalFraction = if (verticalFraction.isFinite()) {
            verticalFraction.coerceIn(0f, 1f)
        } else {
            FLOATING_LYRICS_DEFAULT_VERTICAL_FRACTION
        },
    )

    fun activeCornerRadiusDp(material: FloatingLyricsBackgroundMaterial = backgroundMaterial): Int =
        when (material) {
            FloatingLyricsBackgroundMaterial.SOLID -> solidParams.cornerRadiusDp
            FloatingLyricsBackgroundMaterial.BLUR -> blurParams.cornerRadiusDp
        }

    fun activeWindowBlurRadiusDp(material: FloatingLyricsBackgroundMaterial = backgroundMaterial): Int =
        when (material) {
            FloatingLyricsBackgroundMaterial.SOLID -> 0
            FloatingLyricsBackgroundMaterial.BLUR -> blurParams.blurRadiusDp
        }

    fun resetMaterial(material: FloatingLyricsBackgroundMaterial): FloatingLyricsConfig = when (material) {
        FloatingLyricsBackgroundMaterial.SOLID -> copy(solidParams = FloatingLyricsSolidParams())
        FloatingLyricsBackgroundMaterial.BLUR -> copy(blurParams = FloatingLyricsBlurParams())
    }

    fun resetPosition(): FloatingLyricsConfig = copy(
        verticalFraction = FLOATING_LYRICS_DEFAULT_VERTICAL_FRACTION,
    )

    private fun snapHalf(value: Float, fallback: Float): Float =
        if (value.isFinite()) (value * 2f).roundToInt() / 2f else fallback
}

object FloatingLyricsCodec {
    fun encode(config: FloatingLyricsConfig): String {
        val safe = config.normalized()
        return JSONObject()
            .put("enabled", safe.enabled)
            .put("locked", safe.locked)
            .put("style", safe.style.name)
            .put("backgroundMaterial", safe.backgroundMaterial.name)
            .put(
                "solidParams",
                JSONObject()
                    .put("tone", safe.solidParams.tone.name)
                    .put("customColor", safe.solidParams.customColor)
                    .put("opacityPercent", safe.solidParams.opacityPercent)
                    .put("cornerRadiusDp", safe.solidParams.cornerRadiusDp)
                    .put("borderOpacityPercent", safe.solidParams.borderOpacityPercent),
            )
            .put(
                "blurParams",
                JSONObject()
                    .put("tone", safe.blurParams.tone.name)
                    .put("customColor", safe.blurParams.customColor)
                    .put("blurRadiusDp", safe.blurParams.blurRadiusDp)
                    .put("tintOpacityPercent", safe.blurParams.tintOpacityPercent)
                    .put("highlightPercent", safe.blurParams.highlightPercent)
                    .put("cornerRadiusDp", safe.blurParams.cornerRadiusDp)
                    .put("borderOpacityPercent", safe.blurParams.borderOpacityPercent),
            )
            .put("textShadow", safe.textShadow)
            .put("lineMode", safe.lineMode.name)
            .put("showTranslation", safe.showTranslation)
            .put("wordByWordSweep", safe.wordByWordSweep)
            .put("alignment", safe.alignment.name)
            .put("colorMode", safe.colorMode.name)
            .put("customColor", safe.customColor)
            .put("fontSizeSp", safe.fontSizeSp.toDouble())
            .put("opacityPercent", safe.opacityPercent)
            .put("hideInApp", safe.hideInApp)
            .put("hideWhenPaused", safe.hideWhenPaused)
            .put("hideInLandscape", safe.hideInLandscape)
            .put("verticalFraction", safe.verticalFraction.toDouble())
            .toString()
    }

    fun decode(raw: String?): FloatingLyricsConfig {
        if (raw.isNullOrBlank()) return FloatingLyricsConfig()
        val json = runCatching { JSONObject(raw) }.getOrNull() ?: return FloatingLyricsConfig()
        val defaults = FloatingLyricsConfig()
        val legacyBgOpacity = if (json.has("backgroundOpacityPercent")) {
            json.optInt("backgroundOpacityPercent", defaults.blurParams.tintOpacityPercent)
        } else null

        val solidObj = json.optJSONObject("solidParams")
        val solidDefaults = defaults.solidParams
        val solidParams = if (solidObj != null) {
            FloatingLyricsSolidParams(
                tone = parseTone(solidObj.optString("tone"), solidDefaults.tone),
                customColor = solidObj.optInt("customColor", solidDefaults.customColor),
                opacityPercent = solidObj.optInt("opacityPercent", solidDefaults.opacityPercent),
                cornerRadiusDp = solidObj.optInt("cornerRadiusDp", solidDefaults.cornerRadiusDp),
                borderOpacityPercent = solidObj.optInt("borderOpacityPercent", solidDefaults.borderOpacityPercent),
            )
        } else {
            solidDefaults
        }

        val blurObj = json.optJSONObject("blurParams")
        val legacyLiquidObj = json.optJSONObject("liquidGlassParams")
        val blurDefaults = defaults.blurParams
        val blurParams = if (blurObj != null) {
            val migratedHighlight = if (blurObj.has("highlightPercent")) {
                blurObj.optInt("highlightPercent", blurDefaults.highlightPercent)
            } else {
                legacyLiquidObj?.optInt("highlightPercent", blurDefaults.highlightPercent)
                    ?: blurDefaults.highlightPercent
            }
            FloatingLyricsBlurParams(
                tone = parseTone(blurObj.optString("tone"), blurDefaults.tone),
                customColor = blurObj.optInt("customColor", blurDefaults.customColor),
                blurRadiusDp = blurObj.optInt("blurRadiusDp", blurDefaults.blurRadiusDp),
                tintOpacityPercent = blurObj.optInt("tintOpacityPercent", blurDefaults.tintOpacityPercent),
                highlightPercent = migratedHighlight,
                cornerRadiusDp = blurObj.optInt("cornerRadiusDp", blurDefaults.cornerRadiusDp),
                borderOpacityPercent = blurObj.optInt("borderOpacityPercent", blurDefaults.borderOpacityPercent),
            )
        } else if (legacyBgOpacity != null) {
            blurDefaults.copy(tintOpacityPercent = legacyBgOpacity)
        } else {
            blurDefaults
        }

        // Backward compatibility: previously saved "LIQUID_GLASS" falls back cleanly to BLUR.
        val rawMaterial = json.optString("backgroundMaterial")
        val resolvedMaterial = when (rawMaterial) {
            "SOLID" -> FloatingLyricsBackgroundMaterial.SOLID
            "BLUR", "LIQUID_GLASS" -> FloatingLyricsBackgroundMaterial.BLUR
            else -> defaults.backgroundMaterial
        }

        return FloatingLyricsConfig(
            enabled = json.optBoolean("enabled", defaults.enabled),
            locked = json.optBoolean("locked", defaults.locked),
            style = json.optString("style").let { name ->
                FloatingLyricsStyle.entries.firstOrNull { it.name == name } ?: defaults.style
            },
            backgroundMaterial = resolvedMaterial,
            solidParams = solidParams,
            blurParams = blurParams,
            textShadow = json.optBoolean("textShadow", defaults.textShadow),
            lineMode = json.optString("lineMode").let { name ->
                FloatingLyricsLineMode.entries.firstOrNull { it.name == name } ?: defaults.lineMode
            },
            showTranslation = json.optBoolean("showTranslation", defaults.showTranslation),
            wordByWordSweep = json.optBoolean("wordByWordSweep", defaults.wordByWordSweep),
            alignment = json.optString("alignment").let { name ->
                FloatingLyricsAlignment.entries.firstOrNull { it.name == name } ?: defaults.alignment
            },
            colorMode = json.optString("colorMode").let { name ->
                FloatingLyricsColorMode.entries.firstOrNull { it.name == name } ?: defaults.colorMode
            },
            customColor = json.optInt("customColor", defaults.customColor),
            fontSizeSp = json.optDouble("fontSizeSp", defaults.fontSizeSp.toDouble()).toFloat(),
            opacityPercent = json.optInt("opacityPercent", defaults.opacityPercent),
            hideInApp = json.optBoolean("hideInApp", defaults.hideInApp),
            hideWhenPaused = json.optBoolean("hideWhenPaused", defaults.hideWhenPaused),
            hideInLandscape = json.optBoolean("hideInLandscape", defaults.hideInLandscape),
            verticalFraction = json.optDouble(
                "verticalFraction",
                defaults.verticalFraction.toDouble(),
            ).toFloat(),
        ).normalized()
    }

    private fun parseTone(raw: String, fallback: FloatingLyricsSurfaceTone): FloatingLyricsSurfaceTone =
        FloatingLyricsSurfaceTone.entries.firstOrNull { it.name == raw } ?: fallback
}

class FloatingLyricsSettings(context: Context) {
    private val prefs = context.getSharedPreferences("aura.floating_lyrics", Context.MODE_PRIVATE)
    private val mutable = MutableStateFlow(FloatingLyricsCodec.decode(prefs.getString("config", null)))
    val state: StateFlow<FloatingLyricsConfig> = mutable.asStateFlow()

    private val mutablePreviewColor = MutableStateFlow<Int?>(null)
    val previewColor: StateFlow<Int?> = mutablePreviewColor.asStateFlow()

    private val mutablePreviewSurfaceColor = MutableStateFlow<Int?>(null)
    val previewSurfaceColor: StateFlow<Int?> = mutablePreviewSurfaceColor.asStateFlow()

    fun setPreviewColor(color: Int?) {
        mutablePreviewColor.value = color?.let { it or 0xFF000000.toInt() }
    }

    fun setPreviewSurfaceColor(color: Int?) {
        mutablePreviewSurfaceColor.value = color?.let { it or 0xFF000000.toInt() }
    }

    fun update(transform: (FloatingLyricsConfig) -> FloatingLyricsConfig) {
        val next = transform(mutable.value).normalized()
        mutable.value = next
        prefs.edit().putString("config", FloatingLyricsCodec.encode(next)).apply()
    }
}
