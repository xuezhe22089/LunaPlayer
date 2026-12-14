package btm.m.auraplayer.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.R
import btm.m.auraplayer.data.CatalogAlbum
import btm.m.auraplayer.data.CloudFollow
import btm.m.auraplayer.data.CloudPlaylist
import btm.m.auraplayer.data.CloudVipInfo
import btm.m.auraplayer.data.SearchCategory
import btm.m.auraplayer.data.cloudSection
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberPullToRefreshState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Album1
import top.yukonga.miuix.kmp.icon.symbol.BookmarkSelected
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.icon.symbol.Notes
import top.yukonga.miuix.kmp.icon.symbol.UploadCloud
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup

@Composable
internal fun CloudHubPage(
    model: AuraViewModel,
    padding: PaddingValues,
    login: () -> Unit,
    loginQq: () -> Unit,
    onSearch: () -> Unit,
    openFollows: () -> Unit,
    openReport: () -> Unit,
    openPurchased: () -> Unit,
    openQqPurchased: () -> Unit,
    openQqCharts: () -> Unit,
    openLyricBookmarks: () -> Unit,
) {
    val user = model.account
    val settings = model.settings.value
    val source = settings.cloudSource
    val showNetease = source != "qq" && source != "bodian"
    val showQq = source != "netease" && source != "bodian"
    val showBodian = (source == "all" || source == "bodian") && model.bodianAccount != null
    val pullToRefreshState = rememberPullToRefreshState()
    var isRefreshing by remember { mutableStateOf(false) }
    var bodianLoginVisible by remember { mutableStateOf(false) }

    LaunchedEffect(isRefreshing) {
        if (!isRefreshing) return@LaunchedEffect
        val start = System.currentTimeMillis()
        try {
            model.refreshLibrary()
            model.refreshCloud()
            if (showNetease) model.refreshCloudHubExtras(force = true)
            snapshotFlow { model.cloudPlaylistsLoading || model.subscribedAlbumsLoading || model.qqLoading }.first { !it }
            val elapsed = System.currentTimeMillis() - start
            if (elapsed < 350L) delay(350L - elapsed)
        } finally {
            isRefreshing = false
        }
    }

    LaunchedEffect(showQq, model.app.qqEndpoint) {
        if (showQq && model.qqPlaylists.isEmpty() && model.qqRecommended.isEmpty()) model.refreshQq()
    }
    LaunchedEffect(model.bodianAccount) {
        if (model.bodianAccount != null && model.bodianPlaylists.isEmpty()) model.refreshBodian()
    }
    // 云端页的波点区块同样显示推荐内容，首页换成别的来源时这里也能看到。
    LaunchedEffect(showBodian) { if (showBodian) model.refreshBodianDiscover() }
    val hubBodianDiscover = model.bodianDiscover
    val hubBodianSingles = key(hubBodianDiscover?.singles) {
        rememberCloudSingles(shuffleOnRefresh = false) { _, _ -> hubBodianDiscover?.singles.orEmpty() }
    }
    LaunchedEffect(showNetease, user?.userId) {
        if (showNetease && user != null) model.refreshCloudHubExtras(force = false)
    }

    val likedNeteasePlaylist = remember(model.cloudPlaylists, user?.userId) {
        user?.let { u ->
            model.cloudPlaylists.firstOrNull { it.specialType == 5 && it.creatorId == u.userId }
        }
    }
    val createdNeteasePlaylists = remember(model.cloudPlaylists, user?.userId, likedNeteasePlaylist?.id) {
        if (user == null) emptyList()
        else model.cloudPlaylists.filter { it.creatorId == user.userId && it.id != likedNeteasePlaylist?.id }
    }
    val collectedNeteasePlaylists = remember(model.cloudPlaylists, user?.userId) {
        if (user == null) emptyList()
        else model.cloudPlaylists.filter { it.creatorId != user.userId }
    }
    val neteasePurchasedCount = remember(
        model.cloudPurchasedAlbumsTotal,
        model.cloudPurchasedAlbums.size,
        model.cloudPurchasedSongsTotal,
        model.cloudPurchasedSongs.size,
    ) {
        maxOf(model.cloudPurchasedAlbumsTotal, model.cloudPurchasedAlbums.size) +
            maxOf(model.cloudPurchasedSongsTotal, model.cloudPurchasedSongs.size)
    }
    val neteasePurchasedArtwork = remember(model.cloudPurchasedAlbums, model.cloudPurchasedSongs) {
        model.cloudPurchasedAlbums.firstOrNull()?.artwork?.takeIf { it.isNotBlank() }
            ?: model.cloudPurchasedSongs.firstOrNull()?.artwork.orEmpty()
    }
    val reportCoverArtwork = remember(user?.userId, model.cloudRankPreviewSongs, model.cloudRecentSongs) {
        val topCandidates = (model.cloudRankPreviewSongs.ifEmpty { model.cloudRecentSongs })
            .take(10)
            .mapNotNull { it.artwork.takeIf(String::isNotBlank) }
            .distinct()
        val rankTopArtwork = model.cloudRankPreviewSongs.firstOrNull()?.artwork.orEmpty()
        val pool = topCandidates.filterNot { it == rankTopArtwork }.ifEmpty { topCandidates }
        pool.randomOrNull().orEmpty()
    }

    val pageMargin = LocalAuraLayout.current.pageMargin
    val verticalPadding = PaddingValues(
        top = padding.calculateTopPadding(),
        bottom = padding.calculateBottomPadding(),
    )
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
        LazyColumn(pageContentModifier(), contentPadding = verticalPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (showNetease) {
                item("account") {
                    CloudAccountHeaderCard(
                        avatar = user?.avatar.orEmpty(),
                        name = user?.nickname ?: tr("netease", "网易云音乐"),
                        idLabel = user?.let { "UID ${it.userId}" }.orEmpty(),
                        vipInfo = model.cloudVipInfo,
                        showVipLevel = settings.cloudShowVipLevel,
                        modifier = Modifier.padding(horizontal = pageMargin),
                        onClick = login,
                    )
                }
                item("netease_quick_cards") {
                    val bookmarks = remember(model.lyricBookmarks.revision) { model.lyricBookmarks.all() }
                    val quickCards = listOf(
                        CloudQuickCardData(
                            key = "liked",
                            title = tr("liked_short", "喜欢"),
                            count = likedNeteasePlaylist?.count?.takeIf { it > 0 },
                            artwork = likedNeteasePlaylist?.artwork.orEmpty(),
                            fallbackIcon = MiuixIcons.Symbol.Music1.toImageVector(),
                            playable = true,
                            onClick = {
                                when {
                                    user == null -> login()
                                    likedNeteasePlaylist != null -> model.openCloudPlaylist(likedNeteasePlaylist)
                                    else -> model.refreshCloud()
                                }
                            },
                            onPlay = {
                                when {
                                    user == null -> login()
                                    likedNeteasePlaylist != null -> model.playCloudPlaylist(likedNeteasePlaylist)
                                    else -> model.refreshCloud()
                                }
                            },
                        ),
                        CloudQuickCardData(
                            key = "recent",
                            title = tr("recent_short", "最近"),
                            count = model.cloudRecentSongs.size.takeIf { it > 0 },
                            artwork = model.cloudRecentSongs.firstOrNull()?.artwork.orEmpty(),
                            fallbackIcon = MiuixIcons.Symbol.Notes.toImageVector(),
                            playable = true,
                            onClick = { if (user == null) login() else model.openCloudRecent() },
                            onPlay = {
                                when {
                                    user == null -> login()
                                    model.cloudRecentSongs.isNotEmpty() -> model.play(model.cloudRecentSongs, 0)
                                    else -> model.openCloudRecent()
                                }
                            },
                        ),
                        CloudQuickCardData(
                            key = "report",
                            title = tr("listening_report", "听歌报告"),
                            count = null,
                            artwork = reportCoverArtwork,
                            fallbackIcon = MiuixIcons.Symbol.Notes.toImageVector(),
                            playable = false,
                            onClick = { if (user == null) login() else openReport() },
                        ),
                        CloudQuickCardData(
                            key = "rank",
                            title = tr("listening_rank", "听歌排行"),
                            count = model.cloudRankPreviewSongs.size.takeIf { it > 0 },
                            artwork = model.cloudRankPreviewSongs.firstOrNull()?.artwork.orEmpty(),
                            fallbackIcon = MiuixIcons.Symbol.Music1.toImageVector(),
                            playable = true,
                            onClick = { if (user == null) login() else model.openListeningRank() },
                            onPlay = {
                                when {
                                    user == null -> login()
                                    model.cloudRankPreviewSongs.isNotEmpty() -> model.play(model.cloudRankPreviewSongs, 0)
                                    else -> model.openListeningRank()
                                }
                            },
                        ),
                        CloudQuickCardData(
                            key = "music_cloud_drive",
                            title = tr("netease_cloud_drive", "音乐云盘"),
                            count = null,
                            artwork = model.cloudDriveArtwork.orEmpty(),
                            fallbackIcon = MiuixIcons.Symbol.UploadCloud.toImageVector(),
                            playable = false,
                            onClick = { if (user == null) login() else model.openNeteaseCloudDrive() },
                        ),
                        CloudQuickCardData(
                            key = "follows",
                            title = tr("my_follows", "我的关注"),
                            count = model.cloudFollowsTotal.takeIf { it > 0 },
                            artwork = model.cloudFollowsPreview.firstOrNull()?.avatar.orEmpty(),
                            fallbackIcon = MiuixIcons.Symbol.Music1.toImageVector(),
                            playable = false,
                            onClick = { if (user == null) login() else openFollows() },
                        ),
                        CloudQuickCardData(
                            key = "lyric_bookmarks",
                            title = tr("lyric_bookmarks", "歌词收藏夹"),
                            count = bookmarks.size.takeIf { it > 0 },
                            artwork = bookmarks.firstOrNull { it.songArtwork.isNotBlank() }?.songArtwork.orEmpty(),
                            fallbackIcon = MiuixIcons.Symbol.BookmarkSelected.toImageVector(),
                            playable = false,
                            onClick = openLyricBookmarks,
                        ),
                        CloudQuickCardData(
                            key = "purchased",
                            title = tr("purchased_music", "已购"),
                            count = neteasePurchasedCount.takeIf { it > 0 },
                            artwork = neteasePurchasedArtwork,
                            fallbackIcon = MiuixIcons.Symbol.Album1.toImageVector(),
                            playable = true,
                            onClick = { if (user == null) login() else openPurchased() },
                            onPlay = {
                                when {
                                    user == null -> login()
                                    model.cloudPurchasedSongs.isNotEmpty() -> model.play(model.cloudPurchasedSongs, 0)
                                    model.cloudPurchasedAlbums.isNotEmpty() -> model.openCatalogAlbum(model.cloudPurchasedAlbums.first().toCatalogAlbum())
                                    else -> openPurchased()
                                }
                            },
                        ),
                    )
                    CloudQuickAccessRow(quickCards, PaddingValues(horizontal = pageMargin))
                }
                item("netease_library_card") {
                    CloudLibraryTabsCard(
                        loggedIn = user != null,
                        loginPrompt = tr("login_required", "请先登录网易云音乐"),
                        onLogin = login,
                        createdPlaylists = createdNeteasePlaylists,
                        collectedPlaylists = collectedNeteasePlaylists,
                        savedAlbums = model.subscribedAlbums,
                        playlistsLoading = model.cloudPlaylistsLoading,
                        playlistsFailed = model.cloudPlaylistsFailed,
                        playlistsHasMore = model.cloudPlaylistsHasMore,
                        onLoadMorePlaylists = model::loadMoreCloudPlaylists,
                        albumsLoading = model.subscribedAlbumsLoading,
                        albumsFailed = model.subscribedAlbumsFailed,
                        albumsHasMore = model.subscribedAlbumsHasMore,
                        onLoadMoreAlbums = { model.loadMoreSubscribedAlbums() },
                        onOpenPlaylist = model::openCloudPlaylist,
                        onOpenAlbum = model::openCatalogAlbum,
                        modifier = Modifier.padding(horizontal = pageMargin),
                    )
                }
            }
            if (showQq) qqSection(model, settings.cloudShowVipLevel, pageMargin, loginQq, openQqPurchased, openQqCharts)
            if (model.bodianAccount != null && showBodian) {
                bodianSection(model, pageMargin, { bodianLoginVisible = true }, onSearch, hubBodianDiscover, hubBodianSingles) {
                    model.refreshBodianDiscover(force = true)
                }
            }
        }
    }
    if (bodianLoginVisible) {
        BodianLoginDialog(
            model = model,
            show = true,
            onDismissRequest = { bodianLoginVisible = false },
        )
    }
}

/**
 * 波点首页。分区沿用网易云、QQ 首页的卡片样式：账号与喜欢、我的歌单、今日精选、推荐单曲、推荐歌单。
 */
@Composable
internal fun BodianHomePage(
    model: AuraViewModel,
    padding: PaddingValues,
    immersiveTopPadding: androidx.compose.ui.unit.Dp,
    onSearch: () -> Unit,
) {
    var loginVisible by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val pageMargin = LocalAuraLayout.current.pageMargin
    LaunchedEffect(model.bodianAccount) {
        if (model.bodianAccount != null && model.bodianPlaylists.isEmpty()) model.refreshBodian()
    }
    LaunchedEffect(refresh) { model.refreshBodianDiscover(force = refresh > 0) }
    val discover = model.bodianDiscover
    // 推荐数据到达后重建一次，让单曲区块用新数据重新加载。
    val singles = key(discover?.singles) {
        rememberCloudSingles(shuffleOnRefresh = false) { _, _ -> discover?.singles.orEmpty() }
    }
    LazyColumn(
        pageContentModifier(),
        contentPadding = PaddingValues(
            top = immersiveTopPadding.coerceAtLeast(padding.calculateTopPadding()),
            bottom = padding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        bodianSection(model, pageMargin, { loginVisible = true }, onSearch, discover, singles) { refresh++ }
    }
    if (loginVisible) {
        BodianLoginDialog(
            model = model,
            show = true,
            onDismissRequest = { loginVisible = false },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.bodianSection(
    model: AuraViewModel,
    pageMargin: androidx.compose.ui.unit.Dp,
    onLoginClick: () -> Unit,
    onSearch: () -> Unit,
    discover: btm.m.auraplayer.data.BodianApi.BodianDiscover?,
    singles: CloudSinglesState?,
    onRetry: () -> Unit,
) {
    val account = model.bodianAccount
    val fond = model.bodianPlaylists.firstOrNull { it.specialType == 1 }
    val mine = model.bodianPlaylists.filter { it.specialType != 1 }

    item("bodian_account") {
        CloudAccountHeaderCard(
            avatar = account?.avatar.orEmpty(),
            name = account?.nickname ?: tr("bodian_music", "波点音乐"),
            idLabel = account?.let { "UID ${it.userId}" }.orEmpty(),
            vipInfo = CloudVipInfo(),
            showVipLevel = false,
            modifier = Modifier.padding(horizontal = pageMargin),
            onClick = onLoginClick,
        )
    }
    item("bodian_quick_cards") {
        CloudQuickAccessRow(
            listOf(
                CloudQuickCardData(
                    key = "bodian_liked",
                    title = tr("liked_short", "喜欢"),
                    count = fond?.count?.takeIf { it > 0 },
                    artwork = fond?.artwork.orEmpty(),
                    fallbackIcon = MiuixIcons.Symbol.Music1.toImageVector(),
                    playable = true,
                    onClick = { if (fond != null) model.openBodianPlaylist(fond) else model.refreshBodian() },
                    onPlay = { if (fond != null) model.playCloudPlaylist(fond) else model.refreshBodian() },
                ),
            ),
            PaddingValues(horizontal = pageMargin),
        )
    }
    // 我的歌单：按用户要求放在今日精选上面。
    if (mine.isNotEmpty()) item("bodian_library_card") {
        CloudLibraryTabsCard(
            loggedIn = true,
            loginPrompt = "",
            onLogin = onLoginClick,
            createdPlaylists = mine,
            collectedPlaylists = emptyList(),
            savedAlbums = emptyList(),
            playlistsLoading = model.bodianLoading,
            playlistsFailed = false,
            playlistsHasMore = false,
            onLoadMorePlaylists = model::refreshBodian,
            albumsLoading = false,
            albumsFailed = false,
            albumsHasMore = false,
            onLoadMoreAlbums = {},
            onOpenPlaylist = model::openBodianPlaylist,
            onOpenAlbum = {},
            modifier = Modifier.padding(horizontal = pageMargin),
            onlyCreated = true,
        )
    }
    // 今日精选：波点的个性化歌单，每张卡片是一组现成歌曲。
    val featured = discover?.featured.orEmpty()
    if (featured.isNotEmpty()) {
        item("bodian_featured_title") {
            Box(Modifier.padding(horizontal = pageMargin)) {
                HomeSectionHeader(tr("today_for_you", "今日精选"))
            }
        }
        item("bodian_featured") {
            LazyRow(contentPadding = PaddingValues(horizontal = pageMargin), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                spotlightItems(
                    featured.map { item ->
                        CloudSpotlightCard(
                            key = "bodian-featured-${item.index}",
                            eyebrow = item.subtitle.ifBlank { tr("bodian_music", "波点音乐") },
                            title = item.title,
                            artwork = item.artwork,
                            onOpen = { model.openBodianFeatured(item) },
                            onPlay = { model.play(item.songs, 0) },
                        )
                    },
                    bannerTheme = null,
                    isBlurBg = false,
                )
            }
        }
    }
    if (singles != null && discover?.singles?.isNotEmpty() == true) item("bodian_singles") {
        CloudSinglesSection(model = model, state = singles, horizontalPadding = pageMargin, showTitle = true)
    }
    // 推荐歌单：接口按分类分组返回，第一组固定标题为推荐歌单，其余沿用分类名。
    discover?.groups.orEmpty().filter { it.second.isNotEmpty() }.forEachIndexed { index, (title, playlists) ->
        item("bodian_group_title_$index") {
            Box(Modifier.padding(horizontal = pageMargin)) {
                HomeSectionHeader(if (index == 0) tr("recommended_playlists", "推荐歌单") else title)
            }
        }
        item("bodian_group_$index") {
            LazyRow(contentPadding = PaddingValues(horizontal = pageMargin), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                items(playlists, key = { "bodian-playlist-${it.id}" }) { playlist ->
                    CloudFeatureCard(playlist.name, playlist.artwork, Modifier.width(142.dp)) {
                        model.openBodianPlaylist(playlist)
                    }
                }
            }
        }
    }
    if (model.bodianDiscoverFailed) {
        item("bodian_discover_failed") {
            Box(Modifier.padding(horizontal = pageMargin)) {
                CloudPagingFooter(model.bodianDiscoverLoading, true, onRetry)
            }
        }
    }
}

private data class CloudQuickCardData(
    val key: String,
    val title: String,
    val count: Int? = null,
    val artwork: String = "",
    val fallbackIcon: ImageVector,
    val playable: Boolean = false,
    val onClick: () -> Unit,
    val onPlay: (() -> Unit)? = null,
)

@Composable
private fun CloudAccountHeaderCard(
    avatar: String,
    name: String,
    idLabel: String,
    vipInfo: CloudVipInfo,
    showVipLevel: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    SeamlessCard(modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(26.dp))
                .clickable(onClick = onClick)
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (avatar.isNotBlank()) {
                Artwork(avatar, Modifier.padding(end = 14.dp).size(48.dp), circular = true)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = name,
                    style = MiuixTheme.textStyles.headline2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val shouldShowVip = showVipLevel && vipInfo.label.isNotBlank()
                if (shouldShowVip) {
                    CloudVipBadgeBox(vipInfo)
                } else if (idLabel.isNotBlank()) {
                    Text(
                        text = idLabel,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Image(
                imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
                contentDescription = null,
                modifier = Modifier.padding(start = 8.dp).size(18.dp),
                colorFilter = ColorFilter.tint(MiuixTheme.colorScheme.onSurfaceVariantSummary),
            )
        }
    }
}

@Composable
internal fun CloudVipBadgeBox(vipInfo: CloudVipInfo, modifier: Modifier = Modifier) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val (accent, container) = when (vipInfo.tier) {
        "svip" -> if (dark) Color(0xFFFFD580) to Color(0xFF3E2E14) else Color(0xFF9A6300) to Color(0xFFFFF2D6)
        "vip" -> if (dark) Color(0xFFFF9E9E) to Color(0xFF3D1E20) else Color(0xFFB3261E) to Color(0xFFFFE5E4)
        "qq_svip" -> if (dark) Color(0xFFFFD580) to Color(0xFF3B2E12) else Color(0xFF8F6200) to Color(0xFFFFF3D1)
        "qq_green" -> if (dark) Color(0xFF7BE3A1) to Color(0xFF153823) else Color(0xFF137333) to Color(0xFFE0F7E9)
        else -> MiuixTheme.colorScheme.primary to MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
    }
    val text = if (vipInfo.level > 0) "${vipInfo.label} · Lv.${vipInfo.level}" else vipInfo.label
    val shape = RoundedCornerShape(6.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(container)
            .border(0.75.dp, accent.copy(alpha = 0.45f), shape)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

@Composable
private fun CloudQuickAccessRow(
    cards: List<CloudQuickCardData>,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    LazyRow(
        modifier = Modifier.fillMaxWidth(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(cards, key = { it.key }) { card ->
            CloudQuickAccessCard(card)
        }
    }
}

@Composable
private fun CloudQuickAccessCard(data: CloudQuickCardData) {
    val scheme = MiuixTheme.colorScheme
    SeamlessCard(
        modifier = Modifier
            .width(152.dp)
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = data.onClick),
        cornerRadius = 22.dp,
        insideMargin = PaddingValues(14.dp),
    ) {
        Column {
            StackedCoverThumb(
                artwork = data.artwork,
                fallbackIcon = data.fallbackIcon,
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = data.title,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (data.count != null) {
                        Text(
                            text = data.count.toString(),
                            fontSize = 13.5.sp,
                            color = scheme.onSurfaceVariantSummary,
                            maxLines = 1,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(scheme.onSurface.copy(alpha = 0.07f))
                        .clickable(onClick = data.onPlay ?: data.onClick),
                    contentAlignment = Alignment.Center,
                ) {
                    if (data.playable) {
                        Image(
                            painter = painterResource(R.drawable.ic_player_play),
                            contentDescription = tr("play", "播放"),
                            modifier = Modifier.size(13.dp),
                            colorFilter = ColorFilter.tint(scheme.onSurface.copy(alpha = 0.85f)),
                        )
                    } else {
                        Image(
                            imageVector = MiuixIcons.Symbol.ChevronForward.toImageVector(),
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            colorFilter = ColorFilter.tint(scheme.onSurface.copy(alpha = 0.72f)),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StackedCoverThumb(
    artwork: String,
    fallbackIcon: ImageVector,
) {
    val scheme = MiuixTheme.colorScheme
    Box(
        modifier = Modifier.width(94.dp).height(76.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = 18.dp)
                .size(width = 74.dp, height = 52.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(scheme.onSurface.copy(alpha = 0.055f)),
        )
        Box(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(x = 9.dp)
                .size(width = 74.dp, height = 64.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(scheme.onSurface.copy(alpha = 0.095f)),
        )
        if (artwork.isNotBlank()) {
            Artwork(
                uri = artwork,
                modifier = Modifier.size(76.dp),
                cornerRadius = 15.dp,
            )
        } else {
            Box(
                modifier = Modifier
                    .size(76.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(scheme.primaryContainer.copy(alpha = 0.45f)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    imageVector = fallbackIcon,
                    contentDescription = null,
                    modifier = Modifier.size(28.dp),
                    colorFilter = ColorFilter.tint(scheme.primary),
                )
            }
        }
    }
}

@Composable
private fun CloudLibraryTabsCard(
    loggedIn: Boolean,
    loginPrompt: String,
    onLogin: () -> Unit,
    createdPlaylists: List<CloudPlaylist>,
    collectedPlaylists: List<CloudPlaylist>,
    savedAlbums: List<CatalogAlbum>,
    playlistsLoading: Boolean,
    playlistsFailed: Boolean,
    playlistsHasMore: Boolean,
    onLoadMorePlaylists: () -> Unit,
    albumsLoading: Boolean,
    albumsFailed: Boolean,
    albumsHasMore: Boolean,
    onLoadMoreAlbums: () -> Unit,
    onOpenPlaylist: (CloudPlaylist) -> Unit,
    onOpenAlbum: (CatalogAlbum) -> Unit,
    modifier: Modifier = Modifier,
    emptyPlaylistMessage: String = tr("no_cloud_playlists", "暂无歌单"),
    // 波点没有收藏歌单和收藏专辑的接口，只显示自建歌单一个标签。
    onlyCreated: Boolean = false,
) {
    val tabs = if (onlyCreated) {
        listOf(tr("created_playlists", "自建歌单"))
    } else {
        listOf(
            tr("created_playlists", "自建歌单"),
            tr("collected_playlists", "收藏歌单"),
            tr("saved_albums", "收藏专辑"),
        )
    }
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { tabs.size })
    val scope = rememberCoroutineScope()
    val chipRequesters = remember(tabs.size) { List(tabs.size) { BringIntoViewRequester() } }
    LaunchedEffect(pagerState, chipRequesters) {
        snapshotFlow { pagerState.settledPage }.drop(1).collectLatest { page ->
            chipRequesters[page].bringIntoView()
        }
    }

    SeamlessCard(modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
        Column(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 6.dp)) {
            AuraMochiTheme {
                if (tabs.size > 1) MochiChipGroup(modifier = Modifier.fillMaxWidth().selectableGroup()) {
                    tabs.forEachIndexed { index, label ->
                        MochiChip(
                            label = label,
                            selected = pagerState.currentPage == index,
                            modifier = Modifier.bringIntoViewRequester(chipRequesters[index]),
                            onClick = {
                                if (pagerState.targetPage != index) {
                                    scope.launch { pagerState.animateScrollToPage(index) }
                                }
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(if (tabs.size > 1) 6.dp else 0.dp))
            HorizontalPager(
                state = pagerState,
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth(),
            ) { page ->
                Column(Modifier.fillMaxWidth()) {
                    if (!loggedIn) {
                        Preference(loginPrompt, onClick = onLogin)
                    } else {
                        when (page) {
                            0 -> {
                                createdPlaylists.forEach { playlist ->
                                    ArrowPreference(
                                        title = playlist.name,
                                        summary = "${playlist.count} ${tr("song_count", "首歌曲")}",
                                        onClick = { onOpenPlaylist(playlist) },
                                        startAction = {
                                            Artwork(
                                                playlist.artwork,
                                                Modifier.padding(end = 12.dp).size(48.dp),
                                                cornerRadius = ListArtworkCornerRadius,
                                            )
                                        },
                                    )
                                }
                                if (createdPlaylists.isEmpty() && !playlistsLoading) {
                                    Text(
                                        emptyPlaylistMessage,
                                        Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                                if (playlistsHasMore || playlistsLoading || playlistsFailed) {
                                    CloudPagingFooter(playlistsLoading, playlistsFailed, onLoadMorePlaylists)
                                }
                            }
                            1 -> {
                                collectedPlaylists.forEach { playlist ->
                                    ArrowPreference(
                                        title = playlist.name,
                                        summary = "${playlist.count} ${tr("song_count", "首歌曲")}",
                                        onClick = { onOpenPlaylist(playlist) },
                                        startAction = {
                                            Artwork(
                                                playlist.artwork,
                                                Modifier.padding(end = 12.dp).size(48.dp),
                                                cornerRadius = ListArtworkCornerRadius,
                                            )
                                        },
                                    )
                                }
                                if (collectedPlaylists.isEmpty() && !playlistsLoading) {
                                    Text(
                                        tr("no_collected_playlists", "暂无收藏歌单"),
                                        Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                                if (playlistsHasMore || playlistsLoading || playlistsFailed) {
                                    CloudPagingFooter(playlistsLoading, playlistsFailed, onLoadMorePlaylists)
                                }
                            }
                            else -> {
                                savedAlbums.forEach { album ->
                                    ArrowPreference(
                                        title = album.title,
                                        summary = album.artist,
                                        onClick = { onOpenAlbum(album) },
                                        startAction = {
                                            Artwork(
                                                album.artwork,
                                                Modifier.padding(end = 12.dp).size(48.dp),
                                                cornerRadius = ListArtworkCornerRadius,
                                            )
                                        },
                                    )
                                }
                                if (savedAlbums.isEmpty() && !albumsLoading) {
                                    Text(
                                        tr("no_saved_albums", "暂无收藏的专辑"),
                                        Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    )
                                }
                                if (albumsHasMore || albumsLoading || albumsFailed) {
                                    CloudPagingFooter(albumsLoading, albumsFailed, onLoadMoreAlbums)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun CloudFollowsPage(model: AuraViewModel, padding: PaddingValues) {
    val user = model.account?.takeIf { model.cloudEnabled } ?: return
    val follows = remember(user.userId) { mutableStateListOf<CloudFollow>() }
    var offset by remember(user.userId) { mutableIntStateOf(0) }
    var hasMore by remember(user.userId) { mutableStateOf(true) }
    var loading by remember(user.userId) { mutableStateOf(true) }
    var failed by remember(user.userId) { mutableStateOf(false) }
    var request by remember(user.userId) { mutableIntStateOf(0) }
    LaunchedEffect(user.userId, request) {
        loading = true
        failed = false
        val page = cloudSection { model.app.api.follows(user.userId, offset) }
        if (page == null) failed = true
        else {
            val existing = follows.mapTo(hashSetOf()) { it.userId }
            follows.addAll(page.items.filter { existing.add(it.userId) })
            offset = page.nextOffset
            hasMore = page.hasMore
        }
        loading = false
    }
    val listState = rememberLazyListState()
    var wasEmpty by remember(user.userId) { mutableStateOf(follows.isEmpty()) }
    LaunchedEffect(follows.isEmpty()) {
        if (wasEmpty && follows.isNotEmpty() && listState.firstVisibleItemIndex > 0) {
            listState.scrollToItem(0)
        }
        wasEmpty = follows.isEmpty()
    }
    LazyColumn(pageContentModifier(), state = listState, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(follows, key = { it.userId }) { follow ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Artwork(follow.avatar, Modifier.size(46.dp), circular = true)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(follow.nickname, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (follow.signature.isNotBlank()) Text(
                        follow.signature,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (loading || failed || hasMore) item(if (follows.isEmpty()) "initial_more" else "more") {
            CloudPagingFooter(loading, failed) { if (!loading) request++ }
        } else if (follows.isEmpty()) item("empty") {
            Text(tr("no_follows", "暂无关注"), color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

/** QQ Music section of the Cloud tab: account/service entry, quick cards, Neutral Pills library card, then recommendations. */
private fun androidx.compose.foundation.lazy.LazyListScope.qqSection(
    model: AuraViewModel,
    showVipLevel: Boolean,
    pageMargin: androidx.compose.ui.unit.Dp,
    loginQq: () -> Unit,
    openQqPurchased: () -> Unit,
    openCharts: () -> Unit,
) {
    val qqUser = model.qqAccount
    val hasUser = qqUser != null || model.app.qqUin.isNotBlank() || model.app.qqCookie.isNotBlank()
    val likedQqPlaylist = model.qqPlaylists.firstOrNull { it.specialType == 5 }
    val qqOwnerId = qqUser?.userId ?: model.app.qq.userUin().toLongOrNull() ?: 0L
    val createdQqPlaylists = model.qqPlaylists.filter {
        it.id != likedQqPlaylist?.id && (qqOwnerId <= 0L || it.creatorId == qqOwnerId)
    }
    val collectedQqPlaylists = model.qqPlaylists.filter {
        it.id != likedQqPlaylist?.id && qqOwnerId > 0L && it.creatorId != qqOwnerId
    }

    item("qq_account") {
        CloudAccountHeaderCard(
            avatar = qqAccountAvatar(qqUser),
            name = qqUser?.nickname ?: tr("qq_music", "QQ音乐"),
            idLabel = qqUser?.takeIf { it.userId > 0L }?.let { "QQ ${it.userId}" }.orEmpty(),
            vipInfo = model.qqVipInfo,
            showVipLevel = showVipLevel,
            modifier = Modifier.padding(horizontal = pageMargin),
            onClick = loginQq,
        )
    }
    item("qq_quick_cards") {
        val qqCards = listOf(
            CloudQuickCardData(
                key = "qq_liked",
                title = tr("liked_short", "喜欢"),
                count = likedQqPlaylist?.count?.takeIf { it > 0 },
                artwork = likedQqPlaylist?.artwork.orEmpty(),
                fallbackIcon = MiuixIcons.Symbol.Music1.toImageVector(),
                playable = true,
                onClick = {
                    when {
                        !hasUser -> loginQq()
                        likedQqPlaylist != null -> model.openCloudPlaylist(likedQqPlaylist)
                        else -> model.refreshQq()
                    }
                },
                onPlay = {
                    when {
                        !hasUser -> loginQq()
                        likedQqPlaylist != null -> model.playCloudPlaylist(likedQqPlaylist)
                        else -> model.refreshQq()
                    }
                },
            ),
            CloudQuickCardData(
                key = "qq_charts",
                title = tr("charts", "排行榜"),
                count = null,
                artwork = model.qqCharts.firstOrNull()?.charts?.firstOrNull()?.playlist?.artwork.orEmpty(),
                fallbackIcon = MiuixIcons.Symbol.Notes.toImageVector(),
                playable = false,
                onClick = openCharts,
            ),
            CloudQuickCardData(
                key = "qq_purchased",
                title = tr("purchased_music", "已购"),
                count = (model.qqPurchasedAlbums.size + model.qqPurchasedSongs.size).takeIf { it > 0 },
                artwork = model.qqPurchasedAlbums.firstOrNull()?.artwork?.takeIf { it.isNotBlank() }
                    ?: model.qqPurchasedSongs.firstOrNull()?.artwork.orEmpty(),
                fallbackIcon = MiuixIcons.Symbol.Album1.toImageVector(),
                playable = true,
                onClick = { if (!hasUser) loginQq() else openQqPurchased() },
                onPlay = {
                    when {
                        !hasUser -> loginQq()
                        model.qqPurchasedSongs.isNotEmpty() -> model.play(model.qqPurchasedSongs, 0)
                        model.qqPurchasedAlbums.isNotEmpty() -> model.openCatalogAlbum(model.qqPurchasedAlbums.first().toCatalogAlbum())
                        else -> openQqPurchased()
                    }
                },
            ),
        )
        CloudQuickAccessRow(qqCards, PaddingValues(horizontal = pageMargin))
    }
    item("qq_library_card") {
        CloudLibraryTabsCard(
            loggedIn = hasUser,
            loginPrompt = tr("qq_login_required", "请先登录 QQ音乐"),
            onLogin = loginQq,
            createdPlaylists = createdQqPlaylists,
            collectedPlaylists = collectedQqPlaylists,
            savedAlbums = model.qqSubscribedAlbums,
            playlistsLoading = model.qqLoading,
            playlistsFailed = model.qqFailed,
            playlistsHasMore = false,
            onLoadMorePlaylists = model::refreshQq,
            albumsLoading = model.qqLoading,
            albumsFailed = false,
            albumsHasMore = false,
            onLoadMoreAlbums = model::refreshQq,
            onOpenPlaylist = model::openCloudPlaylist,
            onOpenAlbum = model::openCatalogAlbum,
            modifier = Modifier.padding(horizontal = pageMargin),
            emptyPlaylistMessage = if (model.qqFailed) model.qqMessage else tr("no_qq_playlists", "暂无 QQ音乐 歌单"),
        )
    }
    if (model.qqRecommended.isNotEmpty()) item("qq_recommended") {
        Box(Modifier.padding(horizontal = pageMargin)) {
            Group(tr("recommended_playlists", "推荐歌单")) {
                model.qqRecommended.take(12).forEach { playlist ->
                    ArrowPreference(
                        title = playlist.name,
                        summary = if (playlist.count > 0) "${playlist.count} ${tr("song_count", "首歌曲")}" else null,
                        onClick = { model.openCloudPlaylist(playlist) },
                        startAction = {
                            Artwork(
                                playlist.artwork,
                                Modifier.padding(end = 12.dp).size(48.dp),
                                cornerRadius = ListArtworkCornerRadius,
                            )
                        },
                    )
                }
            }
        }
    }
}

internal fun searchCategoryLabel(category: SearchCategory): String = when (category) {
    SearchCategory.ALL -> tr("search_all", "综合")
    SearchCategory.SONG -> tr("search_song", "单曲")
    SearchCategory.ALBUM -> tr("albums", "专辑")
    SearchCategory.ARTIST -> tr("artists", "艺术家")
    SearchCategory.LYRICS -> tr("lyrics", "歌词")
    SearchCategory.VOICE -> tr("search_voice", "声音")
    SearchCategory.BLOG -> tr("search_blog", "博客")
}
