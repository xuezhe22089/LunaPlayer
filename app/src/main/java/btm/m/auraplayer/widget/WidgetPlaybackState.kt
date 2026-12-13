// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.widget

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.playback.PlaybackService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale

internal data class WidgetTrackInfo(
    val queueIndex: Int,
    val title: String,
    val artist: String,
    val artworkUri: String,
    val songKey: String = "",
    val durationMs: Long = 0L,
    val qualityLabel: String = "",
)

internal data class WidgetPlaybackSnapshot(
    val current: WidgetTrackInfo?,
    val isPlaying: Boolean,
    val upcoming: List<WidgetTrackInfo>,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isFavorite: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_ALL,
    val shuffleEnabled: Boolean = false,
    val qualityLabel: String = "",
) {
    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

internal fun formatWidgetDuration(ms: Long): String {
    val totalSeconds = (ms.coerceAtLeast(0L) / 1000L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

internal object WidgetPlaybackState {
    suspend fun readSnapshot(context: Context): WidgetPlaybackSnapshot {
        val liveService = PlaybackService.activeInstance
        if (liveService != null) {
            val live = withContext(Dispatchers.Main.immediate) {
                PlaybackService.activeInstance?.currentWidgetSnapshot()
            }
            if (live != null) return live
        }
        return readPersistedSnapshot(context)
    }

    internal fun fromLivePlayer(
        context: Context,
        player: Player,
        playRequested: Boolean,
    ): WidgetPlaybackSnapshot {
        val count = player.mediaItemCount
        val currentIdx = player.currentMediaItemIndex
        val currentItem = player.currentMediaItem
        if (count <= 0 || currentItem == null || currentIdx !in 0 until count) {
            return WidgetPlaybackSnapshot(current = null, isPlaying = false, upcoming = emptyList())
        }
        val current = trackFromMediaItem(currentIdx, currentItem)
        val upcomingIndices = resolveTimelineUpcomingIndices(player, limit = 2)
        val upcoming = upcomingIndices.mapNotNull { idx ->
            if (idx in 0 until count) trackFromMediaItem(idx, player.getMediaItemAt(idx)) else null
        }
        val playing = playRequested && player.playbackState != Player.STATE_ENDED
        val duration = player.duration.takeIf { it > 0L } ?: current.durationMs.coerceAtLeast(0L)
        val position = player.currentPosition.coerceIn(0L, duration.coerceAtLeast(0L))
        val favorites = readFavorites(context)
        val isFav = current.songKey.isNotBlank() && current.songKey in favorites
        val quality = resolveQualityLabel(context, currentItem, current.qualityLabel)
        return WidgetPlaybackSnapshot(
            current = current.copy(durationMs = duration, qualityLabel = quality),
            isPlaying = playing,
            upcoming = upcoming,
            positionMs = position,
            durationMs = duration,
            isFavorite = isFav,
            repeatMode = player.repeatMode,
            shuffleEnabled = player.shuffleModeEnabled,
            qualityLabel = quality,
        )
    }

    internal fun readPersistedSnapshot(context: Context): WidgetPlaybackSnapshot {
        val prefs = context.getSharedPreferences("aura.playback.queue", Context.MODE_PRIVATE)
        val count = prefs.getInt("count", 0)
        if (count <= 0) {
            return WidgetPlaybackSnapshot(current = null, isPlaying = false, upcoming = emptyList())
        }
        val index = prefs.getInt("index", 0).coerceIn(0, count - 1)
        val repeatMode = prefs.getInt("repeatMode", Player.REPEAT_MODE_ALL)
            .coerceIn(Player.REPEAT_MODE_OFF, Player.REPEAT_MODE_ALL)
        val shuffleEnabled = prefs.getBoolean("shuffle", false)
        val current = readPersistedTrack(prefs, index) ?: return WidgetPlaybackSnapshot(
            current = null,
            isPlaying = false,
            upcoming = emptyList(),
        )
        val upcoming = resolveSequentialUpcomingIndices(index, count, repeatMode, limit = 2)
            .mapNotNull { idx -> readPersistedTrack(prefs, idx) }
        val favorites = readFavorites(context)
        val isFav = current.songKey.isNotBlank() && current.songKey in favorites
        val position = prefs.getLong("position", 0L).coerceAtLeast(0L)
        val duration = current.durationMs.coerceAtLeast(0L)
        return WidgetPlaybackSnapshot(
            current = current,
            isPlaying = false,
            upcoming = upcoming,
            positionMs = if (duration > 0L) position.coerceIn(0L, duration) else position,
            durationMs = duration,
            isFavorite = isFav,
            repeatMode = repeatMode,
            shuffleEnabled = shuffleEnabled,
            qualityLabel = current.qualityLabel,
        )
    }

    private fun readFavorites(context: Context): Set<String> {
        val app = context.applicationContext as? AuraApplication
        if (app != null) {
            return runCatching { app.history.favorites() }.getOrElse { emptySet() }
        }
        return context.getSharedPreferences("aura.library", Context.MODE_PRIVATE)
            .getStringSet("favorites", emptySet())
            ?.toSet()
            ?: emptySet()
    }

    private fun resolveQualityLabel(context: Context, item: MediaItem, fallback: String): String {
        val uriStr = item.localConfiguration?.uri?.toString().orEmpty().lowercase(Locale.US)
        val mediaId = item.mediaId.lowercase(Locale.US)
        val isCloud = mediaId.startsWith("cloud:")
        if (isCloud) {
            val prefs = context.getSharedPreferences("aura.settings", Context.MODE_PRIVATE)
            val rawQuality = if (mediaId.startsWith("cloud:qq:")) {
                prefs.getString("qqStreamQuality", null) ?: prefs.getString("streamQuality", null)
            } else {
                prefs.getString("streamQuality", null)
            }.orEmpty().lowercase(Locale.US)
            return when {
                "hires" in rawQuality || "jymaster" in rawQuality || "jyeffect" in rawQuality -> "Hi-Res"
                "lossless" in rawQuality || "flac" in rawQuality || "sq" in rawQuality -> "SQ"
                "exhigh" in rawQuality || "hq" in rawQuality || "high" in rawQuality -> "HQ"
                else -> fallback.ifBlank { "HQ" }
            }
        }
        return when {
            uriStr.endsWith(".dsf") || uriStr.endsWith(".dff") -> "DSD"
            uriStr.endsWith(".flac") || uriStr.endsWith(".wav") || uriStr.endsWith(".alac") || uriStr.endsWith(".ape") -> "SQ"
            else -> fallback
        }
    }

    private fun readPersistedTrack(prefs: android.content.SharedPreferences, index: Int): WidgetTrackInfo? {
        val raw = prefs.getString("item.$index", null) ?: return null
        return runCatching {
            val obj = JSONObject(raw)
            val id = obj.optString("id").ifBlank { "" }
            val uri = obj.optString("uri").ifBlank { "" }
            val songKey = id.ifBlank { if (uri.isNotBlank()) "local:$uri" else "" }
            val quality = when {
                uri.lowercase(Locale.US).endsWith(".flac") ||
                    uri.lowercase(Locale.US).endsWith(".wav") ||
                    uri.lowercase(Locale.US).endsWith(".alac") -> "SQ"
                id.startsWith("cloud:") -> "HQ"
                else -> ""
            }
            WidgetTrackInfo(
                queueIndex = index,
                title = obj.optString("title").ifBlank { "" },
                artist = obj.optString("artist").ifBlank { "" },
                artworkUri = obj.optString("artwork").ifBlank { "" },
                songKey = songKey,
                durationMs = obj.optLong("duration", 0L).coerceAtLeast(0L),
                qualityLabel = quality,
            )
        }.getOrNull()
    }

    private fun trackFromMediaItem(index: Int, item: MediaItem): WidgetTrackInfo {
        val md = item.mediaMetadata
        val mediaId = item.mediaId
        return WidgetTrackInfo(
            queueIndex = index,
            title = md.title?.toString().orEmpty(),
            artist = md.artist?.toString().orEmpty(),
            artworkUri = md.artworkUri?.toString().orEmpty(),
            songKey = mediaId,
            durationMs = (md.durationMs ?: 0L).coerceAtLeast(0L),
        )
    }
}
