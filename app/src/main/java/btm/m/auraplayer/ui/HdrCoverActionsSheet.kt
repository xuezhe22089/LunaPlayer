// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.content.Context
import android.database.sqlite.SQLiteException
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.HDR_PEAK_GAIN_RANGE
import btm.m.auraplayer.data.HdrCoverArtwork
import btm.m.auraplayer.data.HdrCoverDatabase
import btm.m.auraplayer.data.HdrCoverEntry
import btm.m.auraplayer.data.HdrCoverLabel
import btm.m.auraplayer.data.hdrCoverLabel
import btm.m.auraplayer.data.withHdrCoverGain
import coil3.BitmapImage
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiSlider
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.navigation.MochiNavDefaults
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.MochiTheme

private const val Actions = "hdr-cover-actions"
private const val Export = "hdr-cover-export"
private const val Delete = "hdr-cover-delete"

@Composable
internal fun HdrCoverActionsSheet(
    entry: HdrCoverEntry,
    database: HdrCoverDatabase,
    model: AuraViewModel,
    exporting: Boolean,
    exportError: String?,
    onClose: () -> Unit,
    onExport: (hdr: Boolean, peakGain: Float, share: Boolean) -> Unit,
) {
    val context = LocalContext.current
    val navigator = rememberMochiNavigator(Actions)
    val scope = rememberCoroutineScope()
    val route = navigator.current
    var retry by remember(entry.id) { mutableIntStateOf(0) }
    var busy by remember(entry.id) { mutableStateOf(false) }
    var error by remember(entry.id) { mutableStateOf<String?>(null) }
    var gainDraft by rememberSaveable(entry.id) { mutableStateOf(entry.customPeakGain) }
    val displayPreview = LocalHdrCoverPreview.current
    var showHdr by rememberSaveable(entry.id) { mutableStateOf(displayPreview != null) }
    val canExportHdr = Build.VERSION.SDK_INT >= 34
    var exportHdr by rememberSaveable(entry.id) { mutableStateOf(canExportHdr) }
    val artwork by produceState<Result<HdrCoverArtwork?>?>(null, entry.id, entry.hasArtwork, retry) {
        value = null
        value = try {
            Result.success(loadHdrCoverArtwork(context, database, model, entry))
        } catch (error: SQLiteException) {
            Result.failure(error)
        }
    }
    val availableArtwork = artwork?.getOrNull()
    val editingPeak = gainDraft ?: entry.autoPeakGain
    val hdrPreview = showHdr && displayPreview != null
    LaunchedEffect(displayPreview, route, hdrPreview, availableArtwork, editingPeak) {
        displayPreview?.invoke(editingPeak.takeIf { route == Actions && hdrPreview && availableArtwork != null && it > 1f })
    }
    DisposableEffect(displayPreview) { onDispose { displayPreview?.invoke(null) } }

    val locked = busy || exporting
    val back: () -> Unit = { if (!locked) navigator.pop() }
    val save = {
        if (!locked) {
            busy = true
            error = null
            scope.launch {
                val saved = try {
                    database.setPeakGain(entry.id, gainDraft)
                } catch (_: SQLiteException) {
                    false
                } finally {
                    busy = false
                }
                if (!saved) error = tr("save_failed", "保存失败，请重试")
            }
        }
    }
    val delete = {
        if (!locked) {
            busy = true
            error = null
            scope.launch {
                try {
                    database.delete(entry.id)
                    onClose()
                } catch (_: SQLiteException) {
                    error = tr("hdr_cover_db_delete_failed", "无法删除 HDR 数据，请重试。")
                } finally {
                    busy = false
                }
            }
        }
    }

    LaunchedEffect(route) { error = null }
    AuraMochiSheet(
        show = true,
        onDismissRequest = onClose,
        dismissEnabled = !locked,
        initiallyExpanded = true,
        navigator = navigator,
        expandForChild = navigator.canPop,
    ) {
        val surface = LocalAuraSheetBackground.current
        MochiNavHost(
            navigator,
            modifier = Modifier.fillMaxSize(),
            spec = MochiNavDefaults.spec(pushBackdrop = surface),
            windowGlass = false,
        ) { page ->
            val title = when (page) {
                Export -> tr("hdr_cover_export", "导出封面")
                Delete -> tr("hdr_cover_db_delete", "删除封面 HDR 数据")
                else -> entry.displayTitle()
            }
            AuraMochiSheetScaffold(
                modifier = Modifier.fillMaxSize().background(surface),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                header = {
                    AuraMochiSheetHeader(
                        title = title,
                        onClose = onClose,
                        onBack = back.takeUnless { page == Actions },
                        onConfirm = save.takeIf { page == Actions },
                        closeEnabled = !locked,
                        confirmEnabled = !locked && gainDraft != entry.customPeakGain,
                        confirmLabel = tr("save", "保存"),
                    )
                },
            ) {
                when (page) {
                    Actions -> {
                        if (entry.artist.isNotBlank()) {
                            MochiText(
                                entry.artist,
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                                style = MochiTheme.textStyles.bodyMedium,
                                color = MochiTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        if (availableArtwork != null) {
                            HdrCoverPreviewImage(entry.displayTitle(), availableArtwork, editingPeak, hdrPreview)
                        } else HdrCoverArtworkStatus(artwork, onRetry = { retry++ })
                        Column(
                            Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val previewLabel = tr("hdr_cover_preview_hdr", "HDR 效果")
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    MochiText(previewLabel, style = MochiTheme.textStyles.titleMedium)
                                    if (displayPreview == null) {
                                        MochiText(
                                            tr("hdr_cover_preview_sdr_display", "当前屏幕只能预览 SDR 效果。"),
                                            style = MochiTheme.textStyles.bodyMedium,
                                            color = MochiTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                MochiSwitch(
                                    hdrPreview,
                                    { showHdr = it },
                                    modifier = Modifier.semantics { contentDescription = previewLabel },
                                    enabled = !locked && displayPreview != null && availableArtwork != null,
                                )
                            }
                            Column(Modifier.fillMaxWidth()) {
                                MochiText(hdrCoverGainText(editingPeak), style = MochiTheme.textStyles.titleMedium)
                                val gainLabel = tr("hdr_cover_edit_gain", "编辑增益倍数")
                                MochiSlider(
                                    value = editingPeak,
                                    onValueChange = { gainDraft = it },
                                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = gainLabel },
                                    valueRange = HDR_PEAK_GAIN_RANGE,
                                    steps = 59,
                                    enabled = !locked,
                                )
                            }
                        }
                        AuraSheetListCard {
                            MochiSheetListRow(
                                title = tr("hdr_cover_gain_auto", "恢复自动增益"),
                                value = hdrCoverGainText(entry.autoPeakGain),
                                enabled = gainDraft != null && !locked,
                                onClick = { gainDraft = null },
                            )
                            MochiSheetListRow(
                                title = tr("hdr_cover_export", "导出封面"), chevron = true, enabled = !locked,
                                onClick = { if (!navigator.canPop) navigator.push(Export) },
                            )
                            MochiSheetListRow(
                                title = tr("delete", "删除"), destructive = true, enabled = !locked,
                                onClick = { if (!navigator.canPop) navigator.push(Delete) },
                            )
                        }
                    }
                    Export -> {
                        AuraSheetListCard {
                            MochiSheetListRow(
                                title = tr("hdr_cover_export_hdr", "HDR 图片（Ultra HDR JPEG）"),
                                subtitle = if (!canExportHdr) {
                                    tr("hdr_cover_export_api", "导出 HDR 图片需要 Android 14 或更高版本。")
                                } else tr("hdr_cover_export_hdr_hint", "保留封面的 HDR 增益。"),
                                checked = exportHdr && canExportHdr,
                                enabled = !locked && canExportHdr,
                                onClick = { exportHdr = true },
                            )
                            MochiSheetListRow(
                                title = tr("hdr_cover_export_sdr", "普通图片（JPEG）"),
                                checked = !exportHdr || !canExportHdr,
                                enabled = !locked,
                                onClick = { exportHdr = false },
                            )
                        }
                        MochiButton(
                            onClick = { onExport(exportHdr && canExportHdr, editingPeak, false) },
                            modifier = Modifier.fillMaxWidth(),
                            enabled = !locked,
                        ) { MochiText(tr("export", "导出")) }
                        MochiButton(
                            onClick = { onExport(exportHdr && canExportHdr, editingPeak, true) },
                            modifier = Modifier.fillMaxWidth(),
                            style = MochiButtonStyle.Tonal,
                            enabled = !locked,
                        ) { MochiText(tr("share", "分享")) }
                        if (exporting) {
                            MochiText(tr("hdr_cover_export_preparing", "正在处理原尺寸封面…"), style = MochiTheme.textStyles.bodyMedium)
                        } else if (exportError != null) {
                            MochiText(exportError, style = MochiTheme.textStyles.bodyMedium, color = MochiTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Delete -> {
                        MochiText(
                            tr("hdr_cover_db_delete_confirm", "删除《%s》的 HDR 增益？之后播放使用这张封面的歌曲时会重新计算。")
                                .format(entry.displayTitle()),
                            style = MochiTheme.textStyles.bodyMedium,
                            color = MochiTheme.colorScheme.onSurfaceVariant,
                        )
                        AuraSheetListCard {
                            MochiSheetListRow(title = tr("delete", "删除"), enabled = !locked, destructive = true, onClick = delete)
                            MochiSheetListRow(title = tr("cancel", "取消"), enabled = !locked, onClick = back)
                        }
                    }
                }
                error?.let { MochiText(it, style = MochiTheme.textStyles.bodyMedium, color = MochiTheme.colorScheme.onSurfaceVariant) }
            }
        }
    }
}

@Composable
private fun ColumnScope.HdrCoverPreviewImage(title: String, artwork: HdrCoverArtwork, peak: Float, hdr: Boolean) {
    val hdrBitmap by produceState<Bitmap?>(null, artwork, hdr, peak) {
        if (hdr && peak > 1f && Build.VERSION.SDK_INT >= 34) {
            delay(100)
            value = withContext(Dispatchers.Default) { artwork.bitmap.withHdrCoverGain(artwork.gain.copy(peakGain = peak)) }
        } else value = null
    }
    val bitmap = if (hdr && peak > 1f) hdrBitmap ?: artwork.bitmap else artwork.bitmap
    Image(
        bitmap = remember(bitmap) { bitmap.asImageBitmap() },
        contentDescription = title,
        contentScale = ContentScale.Fit,
        modifier = Modifier.align(Alignment.CenterHorizontally)
            .heightIn(max = 320.dp).aspectRatio(bitmap.width.toFloat() / bitmap.height, matchHeightConstraintsFirst = true)
            .clip(MochiRoundedRectangle(20.dp)),
    )
}

@Composable
private fun HdrCoverArtworkStatus(artwork: Result<HdrCoverArtwork?>?, onRetry: () -> Unit) {
    val message = when {
        artwork == null -> tr("loading", "加载中…")
        artwork.isFailure -> tr("hdr_cover_db_read_failed", "无法读取 HDR 封面数据库。")
        else -> tr("hdr_cover_artwork_missing", "找不到这条旧记录的封面。请开启封面 HDR，播放使用该封面的歌曲后重试。")
    }
    MochiText(message, style = MochiTheme.textStyles.bodyMedium, color = MochiTheme.colorScheme.onSurfaceVariant)
    if (artwork != null) {
        AuraSheetListCard { MochiSheetListRow(title = tr("retry", "重试"), onClick = onRetry) }
    }
}

private suspend fun loadHdrCoverArtwork(
    context: Context,
    database: HdrCoverDatabase,
    model: AuraViewModel,
    entry: HdrCoverEntry,
): HdrCoverArtwork? {
    database.artwork(entry.id)?.let { return it }
    if (entry.hasArtwork || entry.title.isBlank()) return null
    val candidates = model.hdrCoverCandidates(HdrCoverLabel(entry.title, entry.artist))
    val loader = SingletonImageLoader.get(context)
    for (uri in candidates) {
        val request = ImageRequest.Builder(context).data(uri).size(1024).allowHardware(false).build()
        val bitmap = ((loader.execute(request) as? SuccessResult)?.image as? BitmapImage)?.bitmap ?: continue
        if (database.recoverArtwork(entry.id, uri, bitmap)) return database.artwork(entry.id)
    }
    return null
}

internal fun AuraViewModel.hdrCoverCandidates(label: HdrCoverLabel): List<String> {
    if (label.title.isBlank()) return emptyList()
    return (listOfNotNull(current).asSequence() + queue.asSequence() + songs.asSequence() + downloadedSongs.asSequence())
        .filter { song ->
            val songLabel = song.hdrCoverLabel()
            song.artwork.isNotBlank() && (songLabel.title == label.title || song.title == label.title) &&
                (label.artist.isBlank() || songLabel.artist == label.artist || song.artist == label.artist)
        }.map { it.artwork }.distinct().take(3).toList()
}
