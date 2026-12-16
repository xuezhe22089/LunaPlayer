package btm.m.auraplayer.data

data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long = 0,
    val artistId: Long = 0,
    val duration: Long = 0,
    val uri: String,
    val artwork: String = "",
    val relativePath: String = "",
    val added: Long = 0,
    val track: Int = 0,
    val cloud: Boolean = false,
    val volume: String = "external_primary",
    val year: Int = 0,
    val modified: Long = 0,
    val composer: String = "",
    val albumArtist: String = "",
    val artists: List<SongArtist> = emptyList(),
    val playCount: Int = 0,
    val provider: String = "",
    val fileName: String = "",
    val vip: Boolean = false,
    val albumRemoteId: String = "",
    val lxPlatform: String = "",
    val lxRemoteId: String = "",
) { val key: String get() = when { !cloud -> "local:$uri"; provider.isEmpty() -> "cloud:$id"; else -> "cloud:$provider:$id" } }

data class MusicCollection(val key: String, val title: String, val subtitle: String, val songs: List<Song>, val artwork: String = "")
data class LocalPlaylist(
    val id: String,
    val name: String,
    val songKeys: List<String>,
    /** 自定义封面，存的是私有目录里的文件路径；为空时回退到歌单第一首的封面。 */
    val artwork: String = "",
)
data class MusicDirectory(val title: String, val collections: List<MusicCollection>, val artists: Boolean = false)

data class CloudPlaylist(val id: Long, val name: String, val count: Int, val artwork: String, val specialType: Int = 0, val creatorId: Long = 0, val provider: String = "", val sourceType: Int = 0)
data class CloudAccount(val userId: Long, val nickname: String, val avatar: String)
data class CloudVipInfo(
    val label: String = "",
    val level: Int = 0,
    val tier: String = "",
    val active: Boolean = false,
)
data class CloudPurchasedAlbum(
    val id: Long,
    val title: String,
    val artist: String,
    val artwork: String,
    val artistId: Long = 0L,
    val boughtTime: Long = 0L,
    val amount: Int = 1,
    val trackCount: Int = 0,
    val provider: String = "",
    val remoteId: String = "",
) {
    fun toCatalogAlbum(): CatalogAlbum = CatalogAlbum(
        id = id,
        title = title,
        artwork = artwork,
        artistId = artistId,
        artist = artist,
        published = boughtTime,
        count = trackCount,
        provider = provider,
        remoteId = remoteId,
    )
}
data class CloudFollow(val userId: Long, val nickname: String, val avatar: String, val signature: String)

/** Server supplied NetEase home recommendation item; never backed by the user's playlists. */
data class CloudHomeItem(
    val id: Long,
    val title: String,
    val subtitle: String = "",
    val artwork: String = "",
    val kind: String = "playlist",
    val sourceId: Long = id,
    val section: String = "",
    val actionType: String = "",
    val actionId: Long = id,
)

internal val SCAN_MINIMUM_SECONDS_RANGE = 0..120

/** Paths are MediaStore RELATIVE_PATH values, including a final slash. */
object LibraryFilter {
    fun normalize(path: String): String = path.replace('\\', '/').trim('/').let { if (it.isEmpty()) "" else "$it/" }
    fun acceptsDuration(duration: Long, enabled: Boolean, minimumSeconds: Int): Boolean =
        !enabled || duration >= minimumSeconds.coerceIn(SCAN_MINIMUM_SECONDS_RANGE) * 1000L

    fun accepts(path: String, duration: Long, white: Boolean, blocked: Set<String>, filterDuration: Boolean, minimumSeconds: Int, volume: String = "external_primary"): Boolean {
        val normalized = normalize(path)
        if (!acceptsDuration(duration, filterDuration, minimumSeconds)) return false
        if (white) return normalized.startsWith("Music/", ignoreCase = true)
        return blocked.none { entry ->
            val targetVolume = entry.substringBefore(':', "")
            val targetPath = normalize(if (':' in entry) entry.substringAfter(':') else entry)
            (targetVolume.isEmpty() || targetVolume.equals(volume, ignoreCase = true)) &&
                targetPath.isNotEmpty() && normalized.startsWith(targetPath, ignoreCase = true)
        }
    }
}


enum class SearchCategory(val apiType: Int) { ALL(0), SONG(1), ALBUM(10), ARTIST(100), LYRICS(1006), VOICE(2000), BLOG(1009) }
data class MusicSearchRequest(val query: String = "", val cloud: Boolean = false, val category: SearchCategory = SearchCategory.ALL,
                              val source: String = "netease", val revision: Int = 0)
data class MusicSearchHit(val id: Long, val kind: SearchCategory, val title: String, val subtitle: String,
                          val artwork: String = "", val song: Song? = null, val artistId: Long = 0, val cloud: Boolean = true) {
    val key: String get() = "${if (cloud) "cloud" else "local:${song?.volume.orEmpty()}"}:${kind.name}:$id"
}

internal fun searchPreviews(pages: List<CloudPage<MusicSearchHit>>): CloudPage<MusicSearchHit> {
    val songKeys = mutableSetOf<String>()
    val hits = pages.flatMap { page ->
        page.items.asSequence().filter { hit ->
            when (hit.kind) {
                SearchCategory.SONG, SearchCategory.LYRICS -> hit.song?.key?.let(songKeys::add) ?: true
                else -> true
            }
        }.take(6).toList()
    }
    return CloudPage(hits, 0, false)
}
