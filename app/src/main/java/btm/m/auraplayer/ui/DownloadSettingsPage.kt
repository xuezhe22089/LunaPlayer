package btm.m.auraplayer.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.download.DownloadCoordinator
import btm.m.auraplayer.download.DownloadFileNameFormat
import btm.m.auraplayer.download.DownloadFolder
import btm.m.auraplayer.download.DownloadPreferences
import btm.m.auraplayer.download.MusicDownloads
import btm.m.auraplayer.playback.StreamQuality
import btm.m.auraplayer.ui.player.qualityName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent

/**
 * 下载设置：并发、网络策略、默认音质、文件名与保存位置。
 * 所有开关都直接落到 [DownloadPreferences]，下载队列下一次调度即生效。
 */
@Composable
internal fun DownloadSettingsPage(model: AuraViewModel, padding: PaddingValues) {
    val context = LocalContext.current
    val preferences = remember { DownloadPreferences(context) }
    var revision by remember { mutableIntStateOf(0) }
    var maxConcurrent by remember { mutableIntStateOf(preferences.maxConcurrent) }
    var wifiOnly by remember { mutableStateOf(preferences.wifiOnly) }
    var followQuality by remember { mutableStateOf(preferences.followPlaybackQuality) }
    var quality by remember { mutableStateOf(preferences.quality) }
    var fileNameFormat by remember { mutableStateOf(preferences.fileNameFormat) }
    var folder by remember { mutableStateOf(preferences.folder) }
    var saveLyrics by remember { mutableStateOf(preferences.saveLyrics) }
    var showConcurrent by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var showNameFormat by remember { mutableStateOf(false) }
    var showFolder by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var summary by remember { mutableStateOf(0 to 0L) }

    LaunchedEffect(revision) {
        summary = withContext(Dispatchers.IO) { MusicDownloads.completedSummary(context) }
    }

    fun sizeText(bytes: Long): String = Formatter.formatFileSize(context, bytes)
    fun refreshScheduler() = DownloadCoordinator.ensurePump(context)

    Column(
        Modifier
            .fillMaxWidth()
            .padding(padding),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
            Preference(
                title = tr("download_concurrent", "同时下载数量"),
                summary = tr("download_concurrent_summary", "%d 个任务并行").format(maxConcurrent),
                onClick = { showConcurrent = true },
            )
            SwitchPreference(
                title = tr("download_wifi_only", "仅 Wi-Fi 下载"),
                summary = tr("download_wifi_only_summary", "蜂窝网络下任务停在等待网络，切到 Wi-Fi 后自动继续"),
                checked = wifiOnly,
                onCheckedChange = {
                    wifiOnly = it
                    preferences.wifiOnly = it
                    refreshScheduler()
                    revision++
                },
            )
        }
        SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
            SwitchPreference(
                title = tr("download_follow_quality", "跟随播放音质"),
                summary = tr("download_follow_quality_summary", "下载时使用当前歌曲的期望音质，拿不到再逐档降级"),
                checked = followQuality,
                onCheckedChange = {
                    followQuality = it
                    preferences.followPlaybackQuality = it
                    revision++
                },
            )
            Preference(
                title = tr("download_quality", "默认下载音质"),
                summary = if (followQuality) {
                    tr("download_quality_following", "跟随播放设置")
                } else {
                    qualityLabel(quality)
                },
                enabled = !followQuality,
                onClick = { showQuality = true },
            )
        }
        SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
            Preference(
                title = tr("download_file_name", "文件名格式"),
                summary = fileNameFormat.label(),
                onClick = { showNameFormat = true },
            )
            Preference(
                title = tr("download_folder", "保存目录"),
                summary = folder.relativePath,
                onClick = { showFolder = true },
            )
            SwitchPreference(
                title = tr("download_save_lyrics", "同时保存歌词"),
                summary = tr("download_save_lyrics_summary", "下载完成后在同目录保存一份 .lrc 文件"),
                checked = saveLyrics,
                onCheckedChange = {
                    saveLyrics = it
                    preferences.saveLyrics = it
                    revision++
                },
            )
        }
        SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
            Preference(
                title = tr("download_storage", "已下载音乐"),
                summary = "${summary.first} ${tr("songs_unit", "首")} · ${sizeText(summary.second)}",
                onClick = {},
            )
            Preference(
                title = tr("download_clear_completed", "清空已下载"),
                summary = tr("download_clear_completed_summary", "删除全部已下载文件和音乐库记录"),
                enabled = summary.first > 0,
                onClick = { confirmClear = true },
            )
        }
    }

    ChoiceDialog(
        visible = showConcurrent,
        title = tr("download_concurrent", "同时下载数量"),
        options = (DownloadPreferences.MIN_CONCURRENT..DownloadPreferences.MAX_CONCURRENT)
            .map { it to tr("download_concurrent_option", "%d 个任务").format(it) },
        selected = maxConcurrent,
        onDismiss = { showConcurrent = false },
        onSelect = {
            maxConcurrent = it
            preferences.maxConcurrent = it
            showConcurrent = false
            refreshScheduler()
            revision++
        },
    )
    ChoiceDialog(
        visible = showQuality,
        title = tr("download_quality", "默认下载音质"),
        options = StreamQuality.entries.map { it to qualityLabel(it) },
        selected = quality,
        onDismiss = { showQuality = false },
        onSelect = {
            quality = it
            preferences.quality = it
            showQuality = false
            revision++
        },
    )
    ChoiceDialog(
        visible = showNameFormat,
        title = tr("download_file_name", "文件名格式"),
        options = DownloadFileNameFormat.entries.map { it to it.label() },
        selected = fileNameFormat,
        onDismiss = { showNameFormat = false },
        onSelect = {
            fileNameFormat = it
            preferences.fileNameFormat = it
            showNameFormat = false
            revision++
        },
    )
    ChoiceDialog(
        visible = showFolder,
        title = tr("download_folder", "保存目录"),
        options = DownloadFolder.entries.map { it to it.relativePath },
        selected = folder,
        onDismiss = { showFolder = false },
        onSelect = {
            folder = it
            preferences.folder = it
            showFolder = false
            revision++
        },
    )
    if (confirmClear) {
        AuraConfirmationDialog(
            show = true,
            title = tr("download_clear_completed", "清空已下载"),
            summary = tr("download_clear_completed_confirm", "将删除全部已下载文件和音乐库记录，此操作不可撤销。"),
            confirmLabel = tr("delete", "删除"),
            destructive = true,
            onDismissRequest = { confirmClear = false },
            onConfirm = {
                confirmClear = false
                model.clearCompletedDownloads()
                revision++
            },
        )
    }
}

@Composable
private fun <T> ChoiceDialog(
    visible: Boolean,
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    WindowDialog(visible, title = title, onDismissRequest = onDismiss) {
        Column {
            options.forEach { (value, label) ->
                BasicComponent(
                    title = label,
                    onClick = { onSelect(value) },
                    endActions = {
                        AuraCheckbox(
                            checked = value == selected,
                            onCheckedChange = { onSelect(value) },
                        )
                    },
                )
            }
        }
    }
}

private fun qualityLabel(quality: StreamQuality): String = when (quality) {
    StreamQuality.STANDARD -> tr("quality_quick_standard", "标准 128k")
    StreamQuality.HIGHER -> tr("quality_quick_higher", "较高 192k")
    StreamQuality.HIGH -> tr("quality_quick_high", "极高 320k")
    StreamQuality.LOSSLESS -> tr("quality_quick_lossless", "无损 FLAC")
    else -> qualityName(quality)
}

private fun DownloadFileNameFormat.label(): String = when (this) {
    DownloadFileNameFormat.ARTIST_TITLE -> tr("download_name_artist_title", "歌手 - 歌名")
    DownloadFileNameFormat.TITLE_ARTIST -> tr("download_name_title_artist", "歌名 - 歌手")
    DownloadFileNameFormat.TITLE -> tr("download_name_title", "歌名")
}
