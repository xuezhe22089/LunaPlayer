package btm.m.auraplayer.data

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/** Official QQ Music endpoints used when no self-hosted QQMusicApi service is configured. */
internal class OfficialQqClient(
    private val cookie: () -> String,
    private val uin: () -> String,
    private val client: OkHttpClient,
    private val uOrigin: String = "https://u.y.qq.com",
    private val cOrigin: String = "https://c.y.qq.com",
) {
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val ua = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36"
    private val trackInfoCache = java.util.concurrent.ConcurrentHashMap<String, QqTrackFileInfo>()

    internal data class QqTrackFileInfo(
        val mediaMid: String,
        val intervalSec: Long,
        val fileJson: JSONObject,
        val qualities: List<btm.m.auraplayer.playback.CloudQuality>,
    )

    internal fun rememberTrackInfo(songmid: String, trackOrFile: JSONObject, intervalSec: Long = 0L) {
        if (songmid.isBlank()) return
        val file = trackOrFile.optJSONObject("file") ?: trackOrFile
        val durationSec = trackOrFile.optLong("interval", intervalSec).coerceAtLeast(0L)
        val mediaMid = file.optString("media_mid").ifBlank { songmid }
        val qualities = QqMusicApi.parseTrackQualities(trackOrFile, durationSec)
        if (qualities.isNotEmpty() || file.has("media_mid")) {
            trackInfoCache[songmid] = QqTrackFileInfo(mediaMid, durationSec, file, qualities)
        }
    }

    internal fun cachedQualities(songmid: String): List<btm.m.auraplayer.playback.CloudQuality> =
        trackInfoCache[songmid]?.qualities.orEmpty()

    internal fun qualityDetails(songmid: String): List<btm.m.auraplayer.playback.CloudQuality> {
        val fetched = runCatching { fetchTrackInfo(songmid) }
        fetched.getOrNull()?.let { info ->
            if (info.qualities.isNotEmpty()) return info.qualities
        }
        val cached = trackInfoCache[songmid]?.qualities.orEmpty()
        if (cached.isNotEmpty()) return cached
        fetched.exceptionOrNull()?.let { throw it }
        return emptyList()
    }

    private fun fetchTrackInfo(songmid: String): QqTrackFileInfo? {
        val primary = runCatching {
            musicu(mapOf("songinfo" to JSONObject().apply {
                put("module", "music.pf_song_detail_svr")
                put("method", "get_song_detail_yqq")
                put("param", JSONObject().apply {
                    put("song_mid", songmid)
                    put("song_type", 0)
                })
            })).optJSONObject("songinfo")?.optJSONObject("data")?.optJSONObject("track_info")
        }
        val primaryTrack = primary.getOrNull()
        if (primaryTrack != null) {
            rememberTrackInfo(songmid, primaryTrack)
            trackInfoCache[songmid]?.takeIf { it.qualities.isNotEmpty() }?.let { return it }
        }
        val fallback = runCatching {
            val url = "$cOrigin/v8/fcg-bin/fcg_play_single_song.fcg?songmid=$songmid&tpl=yqq_song_detail&format=json"
            getJson(url).optJSONArray("data")?.optJSONObject(0)
        }
        val fallbackTrack = fallback.getOrNull()
        if (fallbackTrack != null) {
            rememberTrackInfo(songmid, fallbackTrack)
            trackInfoCache[songmid]?.let { return it }
        }
        if (primary.isFailure && fallback.isFailure) {
            throw (primary.exceptionOrNull() ?: fallback.exceptionOrNull()!!)
        }
        return trackInfoCache[songmid]
    }

    private fun cookies(): Map<String, String> = QqSession(cookie()).cookies

    private fun effectiveUin(session: QqSession = QqSession(cookie())): String {
        return session.uin()
            .ifEmpty { QqSession.normalizeUin(uin()) }.ifEmpty { "0" }
    }

    private fun gtk(): Long = QqSession(cookie()).gtk()

    private fun guid(map: Map<String, String> = cookies()): String =
        map["pgv_pvid"]?.takeIf { it.isNotBlank() } ?: "1234567890"

    private fun getJson(url: String): JSONObject {
        val session = QqSession(cookie())
        val authenticatedUrl = url.toHttpUrl().newBuilder()
            .setQueryParameter("uin", effectiveUin(session))
            .setQueryParameter("g_tk", session.gtk().toString())
            .setQueryParameter("g_tk_new_20200303", session.gtk(modern = true).toString())
            .build()
        val request = Request.Builder().url(authenticatedUrl).get()
            .header("Referer", "https://y.qq.com/")
            .header("User-Agent", ua)
            .header("Accept", "application/json")
            .apply { cookie().takeIf { it.isNotBlank() }?.let { header("Cookie", it) } }
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw CloudApiException(response.code, "HTTP ${response.code}")
            val body = response.body?.string().orEmpty().trim()
            val cleaned = if (body.startsWith("callback(") && body.endsWith(")")) body.substring(9, body.length - 1) else body
            return try { JSONObject(cleaned.ifEmpty { "{}" }) } catch (_: Exception) { throw IOException("INVALID_RESPONSE") }
        }
    }

    private fun musicu(blocks: Map<String, JSONObject>, authenticated: Boolean = true): JSONObject {
        val cookieHeader = if (authenticated) cookie() else ""
        val payload = JSONObject()
        if (authenticated) {
            val session = QqSession(cookieHeader)
            payload.put("comm", JSONObject().apply {
                put("ct", 24)
                put("cv", 0)
                put("format", "json")
                put("uin", effectiveUin(session))
                put("g_tk", session.gtk())
                put("g_tk_new_20200303", session.gtk(modern = true))
            })
        }
        blocks.forEach { (k, v) -> payload.put(k, v) }
        val request = Request.Builder().url("$uOrigin/cgi-bin/musicu.fcg").post(payload.toString().toRequestBody(jsonMedia))
            .header("Referer", "https://y.qq.com/")
            .header("Origin", "https://y.qq.com")
            .header("User-Agent", ua)
            .apply { if (cookieHeader.isNotBlank()) header("Cookie", cookieHeader) }
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw CloudApiException(response.code, "HTTP ${response.code}")
            val json = try { JSONObject(response.body?.string().orEmpty()) } catch (_: Exception) { throw IOException("INVALID_RESPONSE") }
            val code = json.optInt("code", 0)
            if (code != 0) throw CloudApiException(code, "QQ API $code")
            return json
        }
    }

    internal fun catalogRequest(module: String, method: String, params: Map<String, Any> = emptyMap()): JSONObject {
        val block = JSONObject().put("module", module).put("method", method).put("param", JSONObject(params))
        val result = musicu(mapOf("req_0" to block)).optJSONObject("req_0") ?: throw IOException("INVALID_RESPONSE")
        val code = result.optInt("code")
        if (code != 0) throw CloudApiException(code, "QQ API $code")
        return result.optJSONObject("data") ?: throw IOException("INVALID_RESPONSE")
    }

    internal fun catalogSearch(query: String, category: String, type: Int, page: Int, pageSize: Int): JSONObject {
        val url = "$cOrigin/soso/fcgi-bin/client_search_cp".toHttpUrl().newBuilder()
            .addQueryParameter("format", "json")
            .addQueryParameter("w", query)
            .addQueryParameter("p", page.toString())
            .addQueryParameter("n", pageSize.toString())
            .addQueryParameter("t", type.toString())
            .addQueryParameter("cr", "1")
            .build()
        val response = getJson(url.toString())
        val code = response.optInt("code")
        if (code != 0) throw CloudApiException(code, "QQ API $code")
        return response.optJSONObject("data")?.optJSONObject(category) ?: JSONObject()
    }

    private fun profileHomepage(self: Boolean = false): JSONObject {
        val effUin = effectiveUin()
        val userId = if (self) "0" else effUin
        val url = "$cOrigin/rsc/fcgi-bin/fcg_get_profile_homepage.fcg?cid=205360838&ct=24&cv=4747474&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&userid=$userId&reqfrom=1&reqtype=0&hostUin=0&loginUin=$effUin"
        val json = getJson(url)
        val code = json.optInt("code", 0)
        if (code == 1000 || code == 200003) throw CloudApiException(301, "SESSION_EXPIRED")
        if (code != 0) throw CloudApiException(code, "QQ API $code")
        return json
    }

    fun account(): CloudAccount {
        val session = QqSession(cookie())
        val effUin = effectiveUin(session)
        if (!session.hasCredentials) throw CloudApiException(301, "LOGIN_REQUIRED")
        // userid=0 asks for the authenticated user rather than a possibly public profile.
        val creator = profileHomepage(self = true).optJSONObject("data")?.optJSONObject("creator")
            ?: throw IOException("INVALID_RESPONSE")
        val id = creator.optLong("uin", effUin.toLongOrNull() ?: 0L).takeIf { it > 0L } ?: (effUin.toLongOrNull() ?: 0L)
        val nick = creator.optString("nick").ifBlank { "QQ $effUin" }
        val avatar = creator.optString("headpic")
            .ifBlank { creator.optString("logo") }
            .ifBlank { if (id > 0L) "https://q.qlogo.cn/g?b=qq&nk=$id&s=640" else "" }
            .https()
        return CloudAccount(id, nick, avatar)
    }

    fun vipInfo(): CloudVipInfo {
        val session = QqSession(cookie())
        if (!session.hasCredentials) return CloudVipInfo()
        val data = runCatching { profileHomepage(self = true).optJSONObject("data") }.getOrNull()
        val creator = data?.optJSONObject("creator") ?: return CloudVipInfo()
        val lvInfo = creator.optJSONArray("lvinfo")
        if (lvInfo != null && lvInfo.length() > 0) {
            var bestLabel = ""
            var bestTier = ""
            var bestLevel = 0
            for (i in 0 until lvInfo.length()) {
                val item = lvInfo.optJSONObject(i) ?: continue
                val icon = item.optString("iconurl").lowercase()
                val text = (item.optString("name") + " " + item.optString("title") + " " + icon).lowercase()
                val level = item.optInt("level", item.optInt("lv", 0)).coerceAtLeast(0)
                when {
                    "svip" in text || "super" in text || "超级会员" in text -> {
                        bestLabel = "超级会员"; bestTier = "qq_svip"; bestLevel = maxOf(bestLevel, level)
                    }
                    "year" in text || "luxury" in text || "豪华绿钻" in text || "g_vip" in text -> {
                        if (bestTier != "qq_svip") {
                            bestLabel = "豪华绿钻"; bestTier = "qq_green"; bestLevel = maxOf(bestLevel, level)
                        }
                    }
                    "green" in text || "绿钻" in text || "vip" in text -> {
                        if (bestTier.isEmpty()) {
                            bestLabel = "绿钻"; bestTier = "qq_green"; bestLevel = maxOf(bestLevel, level)
                        }
                    }
                }
            }
            if (bestLabel.isNotEmpty()) {
                return CloudVipInfo(label = bestLabel, level = bestLevel, tier = bestTier, active = true)
            }
        }
        val vipFlag = creator.optInt("isVip", creator.optInt("vip", 0))
        if (vipFlag > 0) {
            return CloudVipInfo(label = "绿钻", level = creator.optInt("vip_level", 0), tier = "qq_green", active = true)
        }
        return CloudVipInfo()
    }

    fun subscribedAlbums(offset: Int = 0, limit: Int = 30, parseAlbums: (JSONArray) -> List<CatalogAlbum>): CloudPage<CatalogAlbum> {
        val effUin = effectiveUin()
        if (effUin == "0") return CloudPage(emptyList(), offset, false, 0)
        val url = "$cOrigin/fav/fcgi-bin/fcg_get_profile_order_asset.fcg?ct=24&cv=4747474&cid=205360956&userid=$effUin&reqtype=2&sin=$offset&ein=${offset + limit - 1}&format=json&g_tk=${gtk()}"
        val json = getJson(url)
        if (json.optInt("code", 0) != 0) return CloudPage(emptyList(), offset, false, 0)
        val data = json.optJSONObject("data") ?: JSONObject()
        val list = data.optJSONArray("albumlist") ?: JSONArray()
        val albums = parseAlbums(list).distinctBy { it.remoteId.ifBlank { it.id.toString() } }
        val total = data.optInt("totalalbumnum", 0)
        val next = offset + list.length()
        val hasMore = list.length() > 0 && if (total > 0) next < total else list.length() >= limit
        return CloudPage(albums, next, hasMore, total.takeIf { it > 0 })
    }

    fun purchasedAlbums(offset: Int = 0, limit: Int = 30): CloudPage<CloudPurchasedAlbum> {
        val effUin = effectiveUin()
        if (effUin == "0") return CloudPage(emptyList(), offset, false, 0)
        val resp = runCatching {
            musicu(mapOf("req_0" to JSONObject().apply {
                put("module", "digitalAlbum.DigitalAlbumConsumeSvr")
                put("method", "GetBuyAlbumList")
                put("param", JSONObject().apply {
                    put("uin", effUin)
                    put("start", offset)
                    put("num", limit)
                })
            }))
        }.getOrNull() ?: return CloudPage(emptyList(), offset, false, 0)
        val data = resp.optJSONObject("req_0")?.optJSONObject("data") ?: return CloudPage(emptyList(), offset, false, 0)
        val list = data.optJSONArray("album_list")
            ?: data.optJSONArray("albumList")
            ?: data.optJSONArray("list")
            ?: JSONArray()
        val items = (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val mid = o.optString("album_mid", o.optString("albumMid", o.optString("mid")))
            val id = o.optLong("album_id", o.optLong("albumId", o.optLong("id", 0L)))
            val title = o.optString("album_name", o.optString("albumName", o.optString("name")))
            if ((id <= 0L && mid.isBlank()) || title.isBlank()) return@mapNotNull null
            val artwork = o.optString("pic_url", o.optString("cover"))
                .ifBlank { if (mid.isNotBlank()) "https://y.gtimg.cn/music/photo_new/T002R300x300M000$mid.jpg" else "" }
                .https()
            CloudPurchasedAlbum(
                id = if (id > 0L) id else mid.hashCode().toLong().and(0x7fffffffL),
                title = title,
                artist = o.optString("singer_name", o.optString("singerName")),
                artwork = artwork,
                boughtTime = o.optLong("buy_time", 0L) * 1000L,
                amount = o.optInt("buy_num", 1).coerceAtLeast(1),
                provider = PROVIDER_QQ,
                remoteId = mid,
            )
        }.distinctBy { it.remoteId.ifBlank { it.id.toString() } }
        val total = data.optInt("total", items.size)
        val next = offset + list.length()
        return CloudPage(items, next, list.length() > 0 && next < total, total.takeIf { it > 0 })
    }

    fun purchasedSongs(offset: Int = 0, limit: Int = 50, parseSongs: (JSONArray) -> List<Song>): CloudPage<Song> {
        val effUin = effectiveUin()
        if (effUin == "0") return CloudPage(emptyList(), offset, false, 0)
        val candidates = listOf(
            Triple("music.musicasset.BuySongReadServer", "GetBuySongList", JSONObject().apply {
                put("uin", effUin); put("start", offset); put("num", limit)
            }),
            Triple("digitalAlbum.DigitalAlbumConsumeSvr", "GetBuySingleList", JSONObject().apply {
                put("uin", effUin); put("start", offset); put("num", limit)
            }),
            Triple("music.pay.PaySongSvr", "GetBuySongList", JSONObject().apply {
                put("uin", effUin); put("start", offset); put("num", limit)
            }),
        )
        for ((module, method, param) in candidates) {
            val resp = runCatching {
                musicu(mapOf("req_0" to JSONObject().apply {
                    put("module", module)
                    put("method", method)
                    put("param", param)
                }))
            }.getOrNull() ?: continue
            val req = resp.optJSONObject("req_0") ?: continue
            if (req.optInt("code", -1) != 0) continue
            val data = req.optJSONObject("data") ?: continue
            val rawList = data.optJSONArray("song_list")
                ?: data.optJSONArray("songList")
                ?: data.optJSONArray("songlist")
                ?: data.optJSONArray("v_song")
                ?: data.optJSONArray("list")
                ?: continue
            val normalized = JSONArray()
            for (i in 0 until rawList.length()) {
                val entry = rawList.optJSONObject(i) ?: continue
                normalized.put(entry.optJSONObject("song_info") ?: entry.optJSONObject("songInfo") ?: entry)
            }
            val songs = parseSongs(normalized).distinctBy { it.key }
            val total = data.optInt("total", songs.size)
            val next = offset + rawList.length()
            return CloudPage(songs, next, rawList.length() > 0 && next < total, total.takeIf { it > 0 })
        }
        return CloudPage(emptyList(), offset, false, 0)
    }

    fun playlists(): CloudPage<CloudPlaylist> {
        val effUin = effectiveUin()
        if (effUin == "0") return CloudPage(emptyList(), 0, false, 0)
        val ownerId = effUin.toLongOrNull() ?: 0L
        val gTk = gtk()
        val result = mutableListOf<CloudPlaylist>()
        // 1. "我喜欢" playlist from profile homepage (often has tid == 0 in created_diss).
        runCatching {
            val myMusic = profileHomepage().optJSONObject("data")?.optJSONArray("mymusic") ?: JSONArray()
            for (i in 0 until myMusic.length()) {
                val item = myMusic.getJSONObject(i)
                val id = item.optLong("id")
                if (id > 0L) result += CloudPlaylist(
                    id = id,
                    name = item.optString("title").ifBlank { "我喜欢的音乐" },
                    count = item.optInt("num0"),
                    artwork = item.optString("picurl").https(),
                    specialType = 5,
                    creatorId = ownerId,
                    provider = PROVIDER_QQ,
                )
            }
        }
        // 2. Created playlists.
        runCatching {
            val url = "$cOrigin/rsc/fcgi-bin/fcg_user_created_diss?hostuin=$effUin&sin=0&size=200&r=${System.currentTimeMillis()}&g_tk=$gTk&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0"
            val json = getJson(url)
            if (json.optInt("code", 0) == 0) {
                val list = json.optJSONObject("data")?.optJSONArray("disslist") ?: JSONArray()
                for (i in 0 until list.length()) {
                    val o = list.getJSONObject(i)
                    val id = o.optLong("tid", o.optLong("dissid"))
                    if (id > 0L) result += CloudPlaylist(
                        id = id,
                        name = o.optString("diss_name", o.optString("dissname")),
                        count = o.optInt("song_cnt", o.optInt("songnum")),
                        artwork = o.optString("diss_cover", o.optString("imgurl")).https(),
                        specialType = if (o.optInt("dirid") == 201) 5 else 0,
                        creatorId = ownerId,
                        provider = PROVIDER_QQ,
                    )
                }
            }
        }
        // 3. Collected / subscribed playlists.
        runCatching {
            val url = "$cOrigin/fav/fcgi-bin/fcg_get_profile_order_asset.fcg?ct=24&cv=4747474&cid=205360956&userid=$effUin&reqtype=3&sin=0&ein=50&format=json&g_tk=$gTk"
            val json = getJson(url)
            if (json.optInt("code", 0) == 0) {
                val list = json.optJSONObject("data")?.optJSONArray("cdlist") ?: JSONArray()
                for (i in 0 until list.length()) {
                    val o = list.getJSONObject(i)
                    val id = o.optLong("dissid", o.optLong("tid"))
                    if (id > 0L) result += CloudPlaylist(
                        id = id,
                        name = o.optString("dissname", o.optString("diss_name")),
                        count = o.optInt("songnum", o.optInt("song_cnt")),
                        artwork = o.optString("logo", o.optString("diss_cover")).https(),
                        provider = PROVIDER_QQ,
                    )
                }
            }
        }
        val items = result.distinctBy { it.id }
        return CloudPage(items, items.size, false, items.size)
    }

    fun dailyPlaylistId(): Long? {
        val request = Request.Builder().url("$cOrigin/node/musicmac/v6/index.html")
            .header("Referer", "https://y.qq.com/")
            .header("User-Agent", ua)
            .apply { cookie().takeIf { it.isNotBlank() }?.let { header("Cookie", it) } }
            .build()
        val html = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw CloudApiException(response.code, "HTTP ${response.code}")
            response.body?.string().orEmpty()
        }
        val forYou = html.substringAfter("mod_for_u", "").substringBefore("</ul>")
        return Regex("""<li\b[^>]*>(.*?)</li>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(forYou).firstNotNullOfOrNull { item ->
                if (!Regex("""今日私享|每日推荐|每日30首|Daily\s*30""", RegexOption.IGNORE_CASE).containsMatchIn(item.value)) {
                    return@firstNotNullOfOrNull null
                }
                Regex("""data-rid\s*=\s*["'](\d+)["']""").find(item.value)?.groupValues?.get(1)?.toLongOrNull()
            }
    }

    fun recommendedPlaylists(): List<CloudPlaylist> {
        val url = "$cOrigin/splcloud/fcgi-bin/fcg_get_diss_by_tag.fcg?picmid=1&rnd=${System.currentTimeMillis()}&g_tk=5381&loginUin=0&hostUin=0&format=json&inCharset=utf8&outCharset=utf-8&notice=0&platform=yqq.json&needNewCode=0&categoryId=10000000&sortId=5&sin=0&ein=29"
        val json = getJson(url)
        if (json.optInt("code", 0) != 0) return emptyList()
        val list = json.optJSONObject("data")?.optJSONArray("list") ?: JSONArray()
        return List(list.length()) { i ->
            val o = list.getJSONObject(i)
            CloudPlaylist(
                id = o.optLong("dissid", o.optLong("tid")),
                name = o.optString("dissname", o.optString("diss_name")),
                count = o.optInt("songnum", o.optInt("song_cnt")),
                artwork = o.optString("imgurl", o.optString("diss_cover")).https(),
                provider = PROVIDER_QQ,
            )
        }.filter { it.id > 0 }
    }

    fun playlistSongs(id: Long, offset: Int, parseSongs: (JSONArray) -> List<Song>): CloudPage<Song> {
        val pageSize = 100
        val effUin = effectiveUin().toLongOrNull() ?: 0L
        val modern = runCatching {
            catalogRequest("music.srfDissInfo.aiDissInfo", "uniform_get_Dissinfo", mapOf(
                "disstid" to id,
                "login_uin" to effUin,
                "tag" to 1,
                "userinfo" to 1,
                "song_begin" to offset,
                "song_num" to pageSize,
            ))
        }.getOrNull()?.takeIf { data ->
            val rows = data.optJSONArray("songlist")
            data.optInt("code") == 0 && rows != null && (offset > 0 || rows.length() > 0)
        }
        val data = modern ?: run {
            val url = "$cOrigin/qzone/fcg-bin/fcg_ucc_getcdinfo_byids_cp.fcg?type=1&json=1&utf8=1&onlysong=0&new_format=1&disstid=$id&song_begin=$offset&song_num=$pageSize&format=json&inCharset=utf8&outCharset=utf-8&platform=yqq.json&needNewCode=0"
            val json = getJson(url)
            val code = json.optInt("code")
            if (code != 0) throw CloudApiException(code, "QQ API $code")
            json.optJSONArray("cdlist")?.optJSONObject(0) ?: throw IOException("INVALID_RESPONSE")
        }
        val rows = data.optJSONArray("songlist") ?: throw IOException("INVALID_RESPONSE")
        val directoryCount = data.optJSONObject("dirinfo")?.optInt("songnum", -1) ?: data.optInt("songnum", -1)
        val total = data.optInt("total_song_num", directoryCount).takeIf { it >= 0 }
        // Offsets count remote rows, including tracks skipped by the parser.
        val nextOffset = offset + rows.length()
        val hasMore = rows.length() > 0 && (data.optInt("hasmore") == 1 || (total != null && nextOffset < total))
        return CloudPage(parseSongs(rows).distinctBy { it.key }, nextOffset, hasMore, total)
    }

    fun search(
        query: String, offset: Int, pageSize: Int, parseSongs: (JSONArray) -> List<Song>, lyrics: Boolean = false,
    ): CloudPage<Song> {
        val page = offset + 1
        val resp = musicu(mapOf("req_1" to JSONObject().apply {
            put("module", "music.search.SearchCgiService")
            put("method", "DoSearchForQQMusicDesktop")
            put("param", JSONObject().apply {
                put("grp", 1)
                put("num_per_page", pageSize)
                put("page_num", page)
                put("query", query)
                put("search_type", if (lyrics) 7 else 0)
            })
        }), authenticated = !lyrics)
        val result = resp.optJSONObject("req_1")
        val code = result?.optInt("code") ?: 0
        if (code != 0) throw CloudApiException(code, "QQ API $code")
        val data = result?.optJSONObject("data") ?: JSONObject()
        val songObj = data.optJSONObject("body")?.optJSONObject("song") ?: JSONObject()
        val rows = songObj.optJSONArray("list") ?: JSONArray()
        val matches = if (lyrics) JSONArray().apply {
            for (index in 0 until rows.length()) {
                val row = rows.optJSONObject(index) ?: continue
                // The service also returns title-only hits, with the lyric excerpt left empty.
                if ((row.opt("lyric") as? String).isNullOrBlank()) continue
                put(row)
            }
        } else rows
        val meta = data.optJSONObject("meta")
        val total = meta?.optInt("sum") ?: data.optInt("totalnum", 0)
        val songs = parseSongs(matches)
        val hasMore = if (lyrics && meta?.has("nextpage") == true) {
            meta.optInt("nextpage") > page
        } else {
            (if (lyrics) rows.length() > 0 else songs.isNotEmpty()) && (total == 0 || page * pageSize < total)
        }
        return CloudPage(songs, page, hasMore, total.takeIf { it > 0 })
    }

    fun resolveBlocking(songmid: String, level: String = "standard"): String {
        val map = cookies()
        val effUin = effectiveUin()
        var info = trackInfoCache[songmid]
        if (info == null && level != "standard") {
            info = runCatching { fetchTrackInfo(songmid) }.getOrNull()
        }
        val mediaMid = info?.mediaMid?.takeIf { it.isNotBlank() } ?: songmid
        val file = info?.fileJson
        fun hasSize(vararg keys: String): Boolean {
            if (file == null) return true
            val present = keys.any { file.has(it) }
            return !present || keys.any { file.optLong(it, 0L) > 0L }
        }
        fun hasNewSize(index: Int): Boolean {
            if (file == null || !file.has("size_new")) return true
            val arr = file.optJSONArray("size_new") ?: return true
            return arr.optLong(index, 0L) > 0L
        }
        val candidates = buildList<String?> {
            when (level) {
                "jymaster" -> {
                    if (hasNewSize(0)) add("AI00$mediaMid.flac")
                    if (hasSize("size_hires")) add("RS01$mediaMid.flac")
                    if (hasSize("size_flac")) add("F000$mediaMid.flac")
                    if (hasSize("size_320mp3", "size_320")) add("M800$mediaMid.mp3")
                    if (hasSize("size_192ogg")) add("O600$mediaMid.ogg")
                    if (hasSize("size_128mp3", "size_128")) add("M500$mediaMid.mp3")
                    add(null)
                }
                "vivid" -> {
                    if (hasNewSize(2)) add("Q001$mediaMid.flac")
                    if (hasNewSize(1)) add("Q000$mediaMid.flac")
                    if (hasSize("size_hires")) add("RS01$mediaMid.flac")
                    if (hasSize("size_flac")) add("F000$mediaMid.flac")
                    if (hasSize("size_320mp3", "size_320")) add("M800$mediaMid.mp3")
                    if (hasSize("size_128mp3", "size_128")) add("M500$mediaMid.mp3")
                    add(null)
                }
                "jyeffect" -> {
                    if (hasNewSize(1)) add("Q000$mediaMid.flac")
                    if (hasSize("size_hires")) add("RS01$mediaMid.flac")
                    if (hasSize("size_flac")) add("F000$mediaMid.flac")
                    if (hasSize("size_320mp3", "size_320")) add("M800$mediaMid.mp3")
                    if (hasSize("size_128mp3", "size_128")) add("M500$mediaMid.mp3")
                    add(null)
                }
                "hires", "sky", "dolby" -> {
                    if (hasSize("size_hires")) add("RS01$mediaMid.flac")
                    if (hasSize("size_flac")) add("F000$mediaMid.flac")
                    if (hasSize("size_320mp3", "size_320")) add("M800$mediaMid.mp3")
                    if (hasSize("size_192ogg")) add("O600$mediaMid.ogg")
                    if (hasSize("size_128mp3", "size_128")) add("M500$mediaMid.mp3")
                    add(null)
                }
                "lossless" -> {
                    if (hasSize("size_flac")) add("F000$mediaMid.flac")
                    if (hasSize("size_320mp3", "size_320")) add("M800$mediaMid.mp3")
                    if (hasSize("size_192ogg")) add("O600$mediaMid.ogg")
                    if (hasSize("size_128mp3", "size_128")) add("M500$mediaMid.mp3")
                    add(null)
                }
                "exhigh" -> {
                    if (hasSize("size_320mp3", "size_320")) add("M800$mediaMid.mp3")
                    if (hasSize("size_192ogg")) add("O600$mediaMid.ogg")
                    if (hasSize("size_128mp3", "size_128")) add("M500$mediaMid.mp3")
                    add(null)
                }
                "higher" -> {
                    if (hasSize("size_192ogg")) add("O600$mediaMid.ogg")
                    if (hasSize("size_192aac")) add("C600$mediaMid.m4a")
                    if (hasSize("size_128mp3", "size_128")) add("M500$mediaMid.mp3")
                    add(null)
                }
                else -> {
                    if (info != null) {
                        if (hasSize("size_128mp3", "size_128")) add("M500$mediaMid.mp3")
                        if (hasSize("size_96aac", "size_48aac")) add("C400$mediaMid.m4a")
                    }
                    add(null)
                }
            }
        }.distinct()

        for (filename in candidates) {
            val resp = runCatching {
                musicu(mapOf("req_0" to JSONObject().apply {
                    put("module", "vkey.GetVkeyServer")
                    put("method", "CgiGetVkey")
                    put("param", JSONObject().apply {
                        put("guid", guid(map))
                        put("songmid", JSONArray().put(songmid))
                        put("songtype", JSONArray().put(0))
                        if (filename != null) put("filename", JSONArray().put(filename))
                        put("uin", effUin)
                        put("loginflag", 1)
                        put("platform", "20")
                    })
                }))
            }.getOrNull() ?: continue
            val data = resp.optJSONObject("req_0")?.optJSONObject("data") ?: continue
            val purl = data.optJSONArray("midurlinfo")?.optJSONObject(0)?.optString("purl").orEmpty()
            if (purl.isBlank()) continue
            val sip = data.optJSONArray("sip")?.optString(0)?.takeIf { it.isNotBlank() } ?: "https://isure.stream.qqmusic.qq.com/"
            val resolved = sip.https().trimEnd('/') + "/" + purl.trimStart('/')
            btm.m.auraplayer.playback.PlaybackStreams.qqRecords[songmid] =
                QqMusicApi.streamInfoFromUrl(resolved, level, info?.qualities.orEmpty())
            return resolved
        }
        throw IOException("UNAVAILABLE_SONG")
    }

    fun albumTracks(albumMidOrId: String, parseSongs: (JSONArray) -> List<Song>): List<Song> {
        val data = albumSongs(albumMidOrId, 0, 100)
        val rows = data.optJSONArray("songList") ?: data.optJSONArray("songlist") ?: data.optJSONArray("list")
        return parseSongs(rows ?: throw IOException("INVALID_RESPONSE"))
    }

    internal fun albumSongs(id: String, offset: Int, limit: Int): JSONObject =
        catalogRequest("music.musichallAlbum.AlbumSongList", "GetAlbumSongList", buildMap {
            id.toLongOrNull()?.let { put("albumId", it) } ?: put("albumMid", id)
            put("begin", offset)
            put("num", limit)
            put("order", 2)
        })

    fun artistAlbums(
        singerMidOrId: String,
        offset: Int,
        pageSize: Int,
        parseAlbums: (JSONArray) -> List<CatalogAlbum>,
    ): CloudPage<CatalogAlbum> {
        val resp = musicu(mapOf("req_0" to JSONObject().apply {
            put("module", "music.musichallAlbum.AlbumListServer")
            put("method", "GetAlbumList")
            put("param", JSONObject().apply {
                singerMidOrId.toLongOrNull()?.let { put("singerId", it) } ?: put("singerMid", singerMidOrId)
                put("begin", offset)
                put("num", pageSize)
                put("order", 0)
            })
        }))
        val data = resp.optJSONObject("req_0")?.optJSONObject("data") ?: JSONObject()
        val array = data.optJSONArray("albumList") ?: data.optJSONArray("list") ?: JSONArray()
        val total = data.optInt("total", 0)
        val next = offset + array.length()
        val hasMore = array.length() > 0 && if (total > 0) next < total else array.length() >= pageSize
        return CloudPage(parseAlbums(array), next, hasMore, total.takeIf { it > 0 })
    }
    fun subscribeAlbum(albumMidOrId: String, subscribe: Boolean) {
        val method = if (subscribe) "AddFavAlbum" else "DelFavAlbum"
        val param = JSONObject().apply {
            albumMidOrId.toLongOrNull()?.let { put("v_albumId", JSONArray().put(it)) }
                ?: put("v_albumMid", JSONArray().put(albumMidOrId))
        }
        val response = musicu(mapOf("fav" to JSONObject().apply {
            put("module", "music.musicasset.AlbumFavWriteServer")
            put("method", method)
            put("param", param)
        }))
        val result = response.optJSONObject("fav") ?: throw IOException("INVALID_RESPONSE")
        val code = result.optInt("code")
        if (code != 0) throw CloudApiException(code, "QQ API $code")
    }

    private fun String.https() = if (startsWith("http://")) "https://" + removePrefix("http://") else this
}
