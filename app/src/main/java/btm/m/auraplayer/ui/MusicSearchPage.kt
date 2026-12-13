// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur as contentBlur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.SearchCategory
import btm.m.auraplayer.data.SearchContentScope
import btm.m.auraplayer.ui.player.LocalSongActions
import btm.m.auraplayer.ui.player.SongActionRequest
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedCornerStyle
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Album1
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Mic
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiRefreshIndicator
import ui.feice.mochi.basic.MochiSearchBarDefaults
import ui.feice.mochi.basic.mochiRefreshHold
import ui.feice.mochi.basic.rememberMochiRefreshState
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.effect.content.MochiBlurCrossfade
import ui.feice.mochi.effect.content.MochiBlurTransitions
import ui.feice.mochi.effect.overscroll.rememberMochiOverscrollEffect
import ui.feice.mochi.theme.MochiTheme
import kotlin.math.roundToInt

private data class HomeSearchResult(
    val key: String,
    val title: String,
    val description: String,
    val category: SearchCategory,
    val artwork: String,
    val showVipBadge: Boolean = false,
    val onMore: (() -> Unit)? = null,
    val onClick: () -> Unit,
)

@Composable
internal fun MusicSearchPage(
    model: AuraViewModel,
    isActive: Boolean,
    onBack: () -> Unit,
) {
    val settings = model.settings.value
    val config = settings.search
    val query = model.searchQuery
    val cloud = model.searchCloud
    val category = model.searchCategory
    val scope = if (cloud) SearchContentScope.CLOUD else SearchContentScope.LOCAL
    val showScopeTabs = model.cloudEnabled && config.effectiveSources(settings.cloudDisabled).size > 1
    val categories = if (config.showCategoryTabs) config.categories(scope, model.activeSearchSource) else emptyList()
    val history = if (config.historyEnabled) model.searchHistory else emptyList()
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val searchFocus = remember { FocusRequester() }
    var confirmationVisible by remember { mutableStateOf(false) }
    var termToRemove by remember { mutableStateOf<String?>(null) }

    val dismiss = {
        focus.clearFocus()
        keyboard?.hide()
        onBack()
    }
    AppPage(
        title = tr("category_search_title", "搜索"),
        onBack = dismiss,
        compactTopBar = LocalAuraLayout.current.landscape,
        header = {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = LocalAuraLayout.current.pageMargin)
                    .padding(top = 4.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (showScopeTabs) {
                    AuraSegmentedControl(
                        tabs = listOf(tr("local", "本地"), tr("cloud", "云端")),
                        selected = if (cloud) 1 else 0,
                        height = 40.dp,
                    ) { index ->
                        val targetCloud = index == 1
                        if (isActive && targetCloud != cloud) model.changeSearchScope(targetCloud)
                    }
                }
                AuraMochiTheme {
                    MaterialMochiSearchBar(
                        query = query,
                        onQueryChange = model::search,
                        focusRequester = searchFocus,
                        enabled = isActive,
                        onSearch = {
                            if (isActive) {
                                model.recordSearchHistory()
                                focus.clearFocus()
                                keyboard?.hide()
                            }
                        },
                    )
                }
                SearchCategoryChips(categories, category, isActive, model::changeSearchCategory)
                if (cloud && model.cloudEnabled) {
                    val platforms = listOf("netease", "qq", "bodian")
                    val labels = listOf(
                        tr("netease", "网易云音乐"),
                        tr("qq_music", "QQ音乐"),
                        tr("bodian_music", "波点音乐"),
                    )
                    AuraSegmentedControl(
                        tabs = labels,
                        selected = platforms.indexOf(settings.cloudSearchSource).coerceAtLeast(0),
                        height = 36.dp,
                    ) { index ->
                        if (isActive) model.changeSearchSource(platforms[index])
                    }
                }
            }
        },
        overlay = {
            val term = termToRemove
            AuraConfirmationDialog(
                show = confirmationVisible && isActive,
                title = if (term == null) tr("search_history_clear_title", "清空搜索历史？")
                    else tr("search_history_remove_title", "删除这条搜索记录？"),
                summary = if (term == null) tr("search_history_clear_summary", "将移除所有已保存的最近搜索关键词")
                    else term,
                confirmLabel = if (term == null) tr("clear", "清空") else tr("delete", "删除"),
                onDismissRequest = { confirmationVisible = false },
                destructive = true,
                blurTransition = true,
            ) {
                if (term == null) model.clearSearchHistory() else model.removeSearchHistoryItem(term)
            }
        },
    ) { scaffoldPadding, _ ->
        val pageMargin = LocalAuraLayout.current.pageMargin
        val backdrop = LocalToolbarBackdrop.current
        val showSongActions = LocalSongActions.current
        val hits = model.searchHits
        val results = remember(hits, settings, backdrop, showSongActions, dismiss) {
            hits.map { hit ->
                val songForMenu = hit.song?.takeIf {
                    config.showResultMore && hit.kind != SearchCategory.ALBUM && hit.kind != SearchCategory.ARTIST
                }
                HomeSearchResult(
                    key = hit.key,
                    title = hit.title,
                    description = hit.subtitle,
                    category = hit.kind,
                    artwork = hit.artwork,
                    showVipBadge = hit.song?.shouldShowVipBadge(settings) == true,
                    onMore = songForMenu?.let { song -> { showSongActions(SongActionRequest(song, backdrop)) } },
                    onClick = {
                        model.openSearchHit(hit)
                        if (config.closeOnPlay && hit.kind in PlayableSearchCategories) dismiss()
                    },
                )
            }
        }

        key(query, cloud, category) {
            SearchContent(
                modifier = pageContentModifier().consumeWindowInsets(scaffoldPadding).imePadding(),
                padding = PaddingValues(
                    start = pageMargin,
                    top = scaffoldPadding.calculateTopPadding() + 8.dp,
                    end = pageMargin,
                    bottom = scaffoldPadding.calculateBottomPadding() + 24.dp,
                ),
                query = query,
                results = results,
                searching = model.searching,
                onRefresh = model::refreshSearch,
                onLoadMore = if (model.searchHasMore) model::loadMoreSearch else null,
                category = category,
                active = isActive,
                history = history,
                onSelectHistory = { term ->
                    model.search(term)
                    model.recordSearchHistory(term)
                },
                onRemoveHistory = { term ->
                    termToRemove = term
                    confirmationVisible = true
                },
                onClearHistory = {
                    termToRemove = null
                    confirmationVisible = true
                },
            )
        }
    }
}

// MochiSearchBar 0.3.0 does not expose its two surface modifiers. Keep its
// input layout and focus motion, with the same material surfaces as the COUI header.
@Composable
private fun MaterialMochiSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    focusRequester: FocusRequester,
    enabled: Boolean,
    onSearch: () -> Unit,
) {
    val colors = MochiTheme.colorScheme
    val textStyle = MochiTheme.textStyles.bodyLarge
    val height = MochiSearchBarDefaults.Height
    val shape = remember { Capsule(RoundedCornerStyle.Continuous) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var focused by remember { mutableStateOf(false) }
    val showCancel = focused && enabled
    val cancelProgress by animateFloatAsState(if (showCancel) 1f else 0f, MochiMotionTokens.Control)
    val cancelAlpha by animateFloatAsState(
        if (showCancel) 1f else 0f,
        if (showCancel) MochiMotionTokens.Fade else MochiMotionTokens.FadeOut,
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).height(height).clip(shape).headerSearchSurface(shape)
                .clickable(enabled = enabled, interactionSource = null, indication = null) {
                    if (focusRequester.requestFocus()) keyboard?.show()
                }.padding(start = 9.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(MiuixIcons.Symbol.Search.toImageVector(), null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f).focusRequester(focusRequester).onFocusChanged { focused = it.isFocused },
                enabled = enabled,
                singleLine = true,
                textStyle = textStyle.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                decorationBox = { field ->
                    Box(contentAlignment = Alignment.CenterStart) {
                androidx.compose.animation.AnimatedVisibility(query.isEmpty(), enter = fadeIn(), exit = fadeOut()) {
                            Text(
                                text = tr("category_search_placeholder", "搜索歌曲、艺术家或专辑"),
                                color = colors.onSurfaceVariant,
                                style = textStyle,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        field()
                    }
                },
            )
            Box(Modifier.size(width = 32.dp, height = height), contentAlignment = Alignment.CenterEnd) {
                androidx.compose.animation.AnimatedVisibility(query.isNotEmpty(), enter = fadeIn(), exit = fadeOut()) {
                    Box(
                        Modifier.fillMaxHeight().width(32.dp).clickable(enabled = enabled && query.isNotEmpty(),
                            role = Role.Button, interactionSource = null, indication = null,
                            onClick = { onQueryChange("") }),
                        contentAlignment = Alignment.CenterEnd,
                    ) {
                        Icon(
                            MiuixIcons.Symbol.Close1.toImageVector(), tr("category_search_clear", "清除"),
                            Modifier.size(18.dp).background(colors.onSurfaceVariant.copy(alpha = .6f), CircleShape)
                                .padding(4.dp),
                            tint = colors.surface,
                        )
                    }
                }
            }
        }
        if (showCancel || cancelProgress > 0f || cancelAlpha > 0f) {
            Box(Modifier.layout { measurable, constraints ->
                val button = measurable.measure(constraints.copy(minWidth = 0))
                val width = (button.width * cancelProgress.coerceIn(0f, 1f)).roundToInt()
                layout(width, button.height) { button.placeRelative(0, 0) }
            }.graphicsLayer {
                alpha = cancelAlpha
                val scale = .6f + .4f * cancelProgress.coerceIn(0f, 1f)
                scaleX = scale
                scaleY = scale
            }.padding(start = 8.dp)) {
                Box(
                    Modifier.size(height).clip(shape).headerSearchSurface(shape)
                        .clickable(enabled = showCancel, role = Role.Button,
                            interactionSource = null, indication = null) {
                            onQueryChange("")
                            focus.clearFocus()
                            keyboard?.hide()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(MiuixIcons.Symbol.Close1.toImageVector(), tr("cancel", "取消"),
                        Modifier.size(12.dp), tint = colors.onSurface)
                }
            }
        }
    }
}

private val PlayableSearchCategories = setOf(SearchCategory.SONG, SearchCategory.LYRICS, SearchCategory.VOICE)
private const val SearchRefreshSpacerKey = "search_refresh_spacer"

@Composable
private fun SearchCategoryChips(
    categories: List<SearchCategory>,
    selected: SearchCategory,
    enabled: Boolean,
    onSelect: (SearchCategory) -> Unit,
) {
    val transition = updateTransition(categories, label = "searchCategories")
    val visible = SearchCategory.entries.filter { it in transition.currentState || it in transition.targetState }
    if (visible.isEmpty()) return
    AuraMochiTheme {
        MochiChipGroup(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            contentPadding = PaddingValues(0.dp),
            bleed = LocalAuraLayout.current.pageMargin,
        ) {
            for (category in visible) key(category) {
                transition.AnimatedVisibility(
                    visible = { category in it },
                    enter = fadeIn(tween(200)) + expandHorizontally(tween(240), expandFrom = Alignment.Start),
                    exit = fadeOut(tween(180)) + shrinkHorizontally(tween(240), shrinkTowards = Alignment.Start),
                ) {
                    val blur by this.transition.animateFloat(label = "chipBlur") {
                        if (it == EnterExitState.Visible) 0f else 6f
                    }
                    val bringIntoView = remember { BringIntoViewRequester() }
                    LaunchedEffect(selected) {
                        if (selected == category) bringIntoView.bringIntoView()
                    }
                    MochiChip(
                        label = searchCategoryLabel(category),
                        selected = category == selected,
                        onClick = { if (enabled && category in categories && category != selected) onSelect(category) },
                        modifier = Modifier.bringIntoViewRequester(bringIntoView).contentBlur(blur.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchContent(
    modifier: Modifier,
    padding: PaddingValues,
    query: String,
    results: List<HomeSearchResult>,
    searching: Boolean,
    onRefresh: suspend () -> Unit,
    onLoadMore: (() -> Unit)?,
    category: SearchCategory,
    active: Boolean,
    history: List<String>,
    onSelectHistory: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    onClearHistory: () -> Unit,
) {
    val listState = rememberLazyListState()
    val canRefresh = query.isNotBlank()
    val overscroll = rememberMochiOverscrollEffect()
    val refresh = rememberMochiRefreshState(overscroll, listState, onRefresh.takeIf { canRefresh && active })
    // Compose needs at least one scrollable pixel to pass short lists' drags to Mochi.
    val refreshSpacerHeight by remember(listState) {
        derivedStateOf {
            val layout = listState.layoutInfo
            val first = layout.visibleItemsInfo.firstOrNull() ?: return@derivedStateOf 0
            val last = layout.visibleItemsInfo.lastOrNull { it.key != SearchRefreshSpacerKey }
                ?: return@derivedStateOf 0
            if (first.index != 0 || last.index < layout.totalItemsCount - 2) return@derivedStateOf 0
            val contentHeight = last.offset + last.size - first.offset
            (layout.viewportSize.height - layout.beforeContentPadding - layout.afterContentPadding -
                contentHeight + 1).coerceAtLeast(0)
        }
    }
    val groups = remember(results, category) {
        if (category == SearchCategory.ALL) results.groupBy { it.category }.toSortedMap()
        else mapOf(category to results)
    }
    Box(modifier.clipToBounds()) {
        LazyColumn(
            Modifier.fillMaxSize().then(if (canRefresh) Modifier.mochiRefreshHold(refresh) else Modifier),
            state = listState,
            contentPadding = padding,
            userScrollEnabled = active,
            overscrollEffect = overscroll.takeIf { canRefresh },
        ) {
            when {
                query.isBlank() -> item("history") {
                    MochiBlurCrossfade(
                        targetState = history,
                        transition = MochiBlurTransitions.Subtle,
                        contentAlignment = Alignment.TopStart,
                    ) { snapshot ->
                        if (snapshot.isNotEmpty()) {
                            val interactive = active && snapshot == history
                            Column(Modifier.fillMaxWidth()) {
                                SearchHistoryHeading(interactive, onClearHistory)
                                Column(
                                    Modifier.fillMaxWidth().clip(SmoothRoundedCornerShape(22.dp))
                                        .background(MiuixTheme.colorScheme.surfaceContainer),
                                ) {
                                    snapshot.forEach { term ->
                                        SearchHistoryRow(term, interactive, { onSelectHistory(term) }, { onRemoveHistory(term) })
                                    }
                                }
                            }
                        }
                    }
                }
                results.isEmpty() && searching -> item("loading") {
                    if (!refresh.isRefreshing) SearchLoading(Modifier.padding(top = 40.dp))
                }
                results.isEmpty() -> item("empty") {
                    SearchStatus(
                        tr("category_search_no_results", "没有找到匹配的音乐"),
                        detail = tr("search_refine_query", "试试缩短关键词或换个词。"),
                    )
                }
                else -> {
                    groups.entries.forEachIndexed { groupIndex, (kind, rows) ->
                        if (category == SearchCategory.ALL) {
                            item("heading:${kind.name}") {
                                Text(
                                    searchCategoryLabel(kind),
                                    modifier = Modifier.padding(start = 4.dp, bottom = 8.dp, top = if (groupIndex == 0) 0.dp else 16.dp)
                                        .semantics { heading() },
                                    style = MiuixTheme.textStyles.title4,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                        itemsIndexed(rows, key = { _, result -> result.key }) { index, result ->
                            SearchGroupRow(index == 0, index == rows.lastIndex) {
                                SearchResultRow(result, enabled = active)
                            }
                        }
                    }
                    if (onLoadMore != null) {
                        item("loadMore") {
                            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                                if (searching) {
                                    if (!refresh.isRefreshing) SearchLoading(Modifier.padding(top = 16.dp))
                                } else SearchTextAction(tr("load_more", "加载更多"), active, onLoadMore)
                            }
                        }
                    }
                }
            }
            if (canRefresh) {
                item(SearchRefreshSpacerKey) {
                    Spacer(Modifier.fillMaxWidth().layout { measurable, constraints ->
                        val spacer = measurable.measure(constraints.copy(minHeight = 0))
                        layout(spacer.width, refreshSpacerHeight) { spacer.place(0, 0) }
                    })
                }
            }
        }
        if (canRefresh && (refresh.isRefreshing || overscroll.offset.y > 0f)) {
            MochiRefreshIndicator(refresh, Modifier.align(Alignment.TopCenter).padding(top = padding.calculateTopPadding()),
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun SearchGroupRow(
    first: Boolean,
    last: Boolean,
    content: @Composable () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val radius = 22.dp
    val shape = when {
        first && last -> SmoothRoundedCornerShape(radius)
        first -> RoundedCornerShape(topStart = radius, topEnd = radius)
        last -> RoundedCornerShape(bottomStart = radius, bottomEnd = radius)
        else -> RectangleShape
    }
    Box(Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer)) { content() }
}

@Composable
private fun SearchHistoryHeading(enabled: Boolean, onClear: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(start = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            tr("search_history_title", "搜索历史"),
            modifier = Modifier.weight(1f).semantics { heading() },
            style = MiuixTheme.textStyles.title4,
            fontWeight = FontWeight.SemiBold,
            color = MiuixTheme.colorScheme.onSurface,
        )
        SearchTextAction(tr("clear", "清空"), enabled, onClear)
    }
}

@Composable
private fun SearchHistoryRow(term: String, enabled: Boolean, onSelect: () -> Unit, onRemove: () -> Unit) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(enabled = enabled, onClick = onSelect)
            .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            term,
            modifier = Modifier.weight(1f).padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            style = MiuixTheme.textStyles.body1, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        IconButton(onClick = onRemove, enabled = enabled, modifier = Modifier.size(48.dp)) {
            Icon(
                MiuixIcons.Symbol.Close1.toImageVector(), tr("remove", "移除"),
                tint = colors.onSurfaceVariantSummary, modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
private fun SearchResultRow(result: HomeSearchResult, enabled: Boolean) {
    val colors = MiuixTheme.colorScheme
    val navigates = result.category in setOf(SearchCategory.ALBUM, SearchCategory.ARTIST, SearchCategory.BLOG)
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled, onClick = result.onClick).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).heightIn(min = 70.dp)
                .padding(start = 12.dp, end = 8.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SearchResultArtwork(result)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    result.title, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.Medium,
                    color = colors.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (result.description.isNotBlank() || result.showVipBadge) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (result.showVipBadge) SongVipBadge(colors.primary)
                        if (result.description.isNotBlank()) {
                            Text(
                                result.description, style = MiuixTheme.textStyles.body2,
                                color = colors.onSurfaceVariantSummary,
                                maxLines = if (result.category == SearchCategory.LYRICS) 2 else 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            if (navigates) {
                Icon(
                    MiuixIcons.Symbol.ChevronForward.toImageVector(), contentDescription = null,
                    tint = colors.onSurfaceVariantSummary, modifier = Modifier.size(15.dp),
                )
            }
        }
        result.onMore?.let { openMore ->
            IconButton(onClick = openMore, enabled = enabled, modifier = Modifier.size(48.dp)) {
                Icon(
                    AuraMoreHorizontalIcon, tr("more", "更多"),
                    tint = colors.onSurfaceVariantSummary, modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun SearchResultArtwork(result: HomeSearchResult) {
    val colors = MiuixTheme.colorScheme
    val artist = result.category == SearchCategory.ARTIST
    val shape = if (artist) CircleShape else SmoothRoundedCornerShape(ListArtworkCornerRadius)
    if (result.artwork.isNotBlank()) {
        Artwork(
            result.artwork, Modifier.size(52.dp), circular = artist, adaptIrregular = false,
            shape = shape, useMemoryPlaceholderScan = false, useLocalThumbnail = true,
        )
    } else {
        Box(Modifier.size(52.dp).background(colors.primaryContainer, shape), contentAlignment = Alignment.Center) {
            val icon = when (result.category) {
                SearchCategory.ARTIST -> MiuixIcons.Symbol.Mic
                SearchCategory.ALBUM -> MiuixIcons.Symbol.Album1
                SearchCategory.VOICE, SearchCategory.BLOG -> MiuixIcons.Symbol.Mic
                else -> MiuixIcons.Symbol.Music1
            }
            Icon(icon.toImageVector(), contentDescription = null, tint = colors.onPrimaryContainer, modifier = Modifier.size(22.dp))
        }
    }
}

@Composable
private fun SearchLoading(modifier: Modifier) {
    val colors = MiuixTheme.colorScheme
    Column(
        modifier.fillMaxWidth().padding(bottom = 18.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        MochiActivityIndicator(size = SearchStatusIconSize * 1.2f, color = colors.onSurfaceVariantSummary)
        Text(tr("searching", "正在搜索…"), style = MiuixTheme.textStyles.body1, color = colors.onSurface)
    }
}

private val SearchStatusIconSize = 21.dp

@Composable
private fun SearchStatus(title: String, detail: String? = null) {
    val colors = MiuixTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 18.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).background(colors.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(
                MiuixIcons.Symbol.Search.toImageVector(), contentDescription = null,
                tint = colors.onPrimaryContainer, modifier = Modifier.size(SearchStatusIconSize),
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MiuixTheme.textStyles.body1, color = colors.onSurface)
            if (detail != null) Text(detail, style = MiuixTheme.textStyles.body2, color = colors.onSurfaceVariantSummary)
        }
    }
}

@Composable
private fun SearchTextAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.heightIn(min = 48.dp).clip(SmoothRoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.primary)
    }
}
