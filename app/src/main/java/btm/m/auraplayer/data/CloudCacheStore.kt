package btm.m.auraplayer.data

import android.content.Context
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.playback.PlaybackAudioCache
import coil3.SingletonImageLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class CloudCacheCategory { ARTWORK, METADATA, PLAYBACK_AUDIO }

/** Only generated data is cleared; account, playlists, downloaded audio and settings stay intact. */
class CloudCacheStore(private val context: Context, private val api: NeteaseApi) {
    private val thumbnailCache get() = (context.applicationContext as? AuraApplication)?.localArtworkThumbnailCache

    suspend fun sizes(): Map<CloudCacheCategory, Long> = withContext(Dispatchers.IO) {
        mapOf(
            CloudCacheCategory.ARTWORK to (
                (SingletonImageLoader.get(context).diskCache?.size ?: 0L) + (thumbnailCache?.size ?: 0L)
            ),
            CloudCacheCategory.METADATA to (
                context.cacheDir.resolve("cloud-metadata").listFiles().orEmpty().filter { it.isFile }.sumOf { it.length() } +
                    context.cacheDir.resolve("cloud-lyrics").listFiles().orEmpty().filter { it.isFile }.sumOf { it.length() }
                ),
            CloudCacheCategory.PLAYBACK_AUDIO to PlaybackAudioCache.size(context),
        )
    }

    suspend fun clear(categories: Set<CloudCacheCategory>) = withContext(Dispatchers.IO) {
        if (CloudCacheCategory.ARTWORK in categories) {
            val loader = SingletonImageLoader.get(context)
            loader.diskCache?.clear()
            thumbnailCache?.clear()
            loader.memoryCache?.clear()
        }
        if (CloudCacheCategory.METADATA in categories) {
            api.clearMetadataCache()
            context.cacheDir.resolve("cloud-lyrics").listFiles().orEmpty().filter { it.isFile }.forEach { it.delete() }
        }
        if (CloudCacheCategory.PLAYBACK_AUDIO in categories) PlaybackAudioCache.clear(context)
    }
}
