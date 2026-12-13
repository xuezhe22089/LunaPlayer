package btm.m.auraplayer.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

class CloudApiException(val status: Int, message: String) : IOException(message)

internal suspend fun <T> cloudSection(fetch: suspend () -> T): T? = try {
    fetch()
} catch (e: kotlinx.coroutines.CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

/** Uses official NetEase endpoints by default, or an optional user-configured Enhanced API service. */
class NeteaseApi(
    private val endpoint: () -> String,
    private val cookie: () -> String,
    private val client: OkHttpClient = CloudHttpClient.api,
    private val metadataCache: CloudMetadataCache? = null,
) {
    private val official = OfficialNeteaseClient(cookie, client, metadataCache = metadataCache)
    private fun cacheScope() = CloudMetadataCache.digest(endpoint() + "\n" + cookie())
    fun clearMetadataCache() {
        metadataCache?.clear()
        synchronized(resolvedUrlCache) { resolvedUrlCache.clear() }
    }

    private data class CachedStreamUrl(
        val url: String,
        val info: btm.m.auraplayer.playback.StreamInfo,
        val expiresAtMs: Long,
    )

    private val resolvedUrlCache = object : LinkedHashMap<String, CachedStreamUrl>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedStreamUrl>?) = size > 128
    }

    suspend fun invalidateHomeCaches() = withContext(Dispatchers.IO) {
        val scope = cacheScope()
        val prefixes = listOf(
            "homepage/block/page", "recommend/resource", "personalized/playlist",
            "personalized/newsong", "recommend/songs", "banner", "banner/get",
            "artist/sublist", "record/recent/song", "record/recent/album",
        ).map { path -> "$scope/$path/" }
        metadataCache?.removePrefixes(prefixes)
    }

    companion object {
        private const val LONG_CACHE_MS = 24L * 60 * 60 * 1000
        private const val MEDIUM_CACHE_MS = 2L * 60 * 60 * 1000
        private const val STREAM_URL_CACHE_MS = 8L * 60 * 1000

        private fun cacheTtlMs(path: String): Long? = when (path) {
            "song/detail", "album", "artist/detail", "lyric/new",
            "song/music/detail", "dj/program/detail" -> LONG_CACHE_MS
            "artist/album", "artist/songs", "toplist/detail/v2",
            "toplist/detail", "style/song", "album/newest", "album/new" -> MEDIUM_CACHE_MS
            "user/playlist", "playlist/track/all", "homepage/block/page",
            "recommend/resource", "personalized/playlist", "personalized/newsong",
            "recommend/songs", "banner", "banner/get", "artist/sublist",
            "album/sublist", "likelist", "user/record", "record/recent/song",
            "record/recent/album", "dj/program", "vip/info/v2", "vip/info",
            "digitalAlbum/purchased", "song/purchased" -> CloudMetadataCache.FRESH_MS
            else -> null
        }

        fun normalizeEndpoint(value: String): String {
            val url = value.trim().trimEnd('/').toHttpUrl()
            val octets = url.host.split('.').mapNotNull(String::toIntOrNull)
            val privateIpv4 = octets.size == 4 && octets.all { it in 0..255 } &&
                (octets[0] == 10 || octets[0] == 127 || octets[0] == 192 && octets[1] == 168 || octets[0] == 172 && octets[1] in 16..31)
            require(url.scheme == "https" || url.host == "localhost" || url.host == "::1" || privateIpv4) { "HTTPS_REQUIRED" }
            require(url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null) { "INVALID_ENDPOINT" }
            return url.toString().trimEnd('/')
        }

        internal fun hasQualityDetails(response: JSONObject): Boolean = parseQualityDetails(response).isNotEmpty()

        internal fun parseQualityDetails(response: JSONObject): List<btm.m.auraplayer.playback.CloudQuality> {
            val data = response.optJSONObject("data") ?: response.optJSONArray("data")?.optJSONObject(0)
            val qualityArray = data?.optJSONArray("qualities") ?: response.optJSONArray("qualities")
            val fields = mapOf("standard" to "l", "higher" to "m", "exhigh" to "h", "lossless" to "sq", "hires" to "hr",
                "jyeffect" to "je", "sky" to "sk", "dolby" to "db", "vivid" to "vi", "jymaster" to "jm")
            fun detail(quality: btm.m.auraplayer.playback.StreamQuality, info: JSONObject) =
                btm.m.auraplayer.playback.CloudQuality(quality, btm.m.auraplayer.playback.AudioDetails(
                    info.optString("type", info.optString("format", "")).uppercase(),
                    info.optInt("sr", info.optInt("sampleRate")), info.optInt("bitDepth", info.optInt("bits")),
                    info.optInt("br", info.optInt("bitrate"))))
            val result = if (data == null) emptyList() else btm.m.auraplayer.playback.StreamQuality.entries.mapNotNull { quality ->
                val info = data.optJSONObject(fields[quality.level] ?: "") ?: data.optJSONObject(quality.level)
                    ?: return@mapNotNull null
                detail(quality, info)
            }
            if (result.isNotEmpty()) return result
            if (qualityArray != null) {
                val arrayResult = (0 until qualityArray.length()).mapNotNull { index ->
                    val info = qualityArray.optJSONObject(index) ?: return@mapNotNull null
                    val level = info.optString("level", info.optString("quality")).lowercase()
                    val quality = btm.m.auraplayer.playback.StreamQuality.entries.firstOrNull { it.level == level }
                        ?: return@mapNotNull null
                    detail(quality, info)
                }
                if (arrayResult.isNotEmpty()) return arrayResult
            }
            val single = data?.takeIf { it.has("level") || it.has("quality") }
                ?: response.takeIf { it.has("level") || it.has("quality") }
            val level = single?.optString("level", single.optString("quality")).orEmpty().lowercase()
            val quality = btm.m.auraplayer.playback.StreamQuality.entries.firstOrNull { it.level == level }
            return if (quality != null && single != null) listOf(detail(quality, single)) else emptyList()
        }
    }

    fun requestBlocking(path: String, values: Map<String, String> = emptyMap(), authenticated: Boolean = true): JSONObject {
        val ttlMs = cacheTtlMs(path)
        val bypassRead = path == "recommend/songs" && values["afresh"] == "true"
        val cacheable = ttlMs != null
        val key = cacheScope() + "/" + path + "/" + (values["uid"] ?: values["id"]).orEmpty() + "/" +
            values.toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" }
        if (ttlMs != null && !bypassRead) metadataCache?.read(key, ttlMs)?.let { return it }
        return try {
            requestNetwork(path, values, authenticated).also {
                val shouldCache = cacheable && (path != "song/music/detail" || hasQualityDetails(it))
                if (shouldCache) {
                    val writeKey = if (bypassRead) {
                        val normalizedValues = values.toMutableMap().apply { remove("afresh") }
                        cacheScope() + "/" + path + "/" + (normalizedValues["uid"] ?: normalizedValues["id"]).orEmpty() + "/" +
                            normalizedValues.toSortedMap().entries.joinToString("&") { "${it.key}=${it.value}" }
                    } else key
                    metadataCache?.write(writeKey, it)
                }
            }
        } catch (e: IOException) {
            // HTTP/authentication failures must stay visible; only a transport outage uses stale data.
            if (ttlMs != null && e !is CloudApiException) metadataCache?.read(key, ttlMs, stale = true)?.let { return it }
            throw e
        }
    }
    private fun sanitizedCookie(): String {
        val raw = cookie().trim()
        if (raw.isBlank()) return ""
        val parts = raw.split(';').map { it.trim() }.filter { '=' in it }
        val hasMusicU = parts.any { it.substringBefore('=').trim() == "MUSIC_U" && it.substringAfter('=').isNotBlank() }
        return if (hasMusicU) parts.filterNot { it.substringBefore('=').trim() == "MUSIC_A" }.joinToString("; ") else raw
    }

    private fun requestNetwork(path: String, values: Map<String, String>, authenticated: Boolean): JSONObject {
        val base = endpoint().takeIf { it.isNotBlank() }
            ?: return official.request(path, values, authenticated)
        val url = (normalizeEndpoint(base) + "/" + path.trimStart('/')).toHttpUrl()
        val body = FormBody.Builder().apply {
            add("timestamp", System.currentTimeMillis().toString())
            values.forEach { (key, value) -> add(key, value) }
            if (authenticated) sanitizedCookie().takeIf(String::isNotBlank)?.let { add("cookie", it) }
        }.build()
        val request = Request.Builder().url(url).post(body).header("Accept", "application/json").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw CloudApiException(response.code, "HTTP ${response.code}")
            val json = try { JSONObject(response.body?.string() ?: "{}") } catch (_: Exception) { throw IOException("INVALID_RESPONSE") }
            val code = json.optInt("code", 200)
            if (code != 200) throw CloudApiException(code, json.optString("message", json.optString("msg", "API $code")))
            return json
        }
    }
    private suspend fun request(path: String, values: Map<String, String> = emptyMap(), authenticated: Boolean = true) =
        withContext(Dispatchers.IO) { requestBlocking(path, values, authenticated) }

    suspend fun sendCaptcha(phone: String, countryCode: String) {
        request("captcha/sent", mapOf("phone" to phone, "ctcode" to countryCode), authenticated = false)
    }
    suspend fun login(phone: String, countryCode: String, captcha: String): Pair<String, CloudAccount> {
        val response = request("login/cellphone", mapOf("phone" to phone, "countrycode" to countryCode, "captcha" to captcha), false)
        val session = response.optString("cookie").takeIf { it.isNotBlank() } ?: throw IOException("NO_SESSION")
        val profile = response.optJSONObject("profile") ?: throw IOException("NO_PROFILE")
        return session to parseAccount(profile)
    }
    suspend fun account(): CloudAccount {
        val response = request("login/status")
        val data = response.optJSONObject("data") ?: response
        val profile = data.optJSONObject("profile") ?: throw CloudApiException(301, "SESSION_EXPIRED")
        return parseAccount(profile)
    }

    suspend fun vipInfo(uid: Long = 0L, refresh: Boolean = false): CloudVipInfo = withContext(Dispatchers.IO) {
        if (refresh) {
            val scope = cacheScope()
            metadataCache?.removePrefixes(listOf("$scope/vip/info/v2/", "$scope/vip/info/"))
        }
        val params = if (uid > 0L) mapOf("uid" to "$uid") else emptyMap()
        val response = cloudSection { requestBlocking("vip/info/v2", params) }
            ?: cloudSection { requestBlocking("vip/info", params) }
            ?: return@withContext CloudVipInfo()
        val data = response.optJSONObject("data") ?: response
        val now = data.optLong("now", System.currentTimeMillis()).takeIf { it > 0L } ?: System.currentTimeMillis()
        val level = data.optInt("redVipLevel", 0).coerceAtLeast(0)
        fun isRightsActive(obj: JSONObject?): Boolean {
            if (obj == null) return false
            return obj.optBoolean("rights", false) || obj.optLong("expireTime", 0L) > now
        }
        val redplus = data.optJSONObject("redplus")
        val associator = data.optJSONObject("associator")
        val musicPackage = data.optJSONObject("musicPackage")
        when {
            isRightsActive(redplus) -> CloudVipInfo(label = "黑胶 SVIP", level = level, tier = "svip", active = true)
            isRightsActive(associator) -> CloudVipInfo(label = "黑胶 VIP", level = level, tier = "vip", active = true)
            isRightsActive(musicPackage) -> CloudVipInfo(label = "音乐包", level = level, tier = "music_package", active = true)
            level > 0 -> CloudVipInfo(label = "黑胶 VIP", level = level, tier = "vip", active = false)
            else -> CloudVipInfo()
        }
    }

    suspend fun purchasedAlbums(offset: Int = 0, limit: Int = 30, refresh: Boolean = false): CloudPage<CloudPurchasedAlbum> =
        withContext(Dispatchers.IO) {
            if (refresh) {
                metadataCache?.removePrefix("${cacheScope()}/digitalAlbum/purchased/")
            }
            val response = requestBlocking("digitalAlbum/purchased", mapOf("offset" to "$offset", "limit" to "$limit"))
            val rows = response.optJSONArray("paidAlbums")
                ?: response.optJSONArray("products")
                ?: response.optJSONObject("data")?.optJSONArray("paidAlbums")
                ?: response.optJSONObject("data")?.optJSONArray("products")
                ?: JSONArray()
            val items = (0 until rows.length()).mapNotNull { i ->
                val o = rows.optJSONObject(i) ?: return@mapNotNull null
                val albumObj = o.optJSONObject("album")
                val id = o.optLong("albumId", o.optLong("id", albumObj?.optLong("id", 0L) ?: 0L))
                if (id <= 0L) return@mapNotNull null
                val title = o.optString("albumName")
                    .ifBlank { o.optString("name") }
                    .ifBlank { albumObj?.optString("name").orEmpty() }
                if (title.isBlank()) return@mapNotNull null
                val artistsArr = o.optJSONArray("artists") ?: albumObj?.optJSONArray("artists")
                val artistFromArr = artistsArr?.let { arr ->
                    (0 until arr.length()).mapNotNull { idx ->
                        arr.optJSONObject(idx)?.optString("name")?.takeIf { it.isNotBlank() }
                    }.joinToString(" / ")
                }.orEmpty()
                val artist = o.optString("artistName").ifBlank { artistFromArr }
                val artistId = o.optLong("artistId", artistsArr?.optJSONObject(0)?.optLong("id", 0L) ?: 0L)
                val artwork = o.optString("cover")
                    .ifBlank { o.optString("coverUrl") }
                    .ifBlank { o.optString("picUrl") }
                    .ifBlank { albumObj?.optString("picUrl").orEmpty() }
                    .replaceFirst("http://", "https://")
                CloudPurchasedAlbum(
                    id = id,
                    title = title,
                    artist = artist,
                    artwork = artwork,
                    artistId = artistId,
                    boughtTime = o.optLong("boughtTime", o.optLong("createTime", 0L)),
                    amount = o.optInt("amount", o.optInt("quantity", 1)).coerceAtLeast(1),
                    trackCount = o.optInt("songCount", albumObj?.optInt("size", 0) ?: 0).coerceAtLeast(0),
                )
            }.distinctBy { it.id }
            val hasMore = response.optBoolean("hasMore", items.size >= limit)
            val total = response.optInt("total", response.optInt("count", 0)).takeIf { it > 0 }
            CloudPage(items, offset + rows.length(), rows.length() > 0 && hasMore, total)
        }

    suspend fun purchasedSongs(offset: Int = 0, limit: Int = 30, refresh: Boolean = false): CloudPage<Song> =
        withContext(Dispatchers.IO) {
            if (refresh) {
                metadataCache?.removePrefix("${cacheScope()}/song/purchased/")
            }
            val response = requestBlocking("song/purchased", mapOf("offset" to "$offset", "limit" to "$limit"))
            val dataObj = response.optJSONObject("data")
            val rows = dataObj?.optJSONArray("list")
                ?: dataObj?.optJSONArray("songs")
                ?: response.optJSONArray("data")
                ?: response.optJSONArray("list")
                ?: response.optJSONArray("songs")
                ?: JSONArray()

            val orderedIds = mutableListOf<Long>()
            val directById = LinkedHashMap<Long, Song>()
            val missingIds = LinkedHashSet<Long>()

            fun extractSongJson(entry: JSONObject): JSONObject? {
                val direct = entry.optJSONObject("simpleSong")
                    ?: entry.optJSONObject("song")
                    ?: entry.optJSONObject("content")
                if (direct != null) return direct
                val contentStr = entry.optString("content", "").trim()
                if (contentStr.startsWith("{")) {
                    runCatching { JSONObject(contentStr) }.getOrNull()?.let { return it }
                }
                return entry.takeIf { it.optLong("id", 0L) > 0L && it.optString("name").isNotBlank() }
            }

            for (i in 0 until rows.length()) {
                val entry = rows.optJSONObject(i) ?: continue
                val candidate = extractSongJson(entry)
                val fallbackId = entry.optLong("songId", entry.optLong("id", entry.optLong("resourceId", 0L)))
                val songId = candidate?.optLong("id", fallbackId)?.takeIf { it > 0L } ?: fallbackId
                if (songId <= 0L) continue
                orderedIds.add(songId)
                val hasFullMeta = candidate != null &&
                    candidate.optString("name").isNotBlank() &&
                    (candidate.optJSONArray("ar") != null || candidate.optJSONArray("artists") != null) &&
                    (candidate.optJSONObject("al") != null || candidate.optJSONObject("album") != null)
                if (hasFullMeta) {
                    val normalized = JSONObject(candidate.toString()).apply { if (optLong("id", 0L) <= 0L) put("id", songId) }
                    runCatching { parseSongs(JSONArray().put(normalized)).firstOrNull() }.getOrNull()?.let {
                        directById[songId] = it
                    } ?: missingIds.add(songId)
                } else {
                    missingIds.add(songId)
                }
            }

            if (missingIds.isNotEmpty()) {
                missingIds.chunked(50).forEach { chunk ->
                    val detailResp = cloudSection {
                        requestBlocking("song/detail", mapOf("ids" to chunk.joinToString(",")))
                    }
                    val detailSongs = detailResp?.optJSONArray("songs")
                    if (detailSongs != null && detailSongs.length() > 0) {
                        parseSongs(detailSongs).forEach { song ->
                            directById[song.id] = song
                        }
                    }
                }
            }

            val songs = orderedIds.distinct().mapNotNull { directById[it] }
            val hasMore = dataObj?.optBoolean("hasMore", rows.length() >= limit)
                ?: response.optBoolean("hasMore", rows.length() >= limit)
            val total = (dataObj?.optInt("count", dataObj.optInt("total", 0))
                ?: response.optInt("count", response.optInt("total", 0))).takeIf { it > 0 }
            CloudPage(songs, offset + rows.length(), rows.length() > 0 && hasMore, total)
        }

    /** Parses the server's block model. We deliberately do not walk arbitrary JSON: that
     * used to turn account playlists and unrelated nested objects into fake recommendations. */
    suspend fun homeItems(): List<CloudHomeItem> = withContext(Dispatchers.IO) {
        val response = requestBlocking("homepage/block/page")
        val blocks = response.optJSONObject("data")?.optJSONArray("blocks")
            ?: response.optJSONArray("blocks") ?: JSONArray()
        val result = mutableListOf<CloudHomeItem>()
        fun text(o: JSONObject?, key: String): String = o?.optJSONObject(key)?.optString("title").orEmpty()
        fun parseResource(resource: JSONObject, blockCode: String, creativeType: String): CloudHomeItem? {
            val ui = resource.optJSONObject("uiElement") ?: JSONObject()
            val ext = resource.optJSONObject("resourceExtInfo") ?: JSONObject()
            val imageUi = ui.optJSONObject("image")
            val image = imageUi?.optString("imageUrl").orEmpty().ifBlank { ext.optString("picUrl") }
                .ifBlank { ext.optString("coverImgUrl") }.replaceFirst("http://", "https://")
            val title = text(ui, "mainTitle").ifBlank { ext.optString("name") }
            val subtitle = text(ui, "subTitle").ifBlank { ui.optJSONArray("labelTexts")?.optString(0).orEmpty() }
            val id = resource.optLong("resourceId", ext.optLong("id", 0L))
            if (id <= 0 || title.isBlank() || image.isBlank()) return null
            val lower = (blockCode + " " + creativeType + " " + title).lowercase()
            val resourceType = resource.optString("resourceType").lowercase()
            val kind = when {
                resourceType in setOf("playlist", "song", "album") -> resourceType
                ext.has("songData") -> "song"
                lower.contains("album") -> "album"
                lower.contains("playlist") -> "playlist"
                else -> return null
            }
            val section = when {
                kind == "playlist" && (title.contains("雷达") || lower.contains("radar")) -> "radar"
                lower.contains("daily") -> "daily"
                kind == "playlist" -> "recommended"
                else -> ""
            }
            val actionType = when (kind) { "song" -> "song"; "album" -> "album"; else -> "playlist" }
            return CloudHomeItem(id, title, subtitle, image, kind, id, section, actionType, id)
        }
        for (i in 0 until blocks.length()) {
            val block = blocks.optJSONObject(i) ?: continue
            val code = block.optString("blockCode")
            val creatives = block.optJSONArray("creatives") ?: continue
            for (j in 0 until creatives.length()) {
                val creative = creatives.optJSONObject(j) ?: continue
                val resources = creative.optJSONArray("resources") ?: JSONArray()
                for (k in 0 until resources.length()) parseResource(resources.optJSONObject(k) ?: continue, code, creative.optString("creativeType"))?.let(result::add)
            }
        }
        result.distinctBy { "${it.section}:${it.kind}:${it.id}" }.take(100)
    }

    /** Personalized playlist recommendations. This is separate from /user/playlist. */
    suspend fun recommendedPlaylists(limit: Int = 30, personalized: Boolean = true): List<CloudHomeItem> = withContext(Dispatchers.IO) {
        val params = mapOf("limit" to "$limit")
        val response = (if (personalized) cloudSection { requestBlocking("recommend/resource", params) } else null)
            ?: requestBlocking("personalized/playlist", params, authenticated = false)
        val rows = response.optJSONArray("recommend")
            ?: response.optJSONObject("result")?.optJSONArray("recommend")
            ?: response.optJSONObject("data")?.optJSONArray("recommend")
            ?: response.optJSONArray("data")
            ?: response.optJSONArray("playlists")
            ?: response.optJSONArray("result")
            ?: response.optJSONObject("result")?.optJSONArray("playlists") ?: JSONArray()
        List(rows.length()) { i ->
            val o = rows.optJSONObject(i) ?: JSONObject()
            val id = o.optLong("id", o.optLong("resourceId", 0L))
            val title = o.optString("name")
            val lower = title.lowercase()
            val section = when {
                title.contains("每日推荐") || lower.contains("daily") -> "daily"
                title.contains("雷达") || lower.contains("radar") -> "radar"
                title.contains("红心") || title.contains("喜欢") -> "feature"
                else -> "recommended"
            }
            val artwork = o.optString("picUrl").ifBlank { o.optString("coverImgUrl") }.replaceFirst("http://", "https://")
            CloudHomeItem(id, title, o.optString("copywriter"), artwork, "playlist", id, section, "playlist", id)
        }.filter { it.id > 0 && it.title.isNotBlank() && it.artwork.isNotBlank() }
    }

    /** Albums belonging to artists the account actually follows. */
    suspend fun followedArtistAlbums(): List<CloudHomeItem> = withContext(Dispatchers.IO) {
        val artists = requestBlocking("artist/sublist", mapOf("limit" to "100", "offset" to "0"))
            .optJSONArray("data") ?: JSONArray()
        val artistsToLoad = (0 until minOf(artists.length(), 10)).mapNotNull { artists.optJSONObject(it)?.optLong("id")?.takeIf { id -> id > 0 } }
        kotlinx.coroutines.coroutineScope {
            artistsToLoad.map { artistId -> async(Dispatchers.IO) {
                try { artistAlbums(artistId, 0).items.take(3) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: IOException) { emptyList() }
            } }.awaitAll().flatten().map { album ->
                CloudHomeItem(album.id, album.title, album.artist, album.artwork.replaceFirst("http://", "https://"), "album", album.id, "followed", "album", album.id)
            }.distinctBy { it.id }.sortedByDescending { it.id }.take(8)
        }
    }

    /** Curated new/discover albums for the NetEase home page. */
    suspend fun discoverAlbums(limit: Int = 16): List<CloudHomeItem> = withContext(Dispatchers.IO) {
        fun parseAlbumHomeItems(response: JSONObject?): List<CloudHomeItem> {
            val rows = response?.optJSONArray("albums")
                ?: response?.optJSONArray("monthData")
                ?: response?.optJSONArray("weekData")
                ?: JSONArray()
            return parseAlbums(rows).mapNotNull { album ->
                val artwork = album.artwork.replaceFirst("http://", "https://")
                if (album.id <= 0L || album.title.isBlank() || artwork.isBlank()) return@mapNotNull null
                CloudHomeItem(
                    id = album.id,
                    title = album.title,
                    subtitle = album.artist,
                    artwork = artwork,
                    kind = "album",
                    sourceId = album.id,
                    section = "discover_album",
                    actionType = "album",
                    actionId = album.id,
                )
            }
        }
        val newest = parseAlbumHomeItems(cloudSection { requestBlocking("album/newest", authenticated = false) })
        val fresh = if (newest.size < limit) {
            parseAlbumHomeItems(
                cloudSection {
                    requestBlocking(
                        "album/new",
                        mapOf("area" to "ALL", "limit" to "$limit", "offset" to "0"),
                        authenticated = false,
                    )
                },
            )
        } else {
            emptyList()
        }
        (newest + fresh).distinctBy { it.id }.take(limit)
    }

    /** Official NetEase chart metadata keyed by playlist ID (merges v2 and v1 detail payloads). */
    internal suspend fun toplistMetaMap(refresh: Boolean = false): Map<Long, NeteaseToplistMeta> = withContext(Dispatchers.IO) {
        if (refresh) {
            val scope = cacheScope()
            metadataCache?.removePrefixes(listOf("$scope/toplist/detail/v2/", "$scope/toplist/detail/"))
        }
        val result = linkedMapOf<Long, NeteaseToplistMeta>()
        fun parseTracks(item: JSONObject): List<NeteaseChartTrackPreview> {
            val fromTracks = item.optJSONArray("tracks")
            if (fromTracks != null && fromTracks.length() > 0) {
                val parsed = (0 until fromTracks.length()).mapNotNull { idx ->
                    val row = fromTracks.optJSONObject(idx) ?: return@mapNotNull null
                    val title = row.optString("first").ifBlank { row.optString("songName") }.trim()
                    val artist = row.optString("second").ifBlank { row.optString("artistName") }.trim()
                    if (title.isBlank()) null else NeteaseChartTrackPreview(title, artist)
                }
                if (parsed.isNotEmpty()) return parsed.take(3)
            }
            val rankList = item.optJSONArray("trackRankList") ?: return emptyList()
            return (0 until rankList.length()).mapNotNull { idx ->
                val row = rankList.optJSONObject(idx) ?: return@mapNotNull null
                val title = row.optString("songName").ifBlank { row.optString("first") }.trim()
                val artist = row.optString("artistName").ifBlank { row.optString("second") }.trim()
                if (title.isBlank()) null else NeteaseChartTrackPreview(title, artist)
            }.take(3)
        }
        fun mergeEntry(item: JSONObject) {
            val targetType = item.optString("targetType")
            if (targetType.isNotBlank() && !targetType.equals("PLAYLIST", ignoreCase = true)) return
            val id = item.optLong("id", 0L)
            if (id <= 0L) return
            val artwork = item.optString("coverUrl")
                .ifBlank { item.optString("coverImgUrl") }
                .ifBlank { item.optString("songCoverImgUrl") }
                .replaceFirst("http://", "https://")
            val topSongArtwork = item.optJSONArray("trackRankList")?.optJSONObject(0)
                ?.optString("coverImgUrl").orEmpty()
                .ifBlank { item.optString("songCoverImgUrl") }
                .replaceFirst("http://", "https://")
            val name = item.optString("name").trim()
            val freq = item.optString("updateFrequency").trim()
            val tracks = parseTracks(item)
            val prev = result[id]
            result[id] = if (prev == null) {
                NeteaseToplistMeta(id, name, artwork, topSongArtwork, freq, tracks)
            } else {
                prev.copy(
                    name = prev.name.ifBlank { name },
                    artwork = prev.artwork.ifBlank { artwork },
                    topSongArtwork = prev.topSongArtwork.ifBlank { topSongArtwork },
                    updateFrequency = prev.updateFrequency.ifBlank { freq },
                    tracks = if (prev.tracks.size >= tracks.size) prev.tracks else tracks,
                )
            }
        }
        val (v2, v1) = kotlinx.coroutines.coroutineScope {
            val v2Deferred = async { cloudSection { requestBlocking("toplist/detail/v2", authenticated = false) } }
            val v1Deferred = async { cloudSection { requestBlocking("toplist/detail", authenticated = false) } }
            v2Deferred.await() to v1Deferred.await()
        }
        val categories = v2?.optJSONArray("data")
        if (categories != null) {
            for (i in 0 until categories.length()) {
                val list = categories.optJSONObject(i)?.optJSONArray("list") ?: continue
                for (j in 0 until list.length()) {
                    list.optJSONObject(j)?.let(::mergeEntry)
                }
            }
        }
        val list = v1?.optJSONArray("list")
        if (list != null) {
            for (i in 0 until list.length()) {
                list.optJSONObject(i)?.let(::mergeEntry)
            }
        }
        result
    }

    /** Songs for a NetEase style/genre chart tag (e.g. Pop, C-Pop, Cantopop, K-Pop, J-Pop). */
    suspend fun styleChartSongs(
        tagId: Long,
        cursor: Int = 0,
        size: Int = 50,
        sort: Int = 0,
        refresh: Boolean = false,
    ): CloudPage<Song> = withContext(Dispatchers.IO) {
        val safeCursor = cursor.coerceAtLeast(0)
        val safeSize = size.coerceIn(1, 100)
        if (refresh) {
            metadataCache?.removePrefix(cacheScope() + "/style/song/")
        }
        val response = requestBlocking(
            "style/song",
            mapOf(
                "tagId" to "$tagId",
                "cursor" to "$safeCursor",
                "size" to "$safeSize",
                "sort" to "$sort",
            ),
            authenticated = false,
        )
        val data = response.optJSONObject("data") ?: JSONObject()
        val songs = parseSongs(data.optJSONArray("songs") ?: JSONArray()).distinctBy { it.id }
        val page = data.optJSONObject("page")
        val nextOffset = safeCursor + songs.size
        val more = songs.isNotEmpty() && (page?.optBoolean("more", songs.size == safeSize) ?: (songs.size == safeSize))
        val total = page?.optInt("total")?.takeIf { it > 0 }
        CloudPage(songs, nextOffset, more, total)
    }

    /** Public discovery banners shown on the NetEase home carousel. */
    suspend fun publicBanners(): List<CloudHomeItem> = withContext(Dispatchers.IO) {
        val response = try {
            requestBlocking("banner", mapOf("type" to "0"), authenticated = false)
        } catch (e: CloudApiException) {
            if (e.status == 404) requestBlocking("banner/get", authenticated = false) else throw e
        }
        val banners = response.optJSONArray("banners") ?: JSONArray()
        List(banners.length()) { index ->
            val item = banners.getJSONObject(index)
            val targetId = item.optLong("targetId", 0L)
            val songObj = item.optJSONObject("song")
            val actionType = when (item.optInt("targetType")) {
                1000 -> "playlist"
                1 -> "song"
                10 -> "album"
                100 -> "artist"
                3000 -> "url"
                else -> ""
            }
            val actionId = when {
                targetId > 0L -> targetId
                actionType == "song" -> songObj?.optLong("id", 0L) ?: 0L
                else -> 0L
            }
            val ui = item.optJSONObject("uiElement")
            val mainTitle = item.optJSONObject("mainTitle")?.optString("title").orEmpty()
                .ifBlank { item.optString("mainTitle") }
                .ifBlank { ui?.optJSONObject("mainTitle")?.optString("title").orEmpty() }
                .ifBlank { songObj?.optString("name").orEmpty() }
            val typeTitle = item.optString("typeTitle")
            val artwork = item.optString("pic")
                .ifBlank { item.optString("imageUrl") }
                .replaceFirst("http://", "https://")
            CloudHomeItem(
                id = targetId.takeIf { it > 0L } ?: index.toLong(),
                title = mainTitle.ifBlank { typeTitle }.ifBlank { "网易云音乐" },
                subtitle = item.optString("url"),
                artwork = artwork,
                kind = "banner",
                section = typeTitle,
                actionType = actionType,
                actionId = actionId,
            )
        }.filter { it.artwork.isNotBlank() }
    }
    suspend fun logout() { request("logout") }

    internal fun cloudUploader(context: Context) = NeteaseCloudUpload(context, endpoint(), sanitizedCookie(), client)

    internal suspend fun cloudDriveSongs(offset: Int, limit: Int = 50): CloudPage<Song> {
        val response = request("user/cloud", mapOf("offset" to "$offset", "limit" to "$limit"))
        val data = response.getJSONArray("data")
        val songs = (0 until data.length()).mapNotNull { index ->
            val entry = data.optJSONObject(index) ?: return@mapNotNull null
            val details = entry.optJSONObject("simpleSong")
            val id = details?.optLong("id")?.takeIf { it > 0 }
                ?: entry.optLong("songId").takeIf { it > 0 }
                ?: return@mapNotNull null
            val song = details?.takeIf { it.optLong("id") > 0 }
                ?.let { parseSongs(JSONArray().put(it)).single() }
                ?: Song(id, "", "", "", uri = "aura://netease/$id", cloud = true)
            song.copy(
                title = entry.optString("songName").takeIf { it.isNotBlank() && it != "null" }
                    ?: song.title.ifBlank { entry.optString("fileName") },
                artist = song.artist.ifBlank { entry.optString("artist") },
                album = song.album.ifBlank { entry.optString("album") },
            )
        }
        val nextOffset = offset + data.length()
        val total = response.optInt("count", -1).takeIf { it >= 0 }
        val likelyHasMore = if (total != null) nextOffset < total else data.length() >= limit
        val hasMore = data.length() > 0 && response.optBoolean("hasMore", likelyHasMore)
        return CloudPage(songs, nextOffset, hasMore, total)
    }

    suspend fun playlists(uid: Long, offset: Int = 0, limit: Int = 30, refresh: Boolean = false): CloudPage<CloudPlaylist> {
        require(offset >= 0 && limit in 1..100)
        if (refresh) withContext(Dispatchers.IO) { metadataCache?.removePrefix(cacheScope() + "/user/playlist/$uid/") }
        val result = mutableListOf<CloudPlaylist>()
        val response = request("user/playlist", mapOf("uid" to "$uid", "limit" to "$limit", "offset" to "$offset"))
        val items = response.optJSONArray("playlist") ?: JSONArray()
        for (i in 0 until items.length()) items.getJSONObject(i).let {
            result += CloudPlaylist(it.getLong("id"), it.optString("name"), it.optInt("trackCount"), it.optString("coverImgUrl"), it.optInt("specialType"), it.optJSONObject("creator")?.optLong("userId") ?: 0L)
        }
        return CloudPage(result.distinctBy { it.id }, offset + items.length(),
            items.length() > 0 && response.optBoolean("more", items.length() == limit))
    }
    suspend fun playlistSongs(id: Long, offset: Int = 0, limit: Int = 50, refresh: Boolean = false): CloudPage<Song> {
        require(offset >= 0 && limit in 1..100)
        if (refresh) withContext(Dispatchers.IO) {
            metadataCache?.removePrefix(cacheScope() + "/playlist/track/all/$id/")
            official.invalidatePlaylist(id)
        }
        val response = request("playlist/track/all", mapOf("id" to "$id", "limit" to "$limit", "offset" to "$offset"))
        val items = response.optJSONArray("songs") ?: JSONArray()
        // Advance through source IDs, even if some tracks are unavailable or duplicated.
        val nextOffset = response.optInt("nextOffset", offset + items.length())
        return CloudPage(parseSongs(items).distinctBy { it.id }, nextOffset,
            nextOffset > offset && response.optBoolean("more", items.length() == limit),
            response.optInt("total").takeIf { response.has("total") })
    }
    suspend fun search(query: String, offset: Int = 0): List<Song> {
        val response = request("cloudsearch", mapOf("keywords" to query, "type" to "1", "limit" to "50", "offset" to "$offset"))
        return parseSongs(response.optJSONObject("result")?.optJSONArray("songs") ?: JSONArray())
    }
    suspend fun songDetail(id: Long): Song? = parseSongs(request("song/detail", mapOf("ids" to "$id")).optJSONArray("songs") ?: JSONArray()).firstOrNull()
    suspend fun dailySongs(refresh: Boolean = false): List<Song> {
        val response = request("recommend/songs", if (refresh) mapOf("afresh" to "true") else emptyMap())
        val rows = response.optJSONObject("data")?.optJSONArray("dailySongs") ?: response.optJSONArray("recommend") ?: JSONArray()
        return parseSongs(rows).distinctBy { it.id }
    }
    suspend fun discoverySongs(limit: Int = 50): List<Song> {
        val rows = request("personalized/newsong", mapOf("limit" to "$limit"), authenticated = false)
            .optJSONArray("result") ?: JSONArray()
        val songs = JSONArray()
        for (index in 0 until rows.length()) {
            rows.optJSONObject(index)?.optJSONObject("song")?.let(songs::put)
        }
        return parseSongs(songs).distinctBy { it.id }
    }
    suspend fun heartbeatSongs(playlistId: Long, seedId: Long): List<Song> {
        val rows = request("playmode/intelligence/list", mapOf("id" to "$seedId", "pid" to "$playlistId", "count" to "30"))
            .optJSONArray("data") ?: JSONArray()
        val ids = (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            row.optLong("id", row.optJSONObject("songInfo")?.optLong("id") ?: 0).takeIf { it > 0 }
        }.distinct()
        if (ids.isEmpty()) return emptyList()
        val details = request("song/detail", mapOf("ids" to ids.joinToString(",")))
        val songs = parseSongs(details.optJSONArray("songs") ?: JSONArray()).associateBy { it.id }
        return ids.mapNotNull(songs::get)
    }
    suspend fun personalFmSongs(): List<Song> {
        val rows = request("personal_fm").optJSONArray("data") ?: JSONArray()
        val ids = (0 until rows.length()).mapNotNull { index ->
            rows.optJSONObject(index)?.optLong("id")?.takeIf { it > 0 }
        }.distinct()
        if (ids.isEmpty()) return emptyList()
        val details = request("song/detail", mapOf("ids" to ids.joinToString(",")))
        val songs = parseSongs(details.optJSONArray("songs") ?: JSONArray()).associateBy { it.id }
        return ids.mapNotNull(songs::get)
    }
    suspend fun similarSongs(songId: Long, limit: Int = 20, offset: Int = 0): List<Song> {
        if (songId <= 0L) return emptyList()
        val response = request(
            "simi/song",
            mapOf(
                "id" to "$songId",
                "limit" to "${limit.coerceIn(1, 50)}",
                "offset" to "${offset.coerceAtLeast(0)}",
            ),
        )
        return parseSongs(response.optJSONArray("songs") ?: JSONArray())
            .map { song ->
                val httpsArt = song.artwork.replaceFirst("http://", "https://")
                if (httpsArt == song.artwork) song else song.copy(artwork = httpsArt)
            }
            .distinctBy { it.id }
    }
    suspend fun similarArtists(artistId: Long): List<SongArtist> {
        if (artistId <= 0L) return emptyList()
        val response = request("simi/artist", mapOf("id" to "$artistId"))
        val rows = response.optJSONArray("artists") ?: JSONArray()
        return buildList {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                val id = row.optLong("id", 0L)
                val name = row.optString("name").trim()
                if (id <= 0L || name.isBlank()) continue
                val pic = row.optString("picUrl")
                    .ifBlank { row.optString("img1v1Url") }
                    .takeUnless { it == "null" }
                    .orEmpty()
                    .replaceFirst("http://", "https://")
                add(SongArtist(id, name, pic))
            }
        }.distinctBy { it.id }
    }
    suspend fun follows(uid: Long, offset: Int = 0, limit: Int = 30): CloudPage<CloudFollow> {
        val response = request("user/follows", mapOf("uid" to "$uid", "offset" to "$offset", "limit" to "$limit"))
        val rows = response.optJSONArray("follow") ?: JSONArray()
        val items = (0 until rows.length()).mapNotNull { index ->
            val row = rows.optJSONObject(index) ?: return@mapNotNull null
            val id = row.optLong("userId").takeIf { it > 0 } ?: return@mapNotNull null
            CloudFollow(id, row.optString("nickname"), row.optString("avatarUrl"),
                row.optString("signature").takeUnless { it == "null" }.orEmpty())
        }
        return CloudPage(items, offset + rows.length(), rows.length() > 0 && response.optBoolean("more", rows.length() == limit))
    }
    suspend fun invalidatePlaylist(id: Long) = withContext(Dispatchers.IO) {
        val scope = cacheScope()
        metadataCache?.removePrefixes(
            listOf(
                "$scope/playlist/track/all/$id/",
                "$scope/playlist/detail/$id/",
            ),
        )
        official.invalidatePlaylist(id)
    }
    suspend fun likedSongIds(uid: Long): Set<Long> {
        val ids = request("likelist", mapOf("uid" to "$uid")).optJSONArray("ids") ?: JSONArray()
        return (0 until ids.length()).map { ids.getLong(it) }.toSet()
    }
    suspend fun likeSong(id: Long, liked: Boolean) {
        request("like", mapOf("id" to "$id", "like" to "$liked"))
        withContext(Dispatchers.IO) {
            metadataCache?.removePrefix(cacheScope() + "/likelist/")
        }
    }
    suspend fun addSongToPlaylist(playlistId: Long, songId: Long) {
        addSongsToPlaylist(playlistId, listOf(songId))
    }
    suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        request("playlist/tracks", mapOf("op" to "add", "pid" to "$playlistId", "tracks" to songIds.joinToString(",")))
        invalidatePlaylist(playlistId)
    }
    suspend fun removeSongsFromPlaylist(playlistId: Long, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        request("playlist/tracks", mapOf("op" to "del", "pid" to "$playlistId", "tracks" to songIds.joinToString(",")))
        invalidatePlaylist(playlistId)
    }
    suspend fun playlistTrackIds(playlistId: Long): List<Long> {
        val ids = request("playlist/detail", mapOf("id" to "$playlistId"))
            .optJSONObject("playlist")
            ?.optJSONArray("trackIds")
            ?: return emptyList()
        return (0 until ids.length()).mapNotNull { i ->
            ids.optJSONObject(i)?.optLong("id")?.takeIf { it > 0L }
        }
    }
    suspend fun updatePlaylistSongOrder(playlistId: Long, songIds: List<Long>) {
        if (songIds.isEmpty()) return
        request("song/order/update", mapOf("pid" to "$playlistId", "ids" to JSONArray(songIds).toString()))
        invalidatePlaylist(playlistId)
    }
    data class RecentPlayEntry(val song: Song, val playTimeMs: Long)

    suspend fun recentPlayEntries(limit: Int = 50): List<RecentPlayEntry> {
        val response = request("record/recent/song", mapOf("limit" to "${limit.coerceIn(1, 300)}"))
        val rows = response.optJSONObject("data")?.optJSONArray("list")
            ?: response.optJSONArray("list")
            ?: JSONArray()
        val songs = JSONArray()
        val playTimes = mutableListOf<Long>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val resourceType = row.optString("resourceType")
            if (resourceType.isNotBlank() && !resourceType.equals("SONG", ignoreCase = true)) continue
            val songJson = row.optJSONObject("data")
                ?: row.optJSONObject("song")
                ?: row.takeIf { it.has("id") && it.has("name") }
                ?: continue
            if (songJson.optLong("id") <= 0L) continue
            songs.put(songJson)
            playTimes += row.optLong("playTime", 0L)
        }
        val parsed = parseSongs(songs)
        val seen = HashSet<Long>()
        return buildList {
            for (index in parsed.indices) {
                val song = parsed[index]
                if (seen.add(song.id)) {
                    add(RecentPlayEntry(song, playTimes.getOrElse(index) { 0L }))
                }
            }
        }
    }

    suspend fun recentSongs(limit: Int = 50): List<Song> = recentPlayEntries(limit).map { it.song }

    data class RecentAlbumEntry(val album: CatalogAlbum, val playCount: Int, val playTimeMs: Long)

    suspend fun recentAlbumEntries(limit: Int = 50): List<RecentAlbumEntry> {
        val response = request("record/recent/album", mapOf("limit" to "${limit.coerceIn(1, 100)}"))
        val rows = response.optJSONObject("data")?.optJSONArray("list")
            ?: response.optJSONArray("list")
            ?: JSONArray()
        val albumsJson = JSONArray()
        val stats = mutableListOf<Pair<Int, Long>>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            val resourceType = row.optString("resourceType")
            if (resourceType.isNotBlank() && !resourceType.equals("ALBUM", ignoreCase = true)) continue
            val albumJson = row.optJSONObject("data")
                ?: row.optJSONObject("album")
                ?: row.takeIf { it.has("id") && it.has("name") }
                ?: continue
            if (albumJson.optLong("id", 0L) <= 0L) continue
            albumsJson.put(albumJson)
            stats += row.optInt("playCount", 0) to row.optLong("playTime", 0L)
        }
        val parsed = parseAlbums(albumsJson)
        val seen = HashSet<Long>()
        return buildList {
            for (index in parsed.indices) {
                val album = parsed[index].let {
                    val httpsArt = it.artwork.replaceFirst("http://", "https://")
                    if (httpsArt == it.artwork) it else it.copy(artwork = httpsArt)
                }
                if (seen.add(album.id)) {
                    val (count, time) = stats.getOrElse(index) { 0 to 0L }
                    add(RecentAlbumEntry(album, count, time))
                }
            }
        }
    }

    suspend fun scrobble(
        songId: Long,
        sourceId: Long,
        playedSec: Int,
        totalSec: Int,
        title: String = "",
        artist: String = "",
        bitrateKbps: Int = 320,
        level: String = "exhigh",
        completed: Boolean = true,
    ): Boolean = withContext(Dispatchers.IO) {
        if (songId <= 0L || cookie().isBlank()) return@withContext false
        val safePlayed = playedSec.coerceAtLeast(1)
        val safeTotal = totalSec.coerceAtLeast(safePlayed)
        val effectiveSourceId = if (sourceId > 0L) sourceId.toString() else songId.toString()
        val endReason = if (completed) "playend" else "interrupt"
        val v1Params = buildMap {
            put("id", songId.toString())
            put("time", safePlayed.toString())
            put("total", safeTotal.toString())
            put("sourceid", effectiveSourceId)
            put("source", "list")
            put("bitrate", bitrateKbps.coerceAtLeast(128).toString())
            put("level", level.ifBlank { "exhigh" })
            put("end", endReason)
            if (title.isNotBlank()) put("name", title)
            if (artist.isNotBlank()) put("artist", artist)
        }
        val v1Ok = runCatching {
            requestBlocking("scrobble/v1", v1Params, authenticated = true)
            true
        }.getOrDefault(false)
        if (v1Ok) {
            // In official mode, also notify startplay so /record/recent/song updates immediately
            // without double-counting play/duration metrics.
            if (endpoint().isBlank()) {
                runCatching {
                    requestBlocking(
                        "scrobble/start",
                        mapOf("id" to songId.toString(), "sourceid" to effectiveSourceId),
                        authenticated = true,
                    )
                }
            }
            return@withContext true
        }
        runCatching {
            requestBlocking(
                "scrobble",
                mapOf(
                    "id" to songId.toString(),
                    "sourceid" to effectiveSourceId,
                    "time" to safePlayed.toString(),
                    "end" to endReason,
                ),
                authenticated = true,
            )
            true
        }.getOrDefault(false)
    }

    suspend fun listenDataToday(): JSONObject = request("listen/data/today/song")
    suspend fun listenDataRealtimeReport(type: String = "week"): JSONObject =
        request("listen/data/realtime/report", mapOf("type" to type))
    suspend fun listenDataReport(type: String = "week"): JSONObject =
        request("listen/data/report", mapOf("type" to type))
    suspend fun listenDataSongPlayRank(type: String = "week"): JSONObject =
        request("listen/data/song/play/rank", mapOf("type" to type))
    suspend fun listenDataYearReport(): JSONObject = request("listen/data/year/report")
    suspend fun listenDataTotal(): JSONObject = request("listen/data/total")

    suspend fun listeningRank(uid: Long, type: Int = 0): List<Song> {
        val response = request("user/record", mapOf("uid" to "$uid", "type" to "$type"))
        val rows = response.optJSONArray(if (type == 1) "weekData" else "allData") ?: JSONArray()
        val songs = JSONArray()
        val counts = mutableMapOf<Long, Int>()
        for (i in 0 until rows.length()) rows.getJSONObject(i).let { row ->
            row.optJSONObject("song")?.let { song -> songs.put(song); counts[song.optLong("id")] = row.optInt("playCount", row.optInt("playedCount")) }
        }
        return parseSongs(songs).map { it.copy(playCount = counts[it.id] ?: 0) }.distinctBy { it.id }
    }
    private fun parseAlbums(items: JSONArray, defaultArtistId: Long = 0L): List<CatalogAlbum> = List(items.length()) { i ->
        val album = items.getJSONObject(i)
        val artist = album.optJSONObject("artist") ?: album.optJSONArray("artists")?.optJSONObject(0)
        val embeddedTracks = album.optJSONArray("songs")?.let(::parseSongs).orEmpty()
        CatalogAlbum(
            id = album.getLong("id"),
            title = album.optString("name"),
            artwork = album.optString("picUrl"),
            artistId = artist?.optLong("id") ?: defaultArtistId,
            artist = artist?.optString("name").orEmpty(),
            published = album.optLong("publishTime"),
            count = album.optInt("size").takeIf { it > 0 } ?: embeddedTracks.size,
            type = album.optString("type"),
            subType = album.optString("subType"),
            tracks = embeddedTracks,
        )
    }
    suspend fun subscribedAlbums(offset: Int = 0): CloudPage<CatalogAlbum> {
        val response = request("album/sublist", mapOf("offset" to "$offset", "limit" to "25"))
        val albums = parseAlbums(response.optJSONArray("data") ?: JSONArray())
        return CloudPage(albums, offset + albums.size, albums.isNotEmpty() && response.optBoolean("hasMore", albums.size == 25))
    }
    suspend fun subscribeAlbum(id: Long, subscribe: Boolean) {
        request("album/sub", mapOf("id" to "$id", "t" to if (subscribe) "1" else "0"))
        withContext(Dispatchers.IO) {
            metadataCache?.removePrefix(cacheScope() + "/album/sublist/")
        }
    }
    suspend fun albumSubscribed(id: Long): Boolean {
        val response = request("album/detail/dynamic", mapOf("id" to "$id"))
        return response.optBoolean("isSub", false)
    }
    suspend fun artistAlbums(id: Long, offset: Int = 0): CloudPage<CatalogAlbum> {
        val response = request("artist/album", mapOf("id" to "$id", "offset" to "$offset", "limit" to "30"))
        val albums = parseAlbums(response.optJSONArray("hotAlbums") ?: JSONArray())
        return CloudPage(albums, offset + albums.size, albums.isNotEmpty() && response.optBoolean("more", albums.size == 30))
    }
    suspend fun searchCategory(
        query: String, category: SearchCategory, offset: Int = 0, searchLyrics: Boolean = true,
    ): CloudPage<MusicSearchHit> {
        if (category == SearchCategory.LYRICS && !searchLyrics) return CloudPage(emptyList(), offset, false)
        if (category == SearchCategory.ALL) {
            val pages = kotlinx.coroutines.coroutineScope {
                val metadata = listOf(SearchCategory.SONG, SearchCategory.ALBUM, SearchCategory.ARTIST).map { type ->
                    async { searchCategory(query, type) }
                }
                val lyrics = if (searchLyrics) async { cloudSection { searchCategory(query, SearchCategory.LYRICS) } } else null
                metadata.map { it.await() } + listOfNotNull(lyrics?.await())
            }
            return searchPreviews(pages)
        }
        val response = request(if (category == SearchCategory.VOICE) "search" else "cloudsearch",
            mapOf("keywords" to query, "type" to "${category.apiType}", "limit" to "50", "offset" to "$offset"))
        val result = response.optJSONObject("result") ?: response.optJSONObject("data") ?: JSONObject()
        val hits = when (category) {
            SearchCategory.SONG, SearchCategory.LYRICS -> parseSongs(result.optJSONArray("songs") ?: JSONArray()).map { song ->
                MusicSearchHit(song.id, category, song.title, song.artist + " · " + song.album, song.artwork, song) }
            SearchCategory.ALBUM -> parseAlbums(result.optJSONArray("albums") ?: JSONArray()).map {
                MusicSearchHit(it.id, category, it.title, it.artist, it.artwork, artistId = it.artistId) }
            SearchCategory.ARTIST -> {
                val items = result.optJSONArray("artists") ?: JSONArray()
                List(items.length()) { i -> val a = items.getJSONObject(i)
                    MusicSearchHit(a.getLong("id"), category, a.optString("name"), "", a.optString("picUrl")) }
            }
            SearchCategory.BLOG -> {
                val items = result.optJSONArray("djRadios") ?: JSONArray()
                List(items.length()) { i -> val a = items.getJSONObject(i)
                    MusicSearchHit(a.getLong("id"), category, a.optString("name"), a.optJSONObject("dj")?.optString("nickname").orEmpty(), a.optString("picUrl")) }
            }
            SearchCategory.VOICE -> {
                val items = result.optJSONArray("resources") ?: JSONArray()
                List(items.length()) { i -> val a = items.getJSONObject(i); val b = a.optJSONObject("baseInfo") ?: a
                    MusicSearchHit(b.optLong("id", a.optLong("resourceId")), category, b.optString("name"),
                        b.optJSONObject("dj")?.optString("nickname").orEmpty(), b.optString("coverUrl")) }
            }
            else -> emptyList()
        }
        return CloudPage(hits, offset + hits.size, hits.isNotEmpty() && result.optBoolean("hasMore", hits.size == 50))
    }
    private fun programSong(program: JSONObject): Song? {
        val song = program.optJSONObject("mainSong") ?: return null
        return parseSongs(JSONArray().put(song)).firstOrNull()?.copy(title = program.optString("name", song.optString("name")),
            artist = program.optJSONObject("dj")?.optString("nickname").orEmpty(), artwork = program.optString("coverUrl"))
    }
    suspend fun voiceSong(id: Long): Song? = programSong(request("dj/program/detail", mapOf("id" to "$id")).optJSONObject("program") ?: JSONObject())
    suspend fun radioPrograms(id: Long, offset: Int): CloudPage<Song> {
        val response = request("dj/program", mapOf("rid" to "$id", "offset" to "$offset", "limit" to "50"))
        val items = response.optJSONArray("programs") ?: JSONArray()
        val tracks = (0 until items.length()).mapNotNull { programSong(items.getJSONObject(it)) }
        return CloudPage(tracks, offset + items.length(), items.length() > 0 && response.optBoolean("more", items.length() == 50))
    }
    suspend fun availableQualities(id: Long): List<btm.m.auraplayer.playback.StreamQuality> {
        return qualityDetails(id).map { it.quality }
    }
    suspend fun qualityDetails(id: Long): List<btm.m.auraplayer.playback.CloudQuality> {
        val response = request("song/music/detail", mapOf("id" to "$id"))
        return parseQualityDetails(response)
    }
    suspend fun albumTracks(id: Long): List<Song> {
        val response = request("album", mapOf("id" to "$id"))
        return parseSongs(response.optJSONArray("songs") ?: JSONArray())
    }
    suspend fun albumPage(id: Long): CloudCatalogPage {
        val response = request("album", mapOf("id" to "$id"))
        val album = response.optJSONObject("album") ?: JSONObject()
        val tracks = parseSongs(response.optJSONArray("songs") ?: JSONArray())
        val artist = album.optJSONObject("artist") ?: album.optJSONArray("artists")?.optJSONObject(0) ?: JSONObject()
        val artistId = artist.optLong("id", tracks.firstOrNull()?.artistId ?: 0L)
        val related = if (artistId > 0) optionalArtistAlbums(artistId).filterNot { it.id == id } else emptyList()
        return CloudCatalogPage(album.optString("name"), album.optString("picUrl"), CloudPage(tracks, tracks.size, false, tracks.size),
            CatalogInfo(artistId, artist.optString("name", tracks.firstOrNull()?.artist.orEmpty()), album.optLong("publishTime"),
                album.optString("company"), album.optString("description"), related))
    }
    suspend fun artistPage(id: Long, offset: Int = 0): CloudCatalogPage {
        val response = request("artist/songs", mapOf("id" to "$id", "limit" to "50", "offset" to "$offset", "order" to "hot"))
        val tracks = parseSongs(response.optJSONArray("songs") ?: JSONArray())
        val detail = if (offset == 0) try { request("artist/detail", mapOf("id" to "$id")) }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: IOException) { JSONObject() } else JSONObject()
        val data = detail.optJSONObject("data")
        val artist = data?.optJSONObject("artist") ?: detail.optJSONObject("artist") ?: response.optJSONObject("artist") ?: JSONObject()
        val artistName = artist.optString("name")
        val catalogInfo = if (offset == 0) {
            CatalogInfo(
                artistId = id,
                artist = artistName,
                description = artist.optString("briefDesc"),
                albums = optionalArtistAlbums(id),
                artistAliases = parseArtistAliases(artist, artistName),
                artistIdentity = data?.optJSONObject("identify")?.optString("imageDesc").orEmpty().trim(),
                artistSongCount = artist.optInt("musicSize", 0).coerceAtLeast(0),
                artistAlbumCount = artist.optInt("albumSize", 0).coerceAtLeast(0),
            )
        } else null
        return CloudCatalogPage(artistName, artist.optString("cover", artist.optString("picUrl")),
            CloudPage(tracks, offset + tracks.size, tracks.isNotEmpty() && response.optBoolean("more", tracks.size == 50),
                response.optInt("total").takeIf { response.has("total") }),
            catalogInfo)
    }

    private fun parseArtistAliases(artist: JSONObject, artistName: String): List<String> {
        val seen = HashSet<String>().apply {
            val normalizedName = artistName.trim().lowercase()
            if (normalizedName.isNotEmpty()) add(normalizedName)
        }
        return buildList {
            for (field in listOf("transNames", "alias")) {
                val array = artist.optJSONArray(field) ?: continue
                for (i in 0 until array.length()) {
                    val value = array.optString(i).trim()
                    if (value.isNotEmpty() && seen.add(value.lowercase())) add(value)
                }
            }
        }
    }
    suspend fun artistArtwork(id: Long): String {
        val response = request("artist/detail", mapOf("id" to "$id"))
        val artist = response.optJSONObject("data")?.optJSONObject("artist")
            ?: response.optJSONObject("artist") ?: JSONObject()
        return artist.optString("cover", artist.optString("picUrl"))
    }
    suspend fun artistFollowed(id: Long): Boolean {
        val response = request("artist/detail/dynamic", mapOf("id" to "$id"))
        return response.optBoolean("followed", response.optJSONObject("data")?.optBoolean("followed", false) ?: false)
    }
    suspend fun followArtist(id: Long, follow: Boolean) {
        request("artist/sub", mapOf("id" to "$id", "t" to if (follow) "1" else "0"))
        withContext(Dispatchers.IO) {
            metadataCache?.removePrefix(cacheScope() + "/artist/sublist/")
        }
    }
    suspend fun songArtists(id: Long): List<SongArtist> =
        parseSongs(request("song/detail", mapOf("ids" to "$id")).optJSONArray("songs") ?: JSONArray()).firstOrNull()?.artists.orEmpty()

    suspend fun songCredits(songId: Long, fallback: Song? = null): SongCreditsData = withContext(Dispatchers.IO) {
        kotlinx.coroutines.coroutineScope {
            val lyricJob = async { request("lyric/new", mapOf("id" to "$songId")) }
            val detailJob = async {
                try {
                    request("song/detail", mapOf("ids" to "$songId"))
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: IOException) {
                    null
                }
            }
            val lyricJson = lyricJob.await()
            val detailJson = detailJob.await()
            val detailSongObj = detailJson?.optJSONArray("songs")?.optJSONObject(0)
            val detailPublishTime = detailSongObj?.optLong("publishTime", 0L) ?: 0L
            val albumId = detailSongObj?.optJSONObject("al")?.optLong("id", 0L)
                ?: detailSongObj?.optJSONObject("album")?.optLong("id", 0L)
                ?: fallback?.albumId
                ?: 0L
            val albumPublishTime = if (detailPublishTime <= 0L && albumId > 0L) {
                try {
                    request("album", mapOf("id" to "$albumId")).optJSONObject("album")?.optLong("publishTime", 0L) ?: 0L
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: IOException) {
                    0L
                }
            } else {
                0L
            }

            val base = SongCreditsParser.parse(
                songId = songId,
                lyricJson = lyricJson,
                detailJson = detailJson,
                fallbackSong = fallback,
                albumPublishTimeMs = albumPublishTime,
            )

            val missingAvatarIds = (base.songwriting + base.production)
                .filter { it.avatarUrl.isBlank() && it.artistId > 0L }
                .map { it.artistId }
                .distinct()
            if (missingAvatarIds.isEmpty()) {
                return@coroutineScope base
            }
            val fetchedAvatars = missingAvatarIds.map { artistId ->
                async {
                    artistId to try {
                        artistArtwork(artistId).replaceFirst("http://", "https://")
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: IOException) {
                        ""
                    }
                }
            }.awaitAll().toMap()

            fun hydrate(list: List<SongCreditPerson>): List<SongCreditPerson> = list.map { person ->
                if (person.avatarUrl.isBlank() && person.artistId > 0L) {
                    val resolved = fetchedAvatars[person.artistId].orEmpty()
                    if (resolved.isNotBlank()) person.copy(avatarUrl = resolved) else person
                } else {
                    person
                }
            }

            base.copy(
                songwriting = hydrate(base.songwriting),
                production = hydrate(base.production),
            )
        }
    }
    private suspend fun optionalArtistAlbums(id: Long): List<CatalogAlbum> = try {
        val response = request("artist/album", mapOf("id" to "$id", "offset" to "0", "limit" to "30"))
        parseAlbums(response.optJSONArray("hotAlbums") ?: JSONArray(), defaultArtistId = id)
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: IOException) { emptyList() }
    suspend fun downloadSource(id: Long, quality: btm.m.auraplayer.playback.StreamQuality): btm.m.auraplayer.playback.DownloadSource {
        val response = request("song/download/url/v1", mapOf("id" to "$id", "level" to quality.level))
        val data = response.optJSONObject("data") ?: throw IOException("DOWNLOAD_UNAVAILABLE")
        val url = data.optString("url").takeIf { it.isNotBlank() && it != "null" } ?: throw IOException("DOWNLOAD_UNAVAILABLE")
        val parsed = url.toHttpUrl()
        val actual = data.optString("level", quality.level)
        require(actual == quality.level) { "DOWNLOAD_QUALITY_UNAVAILABLE" }
        return btm.m.auraplayer.playback.DownloadSource(parsed.newBuilder().scheme("https").build().toString(), data.optString("type"), quality)
    }
    private fun isTrialSong(song: JSONObject?): Boolean {
        val trial = song?.opt("freeTrialInfo") ?: return false
        return trial != JSONObject.NULL && trial.toString().isNotBlank() && trial.toString() != "null"
    }

    private fun usableSongUrl(song: JSONObject?): String? =
        song?.optString("url")?.takeIf { it.isNotBlank() && it != "null" }

    fun resolveBlocking(id: Long, level: String = "standard"): String {
        val urlKey = "${cacheScope()}:$id:$level"
        val now = System.currentTimeMillis()
        synchronized(resolvedUrlCache) {
            resolvedUrlCache[urlKey]?.takeIf { it.expiresAtMs > now }?.let { cached ->
                btm.m.auraplayer.playback.PlaybackStreams.records[id] = cached.info
                return cached.url
            }
        }
        val response = requestBlocking("song/url/v1", mapOf("id" to "$id", "level" to level, "unblock" to "false"))
        val primarySong = response.optJSONArray("data")?.optJSONObject(0) ?: throw IOException("UNAVAILABLE_SONG")
        var selectedSong = primarySong
        var selectedLevel = level

        // If an authenticated VIP session receives a 30s preview or blank URL at a higher tier
        // (for example SVIP-only levels), step down to standard/lossless tiers before giving up.
        if ((isTrialSong(selectedSong) || usableSongUrl(selectedSong) == null) && sanitizedCookie().isNotBlank()) {
            val fallbacks = when (level) {
                "jymaster", "vivid", "dolby", "sky", "jyeffect", "hires" -> listOf("lossless", "exhigh", "standard")
                "lossless" -> listOf("exhigh", "standard")
                "exhigh", "higher" -> listOf("standard")
                else -> emptyList()
            }
            for (fallbackLevel in fallbacks) {
                val candidate = runCatching {
                    requestBlocking("song/url/v1", mapOf("id" to "$id", "level" to fallbackLevel, "unblock" to "false"))
                        .optJSONArray("data")?.optJSONObject(0)
                }.getOrNull() ?: continue
                if (usableSongUrl(candidate) != null && !isTrialSong(candidate)) {
                    selectedSong = candidate
                    selectedLevel = fallbackLevel
                    break
                }
                if (usableSongUrl(selectedSong) == null && usableSongUrl(candidate) != null) {
                    selectedSong = candidate
                    selectedLevel = fallbackLevel
                }
            }
        }

        val isTrial = isTrialSong(selectedSong)
        val streamInfo = btm.m.auraplayer.playback.StreamInfo(
            selectedSong.optString("level", selectedLevel),
            selectedSong.optString("type"),
            selectedSong.optInt("br"),
            selectedSong.optInt("sr"),
            selectedSong.optInt("bitDepth", selectedSong.optInt("bits")),
            isTrial = isTrial,
        )
        btm.m.auraplayer.playback.PlaybackStreams.records[id] = streamInfo
        val url = usableSongUrl(selectedSong) ?: throw IOException("UNAVAILABLE_SONG")
        val parsed = url.toHttpUrl()
        // NetEase occasionally returns HTTP CDN URLs. HTTPS is supported by its CDN.
        val resolved = parsed.newBuilder().scheme("https").build().toString()
        synchronized(resolvedUrlCache) {
            resolvedUrlCache[urlKey] = CachedStreamUrl(resolved, streamInfo, now + STREAM_URL_CACHE_MS)
        }
        return resolved
    }
    private fun parseAccount(profile: JSONObject) = CloudAccount(profile.getLong("userId"), profile.optString("nickname"), profile.optString("avatarUrl"))
    internal fun parseSongs(array: JSONArray): List<Song> = List(array.length()) { i ->
        val o = array.getJSONObject(i)
        val artistData = o.optJSONArray("ar") ?: o.optJSONArray("artists") ?: JSONArray()
        val artists = List(artistData.length()) { index -> artistData.getJSONObject(index).let {
            SongArtist(it.optLong("id"), it.optString("name"), it.optString("picUrl").takeUnless { url -> url == "null" }.orEmpty())
        } }.filter { it.name.isNotBlank() }
        val album = o.optJSONObject("al") ?: o.optJSONObject("album") ?: JSONObject()
        val id = o.getLong("id")
        val vip = o.optInt("fee", 0) == 1
        Song(id, o.optString("name"), artists.joinToString(" / ") { it.name },
            album.optString("name"), album.optLong("id"), artists.firstOrNull()?.id ?: 0,
            o.optLong("dt", o.optLong("duration")), "aura://netease/$id", album.optString("picUrl"), cloud = true, artists = artists, vip = vip)
    }
}
