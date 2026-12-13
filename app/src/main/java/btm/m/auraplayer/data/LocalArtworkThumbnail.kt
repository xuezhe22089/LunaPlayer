// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.data

import android.content.Context
import android.graphics.Bitmap
import coil3.BitmapImage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.memory.MemoryCache
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.Options
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.size.Scale
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.io.IOException

internal data class LocalArtworkThumbnail(val uri: String, val cacheOnly: Boolean = false) {
    private val key: String get() = "aura-art-thumbnail:v1:$uri"

    fun cachedBitmap(imageLoader: ImageLoader): Bitmap? =
        (imageLoader.memoryCache?.get(MemoryCache.Key(key))?.image as? BitmapImage)?.bitmap

    fun request(context: Context): ImageRequest = ImageRequest.Builder(context)
        .data(this)
        .memoryCacheKey(key)
        .placeholderMemoryCacheKey(key)
        .size(SIZE_PX)
        .scale(Scale.FIT)
        .precision(Precision.INEXACT)
        .allowHardware(false)
        .build()

    class Factory(private val thumbnailCache: () -> DiskCache) : Fetcher.Factory<LocalArtworkThumbnail> {
        override fun create(data: LocalArtworkThumbnail, options: Options, imageLoader: ImageLoader): Fetcher =
            Fetcher {
                val parsed = LocalAudioArtwork.parse(data.uri) ?: return@Fetcher null
                val policy = options.diskCachePolicy
                val diskCache = if (parsed.version > 0 && (policy.readEnabled || policy.writeEnabled)) {
                    thumbnailCache()
                } else {
                    null
                }
                if (policy.readEnabled) {
                    diskCache?.readLocalArtwork(data.key)?.let { return@Fetcher it }
                    if (diskCache != null) {
                        imageLoader.diskCache?.readLocalArtwork(data.key)?.let { previous ->
                            if (policy.writeEnabled) {
                                diskCache.writeLocalArtwork(data.key) { writeAll(previous.source.source().peek()) }
                            }
                            return@Fetcher previous
                        }
                    }
                }
                if (data.cacheOnly) return@Fetcher null

                val request = ImageRequest.Builder(options.context)
                    .data(data.uri)
                    .size(SIZE_PX)
                    .scale(Scale.FIT)
                    .precision(Precision.EXACT)
                    .allowHardware(false)
                    .memoryCachePolicy(CachePolicy.DISABLED)
                    .diskCachePolicy(if (policy.readEnabled) CachePolicy.READ_ONLY else CachePolicy.DISABLED)
                    .build()
                val result = imageLoader.execute(request) as? SuccessResult ?: return@Fetcher null
                val bitmap = (result.image as? BitmapImage)?.bitmap
                if (policy.writeEnabled && bitmap != null) {
                    diskCache?.writeLocalArtwork(data.key) {
                        if (!bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 88, outputStream())) {
                            throw IOException("Could not encode artwork thumbnail")
                        }
                    }
                }
                ImageFetchResult(result.image, result.isSampled, result.dataSource)
            }
    }

    companion object {
        const val CACHE_DIRECTORY = "local-artwork-thumbnails"
        private const val SIZE_PX = 224

        suspend fun prefetchCached(context: Context, songs: List<Song>) {
            if (songs.isEmpty()) return
            val imageLoader = SingletonImageLoader.get(context)
            coroutineScope {
                songs.asSequence()
                    .filter { !it.cloud && it.artwork.startsWith("${LocalAudioArtwork.SCHEME}://") }
                    .map { LocalArtworkThumbnail(it.artwork, cacheOnly = true) }
                    .filter { it.cachedBitmap(imageLoader) == null }
                    .chunked(4)
                    .forEach { batch ->
                        batch.map { thumbnail ->
                            async { imageLoader.execute(thumbnail.request(context)) }
                        }.awaitAll()
                    }
            }
        }
    }
}
