// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.playback

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.Icon
import android.icu.text.BreakIterator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.MainActivity
import btm.m.auraplayer.R
import btm.m.auraplayer.data.DeviceProfile
import btm.m.auraplayer.data.HyperIslandBypassMode
import btm.m.auraplayer.data.HyperIslandColorMode
import btm.m.auraplayer.data.HyperIslandExpandedStyle
import btm.m.auraplayer.data.HyperIslandLeftIconMode
import btm.m.auraplayer.data.HyperIslandLyricsProvider
import btm.m.auraplayer.data.HyperIslandLyricsConfig
import btm.m.auraplayer.data.HyperIslandLyricsSettings
import btm.m.auraplayer.data.HyperIslandSummaryLayout
import btm.m.auraplayer.data.Song
import btm.m.auraplayer.lyrics.LyricLine
import btm.m.auraplayer.lyrics.ResolvedLyrics
import btm.m.auraplayer.ui.FloatingLyricsPlaybackSnapshot
import btm.m.auraplayer.ui.OklabThemeEngine
import btm.m.auraplayer.ui.colorPresets
import btm.m.auraplayer.ui.islandLyricsTitle
import btm.m.auraplayer.ui.tr
import btm.m.auraplayer.widget.WidgetActionReceiver
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.pascal.oneuikit.MonetTones
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max

enum class HyperIslandPostResult {
    POSTED,
    POSTED_WITH_BYPASS,
    NO_NOTIFICATION_PERMISSION,
    CHANNEL_DISABLED,
    FAILED,
}

class HyperIslandLyricsActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_PLAY_PAUSE = "btm.m.auraplayer.island_lyrics.ACTION_PLAY_PAUSE"
        const val ACTION_NEXT = "btm.m.auraplayer.island_lyrics.ACTION_NEXT"
        const val ACTION_DISMISS = "btm.m.auraplayer.island_lyrics.ACTION_DISMISS"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? AuraApplication ?: return
        when (intent?.action) {
            ACTION_PLAY_PAUSE -> app.hyperIslandLyricsController.dispatchPlaybackAction(WidgetActionReceiver.ACTION_PLAY_PAUSE)
            ACTION_NEXT -> app.hyperIslandLyricsController.dispatchPlaybackAction(WidgetActionReceiver.ACTION_NEXT)
            ACTION_DISMISS -> app.hyperIslandLyricsController.dismissCurrentIsland()
        }
    }
}

class HyperIslandLyricsController(
    private val app: AuraApplication,
    private val store: HyperIslandLyricsSettings,
) {
    companion object {
        private const val LEGACY_CHANNEL_ID = "aura.hyper_island_lyrics"
        private const val CHANNEL_ID = "aura.hyper_island_lyrics_v2"
        private const val LEGACY_NOTIFICATION_TAG = "aura_hyper_island_lyrics"
        private const val NOTIFICATION_ID = 9008
        private const val PAUSE_HIDE_GRACE_MS = 2_400L
        private const val LIVE_UPDATE_TEST_DURATION_MS = 15_000L
        private const val COVER_ICON_SIZE_PX = 224
        private const val APP_ICON_SIZE_PX = 192
    }

    private data class PostedSignature(
        val summaryText: String,
        val expandedTitle: String,
        val expandedContent: String,
        val shortTrackTitle: String,
        val progressBucket: Int,
        val accentHex: String,
        val coverKey: String?,
        val isPlaying: Boolean,
        val config: HyperIslandLyricsConfig,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val playbackPrefs = PlaybackPreferences(app)
    private val powerManager = app.getSystemService(PowerManager::class.java)

    private val mutableIslandPosted = MutableStateFlow(false)
    val islandPosted: StateFlow<Boolean> = mutableIslandPosted.asStateFlow()

    @Volatile private var themePrimaryArgb: Int = resolveFallbackThemeAccent()
    @Volatile private var coverAccentArgb: Int? = null
    @Volatile private var coverArtworkKey: String? = null
    @Volatile private var coverIconCache: Icon? = null
    @Volatile private var appIconCache: Icon? = null
    @Volatile private var uiPlaybackFallback: FloatingLyricsPlaybackSnapshot? = null
    @Volatile private var mainActivityForeground: Boolean = false
    @Volatile private var screenInteractive: Boolean = powerManager?.isInteractive != false
    @Volatile private var pausedSinceElapsedMs: Long = 0L
    @Volatile private var manualTestActive: Boolean = false
    private var lastObservedEnabled: Boolean = store.state.value.enabled
    private var lastObservedProvider = store.state.value.effectiveProvider

    private var currentLyricSongKey: String? = null
    private var currentResolvedLyrics: ResolvedLyrics? = null
    private var currentLyrics: List<LyricLine> = emptyList()
    private var lyricLoadJob: Job? = null
    private var coverLoadJob: Job? = null
    private var tickJob: Job? = null
    private var postJob: Job? = null
    private var testExpiryJob: Job? = null
    private var receiversRegistered = false

    private var lastSignature: PostedSignature? = null
    private var lastPostedSongKey: String? = null
    private var lastPostElapsedMs: Long = 0L

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    screenInteractive = true
                    reconcileRunningState(forceImmediate = true)
                }
                Intent.ACTION_SCREEN_OFF -> {
                    screenInteractive = false
                    reconcileRunningState(forceImmediate = false)
                }
            }
        }
    }

    init {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity is MainActivity) {
                    mainActivityForeground = true
                    if (store.state.value.enabled && store.state.value.hideInApp) {
                        reconcileRunningState(forceImmediate = false)
                    }
                }
            }

            override fun onActivityPaused(activity: Activity) {
                if (activity is MainActivity) {
                    mainActivityForeground = false
                    if (store.state.value.enabled && store.state.value.hideInApp) {
                        reconcileRunningState(forceImmediate = true)
                    }
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })

        scope.launch {
            store.state.collect { cfg ->
                val turnedOff = lastObservedEnabled && !cfg.enabled
                val provider = cfg.effectiveProvider
                if (provider != lastObservedProvider) {
                    lastObservedProvider = provider
                    dismissCurrentIsland()
                }
                lastObservedEnabled = cfg.enabled
                app.lyriconProviderController.setEnabled(
                    cfg.enabled && provider == HyperIslandLyricsProvider.HYPERLYRICS_ENHANCED,
                )
                if (turnedOff) {
                    manualTestActive = false
                }
                if (DeviceProfile.isHyperOs && (!cfg.enabled ||
                        provider != HyperIslandLyricsProvider.AURA_PLAYER ||
                        cfg.shizukuBypassMode == HyperIslandBypassMode.DISABLED)
                ) {
                    HyperIslandXmsfBypass.restoreNow(app)
                }
                if (cfg.enabled || turnedOff) {
                    reconcileRunningState(forceImmediate = true)
                }
            }
        }
        scope.launch {
            store.previewColor.collect {
                if (store.state.value.enabled) {
                    refreshIslandNotification(forceImmediate = true)
                }
            }
        }
        scope.launch {
            app.llmTranslation.revision.drop(1).collect {
                currentLyricSongKey = null
                if (store.state.value.enabled) {
                    refreshIslandNotification(forceImmediate = true)
                }
            }
        }
    }

    fun hasNotificationPermission(): Boolean {
        val nm = app.getSystemService(NotificationManager::class.java) ?: return false
        if (!nm.areNotificationsEnabled()) return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(app, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun canPostLiveUpdates(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA &&
        app.getSystemService(NotificationManager::class.java)?.canPostPromotedNotifications() == true

    fun updateThemePrimaryColor(argb: Int) {
        val opaque = argb or 0xFF000000.toInt()
        if (themePrimaryArgb != opaque) {
            themePrimaryArgb = opaque
            if (store.state.value.enabled) {
                refreshIslandNotification(forceImmediate = false)
            }
        }
    }

    internal fun updateUiPlaybackFallback(snapshot: FloatingLyricsPlaybackSnapshot?) {
        uiPlaybackFallback = snapshot
        if (store.state.value.enabled) {
            refreshIslandNotification(forceImmediate = false)
        }
    }

    fun notifyPlaybackChanged() {
        if (!store.state.value.enabled) return
        mainHandler.post { reconcileRunningState(forceImmediate = true) }
    }

    internal fun updateResolvedLyrics(songKey: String, resolved: ResolvedLyrics) {
        if (currentLyricSongKey != songKey) return
        lyricLoadJob?.cancel()
        currentResolvedLyrics = resolved
        notifyTranslationSourceChanged()
    }

    fun notifyTranslationSourceChanged() {
        val resolved = currentResolvedLyrics ?: return
        currentLyrics = resolved.select(playbackPrefs.translationSource)
        if (store.state.value.enabled) {
            mainHandler.post { refreshIslandNotification(forceImmediate = true) }
        }
    }

    internal fun dispatchPlaybackAction(action: String) {
        val activeService = PlaybackService.activeInstance
        val intent = Intent(app, PlaybackService::class.java).setAction(action)
        if (activeService != null) {
            activeService.handleWidgetAction(intent, forcePlayOnColdStart = false)
        } else {
            runCatching { app.startForegroundService(intent) }
        }
    }

    fun dismissCurrentIsland() {
        manualTestActive = false
        testExpiryJob?.cancel()
        testExpiryJob = null
        postJob?.cancel()
        postJob = null
        lastSignature = null
        lastPostedSongKey = null
        mutableIslandPosted.value = false
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.cancel(LEGACY_NOTIFICATION_TAG, NOTIFICATION_ID) }
        runCatching { nm.cancel(NOTIFICATION_ID) }
    }

    /**
     * Immediately sends a Super Island lyric notification using the current playback track/lyric
     * (or a realistic sample if nothing is playing), respecting all current settings and optional
     * Shizuku XMSF bypass.
     */
    suspend fun sendTestIsland(): HyperIslandPostResult {
        val config = store.state.value
        val provider = config.effectiveProvider
        if (provider == HyperIslandLyricsProvider.HYPERLYRICS_ENHANCED) return HyperIslandPostResult.FAILED
        if (!hasNotificationPermission()) return HyperIslandPostResult.NO_NOTIFICATION_PERMISSION
        val nm = app.getSystemService(NotificationManager::class.java)
            ?: return HyperIslandPostResult.FAILED
        if (!ensureNotificationChannel(nm)) return HyperIslandPostResult.CHANNEL_DISABLED

        val playback = currentPlaybackSnapshot()
        val song = playback?.song
        if (song != null) {
            ensureLyricsLoaded(song)
            ensureCoverLoaded(song.artwork)
        }

        val isPlaying = playback?.isPlaying == true
        val progressPercent = if (playback != null && playback.durationMs > 0L) {
            val pos = interpolatedPositionMs(playback)
            ((pos * 100L) / playback.durationMs).toInt().coerceIn(0, 100)
        } else {
            42
        }

        val accentArgb = resolveAccentColor(config)
        val accentHex = formatHexColorRgb(accentArgb)
        val lines = currentLyrics
        val activeLine = if (song != null && lines.isNotEmpty()) {
            val posInt = interpolatedPositionMs(playback).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
            lines[findActiveLyricIndex(lines, posInt)]
        } else {
            null
        }

        val sampleMain = tr("island_lyrics_sample_line", "风吹过夏夜的星海，旋律在此刻停驻")
        val sampleSub = tr("island_lyrics_sample_sub", "Luna Player 歌词通知预览")

        val summaryText = resolveSummaryText(config, song, activeLine) ?: sampleMain
        val expandedTitle = activeLine?.text?.takeIf { it.isNotBlank() }
            ?: song?.title?.takeIf { it.isNotBlank() }
            ?: sampleMain
        val expandedContent = resolveExpandedContent(config, song, activeLine) ?: sampleSub
        val shortTitle = song?.title?.takeIf { it.isNotBlank() } ?: "Aura"

        val coverIcon = if (song != null && song.artwork.isNotBlank()) {
            if (coverArtworkKey == song.artwork && coverIconCache != null) {
                coverIconCache
            } else {
                loadCoverIconBlocking(song.artwork)?.also { (icon, accent) ->
                    coverArtworkKey = song.artwork
                    coverIconCache = icon
                    coverAccentArgb = accent
                }?.first
            }
        } else {
            null
        }
        val input = HyperIslandLyricsRenderInput(
            summaryText = summaryText,
            expandedTitle = expandedTitle,
            expandedContent = expandedContent,
            shortTrackTitle = shortTitle,
            progressPercent = progressPercent,
            accentHex = accentHex,
            hasCoverPic = coverIcon != null,
            playPauseLabel = if (isPlaying) tr("pause", "暂停") else tr("play", "播放"),
            nextLabel = tr("next_track", "下一首"),
        )

        val bypassDuration = config.effectiveBypassDurationMs()
            ?.takeIf { provider == HyperIslandLyricsProvider.AURA_PLAYER }
        val useBypass = bypassDuration != null && HyperIslandXmsfBypass.isBypassCapable(app)
        val post = {
            postIslandNotificationSync(nm, config, input, coverIcon, isPlaying, preview = true)
        }
        val posted = when {
            provider == HyperIslandLyricsProvider.LIVE_UPDATE -> post()
            useBypass -> withContext(Dispatchers.IO) {
                HyperIslandXmsfBypass.executeWithBypassWindow(app, bypassDuration, post)
            }
            else -> withContext(Dispatchers.IO) { post() }
        }
        if (posted) {
            manualTestActive = true
            if (provider == HyperIslandLyricsProvider.LIVE_UPDATE) {
                lastSignature = null
                testExpiryJob?.cancel()
                testExpiryJob = scope.launch {
                    delay(LIVE_UPDATE_TEST_DURATION_MS)
                    if (manualTestActive) dismissCurrentIsland()
                }
            }
        }
        return when {
            !posted -> HyperIslandPostResult.FAILED
            useBypass -> HyperIslandPostResult.POSTED_WITH_BYPASS
            else -> HyperIslandPostResult.POSTED
        }
    }

    private fun reconcileRunningState(forceImmediate: Boolean) {
        val config = store.state.value
        val needsAuraNotification = config.effectiveProvider != HyperIslandLyricsProvider.HYPERLYRICS_ENHANCED
        if (!config.enabled || (needsAuraNotification && !hasNotificationPermission())) {
            stopTickLoop()
            unregisterReceivers()
            if (!manualTestActive || !hasNotificationPermission()) {
                dismissCurrentIsland()
            }
            return
        }

        registerReceivers()
        refreshIslandNotification(forceImmediate = forceImmediate)
        ensureTickLoopIfNeeded()
    }

    private fun ensureTickLoopIfNeeded() {
        val config = store.state.value
        val shouldPoll = config.enabled && screenInteractive
        if (!shouldPoll) {
            stopTickLoop()
            return
        }
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (true) {
                refreshIslandNotification(forceImmediate = false)
                val playback = currentPlaybackSnapshot()
                val isPlaying = playback?.isPlaying == true
                val delayMs = when {
                    !store.state.value.enabled || !screenInteractive -> 800L
                    isPlaying -> 250L
                    else -> 600L
                }
                delay(delayMs)
            }
        }
    }

    private fun stopTickLoop() {
        tickJob?.cancel()
        tickJob = null
    }

    private fun registerReceivers() {
        if (receiversRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
        }
        runCatching { app.registerReceiver(systemReceiver, filter, Context.RECEIVER_EXPORTED) }
        receiversRegistered = true
    }

    private fun unregisterReceivers() {
        if (!receiversRegistered) return
        runCatching { app.unregisterReceiver(systemReceiver) }
        receiversRegistered = false
    }

    private fun refreshIslandNotification(forceImmediate: Boolean) {
        val config = store.state.value
        val provider = config.effectiveProvider
        if (!config.enabled) {
            if (!manualTestActive) dismissCurrentIsland()
            return
        }

        val playback = currentPlaybackSnapshot()
        val song = playback?.song
        ensureLyricsLoaded(song)
        if (provider == HyperIslandLyricsProvider.HYPERLYRICS_ENHANCED) {
            dismissCurrentIsland()
            app.lyriconProviderController.updatePlayback(
                song = song,
                lyrics = currentLyrics,
                positionMs = playback?.let(::interpolatedPositionMs) ?: 0L,
                isPlaying = playback?.isPlaying == true,
                translationEnabled = config.showTranslation,
            )
            return
        }
        if (!hasNotificationPermission()) {
            dismissCurrentIsland()
            return
        }
        ensureCoverLoaded(song?.artwork)

        val isPlaying = playback?.isPlaying == true
        val nowElapsed = SystemClock.elapsedRealtime()
        if (isPlaying) {
            pausedSinceElapsedMs = 0L
        } else if (pausedSinceElapsedMs == 0L) {
            pausedSinceElapsedMs = nowElapsed
        }

        val hideForInApp = config.hideInApp && mainActivityForeground
        val hideForPause = config.hideWhenPaused &&
            !isPlaying &&
            (nowElapsed - pausedSinceElapsedMs >= PAUSE_HIDE_GRACE_MS || song == null)

        if (song == null || hideForInApp || hideForPause) {
            if (!manualTestActive) {
                dismissCurrentIsland()
            }
            return
        }

        val posMs = interpolatedPositionMs(playback)
        val posInt = posMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val lines = currentLyrics
        val activeLine = if (lines.isNotEmpty()) {
            lines[findActiveLyricIndex(lines, posInt)]
        } else {
            null
        }

        if (activeLine == null && !config.fallbackToTrackInfo) {
            if (!manualTestActive) {
                dismissCurrentIsland()
            }
            return
        }
        if (isPlaying && provider == HyperIslandLyricsProvider.AURA_PLAYER) {
            manualTestActive = false
        }

        val progressPercent = if (playback.durationMs > 0L) {
            ((posMs * 100L) / playback.durationMs).toInt().coerceIn(0, 100)
        } else {
            0
        }
        val usesProgressUi = provider == HyperIslandLyricsProvider.AURA_PLAYER && (
            config.summaryLayout == HyperIslandSummaryLayout.LYRIC_LEFT_RING_RIGHT ||
            config.smallIslandProgressRing ||
            config.expandedStyle == HyperIslandExpandedStyle.PROGRESS_CARD
        )
        val progressBucket = if (usesProgressUi) (progressPercent / 2) * 2 else 0

        val summaryText = resolveSummaryText(config, song, activeLine)
            ?: song.title.ifBlank { "Luna Player" }
        val expandedTitle = activeLine?.text?.takeIf { it.isNotBlank() }
            ?: song.title.ifBlank { "Luna Player" }
        val expandedContent = resolveExpandedContent(config, song, activeLine)
            ?: formatTrackSubtitle(song)
        val shortTitle = song.title.ifBlank { "Aura" }
        val accentHex = formatHexColorRgb(resolveAccentColor(config))
        val coverIcon = if (coverArtworkKey == song.artwork) coverIconCache else null
        val coverKey = if (coverIcon != null) song.artwork else null

        val nextSignature = PostedSignature(
            summaryText = summaryText,
            expandedTitle = expandedTitle,
            expandedContent = expandedContent,
            shortTrackTitle = shortTitle,
            progressBucket = progressBucket,
            accentHex = accentHex,
            coverKey = coverKey,
            isPlaying = isPlaying,
            config = config,
        )

        val prev = lastSignature
        if (!forceImmediate && prev == nextSignature) return

        val onlyProgressChanged = prev != null &&
            prev.copy(progressBucket = nextSignature.progressBucket) == nextSignature
        val elapsedSinceLastPost = nowElapsed - lastPostElapsedMs
        val trackChanged = lastPostedSongKey != song.key
        val requiredInterval = when {
            forceImmediate || prev == null || trackChanged -> 0L
            onlyProgressChanged -> max(config.minUpdateIntervalMs.toLong(), 1_500L)
            else -> config.minUpdateIntervalMs.toLong()
        }
        if (elapsedSinceLastPost < requiredInterval) return

        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        if (!ensureNotificationChannel(nm)) return

        val input = HyperIslandLyricsRenderInput(
            summaryText = summaryText,
            expandedTitle = expandedTitle,
            expandedContent = expandedContent,
            shortTrackTitle = shortTitle,
            progressPercent = progressPercent,
            accentHex = accentHex,
            hasCoverPic = coverIcon != null,
            playPauseLabel = if (isPlaying) tr("pause", "暂停") else tr("play", "播放"),
            nextLabel = tr("next_track", "下一首"),
        )

        val bypassDuration = config.effectiveBypassDurationMs()
            ?.takeIf { provider == HyperIslandLyricsProvider.AURA_PLAYER }
        val shouldBypass = bypassDuration != null &&
            HyperIslandXmsfBypass.isBypassCapable(app) &&
            (!config.shizukuBypassInitialOnly || prev == null || trackChanged || !isIslandCurrentlyActive(nm))

        lastSignature = nextSignature
        lastPostedSongKey = song.key
        lastPostElapsedMs = nowElapsed

        if (shouldBypass) {
            postJob?.cancel()
            postJob = scope.launch(Dispatchers.IO) {
                HyperIslandXmsfBypass.executeWithBypassWindow(app, bypassDuration) {
                    postIslandNotificationSync(nm, config, input, coverIcon, isPlaying)
                }
            }
        } else {
            val posted = postIslandNotificationSync(nm, config, input, coverIcon, isPlaying)
            if (posted && provider == HyperIslandLyricsProvider.LIVE_UPDATE) {
                manualTestActive = false
                testExpiryJob?.cancel()
                testExpiryJob = null
            }
        }
    }

    private fun postIslandNotificationSync(
        nm: NotificationManager,
        config: HyperIslandLyricsConfig,
        input: HyperIslandLyricsRenderInput,
        coverIcon: Icon?,
        isPlaying: Boolean,
        preview: Boolean = false,
    ): Boolean = runCatching {
        val provider = config.effectiveProvider
        val currentConfig = store.state.value
        if (currentConfig.effectiveProvider != provider || (!preview && !currentConfig.enabled)) return false
        val openPlayerIntent = PendingIntent.getActivity(
            app,
            9100,
            Intent(app, MainActivity::class.java)
                .setAction(MainActivity.ACTION_MEDIA_PLAYER)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = Notification.Builder(app, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_media_lyrics_on)
            .setContentTitle(input.expandedTitle)
            .setContentText(input.expandedContent)
            .setContentIntent(openPlayerIntent)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setAutoCancel(false)
            .setCategory(Notification.CATEGORY_STATUS)
        if (provider == HyperIslandLyricsProvider.LIVE_UPDATE) {
            val expandedText = listOf(input.expandedTitle, input.expandedContent).distinct().joinToString("\n")
            builder.setStyle(
                Notification.BigTextStyle().setBigContentTitle(input.shortTrackTitle).bigText(expandedText),
            )
            if (coverIcon != null) builder.setLargeIcon(coverIcon)
            if (preview) {
                builder.setTimeoutAfter(LIVE_UPDATE_TEST_DURATION_MS)
            } else {
                builder.addAction(playPauseAction(input, isPlaying))
                builder.addAction(nextTrackAction(input))
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && (isPlaying || preview)) {
                builder.setRequestPromotedOngoing(true)
                builder.setShortCriticalText(liveUpdateChipText(input.summaryText))
            }
        } else {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            builder.addExtras(buildHyperOsExtras(config, input, coverIcon, isPlaying))
            if (config.expandedStyle == HyperIslandExpandedStyle.PROGRESS_CARD) {
                builder.setProgress(100, input.progressPercent, false)
            }
        }
        nm.notify(NOTIFICATION_ID, builder.build())
        mutableIslandPosted.value = true
        true
    }.getOrDefault(false)

    private fun buildHyperOsExtras(
        config: HyperIslandLyricsConfig,
        input: HyperIslandLyricsRenderInput,
        coverIcon: Icon?,
        isPlaying: Boolean,
    ): Bundle {
        val appIcon = getOrCreateAppIcon()
        val summaryIcon = when (config.leftIconMode) {
            HyperIslandLeftIconMode.SONG_COVER -> coverIcon ?: appIcon
            HyperIslandLeftIconMode.APP_ICON -> appIcon
        }
        val payload = buildHyperIslandLyricsPayload(config, input)

        val pics = Bundle().apply {
            putParcelable(HYPER_ISLAND_PIC_APP, appIcon)
            putParcelable(HYPER_ISLAND_PIC_SUMMARY, summaryIcon)
            if (coverIcon != null) {
                putParcelable(HYPER_ISLAND_PIC_COVER, coverIcon)
            }
        }

        val actions = Bundle().apply {
            putParcelable(HYPER_ISLAND_ACTION_PLAY_PAUSE, playPauseAction(input, isPlaying))
            putParcelable(HYPER_ISLAND_ACTION_NEXT, nextTrackAction(input))
        }

        return Bundle().apply {
            putString("miui.focus.param", payload)
            putBundle("miui.focus.pics", pics)
            putBundle("miui.focus.actions", actions)
            if (config.outerGlow) {
                putString(HYPER_ISLAND_BIG_GLOW_EXTRA, HYPER_ISLAND_OUTER_GLOW_EFFECT)
                putString("miui.effect.src", HYPER_ISLAND_OUTER_GLOW_EFFECT)
            }
        }
    }

    private fun playPauseAction(input: HyperIslandLyricsRenderInput, isPlaying: Boolean) =
        playbackAction(
            HyperIslandLyricsActionReceiver.ACTION_PLAY_PAUSE, 9101,
            if (isPlaying) R.drawable.ic_player_pause else R.drawable.ic_player_play,
            input.playPauseLabel,
        )

    private fun nextTrackAction(input: HyperIslandLyricsRenderInput) = playbackAction(
        HyperIslandLyricsActionReceiver.ACTION_NEXT, 9102, R.drawable.ic_player_next, input.nextLabel,
    )

    private fun playbackAction(action: String, requestCode: Int, icon: Int, label: String): Notification.Action {
        val intent = Intent(app, HyperIslandLyricsActionReceiver::class.java)
            .setAction(action)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        val pendingIntent = PendingIntent.getBroadcast(
            app,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Action.Builder(Icon.createWithResource(app, icon), label, pendingIntent).build()
    }

    private fun liveUpdateChipText(summary: String): String {
        val text = summary.lineSequence().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        val breaks = BreakIterator.getCharacterInstance().apply { setText(text) }
        val cutoff = breaks.next(6)
        return if (cutoff == BreakIterator.DONE || cutoff == text.length || breaks.next() == text.length) {
            text
        } else {
            text.substring(0, cutoff).trimEnd() + "…"
        }
    }

    private fun ensureNotificationChannel(nm: NotificationManager): Boolean {
        runCatching { nm.deleteNotificationChannel(LEGACY_CHANNEL_ID) }
        val existing = nm.getNotificationChannel(CHANNEL_ID)
        val title = islandLyricsTitle()
        if (existing == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    title,
                    if (DeviceProfile.isHyperOs) NotificationManager.IMPORTANCE_HIGH
                    else NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    setSound(null, null)
                    enableVibration(false)
                    enableLights(false)
                    setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                },
            )
        } else if (existing.name.toString() != title) {
            existing.name = title
            nm.createNotificationChannel(existing)
        }
        val channel = existing ?: nm.getNotificationChannel(CHANNEL_ID) ?: return false
        return channel.importance != NotificationManager.IMPORTANCE_NONE
    }

    private fun isIslandCurrentlyActive(nm: NotificationManager): Boolean = runCatching {
        nm.activeNotifications.any { it.tag == null && it.id == NOTIFICATION_ID }
    }.getOrDefault(false)

    private fun resolveSummaryText(
        config: HyperIslandLyricsConfig,
        song: Song?,
        activeLine: LyricLine?,
    ): String? {
        if (activeLine != null) {
            if (config.preferTranslationInSummary) {
                val translated = activeLine.translation?.takeIf { it.isNotBlank() }
                    ?: activeLine.roma?.takeIf { it.isNotBlank() }
                if (translated != null) return translated
            }
            if (activeLine.text.isNotBlank()) return activeLine.text
        }
        return song?.title?.takeIf { it.isNotBlank() }
    }

    private fun resolveExpandedContent(
        config: HyperIslandLyricsConfig,
        song: Song?,
        activeLine: LyricLine?,
    ): String? {
        if (activeLine != null && config.showTranslation) {
            val secondary = activeLine.translation?.takeIf { it.isNotBlank() }
                ?: activeLine.roma?.takeIf { it.isNotBlank() }
            if (secondary != null) return secondary
        }
        return song?.let { formatTrackSubtitle(it) }
    }

    private fun formatTrackSubtitle(song: Song): String {
        val artist = song.artist.trim()
        val title = song.title.trim()
        return when {
            artist.isNotEmpty() && title.isNotEmpty() -> "$artist · $title"
            artist.isNotEmpty() -> artist
            title.isNotEmpty() -> title
            else -> "Luna Player"
        }
    }

    private fun interpolatedPositionMs(snapshot: FloatingLyricsPlaybackSnapshot): Long {
        val base = snapshot.positionMs.coerceAtLeast(0L)
        if (!snapshot.isPlaying) return base
        val elapsedDelta = (SystemClock.elapsedRealtime() - snapshot.capturedElapsedMs).coerceAtLeast(0L)
        val raw = base + (elapsedDelta * snapshot.playbackSpeed.coerceAtLeast(0.01f)).toLong()
        return if (snapshot.durationMs > 0L) raw.coerceIn(0L, snapshot.durationMs) else raw
    }

    private fun findActiveLyricIndex(lines: List<LyricLine>, posMs: Int): Int {
        var active = 0
        for (i in lines.indices) {
            if (lines[i].start <= posMs) {
                active = i
            } else {
                break
            }
        }
        return active
    }

    private fun ensureLyricsLoaded(song: Song?) {
        val nextKey = song?.key
        if (nextKey == currentLyricSongKey) return
        currentLyricSongKey = nextKey
        lyricLoadJob?.cancel()
        currentResolvedLyrics = null
        currentLyrics = emptyList()
        if (song == null) return
        lyricLoadJob = scope.launch {
            try {
                app.lyricsRepository.resolveLyrics(song).collect { resolved ->
                    if (currentLyricSongKey != song.key) return@collect
                    currentResolvedLyrics = resolved
                    currentLyrics = resolved.select(playbackPrefs.translationSource)
                    if (store.state.value.enabled) {
                        refreshIslandNotification(forceImmediate = true)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep track title fallback if lyrics resolution fails.
            }
        }
    }

    private fun ensureCoverLoaded(artworkUri: String?) {
        if (artworkUri.isNullOrBlank()) {
            coverArtworkKey = null
            coverIconCache = null
            coverAccentArgb = null
            return
        }
        if (artworkUri == coverArtworkKey) return
        coverArtworkKey = artworkUri
        coverIconCache = null
        coverAccentArgb = null
        coverLoadJob?.cancel()
        coverLoadJob = scope.launch {
            val loaded = loadCoverIconBlocking(artworkUri)
            if (coverArtworkKey == artworkUri) {
                coverIconCache = loaded?.first
                coverAccentArgb = loaded?.second
                if (store.state.value.enabled) {
                    refreshIslandNotification(forceImmediate = true)
                }
            }
        }
    }

    private suspend fun loadCoverIconBlocking(artworkUri: String): Pair<Icon, Int>? =
        withContext(Dispatchers.IO) {
            runCatching {
                val loader = SingletonImageLoader.get(app)
                val request = ImageRequest.Builder(app)
                    .data(artworkUri)
                    .size(COVER_ICON_SIZE_PX, COVER_ICON_SIZE_PX)
                    .allowHardware(false)
                    .build()
                val result = loader.execute(request) as? SuccessResult ?: return@runCatching null
                val rawBitmap = result.image.toBitmap()
                val rounded = createRoundedSquareBitmap(rawBitmap, COVER_ICON_SIZE_PX)
                val accentSeed = OklabThemeEngine.extractOklabSeed(rawBitmap, themePrimaryArgb)
                val hsv = FloatArray(3)
                Color.colorToHSV(accentSeed, hsv)
                hsv[1] = hsv[1].coerceIn(0.38f, 0.86f)
                hsv[2] = hsv[2].coerceAtLeast(0.84f)
                val accent = Color.HSVToColor(0xFF, hsv)
                Icon.createWithBitmap(rounded.asShared()) to accent
            }.getOrNull()
        }

    private fun getOrCreateAppIcon(): Icon {
        appIconCache?.let { return it }
        val drawable = runCatching { app.packageManager.getApplicationIcon(app.packageName) }.getOrNull()
            ?: app.getDrawable(R.mipmap.ic_launcher)
            ?: app.getDrawable(R.drawable.ic_aura)
        val raw = drawable?.toBitmap(APP_ICON_SIZE_PX, APP_ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
            ?: Bitmap.createBitmap(APP_ICON_SIZE_PX, APP_ICON_SIZE_PX, Bitmap.Config.ARGB_8888)
        val rounded = createRoundedSquareBitmap(raw, APP_ICON_SIZE_PX)
        return Icon.createWithBitmap(rounded.asShared()).also { appIconCache = it }
    }

    /**
     * Center-crops [source] into a square bitmap of [sizePx] with a 1/4 corner radius
     * per Xiaomi HyperOS Super Island image specification (Doc pId=2142 / pId=2143).
     */
    private fun createRoundedSquareBitmap(source: Bitmap, sizePx: Int): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val srcW = source.width.coerceAtLeast(1).toFloat()
        val srcH = source.height.coerceAtLeast(1).toFloat()
        val scale = max(sizePx / srcW, sizePx / srcH)
        val dx = (sizePx - srcW * scale) * 0.5f
        val dy = (sizePx - srcH * scale) * 0.5f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        shader.setLocalMatrix(matrix)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
        }
        val radius = sizePx * 0.25f
        canvas.drawRoundRect(RectF(0f, 0f, sizePx.toFloat(), sizePx.toFloat()), radius, radius, paint)
        return output
    }

    private fun resolveAccentColor(config: HyperIslandLyricsConfig): Int {
        store.previewColor.value?.let { return it }
        return when (config.colorMode) {
            HyperIslandColorMode.CUSTOM -> config.customColor
            HyperIslandColorMode.FOLLOW_COVER -> coverAccentArgb ?: themePrimaryArgb
            HyperIslandColorMode.FOLLOW_THEME -> themePrimaryArgb
            HyperIslandColorMode.CLASSIC_WHITE -> Color.WHITE
        }
    }

    private fun currentPlaybackSnapshot(): FloatingLyricsPlaybackSnapshot? =
        PlaybackService.activeInstance?.currentFloatingLyricsPlayback() ?: uiPlaybackFallback

    private fun resolveFallbackThemeAccent(): Int {
        val appearance = app.settings.value
        val systemFallback = MonetTones.seedOf(app).takeIf { it != 0 }
            ?: runCatching { app.getColor(android.R.color.system_accent1_500) }
                .getOrDefault(0xFF3482FF.toInt())
        return when (appearance.color) {
            "custom" -> appearance.customColor
            "cover" -> coverAccentArgb ?: systemFallback
            "system" -> systemFallback
            else -> colorPresets.firstOrNull { it.first == appearance.color }?.third?.toInt()
                ?: 0xFF3482FF.toInt()
        } or 0xFF000000.toInt()
    }
}

