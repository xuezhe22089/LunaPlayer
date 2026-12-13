// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

/** All section membership comes from the visible MediaStore library and actual playback history. */
data class HomeLibrary(
    val history: List<Song> = emptyList(),
    val added: List<Song> = emptyList(),
    val mostPlayed: List<Song> = emptyList(),
    val favorites: List<Song> = emptyList(),
    val suggestionPool: List<Song> = emptyList(),
    val topArtists: List<MusicCollection> = emptyList(),
    val topAlbums: List<MusicCollection> = emptyList(),
    val recentArtists: List<MusicCollection> = emptyList(),
    val recentAlbums: List<MusicCollection> = emptyList(),
) {
    companion object {
        fun from(
            songs: List<Song>,
            favorites: Set<String>,
            lastPlayed: Map<String, Long>,
            counts: Map<String, Int>,
            addedCutoffSeconds: Long,
            playedCutoffMillis: Long,
        ): HomeLibrary {
            val activity = songs.map { song ->
                TrackActivity(song, lastPlayed[song.key] ?: 0L, counts[song.key] ?: 0)
            }
            val recent = activity.asSequence().filter { it.lastPlayed > 0L }
                .sortedByDescending { it.lastPlayed }.map { it.song }.toList()
            val added = songs.asSequence().filter { it.added > addedCutoffSeconds }
                .sortedByDescending { it.added }.toList()
            val frequent = activity.asSequence().filter { it.playCount > 0 }
                .sortedByDescending { it.playCount }.take(100).map { it.song }.toList()
            val albums = songs.groupBy(::albumKey)
            val artists = songs.groupBy(::artistKey)

            return HomeLibrary(
                history = recent,
                added = added,
                mostPlayed = frequent,
                favorites = songs.filter { it.key in favorites },
                suggestionPool = activity.asSequence().filter { it.lastPlayed < playedCutoffMillis }
                    .map { it.song }.toList(),
                topArtists = artistCollections(frequent, artists),
                topAlbums = albumCollections(frequent, albums),
                recentArtists = artistCollections(added, artists),
                recentAlbums = albumCollections(added, albums),
            )
        }

        // IDs from MediaStore are only unique within their volume.
        private fun albumKey(song: Song) = "album:${song.volume}:${song.albumId}"
        private fun artistKey(song: Song) = "artist:${song.volume}:${song.artistId}"

        private fun albumCollections(ranked: List<Song>, albums: Map<String, List<Song>>) =
            ranked.distinctBy(::albumKey).map { representative ->
                val key = albumKey(representative)
                MusicCollection(key, representative.album, representative.artist,
                    albums.getValue(key).sortedBy { it.track }, representative.artwork)
            }

        private fun artistCollections(ranked: List<Song>, artists: Map<String, List<Song>>) =
            ranked.distinctBy(::artistKey).map { representative ->
                val key = artistKey(representative)
                MusicCollection(key, representative.artist, "", artists.getValue(key), representative.artwork)
            }
    }

    private data class TrackActivity(val song: Song, val lastPlayed: Long, val playCount: Int)
}
