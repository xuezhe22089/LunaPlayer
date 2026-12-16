package btm.m.auraplayer.data

import btm.m.auraplayer.playback.PlaybackStreams
import btm.m.auraplayer.playback.StreamInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.security.MessageDigest

/** Provider id stored on [Song.provider] / [CloudPlaylist.provider] for 波点音乐. */
const val PROVIDER_BODIAN = "bodian"

/**
 * 波点音乐桌面协议会话。凭据是 uid + token，不是 cookie；没有 Web 登录入口，
 * 只能由 [BodianApi] 的二维码流程取得。
 */
data class BodianSession(
    val uid: String,
    val token: String,
    val nickname: String = "",
    val avatar: String = "",
) {
    val hasCredentials: Boolean get() = uid.isNotBlank() && token.isNotBlank()

    fun encode(): String = JSONObject()
        .put("uid", uid)
        .put("token", token)
        .put("nickname", nickname)
        .put("avatar", avatar)
        .toString()

    companion object {
        val EMPTY = BodianSession("", "")

        fun decode(raw: String): BodianSession {
            if (raw.isBlank()) return EMPTY
            val json = runCatching { JSONObject(raw) }.getOrNull() ?: return EMPTY
            return BodianSession(
                uid = json.optString("uid"),
                token = json.optString("token"),
                nickname = json.optString("nickname"),
                avatar = json.optString("avatar"),
            )
        }
    }
}

class BodianException(val code: Int, message: String) : IOException(message)

/**
 * 波点音乐客户端（桌面端 `plat=win` 协议）。签名是 `kuwotest` 加盐的 MD5，请求头带
 * devid / qimei36 设备指纹。协议不允许 GET 带 body，播放类接口只把 body 参与签名、
 * 不实际发送，该行为已用真实账号联调确认。
 */
class BodianApi(
    private val deviceId: () -> String,
    private val session: () -> BodianSession?,
    private val client: OkHttpClient = CloudHttpClient.api,
) {
    companion object {
        private const val ORIGIN = "https://bd-api.kuwo.cn"
        private const val DESKTOP_UA = "Dart/3.3 (dart:io)"
        private val QR_TTL_MS = 5 * 60 * 1000L
        private const val AUDIO_TTL_MS = 3 * 60 * 1000L
        private val JSON_MEDIA = "application/json".toMediaType()
        private const val HEX = "0123456789abcdef"

        /** 红心歌单的 sourceType。 */
        const val SOURCE_FOND = "5"

        /** 每页条数，页号换算依赖它。 */
        private const val PAGE_SIZE = 40

        /** 二维码落地页，手机端据此拉起波点 App 的确认页。 */
        const val QR_LANDING = "https://bodian-oia.kuwo.cn/bodian/download.html?pageName=login_pc&pt=3&id="

        internal fun md5(value: String): String {
            val digest = MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            val out = CharArray(digest.size * 2)
            digest.forEachIndexed { i, byte ->
                val v = byte.toInt() and 0xFF
                out[i * 2] = HEX[v ushr 4]
                out[i * 2 + 1] = HEX[v and 0x0F]
            }
            return String(out)
        }

        /**
         * 按 application/x-www-form-urlencoded 编码，与桌面端 URLSearchParams 对齐：空格为 `+`、
         * `*` 不编码、`~` 必须编码。Java 的 URLEncoder 在这两点上正好相反，因此手写。
         */
        internal fun formEncode(value: String): String = buildString {
            for (byte in value.toByteArray(Charsets.UTF_8)) {
                val code = byte.toInt() and 0xFF
                val ch = code.toChar()
                when {
                    ch in 'a'..'z' || ch in 'A'..'Z' || ch in '0'..'9' -> append(ch)
                    ch == '*' || ch == '-' || ch == '.' || ch == '_' -> append(ch)
                    code == 0x20 -> append('+')
                    else -> {
                        append('%')
                        append(HEX[code ushr 4].uppercaseChar())
                        append(HEX[code and 0x0F].uppercaseChar())
                    }
                }
            }
        }

        /** 种子是「编码后 query 里的字母数字排序拼接」，存在 body 时再拼 `md5(body+kuwotest)`。 */
        internal fun sign(encodedQuery: String, path: String, body: String): String {
            val filtered = encodedQuery.filter { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
            var seed = "kuwotest" + filtered.toCharArray().sorted().joinToString("")
            if (body.isNotEmpty()) seed += md5(body + "kuwotest")
            return md5(seed + path)
        }
    }

    private val pendingQr = HashMap<String, Long>()

    /** 直链有时效，短缓存避免同一首歌每次 seek 都重新请求。 */
    private val audioCache = HashMap<String, Pair<String, Long>>()

    private fun desktopHeaders(active: BodianSession?): Map<String, String> = buildMap {
        put("User-Agent", DESKTOP_UA)
        put("plat", "win")
        put("channel", "W1")
        put("ver", "1.1.7")
        put("svrver", "13")
        put("api-ver", "application/json")
        put("brand", "Windows")
        put("net", "wifi")
        val id = deviceId()
        put("devid", id)
        put("qimei36", id)
        put("Content-Type", "application/json")
        if (active != null) {
            put("uid", active.uid)
            put("token", active.token)
        }
    }

    /** 阻塞实现：播放链路在 ResolvingDataSource 里同步调用，不能是挂起函数。 */
    private fun executeSync(
        path: String,
        params: Map<String, String>,
        body: JSONObject?,
        method: String,
    ): JSONObject {
        val active = session()?.takeIf { it.hasCredentials }
        val query = LinkedHashMap<String, String>()
        query.putAll(params)
        query["uid"] = active?.uid ?: "-1"
        query["token"] = active?.token.orEmpty()
        val bodyText = body?.toString().orEmpty()
        query["timestamp"] = System.currentTimeMillis().toString()
        val unsigned = query.entries.joinToString("&") { "${formEncode(it.key)}=${formEncode(it.value)}" }
        query["sign"] = sign(unsigned, path, bodyText)
        val queryString = query.entries.joinToString("&") { "${formEncode(it.key)}=${formEncode(it.value)}" }
        val builder = Request.Builder().url((ORIGIN + path + "?" + queryString).toHttpUrl())
        desktopHeaders(active).forEach { (key, value) -> builder.header(key, value) }
        // OkHttp 不允许 GET 携带 body；协议侧只校验 query 与签名，实测不带 body 仍返回 200。
        val request = if (method == "POST") {
            builder.post(bodyText.toRequestBody(JSON_MEDIA)).build()
        } else {
            builder.get().build()
        }
        val payload = client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw BodianException(response.code, "波点请求失败（HTTP ${response.code}）")
            response.body?.string().orEmpty()
        }
        val json = runCatching { JSONObject(payload) }
            .getOrElse { throw BodianException(-1, "波点返回了无法解析的响应") }
        val code = json.optInt("code", -1)
        if (code != 200) throw BodianException(code, json.optString("msg").ifBlank { describe(code) })
        return json.optJSONObject("data") ?: JSONObject()
    }

    private suspend fun execute(
        path: String,
        params: Map<String, String>,
        body: JSONObject?,
        method: String,
    ): JSONObject = withContext(Dispatchers.IO) { executeSync(path, params, body, method) }

    private fun describe(code: Int): String = when (code) {
        407 -> "由于版权保护，该资源仅限中国大陆地区使用"
        11012 -> "波点登录状态已失效，请重新扫码登录"
        11027 -> "已扫码，等待手机确认"
        20018 -> "该歌曲当前账号无播放权限"
        else -> "波点请求被拒绝（code $code）"
    }

    // ---------- 扫码登录 ----------

    /** 申请二维码 key，有效期 5 分钟。 */
    suspend fun qrKey(): String {
        pendingQr.clear()
        val key = execute("/api/ucenter/login/qrCode", emptyMap(), null, "GET").optString("qrCode")
        if (key.isBlank()) throw BodianException(-1, "波点未返回二维码")
        pendingQr[key] = System.currentTimeMillis() + QR_TTL_MS
        return key
    }

    fun qrLandingUrl(key: String): String = QR_LANDING + key

    /** 1 等待、2 过期、3 已确认。 */
    suspend fun qrStatus(key: String): Int {
        val expiresAt = pendingQr[key] ?: return 2
        if (expiresAt <= System.currentTimeMillis()) {
            pendingQr.remove(key)
            return 2
        }
        return execute("/api/ucenter/login/qrCodeStatus", mapOf("qrCode" to key), null, "GET")
            .optInt("status", 1)
    }

    /**
     * status 为 3 时换取 uid/token。已扫码未确认会返回 11027，调用方应继续等待而非报错；
     * `authType` 必须是 10，历史值 9 会换到别的账号。
     */
    suspend fun exchangeQr(key: String): BodianSession {
        val data = execute(
            "/api/ucenter/users/login",
            emptyMap(),
            JSONObject().put("authType", 10).put("qrCode", key),
            "POST",
        )
        val uid = data.optString("uid").ifBlank { data.optString("id") }
        val token = data.optString("token")
        if (uid.isBlank() || token.isBlank()) throw BodianException(-1, "波点未返回有效的登录凭据")
        val user = data.optJSONObject("userInfo") ?: data.optJSONObject("user")
        val nickname = user?.optString("nickname").orEmpty().ifBlank { data.optString("nickname") }
        val avatar = user?.optString("headImg").orEmpty()
            .ifBlank { user?.optString("avatarUrl").orEmpty().ifBlank { data.optString("headImg") } }
        pendingQr.clear()
        return BodianSession(uid = uid, token = token, nickname = nickname, avatar = avatar)
    }

    fun cancelQr(key: String) {
        pendingQr.remove(key)
    }    // ---------- 曲库 ----------

    /** 系统红心歌单，曲目来源固定为 [SOURCE_FOND]。 */
    suspend fun fondPlaylist(): CloudPlaylist? {
        val me = session()?.takeIf { it.hasCredentials } ?: return null
        val data = execute("/api/service/playlist/fond", mapOf("userId" to me.uid), null, "GET")
        return parsePlaylist(data)?.copy(specialType = 1)
    }

    /** 用户自建歌单。收藏列表接口对该账号返回 code -1，因此只取自建。 */
    suspend fun userPlaylists(): List<CloudPlaylist> {
        val me = session()?.takeIf { it.hasCredentials } ?: return emptyList()
        val data = execute("/api/service/playlist/userCreate", mapOf("userId" to me.uid), null, "GET")
        val array = data.optJSONArray("playLists") ?: return emptyList()
        return (0 until array.length()).mapNotNull { parsePlaylist(array.optJSONObject(it)) }
    }

    class BodianPlaylistPage(val songs: List<Song>, val hasMore: Boolean, val total: Int)

    /** 歌单曲目。框架传累计偏移量，波点页号从 1 开始，这里换算。返回曲目、是否还有下页、以及歌单真实总数。 */
    suspend fun playlistTracks(listId: String, source: String, offset: Int): BodianPlaylistPage {
        val data = execute(
            "/api/service/playlist/$listId/musicList",
            mapOf("source" to source, "pn" to (offset / PAGE_SIZE + 1).toString(), "rn" to PAGE_SIZE.toString()),
            null,
            "GET",
        )
        val list = data.optJSONArray("list")
        val songs = parseSongs(list)
        // 波点的 musicList 不返回 hasNextPage，只按它判断会永远只有第一页。
        // 依次兜底：接口声明 → total → 本页是否满页。
        val declared = data.optBoolean("hasNextPage", false)
        val total = data.optInt("total", -1).takeIf { it >= 0 }
            ?: data.optJSONObject("data")?.optInt("total", -1)?.takeIf { it >= 0 }
        val hasMore = declared || when {
            total != null -> offset + songs.size < total
            else -> songs.size >= PAGE_SIZE
        }
        android.util.Log.d(
            "AuraBodian",
            "musicList id=$listId offset=$offset size=${songs.size} total=${total ?: -1} declared=$declared hasMore=$hasMore",
        )
        // 拿不到总数时按本页位置估一个下界，避免详情页把「本页条数」当成歌单总数。
        val realTotal = total ?: (offset + songs.size + if (hasMore) 1 else 0)
        return BodianPlaylistPage(songs, hasMore, realTotal)
    }

    /** 搜索。框架传累计偏移量，波点页号从 0 开始，这里换算。 */
    suspend fun search(keyword: String, offset: Int = 0): List<Song> {
        val data = execute(
            "/api/search/music/list",
            mapOf("keyword" to keyword, "pn" to (offset / PAGE_SIZE).toString(), "rn" to PAGE_SIZE.toString()),
            null,
            "GET",
        )
        return parseSongs(data.optJSONArray("resultList"))
    }

    /**
     * 收藏 / 取消收藏，写入的是账号的系统红心歌单（与官方 App 点红心同一位置）。
     * [fondListId] 为红心歌单 id，调用方通常已从 [fondPlaylist] 拿到。
     */
    suspend fun setLiked(musicId: String, liked: Boolean, fondListId: String) {
        val musicId = musicId.toLongOrNull() ?: 0L
        val listId = fondListId.toLongOrNull() ?: 0L
        if (liked) addTracks(listId, listOf(musicId)) else removeTracks(listId, listOf(musicId))
    }

    /** 把歌曲加入指定歌单。歌单必须是当前账号的红心歌单或自建歌单。 */
    suspend fun addTracks(listId: Long, musicIds: List<Long>) = mutateTracks("/api/service/playlist/music", listId, musicIds)

    /** 把歌曲从指定歌单移除。 */
    suspend fun removeTracks(listId: Long, musicIds: List<Long>) = mutateTracks("/api/service/playlist/music/delete", listId, musicIds)

    private suspend fun mutateTracks(path: String, listId: Long, musicIds: List<Long>) {
        val ids = JSONArray()
        musicIds.forEach { ids.put(it) }
        execute(
            path,
            emptyMap(),
            JSONObject().put("playListId", listId).put("musicIdList", ids),
            "POST",
        )
    }

    private fun parsePlaylist(json: JSONObject?): CloudPlaylist? {
        if (json == null) return null
        val id = json.optLong("id", 0L)
        if (id <= 0L) return null
        return CloudPlaylist(
            id = id,
            name = json.optString("name"),
            count = json.optInt("musicCount"),
            artwork = json.optString("pic").ifBlank { json.optString("cover") }.replaceFirst("http://", "https://"),
            provider = PROVIDER_BODIAN,
            // 取曲目时必须带回歌单自己的 sourceType，用错会取不到歌或报参数错误。
            sourceType = json.optInt("sourceType"),
        )
    }

    private fun parseSongs(array: JSONArray?): List<Song> {
        if (array == null) return emptyList()
        return (0 until array.length()).mapNotNull { index ->
            val o = array.optJSONObject(index) ?: return@mapNotNull null
            val id = o.optLong("id", o.optLong("musicId", 0L))
            if (id <= 0L) return@mapNotNull null
            val rawArtists = o.optJSONArray("artists")
            val artists = if (rawArtists == null) {
                emptyList()
            } else {
                (0 until rawArtists.length()).mapNotNull { i ->
                    val a = rawArtists.optJSONObject(i) ?: return@mapNotNull null
                    SongArtist(
                        id = a.optLong("id", 0L),
                        name = a.optString("name"),
                        artwork = a.optString("pic").ifBlank { a.optString("avatar") },
                    )
                }
            }
            val artist = artists.joinToString(" / ") { it.name }
                .ifBlank { o.optString("artist") }
                .ifBlank { o.optString("artistName") }
            // payInfo.feeType.song = 1 表示付费单曲；播放仍能取到地址，只有下载受限。
            val fee = o.optJSONObject("payInfo")?.optJSONObject("feeType")?.optString("song").orEmpty()
            Song(
                id = id,
                title = o.optString("name").ifBlank { o.optString("songName") },
                artist = artist,
                album = o.optString("album"),
                albumId = o.optLong("albumId", 0L),
                artistId = artists.firstOrNull()?.id ?: o.optLong("artistId", 0L),
                duration = o.optLong("duration", 0L) * 1000L,
                uri = "aura://bodian/$id",
                artwork = o.optString("albumPic").ifBlank { o.optString("albumPic120") },
                cloud = true,
                artists = artists,
                provider = PROVIDER_BODIAN,
                vip = fee == "1",
                albumRemoteId = o.optString("albumId"),
            )
        }
    }

    // ---------- 音源 ----------

    /**
     * 阻塞解析播放地址，供播放链路同步调用。桌面协议对 VIP 单曲同样返回完整直链
     * （付费歌为 320k、免费歌为 128k），仅下载受限。
     */
    fun resolveBlocking(musicId: String, level: String = "high"): String {
        val cacheKey = "bodian:$musicId:$level"
        val now = System.currentTimeMillis()
        synchronized(audioCache) {
            audioCache[cacheKey]?.takeIf { it.second > now }?.let { return it.first }
        }
        // 期望档位优先，拿不到就逐级退档。服务端对无权限的单曲可能直接报错，也可能静默降档，
        // 两种情况都在这里兜住，保证播放和下载始终拿得到一个能用的地址。
        val candidates = when (level) {
            "lossless" -> listOf("flac" to "2000kflac", "mp3" to "320kmp3", "mp3" to "128kmp3")
            "standard" -> listOf("mp3" to "128kmp3")
            else -> listOf("mp3" to "320kmp3", "mp3" to "128kmp3")
        }
        var lastFailure: Exception? = null
        for ((format, br) in candidates) {
            try {
                val dev = deviceId()
                val data = executeSync(
                    "/api/play/music/v2/audioUrl",
                    mapOf("devId" to dev, "musicId" to musicId, "format" to format, "br" to br, "freeSign" to ""),
                    JSONObject()
                        .put("devId", dev)
                        .put("musicId", musicId.toLongOrNull() ?: 0L)
                        .put("format", format)
                        .put("br", br)
                        .put("freeSign", ""),
                    "GET",
                )
                val url = data.optString("audioHttpsUrl").ifBlank { data.optString("audioUrl") }
                if (url.isBlank()) throw BodianException(-1, "波点未返回音频地址")
                PlaybackStreams.bodianRecords[musicId] = StreamInfo(
                    // 记录实际拿到的档位，不照抄请求档位，避免界面虚标无损。
                    level = when {
                        format == "flac" -> "lossless"
                        br.startsWith("128") -> "standard"
                        else -> "high"
                    },
                    codec = data.optString("format").uppercase().ifBlank { "MP3" },
                    bitrate = data.optInt("bitrate", 0) * 1000,
                    sampleRate = 44100,
                )
                synchronized(audioCache) {
                    // 直链有 3 分钟时效，超过 32 条时顺手清掉过期的，避免长会话里无限增长。
                    if (audioCache.size > 32) audioCache.entries.removeAll { it.value.second <= now }
                    audioCache[cacheKey] = url to (now + AUDIO_TTL_MS)
                }
                return url
            } catch (e: Exception) {
                lastFailure = e
            }
        }
        throw lastFailure ?: BodianException(-1, "波点未返回音频地址")
    }

    // ---------- 推荐 ----------

    /** 个性化歌单。它不是真实歌单，只是一组歌曲，没有独立封面，封面取第一首歌的专辑图。 */
    class BodianFeatured(val index: Int, val title: String, val subtitle: String, val songs: List<Song>) {
        val artwork: String get() = songs.firstOrNull { it.artwork.isNotBlank() }?.artwork.orEmpty()
    }

    /** 推荐首页的一次快照。三块内容相互独立，任何一块失败不影响其余。 */
    class BodianDiscover(
        val featured: List<BodianFeatured>,
        val groups: List<Pair<String, List<CloudPlaylist>>>,
        val singles: List<Song>,
    ) {
        val isEmpty: Boolean get() = featured.isEmpty() && groups.all { it.second.isEmpty() } && singles.isEmpty()
    }

    /** 个性化歌单的索引只有 0 到 3 有效，越界服务端直接返回 500。 */
    private val featuredIndexes = 0..3

    suspend fun discover(): BodianDiscover = coroutineScope {
        val featured = async { runCatching { featuredPlaylists() }.getOrDefault(emptyList()) }
        val groups = async { runCatching { recommendedPlaylistGroups() }.getOrDefault(emptyList()) }
        val singles = async { runCatching { recommendedSongs() }.getOrDefault(emptyList()) }
        BodianDiscover(featured.await(), groups.await(), singles.await().distinctBy { it.key })
    }

    suspend fun featuredPlaylists(): List<BodianFeatured> = coroutineScope {
        featuredIndexes.map { index ->
            async { runCatching { featuredPlaylist(index) }.getOrNull() }
        }.awaitAll().filterNotNull()
    }

    internal suspend fun featuredPlaylist(index: Int): BodianFeatured? {
        val data = execute("/api/service/home/aiPlaylistDetail", mapOf("index" to index.toString()), null, "GET")
        val songs = parseSongs(data.optJSONArray("musicList"))
        if (songs.isEmpty()) return null
        return BodianFeatured(
            index,
            data.optString("title"),
            data.optString("subTitle").trim('「', '」'),
            songs,
        )
    }

    /** 按分类分组的推荐歌单。同一个歌单会出现在多个分类里，只保留第一次出现的位置。 */
    suspend fun recommendedPlaylistGroups(): List<Pair<String, List<CloudPlaylist>>> {
        val data = execute("/api/service/finds/playlist", emptyMap(), null, "GET")
        val groups = data.optJSONArray("lists") ?: return emptyList()
        val seen = HashSet<Long>()
        return (0 until groups.length()).mapNotNull { groupIndex ->
            val group = groups.optJSONObject(groupIndex) ?: return@mapNotNull null
            val array = group.optJSONArray("playLists") ?: return@mapNotNull null
            val playlists = (0 until array.length())
                .mapNotNull { parsePlaylist(array.optJSONObject(it)) }
                .filter { seen.add(it.id) }
            if (playlists.isEmpty()) null else group.optString("title") to playlists
        }
    }

    /** 推荐单曲：每日推荐列表加上「偶遇心动单曲」模块，合并去重。 */
    suspend fun recommendedSongs(): List<Song> {
        val recommended = execute("/api/service/music/recommendList", emptyMap(), null, "GET")
            .optJSONArray("musicList")
        // moduleId 3 是首页的「偶遇心动单曲」模块。
        val encounter = execute("/api/service/home/module", mapOf("moduleId" to "3"), null, "GET")
            .optJSONArray("musicList")
        return (parseSongs(recommended) + parseSongs(encounter)).distinctBy { it.key }
    }
}
