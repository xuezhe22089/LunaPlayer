package btm.m.auraplayer.audio

import android.os.Handler
import android.os.Looper
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.*
import java.util.concurrent.CopyOnWriteArrayList

/** Intercepts transport commands from UI, notification and headsets through MediaSession.
 * Fade-out completes before pausing; resume starts the ramp only when audio is ready. */
@UnstableApi
class FadingPlayer(private val delegate: Player, private val store: EffectsStore, private val scope: CoroutineScope) : ForwardingPlayer(delegate) {
    private var ramp: Job? = null
    private var requested = delegate.playWhenReady
    val isPlayRequested: Boolean get() = requested
    private var userVolume = delegate.volume
    private var fadingOut = false

    /**
     * 外部歌词（车载蓝牙标题）改写对外元数据的入口。
     * ForwardingPlayer 没有公开的事件分发能力，所以这里自己记一份监听器，
     * 由 [notifyMetadataChanged] 统一在主线程序列化地补发 `onMediaMetadataChanged`。
     */
    private val metadataListeners = CopyOnWriteArrayList<Player.Listener>()
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var metadataTransformer: ((MediaMetadata) -> MediaMetadata)? = null

    fun setMetadataTransformer(transformer: ((MediaMetadata) -> MediaMetadata)?) {
        metadataTransformer = transformer
        notifyMetadataChanged()
    }

    override fun getMediaMetadata(): MediaMetadata {
        val base = super.getMediaMetadata()
        return metadataTransformer?.invoke(base) ?: base
    }

    override fun addListener(listener: Player.Listener) {
        super.addListener(listener)
        if (!metadataListeners.contains(listener)) metadataListeners.add(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        super.removeListener(listener)
        metadataListeners.remove(listener)
    }

    /** 元数据变更后调用；内部统一切到主线程派发，避免跨 Looper 直接回调 MediaSession。 */
    fun notifyMetadataChanged() {
        if (Looper.myLooper() == Looper.getMainLooper()) dispatchMetadataChanged()
        else mainHandler.post { dispatchMetadataChanged() }
    }

    private fun dispatchMetadataChanged() {
        val metadata = getMediaMetadata()
        for (listener in metadataListeners.toList()) {
            runCatching { listener.onMediaMetadataChanged(metadata) }
        }
    }

    init {
        delegate.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && !fadingOut) { requested = false; ramp?.cancel(); delegate.volume = userVolume }
            }
        })
    }
    override fun play() = setPlayWhenReady(true)
    override fun pause() = setPlayWhenReady(false)
    override fun seekToPrevious() {
        if (store.state.value.nativePreviousBehavior) {
            // Match Android Media3 BasePlayer.seekToPrevious(): restart current track past 3s threshold or without previous item.
            delegate.seekToPrevious()
        } else {
            delegate.seekToPreviousMediaItem()
        }
    }
    override fun setVolume(volume: Float) { userVolume = volume.coerceIn(0f, 1f); if (ramp?.isActive != true) delegate.volume = userVolume }
    override fun getVolume(): Float = userVolume
    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (playWhenReady && delegate.playbackState == Player.STATE_IDLE && delegate.mediaItemCount > 0) {
            delegate.prepare()
        }
        if (requested == playWhenReady && (delegate.playWhenReady == playWhenReady || ramp?.isActive == true)) return
        requested = playWhenReady
        ramp?.cancel(); fadingOut = false
        val settings = store.state.value
        if (!settings.fade || (!playWhenReady && !delegate.isPlaying)) {
            delegate.volume = userVolume; delegate.playWhenReady = playWhenReady; return
        }
        val initial = if (playWhenReady && !delegate.playWhenReady) 0f else delegate.volume
        if (playWhenReady) { delegate.volume = initial; delegate.playWhenReady = true }
        fadingOut = !playWhenReady
        ramp = scope.launch {
            if (playWhenReady) {
                while (!delegate.isPlaying && delegate.playWhenReady && delegate.playbackState != Player.STATE_ENDED) delay(16)
                if (!delegate.playWhenReady || delegate.playbackState == Player.STATE_ENDED) return@launch
            }
            val start = android.os.SystemClock.elapsedRealtime()
            while (true) {
                val fraction = ((android.os.SystemClock.elapsedRealtime() - start).toFloat() / settings.fadeMs).coerceIn(0f, 1f)
                val eased = .5f - .5f * kotlin.math.cos(fraction * kotlin.math.PI.toFloat())
                delegate.volume = initial + ((if (playWhenReady) userVolume else 0f) - initial) * eased
                if (fraction >= 1) break
                delay(16)
            }
            if (!playWhenReady) { delegate.pause(); fadingOut = false; delegate.volume = userVolume }
        }
    }
}
