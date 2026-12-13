// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.playback

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.data.CloudHttpClient
import btm.m.auraplayer.data.NetworkTrafficPolicy
import btm.m.auraplayer.data.Song

/**
 * Isolated lightweight ExoPlayer for previewing bookmarked lyric snippets
 * without mutating the main PlaybackService queue or current track.
 */
internal class LyricSnippetPlayer(
    context: Context,
    private val onError: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private var player: ExoPlayer? = null

    var activeBookmarkId by mutableStateOf<String?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
                isPlaying = false
                if (playbackState == Player.STATE_ENDED) {
                    activeBookmarkId = null
                }
            }
        }

        override fun onIsPlayingChanged(playing: Boolean) {
            isPlaying = playing
        }

        override fun onPlayerError(error: PlaybackException) {
            activeBookmarkId = null
            isPlaying = false
            onError()
        }
    }

    private fun ensurePlayer(): ExoPlayer {
        player?.let { return it }
        val app = appContext as AuraApplication
        val http = OkHttpDataSource.Factory(CloudHttpClient.media)
            .setDefaultRequestProperties(mapOf("Referer" to "https://music.163.com/"))
        val audioCache = PlaybackAudioCache.get(appContext)
        val resolving = ResolvingDataSource.Factory(http) { spec ->
            if (spec.uri.scheme == "aura" && spec.uri.host == "netease") {
                val id = spec.uri.lastPathSegment?.toLongOrNull() ?: throw java.io.IOException("INVALID_SONG")
                val level = spec.uri.getQueryParameter("quality")
                    ?: PlaybackPreferences(appContext).defaultQualityFor(isQq = false).level
                val resolvedUrl = app.api.resolveBlocking(id, level)
                spec.withUri(Uri.parse(resolvedUrl))
            } else if (spec.uri.scheme == "aura" && spec.uri.host == "qqmusic") {
                val mid = spec.uri.lastPathSegment ?: throw java.io.IOException("INVALID_SONG")
                val level = spec.uri.getQueryParameter("quality")
                    ?: PlaybackPreferences(appContext).defaultQualityFor(isQq = true).level
                val resolvedUrl = app.qq.resolveBlocking(mid, level)
                spec.withUri(Uri.parse(resolvedUrl))
            } else spec
        }
        val cacheSource = CacheDataSource.Factory()
            .setCache(audioCache)
            .setUpstreamDataSourceFactory(resolving)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val cloudSource = ResolvingDataSource.Factory(cacheSource) { spec ->
            val uri = spec.uri
            if (uri.scheme == "aura") {
                val host = uri.host.orEmpty()
                val trackId = uri.lastPathSegment
                if (trackId != null && (host == "netease" || host == "qqmusic")) {
                    val prefs = PlaybackPreferences(appContext)
                    val requestedLevel = uri.getQueryParameter("quality")
                        ?: prefs.defaultQualityFor(host == "qqmusic").level
                    val requestedQuality = StreamQuality.entries.firstOrNull { it.level == requestedLevel }
                        ?: StreamQuality.STANDARD
                    val metered = NetworkTrafficPolicy.isMetered(appContext)
                    val targetQuality = prefs.effectiveQuality(requestedQuality, metered)
                    val scope = if (host == "netease") app.neteaseAudioCacheScope() else app.qqAudioCacheScope()
                    val effectiveLevel = targetQuality.level
                    val key = playbackAudioCacheKey(host, trackId, effectiveLevel, scope)
                    val effectiveUri = uri.buildUpon().clearQuery()
                        .appendQueryParameter("quality", effectiveLevel)
                        .build()
                    if (key != null) {
                        spec.buildUpon().setUri(effectiveUri).setKey(key)
                            .setFlags(playbackAudioCacheFlags(spec.flags)).build()
                    } else {
                        spec.withUri(effectiveUri)
                    }
                } else spec
            } else spec
        }
        val dataSource = DefaultDataSource.Factory(appContext, cloudSource)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSource, AuraExtractorsFactory())
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()
        return ExoPlayer.Builder(appContext)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also { created ->
                created.addListener(listener)
                player = created
            }
    }

    fun toggleSnippet(
        bookmarkId: String,
        song: Song,
        startMs: Long,
        endMs: Long,
        onBeforePlay: () -> Unit,
    ) {
        if (activeBookmarkId == bookmarkId && (isPlaying || player?.playbackState == Player.STATE_BUFFERING)) {
            stop()
            return
        }
        if (song.uri.isBlank()) {
            onError()
            return
        }
        onBeforePlay()
        val clipStart = startMs.coerceAtLeast(0L)
        val rawEnd = if (endMs > clipStart + 400L) endMs + 350L else clipStart + 6_000L
        val clipEnd = if (song.duration > 0L) rawEnd.coerceAtMost(song.duration) else rawEnd
        val safeEnd = if (clipEnd > clipStart + 250L) clipEnd else C.TIME_END_OF_SOURCE

        val exo = ensurePlayer()
        val mediaItem = MediaItem.Builder()
            .setUri(song.uri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(clipStart)
                    .setEndPositionMs(safeEnd)
                    .build(),
            )
            .build()
        activeBookmarkId = bookmarkId
        exo.stop()
        exo.setMediaItem(mediaItem)
        exo.prepare()
        exo.play()
    }

    fun stop() {
        player?.stop()
        player?.clearMediaItems()
        activeBookmarkId = null
        isPlaying = false
    }

    fun release() {
        player?.let {
            it.removeListener(listener)
            it.release()
        }
        player = null
        activeBookmarkId = null
        isPlaying = false
    }
}
