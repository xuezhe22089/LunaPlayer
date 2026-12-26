package btm.m.auraplayer.playback

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.CacheBitmapLoader
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.MainActivity
import btm.m.auraplayer.R
import btm.m.auraplayer.auramix.AuraMixManager
import btm.m.auraplayer.data.LocalAudioArtwork
import btm.m.auraplayer.data.PROVIDER_BODIAN
import btm.m.auraplayer.data.PROVIDER_QQ
import btm.m.auraplayer.data.Song
import btm.m.auraplayer.data.decodeSongArtists
import btm.m.auraplayer.ui.tr
import btm.m.auraplayer.widget.WidgetActionReceiver
import btm.m.auraplayer.widget.WidgetPlaybackSnapshot
import btm.m.auraplayer.widget.WidgetPlaybackState
import btm.m.auraplayer.widget.WidgetUpdateCoordinator
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import okhttp3.OkHttpClient
import org.json.JSONObject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancel

@UnstableApi
class PlaybackService : MediaSessionService() {
    companion object {
        @Volatile
        internal var activeInstance: PlaybackService? = null
            private set
        private const val WIDGET_FALLBACK_CHANNEL_ID = "aura.widget.fallback"
        private const val WIDGET_FALLBACK_NOTIFICATION_ID = 9001
        private const val ACTION_TOGGLE_FLOATING_LYRICS = "btm.m.auraplayer.ACTION_TOGGLE_FLOATING_LYRICS"
        private val FLOATING_LYRICS_COMMAND = SessionCommand(ACTION_TOGGLE_FLOATING_LYRICS, android.os.Bundle.EMPTY)
    }

    private var session: MediaSession? = null
    private var lastAppliedLyricsButtonActive: Boolean? = null
    private var playerInstance: ExoPlayer? = null
    private var transportInstance: btm.m.auraplayer.audio.FadingPlayer? = null
    private var sessionLyricsPlayer: SessionLyricsPlayer? = null
    private var bluetoothLyrics: BluetoothLyrics? = null
    private var sessionLyricsJob: kotlinx.coroutines.Job? = null
    private var sessionLyricsGeneration = 0L
    private var usbAudioSink: btm.m.auraplayer.audio.usb.UsbExclusiveAudioSink? = null
    private var usbReceiver: BroadcastReceiver? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null
    private val serviceScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
    private val state by lazy { getSharedPreferences("aura.playback.queue", MODE_PRIVATE) }
    private val playbackPreferences by lazy { PlaybackPreferences(this) }
    private var sleepTimer: PlaybackSleepTimer? = null
    internal val sleepTimerEnd: SleepTimerEnd? get() = sleepTimer?.end
    internal val sleepTimerPendingTrack: Boolean get() = sleepTimer?.pendingTrack == true
    private var auraMix: AuraMixManager? = null
    private var neteaseScrobble: NeteaseScrobbleTracker? = null
    private var listeningProfile: ListeningProfileTracker? = null
    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        val app = application as AuraApplication
        // 不再全局塞网易云 Referer：落雪解析出的是酷我/QQ/酷狗的 CDN，带错 Referer 会直接 410。
        // 各分支按自己的平台在 spec 上设请求头。
        val http = OkHttpDataSource.Factory(btm.m.auraplayer.data.CloudHttpClient.media)
        val audioCache = PlaybackAudioCache.get(this)
        val resolving = ResolvingDataSource.Factory(http) { spec ->
            if (spec.uri.scheme == "aura" && spec.uri.host == "netease") {
                val id = spec.uri.lastPathSegment?.toLongOrNull() ?: throw java.io.IOException("INVALID_SONG")
                val level = spec.uri.getQueryParameter("quality") ?: PlaybackPreferences(this).defaultQualityFor(isQq = false).level
                val resolved = app.audioRouter.resolveBlocking(
                    btm.m.auraplayer.data.AudioTrackQuery(
                        provider = "netease",
                        remoteId = "$id",
                        requestedLevel = level,
                        title = spec.uri.getQueryParameter("t").orEmpty(),
                        artist = spec.uri.getQueryParameter("ar").orEmpty(),
                        album = spec.uri.getQueryParameter("al").orEmpty(),
                        durationMs = spec.uri.getQueryParameter("d")?.toLongOrNull() ?: 0L,
                        forcedChannel = when (spec.uri.getQueryParameter("force")) {
                            "official" -> btm.m.auraplayer.data.ResolvedAudioChannel.OFFICIAL
                            "private" -> btm.m.auraplayer.data.ResolvedAudioChannel.PRIVATE
                            else -> null
                        },
                    ),
                )
                PlaybackStreams.records[id] = resolved.streamInfo
                val cacheKey = playbackAudioCacheKey("netease", "$id", level, app.neteaseAudioCacheScope())
                if (cacheKey != null) {
                    if (resolved.isTrial) {
                        PlaybackAudioCache.markTrialKey(cacheKey)
                        PlaybackAudioCache.removeStreamInfo(this, cacheKey)
                    } else {
                        PlaybackAudioCache.clearTrialKey(cacheKey)
                        PlaybackAudioCache.saveStreamInfo(this, cacheKey, resolved.streamInfo)
                    }
                }
                spec.withUri(Uri.parse(resolved.url)).withRequestHeaders(resolved.headers)
            } else if (spec.uri.scheme == "aura" && spec.uri.host == "bodian") {
                val musicId = spec.uri.lastPathSegment ?: throw java.io.IOException("INVALID_SONG")
                val level = spec.uri.getQueryParameter("quality") ?: StreamQuality.HIGH.level
                val resolved = app.audioRouter.resolveBlocking(
                    btm.m.auraplayer.data.AudioTrackQuery(
                        provider = PROVIDER_BODIAN,
                        remoteId = musicId,
                        requestedLevel = level,
                        title = spec.uri.getQueryParameter("t").orEmpty(),
                        artist = spec.uri.getQueryParameter("ar").orEmpty(),
                        album = spec.uri.getQueryParameter("al").orEmpty(),
                        durationMs = spec.uri.getQueryParameter("d")?.toLongOrNull() ?: 0L,
                        forcedChannel = when (spec.uri.getQueryParameter("force")) {
                            "official" -> btm.m.auraplayer.data.ResolvedAudioChannel.OFFICIAL
                            "private" -> btm.m.auraplayer.data.ResolvedAudioChannel.PRIVATE
                            else -> null
                        },
                    ),
                )
                PlaybackStreams.bodianRecords[musicId] = resolved.streamInfo
                spec.withUri(Uri.parse(resolved.url)).withRequestHeaders(resolved.headers)
            } else if (spec.uri.scheme == "aura" && spec.uri.host == "lx") {
                val platform = spec.uri.pathSegments?.getOrNull(0).orEmpty()
                val remoteId = spec.uri.lastPathSegment ?: throw java.io.IOException("INVALID_LX_SONG")
                val level = spec.uri.getQueryParameter("quality") ?: PlaybackPreferences(this).lxQuality.level
                val rawInfo = spec.uri.getQueryParameter("info")
                val info = if (rawInfo.isNullOrBlank()) {
                    android.util.Log.w("AuraLx", "LX URI 缺少 info，用 remoteId=$remoteId 重建")
                    org.json.JSONObject()
                        .put("id", remoteId).put("rid", remoteId).put("songmid", remoteId)
                        .put("songId", remoteId.toLongOrNull() ?: 0L)
                        .put("hash", remoteId).put("strMediaMid", remoteId)
                } else {
                    runCatching { org.json.JSONObject(rawInfo) }
                        .getOrElse { throw java.io.IOException("INVALID_LX_MUSIC_INFO") }
                }
                val resolved = app.audioRouter.resolveBlocking(
                    btm.m.auraplayer.data.AudioTrackQuery(
                        provider = btm.m.auraplayer.data.PROVIDER_LX,
                        remoteId = remoteId,
                        requestedLevel = level,
                        title = info.optString("name"),
                        artist = info.optString("singer"),
                        album = info.optString("albumName").ifBlank { info.optString("album") },
                        durationMs = info.optLong("duration"),
                        lxPlatform = platform,
                        lxMusicInfo = info,
                        forcedChannel = when (spec.uri.getQueryParameter("force")) {
                            "official" -> btm.m.auraplayer.data.ResolvedAudioChannel.OFFICIAL
                            "private" -> btm.m.auraplayer.data.ResolvedAudioChannel.PRIVATE
                            else -> null
                        },
                    ),
                )
                PlaybackStreams.lxRecords[remoteId] = resolved.streamInfo
                spec.withUri(Uri.parse(resolved.url)).withRequestHeaders(resolved.headers)
            } else if (spec.uri.scheme == "aura" && spec.uri.host == "qqmusic") {
                val mid = spec.uri.lastPathSegment ?: throw java.io.IOException("INVALID_SONG")
                val level = spec.uri.getQueryParameter("quality") ?: PlaybackPreferences(this).defaultQualityFor(isQq = true).level
                val resolved = app.audioRouter.resolveBlocking(
                    btm.m.auraplayer.data.AudioTrackQuery(
                        provider = PROVIDER_QQ,
                        remoteId = mid,
                        requestedLevel = level,
                        title = spec.uri.getQueryParameter("t").orEmpty(),
                        artist = spec.uri.getQueryParameter("ar").orEmpty(),
                        album = spec.uri.getQueryParameter("al").orEmpty(),
                        durationMs = spec.uri.getQueryParameter("d")?.toLongOrNull() ?: 0L,
                        forcedChannel = when (spec.uri.getQueryParameter("force")) {
                            "official" -> btm.m.auraplayer.data.ResolvedAudioChannel.OFFICIAL
                            "private" -> btm.m.auraplayer.data.ResolvedAudioChannel.PRIVATE
                            else -> null
                        },
                    ),
                )
                PlaybackStreams.qqRecords[mid] = resolved.streamInfo
                val cacheKey = playbackAudioCacheKey("qqmusic", mid, level, app.qqAudioCacheScope())
                if (cacheKey != null) {
                    if (resolved.isTrial) {
                        PlaybackAudioCache.markTrialKey(cacheKey)
                        PlaybackAudioCache.removeStreamInfo(this, cacheKey)
                    } else {
                        PlaybackAudioCache.clearTrialKey(cacheKey)
                        PlaybackAudioCache.saveStreamInfo(this, cacheKey, resolved.streamInfo)
                    }
                }
                spec.withUri(Uri.parse(resolved.url)).withRequestHeaders(resolved.headers)
            } else spec
        }
        val cacheSource = androidx.media3.datasource.cache.CacheDataSource.Factory()
            .setCache(audioCache)
            .setUpstreamDataSourceFactory(resolving)
            .setFlags(androidx.media3.datasource.cache.CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val cloudSource = ResolvingDataSource.Factory(cacheSource) { spec ->
            val uri = spec.uri
            if (uri.scheme == "aura") {
                val host = uri.host.orEmpty()
                val trackId = uri.lastPathSegment
                if (trackId != null && (host == "netease" || host == "qqmusic")) {
                    val prefs = PlaybackPreferences(this)
                    val requestedLevel = uri.getQueryParameter("quality") ?: prefs.defaultQualityFor(host == "qqmusic").level
                    val manualOverride = uri.getQueryParameter("manual") == "1"
                    val requestedQuality = StreamQuality.entries.firstOrNull { it.level == requestedLevel } ?: StreamQuality.STANDARD
                    val metered = !manualOverride && btm.m.auraplayer.data.NetworkTrafficPolicy.isMetered(this)
                    val targetQuality = if (manualOverride) requestedQuality else prefs.effectiveQuality(requestedQuality, metered)
                    val routingMode = app.settings.value.audioSourceRoutingMode
                    val baseScope = if (host == "netease") app.neteaseAudioCacheScope() else app.qqAudioCacheScope()
                    val scope = if (routingMode == btm.m.auraplayer.data.AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE ||
                        routingMode == btm.m.auraplayer.data.AudioSourceRoutingMode.OFFICIAL_ONLY
                    ) baseScope else "${baseScope}_${routingMode.key}"
                    val effectiveLevel = if (metered && targetQuality != requestedQuality) {
                        val cached = if (host == "netease") {
                            trackId.toLongOrNull()?.let { songId ->
                                PlaybackAudioCache.findCachedQuality(this, songId, requestedQuality, targetQuality)
                            }
                        } else {
                            PlaybackAudioCache.findCachedQqQuality(this, trackId, requestedQuality, targetQuality)
                        }
                        (cached ?: targetQuality).level
                    } else {
                        targetQuality.level
                    }
                    val key = playbackAudioCacheKey(host, trackId, effectiveLevel, scope)
                    if (key != null && PlaybackAudioCache.isTrialKey(key)) {
                        runCatching { audioCache.removeResource(key) }
                    }
                    if (key != null && PlaybackAudioCache.isFullyCached(this, key)) {
                        val restored = PlaybackAudioCache.readStreamInfo(this, key)
                            ?: StreamInfo(level = effectiveLevel, codec = "", bitrate = 0, sampleRate = 0)
                        if (host == "netease") {
                            trackId.toLongOrNull()?.let { songId -> PlaybackStreams.records[songId] = restored }
                        } else {
                            PlaybackStreams.qqRecords[trackId] = restored
                        }
                    }
                    val effectiveUri = if (effectiveLevel != uri.getQueryParameter("quality") || manualOverride) {
                        uri.buildUpon().clearQuery().apply {
                            for (name in uri.queryParameterNames) {
                                if (name != "quality" && name != "manual") {
                                    uri.getQueryParameters(name).forEach { v -> appendQueryParameter(name, v) }
                                }
                            }
                            appendQueryParameter("quality", effectiveLevel)
                        }.build()
                    } else {
                        uri
                    }
                    if (key != null) {
                        spec.buildUpon().setUri(effectiveUri).setKey(key).setFlags(playbackAudioCacheFlags(spec.flags)).build()
                    } else {
                        spec.withUri(effectiveUri)
                    }
                } else {
                    spec
                }
            } else {
                spec
            }
        }
        val source = ResolvingDataSource.Factory(DefaultDataSource.Factory(this, cloudSource)) { spec ->
            val localUri = if (spec.uri.scheme == "aura") {
                btm.m.auraplayer.download.MusicDownloads.localDownloadForAuraUri(this, spec.uri)
            } else null
            if (localUri != null) spec.withUri(Uri.parse(localUri)) else spec
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(source, AuraExtractorsFactory())
        val loadControl = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 30_000, 1_500, 3_000)
            .setBackBuffer(0, false)
            .build()
        val renderersFactory = btm.m.auraplayer.audio.EffectsRenderersFactory(
            context = this,
            store = app.effects,
            auraSing = app.auraSing,
            onUsbSinkCreated = { usbAudioSink = it },
        )
        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .build().apply {
            setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), !app.effects.state.value.alwaysPlay)
            setHandleAudioBecomingNoisy(true)
            repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL
            setPlaybackSpeed(PlaybackPreferences(this@PlaybackService).speed)
        }
        restoreState(player)
        app.effects.notifyTrackChanged(trackKey(player.currentMediaItem))
        notifyAuraSingTrack(app, player)
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onAudioSessionIdChanged(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, audioSessionId: Int) {
                app.effects.audioSessionId = audioSessionId
            }
        })
        player.repeatMode = state.getInt("repeatMode", androidx.media3.common.Player.REPEAT_MODE_ALL)
            .coerceIn(androidx.media3.common.Player.REPEAT_MODE_OFF, androidx.media3.common.Player.REPEAT_MODE_ALL)
        player.shuffleModeEnabled = state.getBoolean("shuffle", false)
        sleepTimer = PlaybackSleepTimer(player, playbackPreferences).also { timer ->
            val now = android.os.SystemClock.elapsedRealtime()
            val deadline = playbackPreferences.sleepDeadline
            if (deadline > now && playbackPreferences.sleepPendingTrack) {
                if (!timer.setPendingTrack()) playbackPreferences.sleepPendingTrack = false
            } else if (deadline <= now) {
                playbackPreferences.sleepPendingTrack = false
            }
        }
        auraMix = AuraMixManager(this, player, mediaSourceFactory, app.effects, app.auraMix, serviceScope)
        val scrobbleTracker = NeteaseScrobbleTracker(app).also {
            neteaseScrobble = it
            it.syncInitial(player)
        }
        val profileTracker = ListeningProfileTracker(app).also {
            listeningProfile = it
            it.syncInitial(player)
        }
        player.addListener(object : androidx.media3.common.Player.Listener {
            override fun onPositionDiscontinuity(
                oldPosition: androidx.media3.common.Player.PositionInfo,
                newPosition: androidx.media3.common.Player.PositionInfo,
                reason: Int,
            ) {
                if (reason == androidx.media3.common.Player.DISCONTINUITY_REASON_AUTO_TRANSITION) {
                    scrobbleTracker.onAutoTransition(player)
                    profileTracker.onAutoTransition(player)
                } else {
                    app.auraSing.notifyPositionDiscontinuity(newPosition.positionMs.coerceAtLeast(0L))
                }
            }

            override fun onEvents(player: androidx.media3.common.Player, events: androidx.media3.common.Player.Events) {
                if (events.contains(androidx.media3.common.Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                    app.effects.notifyTrackChanged(trackKey(player.currentMediaItem))
                    notifyAuraSingTrack(app, player)
                    scrobbleTracker.onMediaItemTransition(player)
                    profileTracker.onMediaItemTransition(player)
                    updateSessionLyrics(player)
                }
                if (events.containsAny(
                        androidx.media3.common.Player.EVENT_PLAYBACK_STATE_CHANGED,
                        androidx.media3.common.Player.EVENT_IS_PLAYING_CHANGED,
                    )) {
                    scrobbleTracker.onPlaybackStateChanged(player)
                    profileTracker.onPlaybackStateChanged(player)
                }
                // Volume ramps must not serialize the entire queue on every animation frame.
                if (events.containsAny(
                        androidx.media3.common.Player.EVENT_TIMELINE_CHANGED,
                        androidx.media3.common.Player.EVENT_MEDIA_ITEM_TRANSITION,
                        androidx.media3.common.Player.EVENT_POSITION_DISCONTINUITY,
                        androidx.media3.common.Player.EVENT_PLAYBACK_STATE_CHANGED,
                        androidx.media3.common.Player.EVENT_PLAY_WHEN_READY_CHANGED,
                        androidx.media3.common.Player.EVENT_MEDIA_METADATA_CHANGED,
                        androidx.media3.common.Player.EVENT_REPEAT_MODE_CHANGED,
                        androidx.media3.common.Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                    )) {
                    saveState(player)
                    WidgetUpdateCoordinator.requestUpdate(this@PlaybackService)
                    app.cutoutRingController.notifyPlaybackChanged()
                    app.floatingLyricsController.notifyPlaybackChanged()
                    app.hyperIslandLyricsController.notifyPlaybackChanged()
                }
            }
        })
        val activity = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java)
            .setAction(MainActivity.ACTION_MEDIA_PLAYER)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val transport = btm.m.auraplayer.audio.FadingPlayer(player, app.effects, serviceScope)
        playerInstance = player
        transportInstance = transport
        val bitmapLoader = CacheBitmapLoader(AuraMediaBitmapLoader(this, DataSourceBitmapLoader(this)))
        val initialLyricsActive = app.floatingLyricsController.isEffectivelyActive()
        lastAppliedLyricsButtonActive = initialLyricsActive
        val sessionCallback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
            ): MediaSession.ConnectionResult {
                val active = app.floatingLyricsController.isEffectivelyActive()
                val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                    .buildUpon()
                    .add(FLOATING_LYRICS_COMMAND)
                    .build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(sessionCommands)
                    .setMediaButtonPreferences(buildMediaButtonPreferences(active))
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: android.os.Bundle,
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == ACTION_TOGGLE_FLOATING_LYRICS) {
                    app.floatingLyricsController.toggleFromMediaControl()
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }
        }
        // 系统歌词：ColorOS 的 lyricInfo extras 与蓝牙歌词都通过 SessionLyricsPlayer 发布。
        val sessionPlayer = SessionLyricsPlayer(transport)
        sessionLyricsPlayer = sessionPlayer
        session = MediaSession.Builder(this, sessionPlayer)
            .setSessionActivity(activity)
            .setBitmapLoader(bitmapLoader)
            .setCallback(sessionCallback)
            .setMediaButtonPreferences(buildMediaButtonPreferences(initialLyricsActive))
            .build()
        val lyricsAudioManager = getSystemService(AudioManager::class.java)
        bluetoothLyrics = lyricsAudioManager?.let {
            BluetoothLyrics(
                player, sessionPlayer, it, serviceScope,
                isEnabled = { playbackPreferences.bluetoothLyricsEnabled },
                isUsbExclusiveActive = { app.effects.isUsbExclusiveActive },
            )
        }
        updateSessionLyrics(player)
        app.floatingLyricsController.notifyPlaybackChanged()
        app.hyperIslandLyricsController.notifyPlaybackChanged()
        WidgetUpdateCoordinator.requestUpdate(this)
        serviceScope.launch {
            while (true) {
                kotlinx.coroutines.delay(15_000L)
                val p = playerInstance ?: continue
                val playing = p.isPlaying || (transportInstance?.isPlayRequested == true && p.playbackState == androidx.media3.common.Player.STATE_BUFFERING)
                if (playing &&
                    app.desktopWidget.current.showProgress &&
                    app.desktopWidget.current.periodicProgressRefresh &&
                    WidgetUpdateCoordinator.hasActiveWidgets(this@PlaybackService)
                ) {
                    WidgetUpdateCoordinator.requestUpdate(this@PlaybackService)
                }
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                        if (app.effects.usbExclusiveEnabled) {
                            val usbDev = btm.m.auraplayer.audio.usb.UsbAudioDevice.getInstance(this@PlaybackService)
                            val audioDev = usbDev.findUsbAudioDevice()
                            if (audioDev != null && !usbDev.hasPermission(audioDev)) {
                                usbDev.requestPermission(audioDev) {
                                    usbAudioSink?.onUsbAttached() ?: app.effects.refreshUsbStatus()
                                }
                            } else {
                                usbAudioSink?.onUsbAttached() ?: app.effects.refreshUsbStatus()
                            }
                        }
                    }
                    UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                        val detached = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                        usbAudioSink?.onUsbDetached(detached) ?: app.effects.refreshUsbStatus()
                    }
                }
            }
        }
        usbReceiver = receiver
        registerReceiver(
            receiver,
            IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            },
            Context.RECEIVER_EXPORTED,
        )
        val audioManager = getSystemService(AudioManager::class.java)
        val deviceCb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                val hasUsb = addedDevices.any {
                    it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
                if (hasUsb && app.effects.usbExclusiveEnabled) {
                    val usbDev = btm.m.auraplayer.audio.usb.UsbAudioDevice.getInstance(this@PlaybackService)
                    val audioDev = usbDev.findUsbAudioDevice()
                    if (audioDev != null && !usbDev.hasPermission(audioDev)) {
                        usbDev.requestPermission(audioDev) {
                            usbAudioSink?.onUsbAttached() ?: app.effects.refreshUsbStatus()
                        }
                    } else {
                        usbAudioSink?.onUsbAttached() ?: app.effects.refreshUsbStatus()
                    }
                }
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                val hasUsb = removedDevices.any {
                    it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET
                }
                if (hasUsb && btm.m.auraplayer.audio.usb.UsbAudioDevice.getInstance(this@PlaybackService).findUsbAudioDevice() == null) {
                    // Only treat as physical removal when UsbManager also reports no USB audio device.
                    usbAudioSink?.onUsbDetached(null) ?: app.effects.refreshUsbStatus()
                }
            }
        }
        audioDeviceCallback = deviceCb
        audioManager?.registerAudioDeviceCallback(deviceCb, android.os.Handler(android.os.Looper.getMainLooper()))
        serviceScope.launch {
            var previousAlways = app.effects.state.value.alwaysPlay
            var previousUsbExclusive = app.effects.state.value.usbExclusive
            var previousUsbBufferMs = app.effects.state.value.usbBufferMs
            var previousUsbLockFixed = app.effects.state.value.usbLockFixedFormat
            var previousUsbVolume = app.effects.state.value.usbVolume
            app.effects.state.collect { settings ->
                if (settings.alwaysPlay != previousAlways) {
                    previousAlways = settings.alwaysPlay
                    player.setAudioAttributes(player.audioAttributes, !settings.alwaysPlay)
                }
                if (settings.usbExclusive != previousUsbExclusive) {
                    previousUsbExclusive = settings.usbExclusive
                    usbAudioSink?.onExclusiveToggled(settings.usbExclusive)
                }
                if (settings.usbBufferMs != previousUsbBufferMs || settings.usbLockFixedFormat != previousUsbLockFixed) {
                    previousUsbBufferMs = settings.usbBufferMs
                    previousUsbLockFixed = settings.usbLockFixedFormat
                    usbAudioSink?.onUsbTuningChanged()
                }
                if (settings.usbVolume != previousUsbVolume) {
                    previousUsbVolume = settings.usbVolume
                    usbAudioSink?.onUsbVolumeChanged(settings.usbVolume)
                }
            }
        }
        serviceScope.launch {
            var lastSavedPosition = -1L
            var elapsedTicks = 0
            while (true) {
                val deadline = playbackPreferences.sleepDeadline
                if (deadline > 0 && android.os.SystemClock.elapsedRealtime() >= deadline) {
                    val pendingTrack = playbackPreferences.sleepPendingTrack || sleepTimer?.pendingTrack == true
                    playbackPreferences.sleepDeadline = 0L
                    playbackPreferences.sleepPendingTrack = false
                    if (pendingTrack) {
                        val ready = transport.isPlayRequested
                        if (ready && player.playbackState != androidx.media3.common.Player.STATE_ENDED &&
                            player.playbackState != androidx.media3.common.Player.STATE_IDLE
                        ) {
                            // 组合态：倒计时归零时才武装曲末暂停；归零时已在暂停则直接结束定时。
                            sleepTimer?.armTrackFromCountdown()
                        } else {
                            sleepTimer?.cancel()
                        }
                    } else {
                        transport.pause()
                    }
                }
                scrobbleTracker.onTick(player)
                profileTracker.onTick(player)
                elapsedTicks++
                if (elapsedTicks >= 4 && player.isPlaying) {
                    elapsedTicks = 0
                    val pos = player.currentPosition.coerceAtLeast(0L)
                    if (kotlin.math.abs(pos - lastSavedPosition) >= 1500L) {
                        lastSavedPosition = pos
                        state.edit().putLong("position", pos).apply()
                    }
                }
                kotlinx.coroutines.delay(500)
            }
        }
    }
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        val action = intent?.action
        if (action in WidgetActionReceiver.SUPPORTED_ACTIONS) {
            if ((playerInstance?.mediaItemCount ?: 0) <= 0) {
                ensureFallbackForegroundAndStop()
            } else {
                handleWidgetAction(intent, forcePlayOnColdStart = true)
            }
        }
        return result
    }

    internal fun currentWidgetSnapshot(): WidgetPlaybackSnapshot? {
        val player = playerInstance ?: return null
        val playRequested = transportInstance?.isPlayRequested ?: player.playWhenReady
        return WidgetPlaybackState.fromLivePlayer(this, player, playRequested)
    }

    internal fun currentCutoutRingPlayback(): btm.m.auraplayer.ui.CutoutRingPlaybackSnapshot? {
        val player = playerInstance ?: return null
        val item = player.currentMediaItem ?: return null
        val playRequested = transportInstance?.isPlayRequested ?: player.playWhenReady
        return btm.m.auraplayer.ui.CutoutRingPlaybackSnapshot(
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = player.duration.takeIf { it > 0L } ?: 0L,
            isPlaying = player.isPlaying || (playRequested && player.playbackState == androidx.media3.common.Player.STATE_BUFFERING),
            playbackSpeed = player.playbackParameters.speed,
            artworkUri = item.mediaMetadata.artworkUri?.toString(),
        )
    }

    internal fun currentFloatingLyricsPlayback(): btm.m.auraplayer.ui.FloatingLyricsPlaybackSnapshot? {
        val player = playerInstance ?: return null
        val item = player.currentMediaItem ?: return null
        val playRequested = transportInstance?.isPlayRequested ?: player.playWhenReady
        return btm.m.auraplayer.ui.FloatingLyricsPlaybackSnapshot(
            song = mediaItemToSong(item),
            positionMs = player.currentPosition.coerceAtLeast(0L),
            durationMs = player.duration.takeIf { it > 0L } ?: 0L,
            isPlaying = player.isPlaying || (playRequested && player.playbackState == androidx.media3.common.Player.STATE_BUFFERING),
            playbackSpeed = player.playbackParameters.speed,
        )
    }

    internal fun syncMediaButtonPreferences(force: Boolean = false) {
        val activeSession = session ?: return
        val app = application as? AuraApplication ?: return
        val active = app.floatingLyricsController.isEffectivelyActive()
        if (!force && lastAppliedLyricsButtonActive == active) return
        lastAppliedLyricsButtonActive = active
        serviceScope.launch {
            runCatching {
                activeSession.setMediaButtonPreferences(buildMediaButtonPreferences(active))
            }
        }
    }

    private fun buildMediaButtonPreferences(lyricsActive: Boolean): List<CommandButton> {
        val iconRes = if (lyricsActive) R.drawable.ic_media_lyrics_on else R.drawable.ic_media_lyrics_off
        val label = if (lyricsActive) {
            tr("floating_lyrics_action_turn_off", "关闭悬浮歌词")
        } else {
            tr("floating_lyrics_action_turn_on", "开启悬浮歌词")
        }
        return listOf(
            CommandButton.Builder(CommandButton.ICON_UNDEFINED)
                .setCustomIconResId(iconRes)
                .setDisplayName(label)
                .setSessionCommand(FLOATING_LYRICS_COMMAND)
                .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
                .build(),
        )
    }

    /** Resolves the active song's timed lyrics and publishes them through the platform session. */
    private fun updateSessionLyrics(player: androidx.media3.common.Player) {
        val item = player.currentMediaItem
        val mediaId = item?.mediaId?.takeIf(String::isNotBlank)
        sessionLyricsJob?.cancel()
        val generation = ++sessionLyricsGeneration
        bluetoothLyrics?.setLines(emptyList())
        sessionLyricsPlayer?.publishColorOsLyrics(mediaId, null)
        if (item == null || mediaId == null) return
        val song = mediaItemToSong(item)
        val app = application as? AuraApplication ?: return
        sessionLyricsJob = serviceScope.launch {
            runCatching {
                app.lyricsRepository.resolveLyrics(song).collect { resolved ->
                    if (generation != sessionLyricsGeneration) return@collect
                    val lines = resolved.select(playbackPreferences.translationSource)
                    sessionLyricsPlayer?.publishColorOsLyrics(mediaId, ColorOsLyrics.payload(song, lines))
                    bluetoothLyrics?.setLines(resolved.primaryLines)
                }
            }.onFailure {
                if (generation == sessionLyricsGeneration) sessionLyricsPlayer?.publishColorOsLyrics(mediaId, null)
            }
        }
    }

    internal fun refreshBluetoothLyrics() {
        bluetoothLyrics?.refresh()
    }

    private fun mediaItemToSong(item: MediaItem): Song {
        val md = item.mediaMetadata
        val cloud = item.mediaId.startsWith("cloud:")
        val isQq = item.mediaId.startsWith("cloud:qq:")
        val isBodian = item.mediaId.startsWith("cloud:bodian:")
        val itemUri = item.localConfiguration?.uri
        val cleanUri = when {
            !cloud -> item.mediaId.removePrefix("local:")
            itemUri != null && itemUri.scheme == "aura" -> itemUri.buildUpon().clearQuery().build().toString()
            isBodian -> "aura://bodian/${item.mediaId.removePrefix("cloud:bodian:")}"
            isQq -> "aura://qqmusic/${item.mediaId.removePrefix("cloud:qq:")}"
            else -> "aura://netease/${item.mediaId.removePrefix("cloud:")}"
        }
        val numericId = item.mediaId.removePrefix("cloud:bodian:").removePrefix("cloud:qq:")
            .removePrefix("cloud:").toLongOrNull()
            ?: item.mediaId.hashCode().toLong()
        return Song(
            id = numericId,
            title = md.title?.toString().orEmpty(),
            artist = md.artist?.toString().orEmpty(),
            album = md.albumTitle?.toString().orEmpty(),
            albumId = md.extras?.getLong("albumId") ?: 0L,
            artistId = md.extras?.getLong("artistId") ?: 0L,
            duration = md.durationMs ?: 0L,
            uri = cleanUri,
            artwork = md.artworkUri?.toString().orEmpty(),
            cloud = cloud,
            artists = decodeSongArtists(md.extras?.getString("artists")),
            provider = when {
                isBodian -> PROVIDER_BODIAN
                isQq -> PROVIDER_QQ
                else -> ""
            },
            albumRemoteId = md.extras?.getString("albumRemoteId").orEmpty(),
        )
    }

    internal fun handleWidgetAction(intent: Intent?, forcePlayOnColdStart: Boolean = false) {
        val player = playerInstance ?: return
        val transport = transportInstance ?: return
        when (intent?.action) {
            WidgetActionReceiver.ACTION_PLAY_PAUSE -> {
                if (!forcePlayOnColdStart && transport.isPlayRequested) {
                    transport.pause()
                } else {
                    if (player.playbackState == androidx.media3.common.Player.STATE_IDLE) {
                        player.prepare()
                    }
                    transport.play()
                }
            }
            WidgetActionReceiver.ACTION_NEXT -> {
                if (player.playbackState == androidx.media3.common.Player.STATE_IDLE) {
                    player.prepare()
                }
                transport.seekToNextMediaItem()
                if (forcePlayOnColdStart) transport.play()
            }
            WidgetActionReceiver.ACTION_PREV -> {
                if (player.playbackState == androidx.media3.common.Player.STATE_IDLE) {
                    player.prepare()
                }
                transport.seekToPrevious()
                if (forcePlayOnColdStart) transport.play()
            }
            WidgetActionReceiver.ACTION_PLAY_QUEUE_INDEX -> {
                val index = intent.getIntExtra(WidgetActionReceiver.EXTRA_QUEUE_INDEX, -1)
                if (index in 0 until player.mediaItemCount) {
                    player.seekToDefaultPosition(index)
                    player.prepare()
                    transport.play()
                }
            }
            WidgetActionReceiver.ACTION_TOGGLE_FAVORITE -> {
                val item = player.currentMediaItem
                if (item != null) {
                    val app = application as? AuraApplication
                    app?.history?.toggle(mediaItemToSong(item))
                }
            }
            WidgetActionReceiver.ACTION_CYCLE_PLAYBACK_MODE -> {
                when {
                    player.shuffleModeEnabled -> {
                        player.shuffleModeEnabled = false
                        player.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL
                    }
                    player.repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE -> {
                        player.shuffleModeEnabled = true
                        player.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ALL
                    }
                    else -> {
                        player.shuffleModeEnabled = false
                        player.repeatMode = androidx.media3.common.Player.REPEAT_MODE_ONE
                    }
                }
                saveState(player)
            }
        }
        WidgetUpdateCoordinator.requestUpdate(this)
    }

    private fun ensureFallbackForegroundAndStop() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm != null && nm.getNotificationChannel(WIDGET_FALLBACK_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    WIDGET_FALLBACK_CHANNEL_ID,
                    "Aura Player Playback",
                    NotificationManager.IMPORTANCE_LOW,
                ),
            )
        }
        val notification: Notification = NotificationCompat.Builder(this, WIDGET_FALLBACK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_aura)
            .setContentTitle("Luna Player")
            .setSilent(true)
            .build()
        startForeground(WIDGET_FALLBACK_NOTIFICATION_ID, notification)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    internal fun setSleepTimerEnd(target: SleepTimerEnd?) {
        val timer = sleepTimer
        if (target == null) {
            playbackPreferences.sleepDeadline = 0L
            playbackPreferences.sleepPendingTrack = false
            timer?.cancel()
            return
        }
        if (timer == null) return
        val prefs = playbackPreferences
        val now = android.os.SystemClock.elapsedRealtime()
        val counting = prefs.sleepDeadline > now
        if (target == SleepTimerEnd.TRACK) {
            if (timer.end == SleepTimerEnd.TRACK) {
                // 再点已选中项：取消播完整曲，倒计时保留。
                timer.cancel()
                if (!counting) prefs.sleepDeadline = 0L
                return
            }
            if (counting) {
                // 已有倒计时：保留倒计时，武装推迟到归零时。
                if (!timer.setPendingTrack()) prefs.sleepPendingTrack = false
            } else if (timer.start(SleepTimerEnd.TRACK)) {
                prefs.sleepDeadline = 0L
            }
            return
        }
        // 当前专辑 / 当前队列与倒计时互斥。
        if (timer.end == target) {
            timer.cancel()
            return
        }
        if (timer.start(target)) {
            prefs.sleepDeadline = 0L
            prefs.sleepPendingTrack = false
        }
    }

    internal fun setSleepCountdown(minutes: Int) {
        val prefs = playbackPreferences
        val timer = sleepTimer
        val now = android.os.SystemClock.elapsedRealtime()
        if (minutes <= 0) {
            // 取消定时关闭：倒计时与播完整曲全部清掉。
            prefs.sleepDeadline = 0L
            prefs.sleepPendingTrack = false
            timer?.cancel()
            return
        }
        val counting = prefs.sleepDeadline > now
        if (counting && prefs.sleepMinutes == minutes) {
            // 再点已选中分钟档：取消倒计时；延迟武装的播完整曲随即生效。
            prefs.sleepDeadline = 0L
            prefs.sleepPendingTrack = false
            if (timer?.end == SleepTimerEnd.TRACK && timer.pendingTrack) {
                timer.promotePendingTrackNow()
            }
            return
        }
        // 选倒计时清掉专辑 / 队列；已选的播完整曲保留并统一回到延迟武装语义。
        when {
            timer == null -> Unit
            timer.end == SleepTimerEnd.ALBUM || timer.end == SleepTimerEnd.QUEUE -> timer.cancel()
            timer.end == SleepTimerEnd.TRACK && !timer.pendingTrack -> {
                if (!timer.setPendingTrack()) prefs.sleepPendingTrack = false
            }
        }
        if (timer?.end != SleepTimerEnd.TRACK) prefs.sleepPendingTrack = false
        prefs.sleepMinutes = minutes
        prefs.sleepDeadline = now + minutes * 60_000L
    }

    /** 胶囊文案或合并开关变化时，让系统重新拉取播放通知。 */
    fun refreshSystemNotification() {
        runCatching { triggerNotificationUpdate() }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        session?.player?.let(::saveState)
        if (session?.player?.playWhenReady != true) {
            neteaseScrobble?.flushOnStop()
            listeningProfile?.flushOnStop()
            stopSelf()
        }
    }
    override fun onDestroy() {
        neteaseScrobble?.flushOnStop()
        neteaseScrobble = null
        listeningProfile?.flushOnStop()
        listeningProfile = null
        if (activeInstance === this) activeInstance = null
        usbReceiver?.let { runCatching { unregisterReceiver(it) } }
        usbReceiver = null
        audioDeviceCallback?.let { cb ->
            runCatching { getSystemService(AudioManager::class.java)?.unregisterAudioDeviceCallback(cb) }
        }
        audioDeviceCallback = null
        serviceScope.cancel()
        auraMix?.close(); auraMix = null
        (application as AuraApplication).effects.audioSessionId = 0
        playerInstance = null
        transportInstance = null
        session?.run { saveState(player); player.release(); release() }
        session = null
        sleepTimer = null
        lastAppliedLyricsButtonActive = null
        (application as AuraApplication).cutoutRingController.notifyPlaybackChanged()
        (application as AuraApplication).floatingLyricsController.notifyPlaybackChanged()
        (application as AuraApplication).hyperIslandLyricsController.notifyPlaybackChanged()
        WidgetUpdateCoordinator.requestUpdate(this)
        super.onDestroy()
    }

    private fun trackKey(item: MediaItem?): String =
        item?.let { it.mediaId.ifBlank { it.localConfiguration?.uri?.toString().orEmpty() } }.orEmpty()

    private fun notifyAuraSingTrack(app: AuraApplication, player: androidx.media3.common.Player) {
        val item = player.currentMediaItem
        val key = trackKey(item)
        val uri = item?.localConfiguration?.uri?.toString().orEmpty()
        val md = item?.mediaMetadata
        app.auraSing.notifyTrackChanged(
            songKey = key,
            uriString = uri,
            title = md?.title?.toString().orEmpty(),
            artist = md?.artist?.toString().orEmpty(),
            album = md?.albumTitle?.toString().orEmpty(),
            positionMs = player.currentPosition.coerceAtLeast(0L),
        )
    }

    private fun restoreState(player: androidx.media3.exoplayer.ExoPlayer) {
        val count = state.getInt("count", 0)
        if (count <= 0) return
        val items = buildList<MediaItem> {
            repeat(count) { index ->
                val raw = state.getString("item.$index", null) ?: return@repeat
                runCatching {
                    val item = JSONObject(raw)
                    val uri = item.optString("uri").takeIf(String::isNotBlank) ?: return@runCatching
                    add(MediaItem.Builder().setMediaId(item.optString("id"))
                        .setUri(uri)
                        .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder()
                            .setTitle(item.optString("title"))
                            .setArtist(item.optString("artist"))
                            .setAlbumTitle(item.optString("album"))
                            .setExtras(android.os.Bundle().apply {
                                putLong("albumId", item.optLong("albumId")); putLong("artistId", item.optLong("artistId"))
                                putLong("sourceId", item.optLong("sourceId"))
                                putString("artists", item.optString("artists", "[]"))
                                item.optString("albumRemoteId").takeIf(String::isNotEmpty)?.let { putString("albumRemoteId", it) }
                            })
                            .setDurationMs(item.optLong("duration", 0L))
                            .setArtworkUri(item.optString("artwork").takeIf(String::isNotBlank)?.let(Uri::parse))
                            .build())
                        .build())
                }
            }
        }
        if (items.isEmpty()) return
        val index = state.getInt("index", 0).coerceIn(items.indices)
        val position = state.getLong("position", 0L).coerceAtLeast(0L)
        player.setMediaItems(items, index, position)
        // Avoid eagerly buffering cloud streams on cold start until the user explicitly resumes playback.
        val restoredScheme = items[index].localConfiguration?.uri?.scheme
        if (!restoredScheme.equals("aura", ignoreCase = true)) {
            player.prepare()
        }
        // Never resume auto-play on cold relaunch after exiting while playing; keep restored track and progress.
        player.playWhenReady = false
    }

    private fun saveState(player: androidx.media3.common.Player) {
        val editor = state.edit().clear().putInt("count", player.mediaItemCount)
            .putInt("index", player.currentMediaItemIndex)
            .putLong("position", player.currentPosition.coerceAtLeast(0L))
            .putBoolean("playing", player.playWhenReady && player.playbackState != androidx.media3.common.Player.STATE_ENDED)
            .putInt("repeatMode", sleepTimer?.repeatModeToSave ?: player.repeatMode)
            .putBoolean("shuffle", player.shuffleModeEnabled)
        repeat(player.mediaItemCount) { index ->
            val item = player.getMediaItemAt(index)
            val md = item.mediaMetadata
            val rawUri = item.localConfiguration?.uri
            val savedUri = if (rawUri != null && rawUri.scheme == "aura" && rawUri.getQueryParameter("manual") != null) {
                val q = rawUri.getQueryParameter("quality")
                rawUri.buildUpon().clearQuery().apply {
                    if (!q.isNullOrBlank()) appendQueryParameter("quality", q)
                }.build().toString()
            } else {
                rawUri?.toString().orEmpty()
            }
            editor.putString("item.$index", JSONObject().apply {
                put("id", item.mediaId)
                put("uri", savedUri)
                put("title", md.title?.toString().orEmpty())
                put("artist", md.artist?.toString().orEmpty())
                put("album", md.albumTitle?.toString().orEmpty())
                put("albumId", md.extras?.getLong("albumId") ?: 0L)
                put("artistId", md.extras?.getLong("artistId") ?: 0L)
                put("sourceId", md.extras?.getLong("sourceId") ?: 0L)
                put("artists", md.extras?.getString("artists") ?: "[]")
                md.extras?.getString("albumRemoteId")?.let { put("albumRemoteId", it) }
                put("duration", md.durationMs ?: 0L)
                put("artwork", md.artworkUri?.toString().orEmpty())
            }.toString())
        }
        editor.apply()
    }

    private inner class AuraMediaBitmapLoader(
        private val context: android.content.Context,
        private val fallback: DataSourceBitmapLoader,
    ) : BitmapLoader {
        override fun supportsMimeType(mimeType: String): Boolean = fallback.supportsMimeType(mimeType)

        override fun decodeBitmap(data: ByteArray): ListenableFuture<android.graphics.Bitmap> =
            fallback.decodeBitmap(data)

        override fun loadBitmap(uri: Uri): ListenableFuture<android.graphics.Bitmap> {
            val scheme = uri.scheme?.lowercase()
            if (scheme == LocalAudioArtwork.SCHEME || scheme == "http" || scheme == "https") {
                val future = SettableFuture.create<android.graphics.Bitmap>()
                serviceScope.launch(Dispatchers.IO) {
                    val targetSize = if (scheme == LocalAudioArtwork.SCHEME) 1024 else 640
                    val bitmap = runCatching {
                        val result = SingletonImageLoader.get(context).execute(
                            ImageRequest.Builder(context)
                                .data(uri.toString())
                                .size(targetSize)
                                .allowHardware(false)
                                .build(),
                        ) as? SuccessResult
                        result?.image?.toBitmap()
                    }.getOrNull()
                    if (bitmap != null) {
                        future.set(bitmap)
                    } else {
                        val fallbackUri = if (scheme == LocalAudioArtwork.SCHEME) {
                            LocalAudioArtwork.parse(uri.toString())?.albumArtUri
                                ?.takeIf { it.isNotBlank() }
                                ?.let(Uri::parse)
                        } else {
                            uri
                        }
                        if (fallbackUri != null) {
                            runCatching { fallback.loadBitmap(fallbackUri).get() }
                                .onSuccess(future::set)
                                .onFailure(future::setException)
                        } else {
                            future.setException(java.io.IOException("ARTWORK_UNAVAILABLE"))
                        }
                    }
                }
                return future
            }
            return fallback.loadBitmap(uri)
        }
    }
}

