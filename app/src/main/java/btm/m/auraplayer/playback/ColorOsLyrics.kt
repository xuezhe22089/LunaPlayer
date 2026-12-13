// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.playback

import android.os.Bundle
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

    fun extras(base: Bundle?, lyricInfo: String?, lineLrc: String?): Bundle =
        Bundle(base ?: Bundle()).apply {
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
