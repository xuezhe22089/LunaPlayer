// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import btm.m.auraplayer.playback.DownloadSource
import btm.m.auraplayer.playback.PlaybackStreams
import btm.m.auraplayer.playback.StreamInfo
import btm.m.auraplayer.playback.StreamQuality
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/**
 * 四档音源调度策略（持久化至 [AuraSettings]）。
 */
enum class AudioSourceRoutingMode(val key: String) {
    OFFICIAL_FIRST_FALLBACK_PRIVATE("official_first"),
    OFFICIAL_ONLY("official_only"),
    PRIVATE_FIRST_FALLBACK_OFFICIAL("private_first"),
    PRIVATE_ONLY("private_only");

    companion object {
        fun fromKey(raw: String?): AudioSourceRoutingMode =
            entries.firstOrNull { it.key == raw } ?: OFFICIAL_FIRST_FALLBACK_PRIVATE
    }
}

enum class ResolvedAudioChannel {
    OFFICIAL,
    PRIVATE,
}

data class AudioTrackQuery(
    val provider: String,
    val remoteId: String,
    val requestedLevel: String,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val lxPlatform: String = "",
    val lxMusicInfo: JSONObject? = null,
    /** 用户手动点选时的通道覆盖，null 表示按全局路由模式。 */
    val forcedChannel: ResolvedAudioChannel? = null,
)

data class ResolvedAudioStream(
    val url: String,
    val channel: ResolvedAudioChannel,
    val sourceName: String,
    val streamInfo: StreamInfo,
    val headers: Map<String, String>,
    val isTrial: Boolean = false,
    val codec: String = streamInfo.codec,
    val fallbackReason: String = "",
)

/**
 * 纯 Kotlin 四档调度决策核心（不依赖 Android Context，供单测直接覆盖全部策略与回退边界）。
 */
object AudioSourceRoutingEngine {
    private fun isHttpUrl(url: String?): Boolean =
        !url.isNullOrBlank() && (url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true))

    fun route(
        mode: AudioSourceRoutingMode,
        trackLabel: String,
        officialAttempt: () -> ResolvedAudioStream?,
        privateAttempt: () -> ResolvedAudioStream?,
        onLog: (String) -> Unit = {},
    ): ResolvedAudioStream {
        fun safeRun(label: String, block: () -> ResolvedAudioStream?): Pair<ResolvedAudioStream?, String> {
            return try {
                val res = block()
                if (res == null || !isHttpUrl(res.url)) {
                    null to "$label 返回空地址或非 HTTP 链接"
                } else {
                    res to ""
                }
            } catch (t: Throwable) {
                null to (t.message?.takeIf { it.isNotBlank() } ?: "$label 解析异常")
            }
        }

        return when (mode) {
            AudioSourceRoutingMode.OFFICIAL_ONLY -> {
                val (official, err) = safeRun("官方音源", officialAttempt)
                if (official != null) {
                    onLog("[路由][$trackLabel] 仅官方模式命中 ${official.sourceName} (${official.streamInfo.level})")
                    official
                } else {
                    onLog("[路由][$trackLabel] 仅官方模式失败：$err")
                    throw IOException(err)
                }
            }

            AudioSourceRoutingMode.PRIVATE_ONLY -> {
                val (priv, err) = safeRun("私有音源", privateAttempt)
                if (priv != null) {
                    onLog("[路由][$trackLabel] 仅私有模式命中 ${priv.sourceName} (${priv.streamInfo.level})")
                    priv
                } else {
                    onLog("[路由][$trackLabel] 仅私有模式失败：$err")
                    throw IOException(err)
                }
            }

            AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE -> {
                val (official, officialErr) = safeRun("官方音源", officialAttempt)
                if (official != null && !official.isTrial) {
                    onLog("[路由][$trackLabel] 官方优先命中 ${official.sourceName} (${official.streamInfo.level})")
                    return official
                }
                val reason = when {
                    official != null && official.isTrial -> "官方仅返回试听片段（VIP/版权受限）"
                    else -> officialErr.ifBlank { "官方音源不可用" }
                }
                onLog("[路由][$trackLabel] 官方通道未完整命中（$reason），回退私有音源")
                val (priv, privateErr) = safeRun("私有音源", privateAttempt)
                if (priv != null) {
                    onLog("[路由][$trackLabel] 回退私有音源成功 → ${priv.sourceName} (${priv.streamInfo.level})")
                    return priv.copy(fallbackReason = reason)
                }
                // 若官方原本有可播放试听片段而私有音源未配置或均失败，则保留官方试听作为兜底，避免完全无声。
                if (official != null) {
                    onLog("[路由][$trackLabel] 私有音源回退失败（$privateErr），保留官方试听片段")
                    return official
                }
                val combined = "官方失败：$reason；私有回退失败：$privateErr"
                onLog("[路由][$trackLabel] 双通道均失败：$combined")
                throw IOException(combined)
            }

            AudioSourceRoutingMode.PRIVATE_FIRST_FALLBACK_OFFICIAL -> {
                val (priv, privateErr) = safeRun("私有音源", privateAttempt)
                if (priv != null) {
                    onLog("[路由][$trackLabel] 私有优先命中 ${priv.sourceName} (${priv.streamInfo.level})")
                    return priv
                }
                val reason = privateErr.ifBlank { "私有音源不可用" }
                onLog("[路由][$trackLabel] 私有通道未命中（$reason），回退官方音源")
                val (official, officialErr) = safeRun("官方音源", officialAttempt)
                if (official != null) {
                    onLog("[路由][$trackLabel] 回退官方音源成功 → ${official.sourceName} (${official.streamInfo.level})")
                    return official.copy(fallbackReason = reason)
                }
                val combined = "私有失败：$reason；官方回退失败：$officialErr"
                onLog("[路由][$trackLabel] 双通道均失败：$combined")
                throw IOException(combined)
            }
        }
    }
}

/**
 * 统一云端/私有音源解析路由器，接入 [btm.m.auraplayer.playback.PlaybackService] 与下载管道。
 */
class AudioSourceRouter(
    private val modeProvider: () -> AudioSourceRoutingMode,
    private val neteaseApi: () -> NeteaseApi,
    private val qqApi: () -> QqMusicApi,
    private val bodianApi: () -> BodianApi,
    private val lxSources: () -> LxSourceManager,
) {
    fun resolveBlocking(query: AudioTrackQuery): ResolvedAudioStream {
        val mode = modeProvider()
        val trackLabel = buildString {
            append(query.provider.ifBlank { "netease" })
            append(':')
            append(query.remoteId.take(24))
            if (query.title.isNotBlank()) append("(${query.title.take(18)})")
        }
        query.forcedChannel?.let { channel ->
            val forced = if (channel == ResolvedAudioChannel.OFFICIAL) {
                resolveOfficialBlocking(query)
            } else {
                resolvePrivateLxBlocking(query)
            }
            if (forced == null || !forced.url.startsWith("http", ignoreCase = true)) {
                throw IOException(if (channel == ResolvedAudioChannel.OFFICIAL) "官方通道返回空地址" else "私有通道返回空地址")
            }
            lxSources().console.append("[路由][$trackLabel] 手动指定 ${if (channel == ResolvedAudioChannel.OFFICIAL) "官方" else "私有"} 命中 ${forced.sourceName}")
            return forced
        }
        return AudioSourceRoutingEngine.route(
            mode = mode,
            trackLabel = trackLabel,
            officialAttempt = { resolveOfficialBlocking(query) },
            privateAttempt = { resolvePrivateLxBlocking(query) },
            onLog = { line ->
                runCatching { lxSources().console.append(line) }
                runCatching { android.util.Log.i("AuraRouter", line) }
            },
        )
    }

    /** 下载管道复用同一套四档调度策略，并保留平台/CDN 所需请求头。 */
    fun resolveDownloadSourceBlocking(song: Song, quality: StreamQuality): DownloadSource {
        val query = queryFromSong(song, quality.level)
        val resolved = resolveBlocking(query)
        val codec = resolved.codec.ifBlank {
            when {
                resolved.url.contains(".flac", ignoreCase = true) -> "flac"
                resolved.streamInfo.level in setOf("lossless", "hires", "flac", "flac24bit", "jymaster", "master") -> "flac"
                else -> "mp3"
            }
        }.lowercase(Locale.ROOT)
        return DownloadSource(
            url = resolved.url,
            codec = codec,
            quality = quality,
            headers = resolved.headers,
            sourceName = resolved.sourceName,
        )
    }

    fun queryFromSong(
        song: Song,
        level: String,
        forcedChannel: ResolvedAudioChannel? = null,
    ): AudioTrackQuery {
        val provider = when {
            song.isQq -> PROVIDER_QQ
            song.isBodian -> PROVIDER_BODIAN
            song.isLx -> PROVIDER_LX
            else -> "netease"
        }
        val remoteId = when {
            song.isQq -> song.qqMid()
            song.isBodian -> song.uri.substringAfter("aura://bodian/", "").substringBefore('?').trim('/')
                .ifBlank { song.id.toString() }
            song.isLx -> song.lxRemoteIdFromUri()
            else -> song.id.toString()
        }
        return AudioTrackQuery(
            provider = provider,
            remoteId = remoteId,
            requestedLevel = level,
            title = song.title,
            artist = song.artist,
            album = song.album,
            durationMs = song.duration,
            lxPlatform = if (song.isLx) song.lxPlatformFromUri() else mapToLxPlatform(provider),
            lxMusicInfo = if (song.isLx) song.lxMusicInfoFromUri() else null,
            forcedChannel = forcedChannel,
        )
    }

    private fun resolveOfficialBlocking(query: AudioTrackQuery): ResolvedAudioStream? {
        val canonical = when (query.provider.lowercase(Locale.ROOT)) {
            "", "netease", "wy" -> "netease"
            "qq", "qqmusic", "tx" -> "qq"
            "bodian", "kw" -> "bodian"
            else -> query.provider.lowercase(Locale.ROOT)
        }

        // AuraPlayer 原生内置官方通道
        return when (canonical) {
            "netease" -> {
                val songId = query.remoteId.toLongOrNull() ?: throw IOException("无效的网易云歌曲 ID")
                val url = neteaseApi().resolveBlocking(songId, query.requestedLevel)
                // 平台可能静默降级，实际档位以解析接口写回的记录为准，取不到时留空而不是冒充请求档位。
                val info = PlaybackStreams.records[songId]
                    ?: StreamInfo(level = "", codec = "", bitrate = 0, sampleRate = 0)
                ResolvedAudioStream(
                    url = url,
                    channel = ResolvedAudioChannel.OFFICIAL,
                    sourceName = "网易云官方",
                    streamInfo = info.copy(resolvedBy = "网易云官方"),
                    headers = defaultHeadersFor("wy"),
                    isTrial = info.isTrial,
                )
            }
            "qq" -> {
                val mid = query.remoteId.ifBlank { throw IOException("无效的 QQ 音乐 songmid") }
                val url = qqApi().resolveBlocking(mid, query.requestedLevel)
                val info = PlaybackStreams.qqRecords[mid]
                    ?: StreamInfo(level = "", codec = "", bitrate = 0, sampleRate = 0)
                ResolvedAudioStream(
                    url = url,
                    channel = ResolvedAudioChannel.OFFICIAL,
                    sourceName = "QQ 音乐官方",
                    streamInfo = info.copy(resolvedBy = "QQ 音乐官方"),
                    headers = defaultHeadersFor("tx"),
                    isTrial = info.isTrial,
                )
            }
            "bodian" -> {
                val musicId = query.remoteId.ifBlank { throw IOException("无效的波点歌曲 ID") }
                val url = bodianApi().resolveBlocking(musicId, query.requestedLevel)
                val info = PlaybackStreams.bodianRecords[musicId]
                    ?: StreamInfo(level = query.requestedLevel, codec = "MP3", bitrate = 0, sampleRate = 44100)
                ResolvedAudioStream(
                    url = url,
                    channel = ResolvedAudioChannel.OFFICIAL,
                    sourceName = "波点音乐官方",
                    streamInfo = info.copy(resolvedBy = "波点音乐官方"),
                    headers = defaultHeadersFor("kw"),
                    isTrial = info.isTrial,
                )
            }
            PROVIDER_LX -> {
                // LX 搜索歌曲若在「私有优先回退官方」模式下，尝试映射回对应内置官方平台
                when (query.lxPlatform.lowercase(Locale.ROOT)) {
                    LxPlatforms.NETEASE -> resolveOfficialBlocking(query.copy(provider = "netease"))
                    LxPlatforms.QQ -> resolveOfficialBlocking(query.copy(provider = "qq"))
                    LxPlatforms.KUWO -> resolveOfficialBlocking(query.copy(provider = "bodian"))
                    else -> throw IOException("平台 ${query.lxPlatform} 无内置官方通道")
                }
            }
            else -> throw IOException("未支持的官方平台：${query.provider}")
        }
    }

    private fun resolvePrivateLxBlocking(query: AudioTrackQuery): ResolvedAudioStream {
        val manager = lxSources()
        if (manager.enabled().isEmpty()) {
            throw LxException("未启用任何私有音源")
        }
        val directPlatform = query.lxPlatform.ifBlank { mapToLxPlatform(query.provider) }
        var directError: Exception? = null

        // 1. 优先直接按原平台 ID 走私有音源解析
        if (directPlatform.isNotBlank() && manager.supports(directPlatform, "musicUrl")) {
            val musicInfo = query.lxMusicInfo?.takeIf { it.length() > 0 }
                ?: buildMusicInfoFromQuery(directPlatform, query.remoteId, query)
            try {
                val resolution = manager.resolveDetailedBlocking(directPlatform, musicInfo, query.requestedLevel)
                return toResolvedPrivateStream(resolution)
            } catch (e: Exception) {
                directError = e
            }
        }

        // 2. 跨平台曲库匹配回退（例如仅导入了酷我/网易云私有音源时的兜底）
        if (query.title.isNotBlank()) {
            val matched = findCrossPlatformMatch(manager, directPlatform, query)
            if (matched != null) {
                val (targetPlatform, matchedInfo) = matched
                val resolution = manager.resolveDetailedBlocking(targetPlatform, matchedInfo, query.requestedLevel)
                return toResolvedPrivateStream(resolution)
            }
        }

        throw directError ?: LxException("没有支持当前歌曲的已启用私有音源")
    }

    private fun toResolvedPrivateStream(resolution: LxResolution): ResolvedAudioStream {
        val q = resolution.quality
        val label = "私有音源 · ${resolution.sourceName}"
        val info = StreamInfo(
            level = resolution.actualLevel,
            codec = q.codec,
            bitrate = q.bitrate,
            sampleRate = q.sampleRate,
            bits = q.bits,
            isTrial = false,
            resolvedBy = label,
        )
        return ResolvedAudioStream(
            url = resolution.url,
            channel = ResolvedAudioChannel.PRIVATE,
            sourceName = resolution.sourceName,
            streamInfo = info,
            headers = defaultHeadersFor(resolution.platform),
            isTrial = false,
            codec = q.codec,
        )
    }

    private fun findCrossPlatformMatch(
        manager: LxSourceManager,
        skipPlatform: String,
        query: AudioTrackQuery,
    ): Pair<String, JSONObject>? {
        val keyword = listOf(query.title, query.artist).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (keyword.isBlank()) return null
        val candidates = listOf(LxPlatforms.KUWO, LxPlatforms.NETEASE, LxPlatforms.QQ)
            .filter { it != skipPlatform && manager.supports(it, "musicUrl") }
        for (platform in candidates) {
            val foundSong = runCatching {
                runBlocking {
                    val list = when (platform) {
                        LxPlatforms.KUWO -> bodianApi().search(keyword, offset = 0).take(5)
                        LxPlatforms.NETEASE -> neteaseApi().search(keyword, offset = 0).take(5)
                        LxPlatforms.QQ -> qqApi().search(keyword, offset = 0, pageSize = 5).items
                        else -> emptyList()
                    }
                    list.firstOrNull { isReasonableMatch(query, it) } ?: list.firstOrNull()
                }
            }.getOrNull() ?: continue
            val remoteId = if (platform == LxPlatforms.QQ) foundSong.qqMid() else foundSong.id.toString()
            if (remoteId.isNotBlank()) {
                return platform to LxMusicInfo(platform, remoteId, foundSong)
            }
        }
        return null
    }

    private fun isReasonableMatch(query: AudioTrackQuery, candidate: Song): Boolean {
        val t1 = normalizeForMatch(query.title)
        val t2 = normalizeForMatch(candidate.title)
        if (t1.isEmpty() || t2.isEmpty()) return false
        val titleHit = t1 == t2 || t2.contains(t1) || t1.contains(t2)
        if (!titleHit) return false
        val a1 = normalizeForMatch(query.artist)
        val a2 = normalizeForMatch(candidate.artist)
        return a1.isEmpty() || a2.isEmpty() || a2.contains(a1) || a1.contains(a2)
    }

    private fun normalizeForMatch(text: String): String =
        text.lowercase(Locale.ROOT).replace(Regex("[\\s()（）\\[\\]【】\\-_/·.,，。]+"), "")

    private fun buildMusicInfoFromQuery(platform: String, remoteId: String, query: AudioTrackQuery): JSONObject {
        val numericId = remoteId.toLongOrNull() ?: 0L
        return JSONObject()
            .put("id", if (platform == LxPlatforms.NETEASE || platform == LxPlatforms.KUWO) (if (numericId > 0L) numericId else remoteId) else remoteId)
            .put("songId", numericId)
            .put("songmid", remoteId)
            .put("strMediaMid", remoteId)
            .put("hash", remoteId)
            .put("copyrightId", remoteId)
            .put("rid", remoteId)
            .put("name", query.title)
            .put("songname", query.title)
            .put("singer", query.artist)
            .put("album", query.album)
            .put("albumName", query.album)
            .put("duration", query.durationMs)
    }

    companion object {
        const val DEFAULT_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

        fun mapToLxPlatform(provider: String): String = when (provider.lowercase(Locale.ROOT)) {
            "", "netease", "wy" -> LxPlatforms.NETEASE
            "qq", "qqmusic", "tx" -> LxPlatforms.QQ
            "bodian", "kuwo", "kw" -> LxPlatforms.KUWO
            "kugou", "kg" -> LxPlatforms.KUGOU
            "migu", "mg" -> LxPlatforms.MIGU
            else -> ""
        }

        fun defaultHeadersFor(platform: String): Map<String, String> {
            val referer = when (platform.lowercase(Locale.ROOT)) {
                "wy", "netease" -> "https://music.163.com/"
                "tx", "qq", "qqmusic" -> "https://y.qq.com/"
                "kw", "kuwo", "bodian" -> "https://www.kuwo.cn/"
                "kg", "kugou" -> "https://www.kugou.com/"
                "mg", "migu" -> "https://music.migu.cn/"
                else -> ""
            }
            return buildMap {
                if (referer.isNotEmpty()) put("Referer", referer)
                put("User-Agent", DEFAULT_UA)
            }
        }
    }
}
