package btm.m.auraplayer.tags

import androidx.annotation.DrawableRes
import btm.m.auraplayer.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

internal enum class OnlineMetadataSource(
    val id: String,
    val labelKey: String,
    val fallbackLabel: String,
    @DrawableRes val iconRes: Int,
) {
    NETEASE("netease", "tag_source_netease", "网易云音乐", R.drawable.ic_source_netease),
    APPLE_MUSIC("apple_music", "tag_source_apple_music", "Apple Music", R.drawable.ic_source_apple_music),
    QQ_MUSIC("qq_music", "tag_source_qq_music", "QQ音乐", R.drawable.ic_source_qq_music),
    KUGOU("kugou", "tag_source_kugou", "酷狗音乐", R.drawable.ic_source_kugou),
    DEEZER("deezer", "tag_source_deezer", "Deezer", R.drawable.ic_source_deezer),
    MUSICBRAINZ("musicbrainz", "tag_source_musicbrainz", "MusicBrainz", R.drawable.ic_source_musicbrainz),
}

internal data class OnlineTagCandidate(
    val source: OnlineMetadataSource,
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val albumArtist: String = "",
    val year: String = "",
    val releaseDate: String = "",
    val trackNumber: String = "",
    val composer: String = "",
    val lyricist: String = "",
    val lyrics: String = "",
    val coverUrl: String = "",
    val highResCoverUrl: String = "",
    val durationMs: Long = 0L,
    val extraId: String = "",
    val detailsLoaded: Boolean = false,
) {
    val bestCoverUrl: String
        get() = highResCoverUrl.ifBlank { coverUrl }

    fun fieldValue(field: AudioTagField): String = when (field) {
        AudioTagField.TITLE -> title
        AudioTagField.ARTIST -> artist
        AudioTagField.ALBUM -> album
        AudioTagField.COMPOSER -> composer
        AudioTagField.LYRICIST -> lyricist
        AudioTagField.YEAR -> year
        AudioTagField.TRACK -> trackNumber.filter { it in '0'..'9' }
        AudioTagField.ALBUM_ARTIST -> albumArtist
        AudioTagField.RELEASE_DATE -> releaseDate
        AudioTagField.COMMENT -> ""
        AudioTagField.LYRICS -> lyrics
    }

    fun availableFields(): List<AudioTagField> =
        AudioTagField.entries.filter { fieldValue(it).isNotBlank() }
}

internal object OnlineTagMetadataClient {
    private const val WEB_UA =
        "Mozilla/5.0 (Linux; Android 15) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0 Mobile Safari/537.36"
    private const val MB_UA = "AuraPlayer/1.0 (https://github.com/Aura-Player)"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    private val DATE_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd")
    private val CREDIT_LINE_REGEX = Regex(
        """^(?:\[\d{1,3}:\d{2}(?:\.\d{1,3})?]\s*)*(作词|词|作曲|曲|Lyricist|Lyrics|Composer)\s*[:：]\s*(.+)$""",
        RegexOption.IGNORE_CASE,
    )

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    suspend fun search(source: OnlineMetadataSource, rawQuery: String): List<OnlineTagCandidate> =
        withContext(Dispatchers.IO) {
            val query = rawQuery.trim()
            if (query.isEmpty()) return@withContext emptyList()
            when (source) {
                OnlineMetadataSource.NETEASE -> searchNetease(query)
                OnlineMetadataSource.APPLE_MUSIC -> searchAppleMusic(query)
                OnlineMetadataSource.QQ_MUSIC -> searchQqMusic(query)
                OnlineMetadataSource.KUGOU -> searchKugou(query)
                OnlineMetadataSource.DEEZER -> searchDeezer(query)
                OnlineMetadataSource.MUSICBRAINZ -> searchMusicBrainz(query)
            }
        }

    suspend fun enrichDetails(candidate: OnlineTagCandidate): OnlineTagCandidate =
        withContext(Dispatchers.IO) {
            if (candidate.detailsLoaded) return@withContext candidate
            runCatching {
                when (candidate.source) {
                    OnlineMetadataSource.NETEASE -> enrichNetease(candidate)
                    OnlineMetadataSource.KUGOU -> enrichKugou(candidate)
                    OnlineMetadataSource.DEEZER -> enrichDeezer(candidate)
                    else -> candidate.copy(detailsLoaded = true)
                }
            }.getOrElse { candidate.copy(detailsLoaded = true) }
        }

    suspend fun downloadCover(url: String, fallbackUrl: String = ""): TagCover =
        withContext(Dispatchers.IO) {
            val candidates = listOf(url, fallbackUrl).map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            var lastError: Exception? = null
            for (target in candidates) {
                try {
                    val req = Request.Builder()
                        .url(target)
                        .header("User-Agent", if (target.contains("musicbrainz") || target.contains("coverartarchive")) MB_UA else WEB_UA)
                        .apply {
                            when {
                                target.contains("gtimg.cn") || target.contains("qq.com") -> header("Referer", "https://y.qq.com/")
                                target.contains("126.net") || target.contains("163.com") -> header("Referer", "https://music.163.com/")
                                target.contains("kugou.com") -> header("Referer", "https://www.kugou.com/")
                            }
                        }
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                        val bytes = resp.body?.bytes() ?: throw IOException("EMPTY_BODY")
                        return@withContext LocalAudioTags.importCoverBytes(bytes)
                    }
                } catch (e: Exception) {
                    lastError = e
                }
            }
            throw lastError ?: IOException("COVER_DOWNLOAD_FAILED")
        }

    // ------------------------------------------------------------------ NetEase Cloud Music

    private fun searchNetease(query: String): List<OnlineTagCandidate> {
        val form = FormBody.Builder()
            .add("s", query)
            .add("type", "1")
            .add("limit", "20")
            .add("offset", "0")
            .build()
        val postReq = Request.Builder()
            .url("https://music.163.com/api/cloudsearch/pc")
            .post(form)
            .header("User-Agent", WEB_UA)
            .header("Referer", "https://music.163.com/")
            .build()
        val body = runCatching { executeText(postReq) }.getOrNull()
        val songs = body?.let {
            runCatching { JSONObject(it).optJSONObject("result")?.optJSONArray("songs") }.getOrNull()
        }
        if (songs != null && songs.length() > 0) {
            return parseNeteaseCloudSongs(songs)
        }
        // Fallback to legacy search/get if cloudsearch returned empty.
        val getReq = Request.Builder()
            .url("https://music.163.com/api/search/get?s=${encode(query)}&type=1&limit=20")
            .header("User-Agent", WEB_UA)
            .header("Referer", "https://music.163.com/")
            .build()
        val fallbackBody = executeText(getReq) ?: return emptyList()
        val legacySongs = runCatching {
            JSONObject(fallbackBody).optJSONObject("result")?.optJSONArray("songs")
        }.getOrNull() ?: return emptyList()
        return parseNeteaseLegacySongs(legacySongs)
    }

    private fun parseNeteaseCloudSongs(songs: JSONArray): List<OnlineTagCandidate> {
        val out = ArrayList<OnlineTagCandidate>(songs.length())
        for (i in 0 until songs.length()) {
            val s = songs.optJSONObject(i) ?: continue
            val id = s.optLong("id", 0L).takeIf { it > 0L }?.toString() ?: continue
            val title = s.optString("name", "").trim()
            if (title.isEmpty()) continue
            val artist = joinNames(s.optJSONArray("ar"))
            val al = s.optJSONObject("al")
            val album = al?.optString("name", "").orEmpty().trim()
            val albumId = al?.optLong("id", 0L)?.takeIf { it > 0L }?.toString().orEmpty()
            val picUrl = al?.optString("picUrl", "").orEmpty().trim().toHttps()
            val thumb = if (picUrl.isNotEmpty()) "$picUrl?param=300y300" else ""
            val trackNo = s.optInt("no", 0).takeIf { it > 0 }?.toString().orEmpty()
            val publishMs = s.optLong("publishTime", 0L)
            val (year, releaseDate) = formatEpochDate(publishMs)
            val durationMs = s.optLong("dt", 0L)
            out += OnlineTagCandidate(
                source = OnlineMetadataSource.NETEASE,
                id = id,
                title = title,
                artist = artist,
                album = album,
                year = year,
                releaseDate = releaseDate,
                trackNumber = trackNo,
                coverUrl = thumb,
                highResCoverUrl = picUrl,
                durationMs = durationMs,
                extraId = albumId,
                detailsLoaded = false,
            )
        }
        return out
    }

    private fun parseNeteaseLegacySongs(songs: JSONArray): List<OnlineTagCandidate> {
        val out = ArrayList<OnlineTagCandidate>(songs.length())
        for (i in 0 until songs.length()) {
            val s = songs.optJSONObject(i) ?: continue
            val id = s.optLong("id", 0L).takeIf { it > 0L }?.toString() ?: continue
            val title = s.optString("name", "").trim()
            if (title.isEmpty()) continue
            val artist = joinNames(s.optJSONArray("artists"))
            val al = s.optJSONObject("album")
            val album = al?.optString("name", "").orEmpty().trim()
            val albumId = al?.optLong("id", 0L)?.takeIf { it > 0L }?.toString().orEmpty()
            val picUrl = al?.optString("picUrl", "").orEmpty().trim().toHttps()
            val thumb = if (picUrl.isNotEmpty()) "$picUrl?param=300y300" else ""
            val publishMs = al?.optLong("publishTime", 0L) ?: 0L
            val (year, releaseDate) = formatEpochDate(publishMs)
            out += OnlineTagCandidate(
                source = OnlineMetadataSource.NETEASE,
                id = id,
                title = title,
                artist = artist,
                album = album,
                year = year,
                releaseDate = releaseDate,
                coverUrl = thumb,
                highResCoverUrl = picUrl,
                durationMs = s.optLong("duration", 0L),
                extraId = albumId,
                detailsLoaded = false,
            )
        }
        return out
    }

    private fun enrichNetease(candidate: OnlineTagCandidate): OnlineTagCandidate {
        var updated = candidate
        // 1. Fetch album detail for accurate publishTime, albumArtist, and high-res cover if missing.
        if (updated.extraId.isNotBlank()) {
            val albumReq = Request.Builder()
                .url("https://music.163.com/api/v1/album/${updated.extraId}")
                .header("User-Agent", WEB_UA)
                .header("Referer", "https://music.163.com/")
                .build()
            runCatching { executeText(albumReq) }.getOrNull()?.let { text ->
                runCatching {
                    val albumObj = JSONObject(text).optJSONObject("album") ?: return@runCatching
                    val publishMs = albumObj.optLong("publishTime", 0L)
                    val (year, releaseDate) = formatEpochDate(publishMs)
                    val albumArtist = albumObj.optJSONObject("artist")?.optString("name", "").orEmpty().trim()
                    val picUrl = albumObj.optString("picUrl", "").trim().toHttps()
                    updated = updated.copy(
                        year = updated.year.ifBlank { year },
                        releaseDate = updated.releaseDate.ifBlank { releaseDate },
                        albumArtist = updated.albumArtist.ifBlank { albumArtist },
                        coverUrl = updated.coverUrl.ifBlank { if (picUrl.isNotEmpty()) "$picUrl?param=300y300" else "" },
                        highResCoverUrl = updated.highResCoverUrl.ifBlank { picUrl },
                    )
                }
            }
        }
        // 2. Fetch lyrics and extract composer / lyricist credits from LRC lines.
        val lyricReq = Request.Builder()
            .url("https://music.163.com/api/song/lyric?id=${updated.id}&lv=1&tv=-1")
            .header("User-Agent", WEB_UA)
            .header("Referer", "https://music.163.com/")
            .build()
        runCatching { executeText(lyricReq) }.getOrNull()?.let { text ->
            runCatching {
                val lrc = JSONObject(text).optJSONObject("lrc")?.optString("lyric", "").orEmpty().trim()
                if (lrc.isNotEmpty()) {
                    val (composer, lyricist) = parseCreditsFromLrc(lrc)
                    updated = updated.copy(
                        lyrics = lrc,
                        composer = updated.composer.ifBlank { composer },
                        lyricist = updated.lyricist.ifBlank { lyricist },
                    )
                }
            }
        }
        return updated.copy(detailsLoaded = true)
    }

    // ------------------------------------------------------------------ Apple Music (iTunes Search)

    private fun searchAppleMusic(query: String): List<OnlineTagCandidate> {
        val cn = queryItunes(query, "cn")
        if (cn.isNotEmpty()) return cn
        return queryItunes(query, "us")
    }

    private fun queryItunes(query: String, country: String): List<OnlineTagCandidate> {
        val req = Request.Builder()
            .url("https://itunes.apple.com/search?term=${encode(query)}&entity=song&country=$country&limit=20")
            .header("User-Agent", WEB_UA)
            .header("Accept", "application/json")
            .build()
        val body = executeText(req) ?: return emptyList()
        val results = runCatching { JSONObject(body).optJSONArray("results") }.getOrNull() ?: return emptyList()
        val out = ArrayList<OnlineTagCandidate>(results.length())
        for (i in 0 until results.length()) {
            val item = results.optJSONObject(i) ?: continue
            val trackId = item.optLong("trackId", 0L).takeIf { it > 0L }?.toString() ?: continue
            val title = item.optString("trackName", "").trim()
            if (title.isEmpty()) continue
            val artist = item.optString("artistName", "").trim()
            val album = item.optString("collectionName", "").trim()
            val albumArtist = item.optString("collectionArtistName", "").trim()
            val art100 = item.optString("artworkUrl100", "").trim().toHttps()
            val thumb = art100.replace("100x100bb", "300x300bb")
            val highRes = art100.replace("100x100bb", "1200x1200bb")
            val rawDate = item.optString("releaseDate", "").trim()
            val releaseDate = if (rawDate.length >= 10) rawDate.substring(0, 10) else ""
            val year = if (releaseDate.length >= 4) releaseDate.substring(0, 4) else ""
            val trackNo = item.optInt("trackNumber", 0).takeIf { it > 0 }?.toString().orEmpty()
            val durationMs = item.optLong("trackTimeMillis", 0L)
            out += OnlineTagCandidate(
                source = OnlineMetadataSource.APPLE_MUSIC,
                id = trackId,
                title = title,
                artist = artist,
                album = album,
                albumArtist = albumArtist,
                year = year,
                releaseDate = releaseDate,
                trackNumber = trackNo,
                coverUrl = thumb,
                highResCoverUrl = highRes,
                durationMs = durationMs,
                detailsLoaded = true,
            )
        }
        return out
    }

    // ------------------------------------------------------------------ QQ Music

    private fun searchQqMusic(query: String): List<OnlineTagCandidate> {
        val param = JSONObject()
            .put("search_id", (10000000000000000L + (Math.random() * 80000000000000000L).toLong()).toString())
            .put("remoteplace", "search.android.keyboard")
            .put("query", query)
            .put("search_type", 0)
            .put("num_per_page", 20)
            .put("page_num", 1)
            .put("highlight", 0)
            .put("nqc_flag", 0)
            .put("page_id", 1)
            .put("grp", 1)
        val comm = JSONObject()
            .put("ct", "11")
            .put("cv", "1003006")
            .put("v", "1003006")
            .put("os_ver", "15")
            .put("phonetype", "24122RKC7C")
            .put("tmeAppID", "qqmusiclight")
            .put("nettype", "NETWORK_WIFI")
        val payload = JSONObject()
            .put("comm", comm)
            .put(
                "req_0",
                JSONObject()
                    .put("method", "DoSearchForQQMusicLite")
                    .put("module", "music.search.SearchCgiService")
                    .put("param", param),
            )
        val req = Request.Builder()
            .url("https://u.y.qq.com/cgi-bin/musicu.fcg")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", "okhttp/3.14.9")
            .header("Referer", "https://y.qq.com/")
            .build()
        val body = executeText(req) ?: return emptyList()
        val songs = runCatching {
            JSONObject(body)
                .optJSONObject("req_0")
                ?.optJSONObject("data")
                ?.optJSONObject("body")
                ?.optJSONArray("item_song")
        }.getOrNull() ?: return emptyList()

        val out = ArrayList<OnlineTagCandidate>(songs.length())
        for (i in 0 until songs.length()) {
            val s = songs.optJSONObject(i) ?: continue
            val id = s.optLong("id", 0L).takeIf { it > 0L }?.toString() ?: continue
            val title = s.optString("title", "").trim()
            if (title.isEmpty()) continue
            val artist = joinNames(s.optJSONArray("singer"))
            val al = s.optJSONObject("album")
            val album = al?.optString("name", "").orEmpty().trim()
            val albumMid = al?.optString("mid", "").orEmpty().trim()
            val thumb = if (albumMid.isNotEmpty()) "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg" else ""
            val highRes = if (albumMid.isNotEmpty()) "https://y.gtimg.cn/music/photo_new/T002R800x800M000$albumMid.jpg" else ""
            val timePublic = s.optString("time_public", "").trim()
                .ifBlank { al?.optString("time_public", "").orEmpty().trim() }
            val releaseDate = if (timePublic.length >= 10) timePublic.substring(0, 10) else ""
            val year = if (timePublic.length >= 4) timePublic.substring(0, 4) else ""
            val trackNo = s.optInt("index_album", 0).takeIf { it > 0 }?.toString().orEmpty()
            val durationMs = s.optLong("interval", 0L) * 1000L
            out += OnlineTagCandidate(
                source = OnlineMetadataSource.QQ_MUSIC,
                id = id,
                title = title,
                artist = artist,
                album = album,
                year = year,
                releaseDate = releaseDate,
                trackNumber = trackNo,
                coverUrl = thumb,
                highResCoverUrl = highRes,
                durationMs = durationMs,
                detailsLoaded = true,
            )
        }
        return out
    }

    // ------------------------------------------------------------------ Kugou Music

    private fun searchKugou(query: String): List<OnlineTagCandidate> {
        val req = Request.Builder()
            .url("https://mobileservice.kugou.com/api/v3/search/song?version=9108&plat=0&pagesize=20&showtype=0&keyword=${encode(query)}")
            .header("User-Agent", WEB_UA)
            .build()
        val body = executeText(req) ?: return emptyList()
        val info = runCatching {
            JSONObject(body).optJSONObject("data")?.optJSONArray("info")
        }.getOrNull() ?: return emptyList()

        val out = ArrayList<OnlineTagCandidate>(info.length())
        for (i in 0 until info.length()) {
            val s = info.optJSONObject(i) ?: continue
            val hash = s.optString("hash", "").trim()
            val title = s.optString("songname", "").trim()
            if (hash.isEmpty() || title.isEmpty()) continue
            val artist = s.optString("singername", "").trim()
            val album = s.optString("album_name", "").trim()
            val albumId = s.optString("album_id", "").trim()
            val rawCover = s.optJSONObject("trans_param")?.optString("union_cover", "").orEmpty().trim().toHttps()
            val thumb = rawCover.replace("{size}", "400")
            val highRes = rawCover.replace("{size}", "1000")
            val durationMs = s.optLong("duration", 0L) * 1000L
            out += OnlineTagCandidate(
                source = OnlineMetadataSource.KUGOU,
                id = hash,
                title = title,
                artist = artist,
                album = album,
                coverUrl = thumb,
                highResCoverUrl = highRes,
                durationMs = durationMs,
                extraId = albumId,
                detailsLoaded = false,
            )
        }
        return out
    }

    private fun enrichKugou(candidate: OnlineTagCandidate): OnlineTagCandidate {
        var updated = candidate
        // 1. Fetch song playInfo for cover image if missing.
        if (updated.bestCoverUrl.isBlank()) {
            val infoReq = Request.Builder()
                .url("https://m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash=${encode(updated.id)}")
                .header("User-Agent", WEB_UA)
                .build()
            runCatching { executeText(infoReq) }.getOrNull()?.let { text ->
                runCatching {
                    val obj = JSONObject(text)
                    val img = obj.optString("album_img", "")
                        .ifBlank { obj.optString("imgUrl", "") }
                        .trim()
                        .toHttps()
                    if (img.isNotEmpty()) {
                        updated = updated.copy(
                            coverUrl = img.replace("{size}", "400"),
                            highResCoverUrl = img.replace("{size}", "1000"),
                        )
                    }
                }
            }
        }
        // 2. Fetch album info for publish_time, albumArtist, and high-res cover.
        if (updated.extraId.isNotBlank() && updated.extraId != "0") {
            val albumReq = Request.Builder()
                .url("https://mobilecdn.kugou.com/api/v3/album/info?albumid=${encode(updated.extraId)}")
                .header("User-Agent", WEB_UA)
                .build()
            runCatching { executeText(albumReq) }.getOrNull()?.let { text ->
                runCatching {
                    val data = JSONObject(text).optJSONObject("data") ?: return@runCatching
                    val publishTime = data.optString("publishtime", "").trim()
                    val releaseDate = if (publishTime.length >= 10) publishTime.substring(0, 10) else ""
                    val year = if (publishTime.length >= 4) publishTime.substring(0, 4) else ""
                    val albumArtist = data.optString("singername", "").trim()
                    val img = data.optString("imgurl", "").trim().toHttps()
                    updated = updated.copy(
                        year = updated.year.ifBlank { year },
                        releaseDate = updated.releaseDate.ifBlank { releaseDate },
                        albumArtist = updated.albumArtist.ifBlank { albumArtist },
                        coverUrl = updated.coverUrl.ifBlank { img.replace("{size}", "400") },
                        highResCoverUrl = updated.highResCoverUrl.ifBlank { img.replace("{size}", "1000") },
                    )
                }
            }
        }
        return updated.copy(detailsLoaded = true)
    }

    // ------------------------------------------------------------------ Deezer

    private fun searchDeezer(query: String): List<OnlineTagCandidate> {
        val req = Request.Builder()
            .url("https://api.deezer.com/search?q=${encode(query)}&limit=20")
            .header("User-Agent", WEB_UA)
            .build()
        val body = executeText(req) ?: return emptyList()
        val data = runCatching { JSONObject(body).optJSONArray("data") }.getOrNull() ?: return emptyList()
        val out = ArrayList<OnlineTagCandidate>(data.length())
        for (i in 0 until data.length()) {
            val s = data.optJSONObject(i) ?: continue
            val id = s.optLong("id", 0L).takeIf { it > 0L }?.toString() ?: continue
            val title = s.optString("title", "").trim()
            if (title.isEmpty()) continue
            val artist = s.optJSONObject("artist")?.optString("name", "").orEmpty().trim()
            val al = s.optJSONObject("album")
            val album = al?.optString("title", "").orEmpty().trim()
            val thumb = al?.optString("cover_medium", "").orEmpty().trim().toHttps()
            val highRes = al?.optString("cover_xl", "").orEmpty().trim().toHttps()
                .ifBlank { al?.optString("cover_big", "").orEmpty().trim().toHttps() }
            val durationMs = s.optLong("duration", 0L) * 1000L
            out += OnlineTagCandidate(
                source = OnlineMetadataSource.DEEZER,
                id = id,
                title = title,
                artist = artist,
                album = album,
                coverUrl = thumb,
                highResCoverUrl = highRes,
                durationMs = durationMs,
                detailsLoaded = false,
            )
        }
        return out
    }

    private fun enrichDeezer(candidate: OnlineTagCandidate): OnlineTagCandidate {
        val req = Request.Builder()
            .url("https://api.deezer.com/track/${candidate.id}")
            .header("User-Agent", WEB_UA)
            .build()
        val body = runCatching { executeText(req) }.getOrNull() ?: return candidate.copy(detailsLoaded = true)
        return runCatching {
            val obj = JSONObject(body)
            val trackNo = obj.optInt("track_position", 0).takeIf { it > 0 }?.toString().orEmpty()
            val rawDate = obj.optString("release_date", "").trim()
            val releaseDate = if (rawDate.length >= 10) rawDate.substring(0, 10) else ""
            val year = if (rawDate.length >= 4) rawDate.substring(0, 4) else ""
            val contributors = joinNames(obj.optJSONArray("contributors"))
            candidate.copy(
                artist = contributors.ifBlank { candidate.artist },
                albumArtist = candidate.artist,
                trackNumber = candidate.trackNumber.ifBlank { trackNo },
                year = candidate.year.ifBlank { year },
                releaseDate = candidate.releaseDate.ifBlank { releaseDate },
                detailsLoaded = true,
            )
        }.getOrElse { candidate.copy(detailsLoaded = true) }
    }

    // ------------------------------------------------------------------ MusicBrainz + Cover Art Archive

    private fun searchMusicBrainz(query: String): List<OnlineTagCandidate> {
        val req = Request.Builder()
            .url("https://musicbrainz.org/ws/2/recording?query=${encode(query)}&fmt=json&limit=15")
            .header("User-Agent", MB_UA)
            .header("Accept", "application/json")
            .build()
        val body = executeText(req) ?: return emptyList()
        val recordings = runCatching { JSONObject(body).optJSONArray("recordings") }.getOrNull() ?: return emptyList()
        val out = ArrayList<OnlineTagCandidate>(recordings.length())
        for (i in 0 until recordings.length()) {
            val rec = recordings.optJSONObject(i) ?: continue
            val id = rec.optString("id", "").trim()
            val title = rec.optString("title", "").trim()
            if (id.isEmpty() || title.isEmpty()) continue
            val artist = parseMbArtists(rec.optJSONArray("artist-credit"))
            val release = rec.optJSONArray("releases")?.optJSONObject(0)
            val releaseId = release?.optString("id", "").orEmpty().trim()
            val album = release?.optString("title", "").orEmpty().trim()
            val rawDate = release?.optString("date", "").orEmpty().trim()
                .ifBlank { rec.optString("first-release-date", "").trim() }
            val releaseDate = if (rawDate.length >= 10) rawDate.substring(0, 10) else rawDate
            val year = if (rawDate.length >= 4) rawDate.substring(0, 4) else ""
            val trackNo = release?.optJSONArray("media")
                ?.optJSONObject(0)
                ?.optJSONArray("track")
                ?.optJSONObject(0)
                ?.optString("number", "")
                .orEmpty()
                .filter { it in '0'..'9' }
            val thumb = if (releaseId.isNotEmpty()) "https://coverartarchive.org/release/$releaseId/front-500" else ""
            val highRes = if (releaseId.isNotEmpty()) "https://coverartarchive.org/release/$releaseId/front-1200" else ""
            val durationMs = rec.optLong("length", 0L)
            out += OnlineTagCandidate(
                source = OnlineMetadataSource.MUSICBRAINZ,
                id = id,
                title = title,
                artist = artist,
                album = album,
                year = year,
                releaseDate = releaseDate,
                trackNumber = trackNo,
                coverUrl = thumb,
                highResCoverUrl = highRes,
                durationMs = durationMs,
                detailsLoaded = true,
            )
        }
        return out
    }

    // ------------------------------------------------------------------ Helpers

    private fun executeText(request: Request): String? {
        client.newCall(request).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
            return resp.body?.string()
        }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun String.toHttps(): String =
        if (startsWith("http://")) "https://" + substring(7) else this

    private fun joinNames(array: JSONArray?): String {
        if (array == null) return ""
        val names = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val name = array.optJSONObject(i)?.optString("name", "").orEmpty().trim()
            if (name.isNotEmpty() && name !in names) names += name
        }
        return names.joinToString("/")
    }

    private fun parseMbArtists(credits: JSONArray?): String {
        if (credits == null) return ""
        val sb = StringBuilder()
        for (i in 0 until credits.length()) {
            val item = credits.optJSONObject(i) ?: continue
            val name = item.optString("name", "").trim()
                .ifBlank { item.optJSONObject("artist")?.optString("name", "").orEmpty().trim() }
            if (name.isEmpty()) continue
            sb.append(name)
            sb.append(item.optString("joinphrase", ""))
        }
        return sb.toString().trim()
    }

    private fun formatEpochDate(epochMs: Long): Pair<String, String> {
        if (epochMs <= 0L) return "" to ""
        return runCatching {
            val date = Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).toLocalDate()
            date.year.toString() to date.format(DATE_FORMATTER)
        }.getOrDefault("" to "")
    }

    private fun parseCreditsFromLrc(lrc: String): Pair<String, String> {
        var composer = ""
        var lyricist = ""
        for (rawLine in lrc.lineSequence().take(25)) {
            val m = CREDIT_LINE_REGEX.matchEntire(rawLine.trim()) ?: continue
            val role = m.groupValues[1].lowercase()
            val value = m.groupValues[2].trim()
            if (value.isEmpty()) continue
            when {
                role in setOf("作词", "词", "lyricist", "lyrics") && lyricist.isEmpty() -> lyricist = value
                role in setOf("作曲", "曲", "composer") && composer.isEmpty() -> composer = value
            }
            if (composer.isNotEmpty() && lyricist.isNotEmpty()) break
        }
        return composer to lyricist
    }
}
