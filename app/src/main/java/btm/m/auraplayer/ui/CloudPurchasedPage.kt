package btm.m.auraplayer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.R
import btm.m.auraplayer.data.CloudPurchasedAlbum
import btm.m.auraplayer.data.Song
import btm.m.auraplayer.ui.player.LocalSongActions
import btm.m.auraplayer.ui.player.SongActionRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Album1
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun CloudPurchasedPage(
    model: AuraViewModel,
    padding: PaddingValues,
    selectedTab: Int,
    isQq: Boolean = false,
) {
    val pullToRefreshState = rememberPullToRefreshState()
    var isRefreshing by remember { mutableStateOf(false) }

    LaunchedEffect(isQq, model.account?.userId, model.qqAccount?.userId) {
        if (isQq) {
            if ((model.qqPurchasedAlbums.isEmpty() && model.qqPurchasedSongs.isEmpty()) && !model.qqLoading) model.refreshQq()
        } else if (model.account != null) {
            val needAlbums = model.cloudPurchasedAlbums.isEmpty() && !model.cloudPurchasedAlbumsLoading
            val needSongs = model.cloudPurchasedSongs.isEmpty() && !model.cloudPurchasedSongsLoading
            if (needAlbums || needSongs) {
                model.refreshCloudPurchased(force = true)
            }
        }
    }

    LaunchedEffect(isRefreshing) {
        if (!isRefreshing) return@LaunchedEffect
        val start = System.currentTimeMillis()
        try {
            if (isQq) {
                model.refreshQq()
                snapshotFlow { model.qqLoading }.first { !it }
            } else {
                model.refreshCloudPurchased(force = true)
                snapshotFlow { model.cloudPurchasedAlbumsLoading || model.cloudPurchasedSongsLoading }.first { !it }
            }
            val elapsed = System.currentTimeMillis() - start
            if (elapsed < 350L) delay(350L - elapsed)
        } finally {
            isRefreshing = false
        }
    }

    val albums = if (isQq) model.qqPurchasedAlbums else model.cloudPurchasedAlbums
    val songs = if (isQq) model.qqPurchasedSongs else model.cloudPurchasedSongs
    val albumsCount = if (isQq) albums.size else maxOf(model.cloudPurchasedAlbumsTotal, albums.size)
    val songsCount = if (isQq) songs.size else maxOf(model.cloudPurchasedSongsTotal, songs.size)
    val showSongsTab = selectedTab == 1

    PullToRefresh(
        isRefreshing = isRefreshing,
        onRefresh = { isRefreshing = true },
        modifier = Modifier.fillMaxSize(),
        pullToRefreshState = pullToRefreshState,
        contentPadding = padding,
        topAppBarScrollBehavior = LocalPageScroll.current,
        color = MiuixTheme.colorScheme.primary,
        refreshTexts = listOf(
            tr("pull_to_refresh", "下拉刷新"),
            tr("release_to_refresh", "松开刷新"),
            tr("refreshing", "正在刷新…"),
            tr("refresh_completed", "刷新完成"),
        ),
    ) {
        LazyColumn(
            pageContentModifier(),
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item("purchased_summary") {
                PurchasedOverviewCard(
                    albumsCount = albumsCount,
                    songsCount = songsCount,
                    isQq = isQq,
                    canPlayAll = showSongsTab && songs.isNotEmpty(),
                    onPlayAll = { if (songs.isNotEmpty()) model.play(songs, 0) },
                )
            }
            if (!showSongsTab) {
                if (albums.isNotEmpty()) {
                    item("purchased_albums_card") {
                        SeamlessCard(
                            Modifier.fillMaxWidth(),
                            cornerRadius = 26.dp,
                            insideMargin = PaddingValues(vertical = 6.dp),
                        ) {
                            albums.forEachIndexed { index, album ->
                                PurchasedAlbumRow(
                                    album = album,
                                    onClick = { model.openCatalogAlbum(album.toCatalogAlbum()) },
                                )
                                if (index < albums.lastIndex) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(start = 82.dp, end = 18.dp)
                                            .height(0.5.dp)
                                            .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                    )
                                }
                            }
                        }
                    }
                }
                if (!isQq && (model.cloudPurchasedAlbumsLoading || model.cloudPurchasedAlbumsFailed || model.cloudPurchasedAlbumsHasMore)) {
                    item("purchased_albums_paging") {
                        CloudPagingFooter(
                            loading = model.cloudPurchasedAlbumsLoading,
                            failed = model.cloudPurchasedAlbumsFailed,
                            load = model::loadMoreCloudPurchasedAlbums,
                        )
                    }
                } else if (albums.isEmpty() && !(if (isQq) model.qqLoading else model.cloudPurchasedAlbumsLoading)) {
                    item("purchased_albums_empty") {
                        PurchasedEmptyStateCard(
                            icon = MiuixIcons.Symbol.Album1.toImageVector(),
                            title = tr("no_purchased_albums", "暂无已购数字专辑"),
                            summary = tr("no_purchased_albums_summary", "你在云端购买的数字专辑会显示在这里"),
                        )
                    }
                }
            } else {
                if (songs.isNotEmpty()) {
                    item("purchased_songs_card") {
                        SeamlessCard(
                            Modifier.fillMaxWidth(),
                            cornerRadius = 26.dp,
                            insideMargin = PaddingValues(vertical = 6.dp),
                        ) {
                            val settings = model.settings.value
                            songs.forEachIndexed { index, song ->
                                PurchasedSongRow(
                                    song = song,
                                    showVipBadge = song.shouldShowVipBadge(settings),
                                    onClick = { model.play(songs, index) },
                                )
                                if (index < songs.lastIndex) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(start = 78.dp, end = 18.dp)
                                            .height(0.5.dp)
                                            .background(MiuixTheme.colorScheme.outline.copy(alpha = 0.25f)),
                                    )
                                }
                            }
                        }
                    }
                }
                if (!isQq && (model.cloudPurchasedSongsLoading || model.cloudPurchasedSongsFailed || model.cloudPurchasedSongsHasMore)) {
                    item("purchased_songs_paging") {
                        CloudPagingFooter(
                            loading = model.cloudPurchasedSongsLoading,
                            failed = model.cloudPurchasedSongsFailed,
                            load = model::loadMoreCloudPurchasedSongs,
                        )
                    }
                } else if (songs.isEmpty() && !(if (isQq) model.qqLoading else model.cloudPurchasedSongsLoading)) {
                    item("purchased_songs_empty") {
                        PurchasedEmptyStateCard(
                            icon = MiuixIcons.Symbol.Music1.toImageVector(),
                            title = tr("no_purchased_songs", "暂无已购单曲"),
                            summary = tr("no_purchased_songs_summary", "你在云端单独购买的付费单曲会显示在这里"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PurchasedOverviewCard(
    albumsCount: Int,
    songsCount: Int,
    isQq: Boolean,
    canPlayAll: Boolean,
    onPlayAll: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(18.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = albumsCount.toString(),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface,
                    )
                    Text(
                        text = tr("purchased_albums", "数字专辑"),
                        style = MiuixTheme.textStyles.body2,
                        color = scheme.onSurfaceVariantSummary,
                    )
                }
                    Box(
                        Modifier
                            .width(1.dp)
                            .height(28.dp)
                            .background(scheme.outline.copy(alpha = 0.3f)),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = songsCount.toString(),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface,
                        )
                        Text(
                            text = tr("purchased_songs", "已购单曲"),
                            style = MiuixTheme.textStyles.body2,
                            color = scheme.onSurfaceVariantSummary,
                        )
                    }
            }
            if (canPlayAll) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(scheme.primaryContainer.copy(alpha = 0.7f))
                        .clickable(onClick = onPlayAll)
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_player_play),
                        contentDescription = null,
                        modifier = Modifier.size(12.dp),
                        colorFilter = ColorFilter.tint(scheme.primary),
                    )
                    Text(
                        text = tr("play_all", "播放全部"),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun PurchasedAlbumRow(
    album: CloudPurchasedAlbum,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val dateLabel = remember(album.boughtTime) { formatPurchaseDate(album.boughtTime) }
    val subtitle = remember(album.artist, dateLabel) {
        listOf(album.artist, dateLabel).filter { it.isNotBlank() }.joinToString(" · ")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            uri = album.artwork,
            modifier = Modifier.size(54.dp),
            cornerRadius = ListArtworkCornerRadius,
        )
        Column(
            modifier = Modifier.weight(1f).padding(start = 14.dp, end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = album.title,
                    style = MiuixTheme.textStyles.body1,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (album.amount > 1) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(scheme.primaryContainer.copy(alpha = 0.55f))
                            .padding(horizontal = 5.dp, vertical = 1.dp),
                    ) {
                        Text(
                            text = "×${album.amount}",
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.primary,
                        )
                    }
                }
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MiuixTheme.textStyles.body2,
                    color = scheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Image(
            imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
            contentDescription = null,
            modifier = Modifier.size(16.dp),
            colorFilter = ColorFilter.tint(scheme.onSurfaceVariantSummary),
        )
    }
}

@Composable
private fun PurchasedSongRow(
    song: Song,
    showVipBadge: Boolean,
    onClick: () -> Unit,
) {
    val scheme = MiuixTheme.colorScheme
    val openActions = LocalSongActions.current
    val backdrop = LocalToolbarBackdrop.current
    val subtitle = remember(song.artist, song.album) {
        listOf(song.artist, song.album).filter { it.isNotBlank() }.joinToString(" · ")
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            uri = song.artwork,
            modifier = Modifier.size(48.dp),
            cornerRadius = ListArtworkCornerRadius,
        )
        Column(
            modifier = Modifier.weight(1f).padding(start = 14.dp, end = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = song.title,
                    style = MiuixTheme.textStyles.body1,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (showVipBadge) SongVipBadge(scheme.primary)
            }
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MiuixTheme.textStyles.body2,
                    color = scheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(
            onClick = { openActions(SongActionRequest(song, backdrop)) },
            modifier = Modifier.size(38.dp),
        ) {
            Image(
                imageVector = AuraMoreHorizontalIcon,
                contentDescription = tr("more", "更多"),
                modifier = Modifier.size(20.dp),
                colorFilter = ColorFilter.tint(scheme.onSurfaceVariantSummary),
            )
        }
    }
}

@Composable
private fun PurchasedEmptyStateCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    summary: String,
) {
    val scheme = MiuixTheme.colorScheme
    SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(horizontal = 24.dp, vertical = 36.dp)) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(scheme.primaryContainer.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(26.dp),
                    colorFilter = ColorFilter.tint(scheme.primary),
                )
            }
            Text(
                text = title,
                style = MiuixTheme.textStyles.headline2,
                color = scheme.onSurface,
            )
            Text(
                text = summary,
                style = MiuixTheme.textStyles.body2,
                color = scheme.onSurfaceVariantSummary,
            )
        }
    }
}

private fun formatPurchaseDate(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    return runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(timestampMs))
    }.getOrDefault("")
}
