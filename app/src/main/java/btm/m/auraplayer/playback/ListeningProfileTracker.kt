// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.playback

import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.data.ListeningSource

/**
 * Tracks actual listening time for all playback sources (Local, NetEase, QQ Music) inside
 * [PlaybackService] and persists qualified plays into [AuraApplication.listeningProfileStore].
 */
internal class ListeningProfileTracker(
    private val app: AuraApplication,
) {
    private data class ActiveTrack(
        val source: ListeningSource,
        val songKey: String,
        val songId: Long,
        val title: String,
        val artist: String,
        val album: String,
        val albumId: Long,
        val artistId: Long,
        val albumRemoteId: String,
        val artwork: String,
        val uri: String,
        var durationMs: Long,
        var accumulatedPlayMs: Long = 0L,
        var playingSinceElapsedMs: Long = 0L,
        var recorded: Boolean = false,
    )

    private var active: ActiveTrack? = null

    fun syncInitial(player: Player) {
        active = extractTrack(player.currentMediaItem, player.duration, player.isPlaying)
    }

    fun onAutoTransition(player: Player) {
        flushCurrent(completed = true)
        active = extractTrack(player.currentMediaItem, player.duration, player.isPlaying)
    }

    fun onMediaItemTransition(player: Player) {
        val nextKey = resolveSongKey(player.currentMediaItem)
        val current = active
        if (current != null && current.songKey == nextKey && !current.recorded) {
            updatePlayingState(player)
            return
        }
        flushCurrent(completed = false)
        active = extractTrack(player.currentMediaItem, player.duration, player.isPlaying)
    }

    fun onPlaybackStateChanged(player: Player) {
        if (player.playbackState == Player.STATE_ENDED) {
            flushCurrent(completed = true)
        } else {
            updatePlayingState(player)
        }
    }

    fun onTick(player: Player) {
        val current = active
        val itemKey = resolveSongKey(player.currentMediaItem)
        if (current == null && !itemKey.isNullOrBlank()) {
            active = extractTrack(player.currentMediaItem, player.duration, player.isPlaying)
            return
        }
        if (current != null && current.songKey != itemKey) {
            flushCurrent(completed = false)
            active = extractTrack(player.currentMediaItem, player.duration, player.isPlaying)
            return
        }
        updatePlayingState(player)
    }

    fun flushOnStop() {
        flushCurrent(completed = false)
    }

    private fun updatePlayingState(player: Player) {
        val session = active ?: return
        if (player.duration > 0L && session.durationMs <= 0L) {
            session.durationMs = player.duration
        }
        val now = SystemClock.elapsedRealtime()
        if (player.isPlaying) {
            if (session.playingSinceElapsedMs == 0L) {
                session.playingSinceElapsedMs = now
            }
        } else if (session.playingSinceElapsedMs > 0L) {
            session.accumulatedPlayMs += (now - session.playingSinceElapsedMs).coerceAtLeast(0L)
            session.playingSinceElapsedMs = 0L
        }
    }

    private fun flushCurrent(completed: Boolean) {
        val session = active ?: return
        if (session.recorded) return
        val now = SystemClock.elapsedRealtime()
        if (session.playingSinceElapsedMs > 0L) {
            session.accumulatedPlayMs += (now - session.playingSinceElapsedMs).coerceAtLeast(0L)
            session.playingSinceElapsedMs = 0L
        }
        val rawPlayedSec = (session.accumulatedPlayMs / 1000L).toInt()
        val totalSec = (session.durationMs / 1000L).toInt().coerceAtLeast(0)
        val playedSec = if (totalSec > 0) rawPlayedSec.coerceAtMost(totalSec) else rawPlayedSec
        if (!NeteaseScrobbleTracker.isQualifiedListen(playedSec, totalSec, completed)) return

        session.recorded = true
        val effectiveTotalSec = totalSec.coerceAtLeast(playedSec)
        app.listeningProfileStore.record(
            source = session.source,
            songKey = session.songKey,
            songId = session.songId,
            title = session.title,
            artist = session.artist,
            album = session.album,
            albumId = session.albumId,
            artistId = session.artistId,
            albumRemoteId = session.albumRemoteId,
            artwork = session.artwork,
            uri = session.uri,
            durationSec = effectiveTotalSec,
            playedSec = playedSec,
            timestampMs = System.currentTimeMillis(),
        )
    }

    private fun resolveSongKey(item: MediaItem?): String? {
        if (item == null) return null
        val key = item.mediaId.ifBlank { item.localConfiguration?.uri?.toString().orEmpty() }
        return key.takeIf { it.isNotBlank() }
    }

    private fun extractTrack(item: MediaItem?, playerDurationMs: Long, isPlaying: Boolean): ActiveTrack? {
        val songKey = resolveSongKey(item) ?: return null
        val uri = item?.localConfiguration?.uri
        val uriString = uri?.toString().orEmpty()
        val source = when {
            uri?.scheme == "aura" && uri.host == "netease" -> ListeningSource.NETEASE
            uri?.scheme == "aura" && uri.host == "qqmusic" -> ListeningSource.QQ
            songKey.startsWith("cloud:qq:") -> ListeningSource.QQ
            songKey.startsWith("cloud:") -> ListeningSource.NETEASE
            else -> ListeningSource.LOCAL
        }
        val md = item?.mediaMetadata ?: return null
        val extras = md.extras
        val songId = when (source) {
            ListeningSource.NETEASE -> uri?.lastPathSegment?.toLongOrNull()
                ?: songKey.removePrefix("cloud:").toLongOrNull()
                ?: 0L
            ListeningSource.QQ -> songKey.removePrefix("cloud:qq:").toLongOrNull() ?: 0L
            ListeningSource.LOCAL -> extras?.getLong("songId")
                ?: uri?.lastPathSegment?.toLongOrNull()
                ?: 0L
        }
        val durationMs = (md.durationMs ?: 0L).takeIf { it > 0L } ?: playerDurationMs.coerceAtLeast(0L)
        return ActiveTrack(
            source = source,
            songKey = songKey,
            songId = songId,
            title = md.title?.toString().orEmpty(),
            artist = md.artist?.toString().orEmpty(),
            album = md.albumTitle?.toString().orEmpty(),
            albumId = extras?.getLong("albumId") ?: 0L,
            artistId = extras?.getLong("artistId") ?: 0L,
            albumRemoteId = extras?.getString("albumRemoteId").orEmpty(),
            artwork = md.artworkUri?.toString().orEmpty(),
            uri = uriString,
            durationMs = durationMs,
            playingSinceElapsedMs = if (isPlaying) SystemClock.elapsedRealtime() else 0L,
        )
    }
}
