// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.MainActivity
import btm.m.auraplayer.R
import btm.m.auraplayer.data.FLOATING_LYRICS_DEFAULT_CUSTOM_COLOR
import btm.m.auraplayer.data.FLOATING_LYRICS_FONT_SIZE_MAX_SP
import btm.m.auraplayer.data.FLOATING_LYRICS_FONT_SIZE_MIN_SP
import btm.m.auraplayer.data.FloatingLyricsColorMode
import btm.m.auraplayer.data.FloatingLyricsConfig
import btm.m.auraplayer.data.FloatingLyricsLineMode
import btm.m.auraplayer.data.FloatingLyricsSettings
import btm.m.auraplayer.data.Song
import btm.m.auraplayer.lyrics.LyricLine
import btm.m.auraplayer.lyrics.ResolvedLyrics
import btm.m.auraplayer.playback.PlaybackPreferences
import btm.m.auraplayer.playback.PlaybackService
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
import kotlin.math.min
import kotlin.math.roundToInt

internal data class FloatingLyricsPlaybackSnapshot(
    val song: Song?,
    val positionMs: Long,
    val durationMs: Long,
    val isPlaying: Boolean,
    val playbackSpeed: Float,
    val capturedElapsedMs: Long = SystemClock.elapsedRealtime(),
)

class FloatingLyricsActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_UNLOCK = "btm.m.auraplayer.floating_lyrics.ACTION_UNLOCK"
        const val ACTION_CLOSE = "btm.m.auraplayer.floating_lyrics.ACTION_CLOSE"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? AuraApplication ?: return
        when (intent?.action) {
            ACTION_UNLOCK -> app.floatingLyricsController.unlockFromNotification()
            ACTION_CLOSE -> app.floatingLyricsController.disableFromExternalAction()
        }
    }
}

class FloatingLyricsOverlayController(
    private val app: AuraApplication,
    private val store: FloatingLyricsSettings,
) {
    companion object {
        private const val LOCK_CHANNEL_ID = "aura.floating_lyrics.lock"
        private const val LOCK_NOTIFICATION_ID = 9002
        private const val PAUSE_HIDE_GRACE_MS = 2_400L
        private const val MAX_WINDOW_WIDTH_DP = 440f
        private const val SIDE_MARGIN_DP = 10f
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val playbackPrefs = PlaybackPreferences(app)
    private val powerManager = app.getSystemService(PowerManager::class.java)
    private val detectedBrand = FloatingLyricsBrandAdapter.detectBrand()

    private val mutableOverlayActive = MutableStateFlow(false)
    val overlayActive: StateFlow<Boolean> = mutableOverlayActive.asStateFlow()

    @Volatile private var themePrimaryArgb: Int = resolveFallbackThemeAccent()
    @Volatile private var coverAccentArgb: Int? = null
    @Volatile private var coverAccentKey: String? = null
    @Volatile private var uiPlaybackFallback: FloatingLyricsPlaybackSnapshot? = null
    @Volatile private var previewDepth: Int = 0
    private val previewActive: Boolean get() = previewDepth > 0
    @Volatile private var mainActivityForeground: Boolean = false
    @Volatile private var screenInteractive: Boolean = powerManager?.isInteractive != false
    @Volatile private var pendingEnableAfterPermission: Boolean = false
    @Volatile private var pausedSinceElapsedMs: Long = 0L

    // Resolved lyrics for current song (shared via AuraApplication.lyricsRepository)
    private var currentLyricSongKey: String? = null
    private var currentResolvedLyrics: ResolvedLyrics? = null
    private var currentLyrics: List<LyricLine> = emptyList()
    private var lyricLoadJob: Job? = null
    private var coverExtractJob: Job? = null
    private var tickJob: Job? = null
    private var receiversRegistered = false

    // Overlay window state (hosted in a transparent TYPE_APPLICATION_OVERLAY Dialog so
    // Window.setBackgroundBlurRadius blurs strictly within the rounded capsule bounds,
    // never full-screen like FLAG_BLUR_BEHIND, while keeping the rest of the screen interactive)
    private var windowContext: Context? = null
    private var overlayWindowManager: WindowManager? = null
    private var overlayDialog: Dialog? = null
    private var overlayBackgroundDrawable: GradientDrawable? = null
    private var overlayView: FloatingLyricsOverlayView? = null
    private var overlayLayoutParams: WindowManager.LayoutParams? = null
    private var lastAppliedLocked: Boolean? = null
    private var lastAppliedControlsSlot: Boolean = false
    private var lastAppliedCardVisible: Boolean = false
    private var lastAppliedWindowBlurPx: Int = -1
    private var lastAppliedCornerDp: Int = -1
    private var lastAppliedFontSizeSp: Float = -1f
    private var lastAppliedLineMode: FloatingLyricsLineMode? = null
    private var lastDragY: Float = 0f

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    screenInteractive = true
                    reconcileRunningState()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    screenInteractive = false
                    reconcileRunningState()
                }
            }
        }
    }

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) {
                mainHandler.post {
                    updateOverlayGeometry(force = true)
                    refreshRenderState()
                }
            }
        }
    }

    private val viewCallbacks = object : FloatingLyricsOverlayCallbacks {
        override fun onControlAction(action: FloatingLyricsControlAction) {
            when (action) {
                FloatingLyricsControlAction.LOCK -> {
                    store.update { it.copy(locked = true) }
                    Toast.makeText(
                        app,
                        tr("floating_lyrics_locked_toast", "悬浮歌词已锁定，可在通知栏点击解锁"),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                FloatingLyricsControlAction.PREV -> dispatchPlaybackAction(WidgetActionReceiver.ACTION_PREV)
                FloatingLyricsControlAction.PLAY_PAUSE -> dispatchPlaybackAction(WidgetActionReceiver.ACTION_PLAY_PAUSE)
                FloatingLyricsControlAction.NEXT -> dispatchPlaybackAction(WidgetActionReceiver.ACTION_NEXT)
                FloatingLyricsControlAction.FONT_DEC -> {
                    store.update {
                        it.copy(fontSizeSp = (it.fontSizeSp - 1.5f).coerceAtLeast(FLOATING_LYRICS_FONT_SIZE_MIN_SP))
                    }
                }
                FloatingLyricsControlAction.FONT_INC -> {
                    store.update {
                        it.copy(fontSizeSp = (it.fontSizeSp + 1.5f).coerceAtMost(FLOATING_LYRICS_FONT_SIZE_MAX_SP))
                    }
                }
                FloatingLyricsControlAction.SETTINGS -> openFloatingLyricsSettings()
                FloatingLyricsControlAction.CLOSE -> {
                    store.update { it.copy(enabled = false, locked = false) }
                }
            }
        }

        override fun onDragVerticalDelta(deltaYPx: Float) {
            val dialog = overlayDialog ?: return
            val window = dialog.window ?: return
            val wm = overlayWindowManager ?: return
            val params = overlayLayoutParams ?: return
            val bounds = computeSafeVerticalBounds(wm, params.height)
            lastDragY = (lastDragY + deltaYPx).coerceIn(bounds.minY.toFloat(), bounds.maxY.toFloat())
            val nextY = lastDragY.roundToInt()
            if (params.y != nextY) {
                params.y = nextY
                runCatching { window.attributes = params }
            }
        }

        override fun onDragFinished() {
            val wm = overlayWindowManager ?: return
            val params = overlayLayoutParams ?: return
            val bounds = computeSafeVerticalBounds(wm, params.height)
            val span = (bounds.maxY - bounds.minY).coerceAtLeast(1)
            val fraction = ((params.y - bounds.minY).toFloat() / span.toFloat()).coerceIn(0f, 1f)
            store.update { it.copy(verticalFraction = fraction) }
        }

        override fun onControlsExpandedChanged(expanded: Boolean) {
            lastAppliedControlsSlot = expanded
            updateOverlayGeometry(force = true)
        }

        override fun onBackgroundCardVisibilityChanged(visible: Boolean) {
            if (lastAppliedCardVisible != visible) {
                lastAppliedCardVisible = visible
                updateOverlayGeometry(force = true)
            }
        }
    }

    init {
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                if (activity is MainActivity) {
                    mainActivityForeground = true
                    onOverlayPermissionMayHaveChanged()
                }
            }

            override fun onActivityPaused(activity: Activity) {
                if (activity is MainActivity) {
                    mainActivityForeground = false
                    reconcileRunningState()
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })

        scope.launch {
            store.state.collect {
                reconcileRunningState()
                PlaybackService.activeInstance?.syncMediaButtonPreferences()
            }
        }
        scope.launch {
            store.previewColor.collect {
                refreshRenderState()
            }
        }
        scope.launch {
            store.previewSurfaceColor.collect {
                refreshRenderState()
            }
        }
        scope.launch {
            app.llmTranslation.revision.drop(1).collect {
                currentLyricSongKey = null
                refreshRenderState()
            }
        }
    }

    fun isEffectivelyActive(): Boolean =
        store.state.value.enabled && FloatingLyricsBrandAdapter.canDrawOverlays(app)

    fun onConfigurationChanged() {
        mainHandler.post {
            if (themePrimaryArgb == 0) themePrimaryArgb = resolveFallbackThemeAccent()
            updateOverlayGeometry(force = true)
            refreshRenderState()
        }
    }

    fun onOverlayPermissionMayHaveChanged() {
        mainHandler.post {
            val granted = FloatingLyricsBrandAdapter.canDrawOverlays(app)
            if (pendingEnableAfterPermission && granted) {
                pendingEnableAfterPermission = false
                store.update { it.copy(enabled = true, locked = false) }
            }
            reconcileRunningState()
            PlaybackService.activeInstance?.syncMediaButtonPreferences()
        }
    }

    fun updateThemePrimaryColor(argb: Int) {
        val opaque = argb or 0xFF000000.toInt()
        if (themePrimaryArgb != opaque) {
            themePrimaryArgb = opaque
            refreshRenderState()
        }
    }

    internal fun updateUiPlaybackFallback(snapshot: FloatingLyricsPlaybackSnapshot?) {
        uiPlaybackFallback = snapshot
        if (store.state.value.enabled || previewActive) {
            refreshRenderState()
        }
    }

    fun setSettingsPreview(active: Boolean) {
        val nextDepth = (previewDepth + if (active) 1 else -1).coerceAtLeast(0)
        val wasActive = previewDepth > 0
        previewDepth = nextDepth
        val isActive = previewDepth > 0
        if (wasActive != isActive) {
            mainHandler.post { reconcileRunningState() }
        }
    }

    fun notifyPlaybackChanged() {
        if (!store.state.value.enabled && !previewActive) return
        mainHandler.post { reconcileRunningState() }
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
        if (store.state.value.enabled || previewActive) {
            mainHandler.post { refreshRenderState() }
        }
    }

    /** Called when the user taps the injected "词" button in Android SystemUI media controls. */
    fun toggleFromMediaControl() {
        mainHandler.post {
            val config = store.state.value
            val hasPerm = FloatingLyricsBrandAdapter.canDrawOverlays(app)
            if (config.enabled && hasPerm) {
                store.update { it.copy(enabled = false, locked = false) }
            } else if (hasPerm) {
                store.update { it.copy(enabled = true, locked = false) }
                // Briefly show controls or smooth entry
                overlayView?.collapseControlsImmediately()
            } else {
                pendingEnableAfterPermission = true
                Toast.makeText(
                    app,
                    tr("floating_lyrics_need_overlay_perm_toast", "请先授予悬浮窗权限以开启悬浮歌词"),
                    Toast.LENGTH_LONG,
                ).show()
                FloatingLyricsBrandAdapter.openOverlayPermissionSettings(app)
            }
            PlaybackService.activeInstance?.syncMediaButtonPreferences()
        }
    }

    fun unlockFromNotification() {
        mainHandler.post {
            if (!store.state.value.enabled) return@post
            store.update { it.copy(locked = false) }
            overlayView?.revealControlsTemporarily()
        }
    }

    fun disableFromExternalAction() {
        mainHandler.post {
            store.update { it.copy(enabled = false, locked = false) }
        }
    }

    private fun reconcileRunningState() {
        val config = store.state.value
        val canDraw = FloatingLyricsBrandAdapter.canDrawOverlays(app)
        if (!config.enabled || !canDraw) {
            stopTickLoop()
            unregisterReceivers()
            detachSystemOverlay()
            cancelLockedNotification()
            return
        }

        registerReceivers()
        attachOrUpdateSystemOverlay(config)
        updateLockedNotification(config)
        refreshRenderState()
        ensureTickLoopIfNeeded()
    }

    private fun ensureTickLoopIfNeeded() {
        val config = store.state.value
        val shouldPoll = config.enabled && screenInteractive && mutableOverlayActive.value
        if (!shouldPoll) {
            stopTickLoop()
            return
        }
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (true) {
                refreshRenderState()
                val playback = currentPlaybackSnapshot()
                val isPlaying = playback?.isPlaying == true
                val delayMs = when {
                    !store.state.value.enabled || !screenInteractive -> 500L
                    isPlaying -> 120L
                    else -> 400L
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
        runCatching {
            app.getSystemService(DisplayManager::class.java)
                ?.registerDisplayListener(displayListener, mainHandler)
        }
        receiversRegistered = true
    }

    private fun unregisterReceivers() {
        if (!receiversRegistered) return
        runCatching { app.unregisterReceiver(systemReceiver) }
        runCatching {
            app.getSystemService(DisplayManager::class.java)
                ?.unregisterDisplayListener(displayListener)
        }
        receiversRegistered = false
    }

    private fun attachOrUpdateSystemOverlay(config: FloatingLyricsConfig) {
        if (overlayDialog == null || overlayView == null) {
            val dm = app.getSystemService(DisplayManager::class.java)
            val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
            val baseCtx = if (display != null) {
                runCatching {
                    app.createWindowContext(display, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
                }.getOrDefault(app)
            } else app
            val themedCtx = ContextThemeWrapper(baseCtx, android.R.style.Theme_Translucent_NoTitleBar)
            val wm = baseCtx.getSystemService(WindowManager::class.java) ?: return
            val view = FloatingLyricsOverlayView(themedCtx, viewCallbacks)
            val showControlsSlot = !config.locked && lastAppliedControlsSlot
            val windowWidth = computeWindowWidthPx(wm)
            val windowHeight = view.computeDesiredWindowHeightPx(config, showControlsSlot)
            val bounds = computeSafeVerticalBounds(wm, windowHeight)
            val initialY = bounds.yForFraction(config.verticalFraction)
            lastDragY = initialY.toFloat()

            val cornerDp = config.activeCornerRadiusDp()
            val cornerPx = cornerDp * app.resources.displayMetrics.density
            val blurPx = resolveWindowBlurRadiusPx(wm, config, view.isBackgroundCardExpectedVisible())
            val bgDrawable = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(if (blurPx > 0) 0x01000000 else Color.TRANSPARENT)
                cornerRadius = cornerPx
            }

            val dialog = Dialog(themedCtx, android.R.style.Theme_Translucent_NoTitleBar).apply {
                requestWindowFeature(Window.FEATURE_NO_TITLE)
                setCancelable(false)
                setCanceledOnTouchOutside(false)
                setContentView(
                    view,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
            }
            val window = dialog.window ?: return
            window.setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            window.clearFlags(
                WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                    WindowManager.LayoutParams.FLAG_BLUR_BEHIND,
            )
            window.setDimAmount(0f)
            window.decorView.setPadding(0, 0, 0, 0)
            window.setBackgroundDrawable(bgDrawable)
            window.setLayout(windowWidth, windowHeight)
            // Official Android 12+ bounded background blur: blurs ONLY inside bgDrawable's rounded bounds!
            runCatching { window.setBackgroundBlurRadius(blurPx) }

            val params = WindowManager.LayoutParams().apply {
                copyFrom(window.attributes)
                type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                format = android.graphics.PixelFormat.TRANSLUCENT
                width = windowWidth
                height = windowHeight
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                x = 0
                y = initialY
                flags = buildWindowFlags(config.locked)
                dimAmount = 0f
                blurBehindRadius = 0
                alpha = if (config.locked) FloatingLyricsBrandAdapter.lockedWindowAlpha(detectedBrand) else 1f
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                title = "AuraFloatingLyrics"
            }
            window.attributes = params

            val shown = runCatching { dialog.show() }.isSuccess
            if (!shown) {
                mutableOverlayActive.value = false
                return
            }
            // Re-enforce tight capsule window bounds & flags after Dialog.show() so Theme_Translucent never expands to MATCH_PARENT.
            window.setLayout(windowWidth, windowHeight)
            window.clearFlags(
                WindowManager.LayoutParams.FLAG_DIM_BEHIND or
                    WindowManager.LayoutParams.FLAG_BLUR_BEHIND,
            )
            window.attributes = params
            runCatching { window.setBackgroundBlurRadius(blurPx) }

            windowContext = themedCtx
            overlayWindowManager = wm
            overlayDialog = dialog
            overlayBackgroundDrawable = bgDrawable
            overlayView = view
            overlayLayoutParams = params
            lastAppliedLocked = config.locked
            lastAppliedWindowBlurPx = blurPx
            lastAppliedCornerDp = cornerDp
            lastAppliedFontSizeSp = config.fontSizeSp
            lastAppliedLineMode = config.lineMode
            mutableOverlayActive.value = true
        } else {
            updateOverlayGeometry(force = false)
        }
    }

    private fun updateOverlayGeometry(force: Boolean) {
        val dialog = overlayDialog ?: return
        val window = dialog.window ?: return
        val view = overlayView ?: return
        val wm = overlayWindowManager ?: return
        val params = overlayLayoutParams ?: return
        val config = store.state.value

        val showControlsSlot = !config.locked && lastAppliedControlsSlot
        val targetCornerDp = config.activeCornerRadiusDp()
        val targetBlurPx = resolveWindowBlurRadiusPx(
            wm,
            config,
            lastAppliedCardVisible || view.isBackgroundCardExpectedVisible(),
        )
        val needsRelayout = force ||
            lastAppliedLocked != config.locked ||
            lastAppliedWindowBlurPx != targetBlurPx ||
            lastAppliedCornerDp != targetCornerDp ||
            lastAppliedFontSizeSp != config.fontSizeSp ||
            lastAppliedLineMode != config.lineMode

        if (!needsRelayout) return

        val nextWidth = computeWindowWidthPx(wm)
        val nextHeight = view.computeDesiredWindowHeightPx(config, showControlsSlot)
        val bounds = computeSafeVerticalBounds(wm, nextHeight)
        val nextY = bounds.yForFraction(config.verticalFraction)
        lastDragY = nextY.toFloat()

        if (lastAppliedCornerDp != targetCornerDp || lastAppliedWindowBlurPx != targetBlurPx || force) {
            overlayBackgroundDrawable?.cornerRadius = targetCornerDp * app.resources.displayMetrics.density
            overlayBackgroundDrawable?.setColor(if (targetBlurPx > 0) 0x01000000 else Color.TRANSPARENT)
            runCatching { window.setBackgroundDrawable(overlayBackgroundDrawable) }
        }
        if (lastAppliedWindowBlurPx != targetBlurPx || force) {
            runCatching { window.setBackgroundBlurRadius(targetBlurPx) }
        }

        params.format = android.graphics.PixelFormat.TRANSLUCENT
        params.width = nextWidth
        params.height = nextHeight
        params.y = nextY
        params.flags = buildWindowFlags(config.locked)
        params.dimAmount = 0f
        params.blurBehindRadius = 0
        params.alpha = if (config.locked) FloatingLyricsBrandAdapter.lockedWindowAlpha(detectedBrand) else 1f

        window.setLayout(nextWidth, nextHeight)
        runCatching { window.attributes = params }
        lastAppliedLocked = config.locked
        lastAppliedWindowBlurPx = targetBlurPx
        lastAppliedCornerDp = targetCornerDp
        lastAppliedFontSizeSp = config.fontSizeSp
        lastAppliedLineMode = config.lineMode
    }

    private fun detachSystemOverlay() {
        val dialog = overlayDialog
        val view = overlayView
        overlayDialog = null
        overlayBackgroundDrawable = null
        overlayView = null
        overlayWindowManager = null
        overlayLayoutParams = null
        windowContext = null
        lastAppliedLocked = null
        lastAppliedControlsSlot = false
        lastAppliedCardVisible = false
        lastAppliedWindowBlurPx = -1
        lastAppliedCornerDp = -1
        lastAppliedFontSizeSp = -1f
        lastAppliedLineMode = null
        mutableOverlayActive.value = false
        view?.stopAnimating()
        if (dialog != null) {
            runCatching { dialog.window?.setBackgroundBlurRadius(0) }
            runCatching { dialog.dismiss() }
        }
    }

    private fun buildWindowFlags(locked: Boolean): Int {
        // NEVER include FLAG_BLUR_BEHIND or FLAG_DIM_BEHIND here: those blur/dim the full screen
        // and interfere with touch handling behind the floating lyrics window.
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        if (locked) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        if (!FloatingLyricsBrandAdapter.useStrictInsetBounds(detectedBrand)) {
            flags = flags or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        }
        return flags
    }

    private fun resolveWindowBlurRadiusPx(
        wm: WindowManager,
        config: FloatingLyricsConfig,
        cardVisible: Boolean,
    ): Int {
        if (!cardVisible) return 0
        val blurDp = config.activeWindowBlurRadiusDp()
        if (blurDp <= 0) return 0
        val supported = runCatching { wm.isCrossWindowBlurEnabled }.getOrDefault(false)
        if (!supported) return 0
        return (blurDp * app.resources.displayMetrics.density).roundToInt().coerceIn(0, 140)
    }

    private fun refreshRenderState() {
        val config = store.state.value
        val view = overlayView
        if (!config.enabled || !screenInteractive || view == null) {
            view?.updateState(config, FloatingLyricsRenderState(visible = false))
            return
        }

        val playback = currentPlaybackSnapshot()
        val song = playback?.song
        ensureLyricsLoaded(song)
        if (config.colorMode == FloatingLyricsColorMode.FOLLOW_COVER) {
            ensureCoverAccentExtracted(song?.artwork)
        }

        val isPlaying = playback?.isPlaying == true
        val nowElapsed = SystemClock.elapsedRealtime()
        if (isPlaying) {
            pausedSinceElapsedMs = 0L
        } else if (pausedSinceElapsedMs == 0L) {
            pausedSinceElapsedMs = nowElapsed
        }

        val isLandscape = isCurrentDisplayLandscape()
        val hideForLandscape = config.hideInLandscape && isLandscape && !previewActive
        val hideForInApp = config.hideInApp && mainActivityForeground && !previewActive
        val hideForPause = config.hideWhenPaused &&
            !isPlaying &&
            !previewActive &&
            (nowElapsed - pausedSinceElapsedMs >= PAUSE_HIDE_GRACE_MS || song == null)

        val visible = !hideForLandscape && !hideForInApp && !hideForPause && (song != null || previewActive)
        val accentArgb = resolveLyricsAccentColor(config)
        val previewSurfaceArgb = store.previewSurfaceColor.value

        overlayDialog?.window?.let { win ->
            val desiredDecorVis = if (visible) View.VISIBLE else View.GONE
            if (win.decorView.visibility != desiredDecorVis) {
                win.decorView.visibility = desiredDecorVis
                if (!visible) {
                    runCatching { win.setBackgroundBlurRadius(0) }
                } else {
                    updateOverlayGeometry(force = true)
                }
            }
        }

        if (!visible) {
            view.updateState(
                config,
                FloatingLyricsRenderState(
                    visible = false,
                    isPlaying = isPlaying,
                    accentArgb = accentArgb,
                    previewSurfaceArgb = previewSurfaceArgb,
                ),
            )
            return
        }

        val posMs = playback?.positionMs ?: 0L
        val posInt = posMs.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        val lines = currentLyrics

        val state = if (lines.isNotEmpty()) {
            val activeIndex = findActiveLyricIndex(lines, posInt)
            val active = lines[activeIndex]
            val translationOrRoma = if (config.showTranslation) {
                active.translation?.takeIf { it.isNotBlank() }
                    ?: active.roma?.takeIf { it.isNotBlank() }
            } else {
                null
            }
            val nextLineText = lines.getOrNull(activeIndex + 1)?.text?.takeIf { it.isNotBlank() }
            val secondaryText = translationOrRoma ?: nextLineText.orEmpty()
            FloatingLyricsRenderState(
                visible = true,
                isPlaying = isPlaying,
                accentArgb = accentArgb,
                previewSurfaceArgb = previewSurfaceArgb,
                lineKey = "${song?.key.orEmpty()}#$activeIndex:${active.start}",
                primaryText = active.text,
                secondaryText = secondaryText,
                secondaryIsTranslation = translationOrRoma != null,
                isFallbackTitle = false,
                activeLine = active,
                positionMs = posMs,
                positionAnchorElapsedMs = playback?.capturedElapsedMs ?: nowElapsed,
                playbackSpeed = playback?.playbackSpeed ?: 1f,
            )
        } else if (song != null) {
            FloatingLyricsRenderState(
                visible = true,
                isPlaying = isPlaying,
                accentArgb = accentArgb,
                previewSurfaceArgb = previewSurfaceArgb,
                lineKey = "fallback:${song.key}",
                primaryText = song.title.ifBlank { "Aura Player" },
                secondaryText = song.artist.ifBlank { tr("floating_lyrics_no_lyrics_yet", "暂无同步歌词") },
                secondaryIsTranslation = false,
                isFallbackTitle = true,
                activeLine = null,
                positionMs = posMs,
                positionAnchorElapsedMs = playback.capturedElapsedMs,
                playbackSpeed = playback.playbackSpeed,
            )
        } else {
            // Preview sample when no track is loaded yet in settings preview
            FloatingLyricsRenderState(
                visible = true,
                isPlaying = false,
                accentArgb = accentArgb,
                previewSurfaceArgb = previewSurfaceArgb,
                lineKey = "preview:sample",
                primaryText = tr("floating_lyrics_preview_line1", "Aura Player 悬浮歌词效果预览"),
                secondaryText = tr("floating_lyrics_preview_line2", "轻触可展开控制条，上下拖动调整显示位置"),
                secondaryIsTranslation = true,
                isFallbackTitle = false,
                activeLine = null,
                positionMs = 0L,
                positionAnchorElapsedMs = nowElapsed,
                playbackSpeed = 1f,
            )
        }

        view.updateState(config, state)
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
                    refreshRenderState()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Keep track title fallback if lyrics lookup fails.
            }
        }
    }

    private fun ensureCoverAccentExtracted(artworkUri: String?) {
        if (artworkUri.isNullOrBlank()) {
            coverAccentKey = null
            coverAccentArgb = null
            return
        }
        if (artworkUri == coverAccentKey) return
        coverAccentKey = artworkUri
        coverExtractJob?.cancel()
        coverExtractJob = scope.launch {
            val extracted = withContext(Dispatchers.IO) {
                runCatching {
                    val loader = SingletonImageLoader.get(app)
                    val request = ImageRequest.Builder(app)
                        .data(artworkUri)
                        .size(64, 64)
                        .allowHardware(false)
                        .build()
                    val result = loader.execute(request) as? SuccessResult ?: return@runCatching null
                    val bitmap = result.image.toBitmap()
                    val seed = OklabThemeEngine.extractOklabSeed(bitmap, themePrimaryArgb)
                    val hsv = FloatArray(3)
                    Color.colorToHSV(seed, hsv)
                    hsv[1] = hsv[1].coerceIn(0.35f, 0.85f)
                    hsv[2] = hsv[2].coerceAtLeast(0.86f)
                    Color.HSVToColor(0xFF, hsv)
                }.getOrNull()
            }
            if (coverAccentKey == artworkUri) {
                coverAccentArgb = extracted
                refreshRenderState()
            }
        }
    }

    private fun resolveLyricsAccentColor(config: FloatingLyricsConfig): Int {
        store.previewColor.value?.let { return it }
        return when (config.colorMode) {
            FloatingLyricsColorMode.CUSTOM -> config.customColor
            FloatingLyricsColorMode.FOLLOW_COVER -> coverAccentArgb ?: themePrimaryArgb
            FloatingLyricsColorMode.FOLLOW_THEME -> themePrimaryArgb
            FloatingLyricsColorMode.CLASSIC_WHITE -> Color.WHITE
        }
    }

    private fun currentPlaybackSnapshot(): FloatingLyricsPlaybackSnapshot? =
        PlaybackService.activeInstance?.currentFloatingLyricsPlayback() ?: uiPlaybackFallback

    private fun dispatchPlaybackAction(action: String) {
        val activeService = PlaybackService.activeInstance
        val intent = Intent(app, PlaybackService::class.java).setAction(action)
        if (activeService != null) {
            activeService.handleWidgetAction(intent, forcePlayOnColdStart = false)
        } else {
            runCatching { app.startForegroundService(intent) }
        }
    }

    private fun openFloatingLyricsSettings() {
        val intent = Intent(app, MainActivity::class.java)
            .setAction(MainActivity.ACTION_FLOATING_LYRICS_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { app.startActivity(intent) }
    }

    private fun updateLockedNotification(config: FloatingLyricsConfig) {
        if (!config.enabled || !config.locked) {
            cancelLockedNotification()
            return
        }
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(LOCK_CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    LOCK_CHANNEL_ID,
                    tr("floating_lyrics_title", "悬浮歌词"),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    setShowBadge(false)
                    enableVibration(false)
                    setSound(null, null)
                },
            )
        }
        val unlockIntent = PendingIntent.getBroadcast(
            app,
            901,
            Intent(app, FloatingLyricsActionReceiver::class.java).setAction(FloatingLyricsActionReceiver.ACTION_UNLOCK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val closeIntent = PendingIntent.getBroadcast(
            app,
            902,
            Intent(app, FloatingLyricsActionReceiver::class.java).setAction(FloatingLyricsActionReceiver.ACTION_CLOSE),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val notification = NotificationCompat.Builder(app, LOCK_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_media_lyrics_on)
            .setContentTitle(tr("floating_lyrics_locked_notif_title", "悬浮歌词已锁定"))
            .setContentText(tr("floating_lyrics_locked_notif_text", "点击此处解锁悬浮歌词"))
            .setOngoing(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(unlockIntent)
            .addAction(0, tr("floating_lyrics_unlock_action", "解锁"), unlockIntent)
            .addAction(0, tr("floating_lyrics_action_turn_off", "关闭悬浮歌词"), closeIntent)
            .build()
        runCatching { nm.notify(LOCK_NOTIFICATION_ID, notification) }
    }

    private fun cancelLockedNotification() {
        val nm = app.getSystemService(NotificationManager::class.java) ?: return
        runCatching { nm.cancel(LOCK_NOTIFICATION_ID) }
    }

    private data class SafeVerticalBounds(val minY: Int, val maxY: Int) {
        fun yForFraction(fraction: Float): Int {
            val span = (maxY - minY).coerceAtLeast(0)
            return minY + (span * fraction.coerceIn(0f, 1f)).roundToInt()
        }
    }

    private fun computeWindowWidthPx(wm: WindowManager): Int {
        val dm = app.resources.displayMetrics
        val metrics = wm.currentWindowMetrics
        val screenW = metrics.bounds.width().takeIf { it > 0 } ?: dm.widthPixels
        val marginPx = (SIDE_MARGIN_DP * dm.density).roundToInt() * 2
        val maxPx = (MAX_WINDOW_WIDTH_DP * dm.density).roundToInt()
        return min((screenW - marginPx).coerceAtLeast((220f * dm.density).roundToInt()), maxPx)
    }

    private fun computeSafeVerticalBounds(wm: WindowManager, windowHeightPx: Int): SafeVerticalBounds {
        val dm = app.resources.displayMetrics
        val metrics = wm.currentWindowMetrics
        val screenH = metrics.bounds.height().takeIf { it > 0 } ?: dm.heightPixels
        val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
            WindowInsets.Type.statusBars() or
                WindowInsets.Type.navigationBars() or
                WindowInsets.Type.displayCutout(),
        )
        val extraPad = (6f * dm.density).roundToInt()
        val minY = max(insets.top + extraPad, extraPad)
        val maxY = max(minY, screenH - insets.bottom - windowHeightPx - extraPad)
        return SafeVerticalBounds(minY, maxY)
    }

    private fun isCurrentDisplayLandscape(): Boolean {
        val wm = overlayWindowManager ?: app.getSystemService(WindowManager::class.java)
        val bounds = wm?.currentWindowMetrics?.bounds
        if (bounds != null && bounds.width() != bounds.height()) {
            return bounds.width() > bounds.height()
        }
        return app.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    }

    private fun resolveFallbackThemeAccent(): Int {
        val appearance = app.settings.value
        val systemFallback = MonetTones.seedOf(app).takeIf { it != 0 }
            ?: runCatching { app.getColor(android.R.color.system_accent1_500) }
                .getOrDefault(FLOATING_LYRICS_DEFAULT_CUSTOM_COLOR)
        return when (appearance.color) {
            "custom" -> appearance.customColor
            "cover" -> coverAccentArgb ?: systemFallback
            "system" -> systemFallback
            else -> colorPresets.firstOrNull { it.first == appearance.color }?.third?.toInt()
                ?: FLOATING_LYRICS_DEFAULT_CUSTOM_COLOR
        } or 0xFF000000.toInt()
    }
}
