// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import android.content.Context
import btm.m.auraplayer.playback.GlowProgressStyle
import btm.m.auraplayer.playback.NowPlayingConfig
import btm.m.auraplayer.playback.PlayerTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

enum class WidgetStyle {
    FOLLOW_PLAYER,
    BLUR,
    MATERIAL,
    ONE,
}

enum class WidgetColorMode {
    FOLLOW_APP,
    LIGHT,
    DARK,
}

enum class WidgetBackgroundMode {
    AUTO,
    BLUR_COVER,
    AURORA_GLOW,
    SOLID_TONAL,
}

enum class WidgetSeedMode {
    FOLLOW_COVER,
    FOLLOW_APP,
    CUSTOM,
}

enum class WidgetProgressStyle {
    AUTO,
    WAVEFORM,
    LINEAR,
}

enum class WidgetGlowProgressStyle {
    FOLLOW_PLAYER,
    OFF,
    HYPER,
    ONE,
}

enum class WidgetTapAction {
    OPEN_PLAYER,
    PLAY_PAUSE,
    OPEN_APP,
}

internal const val WIDGET_OPACITY_MIN = 30
internal const val WIDGET_OPACITY_MAX = 100
internal const val WIDGET_BLUR_MIN = 0
internal const val WIDGET_BLUR_MAX = 100
internal const val WIDGET_CORNER_MIN_DP = 12
internal const val WIDGET_CORNER_MAX_DP = 32
internal const val WIDGET_COVER_CORNER_MIN_DP = 6
internal const val WIDGET_COVER_CORNER_MAX_DP = 24
internal const val WIDGET_DEFAULT_CUSTOM_COLOR = 0xFFE59A9D.toInt()

data class DesktopWidgetConfig(
    val style: WidgetStyle = WidgetStyle.FOLLOW_PLAYER,
    val colorMode: WidgetColorMode = WidgetColorMode.FOLLOW_APP,
    val backgroundMode: WidgetBackgroundMode = WidgetBackgroundMode.AUTO,
    val seedMode: WidgetSeedMode = WidgetSeedMode.FOLLOW_COVER,
    val customSeedColor: Int = WIDGET_DEFAULT_CUSTOM_COLOR,
    val backgroundOpacityPercent: Int = 100,
    val blurStrength: Int = 48,
    val cornerRadiusDp: Int = 24,
    val coverCornerRadiusDp: Int = 14,
    val borderHighlight: Boolean = true,
    val showProgress: Boolean = true,
    val progressStyle: WidgetProgressStyle = WidgetProgressStyle.AUTO,
    val glowProgress: WidgetGlowProgressStyle = WidgetGlowProgressStyle.FOLLOW_PLAYER,
    val showQualityBadge: Boolean = true,
    val showFavoriteButton: Boolean = true,
    val showAuxiliaryButtons: Boolean = true,
    val showUpcoming: Boolean = true,
    val coverTapAction: WidgetTapAction = WidgetTapAction.OPEN_PLAYER,
    val periodicProgressRefresh: Boolean = true,
) {
    fun normalized(): DesktopWidgetConfig = copy(
        customSeedColor = customSeedColor or 0xFF000000.toInt(),
        backgroundOpacityPercent = backgroundOpacityPercent.coerceIn(WIDGET_OPACITY_MIN, WIDGET_OPACITY_MAX),
        blurStrength = blurStrength.coerceIn(WIDGET_BLUR_MIN, WIDGET_BLUR_MAX),
        cornerRadiusDp = cornerRadiusDp.coerceIn(WIDGET_CORNER_MIN_DP, WIDGET_CORNER_MAX_DP),
        coverCornerRadiusDp = coverCornerRadiusDp.coerceIn(WIDGET_COVER_CORNER_MIN_DP, WIDGET_COVER_CORNER_MAX_DP),
    )

    fun resolveEffectiveStyle(nowPlaying: NowPlayingConfig): WidgetStyle = when (style) {
        WidgetStyle.FOLLOW_PLAYER -> when (nowPlaying.theme) {
            PlayerTheme.MATERIAL -> WidgetStyle.MATERIAL
            PlayerTheme.ONE -> WidgetStyle.ONE
            else -> WidgetStyle.BLUR
        }
        else -> style
    }

    fun resolveDarkMode(nowPlaying: NowPlayingConfig, appDark: Boolean): Boolean = when (colorMode) {
        WidgetColorMode.LIGHT -> false
        WidgetColorMode.DARK -> true
        WidgetColorMode.FOLLOW_APP -> if (style == WidgetStyle.FOLLOW_PLAYER) {
            nowPlaying.resolveDarkTheme(appDark)
        } else {
            appDark
        }
    }

    fun resolveEffectiveBackgroundMode(effectiveStyle: WidgetStyle): WidgetBackgroundMode = when (backgroundMode) {
        WidgetBackgroundMode.AUTO -> when (effectiveStyle) {
            WidgetStyle.BLUR -> WidgetBackgroundMode.BLUR_COVER
            WidgetStyle.MATERIAL -> WidgetBackgroundMode.AURORA_GLOW
            WidgetStyle.ONE -> WidgetBackgroundMode.SOLID_TONAL
            WidgetStyle.FOLLOW_PLAYER -> WidgetBackgroundMode.BLUR_COVER
        }
        else -> backgroundMode
    }

    fun resolveEffectiveProgressStyle(effectiveStyle: WidgetStyle): WidgetProgressStyle = when (progressStyle) {
        WidgetProgressStyle.AUTO -> when (effectiveStyle) {
            WidgetStyle.BLUR -> WidgetProgressStyle.WAVEFORM
            else -> WidgetProgressStyle.LINEAR
        }
        else -> progressStyle
    }

    fun resolveEffectiveGlowProgress(nowPlaying: NowPlayingConfig): GlowProgressStyle = when (glowProgress) {
        WidgetGlowProgressStyle.FOLLOW_PLAYER -> nowPlaying.glowProgress
        WidgetGlowProgressStyle.OFF -> GlowProgressStyle.OFF
        WidgetGlowProgressStyle.HYPER -> GlowProgressStyle.HYPER
        WidgetGlowProgressStyle.ONE -> GlowProgressStyle.ONE
    }
}

object DesktopWidgetCodec {
    fun encode(config: DesktopWidgetConfig): String {
        val safe = config.normalized()
        return JSONObject()
            .put("style", safe.style.name)
            .put("colorMode", safe.colorMode.name)
            .put("backgroundMode", safe.backgroundMode.name)
            .put("seedMode", safe.seedMode.name)
            .put("customSeedColor", safe.customSeedColor)
            .put("backgroundOpacityPercent", safe.backgroundOpacityPercent)
            .put("blurStrength", safe.blurStrength)
            .put("cornerRadiusDp", safe.cornerRadiusDp)
            .put("coverCornerRadiusDp", safe.coverCornerRadiusDp)
            .put("borderHighlight", safe.borderHighlight)
            .put("showProgress", safe.showProgress)
            .put("progressStyle", safe.progressStyle.name)
            .put("glowProgress", safe.glowProgress.name)
            .put("showQualityBadge", safe.showQualityBadge)
            .put("showFavoriteButton", safe.showFavoriteButton)
            .put("showAuxiliaryButtons", safe.showAuxiliaryButtons)
            .put("showUpcoming", safe.showUpcoming)
            .put("coverTapAction", safe.coverTapAction.name)
            .put("periodicProgressRefresh", safe.periodicProgressRefresh)
            .toString()
    }

    fun decode(raw: String?): DesktopWidgetConfig {
        if (raw.isNullOrBlank()) return DesktopWidgetConfig()
        val obj = runCatching { JSONObject(raw) }.getOrNull() ?: return DesktopWidgetConfig()
        val defaults = DesktopWidgetConfig()
        return DesktopWidgetConfig(
            style = enumByName(obj.optString("style"), defaults.style),
            colorMode = enumByName(obj.optString("colorMode"), defaults.colorMode),
            backgroundMode = enumByName(obj.optString("backgroundMode"), defaults.backgroundMode),
            seedMode = enumByName(obj.optString("seedMode"), defaults.seedMode),
            customSeedColor = obj.optInt("customSeedColor", defaults.customSeedColor),
            backgroundOpacityPercent = obj.optInt("backgroundOpacityPercent", defaults.backgroundOpacityPercent),
            blurStrength = obj.optInt("blurStrength", defaults.blurStrength),
            cornerRadiusDp = obj.optInt("cornerRadiusDp", defaults.cornerRadiusDp),
            coverCornerRadiusDp = obj.optInt("coverCornerRadiusDp", defaults.coverCornerRadiusDp),
            borderHighlight = obj.optBoolean("borderHighlight", defaults.borderHighlight),
            showProgress = obj.optBoolean("showProgress", defaults.showProgress),
            progressStyle = enumByName(obj.optString("progressStyle"), defaults.progressStyle),
            glowProgress = enumByName(obj.optString("glowProgress"), defaults.glowProgress),
            showQualityBadge = obj.optBoolean("showQualityBadge", defaults.showQualityBadge),
            showFavoriteButton = obj.optBoolean("showFavoriteButton", defaults.showFavoriteButton),
            showAuxiliaryButtons = obj.optBoolean("showAuxiliaryButtons", defaults.showAuxiliaryButtons),
            showUpcoming = obj.optBoolean("showUpcoming", defaults.showUpcoming),
            coverTapAction = enumByName(obj.optString("coverTapAction"), defaults.coverTapAction),
            periodicProgressRefresh = obj.optBoolean("periodicProgressRefresh", defaults.periodicProgressRefresh),
        ).normalized()
    }

    private inline fun <reified T : Enum<T>> enumByName(raw: String?, fallback: T): T =
        raw?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: fallback
}

class DesktopWidgetSettings(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(DesktopWidgetCodec.decode(prefs.getString(KEY_CONFIG, null)))
    val state: StateFlow<DesktopWidgetConfig> = _state.asStateFlow()
    private val _previewColor = MutableStateFlow<Int?>(null)
    val previewColor: StateFlow<Int?> = _previewColor.asStateFlow()

    val current: DesktopWidgetConfig
        get() = _state.value

    fun setPreviewColor(colorArgb: Int?) {
        _previewColor.value = colorArgb?.let { it or 0xFF000000.toInt() }
    }

    fun update(transform: (DesktopWidgetConfig) -> DesktopWidgetConfig) {
        val next = transform(_state.value).normalized()
        if (next == _state.value) return
        _state.value = next
        prefs.edit().putString(KEY_CONFIG, DesktopWidgetCodec.encode(next)).apply()
        btm.m.auraplayer.widget.WidgetUpdateCoordinator.requestUpdate(appContext)
    }

    fun reset() {
        update { DesktopWidgetConfig() }
    }

    companion object {
        const val PREFS_NAME = "aura.desktop-widget.v1"
        const val KEY_CONFIG = "config"

        fun readFromPrefs(context: Context): DesktopWidgetConfig {
            val raw = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_CONFIG, null)
            return DesktopWidgetCodec.decode(raw)
        }
    }
}
