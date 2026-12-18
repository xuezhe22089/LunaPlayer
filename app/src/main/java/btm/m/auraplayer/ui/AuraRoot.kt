package btm.m.auraplayer.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import android.content.res.Configuration
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.*
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.BuildConfig
import btm.m.auraplayer.data.BottomNavigationTab
import btm.m.auraplayer.data.NETEASE_CLOUD_DRIVE_SOURCE
import btm.m.auraplayer.data.PROVIDER_BODIAN
import btm.m.auraplayer.data.PROVIDER_QQ
import btm.m.auraplayer.data.SongSort
import btm.m.auraplayer.data.netease
import btm.m.auraplayer.update.AppUpdateManager
import btm.m.auraplayer.update.UpdateInfo
import btm.m.auraplayer.ui.navigation.*
import btm.m.auraplayer.ui.player.LocalSongActions
import btm.m.auraplayer.ui.player.LocalOpenTagEditor
import btm.m.auraplayer.ui.player.PlayerNavigationGeometry
import btm.m.auraplayer.ui.player.SongActionRequest
import btm.m.auraplayer.ui.player.SongActionsSheet
import btm.m.auraplayer.ui.player.LyricShareRoute
import btm.m.auraplayer.ui.player.LyricShareTransitionState
import btm.m.auraplayer.ui.player.LocalLyricShareTransition
import btm.m.auraplayer.ui.player.playerMiniBlurRadius
import btm.m.auraplayer.ui.player.playerMorphCornerRadius
import btm.m.auraplayer.ui.player.playerTransitionBlurRadius
import com.itos.coui.search.CouiSearchBarDefaults
import com.itos.coui.search.SearchBar
import com.itos.coui.search.rememberCouiSearchBarState
import com.itos.coui.theme.CouiColorScheme
import com.itos.coui.theme.CouiTheme
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.Backdrop as MiuixBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop as miuixLayerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberMiuixLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.UploadCloud
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.*

internal val colorPresets = listOf(
    Triple("blue", "澄空蓝", 0xFF6E92D8), Triple("cyan", "清泉青", 0xFF4B9BAA),
    Triple("teal", "薄荷绿", 0xFF4D9B86), Triple("moss", "苔庭绿", 0xFF71854C),
    Triple("amber", "暖琥珀", 0xFFB0833D), Triple("apricot", "杏霞", 0xFFC17C5B),
    Triple("rose", "玫瑰砂", 0xFFAD6E85), Triple("wisteria", "藤烟紫", 0xFF8973B0),
    Triple("indigo", "暮靛", 0xFF6376B5), Triple("slate", "岩雾", 0xFF73858A),
    Triple("mono", "黑白极简", 0xFF777777),
)
internal val paletteStyles = listOf(ThemePaletteStyle.TonalSpot, ThemePaletteStyle.Neutral, ThemePaletteStyle.Vibrant,
    ThemePaletteStyle.Expressive, ThemePaletteStyle.Rainbow, ThemePaletteStyle.FruitSalad, ThemePaletteStyle.Monochrome,
    ThemePaletteStyle.Fidelity, ThemePaletteStyle.Content)

@Composable
fun AuraRoot(model: AuraViewModel) {
    val settings = model.settings.value
    SideEffect { I18n.language = settings.language }
    ProvideAuraAppTheme(
        settings = settings,
        previewColor = model.settings.previewColor,
        coverArtwork = model.current?.artwork.orEmpty(),
    ) {
        AuraAdaptiveLayout {
            val context = LocalContext.current
            val oobePreferences = remember(context) { context.getSharedPreferences("oobe", android.content.Context.MODE_PRIVATE) }
            var showOobe by rememberSaveable {
                mutableStateOf(!oobePreferences.getBoolean("completed", false))
            }
            val surface = MiuixTheme.colorScheme.surface
            val advancedMaterial = LocalAdvancedMaterialEnabled.current
            AnimatedContent(
                targetState = showOobe,
                transitionSpec = {
                    if (targetState) {
                        (slideInHorizontally(tween(520, easing = FastOutSlowInEasing)) { -it / 3 } + fadeIn(tween(380)) + scaleIn(tween(520), initialScale = .975f)) togetherWith
                            (slideOutHorizontally(tween(420, easing = FastOutSlowInEasing)) { it / 7 } + fadeOut(tween(320)) + scaleOut(tween(420), targetScale = .985f))
                    } else {
                        (slideInHorizontally(tween(560, easing = FastOutSlowInEasing)) { it / 7 } + fadeIn(tween(420)) + scaleIn(tween(560), initialScale = .985f)) togetherWith
                            (slideOutHorizontally(tween(460, easing = FastOutSlowInEasing)) { -it / 3 } + fadeOut(tween(360)) + scaleOut(tween(460), targetScale = .975f))
                    }
                },
                label = "oobeRootTransition",
                modifier = Modifier.fillMaxSize().background(surface),
            ) { oobeVisible ->
                val rootBlurRadius by transition.animateFloat(
                    transitionSpec = { tween(560, easing = FastOutSlowInEasing) },
                    label = "oobeRootBlur",
                ) { state ->
                    if (!advancedMaterial) 0f
                    else if (showOobe) {
                        if (state == EnterExitState.PostExit) 14f else 0f
                    } else {
                        if (state == EnterExitState.PreEnter) 14f else 0f
                    }
                }
                Box(Modifier.fillMaxSize().then(if (rootBlurRadius > 0.1f) Modifier.blur(rootBlurRadius.dp) else Modifier)) {
                    if (oobeVisible) {
                        OobeFlow(
                            model = model,
                            onFinished = {
                                oobePreferences.edit().putBoolean("completed", true).apply()
                                showOobe = false
                            },
                        )
                    } else {
                        AuraShell(model, onEnterOobe = { showOobe = true })
                    }
                }
            }
            LlmRegenerationToast(model)
        }
    }
}

@Composable
internal fun ProvideAuraCouiTheme(monet: Boolean, content: @Composable () -> Unit) {
    val scheme = MiuixTheme.colorScheme
    val dark = scheme.surface.luminance() < .5f
    val couiColors = remember(scheme, dark) {
        CouiColorScheme(
            accent = scheme.primary,
            onAccent = scheme.onPrimary,
            surface = scheme.surface,
            container = scheme.surfaceContainer,
            onSurface = scheme.onSurface,
            onSurfaceVariant = scheme.onSurfaceVariantSummary,
            outlineVariant = scheme.outline,
            background = scheme.background,
            card = scheme.surfaceContainer,
        )
    }
    CouiTheme(
        darkTheme = dark,
        colorScheme = couiColors,
        materialTint = if (monet) scheme.surface else Color.Transparent,
        content = content,
    )
}

/** HyperChanger Shell ownership: retained page stack, delayed pop, per-page gesture owner. */
@Composable
private fun AuraShell(model: AuraViewModel, onEnterOobe: () -> Unit = {}) {
    val context = LocalContext.current
    val settings = model.settings.value
    val miniBlurRadius = playerMiniBlurRadius(settings.navigation,
        rememberModuleNavigationMaterial(settings.navigation).blur)
    var permissionDenied by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionDenied = !granted
        model.refreshLibrary()
    }
    val requestPermission: () -> Unit = {
        if (permissionDenied) context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
        else permission.launch(Manifest.permission.READ_MEDIA_AUDIO)
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.refreshLibrary() }
    val selected = rememberSaveable { mutableIntStateOf(0) }
    val navigationTabs = settings.visibleBottomNavigationTabs()
    val tabIds = navigationTabs.map { it.ordinal }
    val activeTab = selected.intValue.takeIf { it in tabIds } ?: tabIds.first()
    LaunchedEffect(tabIds) {
        if (selected.intValue !in tabIds) selected.intValue = tabIds.first()
    }
    val pages = remember { mutableStateListOf<String>() }
    val tagEditorExitGuard = remember { TagEditorExitGuard() }
    val seamless = remember { SeamlessNavigationState() }
    val lyricShareTransition = remember { LyricShareTransitionState() }
    val scope = rememberCoroutineScope()
    var closing by remember { mutableStateOf(false) }
    var closingIndex by remember { mutableIntStateOf(-1) }
    var searchDetailIndex by remember { mutableIntStateOf(-1) }
    var playerOpen by rememberSaveable { mutableStateOf(false) }
    var playerReturnIndex by rememberSaveable { mutableIntStateOf(-1) }
    var restoreLyricsRequest by remember { mutableIntStateOf(0) }
    var playerExpansion by remember { mutableFloatStateOf(0f) }
    val mainActivity = context as btm.m.auraplayer.MainActivity
    val mediaPlayerRequest = mainActivity.mediaPlayerRequest
    var handledMediaPlayerRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(mediaPlayerRequest, model.current) {
        if (mediaPlayerRequest > handledMediaPlayerRequest && model.current != null) {
            handledMediaPlayerRequest = mediaPlayerRequest
            if (model.app.nowPlaying.state.value.openFromNotification) playerOpen = true
        }
    }
    val floatingLyricsSettingsRequest = mainActivity.floatingLyricsSettingsRequest
    var handledFloatingLyricsRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(floatingLyricsSettingsRequest) {
        if (floatingLyricsSettingsRequest > handledFloatingLyricsRequest) {
            handledFloatingLyricsRequest = floatingLyricsSettingsRequest
            playerOpen = false
            if (pages.lastOrNull() != "floating_lyrics") {
                pages.add("floating_lyrics")
            }
        }
    }
    val downloadManagerRequest = mainActivity.downloadManagerRequest
    var handledDownloadManagerRequest by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(downloadManagerRequest) {
        if (downloadManagerRequest > handledDownloadManagerRequest) {
            handledDownloadManagerRequest = downloadManagerRequest
            playerOpen = false
            if (pages.lastOrNull() != "download_manager") {
                pages.add("download_manager")
            }
        }
    }
    var songActions by remember { mutableStateOf<SongActionRequest?>(null) }
    var songActionsOpen by remember { mutableStateOf(false) }
    var pendingUpdate by remember { mutableStateOf<UpdateInfo?>(AppUpdateManager.startupUpdatePending) }
    LaunchedEffect(Unit) {
        // 软件更新暂未上线：关闭启动时的后台检测，不发起任何网络请求。恢复上线随 SHOW_SOFTWARE_UPDATE 一起打开。
        if (!SHOW_SOFTWARE_UPDATE) return@LaunchedEffect
        if (AppUpdateManager.startupUpdateChecked) {
            pendingUpdate = AppUpdateManager.startupUpdatePending
            return@LaunchedEffect
        }
        var resolved: UpdateInfo? = null
        val updateChannel = AppUpdateManager.getUpdateChannel(context)
        for (attempt in 0 until 3) {
            if (attempt > 0) delay(3_000L)
            val result = withContext(Dispatchers.IO) {
                runCatching { AppUpdateManager.fetchUpdateInfo(updateChannel) }
            }
            if (result.isSuccess) {
                resolved = result.getOrNull()
                break
            }
        }
        val info = resolved ?: return@LaunchedEffect
        AppUpdateManager.startupUpdateChecked = true
        if (info.versionCode > BuildConfig.VERSION_CODE.toLong()) {
            AppUpdateManager.startupUpdatePending = info
            pendingUpdate = info
        }
    }
    LaunchedEffect(model.current) { if (model.current == null) playerOpen = false }
    val playerDark = MiuixTheme.colorScheme.surface.luminance() < .5f
    val nowPlayingConfig by (context.applicationContext as btm.m.auraplayer.AuraApplication).nowPlaying.state.collectAsState()
    val playerHasLightSurface = !nowPlayingConfig.resolveDarkTheme(appDark = playerDark)
    val topRoute = pages.lastOrNull()
    val visibleCollection = topRoute?.takeIf {
        it.substringBefore(':') in setOf("collection", "albumInfo", "artistInfo")
    }?.substringAfter(':')?.toLongOrNull()?.let(model::collectionDestination)?.collection
    val catalogDark = topRoute?.substringBefore(':') in setOf("albumInfo", "artistInfo") ||
        visibleCollection?.key?.let { it.startsWith("artist:") || it.startsWith("cloud:artist:") } == true
    val playerCoveringBars = playerOpen && (!lyricShareTransition.active || lyricShareTransition.progress < .45f)
    val configuration = LocalConfiguration.current
    val isLandscapeMode = LocalAuraLayout.current.landscape || configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val hideStatusBar = shouldHideStatusBar(
        mode = nowPlayingConfig.statusBarHideMode,
        playerCoveringBars = playerCoveringBars,
        isLandscape = isLandscapeMode,
    )
    val sheetLightNavBars = AuraSheetSystemBars.lightNavigationBars
    val readerLightBars = if (topRoute?.startsWith("lyrics:") == true) {
        model.lyricReaderPreferences.fixedBackgroundColor()?.let { it.lyricReaderInk() == Color.Black }
    } else null
    val lightStatusBars = if (playerCoveringBars) playerHasLightSurface else readerLightBars ?: (!playerDark && !catalogDark)
    val lightNavigationBars = sheetLightNavBars ?: if (playerCoveringBars) playerHasLightSurface else readerLightBars ?: !playerDark
    val applySystemBars: () -> Unit = {
        val activity = context as btm.m.auraplayer.MainActivity
        val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        controller.isAppearanceLightStatusBars = lightStatusBars
        controller.isAppearanceLightNavigationBars = lightNavigationBars
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hideStatusBar) {
            controller.hide(WindowInsetsCompat.Type.statusBars())
        } else {
            controller.show(WindowInsetsCompat.Type.statusBars())
        }
    }
    SideEffect {
        val activity = context as btm.m.auraplayer.MainActivity
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = lightStatusBars
            isAppearanceLightNavigationBars = lightNavigationBars
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        activity.window.statusBarColor = android.graphics.Color.TRANSPARENT
        activity.window.navigationBarColor = android.graphics.Color.TRANSPARENT
        activity.window.isStatusBarContrastEnforced = false
        activity.window.isNavigationBarContrastEnforced = false
    }
    LaunchedEffect(lightStatusBars, lightNavigationBars, hideStatusBar) {
        applySystemBars()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (hideStatusBar) applySystemBars()
    }
    var homeSidebarOpen by rememberSaveable { mutableStateOf(false) }
    var homeSidebarProgress by remember { mutableFloatStateOf(0f) }
    var homeSidebarDragProgress by remember { mutableStateOf<Float?>(null) }
    var bannerOverviewRequest by remember { mutableStateOf<BannerOverviewRequest?>(null) }
    var bannerOverviewProgress by remember { mutableFloatStateOf(0f) }
    var localSelectionMode by remember { mutableStateOf(false) }
    var localSelectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var localConfirmDelete by remember { mutableStateOf(false) }
    var localPlaylistSheetOpen by remember { mutableStateOf(false) }
    var localPlaylistSheetMounted by remember { mutableStateOf(false) }
    LaunchedEffect(selected) {
        snapshotFlow { selected.intValue }.collect { tab ->
            if (tab != 0 && homeSidebarOpen) homeSidebarOpen = false
            if (tab != 2 && localSelectionMode) {
                localSelectionMode = false
                localSelectedKeys = emptySet()
            }
        }
    }
    LaunchedEffect(settings.homeSidebar.enabled) {
        if (!settings.homeSidebar.enabled) homeSidebarOpen = false
    }
    val localSelectionActive by remember { derivedStateOf { localSelectionMode && selected.intValue == 2 } }
    val page = pages.lastOrNull()
    var searchButtonBounds by remember { mutableStateOf<Rect?>(null) }
    // The live button samples the shell backdrop, which already contains the destination.
    val searchButtonSource = remember { SeamlessSource(bounds = { searchButtonBounds }) }
    BackHandler(enabled = page == null && localSelectionActive && !playerOpen) {
        localSelectionMode = false
        localSelectedKeys = emptySet()
    }
    val open: (String) -> Unit = { target ->
        // 私有音源管理已并入「云端设置」的最后一个 tab，不再有独立页面。
        val resolved = if (target == "private_sources") {
            // 合成路由：直接落到云端设置的私有音源 tab。
            "cloud_settings#4"
        } else {
            target
        }
        if (!closing && pages.lastOrNull() != resolved) {
            val fromSearch = pages.lastOrNull() == MUSIC_SEARCH_ROUTE
            if (fromSearch) {
                searchDetailIndex = if (settings.search.restoreSearchOnBack) pages.size else pages.lastIndex
            }
            if (fromSearch && !settings.search.restoreSearchOnBack) {
                seamless.open(pages.lastIndex, enabled = false)
                pages[pages.lastIndex] = resolved
            } else {
                seamless.open(pages.size, enabled = resolved == MUSIC_SEARCH_ROUTE, source = searchButtonSource)
                pages += resolved
            }
        }
    }
    val openFromPlayer: (String) -> Unit = { target ->
        open(target)
        if (pages.lastOrNull() == target) {
            playerReturnIndex = pages.lastIndex
        }
    }
    LaunchedEffect(model.activeCollectionId) {
        val route = "collection:${model.activeCollectionId}"
        if (model.collection != null && route !in pages) open(route)
    }
    val collectionIds = model.collectionDestinationIds
    LaunchedEffect(collectionIds) {
        for (index in pages.lastIndex downTo 0) {
            val route = pages[index]
            if (route.substringBefore(':') in setOf("collection", "albumInfo", "artistInfo", "artistSongs", "artistAlbums", "artistSingles") && route.substringAfter(':').toLongOrNull() !in collectionIds) {
                pages.removeAt(index)
                if (index == searchDetailIndex) searchDetailIndex = -1
                else if (index < searchDetailIndex) searchDetailIndex--
                seamless.entries.remove(index)
                for (shiftedIndex in index until pages.size) {
                    seamless.entries.remove(shiftedIndex + 1)?.let { seamless.entries[shiftedIndex] = it }
                }
                if (index == playerReturnIndex) playerReturnIndex = -1
                else if (index < playerReturnIndex) playerReturnIndex--
            }
        }
    }
    LaunchedEffect(model.directory) {
        if (model.directory != null && "directory" !in pages) open("directory")
    }
    val dismissPage: () -> Unit = {
        if (!closing && pages.isNotEmpty() && !tagEditorExitGuard.intercept(pages.lastOrNull())) {
            val index = pages.lastIndex
            val leaving = pages.last()
            val entry = seamless.entries[index]
            val returnToPlayer = index == playerReturnIndex
            val returnVelocity = entry?.takeIf { it.gesturing }?.releaseVelocity ?: 0f
            val returnProgress = entry?.takeIf { it.gesturing }?.progress?.value
            closing = true
            if (entry == null) closingIndex = index
            scope.launch {
                try {
                    if (entry != null) entry.close(returnVelocity, returnProgress)
                    else delay(207)
                    seamless.entries.remove(index)
                    if (pages.lastIndex == index) pages.removeAt(index)
                    if (index == searchDetailIndex) searchDetailIndex = -1
                    if (returnToPlayer) {
                        playerReturnIndex = -1
                        if (leaving == "lyricShare") restoreLyricsRequest++
                        if (model.current != null) playerOpen = true
                    }
                    if (leaving.startsWith("collection:")) leaving.substringAfter(':').toLongOrNull()?.let(model::closeCollection)
                    if (leaving == "directory") model.closeDirectory()
                } finally {
                    closingIndex = -1
                    closing = false
                }
            }
        }
    }
    val backState = rememberMomentumPredictiveBack(
        enabled = page != null && settings.predictive && seamless.entries[pages.lastIndex] == null && !closing && !playerOpen,
        maxProgress = settings.maxBackProgress, onBack = dismissPage)
    val exitDirection = remember(closingIndex) { backState.exitDirection }
    val momentumOwner = remember(backState.isSwiping) { pages.lastIndex to page }
    LaunchedEffect(pages.size) { if (pages.isNotEmpty()) backState.reset() }
    BackHandler(enabled = page != null && (closing || !settings.predictive) && !playerOpen, onBack = dismissPage)
    SeamlessPredictiveBack(seamless.entries[pages.lastIndex], page != null && settings.predictive && !closing && !playerOpen,
        settings.maxBackProgress, dismissPage)
    val surface = MiuixTheme.colorScheme.surface
    val backdrop = rememberLayerBackdrop { drawRect(surface); drawContent() }
    val navigationBackdrop = if (
        (settings.navigation == NavigationStyle.HYPER_OS.preferenceValue || settings.homeSidebar.enabled) &&
        LocalAdvancedMaterialEnabled.current && isRuntimeShaderSupported()
    ) {
        rememberMiuixLayerBackdrop { drawRect(surface); drawContent() }
    } else null
    val topEntry = seamless.entries[pages.lastIndex]
    val searchEntry = topEntry.takeIf { page == MUSIC_SEARCH_ROUTE }
    val searchVisibility = remember(searchEntry) {
        searchEntry?.let { entry -> { searchChromeVisibility(entry.progress.value) } }
    }
    val inSearchDetails = searchDetailIndex in pages.indices
    val detailAboveSearch = inSearchDetails && pages.lastIndex == searchDetailIndex &&
        pages.getOrNull(searchDetailIndex - 1) == MUSIC_SEARCH_ROUTE
    val returningToSearch = detailAboveSearch && closingIndex == searchDetailIndex
    val searchDetailBackGesture = detailAboveSearch && backState.isSwiping && !closing &&
        momentumOwner == (pages.lastIndex to page)
    val searchDetailMiniExit by animateFloatAsState(
        targetValue = when {
            page == MUSIC_SEARCH_ROUTE || returningToSearch -> 1f
            searchDetailBackGesture -> (backState.progress / settings.maxBackProgress).coerceIn(0f, 1f)
            else -> 0f
        },
        animationSpec = if (searchDetailBackGesture) snap()
            else tween(if (returningToSearch) 200 else 252, easing = FastOutSlowInEasing),
        label = "searchDetailMiniExit",
    )
    val gestureBlur = when {
        searchEntry != null -> 0f
        topEntry != null -> 12f * topEntry.progress.value
        else -> 12f - 8f * (backState.gestureProgress / settings.maxBackProgress).coerceIn(0f, 1f)
    }
    val revealingBase = page == null || closingIndex == 0
    // Search transitions from the existing dock, at the geometry of the page beneath it.
    val rootDock = revealingBase || (searchEntry != null && pages.size == 1)
    // A completed nested back gesture can outlive the page that owned it until the
    // stack-size effect resets backState. Never apply that gesture to the revealed page.
    val rootBackGesture = pages.size == 1 && backState.isSwiping && !closing &&
        momentumOwner == (pages.lastIndex to page)
    val dockProgress by animateFloatAsState(
        targetValue = when {
            rootDock -> 0f
            rootBackGesture ->
                1f - (backState.gestureProgress / settings.maxBackProgress).coerceIn(0f, 1f)
            else -> 1f
        },
        animationSpec = if (rootBackGesture || searchEntry != null || (inSearchDetails && !revealingBase)) snap()
            else tween(280, easing = FastOutSlowInEasing), label = "secondaryPlayerDock")
    // Set the geometry before the first detail frame. The mini player's visibility
    // animates independently from its already docked position.
    val secondaryProgress = if (inSearchDetails && !revealingBase) 1f else dockProgress
    val chromeHidden = shouldHideBottomChrome(pages, if (searchEntry != null) pages.lastIndex else closingIndex)
    val materialChromeExit by animateFloatAsState(
        if (chromeHidden && searchEntry == null && !returningToSearch) 1f else 0f,
        if (lyricShareTransition.active && chromeHidden) snap() else tween(280, easing = FastOutSlowInEasing),
        label = "materialPreviewChromeExit",
    )
    val baseBlur by animateFloatAsState(when {
        revealingBase || searchEntry != null -> 0f
        rootBackGesture || (topEntry != null && pages.size == 1) -> gestureBlur
        else -> 12f
    }, animationSpec = if (!revealingBase && (rootBackGesture || (topEntry != null && pages.size == 1))) snap() else tween(252, easing = FastOutSlowInEasing))
    val homeContent = if (settings.cloudDisabled) "local" else settings.homeContent
    val homeLibrary = if (homeContent != "netease" && homeContent != "qq") rememberHomeLibrary(model) else null
    val settingsHighlight = remember { SettingsHighlightController() }
    CompositionLocalProvider(LocalSeamlessNavigation provides seamless, LocalDialogBackdrop provides backdrop,
        LocalSettingsHighlight provides settingsHighlight,
        LocalLyricShareTransition provides lyricShareTransition,
        LocalTagEditorExitGuard provides tagEditorExitGuard,
        LocalBannerOverviewOpener provides { bannerOverviewRequest = it },
        LocalOpenTagEditor provides { song -> playerOpen = false; open(tagEditorRoute(song)) },
        LocalSongActions provides { request -> songActions = request; songActionsOpen = true }) {
        // MIUIX PopupLayout(renderInRootScaffold=true) must be hosted outside recorded pages.
        Scaffold(containerColor = Color.Transparent) {
            val playerMorphVisible by remember { derivedStateOf { playerExpansion > .001f } }
            val bypassShellBackdropLayer = chromeHidden && searchEntry == null && !returningToSearch &&
                bannerOverviewProgress <= .001f && homeSidebarProgress <= .001f && !playerMorphVisible
            val usbHudBackdrop = rememberLayerBackdrop { drawRect(surface); drawContent() }
            var usbHudMounted by remember { mutableStateOf(false) }
            Box(Modifier.fillMaxSize().background(surface)) {
                Box(Modifier.fillMaxSize().then(if (usbHudMounted) Modifier.layerBackdrop(usbHudBackdrop) else Modifier)) {
                // Record page content only; floating controls sample the currently visible page
                // without recording themselves back into their own glass backgrounds.
                // Pages that hide bottom chrome without active player blur bypass the extra
                // RenderNodeLayer so HWUI platform blur/blend views (e.g. About) sample behind directly.
                // Keep the transition BlurEffect on an outer graphicsLayer so per-frame blur updates
                // do not invalidate the inner layerBackdrop for floating glass controls.
                val pageBlurModifier = if (bypassShellBackdropLayer) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.fillMaxSize().graphicsLayer {
                        // Keep page state and skip drawing while search or the player covers it.
                        val covered = playerExpansion >= 1f
                        alpha = if (covered) 0f else 1f
                        // Read progress in the draw layer, without recomposing the whole page stack
                        // for each spring/gesture frame. Clamp keeps the screen edges filled.
                        val fullScreenBlurDp = (12f + settings.homeSidebar.fullScreenBlurOffset * 0.18f).coerceIn(0f, 28f)
                        val sidebarBlur = if (settings.homeSidebar.backdropBlur) homeSidebarProgress * fullScreenBlurDp else 0f
                        val radius = ((bannerOverviewProgress * 18f + sidebarBlur).dp + playerTransitionBlurRadius(miniBlurRadius, playerExpansion)).toPx()
                        renderEffect = if (!covered && radius > .01f) BlurEffect(radius, radius, TileMode.Clamp) else null
                    }
                }
                val pageBackdropModifier = if (bypassShellBackdropLayer && (!LocalAdvancedMaterialEnabled.current || page == "about")) {
                    Modifier.fillMaxSize()
                } else {
                    Modifier.fillMaxSize().layerBackdrop(backdrop)
                        .then(if (navigationBackdrop != null) Modifier.miuixLayerBackdrop(navigationBackdrop) else Modifier)
                        .then(if (usesMochiGlass()) Modifier.graphicsLayer() else Modifier)
                }
                Box(pageBlurModifier) {
                Box(pageBackdropModifier) {
                val homeSwipeGesture = settings.homeSidebar.swipeGesture
                Box(
                    Modifier
                        .fillMaxSize()
                        .blur(baseBlur.dp)
                        .then(
                            if (settings.homeSidebar.enabled &&
                                homeSwipeGesture != btm.m.auraplayer.data.SidebarSwipeGesture.DISABLED &&
                                pages.isEmpty() && selected.intValue == 0 && !playerOpen && !homeSidebarOpen
                            ) {
                                Modifier.pointerInput(settings.homeSidebar.enabled, homeSwipeGesture, settings.homeSidebar.widthPercent) {
                                    val slopPx = 12.dp.toPx()
                                    val drawerWidthPx = (size.width * (settings.homeSidebar.widthPercent / 100f))
                                        .coerceIn(272.dp.toPx(), 420.dp.toPx())
                                        .coerceAtLeast(1f)
                                    awaitEachGesture {
                                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                                        val startPos = down.position
                                        var horizontalConsumedByChild = false
                                        var activeDrag = false
                                        var dragSign = 0f
                                        var lastStepDx = 0f
                                        var lastProgress = 0f
                                        try {
                                            while (true) {
                                                val event = awaitPointerEvent(PointerEventPass.Final)
                                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                                if (!change.pressed) break
                                                val totalDx = change.position.x - startPos.x
                                                val totalDy = change.position.y - startPos.y
                                                val stepDelta = change.position - change.previousPosition
                                                if (!activeDrag) {
                                                    if (change.isConsumed && kotlin.math.abs(stepDelta.x) > kotlin.math.abs(stepDelta.y) * 1.1f && kotlin.math.abs(stepDelta.x) > 1f) {
                                                        horizontalConsumedByChild = true
                                                    }
                                                    val matchesDirection = when (homeSwipeGesture) {
                                                        btm.m.auraplayer.data.SidebarSwipeGesture.LEFT -> totalDx <= -slopPx
                                                        btm.m.auraplayer.data.SidebarSwipeGesture.RIGHT -> totalDx >= slopPx
                                                        btm.m.auraplayer.data.SidebarSwipeGesture.BOTH -> kotlin.math.abs(totalDx) >= slopPx
                                                        btm.m.auraplayer.data.SidebarSwipeGesture.DISABLED -> false
                                                    }
                                                    if (!horizontalConsumedByChild &&
                                                        matchesDirection &&
                                                        kotlin.math.abs(totalDx) > kotlin.math.abs(totalDy) * 1.2f
                                                    ) {
                                                        activeDrag = true
                                                        dragSign = if (totalDx >= 0f) 1f else -1f
                                                    }
                                                }
                                                if (activeDrag) {
                                                    change.consume()
                                                    lastStepDx = stepDelta.x * dragSign
                                                    val effectiveDistance = (totalDx * dragSign - slopPx).coerceAtLeast(0f)
                                                    lastProgress = (effectiveDistance / drawerWidthPx).coerceIn(0f, 1f)
                                                    homeSidebarDragProgress = lastProgress
                                                }
                                            }
                                        } finally {
                                            if (activeDrag) {
                                                if (lastProgress >= 0.25f || lastStepDx >= 10f) {
                                                    homeSidebarOpen = true
                                                }
                                                homeSidebarDragProgress = null
                                            }
                                        }
                                    }
                                }
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    AnimatedMainTabs(activeTab) { tab ->
                        val activeHomeTarget = when {
                            tab != 0 -> null
                            settings.cloudDisabled || settings.homeContent == "local" -> btm.m.auraplayer.data.HomeBannerTarget.LOCAL
                            settings.homeContent == "netease" -> btm.m.auraplayer.data.HomeBannerTarget.NETEASE
                            settings.homeContent == "qq" -> btm.m.auraplayer.data.HomeBannerTarget.QQ
                            else -> btm.m.auraplayer.data.HomeBannerTarget.LOCAL
                        }
                        val activeBannerConfig = activeHomeTarget?.let { settings.effectiveBannerConfig(it) }
                        val activeStyleConfig = activeBannerConfig?.let { it.styleConfig(it.style) }
                        val activeBannerStyle = activeBannerConfig?.style
                        val immersiveHomeBanner = activeBannerStyle == btm.m.auraplayer.data.LocalBannerStyle.IMMERSIVE ||
                            activeBannerStyle == btm.m.auraplayer.data.LocalBannerStyle.IMMERSIVE_GLASS
                        val coloredHomeBg = immersiveHomeBanner && activeStyleConfig != null &&
                            activeStyleConfig.backgroundStyle != btm.m.auraplayer.data.HomeBackgroundStyle.DEFAULT
                        val homeBannerTheme = if (coloredHomeBg && activeBannerConfig != null) {
                            rememberHomeBannerTheme(activeBannerConfig.imagePath)
                        } else {
                            null
                        }
                        val localToolbarBottomPadding = settings.navigationOffsetDp.coerceAtLeast(0).dp +
                            PlayerNavigationGeometry.barHeight +
                            PlayerNavigationGeometry.bottomSpacing +
                            12.dp +
                            if (model.current != null) {
                                PlayerNavigationGeometry.miniHeight + PlayerNavigationGeometry.miniGap
                            } else {
                                0.dp
                            }
                        val showSettingsAction = tab == 0 || BottomNavigationTab.HOME !in navigationTabs
                        val showSongsMenu = tab == BottomNavigationTab.LOCAL.ordinal
                        AppPage(
                            title = if (immersiveHomeBanner) "" else if (tab == 0) "Luna Player"
                                else bottomNavigationTabLabel(BottomNavigationTab.entries[tab]),
                            navigationIcon = if (tab == 0 && settings.homeSidebar.enabled && settings.homeSidebar.showHeaderButton) {
                                {
                                    MochiToolbarIconButton(SidebarMenuIcon, tr("listening_archive", "听歌档案")) {
                                        homeSidebarOpen = true
                                    }
                                }
                            } else null,
                            showLargeTitle = !immersiveHomeBanner,
                            topBarTint = homeBannerTheme?.topBarTint,
                            useLegacyTopBarBackdrop = false,
                            rasterizeBackdropContent = tab == BottomNavigationTab.HOME.ordinal && usesMochiGlass(),
                            pageBackground = if (coloredHomeBg && homeBannerTheme != null && activeBannerConfig != null && activeStyleConfig != null) {
                                {
                                    HomeBannerPageBackground(
                                        bannerUri = activeBannerConfig.imagePath,
                                        styleConfig = activeStyleConfig,
                                        theme = homeBannerTheme,
                                        modifier = Modifier.matchParentSize(),
                                    )
                                }
                            } else {
                                null
                            },
                            actions = {
                                val settingsAction = if (showSettingsAction) {
                                    ToolbarAction(MiuixIcons.Symbol.Settings.toImageVector(), tr("settings", "设置")) { open("settings") }
                                } else null
                                if (showSongsMenu) {
                                    SongsToolbarMenu(model, companion = settingsAction) {
                                        localSelectionMode = true
                                        localSelectedKeys = emptySet()
                                    }
                                } else if (settingsAction != null) {
                                    MochiToolbarIconButton(settingsAction.icon, settingsAction.label, onClick = settingsAction.onClick)
                                }
                            },
                            toolbarActionsInset = if (showSongsMenu && showSettingsAction) MochiToolbarGroupTitleInset else 64.dp,
                            floatingToolbarPosition = ToolbarPosition.BottomCenter,
                            floatingToolbar = {
                                if (tab == 2) {
                                    val localSongs = model.sortedSongs
                                    val selectedLocalSongs = remember(localSongs, localSelectedKeys) {
                                        if (localSelectedKeys.isEmpty()) emptyList()
                                        else localSongs.filter { it.key in localSelectedKeys }
                                    }
                                    SongMultiSelectFloatingToolbar(
                                        visible = localSelectionMode,
                                        hasTracks = localSongs.isNotEmpty(),
                                        selectedCount = selectedLocalSongs.size,
                                        showDownload = false,
                                        downloadEnabled = false,
                                        showDelete = true,
                                        deleteAsHide = true,
                                        busy = false,
                                        bottomPadding = localToolbarBottomPadding,
                                        onSelectAll = {
                                            val allKeys = localSongs.mapTo(linkedSetOf()) { it.key }
                                            val allSelected = allKeys.isNotEmpty() && allKeys.all { it in localSelectedKeys }
                                            localSelectedKeys = if (allSelected) emptySet() else allKeys
                                        },
                                        onDownload = {},
                                        onDelete = { localConfirmDelete = true },
                                        onAddToPlaylist = {
                                            localPlaylistSheetMounted = true
                                            localPlaylistSheetOpen = true
                                        },
                                        onUpload = if (model.showLocalCloudUpload) ({
                                            if (model.uploadLocalSongsToNetease(selectedLocalSongs)) {
                                                localSelectionMode = false
                                                localSelectedKeys = emptySet()
                                            }
                                        }) else null,
                                        uploadEnabled = selectedLocalSongs.isNotEmpty() && model.neteaseCloudUploadProgress == null,
                                        onClose = {
                                            localSelectionMode = false
                                            localSelectedKeys = emptySet()
                                        },
                                    )
                                }
                            },
                        ) { padding, _ ->
                            val chromeSpace = if (model.current != null) 184 else 112
                            val contentPadding = auraContentPadding(padding, chromeSpace + settings.navigationOffsetDp.coerceAtLeast(0))
                            val homeContentPadding = if (immersiveHomeBanner) {
                                PaddingValues(bottom = contentPadding.calculateBottomPadding())
                            } else {
                                contentPadding
                            }
                            val immersiveTop = if (immersiveHomeBanner) padding.calculateTopPadding() else 0.dp
                            when (tab) {
                                0 -> when (homeContent) {
                                    "netease" -> CloudHomePage(
                                        model = model,
                                        padding = homeContentPadding,
                                        login = { open("login") },
                                        onRecommended = { open("cloud_recommended") },
                                        onCharts = { open("cloud_charts") },
                                        immersiveTopPadding = immersiveTop,
                                        onReport = { open("cloud_report") },
                                    )
                                    "qq" -> QqHomePage(model, homeContentPadding, { open("qq_login") }, immersiveTop) {
                                        open("qq_charts")
                                    }
                                    "bodian" -> BodianHomePage(
                                        model = model,
                                        padding = homeContentPadding,
                                        immersiveTopPadding = immersiveTop,
                                        onSearch = {
                                            model.onSearchOpened()
                                            open(MUSIC_SEARCH_ROUTE)
                                        },
                                    )
                                    "lx" -> LxHomePage(
                                        model = model,
                                        padding = homeContentPadding,
                                        immersiveTopPadding = immersiveTop,
                                        onSearch = {
                                            // 私有音源没有搜索能力，搜索统一走当前云端检索源设置。
                                            model.onSearchOpened()
                                            open(MUSIC_SEARCH_ROUTE)
                                        },
                                        onOpenSettings = { open("private_sources") },
                                    )
                                    else -> LocalHomePage(
                                        model = model,
                                        library = checkNotNull(homeLibrary).value,
                                        padding = homeContentPadding,
                                        requestPermission = requestPermission,
                                        immersiveTopPadding = immersiveTop,
                                    )
                                }
                                1 -> CloudHubPage(
                                    model = model,
                                    padding = contentPadding,
                                    login = { open("login") },
                                    loginQq = { open("qq_login") },
                                    onSearch = {
                                        model.onSearchOpened()
                                        open(MUSIC_SEARCH_ROUTE)
                                    },
                                    openFollows = { open("cloud_follows") },
                                    openReport = { open("cloud_report") },
                                    openPurchased = { open("cloud_purchased") },
                                    openQqPurchased = { open("qq_purchased") },
                                    openQqCharts = { open("qq_charts") },
                                    openLyricBookmarks = { open("lyric_bookmarks") },
                                )
                                2 -> SongsPage(
                                    model = model,
                                    padding = contentPadding,
                                    requestPermission = requestPermission,
                                    selectionMode = localSelectionMode,
                                    selectedKeys = localSelectedKeys,
                                    onEnterSelection = { song ->
                                        localSelectionMode = true
                                        localSelectedKeys = localSelectedKeys + song.key
                                    },
                                    onToggleSelect = { song ->
                                        localSelectedKeys = if (song.key in localSelectedKeys) {
                                            localSelectedKeys - song.key
                                        } else {
                                            localSelectedKeys + song.key
                                        }
                                    },
                                ) { secondary ->
                                    open(
                                        when (secondary) {
                                            0 -> "albums"
                                            1 -> "artists"
                                            2 -> "localPlaylists"
                                            else -> "lyric_bookmarks"
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
                pages.forEachIndexed { index, stackPage ->
                    key(index, stackPage) {
                        val entry = remember { seamless.entries[index] }
                        val isTop = index == pages.lastIndex
                        val revealing = isTop || closingIndex == index + 1
                        val coveredBlur by animateFloatAsState(when {
                            revealing -> 0f
                            index == pages.lastIndex - 1 && (backState.isSwiping || topEntry != null) -> gestureBlur
                            else -> 12f
                        }, animationSpec = if (!revealing && index == pages.lastIndex - 1 && (backState.isSwiping || topEntry != null)) snap() else tween(252, easing = FastOutSlowInEasing))
                        val visible = remember { MutableTransitionState(false).apply { targetState = true } }
                        if (closingIndex == index) visible.targetState = false
                        val seamlessLyricEntry = stackPage == "lyricShare" && lyricShareTransition.active
                        AnimatedVisibility(visibleState = visible,
                            enter = if (entry != null || seamlessLyricEntry) EnterTransition.None else slideInHorizontally(tween(252, easing = FastOutSlowInEasing)) { it / 7 } + fadeIn(tween(189)) + scaleIn(tween(252), initialScale = .985f),
                            exit = if (entry != null) ExitTransition.None else slideOutHorizontally(tween(207, easing = FastOutSlowInEasing)) { exitDirection * it / 3 } + fadeOut(tween(162)) + scaleOut(tween(207), targetScale = .975f),
                            modifier = Modifier.fillMaxSize()) {
                            val transitionBlur by transition.animateFloat(transitionSpec = { tween(207, easing = FastOutSlowInEasing) }) { state ->
                                if (entry != null || seamlessLyricEntry || state == EnterExitState.Visible) 0f else 12f
                            }
                            Box(Modifier.fillMaxSize().blur((coveredBlur + transitionBlur).dp).then(
                                if (isTop && entry == null && momentumOwner == (index to stackPage)) Modifier.momentumBackTransform(backState) else Modifier)) {
                                SeamlessPageFrame(entry) {
                                    val searchSettled by remember(entry) {
                                        derivedStateOf {
                                            stackPage != MUSIC_SEARCH_ROUTE || entry == null ||
                                                (!entry.gesturing && !entry.closing && entry.progress.value >= .995f)
                                        }
                                    }
                                    DetailPage(stackPage, model, if (isTop) dismissPage else ({}), open,
                                        isActive = isTop && closingIndex != index && searchSettled, onEnterOobe = onEnterOobe)
                                }
                            }
                        }
                    }
                }
                }
                }
                AuraBottomBar(selected, model, backdrop, Modifier.align(Alignment.BottomCenter).graphicsLayer {
                    val playerHide = ((playerExpansion - 0.08f) / 0.42f).coerceIn(0f, 1f)
                    val covered = playerHide >= 1f && bannerOverviewProgress <= .001f && homeSidebarProgress <= .001f
                    alpha = if (covered) 0f else (1f - playerHide) * (1f - bannerOverviewProgress * 0.45f) * (1f - homeSidebarProgress * 0.25f)
                    val fullScreenBlurDp = (12f + settings.homeSidebar.fullScreenBlurOffset * 0.18f).coerceIn(0f, 28f)
                    val sidebarBlur = if (settings.homeSidebar.backdropBlur) homeSidebarProgress * fullScreenBlurDp else 0f
                    val radius = (bannerOverviewProgress * 18f + sidebarBlur).dp.toPx()
                    renderEffect = if (!covered && radius > .01f) BlurEffect(radius, radius, TileMode.Clamp) else null
                }.drawWithContent {
                    if (playerExpansion < 0.50f || bannerOverviewProgress > .001f || homeSidebarProgress > .001f) drawContent()
                },
                    secondaryProgress = secondaryProgress,
                    onSearch = {
                        if (!closing && MUSIC_SEARCH_ROUTE !in pages) {
                            // 统一走搜索页记住的检索源，不再按首页内容覆盖来源。
                            model.onSearchOpened()
                            open(MUSIC_SEARCH_ROUTE)
                        }
                    },
                    searchChromeVisibility = searchVisibility,
                    searchEntry = searchEntry,
                    hideSearchDetailsChrome = inSearchDetails && closingIndex != 0,
                    onSearchButtonPositioned = {
                        if (materialChromeExit < .01f && closingIndex < 0) {
                            searchButtonBounds = it
                        }
                    },
                    searchExitProgress = materialChromeExit, miuixBackdrop = navigationBackdrop,
                    tabs = navigationTabs)
                Box(
                    Modifier.fillMaxSize().graphicsLayer {
                        val radius = (bannerOverviewProgress * 18f).dp.toPx()
                        renderEffect = if (radius > .01f) BlurEffect(radius, radius, TileMode.Clamp) else null
                        alpha = 1f - bannerOverviewProgress * 0.35f
                    },
                ) {
                    btm.m.auraplayer.ui.player.PlayerHost(model, backdrop,
                        miniVisible = true,
                        navigationBackdrop = navigationBackdrop,
                        secondaryProgress = secondaryProgress,
                        fullWidthDock = inSearchDetails,
                        chromeExitProgress = if (inSearchDetails) maxOf(materialChromeExit, searchDetailMiniExit) else materialChromeExit,
                        searchChromeVisibility = searchVisibility,
                        prepareMiniBackground = searchEntry == null,
                        restoreLyricsRequest = restoreLyricsRequest,
                        onExpansionProgress = { playerExpansion = it },
                        open = playerOpen, onOpenChange = { playerOpen = it }, openPage = openFromPlayer)
                }
                HomeListeningSidebarOverlay(
                    model = model,
                    open = homeSidebarOpen && settings.homeSidebar.enabled,
                    dragProgress = if (settings.homeSidebar.enabled) homeSidebarDragProgress else null,
                    miuixBackdrop = navigationBackdrop,
                    backdrop = backdrop,
                    onDismiss = { homeSidebarOpen = false },
                    onOpenSettings = { open("home_sidebar_settings") },
                    onProgress = { homeSidebarProgress = it },
                )
                bannerOverviewRequest?.let { request ->
                    BannerOverviewOverlay(
                        request = request,
                        onProgress = { bannerOverviewProgress = it },
                        onClosed = {
                            bannerOverviewRequest = null
                            bannerOverviewProgress = 0f
                        },
                    )
                }
                PresetChangeGuard(model.app.effects)
                UpdateAvailableDialog(
                    show = SHOW_SOFTWARE_UPDATE && pendingUpdate != null,
                    currentVersion = BuildConfig.VERSION_NAME,
                    latestVersion = pendingUpdate?.versionName.orEmpty(),
                    onDismiss = {
                        pendingUpdate = null
                        AppUpdateManager.startupUpdatePending = null
                    },
                    onViewUpdate = {
                        pendingUpdate = null
                        AppUpdateManager.startupUpdatePending = null
                        open("software_update")
                    },
                )
                AuraNoticeDialog(model.error != null, tr("notice", "提示"), model.error, model::dismissError)
                songActions?.let { request -> key(request.song.key) {
                    CompositionLocalProvider(LocalDialogBackdrop provides (request.backdrop ?: backdrop)) {
                        SongActionsSheet(model, request, songActionsOpen, dismiss = { songActionsOpen = false },
                            onDismissFinished = { if (!songActionsOpen) songActions = null },
                            openPage = open)
                    }
                } }
                val activeLocalSelectedSongs = remember(model.sortedSongs, localSelectedKeys) {
                    model.sortedSongs.filter { it.key in localSelectedKeys }
                }
                BatchDeleteConfirmDialog(
                    show = localConfirmDelete && activeLocalSelectedSongs.isNotEmpty(),
                    title = tr("batch_block_songs_title", "屏蔽选中的 %d 首歌曲？").format(activeLocalSelectedSongs.size),
                    summary = tr(
                        "batch_block_songs_summary",
                        "屏蔽后这些歌曲将不会在本地音乐库中显示，你可以在“设置 - 音频 - 扫描 - 已屏蔽的歌曲”中随时取消屏蔽。",
                    ),
                    confirmLabel = tr("block_song_confirm_action", "屏蔽"),
                    onDismiss = { localConfirmDelete = false },
                    onConfirm = {
                        model.blockSongs(activeLocalSelectedSongs)
                        localConfirmDelete = false
                        localSelectionMode = false
                        localSelectedKeys = emptySet()
                    },
                )
                if (localPlaylistSheetMounted) {
                    CompositionLocalProvider(LocalDialogBackdrop provides backdrop) {
                        BatchPlaylistPickerSheet(
                            model = model,
                            songs = activeLocalSelectedSongs,
                            show = localPlaylistSheetOpen,
                            dismiss = { localPlaylistSheetOpen = false },
                            onDismissFinished = { if (!localPlaylistSheetOpen) localPlaylistSheetMounted = false },
                            onCompleted = {
                                localSelectionMode = false
                                localSelectedKeys = emptySet()
                            },
                        )
                    }
                }
                }
                IosUsbVolumeHud(
                    effects = model.app.effects,
                    backdrop = usbHudBackdrop,
                    navigationStylePreference = settings.navigation,
                    onMountedChange = { usbHudMounted = it },
                )
                val activeThemePrimaryArgb = MiuixTheme.colorScheme.primary.toArgb()
                LaunchedEffect(activeThemePrimaryArgb) {
                    model.app.cutoutRingController.updateThemePrimaryColor(activeThemePrimaryArgb)
                    model.app.floatingLyricsController.updateThemePrimaryColor(activeThemePrimaryArgb)
                    model.app.hyperIslandLyricsController.updateThemePrimaryColor(activeThemePrimaryArgb)
                }
                LaunchedEffect(model.current?.key, model.current?.artwork, model.playing, model.position, model.duration, model.playbackSpeed) {
                    val song = model.current
                    val lyricsSnapshot = if (song == null) null else FloatingLyricsPlaybackSnapshot(
                        song = song,
                        positionMs = model.position,
                        durationMs = model.duration,
                        isPlaying = model.playing,
                        playbackSpeed = model.playbackSpeed,
                    )
                    model.app.cutoutRingController.updateUiPlaybackFallback(
                        if (song == null) null else CutoutRingPlaybackSnapshot(
                            positionMs = model.position,
                            durationMs = model.duration,
                            isPlaying = model.playing,
                            playbackSpeed = model.playbackSpeed,
                            artworkUri = song.artwork,
                        ),
                    )
                    model.app.floatingLyricsController.updateUiPlaybackFallback(lyricsSnapshot)
                    model.app.hyperIslandLyricsController.updateUiPlaybackFallback(lyricsSnapshot)
                }
                InAppCutoutRingOverlay()
            }
        }
    }
}

@Composable
private fun AnimatedMainTabs(
    tab: Int,
    content: @Composable (Int) -> Unit,
) {
    val saveableTabs = rememberSaveableStateHolder()
    val mochi = usesMochiGlass()
    AnimatedContent(
        targetState = tab,
        transitionSpec = {
            val direction = if (targetState >= initialState) 1 else -1
            val enter = slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { direction * it / 7 } +
                fadeIn(tween(210)) + scaleIn(tween(280), initialScale = .985f)
            val exit = slideOutHorizontally(tween(230, easing = FastOutSlowInEasing)) { -direction * it / 3 } +
                fadeOut(tween(180)) + scaleOut(tween(230), targetScale = .975f)
            (enter togetherWith exit).using(null)
        },
        modifier = Modifier.fillMaxSize(),
        label = "mainTabNavigation",
    ) { visibleTab ->
        val tabBlur by transition.animateFloat(transitionSpec = { tween(280, easing = FastOutSlowInEasing) }) { state ->
            if (state == EnterExitState.Visible) 0f else 12f
        }
        saveableTabs.SaveableStateProvider(visibleTab) {
            val compositeHome = mochi && visibleTab == BottomNavigationTab.HOME.ordinal
            // Observe the animated radius in the layer so the page does not recompose each frame.
            Box(Modifier.fillMaxSize().graphicsLayer {
                val radius = tabBlur.dp.toPx()
                // The shell and glass sample one rasterized home tab. Keep the same layer
                // while the outgoing tab is still visible during the slide and blur.
                compositingStrategy = if (compositeHome) CompositingStrategy.Offscreen else CompositingStrategy.Auto
                clip = radius > 0f
                renderEffect = if (clip) BlurEffect(radius, radius, TileMode.Clamp) else null
            }) {
                content(visibleTab)
            }
        }
    }
}

@Composable
private fun auraContentPadding(padding: PaddingValues, bottom: Int) = PaddingValues(LocalAuraLayout.current.pageMargin,
    padding.calculateTopPadding() + 4.dp, LocalAuraLayout.current.pageMargin, padding.calculateBottomPadding() + bottom.dp)

@Composable
private fun DetailPage(route: String, model: AuraViewModel, back: () -> Unit, open: (String) -> Unit, isActive: Boolean, onEnterOobe: () -> Unit = {}) {
    if (route == MUSIC_SEARCH_ROUTE) {
        MusicSearchPage(model, isActive, back)
        return
    }

    var presetTab by rememberSaveable { mutableIntStateOf(0) }
    var floatingLyricsMaterialTab by rememberSaveable {
        mutableIntStateOf(model.app.floatingLyrics.state.value.backgroundMaterial.ordinal)
    }
    var cloudTab by rememberSaveable { mutableIntStateOf(0) }
    var widgetTierTab by rememberSaveable { mutableIntStateOf(3) }
    var reportTab by rememberSaveable { mutableIntStateOf(0) }
    var reportRefreshNonce by rememberSaveable { mutableIntStateOf(0) }
    var chartsTab by rememberSaveable { mutableIntStateOf(0) }
    var qqChartsTab by rememberSaveable { mutableIntStateOf(0) }
    var purchasedTab by rememberSaveable { mutableIntStateOf(0) }
    var qqPurchasedTab by rememberSaveable { mutableIntStateOf(0) }
    val tagEditorExitGuard = LocalTagEditorExitGuard.current
    val destination = route.takeIf { it.startsWith("collection:") }?.substringAfter(':')?.toLongOrNull()?.let(model::collectionDestination)
    val albumInfoDestination = route.takeIf { it.substringBefore(':') in setOf("albumInfo", "artistInfo", "artistSongs", "artistAlbums", "artistSingles") }?.substringAfter(':')?.toLongOrNull()?.let(model::collectionDestination)
    val page = when {
        route.startsWith("tagEditor:") -> "tagEditor"
        route.startsWith("song_credits:") -> "song_credits"
        route.startsWith("lyrics:") -> "lyrics"
        route.startsWith("collection:") -> "collection"
        route.startsWith("spatial_cover_preview:") -> "spatial_cover_preview"
        route.startsWith("home_order:") -> "home_order"
        route.substringBefore(':') in setOf("albumInfo", "artistInfo", "artistSongs", "artistAlbums", "artistSingles") -> route.substringBefore(':')
        else -> route
    }
    val collection = destination?.collection ?: albumInfoDestination?.collection
    val catalog = collection?.isCatalog() == true
    val app = LocalContext.current.applicationContext as AuraApplication
    val nowPlayingConfig by app.nowPlaying.state.collectAsState()
    val activeCatalogDestination = destination ?: albumInfoDestination
    val activeCatalogTracks = activeCatalogDestination?.cloud?.songs ?: collection?.songs.orEmpty()
    val catalogMotionPath = rememberCatalogMotionCoverPath(
        collection = if (page in setOf("collection", "albumInfo") && catalog && !collection.isArtist()) collection else null,
        tracks = activeCatalogTracks,
        enabled = nowPlayingConfig.albumAnimatedCover,
    )
    val catalogAlbumRecordLabel = rememberCatalogAlbumRecordLabel(
        collection = if (page in setOf("collection", "albumInfo") && catalog && !collection.isArtist()) collection else null,
        tracks = activeCatalogTracks,
        catalogArtist = activeCatalogDestination?.cloud?.catalog?.artist,
        cloudLoading = activeCatalogDestination?.cloud?.loading == true,
        enabled = nowPlayingConfig.appleMusicAlbumRecordLabel,
    )
    val artistCatalogMedia = rememberCatalogArtistMedia(
        collection = if (page in setOf("collection", "artistInfo") && catalog && collection.isArtist()) collection else null,
        needLogo = page == "collection" && nowPlayingConfig.artistWordmarkLogo,
        needArtwork = nowPlayingConfig.appleMusicArtistArtwork,
        needMotionVideo = page in setOf("collection", "artistInfo") && nowPlayingConfig.artistAnimatedCover,
    )
    val effectiveCollection = if (collection != null && page in setOf("collection", "artistInfo") && collection.isArtist() &&
        nowPlayingConfig.appleMusicArtistArtwork && !artistCatalogMedia.artworkUrl.isNullOrBlank()
    ) {
        collection.copy(artwork = artistCatalogMedia.artworkUrl)
    } else {
        collection
    }
    val immersiveAlbumCatalog = shouldShowImmersiveAlbumHero(
        isArtist = effectiveCollection?.isArtist() == true,
        albumAnimatedCoverEnabled = nowPlayingConfig.albumAnimatedCover,
        motionVideoPath = catalogMotionPath,
    )
    val catalogTopBarTint = if (effectiveCollection != null && (page in setOf("albumInfo", "artistInfo") || (page == "collection" && (effectiveCollection.isArtist() || immersiveAlbumCatalog)))) {
        btm.m.auraplayer.ui.player.rememberCatalogPlayerThemeTokens(
            artwork = effectiveCollection.artwork,
            config = nowPlayingConfig,
            fallbackDarkSurface = MiuixTheme.colorScheme.surface.luminance() < .5f,
            forceHeroSurface = effectiveCollection.isArtist() || immersiveAlbumCatalog,
        ).surface
    } else null
    val title = when (page) {
        "tagEditor" -> tr("tag_editor", "标签编辑器")
        "settings" -> tr("settings", "设置")
        "appearance_settings" -> tr("appearance", "外观")
        "hdr_cover_database" -> tr("hdr_cover_database", "HDR 封面数据库")
        "cloud_settings", "cloud_settings#4" -> tr("cloud", "云端")
        "local_settings" -> tr("local", "本地")
        "search_settings" -> tr("category_search_title", "搜索")
        "home_sidebar_settings" -> tr("home_sidebar", "首页侧边栏")
        "desktop_widget_settings" -> tr("desktop_widgets", "桌面小部件")
        "theme" -> tr("theme_color", "主题与颜色")
        "navigation_material" -> tr("nav_material_title", "底部导航栏材质参数调整")
        "global_material" -> tr("global_material_title", "全局材质参数调整")
        "login" -> tr("netease", "网易云音乐")
        "qq_login" -> tr("qq_music", "QQ音乐")
        "home_order" -> tr("home_section_order", "首页排序")
        "switch_user", "qq_switch_user" -> tr("switch_user", "切换账号")
        "cloud_recommended" -> tr("recommended_playlists", "推荐歌单")
        "cloud_charts", "qq_charts" -> tr("charts", "排行榜")
        "cloud_follows" -> tr("my_follows", "我的关注")
        "cloud_report" -> tr("listening_report", "听歌报告")
        "cloud_purchased", "qq_purchased" -> tr("purchased_music", "已购")
        "downloads" -> tr("downloaded_music", "已下载的音乐")
        "download_manager" -> tr("download_manager", "下载管理")
        "download_settings" -> tr("download_settings", "下载设置")
        "audio_effects" -> tr("audio_effects", "音效")
        "effect_library" -> tr("preset_library", "预设库")
        "effect_custom" -> tr("custom", "自定义")
        "effect_online" -> tr("online_presets", "在线预设库")
        "audio_settings" -> tr("audio_settings", "音频")
        "blocked_songs" -> tr("blocked_songs", "已屏蔽的歌曲")
        "artist_album_settings" -> tr("artist_and_album", "艺术家与专辑")
        "llm_translation" -> tr("llm_translation", "大模型翻译")
        "llm_translation_cache" -> tr("llm_translation_cache", "翻译缓存")
        "llm_raw_output_history" -> tr("llm_raw_history_title", "历史输出")
        "llm_auto_language_rules" -> tr("llm_auto_rules_title", "自动翻译语言规则")
        "song_credits" -> tr("production_team", "制作团队")
        "now_playing_settings" -> tr("now_playing_page", "正在播放界面")
        "lyrics_settings" -> tr("lyrics", "歌词")
        "lyric_library" -> tr("lyric_library", "歌词库")
        "floating_lyrics" -> tr("floating_lyrics_title", "悬浮歌词")
        "floating_lyrics_material" -> tr("floating_lyrics_material_title", "背景材质参数调整")
        "island_lyrics" -> tr("island_lyrics_title", "超级岛歌词")
        "aura_sing" -> tr("aura_sing_title", "Aura Sing")
        "aura_sing_downloads" -> tr("spatial_model_downloads", "模型下载")
        "aura_sing_cache" -> tr("aura_sing_cache_title", "伴奏与人声分离缓存")
        "spatial_cover_downloads" -> tr("spatial_model_downloads", "模型下载")
        "spatial_cover_cache" -> tr("spatial_cover_cache_title", "空间封面数据缓存")
        "cutout_ring" -> tr("cutout_ring", "挖孔光环")
        "rear_screen" -> tr("rear_screen", "背屏")
        "about" -> tr("about", "关于")
        "other_settings" -> tr("other", "其他")
        "interface_elements" -> tr("interface_elements", "界面元素")
        "icon_catalog" -> tr("icon_catalog", "图标")
        "performance_monitor" -> tr("performance_monitor", "性能监控")
        "software_update" -> tr("software_update", "软件更新")
        "update_log" -> tr("update_log", "更新日志")
        "donate" -> tr("donate", "捐赠")
        "localPlaylists" -> tr("playback_lists", "播放列表")
        "lyric_bookmarks" -> tr("lyric_bookmarks", "歌词收藏夹")
        "albums" -> tr("albums", "专辑")
        "artists" -> tr("artists", "艺术家")
        "collection" -> collection?.title.orEmpty()
        "albumInfo", "artistInfo" -> collection?.title.orEmpty()
        "artistSongs" -> tr("top_songs", "热门歌曲")
        "artistAlbums" -> tr("albums", "专辑")
        "artistSingles" -> tr("singles_and_eps", "单曲与EP")
        "directory" -> model.directory?.title.orEmpty()
        "license", "agreement", "privacy", "disclaimer", "opensource" -> legalTitle(page)
        else -> tr("settings", "设置")
    }
    if (page == "tagEditor") {
        val uri = Uri.decode(route.substringAfter(':'))
        TagEditorPage(model, model.localSong(uri), { if (!tagEditorExitGuard.intercept(route)) back() }, isActive)
        return
    }
    if (page == "lyricShare") {
        LyricShareRoute(model, back, isActive, onOpenBookmarks = { open("lyric_bookmarks") })
        return
    }
    if (page == "lyrics") {
        LyricReaderPage(model, route.substringAfter(':'), back, isActive)
        return
    }
    if (page == "lyric_bookmarks") {
        LyricBookmarksPage(model = model, back = back, open = open)
        return
    }
    if (page == "lyric_library") {
        LyricLibraryPage(model = model, back = back)
        return
    }
    if (page == "spatial_cover_preview") {
        val key = route.substringAfter(':')
        SpatialCoverPreviewPage(key, back)
        return
    }
    if (page == "llm_translation_cache") {
        LlmTranslationCachePage(
            model = model,
            back = back,
            isActive = isActive,
        )
        return
    }
    if (page == "llm_raw_output_history") {
        LlmRawOutputHistoryPage(
            model = model,
            back = back,
            isActive = isActive,
        )
        return
    }
    val detailContext = LocalContext.current
    val playlistPage = page == "collection" && !catalog && effectiveCollection != null
    val playlistSearchSupported = playlistPage
    val playlistRevision = model.history.revision
    val playlistSortRevision = model.playlistSort.revision
    val playlistCloud = destination?.cloud
    val isNeteaseCloudDrive = playlistPage && playlistCloud?.source == NETEASE_CLOUD_DRIVE_SOURCE
    val selectCloudUploadFiles = if (isNeteaseCloudDrive) {
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), model::uploadFilesToNeteaseCloud)
    } else null
    val playlistSortOrder = if (playlistPage && effectiveCollection != null) {
        remember(effectiveCollection.key, playlistSortRevision) {
            model.playlistSortOrder(effectiveCollection.key)
        }
    } else SongSort.DEFAULT
    val localPlaylist = if (playlistPage && effectiveCollection != null) {
        remember(effectiveCollection.key, playlistRevision) {
            model.history.playlists().find { "playlist:${it.id}" == effectiveCollection.key }
        }
    } else null
    val isLocalUserPlaylist = localPlaylist != null
    val isOwnedCloudPlaylist = playlistPage && model.isOwnedNeteasePlaylist(playlistCloud)
    val isBodianPlaylistPage = playlistPage && playlistCloud?.playlist?.provider == PROVIDER_BODIAN
    val isDailyCollection = effectiveCollection?.key == "cloud:daily"
    // 本地歌单的名称与封面以存储为准，改名或换封面后当前页面立刻跟随，不必退出重进。
    val playlistCollection = if (localPlaylist != null && effectiveCollection != null) {
        effectiveCollection.copy(title = localPlaylist.name, artwork = localPlaylist.artwork)
    } else {
        effectiveCollection
    }
    var playlistRenameOpen by remember { mutableStateOf(false) }
    var playlistRenameText by remember { mutableStateOf("") }
    var playlistDeleteConfirm by remember { mutableStateOf(false) }
    var playlistCoverSheet by remember { mutableStateOf(false) }
    var playlistCoverPickPending by remember { mutableStateOf(false) }
    val selectPlaylistCover = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        localPlaylist?.let { playlist -> model.setLocalPlaylistArtwork(playlist.id, uri) }
    }
    val playlistVisibleByKey = remember(model.songs) { model.songs.associateBy { it.key } }
    val playlistRawTracks = remember(
        playlistPage,
        localPlaylist,
        playlistRevision,
        model.songs,
        playlistCloud?.songs,
        effectiveCollection?.songs,
        playlistVisibleByKey,
    ) {
        if (!playlistPage || effectiveCollection == null) emptyList()
        else if (localPlaylist != null) model.localPlaylistTracks(localPlaylist.songKeys)
        else (playlistCloud?.songs ?: effectiveCollection.songs.filter { it.cloud || it.key in playlistVisibleByKey }).distinctBy { it.key }
    }
    val playlistSortedTracks = remember(playlistRawTracks, playlistSortOrder) {
        playlistSortOrder.applyToPlaylist(playlistRawTracks)
    }
    val playlistCoverUri = if (playlistPage && effectiveCollection != null) {
        remember(effectiveCollection.key, effectiveCollection.artwork, destination?.cloud?.songs, model.songs, playlistRevision) {
            resolvePlaylistCoverUri(model, effectiveCollection, destination?.cloud)
        }
    } else ""
    val playlistHeroTheme = if (playlistPage) rememberHomeBannerTheme(playlistCoverUri) else null
    var playlistAddSongs by remember(effectiveCollection?.key) { mutableStateOf(false) }
    var playlistSearchQuery by rememberSaveable { mutableStateOf("") }
    var playlistSearchExpanded by rememberSaveable { mutableStateOf(false) }
    var settingsSearchQuery by rememberSaveable { mutableStateOf("") }
    var settingsSearchExpanded by rememberSaveable { mutableStateOf(false) }
    val componentCatalog = page == "interface_elements" || page == "icon_catalog"
    val playlistDisplayedTracks = remember(playlistSortedTracks, playlistSearchQuery) {
        filterPlaylistSongs(playlistSortedTracks, playlistSearchQuery)
    }
    var playlistSelectionMode by remember(effectiveCollection?.key) { mutableStateOf(false) }
    var playlistSelectedKeys by remember(effectiveCollection?.key) { mutableStateOf<Set<String>>(emptySet()) }
    var playlistConfirmDelete by remember(effectiveCollection?.key) { mutableStateOf(false) }
    var playlistDeleting by remember(effectiveCollection?.key) { mutableStateOf(false) }
    var playlistDownloadSheetOpen by remember(effectiveCollection?.key) { mutableStateOf(false) }
    var playlistDownloadSheetMounted by remember(effectiveCollection?.key) { mutableStateOf(false) }
    var playlistAddSheetOpen by remember(effectiveCollection?.key) { mutableStateOf(false) }
    var playlistAddSheetMounted by remember(effectiveCollection?.key) { mutableStateOf(false) }
    val selectedPlaylistSongs = remember(playlistDisplayedTracks, playlistSelectedKeys) {
        playlistDisplayedTracks.filter { it.key in playlistSelectedKeys }
    }
    val closePlaylistSelection = {
        playlistSelectionMode = false
        playlistSelectedKeys = emptySet()
        Unit
    }
    val keyboard = LocalSoftwareKeyboardController.current
    val closePlaylistSearch = {
        playlistSearchExpanded = false
        playlistSearchQuery = ""
        keyboard?.hide()
        Unit
    }
    val closeSettingsSearch = {
        settingsSearchExpanded = false
        settingsSearchQuery = ""
        keyboard?.hide()
        Unit
    }
    BackHandler(
        enabled = playlistPage && playlistSelectionMode,
        onBack = closePlaylistSelection,
    )
    BackHandler(
        enabled = playlistSearchSupported && !playlistSelectionMode && (playlistSearchExpanded || playlistSearchQuery.isNotEmpty()),
        onBack = closePlaylistSearch,
    )
    BackHandler(
        enabled = (page == "settings" || componentCatalog) && (settingsSearchExpanded || settingsSearchQuery.isNotEmpty()),
        onBack = closeSettingsSearch,
    )
    val playlistToolbarBottomPadding = model.settings.value.navigationOffsetDp.coerceAtLeast(0).dp +
        if (model.current != null) {
            PlayerNavigationGeometry.miniHeight + PlayerNavigationGeometry.bottomSpacing + 14.dp
        } else {
            0.dp
        }
    val cloudUploadAction = if (playlistPage && effectiveCollection != null && selectCloudUploadFiles != null &&
        model.cloudEnabled && model.account != null && model.neteaseCloudUploadProgress == null
    ) {
        ToolbarAction(MiuixIcons.Symbol.UploadCloud.toImageVector(), tr("netease_cloud_upload", "上传到音乐云盘")) {
            selectCloudUploadFiles.launch(arrayOf("audio/*"))
        }
    } else null
    AppPage(title, back, showLargeTitle = page != "about" && page != "collection" && (!catalog || page in setOf("artistSongs", "artistAlbums", "artistSingles")),
        actions = {
            if (page == "cloud_report") {
                MochiToolbarIconButton(MiuixIcons.Symbol.Refresh.toImageVector(), tr("refresh", "刷新")) { reportRefreshNonce++ }
            } else if (page == "cloud_charts") {
                MochiToolbarIconButton(MiuixIcons.Symbol.Refresh.toImageVector(), tr("refresh", "刷新")) { model.refreshCloudCharts(force = true) }
            } else if (page == "qq_charts") {
                MochiToolbarIconButton(MiuixIcons.Symbol.Refresh.toImageVector(), tr("refresh", "刷新")) { model.refreshQqCharts(force = true) }
            } else if (page == "cloud_purchased") {
                MochiToolbarIconButton(MiuixIcons.Symbol.Refresh.toImageVector(), tr("refresh", "刷新")) { model.refreshCloudPurchased(force = true) }
            } else if (page == "qq_purchased") {
                MochiToolbarIconButton(MiuixIcons.Symbol.Refresh.toImageVector(), tr("refresh", "刷新")) { model.refreshQq() }
            } else if (playlistPage && effectiveCollection != null) {
                PlaylistToolbarMenu(
                    model = model,
                    isLocalUserPlaylist = isLocalUserPlaylist,
                    cloud = playlistCloud,
                    isDailyCollection = isDailyCollection,
                    sortOrder = playlistSortOrder,
                    companion = cloudUploadAction,
                    onAddSongs = { playlistAddSongs = true },
                    onRename = {
                        playlistRenameText = localPlaylist?.name.orEmpty()
                        playlistRenameOpen = true
                    },
                    onChangeCover = { playlistCoverSheet = true },
                    onDeletePlaylist = { playlistDeleteConfirm = true },
                    onEnterMultiSelect = {
                        playlistSelectionMode = true
                        playlistSelectedKeys = emptySet()
                    },
                    onSelectSort = { sort ->
                        model.setPlaylistSortOrder(effectiveCollection.key, sort)
                    },
                )
            }
        },
        toolbarActionsInset = if (cloudUploadAction != null) MochiToolbarGroupTitleInset else 64.dp,
        floatingToolbarPosition = ToolbarPosition.BottomCenter,
        floatingToolbar = {
            if (playlistPage && effectiveCollection != null) {
                // 下载能力按“这首歌能不能拿到音频”判定，不按歌单来源判定。
                // 波点歌走 AudioSourceRouter 的 PROVIDER_BODIAN，本来就能解析出地址，之前只是被 netease 条件挡掉了。
                val showDownload = playlistCloud?.playlist?.provider != PROVIDER_QQ &&
                    (playlistCloud != null || playlistDisplayedTracks.any { it.cloud })
                val downloadEnabled = selectedPlaylistSongs.any { it.cloud }
                val showDelete = isLocalUserPlaylist || isOwnedCloudPlaylist || isBodianPlaylistPage
                SongMultiSelectFloatingToolbar(
                    visible = playlistSelectionMode,
                    hasTracks = playlistDisplayedTracks.isNotEmpty(),
                    selectedCount = selectedPlaylistSongs.size,
                    showDownload = showDownload,
                    downloadEnabled = downloadEnabled,
                    showDelete = showDelete,
                    busy = playlistDeleting,
                    bottomPadding = playlistToolbarBottomPadding,
                    onSelectAll = {
                        val allKeys = playlistDisplayedTracks.mapTo(linkedSetOf()) { it.key }
                        val allSelected = allKeys.isNotEmpty() && allKeys.all { it in playlistSelectedKeys }
                        playlistSelectedKeys = if (allSelected) emptySet() else allKeys
                    },
                    onDownload = {
                        playlistDownloadSheetMounted = true
                        playlistDownloadSheetOpen = true
                    },
                    onDelete = { playlistConfirmDelete = true },
                    onAddToPlaylist = {
                        playlistAddSheetMounted = true
                        playlistAddSheetOpen = true
                    },
                    onClose = closePlaylistSelection,
                    onUpload = if (model.showLocalCloudUpload && playlistDisplayedTracks.any { !it.cloud }) ({
                        if (model.uploadLocalSongsToNetease(selectedPlaylistSongs)) closePlaylistSelection()
                    }) else null,
                    uploadEnabled = selectedPlaylistSongs.any { !it.cloud } && model.neteaseCloudUploadProgress == null,
                )
            }
        },
        header = {
            when (page) {
                "settings", "interface_elements", "icon_catalog" -> PlaylistHeaderSearchBar(
                    query = settingsSearchQuery,
                    expanded = settingsSearchExpanded,
                    onQueryChange = { settingsSearchQuery = it },
                    onExpandedChange = { expanded ->
                        settingsSearchExpanded = expanded
                        if (!expanded) settingsSearchQuery = ""
                    },
                    onSearch = { keyboard?.hide() },
                    placeholder = when (page) {
                        "interface_elements" -> tr("interface_elements_search", "搜索界面元素")
                        "icon_catalog" -> tr("icon_catalog_search", "搜索图标名称")
                        else -> tr("settings_search_hint", "搜索设置项")
                    },
                )
                "effect_library" -> SoftGlassHeaderTabs(listOf(tr("builtin_presets", "内置预设"), tr("user_presets", "用户预设")), presetTab) { presetTab = it }
                "floating_lyrics_material" -> SoftGlassHeaderTabs(
                    listOf(
                        tr("floating_lyrics_material_solid", "纯色"),
                        tr("floating_lyrics_material_blur", "模糊"),
                    ),
                    floatingLyricsMaterialTab.coerceIn(0, btm.m.auraplayer.data.FloatingLyricsBackgroundMaterial.entries.lastIndex),
                ) { floatingLyricsMaterialTab = it }
                "cloud_settings", "cloud_settings#4" -> SoftGlassHeaderTabs(
                    listOf(
                        tr("cloud_tab_general", "通用"), tr("netease", "网易云音乐"),
                        tr("qq_music", "QQ音乐"), tr("bodian_music", "波点音乐"),
                        tr("lx_sources", "私有音源"),
                    ),
                    cloudTab,
                ) { cloudTab = it }
                "desktop_widget_settings" -> SoftGlassHeaderTabs(
                    tabs = listOf("2 × 1", "2 × 2", "4 × 1", "4 × 2", "4 × 3", "4 × 4"),
                    selected = widgetTierTab,
                    scrollable = true,
                ) { widgetTierTab = it }
                "cloud_report" -> SoftGlassHeaderTabs(
                    listOf(tr("report_day", "日"), tr("report_week", "周"), tr("report_month", "月"), tr("report_year", "年")),
                    reportTab,
                ) { reportTab = it }
                "cloud_purchased" -> SoftGlassHeaderTabs(
                    listOf(tr("purchased_albums", "数字专辑"), tr("purchased_songs", "已购单曲")),
                    purchasedTab,
                ) { purchasedTab = it }
                "qq_purchased" -> SoftGlassHeaderTabs(
                    listOf(tr("purchased_albums", "数字专辑"), tr("purchased_songs", "已购单曲")),
                    qqPurchasedTab,
                ) { qqPurchasedTab = it }
                "cloud_charts" -> SoftGlassHeaderTabs(
                    tabs = listOf(
                        tr("charts_tab_all", "全部"),
                        tr("charts_group_featured", "精选榜"),
                        tr("charts_group_genre", "曲风榜"),
                        tr("charts_group_global", "全球榜"),
                        tr("charts_group_language", "语种榜"),
                    ),
                    selected = chartsTab,
                    scrollable = true,
                ) { chartsTab = it }
                "qq_charts" -> SoftGlassHeaderTabs(
                    tabs = listOf(tr("charts_tab_all", "全部")) + model.qqCharts.map { qqChartGroupTitle(it.title) },
                    selected = qqChartsTab.coerceAtMost(model.qqCharts.size),
                    scrollable = true,
                ) { qqChartsTab = it }
                "collection" -> if (playlistSearchSupported) {
                    Column(Modifier.fillMaxWidth()) {
                        if (destination?.cloud?.source == "rank") {
                            SoftGlassHeaderTabs(
                                listOf(tr("rank_week", "最近一周"), tr("rank_all", "所有时间")),
                                if (model.listeningRankWeek) 0 else 1,
                                onSelected = { model.changeListeningRankPeriod(it == 0) },
                            )
                        }
                        PlaylistHeaderSearchBar(
                            query = playlistSearchQuery,
                            expanded = playlistSearchExpanded,
                            onQueryChange = { playlistSearchQuery = it },
                            onExpandedChange = { expanded ->
                                playlistSearchExpanded = expanded
                                if (!expanded) playlistSearchQuery = ""
                            },
                            onSearch = { keyboard?.hide() },
                        )
                    }
                }
            }
        },
        useLegacyTopBarBackdrop = page == "about",
        topBarTint = catalogTopBarTint ?: playlistHeroTheme?.topBarTint,
        overlay = {
            if (playlistPage && effectiveCollection != null) {
                val backdrop = LocalDialogBackdrop.current
                // 本地歌单改名：只改显示名，歌单 id 与歌曲列表不动。
                AuraInputSheet(
                    show = playlistRenameOpen && localPlaylist != null,
                    title = tr("rename_playlist", "编辑名称"),
                    onDismissRequest = { playlistRenameOpen = false },
                    onConfirm = {
                        localPlaylist?.let { model.renameLocalPlaylist(it.id, playlistRenameText) }
                        playlistRenameOpen = false
                    },
                    confirmEnabled = playlistRenameText.isNotBlank(),
                    confirmLabel = tr("save", "保存"),
                ) {
                    MochiFormField(
                        playlistRenameText,
                        { playlistRenameText = it },
                        label = tr("playlist_name", "歌单名称"),
                        singleLine = true,
                    )
                }
                // 换封面先选来源：直接跳相册会让已经设过封面的歌单无法退回默认封面。
                AuraActionSheet(
                    show = playlistCoverSheet && localPlaylist != null,
                    onDismissRequest = { playlistCoverSheet = false },
                    onDismissFinished = {
                        if (playlistCoverPickPending) {
                            playlistCoverPickPending = false
                            selectPlaylistCover.launch("image/*")
                        }
                    },
                    title = tr("change_playlist_cover", "更换封面"),
                ) {
                    Preference(tr("choose_from_album", "从相册选择")) {
                        playlistCoverPickPending = true
                        playlistCoverSheet = false
                    }
                    Preference(
                        title = tr("restore_default_cover", "恢复默认封面"),
                        summary = tr("restore_default_cover_summary", "改回自动使用歌单第一首歌曲的封面"),
                        enabled = localPlaylist?.artwork?.isNotBlank() == true,
                    ) {
                        localPlaylist?.let { model.clearLocalPlaylistArtwork(it.id) }
                        playlistCoverSheet = false
                    }
                }
                AuraConfirmationDialog(
                    show = playlistDeleteConfirm && localPlaylist != null,
                    title = tr("delete_playlist", "删除歌单？"),
                    summary = tr("delete_playlist_summary", "只会删除歌单，不会删除音乐文件"),
                    confirmLabel = tr("delete", "删除"),
                    destructive = true,
                    onDismissRequest = { playlistDeleteConfirm = false },
                    onConfirm = {
                        localPlaylist?.let { model.deleteLocalPlaylist(it.id) }
                        playlistDeleteConfirm = false
                        back()
                    },
                )
                BatchDeleteConfirmDialog(
                    show = playlistConfirmDelete && selectedPlaylistSongs.isNotEmpty(),
                    title = tr("batch_remove_from_playlist_title", "从歌单移除选中的 %d 首歌曲？").format(selectedPlaylistSongs.size),
                    summary = if (isLocalUserPlaylist) {
                        tr("batch_remove_local_playlist_summary", "只会从当前歌单移除，不会删除本地音频文件。")
                    } else {
                        tr("batch_remove_cloud_playlist_summary", "确认将选中的歌曲从该云端歌单中移除吗？")
                    },
                    confirmLabel = tr("delete", "删除"),
                    busy = playlistDeleting,
                    onDismiss = { playlistConfirmDelete = false },
                    onConfirm = {
                        if (localPlaylist != null) {
                            model.removeSongsFromLocalPlaylist(localPlaylist.id, selectedPlaylistSongs.mapTo(hashSetOf()) { it.key })
                            playlistConfirmDelete = false
                            closePlaylistSelection()
                        } else if (playlistCloud != null && isBodianPlaylistPage) {
                            playlistDeleting = true
                            model.removeSongsFromBodianPlaylist(playlistCloud.playlist, selectedPlaylistSongs) { success ->
                                playlistDeleting = false
                                if (success) {
                                    playlistConfirmDelete = false
                                    closePlaylistSelection()
                                } else {
                                    Toast.makeText(
                                        detailContext,
                                        tr("playlist_remove_failed", "移除失败，请重试"),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        } else if (playlistCloud != null && isOwnedCloudPlaylist) {
                            playlistDeleting = true
                            model.removeSongsFromCloudPlaylist(playlistCloud.playlist, selectedPlaylistSongs) { success ->
                                playlistDeleting = false
                                if (success) {
                                    playlistConfirmDelete = false
                                    closePlaylistSelection()
                                } else {
                                    Toast.makeText(
                                        detailContext,
                                        tr("playlist_remove_failed", "移除失败，请重试"),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            }
                        }
                    },
                )
                if (playlistDownloadSheetMounted) {
                    BatchDownloadQualitySheet(
                        model = model,
                        songs = selectedPlaylistSongs,
                        show = playlistDownloadSheetOpen,
                        dismiss = { playlistDownloadSheetOpen = false },
                        onDismissFinished = { if (!playlistDownloadSheetOpen) playlistDownloadSheetMounted = false },
                        onStarted = {
                            playlistDownloadSheetOpen = false
                            closePlaylistSelection()
                        },
                        onComplete = { succeeded, failed ->
                            if (succeeded > 0 || failed > 0) {
                                val message = when {
                                    succeeded > 0 && failed == 0 -> tr("batch_download_started", "已开始下载 %d 首歌曲").format(succeeded)
                                    succeeded > 0 && failed > 0 -> tr("batch_download_partial", "已开始下载 %d 首，%d 首失败").format(succeeded, failed)
                                    else -> tr("download_prepare_failed", "下载准备失败，可在下载管理中重试")
                                }
                                Toast.makeText(detailContext, message, Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                }
                if (playlistAddSheetMounted) {
                    BatchPlaylistPickerSheet(
                        model = model,
                        songs = selectedPlaylistSongs,
                        show = playlistAddSheetOpen,
                        dismiss = { playlistAddSheetOpen = false },
                        onDismissFinished = { if (!playlistAddSheetOpen) playlistAddSheetMounted = false },
                        onCompleted = closePlaylistSelection,
                    )
                }
            }
        },
        pageBackground = when {
            page in setOf("albumInfo", "artistInfo") && effectiveCollection != null -> ({ AlbumInfoBackground(effectiveCollection, Modifier.matchParentSize()) })
            catalog && page !in setOf("artistSongs", "artistAlbums", "artistSingles") -> ({
                CatalogBackground(
                    collection = effectiveCollection,
                    modifier = Modifier.matchParentSize(),
                    nowPlayingConfig = nowPlayingConfig,
                    immersiveAlbum = immersiveAlbumCatalog,
                )
            })
            playlistHeroTheme != null -> ({
                Box(Modifier.matchParentSize().background(playlistHeroTheme.surfaceColor))
            })
            page == "about" -> ({ AboutMaterialBackground(Modifier.matchParentSize(), model.settings.value.dynamicColorEnabled) })
            else -> null
        }) { padding, _ ->
        val chromeSpace = if (model.current != null && page !in CHROME_HIDDEN_ROUTES) {
            104 + model.settings.value.navigationOffsetDp.coerceAtLeast(0)
        } else 28
        val contentPadding = auraContentPadding(padding, chromeSpace)
        when (page) {
            "settings" -> SettingsPage(
                model = model,
                padding = contentPadding,
                open = open,
                searchQuery = settingsSearchQuery,
                searchExpanded = settingsSearchExpanded,
                onDismissSearch = closeSettingsSearch,
            )
            "appearance_settings" -> AppearanceSettingsPage(model, contentPadding, open)
            "hdr_cover_database" -> HdrCoverDatabasePage(model, contentPadding)
            "cloud_settings", "cloud_settings#4" -> {
                LaunchedEffect(page) {
                    if (page == "cloud_settings#4") cloudTab = 4
                }
                val highlightController = LocalSettingsHighlight.current
                val highlightTarget = highlightController?.current
                LaunchedEffect(highlightTarget?.nonce) {
                    when (highlightTarget?.targetId) {
                        "cloud_netease_account" -> {
                            cloudTab = 1
                            highlightController.consume(highlightTarget.nonce)
                        }
                        "cloud_qq_account" -> {
                            cloudTab = 2
                            highlightController.consume(highlightTarget.nonce)
                        }
                    }
                }
                CloudSettingsPage(model, contentPadding, cloudTab, open) { cloudTab = it }
            }
            "local_settings" -> LocalSettingsPage(model, contentPadding)
            "search_settings" -> SearchSettingsPage(model, contentPadding)
            "home_sidebar_settings" -> HomeSidebarSettingsPage(model, contentPadding)
            "desktop_widget_settings" -> DesktopWidgetSettingsPage(model, contentPadding, widgetTierTab)
            "theme" -> ThemePage(model, contentPadding)
            "navigation_material" -> NavigationMaterialPage(model, contentPadding)
            "global_material" -> GlobalMaterialPage(model, contentPadding)
            "login" -> LoginPage(model, contentPadding, open)
            "qq_login" -> QqMusicPage(model, contentPadding, open)
            "home_order" -> HomeOrderPage(
                model = model,
                target = if (route.substringAfter(':') == "qq") btm.m.auraplayer.data.HomeSectionTarget.QQ else btm.m.auraplayer.data.HomeSectionTarget.NETEASE,
                padding = contentPadding,
            )
            "switch_user" -> SwitchUserPage(model, contentPadding)
            "qq_switch_user" -> SwitchUserPage(model, contentPadding, isQq = true)
            "cloud_recommended" -> CloudRecommendedPage(model, contentPadding)
            "cloud_charts" -> CloudChartsPage(model, contentPadding, chartsTab)
            "qq_charts" -> CloudChartsPage(model, contentPadding, qqChartsTab, isQq = true)
            "cloud_follows" -> CloudFollowsPage(model, contentPadding)
            "cloud_report" -> NeteaseListenReportPage(model, contentPadding, reportTab, reportRefreshNonce) { open("login") }
            "cloud_purchased" -> CloudPurchasedPage(model, contentPadding, purchasedTab, isQq = false)
            "qq_purchased" -> CloudPurchasedPage(model, contentPadding, qqPurchasedTab, isQq = true)
            "downloads" -> DownloadedMusicPage(model, contentPadding)
            "download_manager" -> DownloadManagerPage(model, contentPadding)
            "download_settings" -> DownloadSettingsPage(model, contentPadding)
            "audio_effects" -> AudioEffectsPage(contentPadding, isActive, open)
            "effect_library" -> PresetLibraryPage(contentPadding, presetTab, open)
            "effect_custom" -> CustomEffectsPage(contentPadding)
            "audio_settings" -> AudioPreferencesPage(model, contentPadding, open)
            "blocked_songs" -> BlockedSongsPage(model, contentPadding)
            "aura_sing" -> AuraSingPage(contentPadding, isActive, open)
            "aura_sing_downloads" -> AuraSingDownloadsPage(contentPadding)
            "aura_sing_cache" -> AuraSingCachePage(contentPadding)
            "effect_online" -> Box(Modifier.fillMaxSize().padding(contentPadding))
            "artist_album_settings" -> ArtistAlbumSettingsPage(contentPadding)
            "llm_translation" -> LlmTranslationSettingsPage(model, contentPadding, open)
            "llm_auto_language_rules" -> LlmAutoLanguageRulesPage(contentPadding)
            "song_credits" -> route.substringAfter(':').toLongOrNull()?.let { songId ->
                SongCreditsPage(songId, model, contentPadding)
            }
            "now_playing_settings" -> NowPlayingSettingsPage(contentPadding, open)
            "lyrics_settings" -> LyricsSettingsPage(contentPadding, open, model.lyricReaderPreferences)
            "floating_lyrics" -> FloatingLyricsSettingsPage(contentPadding, open)
            "island_lyrics" -> HyperIslandLyricsSettingsPage(contentPadding)
            "floating_lyrics_material" -> FloatingLyricsMaterialPage(
                model = model,
                padding = contentPadding,
                material = btm.m.auraplayer.data.FloatingLyricsBackgroundMaterial.entries[
                    floatingLyricsMaterialTab.coerceIn(
                        0,
                        btm.m.auraplayer.data.FloatingLyricsBackgroundMaterial.entries.lastIndex,
                    ),
                ],
            )
            "spatial_cover_downloads" -> SpatialCoverDownloadsPage(contentPadding)
            "spatial_cover_cache" -> SpatialCoverCachePage(contentPadding, open)
            "cutout_ring" -> CutoutRingSettingsPage(contentPadding)
            "rear_screen" -> RearScreenSettingsPage(contentPadding)
            "about" -> AboutPage(model, contentPadding, open, onEnterOobe)
            "other_settings" -> OtherSettingsPage(model, contentPadding, open)
            "interface_elements" -> InterfaceElementsPage(contentPadding, settingsSearchQuery)
            "icon_catalog" -> IconCatalogPage(contentPadding, settingsSearchQuery)
            "performance_monitor" -> PerformanceMonitorPage(model, contentPadding)
            "software_update" -> SoftwareUpdatePage(contentPadding, open)
            "update_log" -> UpdateLogPage(contentPadding)
            "donate" -> DonatePage(contentPadding)
            "localPlaylists" -> LocalPlaylistsPage(model, contentPadding)
            "albums" -> AlbumsArtistsPage(model, contentPadding, 0)
            "artists" -> AlbumsArtistsPage(model, contentPadding, 1)
            "collection" -> if (effectiveCollection != null && destination != null) {
                if (catalog) CatalogDetailPage(
                    model = model,
                    padding = contentPadding,
                    collection = effectiveCollection,
                    cloud = destination.cloud,
                    destinationId = destination.id,
                    open = open,
                    nowPlayingConfig = nowPlayingConfig,
                    motionVideoPath = catalogMotionPath,
                    artistLogoUrl = artistCatalogMedia.logoUrl,
                    artistMotionVideoPath = artistCatalogMedia.motionVideoPath,
                    appleMusicRecordLabel = catalogAlbumRecordLabel,
                )
                else CollectionPage(
                    model = model,
                    padding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
                    collection = playlistCollection ?: effectiveCollection,
                    cloud = destination.cloud,
                    searchQuery = playlistSearchQuery,
                    searchExpanded = playlistSearchExpanded,
                    immersiveTopPadding = padding.calculateTopPadding(),
                    bannerTheme = playlistHeroTheme,
                    addToPlaylist = playlistAddSongs,
                    onDismissAddToPlaylist = { playlistAddSongs = false },
                    sortOrder = playlistSortOrder,
                    selectionMode = playlistSelectionMode,
                    selectedKeys = playlistSelectedKeys,
                    onEnterSelection = { song ->
                        playlistSelectionMode = true
                        playlistSelectedKeys = playlistSelectedKeys + song.key
                    },
                    onToggleSelect = { song ->
                        playlistSelectedKeys = if (song.key in playlistSelectedKeys) {
                            playlistSelectedKeys - song.key
                        } else {
                            playlistSelectedKeys + song.key
                        }
                    },
                    onResetSortToDefault = {
                        model.setPlaylistSortOrder(effectiveCollection.key, SongSort.DEFAULT)
                    },
                )
            }
            "artistSongs", "artistAlbums", "artistSingles" -> if (collection != null && albumInfoDestination != null) {
                ArtistContentsPage(
                    model = model,
                    padding = contentPadding,
                    collection = collection,
                    cloud = albumInfoDestination.cloud,
                    mode = when (page) {
                        "artistAlbums" -> ArtistContentMode.ALBUMS
                        "artistSingles" -> ArtistContentMode.SINGLES_EPS
                        else -> ArtistContentMode.SONGS
                    },
                )
            }
            "albumInfo" -> if (collection != null && albumInfoDestination != null) AlbumInfoPage(model, contentPadding, collection, albumInfoDestination.cloud, catalogAlbumRecordLabel, catalogMotionPath)
            "artistInfo" -> if (effectiveCollection != null && albumInfoDestination != null) ArtistInfoPage(contentPadding, effectiveCollection, albumInfoDestination.cloud, artistCatalogMedia.motionVideoPath)
            "directory" -> DirectoryPage(model, contentPadding)
            "license", "agreement", "privacy", "disclaimer", "opensource" -> LegalPage(page, contentPadding)
            else -> EmptyState(tr("settings_page_unavailable", "此设置页面不可用"))
        }
    }
}

internal fun shouldHideStatusBar(
    mode: btm.m.auraplayer.playback.StatusBarHideMode,
    playerCoveringBars: Boolean,
    isLandscape: Boolean,
): Boolean = when (mode) {
    btm.m.auraplayer.playback.StatusBarHideMode.NEVER -> false
    btm.m.auraplayer.playback.StatusBarHideMode.ALWAYS -> true
    btm.m.auraplayer.playback.StatusBarHideMode.NOW_PLAYING_ONLY -> playerCoveringBars
    btm.m.auraplayer.playback.StatusBarHideMode.LANDSCAPE_ONLY -> isLandscape
}

private const val MUSIC_SEARCH_ROUTE = "music_search"

private val CHROME_HIDDEN_ROUTES = setOf(MUSIC_SEARCH_ROUTE, "navigation_material", "global_material", "floating_lyrics_material", "lyricShare", "about", "spatial_cover_preview")

internal fun shouldHideBottomChrome(pages: List<String>, closingIndex: Int): Boolean {
    val topIndex = pages.lastIndex
    if (topIndex < 0) return false
    val routeKey = { r: String -> r.substringBefore(':') }
    val topHidesChrome = routeKey(pages[topIndex]) in CHROME_HIDDEN_ROUTES && closingIndex != topIndex
    val revealingHiddenUnderlay = topIndex >= 1 && closingIndex == topIndex && routeKey(pages[topIndex - 1]) in CHROME_HIDDEN_ROUTES
    return topHidesChrome || revealingHiddenUnderlay
}

/** Original HyperChanger BottomBar geometry and search-exit animation. */
internal fun bottomNavigationTabLabel(tab: BottomNavigationTab): String = when (tab) {
    BottomNavigationTab.HOME -> tr("home", "首页")
    BottomNavigationTab.CLOUD -> tr("cloud", "云端")
    BottomNavigationTab.LOCAL -> tr("local", "本地")
}

@Composable
internal fun AuraBottomBar(selected: MutableIntState, model: AuraViewModel, backdrop: com.kyant.backdrop.Backdrop,
    modifier: Modifier, secondaryProgress: Float,
    onSearch: () -> Unit,
    navigationStyle: String = model.settings.value.navigation, searchExitProgress: Float = 0f,
    searchChromeVisibility: (() -> Float)? = null,
    searchEntry: SeamlessEntry? = null,
    hideSearchDetailsChrome: Boolean = false,
    onSearchButtonPositioned: ((Rect) -> Unit)? = null,
    miuixBackdrop: MiuixBackdrop? = null,
    tabs: List<BottomNavigationTab> = model.settings.value.visibleBottomNavigationTabs()) {
    val settings = model.settings.value
    val liquid = navigationStyle == "liquid_glass"
    val hyperGlass = navigationStyle == NavigationStyle.HYPER_OS.preferenceValue
    val view = LocalView.current
    val navInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val barHeight = btm.m.auraplayer.ui.player.PlayerNavigationGeometry.barHeight
    val tabIds = tabs.map { it.ordinal }
    val labels = tabs.map { bottomNavigationTabLabel(it) }
    fun navProgress(): Float {
        if (hideSearchDetailsChrome) return 1f
        val searchNavExit = searchChromeVisibility?.let { 1f - it() } ?: searchExitProgress
        return maxOf(searchNavExit, secondaryProgress)
    }
    val onSelect: (Int) -> Unit = { index ->
        if (searchChromeVisibility == null && navProgress() < .01f) selected.intValue = tabIds[index]
    }
    val navSelected = remember { mutableIntStateOf(0) }
    navSelected.intValue = tabIds.indexOf(selected.intValue).coerceAtLeast(0)
    BoxWithConstraints(Modifier.offset(y = -settings.navigationOffsetDp.dp).then(modifier).fillMaxWidth().height(100.dp + navInset)) {
        val buttonSize = barHeight
        val gap = btm.m.auraplayer.ui.player.PlayerNavigationGeometry.searchGap
        // Reserve the same outer insets and gap as the original; measure the real pill width.
        val externalButtons = buttonSize + gap
        val barWidth = btm.m.auraplayer.ui.player.PlayerNavigationGeometry.bodyWidth(maxWidth)
        val shift = -externalButtons / 2
        val right = maxWidth / 2 + barWidth / 2 + shift
        val centerY = maxHeight - navInset - (8f * .82f).dp - barHeight / 2
        val widthFactor = if (liquid) barWidth.value / ((maxWidth.value - 28f) * .53f * .82f * 1.10f)
            else barWidth.value / (maxWidth.value * .53f * .82f)
        val heightFactor = if (liquid) barHeight.value / 64f else .95f
        val dimensions = NavigationScaleSettings.Settings(widthEnabled = true, widthHundredths = ((widthFactor - 1f) * 10000f).roundToInt(),
            heightEnabled = true, heightHundredths = ((heightFactor - 1f) * 10000f).roundToInt())
        val accent by animateColorAsState(MiuixTheme.colorScheme.primary, tween(420, easing = FastOutSlowInEasing))
        Box(Modifier.fillMaxSize().graphicsLayer {
            val exit = navProgress()
            translationX = shift.toPx()
            val exitDistance = if (searchChromeVisibility == null) barHeight + navInset + 24.dp else 32.dp
            translationY = exit * exitDistance.toPx() + if (liquid) .44.dp.toPx() else 0f
            alpha = 1f - exit
            clip = exit > 0f && exit < .999f
            val radius = (exit * 10f).dp.toPx()
            renderEffect = if (clip) BlurEffect(radius, radius, TileMode.Clamp) else null
        }.drawWithContent {
            if (navProgress() < .999f) drawContent()
        }) {
            key(tabIds) {
                if (hyperGlass) {
                    HyperOsGlassNavigation(
                        tabIds = tabIds,
                        labels = labels,
                        selectedIndex = navSelected.intValue,
                        labelMode = LabelMode.fromPreference(settings.labels),
                        height = barHeight,
                        backdrop = miuixBackdrop,
                        accent = accent,
                        modifier = Modifier.align(Alignment.BottomCenter)
                            .padding(bottom = navInset + PlayerNavigationGeometry.bottomSpacing)
                            .width(barWidth),
                        onSelect = onSelect,
                    )
                } else {
                    CustomNavigation(view, tabs = labels.mapIndexed { index, label ->
                        HostTab(label, "aura.${tabIds[index]}") { onSelect(index) }
                    }, selectedIndex = navSelected, blurRadius = if (liquid) 3 else 18, labelMode = settings.labels,
                        navigationStyle = navigationStyle, advancedMaterial = LocalAdvancedMaterialEnabled.current, colorMode = settings.theme,
                        accentColorOverride = accent, material = rememberModuleNavigationMaterial(navigationStyle),
                        dimensionScale = dimensions, liquidBottomSpacingDp = 7, onHostPreDraw = {}, backdropOverride = backdrop,
                        mochiTabsEnabled = secondaryProgress < .01f,
                        tabIconContent = { index, color -> AuraTabIcon(tabIds.getOrElse(index) { index }, color) })
                }
            }
        }
        var buttonBounds by remember { mutableStateOf<Rect?>(null) }
        Box(
            Modifier.offset(right + gap, centerY - buttonSize / 2).requiredSize(buttonSize)
                .onGloballyPositioned {
                    val bounds = it.boundsInWindow(clipBounds = false)
                    buttonBounds = bounds
                    onSearchButtonPositioned?.invoke(bounds)
                },
        ) {
            val expansion = searchEntry?.progress?.value?.coerceIn(0f, 1f) ?: 0f
            if (!hideSearchDetailsChrome && expansion < SEARCH_BUTTON_MATERIAL_END) {
                val screenCorner = rememberBottomScreenCornerRadius(0.dp)
                val radius = playerMorphCornerRadius(expansion, buttonSize / 2, screenCorner)
                // Keep the button's anchor at dock size while the surface grows beyond it.
                val morph = if (searchEntry != null) Modifier.layout { measurable, constraints ->
                    val bounds = searchEntry.searchMorphBounds(expansion)
                    val anchor = buttonBounds ?: searchEntry.initialBounds
                    val width = bounds.width.roundToInt().coerceAtLeast(1)
                    val height = bounds.height.roundToInt().coerceAtLeast(1)
                    val surface = measurable.measure(Constraints.fixed(width, height))
                    layout(constraints.maxWidth, constraints.maxHeight) {
                        surface.place((bounds.left - anchor.left).roundToInt(), (bounds.top - anchor.top).roundToInt())
                    }
                } else Modifier
                SearchEntrySurface(
                    backdrop, miuixBackdrop, navigationStyle, radius, expansion,
                    modifier = Modifier.matchParentSize().graphicsLayer {
                        val exit = if (searchEntry == null) searchExitProgress else 0f
                        alpha = 1f - exit
                        translationY = exit * (barHeight + navInset + 24.dp).toPx()
                        val blur = exit * 10.dp.toPx()
                        renderEffect = if (blur > .01f) BlurEffect(blur, blur, TileMode.Clamp) else null
                    }.then(morph),
                    onClick = onSearch.takeIf { searchEntry == null && searchExitProgress < .01f },
                )
            }
        }
    }
}
