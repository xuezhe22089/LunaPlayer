// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.playback

import android.content.Context
import btm.m.auraplayer.R
import btm.m.auraplayer.data.Song as AuraSong
import btm.m.auraplayer.lyrics.LyricLine
import io.github.proify.lyricon.lyric.model.LyricWord
import io.github.proify.lyricon.lyric.model.RichLyricLine
import io.github.proify.lyricon.lyric.model.Song as LyriconSong
import io.github.proify.lyricon.provider.ConnectionListener
import io.github.proify.lyricon.provider.ConnectionStatus
import io.github.proify.lyricon.provider.LyriconFactory
import io.github.proify.lyricon.provider.LyriconProvider
import io.github.proify.lyricon.provider.ProviderLogo
import io.github.proify.lyricon.provider.ProviderMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class LyriconProviderConnection {
    DISABLED,
    CONNECTING,
    CONNECTED,
    DISCONNECTED,
}

/** Registers Aura Player as a Lyricon Provider and publishes its current playback state. */
class LyriconProviderController(context: Context) {
    private data class PlaybackUpdate(
        val song: AuraSong?,
        val lyrics: List<LyricLine>,
        val positionMs: Long,
        val isPlaying: Boolean,
        val translationEnabled: Boolean,
    )

    private val appContext = context.applicationContext
    private val provider: LyriconProvider = LyriconFactory.createProvider(
        context = appContext,
        providerPackageName = appContext.packageName,
        playerPackageName = appContext.packageName,
        logo = ProviderLogo.fromDrawable(appContext, R.drawable.ic_aura),
        metadata = ProviderMetadata.of(
            "name" to "Luna Player",
            "description" to "Lyricon Provider for HyperLyrics Enhanced",
        ),
    )
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val updates = Channel<PlaybackUpdate>(Channel.CONFLATED)
    private val mutableConnection = MutableStateFlow(LyriconProviderConnection.DISABLED)
    val connection: StateFlow<LyriconProviderConnection> = mutableConnection.asStateFlow()

    @Volatile private var enabled = false
    @Volatile private var alwaysOn = false
    @Volatile private var latestUpdate: PlaybackUpdate? = null
    private var lastSentSongKey: String? = null
    private var lastSentSong: LyriconSong? = null

    private val connectionListener = object : ConnectionListener {
        override fun onConnected(provider: LyriconProvider) = refreshConnectionState()
        override fun onReconnected(provider: LyriconProvider) = refreshConnectionState()
        override fun onDisconnected(provider: LyriconProvider) = refreshConnectionState()
        override fun onConnectTimeout(provider: LyriconProvider) = refreshConnectionState()
    }

    init {
        provider.autoSync = true
        provider.service.addConnectionListener(connectionListener)
        scope.launch {
            for (ignored in updates) {
                val update = latestUpdate ?: continue
                if (!enabled) continue
                publish(update)
            }
        }
    }

    fun setEnabled(value: Boolean) {
        val target = value || alwaysOn
        if (enabled == target) return
        enabled = target
        scope.launch {
            if (target) {
                mutableConnection.value = LyriconProviderConnection.CONNECTING
                provider.register()
                latestUpdate?.let(::publish)
            } else {
                provider.unregister()
                lastSentSongKey = null
                lastSentSong = null
                mutableConnection.value = LyriconProviderConnection.DISABLED
            }
        }
    }

    /**
     * 灵动岛展开态需要一条系统歌词供给，和胶囊开关无关：
     * 置为 true 后忽略其它模块的关闭请求，始终把当前歌词推给 Lyricon。
     */
    fun setAlwaysOn(value: Boolean) {
        alwaysOn = value
        if (value) setEnabled(true)
    }

    fun retryRegistration() {
        if (!enabled) return
        scope.launch {
            mutableConnection.value = LyriconProviderConnection.CONNECTING
            provider.register()
            latestUpdate?.let(::publish)
        }
    }

    fun updatePlayback(
        song: AuraSong?,
        lyrics: List<LyricLine>,
        positionMs: Long,
        isPlaying: Boolean,
        translationEnabled: Boolean,
    ) {
        val update = PlaybackUpdate(song, lyrics, positionMs.coerceAtLeast(0L), isPlaying, translationEnabled)
        latestUpdate = update
        if (enabled) updates.trySend(update)
    }

    private fun publish(update: PlaybackUpdate) {
        val remotePlayer = provider.player
        val auraSong = update.song
        val songKey = auraSong?.key
        val lyriconSong = auraSong?.toLyriconSong(update.lyrics)
        if (songKey != lastSentSongKey || lyriconSong != lastSentSong) {
            remotePlayer.setSong(lyriconSong)
            lastSentSongKey = songKey
            lastSentSong = lyriconSong
            remotePlayer.setDisplayTranslation(update.translationEnabled)
            remotePlayer.setDisplayRoma(true)
        }
        remotePlayer.setPlaybackState(update.isPlaying)
        remotePlayer.setPosition(update.positionMs)
        refreshConnectionState()
    }

    private fun refreshConnectionState() {
        mutableConnection.value = when (provider.service.connectionStatus) {
            ConnectionStatus.CONNECTED -> LyriconProviderConnection.CONNECTED
            ConnectionStatus.CONNECTING -> LyriconProviderConnection.CONNECTING
            else -> if (enabled) LyriconProviderConnection.DISCONNECTED else LyriconProviderConnection.DISABLED
        }
    }
}

private fun AuraSong.toLyriconSong(lines: List<LyricLine>): LyriconSong = LyriconSong(
    id = key,
    name = title,
    artist = artist,
    duration = duration,
    lyrics = lines.mapNotNull(LyricLine::toLyriconLine),
).normalize()

private fun LyricLine.toLyriconLine(): RichLyricLine? {
    if (text.isBlank() || end <= start) return null
    val primaryWords = timedWords(text, syllableStarts, syllableEnds, characterEnds)
    val secondaryLine = backgroundLine
    val secondaryWords = secondaryLine?.let {
        timedWords(it.text, it.syllableStarts, it.syllableEnds, it.characterEnds)
    }
    return RichLyricLine(
        begin = start.toLong(),
        end = end.toLong(),
        isAlignedRight = isOpposite,
        text = text,
        words = primaryWords,
        secondary = secondaryLine?.text?.takeIf(String::isNotBlank),
        secondaryWords = secondaryWords,
        translation = translation,
        roma = roma,
    )
}

private fun timedWords(
    text: String,
    starts: IntArray?,
    ends: IntArray?,
    characterEnds: IntArray?,
): List<LyricWord>? {
    if (starts == null || ends == null || characterEnds == null) return null
    if (starts.isEmpty() || starts.size != ends.size || starts.size != characterEnds.size) return null
    val words = ArrayList<LyricWord>(starts.size)
    var previousEnd = 0
    for (index in starts.indices) {
        val characterEnd = characterEnds[index].coerceIn(previousEnd, text.length)
        val wordText = text.substring(previousEnd, characterEnd)
        if (wordText.isNotEmpty() && ends[index] > starts[index]) {
            words += LyricWord(
                begin = starts[index].toLong(),
                end = ends[index].toLong(),
                text = wordText,
            )
        }
        previousEnd = characterEnd
    }
    if (previousEnd < text.length && words.isNotEmpty()) {
        words[words.lastIndex] = words.last().copy(text = words.last().text.orEmpty() + text.substring(previousEnd))
    }
    return words.takeIf(List<LyricWord>::isNotEmpty)
}

