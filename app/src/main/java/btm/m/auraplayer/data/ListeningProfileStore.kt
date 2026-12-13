// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.UUID
import kotlin.math.abs
import kotlin.math.ceil

enum class ListeningSource(val key: String) {
    LOCAL("local"),
    NETEASE("netease"),
    QQ(PROVIDER_QQ);

    companion object {
        val ALL_SET: Set<ListeningSource> = linkedSetOf(LOCAL, NETEASE, QQ)

        fun fromKey(raw: String?): ListeningSource? = entries.firstOrNull { it.key == raw }
    }
}

enum class ArchivePeriod(val key: String) {
    DAY("day"),
    WEEK("week"),
    MONTH("month"),
    ALL("all");

    companion object {
        fun fromKey(raw: String?): ArchivePeriod = entries.firstOrNull { it.key == raw } ?: WEEK
    }
}

data class ListeningProfileRecord(
    val id: String,
    val source: ListeningSource,
    val songKey: String,
    val songId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val albumId: Long,
    val artistId: Long,
    val albumRemoteId: String,
    val artwork: String,
    val uri: String,
    val durationSec: Int,
    val playedSec: Int,
    val timestampMs: Long,
) {
    fun toSong(): Song = Song(
        id = songId,
        title = title,
        artist = artist,
        album = album,
        albumId = albumId,
        artistId = artistId,
        duration = durationSec.toLong() * 1000L,
        uri = uri,
        artwork = artwork,
        cloud = source != ListeningSource.LOCAL,
        provider = if (source == ListeningSource.QQ) PROVIDER_QQ else "",
        albumRemoteId = albumRemoteId,
    )
}

/**
 * Unified local listening log covering Local, NetEase Cloud Music, and QQ Music playback
 * sessions inside Aura Player.
 */
class ListeningProfileStore(private val storageFile: File) {
    constructor(context: Context) : this(File(context.filesDir, "listening-profile-log.json"))

    companion object {
        private const val RETENTION_MS = 400L * 24L * 60L * 60L * 1000L
        private const val MAX_RECORDS = 15_000
    }

    private val lock = Any()
    private var loaded = false
    private val entries = mutableListOf<ListeningProfileRecord>()

    var revision by mutableIntStateOf(0)
        private set

    fun record(
        source: ListeningSource,
        songKey: String,
        songId: Long,
        title: String,
        artist: String,
        album: String,
        albumId: Long,
        artistId: Long,
        albumRemoteId: String,
        artwork: String,
        uri: String,
        durationSec: Int,
        playedSec: Int,
        timestampMs: Long = System.currentTimeMillis(),
    ): String {
        val id = UUID.randomUUID().toString()
        if (songKey.isBlank() || playedSec <= 0) return id
        synchronized(lock) {
            ensureLoadedLocked()
            entries += ListeningProfileRecord(
                id = id,
                source = source,
                songKey = songKey,
                songId = songId,
                title = title,
                artist = artist,
                album = album,
                albumId = albumId,
                artistId = artistId,
                albumRemoteId = albumRemoteId,
                artwork = artwork,
                uri = uri,
                durationSec = durationSec.coerceAtLeast(playedSec),
                playedSec = playedSec,
                timestampMs = timestampMs,
            )
            pruneLocked(timestampMs)
            persistLocked()
        }
        revision++
        return id
    }

    fun allRecords(): List<ListeningProfileRecord> = synchronized(lock) {
        ensureLoadedLocked()
        entries.toList()
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        if (!storageFile.isFile) return
        runCatching {
            val array = JSONArray(storageFile.readText(Charsets.UTF_8))
            for (i in 0 until array.length()) {
                val o = array.optJSONObject(i) ?: continue
                val source = ListeningSource.fromKey(o.optString("source")) ?: continue
                val songKey = o.optString("songKey")
                val playedSec = o.optInt("playedSec", 0)
                if (songKey.isBlank() || playedSec <= 0) continue
                entries += ListeningProfileRecord(
                    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
                    source = source,
                    songKey = songKey,
                    songId = o.optLong("songId", 0L),
                    title = o.optString("title"),
                    artist = o.optString("artist"),
                    album = o.optString("album"),
                    albumId = o.optLong("albumId", 0L),
                    artistId = o.optLong("artistId", 0L),
                    albumRemoteId = o.optString("albumRemoteId"),
                    artwork = o.optString("artwork"),
                    uri = o.optString("uri"),
                    durationSec = o.optInt("durationSec", playedSec).coerceAtLeast(playedSec),
                    playedSec = playedSec,
                    timestampMs = o.optLong("timestampMs", 0L),
                )
            }
        }
    }

    private fun pruneLocked(nowMs: Long) {
        val cutoff = nowMs - RETENTION_MS
        entries.removeAll { it.timestampMs in 1 until cutoff }
        if (entries.size > MAX_RECORDS) {
            entries.subList(0, entries.size - MAX_RECORDS).clear()
        }
    }

    private fun persistLocked() {
        runCatching {
            storageFile.parentFile?.mkdirs()
            val array = JSONArray()
            for (item in entries) {
                array.put(
                    JSONObject()
                        .put("id", item.id)
                        .put("source", item.source.key)
                        .put("songKey", item.songKey)
                        .put("songId", item.songId)
                        .put("title", item.title)
                        .put("artist", item.artist)
                        .put("album", item.album)
                        .put("albumId", item.albumId)
                        .put("artistId", item.artistId)
                        .put("albumRemoteId", item.albumRemoteId)
                        .put("artwork", item.artwork)
                        .put("uri", item.uri)
                        .put("durationSec", item.durationSec)
                        .put("playedSec", item.playedSec)
                        .put("timestampMs", item.timestampMs),
                )
            }
            val tmp = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tmp.writeText(array.toString(), Charsets.UTF_8)
            if (!tmp.renameTo(storageFile)) {
                storageFile.writeText(array.toString(), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }
}

data class ArchiveSongStat(
    val song: Song,
    val source: ListeningSource,
    val playCount: Int,
    val durationSec: Long,
)

data class ArchiveAlbumStat(
    val key: String,
    val title: String,
    val artist: String,
    val artwork: String,
    val source: ListeningSource,
    val playCount: Int,
    val durationSec: Long,
    val representativeSong: Song,
)

data class ListeningArchiveSnapshot(
    val period: ArchivePeriod,
    val sources: Set<ListeningSource>,
    val dateLabel: String,
    val totalDurationSec: Long,
    val totalPlayCount: Int,
    val uniqueTrackCount: Int,
    val peakTimeSlot: ListenTimeSlot,
    val heatmapLevels: List<Int>,
    val topSongs: List<ArchiveSongStat>,
    val topAlbums: List<ArchiveAlbumStat>,
) {
    val isEmpty: Boolean get() = totalPlayCount <= 0 && totalDurationSec <= 0L && topSongs.isEmpty()
}

internal object ListeningProfileAggregator {
    private val fullDateFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd")
    private val monthDayFormatter = DateTimeFormatter.ofPattern("MM.dd")
    private val yearMonthFormatter = DateTimeFormatter.ofPattern("yyyy.MM")

    fun aggregate(
        profileRecords: List<ListeningProfileRecord>,
        neteaseRecords: List<NeteaseListenRecord>,
        localSongs: List<Song>,
        history: LibraryHistory,
        period: ArchivePeriod,
        sources: Set<ListeningSource>,
        topSongsLimit: Int = 6,
        topAlbumsLimit: Int = 4,
        allTimeLabel: String = "全部记录",
        nowMs: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): ListeningArchiveSnapshot {
        val activeSources = sources.ifEmpty { setOf(ListeningSource.LOCAL) }
        val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
        val (startMs, dateLabel) = when (period) {
            ArchivePeriod.DAY -> {
                today.atStartOfDay(zone).toInstant().toEpochMilli() to today.format(fullDateFormatter)
            }
            ArchivePeriod.WEEK -> {
                val weekStart = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                val label = "${weekStart.format(monthDayFormatter)} — ${today.format(monthDayFormatter)}"
                weekStart.atStartOfDay(zone).toInstant().toEpochMilli() to label
            }
            ArchivePeriod.MONTH -> {
                val monthStart = today.withDayOfMonth(1)
                monthStart.atStartOfDay(zone).toInstant().toEpochMilli() to today.format(yearMonthFormatter)
            }
            ArchivePeriod.ALL -> 0L to allTimeLabel
        }

        // 1. Collect unified timestamped records from ListeningProfileStore
        val merged = ArrayList<ListeningProfileRecord>(profileRecords.size + neteaseRecords.size)
        val trackedNeteaseTimes = HashMap<Long, MutableList<Long>>()
        val trackedLocalCounts = HashMap<String, Int>()
        for (record in profileRecords) {
            if (record.source !in activeSources) continue
            merged += record
            if (record.source == ListeningSource.NETEASE && record.songId > 0L) {
                trackedNeteaseTimes.getOrPut(record.songId) { mutableListOf() }.add(record.timestampMs)
            } else if (record.source == ListeningSource.LOCAL) {
                trackedLocalCounts[record.songKey] = (trackedLocalCounts[record.songKey] ?: 0) + 1
            }
        }

        // 2. Merge legacy NeteaseListenStore records not yet in ListeningProfileStore
        if (ListeningSource.NETEASE in activeSources) {
            for (nr in neteaseRecords) {
                val existingTimes = trackedNeteaseTimes[nr.songId]
                val duplicated = existingTimes?.any { abs(it - nr.timestampMs) <= 5_000L } == true
                if (duplicated) continue
                merged += ListeningProfileRecord(
                    id = "ne:${nr.id}",
                    source = ListeningSource.NETEASE,
                    songKey = "cloud:${nr.songId}",
                    songId = nr.songId,
                    title = nr.title,
                    artist = nr.artist,
                    album = nr.album,
                    albumId = nr.albumId,
                    artistId = nr.artistId,
                    albumRemoteId = "",
                    artwork = nr.artwork,
                    uri = "aura://netease/${nr.songId}",
                    durationSec = nr.durationSec,
                    playedSec = nr.playedSec,
                    timestampMs = nr.timestampMs,
                )
            }
        }

        // 3. Backfill pre-existing Local LibraryHistory stats so existing users immediately see data
        val localSongsByKey = localSongs.associateBy { it.key }
        val backfillSongStats = LinkedHashMap<String, Pair<Song, Int>>()
        if (ListeningSource.LOCAL in activeSources) {
            for (song in localSongs) {
                val totalHistoricalCount = history.count(song)
                val trackedCount = trackedLocalCounts[song.key] ?: 0
                val missingCount = (totalHistoricalCount - trackedCount).coerceAtLeast(0)
                if (missingCount <= 0) continue
                val recentTs = history.recent(song)
                val inPeriod = when (period) {
                    ArchivePeriod.ALL -> true
                    else -> recentTs in startMs..nowMs
                }
                if (!inPeriod) continue
                val effectiveCount = if (period == ArchivePeriod.ALL) missingCount else 1
                backfillSongStats[song.key] = song to effectiveCount
                if (recentTs > 0L) {
                    val estDurationSec = (song.duration / 1000L).toInt().coerceIn(30, 600)
                    merged += ListeningProfileRecord(
                        id = "local-bf:${song.key}",
                        source = ListeningSource.LOCAL,
                        songKey = song.key,
                        songId = song.id,
                        title = song.title,
                        artist = song.artist,
                        album = song.album,
                        albumId = song.albumId,
                        artistId = song.artistId,
                        albumRemoteId = "",
                        artwork = song.artwork,
                        uri = song.uri,
                        durationSec = estDurationSec,
                        playedSec = estDurationSec,
                        timestampMs = recentTs,
                    )
                }
            }
        }

        // Build 30-day heatmap (last 30 days, 10x3 grid) across all selected sources
        val heatmapStart = today.minusDays(29)
        val dayBuckets = LongArray(30)
        for (record in merged) {
            if (record.timestampMs <= 0L) continue
            val day = Instant.ofEpochMilli(record.timestampMs).atZone(zone).toLocalDate()
            val offset = (day.toEpochDay() - heatmapStart.toEpochDay()).toInt()
            if (offset in 0..29) {
                dayBuckets[offset] += record.playedSec.toLong().coerceAtLeast(1L)
            }
        }
        val maxDaySec = dayBuckets.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        val heatmapLevels = dayBuckets.map { sec ->
            when {
                sec <= 0L -> 0
                else -> ceil((sec.toDouble() / maxDaySec.toDouble()) * 4.0).toInt().coerceIn(1, 4)
            }
        }

        // Filter records inside the active period window
        val periodRecords = merged.filter { record ->
            period == ArchivePeriod.ALL || record.timestampMs in startMs..nowMs
        }

        data class SongAcc(
            var song: Song,
            val source: ListeningSource,
            var playCount: Int = 0,
            var durationSec: Long = 0L,
        )

        data class AlbumAcc(
            val key: String,
            var title: String,
            var artist: String,
            var artwork: String,
            val source: ListeningSource,
            var playCount: Int = 0,
            var durationSec: Long = 0L,
            var representativeSong: Song,
        )

        val songMap = LinkedHashMap<String, SongAcc>()
        val albumMap = LinkedHashMap<String, AlbumAcc>()
        val slotDurations = LongArray(4) // 0=morning, 1=afternoon, 2=evening, 3=late_night
        var totalDurationSec = 0L
        var totalPlayCount = 0

        for (record in periodRecords) {
            val extraCount = if (record.id.startsWith("local-bf:")) {
                (backfillSongStats[record.songKey]?.second ?: 1).coerceAtLeast(1)
            } else {
                1
            }
            val addedDuration = record.playedSec.toLong() * extraCount
            totalDurationSec += addedDuration
            totalPlayCount += extraCount

            if (record.timestampMs > 0L) {
                val hour = Instant.ofEpochMilli(record.timestampMs).atZone(zone).hour
                val slotIndex = when (hour) {
                    in 5..11 -> 0
                    in 12..17 -> 1
                    in 18..22 -> 2
                    else -> 3
                }
                slotDurations[slotIndex] += addedDuration
            }

            val resolvedSong = if (record.source == ListeningSource.LOCAL) {
                localSongsByKey[record.songKey] ?: record.toSong()
            } else {
                record.toSong()
            }

            val songAcc = songMap.getOrPut(record.songKey) {
                SongAcc(song = resolvedSong, source = record.source)
            }
            songAcc.playCount += extraCount
            songAcc.durationSec += addedDuration
            if (songAcc.song.artwork.isBlank() && resolvedSong.artwork.isNotBlank()) {
                songAcc.song = resolvedSong
            }

            val albumTitle = resolvedSong.album.trim()
            if (albumTitle.isNotBlank()) {
                val albumKey = when {
                    record.source == ListeningSource.LOCAL && resolvedSong.albumId > 0L ->
                        "local:${resolvedSong.volume}:${resolvedSong.albumId}"
                    record.source == ListeningSource.QQ && resolvedSong.albumRemoteId.isNotBlank() ->
                        "qq:${resolvedSong.albumRemoteId}"
                    resolvedSong.albumId > 0L ->
                        "${record.source.key}:${resolvedSong.albumId}"
                    else ->
                        "${record.source.key}:${albumTitle.lowercase()}::${resolvedSong.artist.lowercase()}"
                }
                val albumAcc = albumMap.getOrPut(albumKey) {
                    AlbumAcc(
                        key = albumKey,
                        title = albumTitle,
                        artist = resolvedSong.artist,
                        artwork = resolvedSong.artwork,
                        source = record.source,
                        representativeSong = resolvedSong,
                    )
                }
                albumAcc.playCount += extraCount
                albumAcc.durationSec += addedDuration
                if (albumAcc.artwork.isBlank() && resolvedSong.artwork.isNotBlank()) {
                    albumAcc.artwork = resolvedSong.artwork
                    albumAcc.representativeSong = resolvedSong
                }
            }
        }

        val peakSlot = if (slotDurations.all { it <= 0L }) {
            ListenTimeSlot.NONE
        } else {
            when (slotDurations.indices.maxBy { slotDurations[it] }) {
                0 -> ListenTimeSlot.MORNING
                1 -> ListenTimeSlot.AFTERNOON
                2 -> ListenTimeSlot.EVENING
                else -> ListenTimeSlot.LATE_NIGHT
            }
        }

        val topSongs = songMap.values
            .sortedWith(compareByDescending<SongAcc> { it.playCount }.thenByDescending { it.durationSec })
            .take(topSongsLimit.coerceIn(1, 20))
            .map {
                ArchiveSongStat(
                    song = it.song,
                    source = it.source,
                    playCount = it.playCount,
                    durationSec = it.durationSec,
                )
            }

        val topAlbums = albumMap.values
            .sortedWith(compareByDescending<AlbumAcc> { it.playCount }.thenByDescending { it.durationSec })
            .take(topAlbumsLimit.coerceIn(1, 12))
            .map {
                ArchiveAlbumStat(
                    key = it.key,
                    title = it.title,
                    artist = it.artist,
                    artwork = it.artwork,
                    source = it.source,
                    playCount = it.playCount,
                    durationSec = it.durationSec,
                    representativeSong = it.representativeSong,
                )
            }

        return ListeningArchiveSnapshot(
            period = period,
            sources = activeSources,
            dateLabel = dateLabel,
            totalDurationSec = totalDurationSec,
            totalPlayCount = totalPlayCount,
            uniqueTrackCount = songMap.size,
            peakTimeSlot = peakSlot,
            heatmapLevels = heatmapLevels,
            topSongs = topSongs,
            topAlbums = topAlbums,
        )
    }
}
