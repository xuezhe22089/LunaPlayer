// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui.player

import android.graphics.Bitmap
import android.os.Build
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.data.HdrCoverDatabase
import btm.m.auraplayer.data.HdrCoverLabel
import btm.m.auraplayer.data.withHdrCoverGain
import btm.m.auraplayer.ui.LocalHdrCoverArt
import coil3.request.ImageRequest
import coil3.request.allowConversionToBitmap
import coil3.request.allowHardware
import coil3.request.transformations
import coil3.size.Size
import coil3.transform.Transformation
import kotlinx.coroutines.CancellationException

private const val HDR_COVER_CACHE_KEY = "aura#hdr-cover"

@Composable
internal fun playerHdrCoverDatabase(eligible: Boolean): HdrCoverDatabase? {
    val context = LocalContext.current
    return if (LocalHdrCoverArt.current && eligible) (context.applicationContext as AuraApplication).hdrCoverDatabase else null
}

internal fun ImageRequest.Builder.applyPlayerHdrCover(
    database: HdrCoverDatabase?,
    generation: Long?,
    label: HdrCoverLabel?,
    artworkUri: String,
) {
    if (database == null || generation == null || Build.VERSION.SDK_INT < 34) return
    allowHardware(false)
    allowConversionToBitmap(false)
    memoryCacheKeyExtra(HDR_COVER_CACHE_KEY, generation.toString())
    transformations(PlayerHdrCoverTransformation(database, generation, label, artworkUri))
}

private class PlayerHdrCoverTransformation(
    private val database: HdrCoverDatabase,
    private val generation: Long,
    private val label: HdrCoverLabel?,
    private val artworkUri: String,
) : Transformation() {
    override val cacheKey = "hdr-cover-v3:$generation"

    @RequiresApi(34)
    override suspend fun transform(input: Bitmap, size: Size): Bitmap {
        if (input.hasGainmap()) return input
        return try {
            val gain = database.gainFor(input, artworkUri, label, generation) ?: return input
            if (gain.peakGain <= 1f) return input
            input.withHdrCoverGain(gain) ?: input
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Log.w("PlayerHdrCover", "Could not apply artwork gain map", error)
            input
        }
    }
}

internal fun coil3.memory.MemoryCache.Key.isPlayerHdrCover(): Boolean = HDR_COVER_CACHE_KEY in extras
