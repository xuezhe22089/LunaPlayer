package btm.m.auraplayer.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import btm.m.auraplayer.data.Song
import btm.m.auraplayer.data.SongScrollIndex
import btm.m.auraplayer.data.SongSort
import btm.m.auraplayer.data.buildSongScrollIndex
import btm.m.auraplayer.data.songSectionLabel
import btm.m.auraplayer.data.songSectionSubtitle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

private data class FastScrollerPalette(
    val accent: Color,
    val onAccent: Color,
    val thumbIdle: Color,
    val trackRail: Color,
    val trackTick: Color,
    val bubbleSurface: Color,
    val bubbleBorder: Color,
    val bubbleTitle: Color,
    val bubbleSubtitle: Color,
)

@Composable
private fun rememberFastScrollerPalette(): FastScrollerPalette = when (LocalAppUiStyle.current) {
    AppUiStyle.ONE -> {
        val palette = rememberActiveOneUiPalette()
        FastScrollerPalette(
            accent = Color(palette.accentDeep),
            onAccent = Color(palette.onAccent),
            thumbIdle = Color(palette.subText).copy(alpha = 0.44f),
            trackRail = Color(palette.subText).copy(alpha = 0.14f),
            trackTick = Color(palette.subText).copy(alpha = 0.34f),
            bubbleSurface = Color(palette.card),
            bubbleBorder = Color(palette.divider).copy(alpha = 0.65f),
            bubbleTitle = Color(palette.text),
            bubbleSubtitle = Color(palette.subText),
        )
    }
    AppUiStyle.MATERIAL -> {
        val scheme = rememberActiveExpressiveScheme()
        FastScrollerPalette(
            accent = scheme.primary,
            onAccent = scheme.onPrimary,
            thumbIdle = scheme.onSurfaceVariant.copy(alpha = 0.42f),
            trackRail = scheme.outlineVariant.copy(alpha = 0.38f),
            trackTick = scheme.onSurfaceVariant.copy(alpha = 0.36f),
            bubbleSurface = scheme.surfaceContainerHigh,
            bubbleBorder = scheme.outlineVariant.copy(alpha = 0.5f),
            bubbleTitle = scheme.onSurface,
            bubbleSubtitle = scheme.onSurfaceVariant,
        )
    }
    AppUiStyle.HYPER -> {
        val colors = MiuixTheme.colorScheme
        FastScrollerPalette(
            accent = colors.primary,
            onAccent = colors.onPrimary,
            thumbIdle = colors.onSurface.copy(alpha = 0.34f),
            trackRail = colors.onSurface.copy(alpha = 0.10f),
            trackTick = colors.onSurface.copy(alpha = 0.28f),
            bubbleSurface = colors.surfaceContainer,
            bubbleBorder = colors.outline.copy(alpha = 0.24f),
            bubbleTitle = colors.onSurface,
            bubbleSubtitle = colors.onSurfaceVariantSummary,
        )
    }
}

private fun computeScrollProgress(listState: LazyListState): Float {
    val layoutInfo = listState.layoutInfo
    val visibleItems = layoutInfo.visibleItemsInfo
    val totalItems = layoutInfo.totalItemsCount
    if (totalItems <= 0 || visibleItems.isEmpty()) return 0f
    if (!listState.canScrollBackward) return 0f
    if (!listState.canScrollForward) return 1f
    val first = visibleItems.first()
    val avgItemSize = visibleItems.sumOf { it.size }.toFloat() / visibleItems.size.coerceAtLeast(1)
    val firstProgress = first.index + if (first.size > 0) {
        (listState.firstVisibleItemScrollOffset.toFloat() / first.size.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val viewportSize = (layoutInfo.viewportEndOffset - layoutInfo.viewportStartOffset).coerceAtLeast(1)
    val visibleSpan = (viewportSize / avgItemSize.coerceAtLeast(1f)).coerceAtLeast(1f)
    val maxFirstProgress = (totalItems - visibleSpan).coerceAtLeast(1f)
    return (firstProgress / maxFirstProgress).coerceIn(0f, 1f)
}

@Composable
internal fun LocalSongsFastScroller(
    listState: LazyListState,
    songs: List<Song>,
    sortOrder: SongSort,
    columns: Int,
    headerCount: Int,
    currentPlayingKey: String?,
    contentPadding: PaddingValues,
    onDraggingChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    if (songs.isEmpty()) return

    val safeColumns = columns.coerceAtLeast(1)
    val palette = rememberFastScrollerPalette()
    val view = LocalView.current
    val density = LocalDensity.current

    // Build section index off the main thread so entering or resorting never stalls UI frames.
    val scrollIndex by produceState(initialValue = SongScrollIndex.Empty, songs, sortOrder) {
        value = withContext(Dispatchers.Default) { buildSongScrollIndex(songs, sortOrder) }
    }

    val currentSongs by rememberUpdatedState(songs)
    val currentSortOrder by rememberUpdatedState(sortOrder)
    val currentScrollIndex by rememberUpdatedState(scrollIndex)
    val currentColumns by rememberUpdatedState(safeColumns)
    val currentHeaderCount by rememberUpdatedState(headerCount)
    val currentOnDraggingChange by rememberUpdatedState(onDraggingChange)

    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var activeSongIndex by remember { mutableIntStateOf(0) }
    var barVisible by remember { mutableStateOf(false) }
    var bubbleVisible by remember { mutableStateOf(false) }
    var trackHeightPx by remember { mutableFloatStateOf(1f) }

    LaunchedEffect(isDragging) {
        currentOnDraggingChange(isDragging)
    }

    // Pace scrollToItem during rapid drag (~20fps for heavy LazyColumn jumps) while
    // keeping thumb & floating section bubble at full 120fps, and flush immediately on release.
    val scrollRequests = remember { Channel<Int>(Channel.CONFLATED) }
    LaunchedEffect(listState) {
        var lastScrolledItem = -1
        var lastScrollTimeMs = 0L
        for (targetItem in scrollRequests) {
            val now = android.os.SystemClock.uptimeMillis()
            val waitMs = if (isDragging) 48L - (now - lastScrollTimeMs) else 0L
            if (waitMs > 0L) delay(waitMs)
            // Drain any newer target that arrived during the brief pacing window
            val latest = scrollRequests.tryReceive().getOrNull() ?: targetItem
            if (latest != lastScrolledItem) {
                lastScrolledItem = latest
                lastScrollTimeMs = android.os.SystemClock.uptimeMillis()
                listState.scrollToItem(latest)
                withFrameNanos { }
            }
        }
    }

    val isScrollable by remember(listState) {
        derivedStateOf { listState.canScrollForward || listState.canScrollBackward }
    }

    val playingFraction = remember(songs, currentPlayingKey) {
        if (currentPlayingKey.isNullOrEmpty() || songs.size <= 1) null
        else {
            val idx = songs.indexOfFirst { it.key == currentPlayingKey }
            if (idx < 0) null else (idx.toFloat() / (songs.size - 1).toFloat()).coerceIn(0f, 1f)
        }
    }

    val sectionFractions = remember(scrollIndex) {
        if (scrollIndex.sections.size in 2..36) scrollIndex.sections.map { it.fraction } else emptyList()
    }

    // Auto-show on scroll and fade out after brief inactivity
    LaunchedEffect(listState.isScrollInProgress, isDragging, isScrollable) {
        if (!isScrollable) {
            barVisible = false
            return@LaunchedEffect
        }
        if (listState.isScrollInProgress || isDragging) {
            barVisible = true
        } else {
            delay(1400L)
            barVisible = false
        }
    }

    // Keep bubble briefly visible after releasing drag
    LaunchedEffect(isDragging) {
        if (isDragging) {
            bubbleVisible = true
        } else if (bubbleVisible) {
            delay(220L)
            bubbleVisible = false
        }
    }

    val barAlphaState = animateFloatAsState(
        targetValue = if (barVisible || isDragging) 1f else 0f,
        animationSpec = tween(durationMillis = if (barVisible || isDragging) 150 else 280),
        label = "fastScrollBarAlpha",
    )
    val railAlphaState = animateFloatAsState(
        targetValue = if (isDragging) 1f else 0f,
        animationSpec = tween(durationMillis = 160),
        label = "fastScrollRailAlpha",
    )
    val thumbWidthState = animateDpAsState(
        targetValue = if (isDragging) 7.dp else 4.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.8f),
        label = "fastScrollThumbWidth",
    )
    val thumbColorState = animateColorAsState(
        targetValue = if (isDragging) palette.accent else palette.thumbIdle,
        animationSpec = tween(durationMillis = 150),
        label = "fastScrollThumbColor",
    )

    if (!isScrollable) return

    val topInset = contentPadding.calculateTopPadding() + 8.dp
    val bottomInset = contentPadding.calculateBottomPadding() + 8.dp
    val thumbHeightPx = with(density) { 56.dp.toPx() }
    val bubbleHeightPx = with(density) { 52.dp.toPx() }
    val scrollbarDesc = tr("fast_scroll_scrollbar", "快速滚动条")

    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(top = topInset, bottom = bottomInset)
            .onSizeChanged { size ->
                trackHeightPx = size.height.toFloat().coerceAtLeast(1f)
            },
    ) {
        // Floating section preview bubble — offset read deferred to layout phase for zero-recomposition drag
        AnimatedVisibility(
            visible = bubbleVisible,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset {
                    val travel = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
                    val thumbCenter = dragFraction * travel + thumbHeightPx / 2f
                    val top = (thumbCenter - bubbleHeightPx / 2f)
                        .coerceIn(0f, (trackHeightPx - bubbleHeightPx).coerceAtLeast(0f))
                    IntOffset(x = 0, y = top.roundToInt())
                }
                .padding(end = 34.dp),
            enter = fadeIn(tween(110)) + scaleIn(
                animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.8f),
                initialScale = 0.82f,
                transformOrigin = TransformOrigin(1f, 0.5f),
            ),
            exit = fadeOut(tween(150)) + scaleOut(
                animationSpec = tween(140),
                targetScale = 0.86f,
                transformOrigin = TransformOrigin(1f, 0.5f),
            ),
        ) {
            FastScrollSectionBubbleHost(
                songs = songs,
                sortOrder = sortOrder,
                scrollIndex = scrollIndex,
                activeSongIndexProvider = { activeSongIndex },
                palette = palette,
            )
        }

        // Right-edge interactive scrollbar rail & thumb — all scroll progress reads happen in Draw phase
        Canvas(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .width(24.dp)
                .semantics { contentDescription = scrollbarDesc }
                .pointerInput(thumbHeightPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var lastSectionLabel: String? = null

                        var lastTargetItem = -1

                        fun scrubTo(yPx: Float, forceHaptic: Boolean) {
                            val songsList = currentSongs
                            if (songsList.isEmpty()) return
                            val usableTravel = (trackHeightPx - thumbHeightPx).coerceAtLeast(1f)
                            val fraction = ((yPx - thumbHeightPx / 2f) / usableTravel).coerceIn(0f, 1f)
                            dragFraction = fraction
                            val songIdx = (fraction * (songsList.size - 1)).roundToInt()
                                .coerceIn(0, songsList.lastIndex)
                            activeSongIndex = songIdx
                            val idxData = currentScrollIndex
                            val label = if (idxData.labels.size == songsList.size) {
                                idxData.labelAt(songIdx)
                            } else {
                                songSectionLabel(songsList[songIdx], currentSortOrder)
                            }
                            if (forceHaptic || label != lastSectionLabel) {
                                lastSectionLabel = label
                                view.performAuraHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                            }
                            val targetItem = if (fraction <= 0.004f) {
                                0
                            } else {
                                currentHeaderCount + songIdx / currentColumns
                            }
                            lastTargetItem = targetItem
                            scrollRequests.trySend(targetItem)
                        }

                        isDragging = true
                        barVisible = true
                        down.consume()
                        scrubTo(down.position.y, forceHaptic = true)

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            scrubTo(change.position.y, forceHaptic = false)
                        }
                        isDragging = false
                        if (lastTargetItem >= 0) {
                            scrollRequests.trySend(lastTargetItem)
                        }
                    }
                },
        ) {
            val barAlpha = barAlphaState.value
            val railAlpha = railAlphaState.value
            if (barAlpha <= 0.01f && railAlpha <= 0.01f) return@Canvas

            val travel = (size.height - thumbHeightPx).coerceAtLeast(1f)
            val fraction = if (isDragging) dragFraction else computeScrollProgress(listState)

            // Dragging rail, section dots, and playing song dot
            if (railAlpha > 0.01f) {
                val railCenterX = size.width - 7.5.dp.toPx()
                val railWidth = 2.5.dp.toPx()
                drawRoundRect(
                    color = palette.trackRail.copy(alpha = palette.trackRail.alpha * railAlpha),
                    topLeft = Offset(railCenterX - railWidth / 2f, 0f),
                    size = Size(railWidth, size.height),
                    cornerRadius = CornerRadius(railWidth / 2f, railWidth / 2f),
                )
                val dotRadius = 1.25.dp.toPx()
                val tickColor = palette.trackTick.copy(alpha = palette.trackTick.alpha * railAlpha)
                for (secFraction in sectionFractions) {
                    val y = (thumbHeightPx / 2f + secFraction * travel)
                        .coerceIn(dotRadius, size.height - dotRadius)
                    drawCircle(color = tickColor, radius = dotRadius, center = Offset(railCenterX, y))
                }
                if (playingFraction != null) {
                    val playY = (thumbHeightPx / 2f + playingFraction * travel)
                        .coerceIn(3.dp.toPx(), size.height - 3.dp.toPx())
                    drawCircle(
                        color = palette.accent.copy(alpha = railAlpha),
                        radius = 2.6.dp.toPx(),
                        center = Offset(railCenterX, playY),
                    )
                }
            }

            // Draggable capsule thumb
            if (barAlpha > 0.01f) {
                val thumbW = thumbWidthState.value.toPx()
                val endMargin = if (isDragging) 4.dp.toPx() else 3.dp.toPx()
                val thumbLeft = size.width - endMargin - thumbW
                val thumbTop = (fraction * travel).coerceIn(0f, travel)
                val color = thumbColorState.value
                drawRoundRect(
                    color = color.copy(alpha = color.alpha * barAlpha),
                    topLeft = Offset(thumbLeft, thumbTop),
                    size = Size(thumbW, thumbHeightPx),
                    cornerRadius = CornerRadius(thumbW / 2f, thumbW / 2f),
                )
            }
        }
    }
}

@Composable
private fun FastScrollSectionBubbleHost(
    songs: List<Song>,
    sortOrder: SongSort,
    scrollIndex: SongScrollIndex,
    activeSongIndexProvider: () -> Int,
    palette: FastScrollerPalette,
) {
    val safeIndex = activeSongIndexProvider().coerceIn(0, songs.lastIndex)
    val label = if (scrollIndex.labels.size == songs.size) {
        scrollIndex.labelAt(safeIndex)
    } else {
        songSectionLabel(songs[safeIndex], sortOrder)
    }
    val subtitle = songSectionSubtitle(songs[safeIndex], sortOrder)
    val bubbleShape = RoundedCornerShape(
        topStart = 28.dp,
        bottomStart = 28.dp,
        topEnd = 28.dp,
        bottomEnd = 8.dp,
    )
    val compactLabel = label.length <= 2
    Row(
        modifier = Modifier
            .defaultMinSize(minHeight = 52.dp)
            .shadow(elevation = 6.dp, shape = bubbleShape, clip = false)
            .clip(bubbleShape)
            .background(palette.bubbleSurface, bubbleShape)
            .border(0.75.dp, palette.bubbleBorder, bubbleShape)
            .padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 40.dp, minHeight = 40.dp)
                .clip(CircleShape)
                .background(palette.accent)
                .padding(horizontal = if (compactLabel) 8.dp else 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = palette.onAccent,
                fontSize = if (compactLabel) 20.sp else 15.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 1,
            )
        }
        Column(
            modifier = Modifier.widthIn(min = 56.dp, max = 144.dp),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    color = palette.bubbleTitle,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = "${safeIndex + 1} / ${songs.size}",
                color = palette.bubbleSubtitle,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}
