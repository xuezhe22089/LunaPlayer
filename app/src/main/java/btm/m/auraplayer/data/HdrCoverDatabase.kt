// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

internal const val DEFAULT_HDR_PEAK_GAIN = 1.65f
internal val HDR_PEAK_GAIN_RANGE = 1f..4f

private const val COVER_SAMPLE_SIZE = 64
private const val FINGERPRINT_SIZE = 16
private const val MAX_ENTRIES = 1024
private const val MAX_ARTWORK_BYTES = 256 * 1024
private const val TABLE = "cover_gain"

internal data class HdrCoverLabel(val title: String, val artist: String)

internal fun Song.hdrCoverLabel() = HdrCoverLabel(album.ifBlank { title }, albumArtist.ifBlank { artist })

internal data class HdrCoverEntry(
    val id: String,
    val title: String,
    val artist: String,
    val autoPeakGain: Float,
    val customPeakGain: Float?,
    val hasArtwork: Boolean,
) {
    val peakGain: Float get() = customPeakGain ?: autoPeakGain
}

internal data class HdrCoverGain(val curve: HdrCoverCurve, val peakGain: Float)

internal data class HdrCoverArtwork(val bitmap: Bitmap, val gain: HdrCoverGain)

internal data class HdrCoverSource(
    val label: HdrCoverLabel,
    val uris: List<String>,
    private val aspect: Double,
    private val fingerprint: ByteArray,
    private val curve: HdrCoverCurve?,
    private val peakGain: Float,
) {
    fun matchingArtwork(bitmap: Bitmap): HdrCoverArtwork? {
        val sample = sampleCover(bitmap)
        if (!sample.matches(aspect, fingerprint)) return null
        val artworkCurve = curve ?: calculateHdrCoverGain(sample.pixels).curve
        return HdrCoverArtwork(bitmap, HdrCoverGain(artworkCurve, peakGain))
    }
}

internal class HdrCoverDatabase(context: Context) {
    private val helper = object : SQLiteOpenHelper(context, "hdr-cover.db", null, 3) {
        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL(
                """CREATE TABLE $TABLE (
                    id TEXT PRIMARY KEY NOT NULL,
                    title TEXT NOT NULL,
                    artist TEXT NOT NULL,
                    aspect REAL NOT NULL,
                    red INTEGER NOT NULL,
                    green INTEGER NOT NULL,
                    blue INTEGER NOT NULL,
                    fingerprint BLOB NOT NULL,
                    gain BLOB NOT NULL,
                    peak_gain REAL NOT NULL,
                    created_at INTEGER NOT NULL,
                    artwork BLOB,
                    custom_peak_gain REAL,
                    local_source TEXT,
                    cloud_source TEXT
                )""".trimIndent(),
            )
            db.execSQL("CREATE INDEX cover_gain_color ON $TABLE(red)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
            if (oldVersion < 2) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN artwork BLOB")
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN custom_peak_gain REAL")
            }
            if (oldVersion < 3) {
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN local_source TEXT")
                db.execSQL("ALTER TABLE $TABLE ADD COLUMN cloud_source TEXT")
            }
        }
    }
    private val lock = Mutex()
    private val updates = MutableStateFlow(0L)
    val changes = updates.asStateFlow()
    private val gainEdits = MutableStateFlow(0L)
    val gainRevision = gainEdits.asStateFlow()

    @Volatile
    var cacheGeneration = 0L
        private set

    suspend fun gainFor(bitmap: Bitmap, artworkUri: String, label: HdrCoverLabel?, generation: Long): HdrCoverGain? {
        val sample = withContext(Dispatchers.Default) { sampleCover(bitmap) }
        return withContext(Dispatchers.IO) {
            lock.withLock {
                if (generation != cacheGeneration) return@withLock null
                val db = helper.writableDatabase
                val cached = findMatchingCover(db, sample)
                if (cached != null) {
                    val curve = cached.curve ?: calculateHdrCoverGain(sample.pixels).curve
                    val values = ContentValues()
                    if (cached.curve == null) values.put("gain", curve.encode())
                    if (!cached.hasArtwork) encodeArtwork(bitmap)?.let { values.put("artwork", it) }
                    val sourceColumn = sourceColumn(artworkUri)
                    if (sourceColumn != null && cached.source(sourceColumn) != artworkUri) values.put(sourceColumn, artworkUri)
                    if (values.size() > 0) {
                        db.update(TABLE, values, "id = ?", arrayOf(cached.id))
                        if (values.containsKey("artwork")) updates.value++
                    }
                    return@withLock HdrCoverGain(curve, cached.peakGain)
                }

                val (red, green, blue) = sample.average
                val gain = calculateHdrCoverGain(sample.pixels)
                val artwork = encodeArtwork(bitmap)
                db.beginTransaction()
                try {
                    db.insertOrThrow(TABLE, null, ContentValues().apply {
                        put("id", sample.id)
                        put("title", label?.title.orEmpty())
                        put("artist", label?.artist.orEmpty())
                        put("aspect", sample.aspect)
                        put("red", red)
                        put("green", green)
                        put("blue", blue)
                        put("fingerprint", sample.fingerprint)
                        put("gain", gain.curve.encode())
                        put("peak_gain", gain.peakGain)
                        put("created_at", System.currentTimeMillis())
                        put("artwork", artwork)
                        sourceColumn(artworkUri)?.let { put(it, artworkUri) }
                    })
                    db.execSQL(
                        "DELETE FROM $TABLE WHERE id IN " +
                            "(SELECT id FROM $TABLE ORDER BY created_at DESC, rowid DESC LIMIT -1 OFFSET $MAX_ENTRIES)",
                    )
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                updates.value++
                gain
            }
        }
    }

    suspend fun entries(): List<HdrCoverEntry> = withContext(Dispatchers.IO) {
        helper.readableDatabase.query(
            TABLE, arrayOf("id", "title", "artist", "peak_gain", "custom_peak_gain", "artwork IS NOT NULL"),
            null, null, null, null, "created_at DESC, rowid DESC",
        ).use { rows ->
            buildList {
                while (rows.moveToNext()) {
                    add(HdrCoverEntry(
                        rows.getString(0), rows.getString(1), rows.getString(2), rows.getFloat(3),
                        if (rows.isNull(4)) null else rows.getFloat(4), rows.getInt(5) != 0,
                    ))
                }
            }
        }
    }

    suspend fun artwork(id: String): HdrCoverArtwork? = withContext(Dispatchers.IO) {
        val db = helper.readableDatabase
        db.rawQuery(
            "SELECT artwork, gain, COALESCE(custom_peak_gain, peak_gain) FROM $TABLE WHERE id = ? AND artwork IS NOT NULL",
            arrayOf(id),
        ).use { row ->
            if (!row.moveToFirst()) return@use null
            val bytes = row.getBlob(0)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use null
            val curve = HdrCoverCurve.decode(row.getBlob(1)) ?: calculateHdrCoverGain(sampleCover(bitmap).pixels).curve
            HdrCoverArtwork(bitmap, HdrCoverGain(curve, row.getFloat(2)))
        }
    }

    suspend fun originalSources(id: String): HdrCoverSource? = withContext(Dispatchers.IO) {
        helper.readableDatabase.rawQuery(
            "SELECT title, artist, local_source, cloud_source, aspect, fingerprint, gain, " +
                "COALESCE(custom_peak_gain, peak_gain) FROM $TABLE WHERE id = ?",
            arrayOf(id),
        ).use { row ->
            if (!row.moveToFirst()) return@use null
            HdrCoverSource(
                HdrCoverLabel(row.getString(0), row.getString(1)), listOfNotNull(row.getString(2), row.getString(3)),
                row.getDouble(4), row.getBlob(5), HdrCoverCurve.decode(row.getBlob(6)), row.getFloat(7),
            )
        }
    }

    suspend fun recoverArtwork(id: String, artworkUri: String, bitmap: Bitmap): Boolean {
        val sample = withContext(Dispatchers.Default) { sampleCover(bitmap) }
        return withContext(Dispatchers.IO) {
            lock.withLock {
                val db = helper.writableDatabase
                val hasArtwork = db.query(
                    TABLE, arrayOf("aspect", "fingerprint", "artwork IS NOT NULL"), "id = ?", arrayOf(id), null, null, null,
                ).use { row ->
                    if (!row.moveToFirst() || !sample.matches(row.getDouble(0), row.getBlob(1))) return@withLock false
                    row.getInt(2) != 0
                }
                val bytes = if (hasArtwork) null else encodeArtwork(bitmap)
                val values = ContentValues().apply {
                    if (bytes != null) put("artwork", bytes)
                    sourceColumn(artworkUri)?.let { put(it, artworkUri) }
                }
                if (values.size() > 0) db.update(TABLE, values, "id = ?", arrayOf(id))
                if (bytes != null) updates.value++
                hasArtwork || bytes != null
            }
        }
    }

    suspend fun setPeakGain(id: String, peakGain: Float?): Boolean = withContext(Dispatchers.IO) {
        require(peakGain == null || peakGain in HDR_PEAK_GAIN_RANGE)
        lock.withLock {
            val values = ContentValues().apply {
                if (peakGain == null) putNull("custom_peak_gain") else put("custom_peak_gain", peakGain)
            }
            val changed = helper.writableDatabase.update(TABLE, values, "id = ?", arrayOf(id)) > 0
            if (changed) {
                cacheGeneration++
                gainEdits.value++
                updates.value++
            }
            changed
        }
    }

    suspend fun delete(id: String?) = withContext(Dispatchers.IO) {
        lock.withLock {
            val removed = helper.writableDatabase.delete(TABLE, id?.let { "id = ?" }, id?.let { arrayOf(it) })
            if (removed > 0 || id == null) {
                cacheGeneration++
                updates.value++
            }
        }
    }

    private fun findMatchingCover(db: SQLiteDatabase, sample: CoverSample): CachedGain? {
        val columns = "id, gain, COALESCE(custom_peak_gain, peak_gain), artwork IS NOT NULL, local_source, cloud_source"
        db.rawQuery("SELECT $columns FROM $TABLE WHERE id = ?", arrayOf(sample.id)).use { row ->
            if (row.moveToFirst()) return row.cachedGain()
        }

        // A small RGB sample lets differently sized or recompressed copies share a map.
        val (red, green, blue) = sample.average
        val args = arrayOf(
            (sample.aspect - .035).toString(), (sample.aspect + .035).toString(),
            (red - 8).toString(), (red + 8).toString(),
            (green - 8).toString(), (green + 8).toString(),
            (blue - 8).toString(), (blue + 8).toString(),
        )
        return db.rawQuery(
            "SELECT $columns, fingerprint FROM $TABLE WHERE aspect BETWEEN ? AND ? " +
                "AND red BETWEEN ? AND ? AND green BETWEEN ? AND ? AND blue BETWEEN ? AND ?",
            args,
        ).use { rows ->
            var closest: CachedGain? = null
            var bestDistance = Float.POSITIVE_INFINITY
            while (rows.moveToNext()) {
                val distance = coverDistance(sample.fingerprint, rows.getBlob(6))
                if (distance < bestDistance) {
                    bestDistance = distance
                    closest = rows.cachedGain()
                }
            }
            closest
        }
    }
}

private data class CachedGain(
    val id: String,
    val curve: HdrCoverCurve?,
    val peakGain: Float,
    val hasArtwork: Boolean,
    val localSource: String?,
    val cloudSource: String?,
) {
    fun source(column: String): String? = if (column == "cloud_source") cloudSource else localSource
}

private fun android.database.Cursor.cachedGain() =
    CachedGain(getString(0), HdrCoverCurve.decode(getBlob(1)), getFloat(2), getInt(3) != 0, getString(4), getString(5))

private fun sourceColumn(uri: String): String? = when (uri.substringBefore(':').lowercase()) {
    "http", "https" -> "cloud_source"
    LocalAudioArtwork.SCHEME, "content", "file" -> "local_source"
    else -> null
}

private fun encodeArtwork(bitmap: Bitmap): ByteArray? {
    val longestSide = maxOf(bitmap.width, bitmap.height)
    for ((limit, quality) in listOf(1024 to 90, 768 to 86, 512 to 78)) {
        val scale = (limit.toFloat() / longestSide).coerceAtMost(1f)
        val scaled = Bitmap.createScaledBitmap(
            bitmap, (bitmap.width * scale).roundToInt().coerceAtLeast(1),
            (bitmap.height * scale).roundToInt().coerceAtLeast(1), true,
        )
        try {
            val output = ByteArrayOutputStream()
            if (scaled.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, output) && output.size() <= MAX_ARTWORK_BYTES) {
                return output.toByteArray()
            }
        } finally {
            if (scaled !== bitmap) scaled.recycle()
        }
    }
    return null
}

private data class CoverSample(
    val pixels: IntArray,
    val fingerprint: ByteArray,
    val aspect: Double,
    val average: IntArray,
    val id: String,
) {
    fun matches(storedAspect: Double, storedFingerprint: ByteArray): Boolean =
        abs(aspect - storedAspect) <= .035 && coverDistance(fingerprint, storedFingerprint).isFinite()
}

private fun sampleCover(bitmap: Bitmap): CoverSample {
    val pixels = IntArray(COVER_SAMPLE_SIZE * COVER_SAMPLE_SIZE)
    val scaled = Bitmap.createScaledBitmap(bitmap, COVER_SAMPLE_SIZE, COVER_SAMPLE_SIZE, true)
    try {
        scaled.getPixels(pixels, 0, COVER_SAMPLE_SIZE, 0, 0, COVER_SAMPLE_SIZE, COVER_SAMPLE_SIZE)
    } finally {
        if (scaled !== bitmap) scaled.recycle()
    }
    val fingerprint = ByteArray(FINGERPRINT_SIZE * FINGERPRINT_SIZE * 3)
    val average = IntArray(3)
    val stride = COVER_SAMPLE_SIZE / FINGERPRINT_SIZE
    var index = 0
    for (row in 0 until FINGERPRINT_SIZE) {
        for (column in 0 until FINGERPRINT_SIZE) {
            val channels = IntArray(3)
            for (y in row * stride until (row + 1) * stride) {
                for (x in column * stride until (column + 1) * stride) {
                    val pixel = pixels[y * COVER_SAMPLE_SIZE + x]
                    val alpha = pixel ushr 24
                    channels[0] += (pixel ushr 16 and 255) * alpha
                    channels[1] += (pixel ushr 8 and 255) * alpha
                    channels[2] += (pixel and 255) * alpha
                }
            }
            for (channel in channels.indices) {
                val value = channels[channel] / (255 * stride * stride)
                fingerprint[index++] = value.toByte()
                average[channel] += value
            }
        }
    }
    for (channel in average.indices) average[channel] /= FINGERPRINT_SIZE * FINGERPRINT_SIZE
    val aspect = ln(bitmap.width.toDouble() / bitmap.height)
    val digest = MessageDigest.getInstance("SHA-256").apply {
        update((aspect * 1000).roundToInt().toString().encodeToByteArray())
    }.digest(fingerprint)
    return CoverSample(pixels, fingerprint, aspect, average, digest.toHexString())
}

private fun coverDistance(a: ByteArray, b: ByteArray): Float {
    var sum = 0
    var differentCells = 0
    for (i in a.indices step 3) {
        val red = abs((a[i].toInt() and 255) - (b[i].toInt() and 255))
        val green = abs((a[i + 1].toInt() and 255) - (b[i + 1].toInt() and 255))
        val blue = abs((a[i + 2].toInt() and 255) - (b[i + 2].toInt() and 255))
        val difference = maxOf(red, green, blue)
        sum += difference
        if (difference > 18) differentCells++
    }
    val cells = a.size / 3
    return if (sum <= cells * 6 && differentCells <= cells / 20) sum.toFloat() / cells else Float.POSITIVE_INFINITY
}

