// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ColorFilter
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Copy
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.LlmRegenerationStatus
import btm.m.auraplayer.lyrics.LlmTranslationCache
import btm.m.auraplayer.lyrics.LlmTranslationCacheEntry
import btm.m.auraplayer.lyrics.LlmTranslationExportFormat
import btm.m.auraplayer.lyrics.LlmTranslationExporter
import btm.m.auraplayer.lyrics.LlmTranslationImporter
import btm.m.auraplayer.lyrics.LlmTranslator
import btm.m.auraplayer.lyrics.formatLlmCacheBytes
import btm.m.auraplayer.ui.navigation.InteractiveHighlight
import btm.m.auraplayer.ui.player.PlayerNavigationGeometry
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.shadow.Shadow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.FloatingToolbar
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.ToolbarPosition
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.navigation.MochiNavDefaults
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.theme.MochiTheme

private const val CacheActionsRoute = "actions"
private const val CacheLinesRoute = "translations"
private const val CacheLineRoute = "line"

@Composable
internal fun LlmRegenerationToast(model: AuraViewModel) {
    val toast = rememberMochiToastState()
    LaunchedEffect(model, toast) {
        model.llmRegenerationNotices.collect { notice ->
            val (title, icon) = when (notice.status) {
                LlmRegenerationStatus.Started ->
                    tr("llm_regenerate_started", "正在重新生成翻译…") to "refresh-circle"
                LlmRegenerationStatus.Succeeded ->
                    tr("llm_regenerate_success", "已重新生成翻译") to "checkmark-circle"
                LlmRegenerationStatus.Failed ->
                    tr("llm_regenerate_failed", "翻译生成失败") to "alert-circle"
                LlmRegenerationStatus.SetupRequired ->
                    tr("llm_regenerate_setup_required", "请先配置模型翻译") to "alert-circle"
            }
            toast.show(
                title = title,
                subtitle = notice.songTitle.ifBlank { tr("unknown_title", "未命名歌曲") },
                icon = { tint -> MochiIonicon(icon, style = MochiIconStyle.Filled, tint = tint) },
            )
            // A request can fail immediately, so give the start toast time to appear.
            if (notice.status == LlmRegenerationStatus.Started) delay(650)
        }
    }
    AuraMochiTheme {
        MochiToastHost(toast)
    }
}

@Composable
fun LlmTranslationCachePage(
    model: AuraViewModel,
    back: () -> Unit,
    isActive: Boolean = true,
) {
    val context = LocalContext.current
    val app = context.applicationContext as AuraApplication
    val store = app.llmTranslation
    val config by store.state.collectAsState()
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    var refreshTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(isActive) {
        if (isActive) refreshTick++
    }
    val entries by produceState(emptyList<LlmTranslationCacheEntry>(), refreshTick, model.llmRegenerationRevision) {
        value = withContext(Dispatchers.IO) { LlmTranslationCache.listEntries(context.cacheDir) }
    }
    val totalBytes = remember(entries) { entries.sumOf { it.sizeBytes } }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    val filteredEntries = remember(entries, searchQuery) {
        LlmTranslationCache.filter(entries, searchQuery)
    }

    var selectionMode by remember { mutableStateOf(false) }
    var selectedKeys by remember { mutableStateOf(emptySet<String>()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var pendingZipExport by remember { mutableStateOf<List<LlmTranslationCacheEntry>>(emptyList()) }

    var confirmClearAll by remember { mutableStateOf(false) }
    var selectedEntry by remember { mutableStateOf<LlmTranslationCacheEntry?>(null) }
    var pendingDeleteEntry by remember { mutableStateOf<LlmTranslationCacheEntry?>(null) }
    var showImportOptions by remember { mutableStateOf(false) }
    var showPasteImport by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }
    var importTextInvalid by remember { mutableStateOf(false) }
    var pendingImportEntries by remember { mutableStateOf<List<LlmTranslationCacheEntry>?>(null) }
    var exportTarget by remember { mutableStateOf<LlmTranslationCacheEntry?>(null) }
    var pendingExportFormat by remember { mutableStateOf<LlmTranslationExportFormat?>(null) }
    var pendingExportEntry by remember { mutableStateOf<LlmTranslationCacheEntry?>(null) }
    var cacheOperationInProgress by remember { mutableStateOf(false) }
    val busy by remember(model) { derivedStateOf { cacheOperationInProgress || model.llmRegenerationInProgress } }

    fun closeSelection() {
        selectionMode = false
        selectedKeys = emptySet()
    }

    fun toggleSelection(cacheKey: String) {
        selectedKeys = if (cacheKey in selectedKeys) selectedKeys - cacheKey else selectedKeys + cacheKey
    }

    LaunchedEffect(entries) {
        if (entries.isEmpty()) {
            closeSelection()
        } else {
            val valid = entries.mapTo(HashSet(), LlmTranslationCacheEntry::cacheKey)
            val pruned = selectedKeys.filterTo(LinkedHashSet()) { it in valid }
            if (pruned.size != selectedKeys.size) {
                selectedKeys = pruned
                if (pruned.isEmpty()) selectionMode = false
            }
        }
    }

    fun launchExport(
        entry: LlmTranslationCacheEntry,
        format: LlmTranslationExportFormat,
        launcher: androidx.activity.result.ActivityResultLauncher<String>,
    ) {
        pendingExportEntry = entry
        pendingExportFormat = format
        launcher.launch(LlmTranslationExporter.suggestedFileName(entry, format))
    }

    val handleExportResult: (Uri?) -> Unit = { uri ->
        val entry = pendingExportEntry
        val format = pendingExportFormat
        pendingExportEntry = null
        pendingExportFormat = null
        if (uri != null && entry != null && format != null) {
            scope.launch {
                val payload = LlmTranslationExporter.export(entry, format)
                val ok = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { stream ->
                            stream.write(payload.toByteArray(Charsets.UTF_8))
                        } ?: error("Cannot open output stream")
                    }.isSuccess
                }
                Toast.makeText(
                    context,
                    if (ok) tr("llm_cache_exported", "翻译已导出") else tr("llm_cache_export_failed", "导出失败，请重试"),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val jsonExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(LlmTranslationExportFormat.JSON.mimeType),
        handleExportResult,
    )
    val mdExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(LlmTranslationExportFormat.MARKDOWN.mimeType),
        handleExportResult,
    )
    val txtExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(LlmTranslationExportFormat.TXT.mimeType),
        handleExportResult,
    )

    val zipExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val selected = pendingZipExport
        pendingZipExport = emptyList()
        if (uri == null || selected.isEmpty()) return@rememberLauncherForActivityResult
        cacheOperationInProgress = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        LlmTranslationExporter.writeZip(selected, out)
                    } ?: error("unable to create zip")
                }.isSuccess
            }
            cacheOperationInProgress = false
            if (ok) {
                Toast.makeText(context, tr("llm_cache_exported", "翻译已导出"), Toast.LENGTH_SHORT).show()
                closeSelection()
            } else {
                Toast.makeText(context, tr("llm_cache_export_failed", "导出失败，请重试"), Toast.LENGTH_SHORT).show()
            }
        }
    }

    val importer = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        showImportOptions = false
        cacheOperationInProgress = true
        scope.launch {
            val parsedAll = withContext(Dispatchers.IO) {
                val collected = ArrayList<LlmTranslationCacheEntry>()
                for (uri in uris) {
                    val fileName = queryImportDisplayName(context, uri)
                    val parsed = runCatching {
                        context.contentResolver.openInputStream(uri)?.use { stream ->
                            LlmTranslationImporter.importStream(fileName, stream, config.provider)
                        }.orEmpty()
                    }.getOrDefault(emptyList())
                    collected += parsed
                }
                collected
            }
            cacheOperationInProgress = false
            if (parsedAll.isNotEmpty()) {
                pendingImportEntries = parsedAll
            } else {
                Toast.makeText(
                    context,
                    tr("llm_cache_import_failed", "导入失败，请选择有效的 JSON / MD / TXT / ZIP 文件"),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    BackHandler(enabled = selectionMode || searchExpanded || searchQuery.isNotEmpty()) {
        if (selectionMode) {
            closeSelection()
        } else {
            searchExpanded = false
            searchQuery = ""
            keyboard?.hide()
        }
    }

    val playerClearance = if (model.current != null) {
        PlayerNavigationGeometry.miniHeight + PlayerNavigationGeometry.bottomSpacing + 14.dp
    } else {
        0.dp
    }

    AppPage(
        title = tr("llm_translation_cache", "翻译缓存"),
        onBack = back,
        header = {
            PlaylistHeaderSearchBar(
                query = searchQuery,
                expanded = searchExpanded,
                onQueryChange = { searchQuery = it },
                onExpandedChange = { expanded ->
                    searchExpanded = expanded
                    if (!expanded) searchQuery = ""
                },
                onSearch = { keyboard?.hide() },
                placeholder = tr("llm_cache_search_hint", "搜索歌曲、模型、语言或歌词"),
            )
        },
        floatingToolbarPosition = ToolbarPosition.BottomCenter,
        floatingToolbar = {
            Box(Modifier.padding(bottom = playerClearance)) {
                AnimatedVisibility(
                    visible = selectionMode,
                    enter = fadeIn(tween(180)) + scaleIn(tween(220), initialScale = .86f),
                    exit = fadeOut(tween(140)) + scaleOut(tween(160), targetScale = .9f),
                ) {
                    GlassLyricFloatingToolbar {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                enabled = filteredEntries.isNotEmpty() && !busy,
                                onClick = {
                                    val visibleKeys = filteredEntries.mapTo(linkedSetOf(), LlmTranslationCacheEntry::cacheKey)
                                    selectedKeys = if (selectedKeys.containsAll(visibleKeys)) {
                                        selectedKeys - visibleKeys
                                    } else {
                                        selectedKeys + visibleKeys
                                    }
                                },
                            ) {
                                Icon(
                                    MiuixIcons.Symbol.SelectAll.toImageVector(),
                                    tr("llm_cache_select_all", "全选"),
                                    Modifier.size(26.4.dp),
                                )
                            }
                            IconButton(
                                enabled = selectedKeys.isNotEmpty() && !busy,
                                onClick = {
                                    pendingZipExport = entries.filter { it.cacheKey in selectedKeys }
                                    val stamp = SimpleDateFormat("yyyyMMddHHmm", Locale.US).format(Date())
                                    zipExporter.launch("AuraPlayer_Translations_$stamp.zip")
                                },
                            ) {
                                Icon(
                                    MiuixIcons.Symbol.Download.toImageVector(),
                                    tr("export", "导出"),
                                    Modifier.size(26.4.dp),
                                )
                            }
                            IconButton(
                                enabled = selectedKeys.isNotEmpty() && !busy,
                                onClick = { confirmBatchDelete = true },
                            ) {
                                Icon(
                                    MiuixIcons.Symbol.Delete.toImageVector(),
                                    tr("delete", "删除"),
                                    Modifier.size(26.4.dp),
                                    tint = if (selectedKeys.isNotEmpty() && !busy) {
                                        Color(0xFFD32F2F)
                                    } else {
                                        Color(0xFFD32F2F).copy(alpha = 0.38f)
                                    },
                                )
                            }
                            IconButton(onClick = ::closeSelection) {
                                Icon(
                                    MiuixIcons.Symbol.Close1.toImageVector(),
                                    tr("close", "关闭"),
                                    Modifier.size(26.4.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { padding, scroll ->
        val bottomExtra = (if (selectionMode) 112.dp else 28.dp) + (if (model.current != null) 76.dp else 0.dp)
        val contentPadding = PaddingValues(
            start = LocalAuraLayout.current.pageMargin,
            top = padding.calculateTopPadding() + 4.dp,
            end = LocalAuraLayout.current.pageMargin,
            bottom = padding.calculateBottomPadding() + bottomExtra,
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Card 1: No SmallTitle. Displays total cache footprint and prompts confirmation before clearing all.
            item("llm_cache_usage_card") {
                SeamlessCard(
                    Modifier.fillMaxWidth(),
                    cornerRadius = 26.dp,
                    insideMargin = PaddingValues(0.dp),
                ) {
                    Preference(
                        title = tr("llm_cache_usage", "翻译缓存占用"),
                        summary = "${formatLlmCacheBytes(totalBytes)} · ${tr("llm_cache_tap_clear", "点击清除全部缓存")}",
                        enabled = !busy && !selectionMode,
                    ) {
                        confirmClearAll = true
                    }
                    Preference(
                        title = tr("llm_cache_import_action", "导入翻译"),
                        summary = tr("llm_cache_import_summary", "选择文件或粘贴歌词翻译文本"),
                        enabled = !busy && !selectionMode,
                    ) {
                        showImportOptions = true
                    }
                }
            }

            if (filteredEntries.isEmpty()) {
                item("llm_cache_empty_card") {
                    SeamlessCard(
                        Modifier.fillMaxWidth(),
                        cornerRadius = 26.dp,
                        insideMargin = PaddingValues(0.dp),
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank() && entries.isNotEmpty()) {
                                tr("llm_cache_no_match", "没有匹配的翻译缓存")
                            } else {
                                tr("llm_cache_empty", "暂无大模型翻译缓存")
                            },
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
                        )
                    }
                }
            } else {
                items(filteredEntries, key = LlmTranslationCacheEntry::cacheKey) { entry ->
                    val title = entry.songTitle.ifBlank { tr("unknown_title", "未命名歌曲") }
                    val summary = listOf(entry.modelName, entry.artist, entry.albumTitle)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    SeamlessCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 26.dp,
                        insideMargin = PaddingValues(16.dp),
                        showIndication = true,
                        onClick = {
                            if (busy) return@SeamlessCard
                            if (selectionMode) {
                                toggleSelection(entry.cacheKey)
                            } else {
                                selectedEntry = entry
                            }
                        },
                        onLongPress = {
                            if (busy) return@SeamlessCard
                            selectionMode = true
                            selectedKeys = selectedKeys + entry.cacheKey
                        },
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = title,
                                    style = MiuixTheme.textStyles.body1,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (summary.isNotEmpty()) {
                                    Text(
                                        text = summary,
                                        style = MiuixTheme.textStyles.body2,
                                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 4.dp),
                                    )
                                }
                            }
                            AnimatedVisibility(
                                visible = selectionMode,
                                enter = fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 2 },
                                exit = fadeOut(tween(120)) + slideOutHorizontally(tween(160)) { it / 2 },
                            ) {
                                Checkbox(
                                    state = if (entry.cacheKey in selectedKeys) ToggleableState.On else ToggleableState.Off,
                                    onClick = { toggleSelection(entry.cacheKey) },
                                    modifier = Modifier.padding(start = 12.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    AuraConfirmationDialog(
        show = confirmClearAll,
        title = tr("llm_cache_clear_confirm_title", "清除全部缓存"),
        summary = tr(
            "llm_cache_clear_confirm_summary",
            "确定清除全部 %d 首歌曲的翻译缓存（%s）吗？此操作无法撤销。",
        ).format(entries.size, formatLlmCacheBytes(totalBytes)),
        onDismissRequest = { confirmClearAll = false },
        confirmLabel = tr("clear", "清除"),
        destructive = true,
        onConfirm = {
            confirmClearAll = false
            cacheOperationInProgress = true
            scope.launch {
                withContext(Dispatchers.IO) { LlmTranslator.clearCache(context.cacheDir) }
                model.notifyLlmTranslationCacheChanged(null)
                refreshTick++
                cacheOperationInProgress = false
                Toast.makeText(context, tr("llm_cache_cleared", "已清除全部翻译缓存"), Toast.LENGTH_SHORT).show()
            }
        },
    )

    AuraConfirmationDialog(
        show = confirmBatchDelete,
        title = tr("llm_cache_batch_delete_title", "删除所选翻译？"),
        summary = tr(
            "llm_cache_batch_delete_summary",
            "确定删除所选 %d 首歌曲的翻译缓存吗？此操作无法撤销。",
        ).format(selectedKeys.size),
        onDismissRequest = { confirmBatchDelete = false },
        confirmLabel = tr("delete", "删除"),
        destructive = true,
        onConfirm = {
            val keysToDelete = selectedKeys.toSet()
            confirmBatchDelete = false
            cacheOperationInProgress = true
            scope.launch {
                withContext(Dispatchers.IO) {
                    LlmTranslationCache.deleteEntries(context.cacheDir, keysToDelete)
                }
                model.notifyLlmTranslationCacheChanged(null)
                refreshTick++
                cacheOperationInProgress = false
                closeSelection()
            }
        },
    )

    selectedEntry?.let { entry ->
        var regenerateOptions by remember(entry.cacheKey) { mutableStateOf(false) }
        var additionalPrompt by remember(entry.cacheKey) { mutableStateOf("") }
        val dialogTitle = listOf(
            entry.songTitle.ifBlank { tr("unknown_title", "未命名歌曲") },
            entry.artist,
        ).filter { it.isNotBlank() }.joinToString(" · ")
        val dialogSummary = listOf(entry.modelName, entry.albumTitle)
            .filter { it.isNotBlank() }
            .joinToString(" · ")

        val navigator = rememberMochiNavigator(CacheActionsRoute)
        var editingLineIndex by remember(entry.cacheKey) { mutableStateOf<Int?>(null) }
        var lineDraft by remember(entry.cacheKey) { mutableStateOf("") }
        val closeSheet = { selectedEntry = null }
        val toPrevious: () -> Unit = { if (!busy) navigator.pop() }

        AuraMochiSheet(
            show = !regenerateOptions,
            onDismissRequest = closeSheet,
            dismissEnabled = !busy,
            navigator = navigator,
            expandForChild = navigator.canPop,
        ) {
            val surface = LocalAuraSheetBackground.current
            MochiNavHost(
                navigator,
                modifier = Modifier.fillMaxSize(),
                spec = MochiNavDefaults.spec(pushBackdrop = surface),
                windowGlass = false,
            ) { route ->
                when (route) {
                    CacheActionsRoute -> AuraMochiSheetScaffold(
                        modifier = Modifier.fillMaxSize().background(surface),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        header = {
                            AuraMochiSheetHeader(
                                title = tr("llm_translation_cache", "翻译缓存"),
                                onClose = closeSheet,
                                onConfirm = null,
                                closeEnabled = !busy,
                            )
                        },
                    ) {
                        val cachedSong = model.songs.firstOrNull { it.key == entry.songKey }
                        AuraSheetListCard {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (cachedSong != null) {
                                    Artwork(cachedSong.artwork, Modifier.size(72.dp), cornerRadius = 12.dp)
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    MochiText(
                                        entry.songTitle.ifBlank { tr("unknown_title", "未命名歌曲") },
                                        style = MochiTheme.textStyles.titleMedium,
                                        color = MochiTheme.colorScheme.onSurface,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (entry.artist.isNotBlank()) {
                                        MochiText(
                                            entry.artist,
                                            style = MochiTheme.textStyles.bodyMedium,
                                            color = MochiTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        MochiText(
                                            tr("llm_line_count", "%d 行").format(entry.lines.size),
                                            style = MochiTheme.textStyles.labelMedium,
                                            color = MochiTheme.colorScheme.onSurfaceVariant,
                                        )
                                        if (entry.modelName.isNotBlank()) {
                                            MochiText(
                                                entry.modelName,
                                                style = MochiTheme.textStyles.labelMedium,
                                                color = MochiTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        AuraSheetListCard {
                            MochiSheetListRow(
                                title = tr("llm_edit_lines", "编辑译文"),
                                subtitle = tr("llm_line_editor_hint", "点击任意歌词行即可单独修改该行翻译"),
                                chevron = true,
                                enabled = !busy,
                                onClick = { if (!navigator.canPop) navigator.push(CacheLinesRoute) },
                            )
                        }
                        AuraSheetListCard {
                            MochiSheetListRow(
                                title = tr("llm_regenerate", "重新生成"),
                                enabled = !busy,
                                chevron = true,
                                onClick = { regenerateOptions = true },
                            )
                            MochiSheetListRow(
                                title = tr("export", "导出"),
                                enabled = !busy,
                                onClick = { exportTarget = entry; closeSheet() },
                            )
                            MochiSheetListRow(
                                title = tr("delete", "删除"),
                                enabled = !busy,
                                destructive = true,
                                onClick = { pendingDeleteEntry = entry; closeSheet() },
                            )
                        }
                    }
                    CacheLinesRoute -> TranslationLinesSheet(
                        entry = entry,
                        onClose = closeSheet,
                        onBack = toPrevious,
                        enabled = !busy,
                        onLineClick = { index ->
                            if (navigator.current == CacheLinesRoute) {
                                editingLineIndex = index
                                lineDraft = entry.lines[index].translation.orEmpty()
                                navigator.push(CacheLineRoute)
                            }
                        },
                    )
                    CacheLineRoute -> {
                        val index = editingLineIndex
                        val line = index?.let(entry.lines::getOrNull)
                        if (index != null && line != null) {
                            BackHandler(enabled = busy && navigator.current == CacheLineRoute) {}
                            TranslationLineSheet(
                                timestamp = LlmTranslationExporter.formatTimestamp(line.startMs),
                                original = line.text,
                                draft = lineDraft,
                                onDraftChange = { lineDraft = it },
                                saving = busy,
                                onClose = closeSheet,
                                onBack = toPrevious,
                                onSave = save@{
                                    if (busy) return@save
                                    val translation = lineDraft
                                    cacheOperationInProgress = true
                                    scope.launch {
                                        val updated = try {
                                            withContext(Dispatchers.IO) {
                                                LlmTranslationCache.updateLineTranslation(context.cacheDir, entry, index, translation)
                                            }
                                        } finally {
                                            cacheOperationInProgress = false
                                        }
                                        if (updated != null) {
                                            selectedEntry = updated
                                            refreshTick++
                                            model.notifyLlmTranslationCacheChanged(null)
                                            if (navigator.current == CacheLineRoute) navigator.pop()
                                        }
                                        val message = if (updated != null) tr("llm_line_saved", "已保存该行翻译")
                                        else tr("llm_line_save_failed", "保存失败，请重试")
                                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
        AuraInputSheet(
            show = regenerateOptions,
            title = dialogTitle,
            summary = dialogSummary,
            dismissEnabled = !busy,
            onDismissRequest = { regenerateOptions = false },
            onConfirm = {
                if (!busy && model.regenerateLlmTranslation(entry, additionalPrompt)) {
                    keyboard?.hide()
                    closeSheet()
                }
            },
            confirmEnabled = !busy,
            confirmLabel = tr("llm_regenerate", "重新生成"),
        ) {
            MochiFormField(
                value = additionalPrompt,
                onValueChange = { additionalPrompt = it.take(1200) },
                label = tr("llm_additional_prompt", "附加提示词（可选）"),
                enabled = !busy,
                modifier = Modifier.heightIn(min = 88.dp, max = 160.dp),
            )
        }
    }

    pendingDeleteEntry?.let { entry ->
        val songLabel = entry.songTitle.ifBlank { tr("unknown_title", "未命名歌曲") }
        AuraConfirmationDialog(
            show = true,
            title = tr("confirm_delete", "确认删除"),
            summary = tr("llm_cache_delete_confirm", "确定删除「%s」的翻译缓存吗？").format(songLabel),
            onDismissRequest = { pendingDeleteEntry = null },
            confirmLabel = tr("delete", "删除"),
            destructive = true,
            onConfirm = {
                val targetKey = entry.cacheKey
                pendingDeleteEntry = null
                scope.launch {
                    withContext(Dispatchers.IO) { LlmTranslationCache.deleteEntry(context.cacheDir, targetKey) }
                    model.notifyLlmTranslationCacheChanged(null)
                    refreshTick++
                }
            },
        )
    }

    exportTarget?.let { entry ->
        AuraActionSheet(
            showCloseButton = true,
            show = true,
            title = tr("llm_export_title", "导出翻译"),
            summary = listOf(
                entry.songTitle.ifBlank { tr("unknown_title", "未命名歌曲") },
                entry.artist,
            ).filter { it.isNotBlank() }.joinToString(" · "),
            onDismissRequest = { exportTarget = null },
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                MochiButton(
                    onClick = {
                        exportTarget = null
                        launchExport(entry, LlmTranslationExportFormat.JSON, jsonExporter)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    style = MochiButtonStyle.Tonal,
                ) { MochiText(tr("llm_export_json", "导出为 JSON")) }
                MochiButton(
                    onClick = {
                        exportTarget = null
                        launchExport(entry, LlmTranslationExportFormat.MARKDOWN, mdExporter)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    style = MochiButtonStyle.Tonal,
                ) { MochiText(tr("llm_export_markdown", "导出为 Markdown")) }
                MochiButton(
                    onClick = {
                        exportTarget = null
                        launchExport(entry, LlmTranslationExportFormat.TXT, txtExporter)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    style = MochiButtonStyle.Tonal,
                ) { MochiText(tr("llm_export_txt", "导出为 TXT")) }
                MochiButton(
                    onClick = { exportTarget = null },
                    modifier = Modifier.fillMaxWidth(),
                    style = MochiButtonStyle.Tonal,
                ) { MochiText(tr("cancel", "取消")) }
            }
        }
    }

    AuraActionSheet(
        show = showImportOptions,
        title = tr("llm_cache_import_action", "导入翻译"),
        showCloseButton = true,
        onDismissRequest = { showImportOptions = false },
    ) {
        AuraSheetListCard {
            MochiSheetListRow(
                title = tr("select_file", "选择文件"),
                subtitle = tr("llm_cache_import_file_formats", "支持 JSON、Markdown、TXT 和 ZIP 文件"),
                leading = {
                    Image(
                        MiuixIcons.Symbol.File.toImageVector(), null, Modifier.size(22.dp),
                        colorFilter = ColorFilter.tint(MochiTheme.colorScheme.onSurfaceVariant),
                    )
                },
                chevron = true,
                onClick = {
                    importer.launch(arrayOf("*/*"))
                },
            )
            MochiSheetListRow(
                title = tr("llm_cache_import_paste", "粘贴文本"),
                subtitle = tr("llm_cache_import_paste_hint", "自动识别 JSON、Markdown 和带时间戳的歌词文本。"),
                leading = {
                    Image(
                        MiuixIcons.Symbol.Copy.toImageVector(), null, Modifier.size(22.dp),
                        colorFilter = ColorFilter.tint(MochiTheme.colorScheme.onSurfaceVariant),
                    )
                },
                chevron = true,
                onClick = {
                    val clipboard = context.getSystemService(ClipboardManager::class.java)
                    importText = clipboard?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                    importTextInvalid = false
                    showImportOptions = false
                    showPasteImport = true
                },
            )
        }
    }

    fun dismissPasteImport() {
        showPasteImport = false
        importText = ""
        importTextInvalid = false
    }

    AuraInputSheet(
        show = showPasteImport,
        title = tr("llm_cache_import_paste", "粘贴文本"),
        summary = tr("llm_cache_import_paste_hint", "自动识别 JSON、Markdown 和带时间戳的歌词文本。"),
        dismissEnabled = !busy,
        onDismissRequest = ::dismissPasteImport,
        onConfirm = {
            val text = importText
            val provider = config.provider
            cacheOperationInProgress = true
            scope.launch {
                val parsed = withContext(Dispatchers.Default) {
                    runCatching { LlmTranslationImporter.importText(text, provider) }
                }
                cacheOperationInProgress = false
                parsed.onSuccess { entries ->
                    dismissPasteImport()
                    pendingImportEntries = entries
                }.onFailure { importTextInvalid = true }
            }
        },
        confirmEnabled = importText.isNotBlank() && !busy,
        confirmLabel = tr("llm_cache_import_parse", "识别文本"),
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            MochiFormField(
                value = importText,
                onValueChange = {
                    importText = it
                    importTextInvalid = false
                },
                modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp, max = 220.dp),
                label = tr("llm_cache_import_paste_label", "歌词翻译文本"),
                useLabelAsPlaceholder = true,
                enabled = !busy,
            )
            if (importTextInvalid) {
                MochiText(
                    tr("llm_cache_import_paste_failed", "未识别到可导入的歌词翻译，请检查粘贴内容。"),
                    color = MochiTheme.colorScheme.error,
                    style = MochiTheme.textStyles.bodyMedium,
                )
            }
        }
    }

    pendingImportEntries?.let { candidates ->
        val previewTitles = candidates.take(5).joinToString("、") {
            it.songTitle.ifBlank { tr("unknown_title", "未命名歌曲") }
        }
        val titleListText = if (candidates.size > 5) "$previewTitles …" else previewTitles
        AuraConfirmationDialog(
            show = true,
            title = tr("llm_cache_import_confirm_title", "确认导入翻译"),
            summary = tr(
                "llm_cache_import_confirm_summary",
                "已识别出 %d 首歌曲的歌词翻译（%s），确定导入到翻译缓存吗？",
            ).format(candidates.size, titleListText),
            onDismissRequest = { pendingImportEntries = null },
            confirmLabel = tr("import_action", "导入"),
            onConfirm = {
                val toWrite = candidates
                pendingImportEntries = null
                cacheOperationInProgress = true
                scope.launch {
                    val importedCount = withContext(Dispatchers.IO) {
                        LlmTranslationCache.writeAll(context.cacheDir, toWrite)
                    }
                    cacheOperationInProgress = false
                    if (importedCount > 0) {
                        model.notifyLlmTranslationCacheChanged(null)
                        refreshTick++
                        Toast.makeText(
                            context,
                            tr("llm_cache_imported_count", "已导入 %d 首歌词翻译").format(importedCount),
                            Toast.LENGTH_SHORT,
                        ).show()
                    } else {
                        Toast.makeText(
                            context,
                            tr("llm_cache_import_write_failed", "无法保存翻译，请重试"),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            },
        )
    }
}

/** Copied from HyperChanger's GlassLyricFloatingToolbar with Backdrop vibrancy + blur + lens. */
@Composable
internal fun GlassLyricFloatingToolbar(
    content: @Composable () -> Unit,
) {
    val backdrop = LocalToolbarBackdrop.current
    val animationScope = rememberCoroutineScope()
    val touchHighlight = remember(animationScope) {
        InteractiveHighlight(
            animationScope = animationScope,
            radiusMultiplier = .4f,
            surfaceAlpha = 0f,
            falloffMultiplier = .25f,
        ) { size, offset ->
            Offset(
                offset.x.coerceIn(0f, size.width),
                offset.y.coerceIn(0f, size.height),
            )
        }
    }
    val surface = MiuixTheme.colorScheme.surfaceContainer
    val isLightTheme = surface.luminance() > .5f
    val tint = (if (isLightTheme) Color(0xFFF8F8F8) else surface).copy(alpha = .80f)
    val shadowColor = if (isLightTheme) Color.Gray else Color.Black
    val shape = RoundedCornerShape(50.dp)
    val glassModifier = if (backdrop != null && LocalAdvancedMaterialEnabled.current && isRuntimeShaderSupported()) {
        Modifier.drawAppGlassBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                vibrancy()
                materialBlur(3.dp.toPx(), it)
                materialLens(12.dp.toPx(), 32.dp.toPx(), it, chromaticAberration = true)
            },
            highlight = { Highlight.Default.copy(alpha = .70f) },
            shadow = {
                Shadow.Default.copy(
                    radius = 12.dp,
                    color = shadowColor,
                    alpha = .35f,
                )
            },
            innerShadow = null,
            onDrawSurface = { drawRect(tint.withMaterialOpacity(it)) },
        )
    } else {
        Modifier.clip(shape).background(tint)
    }
    FloatingToolbar(
        modifier = glassModifier
            .then(touchHighlight.gestureModifier)
            .then(touchHighlight.modifier),
        color = Color.Transparent,
        cornerRadius = 50.dp,
        shadowElevation = 0.dp,
        showDivider = false,
        content = content,
    )
}

private fun queryImportDisplayName(context: Context, uri: Uri): String? =
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0)?.takeIf { it.isNotBlank() } else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

@Composable
private fun TranslationLinesSheet(
    entry: LlmTranslationCacheEntry,
    onClose: () -> Unit,
    onBack: () -> Unit,
    enabled: Boolean,
    onLineClick: (Int) -> Unit,
) {
    Column(Modifier.fillMaxSize().background(LocalAuraSheetBackground.current)) {
        AuraMochiSheetHeader(
            title = tr("llm_edit_lines", "编辑译文"),
            onClose = onClose,
            onBack = onBack,
            onConfirm = null,
            closeEnabled = enabled,
        )
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f),
            contentPadding = PaddingValues(16.dp).withSheetBottomInset(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(entry.lines, key = { index, _ -> index }) { index, line ->
                val timestamp = LlmTranslationExporter.formatTimestamp(line.startMs)
                val original = line.text.ifBlank { tr("llm_line_empty_original", "（空行 / 间奏）") }
                val translation = line.translation?.takeIf { it.isNotBlank() }
                    ?: tr("llm_line_no_translation", "暂无译文 · 点击添加")
                val timestampLine = MochiText(
                    "[$timestamp]",
                    color = MochiTheme.colorScheme.primary,
                    style = MochiTheme.textStyles.labelMedium,
                    modifier = Modifier.padding(start = 14.dp, top = 12.dp),
                )
                AuraSheetListCard(animateHeight = false) {
                    MochiSheetListRow(
                        title = original,
                        subtitle = translation,
                        titleTrailing = { timestampLine },
                        chevron = true,
                        enabled = enabled,
                        onClick = { onLineClick(index) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TranslationLineSheet(
    timestamp: String,
    original: String,
    draft: String,
    onDraftChange: (String) -> Unit,
    saving: Boolean,
    onClose: () -> Unit,
    onBack: () -> Unit,
    onSave: () -> Unit,
) {
    val title = tr("llm_edit_line_title", "编辑该行翻译")
    val background = LocalAuraSheetBackground.current
    val backdrop = rememberLayerBackdrop(backgroundColor = background)
    val scrollState = rememberScrollState()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val headerHeight = with(LocalDensity.current) {
        if (headerHeightPx > 0) headerHeightPx.toDp() else 64.dp
    }
    val scrolled = scrollState.value > 0
    val blurBand = headerHeight + 24.dp
    val fadeStart = (headerHeight / blurBand).coerceIn(0f, 1f)

    Box(Modifier.fillMaxSize().background(background)) {
        Column(
            Modifier.fillMaxSize()
                .then(if (scrolled) Modifier.layerBackdrop(backdrop) else Modifier)
                .verticalScroll(scrollState)
                .padding(
                    start = 20.dp,
                    top = headerHeight + 12.dp,
                    end = 20.dp,
                    bottom = 24.dp + LocalAuraSheetBottomInset.current,
                ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            MochiText(
                original.ifBlank { tr("llm_line_empty_original", "（空行 / 间奏）") },
                color = MochiTheme.colorScheme.onSurfaceVariant,
                style = MochiTheme.textStyles.bodyMedium,
            )
            MochiFormField(
                value = draft,
                onValueChange = onDraftChange,
                label = tr("llm_line_translation_label", "译文（留空则清除该行翻译）"),
                enabled = !saving,
                modifier = Modifier.heightIn(min = 120.dp, max = 240.dp),
            )
        }
        Box(
            Modifier.fillMaxWidth()
                .height(blurBand)
                .then(
                    if (scrolled) {
                        Modifier.progressiveTextureBlur(
                            backdrop = backdrop,
                            shape = RectangleShape,
                            blurRadius = 18f,
                            gradient = ProgressiveBlur.Top.copy(startFraction = fadeStart),
                        )
                    } else {
                        Modifier
                    },
                )
                .background(
                    Brush.verticalGradient(
                        0f to background.copy(alpha = .98f),
                        fadeStart to background.copy(alpha = .84f),
                        1f to Color.Transparent,
                    ),
                ),
        )
        Box(Modifier.fillMaxWidth().onSizeChanged { headerHeightPx = it.height }) {
            AuraMochiSheetHeader(
                title = "[$timestamp] $title",
                onClose = onClose,
                onBack = onBack,
                onConfirm = onSave,
                closeEnabled = !saving,
                confirmEnabled = !saving,
                confirmLabel = tr("save", "保存"),
            )
        }
    }
}
