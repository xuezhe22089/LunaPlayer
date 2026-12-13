// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.playback

import android.media.MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION
import android.media.MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE
import android.media.MediaMetadata.METADATA_KEY_DISPLAY_TITLE
import android.media.MediaMetadata.METADATA_KEY_TITLE
import android.os.Bundle
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import org.json.JSONObject

@UnstableApi
internal class SessionLyricsPlayer(player: Player) : ForwardingSimpleBasePlayer(player) {
    private data class PublishedLyrics(val mediaId: String, val text: String)

    private var colorOsLyrics: PublishedLyrics? = null
    private var bluetoothLyric: PublishedLyrics? = null
    private var refreshingColorOsExtras = false

    fun publishColorOsLyrics(mediaId: String?, lyricInfo: String?) {
        val next = if (mediaId != null && lyricInfo != null) PublishedLyrics(mediaId, lyricInfo) else null
        if (colorOsLyrics == next) return
        colorOsLyrics = next
        // Media3 compares the presence of extras, while ColorOS uses the contents.
        refreshingColorOsExtras = true
        invalidateState()
        refreshingColorOsExtras = false
        invalidateState()
    }

    fun publishBluetoothLyric(mediaId: String?, line: String?) {
        val next = if (mediaId != null && line != null) PublishedLyrics(mediaId, line) else null
        if (bluetoothLyric == next) return
        bluetoothLyric = next
        invalidateState()
    }

    override fun getState(): State {
        val state = super.getState()
        val mediaId = getPlayer().currentMediaItem?.mediaId ?: return state
        val colorOs = colorOsLyrics?.takeIf { it.mediaId == mediaId }?.text
        val line = bluetoothLyric?.takeIf { it.mediaId == mediaId }?.text
        if (!refreshingColorOsExtras && colorOs == null && line == null) return state

        val base = state.currentMetadata
        val metadata = base.buildUpon()
        val extras = when {
            refreshingColorOsExtras && line == null -> null
            colorOs != null && !refreshingColorOsExtras -> ColorOsLyrics.extras(
                base.extras,
                colorOs,
                JSONObject(colorOs).optString("lyric"),
            )
            else -> base.extras
        }
        if (line != null) {
            // Media3 copies extras over the platform metadata fields. AVRCP reads TITLE,
            // while clients using the media description still get the original display text.
            val platformExtras = (extras?.let(::Bundle) ?: Bundle()).apply {
                putCharSequence(METADATA_KEY_TITLE, line)
                putCharSequence(METADATA_KEY_DISPLAY_TITLE, base.displayTitle?.takeUnless { it.isEmpty() } ?: base.title)
                if (base.displayTitle.isNullOrEmpty()) {
                    putCharSequence(METADATA_KEY_DISPLAY_SUBTITLE, base.subtitle ?: base.artist)
                    putCharSequence(METADATA_KEY_DISPLAY_DESCRIPTION, base.description ?: base.albumTitle)
                }
            }
            // A display-title change makes Media3 forward the new line to the platform session.
            val useLyricAsDisplayTitle = line != base.displayTitle
            metadata.setDisplayTitle(line.takeIf { useLyricAsDisplayTitle != refreshingColorOsExtras })
            metadata.setExtras(platformExtras)
        } else {
            metadata.setExtras(extras)
        }
        return state.buildUpon().setPlaylist(state.timeline, state.currentTracks, metadata.build()).build()
    }
}
