package btm.m.auraplayer.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.LxQualities
import btm.m.auraplayer.data.Song
import btm.m.auraplayer.data.isQq
import btm.m.auraplayer.download.DownloadNotifications
import btm.m.auraplayer.download.DownloadTask
import btm.m.auraplayer.download.LocalDownload
import btm.m.auraplayer.download.MusicDownloads
import btm.m.auraplayer.download.DOWNLOAD_STATUS_CONVERTING
import btm.m.auraplayer.download.DOWNLOAD_STATUS_DOWNLOADING
import btm.m.auraplayer.download.DOWNLOAD_STATUS_FAILED
import btm.m.auraplayer.download.DOWNLOAD_STATUS_PAUSED
import btm.m.auraplayer.download.DOWNLOAD_STATUS_PREPARING
import btm.m.auraplayer.download.DOWNLOAD_STATUS_QUEUED
import btm.m.auraplayer.download.DOWNLOAD_STATUS_WAITING_NETWORK
import btm.m.auraplayer.playback.StreamQuality
import btm.m.auraplayer.ui.player.qualityName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private data class DownloadManagerSnapshot(
    val tasks: List<DownloadTask>,
    val completed: List<LocalDownload>,
    val sizes: Map<String, Long>,
) {
    val active: List<DownloadTask> get() = tasks.filter { it.isActive }
    val failed: List<DownloadTask> get() = tasks.filter { it.status == DOWNLOAD_STATUS_FAILED }
    val totalSpeed: Long get() = active.sumOf { it.speedBytesPerSecond }
    val remainingBytes: Long get() = active.sumOf { (it.totalBytes - it.downloadedBytes).coerceAtLeast(0L) }
    val downloadedBytes: Long get() = active.sumOf { it.downloadedBytes.coerceAtLeast(0L) }
    val totalBytes: Long get() = active.sumOf { it.totalBytes.coerceAtLeast(0L) }
}

private suspend fun loadDownloadManagerSnapshot(context: Context): DownloadManagerSnapshot =
    withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        val tasks = MusicDownloads.downloadTasks(appContext)
        val completed = MusicDownloads.completedRecords(appContext)
        val sizes = completed.filter { it.sizeBytes <= 0 }
            .associate { it.uri to MusicDownloads.recordSize(appContext, it) }
        DownloadManagerSnapshot(tasks, completed, sizes)
    }

@Composable
internal fun DownloadManagerPage(model: AuraViewModel, padding: PaddingValues) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf(DownloadManagerSnapshot(emptyList(), emptyList(), emptyMap())) }
    var duplicates by remember { mutableStateOf<List<LocalDownload>>(emptyList()) }
    var pendingDelete by remember { mutableStateOf<LocalDownload?>(null) }
    var confirmCleanup by remember { mutableStateOf(false) }
    var confirmCancelAll by remember { mutableStateOf(false) }
    var duplicateScanGeneration by remember { mutableIntStateOf(0) }
    var scanningDuplicates by remember { mutableStateOf(false) }
    var refreshGeneration by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()

    DisposableEffect(context) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            scope.launch { refreshGeneration++ }
        }
        val taskPreferences = MusicDownloads.downloadPreferences(context)
        val completedPreferences = MusicDownloads.completedPreferences(context)
        taskPreferences.registerOnSharedPreferenceChangeListener(listener)
        completedPreferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            taskPreferences.unregisterOnSharedPreferenceChangeListener(listener)
            completedPreferences.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }
    LaunchedEffect(refreshGeneration) {
        snapshot = loadDownloadManagerSnapshot(context)
    }
    val hasActiveTasks = snapshot.active.isNotEmpty()
    LaunchedEffect(hasActiveTasks) {
        if (!hasActiveTasks) return@LaunchedEffect
        while (true) {
            delay(1_000)
            snapshot = loadDownloadManagerSnapshot(context)
        }
    }
    LaunchedEffect(duplicateScanGeneration) {
        scanningDuplicates = true
        duplicates = withContext(Dispatchers.IO) { MusicDownloads.duplicateCleanupCandidates(context) }
        scanningDuplicates = false
    }

    fun sizeText(bytes: Long): String = if (bytes > 0) Formatter.formatFileSize(context, bytes) else ""
    fun qualityLabel(song: Song, level: String): String =
        StreamQuality.entries.firstOrNull { it.level == level }?.let { qualityName(it, song.isQq) }
            ?: LxQualities.of(level).label
    val activeTasks = snapshot.active
    val failedTasks = snapshot.failed
    val completed = snapshot.completed
    val totalSpeed = snapshot.totalSpeed
    val remaining = snapshot.remainingBytes
    val downloaded = snapshot.downloadedBytes
    val total = snapshot.totalBytes

    LazyColumn(pageContentModifier(), contentPadding = padding, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "download_summary") {
            SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Text(tr("download_queue", "下载队列"), style = MiuixTheme.textStyles.title3)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        tr(
                            "download_queue_summary",
                            "进行中 %d · 已完成 %d · 失败 %d",
                        ).format(activeTasks.size, completed.size, failedTasks.size),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                    if (activeTasks.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        val speed = if (totalSpeed > 0) Formatter.formatFileSize(context, totalSpeed) + "/s" else ""
                        val eta = if (totalSpeed > 0 && remaining > 0) {
                            tr("download_eta", "剩余 %s").format(DownloadNotifications.formatDuration(remaining / totalSpeed))
                        } else {
                            ""
                        }
                        Text(
                            listOf(speed, eta).filter { it.isNotBlank() }.joinToString(" · ")
                                .ifBlank { tr("download_preparing", "准备下载…") },
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.height(8.dp))
                        DownloadProgressBar(if (total > 0L) downloaded.toFloat() / total else 0f)
                    }
                    if (activeTasks.isNotEmpty() || completed.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            if (activeTasks.any { it.canPause }) {
                                TaskAction(tr("pause_all", "全部暂停")) { model.pauseAllDownloads(); refreshGeneration++ }
                            }
                            if (activeTasks.any { it.canResume }) {
                                TaskAction(tr("resume_all", "全部继续")) { model.resumeAllDownloads(); refreshGeneration++ }
                            }
                            if (activeTasks.isNotEmpty()) {
                                TaskAction(tr("cancel_all", "全部取消")) { confirmCancelAll = true }
                            }
                            if (failedTasks.isNotEmpty()) {
                                TaskAction(tr("retry_all", "重试失败")) {
                                    failedTasks.forEach { model.retryDownloadTask(it) }
                                    refreshGeneration++
                                }
                            }
                        }
                    }
                }
            }
        }
        item(key = "download_duplicate_scan") {
            SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
                BasicComponent(
                    title = tr("rescan_duplicate_files", "重新扫描重复文件"),
                    summary = when {
                        scanningDuplicates -> tr("duplicate_scanning", "正在扫描…")
                        duplicates.isNotEmpty() -> tr("duplicate_files_found", "发现") + " ${duplicates.size} " +
                            tr("duplicate_files_suffix", "个旧重复文件，每组只保留最新下载的一份")
                        else -> tr("duplicate_scan_idle", "进入页面时已扫描一次，点击可重新检查")
                    },
                    onClick = { if (!scanningDuplicates) duplicateScanGeneration++ },
                )
            }
        }
        if (duplicates.isNotEmpty()) {
            item(key = "download_duplicates") {
                SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
                    BasicComponent(
                        title = tr("cleanup_duplicate_files", "清理重复文件"),
                        summary = "${tr("duplicate_files_found", "发现")} ${duplicates.size} " +
                            tr("duplicate_files_suffix", "个旧重复文件，每组只保留最新下载的一份"),
                        onClick = { confirmCleanup = true },
                    )
                }
            }
        }
        item(key = "download_active_header") {
            Text(
                text = tr("downloads_in_progress", "进行中") + " · ${activeTasks.size}",
                style = MiuixTheme.textStyles.title3,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
        if (activeTasks.isEmpty()) {
            item(key = "download_active_empty") {
                SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
                    BasicComponent(
                        title = tr("download_queue_empty", "当前没有进行中的下载"),
                        summary = tr("download_queue_empty_hint", "从歌曲三点菜单、歌单多选或本地歌单一键下载添加任务"),
                    )
                }
            }
        } else {
            items(activeTasks, key = { "active:${it.id}" }) { task ->
                DownloadTaskCard(
                    task = task,
                    quality = qualityLabel(task.song, task.quality),
                    onPause = { model.pauseDownloadTask(task.id); refreshGeneration++ },
                    onResume = { model.resumeDownloadTask(task.id); refreshGeneration++ },
                    onCancel = { model.cancelDownloadTask(task.id); refreshGeneration++ },
                )
            }
        }
        if (failedTasks.isNotEmpty()) {
            item(key = "download_failed_header") {
                Text(
                    text = tr("downloads_failed", "失败") + " · ${failedTasks.size}",
                    style = MiuixTheme.textStyles.title3,
                    modifier = Modifier.padding(horizontal = 8.dp),
                )
            }
            items(failedTasks, key = { "failed:${it.id}" }) { task ->
                DownloadTaskCard(
                    task = task,
                    quality = qualityLabel(task.song, task.quality),
                    onPause = {},
                    onResume = {},
                    onRetry = { model.retryDownloadTask(task); refreshGeneration++ },
                    onCancel = { model.removeFailedDownloadTask(task.id); refreshGeneration++ },
                )
            }
        }
        item(key = "download_completed_header") {
            Text(
                text = tr("downloads_completed", "已完成") + " · ${completed.size}",
                style = MiuixTheme.textStyles.title3,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
        }
        if (completed.isEmpty()) {
            item(key = "download_completed_empty") {
                SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
                    BasicComponent(
                        title = tr("no_downloaded_music", "暂无已下载的音乐"),
                        summary = tr("downloaded_music_hint", "下载完成的云歌曲会出现在这里"),
                    )
                }
            }
        } else {
            items(completed, key = { "done:${it.prefsKey}" }) { record ->
                val bytes = record.sizeBytes.takeIf { it > 0 } ?: snapshot.sizes[record.uri] ?: 0L
                val summary = listOf(
                    record.song.artist,
                    qualityLabel(record.song, record.quality),
                    sizeText(bytes),
                    SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date(record.downloadedAt.coerceAtLeast(1L))),
                ).filter { it.isNotBlank() }.joinToString(" · ")
                SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
                    BasicComponent(
                        title = record.song.title,
                        summary = summary,
                        onClick = { openCompleted(context, record) },
                        endActions = {
                            TaskAction(tr("share", "分享")) { shareCompleted(context, record) }
                            TaskAction(tr("delete", "删除")) { pendingDelete = record }
                        },
                    )
                }
            }
        }
    }

    val deleting = pendingDelete
    if (deleting != null) {
        AuraConfirmationDialog(
            show = true,
            title = tr("delete_downloaded_music", "删除已下载的音乐"),
            summary = "${tr("delete_downloaded_music_summary", "将从音乐库和 Luna Player 中移除")}：${deleting.song.title}",
            confirmLabel = tr("delete", "删除"),
            destructive = true,
            onDismissRequest = { pendingDelete = null },
            onConfirm = {
                pendingDelete = null
                model.deleteDownloadedRecord(deleting)
                refreshGeneration++
            },
        )
    }
    if (confirmCleanup) {
        AuraConfirmationDialog(
            show = true,
            title = tr("cleanup_duplicate_files", "清理重复文件"),
            summary = "${tr("cleanup_duplicate_summary", "将删除")} ${duplicates.size} " +
                tr("cleanup_duplicate_summary_suffix", "个旧重复文件，每组保留最新下载的一份，不同平台的歌曲不会自动合并。"),
            confirmLabel = tr("delete", "删除"),
            destructive = true,
            onDismissRequest = { confirmCleanup = false },
            onConfirm = {
                confirmCleanup = false
                model.cleanupDuplicateDownloads(duplicates)
                duplicates = emptyList()
                refreshGeneration++
            },
        )
    }
    if (confirmCancelAll) {
        AuraConfirmationDialog(
            show = true,
            title = tr("cancel_all_downloads", "取消全部下载"),
            summary = tr("cancel_all_downloads_summary", "进行中的任务会被停止并删除已下载的临时文件。"),
            confirmLabel = tr("cancel", "取消"),
            destructive = true,
            onDismissRequest = { confirmCancelAll = false },
            onConfirm = {
                confirmCancelAll = false
                model.cancelAllDownloads()
                refreshGeneration++
            },
        )
    }
}

@Composable
private fun DownloadTaskCard(
    task: DownloadTask,
    quality: String,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: (() -> Unit)? = null,
    onCancel: () -> Unit,
) {
    SeamlessCard(Modifier.fillMaxWidth(), cornerRadius = 26.dp, insideMargin = PaddingValues(0.dp)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(task.song.title.ifBlank { tr("unknown_title", "未命名歌曲") }, style = MiuixTheme.textStyles.title3)
                    Text(
                        listOf(task.song.artist, quality, channelLabel(task.channel))
                            .filter { it.isNotBlank() }
                            .joinToString(" · "),
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (task.status == DOWNLOAD_STATUS_FAILED && onRetry != null) {
                        TaskAction(tr("retry", "重试"), onRetry)
                    } else {
                        if (task.canPause) TaskAction(tr("pause", "暂停"), onPause)
                        if (task.canResume) TaskAction(tr("resume", "继续"), onResume)
                    }
                    TaskAction(tr("cancel", "取消"), onCancel)
                }
            }
            Spacer(Modifier.height(8.dp))
            TaskStatusText(task)
            Spacer(Modifier.height(6.dp))
            val fraction = when {
                task.totalBytes > 0L -> task.downloadedBytes.toFloat() / task.totalBytes
                task.status == DOWNLOAD_STATUS_CONVERTING -> 1f
                else -> 0f
            }
            DownloadProgressBar(fraction)
        }
    }
}

@Composable
private fun TaskStatusText(task: DownloadTask) {
    val context = LocalContext.current
    val text = when (task.status) {
        DOWNLOAD_STATUS_PREPARING -> tr("download_status_preparing", "正在解析音源…")
        DOWNLOAD_STATUS_QUEUED -> tr("download_status_queued", "排队中")
        DOWNLOAD_STATUS_WAITING_NETWORK -> tr("download_status_waiting_network", "等待 Wi-Fi")
        DOWNLOAD_STATUS_PAUSED -> tr("download_status_paused", "已暂停")
        DOWNLOAD_STATUS_CONVERTING -> tr("download_status_converting", "正在写入音乐库…")
        DOWNLOAD_STATUS_FAILED -> tr("download_status_failed", "下载失败") +
            (task.error.takeIf { it.isNotBlank() }?.let { "：$it" } ?: "")
        else -> buildString {
            append(tr("download_status_downloading", "下载中"))
            task.progressPercent?.let { append(" ").append(it).append("%") }
            if (task.speedBytesPerSecond > 0L) {
                append(" · ").append(Formatter.formatFileSize(context, task.speedBytesPerSecond)).append("/s")
            }
            if (task.etaSeconds > 0L) {
                append(" · ").append(tr("download_eta", "剩余 %s").format(DownloadNotifications.formatDuration(task.etaSeconds)))
            }
            if (task.totalBytes > 0L) {
                append(" · ").append(Formatter.formatFileSize(context, task.downloadedBytes))
                    .append("/").append(Formatter.formatFileSize(context, task.totalBytes))
            }
        }
    }
    Text(
        text = text,
        style = MiuixTheme.textStyles.body2,
        color = if (task.status == DOWNLOAD_STATUS_FAILED) {
            MiuixTheme.colorScheme.error
        } else {
            MiuixTheme.colorScheme.onSurfaceVariantSummary
        },
    )
}

@Composable
private fun DownloadProgressBar(fraction: Float) {
    val track = MiuixTheme.colorScheme.surfaceContainer
    val fill = MiuixTheme.colorScheme.primary
    Box(
        Modifier
            .fillMaxWidth()
            .height(4.dp)
            .clip(RoundedCornerShape(50))
            .background(track),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .height(4.dp)
                .clip(RoundedCornerShape(50))
                .background(fill),
        )
    }
}

@Composable
private fun TaskAction(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        color = MiuixTheme.colorScheme.primary,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    )
}

private fun channelLabel(channel: String): String = when (channel) {
    "OFFICIAL" -> tr("official_source_short", "官方")
    "PRIVATE" -> tr("private_source_short", "私有")
    else -> ""
}

private fun openCompleted(context: Context, record: LocalDownload) {
    val uri = runCatching { Uri.parse(record.uri) }.getOrNull() ?: return
    val mime = btm.m.auraplayer.download.AudioFileTools.mimeType(record.codec)
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private fun shareCompleted(context: Context, record: LocalDownload) {
    val uri = runCatching { Uri.parse(record.uri) }.getOrNull() ?: return
    val mime = btm.m.auraplayer.download.AudioFileTools.mimeType(record.codec)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TITLE, record.song.title)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(intent, record.song.title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
