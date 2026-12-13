package btm.m.auraplayer.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Provider ids stored on [Song.provider] / [CloudPlaylist.provider]. */
const val PROVIDER_QQ = "qq"

/** True for NetEase-backed cloud songs (the original, default cloud provider). */
val Song.netease: Boolean get() = cloud && provider.isEmpty()
val Song.isQq: Boolean get() = cloud && provider == PROVIDER_QQ
val Song.isBodian: Boolean get() = cloud && provider == PROVIDER_BODIAN
fun Song.qqMid(): String = uri.substringAfter("aura://qqmusic/", "").substringBefore('?').trim('/')

internal data class QqChart(
    val playlist: CloudPlaylist,
    val period: String,
    val frequency: String = "",
    val tracks: List<NeteaseChartTrackPreview> = emptyList(),
    val accentHex: Long = 0xFF269C74,
)
internal data class QqChartGroup(val title: String, val charts: List<QqChart>)
internal data class QqCollectedPlaylist(val playlist: CloudPlaylist, val favorites: Long)

/**
 * Uses official QQ Music endpoints by default (via [OfficialQqClient]), or an optional
 * user-configured jsososo/QQMusicApi service (https://github.com/jsososo/QQMusicApi).
 */
class QqMusicApi(
    private val endpoint: () -> String,
    private val uin: () -> String,
    private val cookie: () -> String,
    private val client: OkHttpClient = CloudHttpClient.api,
    private val metadataCache: CloudMetadataCache? = null,
) {
    private val official = OfficialQqClient(cookie, uin, client)
    val usingCustomEndpoint: Boolean get() = endpoint().isNotBlank()
    val configured: Boolean get() = true

    private data class CachedQqUrl(
        val url: String,
        val info: btm.m.auraplayer.playback.StreamInfo,
        val expiresAtMs: Long,
    )

    companion object {
        internal fun parseTrackQualities(trackOrFile: JSONObject, intervalSec: Long = 0L): List<btm.m.auraplayer.playback.CloudQuality> {
            val file = trackOrFile.optJSONObject("file") ?: trackOrFile
            val durationSec = trackOrFile.optLong("interval", intervalSec).coerceAtLeast(0L)
            fun estBitrate(bytes: Long): Int =
                if (bytes > 0L && durationSec > 0L) ((bytes * 8L) / durationSec).toInt() else 0
            val size128 = file.optLong("size_128mp3", file.optLong("size_128", 0L))
            val size96aac = file.optLong("size_96aac", file.optLong("size_48aac", 0L))
            val size192ogg = file.optLong("size_192ogg", 0L)
            val size192aac = file.optLong("size_192aac", 0L)
            val size320 = file.optLong("size_320mp3", file.optLong("size_320", 0L))
            val sizeFlac = file.optLong("size_flac", 0L)
            val sizeApe = file.optLong("size_ape", 0L)
            val sizeHires = file.optLong("size_hires", 0L)
            val sizeNew = file.optJSONArray("size_new")
            val sizeMaster = sizeNew?.optLong(0, 0L) ?: 0L
            val sizeSpatial = sizeNew?.optLong(1, 0L) ?: 0L
            val sizeVivid = sizeNew?.optLong(2, 0L) ?: 0L
            return buildList {
                if (size128 > 0L) {
                    add(btm.m.auraplayer.playback.CloudQuality(
                        btm.m.auraplayer.playback.StreamQuality.STANDARD,
                        btm.m.auraplayer.playback.AudioDetails("MP3", 0, 0, 128_000),
                    ))
                } else if (size96aac > 0L) {
                    add(btm.m.auraplayer.playback.CloudQuality(
                        btm.m.auraplayer.playback.StreamQuality.STANDARD,
                        btm.m.auraplayer.playback.AudioDetails("AAC", 0, 0, 96_000),
                    ))
                }
                if (size192ogg > 0L) {
                    add(btm.m.auraplayer.playback.CloudQuality(
                        btm.m.auraplayer.playback.StreamQuality.HIGHER,
                        btm.m.auraplayer.playback.AudioDetails("OGG", 0, 0, 192_000),
                    ))
                } else if (size192aac > 0L) {
                    add(btm.m.auraplayer.playback.CloudQuality(
                        btm.m.auraplayer.playback.StreamQuality.HIGHER,
                        btm.m.auraplayer.playback.AudioDetails("AAC", 0, 0, 192_000),
                    ))
                }
                if (size320 > 0L) {
                    add(btm.m.auraplayer.playback.CloudQuality(
                        btm.m.auraplayer.playback.StreamQuality.HIGH,
                        btm.m.auraplayer.playback.AudioDetails("MP3", 0, 0, 320_000),
                    ))
                }
                if (sizeFlac > 0L) {
                    add(btm.m.auraplayer.playback.CloudQuality(
                        btm.m.auraplayer.playback.StreamQuality.LOSSLESS,
                        btm.m.auraplayer.playback.AudioDetails("FLAC", 0, 0, estBitrate(sizeFlac)),
                    ))
                } else if (sizeApe > 0L) {
                    add(btm.m.auraplayer.playback.CloudQuality(
                        btm.m.auraplayer.playback.StreamQuality.LOSSLESS,
                        btm.m.auraplayer.playback.AudioDetails("APE", 0, 0, estBitrate(sizeApe)),
                    ))
                }
                if (sizeHires > 0L) {
                    add(btm.m.auraplayer.playback.CloudQuality(
                        btm.m.auraplayer.playback.StreamQuality.HIRES,
                        btm.m.auraplayer.playback.AudioDetails("FLAC", 0, 0, estBitrate(sizeHires)),
                    ))
                }
                if (sizeSpatial > 0L) {
                    add(btm.m.auraplayer.playback.CloudQuality(
                        btm.m.auraplayer.playback.StreamQuality.SPATIAL,
                        btm.m.auraplayer.playback.AudioDetails("FLAC", 0, 0, estBitrate(sizeSpatial)),
                    ))
                }
                if (sizeVivid > 0L) {
                    add(btm.m.auraplayer.playback.CloudQuality(
                        btm.m.auraplayer.playback.StreamQuality.VIVID,
                        btm.m.auraplayer.playback.AudioDetails("FLAC", 0, 0, estBitrate(sizeVivid)),
                    ))
                }
                if (sizeMaster > 0L) {
                    add(btm.m.auraplayer.playback.CloudQuality(
                        btm.m.auraplayer.playback.StreamQuality.MASTER,
                        btm.m.auraplayer.playback.AudioDetails("FLAC", 0, 0, estBitrate(sizeMaster)),
                    ))
                }
            }
        }

        internal fun streamInfoFromUrl(
            urlOrPurl: String,
            fallbackLevel: String,
            details: List<btm.m.auraplayer.playback.CloudQuality> = emptyList(),
        ): btm.m.auraplayer.playback.StreamInfo {
            val fileName = urlOrPurl.substringBefore('?').substringAfterLast('/').uppercase()
            val (detectedLevel, codec, baseBitrate) = when {
                fileName.startsWith("RS01") -> Triple("hires", "FLAC", 0)
                fileName.startsWith("AI00") -> Triple("jymaster", "FLAC", 0)
                fileName.startsWith("Q000") -> Triple("jyeffect", "FLAC", 0)
                fileName.startsWith("Q001") || fileName.startsWith("Q003") -> Triple("vivid", "FLAC", 0)
                fileName.startsWith("F000") -> Triple("lossless", "FLAC", 0)
                fileName.startsWith("A000") -> Triple("lossless", "APE", 0)
                fileName.startsWith("M800") -> Triple("exhigh", "MP3", 320_000)
                fileName.startsWith("O600") -> Triple("higher", "OGG", 192_000)
                fileName.startsWith("C600") -> Triple("higher", "AAC", 192_000)
                fileName.startsWith("M500") -> Triple("standard", "MP3", 128_000)
                fileName.startsWith("C400") -> Triple("standard", "AAC", 96_000)
                fileName.startsWith("C200") -> Triple("standard", "AAC", 48_000)
                else -> {
                    val ext = fileName.substringAfterLast('.', "")
                    val guessedCodec = when (ext) {
                        "FLAC" -> "FLAC"
                        "MP3" -> "MP3"
                        "M4A" -> "AAC"
                        "OGG" -> "OGG"
                        "APE" -> "APE"
                        else -> ""
                    }
                    Triple(fallbackLevel, guessedCodec, 0)
                }
            }
            val detail = details.firstOrNull { it.quality.level == detectedLevel }
            val bitrate = if (baseBitrate > 0) baseBitrate else (detail?.audio?.bitrate ?: 0)
            val sampleRate = detail?.audio?.sampleRate ?: 0
            val bits = detail?.audio?.bits ?: 0
            return btm.m.auraplayer.playback.StreamInfo(
                level = detectedLevel,
                codec = codec.ifBlank { detail?.audio?.codec.orEmpty() },
                bitrate = bitrate,
                sampleRate = sampleRate,
                bits = bits,
            )
        }
    }

    private val resolvedUrlCache = object : LinkedHashMap<String, CachedQqUrl>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedQqUrl>?) = size > 128
    }

    private fun cacheScope(): String =
        "qq/" + CloudMetadataCache.digest(endpoint() + "\n" + uin() + "\n" + cookie())

    private inline fun cachedJson(
        subKey: String,
        ttlMs: Long,
        refresh: Boolean = false,
        fetch: () -> JSONObject,
    ): JSONObject {
        val fullKey = "${cacheScope()}/$subKey"
        if (!refresh) {
            metadataCache?.read(fullKey, ttlMs)?.let { return it }
        }
        return try {
            fetch().also { metadataCache?.write(fullKey, it) }
        } catch (e: IOException) {
            if (e !is CloudApiException) {
                metadataCache?.read(fullKey, ttlMs, stale = true)?.let { return it }
            }
            throw e
        }
    }

    fun requestBlocking(path: String, values: Map<String, String> = emptyMap()): JSONObject {
        val base = endpoint().takeIf { it.isNotBlank() } ?: throw CloudApiException(0, "QQ_ENDPOINT_MISSING")
        val builder = (NeteaseApi.normalizeEndpoint(base) + "/" + path.trimStart('/')).toHttpUrl().newBuilder()
        values.forEach { (k, v) -> builder.addQueryParameter(k, v) }
        val request = Request.Builder().url(builder.build()).get().header("Accept", "application/json")
            .apply { cookie().takeIf { it.isNotBlank() }?.let { header("Cookie", it) } }.build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw CloudApiException(response.code, "HTTP ${response.code}")
            val json = try { JSONObject(response.body?.string() ?: "{}") } catch (_: Exception) { throw IOException("INVALID_RESPONSE") }
            val code = json.optInt("result", 100)
            if (code != 100) throw CloudApiException(code, json.optString("errMsg", json.optString("message", "API $code")))
            return json
        }
    }

    private suspend fun request(path: String, values: Map<String, String> = emptyMap()) =
        withContext(Dispatchers.IO) { requestBlocking(path, values) }

    fun userUin(): String {
        val explicit = QqSession.normalizeUin(uin())
        if (explicit.isNotEmpty()) return explicit
        return QqSession(cookie()).uin()
    }

    suspend fun account(): CloudAccount = withContext(Dispatchers.IO) {
        if (!usingCustomEndpoint) return@withContext official.account()
        val id = userUin()
        if (id.isBlank()) throw CloudApiException(301, "LOGIN_REQUIRED")
        val detail = runCatching { requestBlocking("user/detail", mapOf("id" to id)) }.getOrNull()
        val creator = detail?.optJSONObject("data")?.optJSONObject("creator")
        val uid = id.toLongOrNull() ?: 0L
        CloudAccount(
            uid,
            creator?.optString("nick")?.takeIf { it.isNotBlank() } ?: "QQ $id",
            creator?.optString("headpic").orEmpty()
                .ifBlank { creator?.optString("logo").orEmpty() }
                .ifBlank { if (uid > 0L) "https://q.qlogo.cn/g?b=qq&nk=$uid&s=640" else "" }
                .https(),
        )
    }

    suspend fun vipInfo(): CloudVipInfo = withContext(Dispatchers.IO) {
        if (!usingCustomEndpoint) return@withContext official.vipInfo()
        val id = userUin()
        if (id.isBlank()) return@withContext CloudVipInfo()
        val detail = runCatching { requestBlocking("user/detail", mapOf("id" to id)) }.getOrNull()
        val creator = detail?.optJSONObject("data")?.optJSONObject("creator") ?: return@withContext CloudVipInfo()
        if (creator.optInt("isVip", creator.optInt("vip", 0)) > 0) {
            CloudVipInfo(label = "绿钻", level = creator.optInt("vip_level", 0), tier = "qq_green", active = true)
        } else {
            CloudVipInfo()
        }
    }

    suspend fun subscribedAlbums(offset: Int = 0, limit: Int = 30): CloudPage<CatalogAlbum> = withContext(Dispatchers.IO) {
        if (!usingCustomEndpoint) return@withContext official.subscribedAlbums(offset, limit, ::parseAlbums)
        val id = userUin()
        if (id.isBlank()) return@withContext CloudPage(emptyList(), offset, false, 0)
        val resp = runCatching {
            requestBlocking("user/collect/album", mapOf("id" to id, "pageNo" to "${offset / limit + 1}", "pageSize" to "$limit"))
        }.getOrNull() ?: return@withContext CloudPage(emptyList(), offset, false, 0)
        val data = resp.optJSONObject("data") ?: JSONObject()
        val list = data.optJSONArray("list") ?: JSONArray()
        val albums = parseAlbums(list)
        val total = data.optInt("total", 0)
        val next = offset + list.length()
        CloudPage(albums, next, list.length() > 0 && (total == 0 || next < total), total.takeIf { it > 0 })
    }

    suspend fun purchasedAlbums(offset: Int = 0, limit: Int = 30): CloudPage<CloudPurchasedAlbum> = withContext(Dispatchers.IO) {
        if (!usingCustomEndpoint) return@withContext official.purchasedAlbums(offset, limit)
        CloudPage(emptyList(), offset, false, 0)
    }

    suspend fun purchasedSongs(offset: Int = 0, limit: Int = 50): CloudPage<Song> = withContext(Dispatchers.IO) {
        if (!usingCustomEndpoint) return@withContext official.purchasedSongs(offset, limit, ::parseSongs)
        CloudPage(emptyList(), offset, false, 0)
    }

    /** [offset] is a zero-based page index; the returned nextOffset is the following page index. */
    suspend fun search(query: String, offset: Int = 0, pageSize: Int = 30): CloudPage<Song> = withContext(Dispatchers.IO) {
        if (!usingCustomEndpoint) {
            val original = cloudSection { official.search(query, offset, pageSize, parseSongs = ::parseSongs) }
            if (original != null && original.items.isNotEmpty()) return@withContext original
        }
        searchPage(query, "song", 0, offset, pageSize, ::parseSongs)
    }

    internal suspend fun searchCategory(
        query: String, category: SearchCategory, offset: Int = 0, searchLyrics: Boolean = true,
    ): CloudPage<MusicSearchHit> =
        withContext(Dispatchers.IO) {
            when (category) {
                SearchCategory.ALL -> {
                    val pages = coroutineScope {
                        val types = listOf(SearchCategory.SONG, SearchCategory.ALBUM, SearchCategory.ARTIST)
                        (if (searchLyrics) types + SearchCategory.LYRICS else types).map { type ->
                            async { cloudSection { searchCategory(query, type) } }
                        }.awaitAll()
                    }
                    if (pages.all { it == null }) throw IOException("QQ_SEARCH_FAILED")
                    searchPreviews(pages.filterNotNull())
                }
                SearchCategory.SONG -> search(query, offset).let { page ->
                    CloudPage(page.items.map { it.toSearchHit(category) }, page.nextOffset, page.hasMore, page.total)
                }
                SearchCategory.LYRICS -> {
                    if (!searchLyrics) return@withContext CloudPage(emptyList(), offset, false)
                    val page = if (usingCustomEndpoint) {
                        searchPage(query, "lyric", 7, offset, 30, ::parseSongs)
                    } else {
                        official.search(query, offset, 30, lyrics = true, parseSongs = ::parseSongs)
                    }
                    CloudPage(page.items.map { it.toSearchHit(category) }, page.nextOffset, page.hasMore, page.total)
                }
                SearchCategory.ALBUM -> searchPage(query, "album", 8, offset, 30) { rows ->
                    parseAlbums(rows).map { album ->
                        val seed = Song(0, "", album.artist, album.title, album.id, album.artistId, uri = "",
                            artwork = album.artwork, cloud = true, provider = PROVIDER_QQ, albumRemoteId = album.remoteId)
                        MusicSearchHit(album.id, category, album.title, album.artist, album.artwork, seed)
                    }
                }
                SearchCategory.ARTIST -> searchPage(query, "singer", 9, offset, 30) { rows ->
                    jsonObjects(rows).mapNotNull(::parseArtist).filter { it.id > 0 }.map { artist ->
                        val seed = Song(0, "", artist.name, "", artistId = artist.id, uri = "", artwork = artist.artwork,
                            cloud = true, artists = listOf(artist), provider = PROVIDER_QQ)
                        MusicSearchHit(artist.id, category, artist.name, "", artist.artwork, seed)
                    }
                }
                else -> CloudPage(emptyList(), 0, false)
            }
        }

    private fun Song.toSearchHit(category: SearchCategory) = MusicSearchHit(id, category, title, artist, artwork, this)

    private fun <T> searchPage(
        query: String, category: String, type: Int, offset: Int, pageSize: Int, parse: (JSONArray) -> List<T>,
    ): CloudPage<T> {
        val page = offset + 1
        val data = if (usingCustomEndpoint) {
            requestBlocking("search", mapOf("key" to query, "pageNo" to "$page", "pageSize" to "$pageSize", "t" to "$type"))
                .optJSONObject("data") ?: throw IOException("INVALID_RESPONSE")
        } else official.catalogSearch(query, category, type, page, pageSize)
        val rows = data.optJSONArray("list") ?: JSONArray()
        val total = data.optJSONObject("pageInfo")?.optInt("total")?.takeIf { it > 0 }
            ?: data.optInt("total", data.optInt("totalnum"))
        val hasMore = rows.length() > 0 && if (total > 0) page * pageSize < total else rows.length() >= pageSize
        return CloudPage(parse(rows), page, hasMore, total.takeIf { it > 0 })
    }

    internal suspend fun charts(refresh: Boolean = false): List<QqChartGroup> = withContext(Dispatchers.IO) {
        val result = cachedJson("charts", CloudMetadataCache.FRESH_MS, refresh) {
            if (usingCustomEndpoint) requestBlocking("top/category", mapOf("showDetail" to "1"))
            else official.catalogRequest("musicToplist.ToplistInfoServer", "GetAll")
        }
        val groups = result.optJSONArray("group") ?: result.optJSONArray("data") ?: throw IOException("INVALID_RESPONSE")
        jsonObjects(groups).mapNotNull { group ->
            val charts = jsonObjects(group.optJSONArray("toplist") ?: group.optJSONArray("list")).mapNotNull chart@ { chart ->
                val id = chart.optLong("topId", chart.optLong("value"))
                val name = chart.optString("title", chart.optString("label"))
                val period = chart.optString("period")
                if (id <= 0 || name.isBlank() || period.isBlank()) return@chart null
                val artwork = chart.optString("headPicUrl").ifBlank { chart.optString("picUrl") }.https()
                val tracks = jsonObjects(chart.optJSONArray("song")).take(3).mapNotNull { track ->
                    val title = track.optString("title")
                    title.takeIf(String::isNotBlank)?.let { NeteaseChartTrackPreview(it, track.optString("singerName")) }
                }
                val color = chart.optJSONObject("magicColor")
                val accent = if (color == null) 0xFF269C74 else {
                    0xFF000000L or (color.optLong("r") shl 16) or (color.optLong("g") shl 8) or color.optLong("b")
                }
                QqChart(CloudPlaylist(id, name, chart.optInt("totalNum"), artwork, provider = PROVIDER_QQ),
                    period, chart.optString("updateTips"), tracks, accent)
            }.distinctBy { it.playlist.id }
            if (charts.isEmpty()) null else QqChartGroup(group.optString("groupName", group.optString("title")), charts)
        }
    }

    internal suspend fun chartSongs(id: Long, period: String, offset: Int, refresh: Boolean): CloudPage<Song> =
        withContext(Dispatchers.IO) {
            val size = 50
            val result = cachedJson("chart/$id/$period/$offset", CloudMetadataCache.FRESH_MS, refresh) {
                if (usingCustomEndpoint) requestBlocking("top", mapOf(
                    "id" to "$id", "period" to period, "pageNo" to "${offset / size + 1}", "pageSize" to "$size",
                )).optJSONObject("data") ?: throw IOException("INVALID_RESPONSE")
                else official.catalogRequest("musicToplist.ToplistInfoServer", "GetDetail", mapOf(
                    "topId" to id, "period" to period, "offset" to offset, "num" to size,
                ))
            }
            val rows = result.optJSONArray("songInfoList") ?: result.optJSONArray("list") ?: throw IOException("INVALID_RESPONSE")
            val total = result.optJSONObject("data")?.optInt("totalNum") ?: result.optInt("total")
            trackPage(rows, offset, size, total)
        }

    internal suspend fun dailySongs(): List<Song> = withContext(Dispatchers.IO) {
        val tracks = if (usingCustomEndpoint) {
            parseAlbumTracks(requestBlocking("recommend/daily"))
        } else {
            val id = official.dailyPlaylistId() ?: return@withContext emptyList()
            official.playlistSongs(id, 0, ::parseSongs).items
        }
        tracks.distinctBy { it.key }.take(30)
    }

    internal suspend fun newSongs(): List<Song> = withContext(Dispatchers.IO) {
        val data = cachedJson("new-songs", CloudMetadataCache.FRESH_MS) {
            if (usingCustomEndpoint) {
                requestBlocking("new/songs").optJSONObject("data") ?: throw IOException("INVALID_RESPONSE")
            } else {
                official.catalogRequest("newsong.NewSongServer", "get_new_song_info", mapOf("type" to 5))
            }
        }
        parseSongs(data.optJSONArray("songlist") ?: data.optJSONArray("list") ?: throw IOException("INVALID_RESPONSE"))
            .distinctBy { it.key }
    }

    internal suspend fun radarSongs(page: Int): List<Song> = withContext(Dispatchers.IO) {
        val response = official.catalogRequest("music.recommend.TrackRelationServer", "GetRadarSong", mapOf(
            "Page" to page, "ReqType" to 0, "FavSongs" to emptyList<Long>(), "EntranceSongs" to emptyList<Long>(),
        ))
        val rows = JSONArray()
        jsonObjects(response.optJSONArray("VecSongs")).forEach { row ->
            row.optJSONObject("Track")?.let { rows.put(it) }
        }
        parseSongs(rows)
    }

    internal suspend fun mostCollectedPlaylist(): QqCollectedPlaylist? = withContext(Dispatchers.IO) {
        val result = cachedJson("collected-playlists", CloudMetadataCache.FRESH_MS) {
            official.catalogRequest("music.playlist.PlaylistSquare", "GetRecommendFeed", mapOf("From" to 0, "Size" to 100))
        }
        jsonObjects(result.optJSONArray("List")).mapNotNull { it.optJSONObject("Playlist")?.optJSONObject("basic") }
            .filter { it.optLong("tid") > 0 && it.optLong("fav_cnt") > 0 && it.optString("title").isNotBlank() }
            .maxByOrNull { it.optLong("fav_cnt") }
            ?.let {
                val playlist = CloudPlaylist(
                    it.optLong("tid"), it.optString("title"), it.optInt("song_cnt"),
                    it.optJSONObject("cover")?.optString("default_url").orEmpty().https(), provider = PROVIDER_QQ,
                )
                QqCollectedPlaylist(playlist, it.optLong("fav_cnt"))
            }
    }

    internal suspend fun discoverAlbums(refresh: Boolean = false): List<CatalogAlbum> = withContext(Dispatchers.IO) {
        val size = 20
        val result = cachedJson("discover-albums", CloudMetadataCache.FRESH_MS, refresh) {
            if (usingCustomEndpoint) requestBlocking("new/album", mapOf("type" to "1", "num" to "$size"))
                .optJSONObject("data") ?: throw IOException("INVALID_RESPONSE")
            else official.catalogRequest("newalbum.NewAlbumServer", "get_new_album_info", mapOf("area" to 0, "sin" to 0, "num" to size))
        }
        parseAlbums(result.optJSONArray("albums") ?: result.optJSONArray("list") ?: throw IOException("INVALID_RESPONSE"))
    }

    suspend fun playlists(refresh: Boolean = false): CloudPage<CloudPlaylist> = withContext(Dispatchers.IO) {
        if (!usingCustomEndpoint) {
            val id = userUin()
            if (id.isBlank() || id == "0") return@withContext CloudPage(emptyList(), 0, false, 0)
            val cacheKey = "${cacheScope()}/official-playlists/$id"
            if (!refresh) {
                metadataCache?.read(cacheKey, CloudMetadataCache.FRESH_MS)?.let { cached ->
                    val arr = cached.optJSONArray("items") ?: JSONArray()
                    val items = List(arr.length()) { i ->
                        val o = arr.getJSONObject(i)
                        CloudPlaylist(o.getLong("id"), o.optString("name"), o.optInt("count"), o.optString("artwork"), o.optInt("specialType"), o.optLong("creatorId", 0L), provider = PROVIDER_QQ)
                    }
                    return@withContext CloudPage(items, items.size, false, items.size)
                }
            }
            return@withContext official.playlists().also { page ->
                if (page.items.isNotEmpty()) {
                    val arr = JSONArray().apply {
                        page.items.forEach { p ->
                            put(JSONObject().put("id", p.id).put("name", p.name).put("count", p.count).put("artwork", p.artwork).put("specialType", p.specialType).put("creatorId", p.creatorId))
                        }
                    }
                    metadataCache?.write(cacheKey, JSONObject().put("items", arr))
                }
            }
        }
        val id = userUin()
        if (id.isBlank()) return@withContext CloudPage(emptyList(), 0, false, 0)
        val list = cachedJson("user/songlist/$id", CloudMetadataCache.FRESH_MS, refresh) {
            requestBlocking("user/songlist", mapOf("id" to id))
        }.optJSONObject("data")?.optJSONArray("list") ?: JSONArray()
        val items = List(list.length()) { i ->
            val o = list.getJSONObject(i)
            CloudPlaylist(o.optLong("tid", o.optLong("dissid")), o.optString("diss_name", o.optString("dissname")),
                o.optInt("song_cnt", o.optInt("songnum")), o.optString("diss_cover", o.optString("imgurl")).https(),
                provider = PROVIDER_QQ)
        }.filter { it.id > 0 }
        CloudPage(items, items.size, false, items.size)
    }

    suspend fun recommendedPlaylists(refresh: Boolean = false): List<CloudPlaylist> = withContext(Dispatchers.IO) {
        if (!usingCustomEndpoint) {
            val cacheKey = "${cacheScope()}/official-recommended"
            if (!refresh) {
                metadataCache?.read(cacheKey, CloudMetadataCache.FRESH_MS)?.let { cached ->
                    val arr = cached.optJSONArray("items") ?: JSONArray()
                    return@withContext List(arr.length()) { i ->
                        val o = arr.getJSONObject(i)
                        CloudPlaylist(o.getLong("id"), o.optString("name"), o.optInt("count"), o.optString("artwork"), provider = PROVIDER_QQ)
                    }
                }
            }
            return@withContext official.recommendedPlaylists().also { items ->
                if (items.isNotEmpty()) {
                    val arr = JSONArray().apply {
                        items.forEach { p ->
                            put(JSONObject().put("id", p.id).put("name", p.name).put("count", p.count).put("artwork", p.artwork))
                        }
                    }
                    metadataCache?.write(cacheKey, JSONObject().put("items", arr))
                }
            }
        }
        val list = cachedJson("recommend/playlist", CloudMetadataCache.FRESH_MS, refresh) {
            requestBlocking("recommend/playlist", mapOf("id" to "3317", "pageSize" to "30", "pageNo" to "1"))
        }.optJSONObject("data")?.optJSONArray("list") ?: JSONArray()
        List(list.length()) { i ->
            val o = list.getJSONObject(i)
            CloudPlaylist(o.optLong("dissid", o.optLong("tid")), o.optString("dissname", o.optString("diss_name")), o.optInt("song_count", o.optInt("songnum")),
                o.optString("imgurl", o.optString("diss_cover")).https(), provider = PROVIDER_QQ)
        }.filter { it.id > 0 }
    }

    suspend fun playlistSongs(id: Long, offset: Int = 0, refresh: Boolean = false): CloudPage<Song> = withContext(Dispatchers.IO) {
        if (!usingCustomEndpoint) return@withContext official.playlistSongs(id, offset, ::parseSongs)
        val data = cachedJson("songlist/$id", CloudMetadataCache.FRESH_MS, refresh) {
            requestBlocking("songlist", mapOf("id" to "$id"))
        }.optJSONObject("data")
        val songs = parseSongs(data?.optJSONArray("songlist") ?: JSONArray()).distinctBy { it.key }
        CloudPage(songs, songs.size, false, songs.size)
    }

    suspend fun albumTracks(albumMidOrId: String): List<Song> = withContext(Dispatchers.IO) {
        if (!usingCustomEndpoint) return@withContext official.albumTracks(albumMidOrId, ::parseSongs)
        val json = cachedJson("album/songs/$albumMidOrId", 24L * 60 * 60 * 1000) {
            requestBlocking("album/songs", mapOf("albummid" to albumMidOrId))
        }
        parseAlbumTracks(json)
    }

    internal suspend fun albumPage(remoteId: String, offset: Int, refresh: Boolean): CloudCatalogPage =
        withContext(Dispatchers.IO) {
            if (usingCustomEndpoint) {
                val json = cachedJson("album/songs/$remoteId", CloudMetadataCache.FRESH_MS, refresh) {
                    requestBlocking("album/songs", mapOf("albummid" to remoteId))
                }
                val tracks = parseAlbumTracks(json)
                return@withContext CloudCatalogPage("", "", CloudPage(tracks, tracks.size, false, tracks.size))
            }
            val size = 50
            val songs = cachedJson("official-album/$remoteId/$offset", CloudMetadataCache.FRESH_MS, refresh) {
                official.albumSongs(remoteId, offset, size)
            }
            val details = if (offset == 0) cloudSection {
                cachedJson("official-album-info/$remoteId", CloudMetadataCache.FRESH_MS, refresh) {
                    val params = remoteId.toLongOrNull()?.let { mapOf("albumId" to it) } ?: mapOf("albumMId" to remoteId)
                    official.catalogRequest("music.musichallAlbum.AlbumInfoServer", "GetAlbumDetail", params)
                }
            } else null
            val album = details?.optJSONObject("basicInfo")
            val artists = jsonObjects(details?.optJSONArray("singer")).mapNotNull(::parseArtist)
            val albumMid = album?.optString("pmid").orEmpty().ifBlank { album?.optString("albumMid").orEmpty() }
            val info = album?.let {
                CatalogInfo(
                    artistId = artists.firstOrNull()?.id ?: 0L,
                    artist = artists.joinToString(" / ") { artist -> artist.name },
                    published = parseQqDateMs(it.optString("publishDate")),
                    company = details.optJSONObject("company")?.optString("name").orEmpty(),
                    description = it.optString("desc"),
                )
            }
            val page = trackPage(songs.optJSONArray("songList") ?: throw IOException("INVALID_RESPONSE"),
                offset, size, songs.optInt("totalNum"))
            CloudCatalogPage(album?.optString("albumName").orEmpty(), qqAlbumArt(albumMid), page, info)
        }

    internal suspend fun artistPage(remoteId: String, offset: Int, refresh: Boolean): CloudCatalogPage =
        withContext(Dispatchers.IO) {
            val size = 50
            val data = cachedJson("artist/$remoteId/$offset", CloudMetadataCache.FRESH_MS, refresh) {
                if (usingCustomEndpoint) requestBlocking("singer/songs", mapOf(
                    "singermid" to remoteId, "page" to "${offset / size + 1}", "num" to "$size",
                )).optJSONObject("data") ?: throw IOException("INVALID_RESPONSE")
                else official.catalogRequest("music.web_singer_info_svr", "get_singer_detail_info", mapOf(
                    "singermid" to remoteId, "sort" to 5, "sin" to offset, "num" to size,
                ))
            }
            val artist = (data.optJSONObject("singer_info") ?: data.optJSONObject("singer"))?.let(::parseArtist)
            val total = data.optInt("total_song", data.optInt("total"))
            val rows = data.optJSONArray("songlist") ?: data.optJSONArray("list") ?: throw IOException("INVALID_RESPONSE")
            val info = if (offset == 0) CatalogInfo(
                artistId = artist?.id ?: 0L, artist = artist?.name.orEmpty(),
                description = data.optString("desc").ifBlank { data.optString("singer_brief") },
                albums = cloudSection { artistAlbums(remoteId).items.take(12) }.orEmpty(),
                artistSongCount = total, artistAlbumCount = data.optInt("total_album"),
            ) else null
            CloudCatalogPage(artist?.name.orEmpty(), artist?.artwork.orEmpty(), trackPage(rows, offset, size, total), info)
        }

    private fun trackPage(rows: JSONArray, offset: Int, size: Int, total: Int): CloudPage<Song> {
        val next = offset + rows.length()
        val hasMore = rows.length() > 0 && if (total > 0) next < total else rows.length() >= size
        return CloudPage(parseSongs(rows), next, hasMore, total.takeIf { it > 0 })
    }
    suspend fun subscribeAlbum(albumMidOrId: String, subscribe: Boolean) = withContext(Dispatchers.IO) {
        if (!usingCustomEndpoint) {
            official.subscribeAlbum(albumMidOrId, subscribe)
        } else {
            request("album/sub", mapOf("albummid" to albumMidOrId, "t" to if (subscribe) "1" else "0"))
        }
    }

    suspend fun artistAlbums(singerMidOrId: String, offset: Int = 0, pageSize: Int = 30): CloudPage<CatalogAlbum> = withContext(Dispatchers.IO) {
        if (!usingCustomEndpoint) return@withContext official.artistAlbums(singerMidOrId, offset, pageSize, ::parseAlbums)
        val page = offset / pageSize.coerceAtLeast(1) + 1
        val data = request("singer/album", mapOf("singermid" to singerMidOrId, "pageNo" to "$page", "pageSize" to "$pageSize"))
            .optJSONObject("data")
        val rows = data?.optJSONArray("list") ?: JSONArray()
        val total = data?.optInt("total", 0) ?: 0
        val next = page * pageSize
        val hasMore = rows.length() > 0 && if (total > 0) next < total else rows.length() >= pageSize
        CloudPage(parseAlbums(rows), next, hasMore, total.takeIf { it > 0 })
    }

    suspend fun qualityDetails(songmid: String): List<btm.m.auraplayer.playback.CloudQuality> = withContext(Dispatchers.IO) {
        if (songmid.isBlank()) return@withContext emptyList()
        if (!usingCustomEndpoint) {
            return@withContext official.qualityDetails(songmid)
        }
        val response = runCatching { requestBlocking("song", mapOf("songmid" to songmid)) }
        val track = response.getOrNull()?.optJSONObject("data")?.optJSONObject("track_info")
        if (track != null) {
            official.rememberTrackInfo(songmid, track)
            val parsed = parseTrackQualities(track)
            if (parsed.isNotEmpty()) return@withContext parsed
        }
        val cached = official.cachedQualities(songmid)
        if (cached.isNotEmpty()) return@withContext cached
        response.exceptionOrNull()?.let { throw it }
        emptyList()
    }

    fun resolveBlocking(songmid: String, level: String = "standard"): String {
        val urlKey = "${cacheScope()}:$songmid:$level"
        val now = System.currentTimeMillis()
        synchronized(resolvedUrlCache) {
            resolvedUrlCache[urlKey]?.takeIf { it.expiresAtMs > now }?.let { cached ->
                btm.m.auraplayer.playback.PlaybackStreams.qqRecords[songmid] = cached.info
                return cached.url
            }
        }
        val resolved = if (!usingCustomEndpoint) {
            official.resolveBlocking(songmid, level)
        } else {
            val types = when (level) {
                "hires", "lossless", "jymaster", "vivid", "jyeffect", "sky", "dolby" -> listOf("flac", "320", "128")
                "exhigh", "higher" -> listOf("320", "128")
                else -> listOf("128")
            }
            var resolvedUrl: String? = null
            for (type in types) {
                val url = runCatching {
                    requestBlocking("song/url", mapOf("id" to songmid, "type" to type))
                        .optString("data").takeIf { it.isNotBlank() && it != "null" }
                }.getOrNull()
                if (url != null) {
                    resolvedUrl = url.toHttpUrl().newBuilder().scheme("https").build().toString()
                    break
                }
            }
            val finalUrl = resolvedUrl ?: throw IOException("UNAVAILABLE_SONG")
            val info = streamInfoFromUrl(finalUrl, level, official.cachedQualities(songmid))
            btm.m.auraplayer.playback.PlaybackStreams.qqRecords[songmid] = info
            finalUrl
        }
        val streamInfo = btm.m.auraplayer.playback.PlaybackStreams.qqRecords[songmid]
            ?: streamInfoFromUrl(resolved, level, official.cachedQualities(songmid)).also {
                btm.m.auraplayer.playback.PlaybackStreams.qqRecords[songmid] = it
            }
        synchronized(resolvedUrlCache) {
            resolvedUrlCache[urlKey] = CachedQqUrl(resolved, streamInfo, now + 8L * 60 * 1000)
        }
        return resolved
    }

    internal fun parseAlbumTracks(json: JSONObject): List<Song> {
        val data = json.optJSONObject("req_0")?.optJSONObject("data")
            ?: json.optJSONObject("data")
            ?: json
        val array = data.optJSONArray("songList")
            ?: data.optJSONArray("songlist")
            ?: data.optJSONArray("list")
            ?: data.optJSONArray("songs")
            ?: JSONArray()
        return parseSongs(array)
    }

    internal fun parseAlbums(items: JSONArray, defaultArtistId: Long = 0L): List<CatalogAlbum> = (0 until items.length()).mapNotNull { i ->
        val album = items.optJSONObject(i) ?: return@mapNotNull null
        val mid = album.optString("albumMid", album.optString("albumMID",
            album.optString("albummid", album.optString("album_mid", album.optString("mid")))))
        val rawId = album.optLong("albumID", album.optLong("albumid", album.optLong("albumId", album.optLong("id"))))
        val id = qqCatalogId(rawId, mid)
        val title = album.optString("albumName", album.optString("albumname", album.optString("album_name", album.optString("name"))))
        if (id <= 0L || title.isBlank()) return@mapNotNull null
        val singers = jsonObjects(album.optJSONArray("singer") ?: album.optJSONArray("singers") ?: album.optJSONArray("singer_list"))
            .ifEmpty { listOfNotNull(album.optJSONObject("singer")) }.mapNotNull(::parseArtist)
        val artistId = album.optLong("singerID", album.optLong("singerId", album.optLong("singer_id",
            singers.firstOrNull()?.id ?: defaultArtistId)))
        val artist = album.optString("singerName", album.optString("singername", album.optString("singer_name",
            singers.joinToString(" / ") { it.name })))
        val artwork = album.optString("albumPic", album.optString("picUrl", album.optString("pic"))).https()
            .ifBlank { qqAlbumArt(album.optString("pmid").ifBlank { album.optJSONObject("photo")?.optString("pic_mid").orEmpty() }.ifBlank { mid }) }
        val embeddedTracks = parseAlbumTracks(album)
        val rawCount = album.optInt("totalNum", album.optInt("song_count", album.optInt("songCount", album.optInt("cur_song_num", album.optInt("size", 0)))))
        val rawType = album.optString("albumType", album.optString("albumtype", album.optString("album_type", album.optString("type"))))
            .takeUnless { it.all(Char::isDigit) }.orEmpty()
        val published = album.optLong("publishTime", 0L).takeIf { it > 0L }
            ?: parseQqDateMs(album.optString("publishDate", album.optString("publicTime", album.optString("pub_time",
                album.optString("release_time", album.optString("pubTime", album.optString("aDate")))))))
        CatalogAlbum(
            id = id,
            title = title,
            artwork = artwork,
            artistId = artistId,
            artist = artist,
            published = published,
            count = rawCount.takeIf { it > 0 } ?: embeddedTracks.size,
            type = rawType,
            tracks = embeddedTracks,
            provider = PROVIDER_QQ,
            remoteId = mid,
        )
    }

    private fun jsonObjects(array: JSONArray?): List<JSONObject> =
        if (array == null) emptyList() else (0 until array.length()).mapNotNull(array::optJSONObject)

    private fun qqCatalogId(id: Long, mid: String): Long =
        id.takeIf { it > 0 } ?: mid.takeIf(String::isNotBlank)?.let { it.hashCode().toLong() and 0x7fffffffL } ?: 0L

    private fun qqAlbumArt(mid: String): String =
        if (mid.isBlank()) "" else "https://y.qq.com/music/photo_new/T002R500x500M000$mid.jpg"

    private fun parseArtist(singer: JSONObject): SongArtist? {
        val mid = singer.optString("mid", singer.optString("singerMID", singer.optString("singer_mid")))
        val name = singer.optString("name", singer.optString("singerName", singer.optString("singer_name")))
        if (name.isBlank()) return null
        val id = qqCatalogId(singer.optLong("id", singer.optLong("singerID", singer.optLong("singer_id"))), mid)
        val artwork = singer.optString("singerPic").https().ifBlank {
            if (mid.isBlank()) "" else "https://y.gtimg.cn/music/photo_new/T001R500x500M000$mid.jpg"
        }
        return SongArtist(id, name, artwork, mid)
    }

    private fun parseQqDateMs(raw: String): Long {
        val text = raw.trim()
        if (text.isEmpty()) return 0L
        return runCatching {
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
            }.parse(text)?.time ?: 0L
        }.getOrDefault(0L)
    }

    internal fun parseSongs(array: JSONArray): List<Song> = (0 until array.length()).mapNotNull { i ->
        val o = array.optJSONObject(i)?.let { it.optJSONObject("songInfo") ?: it.optJSONObject("musicData") ?: it }
            ?: return@mapNotNull null
        val mid = o.optString("songmid", o.optString("mid"))
        if (mid.isBlank()) return@mapNotNull null
        val id = qqCatalogId(o.optLong("songid", o.optLong("id")), mid)
        val singers = jsonObjects(o.optJSONArray("singer")).mapNotNull(::parseArtist)
        val artist = singers.joinToString(" / ") { it.name }
        val albumInfo = o.optJSONObject("album")
        val albumMid = o.optString("albummid", albumInfo?.optString("mid").orEmpty())
        val albumId = qqCatalogId(o.optLong("albumid", albumInfo?.optLong("id") ?: 0L), albumMid)
        val album = o.optString("albumname", albumInfo?.optString("name").orEmpty())
        val seconds = o.optLong("interval", 0L)
        if (o.has("file")) official.rememberTrackInfo(mid, o, seconds)
        val pay = o.optJSONObject("pay")
        val vip = pay?.optInt("pay_play", pay.optInt("payplay", 0)) == 1 || o.optInt("isvip", 0) == 1
        Song(id, o.optString("songname", o.optString("name", o.optString("title"))), artist, album, albumId,
            singers.firstOrNull()?.id ?: 0L, seconds * 1000L, "aura://qqmusic/$mid",
            qqAlbumArt(albumInfo?.optString("pmid").orEmpty().ifBlank { albumMid }),
            track = o.optInt("index_album", o.optInt("belongCD")),
            year = o.optString("time_public", o.optString("pubtime")).take(4).toIntOrNull()?.takeIf { it in 1000..9999 } ?: 0,
            cloud = true, artists = singers, provider = PROVIDER_QQ, vip = vip, albumRemoteId = albumMid)
    }

    private fun String.https() = if (startsWith("http://")) "https://" + removePrefix("http://") else this
}
