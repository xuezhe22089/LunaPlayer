package btm.m.auraplayer.ui

import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.theme.MochiTheme
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import android.widget.Toast
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.R
import btm.m.auraplayer.data.*
import btm.m.auraplayer.download.MusicDownloads
import btm.m.auraplayer.ui.navigation.InteractiveHighlight
import btm.m.auraplayer.ui.player.findCachedArtworkMemoryEntry
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.size.Precision
import com.itos.coui.search.CouiSearchBarDefaults
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import btm.m.auraplayer.ui.navigation.appleMusicTabIcon
import btm.m.auraplayer.ui.player.LocalSongActions
import btm.m.auraplayer.ui.player.SongActionRequest
import java.util.Calendar
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun AuraTabIcon(index: Int, color: Color) {
    androidx.compose.foundation.Image(auraTabImageVector(index), null, Modifier.size(24.dp), colorFilter = ColorFilter.tint(color))
}

internal fun auraTabImageVector(index: Int) = when (index) {
    0 -> appleMusicTabIcon(0)
    1 -> appleMusicTabIcon(1)
    else -> appleMusicTabIcon(3)
}

// Slightly tighter than the mini player's 13.dp artwork corners.
internal val ListArtworkCornerRadius = 11.dp
internal val LocalFastScrolling = compositionLocalOf { false }

@Composable
fun Artwork(
    uri: String,
    modifier: Modifier = Modifier,
    circular: Boolean = false,
    cornerRadius: Dp = 16.dp,
    adaptIrregular: Boolean = !circular,
    shape: Shape? = null,
    useMemoryPlaceholderScan: Boolean = true,
    useLocalThumbnail: Boolean = false,
) {
    val context = LocalContext.current
    val fastScrolling = LocalFastScrolling.current
    val adapt = adaptIrregular && !circular && LocalAdaptIrregularCovers.current && uri.isNotBlank() && !fastScrolling
    val thumbnail = useLocalThumbnail && uri.startsWith("${LocalAudioArtwork.SCHEME}://")
    val cachedBitmap = remember(uri, context, thumbnail, fastScrolling) {
        if (thumbnail) LocalArtworkThumbnail(uri).cachedBitmap(SingletonImageLoader.get(context)) else null
    }
    val cachedRatio = rememberCoverAspectRatio(uri, enabled = adapt && !thumbnail)
    var measuredRatio by remember(uri, adapt) { mutableStateOf<Float?>(null) }
    val aspectRatio = cachedBitmap?.let { normalizeCoverAspectRatio(it.width.toFloat(), it.height.toFloat()) }
        ?: measuredRatio ?: cachedRatio
    val request = remember(uri, context, fastScrolling, useMemoryPlaceholderScan, thumbnail, cachedBitmap) {
        if (uri.isBlank() || fastScrolling || cachedBitmap != null) null
        else if (thumbnail) LocalArtworkThumbnail(uri).request(context)
        else {
            val placeholderKey = if (useMemoryPlaceholderScan) {
                findCachedArtworkMemoryEntry(SingletonImageLoader.get(context), uri)?.key
            } else {
                null
            }
            ImageRequest.Builder(context)
                .data(uri)
                .apply { if (placeholderKey != null) placeholderMemoryCacheKey(placeholderKey) }
                .build()
        }
    }
    val effectiveShape = shape ?: if (circular) CircleShape else RoundedCornerShape(cornerRadius)
    val cardModifier = (if (adapt) Modifier.fitCoverAspectRatio(aspectRatio) else Modifier.fillMaxSize())
        .clip(effectiveShape)
        .background(Brush.linearGradient(listOf(MiuixTheme.colorScheme.primaryContainer, MiuixTheme.colorScheme.surfaceContainer)))
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(cardModifier, contentAlignment = Alignment.Center) {
            if (cachedBitmap != null) {
                Image(
                    bitmap = remember(cachedBitmap) { cachedBitmap.asImageBitmap() },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Text("♫", fontSize = 28.sp, color = MiuixTheme.colorScheme.primary.copy(alpha = .7f))
                if (request != null) AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onSuccess = { state ->
                        if (adapt) {
                            recordCoverAspectRatio(
                                uri,
                                state.result.image.width.toFloat(),
                                state.result.image.height.toFloat(),
                            )?.let { measuredRatio = it }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

private fun durationText(ms: Long): String = "${ms / 60000}:${(ms / 1000 % 60).toString().padStart(2, '0')}"

internal fun Song.shouldShowVipBadge(settings: btm.m.auraplayer.data.Appearance): Boolean =
    cloud && vip && if (provider == btm.m.auraplayer.data.PROVIDER_QQ) settings.qqShowVipBadge else settings.neteaseShowVipBadge

@Composable
internal fun SongVipBadge(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = painterResource(R.drawable.ic_vip_badge),
        contentDescription = "VIP",
        modifier = modifier.width(26.dp).height(13.5.dp),
        colorFilter = ColorFilter.tint(tint),
    )
}

@Composable
internal fun DownloadedBadge(
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Text(
        text = tr("downloaded_badge", "已下载"),
        color = tint,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = 4.dp, vertical = 1.dp),
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SongRow(
    song: Song,
    model: AuraViewModel,
    onClick: () -> Unit,
    onLongAction: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    showDragHandle: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    dragHandleModifier: Modifier = Modifier,
    outerVerticalPadding: Dp = 2.dp,
    useLocalThumbnail: Boolean = false,
) {
    val layout = LocalAuraLayout.current
    val artworkSize = if (layout.tablet) 48.dp else 44.dp
    val openActions = LocalSongActions.current
    val backdrop = LocalToolbarBackdrop.current
    val haptics = LocalHapticFeedback.current
    val isCurrent = model.current?.key == song.key
    val showVip = song.shouldShowVipBadge(model.settings.value)
    val showDownloaded = model.isDownloadedMarked(song)
    val rowInteractionModifier = if (onLongPress != null && !selectionMode) {
        Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongPress()
            },
        )
    } else {
        Modifier.clickable(onClick = onClick)
    }

    @Composable
    fun RowArtwork() {
        Artwork(
            song.artwork,
            Modifier.size(artworkSize),
            cornerRadius = ListArtworkCornerRadius,
            useMemoryPlaceholderScan = false,
            useLocalThumbnail = useLocalThumbnail,
        )
    }

    @Composable
    fun SelectionLeading() {
        AnimatedVisibility(
            visible = selectionMode,
            enter = expandHorizontally(tween(240, easing = FastOutSlowInEasing), expandFrom = Alignment.Start) +
                fadeIn(tween(200)) +
                scaleIn(tween(240), initialScale = 0.78f),
            exit = shrinkHorizontally(tween(220, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Start) +
                fadeOut(tween(160)) +
                scaleOut(tween(220), targetScale = 0.78f),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AuraCheckbox(
                    checked = selected,
                    onCheckedChange = onClick,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(10.dp))
            }
        }
    }

    @Composable
    fun TrailingActions(buttonSize: Dp, iconSize: Dp, moreTint: Color, dragTint: Color) {
        AnimatedVisibility(
            visible = !selectionMode,
            enter = expandHorizontally(tween(240, easing = FastOutSlowInEasing), expandFrom = Alignment.End) +
                fadeIn(tween(200)) +
                scaleIn(tween(240), initialScale = 0.8f),
            exit = shrinkHorizontally(tween(200, easing = FastOutSlowInEasing), shrinkTowards = Alignment.End) +
                fadeOut(tween(160)) +
                scaleOut(tween(200), targetScale = 0.8f),
        ) {
            IconButton(onClick = { openActions(SongActionRequest(song, backdrop, onLongAction)) }, modifier = Modifier.size(buttonSize)) {
                Image(AuraMoreHorizontalIcon, tr("more", "更多"), Modifier.size(iconSize), colorFilter = ColorFilter.tint(moreTint))
            }
        }
        if (showDragHandle) {
            AnimatedVisibility(
                visible = selectionMode,
                enter = expandHorizontally(tween(240, easing = FastOutSlowInEasing), expandFrom = Alignment.End) +
                    fadeIn(tween(200)) +
                    scaleIn(tween(240), initialScale = 0.8f),
                exit = shrinkHorizontally(tween(200, easing = FastOutSlowInEasing), shrinkTowards = Alignment.End) +
                    fadeOut(tween(160)) +
                    scaleOut(tween(200), targetScale = 0.8f),
            ) {
                Box(
                    modifier = Modifier
                        .size(buttonSize)
                        .clip(CircleShape)
                        .then(dragHandleModifier),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        imageVector = AuraDragHandleIcon,
                        contentDescription = tr("drag_to_reorder", "拖动排序"),
                        modifier = Modifier.size(20.dp),
                        colorFilter = ColorFilter.tint(dragTint),
                    )
                }
            }
        }
    }

    when (LocalAppUiStyle.current) {
        AppUiStyle.ONE -> {
            val palette = rememberActiveOneUiPalette()
            val targetBg = when {
                selectionMode && selected -> Color(palette.chip).copy(alpha = 0.86f)
                isCurrent -> Color(palette.chip).copy(alpha = 0.72f)
                else -> Color.Transparent
            }
            val rowBg by animateColorAsState(targetBg, tween(180), label = "oneRowBg")
            val titleColor = if (isCurrent) Color(palette.accentDeep) else Color(palette.text)
            val subColor = Color(palette.subText)
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = outerVerticalPadding)
                    .clip(RoundedCornerShape(16.dp))
                    .background(rowBg)
                    .then(rowInteractionModifier)
                    .padding(vertical = 7.dp, horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectionLeading()
                RowArtwork()
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        song.title.ifBlank { tr("unknown_title", "未命名歌曲") },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 15.5.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        color = titleColor,
                    )
                    Row(
                        modifier = Modifier.padding(top = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (showVip) SongVipBadge(Color(palette.accentDeep))
                        Text(
                            "${song.artist} · ${song.album}",
                            fontSize = 13.sp,
                            color = subColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showDownloaded) {
                        DownloadedBadge(Color(palette.accentDeep))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(durationText(song.duration), fontSize = 12.sp, color = subColor)
                    TrailingActions(
                        buttonSize = 40.dp,
                        iconSize = 20.dp,
                        moreTint = if (isCurrent) Color(palette.accentDeep) else subColor,
                        dragTint = subColor,
                    )
                }
            }
            return
        }
        AppUiStyle.MATERIAL -> {
            val scheme = rememberActiveExpressiveScheme()
            val targetBg = when {
                selectionMode && selected -> scheme.primaryContainer.copy(alpha = 0.52f)
                isCurrent -> scheme.secondaryContainer
                else -> Color.Transparent
            }
            val rowBg by animateColorAsState(targetBg, tween(180), label = "materialRowBg")
            val titleColor = if (isCurrent) scheme.onSecondaryContainer else scheme.onSurface
            val subColor = if (isCurrent) scheme.onSecondaryContainer.copy(alpha = 0.78f) else scheme.onSurfaceVariant
            val vipTint = if (isCurrent) scheme.onSecondaryContainer else scheme.primary
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = outerVerticalPadding)
                    .clip(RoundedCornerShape(18.dp))
                    .background(rowBg)
                    .then(rowInteractionModifier)
                    .padding(vertical = 6.dp, horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SelectionLeading()
                RowArtwork()
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        song.title.ifBlank { tr("unknown_title", "未命名歌曲") },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        fontSize = 15.5.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        color = titleColor,
                    )
                    Row(
                        modifier = Modifier.padding(top = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        if (showVip) SongVipBadge(vipTint)
                        Text(
                            "${song.artist} · ${song.album}",
                            fontSize = 13.sp,
                            color = subColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (showDownloaded) {
                        DownloadedBadge(vipTint)
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(durationText(song.duration), fontSize = 12.sp, color = subColor)
                    TrailingActions(
                        buttonSize = 40.dp,
                        iconSize = 20.dp,
                        moreTint = if (isCurrent) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                        dragTint = scheme.onSurfaceVariant,
                    )
                }
            }
            return
        }
        AppUiStyle.HYPER -> Unit
    }
    val hyperTargetBg = if (selectionMode && selected) {
        MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.38f)
    } else {
        Color.Transparent
    }
    val hyperRowBg by animateColorAsState(hyperTargetBg, tween(180), label = "hyperRowBg")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = outerVerticalPadding)
            .clip(RoundedCornerShape(12.dp))
            .background(hyperRowBg)
            .then(rowInteractionModifier)
            .padding(vertical = 5.5.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SelectionLeading()
        RowArtwork()
        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
            Text(song.title.ifBlank { tr("unknown_title", "未命名歌曲") }, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp,
                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                color = if (isCurrent) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurface)
            Row(
                modifier = Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (showVip) SongVipBadge(MiuixTheme.colorScheme.primary)
                Text("${song.artist} · ${song.album}", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showDownloaded) {
                DownloadedBadge(MiuixTheme.colorScheme.primary)
                Spacer(Modifier.width(6.dp))
            }
            Text(durationText(song.duration), style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            TrailingActions(
                buttonSize = 44.dp,
                iconSize = 22.dp,
                moreTint = MiuixTheme.colorScheme.primary,
                dragTint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}

@Composable
fun SectionTitle(title: String) { Text(title, style = MiuixTheme.textStyles.title3, fontWeight = FontWeight.Bold) }

private fun LazyListScope.songRows(
    tracks: List<Song>,
    model: AuraViewModel,
    columns: Int,
    horizontalPadding: Dp = 0.dp,
    onRemove: ((Song) -> Unit)? = null,
    onPlay: ((Int) -> Unit)? = null,
    selectionMode: Boolean = false,
    selectedKeys: Set<String> = emptySet(),
    onToggleSelect: ((Song) -> Unit)? = null,
    onLongPress: ((Song) -> Unit)? = null,
    useLocalThumbnails: Boolean = false,
) {
    val rowCount = (tracks.size + columns - 1) / columns
    items(rowCount, key = { tracks[it * columns].key }, contentType = { "song_row" }) { rowIndex ->
        val start = rowIndex * columns
        val end = (start + columns).coerceAtMost(tracks.size)
        Row(
            Modifier.fillMaxWidth().padding(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            for (index in start until end) {
                val song = tracks[index]
                Box(Modifier.weight(1f)) {
                    SongRow(
                        song = song,
                        model = model,
                        onClick = {
                            if (selectionMode && onToggleSelect != null) onToggleSelect(song)
                            else onPlay?.invoke(index) ?: model.play(tracks, index)
                        },
                        onLongAction = onRemove?.let { { it(song) } },
                        selectionMode = selectionMode,
                        selected = song.key in selectedKeys,
                        showDragHandle = false,
                        onLongPress = onLongPress?.let { { it(song) } },
                        useLocalThumbnail = useLocalThumbnails,
                    )
                }
            }
            repeat(columns - (end - start)) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
internal fun PermissionCard(onClick: () -> Unit) {
    SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(18.dp)) {
        Text(tr("permission_title", "让 Aura 找到你的音乐"), fontWeight = FontWeight.Bold)
        Text(tr("permission_summary", "授权读取音频后，歌曲、专辑和艺术家会自动出现在这里"), style = MiuixTheme.textStyles.body2,
            modifier = Modifier.padding(vertical = 10.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        GlassDialogButton(onClick, colors = ButtonDefaults.buttonColorsPrimary()) { Text(tr("grant_audio", "授权读取音乐")) }
    }
}

@Composable
fun SongsPage(
    model: AuraViewModel,
    padding: PaddingValues,
    requestPermission: () -> Unit,
    selectionMode: Boolean = false,
    selectedKeys: Set<String> = emptySet(),
    onEnterSelection: (Song) -> Unit = {},
    onToggleSelect: (Song) -> Unit = {},
    onOpenSecondary: (Int) -> Unit = {},
) {
    val songs = model.sortedSongs
    val columns = LocalAuraLayout.current.listColumns
    val listState = rememberLazyListState()
    val pullToRefreshState = rememberPullToRefreshState()
    var isRefreshing by remember { mutableStateOf(false) }
    var isFastScrolling by remember { mutableStateOf(false) }
    val effectivePadding = if (selectionMode) {
        PaddingValues(
            start = padding.calculateStartPadding(androidx.compose.ui.platform.LocalLayoutDirection.current),
            top = padding.calculateTopPadding(),
            end = padding.calculateEndPadding(androidx.compose.ui.platform.LocalLayoutDirection.current),
            bottom = padding.calculateBottomPadding() + 72.dp,
        )
    } else {
        padding
    }

    LaunchedEffect(isRefreshing) {
        if (!isRefreshing) return@LaunchedEffect
        val start = System.currentTimeMillis()
        try {
            model.refreshLibrary()
            snapshotFlow { model.scanning }.first { !it }
            val elapsed = System.currentTimeMillis() - start
            if (elapsed < 350L) delay(350L - elapsed)
        } finally {
            isRefreshing = false
        }
    }

    val context = LocalContext.current
    val headerCount = if (model.hasPermission) 1 else 2
    var firstViewportReady by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Use the smallest song cover to cover the viewport across all row styles.
        val viewportRows = (maxHeight / 44.dp).toInt().coerceIn(1, 40) + 1
        val prefetchRows = 6
        LaunchedEffect(songs, columns, headerCount, viewportRows, context) {
            if (songs.isEmpty()) return@LaunchedEffect
            fun songsInRows(startRow: Int, endRow: Int): List<Song> {
                val start = ((startRow - headerCount).coerceAtLeast(0) * columns).coerceAtMost(songs.size)
                val end = ((endRow - headerCount).coerceAtLeast(0) * columns).coerceAtMost(songs.size)
                return songs.subList(start, end)
            }

            if (!firstViewportReady) {
                val firstRow = listState.firstVisibleItemIndex
                LocalArtworkThumbnail.prefetchCached(
                    context,
                    songsInRows(firstRow, firstRow + viewportRows + prefetchRows),
                )
                firstViewportReady = true
            }

            var lastStart = listState.firstVisibleItemIndex
            snapshotFlow {
                val items = listState.layoutInfo.visibleItemsInfo
                items.firstOrNull()?.index?.let { it..items.last().index }
            }.collectLatest { visible ->
                if (visible == null) return@collectLatest
                val before = songsInRows(visible.first - prefetchRows, visible.first)
                val afterStart = visible.last + 1
                val after = songsInRows(afterStart, afterStart + prefetchRows)
                val upcoming = if (visible.first < lastStart) before + after else after + before
                lastStart = visible.first
                LocalArtworkThumbnail.prefetchCached(context, upcoming)
            }
        }
        if (!firstViewportReady && (model.scanning || model.songs.isNotEmpty())) return@BoxWithConstraints

        CompositionLocalProvider(LocalFastScrolling provides isFastScrolling) {
            PullToRefresh(
                isRefreshing = isRefreshing,
                onRefresh = { isRefreshing = true },
                modifier = Modifier.fillMaxSize(),
                pullToRefreshState = pullToRefreshState,
                contentPadding = effectivePadding,
                topAppBarScrollBehavior = LocalPageScroll.current,
                color = MiuixTheme.colorScheme.primary,
                refreshTexts = listOf(
                    tr("pull_to_refresh", "下拉刷新"),
                    tr("release_to_refresh", "松开刷新"),
                    tr("refreshing", "正在刷新…"),
                    tr("refresh_completed", "刷新完成"),
                ),
            ) {
                LazyColumn(pageContentModifier(), state = listState, contentPadding = effectivePadding) {
        item("song_categories", contentType = "song_categories") {
            val bookmarkCount = remember(model.lyricBookmarks.revision) { model.lyricBookmarks.count() }
            val categoryItems = listOf(
                tr("albums", "专辑") to 0,
                tr("artists", "艺术家") to 1,
                tr("playback_lists", "播放列表") to 2,
                tr("lyric_bookmarks", "歌词收藏夹") to 3,
            )
            if (LocalAppUiStyle.current == AppUiStyle.ONE) {
                val palette = rememberActiveOneUiPalette()
                Column(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    categoryItems.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowItems.forEach { (label, target) ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(22.dp))
                                        .background(Color(palette.card))
                                        .clickable { onOpenSecondary(target) }
                                        .padding(horizontal = 10.dp, vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        color = Color(palette.accentDeep),
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (LocalAppUiStyle.current == AppUiStyle.MATERIAL) {
                val scheme = rememberActiveExpressiveScheme()
                Column(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    categoryItems.chunked(2).forEach { rowItems ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            rowItems.forEach { (label, target) ->
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(scheme.secondaryContainer)
                                        .clickable { onOpenSecondary(target) }
                                        .padding(horizontal = 10.dp, vertical = 14.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        text = label,
                                        color = scheme.onSecondaryContainer,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
                    Column {
                        Preference(tr("albums", "专辑"), onClick = { onOpenSecondary(0) })
                        Preference(tr("artists", "艺术家"), onClick = { onOpenSecondary(1) })
                        Preference(tr("playback_lists", "播放列表"), onClick = { onOpenSecondary(2) })
                        Preference(
                            tr("lyric_bookmarks", "歌词收藏夹"),
                            summary = bookmarkCount.takeIf { it > 0 }?.let { tr("lyric_bookmarks_count_badge", "%d 条").format(it) },
                            onClick = { onOpenSecondary(3) },
                        )
                    }
                }
            }
        }
        if (!model.hasPermission) item { PermissionCard(requestPermission) }
        else if (model.songs.isEmpty()) item { EmptyState(tr("no_songs", "没有找到歌曲"), tr("check_filters", "请检查音乐权限、文件夹与筛选设置"), tr("rescan", "重新扫描"), { model.refreshLibrary() }) }
                songRows(
                    tracks = songs,
                    model = model,
                    columns = columns,
                    selectionMode = selectionMode,
                    selectedKeys = selectedKeys,
                    onToggleSelect = onToggleSelect,
                    onLongPress = onEnterSelection,
                    useLocalThumbnails = true,
                )
                }
            }
        }
        LocalSongsFastScroller(
            listState = listState,
            songs = songs,
            sortOrder = model.songSort.order,
            columns = columns,
            headerCount = headerCount,
            currentPlayingKey = model.current?.key,
            contentPadding = effectivePadding,
            onDraggingChange = { isFastScrolling = it },
        )
    }
}

@Composable
internal fun DownloadedMusicPage(model: AuraViewModel, padding: PaddingValues) {
    val songs = model.downloadedSongs
    val columns = LocalAuraLayout.current.listColumns
    LaunchedEffect(Unit) { model.refreshDownloadedSongs() }
    LazyColumn(pageContentModifier(), contentPadding = padding) {
        if (songs.isEmpty()) item { EmptyState(tr("no_downloaded_music", "暂无已下载的音乐"), tr("downloaded_music_hint", "下载完成的云歌曲会出现在这里")) }
        songRows(songs, model, columns)
    }
}

@Composable
fun CollectionTile(title: String, subtitle: String, art: String, modifier: Modifier = Modifier, circular: Boolean = false, foreground: Color = MiuixTheme.colorScheme.onSurface, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(2.dp)) {
        Artwork(art, Modifier.fillMaxWidth().aspectRatio(1f), circular)
        Text(title, color = foreground, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 10.dp))
        Text(subtitle, style = MiuixTheme.textStyles.body2, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = foreground.copy(alpha = .66f), modifier = Modifier.padding(top = 3.dp))
    }
}

@Composable
fun AlbumsArtistsPage(model: AuraViewModel, padding: PaddingValues, tab: Int) {
    val collections = remember(model.songs, tab) {
        if (tab == 0) model.songs.groupBy { "${it.volume}:${it.albumId}:${it.album}" }.map { (key, tracks) ->
            MusicCollection("album:$key", tracks.first().album, tracks.first().artist, tracks.sortedBy { it.track }, tracks.first().artwork)
        }.sortedBy { it.title }
        else model.songs.groupBy { "${it.volume}:${it.artistId}:${it.artist}" }.map { (key, tracks) ->
            MusicCollection("artist:$key", tracks.first().artist, "${tracks.size} ${tr("song_count", "首歌曲")}", tracks, tracks.first().artwork)
        }.sortedBy { it.title }
    }
    val layout = LocalAuraLayout.current
    LazyColumn(pageContentModifier(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (collections.isEmpty()) item { EmptyState(tr("no_collections", "暂无内容"), tr("library_content_hint", "本地音乐会自动归类到这里")) }
        items(collections.chunked(layout.gridColumns)) { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(if (layout.tablet) 12.dp else 14.dp)) {
                pair.forEach { collection -> CollectionTile(collection.title, collection.subtitle, collection.artwork, Modifier.weight(1f), tab == 1) { model.openCollection(collection) } }
                repeat(layout.gridColumns - pair.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

internal fun filterPlaylistSongs(songs: List<Song>, query: String): List<Song> {
    val terms = query.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (terms.isEmpty()) return songs
    return songs.filter { song ->
        terms.all { term ->
            song.title.contains(term, ignoreCase = true) ||
                song.artist.contains(term, ignoreCase = true) ||
                song.album.contains(term, ignoreCase = true) ||
                song.albumArtist.contains(term, ignoreCase = true)
        }
    }
}

internal fun shouldAutoLoadRemainingPlaylistTracks(
    searchActive: Boolean,
    hasMore: Boolean,
    loading: Boolean,
    failed: Boolean,
    accountRequiredMissing: Boolean = false,
): Boolean = searchActive && hasMore && !loading && !failed && !accountRequiredMissing

@Composable
internal fun PlaylistHeaderSearchBar(
    query: String,
    expanded: Boolean,
    onQueryChange: (String) -> Unit,
    onExpandedChange: (Boolean) -> Unit,
    onSearch: () -> Unit,
    placeholder: String = tr("playlist_search_hint", "搜索歌单内歌曲、歌手或专辑"),
) {
    if (LocalAppUiStyle.current == AppUiStyle.ONE) {
        val palette = rememberActiveOneUiPalette()
        val focusManager = LocalFocusManager.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LocalAuraLayout.current.pageMargin)
                .padding(top = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(CircleShape)
                    .background(Color(palette.cardAlt), CircleShape)
                    .clickable { if (!expanded) onExpandedChange(true) }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    MiuixIcons.Symbol.Search.toImageVector(),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = Color(palette.subText),
                )
                Spacer(Modifier.width(12.dp))
                BasicTextField(
                    value = query,
                    onValueChange = {
                        if (!expanded) onExpandedChange(true)
                        onQueryChange(it)
                    },
                    singleLine = true,
                    textStyle = MiuixTheme.textStyles.body1.copy(color = Color(palette.text)),
                    cursorBrush = SolidColor(Color(palette.accentDeep)),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focusManager.clearFocus()
                        onSearch()
                    }),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    placeholder,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MiuixTheme.textStyles.body1,
                                    color = Color(palette.subText),
                                )
                            }
                            inner()
                        }
                    },
                )
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(32.dp)) {
                        Icon(MiuixIcons.Symbol.Close1.toImageVector(), tr("clear", "清空"), Modifier.size(18.dp), tint = Color(palette.subText))
                    }
                }
            }
            if (expanded || query.isNotEmpty()) {
                OneUiButton(
                    onClick = {
                        focusManager.clearFocus()
                        onQueryChange("")
                        onExpandedChange(false)
                    },
                ) {
                    Text(tr("cancel", "取消"), fontSize = 13.5.sp)
                }
            }
        }
        return
    }
    if (LocalAppUiStyle.current == AppUiStyle.MATERIAL) {
        val scheme = rememberActiveExpressiveScheme()
        val focusManager = LocalFocusManager.current
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = LocalAuraLayout.current.pageMargin)
                .padding(top = 4.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(CircleShape)
                    .background(scheme.surfaceContainerHigh, CircleShape)
                    .clickable { if (!expanded) onExpandedChange(true) }
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    MiuixIcons.Symbol.Search.toImageVector(),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = scheme.onSurfaceVariant,
                )
                Spacer(Modifier.width(12.dp))
                BasicTextField(
                    value = query,
                    onValueChange = {
                        if (!expanded) onExpandedChange(true)
                        onQueryChange(it)
                    },
                    singleLine = true,
                    textStyle = MiuixTheme.textStyles.body1.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        focusManager.clearFocus()
                        onSearch()
                    }),
                    modifier = Modifier.weight(1f),
                    decorationBox = { inner ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    placeholder,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MiuixTheme.textStyles.body1,
                                    color = scheme.onSurfaceVariant,
                                )
                            }
                            inner()
                        }
                    },
                )
                if (query.isNotEmpty()) {
                    IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(32.dp)) {
                        Icon(MiuixIcons.Symbol.Close1.toImageVector(), tr("clear", "清空"), Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
                    }
                }
            }
            if (expanded || query.isNotEmpty()) {
                MaterialExpressiveButton(
                    onClick = {
                        focusManager.clearFocus()
                        onQueryChange("")
                        onExpandedChange(false)
                    },
                ) {
                    Text(tr("cancel", "取消"), fontSize = 13.5.sp)
                }
            }
        }
        return
    }
    val scheme = MiuixTheme.colorScheme
    val shape = remember { Capsule(RoundedCornerStyle.Continuous) }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusRequester = remember { FocusRequester() }
    val animationScope = rememberCoroutineScope()
    val highlight = remember(animationScope) {
        InteractiveHighlight(animationScope) { size, offset ->
            Offset(offset.x.coerceIn(0f, size.width), offset.y.coerceIn(0f, size.height))
        }
    }
    val searchActive = expanded || query.isNotEmpty()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 8.dp)
            .height(CouiSearchBarDefaults.height)
            .padding(horizontal = CouiSearchBarDefaults.horizontalMargin),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .height(CouiSearchBarDefaults.surfaceHeight)
                .clip(shape)
                .headerSearchSurface(shape)
                .then(highlight.gestureModifier)
                .then(highlight.modifier)
                .clickable(interactionSource = null, indication = null) {
                    if (!expanded) onExpandedChange(true)
                    focusRequester.requestFocus()
                    keyboard?.show()
                }
                .padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = MiuixIcons.Symbol.Search.toImageVector(),
                contentDescription = null,
                modifier = Modifier.size(CouiSearchBarDefaults.iconSize),
                tint = scheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = query,
                onValueChange = {
                    if (!expanded) onExpandedChange(true)
                    onQueryChange(it)
                },
                singleLine = true,
                textStyle = MiuixTheme.textStyles.body1.copy(color = scheme.onSurface),
                cursorBrush = SolidColor(scheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = {
                    focusManager.clearFocus()
                    keyboard?.hide()
                    onSearch()
                }),
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = placeholder,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MiuixTheme.textStyles.body1,
                                color = scheme.onSurfaceVariantSummary,
                            )
                        }
                        inner()
                    }
                },
            )
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = { onQueryChange("") },
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = MiuixIcons.Symbol.Close1.toImageVector(),
                        contentDescription = tr("clear", "清空"),
                        modifier = Modifier.size(18.dp),
                        tint = scheme.onSurfaceVariantSummary,
                    )
                }
            } else {
                Spacer(Modifier.width(8.dp))
            }
        }
        AnimatedVisibility(
            visible = searchActive,
            enter = fadeIn(tween(220)) + expandHorizontally(expandFrom = Alignment.End),
            exit = fadeOut(tween(180)) + shrinkHorizontally(shrinkTowards = Alignment.End),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(CouiSearchBarDefaults.cancelGap))
                Box(
                    modifier = Modifier
                        .height(CouiSearchBarDefaults.surfaceHeight)
                        .clip(shape)
                        .headerSearchSurface(shape)
                        .clickable {
                            focusManager.clearFocus()
                            keyboard?.hide()
                            onQueryChange("")
                            onExpandedChange(false)
                        }
                        .padding(horizontal = CouiSearchBarDefaults.cancelPadding),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = tr("cancel", "取消"),
                        color = scheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
internal fun Modifier.headerSearchSurface(shape: Capsule): Modifier {
    val backdrop = LocalToolbarBackdrop.current
    val scheme = MiuixTheme.colorScheme
    val dark = scheme.surface.luminance() < .5f
    val colorStyle = LocalAppInterfaceStyle.current == AppInterfaceStyle.COLOR
    val advancedMaterial = LocalAdvancedMaterialEnabled.current
    val surfaceTint = when {
        LocalAuraColorStyle.current.isDynamicEnabled || usesHyperGlass() ->
            lerp(scheme.surfaceContainer, scheme.primaryContainer, if (dark) .22f else .16f)
        dark -> Color(0xFF242424)
        else -> Color(0xFFF5F5F5)
    }
    if (backdrop == null || !advancedMaterial || !isRuntimeShaderSupported()) {
        return background(surfaceTint.copy(alpha = if (advancedMaterial) .92f else 1f), shape)
    }
    val tintAlpha = when {
        usesMochiGlass() -> if (colorStyle) .32f else .26f
        colorStyle -> .62f
        else -> .58f
    }
    val collapsed = LocalToolbarCollapsed.current
    val material = globalMaterialParameters()
    return drawAppGlassBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            materialBlur((if (colorStyle) 14.dp else 4.dp).toPx(), it)
            materialLens(
                10.dp.toPx(),
                (if (colorStyle) 0.dp else 24.dp).toPx(),
                it,
                depthEffect = true,
                chromaticAberration = !colorStyle,
            )
        },
        highlight = { Highlight.Default.copy(alpha = if (colorStyle) .82f else .65f) },
        shadow = {
            Shadow.Default.copy(
                radius = 10.dp,
                color = if (dark) Color.Black else Color.Gray,
                alpha = .14f + collapsed() * .18f,
            ).withMaterialShadow(material)
        },
        onDrawSurface = { drawRect(surfaceTint.copy(alpha = it.alpha(tintAlpha))) },
    )
}

internal fun resolvePlaylistCoverUri(
    model: AuraViewModel,
    collection: MusicCollection,
    cloud: CloudPlaylistContent?,
): String {
    if (collection.artwork.isNotBlank()) return collection.artwork
    val localPlaylist = model.history.playlists().find { "playlist:${it.id}" == collection.key }
    val tracks = if (localPlaylist != null) {
        model.localPlaylistTracks(localPlaylist.songKeys)
    } else {
        cloud?.songs ?: collection.songs
    }
    return tracks.firstOrNull { it.artwork.isNotBlank() }?.artwork.orEmpty()
}

@Composable
private fun BlurredPlaylistCoverBackdrop(
    coverUri: String,
    bannerTheme: HomeBannerTheme,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val surface = MiuixTheme.colorScheme.surface
    val dark = surface.luminance() < 0.5f
    val advancedMaterial = LocalAdvancedMaterialEnabled.current
    if (coverUri.isBlank()) {
        Box(
            modifier.background(
                Brush.linearGradient(
                    listOf(
                        MiuixTheme.colorScheme.primaryContainer,
                        MiuixTheme.colorScheme.tertiaryContainer,
                        MiuixTheme.colorScheme.surfaceContainerHigh,
                    ),
                ),
            ),
        )
        return
    }
    val request = remember(coverUri, context) {
        val placeholderKey = findCachedArtworkMemoryEntry(SingletonImageLoader.get(context), coverUri)?.key
        ImageRequest.Builder(context)
            .data(coverUri)
            .size(384)
            .precision(Precision.INEXACT)
            .apply { if (placeholderKey != null) placeholderMemoryCacheKey(placeholderKey) }
            .build()
    }
    Box(modifier.clipToBounds().background(bannerTheme.surfaceColor)) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .matchParentSize()
                .graphicsLayer {
                    scaleX = 1.16f
                    scaleY = 1.16f
                }
                .then(if (advancedMaterial) Modifier.blur(24.dp) else Modifier),
        )
        val scrimAlpha = when {
            !advancedMaterial -> if (dark) 0.62f else 0.68f
            dark -> 0.22f
            else -> 0.26f
        }
        Box(Modifier.matchParentSize().background(bannerTheme.surfaceColor.copy(alpha = scrimAlpha)))
    }
}

/**
 * Covers the strip that PullToRefresh opens above the playlist hero while the user pulls down.
 *
 * It lives *under* PullToRefresh so the refresh indicator stays on top, and it paints exactly one
 * copy of the artwork: the same blurred cover, bottom-aligned with the hero and scaled up so its
 * top edge reaches the window top. `PlaylistHeroHeader` hides its own backdrop as soon as this
 * layer is active, so the two never end up drawn together at different scales.
 */
@Composable
private fun PlaylistHeroStretchBackdrop(
    coverUri: String,
    bannerTheme: HomeBannerTheme,
    pageTopWindow: State<Float>,
    heroTopWindow: State<Float>,
    heroHeightPx: State<Float>,
    modifier: Modifier = Modifier,
) {
    val heroHeight = heroHeightPx.value
    if (heroHeight <= 0f) return
    val heroHeightDp = with(LocalDensity.current) { heroHeight.toDp() }

    Box(
        modifier
            .fillMaxWidth()
            .layout { measurable, constraints ->
                val gap = (heroTopWindow.value - pageTopWindow.value).coerceAtLeast(0f)
                val height = (gap + heroHeight).roundToInt()
                    .coerceIn(0, constraints.maxHeight)
                if (height == 0) {
                    layout(constraints.maxWidth, 0) {}
                } else {
                    val placeable = measurable.measure(
                        Constraints.fixed(constraints.maxWidth, height),
                    )
                    layout(constraints.maxWidth, height) { placeable.place(0, 0) }
                }
            }
            .clipToBounds(),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(heroHeightDp)
                .graphicsLayer {
                    val gap = heroTopWindow.value - pageTopWindow.value
                    if (gap > 0.5f && size.height > 0f) {
                        alpha = 1f
                        val scale = (size.height + gap) / size.height
                        scaleX = scale
                        scaleY = scale
                        transformOrigin = TransformOrigin(0.5f, 1f)
                        translationY = gap
                    } else {
                        alpha = 0f
                    }
                },
        ) {
            ImmersiveBannerSurfaceBackdrop(
                bannerTheme = bannerTheme,
                backgroundStyle = HomeBackgroundStyle.COLOR,
                modifier = Modifier.matchParentSize(),
            ) {
                BlurredPlaylistCoverBackdrop(
                    coverUri = coverUri,
                    bannerTheme = bannerTheme,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

@Composable
private fun PlaylistHeroHeader(
    title: String,
    coverUri: String,
    metaText: String,
    bannerTheme: HomeBannerTheme,
    immersiveTopPadding: Dp,
    pageMargin: Dp,
    playEnabled: Boolean,
    pageTopWindow: State<Float>,
    heroTopWindow: State<Float>,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    downloadVisible: Boolean = false,
    downloadEnabled: Boolean = false,
    onDownload: () -> Unit = {},
) {
    val layout = LocalAuraLayout.current
    val coverSize = if (layout.tablet) 132.dp else 116.dp
    val adaptiveTextColors = rememberAdaptiveBannerTextColors(
        bannerUri = coverUri,
        bannerStyle = LocalBannerStyle.IMMERSIVE,
        styleConfig = LocalBannerStyleConfig(backgroundStyle = HomeBackgroundStyle.COLOR),
        bannerTheme = bannerTheme,
    )
    val titleColor = if (bannerTheme.isCustom) adaptiveTextColors.titleColor else MiuixTheme.colorScheme.onSurface
    val subtitleColor = if (bannerTheme.isCustom) adaptiveTextColors.subtitleColor else MiuixTheme.colorScheme.onSurfaceVariantSummary
    val playAccent = if (bannerTheme.isCustom) bannerTheme.accent else MiuixTheme.colorScheme.primary
    val playOnAccent = if (bannerTheme.isCustom) bannerTheme.onAccent else MiuixTheme.colorScheme.onPrimary
    val shuffleBg = titleColor.copy(alpha = 0.14f)
    val topPad = immersiveTopPadding + 10.dp

    Box(Modifier.fillMaxWidth()) {
        // While PullToRefresh pulls down, PlaylistHeroStretchBackdrop paints the artwork from the
        // page top down to the hero's bottom edge. As soon as that layer takes over, step aside
        // completely: keeping both copies on screen shows the same cover at two different scales,
        // which reads as a doubled, misaligned image right at the seam.
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer {
                    val gap = heroTopWindow.value - pageTopWindow.value
                    alpha = if (gap > 0.5f) 0f else 1f
                },
        ) {
            ImmersiveBannerSurfaceBackdrop(
                bannerTheme = bannerTheme,
                backgroundStyle = HomeBackgroundStyle.COLOR,
                modifier = Modifier.fillMaxSize(),
            ) {
                BlurredPlaylistCoverBackdrop(
                    coverUri = coverUri,
                    bannerTheme = bannerTheme,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = topPad, start = pageMargin, end = pageMargin, bottom = 28.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val coverModifier = if (LocalAdaptIrregularCovers.current && coverUri.isNotBlank()) {
                Modifier.width(coverSize).heightIn(max = coverSize)
            } else {
                Modifier.size(coverSize)
            }
            Artwork(coverUri, coverModifier, cornerRadius = 16.dp)
            Spacer(Modifier.width(16.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = title,
                    style = MiuixTheme.textStyles.title3,
                    fontWeight = FontWeight.Bold,
                    color = titleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = metaText,
                    style = MiuixTheme.textStyles.body2,
                    color = subtitleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .height(42.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .alpha(if (playEnabled) 1f else 0.45f)
                            .clickable(enabled = playEnabled, onClick = onPlay)
                            .background(playAccent)
                            .padding(horizontal = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(R.drawable.ic_player_play),
                                contentDescription = tr("play", "播放"),
                                modifier = Modifier.size(18.dp),
                                colorFilter = ColorFilter.tint(playOnAccent),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = tr("play", "播放"),
                                color = playOnAccent,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .alpha(if (playEnabled) 1f else 0.45f)
                            .clickable(enabled = playEnabled, onClick = onShuffle)
                            .background(shuffleBg),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            painter = painterResource(R.drawable.ic_player_shuffle),
                            contentDescription = tr("shuffle", "随机播放"),
                            modifier = Modifier.size(20.dp),
                            colorFilter = ColorFilter.tint(titleColor),
                        )
                    }
                    if (downloadVisible) {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .alpha(if (downloadEnabled) 1f else 0.45f)
                                .clickable(enabled = downloadEnabled, onClick = onDownload)
                                .background(shuffleBg),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Symbol.Download.toImageVector(),
                                contentDescription = tr("download_all", "下载歌单全部云歌曲"),
                                modifier = Modifier.size(20.dp),
                                tint = titleColor,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CollectionPage(
    model: AuraViewModel,
    padding: PaddingValues,
    collection: MusicCollection,
    cloud: CloudPlaylistContent?,
    searchQuery: String = "",
    searchExpanded: Boolean = false,
    immersiveTopPadding: Dp = 0.dp,
    bannerTheme: HomeBannerTheme? = null,
    addToPlaylist: Boolean = false,
    onDismissAddToPlaylist: () -> Unit = {},
    sortOrder: SongSort = SongSort.DEFAULT,
    selectionMode: Boolean = false,
    selectedKeys: Set<String> = emptySet(),
    onEnterSelection: (Song) -> Unit = {},
    onToggleSelect: (Song) -> Unit = {},
    onResetSortToDefault: () -> Unit = {},
) {
    val revision = model.history.revision
    val localPlaylist = remember(collection.key, revision) { model.history.playlists().find { "playlist:${it.id}" == collection.key } }
    val visibleByKey = remember(model.songs) { model.songs.associateBy { it.key } }
    val rawTracks = remember(localPlaylist, revision, model.songs, cloud?.songs, collection.songs, visibleByKey) {
        if (localPlaylist != null) {
            model.localPlaylistTracks(localPlaylist.songKeys)
        } else {
            (cloud?.songs ?: collection.songs.filter { it.cloud || it.key in visibleByKey }).distinctBy { it.key }
        }
    }
    val tracks = remember(rawTracks, sortOrder) { sortOrder.applyToPlaylist(rawTracks) }
    val filtering = searchQuery.isNotBlank()
    val searchActive = filtering || searchExpanded
    LaunchedEffect(cloud, searchActive, cloud?.songs?.size, cloud?.loading, cloud?.hasMore, cloud?.failed, model.account != null) {
        if (cloud != null && shouldAutoLoadRemainingPlaylistTracks(
                searchActive = searchActive,
                hasMore = cloud.hasMore,
                loading = cloud.loading,
                failed = cloud.failed,
                accountRequiredMissing = cloud.source == "playlist" && cloud.playlist.provider != PROVIDER_QQ && model.account == null,
            )
        ) {
            model.loadMoreCloudSongsFor(cloud)
        }
    }
    val filteredTracks = remember(tracks, searchQuery) { filterPlaylistSongs(tracks, searchQuery) }
    val isLocalUserPlaylist = localPlaylist != null
    val detailContext = LocalContext.current
    val playlistCloudSongs = remember(rawTracks) { rawTracks.filter { it.cloud }.distinctBy { it.key } }
    var confirmPlaylistDownload by remember(collection.key) { mutableStateOf(false) }
    val playlistDownloadExisting = remember(playlistCloudSongs, model.downloadedSongs) {
        playlistCloudSongs.count { MusicDownloads.findLocal(detailContext, it) != null }
    }
    val startPlaylistDownload = {
        val targets = playlistCloudSongs
        model.enqueueDownloads(targets, null) { succeeded, failed, _ ->
            val message = when {
                succeeded > 0 && failed == 0 -> tr("batch_download_started", "已开始下载 %d 首歌曲").format(succeeded)
                succeeded > 0 -> tr("batch_download_partial", "已开始下载 %d 首，%d 首失败").format(succeeded, failed)
                else -> tr("download_prepare_failed", "下载准备失败，可在下载管理中重试")
            }
            Toast.makeText(detailContext, message, Toast.LENGTH_SHORT).show()
        }
    }
    val isOwnedCloudPlaylist = model.isOwnedNeteasePlaylist(cloud)
    val canReorder = !filtering && sortOrder == SongSort.DEFAULT && (isLocalUserPlaylist || isOwnedCloudPlaylist)

    val coverUri = remember(collection.artwork, rawTracks) {
        collection.artwork.ifBlank { rawTracks.firstOrNull { it.artwork.isNotBlank() }?.artwork.orEmpty() }
    }
    val resolvedTheme = bannerTheme ?: rememberHomeBannerTheme(coverUri)
    val listeningRank = cloud?.source == "rank"
    val rankByKey = remember(tracks, listeningRank) {
        if (listeningRank) tracks.mapIndexed { index, song -> song.key to (index + 1) }.toMap() else emptyMap()
    }
    val layout = LocalAuraLayout.current
    val pageMargin = layout.pageMargin
    val columns = layout.listColumns
    val listState = rememberLazyListState()
    LaunchedEffect(searchQuery) { listState.scrollToItem(0) }
    val activeTopPadding = if (immersiveTopPadding > 0.dp) immersiveTopPadding else padding.calculateTopPadding()
    val countText = if (filtering) "${filteredTracks.size} / ${cloud?.total ?: tracks.size} ${tr("song_count", "首歌曲")}"
        else "${cloud?.total ?: tracks.size} ${tr("song_count", "首歌曲")}"
    val durationText = formatAlbumTotalDuration(if (filtering) filteredTracks else tracks)
    val metaText = listOfNotNull(countText, durationText).joinToString(" · ")

    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var orderedTracks by remember(collection.key) { mutableStateOf(filteredTracks) }
    var draggingKey by remember(collection.key) { mutableStateOf<String?>(null) }
    var dragSource by remember(collection.key) { mutableStateOf<String?>(null) }
    var draggingOffsetY by remember(collection.key) { mutableFloatStateOf(0f) }
    var settlingKey by remember(collection.key) { mutableStateOf<String?>(null) }
    val settlingOffset = remember(collection.key) { Animatable(0f) }

    LaunchedEffect(filteredTracks) {
        if (draggingKey == null && settlingKey != null && orderedTracks != filteredTracks) {
            settlingKey = null
            orderedTracks = filteredTracks
        }
    }
    LaunchedEffect(selectionMode, canReorder) {
        if (!selectionMode || !canReorder) {
            draggingKey = null
            dragSource = null
            draggingOffsetY = 0f
            settlingKey = null
            settlingOffset.snapTo(0f)
        }
    }

    val currentTracks by rememberUpdatedState(orderedTracks)
    val currentFilteredTracks by rememberUpdatedState(filteredTracks)
    val currentLocalPlaylist by rememberUpdatedState(localPlaylist)
    val currentCloud by rememberUpdatedState(cloud)
    val currentSortOrder by rememberUpdatedState(sortOrder)

    var containerWindowPos by remember { mutableStateOf(Offset.Zero) }
    var activeSlotWindowPos by remember { mutableStateOf(Offset.Zero) }
    var activeSlotWidthPx by remember { mutableIntStateOf(0) }

    LaunchedEffect(draggingKey) {
        val key = draggingKey ?: return@LaunchedEffect
        val topEdgePx = with(density) { 120.dp.toPx() }
        val bottomEdgePx = with(density) { 120.dp.toPx() }
        val maxStepPx = with(density) { 14.dp.toPx() }
        while (draggingKey == key) {
            val viewportHeight = listState.layoutInfo.viewportSize.height.toFloat()
            if (viewportHeight > 0f && activeSlotWidthPx > 0) {
                val relTop = activeSlotWindowPos.y - containerWindowPos.y + draggingOffsetY
                val relBottom = relTop + with(density) { 64.dp.toPx() }
                val scrollDelta = when {
                    relTop < topEdgePx -> -((topEdgePx - relTop) / topEdgePx).coerceIn(0f, 1f) * maxStepPx
                    relBottom > viewportHeight - bottomEdgePx -> ((relBottom - (viewportHeight - bottomEdgePx)) / bottomEdgePx).coerceIn(0f, 1f) * maxStepPx
                    else -> 0f
                }
                if (abs(scrollDelta) > 0.5f) {
                    val consumed = listState.scrollBy(scrollDelta)
                    if (abs(consumed) > 0.5f) {
                        draggingOffsetY += consumed
                    }
                }
            }
            delay(16)
        }
    }

    fun startDrag(key: String) {
        if (!canReorder || !selectionMode) return
        settlingKey = null
        orderedTracks = currentFilteredTracks
        scope.launch { settlingOffset.snapTo(0f) }
        draggingKey = key
        draggingOffsetY = 0f
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun updateDrag(key: String, deltaY: Float) {
        if (draggingKey != key) return
        draggingOffsetY += deltaY
        val activeTracks = currentTracks
        val currentIndex = activeTracks.indexOfFirst { it.key == key }
        if (currentIndex < 0) return

        val visibleItems = listState.layoutInfo.visibleItemsInfo
        val draggedInfo = visibleItems.firstOrNull { it.key == key } ?: return
        val draggedCenterY = draggedInfo.offset + draggingOffsetY + draggedInfo.size / 2f

        if (draggingOffsetY > 0f && currentIndex < activeTracks.lastIndex) {
            val nextSong = activeTracks[currentIndex + 1]
            val nextInfo = visibleItems.firstOrNull { it.key == nextSong.key }
            if (nextInfo != null && nextInfo.index == draggedInfo.index + 1 &&
                draggedCenterY > nextInfo.offset + nextInfo.size / 2f
            ) {
                orderedTracks = activeTracks.toMutableList().apply {
                    add(currentIndex + 1, removeAt(currentIndex))
                }
                draggingOffsetY -= nextInfo.size
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                return
            }
        }

        if (draggingOffsetY < 0f && currentIndex > 0) {
            val prevSong = activeTracks[currentIndex - 1]
            val prevInfo = visibleItems.firstOrNull { it.key == prevSong.key }
            if (prevInfo != null && prevInfo.index == draggedInfo.index - 1 &&
                draggedCenterY < prevInfo.offset + prevInfo.size / 2f
            ) {
                orderedTracks = activeTracks.toMutableList().apply {
                    add(currentIndex - 1, removeAt(currentIndex))
                }
                draggingOffsetY += prevInfo.size
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            }
        }
    }

    fun finishDrag(key: String) {
        if (draggingKey != key) return
        val settledFrom = draggingOffsetY
        val finalOrder = currentTracks
        draggingKey = null
        draggingOffsetY = 0f
        if (finalOrder != currentFilteredTracks) {
            if (currentSortOrder != SongSort.DEFAULT) onResetSortToDefault()
            val local = currentLocalPlaylist
            val activeCloud = currentCloud
            if (local != null) {
                model.reorderLocalPlaylist(local.id, finalOrder.map { it.key })
            } else if (activeCloud != null && isOwnedCloudPlaylist) {
                model.reorderCloudPlaylist(activeCloud, finalOrder)
            }
        }
        if (abs(settledFrom) > 0.5f) {
            settlingKey = key
            scope.launch {
                settlingOffset.snapTo(settledFrom)
                settlingOffset.animateTo(0f, spring(dampingRatio = 0.86f, stiffness = 420f))
                if (settlingKey == key) settlingKey = null
            }
        }
    }

    val surfaceBg = MiuixTheme.colorScheme.surface
    val cardContainerColor = MiuixTheme.colorScheme.surfaceContainerHigh
    val dark = surfaceBg.luminance() < 0.5f
    val bottomExtra = if (selectionMode) 76.dp else 0.dp
    val isDraggingOrSettling = canReorder && (draggingKey != null || settlingKey != null)
    val displayTracks = if (isDraggingOrSettling) orderedTracks else filteredTracks
    val pullToRefreshState = rememberPullToRefreshState()
    var isRefreshing by remember(collection.key) { mutableStateOf(false) }
    // Window-space anchors for the pull-to-refresh stretch effect. Written during layout and
    // read inside PlaylistHeroStretchBackdrop / the hero's graphicsLayer only, so pulling never
    // recomposes this page.
    val pageTopWindow = remember { mutableFloatStateOf(0f) }
    val heroTopWindow = remember { mutableFloatStateOf(0f) }
    val heroHeightPx = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isRefreshing) {
        if (!isRefreshing) return@LaunchedEffect
        val start = System.currentTimeMillis()
        try {
            when {
                // 波点 AI 歌单是一次性快照，没有可续拉的后端，不能走通用云端刷新。
                collection.key.startsWith("cloud:bodian:featured:") -> {
                    collection.key.substringAfterLast(':').toIntOrNull()?.let { model.refreshBodianFeatured(it) }
                }
                cloud != null -> {
                    model.refreshCloudSongs()
                    snapshotFlow { model.cloudCollection?.loading == true }.first { !it }
                }
                collection.key == "cloud:daily" -> {
                    model.refreshCloudDailyCollectionNow()
                }
                else -> {
                    model.refreshLibrary()
                    snapshotFlow { model.scanning }.first { !it }
                }
            }
            val elapsed = System.currentTimeMillis() - start
            if (elapsed < 350L) delay(350L - elapsed)
        } finally {
            isRefreshing = false
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .onGloballyPositioned { pageTopWindow.floatValue = it.positionInWindow().y },
    ) {
    PlaylistHeroStretchBackdrop(
        coverUri = coverUri,
        bannerTheme = resolvedTheme,
        pageTopWindow = pageTopWindow,
        heroTopWindow = heroTopWindow,
        heroHeightPx = heroHeightPx,
    )
    PullToRefresh(
        isRefreshing = isRefreshing,
        onRefresh = { if (draggingKey == null) isRefreshing = true },
        modifier = Modifier.fillMaxSize(),
        pullToRefreshState = pullToRefreshState,
        contentPadding = PaddingValues(top = activeTopPadding, bottom = padding.calculateBottomPadding()),
        topAppBarScrollBehavior = LocalPageScroll.current,
        color = MiuixTheme.colorScheme.primary,
        refreshTexts = listOf(
            tr("pull_to_refresh", "下拉刷新"),
            tr("release_to_refresh", "松开刷新"),
            tr("refreshing", "正在刷新…"),
            tr("refresh_completed", "刷新完成"),
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned {
                    if (selectionMode && canReorder) containerWindowPos = it.positionInWindow()
                },
        ) {
        LazyColumn(
            pageContentModifier().let { if (searchActive) it.imePadding() else it },
            state = listState,
            contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + bottomExtra),
            userScrollEnabled = draggingKey == null,
        ) {
            item("playlist_hero") {
                Box(
                    Modifier.onGloballyPositioned { coords ->
                        heroTopWindow.floatValue = coords.positionInWindow().y
                        heroHeightPx.floatValue = coords.size.height.toFloat()
                    },
                ) {
                PlaylistHeroHeader(
                    title = collection.title,
                    coverUri = coverUri,
                    metaText = metaText,
                    bannerTheme = resolvedTheme,
                    immersiveTopPadding = activeTopPadding,
                    pageMargin = pageMargin,
                    playEnabled = displayTracks.isNotEmpty(),
                    pageTopWindow = pageTopWindow,
                    heroTopWindow = heroTopWindow,
                    onPlay = { model.playCollection(displayTracks, content = if (filtering) null else cloud) },
                    onShuffle = { model.playCollection(displayTracks, content = if (filtering) null else cloud, shuffle = true) },
                    downloadVisible = isLocalUserPlaylist,
                    downloadEnabled = playlistCloudSongs.isNotEmpty(),
                    onDownload = {
                        if (playlistDownloadExisting > 0) confirmPlaylistDownload = true
                        else startPlaylistDownload()
                    },
                )
                }
            }
            val uploadProgress = model.neteaseCloudUploadProgress.takeIf { cloud?.source == NETEASE_CLOUD_DRIVE_SOURCE }
            if (uploadProgress != null) item("cloud_upload_progress") {
                Text(
                    tr("netease_cloud_upload_progress", "正在上传第 %1\$d 首，共 %2\$d 首")
                        .format(uploadProgress.first, uploadProgress.second),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = pageMargin, vertical = 12.dp),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            if (displayTracks.isEmpty() && uploadProgress == null && (cloud == null || !cloud.loading && !cloud.failed && !cloud.hasMore)) item {
                Box(Modifier.padding(horizontal = pageMargin)) { EmptyState(tr("no_songs", "没有找到歌曲")) }
            }
            if (listeningRank) {
                itemsIndexed(displayTracks, key = { _, song -> "rank-${song.key}" }) { index, song ->
                    val rank = rankByKey[song.key] ?: (index + 1)
                    Box(Modifier.padding(horizontal = pageMargin)) {
                        RankSongRow(
                            rank = rank,
                            song = song,
                            model = model,
                            selectionMode = selectionMode,
                            selected = song.key in selectedKeys,
                            onClick = {
                                if (selectionMode) onToggleSelect(song)
                                else model.playCollection(displayTracks, index, if (filtering) null else cloud)
                            },
                            onLongPress = { onEnterSelection(song) },
                        )
                    }
                }
            } else if (canReorder && (selectionMode || columns == 1)) {
                itemsIndexed(displayTracks, key = { _, song -> song.key }) { index, song ->
                    val isDragging = draggingKey == song.key
                    val isSettling = settlingKey == song.key
                    val isFloating = isDragging || isSettling
                    val placementModifier = if (isDragging) {
                        Modifier
                    } else {
                        Modifier.animateItem(
                            fadeInSpec = tween(220),
                            fadeOutSpec = tween(200),
                            placementSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                        )
                    }
                    var rowCoords by remember(song.key) { mutableStateOf<LayoutCoordinates?>(null) }
                    var handleCoords by remember(song.key) { mutableStateOf<LayoutCoordinates?>(null) }
                    var lastRowWindowY by remember(song.key) { mutableFloatStateOf(0f) }
                    var lastHandleWindowY by remember(song.key) { mutableFloatStateOf(0f) }
                    val dragEnabled = selectionMode && canReorder
                    val slotPositionedModifier = if (dragEnabled) {
                        Modifier.onGloballyPositioned {
                            rowCoords = it
                            if (isDragging) {
                                val pos = it.positionInWindow()
                                if (pos != activeSlotWindowPos) activeSlotWindowPos = pos
                                if (it.size.width != activeSlotWidthPx) activeSlotWidthPx = it.size.width
                            }
                        }
                    } else {
                        Modifier
                    }
                    val rowDragModifier = if (dragEnabled) {
                        Modifier.pointerInput(song.key, selectionMode, canReorder) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { startOffset ->
                                    if (draggingKey != null) return@detectDragGesturesAfterLongPress
                                    val coords = rowCoords
                                    if (coords != null && coords.isAttached) {
                                        activeSlotWindowPos = coords.positionInWindow()
                                        activeSlotWidthPx = coords.size.width
                                        lastRowWindowY = coords.localToWindow(startOffset).y
                                    } else {
                                        lastRowWindowY = startOffset.y
                                    }
                                    dragSource = "row"
                                    startDrag(song.key)
                                },
                                onDrag = { change, dragAmount ->
                                    if (dragSource != "row") return@detectDragGesturesAfterLongPress
                                    change.consume()
                                    val coords = rowCoords
                                    val deltaY = if (coords != null && coords.isAttached) {
                                        val windowY = coords.localToWindow(change.position).y
                                        val d = windowY - lastRowWindowY
                                        lastRowWindowY = windowY
                                        d
                                    } else {
                                        dragAmount.y
                                    }
                                    updateDrag(song.key, deltaY)
                                },
                                onDragEnd = {
                                    if (dragSource == "row") {
                                        dragSource = null
                                        finishDrag(song.key)
                                    }
                                },
                                onDragCancel = {
                                    if (dragSource == "row") {
                                        dragSource = null
                                        finishDrag(song.key)
                                    }
                                },
                            )
                        }
                    } else {
                        Modifier
                    }
                    val handleDragModifier = if (dragEnabled) {
                        Modifier
                            .onGloballyPositioned { handleCoords = it }
                            .pointerInput(song.key, selectionMode, canReorder) {
                                detectDragGestures(
                                    onDragStart = { startOffset ->
                                        if (draggingKey != null) return@detectDragGestures
                                        val slotCoords = rowCoords
                                        if (slotCoords != null && slotCoords.isAttached) {
                                            activeSlotWindowPos = slotCoords.positionInWindow()
                                            activeSlotWidthPx = slotCoords.size.width
                                        }
                                        val coords = handleCoords
                                        lastHandleWindowY = if (coords != null && coords.isAttached) {
                                            coords.localToWindow(startOffset).y
                                        } else {
                                            startOffset.y
                                        }
                                        dragSource = "handle"
                                        startDrag(song.key)
                                    },
                                    onDrag = { change, dragAmount ->
                                        if (dragSource != "handle") return@detectDragGestures
                                        change.consume()
                                        val coords = handleCoords
                                        val deltaY = if (coords != null && coords.isAttached) {
                                            val windowY = coords.localToWindow(change.position).y
                                            val d = windowY - lastHandleWindowY
                                            lastHandleWindowY = windowY
                                            d
                                        } else {
                                            dragAmount.y
                                        }
                                        updateDrag(song.key, deltaY)
                                    },
                                    onDragEnd = {
                                        if (dragSource == "handle") {
                                            dragSource = null
                                            finishDrag(song.key)
                                        }
                                    },
                                    onDragCancel = {
                                        if (dragSource == "handle") {
                                            dragSource = null
                                            finishDrag(song.key)
                                        }
                                    },
                                )
                            }
                    } else {
                        Modifier
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = pageMargin)
                            .then(placementModifier)
                            .graphicsLayer { alpha = if (isFloating) 0f else 1f }
                            .then(slotPositionedModifier),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(rowDragModifier),
                        ) {
                        SongRow(
                            song = song,
                            model = model,
                            onClick = {
                                if (selectionMode) onToggleSelect(song)
                                else model.playCollection(displayTracks, index, if (filtering) null else cloud)
                            },
                            onLongAction = localPlaylist?.let { playlist ->
                                {
                                    model.removeSongsFromLocalPlaylist(playlist.id, setOf(song.key))
                                }
                            },
                            selectionMode = selectionMode,
                            selected = song.key in selectedKeys,
                            showDragHandle = true,
                            onLongPress = { onEnterSelection(song) },
                            dragHandleModifier = handleDragModifier,
                        )
                        }
                    }
                }
            } else {
                songRows(
                    tracks = displayTracks,
                    model = model,
                    columns = columns,
                    horizontalPadding = pageMargin,
                    onRemove = localPlaylist?.let { playlist ->
                        { song ->
                            model.removeSongsFromLocalPlaylist(playlist.id, setOf(song.key))
                        }
                    },
                    onPlay = { model.playCollection(displayTracks, it, if (filtering) null else cloud) },
                    selectionMode = selectionMode,
                    selectedKeys = selectedKeys,
                    onToggleSelect = onToggleSelect,
                    onLongPress = onEnterSelection,
                )
            }
            if (cloud != null && (cloud.hasMore || cloud.loading || cloud.failed)) item("cloud_song_paging") {
                val detail = if (searchActive && cloud.total > 0) "(${cloud.songs.size}/${cloud.total})" else ""
                Box(Modifier.padding(horizontal = pageMargin)) {
                    CloudPagingFooter(cloud.loading, cloud.failed, detail) { model.loadMoreCloudSongsFor(cloud) }
                }
            }
        }

        val activeKey = draggingKey ?: settlingKey
        val activeSong = activeKey?.let { key -> displayTracks.firstOrNull { it.key == key } }
        if (activeSong != null && activeSlotWidthPx > 0) {
            val isDragging = draggingKey == activeSong.key
            val dragScale by animateFloatAsState(
                targetValue = if (isDragging) 1.025f else 1f,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 460f),
                label = "playlist_floating_scale",
            )
            val dragElevation by animateDpAsState(
                targetValue = if (isDragging) 12.dp else 0.dp,
                animationSpec = spring(dampingRatio = 0.85f, stiffness = 420f),
                label = "playlist_floating_elevation",
            )
            val slotWidthDp = with(density) { activeSlotWidthPx.toDp() }
            val rowCorner = when (LocalAppUiStyle.current) {
                AppUiStyle.ONE -> 16.dp
                AppUiStyle.MATERIAL -> 18.dp
                AppUiStyle.HYPER -> 12.dp
            }
            val rowShape = RoundedCornerShape(rowCorner)
            val floatingTint = cardContainerColor.copy(alpha = if (dark) 0.94f else 0.96f)
            Box(
                modifier = Modifier
                    .offset {
                        val activeOffsetY = if (draggingKey == activeSong.key) draggingOffsetY else settlingOffset.value
                        IntOffset(
                            (activeSlotWindowPos.x - containerWindowPos.x).roundToInt(),
                            (activeSlotWindowPos.y - containerWindowPos.y + activeOffsetY).roundToInt(),
                        )
                    }
                    .width(slotWidthDp)
                    .zIndex(10f)
                    .graphicsLayer {
                        scaleX = dragScale
                        scaleY = dragScale
                        shape = rowShape
                        clip = true
                        shadowElevation = dragElevation.toPx()
                    }
                    .clip(rowShape)
                    .background(floatingTint, rowShape)
                    .border(0.75.dp, MiuixTheme.colorScheme.onSurface.copy(alpha = if (dark) 0.14f else 0.08f), rowShape),
            ) {
                SongRow(
                    song = activeSong,
                    model = model,
                    onClick = {},
                    selectionMode = true,
                    selected = activeSong.key in selectedKeys,
                    showDragHandle = true,
                    outerVerticalPadding = 0.dp,
                )
            }
        }
        }
    }
    }
    if (addToPlaylist && localPlaylist != null) PlaylistSongPicker(model, localPlaylist, onDismissAddToPlaylist)
    if (confirmPlaylistDownload) {
        AuraConfirmationDialog(
            show = true,
            title = tr("replace_download_title", "已有本地文件"),
            summary = "${tr("replace_download_summary_playlist", "歌单中有")} $playlistDownloadExisting ${tr("replace_download_summary_playlist_suffix", "首已下载，继续下载会替换原文件，只保留最新一份。")}",
            confirmLabel = tr("continue_download", "继续下载"),
            onDismissRequest = { confirmPlaylistDownload = false },
            onConfirm = {
                confirmPlaylistDownload = false
                startPlaylistDownload()
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RankSongRow(
    rank: Int,
    song: Song,
    model: AuraViewModel,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onClick: () -> Unit,
    onLongPress: (() -> Unit)? = null,
) {
    val openActions = LocalSongActions.current
    val backdrop = LocalToolbarBackdrop.current
    val haptics = LocalHapticFeedback.current
    val rowBg by animateColorAsState(
        targetValue = if (selectionMode && selected) MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.38f) else Color.Transparent,
        animationSpec = tween(180),
        label = "rankRowBg",
    )
    val interactionModifier = if (onLongPress != null) {
        Modifier.combinedClickable(
            onClick = onClick,
            onLongClick = {
                if (!selectionMode) {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    onLongPress()
                }
            },
        )
    } else {
        Modifier.clickable(onClick = onClick)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(rowBg)
            .then(interactionModifier)
            .padding(vertical = 5.5.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AnimatedVisibility(
            visible = selectionMode,
            enter = expandHorizontally(tween(240, easing = FastOutSlowInEasing), expandFrom = Alignment.Start) +
                fadeIn(tween(200)) +
                scaleIn(tween(240), initialScale = 0.78f),
            exit = shrinkHorizontally(tween(220, easing = FastOutSlowInEasing), shrinkTowards = Alignment.Start) +
                fadeOut(tween(160)) +
                scaleOut(tween(220), targetScale = 0.78f),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AuraCheckbox(
                    checked = selected,
                    onCheckedChange = onClick,
                    modifier = Modifier.size(28.dp),
                )
                Spacer(Modifier.width(10.dp))
            }
        }
        Text(rank.toString(), Modifier.width(30.dp), color = MiuixTheme.colorScheme.onSurfaceVariantSummary, fontWeight = FontWeight.Bold)
        Artwork(song.artwork, Modifier.size(44.dp), cornerRadius = ListArtworkCornerRadius)
        Column(Modifier.weight(1f).padding(horizontal = 11.dp)) {
            Text(song.title.ifBlank { tr("unknown_title", "未命名歌曲") }, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 15.sp,
                fontWeight = if (model.current?.key == song.key) FontWeight.Bold else FontWeight.Medium)
            Row(
                modifier = Modifier.padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (song.shouldShowVipBadge(model.settings.value)) SongVipBadge(MiuixTheme.colorScheme.primary)
                Text("${song.artist} · ${song.album}", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text("${song.playCount} ${tr("play_count", "次")}", style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        AnimatedVisibility(
            visible = !selectionMode,
            enter = expandHorizontally(tween(240, easing = FastOutSlowInEasing), expandFrom = Alignment.End) +
                fadeIn(tween(200)) +
                scaleIn(tween(240), initialScale = 0.8f),
            exit = shrinkHorizontally(tween(200, easing = FastOutSlowInEasing), shrinkTowards = Alignment.End) +
                fadeOut(tween(160)) +
                scaleOut(tween(200), targetScale = 0.8f),
        ) {
            IconButton(onClick = { openActions(SongActionRequest(song, backdrop)) }, modifier = Modifier.size(44.dp)) {
                Image(AuraMoreHorizontalIcon, tr("more", "更多"), Modifier.size(22.dp), colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.primary))
            }
        }
    }
}

@Composable
fun LocalPlaylistsPage(model: AuraViewModel, padding: PaddingValues) {
    val revision = model.history.revision
    val playlists = remember(revision) { model.history.playlists() }
    var creating by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var editing by remember { mutableStateOf<LocalPlaylist?>(null) }
    var deletion by remember { mutableStateOf<LocalPlaylist?>(null) }
    LazyColumn(pageContentModifier(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        run {
            items(playlists, key = { it.id }) { playlist ->
                val tracks = model.localPlaylistTracks(playlist.songKeys)
                SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp) {
                    Row(Modifier.fillMaxWidth().clickable { model.openCollection(MusicCollection("playlist:${playlist.id}", playlist.name, "", tracks)) }
                        .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Artwork(
                            playlist.artwork.ifBlank { tracks.firstOrNull()?.artwork.orEmpty() },
                            Modifier.size(50.dp),
                            cornerRadius = ListArtworkCornerRadius,
                        )
                        Column(Modifier.weight(1f).padding(start = 14.dp)) {
                            Text(playlist.name, fontWeight = FontWeight.SemiBold)
                            Text("${tracks.size} ${tr("song_count", "首歌曲")}", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                        }
                        GlassIconDropdownMenu(DropdownEntry(listOf(
                            DropdownItem(tr("add_songs", "添加歌曲"), onClick = { editing = playlist }),
                            DropdownItem(tr("delete", "删除"), onClick = { deletion = playlist }),
                        )), LocalToolbarBackdrop.current) { Text("···", fontSize = 24.sp) }
                    }
                }
            }
            item("create_playlist") {
                SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
                    Preference(tr("new_playlist", "新建歌单")) { creating = true; name = "" }
                }
            }
        }
    }
    AuraInputSheet(
        show = creating,
        title = tr("new_playlist", "新建歌单"),
        onDismissRequest = { creating = false },
        onConfirm = {
            model.history.savePlaylists(playlists + LocalPlaylist(UUID.randomUUID().toString(), name.trim(), emptyList()))
            creating = false
        },
        confirmEnabled = name.isNotBlank(),
        confirmLabel = tr("create", "创建"),
    ) {
        MochiFormField(name, { name = it }, label = tr("playlist_name", "歌单名称"), singleLine = true)
    }
    AuraConfirmationDialog(
        show = deletion != null,
        title = tr("delete_playlist", "删除歌单？"),
        summary = tr("delete_playlist_summary", "只会删除歌单，不会删除音乐文件"),
        confirmLabel = tr("delete", "删除"),
        destructive = true,
        onDismissRequest = { deletion = null },
    ) {
        model.history.savePlaylists(playlists.filterNot { it.id == deletion?.id })
    }
    editing?.let { PlaylistSongPicker(model, it) { editing = null } }
}

@Composable
internal fun CloudPagingFooter(loading: Boolean, failed: Boolean, load: () -> Unit) =
    CloudPagingFooter(loading, failed, "", load)

@Composable
internal fun CloudPagingFooter(
    loading: Boolean,
    failed: Boolean,
    detail: String,
    load: () -> Unit,
) {
    if (!loading && !failed) LaunchedEffect(Unit) { load() }
    Box(Modifier.fillMaxWidth().padding(vertical = 16.dp), contentAlignment = Alignment.Center) {
        val loadingText = if (detail.isBlank()) tr("loading", "正在加载…") else "${tr("loading", "正在加载…")} $detail"
        if (failed) {
            GlassDialogButton(load) { Text(tr("cloud_load_retry", "加载失败，点击重试")) }
        } else {
            Text(loadingText, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun PlaylistSongPicker(model: AuraViewModel, playlist: LocalPlaylist, dismiss: () -> Unit) {
    var selected by remember(playlist.id) { mutableStateOf(playlist.songKeys.toSet()) }
    var query by rememberSaveable(playlist.id) { mutableStateOf("") }
    val songs = model.songs
    val filtered = remember(songs, query) { filterPlaylistSongs(songs, query) }
    val save = {
        model.history.savePlaylists(model.history.playlists().map {
            if (it.id == playlist.id) {
                val retained = it.songKeys.filter { key -> key in selected }
                val added = selected - retained.toSet()
                it.copy(songKeys = retained + added)
            } else it
        })
        dismiss()
    }
    AuraMochiSheet(show = true, onDismissRequest = dismiss, initiallyExpanded = true) {
        AuraMochiSheetHeader(
            title = tr("add_songs", "添加歌曲"),
            onClose = dismiss,
            onConfirm = save,
            confirmLabel = tr("save", "保存"),
        )
        MochiTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = tr("playlist_picker_search_hint", "搜索歌曲、歌手或专辑"),
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        )
        MochiText(
            tr("playlist_picker_selected_count", "已选 %d 首").format(selected.size),
            style = MochiTheme.textStyles.bodyMedium,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp).withSheetBottomInset(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (filtered.isEmpty()) {
                item {
                    MochiText(
                        tr("no_songs", "暂无歌曲"),
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }
            items(filtered, key = { it.key }) { song ->
                val checked = song.key in selected
                AuraSheetListCard(animateHeight = false) {
                    MochiSheetListRow(
                        title = song.title.ifBlank { tr("unknown_title", "未命名歌曲") },
                        subtitle = song.artist.takeIf(String::isNotBlank),
                        checked = checked,
                        leading = { Artwork(song.artwork, Modifier.size(36.dp), cornerRadius = ListArtworkCornerRadius) },
                        leadingSize = 36.dp,
                        onClick = { selected = if (checked) selected - song.key else selected + song.key },
                    )
                }
            }
        }
    }
}
