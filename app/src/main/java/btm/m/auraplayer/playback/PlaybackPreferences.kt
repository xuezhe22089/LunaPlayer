package btm.m.auraplayer.playback

import android.content.Context

enum class StreamQuality(val level: String) { STANDARD("standard"), HIGHER("higher"), HIGH("exhigh"), LOSSLESS("lossless"), HIRES("hires"), SPATIAL("jyeffect"), SURROUND("sky"), DOLBY("dolby"), VIVID("vivid"), MASTER("jymaster") }
enum class LyricTranslationSource { LLM, NETWORK }

/** Kept separate from appearance/library preferences; shared with the playback service. */
class PlaybackPreferences(context: Context) {
    companion object {
        const val CELLULAR_QUALITY_FOLLOW = "follow"
        const val DEFAULT_AUDIO_CACHE_MAX_MB = 2048
        val AUDIO_CACHE_LIMIT_OPTIONS_MB = listOf(512, 1024, 2048, 4096, 8192)
    }

    private val prefs = context.getSharedPreferences("aura.playback", Context.MODE_PRIVATE)
    private val bootCount = android.provider.Settings.Global.getInt(context.contentResolver, android.provider.Settings.Global.BOOT_COUNT, -1)
    var quality: StreamQuality
        get() = StreamQuality.entries.firstOrNull { it.level == prefs.getString("quality", "standard") } ?: StreamQuality.STANDARD
        set(value) { prefs.edit().putString("quality", value.level).apply() }
    var neteaseQuality: StreamQuality
        get() {
            val raw = prefs.getString("netease_quality", null) ?: prefs.getString("quality", StreamQuality.STANDARD.level)
            return StreamQuality.entries.firstOrNull { it.level == raw } ?: StreamQuality.STANDARD
        }
        set(value) { prefs.edit().putString("netease_quality", value.level).putString("quality", value.level).apply() }
    var qqQuality: StreamQuality
        get() = StreamQuality.entries.firstOrNull { it.level == prefs.getString("qq_quality", StreamQuality.STANDARD.level) }
            ?: StreamQuality.STANDARD
        set(value) { prefs.edit().putString("qq_quality", value.level).apply() }
    /** 落雪音源独立音质，避免切换落雪时改到网易云的设置。 */
    var lxQuality: StreamQuality
        get() = StreamQuality.entries.firstOrNull { it.level == prefs.getString("lx_quality", StreamQuality.HIGH.level) }
            ?: StreamQuality.HIGH
        set(value) { prefs.edit().putString("lx_quality", value.level).apply() }

    /** 蓝牙歌词：只在连接蓝牙车机/音响时把当前歌词行写进曲目标题。 */
    var bluetoothLyricsEnabled: Boolean
        get() = prefs.getBoolean("bluetooth_lyrics_enabled", false)
        set(value) { prefs.edit().putBoolean("bluetooth_lyrics_enabled", value).apply() }

    fun defaultQualityFor(isQq: Boolean): StreamQuality = if (isQq) qqQuality else neteaseQuality
    /** Maximum stream quality allowed on metered (cellular) networks; null means follow [quality]. */
    var cellularQuality: StreamQuality?
        get() {
            val raw = prefs.getString("cellular_quality", StreamQuality.STANDARD.level)
            if (raw == CELLULAR_QUALITY_FOLLOW) return null
            return StreamQuality.entries.firstOrNull { it.level == raw } ?: StreamQuality.STANDARD
        }
        set(value) {
            prefs.edit().putString("cellular_quality", value?.level ?: CELLULAR_QUALITY_FOLLOW).apply()
        }
    /** Wi-Fi 下优先请求的档位；null 表示跟随各平台默认音质。 */
    var wifiQuality: StreamQuality?
        get() {
            val raw = prefs.getString("wifi_quality", CELLULAR_QUALITY_FOLLOW) ?: return null
            if (raw == CELLULAR_QUALITY_FOLLOW) return null
            return StreamQuality.entries.firstOrNull { it.level == raw }
        }
        set(value) {
            prefs.edit().putString("wifi_quality", value?.level ?: CELLULAR_QUALITY_FOLLOW).apply()
        }
    var wifiOnlyMotionCover: Boolean
        get() = prefs.getBoolean("wifi_only_motion_cover", true)
        set(value) { prefs.edit().putBoolean("wifi_only_motion_cover", value).apply() }
    var audioCacheMaxMb: Int
        get() = prefs.getInt("audio_cache_max_mb", DEFAULT_AUDIO_CACHE_MAX_MB).coerceIn(512, 8192)
        set(value) { prefs.edit().putInt("audio_cache_max_mb", value.coerceIn(512, 8192)).apply() }

    fun effectiveQuality(requested: StreamQuality, metered: Boolean): StreamQuality {
        if (!metered) return wifiQuality ?: requested
        val cap = cellularQuality ?: return requested
        return if (requested.ordinal <= cap.ordinal) requested else cap
    }
    var translation: Boolean
        get() = prefs.getBoolean("translation", true)
        set(value) { prefs.edit().putBoolean("translation", value).apply() }
    var translationSource: LyricTranslationSource
        get() = LyricTranslationSource.entries.firstOrNull { it.name == prefs.getString("translation_source", "LLM") }
            ?: LyricTranslationSource.LLM
        set(value) { prefs.edit().putString("translation_source", value.name).apply() }
    var pronunciation: Boolean
        get() = prefs.getBoolean("pronunciation", true)
        set(value) { prefs.edit().putBoolean("pronunciation", value).apply() }
    var speed: Float
        get() = prefs.getFloat("speed", 1f).coerceIn(.5f, 3f)
        set(value) { prefs.edit().putFloat("speed", value.coerceIn(.5f, 3f)).apply() }
    var sleepDeadline: Long
        get() = if (prefs.getInt("sleepBootCount", -2) == bootCount) prefs.getLong("sleepDeadline", 0L) else 0L
        set(value) { prefs.edit().putLong("sleepDeadline", value).putInt("sleepBootCount", bootCount).apply() }
    var sleepMinutes: Int
        get() = prefs.getInt("sleepMinutes", 0)
        set(value) { prefs.edit().putInt("sleepMinutes", value).apply() }
    var sleepPendingTrack: Boolean
        get() = if (prefs.getInt("sleepBootCount", -2) == bootCount) prefs.getBoolean("sleepPendingTrack", false) else false
        set(value) {
            prefs.edit().putBoolean("sleepPendingTrack", value).putInt("sleepBootCount", bootCount).apply()
        }
}


data class StreamInfo(
    val level: String,
    val codec: String,
    val bitrate: Int,
    val sampleRate: Int,
    val bits: Int = 0,
    val isTrial: Boolean = false,
    val resolvedBy: String = "",
)
data class CloudQuality(val quality: StreamQuality, val audio: AudioDetails)
data class DownloadSource(
    val url: String,
    val codec: String,
    val quality: StreamQuality,
    val headers: Map<String, String> = emptyMap(),
    val sourceName: String = "",
    val channel: String = "",
)
object PlaybackStreams {
    val records = java.util.concurrent.ConcurrentHashMap<Long, StreamInfo>()
    val qqRecords = java.util.concurrent.ConcurrentHashMap<String, StreamInfo>()

    /** 波点 ID 同样是纯数字，与网易云共用 records 会让两边同 ID 的歌互相覆盖，必须分开存。 */
    val bodianRecords = java.util.concurrent.ConcurrentHashMap<String, StreamInfo>()

    /** Keys are the remote ids inside `aura://lx/<platform>/<id>` URIs. */
    val lxRecords = java.util.concurrent.ConcurrentHashMap<String, StreamInfo>()

    fun forSong(song: btm.m.auraplayer.data.Song): StreamInfo? = when {
        song.provider == btm.m.auraplayer.data.PROVIDER_QQ -> {
            val mid = song.uri.substringAfter("aura://qqmusic/", "").substringBefore('?').trim('/')
            if (mid.isNotEmpty()) qqRecords[mid] else null
        }
        song.provider == btm.m.auraplayer.data.PROVIDER_LX -> {
            val id = song.uri.substringAfter("aura://lx/", "").substringBefore('?').substringAfterLast('/')
            if (id.isNotEmpty()) lxRecords[id] else null
        }
        song.provider == btm.m.auraplayer.data.PROVIDER_BODIAN -> {
            val id = song.uri.substringAfter("aura://bodian/", "").substringBefore('?').trim('/')
            if (id.isNotEmpty()) bodianRecords[id] else null
        }
        song.cloud -> records[song.id]
        else -> null
    }
}
