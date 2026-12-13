// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.ArchiveAlbumStat
import btm.m.auraplayer.data.ArchivePeriod
import btm.m.auraplayer.data.ArchiveSongStat
import btm.m.auraplayer.data.ListenTimeSlot
import btm.m.auraplayer.data.ListeningArchiveSnapshot
import btm.m.auraplayer.data.ListeningProfileAggregator
import btm.m.auraplayer.data.ListeningSource
import coil3.compose.AsyncImage
import com.kyant.backdrop.Backdrop
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop as MiuixBackdrop
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.layerBackdrop as miuixLayerBackdrop
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberMiuixLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AiScan
import top.yukonga.miuix.kmp.icon.symbol.Album1
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val SidebarMenuIcon: ImageVector by lazy {
    ImageVector.Builder("AuraSidebarMenu", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(4f, 6.25f)
            horizontalLineTo(20f)
            curveTo(20.55f, 6.25f, 21f, 6.7f, 21f, 7.25f)
            curveTo(21f, 7.8f, 20.55f, 8.25f, 20f, 8.25f)
            horizontalLineTo(4f)
            curveTo(3.45f, 8.25f, 3f, 7.8f, 3f, 7.25f)
            curveTo(3f, 6.7f, 3.45f, 6.25f, 4f, 6.25f)
            close()

            moveTo(4f, 11.25f)
            horizontalLineTo(15.5f)
            curveTo(16.05f, 11.25f, 16.5f, 11.7f, 16.5f, 12.25f)
            curveTo(16.5f, 12.8f, 16.05f, 13.25f, 15.5f, 13.25f)
            horizontalLineTo(4f)
            curveTo(3.45f, 13.25f, 3f, 12.8f, 3f, 12.25f)
            curveTo(3f, 11.7f, 3.45f, 11.25f, 4f, 11.25f)
            close()

            moveTo(4f, 16.25f)
            horizontalLineTo(18f)
            curveTo(18.55f, 16.25f, 19f, 16.7f, 19f, 17.25f)
            curveTo(19f, 17.8f, 18.55f, 18.25f, 18f, 18.25f)
            horizontalLineTo(4f)
            curveTo(3.45f, 18.25f, 3f, 17.8f, 3f, 17.25f)
            curveTo(3f, 16.7f, 3.45f, 16.25f, 4f, 16.25f)
            close()
        }
    }.build()
}

private val SidebarPlayIcon: ImageVector by lazy {
    ImageVector.Builder("AuraSidebarPlay", 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            moveTo(8.5f, 6.14f)
            curveTo(8.5f, 5.35f, 9.37f, 4.87f, 10.04f, 5.29f)
            lineTo(18.42f, 10.65f)
            curveTo(19.04f, 11.04f, 19.04f, 11.96f, 18.42f, 12.35f)
            lineTo(10.04f, 17.71f)
            curveTo(9.37f, 18.13f, 8.5f, 17.65f, 8.5f, 16.86f)
            close()
        }
    }.build()
}

@Composable
internal fun HomeListeningSidebarOverlay(
    model: AuraViewModel,
    open: Boolean,
    dragProgress: Float? = null,
    miuixBackdrop: MiuixBackdrop?,
    backdrop: Backdrop? = null,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onProgress: (Float) -> Unit,
) {
    val settings = model.settings.value
    val config = settings.homeSidebar
    val progress = remember { Animatable(0f) }
    var mounted by remember { mutableStateOf(false) }
    var posterSheetOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(open) {
        if (!open) posterSheetOpen = false
    }

    LaunchedEffect(dragProgress) {
        if (dragProgress != null) {
            mounted = true
            progress.snapTo(dragProgress.coerceIn(0f, 1f))
        }
    }

    LaunchedEffect(open, dragProgress == null) {
        if (dragProgress != null) return@LaunchedEffect
        if (open) {
            mounted = true
            progress.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.88f,
                    stiffness = Spring.StiffnessMediumLow,
                ),
            )
        } else if (mounted) {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(280, easing = FastOutSlowInEasing),
            )
            mounted = false
        }
    }

    val effectiveProgress = (dragProgress ?: progress.value).coerceIn(0f, 1f)
    LaunchedEffect(effectiveProgress) {
        onProgress(effectiveProgress)
    }

    PredictiveBackHandler(enabled = open && !posterSheetOpen && settings.predictive) { events ->
        progress.stop()
        val start = progress.value
        try {
            events.collect { event ->
                val bp = event.progress.coerceIn(0f, 1f)
                val maxP = settings.maxBackProgress.coerceIn(0.1f, 1f)
                val damped = (bp * 0.52f * maxP).coerceIn(0f, 0.55f)
                progress.snapTo((start * (1f - damped)).coerceIn(0.35f, 1f))
            }
            onDismiss()
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                if (open) {
                    progress.animateTo(
                        1f,
                        spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
                    )
                }
            }
            throw e
        }
    }
    BackHandler(enabled = open && !posterSheetOpen && !settings.predictive) { onDismiss() }

    if (!mounted && !open && dragProgress == null) return

    val scheme = MiuixTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val advancedMaterial = LocalAdvancedMaterialEnabled.current
    val navMaterial = rememberModuleNavigationMaterial(settings.navigation)
    val density = LocalDensity.current

    var selectedPeriodKey by rememberSaveable(config.defaultPeriod.key) {
        mutableStateOf(config.defaultPeriod.key)
    }
    val selectedPeriod = ArchivePeriod.fromKey(selectedPeriodKey)
    val effectiveSources = remember(config.sources, settings.cloudDisabled) {
        if (settings.cloudDisabled) setOf(ListeningSource.LOCAL)
        else config.sources.ifEmpty { setOf(ListeningSource.LOCAL) }
    }

    val profileRev = model.app.listeningProfileStore.revision
    val neteaseRev = model.app.neteaseListenStore.revision
    val historyRev = model.history.revision
    val allTimeLabel = tr("sidebar_date_all_time", "全部记录")

    var snapshot by remember {
        mutableStateOf(
            ListeningArchiveSnapshot(
                period = selectedPeriod,
                sources = effectiveSources,
                dateLabel = allTimeLabel,
                totalDurationSec = 0L,
                totalPlayCount = 0,
                uniqueTrackCount = 0,
                peakTimeSlot = ListenTimeSlot.NONE,
                heatmapLevels = List(30) { 0 },
                topSongs = emptyList(),
                topAlbums = emptyList(),
            ),
        )
    }

    LaunchedEffect(
        mounted,
        selectedPeriod,
        effectiveSources,
        profileRev,
        neteaseRev,
        historyRev,
        model.songs.size,
        model.account?.userId,
        config.topSongsLimit,
        config.topAlbumsLimit,
        allTimeLabel,
    ) {
        if (!mounted) return@LaunchedEffect
        val userId = model.account?.userId ?: 0L
        val localSongsSnapshot = model.songs
        snapshot = withContext(Dispatchers.IO) {
            ListeningProfileAggregator.aggregate(
                profileRecords = model.app.listeningProfileStore.allRecords(),
                neteaseRecords = model.app.neteaseListenStore.allForUser(userId),
                localSongs = localSongsSnapshot,
                history = model.history,
                period = selectedPeriod,
                sources = effectiveSources,
                topSongsLimit = config.topSongsLimit,
                topAlbumsLimit = config.topAlbumsLimit,
                allTimeLabel = allTimeLabel,
            )
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val drawerWidthDp = (maxWidth * (config.widthPercent / 100f)).coerceIn(272.dp, 420.dp)
        val drawerWidthPx = with(density) { drawerWidthDp.toPx() }.coerceAtLeast(1f)
        val p = effectiveProgress

        // Peeking right-side scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = (if (isDark) 0.42f else 0.22f) * p))
                .pointerInput(open) {
                    detectTapGestures(onTap = { onDismiss() })
                },
        )

        val view = LocalView.current
        val (drawerShape, rightTopEndDp, rightBottomEndDp) = remember(config.followScreenCorner, config.cornerRadiusDp, view, density) {
            val insets = view.rootWindowInsets
            val screenTopLeftPx = insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_LEFT)?.radius?.takeIf { it > 0 }
            val screenBottomLeftPx = insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_LEFT)?.radius?.takeIf { it > 0 }
            val topStartDp = if (screenTopLeftPx != null) with(density) { screenTopLeftPx.toDp() } else 0.dp
            val bottomStartDp = if (screenBottomLeftPx != null) with(density) { screenBottomLeftPx.toDp() } else topStartDp
            if (config.followScreenCorner) {
                val topEndPx = insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_TOP_RIGHT)?.radius
                    ?.takeIf { it > 0 }
                    ?: screenTopLeftPx
                val bottomEndPx = insets?.getRoundedCorner(android.view.RoundedCorner.POSITION_BOTTOM_RIGHT)?.radius
                    ?.takeIf { it > 0 }
                    ?: screenBottomLeftPx
                val topEndDp = if (topEndPx != null) with(density) { topEndPx.toDp() } else 28.dp
                val bottomEndDp = if (bottomEndPx != null) with(density) { bottomEndPx.toDp() } else topEndDp
                Triple(
                    RoundedCornerShape(topStart = topStartDp, bottomStart = bottomStartDp, topEnd = topEndDp, bottomEnd = bottomEndDp),
                    topEndDp,
                    bottomEndDp,
                )
            } else {
                val r = config.cornerRadiusDp.dp
                Triple(
                    RoundedCornerShape(topStart = topStartDp, bottomStart = bottomStartDp, topEnd = r, bottomEnd = r),
                    r,
                    r,
                )
            }
        }
        val drawerBaseColor = if (isDark) scheme.surfaceContainer else scheme.surface
        val drawerBaseAlpha = if (isDark) 0.72f else 0.84f
        val drawerBorderColor = scheme.outline.copy(alpha = if (isDark) 0.24f else 0.14f)
        val useMiuixBlur = advancedMaterial && isRuntimeShaderSupported()
        val baseGlassMaterial = GlassNavigationBarDefaults.material()
        val sidebarGlassMaterial = remember(baseGlassMaterial, navMaterial.blur, config.sidebarBlurOffset) {
            val navScale = (navMaterial.blur / 100f).coerceIn(0.1f, 2.5f)
            val offsetScale = ((100f + config.sidebarBlurOffset * 1.25f) / 100f).coerceIn(0.05f, 2.5f)
            baseGlassMaterial.copy(blurRadius = baseGlassMaterial.blurRadius * navScale * offsetScale)
        }

        // Entire drawer background rendered with MIUIX Blur (no highlight), synced with navigation bar material.
        val drawerGlassModifier = if (useMiuixBlur && miuixBackdrop != null) {
            Modifier.miuixHyperGlassSurface(
                backdrop = miuixBackdrop,
                shape = drawerShape,
                material = sidebarGlassMaterial,
                stroke = null,
                shadow = null,
                fill = drawerBaseColor,
                alpha = navMaterial.alpha(1f),
            )
        } else {
            Modifier
                .clip(drawerShape)
                .background(drawerBaseColor.copy(alpha = if (isDark) 0.96f else 0.98f))
        }

        val rightRimBorderModifier = if (config.showBorder) {
            Modifier.drawWithContent {
                drawContent()
                val strokePx = 1.dp.toPx()
                val halfStroke = strokePx / 2f
                val maxR = minOf(size.width, size.height) / 2f
                val tr = rightTopEndDp.toPx().coerceIn(0f, maxR)
                val br = rightBottomEndDp.toPx().coerceIn(0f, maxR)
                val featherPx = 16.dp.toPx()
                val topStartX = (size.width - tr - featherPx).coerceAtLeast(0f)
                val bottomStartX = (size.width - br - featherPx).coerceAtLeast(0f)
                val rimPath = Path().apply {
                    moveTo(topStartX, halfStroke)
                    lineTo(size.width - tr, halfStroke)
                    if (tr > 0.5f) {
                        arcTo(
                            rect = Rect(
                                left = size.width - tr * 2f + halfStroke,
                                top = halfStroke,
                                right = size.width - halfStroke,
                                bottom = tr * 2f - halfStroke,
                            ),
                            startAngleDegrees = -90f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(size.width - halfStroke, size.height - br)
                    if (br > 0.5f) {
                        arcTo(
                            rect = Rect(
                                left = size.width - br * 2f + halfStroke,
                                top = size.height - br * 2f + halfStroke,
                                right = size.width - halfStroke,
                                bottom = size.height - halfStroke,
                            ),
                            startAngleDegrees = 0f,
                            sweepAngleDegrees = 90f,
                            forceMoveTo = false,
                        )
                    }
                    lineTo(bottomStartX, size.height - halfStroke)
                }
                val gradStart = minOf(topStartX, bottomStartX)
                drawPath(
                    path = rimPath,
                    brush = Brush.horizontalGradient(
                        0f to Color.Transparent,
                        0.45f to drawerBorderColor,
                        1f to drawerBorderColor,
                        startX = gradStart,
                        endX = size.width,
                    ),
                    style = Stroke(width = strokePx),
                )
            }
        } else {
            Modifier
        }

        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .width(drawerWidthDp)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = -drawerWidthPx * (1f - p)
                }
                .clip(drawerShape)
                .then(rightRimBorderModifier)
                .pointerInput(drawerWidthPx) {
                    var dragDelta = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { dragDelta = 0f },
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            dragDelta += amount
                            val next = (progress.value + amount / drawerWidthPx).coerceIn(0f, 1f)
                            scope.launch { progress.snapTo(next) }
                        },
                        onDragEnd = {
                            if (progress.value < 0.72f || dragDelta < -drawerWidthPx * 0.22f) {
                                onDismiss()
                            } else {
                                scope.launch {
                                    progress.animateTo(
                                        1f,
                                        spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
                                    )
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                progress.animateTo(
                                    if (open) 1f else 0f,
                                    spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
                                )
                            }
                        },
                    )
                },
        ) {
            val avatarUri = remember(
                settings.localAvatarPath,
                settings.cloudDisabled,
                model.account?.avatar,
                model.qqAccount?.avatar,
            ) {
                settings.localAvatarPath.ifBlank {
                    if (!settings.cloudDisabled) {
                        model.account?.avatar.orEmpty().ifBlank { model.qqAccount?.avatar.orEmpty() }
                    } else ""
                }
            }
            val displayName = remember(
                settings.localUserName,
                settings.cloudDisabled,
                model.account?.nickname,
                model.qqAccount?.nickname,
            ) {
                settings.localUserName.ifBlank {
                    if (!settings.cloudDisabled) {
                        model.account?.nickname.orEmpty().ifBlank { model.qqAccount?.nickname.orEmpty() }
                    } else ""
                }.ifBlank { "Aura Player" }
            }

            val listState = rememberLazyListState()
            val headerProgressiveBackdrop = rememberMiuixLayerBackdrop {
                drawRect(drawerBaseColor)
                drawContent()
            }
            val periodBackdrop = if (useMiuixBlur) rememberKyantBackdropFromMiuix(headerProgressiveBackdrop) else null
            var pinnedHeaderHeightPx by remember { mutableIntStateOf(0) }
            val pinnedHeaderHeightDp = if (pinnedHeaderHeightPx > 0) {
                with(density) { pinnedHeaderHeightPx.toDp() }
            } else {
                128.dp
            }
            val scrollProgress by remember {
                derivedStateOf {
                    if (listState.firstVisibleItemIndex > 0) 1f
                    else (listState.firstVisibleItemScrollOffset / 72f).coerceIn(0f, 1f)
                }
            }
            val headerBlurProgress by animateFloatAsState(
                targetValue = scrollProgress,
                animationSpec = tween(220, easing = FastOutSlowInEasing),
                label = "sidebarPinnedHeaderBlur",
            )

            // Record BOTH the MIUIX glass drawer background and LazyColumn together into one opaque-backed
            // MIUIX LayerBackdrop so progressiveTextureBlur samples clean opaque pixels with zero alpha artifacts.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .then(
                        if (useMiuixBlur) {
                            Modifier.miuixLayerBackdrop(headerProgressiveBackdrop)
                        } else {
                            Modifier
                        },
                    ),
            ) {
                Box(Modifier.matchParentSize().then(drawerGlassModifier))
                val itemPlacementSpring = spring<androidx.compose.ui.unit.IntOffset>(dampingRatio = 0.86f, stiffness = 280f)
                val itemFadeSpring = spring<Float>(dampingRatio = 0.86f, stiffness = 280f)
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = pinnedHeaderHeightDp + 10.dp,
                        bottom = 24.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (config.showDurationCard) {
                        item(key = "duration_card") {
                            SidebarDurationCard(
                                snapshot = snapshot,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = itemFadeSpring,
                                    placementSpec = itemPlacementSpring,
                                    fadeOutSpec = itemFadeSpring,
                                ),
                            )
                        }
                    }

                    if (config.showHeatmap) {
                        item(key = "heatmap_card") {
                            SidebarHeatmapCard(
                                levels = snapshot.heatmapLevels,
                                modifier = Modifier.animateItem(
                                    fadeInSpec = itemFadeSpring,
                                    placementSpec = itemPlacementSpring,
                                    fadeOutSpec = itemFadeSpring,
                                ),
                            )
                        }
                    }

                    if (config.showTopSongs) {
                        item(key = "top_songs_header") {
                            SidebarSectionHeader(
                                title = tr("sidebar_top_songs", "常听单曲"),
                                modifier = Modifier.animateItem(
                                    fadeInSpec = itemFadeSpring,
                                    placementSpec = itemPlacementSpring,
                                    fadeOutSpec = itemFadeSpring,
                                ),
                            )
                        }
                        if (snapshot.topSongs.isEmpty()) {
                            item(key = "top_songs_empty") {
                                SidebarEmptyHintCard(
                                    text = tr("sidebar_empty_period", "当前时段暂无听歌记录，开始播放后将自动统计"),
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = itemFadeSpring,
                                        placementSpec = itemPlacementSpring,
                                        fadeOutSpec = itemFadeSpring,
                                    ),
                                )
                            }
                        } else {
                            item(key = "top_songs_card") {
                                SidebarTopSongsCard(
                                    songs = snapshot.topSongs,
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = itemFadeSpring,
                                        placementSpec = itemPlacementSpring,
                                        fadeOutSpec = itemFadeSpring,
                                    ),
                                    onPlay = { index ->
                                        model.play(snapshot.topSongs.map { it.song }, start = index)
                                        onDismiss()
                                    },
                                )
                            }
                        }
                    }

                    if (config.showTopAlbums && snapshot.topAlbums.isNotEmpty()) {
                        item(key = "top_albums_header") {
                            SidebarSectionHeader(
                                title = tr("sidebar_top_albums", "常听专辑"),
                                modifier = Modifier.animateItem(
                                    fadeInSpec = itemFadeSpring,
                                    placementSpec = itemPlacementSpring,
                                    fadeOutSpec = itemFadeSpring,
                                ),
                            )
                        }
                        val albumRows = snapshot.topAlbums.chunked(2)
                        itemsIndexed(
                            items = albumRows,
                            key = { idx, _ -> "album_row_$idx" },
                        ) { _, pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .animateItem(
                                        fadeInSpec = itemFadeSpring,
                                        placementSpec = itemPlacementSpring,
                                        fadeOutSpec = itemFadeSpring,
                                    ),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                pair.forEach { album ->
                                    SidebarTopAlbumCard(
                                        stat = album,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            model.openSongAlbum(album.representativeSong)
                                            onDismiss()
                                        },
                                    )
                                }
                                if (pair.size == 1) {
                                    Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    item(key = "nav_inset_spacer") {
                        Spacer(Modifier.windowInsetsPadding(WindowInsets.navigationBars))
                    }
                }
            }

            // The pinned header samples the drawer content as it scrolls underneath.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth(),
            ) {
                if (headerBlurProgress > 0.001f) {
                    if (useMiuixBlur) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(pinnedHeaderHeightDp * 1.22f)
                                .graphicsLayer { alpha = headerBlurProgress }
                                .progressiveTextureBlur(
                                    backdrop = headerProgressiveBackdrop,
                                    shape = RectangleShape,
                                    blurRadius = 6f,
                                    gradient = ProgressiveBlur.Top.copy(startFraction = 0.48f),
                                ),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(pinnedHeaderHeightDp + 10.dp)
                                .graphicsLayer { alpha = headerBlurProgress }
                                .background(
                                    Brush.verticalGradient(
                                        0f to drawerBaseColor.copy(alpha = 0.96f),
                                        0.82f to drawerBaseColor.copy(alpha = 0.90f),
                                        1f to Color.Transparent,
                                    ),
                                ),
                        )
                    }
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { pinnedHeaderHeightPx = it.height }
                        .windowInsetsPadding(WindowInsets.statusBars)
                        .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SidebarHeader(
                        avatarUri = avatarUri,
                        displayName = displayName,
                        onOpenSettings = {
                            onDismiss()
                            onOpenSettings()
                        },
                        onGeneratePoster = { posterSheetOpen = true },
                    )
                    val periods = ArchivePeriod.entries
                    AuraSegmentedControl(
                        tabs = periods.map { archivePeriodLabel(it) },
                        selected = periods.indexOf(selectedPeriod),
                        modifier = Modifier.fillMaxWidth(),
                        backdrop = periodBackdrop,
                        onSelected = { selectedPeriodKey = periods[it].key },
                    )
                }
            }
            HomeSidebarPosterSheet(
                show = posterSheetOpen,
                snapshot = snapshot,
                config = config,
                cloudDisabled = settings.cloudDisabled,
                avatarUri = avatarUri,
                rawDisplayName = displayName,
                onDismiss = { posterSheetOpen = false },
            )
        }
    }
}

@Composable
private fun SidebarHeader(
    avatarUri: String,
    displayName: String,
    onOpenSettings: () -> Unit,
    onGeneratePoster: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val buttonBg = scheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.72f else 0.82f)
    val buttonBorder = scheme.outline.copy(alpha = if (isDark) 0.28f else 0.16f)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(scheme.surfaceContainerHigh)
                .border(1.dp, buttonBorder, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (avatarUri.isNotBlank()) {
                AsyncImage(
                    model = avatarUri,
                    contentDescription = displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Image(
                    imageVector = MiuixIcons.Symbol.Music1.toImageVector(),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    colorFilter = ColorFilter.tint(scheme.primary),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = tr("listening_archive", "听歌档案"),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "$displayName · ${tr("sidebar_subtitle_personal", "个人聆听记录")}",
                fontSize = 12.sp,
                color = scheme.onSurfaceVariantSummary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(buttonBg)
                .border(1.dp, buttonBorder, CircleShape)
                .clickable(onClick = onOpenSettings),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                imageVector = MiuixIcons.Symbol.Settings.toImageVector(),
                contentDescription = tr("home_sidebar", "首页侧边栏"),
                modifier = Modifier.size(17.dp),
                colorFilter = ColorFilter.tint(scheme.onSurface),
            )
        }
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(buttonBg)
                .border(1.dp, buttonBorder, CircleShape)
                .clickable(onClick = onGeneratePoster),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                imageVector = MiuixIcons.Symbol.AiScan.toImageVector(),
                contentDescription = tr("sidebar_generate_poster", "生成海报"),
                modifier = Modifier.size(17.dp),
                colorFilter = ColorFilter.tint(scheme.onSurface),
            )
        }
    }
}

@Composable
private fun SidebarDurationCard(
    snapshot: ListeningArchiveSnapshot,
    modifier: Modifier = Modifier,
) {
    val scheme = MiuixTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val cardBg = scheme.surfaceContainer.copy(alpha = if (isDark) 0.58f else 0.76f)
    val cardBorder = scheme.outline.copy(alpha = if (isDark) 0.24f else 0.14f)

    val morphSpring = spring<Int>(dampingRatio = 0.86f, stiffness = 280f)
    val totalMinutes = (snapshot.totalDurationSec / 60L).toInt().coerceAtLeast(0)
    val animatedMinutes by animateIntAsState(
        targetValue = totalMinutes,
        animationSpec = morphSpring,
        label = "sidebarTotalMinutes",
    )
    val animatedPlays by animateIntAsState(
        targetValue = snapshot.totalPlayCount,
        animationSpec = morphSpring,
        label = "sidebarTotalPlays",
    )
    val animatedTracks by animateIntAsState(
        targetValue = snapshot.uniqueTrackCount,
        animationSpec = morphSpring,
        label = "sidebarUniqueTracks",
    )
    val hours = animatedMinutes / 60
    val mins = animatedMinutes % 60

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(cardBg)
            .border(1.dp, cardBorder, RoundedCornerShape(20.dp))
            .animateContentSize(spring(dampingRatio = 0.86f, stiffness = 280f))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = tr("sidebar_listening_duration", "听歌时长"),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurfaceVariantSummary,
            )
            AnimatedContent(
                targetState = snapshot.dateLabel,
                transitionSpec = {
                    (fadeIn(tween(220)) + slideInVertically(spring(dampingRatio = 0.86f, stiffness = 280f)) { it / 3 }) togetherWith
                        (fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 3 })
                },
                label = "sidebarDateLabel",
            ) { label ->
                Text(
                    text = label,
                    style = TextStyle(
                        fontFamily = FontFamily.Monospace,
                        fontFeatureSettings = "tnum",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = scheme.onSurfaceVariantSummary.copy(alpha = 0.85f),
                    ),
                )
            }
        }

        Row(
            modifier = Modifier.animateContentSize(spring(dampingRatio = 0.86f, stiffness = 280f)),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (hours > 0) {
                Text(
                    text = hours.toString(),
                    style = TextStyle(
                        fontSize = 32.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum",
                        color = scheme.onSurface,
                        lineHeight = 36.sp,
                    ),
                )
                Text(
                    text = tr("sidebar_unit_hours", "小时"),
                    fontSize = 12.sp,
                    color = scheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(bottom = 4.dp),
                )
            }
            Text(
                text = if (hours == 0 && mins == 0 && snapshot.totalDurationSec > 0L) "<1" else mins.toString(),
                style = TextStyle(
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum",
                    color = scheme.onSurface,
                    lineHeight = 36.sp,
                ),
            )
            Text(
                text = tr("sidebar_unit_minutes", "分钟"),
                fontSize = 12.sp,
                color = scheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(scheme.outline.copy(alpha = if (isDark) 0.2f else 0.12f)),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SidebarMetricCell(
                value = animatedPlays.toString(),
                label = tr("sidebar_metric_plays", "播放次数"),
                valueColor = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            SidebarMetricCell(
                value = animatedTracks.toString(),
                label = tr("sidebar_metric_tracks", "收听曲目"),
                valueColor = scheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                AnimatedContent(
                    targetState = timeSlotLabel(snapshot.peakTimeSlot),
                    transitionSpec = {
                        (fadeIn(tween(220)) + slideInVertically(spring(dampingRatio = 0.86f, stiffness = 280f)) { it / 3 }) togetherWith
                            (fadeOut(tween(150)) + slideOutVertically(tween(150)) { -it / 3 })
                    },
                    label = "sidebarPeakSlot",
                ) { slotText ->
                    Text(
                        text = slotText,
                        style = TextStyle(
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFeatureSettings = "tnum",
                            color = scheme.primary,
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = tr("sidebar_metric_peak_slot", "常听时段"),
                    fontSize = 11.5.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SidebarMetricCell(
    value: String,
    label: String,
    valueColor: Color,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = value,
            style = TextStyle(
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFeatureSettings = "tnum",
                color = valueColor,
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = label,
            fontSize = 11.5.sp,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun timeSlotLabel(slot: ListenTimeSlot): String = when (slot) {
    ListenTimeSlot.MORNING -> tr("slot_morning", "清晨")
    ListenTimeSlot.AFTERNOON -> tr("slot_afternoon", "午后")
    ListenTimeSlot.EVENING -> tr("slot_evening", "傍晚")
    ListenTimeSlot.LATE_NIGHT -> tr("slot_late_night", "深夜")
    ListenTimeSlot.NONE -> "—"
}

@Composable
private fun SidebarHeatmapCard(
    levels: List<Int>,
    modifier: Modifier = Modifier,
) {
    val scheme = MiuixTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val cardBg = scheme.surfaceContainer.copy(alpha = if (isDark) 0.58f else 0.76f)
    val cardBorder = scheme.outline.copy(alpha = if (isDark) 0.24f else 0.14f)
    val baseCell = scheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.85f else 0.9f)
    val accent = scheme.primary

    fun levelColor(level: Int): Color = when (level.coerceIn(0, 4)) {
        0 -> baseCell
        1 -> lerp(baseCell, accent, 0.26f)
        2 -> lerp(baseCell, accent, 0.50f)
        3 -> lerp(baseCell, accent, 0.74f)
        else -> accent
    }

    val normalizedCells = remember(levels) {
        if (levels.size >= 30) levels.takeLast(30) else List(30 - levels.size) { 0 } + levels
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(cardBg)
            .border(1.dp, cardBorder, RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = tr("sidebar_heatmap_title", "听歌热力图"),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = tr("sidebar_heatmap_less", "少"),
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariantSummary,
                )
                for (lvl in 1..4) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(levelColor(lvl)),
                    )
                }
                Text(
                    text = tr("sidebar_heatmap_more", "多"),
                    fontSize = 11.sp,
                    color = scheme.onSurfaceVariantSummary,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (row in 0 until 3) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    for (col in 0 until 10) {
                        val level = normalizedCells[row * 10 + col]
                        val cellColor by animateColorAsState(
                            targetValue = levelColor(level),
                            animationSpec = spring(dampingRatio = 0.86f, stiffness = 260f),
                            label = "heatmapCell_${row}_$col",
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(4.dp))
                                .background(cellColor),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SidebarSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        text = title,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = MiuixTheme.colorScheme.onSurface,
        modifier = modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun SidebarEmptyHintCard(
    text: String,
    modifier: Modifier = Modifier,
) {
    val scheme = MiuixTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(scheme.surfaceContainer.copy(alpha = if (isDark) 0.5f else 0.7f))
            .border(1.dp, scheme.outline.copy(alpha = if (isDark) 0.2f else 0.12f), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            fontSize = 12.5.sp,
            color = scheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SidebarTopSongsCard(
    songs: List<ArchiveSongStat>,
    modifier: Modifier = Modifier,
    onPlay: (Int) -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val cardBg = scheme.surfaceContainer.copy(alpha = if (isDark) 0.58f else 0.76f)
    val cardBorder = scheme.outline.copy(alpha = if (isDark) 0.22f else 0.14f)
    val dividerColor = scheme.outline.copy(alpha = if (isDark) 0.18f else 0.11f)
    val playBtnBg = scheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.85f else 0.92f)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(cardBg)
            .border(1.dp, cardBorder, RoundedCornerShape(20.dp))
            .animateContentSize(spring(dampingRatio = 0.86f, stiffness = 280f)),
    ) {
        songs.forEachIndexed { index, stat ->
            AnimatedContent(
                targetState = stat,
                contentKey = { it.song.key },
                transitionSpec = {
                    (fadeIn(tween(240)) + scaleIn(spring(dampingRatio = 0.86f, stiffness = 280f), initialScale = 0.96f)) togetherWith
                        (fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.96f))
                },
                label = "sidebarTopSongRow_$index",
            ) { currentStat ->
                val animatedCount by animateIntAsState(
                    targetValue = currentStat.playCount,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 280f),
                    label = "sidebarSongPlayCount_$index",
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPlay(index) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(scheme.surfaceContainerHigh),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (currentStat.song.artwork.isNotBlank()) {
                            AsyncImage(
                                model = currentStat.song.artwork,
                                contentDescription = currentStat.song.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Image(
                                imageVector = MiuixIcons.Symbol.Music1.toImageVector(),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                colorFilter = ColorFilter.tint(scheme.onSurfaceVariantSummary),
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = currentStat.song.title.ifBlank { tr("unknown_song", "未知歌曲") },
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val countText = tr("sidebar_play_count_times", "%d 次").format(animatedCount)
                        val subtitle = listOfNotNull(
                            currentStat.song.artist.takeIf { it.isNotBlank() },
                            countText,
                        ).joinToString(" · ")
                        Text(
                            text = subtitle,
                            fontSize = 12.sp,
                            color = scheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(playBtnBg)
                            .clickable { onPlay(index) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            imageVector = SidebarPlayIcon,
                            contentDescription = tr("play", "播放"),
                            modifier = Modifier.size(16.dp),
                            colorFilter = ColorFilter.tint(scheme.primary),
                        )
                    }
                }
            }
            if (index < songs.lastIndex) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 66.dp, end = 12.dp)
                        .height(0.8.dp)
                        .background(dividerColor),
                )
            }
        }
    }
}

@Composable
private fun SidebarTopAlbumCard(
    stat: ArchiveAlbumStat,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val cardBg = scheme.surfaceContainer.copy(alpha = if (isDark) 0.58f else 0.76f)
    val cardBorder = scheme.outline.copy(alpha = if (isDark) 0.22f else 0.14f)

    AnimatedContent(
        targetState = stat,
        contentKey = { it.key },
        transitionSpec = {
            (fadeIn(tween(240)) + scaleIn(spring(dampingRatio = 0.86f, stiffness = 280f), initialScale = 0.96f)) togetherWith
                (fadeOut(tween(150)) + scaleOut(tween(150), targetScale = 0.96f))
        },
        modifier = modifier,
        label = "sidebarTopAlbumCard",
    ) { currentStat ->
        val animatedCount by animateIntAsState(
            targetValue = currentStat.playCount,
            animationSpec = spring(dampingRatio = 0.86f, stiffness = 280f),
            label = "sidebarAlbumPlayCount",
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(cardBg)
                .border(1.dp, cardBorder, RoundedCornerShape(16.dp))
                .clickable(onClick = onClick)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center,
            ) {
                if (currentStat.artwork.isNotBlank()) {
                    AsyncImage(
                        model = currentStat.artwork,
                        contentDescription = currentStat.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Image(
                        imageVector = MiuixIcons.Symbol.Album1.toImageVector(),
                        contentDescription = null,
                        modifier = Modifier.size(28.dp),
                        colorFilter = ColorFilter.tint(scheme.onSurfaceVariantSummary),
                    )
                }
            }
            Column {
                Text(
                    text = currentStat.title,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val countText = tr("sidebar_play_count_times", "%d 次").format(animatedCount)
                val subtitle = listOfNotNull(
                    currentStat.artist.takeIf { it.isNotBlank() },
                    countText,
                ).joinToString(" · ")
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    color = scheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
