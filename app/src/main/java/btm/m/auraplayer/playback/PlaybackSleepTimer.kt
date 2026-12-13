package btm.m.auraplayer.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

internal enum class SleepTimerEnd { ALBUM, QUEUE }

@UnstableApi
internal class PlaybackSleepTimer(private val player: ExoPlayer) : Player.Listener {
    var end: SleepTimerEnd? = null
        private set
    private var album: AlbumKey? = null
    private var startWindow: Any? = null
    private var queueWindows = emptySet<Any>()
    private val window = Timeline.Window()
    private var restoreSingleRepeat = false
    private var originalShuffle = false

    val repeatModeToSave: Int
        get() = if (restoreSingleRepeat) Player.REPEAT_MODE_ONE else player.repeatMode

    init {
        player.addListener(this)
    }

    fun start(target: SleepTimerEnd): Boolean {
        val current = player.currentMediaItem ?: return false
        val timeline = player.currentTimeline
        if (timeline.isEmpty || player.playbackState == Player.STATE_ENDED) return false
        album = current.albumKey()
        startWindow = timeline.getWindow(player.currentMediaItemIndex, window).uid
        if (target == SleepTimerEnd.QUEUE) {
            // Window UIDs distinguish duplicate tracks and survive queue moves and appends.
            queueWindows = (0 until timeline.windowCount).mapTo(HashSet()) { timeline.getWindow(it, window).uid }
        } else {
            queueWindows = emptySet()
        }
        end = target
        if (player.repeatMode == Player.REPEAT_MODE_ONE) {
            restoreSingleRepeat = true
            originalShuffle = player.shuffleModeEnabled
            player.repeatMode = Player.REPEAT_MODE_ALL
        }
        updateBoundary()
        return true
    }

    fun cancel() {
        end = null
        album = null
        startWindow = null
        queueWindows = emptySet()
        player.setPauseAtEndOfMediaItems(false)
        if (restoreSingleRepeat) {
            restoreSingleRepeat = false
            if (player.repeatMode == Player.REPEAT_MODE_ALL && player.shuffleModeEnabled == originalShuffle) {
                player.repeatMode = Player.REPEAT_MODE_ONE
            }
        }
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (end != null && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM) cancel()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (end == null) return
        if (player.playbackState == Player.STATE_ENDED) {
            cancel()
        } else if (events.containsAny(
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_REPEAT_MODE_CHANGED,
                Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
            )) {
            if (player.repeatMode != Player.REPEAT_MODE_ALL || player.shuffleModeEnabled != originalShuffle) {
                restoreSingleRepeat = false
            }
            updateBoundary()
        }
    }

    private fun updateBoundary() {
        val target = end ?: return
        val timeline = player.currentTimeline
        val current = player.currentMediaItemIndex
        if (current !in 0 until timeline.windowCount || !matches(timeline, current, target)) {
            cancel()
            return
        }
        // Follow the player's shuffle order through the end of this pass, before a repeat wrap.
        val next = timeline.getNextWindowIndex(current, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled)
        player.setPauseAtEndOfMediaItems(
            player.repeatMode == Player.REPEAT_MODE_ONE || next == C.INDEX_UNSET || !matches(timeline, next, target),
        )
    }

    private fun matches(timeline: Timeline, index: Int, target: SleepTimerEnd): Boolean {
        val item = timeline.getWindow(index, window)
        return when (target) {
            SleepTimerEnd.ALBUM -> album?.let { item.mediaItem.albumKey() == it } ?: (item.uid == startWindow)
            SleepTimerEnd.QUEUE -> item.uid in queueWindows
        }
    }

    private data class AlbumKey(val source: String, val id: String)

    private fun MediaItem.albumKey(): AlbumKey? {
        val source = when {
            mediaId.startsWith("cloud:qq:") -> "qq"
            mediaId.startsWith("cloud:") -> "netease"
            else -> "local"
        }
        val extras = mediaMetadata.extras
        extras?.getLong("albumId")?.takeIf { it > 0 }?.let { return AlbumKey(source, "id:$it") }
        extras?.getString("albumRemoteId")?.takeIf(String::isNotBlank)?.let { return AlbumKey(source, "remote:$it") }
        val title = mediaMetadata.albumTitle?.toString()?.trim()?.takeIf(String::isNotBlank) ?: return null
        val artist = mediaMetadata.albumArtist ?: mediaMetadata.artist
        return AlbumKey(source, "title:${title.lowercase()}:${artist?.toString()?.trim()?.lowercase().orEmpty()}")
    }
}
