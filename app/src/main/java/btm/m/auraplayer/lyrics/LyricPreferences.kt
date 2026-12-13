package btm.m.auraplayer.lyrics

import android.content.Context

enum class LyricSize(val scale: Float) {
    EXTRA_SMALL(.65f), SMALL(.8f), REGULAR(.9f), LARGE(1f), EXTRA_LARGE(1.2f);
}

internal enum class LyricReaderBackgroundStyle { DEFAULT, AURORA, BLUR, AURORA_BLUR, COLOR }

internal enum class LyricReaderBackgroundColorMode { DEFAULT, FOLLOW_COVER, CUSTOM }

internal const val DEFAULT_LYRIC_READER_BACKGROUND_COLOR = 0xFF7962D9.toInt()

/** Renderer options are stored independently from appearance and library settings. */
class LyricPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("aura.lyrics", Context.MODE_PRIVATE)
    var size: LyricSize
        get() = LyricSize.entries.firstOrNull { it.name == prefs.getString("size", null) } ?: LyricSize.LARGE
        set(value) { prefs.edit().putString("size", value.name).apply() }
}

/** Options for the full-screen lyric reader. Null keeps the currently-playing setting. */
class LyricReaderPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("aura.lyric_reader", Context.MODE_PRIVATE)
    internal var backgroundStyle: LyricReaderBackgroundStyle
        get() = LyricReaderBackgroundStyle.entries.firstOrNull { it.name == prefs.getString("background_style", null) }
            ?: LyricReaderBackgroundStyle.DEFAULT
        set(value) { prefs.edit().putString("background_style", value.name).apply() }
    internal var backgroundColorMode: LyricReaderBackgroundColorMode
        get() {
            val stored = prefs.getString("background_color_mode", null)
            return LyricReaderBackgroundColorMode.entries.firstOrNull { it.name == stored }
                ?: if (prefs.contains("background_color")) LyricReaderBackgroundColorMode.CUSTOM
                else LyricReaderBackgroundColorMode.DEFAULT
        }
        set(value) { prefs.edit().putString("background_color_mode", value.name).apply() }
    internal var backgroundColor: Int
        get() = prefs.getInt("background_color", DEFAULT_LYRIC_READER_BACKGROUND_COLOR)
        set(value) { prefs.edit().putInt("background_color", value or 0xFF000000.toInt()).apply() }
    internal var useOklabCoverColor: Boolean?
        get() = nullableBoolean("cover_color_oklab")
        set(value) { putNullable("cover_color_oklab", value) }
    var size: LyricSize
        get() = LyricSize.entries.firstOrNull { it.name == prefs.getString("size", null) } ?: LyricSize.REGULAR
        set(value) { prefs.edit().putString("size", value.name).apply() }
    var showTranslation: Boolean?
        get() = nullableBoolean("translation")
        set(value) { putNullable("translation", value) }
    var showPronunciation: Boolean?
        get() = nullableBoolean("pronunciation")
        set(value) { putNullable("pronunciation", value) }
    var translationSource: btm.m.auraplayer.playback.LyricTranslationSource?
        get() = prefs.getString("source", null)?.let { runCatching { btm.m.auraplayer.playback.LyricTranslationSource.valueOf(it) }.getOrNull() }
        set(value) { if (value == null) prefs.edit().remove("source").apply() else prefs.edit().putString("source", value.name).apply() }

    private fun nullableBoolean(key: String): Boolean? = if (prefs.contains(key)) prefs.getBoolean(key, false) else null
    private fun putNullable(key: String, value: Boolean?) { if (value == null) prefs.edit().remove(key).apply() else prefs.edit().putBoolean(key, value).apply() }
}
