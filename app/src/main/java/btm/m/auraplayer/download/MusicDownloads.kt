package btm.m.auraplayer.download

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.util.Log
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.data.Song
import btm.m.auraplayer.data.decodeSongArtists
import btm.m.auraplayer.data.encodeSongArtists
import btm.m.auraplayer.data.qqMid
import btm.m.auraplayer.playback.DownloadSource
import btm.m.auraplayer.playback.PlaybackAudioCache
import btm.m.auraplayer.playback.StreamQuality
import btm.m.auraplayer.ui.tr
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

const val DOWNLOAD_STATUS_PREPARING = "preparing"
const val DOWNLOAD_STATUS_QUEUED = "queued"
const val DOWNLOAD_STATUS_DOWNLOADING = "downloading"
const val DOWNLOAD_STATUS_PAUSED = "paused"
const val DOWNLOAD_STATUS_WAITING_NETWORK = "waiting_network"
const val DOWNLOAD_STATUS_CONVERTING = "converting"
const val DOWNLOAD_STATUS_FAILED = "failed"

private const val ENGINE_VERSION = 2
private const val MAX_RETRY_ATTEMPTS = 3
private const val MIN_FREE_BYTES = 64L * 1024 * 1024
/** 发布峰值估算：.part、写标签后的完整副本、写入 MediaStore 时的输出副本同时存在，按 3 份计算。 */
private const val STORAGE_PEAK_COPIES = 3
/** 活动任务记录的读改写锁：进度、状态、暂停、取消都从这里过。 */
private val recordLock = Any()
private const val COVER_MAX_BYTES = 8 * 1024 * 1024

/** 加密容器阶段：无损档与降级 320k 档。 */
private const val STAGE_MAIN = "main"
private const val STAGE_320 = "320"

/** 每个档位阶段最多尝试的不同源数量。 */
private const val MAX_ENCRYPTED_TRIES_PER_STAGE = 4

/** 地址指纹保留的短参数名（位率、格式类），长参数通常是签名或令牌。 */
private val FINGERPRINT_PARAM_NAMES = setOf("bitrate", "br", "format", "quality", "level", "type", "rate", "q")

/** 音源返回加密容器且所有源与 320k 都失败时展示给用户的提示。 */
internal const val ENCRYPTED_AUDIO_MESSAGE = "该歌曲当前可用音源均返回加密文件，无法下载"

/** 已写入音乐库的下载记录。 */
data class LocalDownload(
    val prefsKey: String,
    val songKey: String,
    val provider: String,
    val remoteId: String,
    val song: Song,
    val quality: String,
    val codec: String,
    val downloadedAt: Long,
    val sizeBytes: Long,
    val lyricsUri: String = "",
) {
    val uri: String get() = song.uri
}

/** 下载队列中的一条任务，供管理页直接渲染。 */
data class DownloadTask(
    val id: Long,
    val song: Song,
    val quality: String,
    val codec: String,
    val sourceName: String,
    val channel: String,
    val status: String,
    val error: String,
    val createdAt: Long,
    val updatedAt: Long,
    val progressPercent: Int?,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSecond: Long,
    val etaSeconds: Long,
    val attempt: Int,
    val nextAttemptAtMs: Long,
) {
    val isActive: Boolean
        get() = status in setOf(
            DOWNLOAD_STATUS_PREPARING,
            DOWNLOAD_STATUS_QUEUED,
            DOWNLOAD_STATUS_DOWNLOADING,
            DOWNLOAD_STATUS_PAUSED,
            DOWNLOAD_STATUS_WAITING_NETWORK,
            DOWNLOAD_STATUS_CONVERTING,
        )

    val isPaused: Boolean get() = status == DOWNLOAD_STATUS_PAUSED
    val canPause: Boolean
        get() = status in setOf(
            DOWNLOAD_STATUS_PREPARING,
            DOWNLOAD_STATUS_QUEUED,
            DOWNLOAD_STATUS_DOWNLOADING,
            DOWNLOAD_STATUS_WAITING_NETWORK,
        )
    val canResume: Boolean get() = status == DOWNLOAD_STATUS_PAUSED
}

private data class CompletedSnapshot(
    val records: List<LocalDownload>,
    val songs: List<Song>,
    val markerKeys: Set<String>,
    val bySongKey: Map<String, LocalDownload>,
    val byAuraId: Map<String, LocalDownload>,
    val byUri: Map<String, LocalDownload>,
    val legacyBySongId: Map<Long, List<LocalDownload>>,
)

internal data class PublishedAudio(val uri: Uri, val mime: String, val title: String)

internal class PermanentDownloadException(message: String) : IOException(message)
internal class ReResolveDownloadException : IOException("DOWNLOAD_URL_EXPIRED")

/** 下载完成但内容是无法识别的加密容器，需要换源而不是重试同一个地址。 */
internal class EncryptedAudioException : IOException(ENCRYPTED_AUDIO_MESSAGE)

/**
 * 下载任务与已完成记录的唯一存储入口。
 *
 * 传输层是宿主的 [DownloadPumpWorker]（OkHttp + Range 续传），这里只负责持久化、状态机、
 * 已完成记录索引和 MediaStore 发布。任务记录存 `aura.downloads`，已完成记录存 `aura.downloaded`。
 */
object MusicDownloads {
    private val idSequence = AtomicLong(0L)
    @Volatile private var completedSnapshotCache: CompletedSnapshot? = null
    @Volatile private var cacheAppContext: Context? = null
    private val completedCacheLock = Any()
    private val sizeCache = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("aura.downloads", Context.MODE_PRIVATE)

    internal fun downloadPreferences(context: Context) = prefs(context)
    internal fun completedPreferences(context: Context) =
        context.applicationContext.getSharedPreferences("aura.downloaded", Context.MODE_PRIVATE)

    internal fun qualityRank(level: String): Int =
        StreamQuality.entries.indexOfFirst { it.level == level }

    private fun normalizedProvider(song: Song): String =
        song.provider.ifBlank { "netease" }

    private fun remoteIdOf(song: Song): String = when (song.provider) {
        "qq" -> runCatching { song.qqMid() }.getOrDefault(song.id.toString())
        "lx" -> song.lxRemoteId.ifBlank {
            runCatching { Uri.parse(song.uri).pathSegments?.getOrNull(1).orEmpty() }.getOrDefault("")
        }.ifBlank { song.id.toString() }
        else -> song.id.toString()
    }

    private fun normalizeText(value: String): String = value.trim().lowercase(Locale.ROOT)

    internal fun songFromRecord(o: JSONObject, localUri: String? = null): Song {
        val local = localUri != null
        return Song(
            id = o.optLong("id"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            album = o.optString("album"),
            albumId = o.optLong("albumId"),
            artistId = o.optLong("artistId"),
            duration = o.optLong("duration"),
            uri = localUri ?: o.optString("uri"),
            artwork = o.optString("artwork"),
            relativePath = if (local) "Music/Luna Player/" else o.optString("relativePath"),
            track = o.optInt("track"),
            year = o.optInt("year"),
            cloud = !local,
            provider = if (local) "" else o.optString("provider").let { if (it == "netease") "" else it },
            artists = decodeSongArtists(o.optString("artists")),
            lxPlatform = if (local) "" else o.optString("lxPlatform"),
            lxRemoteId = if (local) "" else o.optString("lxRemoteId"),
        )
    }

    // ---------------------------------------------------------------- 已完成记录

    internal fun invalidateCompletedSnapshot() {
        completedSnapshotCache = null
    }

    private fun completedSnapshot(context: Context): CompletedSnapshot {
        val app = context.applicationContext
        completedSnapshotCache?.let { if (cacheAppContext === app) return it }
        synchronized(completedCacheLock) {
            if (cacheAppContext !== app) {
                cacheAppContext = app
                completedSnapshotCache = null
            }
            completedSnapshotCache?.let { return it }
            val snapshot = buildCompletedSnapshot(app)
            completedSnapshotCache = snapshot
            return snapshot
        }
    }

    private fun parseCompletedRecord(key: String, value: String): LocalDownload? = runCatching {
        val o = JSONObject(value)
        val localUri = o.optString("uri")
        if (localUri.isBlank()) return@runCatching null
        val provider = o.optString("provider")
        val songKey = o.optString("songKey").ifBlank {
            if (provider.isNotBlank()) "cloud:$provider:${o.optLong("id")}" else ""
        }
        LocalDownload(
            prefsKey = key,
            songKey = songKey,
            provider = provider,
            remoteId = o.optString("remoteId").ifBlank { o.optLong("id").toString() },
            song = songFromRecord(o, localUri),
            quality = o.optString("quality").ifBlank { key.substringAfterLast(':', "") },
            codec = o.optString("codec"),
            downloadedAt = o.optLong("downloadedAt"),
            sizeBytes = o.optLong("sizeBytes"),
            lyricsUri = o.optString("lyricsUri"),
        )
    }.getOrNull()

    private fun buildCompletedSnapshot(context: Context): CompletedSnapshot {
        val records = completedPreferences(context).all.mapNotNull { (key, value) ->
            (value as? String)?.let { parseCompletedRecord(key, it) }
        }
        return snapshotFromRecords(records)
    }

    /** 用已有内存记录重建索引，避免在下载完成或删除单条记录时重新解析全部 JSON。 */
    private fun snapshotFromRecords(records: List<LocalDownload>): CompletedSnapshot {
        val markerKeys = HashSet<String>()
        val bySongKey = HashMap<String, LocalDownload>()
        val byAuraId = HashMap<String, LocalDownload>()
        val byUri = HashMap<String, LocalDownload>()
        val legacyBySongId = HashMap<Long, MutableList<LocalDownload>>()
        records.forEach { record ->
            byUri[record.uri] = record
            markerKeys += record.uri
            if (record.songKey.isNotBlank()) markerKeys += record.songKey
            if (record.provider.isNotBlank()) markerKeys += "cloud:${record.provider}:${record.remoteId}"
            if (record.songKey.isNotBlank()) {
                val previous = bySongKey[record.songKey]
                if (previous == null || record.downloadedAt >= previous.downloadedAt) {
                    bySongKey[record.songKey] = record
                }
            }
            if (record.provider.isNotBlank()) {
                val auraKey = "${record.provider}:${record.remoteId}"
                val previous = byAuraId[auraKey]
                if (previous == null || record.downloadedAt >= previous.downloadedAt) {
                    byAuraId[auraKey] = record
                }
            }
            if (record.songKey.isBlank()) {
                legacyBySongId.getOrPut(record.song.id) { mutableListOf() }.add(record)
            }
        }
        return CompletedSnapshot(
            records = records,
            songs = records.map { it.song }.distinctBy { it.key },
            markerKeys = markerKeys,
            bySongKey = bySongKey,
            byAuraId = byAuraId,
            byUri = byUri,
            legacyBySongId = legacyBySongId,
        )
    }

    /** 下载完成或删除后只改动对应记录；快照尚未建立时下次读取会自然从磁盘构建。 */
    private fun applyCompletedMutation(
        context: Context,
        removeKeys: Set<String>,
        added: LocalDownload?,
    ) {
        val app = context.applicationContext
        synchronized(completedCacheLock) {
            if (cacheAppContext !== app) return
            val current = completedSnapshotCache ?: return
            val updated = ArrayList<LocalDownload>(current.records.size + if (added != null) 1 else 0)
            current.records.forEach { record ->
                if (record.prefsKey !in removeKeys && record.prefsKey != added?.prefsKey) updated += record
            }
            if (added != null) updated += added
            completedSnapshotCache = snapshotFromRecords(updated)
        }
    }

    fun completedRecords(context: Context): List<LocalDownload> =
        completedSnapshot(context).records

    fun downloadedSongs(context: Context): List<Song> =
        completedSnapshot(context).songs

    /** 本地歌曲用 URI、云歌曲用 songKey 进行 O(1) 已下载标识判断，避免逐首查询下载记录。 */
    fun downloadedMarkerKeys(context: Context): Set<String> =
        completedSnapshot(context).markerKeys

    fun isDownloaded(context: Context, song: Song, quality: StreamQuality): Boolean =
        findLocal(context, song)?.quality == quality.level

    fun findLocal(context: Context, song: Song): LocalDownload? {
        val snapshot = completedSnapshot(context)
        if (!song.cloud) return snapshot.byUri[song.uri]
        snapshot.bySongKey[song.key]?.let { return it }
        // 与“已下载”标识共用同一套规则：cloud:provider:remoteId 合成键命中也算已下载。
        val provider = normalizedProvider(song)
        val remoteId = remoteIdOf(song)
        if (provider.isNotBlank() && remoteId.isNotBlank()) {
            snapshot.byAuraId["$provider:$remoteId"]?.let { return it }
        }
        val legacy = snapshot.legacyBySongId[song.id] ?: return null
        return legacy.firstOrNull { record ->
            normalizeText(record.song.title) == normalizeText(song.title) &&
                normalizeText(record.song.artist) == normalizeText(song.artist)
        }
    }

    fun findLocalIn(records: List<LocalDownload>, song: Song): LocalDownload? {
        if (!song.cloud) return records.firstOrNull { it.uri == song.uri }
        return records.firstOrNull { it.songKey == song.key }
            ?: records.firstOrNull { record ->
                record.songKey.isBlank() && record.song.id == song.id &&
                    normalizeText(record.song.title) == normalizeText(song.title) &&
                    normalizeText(record.song.artist) == normalizeText(song.artist)
            }
    }

    fun localDownloadForAuraUri(context: Context, uri: Uri): String? {
        val provider = when (uri.host) {
            "netease" -> "netease"
            "bodian" -> "bodian"
            "qqmusic" -> "qq"
            "lx" -> "lx"
            else -> return null
        }
        val remoteId = uri.lastPathSegment ?: return null
        val snapshot = completedSnapshot(context)
        val legacyRecord = if (provider == "netease") {
            val titleQuery = uri.getQueryParameter("t")
            snapshot.legacyBySongId[remoteId.toLongOrNull()]?.firstOrNull { legacy ->
                titleQuery.isNullOrBlank() || normalizeText(legacy.song.title) == normalizeText(titleQuery)
            }
        } else null
        val record = snapshot.byAuraId["$provider:$remoteId"] ?: legacyRecord ?: return null
        // 已下载的歌曲一律用本地文件播放，手动选更高在线音质也不再走解析。
        return record.uri
    }

    internal fun markDownloaded(
        context: Context,
        song: Song,
        quality: String,
        publishedUri: String,
        codec: String = "",
        sizeBytes: Long = 0L,
        downloadedAt: Long = System.currentTimeMillis(),
        lyricsUri: String = "",
    ) {
        val store = completedPreferences(context)
        val value = JSONObject().apply {
            put("id", song.id); put("title", song.title); put("artist", song.artist); put("album", song.album)
            put("albumId", song.albumId); put("artistId", song.artistId); put("duration", song.duration)
            put("uri", publishedUri); put("artwork", song.artwork); put("artists", encodeSongArtists(song.artists))
            put("songKey", song.key)
            put("provider", normalizedProvider(song))
            put("remoteId", remoteIdOf(song))
            put("quality", quality)
            put("codec", codec)
            put("downloadedAt", downloadedAt)
            put("sizeBytes", sizeBytes)
            put("lyricsUri", lyricsUri)
            put("track", song.track); put("year", song.year)
            put("lxPlatform", song.lxPlatform); put("lxRemoteId", song.lxRemoteId)
        }
        // 同一首歌只保留最新下载的一份，新文件校验通过后再删除旧文件。
        // 与本次写入 URI 相同的记录不参与删除（崩溃恢复时当前 URI 就是刚恢复出来的成品）。
        val existing = completedRecords(context)
        val duplicates = existing.filter { record ->
            record.uri != publishedUri && (
                record.prefsKey == song.key || record.songKey == song.key ||
                    (record.songKey.isBlank() && record.song.id == song.id &&
                        normalizeText(record.song.title) == normalizeText(song.title) &&
                        normalizeText(record.song.artist) == normalizeText(song.artist))
                )
        }
        val sameUriOldKeys = existing.filter { it.uri == publishedUri && it.prefsKey != song.key }.map { it.prefsKey }
        duplicates.forEach {
            sizeCache.remove(it.uri)
            deleteRecordFile(context, it.uri)
            deleteLyricsFile(context, it.lyricsUri)
        }
        val editor = store.edit()
        (duplicates.map { it.prefsKey } + sameUriOldKeys).forEach { editor.remove(it) }
        editor.putString(song.key, value.toString())
        if (editor.commit()) {
            applyCompletedMutation(
                context = context,
                removeKeys = (duplicates.map { it.prefsKey } + sameUriOldKeys).toHashSet(),
                added = parseCompletedRecord(song.key, value.toString()),
            )
        } else {
            invalidateCompletedSnapshot()
        }
    }

    internal fun markDownloaded(
        context: Context,
        info: JSONObject,
        publishedUri: String,
        sizeBytes: Long = 0L,
        lyricsUri: String = "",
        codec: String = "",
    ) {
        markDownloaded(
            context = context,
            song = songFromRecord(info),
            quality = info.optString("quality"),
            publishedUri = publishedUri,
            codec = codec.ifBlank { info.optString("codec") },
            sizeBytes = sizeBytes,
            downloadedAt = System.currentTimeMillis(),
            lyricsUri = lyricsUri,
        )
    }

    // ---------------------------------------------------------------- 任务队列

    private fun nextId(context: Context): Long {
        val base = System.currentTimeMillis() * 1000L
        var candidate = base + (idSequence.incrementAndGet() % 1000L)
        while (prefs(context).contains("$candidate")) candidate++
        return candidate
    }

    private fun songRecord(song: Song): JSONObject = JSONObject()
        .put("id", song.id).put("title", song.title).put("artist", song.artist)
        .put("album", song.album).put("albumId", song.albumId).put("artistId", song.artistId)
        .put("duration", song.duration).put("artwork", song.artwork).put("track", song.track)
        .put("year", song.year).put("artists", encodeSongArtists(song.artists))
        .put("songKey", song.key).put("provider", normalizedProvider(song))
        .put("remoteId", remoteIdOf(song)).put("uri", song.uri)
        .put("lxPlatform", song.lxPlatform).put("lxRemoteId", song.lxRemoteId)

    /** 创建一条“解析音源中”的任务，返回任务 ID。 */
    fun begin(context: Context, song: Song, quality: StreamQuality): Long {
        // 同一首歌已经在队列里（含暂停）就复用原任务，避免重复下载和孤儿文件。
        activeTaskId(context, song.key)?.let { return it }
        val id = nextId(context)
        val record = songRecord(song).apply {
            put("quality", quality.level)
            put("status", DOWNLOAD_STATUS_PREPARING)
            put("engine", ENGINE_VERSION)
            put("attempt", 0)
            put("bytesDownloaded", 0L)
            put("totalBytes", 0L)
            put("speedBytesPerSecond", 0L)
            put("nextAttemptAt", 0L)
            put("createdAt", System.currentTimeMillis())
            put("updatedAt", System.currentTimeMillis())
        }
        check(prefs(context).edit().putString("$id", record.toString()).commit()) { "DOWNLOAD_SAVE_FAILED" }
        return id
    }

    private fun activeTaskId(context: Context, songKey: String): Long? {
        if (songKey.isBlank()) return null
        prefs(context).all.forEach { (key, value) ->
            val id = key.toLongOrNull() ?: return@forEach
            val info = runCatching { JSONObject(value as String) }.getOrNull() ?: return@forEach
            if (info.optString("songKey") == songKey && info.optString("status") in ACTIVE_STATUSES) return id
        }
        return null
    }

    internal fun record(context: Context, id: Long): JSONObject? =
        prefs(context).getString("$id", null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    internal fun save(context: Context, id: Long, value: JSONObject) {
        synchronized(recordLock) {
            check(prefs(context).edit().putString("$id", value.toString()).commit()) { "DOWNLOAD_SAVE_FAILED" }
        }
    }

    /**
     * 活动任务的读-改-写在同一把锁里完成，写入前确认记录仍然存在，
     * 避免进度线程用旧快照覆盖取消、暂停，或把已删除的取消任务写回来。
     */
    private inline fun mutate(context: Context, id: Long, block: (JSONObject) -> Unit): JSONObject? =
        synchronized(recordLock) {
            val info = record(context, id) ?: return null
            block(info)
            prefs(context).edit().putString("$id", info.toString()).commit()
            info
        }

    private fun mutateIfExists(context: Context, id: Long, block: (JSONObject) -> Unit): Boolean =
        synchronized(recordLock) {
            val info = record(context, id) ?: return false
            block(info)
            prefs(context).edit().putString("$id", info.toString()).commit()
        }

    internal fun updateStatus(context: Context, id: Long, status: String, error: String = "") {
        mutate(context, id) { info ->
            info.put("status", status)
            info.put("error", error)
            if (status != DOWNLOAD_STATUS_DOWNLOADING) info.put("speedBytesPerSecond", 0L)
            if (status == DOWNLOAD_STATUS_PAUSED || status == DOWNLOAD_STATUS_QUEUED) {
                info.put("nextAttemptAt", 0L)
            }
            info.put("updatedAt", System.currentTimeMillis())
        }
    }

    internal fun updateProgress(context: Context, id: Long, downloaded: Long, total: Long, speedBytesPerSecond: Long) {
        mutate(context, id) { info ->
            info.put("bytesDownloaded", downloaded.coerceAtLeast(0L))
                .put("totalBytes", total.coerceAtLeast(0L))
                .put("speedBytesPerSecond", speedBytesPerSecond.coerceAtLeast(0L))
                .put("updatedAt", System.currentTimeMillis())
        }
    }

    private fun updateRetry(context: Context, id: Long, attempt: Int, nextAttemptAt: Long, error: String) {
        mutate(context, id) { info ->
            info.put("status", DOWNLOAD_STATUS_QUEUED)
                .put("attempt", attempt)
                .put("nextAttemptAt", nextAttemptAt)
                .put("error", error)
                .put("speedBytesPerSecond", 0L)
                .put("updatedAt", System.currentTimeMillis())
        }
    }

    /**
     * 标记 .part 文件是否已完整下载。发布阶段（写标签、入 MediaStore）失败重试时，
     * 只要临时文件完整就不再重新下载，直接重试发布。
     */
    internal fun markPartReady(context: Context, id: Long, ready: Boolean) {
        mutate(context, id) { info -> info.put("partReady", ready) }
    }

    internal fun updateSource(context: Context, id: Long, source: DownloadSource) {
        val headers = JSONObject().apply { source.headers.forEach { (key, value) -> put(key, value) } }
        mutate(context, id) { info ->
            info.put("url", source.url)
                .put("headers", headers.toString())
                .put("sourceName", source.sourceName)
                .put("channel", source.channel)
                .put("codec", source.codec)
                .put("quality", source.quality.level)
                .put("partReady", false)
                .put("status", DOWNLOAD_STATUS_QUEUED)
                .put("error", "")
                .put("nextAttemptAt", 0L)
                .put("updatedAt", System.currentTimeMillis())
        }
    }

    internal fun remove(context: Context, id: Long) {
        synchronized(recordLock) {
            prefs(context).edit().remove("$id").commit()
        }
    }

    fun pause(context: Context, id: Long) {
        var changed = false
        synchronized(recordLock) {
            val info = record(context, id) ?: return
            if (info.optString("status") == DOWNLOAD_STATUS_FAILED) return
            info.put("status", DOWNLOAD_STATUS_PAUSED)
                .put("speedBytesPerSecond", 0L)
                .put("updatedAt", System.currentTimeMillis())
            changed = prefs(context).edit().putString("$id", info.toString()).commit()
        }
        if (changed) {
            DownloadCoordinator.markPaused(id)
            DownloadCoordinator.cancelCall(id)
            DownloadCoordinator.ensurePump(context)
        }
    }

    fun resume(context: Context, id: Long) {
        val status = synchronized(recordLock) { record(context, id)?.optString("status") } ?: return
        if (status == DOWNLOAD_STATUS_FAILED) {
            retry(context, id)
            return
        }
        mutateIfExists(context, id) { info ->
            info.put("status", DOWNLOAD_STATUS_QUEUED)
                .put("nextAttemptAt", 0L)
                .put("error", "")
                .put("updatedAt", System.currentTimeMillis())
        }
        DownloadCoordinator.clearPaused(id)
        DownloadCoordinator.clearCancelled(id)
        DownloadCoordinator.ensurePump(context)
    }

    fun retry(context: Context, id: Long) {
        // 加密容器失败后手动重试：清空换源记录与档位阶段，重新从原始档位、全部音源开始解析。
        val changed = mutateIfExists(context, id) { info ->
            info.put("status", DOWNLOAD_STATUS_QUEUED)
                .put("attempt", 0)
                .put("nextAttemptAt", 0L)
                .put("error", "")
                .put("speedBytesPerSecond", 0L)
                .put("encryptedStage", "")
                .put("encryptedMainQuality", "")
                .put("encryptedTriedSources", "")
                .put("encryptedTriedUrls", "")
                .put("updatedAt", System.currentTimeMillis())
        }
        if (!changed) return
        DownloadCoordinator.clearCancelled(id)
        DownloadCoordinator.clearPaused(id)
        DownloadCoordinator.ensurePump(context)
    }

    fun cancel(context: Context, id: Long) {
        DownloadCoordinator.markCancelled(id)
        DownloadCoordinator.cancelCall(id)
        synchronized(recordLock) {
            partFile(context, id).delete()
            prefs(context).edit().remove("$id").commit()
        }
    }

    /** 失败任务直接删记录；其它状态走取消，避免误删正在下载的进度。 */
    fun removeFailed(context: Context, id: Long) {
        val info = record(context, id) ?: return
        if (info.optString("status") == DOWNLOAD_STATUS_FAILED) {
            partFile(context, id).delete()
            remove(context, id)
        } else {
            cancel(context, id)
        }
    }

    fun pauseAll(context: Context) {
        synchronized(recordLock) {
            prefs(context).all.keys.mapNotNull(String::toLongOrNull).forEach { id ->
                val info = record(context, id) ?: return@forEach
                if (info.optString("status") !in ACTIVE_STATUSES) return@forEach
                DownloadCoordinator.markPaused(id)
                DownloadCoordinator.cancelCall(id)
                info.put("status", DOWNLOAD_STATUS_PAUSED)
                    .put("speedBytesPerSecond", 0L)
                    .put("updatedAt", System.currentTimeMillis())
                prefs(context).edit().putString("$id", info.toString()).commit()
            }
        }
        DownloadNotifications.cancelSummary(context)
        DownloadCoordinator.ensurePump(context)
    }

    fun resumeAll(context: Context) {
        synchronized(recordLock) {
            prefs(context).all.keys.mapNotNull(String::toLongOrNull).forEach { id ->
                val info = record(context, id) ?: return@forEach
                val status = info.optString("status")
                if (status != DOWNLOAD_STATUS_PAUSED && status != DOWNLOAD_STATUS_WAITING_NETWORK) return@forEach
                DownloadCoordinator.clearPaused(id)
                DownloadCoordinator.clearCancelled(id)
                info.put("status", DOWNLOAD_STATUS_QUEUED)
                    .put("nextAttemptAt", 0L)
                    .put("error", "")
                    .put("updatedAt", System.currentTimeMillis())
                prefs(context).edit().putString("$id", info.toString()).commit()
            }
        }
        DownloadCoordinator.ensurePump(context)
    }

    fun cancelAll(context: Context) {
        prefs(context).all.keys.mapNotNull(String::toLongOrNull).forEach { id ->
            DownloadCoordinator.markCancelled(id)
            DownloadCoordinator.cancelCall(id)
            partFile(context, id).delete()
            prefs(context).edit().remove("$id").commit()
        }
        DownloadCoordinator.cancelAllCalls()
        runCatching {
            androidx.work.WorkManager.getInstance(context.applicationContext)
                .cancelUniqueWork(DownloadCoordinator.PUMP_WORK_NAME)
        }
        DownloadNotifications.cancelSummary(context)
    }

    /** App 启动时恢复未完成任务；旧版 DownloadManager 任务标记失败，避免卡在“下载中”。 */
    fun resumePending(context: Context) {
        migrateLegacy(context)
        cleanupOrphanParts(context)
        var hasRunnable = false
        prefs(context).all.keys.mapNotNull(String::toLongOrNull).forEach { id ->
            val info = record(context, id) ?: return@forEach
            when (info.optString("status")) {
                DOWNLOAD_STATUS_DOWNLOADING, DOWNLOAD_STATUS_CONVERTING, DOWNLOAD_STATUS_PREPARING -> {
                    info.put("status", DOWNLOAD_STATUS_QUEUED)
                        .put("speedBytesPerSecond", 0L)
                        .put("nextAttemptAt", 0L)
                        .put("updatedAt", System.currentTimeMillis())
                    save(context, id, info)
                    hasRunnable = true
                }
                DOWNLOAD_STATUS_QUEUED, DOWNLOAD_STATUS_WAITING_NETWORK -> hasRunnable = true
            }
        }
        DownloadCoordinator.ensureNetworkCallback(context)
        if (hasRunnable) DownloadCoordinator.ensurePump(context)
    }

    private fun cleanupOrphanParts(context: Context) {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        dir.listFiles { file -> file.name.startsWith("aura-") && file.name.endsWith(".part") }?.forEach { file ->
            val id = file.name.removePrefix("aura-").removeSuffix(".part").toLongOrNull()
            if (id == null || !prefs(context).contains("$id")) file.delete()
        }
    }

    private fun migrateLegacy(context: Context) {
        prefs(context).all.forEach { (key, value) ->
            val id = key.toLongOrNull() ?: return@forEach
            val info = runCatching { JSONObject(value as String) }.getOrNull() ?: return@forEach
            if (info.has("engine")) return@forEach
            info.put("engine", ENGINE_VERSION)
            if (info.optString("status") != DOWNLOAD_STATUS_FAILED) {
                info.put("status", DOWNLOAD_STATUS_FAILED)
                    .put("error", "旧版下载任务已停止，请重试")
                    .put("speedBytesPerSecond", 0L)
                    .put("updatedAt", System.currentTimeMillis())
            }
            save(context, id, info)
        }
    }

    internal fun markWaitingNetwork(context: Context) {
        prefs(context).all.keys.mapNotNull(String::toLongOrNull).forEach { id ->
            val info = record(context, id) ?: return@forEach
            if (info.optString("status") != DOWNLOAD_STATUS_QUEUED) return@forEach
            info.put("status", DOWNLOAD_STATUS_WAITING_NETWORK).put("updatedAt", System.currentTimeMillis())
            save(context, id, info)
        }
    }

    internal fun clearWaitingNetwork(context: Context) {
        prefs(context).all.keys.mapNotNull(String::toLongOrNull).forEach { id ->
            val info = record(context, id) ?: return@forEach
            if (info.optString("status") != DOWNLOAD_STATUS_WAITING_NETWORK) return@forEach
            info.put("status", DOWNLOAD_STATUS_QUEUED).put("updatedAt", System.currentTimeMillis())
            save(context, id, info)
        }
    }

    fun downloadTasks(context: Context): List<DownloadTask> =
        prefs(context).all.mapNotNull { (key, value) ->
            val id = key.toLongOrNull() ?: return@mapNotNull null
            runCatching {
                val o = JSONObject(value as String)
                val downloaded = o.optLong("bytesDownloaded").coerceAtLeast(0L)
                val total = o.optLong("totalBytes").coerceAtLeast(0L)
                val status = o.optString("status").ifBlank {
                    if (o.has("engine")) DOWNLOAD_STATUS_QUEUED else DOWNLOAD_STATUS_FAILED
                }
                val speed = o.optLong("speedBytesPerSecond").coerceAtLeast(0L)
                val remaining = (total - downloaded).coerceAtLeast(0L)
                DownloadTask(
                    id = id,
                    song = songFromRecord(o),
                    quality = o.optString("quality"),
                    codec = o.optString("codec"),
                    sourceName = o.optString("sourceName"),
                    channel = o.optString("channel"),
                    status = status,
                    error = o.optString("error"),
                    createdAt = o.optLong("createdAt"),
                    updatedAt = o.optLong("updatedAt"),
                    progressPercent = if (total > 0L) ((downloaded * 100L) / total).toInt().coerceIn(0, 100) else null,
                    downloadedBytes = downloaded,
                    totalBytes = total,
                    speedBytesPerSecond = speed,
                    etaSeconds = if (speed > 0L && remaining > 0L) remaining / speed else 0L,
                    attempt = o.optInt("attempt"),
                    nextAttemptAtMs = o.optLong("nextAttemptAt"),
                )
            }.getOrNull()
        }.sortedWith(compareBy({ it.createdAt }, { it.id }))

    fun activeSpeed(context: Context): Long =
        downloadTasks(context).filter { it.status == DOWNLOAD_STATUS_DOWNLOADING }.sumOf { it.speedBytesPerSecond }

    fun remainingBytes(context: Context): Long =
        downloadTasks(context)
            .filter { it.isActive && it.totalBytes > 0L }
            .sumOf { (it.totalBytes - it.downloadedBytes).coerceAtLeast(0L) }

    fun taskCounts(context: Context): Pair<Int, Int> {
        var active = 0
        var failed = 0
        prefs(context).all.values.forEach { value ->
            runCatching {
                val status = JSONObject(value as String).optString("status")
                if (status == DOWNLOAD_STATUS_FAILED) failed++ else active++
            }
        }
        return active to failed
    }

    fun completedSummary(context: Context): Pair<Int, Long> {
        val records = completedSnapshot(context).records
        var total = 0L
        records.forEach { record -> total += recordSize(context, record) }
        return records.size to total
    }

    /** 已下载文件的字节数；优先使用下载记录和内存缓存，避免反复查询 MediaStore。 */
    fun recordSize(context: Context, record: LocalDownload): Long {
        if (record.sizeBytes > 0) return record.sizeBytes
        sizeCache[record.uri]?.let { return it }
        val size = queryUriSize(context, record.uri)
        if (size > 0) sizeCache[record.uri] = size
        return size
    }

    internal fun queryUriSize(context: Context, uri: String): Long {
        val parsed = runCatching { Uri.parse(uri) }.getOrNull() ?: return 0L
        return runCatching {
            context.contentResolver.query(parsed, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getLong(0).coerceAtLeast(0L) else 0L
            } ?: 0L
        }.getOrDefault(0L).takeIf { it > 0L } ?: runCatching {
            context.contentResolver.openAssetFileDescriptor(parsed, "r")?.use { it.length }?.coerceAtLeast(0L) ?: 0L
        }.getOrDefault(0L)
    }

    fun deleteCompleted(context: Context, records: List<LocalDownload>) {
        if (records.isEmpty()) return
        val editor = completedPreferences(context).edit()
        records.forEach { record ->
            sizeCache.remove(record.uri)
            deleteRecordFile(context, record.uri)
            deleteLyricsFile(context, record.lyricsUri)
            editor.remove(record.prefsKey)
        }
        if (editor.commit()) {
            applyCompletedMutation(
                context = context,
                removeKeys = records.mapTo(HashSet()) { it.prefsKey },
                added = null,
            )
        } else {
            invalidateCompletedSnapshot()
        }
    }

    /** 返回需要删除的旧重复记录，每组保留下载时间最新的一条。 */
    fun duplicateCleanupCandidates(context: Context): List<LocalDownload> {
        val records = completedRecords(context)
        // 单个记录也可能存在旧版本遗留的重复文件，只有完全没有记录时才无法参照、直接跳过。
        if (records.isEmpty()) return emptyList()
        fun identity(record: LocalDownload): String =
            record.songKey.ifBlank { legacyIdentityFrom(record) }
        fun timeOf(record: LocalDownload): Long {
            if (record.downloadedAt > 0) return record.downloadedAt
            return runCatching {
                context.contentResolver.query(Uri.parse(record.uri), arrayOf(MediaStore.Audio.Media.DATE_ADDED), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getLong(0) * 1000L else 0L
                } ?: 0L
            }.getOrDefault(0L)
        }
        return records.groupBy(::identity).values.flatMap { group ->
            if (group.size <= 1) emptyList()
            else group.sortedByDescending(::timeOf).drop(1)
        } + orphanMediaStoreDuplicates(context, records)
    }

    /** 旧版本重复下载时可能覆盖了记录键，留下未被 aura.downloaded 引用的同名旧文件。 */
    private fun orphanMediaStoreDuplicates(context: Context, records: List<LocalDownload>): List<LocalDownload> {
        if (records.isEmpty()) return emptyList()
        val referencedIds = records.mapNotNull { runCatching { Uri.parse(it.uri).lastPathSegment }.getOrNull() }.toSet()
        val trackedByTitleArtist = records.associateBy {
            normalizeText(it.song.title) + "\u0000" + normalizeText(it.song.artist)
        }
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val result = mutableListOf<LocalDownload>()
        runCatching {
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.DATE_ADDED,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DURATION,
            )
            val selection = "${MediaStore.Audio.Media.RELATIVE_PATH} LIKE ?"
            context.contentResolver.query(collection, projection, selection, arrayOf("Music/Luna Player/%"), null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val mediaId = cursor.getLong(0)
                    if (mediaId.toString() in referencedIds) continue
                    val title = cursor.getString(1).orEmpty()
                    val artist = cursor.getString(2).orEmpty()
                    if (title.isBlank() || artist.isBlank()) continue
                    val tracked = trackedByTitleArtist[normalizeText(title) + "\u0000" + normalizeText(artist)] ?: continue
                    // 只清理能证明是旧版本重复下载的文件：时长必须一致、写入时间必须早于当前已下载记录。
                    // 时长或时间取不到时宁可不清理，避免误删用户手动放入或同名不同版本的文件。
                    val durationMs = cursor.getLong(5)
                    val addedAtMs = cursor.getLong(3) * 1000L
                    val trackedDuration = tracked.song.duration
                    if (durationMs <= 0L || trackedDuration <= 0L) continue
                    if (kotlin.math.abs(durationMs - trackedDuration) > 2_000L) continue
                    if (tracked.downloadedAt <= 0L || addedAtMs <= 0L) continue
                    if (addedAtMs > tracked.downloadedAt + 5_000L) continue
                    val uri = ContentUris.withAppendedId(collection, mediaId).toString()
                    result += LocalDownload(
                        prefsKey = "",
                        songKey = tracked.songKey,
                        provider = tracked.provider,
                        remoteId = tracked.remoteId,
                        song = Song(
                            id = tracked.song.id,
                            title = title,
                            artist = artist,
                            album = tracked.song.album,
                            duration = durationMs,
                            uri = uri,
                            artwork = tracked.song.artwork,
                            relativePath = "Music/Luna Player/",
                            cloud = false,
                        ),
                        quality = tracked.quality,
                        codec = "",
                        downloadedAt = addedAtMs,
                        sizeBytes = cursor.getLong(4).coerceAtLeast(0L),
                    )
                }
            }
        }
        return result
    }

    private fun legacyIdentityFrom(record: LocalDownload): String =
        "legacy:${record.song.id}:${normalizeText(record.song.title)}:${normalizeText(record.song.artist)}"

    private fun deleteRecordFile(context: Context, uri: String) {
        if (!uri.startsWith("content://")) return
        runCatching { context.contentResolver.delete(Uri.parse(uri), null, null) }
    }

    private fun deleteLyricsFile(context: Context, uri: String) {
        if (!uri.startsWith("content://")) return
        runCatching { context.contentResolver.delete(Uri.parse(uri), null, null) }
    }

    // ---------------------------------------------------------------- 传输与发布

    internal fun partFile(context: Context, id: Long): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "aura-$id.part")
    }

    internal fun parseHeaders(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        return runCatching {
            val o = JSONObject(raw)
            buildMap {
                o.keys().forEach { key ->
                    o.optString(key).takeIf { it.isNotBlank() }?.let { put(key, it) }
                }
            }
        }.getOrDefault(emptyMap())
    }

    internal fun buildRequest(url: String, headers: Map<String, String>, existingBytes: Long): Request {
        return try {
            Request.Builder().url(url).apply {
                headers.forEach { (key, value) ->
                    if (key.isNotBlank() && value.isNotBlank()) header(key, value)
                }
                if (existingBytes > 0L) header("Range", "bytes=$existingBytes-")
            }.build()
        } catch (e: IllegalArgumentException) {
            throw PermanentDownloadException("无效的下载地址")
        }
    }

    internal fun checkStorage(context: Context, totalBytes: Long, copies: Int = STORAGE_PEAK_COPIES) {
        if (totalBytes <= 0L) return
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        val stat = android.os.StatFs(dir.absolutePath)
        val required = totalBytes.coerceAtLeast(1L) * copies.coerceAtLeast(1) + MIN_FREE_BYTES
        if (stat.availableBytes < required) {
            throw PermanentDownloadException("存储空间不足")
        }
    }

    internal fun qualityFallback(quality: StreamQuality): List<StreamQuality> = when (quality) {
        StreamQuality.STANDARD -> listOf(StreamQuality.STANDARD)
        StreamQuality.HIGHER -> listOf(StreamQuality.HIGHER, StreamQuality.STANDARD)
        StreamQuality.HIGH -> listOf(StreamQuality.HIGH, StreamQuality.HIGHER, StreamQuality.STANDARD)
        else -> listOf(quality, StreamQuality.HIGH, StreamQuality.HIGHER, StreamQuality.STANDARD)
    }

    internal suspend fun resolveSource(
        context: Context,
        song: Song,
        quality: StreamQuality,
        excludedSources: Set<String> = emptySet(),
        strict: Boolean = false,
    ): DownloadSource {
        val app = context.applicationContext as AuraApplication
        val levels = if (strict) listOf(quality) else qualityFallback(quality)
        return withContext(Dispatchers.IO) {
            var last: Exception? = null
            for (candidate in levels) {
                try {
                    return@withContext app.audioRouter.resolveDownloadSourceBlocking(song, candidate, excludedSources)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    last = e
                }
            }
            throw last ?: IOException("DOWNLOAD_SOURCE_UNAVAILABLE")
        }
    }

    private fun parseStringList(info: JSONObject, field: String): Set<String> {
        val raw = info.optString(field)
        if (raw.isBlank()) return emptySet()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { array.optString(it).takeIf(String::isNotBlank) }.toSet()
        }.getOrDefault(emptySet())
    }

    /**
     * 下载地址指纹：host + path + 保留短参数（位率、格式等），去掉长签名与 token。
     * 用于判断换源后拿到的还是不是同一个文件，避免反复下载同一个加密文件。
     */
    internal fun urlFingerprint(raw: String): String {
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return ""
        val host = uri.host?.lowercase(Locale.ROOT).orEmpty()
        val path = uri.path.orEmpty()
        if (host.isBlank() && path.isBlank()) return ""
        val kept = uri.queryParameterNames
            .filter { name ->
                val lower = name.lowercase(Locale.ROOT)
                lower in FINGERPRINT_PARAM_NAMES ||
                    lower.contains("bitrate") || lower.contains("format") || lower.contains("quality") ||
                    (uri.getQueryParameter(name)?.let { it.isNotEmpty() && it.length <= 12 } == true)
            }
            .sorted()
            .joinToString("&") { name -> "$name=${uri.getQueryParameter(name).orEmpty()}" }
        return "$host$path|$kept"
    }

    /**
     * 当前源返回了加密容器（无法解码）时调用：
     * 1. 丢掉临时文件，把已失败源与已试过的地址指纹记入本任务；
     * 2. 无损阶段按源逐个换，最多 [MAX_ENCRYPTED_TRIES_PER_STAGE] 个源，同地址指纹跳过；
     * 3. 无损阶段没有可用源可换时自动降到 320k，在 320k 阶段重新按源试；
     * 4. 全部失败才把任务置为失败。
     *
     * @return true 表示已解析到新源，调用方继续下载；false 表示任务已按最终失败收尾。
     */
    internal suspend fun switchSourceAfterEncrypted(context: Context, id: Long): Boolean {
        val info = record(context, id) ?: return false
        if (DownloadCoordinator.isCancelled(id)) return false
        if (DownloadCoordinator.isPaused(id)) {
            updateStatus(context, id, DOWNLOAD_STATUS_PAUSED)
            return false
        }
        partFile(context, id).delete()
        val song = songFromRecord(info)
        val stage = info.optString("encryptedStage").ifBlank { STAGE_MAIN }
        val mainLevel = info.optString("encryptedMainQuality").ifBlank { info.optString("quality") }
        val mainQuality = StreamQuality.entries.firstOrNull { it.level == mainLevel } ?: StreamQuality.LOSSLESS
        val triedSources = parseStringList(info, "encryptedTriedSources").toMutableSet()
        val triedUrls = parseStringList(info, "encryptedTriedUrls").toMutableSet()
        val failedSource = info.optString("sourceName").trim()
        val failedUrl = info.optString("url")
        if (failedSource.isNotEmpty()) triedSources += failedSource
        urlFingerprint(failedUrl).takeIf { it.isNotBlank() }?.let { triedUrls += it }
        info.put("partReady", false)
            .put("url", "")
            .put("headers", "{}")
            .put("speedBytesPerSecond", 0L)
            .put("updatedAt", System.currentTimeMillis())
        save(context, id, info)

        // 在给定档位下找一个没失败过的源；解析出来的地址指纹如果已经下过，也跳过。
        suspend fun pick(strictQuality: StreamQuality, excludedSeed: Set<String>): DownloadSource? {
            val excluded = excludedSeed.toMutableSet()
            repeat(MAX_ENCRYPTED_TRIES_PER_STAGE + 2) {
                val source = try {
                    resolveSource(context, song, strictQuality, excluded, strict = true)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                } ?: return null
                val fingerprint = urlFingerprint(source.url)
                if (fingerprint.isBlank() || fingerprint !in triedUrls) return source
                // 地址指纹相同说明是同一个文件，不再重复下载，把该源排除后继续找下一个。
                val name = source.sourceName.trim()
                if (name.isEmpty() || !excluded.add(name)) return null
                triedSources += name
                if (triedSources.size >= MAX_ENCRYPTED_TRIES_PER_STAGE) return null
            }
            return null
        }

        var nextStage = stage
        var next: DownloadSource? = null
        if (stage == STAGE_MAIN) {
            if (triedSources.size < MAX_ENCRYPTED_TRIES_PER_STAGE) {
                next = pick(mainQuality, triedSources)
            }
            if (next == null) {
                // 无损阶段没有可换的源了，自动降到 320k；320k 阶段允许所有源重新参与，只按地址指纹防重复。
                val canDegrade = qualityRank(mainQuality.level) > qualityRank(StreamQuality.HIGH.level)
                if (canDegrade) {
                    nextStage = STAGE_320
                    triedSources.clear()
                    next = pick(StreamQuality.HIGH, emptySet())
                }
            }
        } else {
            if (triedSources.size < MAX_ENCRYPTED_TRIES_PER_STAGE) {
                next = pick(StreamQuality.HIGH, triedSources)
            }
        }
        if (next == null) {
            Log.w(
                "AuraDownload",
                "加密容器：阶段 $stage 无可用源（已试源 $triedSources，已试地址指纹 $triedUrls），任务失败",
            )
            info.put("status", DOWNLOAD_STATUS_FAILED)
                .put("error", ENCRYPTED_AUDIO_MESSAGE)
                .put("nextAttemptAt", 0L)
                .put("encryptedStage", nextStage)
                .put("encryptedMainQuality", mainLevel)
                .put("encryptedTriedSources", JSONArray(triedSources.toList()).toString())
                .put("encryptedTriedUrls", JSONArray(triedUrls.toList()).toString())
            save(context, id, info)
            DownloadNotifications.showFailed(context, id, info.optString("title"), ENCRYPTED_AUDIO_MESSAGE)
            return false
        }
        Log.i(
            "AuraDownload",
            "加密容器：源「$failedSource」失败，阶段 $stage -> $nextStage，已试源 $triedSources，" +
                "换源 -> 「${next.sourceName}」${next.quality.level}",
        )
        info.put("encryptedStage", nextStage)
            .put("encryptedMainQuality", mainLevel)
            .put("encryptedTriedSources", JSONArray(triedSources.toList()).toString())
            .put("encryptedTriedUrls", JSONArray(triedUrls.toList()).toString())
        save(context, id, info)
        // updateSource 写入新地址与新档位并把状态置回排队，循环里接着下载新源。
        updateSource(context, id, next)
        return true
    }

    internal fun handleFailure(context: Context, id: Long, error: Throwable) {
        val info = record(context, id) ?: return
        // 暂停/取消会打断 OkHttp 读循环，这里必须按暂停处理，不能写成重试。
        if (DownloadCoordinator.isCancelled(id)) return
        if (DownloadCoordinator.isPaused(id)) {
            updateStatus(context, id, DOWNLOAD_STATUS_PAUSED)
            return
        }
        val message = error.message?.takeIf { it.isNotBlank() } ?: "DOWNLOAD_FAILED"
        val attempt = info.optInt("attempt") + 1
        val retryable = error !is PermanentDownloadException && attempt <= MAX_RETRY_ATTEMPTS
        if (retryable) {
            val delayMs = when (attempt) {
                1 -> 10_000L
                2 -> 30_000L
                else -> 60_000L
            }
            updateRetry(context, id, attempt, System.currentTimeMillis() + delayMs, message)
        } else {
            partFile(context, id).delete()
            updateStatus(context, id, DOWNLOAD_STATUS_FAILED, message)
            DownloadNotifications.showFailed(context, id, info.optString("title"), message)
        }
    }

    /** 发布阶段的任务存活判定：已被取消或活动记录已被删除时不再继续落库。 */
    private fun ensureTaskAlive(context: Context, id: Long) {
        if (DownloadCoordinator.isCancelled(id) || record(context, id) == null) {
            throw CancellationException("download cancelled")
        }
    }

    /** 只更新仍然存在的活动记录，不会把已取消删除的任务写回来。 */
    private fun saveIfAlive(context: Context, id: Long, info: JSONObject): Boolean = synchronized(recordLock) {
        if (record(context, id) == null) return false
        prefs(context).edit().putString("$id", info.toString()).commit()
    }

    /** 把下载好的临时文件解码、写标签并发布进 MediaStore；返回发布结果。 */
    internal suspend fun publish(context: Context, id: Long, info: JSONObject, part: File): PublishedAudio {
        val song = songFromRecord(info)
        val decoded = File(context.cacheDir, "download-$id.decoded")
        val tagged = File(context.cacheDir, "download-$id.tagged")
        var published: Uri? = info.optString("published").takeIf { it.isNotBlank() }?.let(Uri::parse)
        try {
            // 进程在发布后死亡时，持久化的 URI 让完成动作幂等。
            if (published != null) {
                val pending = context.contentResolver.query(published, arrayOf(MediaStore.Audio.Media.IS_PENDING), null, null, null)?.use {
                    if (it.moveToFirst()) it.getInt(0) else null
                }
                if (pending == 0) {
                    val size = queryUriSize(context, published.toString())
                    markDownloaded(context, info, published.toString(), size)
                    part.delete(); decoded.delete(); tagged.delete(); remove(context, id)
                    return PublishedAudio(published, AudioFileTools.mimeType(info.optString("codec")), info.optString("title"))
                }
                context.contentResolver.delete(published, null, null)
                published = null
            }
            ensureTaskAlive(context, id)
            check(part.isFile && part.length() > 0L) { "DOWNLOAD_FAILED" }
            val audio = try {
                AudioFileTools.decode(
                    part,
                    decoded,
                    MusicTags(info.optString("title"), info.optString("artist"), info.optString("album"), info.optInt("track"), info.optInt("year")),
                )
            } catch (e: IllegalArgumentException) {
                // 文件头不是任何已知音频容器：多半是加密文件（如 QQ mflac），换源而不是重试同一地址。
                if (e.message == "UNSUPPORTED_OR_ENCRYPTED_AUDIO") throw EncryptedAudioException()
                throw e
            }
            ensureTaskAlive(context, id)
            val cover = audio.cover.takeIf { it.isNotEmpty() } ?: loadCover(info.optString("artwork"))
            AudioFileTools.writeTags(audio, tagged, cover)
            check(tagged.isFile && tagged.length() > 0L) { "VERIFY_OUTPUT_EMPTY" }
            ensureTaskAlive(context, id)
            // 进入 MediaStore 前按峰值余量再查一次：tagged 副本已存在，还需要容纳写入音乐库的输出副本。
            checkStorage(context, tagged.length(), copies = 2)
            val prefs = DownloadPreferences(context)
            val title = prefs.fileNameFormat.format(audio.tags.title, audio.tags.artist)
            val mime = AudioFileTools.mimeType(audio.codec)
            val extension = AudioFileTools.extension(audio.codec)
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, "$title.$extension")
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.TITLE, audio.tags.title)
                put(MediaStore.Audio.Media.ARTIST, audio.tags.artist)
                put(MediaStore.Audio.Media.ALBUM, audio.tags.album)
                // Android 16 的 MediaStore 对 year、track 有 CHECK(year!=0) 这类约束，未知值（0）不能写入。
                if (audio.tags.track > 0) put(MediaStore.Audio.Media.TRACK, audio.tags.track)
                if (audio.tags.year > 0) put(MediaStore.Audio.Media.YEAR, audio.tags.year)
                put(MediaStore.Audio.Media.RELATIVE_PATH, prefs.folder.relativePath)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(
                MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY),
                values,
            ) ?: error("MEDIASTORE_INSERT_FAILED")
            published = uri
            // 写回 published 前确认任务还在，取消后删除的记录不会被这里复活。
            if (!saveIfAlive(context, id, info.put("published", uri.toString()))) {
                throw CancellationException("download cancelled")
            }
            ensureTaskAlive(context, id)
            context.contentResolver.openOutputStream(uri, "w")!!.use { output -> tagged.inputStream().use { it.copyTo(output) } }
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null)
            // 发布后校验：文件存在、可读取、大小非零，校验通过才清理旧文件。
            val publishedSize = queryUriSize(context, uri.toString())
            check(publishedSize > 0L) { "VERIFY_EMPTY_FILE" }
            context.contentResolver.openInputStream(uri)?.use { input -> check(input.read() >= 0) { "VERIFY_UNREADABLE" } }
                ?: error("VERIFY_UNREADABLE")
            ensureTaskAlive(context, id)
            val lyricsUri = if (prefs.saveLyrics) {
                try {
                    writeLyrics(context, song, title, prefs.folder.relativePath)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            } else null
            // 最后一个取消检查点：过了这里就登记完成，之后的取消不再回滚已完成产物。
            ensureTaskAlive(context, id)
            markDownloaded(
                context = context,
                info = info,
                publishedUri = uri.toString(),
                sizeBytes = publishedSize,
                lyricsUri = lyricsUri?.toString().orEmpty(),
                codec = audio.codec,
            )
            published = null // 已完成的音乐库条目不参与后续清理。
            return PublishedAudio(uri, mime, title)
        } catch (e: Exception) {
            published?.let { runCatching { context.contentResolver.delete(it, null, null) } }
            throw e
        } finally {
            decoded.delete()
            tagged.delete()
        }
    }

    private suspend fun writeLyrics(context: Context, song: Song, title: String, folder: String): Uri? {
        val app = context.applicationContext as? AuraApplication ?: return null
        val resolved = kotlinx.coroutines.withTimeoutOrNull<btm.m.auraplayer.lyrics.ResolvedLyrics>(20_000L) {
            app.lyricsRepository.resolveLyrics(song).first()
        } ?: return null
        val lines = resolved.primaryLines
        if (lines.isEmpty()) return null
        val text = buildString {
            lines.sortedBy { it.start }.forEach { line ->
                val ms = line.start.coerceAtLeast(0)
                append(
                    String.format(
                        Locale.US,
                        "[%02d:%02d.%02d]%s\n",
                        ms / 60_000,
                        (ms % 60_000) / 1_000,
                        (ms % 1_000) / 10,
                        line.text,
                    ),
                )
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, "$title.lrc")
            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
            put(MediaStore.Downloads.RELATIVE_PATH, folder)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        var uri: Uri? = null
        try {
            val inserted = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: return null
            uri = inserted
            context.contentResolver.openOutputStream(inserted, "w")!!.use { it.write(text.toByteArray()) }
            context.contentResolver.update(inserted, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            return inserted
        } catch (e: CancellationException) {
            uri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
            throw e
        } catch (_: Exception) {
            uri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
            return null
        }
    }

    private fun loadCover(url: String): ByteArray {
        if (!url.startsWith("https://")) return byteArrayOf()
        return runCatching {
            OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build().newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (!response.isSuccessful) return@use byteArrayOf()
                val input = response.body?.byteStream() ?: return@use byteArrayOf()
                input.use { it.readNBytes(COVER_MAX_BYTES + 1).takeIf { bytes -> bytes.size <= COVER_MAX_BYTES } ?: byteArrayOf() }
            }
        }.getOrDefault(byteArrayOf())
    }

    private val ACTIVE_STATUSES = setOf(
        DOWNLOAD_STATUS_PREPARING,
        DOWNLOAD_STATUS_QUEUED,
        DOWNLOAD_STATUS_DOWNLOADING,
        DOWNLOAD_STATUS_PAUSED,
        DOWNLOAD_STATUS_WAITING_NETWORK,
        DOWNLOAD_STATUS_CONVERTING,
    )
}
