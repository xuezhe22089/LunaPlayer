// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.MAX_MANUAL_IMPORT_COUNT
import btm.m.auraplayer.data.ManualAudioDraft
import btm.m.auraplayer.data.ManualImportStore
import btm.m.auraplayer.data.SCAN_MINIMUM_SECONDS_RANGE
import btm.m.auraplayer.data.mergeManualAudioSelection
import btm.m.auraplayer.data.removeManualAudioSelection
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.layout.DialogDefaults
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun AudioScanGroup(model: AuraViewModel, open: (String) -> Unit) {
    val context = LocalContext.current
    val settings = model.settings.value
    val scanning = model.scanning
    val manualCount = model.manualImportCount

    var showBlacklist by remember { mutableStateOf(false) }
    var showFilenameBlockRules by rememberSaveable { mutableStateOf(false) }
    var showManualImport by remember { mutableStateOf(false) }
    var showRescanDialog by remember { mutableStateOf(false) }

    val treePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        Toast.makeText(
            context,
            tr("partial_scan_started", "正在扫描所选文件夹…"),
            Toast.LENGTH_SHORT,
        ).show()
        model.scanFolder(uri) { count ->
            Toast.makeText(
                context,
                tr("scan_complete_count", "扫描完成，共 %d 首歌曲").format(count),
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val manualSummary = if (manualCount > 0) {
        tr("manual_import_count_summary", "已导入 %d 首手动选择的歌曲").format(manualCount)
    } else {
        tr("manual_import_summary", "从文件选择器手动导入音频文件")
    }

    Group(tr("scan", "扫描")) {
        SettingsHighlightItem("audio_blacklist") {
            Preference(
                title = tr("blacklist", "黑名单"),
                summary = if (settings.whitelist) tr("scan_folder_blacklist_paused", "白名单已开启，文件夹黑名单暂不生效")
                    else tr("blacklist_summary", "黑名单中的文件夹不会在音乐库中显示"),
            ) { showBlacklist = true }
        }
        val blockedCount = model.blockedSongs.size
        Preference(
            title = tr("blocked_songs", "已屏蔽的歌曲"),
            summary = if (blockedCount > 0) {
                tr("blocked_songs_count_summary", "已屏蔽 %d 首歌曲").format(blockedCount)
            } else {
                tr("blocked_songs_empty_summary", "暂无已屏蔽的歌曲")
            },
        ) { open("blocked_songs") }
        val filenameRuleCount = settings.filenameBlockRules.count
        Preference(
            title = tr("scan_filename_block", "文件名屏蔽"),
            summary = when {
                filenameRuleCount == 0 -> tr("scan_filename_no_rules", "暂无规则")
                !settings.filenameBlockRules.enabled -> tr("scan_filename_rules_paused", "%d 条规则 · 已暂停").format(filenameRuleCount)
                else -> tr("scan_filename_rules_active", "%d 条规则 · 已启用").format(filenameRuleCount)
            },
        ) { showFilenameBlockRules = true }
        SwitchPreference(
            title = tr("whitelist", "白名单"),
            summary = tr("whitelist_summary", "只显示 Music 目录中的音乐"),
            checked = settings.whitelist,
        ) {
            model.updateSettings { current -> current.copy(whitelist = it) }
        }
        SwitchPreference(
            title = tr("filter_duration", "筛选歌曲时长"),
            summary = tr("filter_duration_summary", "隐藏低于最短时长的音频文件"),
            checked = settings.durationFilter,
        ) {
            model.updateSettings { current -> current.copy(durationFilter = it) }
        }
        BlurAnimatedVisibility(settings.durationFilter, label = "duration_filter") {
            EditableSliderPreference(
                value = settings.minimumSeconds.toFloat(),
                onValueChange = { value ->
                    val seconds = value.roundToInt().coerceIn(SCAN_MINIMUM_SECONDS_RANGE)
                    model.updateSettings { current -> current.copy(minimumSeconds = seconds) }
                },
                onValueChangeFinished = { model.refreshLibrary(debounce = false) },
                title = tr("minimum_duration", "最短歌曲时长"),
                valueText = tr("seconds_value", "%d 秒").format(settings.minimumSeconds),
                valueRange = SCAN_MINIMUM_SECONDS_RANGE.first.toFloat()..SCAN_MINIMUM_SECONDS_RANGE.last.toFloat(),
                steps = SCAN_MINIMUM_SECONDS_RANGE.last - SCAN_MINIMUM_SECONDS_RANGE.first - 1,
                defaultValue = 15f,
            )
        }
        Preference(
            title = tr("manual_import_songs", "手动导入歌曲"),
            summary = manualSummary,
            enabled = !scanning,
        ) { showManualImport = true }
        Preference(
            title = tr("rescan", "重新扫描"),
            summary = tr("rescan_summary", "选择全盘扫描或部分扫描"),
            enabled = !scanning,
        ) { showRescanDialog = true }
    }

    if (showBlacklist) {
        BlacklistSheet(model) { showBlacklist = false }
    }
    if (showFilenameBlockRules) {
        FilenameBlockRulesDialog(settings.filenameBlockRules, onSave = { rules ->
            model.updateSettings { it.copy(filenameBlockRules = rules) }
            showFilenameBlockRules = false
        }, onDismiss = { showFilenameBlockRules = false })
    }
    ManualImportSongsSheet(
        show = showManualImport,
        model = model,
        onDismiss = { showManualImport = false },
    )
    RescanModeSheet(
        show = showRescanDialog,
        onFullScan = {
            showRescanDialog = false
            model.refreshLibrary(debounce = false) { count ->
                Toast.makeText(
                    context,
                    tr("scan_complete_count", "扫描完成，共 %d 首歌曲").format(count),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        },
        onPartialScan = {
            showRescanDialog = false
            treePicker.launch(null)
        },
        onDismiss = { showRescanDialog = false },
    )
}

@Composable
private fun ManualImportSongsSheet(
    show: Boolean,
    model: AuraViewModel,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val importStore = remember(context) { ManualImportStore(context) }

    var selectedDrafts by remember { mutableStateOf<List<ManualAudioDraft>>(emptyList()) }
    var readingSelection by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<ManualAudioDraft?>(null) }

    val multiAudioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        readingSelection = true
        scope.launch {
            val (merged, skipped) = try {
                mergeManualAudioSelection(
                    existing = selectedDrafts,
                    incoming = importStore.inspectPickedUris(uris),
                    maxCount = MAX_MANUAL_IMPORT_COUNT,
                )
            } finally {
                readingSelection = false
            }
            selectedDrafts = merged
            if (skipped > 0) {
                Toast.makeText(
                    context,
                    tr(
                        "manual_import_limit_reached",
                        "最多只能选择 20 个文件，已忽略多出的 %d 个文件",
                    ).format(skipped),
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val busy = readingSelection || importing
    AuraMochiSheet(
        show = show,
        onDismissRequest = onDismiss,
        dismissEnabled = !importing && !showClearConfirm && pendingDelete == null,
    ) {
        AuraMochiSheetHeader(
            title = tr("manual_import_songs", "手动导入歌曲"),
            onClose = onDismiss,
            onConfirm = null,
            closeEnabled = !importing && !showClearConfirm && pendingDelete == null,
        )
        AuraMochiSheetContent(
            modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = DialogDefaults.MaxWidth),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MochiText(
                text = tr("manual_import_hint", "点击下方按钮选择音频文件导入，允许多选，最多选择20个文件"),
                style = MochiTheme.textStyles.bodyMedium,
                color = MochiTheme.colorScheme.onSurfaceVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MochiButton(
                    onClick = { multiAudioPicker.launch(arrayOf("audio/*", "application/ogg")) },
                    modifier = Modifier.weight(1f),
                    enabled = !busy && selectedDrafts.size < MAX_MANUAL_IMPORT_COUNT,
                    style = MochiButtonStyle.Tonal,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                ) { MochiText(tr("select_files", "选择文件")) }
                MochiButton(
                    onClick = { showClearConfirm = true },
                    modifier = Modifier.weight(1f),
                    enabled = !busy && selectedDrafts.isNotEmpty(),
                    style = MochiButtonStyle.Tonal,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                ) { MochiText(tr("clear", "清除")) }
            }
            MochiButton(
                onClick = {
                    val drafts = selectedDrafts
                    if (busy || drafts.isEmpty()) return@MochiButton
                    importing = true
                    model.importManualSongs(drafts) { importedCount ->
                        importing = false
                        selectedDrafts = emptyList()
                        Toast.makeText(
                            context,
                            tr("manual_import_done", "已导入 %d 首歌曲").format(importedCount),
                            Toast.LENGTH_SHORT,
                        ).show()
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy && selectedDrafts.isNotEmpty(),
            ) {
                MochiText(if (importing) tr("importing", "正在导入…") else tr("import_action", "导入"))
            }
            if (busy) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MochiActivityIndicator()
                    MochiText(
                        text = if (readingSelection) {
                            tr("reading_audio_files", "正在读取音频信息…")
                        } else {
                            tr("importing", "正在导入…")
                        },
                        style = MochiTheme.textStyles.bodyMedium,
                        color = MochiTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else if (selectedDrafts.isEmpty()) {
                MochiText(
                    tr("not_imported", "未导入"),
                    style = MochiTheme.textStyles.bodyMedium,
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (selectedDrafts.isNotEmpty()) {
                AuraSheetListCard {
                    for (item in selectedDrafts) key(item.uri) {
                        MochiSheetListRow(
                            title = item.fileName,
                            leadingSize = 36.dp,
                            leading = { Artwork(item.artwork, Modifier.fillMaxSize(), cornerRadius = 7.dp) },
                            trailing = {
                                MochiButton(
                                    onClick = { pendingDelete = item },
                                    enabled = !busy,
                                    style = MochiButtonStyle.Text,
                                    minHeight = 40.dp,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                                ) { MochiText(tr("remove", "移除")) }
                            },
                        )
                    }
                }
            }
        }
        AuraConfirmationDialog(
            show = show && showClearConfirm,
            title = tr("clear_selected_files_title", "确认清除"),
            summary = tr("clear_selected_files_summary", "确定要清除当前已选择的 %d 个音频文件吗？")
                .format(selectedDrafts.size) + "\n" +
                tr("clear_selected_files_note", "此操作仅清空本次待导入选择列表，不会删除本地音频文件。"),
            confirmLabel = tr("clear", "清除"),
            onDismissRequest = { showClearConfirm = false },
            destructive = true,
        ) {
            selectedDrafts = emptyList()
        }
        val targetDelete = pendingDelete
        AuraConfirmationDialog(
            show = show && targetDelete != null,
            title = tr("remove_selected_audio_title", "删除已选文件"),
            summary = tr("remove_selected_audio_summary", "确定要从待导入列表中移除「%s」吗？")
                .format(targetDelete?.fileName.orEmpty()),
            confirmLabel = tr("remove", "移除"),
            onDismissRequest = { pendingDelete = null },
            destructive = true,
        ) {
            if (targetDelete != null) {
                selectedDrafts = removeManualAudioSelection(selectedDrafts, targetDelete.uri)
            }
        }
    }
}

@Composable
private fun RescanModeSheet(
    show: Boolean,
    onFullScan: () -> Unit,
    onPartialScan: () -> Unit,
    onDismiss: () -> Unit,
) {
    AuraActionSheet(
        show = show,
        title = tr("select_scan_mode", "选择扫描方式"),
        onDismissRequest = onDismiss,
        showCloseButton = true,
    ) {
        AuraSheetListCard {
            MochiSheetListRow(
                title = tr("full_scan", "全盘扫描"),
                onClick = onFullScan,
            )
            MochiSheetListRow(
                title = tr("partial_scan", "部分扫描"),
                onClick = onPartialScan,
            )
        }
    }
}
