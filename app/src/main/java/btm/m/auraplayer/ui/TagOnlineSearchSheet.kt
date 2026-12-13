package btm.m.auraplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.tags.*
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.Music1
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.symbol.toImageVector
import ui.feice.mochi.basic.*
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme
import java.util.Locale

@Composable
internal fun TagOnlineSearchSheet(
    show: Boolean,
    initialTitle: String,
    initialArtist: String,
    initialAlbum: String,
    currentDraft: AudioTagDocument?,
    onDismiss: () -> Unit,
    onPreviewCoverUrl: (String, String) -> Unit,
    onApply: (fields: Map<AudioTagField, String>, cover: TagCover?) -> Unit,
) {
    val scope = rememberCoroutineScope()

    val defaultQuery = remember(initialTitle, initialArtist, initialAlbum) {
        listOf(initialTitle.trim(), initialArtist.trim()).filter { it.isNotEmpty() }.joinToString(" ")
            .ifBlank { initialAlbum.trim() }
    }

    var queryText by remember { mutableStateOf("") }
    var submittedQuery by remember { mutableStateOf("") }
    var selectedSource by remember { mutableStateOf(OnlineMetadataSource.NETEASE) }
    var resultsCache by remember { mutableStateOf<Map<Pair<OnlineMetadataSource, String>, List<OnlineTagCandidate>>>(emptyMap()) }
    var errorCache by remember { mutableStateOf<Map<Pair<OnlineMetadataSource, String>, String>>(emptyMap()) }
    var searchingKeys by remember { mutableStateOf<Set<Pair<OnlineMetadataSource, String>>>(emptySet()) }

    var selectedCandidate by remember { mutableStateOf<OnlineTagCandidate?>(null) }
    var enriching by remember { mutableStateOf(false) }
    var includeCover by remember { mutableStateOf(true) }
    var selectedFields by remember { mutableStateOf<Set<AudioTagField>>(emptySet()) }
    var applying by remember { mutableStateOf(false) }
    var applyError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(show) {
        if (show) {
            selectedCandidate = null
            applyError = null
            if (queryText.isBlank() && defaultQuery.isNotBlank()) {
                queryText = defaultQuery
                submittedQuery = defaultQuery
            } else if (submittedQuery.isBlank() && queryText.isNotBlank()) {
                submittedQuery = queryText.trim()
            }
        }
    }

    fun triggerSearch(source: OnlineMetadataSource, query: String, force: Boolean = false) {
        val clean = query.trim()
        if (clean.isEmpty()) return
        val key = source to clean
        if (key in searchingKeys || (!force && resultsCache.containsKey(key))) return
        searchingKeys = searchingKeys + key
        errorCache = errorCache - key
        scope.launch {
            try {
                val items = OnlineTagMetadataClient.search(source, clean)
                resultsCache = resultsCache + (key to items)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                errorCache = errorCache + (key to tr("tag_online_search_failed", "搜索失败，请检查网络或切换其他数据源"))
            } finally {
                searchingKeys = searchingKeys - key
            }
        }
    }

    LaunchedEffect(show, selectedSource, submittedQuery) {
        if (show && submittedQuery.isNotBlank()) {
            triggerSearch(selectedSource, submittedQuery)
        }
    }

    LaunchedEffect(selectedCandidate?.source, selectedCandidate?.id) {
        val cand = selectedCandidate ?: return@LaunchedEffect
        applyError = null
        includeCover = cand.bestCoverUrl.isNotBlank()
        selectedFields = cand.availableFields().toSet()
        if (!cand.detailsLoaded) {
            enriching = true
            try {
                val enriched = OnlineTagMetadataClient.enrichDetails(cand)
                if (selectedCandidate?.id == cand.id && selectedCandidate?.source == cand.source) {
                    val newlyAvailable = enriched.availableFields().toSet() - cand.availableFields().toSet()
                    selectedCandidate = enriched
                    if (enriched.bestCoverUrl.isNotBlank() && cand.bestCoverUrl.isBlank()) {
                        includeCover = true
                    }
                    if (newlyAvailable.isNotEmpty()) {
                        selectedFields = selectedFields + newlyAvailable
                    }
                }
            } finally {
                enriching = false
            }
        }
    }


    val quickQueries = buildList {
        if (initialTitle.isNotBlank() && initialArtist.isNotBlank()) {
            add(tr("tag_query_title_artist", "歌名 + 歌手") to listOf(initialTitle.trim(), initialArtist.trim()).joinToString(" "))
        }
        if (initialTitle.isNotBlank()) {
            add(tr("tag_query_title_only", "仅歌名") to initialTitle.trim())
        }
        if (initialAlbum.isNotBlank() && initialAlbum.trim() != initialTitle.trim()) {
            add(tr("tag_query_album_only", "仅专辑") to initialAlbum.trim())
        }
    }
    val currentKey = selectedSource to submittedQuery
    val resultsState = rememberLazyListState()
    val candidate = selectedCandidate

    fun applySelection(candidate: OnlineTagCandidate, fields: List<AudioTagField>, downloadCover: Boolean) {
        if (applying) return
        val chosen = selectedFields.filter { it in fields }.associateWith(candidate::fieldValue)
        applying = true
        applyError = null
        scope.launch {
            try {
                val cover = if (downloadCover) {
                    OnlineTagMetadataClient.downloadCover(candidate.bestCoverUrl, candidate.coverUrl)
                } else null
                onApply(chosen, cover)
                onDismiss()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                applyError = tr("tag_online_cover_download_failed", "封面下载失败，可取消勾选封面或重试")
            } finally {
                applying = false
            }
        }
    }

    AuraMochiSheet(show, onDismiss, dismissEnabled = !applying) {
        val focus = LocalFocusManager.current
        fun submit(value: String, retry: Boolean = false) {
            val clean = value.trim()
            if (clean.isEmpty()) return
            focus.clearFocus()
            if (submittedQuery != clean) submittedQuery = clean
            else if (retry) triggerSearch(selectedSource, clean, force = true)
        }
        if (candidate == null) {
            OnlineSheetList(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = resultsState,
                header = {
                    AuraMochiSheetHeader(
                        title = tr("tag_fetch_online", "从互联网获取歌曲信息"),
                        onClose = onDismiss,
                        onConfirm = { submit(queryText, retry = true) },
                        confirmEnabled = queryText.isNotBlank(),
                        confirmLabel = tr("category_search_title", "搜索"),
                    )
                },
            ) {
                item("search") {
                    MochiTextField(
                        value = queryText,
                        onValueChange = { queryText = it },
                        placeholder = tr("tag_online_enter_query", "输入关键词以开始搜索"),
                        leading = {
                            Image(
                                MiuixIcons.Symbol.Search.toImageVector(),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                colorFilter = ColorFilter.tint(LocalContentColor.current),
                            )
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { submit(queryText, retry = true) }),
                    )
                }
                if (quickQueries.size > 1) {
                    item("presets") {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(quickQueries) { (label, value) ->
                                MochiChip(label, submittedQuery == value, onClick = {
                                    queryText = value
                                    submit(value)
                                })
                            }
                        }
                    }
                }
                item("sources") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(OnlineMetadataSource.entries, key = { it.id }) { source ->
                            MochiChip(
                                label = tr(source.labelKey, source.fallbackLabel),
                                selected = selectedSource == source,
                                onClick = {
                                    focus.clearFocus()
                                    selectedSource = source
                                },
                                leadingIcon = {
                                    Image(painterResource(source.iconRes), contentDescription = null, Modifier.size(16.dp))
                                },
                            )
                        }
                    }
                }
                val results = resultsCache[currentKey]
                val error = errorCache[currentKey]
                when {
                    currentKey in searchingKeys && results == null -> item("loading") {
                        OnlineSheetStatus(tr("tag_online_searching", "正在从 %s 搜索…")
                            .replace("%s", tr(selectedSource.labelKey, selectedSource.fallbackLabel)), loading = true)
                    }
                    error != null && results.isNullOrEmpty() -> item("error") {
                        OnlineSheetStatus(error, retry = { submit(submittedQuery, retry = true) })
                    }
                    results != null && results.isEmpty() -> item("empty") {
                        OnlineSheetStatus(tr("tag_online_no_results", "未找到匹配结果，可尝试简化关键词或切换其他数据源"))
                    }
                }
                items(results.orEmpty(), key = { "${it.source.id}:${it.id}" }) { result ->
                    val subtitle = listOf(result.artist, result.album).filter(String::isNotBlank).joinToString(" · ")
                    val details = buildList {
                        if (result.durationMs > 0L) add(formatDurationMs(result.durationMs))
                        if (result.year.isNotBlank()) add(result.year)
                        if (result.trackNumber.isNotBlank()) add("#${result.trackNumber}")
                    }.joinToString(" · ")
                    AuraSheetListCard(animateHeight = false) {
                        MochiSheetListRow(
                            title = result.title,
                            subtitle = listOf(subtitle, details).filter(String::isNotBlank).joinToString("\n").ifBlank { null },
                            leadingSize = 64.dp,
                            leadingStyle = MochiListLeadingStyle.Tile,
                            leading = { OnlineCover(result.coverUrl.ifBlank { result.highResCoverUrl }) },
                            chevron = true,
                            onClick = {
                                focus.clearFocus()
                                selectedCandidate = result
                            },
                        )
                    }
                }
            }
        } else {
            val fields = remember(candidate) { candidate.availableFields() }
            val hasCover = candidate.bestCoverUrl.isNotBlank()
            val downloadCover = hasCover && includeCover
            val selectedCount = selectedFields.count { it in fields } + if (downloadCover) 1 else 0
            val backLabel = tr("返回", "返回")
            BackHandler(enabled = show && !applying) { selectedCandidate = null }
            val detailState = rememberLazyListState()
            OnlineSheetList(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = detailState,
                header = {
                    AuraMochiSheetHeader(
                        title = tr("tag_online_preview_title", "预览与挑选"),
                        onClose = { selectedCandidate = null },
                        onConfirm = { applySelection(candidate, fields, downloadCover) },
                        confirmEnabled = !applying && selectedCount > 0,
                        confirmLabel = tr("tag_online_apply_count", "应用所选 (%d)").replace("%d", selectedCount.toString()),
                        navigationIcon = {
                            MochiBarIconButton(
                                onClick = { selectedCandidate = null },
                                enabled = !applying,
                                modifier = Modifier.semantics { contentDescription = backLabel },
                            ) {
                                Image(
                                    MiuixIcons.Symbol.ChevronBackward.toImageVector(),
                                    contentDescription = null,
                                    modifier = Modifier.size(22.dp),
                                    colorFilter = ColorFilter.tint(LocalContentColor.current),
                                )
                            }
                        },
                    )
                },
            ) {
                item("candidate") {
                    val source = tr(candidate.source.labelKey, candidate.source.fallbackLabel)
                    AuraSheetListCard {
                        MochiSheetListRow(
                            title = candidate.title,
                            subtitle = listOf(candidate.artist, candidate.album, source)
                                .filter(String::isNotBlank).joinToString(" · "),
                            leadingSize = 80.dp,
                            leadingStyle = MochiListLeadingStyle.Tile,
                            leading = { OnlineCover(candidate.bestCoverUrl) },
                            loading = enriching,
                            chevron = hasCover,
                            onClick = if (hasCover && !applying) {
                                { onPreviewCoverUrl(candidate.bestCoverUrl, "${candidate.title} · $source") }
                            } else null,
                        )
                        if (hasCover) {
                            val coverLabel = tr("tag_cover_short", "封面")
                            MochiSheetListRow(
                                title = coverLabel,
                                modifier = Modifier.semantics { toggleableState = ToggleableState(includeCover) },
                                enabled = !applying,
                                onClick = { includeCover = !includeCover },
                                trailing = { MochiCheckbox(includeCover, onCheckedChange = null, enabled = !applying) },
                            )
                        }
                    }
                }
                item("selection") {
                    val allFields = fields.toSet()
                    val emptyFields = fields.filter { currentDraft?.get(it).isNullOrBlank() }.toSet()
                    val emptyCover = hasCover && currentDraft?.cover == null
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            MochiChip(tr("select_all", "全选"), selectedFields == allFields && downloadCover == hasCover,
                                enabled = !applying, onClick = { selectedFields = allFields; includeCover = hasCover })
                        }
                        item {
                            MochiChip(tr("tag_online_fill_empty", "仅填充空白"), selectedFields == emptyFields && downloadCover == emptyCover,
                                enabled = !applying, onClick = { selectedFields = emptyFields; includeCover = emptyCover })
                        }
                        if (hasCover) item {
                            MochiChip(tr("tag_online_cover_only", "仅封面"), selectedFields.isEmpty() && includeCover,
                                enabled = !applying, onClick = { selectedFields = emptySet(); includeCover = true })
                        }
                    }
                }
                if (applying) item("applying") {
                    OnlineSheetStatus(tr("tag_online_applying", "正在获取封面…"), loading = true)
                }
                applyError?.let { error ->
                    item("apply_error") { Text(error, color = MochiTheme.colorScheme.error) }
                }
                item("fields") {
                    AuraSheetListCard {
                        for (field in fields) {
                            val newValue = candidate.fieldValue(field)
                            val currentValue = currentDraft?.get(field).orEmpty()
                            val checked = field in selectedFields
                            val newPreview = newValue.singleLinePreview(100)
                            val currentPreview = currentValue.takeIf { it.isNotBlank() && it != newValue }
                                ?.let { tr("tag_online_current_value", "当前: %s").replace("%s", it.singleLinePreview(60)) }
                            MochiSheetListRow(
                                title = tagFieldTitle(field),
                                modifier = Modifier.semantics { toggleableState = ToggleableState(checked) },
                                subtitle = listOfNotNull(newPreview, currentPreview).joinToString("\n"),
                                enabled = !applying,
                                onClick = { selectedFields = if (checked) selectedFields - field else selectedFields + field },
                                trailing = { MochiCheckbox(checked, onCheckedChange = null, enabled = !applying) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OnlineSheetList(
    modifier: Modifier,
    state: LazyListState,
    header: @Composable () -> Unit,
    content: LazyListScope.() -> Unit,
) {
    val background = MochiDefaults.sheetBackground()
    val useBlur = LocalAdvancedMaterialEnabled.current && isRuntimeShaderSupported()
    val backdrop = if (useBlur) rememberLayerBackdrop(backgroundColor = background) else null
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val headerHeight = with(LocalDensity.current) { headerHeightPx.toDp() }
    val scrolled = state.canScrollBackward

    Box(modifier) {
        LazyColumn(
            modifier = Modifier.fillMaxSize()
                .then(if (scrolled && backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier),
            state = state,
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = headerHeight + 12.dp,
                bottom = 16.dp + LocalAuraSheetBottomInset.current,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
        if (scrolled && headerHeightPx > 0) {
            val blurBand = headerHeight + 24.dp
            val fadeStart = headerHeight / blurBand
            Box(
                Modifier.fillMaxWidth().height(blurBand)
                    .then(
                        if (backdrop != null) {
                            Modifier.progressiveTextureBlur(
                                backdrop = backdrop,
                                shape = RectangleShape,
                                blurRadius = 18f,
                                gradient = ProgressiveBlur.Top.copy(startFraction = fadeStart),
                            )
                        } else Modifier,
                    )
                    .background(
                        Brush.verticalGradient(
                            0f to background.copy(alpha = .98f),
                            fadeStart to background.copy(alpha = if (useBlur) .84f else .94f),
                            1f to Color.Transparent,
                        ),
                    ),
            )
        }
        Box(Modifier.fillMaxWidth().onSizeChanged { headerHeightPx = it.height }) { header() }
    }
}

@Composable
private fun OnlineCover(url: String) {
    Box(
        Modifier.fillMaxSize().clip(MochiTheme.shapes.medium)
            .background(MochiTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (url.isNotBlank()) {
            AsyncImage(url, contentDescription = null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Image(
                MiuixIcons.Symbol.Music1.toImageVector(),
                contentDescription = null,
                modifier = Modifier.size(24.dp),
                colorFilter = ColorFilter.tint(MochiTheme.colorScheme.onSurfaceVariant),
            )
        }
    }
}

@Composable
private fun OnlineSheetStatus(text: String, loading: Boolean = false, retry: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (loading) MochiActivityIndicator()
        Text(text, color = MochiTheme.colorScheme.onSurfaceVariant, style = MochiTheme.textStyles.bodyMedium)
        if (retry != null) {
            MochiButton(retry, style = MochiButtonStyle.Tonal) { Text(tr("retry", "重试")) }
        }
    }
}

@Composable
internal fun TagFullCoverDialog(model: Any?, caption: String, onDismiss: () -> Unit) {
    AuraMochiSheet(show = model != null, onDismissRequest = onDismiss) {
        AuraMochiSheetHeader(
            title = tr("tag_cover_sheet_title", "歌曲封面"),
            onClose = onDismiss,
            onConfirm = null,
        )
        AuraMochiSheetContent {
            caption.takeIf(String::isNotBlank)?.let { Text(it, color = MochiTheme.colorScheme.onSurfaceVariant) }
            if (model != null) {
                AsyncImage(
                    model = model,
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                    contentScale = ContentScale.Fit,
                )
            }
        }
    }
}

private fun String.singleLinePreview(limit: Int): String =
    replace('\n', ' ').replace('\r', ' ').take(limit) + if (length > limit) "…" else ""

private fun formatDurationMs(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    return String.format(Locale.ROOT, "%02d:%02d", totalSeconds / 60L, totalSeconds % 60L)
}
