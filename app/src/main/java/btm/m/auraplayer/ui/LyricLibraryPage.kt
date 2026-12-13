package btm.m.auraplayer.ui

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
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.lyrics.LocalLyricEntry
import btm.m.auraplayer.ui.player.PlayerNavigationGeometry
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.ToolbarPosition
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Import
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LyricLibraryPage(
    model: AuraViewModel,
    back: () -> Unit,
) {
    val context = LocalContext.current
    val app = context.applicationContext as AuraApplication
    val store = app.lyricLibrary
    val entries by store.entriesState.collectAsState()
    var showEditor by remember { mutableStateOf(false) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var title by remember { mutableStateOf("") }
    var artist by remember { mutableStateOf("") }
    var aliases by remember { mutableStateOf("") }
    var lyricBytes by remember { mutableStateOf<ByteArray?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var confirmBatchDelete by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf(emptyList<LocalLyricEntry>()) }

    fun closeSelection() {
        selectionMode = false
        selectedIds = emptySet()
    }

    fun toggleSelection(id: String) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
    }

    fun openEditor(entry: LocalLyricEntry?) {
        editingId = entry?.id
        title = entry?.title.orEmpty()
        artist = entry?.artist.orEmpty()
        aliases = entry?.aliases.orEmpty()
        lyricBytes = null
        showEditor = true
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?.takeIf { it.isNotEmpty() }
                ?: error("empty lyric file")
        }.onSuccess { lyricBytes = it }.onFailure {
            Toast.makeText(context, tr("lyric_library_file_import_failed", "歌词文件导入失败"), Toast.LENGTH_SHORT).show()
        }
    }
    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.use(store::importZip)
                ?: error("unable to open zip")
            app.lyricsRepository.clear()
        }.onSuccess {
            Toast.makeText(context, tr("lyric_library_imported", "歌词库已导入"), Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, tr("lyric_library_import_failed", "歌词库导入失败"), Toast.LENGTH_SHORT).show()
        }
    }
    val exporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        val selected = pendingExport
        pendingExport = emptyList()
        if (uri == null || selected.isEmpty()) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { store.writeZip(selected, it) }
                ?: error("unable to create zip")
        }.onSuccess {
            Toast.makeText(context, tr("lyric_library_exported", "歌词已导出"), Toast.LENGTH_SHORT).show()
            closeSelection()
        }.onFailure {
            Toast.makeText(context, tr("lyric_library_export_failed", "歌词导出失败"), Toast.LENGTH_SHORT).show()
        }
    }

    BackHandler(enabled = selectionMode) { closeSelection() }

    val playerClearance = if (model.current != null) {
        PlayerNavigationGeometry.miniHeight + PlayerNavigationGeometry.bottomSpacing + 14.dp
    } else {
        0.dp
    }

    AppPage(
        title = tr("lyric_library", "歌词库"),
        onBack = back,
        toolbarActionsInset = if (selectionMode) 64.dp else MochiToolbarGroupTitleInset,
        actions = {
            AnimatedVisibility(
                visible = !selectionMode,
                enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = .9f),
                exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = .9f),
            ) {
                MochiToolbarActionGroup(
                    first = ToolbarAction(
                        icon = MiuixIcons.Symbol.Import.toImageVector(),
                        label = tr("lyric_library_import", "导入"),
                        onClick = {
                            importer.launch(
                                arrayOf("application/zip", "application/x-zip-compressed"),
                            )
                        },
                    ),
                    second = ToolbarAction(
                        icon = MiuixIcons.Symbol.Add.toImageVector(),
                        label = tr("add", "添加"),
                        onClick = { openEditor(null) },
                    ),
                )
            }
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
                            IconButton(onClick = {
                                selectedIds = if (selectedIds.size == entries.size) {
                                    emptySet()
                                } else {
                                    entries.mapTo(linkedSetOf(), LocalLyricEntry::id)
                                }
                            }) {
                                Icon(
                                    MiuixIcons.Symbol.SelectAll.toImageVector(),
                                    tr("lyric_library_select_all", "全选"),
                                    Modifier.size(26.4.dp),
                                )
                            }
                            IconButton(
                                enabled = selectedIds.isNotEmpty(),
                                onClick = {
                                    pendingExport = entries.filter { it.id in selectedIds }
                                    val stamp = SimpleDateFormat("yyyyMMddHHmm", Locale.US).format(Date())
                                    exporter.launch("AuraPlayer_Lyrics_$stamp.zip")
                                },
                            ) {
                                Icon(
                                    MiuixIcons.Symbol.Download.toImageVector(),
                                    tr("export", "导出"),
                                    Modifier.size(26.4.dp),
                                )
                            }
                            IconButton(
                                enabled = selectedIds.isNotEmpty(),
                                onClick = { confirmBatchDelete = true },
                            ) {
                                Icon(
                                    MiuixIcons.Symbol.Delete.toImageVector(),
                                    tr("delete", "删除"),
                                    Modifier.size(26.4.dp),
                                    tint = if (selectedIds.isNotEmpty()) {
                                        Color(0xFFD32F2F)
                                    } else {
                                        MiuixTheme.colorScheme.disabledOnSecondaryVariant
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
        val bottomExtra = (if (selectionMode) 112.dp else 28.dp) +
            if (model.current != null) 76.dp else 0.dp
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
            if (entries.isEmpty()) {
                item(key = "lyric_library_empty") {
                    SeamlessCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 26.dp,
                        insideMargin = PaddingValues(horizontal = 24.dp, vertical = 32.dp),
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = tr("lyric_library_empty_title", "歌词库为空"),
                                style = MiuixTheme.textStyles.title3,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = tr(
                                    "lyric_library_empty_hint",
                                    "点击右上角添加 LRC / TTML 歌词文件，或导入兼容的歌词库 ZIP 包；长按条目可批量导出或删除",
                                ),
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
            items(entries, key = LocalLyricEntry::id) { entry ->
                SeamlessCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 26.dp,
                    insideMargin = PaddingValues(16.dp),
                    onClick = {
                        if (selectionMode) toggleSelection(entry.id) else openEditor(entry)
                    },
                    onLongPress = {
                        selectionMode = true
                        selectedIds = selectedIds + entry.id
                    },
                ) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                entry.title,
                                style = MiuixTheme.textStyles.body1,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${entry.artist} · ${entry.type}",
                                style = MiuixTheme.textStyles.body2,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                        }
                        AnimatedVisibility(
                            visible = selectionMode,
                            enter = fadeIn(tween(180)) + slideInHorizontally(tween(220)) { it / 2 },
                            exit = fadeOut(tween(120)) + slideOutHorizontally(tween(160)) { it / 2 },
                        ) {
                            Checkbox(
                                state = if (entry.id in selectedIds) ToggleableState.On else ToggleableState.Off,
                                onClick = { toggleSelection(entry.id) },
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    if (showEditor) {
        val canSave = title.isNotBlank() && artist.isNotBlank() &&
            (editingId != null || lyricBytes != null)
        AuraInputSheet(
            show = !confirmDelete,
            title = if (editingId != null) {
                tr("lyric_library_edit_title", "编辑歌词")
            } else {
                tr("lyric_library_add_title", "添加歌词")
            },
            onDismissRequest = { showEditor = false },
            onConfirm = {
                runCatching {
                    store.save(editingId, title, artist, aliases, lyricBytes)
                    app.lyricsRepository.clear()
                }.onSuccess {
                    showEditor = false
                }.onFailure {
                    Toast.makeText(
                        context,
                        tr("lyric_library_save_failed", "歌词保存失败"),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            },
            confirmEnabled = canSave,
            confirmLabel = tr("save", "保存"),
        ) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                MochiFormField(
                    value = title,
                    onValueChange = { title = it.take(256) },
                    label = tr("lyric_library_song_title", "歌曲标题"),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                MochiFormField(
                    value = artist,
                    onValueChange = { artist = it.take(256) },
                    label = tr("lyric_library_song_artist", "歌曲艺术家"),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                MochiFormField(
                    value = aliases,
                    onValueChange = { aliases = it.take(1024) },
                    label = tr("lyric_library_song_aliases", "歌曲别名（使用逗号分隔）"),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                MochiButton(
                    style = MochiButtonStyle.Tonal,
                    onClick = { picker.launch(arrayOf("*/*")) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    MochiText(
                        if (editingId != null || lyricBytes != null) {
                            tr("lyric_library_file_imported", "歌词文件 · 已导入")
                        } else {
                            tr("lyric_library_file", "歌词文件")
                        },
                    )
                }
                if (editingId != null) {
                    MochiButton(
                        style = MochiButtonStyle.Tonal,
                        onClick = { confirmDelete = true },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        MochiText(tr("delete", "删除"), color = ui.feice.mochi.theme.MochiTheme.colorScheme.error)
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        WindowDialog(
            show = true,
            title = tr("lyric_library_delete_confirm", "删除这首歌？"),
            onDismissRequest = { confirmDelete = false },
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassDialogButton(
                    onClick = { confirmDelete = false },
                    modifier = Modifier.weight(1f),
                ) { Text(tr("cancel", "取消")) }
                GlassDialogButton(
                    onClick = {
                        editingId?.let(store::delete)
                        app.lyricsRepository.clear()
                        confirmDelete = false
                        showEditor = false
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(tr("delete", "删除"), color = Color(0xFFD32F2F)) }
            }
        }
    }

    if (confirmBatchDelete) {
        WindowDialog(
            show = true,
            title = tr("lyric_library_batch_delete_confirm", "删除所选歌词？"),
            onDismissRequest = { confirmBatchDelete = false },
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassDialogButton(
                    onClick = { confirmBatchDelete = false },
                    modifier = Modifier.weight(1f),
                ) { Text(tr("cancel", "取消")) }
                GlassDialogButton(
                    onClick = {
                        store.delete(selectedIds)
                        app.lyricsRepository.clear()
                        confirmBatchDelete = false
                        closeSelection()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(tr("delete", "删除"), color = Color(0xFFD32F2F)) }
            }
        }
    }
}
