package btm.m.auraplayer.data

internal fun localMusicSearch(
    songs: List<Song>,
    request: MusicSearchRequest,
    config: SearchSettingsConfig = SearchSettingsConfig(),
    matchLyrics: (Song, (String) -> Boolean) -> String? = { _, _ -> null },
): CloudPage<MusicSearchHit> {
    val rawQuery = request.query.trim()
    if (rawQuery.isEmpty()) return CloudPage(emptyList(), 0, false)
    val ignoreCase = config.ignoreCase
    val tokens = if (config.multiKeyword) {
        rawQuery.split(Regex("\\s+")).filter { it.isNotEmpty() }
    } else {
        listOf(rawQuery)
    }
    val activeFields = config.localFields.ifEmpty { LocalSearchField.DEFAULT_SET }
    fun matchesText(text: String): Boolean = tokens.all { token -> text.contains(token, ignoreCase = ignoreCase) }
    fun songHaystack(song: Song): String = buildString {
        if (LocalSearchField.TITLE in activeFields) { append(song.title); append(' ') }
        if (LocalSearchField.ARTIST in activeFields) {
            append(song.artist); append(' ')
            if (song.albumArtist.isNotBlank()) { append(song.albumArtist); append(' ') }
        }
        if (LocalSearchField.ALBUM in activeFields) { append(song.album); append(' ') }
        if (LocalSearchField.FILENAME in activeFields) {
            if (song.fileName.isNotBlank()) { append(song.fileName); append(' ') }
            if (song.relativePath.isNotBlank()) { append(song.relativePath); append(' ') }
        }
    }

    val hits = mutableListOf<MusicSearchHit>()
    if (request.category in listOf(SearchCategory.ALL, SearchCategory.SONG)) {
        val matchedSongs = songs.filter { matchesText(songHaystack(it)) }
        val orderedSongs = if (config.prioritizeTitleMatch && LocalSearchField.TITLE in activeFields) {
            matchedSongs.sortedBy { song ->
                when {
                    song.title.equals(rawQuery, ignoreCase = ignoreCase) -> 0
                    song.title.startsWith(rawQuery, ignoreCase = ignoreCase) -> 1
                    tokens.all { song.title.contains(it, ignoreCase = ignoreCase) } -> 2
                    else -> 3
                }
            }
        } else {
            matchedSongs
        }
        hits += orderedSongs.map {
            MusicSearchHit(it.id, SearchCategory.SONG, it.title, "${it.artist} · ${it.album}", it.artwork, it, cloud = false)
        }
    }
    if (request.category in listOf(SearchCategory.ALL, SearchCategory.ALBUM)) {
        hits += songs.groupBy { "${it.volume}:${it.albumId}:${it.album}" }.values
            .filter { matchesText(it.first().album) }
            .map {
                val song = it.first()
                MusicSearchHit(song.albumId, SearchCategory.ALBUM, song.album, song.artist, song.artwork, song, cloud = false)
            }
    }
    if (request.category in listOf(SearchCategory.ALL, SearchCategory.ARTIST)) {
        hits += songs.groupBy { "${it.volume}:${it.artistId}:${it.artist}" }.values
            .filter { matchesText(it.first().artist) }
            .map {
                val song = it.first()
                MusicSearchHit(song.artistId, SearchCategory.ARTIST, song.artist, "", song.artwork, song, cloud = false)
            }
    }
    if (config.searchLyrics && request.category in listOf(SearchCategory.ALL, SearchCategory.LYRICS)) {
        val matchedSongKeys = hits.filter { it.kind == SearchCategory.SONG }.mapNotNullTo(mutableSetOf()) { it.song?.key }
        for (song in songs) {
            if (song.key in matchedSongKeys) continue
            val snippet = matchLyrics(song, ::matchesText) ?: continue
            val subtitle = listOf(song.artist, snippet).filter { it.isNotBlank() }.joinToString(" · ")
            hits += MusicSearchHit(song.id, SearchCategory.LYRICS, song.title, subtitle, song.artwork, song, cloud = false)
        }
    }
    return CloudPage(hits, hits.size, false)
}
