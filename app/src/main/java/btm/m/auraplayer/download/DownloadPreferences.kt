package btm.m.auraplayer.download

import android.content.Context
import btm.m.auraplayer.playback.StreamQuality

/** 下载文件命名模板。 */
enum class DownloadFileNameFormat(val key: String) {
    ARTIST_TITLE("artist_title"),
    TITLE_ARTIST("title_artist"),
    TITLE("title");

    fun format(title: String, artist: String): String {
        val safeTitle = title.trim().ifBlank { "未命名歌曲" }
        val safeArtist = artist.trim()
        val raw = when (this) {
            ARTIST_TITLE -> if (safeArtist.isBlank()) safeTitle else "$safeArtist - $safeTitle"
            TITLE_ARTIST -> if (safeArtist.isBlank()) safeTitle else "$safeTitle - $safeArtist"
            TITLE -> safeTitle
        }
        return raw.replace(INVALID_FILE_CHARS, "_").take(MAX_FILE_NAME_LENGTH)
    }

    companion object {
        private val INVALID_FILE_CHARS = Regex("[\\\\/:*?\"<>|\\p{Cntrl}]")
        private const val MAX_FILE_NAME_LENGTH = 150

        fun fromKey(raw: String?): DownloadFileNameFormat =
            entries.firstOrNull { it.key == raw } ?: ARTIST_TITLE
    }
}

/** 下载落盘目录。必须是 MediaStore 能接受的 relative path，以 / 结尾。 */
enum class DownloadFolder(val key: String, val relativePath: String) {
    LUNA_PLAYER("luna_player", "Music/Luna Player/"),
    MUSIC("music", "Music/");

    companion object {
        fun fromKey(raw: String?): DownloadFolder = entries.firstOrNull { it.key == raw } ?: LUNA_PLAYER
    }
}

/**
 * 下载偏好在 `aura.download_settings` 中持久化，与播放偏好（`aura.playback`）分开。
 * 每次读取都重新拿 SharedPreferences，保证设置页修改后下载调度立刻生效。
 */
class DownloadPreferences(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("aura.download_settings", Context.MODE_PRIVATE)

    /** 同时进行的下载数，1 到 3。 */
    var maxConcurrent: Int
        get() = prefs.getInt("max_concurrent", 2).coerceIn(MIN_CONCURRENT, MAX_CONCURRENT)
        set(value) {
            prefs.edit().putInt("max_concurrent", value.coerceIn(MIN_CONCURRENT, MAX_CONCURRENT)).apply()
        }

    /** 仅 Wi-Fi 下载；开启后蜂窝网络下任务停在“等待网络”。 */
    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifi_only", false)
        set(value) {
            prefs.edit().putBoolean("wifi_only", value).apply()
        }

    /** 默认下载音质是否跟随播放设置。 */
    var followPlaybackQuality: Boolean
        get() = prefs.getBoolean("follow_playback_quality", true)
        set(value) {
            prefs.edit().putBoolean("follow_playback_quality", value).apply()
        }

    /** 不跟随播放时使用的固定音质。 */
    var quality: StreamQuality
        get() = StreamQuality.entries.firstOrNull { it.level == prefs.getString("quality", StreamQuality.HIGH.level) }
            ?: StreamQuality.HIGH
        set(value) {
            prefs.edit().putString("quality", value.level).apply()
        }

    var fileNameFormat: DownloadFileNameFormat
        get() = DownloadFileNameFormat.fromKey(prefs.getString("file_name_format", null))
        set(value) {
            prefs.edit().putString("file_name_format", value.key).apply()
        }

    var folder: DownloadFolder
        get() = DownloadFolder.fromKey(prefs.getString("folder", null))
        set(value) {
            prefs.edit().putString("folder", value.key).apply()
        }

    /** 下载完成后在同目录额外保存一份 .lrc 歌词。 */
    var saveLyrics: Boolean
        get() = prefs.getBoolean("save_lyrics", false)
        set(value) {
            prefs.edit().putBoolean("save_lyrics", value).apply()
        }

    /** 下载任务实际请求的固定音质；null 表示跟随播放设置。 */
    fun targetQualityOrNull(): StreamQuality? = if (followPlaybackQuality) null else quality

    fun displayQuality(fallback: StreamQuality): StreamQuality = targetQualityOrNull() ?: fallback

    companion object {
        const val MIN_CONCURRENT = 1
        const val MAX_CONCURRENT = 3
    }
}
