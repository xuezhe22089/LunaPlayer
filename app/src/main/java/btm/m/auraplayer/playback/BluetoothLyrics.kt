// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.playback

import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import btm.m.auraplayer.lyrics.LyricLine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.ceil

@UnstableApi
internal class BluetoothLyrics(
    private val player: Player,
    private val sessionPlayer: SessionLyricsPlayer,
    private val audioManager: AudioManager,
    private val scope: CoroutineScope,
    private val isEnabled: () -> Boolean,
    private val isUsbExclusiveActive: () -> Boolean,
) {
    private val mediaAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private var lines: List<LyricLine> = emptyList()
    private var job: Job? = null

    fun setLines(lines: List<LyricLine>) {
        this.lines = lines.sortedBy { it.start }
        refresh()
    }

    fun refresh() {
        job?.cancel()
        job = null
        val mediaId = player.currentMediaItem?.mediaId
        if (!isEnabled() || !player.isPlaying || lines.isEmpty() || mediaId == null) {
            sessionPlayer.publishBluetoothLyric(null, null)
            return
        }

        job = scope.launch {
            while (true) {
                val position = player.currentPosition
                val hasBluetoothRoute = !isUsbExclusiveActive() && audioManager
                    .getAudioDevicesForAttributes(mediaAttributes)
                    .any { device ->
                        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                            device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    }
                val index = if (hasBluetoothRoute) lines.indexOfLast { it.start <= position } else -1
                val line = lines.getOrNull(index)?.text?.lineSequence()?.joinToString(" ")?.trim()
                sessionPlayer.publishBluetoothLyric(mediaId, line?.takeIf(String::isNotEmpty))

                // Media routing can change without a physical device being added or removed.
                val nextStart = lines.getOrNull(index + 1)?.start
                val waitMs = if (hasBluetoothRoute && nextStart != null) {
                    ceil((nextStart - position) / player.playbackParameters.speed.toDouble())
                        .toLong().coerceIn(10L, 500L)
                } else {
                    500L
                }
                delay(waitMs)
            }
        }
    }
}
