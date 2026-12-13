// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteException
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.HdrCoverEntry
import btm.m.auraplayer.data.encodeJpeg
import btm.m.auraplayer.data.loadOriginal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.IOException
import java.util.UUID

@Composable
internal fun HdrCoverDatabasePage(model: AuraViewModel, padding: PaddingValues) {
    val context = LocalContext.current
    val database = (context.applicationContext as AuraApplication).hdrCoverDatabase
    val scope = rememberCoroutineScope()
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Result<List<HdrCoverEntry>>?>(null, database, retry) {
        database.changes.collect {
            value = try {
                Result.success(database.entries())
            } catch (error: SQLiteException) {
                Result.failure(error)
            }
        }
    }
    val entries = result?.getOrNull().orEmpty()
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingClear by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var pendingExportId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingExportHdr by rememberSaveable { mutableStateOf(false) }
    var pendingExportPeak by rememberSaveable { mutableStateOf(1f) }
    var exporting by remember { mutableStateOf(false) }
    var preparedBytes by remember { mutableStateOf<ByteArray?>(null) }
    var exportError by remember { mutableStateOf<String?>(null) }
    suspend fun prepareExport(id: String, hdr: Boolean, peak: Float): ByteArray? {
        val source = database.originalSources(id) ?: return null
        val artwork = source.loadOriginal(context, model.hdrCoverCandidates(source.label)) ?: return null
        return withContext(Dispatchers.IO) {
            try {
                artwork.copy(gain = artwork.gain.copy(peakGain = peak)).encodeJpeg(hdr)
            } finally {
                artwork.bitmap.recycle()
            }
        }
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/jpeg")) { uri ->
        val id = pendingExportId
        val hdr = pendingExportHdr
        val peak = pendingExportPeak
        val prepared = preparedBytes
        pendingExportId = null
        preparedBytes = null
        if (uri != null && id != null) {
            exporting = true
            scope.launch {
                val message = try {
                    val bytes = prepared ?: prepareExport(id, hdr, peak)
                    if (bytes == null) {
                        tr("hdr_cover_export_original_missing", "无法读取原尺寸封面。请确认原文件仍可访问，或联网后重试。")
                    } else {
                        withContext(Dispatchers.IO) {
                            val stream = context.contentResolver.openOutputStream(uri, "wt") ?: throw IOException("No output stream")
                            stream.use { it.write(bytes) }
                        }
                        tr("hdr_cover_exported", "封面已导出")
                    }
                } catch (_: IOException) {
                    tr("hdr_cover_export_failed", "无法导出封面，请重试。")
                } catch (_: SQLiteException) {
                    tr("hdr_cover_export_failed", "无法导出封面，请重试。")
                } catch (_: SecurityException) {
                    tr("hdr_cover_export_failed", "无法导出封面，请重试。")
                } finally {
                    exporting = false
                }
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    LazyColumn(pageContentModifier(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "hdr-cover-database-status") {
            Group(tr("hdr_cover_db_status", "已缓存的封面")) {
                when {
                    result == null -> HdrDatabaseStatus(tr("loading", "加载中…"))
                    result?.isFailure == true -> Preference(
                        title = tr("retry", "重试"),
                        summary = tr("hdr_cover_db_read_failed", "无法读取 HDR 封面数据库。"),
                    ) { retry++ }
                    entries.isEmpty() -> HdrDatabaseStatus(
                        tr("hdr_cover_db_empty", "暂无 HDR 封面数据。在支持 HDR 的屏幕上开启封面效果并播放歌曲后，Aura 会自动缓存增益。"),
                    )
                    else -> Preference(
                        title = tr("hdr_cover_db_clear", "清空 HDR 数据"),
                        summary = tr("hdr_cover_db_count", "已缓存 %d 张封面的 HDR 增益").format(entries.size),
                        enabled = !deleting,
                    ) { pendingClear = true }
                }
            }
        }
        items(entries, key = HdrCoverEntry::id) { entry ->
            val gain = hdrCoverGainText(entry.peakGain)
            SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
                Preference(
                    title = entry.displayTitle(),
                    summary = if (entry.artist.isBlank()) gain else "${entry.artist}\n$gain",
                    enabled = !deleting,
                ) { selectedId = entry.id }
            }
        }
    }

    entries.firstOrNull { it.id == selectedId }?.let { entry ->
        HdrCoverActionsSheet(
            entry = entry,
            database = database,
            model = model,
            exporting = exporting || pendingExportId != null,
            exportError = exportError,
            onClose = {
                selectedId = null
                exportError = null
            },
            onExport = { hdr, peak, share ->
                if (pendingExportId == null && !exporting) {
                    val title = entry.displayTitle().map { if (it in "\\/:*?\"<>|" || it.isISOControl()) '_' else it }
                        .joinToString("").trim().take(100).ifBlank { "Aura Cover" }
                    val filename = if (hdr) "$title-HDR.jpg" else "$title.jpg"
                    exporting = true
                    exportError = null
                    scope.launch {
                        val failure = if (share) tr("hdr_cover_share_failed", "无法分享封面，请重试。")
                        else tr("hdr_cover_export_failed", "无法导出封面，请重试。")
                        try {
                            val bytes = prepareExport(entry.id, hdr, peak)
                            if (bytes == null) {
                                exportError = tr("hdr_cover_export_original_missing", "无法读取原尺寸封面。请确认原文件仍可访问，或联网后重试。")
                            } else if (share) {
                                shareHdrCover(context, filename, bytes)
                            } else {
                                preparedBytes = bytes
                                pendingExportId = entry.id
                                pendingExportHdr = hdr
                                pendingExportPeak = peak
                                exportLauncher.launch(filename)
                            }
                        } catch (_: IOException) {
                            exportError = failure
                        } catch (_: SQLiteException) {
                            exportError = failure
                        } catch (_: SecurityException) {
                            preparedBytes = null
                            pendingExportId = null
                            exportError = failure
                        } catch (_: ActivityNotFoundException) {
                            preparedBytes = null
                            pendingExportId = null
                            exportError = failure
                        } finally {
                            exporting = false
                        }
                    }
                }
            },
        )
    }

    AuraConfirmationDialog(
        show = pendingClear,
        title = tr("hdr_cover_db_clear", "清空 HDR 数据"),
        summary = tr("hdr_cover_db_clear_confirm", "清空所有封面的 HDR 增益？之后播放歌曲时会按需重新计算。"),
        confirmLabel = tr("clear", "清空"),
        onDismissRequest = { pendingClear = false },
        destructive = true,
        confirmEnabled = !deleting,
        onConfirm = {
            deleting = true
            scope.launch {
                try {
                    database.delete(null)
                } catch (_: SQLiteException) {
                    Toast.makeText(context, tr("hdr_cover_db_delete_failed", "无法删除 HDR 数据，请重试。"), Toast.LENGTH_SHORT).show()
                } finally {
                    deleting = false
                }
            }
        },
    )
}

private suspend fun shareHdrCover(context: Context, filename: String, bytes: ByteArray) {
    val file = withContext(Dispatchers.IO) {
        val root = context.cacheDir.resolve("hdr-cover-share").apply { mkdirs() }
        val now = System.currentTimeMillis()
        root.listFiles()?.forEach { dir ->
            if (now - dir.lastModified() > 7L * 86400000L) {
                dir.listFiles()?.forEach { it.delete() }
                dir.delete()
            }
        }
        val shareDir = root.resolve(UUID.randomUUID().toString())
        if (!shareDir.mkdir()) throw IOException("Could not prepare the artwork cache")
        shareDir.resolve(filename).apply { writeBytes(bytes) }
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.preset-files", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        clipData = ClipData.newRawUri(filename, uri)
    }
    context.startActivity(Intent.createChooser(intent, tr("share", "分享")))
}

internal fun HdrCoverEntry.displayTitle(): String = title.ifBlank { tr("hdr_cover_db_untitled", "歌曲封面") }

internal fun hdrCoverGainText(gain: Float): String = tr("hdr_cover_db_gain", "峰值增益 %1\$.2f 倍").format(gain)

@Composable
private fun HdrDatabaseStatus(message: String) {
    Text(
        text = message,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        style = MiuixTheme.textStyles.body2,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}
