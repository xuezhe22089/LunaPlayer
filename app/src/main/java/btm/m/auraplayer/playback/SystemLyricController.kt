// SPDX-License-Identifier: AGPL-3.0-or-later
//
// 系统侧歌词的出口，三件事分开处理：
// 1. 灵动岛展开态 / 系统媒体卡片：把整份歌词以 lyricInfo 等 extras 挂到 MediaMetadata 上，
//    由 SystemUI 自己渲染，和任何开关无关；参考 ColorOsLyrics。
// 2. 车载蓝牙歌词：把 MediaMetadata.title 换成当前歌词行，只在蓝牙开关打开时生效。
// 3. 状态栏胶囊：开关打开且播放中时，发一条 promoted 通知，只负责胶囊文案。
package btm.m.auraplayer.playback

import android.os.SystemClock
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.lyrics.LyricLine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class SystemLyricController(private val app: AuraApplication) {

    private companion object {
        /** 歌词行切换的检测精度；再小对系统歌词没有意义，还会白白唤醒 CPU。 */
        const val TICK_INTERVAL_MS = 250L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifier = SystemLyricNotifier(app)
    private val playbackPrefs = PlaybackPreferences(app)

    private var tickJob: Job? = null
    private var lyricJob: Job? = null

    private var lyrics: List<LyricLine> = emptyList()
    private var lyricSongKey: String? = null

    private var songKey: String? = null
    private var currentSong: btm.m.auraplayer.data.Song? = null
    private var originalTitle: String = ""
    private var originalArtist: String = ""
    private var lyricIndex: Int = -1
    private var isPlayingNow: Boolean = false

    /** 整份歌词的 extras 载荷，供系统媒体卡片 / 灵动岛展开态渲染。 */
    private var lyricPayload: String? = null
    private var publishedMediaId: String? = null
    private var publishedPayload: String? = null
    private var publishedBluetoothLine: String? = null

    /** 承载 extras 的播放器包装，由 PlaybackService 在创建 MediaSession 时挂进来。 */
    private var payloadPlayer: ColorOsLyricsPlayer? = null

    @Volatile
    private var bluetoothEnabled = false

    @Volatile
    private var capsuleEnabled = false

    internal fun attachPayloadPlayer(player: ColorOsLyricsPlayer) {
        payloadPlayer = player
    }

    fun start() {
        startTicker()
    }

    private fun syncSettings() {
        val settings = app.settings.value
        bluetoothEnabled = settings.bluetoothLyricEnabled
        capsuleEnabled = settings.statusBarCapsuleEnabled
    }

    private fun startTicker() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive) {
                runCatching { tick() }
                delay(TICK_INTERVAL_MS)
            }
        }
    }

    private fun tick() {
        syncSettings()
        val snapshot = PlaybackService.activeInstance?.currentFloatingLyricsPlayback()
        if (snapshot == null) {
            clearSong()
            return
        }
        val song = snapshot.song
        if (song == null) {
            clearSong()
            return
        }
        if (song.key != songKey) {
            songKey = song.key
            currentSong = song
            originalTitle = song.title
            originalArtist = song.artist
            lyricIndex = -1
            lyrics = emptyList()
            lyricPayload = null
            ensureLyricsLoaded(song.key)
        }

        isPlayingNow = snapshot.isPlaying
        val positionMs = interpolate(snapshot)
        val index = if (isPlayingNow) findLyricIndex(lyrics, positionMs) else -1
        if (index != lyricIndex) lyricIndex = index
        publishSystemLyrics(song.key, positionMs)
    }

    private fun clearSong() {
        if (songKey == null && lyrics.isEmpty() && publishedPayload == null) return
        lyricJob?.cancel()
        songKey = null
        currentSong = null
        lyricSongKey = null
        lyrics = emptyList()
        lyricPayload = null
        lyricIndex = -1
        originalTitle = ""
        originalArtist = ""
        notifier.dismiss()
        publish(null, null, null, force = true)
    }

    /** 把歌词载荷与蓝牙标题行推给 MediaSession 包装层；胶囊只取当前行。 */
    private fun publishSystemLyrics(mediaId: String, positionMs: Long) {
        val line = lyrics.getOrNull(lyricIndex)?.takeIf { it.text.isNotBlank() }
        val lineText = line?.text?.trim()?.takeIf { it.isNotEmpty() }
        val translation = line?.translation?.trim()?.takeIf { it.isNotEmpty() }
        val bluetoothLine = when {
            !bluetoothEnabled || !isPlayingNow || lineText == null -> null
            translation != null -> "$lineText ($translation)"
            else -> lineText
        }
        publish(mediaId, lyricPayload, bluetoothLine, force = false)

        if (capsuleEnabled && isPlayingNow && lineText != null && originalTitle.isNotBlank()) {
            notifier.show(originalTitle, originalArtist, lineText, translation)
        } else {
            notifier.dismiss()
        }
    }

    private fun publish(
        mediaId: String?,
        payload: String?,
        bluetoothLine: String?,
        force: Boolean,
    ) {
        val player = payloadPlayer ?: return
        if (!force && mediaId == publishedMediaId && payload == publishedPayload &&
            bluetoothLine == publishedBluetoothLine
        ) {
            return
        }
        publishedMediaId = mediaId
        publishedPayload = payload
        publishedBluetoothLine = bluetoothLine
        player.publish(mediaId, payload, bluetoothLine)
    }

    private fun ensureLyricsLoaded(key: String) {
        if (key == lyricSongKey) return
        lyricSongKey = key
        lyricJob?.cancel()
        val song = currentSong ?: return
        lyricJob = scope.launch {
            try {
                app.lyricsRepository.resolveLyrics(song).collect { resolved ->
                    if (lyricSongKey != key) return@collect
                    lyrics = resolved.select(playbackPrefs.translationSource)
                    lyricIndex = -1
                    lyricPayload = ColorOsLyrics.payload(song, lyrics)
                    publish(key, lyricPayload, publishedBluetoothLine, force = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                lyrics = emptyList()
                lyricPayload = null
                publish(key, null, null, force = true)
            }
        }
    }

    private fun interpolate(snapshot: btm.m.auraplayer.ui.FloatingLyricsPlaybackSnapshot): Long {
        val base = snapshot.positionMs.coerceAtLeast(0L)
        if (!snapshot.isPlaying) return base
        val elapsed = (SystemClock.elapsedRealtime() - snapshot.capturedElapsedMs).coerceAtLeast(0L)
        val raw = base + (elapsed * snapshot.playbackSpeed.coerceAtLeast(0.1f)).toLong()
        return if (snapshot.durationMs > 0L) raw.coerceIn(0L, snapshot.durationMs) else raw
    }

    private fun findLyricIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        val pos = positionMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        var lo = 0
        var hi = lines.size - 1
        var result = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (lines[mid].start <= pos) {
                result = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return result
    }

    fun release() {
        tickJob?.cancel()
        lyricJob?.cancel()
        notifier.dismiss()
    }
}
