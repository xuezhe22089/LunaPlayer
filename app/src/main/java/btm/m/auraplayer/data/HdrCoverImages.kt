// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Gainmap
import android.os.Build
import androidx.annotation.RequiresApi
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Precision
import coil3.size.Size
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import kotlin.math.pow
import kotlin.math.roundToInt

private const val MAX_GAINMAP_SIDE = 2048

private val linearSrgb = FloatArray(256) { value ->
    val srgb = value / 255f
    if (srgb <= .04045f) srgb / 12.92f else ((srgb + .055f) / 1.055f).pow(2.4f)
}

private fun luminance(pixel: Int): Float {
    val red = linearSrgb[pixel ushr 16 and 255]
    val green = linearSrgb[pixel ushr 8 and 255]
    val blue = linearSrgb[pixel and 255]
    return (.2126f * red + .7152f * green + .0722f * blue) * ((pixel ushr 24) / 255f)
}

internal data class HdrCoverCurve(val shoulder: Float, val white: Float) {
    fun weight(light: Float): Float {
        val t = ((light - shoulder) / (white - shoulder)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    fun encode(): ByteArray = ByteBuffer.allocate(8).putFloat(shoulder).putFloat(white).array()

    companion object {
        fun decode(bytes: ByteArray): HdrCoverCurve? {
            // Earlier versions stored a 64 × 64 gain map. Rebuild the curve from the cover on use.
            if (bytes.size != 8) return null
            val buffer = ByteBuffer.wrap(bytes)
            val shoulder = buffer.getFloat()
            val white = buffer.getFloat()
            return if (shoulder in 0f..<white && white <= 1f) HdrCoverCurve(shoulder, white) else null
        }
    }
}

internal fun calculateHdrCoverGain(pixels: IntArray): HdrCoverGain {
    val sorted = FloatArray(pixels.size) { luminance(pixels[it]) }.apply { sort() }
    val bright = sorted[(sorted.lastIndex * .98f).roundToInt()]
    val shoulder = (bright * .6f).coerceIn(.18f, .72f)
    val white = (bright + .08f).coerceIn(.64f, 1f)
    val curve = HdrCoverCurve(shoulder, white)
    return HdrCoverGain(curve, DEFAULT_HDR_PEAK_GAIN.pow(curve.weight(sorted.last())))
}

@RequiresApi(34)
internal fun Bitmap.withHdrCoverGain(gain: HdrCoverGain): Bitmap? {
    val map = buildGainmap(gain)
    val output = copy(config ?: Bitmap.Config.ARGB_8888, false)
    if (output == null) {
        map.gainmapContents.recycle()
        return null
    }
    output.gainmap = map
    return output
}

@RequiresApi(34)
private fun Bitmap.buildGainmap(gain: HdrCoverGain): Gainmap {
    val map = if (gain.peakGain <= 1f) Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply {
        eraseColor(Color.BLACK)
    } else {
        val scale = (MAX_GAINMAP_SIDE.toFloat() / maxOf(width, height)).coerceAtMost(1f)
        val sample = Bitmap.createScaledBitmap(
            this, (width * scale).roundToInt().coerceAtLeast(1), (height * scale).roundToInt().coerceAtLeast(1), true,
        )
        try {
            sample.rasterizeGain(gain.curve)
        } finally {
            if (sample !== this) sample.recycle()
        }
    }
    val peakGain = gain.peakGain
    return Gainmap(map).apply {
        setRatioMin(1f, 1f, 1f)
        setRatioMax(peakGain, peakGain, peakGain)
        setGamma(1f, 1f, 1f)
        setEpsilonSdr(0f, 0f, 0f)
        setEpsilonHdr(0f, 0f, 0f)
        setMinDisplayRatioForHdrTransition(1f)
        setDisplayRatioForFullHdr(maxOf(peakGain, DEFAULT_HDR_PEAK_GAIN))
    }
}

private fun Bitmap.rasterizeGain(curve: HdrCoverCurve): Bitmap {
    // Evaluate the shared luminance curve against source pixels so shadows beside bright edges stay dark.
    val levels = ShortArray(width * height)
    val row = IntArray(width)
    var peak = 0
    for (y in 0 until height) {
        getPixels(row, 0, width, 0, y, width, 1)
        for (x in row.indices) {
            val level = (curve.weight(luminance(row[x])) * 65535f).roundToInt()
            levels[y * width + x] = level.toShort()
            peak = maxOf(peak, level)
        }
    }
    val map = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    if (peak == 0) {
        // A manually boosted dark cover can fall entirely below the automatic shoulder.
        for (y in 0 until height) {
            getPixels(row, 0, width, 0, y, width, 1)
            for (x in row.indices) {
                val level = (luminance(row[x]) * 65535f).roundToInt()
                levels[y * width + x] = level.toShort()
                peak = maxOf(peak, level)
            }
        }
    }
    if (peak == 0) {
        map.eraseColor(Color.BLACK)
        return map
    }
    for (y in 0 until height) {
        for (x in row.indices) {
            val value = ((levels[y * width + x].toInt() and 65535) * 255 + peak / 2) / peak
            row[x] = Color.rgb(value, value, value)
        }
        map.setPixels(row, 0, width, 0, y, width, 1)
    }
    return map
}

/** The result owns a software bitmap and may be mutated and recycled by the exporter. */
internal suspend fun HdrCoverSource.loadOriginal(context: Context, candidates: List<String>): HdrCoverArtwork? =
    withContext(Dispatchers.IO) {
        val loader = SingletonImageLoader.get(context)
        for (uri in (uris + candidates).distinct()) {
            val sourceUri = CloudImageUrl.originalForExport(uri)
            val request = ImageRequest.Builder(context)
                .data(sourceUri)
                .size(Size.ORIGINAL)
                .maxBitmapSize(Size.ORIGINAL)
                .precision(Precision.EXACT)
                .allowHardware(false)
                .memoryCachePolicy(CachePolicy.DISABLED)
                .apply { useOriginalCloudArtwork() }
                .build()
            val bitmap = ((loader.execute(request) as? SuccessResult)?.image as? BitmapImage)?.bitmap ?: continue
            val matched = matchingArtwork(bitmap)
            if (matched != null) return@withContext matched
            bitmap.recycle()
        }
        null
    }

/** Encodes a freshly decoded export bitmap owned by the caller. */
internal fun HdrCoverArtwork.encodeJpeg(hdr: Boolean): ByteArray {
    if (Build.VERSION.SDK_INT >= 34) {
        bitmap.gainmap = if (hdr) bitmap.buildGainmap(gain) else null
    } else if (hdr) {
        throw IOException("Could not create the HDR artwork")
    }
    val output = ByteArrayOutputStream()
    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 96, output)) throw IOException("Could not encode artwork JPEG")
    val bytes = output.toByteArray()
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
    if (bounds.outWidth != bitmap.width || bounds.outHeight != bitmap.height) {
        throw IOException("JPEG encoder did not preserve the source dimensions")
    }
    if (hdr && Build.VERSION.SDK_INT >= 34) {
        val options = BitmapFactory.Options().apply {
            inSampleSize = Integer.highestOneBit((maxOf(bounds.outWidth, bounds.outHeight) / 512).coerceAtLeast(1))
        }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        val hasGainMap = decoded?.hasGainmap() == true
        decoded?.recycle()
        if (!hasGainMap) throw IOException("JPEG encoder dropped the HDR gain map")
    }
    return bytes
}
