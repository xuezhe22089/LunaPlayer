// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.playback

import android.os.Bundle
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import btm.m.auraplayer.data.Song
import btm.m.auraplayer.lyrics.LyricLine
import org.json.JSONObject
import java.util.Locale

private const val COLOR_OS_LYRIC_INFO = "lyricInfo"
private const val COLOR_OS_MEDIA_CONFIG = "oplus.media.config"
private const val UCAR_LYRICS = "ucar.media.metadata.LYRICS_WHOLE"
private const val UCAR_LYRICS_STATUS = "ucar.media.metadata.LYRICS_STATUS"
private const val VIVO_LYRICS_EVENTS = "vivomusicmix.media.metadata.support_event"
private const val MAX_LYRIC_CHARS = 100_000

/** The real song title, kept next to a lyric title so the in-app UI can restore it. */
internal const val COLOR_OS_CANONICAL_TITLE = "aura.canonicalTitle"

/** Builds the JSON payload consumed by the ColorOS/OxygenOS lock-screen lyric surface. */
internal object ColorOsLyrics {
    fun payload(song: Song, lines: List<LyricLine>): String? {
        val usable = lines.asSequence()
            .filter { it.text.isNotBlank() }
            .sortedBy { it.start }
            .toList()
        if (usable.isEmpty()) return null
        val lyric = buildString {
            usable.forEach { line ->
                append('[').append(timestamp(line.start)).append(']')
                    .append(line.text.replace(Regex("[\\r\\n]+"), " ").trim())
                    .append('\n')
            }
        }
        val translation = usable.mapNotNull { line ->
            line.translation?.takeIf { it.isNotBlank() }?.let {
                "[${timestamp(line.start)}]${it.replace(Regex("[\\r\\n]+"), " ").trim()}\n"
            }
        }.takeIf { it.isNotEmpty() }?.joinToString("")
        val result = JSONObject()
            .put("songName", song.title)
            .put("artist", song.artist)
            .put("songId", song.key)
            .put("lyricType", 0)
            .put("lyric", lyric)
            .put("noLyric", false)
            .put("provider", "btm.m.auraplayer")
            .put("source", "btm.m.auraplayer")
            .apply { if (translation != null) put("translationLyric", translation) }
            .toString()
        return result.takeIf { it.length <= MAX_LYRIC_CHARS }
    }

    fun extras(
        base: Bundle?,
        lyricInfo: String?,
        lineLrc: String?,
        canonicalTitle: CharSequence? = null,
    ): Bundle =
        Bundle(base ?: Bundle()).apply {
            if (!canonicalTitle.isNullOrEmpty()) {
                putCharSequence(COLOR_OS_CANONICAL_TITLE, canonicalTitle)
            } else {
                remove(COLOR_OS_CANONICAL_TITLE)
            }
            if (lyricInfo == null) {
                remove(COLOR_OS_LYRIC_INFO)
                remove(COLOR_OS_MEDIA_CONFIG)
                remove(UCAR_LYRICS)
                remove(UCAR_LYRICS_STATUS)
                remove(VIVO_LYRICS_EVENTS)
            } else {
                putString(COLOR_OS_LYRIC_INFO, lyricInfo)
                putString(COLOR_OS_MEDIA_CONFIG, "1")
                putString(UCAR_LYRICS, lineLrc.orEmpty())
                putLong(UCAR_LYRICS_STATUS, 0L)
                putLong(VIVO_LYRICS_EVENTS, 0x1fL)
            }
        }

    private fun timestamp(milliseconds: Int): String {
        val time = milliseconds.coerceAtLeast(0)
        return String.format(
            Locale.US,
            "%02d:%02d.%03d",
            time / 60_000,
            (time / 1_000) % 60,
            time % 1_000,
        )
    }
}

/**
 * Media3 does not consider the contents of extras in MediaMetadata.equals(). This wrapper toggles
 * the presence of extras once before publishing a lyric-only change, forcing the platform session
 * bridge to deliver the new payload to SystemUI.
 */
@UnstableApi
internal class ColorOsLyricsPlayer(player: Player) : ForwardingSimpleBasePlayer(player) {
    private data class PublishedLyrics(
        val mediaId: String,
        val json: String?,
        val line: String?,
    )

    private var published: PublishedLyrics? = null
    private var omitExtras = false

    fun publish(mediaId: String?, lyricInfo: String?, line: String?) {
        val next = if (mediaId != null && (lyricInfo != null || line != null)) {
            PublishedLyrics(mediaId, lyricInfo, line)
        } else {
            null
        }
        val previous = published
        if (previous == next) return
        published = next
        // Title changes are visible to MediaMetadata.equals; only a payload-only change needs the
        // presence toggle that makes the platform session bridge notice the new extras.
        if (previous?.mediaId != next?.mediaId || previous?.json != next?.json) {
            omitExtras = true
            invalidateState()
            omitExtras = false
        }
        invalidateState()
    }

    override fun getState(): State {
        val state = super.getState()
        val currentItem: MediaItem = getPlayer().currentMediaItem ?: return state
        val current = published?.takeIf { it.mediaId == currentItem.mediaId }
        if (!omitExtras && current == null) return state
        val base = state.currentMetadata
        val canonicalTitle = currentItem.mediaMetadata.title
        val metadata = base.buildUpon()
            // The transient pass keeps the real title so a controller never caches a lyric line.
            .setTitle(if (omitExtras) canonicalTitle else current?.line ?: canonicalTitle)
            .setExtras(
                if (omitExtras) null
                else ColorOsLyrics.extras(
                    base.extras,
                    current?.json,
                    current?.json?.let(::lineLrcFromPayload),
                    canonicalTitle,
                ),
            )
            .build()
        return state.buildUpon().setPlaylist(state.timeline, state.currentTracks, metadata).build()
    }

    private fun lineLrcFromPayload(json: String): String = runCatching {
        JSONObject(json).optString("lyric")
    }.getOrDefault("")
}
