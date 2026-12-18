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
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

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
    /** 本次解析要跳过的私有音源脚本名（例如返回加密容器、解码失败的源）。 */
    val excludedSources: Set<String> = emptySet(),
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

/** 单条音源探测结果，供音源优选页展示实测格式、码率与耗时。 */
data class SourceProbeOutcome(
    val stream: ResolvedAudioStream?,
    val probe: AudioProbeResult?,
    val error: String = "",
    val elapsedMs: Long = 0L,
)

/** 音源优选页的一行检测结果。 */
data class QualityProbeRow(
    val key: String,
    val sourceName: String,
    val channel: ResolvedAudioChannel,
    val requestedLevel: String,
    val requestedLabel: String,
    val declaredSummary: String = "",
    val actualLevel: String = "",
    val codec: String = "",
    val bitrate: Int = 0,
    val sampleRate: Int = 0,
    val bits: Int = 0,
    val contentLength: Long = 0L,
    val elapsedMs: Long = 0L,
    val isTrial: Boolean = false,
    val ok: Boolean = false,
    val best: Boolean = false,
    val error: String = "",
    /** 该候选还在检测中，界面显示“检测中…”。 */
    val pending: Boolean = false,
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

    /** 统一档位序号，官方档位名与 LX 脚本档位名都能换算；未知档位按最低处理。 */
    internal fun qualityRankOf(level: String): Int {
        val normalized = level.trim()
        if (normalized.isEmpty()) return -1
        StreamQuality.entries.firstOrNull { it.level.equals(normalized, ignoreCase = true) }
            ?.let { return it.ordinal }
        LxQualities.knownLevels[normalized.lowercase(Locale.ROOT)]?.let { return it.stream.ordinal }
        StreamQuality.entries.firstOrNull { it.name.equals(normalized, ignoreCase = true) }
            ?.let { return it.ordinal }
        return -1
    }

    private data class RaceOutcome(
        val channel: ResolvedAudioChannel,
        val stream: ResolvedAudioStream?,
        val error: String,
    )

    /**
     * 并发选源：官方优先与私有优先模式下两路同时发起，按期望音质竞争。
     * - 优先通道拿到达到期望音质的完整音源立即胜出；
     * - 另一通道先达标时最多再等 [graceMs]，优先通道仍未达标则使用先到者；
     * - 都达不到期望音质时，在 [maxWaitMs] 内等完后取实际档位最高的一路。
     * 仅官方、仅私有仍走旧的单通道逻辑，不改变语义。
     */
    fun race(
        mode: AudioSourceRoutingMode,
        expectedLevel: String,
        trackLabel: String,
        officialAttempt: () -> ResolvedAudioStream?,
        privateAttempt: () -> ResolvedAudioStream?,
        onLog: (String) -> Unit = {},
        graceMs: Long = 1_200L,
        maxWaitMs: Long = 6_000L,
    ): ResolvedAudioStream {
        if (mode == AudioSourceRoutingMode.OFFICIAL_ONLY || mode == AudioSourceRoutingMode.PRIVATE_ONLY) {
            return route(mode, trackLabel, officialAttempt, privateAttempt, onLog)
        }
        val preferredChannel = if (mode == AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE) {
            ResolvedAudioChannel.OFFICIAL
        } else {
            ResolvedAudioChannel.PRIVATE
        }
        val expectedRank = qualityRankOf(expectedLevel).coerceAtLeast(0)
        val executor = Executors.newFixedThreadPool(2) { runnable ->
            Thread(runnable, "aura-source-race").apply { isDaemon = true }
        }
        val completion = ExecutorCompletionService<RaceOutcome>(executor)

        fun submit(channel: ResolvedAudioChannel, label: String, block: () -> ResolvedAudioStream?) {
            completion.submit {
                try {
                    val res = block()
                    if (res == null || !isHttpUrl(res.url)) {
                        RaceOutcome(channel, null, "$label 返回空地址或非 HTTP 链接")
                    } else {
                        RaceOutcome(channel, res, "")
                    }
                } catch (t: Throwable) {
                    RaceOutcome(channel, null, t.message?.takeIf { it.isNotBlank() } ?: "$label 解析异常")
                }
            }
        }

        val officialLabel = "官方音源"
        val privateLabel = "私有音源"
        val officialIsPreferred = preferredChannel == ResolvedAudioChannel.OFFICIAL
        submit(ResolvedAudioChannel.OFFICIAL, officialLabel, officialAttempt)
        submit(ResolvedAudioChannel.PRIVATE, privateLabel, privateAttempt)

        var preferredDone = false
        var secondaryDone = false
        var preferredStream: ResolvedAudioStream? = null
        var secondaryStream: ResolvedAudioStream? = null
        var preferredTrial: ResolvedAudioStream? = null
        var secondaryTrial: ResolvedAudioStream? = null
        var preferredError = ""
        var secondaryError = ""
        var secondaryMetAtNs = -1L
        val startNs = System.nanoTime()

        fun rankOf(stream: ResolvedAudioStream): Int = qualityRankOf(stream.streamInfo.level).coerceAtLeast(0)
        fun meetsExpected(stream: ResolvedAudioStream): Boolean = rankOf(stream) >= expectedRank
        fun elapsedMs(): Long = (System.nanoTime() - startNs) / 1_000_000L
        fun pickBestFull(): ResolvedAudioStream? {
            val pref = preferredStream
            val sec = secondaryStream
            return when {
                pref != null && sec != null -> if (rankOf(sec) > rankOf(pref)) sec else pref
                pref != null -> pref
                else -> sec
            }
        }
        fun pickBestTrial(): ResolvedAudioStream? {
            val pref = preferredTrial
            val sec = secondaryTrial
            return when {
                pref != null -> pref
                else -> sec
            }
        }
        fun combinedError(): String {
            val prefLabel = if (officialIsPreferred) officialLabel else privateLabel
            val secLabel = if (officialIsPreferred) privateLabel else officialLabel
            return "$prefLabel 失败：${preferredError.ifBlank { "未返回可用音源" }}；" +
                "$secLabel 失败：${secondaryError.ifBlank { "未返回可用音源" }}"
        }

        try {
            var pending = 2
            while (true) {
                // 优先通道拿到达到期望档位的完整音源，立即胜出。
                preferredStream?.takeIf { meetsExpected(it) }?.let { winner ->
                    onLog("[路由][$trackLabel] 并发选源命中优先通道 ${winner.sourceName} (${winner.streamInfo.level}，期望 $expectedLevel)")
                    return winner
                }
                // 另一通道先达到期望档位：等优先通道一小段时间，期间优先通道达标则优先通道胜出。
                val secondaryHit = secondaryStream?.takeIf { meetsExpected(it) }
                if (secondaryHit != null) {
                    if (preferredDone) {
                        onLog("[路由][$trackLabel] 优先通道未达标，采用另一通道 ${secondaryHit.sourceName} (${secondaryHit.streamInfo.level}，期望 $expectedLevel)")
                        return secondaryHit
                    }
                    val now = System.nanoTime()
                    if (secondaryMetAtNs < 0) {
                        secondaryMetAtNs = now
                    } else if ((now - secondaryMetAtNs) / 1_000_000L >= graceMs) {
                        onLog("[路由][$trackLabel] 优先通道等待超时，采用先达标者 ${secondaryHit.sourceName} (${secondaryHit.streamInfo.level}，期望 $expectedLevel)")
                        return secondaryHit
                    }
                }
                // 优先通道已经结束且没有完整音源（失败或只有试听），另一通道有完整音源就直接用。
                if (preferredDone && preferredStream == null) {
                    secondaryStream?.let { winner ->
                        onLog("[路由][$trackLabel] 优先通道不可用（$preferredError），采用另一通道 ${winner.sourceName} (${winner.streamInfo.level})")
                        return winner
                    }
                }
                if (preferredDone && secondaryDone) break
                val elapsed = elapsedMs()
                if (elapsed >= maxWaitMs) break
                var waitMs = maxWaitMs - elapsed
                if (secondaryMetAtNs >= 0) {
                    val graceLeft = graceMs - (System.nanoTime() - secondaryMetAtNs) / 1_000_000L
                    if (graceLeft < waitMs) waitMs = graceLeft
                }
                if (waitMs <= 0) continue
                val future = completion.poll(waitMs.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
                if (future == null) continue
                pending -= 1
                val outcome = future.get()
                val isPreferred = outcome.channel == preferredChannel
                if (isPreferred) {
                    preferredDone = true
                    val stream = outcome.stream
                    if (stream == null) {
                        preferredError = outcome.error
                        onLog("[路由][$trackLabel] 优先通道失败：${outcome.error}")
                    } else if (stream.isTrial) {
                        preferredTrial = stream
                        preferredError = "仅返回试听片段"
                        onLog("[路由][$trackLabel] 优先通道仅返回试听片段，继续等待另一通道")
                    } else {
                        preferredStream = stream
                    }
                } else {
                    secondaryDone = true
                    val stream = outcome.stream
                    if (stream == null) {
                        secondaryError = outcome.error
                        onLog("[路由][$trackLabel] 另一通道失败：${outcome.error}")
                    } else if (stream.isTrial) {
                        secondaryTrial = stream
                        secondaryError = "仅返回试听片段"
                        onLog("[路由][$trackLabel] 另一通道仅返回试听片段")
                    } else {
                        secondaryStream = stream
                    }
                }
                if (pending == 0) break
            }
        } finally {
            executor.shutdownNow()
        }

        pickBestFull()?.let { winner ->
            onLog("[路由][$trackLabel] 并发选源结束，取可用最高档 ${winner.sourceName} (${winner.streamInfo.level}，期望 $expectedLevel)")
            return winner
        }
        pickBestTrial()?.let { trial ->
            onLog("[路由][$trackLabel] 只有试听片段可用，保留 ${trial.sourceName} 作为兜底")
            return trial
        }
        val combined = combinedError()
        onLog("[路由][$trackLabel] 双通道均失败：$combined")
        throw IOException(combined)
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
    private data class FailureRecord(val reason: String, val expiresAtMs: Long)

    private val failures = java.util.concurrent.ConcurrentHashMap<String, FailureRecord>()

    private fun failureKey(query: AudioTrackQuery, channel: ResolvedAudioChannel): String =
        listOf(query.provider, query.remoteId, query.lxPlatform, query.requestedLevel, channel.name).joinToString("|")

    private fun failureTtlMs(reason: String): Long {
        val lower = reason.lowercase(Locale.ROOT)
        val transient = listOf("timeout", "超时", "failed to connect", "unable to resolve", "network", "网络", "eof", "reset", "socket")
        return if (transient.any { lower.contains(it) }) 60_000L else 600_000L
    }

    private fun rememberedFailure(query: AudioTrackQuery, channel: ResolvedAudioChannel): String? {
        val key = failureKey(query, channel)
        val record = failures[key] ?: return null
        if (record.expiresAtMs <= System.currentTimeMillis()) {
            failures.remove(key)
            return null
        }
        return record.reason
    }

    private fun recordFailure(query: AudioTrackQuery, channel: ResolvedAudioChannel, reason: String) {
        failures[failureKey(query, channel)] = FailureRecord(reason, System.currentTimeMillis() + failureTtlMs(reason))
    }

    private fun clearFailure(query: AudioTrackQuery, channel: ResolvedAudioChannel) {
        failures.remove(failureKey(query, channel))
    }

    /** 手动重新检测时清空全部失败记忆。 */
    fun clearFailureMemory(query: AudioTrackQuery? = null) {
        if (query == null) failures.clear() else {
            clearFailure(query, ResolvedAudioChannel.OFFICIAL)
            clearFailure(query, ResolvedAudioChannel.PRIVATE)
        }
    }

    /**
     * 选源之后、交给播放器之前做一次文件头校验。
     * 响应不是音频或明确试听片段时抛出，让并发选源改用另一路；
     * 探测超时或网络异常保持原结论，不拦截正常播放。
     */
    private fun verifyStream(query: AudioTrackQuery, stream: ResolvedAudioStream): ResolvedAudioStream {
        val probe = AudioFormatProbe.probe(
            url = stream.url,
            headers = stream.headers,
            claimedLevel = stream.streamInfo.level,
            durationMs = query.durationMs,
        )
        if (probe.uncertain) return stream
        if (!probe.valid) {
            throw IOException("音源地址不是有效音频：${probe.error.ifBlank { "文件头校验失败" }}")
        }
        val claimedRank = AudioSourceRoutingEngine.qualityRankOf(stream.streamInfo.level)
        val actualRank = AudioSourceRoutingEngine.qualityRankOf(probe.level)
        val allowLevelCorrection = claimedRank in 0..StreamQuality.HIRES.ordinal && actualRank >= 0
        val actualLevel = if (allowLevelCorrection) probe.level else stream.streamInfo.level
        val info = stream.streamInfo.copy(
            level = actualLevel,
            codec = probe.codec.ifBlank { stream.streamInfo.codec },
            bitrate = if (probe.bitrate > 0) probe.bitrate else stream.streamInfo.bitrate,
            sampleRate = if (probe.sampleRate > 0) probe.sampleRate else stream.streamInfo.sampleRate,
            bits = if (probe.bits > 0) probe.bits else stream.streamInfo.bits,
            isTrial = stream.isTrial || probe.isTrial,
            resolvedBy = stream.streamInfo.resolvedBy,
        )
        return stream.copy(streamInfo = info, isTrial = info.isTrial, codec = info.codec)
    }

    private fun officialAttemptWithMemory(query: AudioTrackQuery): ResolvedAudioStream? {
        rememberedFailure(query, ResolvedAudioChannel.OFFICIAL)?.let {
            throw IOException("官方音源最近失败过（$it），暂时跳过重试")
        }
        return try {
            resolveOfficialBlocking(query)?.let { verifyStream(query, it) }?.also {
                if (!it.isTrial) clearFailure(query, ResolvedAudioChannel.OFFICIAL)
            }
        } catch (e: Exception) {
            recordFailure(query, ResolvedAudioChannel.OFFICIAL, e.message ?: "官方音源解析失败")
            throw e
        }
    }

    private fun privateAttemptWithMemory(query: AudioTrackQuery): ResolvedAudioStream? {
        rememberedFailure(query, ResolvedAudioChannel.PRIVATE)?.let {
            throw IOException("私有音源最近失败过（$it），暂时跳过重试")
        }
        return try {
            verifyStream(query, resolvePrivateLxBlocking(query)).also { clearFailure(query, ResolvedAudioChannel.PRIVATE) }
        } catch (e: Exception) {
            recordFailure(query, ResolvedAudioChannel.PRIVATE, e.message ?: "私有音源解析失败")
            throw e
        }
    }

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
                resolveOfficialBlocking(query)?.let { verifyStream(query, it) }
            } else {
                runCatching { verifyStream(query, resolvePrivateLxBlocking(query)) }.getOrNull()
            }
            if (forced == null || !forced.url.startsWith("http", ignoreCase = true)) {
                throw IOException(if (channel == ResolvedAudioChannel.OFFICIAL) "官方通道返回空地址" else "私有通道返回空地址")
            }
            lxSources().console.append("[路由][$trackLabel] 手动指定 ${if (channel == ResolvedAudioChannel.OFFICIAL) "官方" else "私有"} 命中 ${forced.sourceName}")
            return forced
        }
        val officialBlock = if (mode == AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE ||
            mode == AudioSourceRoutingMode.PRIVATE_FIRST_FALLBACK_OFFICIAL
        ) {
            { officialAttemptWithMemory(query) }
        } else {
            { resolveOfficialBlocking(query)?.let { verifyStream(query, it) } }
        }
        val privateBlock = if (mode == AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE ||
            mode == AudioSourceRoutingMode.PRIVATE_FIRST_FALLBACK_OFFICIAL
        ) {
            { privateAttemptWithMemory(query) }
        } else {
            { verifyStream(query, resolvePrivateLxBlocking(query)) }
        }
        return AudioSourceRoutingEngine.race(
            mode = mode,
            expectedLevel = query.requestedLevel,
            trackLabel = trackLabel,
            officialAttempt = officialBlock,
            privateAttempt = privateBlock,
            onLog = { line ->
                runCatching { lxSources().console.append(line) }
                runCatching { android.util.Log.i("AuraRouter", line) }
            },
        )
    }

    /** 音源优选页按指定通道与档位探测单条候选，不走并发竞争，也不读写失败记忆。 */
    fun probeCandidateBlocking(query: AudioTrackQuery): SourceProbeOutcome {
        val start = System.nanoTime()
        fun elapsed(): Long = (System.nanoTime() - start) / 1_000_000L
        return try {
            val stream = when (query.forcedChannel) {
                ResolvedAudioChannel.OFFICIAL -> resolveOfficialBlocking(query)
                ResolvedAudioChannel.PRIVATE -> resolvePrivateLxBlocking(query)
                else -> resolveBlocking(query)
            } ?: throw IOException("未返回音源")
            if (!stream.url.startsWith("http://", ignoreCase = true) && !stream.url.startsWith("https://", ignoreCase = true)) {
                throw IOException("返回非 HTTP 地址")
            }
            val probe = AudioFormatProbe.probe(
                url = stream.url,
                headers = stream.headers,
                claimedLevel = stream.streamInfo.level,
                durationMs = query.durationMs,
            )
            if (!probe.uncertain && !probe.valid) {
                SourceProbeOutcome(stream, probe, "不是有效音频：${probe.error.ifBlank { "文件头校验失败" }}", elapsed())
            } else {
                SourceProbeOutcome(stream, probe, "", elapsed())
            }
        } catch (e: Exception) {
            SourceProbeOutcome(null, null, e.message?.takeIf { it.isNotBlank() } ?: "解析失败", elapsed())
        }
    }

    /** 下载管道复用同一套四档调度策略，并保留平台/CDN 所需请求头。 */
    fun resolveDownloadSourceBlocking(
        song: Song,
        quality: StreamQuality,
        excludedSources: Set<String> = emptySet(),
    ): DownloadSource {
        val query = queryFromSong(song, quality.level).copy(excludedSources = excludedSources)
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
            channel = resolved.channel.name,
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
                val resolution = manager.resolveDetailedBlocking(
                    directPlatform,
                    musicInfo,
                    query.requestedLevel,
                    query.excludedSources,
                )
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
                val resolution = manager.resolveDetailedBlocking(
                    targetPlatform,
                    matchedInfo,
                    query.requestedLevel,
                    query.excludedSources,
                )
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
