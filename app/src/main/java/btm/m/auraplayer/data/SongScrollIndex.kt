package btm.m.auraplayer.data

import android.icu.text.Transliterator
import java.text.Normalizer
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

internal data class SongScrollSection(
    val label: String,
    val firstSongIndex: Int,
    val count: Int,
    val fraction: Float,
)

internal data class SongScrollIndex(
    val sort: SongSort,
    val labels: List<String>,
    val sections: List<SongScrollSection>,
) {
    fun labelAt(songIndex: Int): String = labels.getOrElse(songIndex) { "#" }

    companion object {
        val Empty = SongScrollIndex(SongSort.DEFAULT, emptyList(), emptyList())
    }
}

private val hanToLatinTransliterator: Transliterator? by lazy {
    runCatching { Transliterator.getInstance("Han-Latin; Latin-ASCII") }.getOrNull()
}

private val hanInitialCache = ConcurrentHashMap<Int, String>()

private val leadingDecorChars = setOf(
    '《', '》', '「', '」', '『', '』', '【', '】', '（', '）',
    '(', ')', '[', ']', '{', '}', '"', '\'', '“', '”', '‘', '’',
    '·', '•', '-', '_', '—', '~', '～',
)

internal fun extractSectionInitial(raw: String?): String {
    if (raw.isNullOrBlank()) return "#"
    val trimmed = raw.trim()
    var index = 0
    while (index < trimmed.length) {
        val cp = trimmed.codePointAt(index)
        val ch = trimmed[index]
        if (!Character.isWhitespace(cp) && ch !in leadingDecorChars) {
            break
        }
        index += Character.charCount(cp)
    }
    if (index >= trimmed.length) return "#"

    val cp = trimmed.codePointAt(index)
    if (cp in 'a'.code..'z'.code) return (cp - 32).toChar().toString()
    if (cp in 'A'.code..'Z'.code) return cp.toChar().toString()
    if (cp in '0'.code..'9'.code) return "#"

    val firstStr = String(Character.toChars(cp))

    // Han characters -> Pinyin initial via Android ICU Transliterator (API 24+)
    if (Character.UnicodeScript.of(cp) == Character.UnicodeScript.HAN) {
        return hanInitialCache.getOrPut(cp) {
            val transliterated = runCatching {
                hanToLatinTransliterator?.transliterate(firstStr)
            }.getOrNull().orEmpty()
            val asciiLetter = transliterated.firstOrNull { it in 'a'..'z' || it in 'A'..'Z' }
            asciiLetter?.uppercaseChar()?.toString() ?: firstStr
        }
    }

    // Accented Latin characters (e.g. É, Ü, Ñ) -> base ASCII letter
    val decomposed = Normalizer.normalize(firstStr, Normalizer.Form.NFD)
    val baseAscii = decomposed.firstOrNull { it in 'a'..'z' || it in 'A'..'Z' }
    if (baseAscii != null) return baseAscii.uppercaseChar().toString()

    // Other scripts (Japanese Kana, Korean Hangul, Cyrillic, Greek, etc.)
    if (Character.isLetter(cp)) {
        return firstStr.uppercase(Locale.getDefault())
    }
    return "#"
}

internal fun formatScrollDurationLabel(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00"
    val totalSeconds = durationMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
    }
}

private fun formatEpochSecondsYearMonth(epochSeconds: Long, calendar: Calendar): String {
    if (epochSeconds <= 0L) return "—"
    calendar.timeInMillis = epochSeconds * 1000L
    val year = calendar.get(Calendar.YEAR)
    val month = calendar.get(Calendar.MONTH) + 1
    return String.format(Locale.ROOT, "%04d/%02d", year, month)
}

internal fun songSectionLabel(song: Song, sort: SongSort, calendar: Calendar = Calendar.getInstance()): String = when (sort) {
    SongSort.DEFAULT, SongSort.TITLE_ASC, SongSort.TITLE_DESC -> extractSectionInitial(song.title)
    SongSort.ARTIST -> extractSectionInitial(song.artist)
    SongSort.ALBUM -> extractSectionInitial(song.album)
    SongSort.COMPOSER -> extractSectionInitial(song.composer)
    SongSort.ALBUM_ARTIST -> extractSectionInitial(song.albumArtist.ifBlank { song.artist })
    SongSort.YEAR -> if (song.year > 0) song.year.toString() else "—"
    SongSort.DATE_ADDED -> formatEpochSecondsYearMonth(song.added, calendar)
    SongSort.DATE_MODIFIED -> formatEpochSecondsYearMonth(song.modified, calendar)
    SongSort.DURATION -> formatScrollDurationLabel(song.duration)
}

internal fun songSectionSubtitle(song: Song, sort: SongSort): String = when (sort) {
    SongSort.ARTIST -> song.artist.ifBlank { song.title }
    SongSort.ALBUM -> song.album.ifBlank { song.title }
    SongSort.COMPOSER -> song.composer.ifBlank { song.title }
    SongSort.ALBUM_ARTIST -> song.albumArtist.ifBlank { song.artist.ifBlank { song.title } }
    SongSort.DEFAULT,
    SongSort.TITLE_ASC,
    SongSort.TITLE_DESC,
    SongSort.YEAR,
    SongSort.DATE_ADDED,
    SongSort.DATE_MODIFIED,
    SongSort.DURATION,
    -> song.title
}

internal fun buildSongScrollIndex(songs: List<Song>, sort: SongSort): SongScrollIndex {
    if (songs.isEmpty()) return SongScrollIndex(sort, emptyList(), emptyList())
    val calendar = Calendar.getInstance()
    val labels = ArrayList<String>(songs.size)
    val sections = ArrayList<SongScrollSection>()
    val maxIndex = (songs.size - 1).coerceAtLeast(1)

    var currentLabel = ""
    var currentStart = 0
    var currentCount = 0

    for (i in songs.indices) {
        val label = songSectionLabel(songs[i], sort, calendar)
        labels.add(label)
        if (i == 0) {
            currentLabel = label
            currentStart = 0
            currentCount = 1
        } else if (label == currentLabel) {
            currentCount++
        } else {
            sections.add(
                SongScrollSection(
                    label = currentLabel,
                    firstSongIndex = currentStart,
                    count = currentCount,
                    fraction = currentStart.toFloat() / maxIndex.toFloat(),
                ),
            )
            currentLabel = label
            currentStart = i
            currentCount = 1
        }
    }
    sections.add(
        SongScrollSection(
            label = currentLabel,
            firstSongIndex = currentStart,
            count = currentCount,
            fraction = currentStart.toFloat() / maxIndex.toFloat(),
        ),
    )

    return SongScrollIndex(
        sort = sort,
        labels = labels,
        sections = sections,
    )
}
