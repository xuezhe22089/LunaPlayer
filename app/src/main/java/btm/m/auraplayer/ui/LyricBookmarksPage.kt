// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitLongPressOrCancellation
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.LyricBookmark
import btm.m.auraplayer.data.LyricBookmarkColor
import btm.m.auraplayer.data.LyricBookmarkFolder
import btm.m.auraplayer.data.LyricBookmarkSort
import btm.m.auraplayer.data.LyricBookmarkStyle
import btm.m.auraplayer.playback.LyricCopyMode
import btm.m.auraplayer.playback.LyricSnippetPlayer
import btm.m.auraplayer.ui.player.PlayerNavigationGeometry
import btm.m.auraplayer.ui.player.formatLyricsForCopy
import btm.m.auraplayer.ui.player.rememberPlayerMonetPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.ToolbarPosition
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Background
import top.yukonga.miuix.kmp.icon.symbol.Bookmark
import top.yukonga.miuix.kmp.icon.symbol.BookmarkSelected
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Copy
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Folder
import top.yukonga.miuix.kmp.icon.symbol.Image as ImageSymbol
import top.yukonga.miuix.kmp.icon.symbol.Import
import top.yukonga.miuix.kmp.icon.symbol.Moments
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.Pause
import top.yukonga.miuix.kmp.icon.symbol.Pin
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.icon.symbol.Unpin
import top.yukonga.miuix.kmp.material.EdgeStrokes
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.drawEdgeStroke
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipGroup
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.theme.MochiTheme

private enum class LyricBookmarkFilter {
    ALL,
    PINNED,
    WITH_NOTE,
}

@Composable
internal fun LyricBookmarksPage(
    model: AuraViewModel,
    back: () -> Unit,
    open: (String) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()
    val snippetPlayer = remember(context) {
        LyricSnippetPlayer(
            context = context,
            onError = {
                Toast.makeText(
                    context,
                    tr("lyric_bookmark_snippet_failed", "无法试听该歌词片段"),
                    Toast.LENGTH_SHORT,
                ).show()
            },
        )
    }
    DisposableEffect(snippetPlayer) {
        onDispose { snippetPlayer.release() }
    }
    val nowPlayingConfig by model.app.nowPlaying.state.collectAsState()
    val revision = model.lyricBookmarks.revision
    val allBookmarks = remember(revision) { model.lyricBookmarks.all() }
    val folders = remember(revision) { model.lyricBookmarks.folders() }

    var searchExpanded by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(LyricBookmarkFilter.ALL) }
    var activeFolderId by rememberSaveable { mutableStateOf<String?>(null) }
    var sort by rememberSaveable { mutableStateOf(LyricBookmarkSort.NEWEST) }
    var showTranslation by rememberSaveable { mutableStateOf(model.showTranslation) }
    var showPronunciation by rememberSaveable { mutableStateOf(model.showPronunciation) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var editingNoteTarget by remember { mutableStateOf<LyricBookmark?>(null) }
    var editingNoteDraft by remember { mutableStateOf("") }
    var createFolderDialogOpen by remember { mutableStateOf(false) }
    var createFolderNameDraft by remember { mutableStateOf("") }
    var createFolderForBookmarkId by remember { mutableStateOf<String?>(null) }
    var managingFolder by remember { mutableStateOf<LyricBookmarkFolder?>(null) }
    var renameFolderDraft by remember { mutableStateOf("") }
    var pendingDeleteSingle by remember { mutableStateOf<LyricBookmark?>(null) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var spotlightBookmark by remember { mutableStateOf<LyricBookmark?>(null) }

    val effectiveFolderId = activeFolderId?.takeIf { id -> folders.any { it.id == id } }
    val pinnedCount = remember(allBookmarks) { allBookmarks.count { it.pinned } }
    val notedCount = remember(allBookmarks) { allBookmarks.count { it.note.isNotBlank() } }
    val songCount = remember(allBookmarks) { allBookmarks.map { it.songKey }.distinct().size }
    val folderCounts = remember(allBookmarks, folders) {
        folders.associate { folder ->
            folder.id to allBookmarks.count { folder.id in it.folderIds }
        }
    }

    val displayedBookmarks = remember(allBookmarks, searchQuery, filter, effectiveFolderId, sort) {
        val terms = searchQuery.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        val filtered = allBookmarks.filter { item ->
            val filterOk = if (effectiveFolderId != null) {
                effectiveFolderId in item.folderIds
            } else {
                when (filter) {
                    LyricBookmarkFilter.ALL -> true
                    LyricBookmarkFilter.PINNED -> item.pinned
                    LyricBookmarkFilter.WITH_NOTE -> item.note.isNotBlank()
                }
            }
            if (!filterOk) return@filter false
            if (terms.isEmpty()) return@filter true
            terms.all { term ->
                item.songTitle.contains(term, ignoreCase = true) ||
                    item.songArtist.contains(term, ignoreCase = true) ||
                    item.songAlbum.contains(term, ignoreCase = true) ||
                    item.note.contains(term, ignoreCase = true) ||
                    item.lines.any { line ->
                        line.text.contains(term, ignoreCase = true) ||
                            line.translation?.contains(term, ignoreCase = true) == true ||
                            line.roma?.contains(term, ignoreCase = true) == true
                    }
            }
        }
        val baseComparator: Comparator<LyricBookmark> = when (sort) {
            LyricBookmarkSort.NEWEST -> compareByDescending { it.createdAt }
            LyricBookmarkSort.OLDEST -> compareBy { it.createdAt }
            LyricBookmarkSort.SONG -> compareBy<LyricBookmark> { it.songTitle.lowercase(Locale.ROOT) }
                .thenBy { it.startTimeMs }
            LyricBookmarkSort.ARTIST -> compareBy<LyricBookmark> { it.songArtist.lowercase(Locale.ROOT) }
                .thenBy { it.songTitle.lowercase(Locale.ROOT) }
                .thenBy { it.startTimeMs }
        }
        filtered.sortedWith(compareByDescending<LyricBookmark> { it.pinned }.then(baseComparator))
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val payload = model.lyricBookmarks.exportJson()
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(payload.toByteArray(Charsets.UTF_8))
                    } ?: error("Failed to open output stream")
                }.isSuccess
            }
            Toast.makeText(
                context,
                if (ok) tr("lyric_bookmarks_exported", "已导出歌词收藏备份")
                else tr("lyric_bookmarks_export_failed", "导出失败，请重试"),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val exportTextLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val items = model.lyricBookmarks.all()
                    val text = items.joinToString("\n\n──────────\n\n") { item ->
                        item.formatAsPlainText(
                            includeTranslation = showTranslation,
                            includePronunciation = showPronunciation,
                            includeAttribution = true,
                            includeNote = true,
                        )
                    }
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    } ?: error("Failed to open output stream")
                }.isSuccess
            }
            Toast.makeText(
                context,
                if (ok) tr("lyric_bookmarks_exported_text", "已导出为纯文本")
                else tr("lyric_bookmarks_export_failed", "导出失败，请重试"),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val added = withContext(Dispatchers.IO) {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                        input.bufferedReader(Charsets.UTF_8).readText()
                    }.orEmpty()
                    model.lyricBookmarks.importJson(raw)
                }.getOrDefault(-1)
            }
            val msg = when {
                added < 0 -> tr("lyric_bookmarks_import_failed", "导入失败，请确认文件格式")
                added == 0 -> tr("lyric_bookmarks_import_empty", "没有发现新的可导入收藏")
                else -> tr("lyric_bookmarks_imported_count", "已导入 %d 条歌词收藏").format(added)
            }
            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
        }
    }

    fun playFromBookmark(item: LyricBookmark) {
        snippetPlayer.stop()
        val targetSong = model.resolveSongForBookmark(item)
        val started = model.playSongAtPosition(targetSong, item.startTimeMs)
        if (started) {
            Toast.makeText(
                context,
                tr("lyric_bookmark_jump_playing", "已跳转至 %s 开始播放").format(formatBookmarkTime(item.startTimeMs)),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    fun toggleSnippetFromBookmark(item: LyricBookmark) {
        val targetSong = model.resolveSongForBookmark(item)
        snippetPlayer.toggleSnippet(
            bookmarkId = item.id,
            song = targetSong,
            startMs = item.startTimeMs,
            endMs = item.endTimeMs,
            onBeforePlay = { model.pausePlayback() },
        )
    }

    fun copyBookmark(item: LyricBookmark, withAttribution: Boolean) {
        val text = if (withAttribution) {
            item.formatAsPlainText(
                includeTranslation = showTranslation,
                includePronunciation = showPronunciation,
                includeAttribution = true,
                includeNote = false,
            )
        } else {
            val savedMode = nowPlayingConfig.lyricCopyMode
            val effectiveMode = if (savedMode == LyricCopyMode.ASK_EVERY_TIME) {
                when {
                    showTranslation && showPronunciation -> LyricCopyMode.ORIGINAL_PRONUNCIATION_AND_TRANSLATION
                    showTranslation -> LyricCopyMode.ORIGINAL_AND_TRANSLATION
                    showPronunciation -> LyricCopyMode.ORIGINAL_AND_PRONUNCIATION
                    else -> LyricCopyMode.ORIGINAL_ONLY
                }
            } else savedMode
            formatLyricsForCopy(item.toLyricLines(), effectiveMode)
        }
        if (text.isNotBlank()) {
            copyToClipboard(context, item.songTitle.ifBlank { tr("lyrics", "歌词") }, text)
            Toast.makeText(context, tr("copied", "已复制"), Toast.LENGTH_SHORT).show()
        }
    }

    fun shareImageFromBookmark(item: LyricBookmark) {
        model.prepareLyricShareFromBookmark(item)
        open("lyricShare")
    }

    val exitSelection = {
        selectionMode = false
        selectedIds = emptySet()
    }

    BackHandler(enabled = selectionMode) { exitSelection() }
    BackHandler(enabled = !selectionMode && (searchExpanded || searchQuery.isNotEmpty())) {
        searchExpanded = false
        searchQuery = ""
        keyboard?.hide()
    }

    val toolbarBottomPadding = model.settings.value.navigationOffsetDp.coerceAtLeast(0).dp +
        if (model.current != null) {
            PlayerNavigationGeometry.miniHeight + PlayerNavigationGeometry.bottomSpacing + 14.dp
        } else {
            14.dp
        }

    val chromeSpace = if (model.current != null) 110 else 28

    AppPage(
        title = tr("lyric_bookmarks", "歌词收藏夹"),
        onBack = {
            if (selectionMode) exitSelection() else back()
        },
        toolbarActionsInset = if (allBookmarks.isNotEmpty()) MochiToolbarGroupTitleInset else 64.dp,
        actions = {
            val searchAction = if (allBookmarks.isNotEmpty()) {
                ToolbarAction(
                    MiuixIcons.Symbol.Search.toImageVector(),
                    tr("search", "搜索"),
                ) {
                    if (searchExpanded && searchQuery.isEmpty()) {
                        searchExpanded = false
                        keyboard?.hide()
                    } else {
                        searchExpanded = true
                    }
                }
            } else null
            val menuItems = buildList {
                add(
                    ToolbarMenuItem(
                        label = tr("lyric_bookmarks_sort_newest", "最近收藏"),
                        checked = sort == LyricBookmarkSort.NEWEST,
                        onClick = { sort = LyricBookmarkSort.NEWEST },
                    ),
                )
                add(
                    ToolbarMenuItem(
                        label = tr("lyric_bookmarks_sort_oldest", "最早收藏"),
                        checked = sort == LyricBookmarkSort.OLDEST,
                        onClick = { sort = LyricBookmarkSort.OLDEST },
                    ),
                )
                add(
                    ToolbarMenuItem(
                        label = tr("lyric_bookmarks_sort_song", "按歌曲排序"),
                        checked = sort == LyricBookmarkSort.SONG,
                        onClick = { sort = LyricBookmarkSort.SONG },
                    ),
                )
                add(
                    ToolbarMenuItem(
                        label = tr("lyric_bookmarks_sort_artist", "按歌手排序"),
                        checked = sort == LyricBookmarkSort.ARTIST,
                        onClick = { sort = LyricBookmarkSort.ARTIST },
                    ),
                )
                add(
                    ToolbarMenuItem(
                        label = tr("show_translation", "显示翻译"),
                        checked = showTranslation,
                        onClick = { showTranslation = !showTranslation },
                    ),
                )
                add(
                    ToolbarMenuItem(
                        label = tr("show_pronunciation", "显示发音"),
                        checked = showPronunciation,
                        onClick = { showPronunciation = !showPronunciation },
                    ),
                )
                if (allBookmarks.isNotEmpty()) {
                    add(
                        ToolbarMenuItem(
                            label = if (selectionMode) tr("lyric_bookmarks_exit_manage", "退出批量管理")
                            else tr("batch_manage", "批量管理"),
                            onClick = {
                                if (selectionMode) exitSelection()
                                else {
                                    selectionMode = true
                                    selectedIds = emptySet()
                                }
                            },
                        ),
                    )
                    add(
                        ToolbarMenuItem(
                            label = tr("lyric_bookmarks_export_json", "导出备份 (JSON)"),
                            onClick = {
                                exportJsonLauncher.launch("AuraLyricsBackup-${timestampSlug()}.json")
                            },
                        ),
                    )
                    add(
                        ToolbarMenuItem(
                            label = tr("lyric_bookmarks_export_txt", "导出全部为文本"),
                            onClick = {
                                exportTextLauncher.launch("AuraLyrics-${timestampSlug()}.txt")
                            },
                        ),
                    )
                }
                add(
                    ToolbarMenuItem(
                        label = tr("lyric_bookmarks_import_json", "导入备份 (JSON)"),
                        onClick = {
                            importJsonLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                        },
                    ),
                )
            }
            MochiToolbarMenu(
                actions = menuItems,
                companion = searchAction,
                icon = MiuixIcons.Symbol.More.toImageVector(),
            )
        },
        header = {
            AnimatedVisibility(
                visible = searchExpanded || searchQuery.isNotEmpty(),
                enter = expandVertically(tween(200, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(140)),
            ) {
                PlaylistHeaderSearchBar(
                    query = searchQuery,
                    expanded = searchExpanded,
                    onQueryChange = { searchQuery = it },
                    onExpandedChange = { searchExpanded = it },
                    onSearch = { keyboard?.hide() },
                    placeholder = tr("lyric_bookmarks_search_hint", "搜索歌词、歌名、歌手或笔记"),
                )
            }
        },
        floatingToolbarPosition = ToolbarPosition.BottomCenter,
        floatingToolbar = {
            Box(Modifier.padding(bottom = toolbarBottomPadding)) {
                AnimatedVisibility(
                    visible = selectionMode,
                    enter = fadeIn(tween(180)) + scaleIn(tween(220), initialScale = .88f),
                    exit = fadeOut(tween(140)) + scaleOut(tween(160), targetScale = .92f),
                ) {
                    val selectedItems = remember(displayedBookmarks, selectedIds) {
                        displayedBookmarks.filter { it.id in selectedIds }
                    }
                    val allPinned = selectedItems.isNotEmpty() && selectedItems.all { it.pinned }
                    AuraCapsuleGlassFloatingToolbar(backdrop = LocalToolbarBackdrop.current) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            IconButton(
                                enabled = displayedBookmarks.isNotEmpty(),
                                onClick = {
                                    val allDisplayedIds = displayedBookmarks.mapTo(linkedSetOf()) { it.id }
                                    val allSelected = allDisplayedIds.isNotEmpty() && allDisplayedIds.all { it in selectedIds }
                                    selectedIds = if (allSelected) emptySet() else allDisplayedIds
                                },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    MiuixIcons.Symbol.SelectAll.toImageVector(),
                                    tr("select_all", "全选"),
                                    Modifier.size(22.dp),
                                )
                            }
                            IconButton(
                                enabled = selectedItems.isNotEmpty(),
                                onClick = {
                                    val combined = selectedItems.joinToString("\n\n") { item ->
                                        item.formatAsPlainText(
                                            includeTranslation = showTranslation,
                                            includePronunciation = showPronunciation,
                                            includeAttribution = true,
                                            includeNote = false,
                                        )
                                    }
                                    if (combined.isNotBlank()) {
                                        copyToClipboard(context, tr("lyric_bookmarks", "歌词收藏夹"), combined)
                                        Toast.makeText(
                                            context,
                                            tr("lyric_bookmarks_copied_count", "已复制 %d 条收藏歌词").format(selectedItems.size),
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                    exitSelection()
                                },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    MiuixIcons.Symbol.Copy.toImageVector(),
                                    tr("copy", "复制"),
                                    Modifier.size(22.dp),
                                )
                            }
                            IconButton(
                                enabled = selectedItems.isNotEmpty(),
                                onClick = {
                                    model.lyricBookmarks.setPinned(selectedIds, !allPinned)
                                    Toast.makeText(
                                        context,
                                        if (allPinned) tr("lyric_bookmark_unpinned", "已取消置顶")
                                        else tr("lyric_bookmark_pinned", "已置顶"),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                    exitSelection()
                                },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    if (allPinned) MiuixIcons.Symbol.Unpin.toImageVector() else MiuixIcons.Symbol.Pin.toImageVector(),
                                    if (allPinned) tr("unpin", "取消置顶") else tr("pin", "置顶"),
                                    Modifier.size(22.dp),
                                )
                            }
                            IconButton(
                                enabled = selectedItems.isNotEmpty(),
                                onClick = { confirmBatchDelete = true },
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    MiuixIcons.Symbol.Delete.toImageVector(),
                                    tr("delete", "删除"),
                                    Modifier.size(22.dp),
                                    tint = if (selectedItems.isNotEmpty()) Color(0xFFD32F2F) else Color(0xFFD32F2F).copy(alpha = 0.38f),
                                )
                            }
                            IconButton(
                                onClick = exitSelection,
                                modifier = Modifier.size(44.dp),
                            ) {
                                Icon(
                                    MiuixIcons.Symbol.Close1.toImageVector(),
                                    tr("close", "关闭"),
                                    Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }
        },
    ) { padding, _ ->
        val pageMargin = LocalAuraLayout.current.pageMargin
        val contentPadding = PaddingValues(
            start = pageMargin,
            end = pageMargin,
            top = padding.calculateTopPadding() + 4.dp,
            bottom = padding.calculateBottomPadding() +
                (chromeSpace + model.settings.value.navigationOffsetDp.coerceAtLeast(0) + if (selectionMode) 74 else 0).dp,
        )
        LazyColumn(
            modifier = pageContentModifier(),
            contentPadding = contentPadding,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (allBookmarks.isEmpty()) {
                item("empty") {
                    val canQuickSelect = model.current != null && model.lyrics.isNotEmpty()
                    EmptyState(
                        title = tr("lyric_bookmarks_empty_title", "还没有收藏的歌词"),
                        summary = tr(
                            "lyric_bookmarks_empty_summary",
                            "在播放界面长按歌词进入选择歌词，点击底部工具栏的收藏按钮即可珍藏触动你的句子",
                        ),
                        action = if (canQuickSelect) tr("lyric_bookmarks_pick_current", "去当前歌曲挑选歌词") else null,
                        onAction = {
                            if (canQuickSelect) {
                                model.prepareLyricShare(-1)
                                open("lyricShare")
                            }
                        },
                    )
                }
            } else {
                if (searchQuery.isBlank() && !selectionMode) {
                    item("hero_summary") {
                        LyricBookmarkHeroStrip(
                            totalCount = allBookmarks.size,
                            songCount = songCount,
                            onRandomQuote = {
                                spotlightBookmark = allBookmarks.randomOrNull()
                            },
                        )
                    }
                }
                item("filter_chips") {
                    AuraMochiTheme {
                        MochiChipGroup(
                            modifier = Modifier.fillMaxWidth().selectableGroup(),
                            contentPadding = PaddingValues(0.dp),
                            bleed = pageMargin,
                        ) {
                            MochiChip(
                                label = tr("all", "全部") + " (${allBookmarks.size})",
                                selected = effectiveFolderId == null && filter == LyricBookmarkFilter.ALL,
                                onClick = {
                                    activeFolderId = null
                                    filter = LyricBookmarkFilter.ALL
                                },
                            )
                            if (pinnedCount > 0) {
                                MochiChip(
                                    label = tr("lyric_bookmarks_filter_pinned", "已置顶") + " ($pinnedCount)",
                                    selected = effectiveFolderId == null && filter == LyricBookmarkFilter.PINNED,
                                    onClick = {
                                        activeFolderId = null
                                        filter = LyricBookmarkFilter.PINNED
                                    },
                                )
                            }
                            if (notedCount > 0) {
                                MochiChip(
                                    label = tr("lyric_bookmarks_filter_noted", "有笔记") + " ($notedCount)",
                                    selected = effectiveFolderId == null && filter == LyricBookmarkFilter.WITH_NOTE,
                                    onClick = {
                                        activeFolderId = null
                                        filter = LyricBookmarkFilter.WITH_NOTE
                                    },
                                )
                            }
                            folders.forEach { folder ->
                                key(folder.id) {
                                    val count = folderCounts[folder.id] ?: 0
                                    BookmarkFolderChip(
                                        label = "${folder.name} ($count)",
                                        selected = effectiveFolderId == folder.id,
                                        onClick = { activeFolderId = folder.id },
                                        onManage = {
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            managingFolder = folder
                                            renameFolderDraft = folder.name
                                        },
                                    )
                                }
                            }
                            BookmarkCreateFolderPill(
                                label = tr("lyric_bookmark_folder_create_action", "创建…"),
                                onClick = {
                                    createFolderForBookmarkId = null
                                    createFolderNameDraft = ""
                                    createFolderDialogOpen = true
                                },
                            )
                        }
                    }
                }
                if (displayedBookmarks.isEmpty()) {
                    item("no_match") {
                        EmptyState(
                            title = tr("lyric_bookmarks_no_match", "没有匹配的收藏歌词"),
                            summary = tr("lyric_bookmarks_no_match_hint", "试试更换搜索关键词或筛选条件"),
                        )
                    }
                } else {
                    items(displayedBookmarks, key = { it.id }, contentType = { "lyric_bookmark" }) { item ->
                        LyricBookmarkCard(
                            item = item,
                            folders = folders,
                            showTranslation = showTranslation,
                            showPronunciation = showPronunciation,
                            selectionMode = selectionMode,
                            selected = item.id in selectedIds,
                            isCurrentSong = model.current?.key == item.songKey,
                            isSnippetPlaying = snippetPlayer.activeBookmarkId == item.id,
                            onClick = {
                                if (selectionMode) {
                                    selectedIds = if (item.id in selectedIds) selectedIds - item.id else selectedIds + item.id
                                } else {
                                    spotlightBookmark = item
                                }
                            },
                            onLongClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                selectionMode = true
                                selectedIds = selectedIds + item.id
                            },
                            onSnippetPlay = { toggleSnippetFromBookmark(item) },
                            onPlay = { playFromBookmark(item) },
                            onCopy = { copyBookmark(item, withAttribution = false) },
                            onCopyWithSong = { copyBookmark(item, withAttribution = true) },
                            onShareImage = { shareImageFromBookmark(item) },
                            onTogglePin = {
                                val nextPinned = model.lyricBookmarks.togglePinned(item.id)
                                if (nextPinned != null) {
                                    Toast.makeText(
                                        context,
                                        if (nextPinned) tr("lyric_bookmark_pinned", "已置顶")
                                        else tr("lyric_bookmark_unpinned", "已取消置顶"),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            onEditNote = {
                                editingNoteTarget = item
                                editingNoteDraft = item.note
                            },
                            onToggleFolder = { folder ->
                                model.lyricBookmarks.toggleBookmarkInFolder(item.id, folder.id)
                            },
                            onCreateFolderForItem = {
                                createFolderForBookmarkId = item.id
                                createFolderNameDraft = ""
                                createFolderDialogOpen = true
                            },
                            onChangeColor = { color ->
                                model.lyricBookmarks.updateAppearance(item.id, cardColor = color.id)
                            },
                            onChangeStyle = { style ->
                                model.lyricBookmarks.updateAppearance(item.id, cardStyle = style.id)
                            },
                            onDelete = { pendingDeleteSingle = item },
                        )
                    }
                }
            }
        }
    }

    val noteTarget = editingNoteTarget
    AuraInputSheet(
        show = noteTarget != null,
        title = tr("lyric_bookmark_note_title", "歌词笔记"),
        summary = noteTarget?.songTitle?.takeIf { it.isNotBlank() },
        onDismissRequest = { editingNoteTarget = null },
        onConfirm = {
            noteTarget?.let { target ->
                model.lyricBookmarks.updateNote(target.id, editingNoteDraft)
                if (spotlightBookmark?.id == target.id) {
                    spotlightBookmark = target.copy(note = editingNoteDraft.trim())
                }
            }
            editingNoteTarget = null
        },
        confirmLabel = tr("save", "保存"),
    ) {
        MochiTextField(
            value = editingNoteDraft,
            onValueChange = { if (it.length <= 280) editingNoteDraft = it },
            modifier = Modifier.fillMaxWidth().heightIn(min = 96.dp),
            placeholder = tr("lyric_bookmark_note_hint", "记录此刻的心情、回忆或听感…"),
            singleLine = false,
            clearButton = false,
        )
    }

    val spotlight = spotlightBookmark
    AuraActionSheet(
        show = spotlight != null,
        title = tr("lyric_bookmarks", "歌词收藏"),
        showCloseButton = true,
        initiallyExpanded = true,
        onDismissRequest = { spotlightBookmark = null },
    ) {
        if (spotlight != null) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                AuraSheetListCard {
                    MochiSheetListRow(
                        title = spotlight.songTitle.ifBlank { tr("unknown_title", "未命名歌曲") },
                        subtitle = spotlight.songArtist.takeIf(String::isNotBlank),
                        value = formatBookmarkTime(spotlight.startTimeMs),
                        leading = {
                            Artwork(spotlight.songArtwork, Modifier.size(44.dp), cornerRadius = ListArtworkCornerRadius)
                        },
                        leadingSize = 44.dp,
                    )
                }
                AuraSheetListCard(animateHeight = false) {
                    Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        spotlight.lines.forEach { line ->
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                MochiText(line.text, style = MochiTheme.textStyles.titleMedium)
                                if (showPronunciation) {
                                    line.roma?.takeIf(String::isNotBlank)?.let {
                                        MochiText(it, style = MochiTheme.textStyles.footnote, color = MochiTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                                if (showTranslation) {
                                    line.translation?.takeIf(String::isNotBlank)?.let {
                                        MochiText(it, style = MochiTheme.textStyles.bodyMedium, color = MochiTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        if (spotlight.note.isNotBlank()) {
                            MochiText(
                                spotlight.note,
                                style = MochiTheme.textStyles.bodyMedium.copy(fontStyle = FontStyle.Italic),
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                AuraSheetListCard {
                    if (allBookmarks.size > 1) {
                        MochiSheetListRow(
                            title = tr("lyric_bookmark_next_random", "换一句"),
                            onClick = {
                                spotlightBookmark = allBookmarks.filter { it.id != spotlight.id }.randomOrNull() ?: spotlight
                            },
                        )
                    }
                    MochiSheetListRow(title = tr("copy", "复制"), onClick = {
                        copyBookmark(spotlight, withAttribution = true)
                        spotlightBookmark = null
                    })
                    MochiSheetListRow(title = tr("lyric_toolbar_generate_image", "生成图片"), chevron = true, onClick = {
                        spotlightBookmark = null
                        shareImageFromBookmark(spotlight)
                    })
                }
                MochiButton(
                    onClick = {
                        playFromBookmark(spotlight)
                        spotlightBookmark = null
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { MochiText(tr("lyric_bookmark_play_at_time", "直达进度播放")) }
            }
        }
    }

    AuraInputSheet(
        show = createFolderDialogOpen,
        title = tr("lyric_bookmark_folder_create_title", "创建分类文件夹"),
        summary = if (createFolderForBookmarkId != null) {
            tr("lyric_bookmark_folder_create_and_add_summary", "创建后将自动把这条歌词加入该文件夹")
        } else {
            tr("lyric_bookmark_folder_create_summary", "用分类文件夹整理不同心境或主题的收藏歌词")
        },
        onDismissRequest = { createFolderDialogOpen = false },
        onConfirm = {
            val created = model.lyricBookmarks.createFolder(
                name = createFolderNameDraft,
                initialBookmarkId = createFolderForBookmarkId,
            )
            if (created != null) {
                Toast.makeText(
                    context,
                    if (createFolderForBookmarkId != null) {
                        tr("lyric_bookmark_folder_created_added", "已创建并加入「%s」").format(created.name)
                    } else {
                        tr("lyric_bookmark_folder_created", "已创建文件夹「%s」").format(created.name)
                    },
                    Toast.LENGTH_SHORT,
                ).show()
                createFolderDialogOpen = false
                createFolderForBookmarkId = null
            }
        },
        confirmEnabled = createFolderNameDraft.trim().isNotEmpty(),
        confirmLabel = tr("create", "创建"),
    ) {
        val presets = remember(I18n.language) {
            listOf(
                tr("lyric_bookmark_folder_preset_night", "深夜"),
                tr("lyric_bookmark_folder_preset_heal", "治愈"),
                tr("lyric_bookmark_folder_preset_heart", "心动"),
                tr("lyric_bookmark_folder_preset_memory", "回忆"),
                tr("lyric_bookmark_folder_preset_inspire", "励志"),
                tr("lyric_bookmark_folder_preset_rain", "雨天"),
            )
        }
        MochiTextField(
            value = createFolderNameDraft,
            onValueChange = { if (it.length <= 24) createFolderNameDraft = it.replace("\n", "") },
            placeholder = tr("lyric_bookmark_folder_name_hint", "输入文件夹名称…"),
            clearButton = false,
        )
        Row(
            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            presets.forEach { preset ->
                MochiChip(preset, selected = createFolderNameDraft == preset, onClick = { createFolderNameDraft = preset })
            }
        }
    }

    val folderTarget = managingFolder
    AuraInputSheet(
        show = folderTarget != null,
        title = tr("lyric_bookmark_folder_manage_title", "管理文件夹"),
        summary = tr("lyric_bookmark_folder_manage_summary", "重命名或删除此分类（删除文件夹不会移除其中的收藏歌词）"),
        onDismissRequest = { managingFolder = null },
        onConfirm = {
            if (folderTarget != null) {
                if (model.lyricBookmarks.renameFolder(folderTarget.id, renameFolderDraft)) {
                    managingFolder = null
                } else {
                    Toast.makeText(context, tr("lyric_bookmark_folder_name_exists", "已存在同名文件夹"), Toast.LENGTH_SHORT).show()
                }
            }
        },
        confirmEnabled = renameFolderDraft.trim().isNotEmpty(),
        confirmLabel = tr("save", "保存"),
    ) {
        if (folderTarget != null) {
            MochiTextField(
                value = renameFolderDraft,
                onValueChange = { if (it.length <= 24) renameFolderDraft = it.replace("\n", "") },
                clearButton = false,
            )
            MochiButton(
                onClick = {
                    if (activeFolderId == folderTarget.id) activeFolderId = null
                    model.lyricBookmarks.deleteFolder(folderTarget.id)
                    managingFolder = null
                    Toast.makeText(context, tr("lyric_bookmark_folder_deleted", "已删除文件夹"), Toast.LENGTH_SHORT).show()
                },
                modifier = Modifier.fillMaxWidth(),
                style = MochiButtonStyle.Tonal,
            ) {
                MochiText(tr("delete", "删除"), color = MochiTheme.colorScheme.error)
            }
        }
    }

    // Single delete confirm
    val deleteTarget = pendingDeleteSingle
    WindowDialog(
        show = deleteTarget != null,
        title = tr("lyric_bookmark_delete_title", "移除歌词收藏"),
        summary = tr("lyric_bookmark_delete_summary", "确定要从歌词收藏夹中移除这条歌词吗？"),
        onDismissRequest = { pendingDeleteSingle = null },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassDialogButton(
                onClick = { pendingDeleteSingle = null },
                modifier = Modifier.weight(1f),
            ) {
                Text(tr("cancel", "取消"))
            }
            GlassDialogButton(
                onClick = {
                    deleteTarget?.let { model.lyricBookmarks.remove(it.id) }
                    pendingDeleteSingle = null
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(tr("delete", "删除"))
            }
        }
    }

    // Batch delete confirm
    WindowDialog(
        show = confirmBatchDelete,
        title = tr("lyric_bookmark_batch_delete_title", "移除所选收藏"),
        summary = tr("lyric_bookmark_batch_delete_summary", "确定要移除已选中的 %d 条歌词收藏吗？").format(selectedIds.size),
        onDismissRequest = { confirmBatchDelete = false },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            GlassDialogButton(
                onClick = { confirmBatchDelete = false },
                modifier = Modifier.weight(1f),
            ) {
                Text(tr("cancel", "取消"))
            }
            GlassDialogButton(
                onClick = {
                    model.lyricBookmarks.removeAll(selectedIds)
                    confirmBatchDelete = false
                    exitSelection()
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(tr("delete", "删除"))
            }
        }
    }
}

@Composable
private fun LyricBookmarkHeroStrip(
    totalCount: Int,
    songCount: Int,
    onRandomQuote: () -> Unit,
) {
    val primary = MiuixTheme.colorScheme.primary
    val surfaceContainer = MiuixTheme.colorScheme.surfaceContainer
    SeamlessCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 26.dp,
        insideMargin = PaddingValues(0.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            primary.copy(alpha = .12f),
                            surfaceContainer.copy(alpha = 0f),
                        ),
                    ),
                )
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(primary.copy(alpha = .16f)),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    imageVector = MiuixIcons.Symbol.BookmarkSelected.toImageVector(),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    colorFilter = ColorFilter.tint(primary),
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = tr("lyric_bookmarks_summary_count", "%d 条珍藏词句").format(totalCount),
                    color = MiuixTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = tr("lyric_bookmarks_summary_songs", "来自 %d 首歌曲").format(songCount),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(primary.copy(alpha = .14f))
                    .clickable(role = Role.Button, onClick = onRandomQuote)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Image(
                    imageVector = MiuixIcons.Symbol.Refresh.toImageVector(),
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    colorFilter = ColorFilter.tint(primary),
                )
                Text(
                    text = tr("lyric_bookmarks_random_stroll", "随机回味"),
                    color = primary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun BookmarkFolderChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    onManage: () -> Unit,
) {
    val manageLabel = tr("lyric_bookmark_folder_manage_title", "管理文件夹")
    val manage by rememberUpdatedState(onManage)
    var longPressed by remember { mutableStateOf(false) }
    MochiChip(
        label = label,
        selected = selected,
        onClick = { if (!longPressed) onClick() },
        modifier = Modifier
            .semantics {
                onLongClick(label = manageLabel) {
                    manage()
                    true
                }
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(pass = PointerEventPass.Initial)
                    // Mochi claims the down event in Main. Observe later events for long press.
                    awaitPointerEvent(PointerEventPass.Final)
                    awaitLongPressOrCancellation(down.id) ?: return@awaitEachGesture
                    longPressed = true
                    try {
                        manage()
                        // Mochi handles release in Main, so clear the flag after that pass.
                        while (awaitPointerEvent(PointerEventPass.Final).changes.any { it.pressed }) {
                            // Wait for all pointers to leave the chip.
                        }
                    } finally {
                        longPressed = false
                    }
                }
            },
    )
}

@Composable
private fun BookmarkCreateFolderPill(
    label: String,
    onClick: () -> Unit,
) {
    val primary = MiuixTheme.colorScheme.primary
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(primary.copy(alpha = .12f))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Image(
            imageVector = MiuixIcons.Symbol.Add.toImageVector(),
            contentDescription = label,
            modifier = Modifier.size(13.dp),
            colorFilter = ColorFilter.tint(primary),
        )
        Text(
            text = label,
            color = primary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
        )
    }
}

private data class BookmarkCardTheme(
    val accent: Color,
    val secondaryAccent: Color,
    val cardTint: Color,
    val noteBg: Color,
)

@Composable
private fun rememberBookmarkCardTheme(
    colorOption: LyricBookmarkColor,
    artwork: String,
    isDark: Boolean,
): BookmarkCardTheme {
    val defaultPrimary = MiuixTheme.colorScheme.primary
    val baseSurface = MiuixTheme.colorScheme.surfaceContainer
    val coverPalette = if (colorOption == LyricBookmarkColor.COVER) {
        rememberPlayerMonetPalette(artwork)
    } else null

    val targetAccent = when (colorOption) {
        LyricBookmarkColor.DEFAULT -> defaultPrimary
        LyricBookmarkColor.COVER -> Color(coverPalette!!.primary.tone(if (isDark) 78 else 46))
        else -> {
            val seed = Color(colorOption.seedArgb ?: 0xFF5B8DEF)
            if (isDark) lerp(seed, Color.White, 0.22f) else lerp(seed, Color.Black, 0.08f)
        }
    }
    val targetSecondary = when (colorOption) {
        LyricBookmarkColor.DEFAULT -> MiuixTheme.colorScheme.secondary
        LyricBookmarkColor.COVER -> Color(coverPalette!!.tertiary.tone(if (isDark) 72 else 52))
        else -> lerp(targetAccent, if (isDark) Color.White else Color.Black, 0.25f)
    }
    val targetTint = when (colorOption) {
        LyricBookmarkColor.DEFAULT -> Color.Transparent
        LyricBookmarkColor.COVER -> {
            val coverBase = Color(coverPalette!!.primary.tone(if (isDark) 20 else 92))
            lerp(baseSurface, coverBase, if (isDark) 0.56f else 0.52f)
        }
        else -> {
            val seed = Color(colorOption.seedArgb ?: 0xFF5B8DEF)
            lerp(baseSurface, seed, if (isDark) 0.22f else 0.14f)
        }
    }
    val animSpec = tween<Color>(240, easing = FastOutSlowInEasing)
    val accent by animateColorAsState(targetAccent, animSpec, label = "bmAccent")
    val secondaryAccent by animateColorAsState(targetSecondary, animSpec, label = "bmSecondaryAccent")
    val cardTint by animateColorAsState(targetTint, animSpec, label = "bmCardTint")
    val noteBg = accent.copy(alpha = if (isDark) .14f else .09f)
    return BookmarkCardTheme(accent, secondaryAccent, cardTint, noteBg)
}

private fun bookmarkColorLabel(color: LyricBookmarkColor): String = when (color) {
    LyricBookmarkColor.DEFAULT -> tr("default_label", "默认")
    LyricBookmarkColor.COVER -> tr("lyric_bookmark_color_cover", "封面")
    LyricBookmarkColor.SKY -> tr("lyric_bookmark_color_sky", "澄空蓝")
    LyricBookmarkColor.WISTERIA -> tr("lyric_bookmark_color_wisteria", "藤烟紫")
    LyricBookmarkColor.AMBER -> tr("lyric_bookmark_color_amber", "暖琥珀")
    LyricBookmarkColor.ROSE -> tr("lyric_bookmark_color_rose", "玫瑰砂")
    LyricBookmarkColor.SAGE -> tr("lyric_bookmark_color_sage", "苔庭绿")
    LyricBookmarkColor.TEAL -> tr("lyric_bookmark_color_teal", "清泉青")
    LyricBookmarkColor.APRICOT -> tr("lyric_bookmark_color_apricot", "杏霞橙")
    LyricBookmarkColor.INDIGO -> tr("lyric_bookmark_color_indigo", "暮靛蓝")
    LyricBookmarkColor.INK -> tr("lyric_bookmark_color_ink", "墨影灰")
}

private fun bookmarkStyleLabel(style: LyricBookmarkStyle): String = when (style) {
    LyricBookmarkStyle.DEFAULT -> tr("default_label", "默认")
    LyricBookmarkStyle.VINYL -> tr("lyric_bookmark_style_vinyl", "黑胶唱片")
    LyricBookmarkStyle.POSTCARD -> tr("lyric_bookmark_style_postcard", "复古明信片")
    LyricBookmarkStyle.STATIONERY -> tr("lyric_bookmark_style_stationery", "信笺便签")
    LyricBookmarkStyle.AURA_GLOW -> tr("lyric_bookmark_style_aura_glow", "光影渐变")
    LyricBookmarkStyle.MAGAZINE -> tr("lyric_bookmark_style_magazine", "极简杂志")
    LyricBookmarkStyle.CASSETTE -> tr("lyric_bookmark_style_cassette", "磁带倒带")
    LyricBookmarkStyle.POLAROID -> tr("lyric_bookmark_style_polaroid", "拍立得")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LyricBookmarkCard(
    item: LyricBookmark,
    folders: List<LyricBookmarkFolder>,
    showTranslation: Boolean,
    showPronunciation: Boolean,
    selectionMode: Boolean,
    selected: Boolean,
    isCurrentSong: Boolean,
    isSnippetPlaying: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSnippetPlay: () -> Unit,
    onPlay: () -> Unit,
    onCopy: () -> Unit,
    onCopyWithSong: () -> Unit,
    onShareImage: () -> Unit,
    onTogglePin: () -> Unit,
    onEditNote: () -> Unit,
    onToggleFolder: (LyricBookmarkFolder) -> Unit,
    onCreateFolderForItem: () -> Unit,
    onChangeColor: (LyricBookmarkColor) -> Unit,
    onChangeStyle: (LyricBookmarkStyle) -> Unit,
    onDelete: () -> Unit,
) {
    val isDark = MiuixTheme.colorScheme.surface.luminance() < .5f
    val colorOption = remember(item.cardColor) { LyricBookmarkColor.fromId(item.cardColor) }
    val styleOption = remember(item.cardStyle) { LyricBookmarkStyle.fromId(item.cardStyle) }
    val theme = rememberBookmarkCardTheme(colorOption, item.songArtwork, isDark)
    val accent = theme.accent
    val backdrop = LocalToolbarBackdrop.current
    val cornerRadius = when (styleOption) {
        LyricBookmarkStyle.POLAROID -> 16.dp
        LyricBookmarkStyle.POSTCARD -> 14.dp
        LyricBookmarkStyle.MAGAZINE -> 18.dp
        else -> 26.dp
    }
    val cardShape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val miuixHighlight = remember(isDark) {
        if (isDark) GlassEdgeStrokes.MiddleDark else EdgeStrokes.Default
    }
    val highlightAlpha = when {
        selectionMode && selected -> if (isDark) 0.92f else 0.95f
        styleOption == LyricBookmarkStyle.AURA_GLOW -> if (isDark) 0.68f else 0.78f
        else -> if (isDark) 0.48f else 0.65f
    }
    var folderMenuExpanded by remember { mutableStateOf(false) }

    SeamlessCard(
        modifier = Modifier
            .fillMaxWidth()
            .drawWithContent {
                drawContent()
                drawEdgeStroke(cardShape, miuixHighlight, alpha = highlightAlpha)
            },
        cornerRadius = cornerRadius,
        insideMargin = PaddingValues(0.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (theme.cardTint.alpha > 0f) Modifier.background(theme.cardTint) else Modifier,
                )
                .combinedClickable(
                    onClick = onClick,
                    onLongClick = if (!selectionMode) onLongClick else null,
                ),
        ) {
            // Style-specific artistic background layer
            BookmarkStyleBackdropDecoration(
                style = styleOption,
                accent = accent,
                secondaryAccent = theme.secondaryAccent,
                isDark = isDark,
                modifier = Modifier.matchParentSize(),
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Top metadata bar: selection / pin badge / style tag / tappable timestamp / date
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (selectionMode) {
                        AuraCheckbox(
                            checked = selected,
                            onCheckedChange = onClick,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                    if (item.pinned) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(accent.copy(alpha = .16f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Image(
                                MiuixIcons.Symbol.Pin.toImageVector(),
                                null,
                                Modifier.size(11.dp),
                                colorFilter = ColorFilter.tint(accent),
                            )
                            Text(
                                text = tr("pinned", "置顶"),
                                color = accent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    val timePrefix = when (styleOption) {
                        LyricBookmarkStyle.CASSETTE -> "SIDE A · "
                        LyricBookmarkStyle.MAGAZINE -> "QUOTE · "
                        else -> ""
                    }
                    BookmarkSnippetPlayPill(
                        label = "$timePrefix${formatBookmarkTime(item.startTimeMs)}",
                        accent = accent,
                        highlighted = isSnippetPlaying || isCurrentSong || styleOption == LyricBookmarkStyle.CASSETTE,
                        isSnippetPlaying = isSnippetPlaying,
                        enabled = !selectionMode,
                        onTapSnippet = onSnippetPlay,
                        onLongHoldFullPlay = onPlay,
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = formatBookmarkDate(item.createdAt),
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = .75f),
                        fontSize = 11.5.sp,
                    )
                }

                // Lyric quote body adapted to chosen card style
                BookmarkStyledQuoteBody(
                    item = item,
                    style = styleOption,
                    accent = accent,
                    isDark = isDark,
                    showTranslation = showTranslation,
                    showPronunciation = showPronunciation,
                )

                // Personal note strip if present
                if (item.note.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(theme.noteBg)
                            .clickable(enabled = !selectionMode, onClick = onEditNote)
                            .padding(horizontal = 11.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Image(
                            MiuixIcons.Symbol.Edit.toImageVector(),
                            null,
                            Modifier.size(13.dp),
                            colorFilter = ColorFilter.tint(accent.copy(alpha = .85f)),
                        )
                        Text(
                            text = item.note,
                            color = MiuixTheme.colorScheme.onSurface.copy(alpha = .88f),
                            fontSize = 12.5.sp,
                            lineHeight = 17.5.sp,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }

                // Song info row + right-aligned bottom action strip
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Artwork(
                            uri = item.songArtwork,
                            modifier = Modifier.size(36.dp),
                            circular = styleOption == LyricBookmarkStyle.VINYL,
                            cornerRadius = 9.dp,
                            useMemoryPlaceholderScan = false,
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = item.songTitle.ifBlank { tr("unknown_title", "未命名歌曲") },
                                color = if (isCurrentSong) accent else MiuixTheme.colorScheme.onSurface,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (item.songArtist.isNotBlank()) {
                                Text(
                                    text = item.songArtist,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (!selectionMode) {
                            BookmarkCardIconAction(
                                icon = MiuixIcons.Symbol.Play.toImageVector(),
                                contentDescription = tr("lyric_bookmark_play_at_time", "直达进度播放"),
                                tint = accent,
                                onClick = onPlay,
                            )
                        }
                    }

                    if (!selectionMode) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                BookmarkCardIconAction(
                                    icon = MiuixIcons.Symbol.Copy.toImageVector(),
                                    contentDescription = tr("copy", "复制"),
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    onClick = onCopy,
                                )
                                BookmarkCardIconAction(
                                    icon = MiuixIcons.Symbol.ImageSymbol.toImageVector(),
                                    contentDescription = tr("lyric_toolbar_generate_image", "生成图片"),
                                    tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    onClick = onShareImage,
                                )
                                Box {
                                    BookmarkCardIconAction(
                                        icon = MiuixIcons.Symbol.Folder.toImageVector(),
                                        contentDescription = tr("lyric_bookmark_folders", "分类文件夹"),
                                        tint = if (item.folderIds.isNotEmpty()) accent
                                        else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        onClick = { folderMenuExpanded = !folderMenuExpanded },
                                    )
                                    val folderItems = buildList {
                                        folders.forEach { folder ->
                                            add(
                                                DropdownItem(
                                                    text = folder.name,
                                                    selected = folder.id in item.folderIds,
                                                    onClick = { onToggleFolder(folder) },
                                                ),
                                            )
                                        }
                                        add(
                                            DropdownItem(
                                                text = tr("lyric_bookmark_folder_create_action", "创建…"),
                                                onClick = {
                                                    folderMenuExpanded = false
                                                    onCreateFolderForItem()
                                                },
                                            ),
                                        )
                                    }
                                    GlassDropdownPopup(
                                        entries = listOf(DropdownEntry(items = folderItems)),
                                        show = folderMenuExpanded,
                                        onDismiss = { folderMenuExpanded = false },
                                        maxHeight = 296.dp,
                                        dropdownColors = glassDropdownColors(),
                                        backdrop = backdrop,
                                        alignment = PopupPositionProvider.Align.End,
                                        horizontalOffset = 0.dp,
                                        useAnchorVerticalPosition = true,
                                        dismissOnItemClick = false,
                                    )
                                }
                                GlassIconDropdownMenu(
                                    entry = DropdownEntry(
                                        items = LyricBookmarkColor.entries.map { option ->
                                            DropdownItem(
                                                text = bookmarkColorLabel(option),
                                                selected = option == colorOption,
                                                onClick = { onChangeColor(option) },
                                            )
                                        },
                                    ),
                                    backdrop = backdrop,
                                    maxHeight = 320.dp,
                                    trigger = { onMenuClick, enabled ->
                                        BookmarkCardIconAction(
                                            icon = MiuixIcons.Symbol.Background.toImageVector(),
                                            contentDescription = tr("lyric_bookmark_card_color", "卡片颜色"),
                                            tint = if (colorOption != LyricBookmarkColor.DEFAULT) accent
                                            else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            enabled = enabled,
                                            onClick = onMenuClick,
                                        )
                                    },
                                )
                                GlassIconDropdownMenu(
                                    entry = DropdownEntry(
                                        items = LyricBookmarkStyle.entries.map { option ->
                                            DropdownItem(
                                                text = bookmarkStyleLabel(option),
                                                selected = option == styleOption,
                                                onClick = { onChangeStyle(option) },
                                            )
                                        },
                                    ),
                                    backdrop = backdrop,
                                    maxHeight = 320.dp,
                                    trigger = { onMenuClick, enabled ->
                                        BookmarkCardIconAction(
                                            icon = MiuixIcons.Symbol.Moments.toImageVector(),
                                            contentDescription = tr("lyric_bookmark_card_style", "卡片样式"),
                                            tint = if (styleOption != LyricBookmarkStyle.DEFAULT) accent
                                            else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            enabled = enabled,
                                            onClick = onMenuClick,
                                        )
                                    },
                                )
                                GlassIconDropdownMenu(
                                    entry = DropdownEntry(
                                        items = listOf(
                                            DropdownItem(
                                                text = if (item.pinned) tr("unpin", "取消置顶") else tr("pin", "置顶"),
                                                onClick = onTogglePin,
                                            ),
                                            DropdownItem(
                                                text = if (item.note.isBlank()) tr("lyric_bookmark_add_note", "添加笔记")
                                                else tr("lyric_bookmark_edit_note", "编辑笔记"),
                                                onClick = onEditNote,
                                            ),
                                            DropdownItem(
                                                text = tr("lyric_bookmark_copy_with_song", "带歌名复制"),
                                                onClick = onCopyWithSong,
                                            ),
                                            DropdownItem(
                                                text = tr("delete", "删除"),
                                                onClick = onDelete,
                                            ),
                                        ),
                                    ),
                                    backdrop = backdrop,
                                    trigger = { onMenuClick, enabled ->
                                        BookmarkCardIconAction(
                                            icon = MiuixIcons.Symbol.More.toImageVector(),
                                            contentDescription = tr("more", "更多"),
                                            tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                            enabled = enabled,
                                            onClick = onMenuClick,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BookmarkStyleBackdropDecoration(
    style: LyricBookmarkStyle,
    accent: Color,
    secondaryAccent: Color,
    isDark: Boolean,
    modifier: Modifier = Modifier,
) {
    when (style) {
        LyricBookmarkStyle.DEFAULT -> {
            Box(modifier) {
                Text(
                    text = "“",
                    color = accent.copy(alpha = if (isDark) .13f else .10f),
                    fontSize = 54.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 14.dp),
                )
            }
        }
        LyricBookmarkStyle.VINYL -> {
            Canvas(modifier) {
                val center = Offset(size.width * 0.94f, size.height * 0.14f)
                val maxR = size.minDimension * 0.42f
                drawCircle(
                    color = accent.copy(alpha = if (isDark) 0.10f else 0.08f),
                    radius = maxR,
                    center = center,
                )
                for (step in 1..4) {
                    drawCircle(
                        color = accent.copy(alpha = if (isDark) 0.16f else 0.14f),
                        radius = maxR * (0.35f + step * 0.15f),
                        center = center,
                        style = Stroke(width = 1.dp.toPx()),
                    )
                }
                drawCircle(
                    color = accent.copy(alpha = if (isDark) 0.28f else 0.22f),
                    radius = maxR * 0.22f,
                    center = center,
                )
                drawCircle(
                    color = if (isDark) Color(0xFF14161A) else Color.White,
                    radius = maxR * 0.06f,
                    center = center,
                )
            }
        }
        LyricBookmarkStyle.POSTCARD -> {
            Canvas(modifier) {
                val inset = 7.dp.toPx()
                val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f), 0f)
                drawRoundRect(
                    color = accent.copy(alpha = if (isDark) 0.28f else 0.24f),
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2f, size.height - inset * 2f),
                    cornerRadius = CornerRadius(10.dp.toPx(), 10.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx(), pathEffect = dash),
                )
                // Postage stamp box in top-end
                val stampW = 30.dp.toPx()
                val stampH = 36.dp.toPx()
                val stampLeft = size.width - inset - stampW - 8.dp.toPx()
                val stampTop = inset + 26.dp.toPx()
                drawRoundRect(
                    color = accent.copy(alpha = if (isDark) 0.18f else 0.16f),
                    topLeft = Offset(stampLeft, stampTop),
                    size = Size(stampW, stampH),
                    cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                    style = Stroke(width = 1.dp.toPx()),
                )
                // Postmark circle overlapping stamp
                drawCircle(
                    color = accent.copy(alpha = if (isDark) 0.16f else 0.14f),
                    radius = 16.dp.toPx(),
                    center = Offset(stampLeft - 6.dp.toPx(), stampTop + stampH * 0.55f),
                    style = Stroke(width = 1.dp.toPx()),
                )
            }
        }
        LyricBookmarkStyle.STATIONERY -> {
            Canvas(modifier) {
                val lineSpacing = 24.dp.toPx()
                val ruleColor = accent.copy(alpha = if (isDark) 0.10f else 0.09f)
                var y = 44.dp.toPx()
                while (y < size.height - 64.dp.toPx()) {
                    drawLine(
                        color = ruleColor,
                        start = Offset(16.dp.toPx(), y),
                        end = Offset(size.width - 16.dp.toPx(), y),
                        strokeWidth = 0.8.dp.toPx(),
                    )
                    y += lineSpacing
                }
                // Left margin accent rule
                drawLine(
                    color = accent.copy(alpha = if (isDark) 0.24f else 0.20f),
                    start = Offset(24.dp.toPx(), 40.dp.toPx()),
                    end = Offset(24.dp.toPx(), size.height - 62.dp.toPx()),
                    strokeWidth = 1.2.dp.toPx(),
                )
            }
        }
        LyricBookmarkStyle.AURA_GLOW -> {
            Canvas(modifier) {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            accent.copy(alpha = if (isDark) 0.26f else 0.18f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.12f, size.height * 0.15f),
                        radius = size.maxDimension * 0.72f,
                    ),
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            secondaryAccent.copy(alpha = if (isDark) 0.22f else 0.14f),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * 0.88f, size.height * 0.85f),
                        radius = size.maxDimension * 0.65f,
                    ),
                )
            }
        }
        LyricBookmarkStyle.MAGAZINE -> {
            Box(modifier) {
                Text(
                    text = "“",
                    color = accent.copy(alpha = if (isDark) .18f else .14f),
                    fontSize = 76.sp,
                    fontWeight = FontWeight.Black,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 2.dp, end = 14.dp),
                )
            }
        }
        LyricBookmarkStyle.CASSETTE -> {
            Canvas(modifier) {
                val reelY = 58.dp.toPx()
                val reelR = 12.dp.toPx()
                val rightX = size.width - 28.dp.toPx()
                val leftX = rightX - 34.dp.toPx()
                val reelColor = accent.copy(alpha = if (isDark) 0.22f else 0.18f)
                listOf(leftX, rightX).forEach { cx ->
                    drawCircle(reelColor, reelR, Offset(cx, reelY), style = Stroke(1.3.dp.toPx()))
                    drawCircle(reelColor, reelR * 0.36f, Offset(cx, reelY))
                }
                drawLine(
                    color = reelColor,
                    start = Offset(leftX + reelR, reelY),
                    end = Offset(rightX - reelR, reelY),
                    strokeWidth = 1.dp.toPx(),
                )
            }
        }
        LyricBookmarkStyle.POLAROID -> {
            // Polaroid draws its framing inside the quote body itself
            Box(modifier)
        }
    }
}

@Composable
private fun BookmarkStyledQuoteBody(
    item: LyricBookmark,
    style: LyricBookmarkStyle,
    accent: Color,
    isDark: Boolean,
    showTranslation: Boolean,
    showPronunciation: Boolean,
) {
    val previewLines = item.lines.take(6)
    val textAlign = if (style == LyricBookmarkStyle.POLAROID) TextAlign.Center else TextAlign.Start

    @Composable
    fun LinesBlock(modifier: Modifier = Modifier) {
        Column(
            modifier = modifier,
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = if (textAlign == TextAlign.Center) Alignment.CenterHorizontally else Alignment.Start,
        ) {
            previewLines.forEach { line ->
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    horizontalAlignment = if (textAlign == TextAlign.Center) Alignment.CenterHorizontally else Alignment.Start,
                ) {
                    Text(
                        text = line.text,
                        color = MiuixTheme.colorScheme.onSurface,
                        fontSize = if (style == LyricBookmarkStyle.MAGAZINE) 16.5.sp else 15.5.sp,
                        lineHeight = if (style == LyricBookmarkStyle.MAGAZINE) 24.sp else 22.5.sp,
                        fontWeight = if (style == LyricBookmarkStyle.MAGAZINE) FontWeight.SemiBold else FontWeight.Medium,
                        textAlign = textAlign,
                    )
                    if (showPronunciation && !line.roma.isNullOrBlank()) {
                        Text(
                            text = line.roma,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = .78f),
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            textAlign = textAlign,
                        )
                    }
                    if (showTranslation && !line.translation.isNullOrBlank()) {
                        Text(
                            text = line.translation,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            fontSize = 13.sp,
                            lineHeight = 18.5.sp,
                            textAlign = textAlign,
                        )
                    }
                }
            }
            if (item.lines.size > previewLines.size) {
                Text(
                    text = tr("lyric_bookmark_more_lines", "还有 %d 句…").format(item.lines.size - previewLines.size),
                    color = accent.copy(alpha = .85f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }

    val innerShape = remember { RoundedCornerShape(12.dp) }
    val innerHighlight = remember(isDark) {
        if (isDark) GlassEdgeStrokes.MiddleDark else EdgeStrokes.Default
    }

    when (style) {
        LyricBookmarkStyle.POLAROID -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(innerShape)
                    .background(
                        if (isDark) Color.White.copy(alpha = 0.05f) else Color.White.copy(alpha = 0.72f),
                    )
                    .drawWithContent {
                        drawContent()
                        drawEdgeStroke(innerShape, innerHighlight, alpha = if (isDark) 0.36f else 0.52f)
                    }
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) {
                LinesBlock(Modifier.fillMaxWidth())
            }
        }
        LyricBookmarkStyle.MAGAZINE -> {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(accent.copy(alpha = if (isDark) 0.28f else 0.22f)),
                )
                LinesBlock(Modifier.fillMaxWidth())
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(MiuixTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.12f else 0.09f)),
                )
            }
        }
        LyricBookmarkStyle.CASSETTE -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(innerShape)
                    .background(MiuixTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.05f else 0.04f))
                    .drawWithContent {
                        drawContent()
                        drawEdgeStroke(innerShape, innerHighlight, alpha = if (isDark) 0.38f else 0.50f)
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                LinesBlock(Modifier.fillMaxWidth())
            }
        }
        LyricBookmarkStyle.STATIONERY -> {
            LinesBlock(Modifier.fillMaxWidth().padding(start = 16.dp))
        }
        else -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(((previewLines.size.coerceAtMost(5) * 24) + 8).dp)
                        .clip(CircleShape)
                        .background(
                            Brush.verticalGradient(
                                listOf(accent, accent.copy(alpha = .28f)),
                            ),
                        ),
                )
                LinesBlock(Modifier.weight(1f))
            }
        }
    }
}

private const val SNIPPET_FULL_PLAY_HOLD_MS = 3_000L

@Composable
private fun BookmarkSnippetPlayPill(
    label: String,
    accent: Color,
    highlighted: Boolean,
    isSnippetPlaying: Boolean,
    enabled: Boolean,
    onTapSnippet: () -> Unit,
    onLongHoldFullPlay: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val currentTap by rememberUpdatedState(onTapSnippet)
    val currentLongHold by rememberUpdatedState(onLongHoldFullPlay)
    val holdProgress = remember { Animatable(0f) }

    val baseBg = if (highlighted) accent.copy(alpha = .16f)
    else MiuixTheme.colorScheme.onSurface.copy(alpha = .06f)
    val fgColor = if (highlighted) accent else MiuixTheme.colorScheme.onSurfaceVariantSummary

    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 84.dp, minHeight = 42.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    var longTriggered = false
                    val holdJob = scope.launch {
                        holdProgress.snapTo(0f)
                        holdProgress.animateTo(
                            targetValue = 1f,
                            animationSpec = tween(
                                durationMillis = SNIPPET_FULL_PLAY_HOLD_MS.toInt(),
                                easing = LinearEasing,
                            ),
                        )
                        longTriggered = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentLongHold()
                        holdProgress.snapTo(0f)
                    }
                    val up = waitForUpOrCancellation()
                    holdJob.cancel()
                    if (up != null) {
                        up.consume()
                    }
                    if (!longTriggered) {
                        scope.launch { holdProgress.snapTo(0f) }
                        if (up != null) {
                            currentTap()
                        }
                    }
                }
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(baseBg)
                .drawWithContent {
                    val p = holdProgress.value
                    if (p > 0f) {
                        drawRect(
                            color = accent.copy(alpha = 0.28f),
                            size = Size(size.width * p.coerceIn(0f, 1f), size.height),
                        )
                    }
                    drawContent()
                }
                .padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Image(
                    imageVector = if (isSnippetPlaying) {
                        MiuixIcons.Symbol.Pause.toImageVector()
                    } else {
                        MiuixIcons.Symbol.Play.toImageVector()
                    },
                    contentDescription = tr("lyric_bookmark_play_at_time", "直达进度播放"),
                    modifier = Modifier.size(13.dp),
                    colorFilter = ColorFilter.tint(fgColor),
                )
                Text(
                    text = label,
                    color = fgColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
    }
}

@Composable
private fun BookmarkCardIconAction(
    icon: ImageVector,
    contentDescription: String,
    tint: Color,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            imageVector = icon,
            contentDescription = contentDescription,
            modifier = Modifier.size(18.dp),
            colorFilter = ColorFilter.tint(if (enabled) tint else tint.copy(alpha = .38f)),
        )
    }
}

private fun formatBookmarkTime(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L) / 1000L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%02d:%02d".format(min, sec)
}

private fun formatBookmarkDate(timestampMs: Long): String {
    if (timestampMs <= 0L) return ""
    val pattern = "yyyy/MM/dd"
    return runCatching {
        SimpleDateFormat(pattern, Locale.getDefault()).format(Date(timestampMs))
    }.getOrDefault("")
}

private fun timestampSlug(): String =
    runCatching {
        SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
    }.getOrDefault("backup")
