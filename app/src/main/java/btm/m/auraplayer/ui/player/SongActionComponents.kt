package btm.m.auraplayer.ui.player

import android.content.SharedPreferences
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.Song
import btm.m.auraplayer.data.isBodian
import btm.m.auraplayer.data.isLx
import btm.m.auraplayer.data.isQq
import btm.m.auraplayer.data.qqMid
import btm.m.auraplayer.download.MusicDownloads
import btm.m.auraplayer.playback.*
import btm.m.auraplayer.ui.*
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.theme.MochiTheme

internal val SheetCardRowPadding = PaddingValues(horizontal = 12.dp, vertical = 14.dp)

@Composable
internal fun sheetForeground(): Color = when (LocalAppUiStyle.current) {
    AppUiStyle.ONE -> Color(rememberActiveOneUiPalette().text)
    else -> if (MiuixTheme.colorScheme.surface.luminance() > .5f) Color(0xFF191919) else Color.White
}

internal fun streamQuality(stream: StreamInfo?): CloudQuality? {
    stream ?: return null
    val quality = StreamQuality.entries.firstOrNull { it.level == stream.level } ?: return null
    return CloudQuality(quality, AudioDetails(stream.codec, stream.sampleRate, stream.bits, stream.bitrate))
}

@Composable
internal fun SheetActionRow(
    icon: ImageVector,
    title: String,
    summary: String? = null,
    enabled: Boolean = true,
    expressive: PlayerExpressiveColors? = null,
    destructive: Boolean = false,
    onClick: () -> Unit,
) {
    val errorColor = MiuixTheme.colorScheme.error
    val foreground = sheetForeground()
    val rowForeground = expressive?.onSurface ?: foreground
    val rowSecondary = expressive?.secondaryInk ?: foreground.copy(alpha = .68f)
    val iconColor = if (destructive) errorColor else rowForeground
    MochiSheetListRow(
        title = title,
        subtitle = summary,
        leading = {
            Image(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                colorFilter = ColorFilter.tint(iconColor),
            )
        },
        leadingStyle = MochiListLeadingStyle.Symbol,
        chevron = !destructive,
        destructive = destructive,
        colors = MochiListDefaults.colors(
            content = rowForeground,
            secondary = rowSecondary,
            accent = expressive?.onSurfaceVariant ?: MiuixTheme.colorScheme.onSurfaceVariantSummary,
            destructive = errorColor,
            chevron = rowSecondary.copy(alpha = .7f),
        ),
        onClick = onClick,
        enabled = enabled,
    )
}

@Composable
internal fun SheetDropdown(
    icon: ImageVector,
    title: String,
    summary: String,
    entry: DropdownEntry,
    expressive: PlayerExpressiveColors? = null,
) {
    MochiSheetDropdown(entry.items, title = title, enabled = entry.enabled) { toggle, enabled ->
        SheetActionRow(
            icon = icon,
            title = title,
            summary = summary,
            enabled = enabled,
            expressive = expressive,
            onClick = toggle,
        )
    }
}

@Composable
internal fun SheetActionCard(
    expressive: PlayerExpressiveColors? = null,
    content: @Composable () -> Unit,
) {
    val theme = MiuixTheme.colorScheme
    val container = expressive?.surfaceContainer ?: if (theme.surface.luminance() < .5f) {
        theme.surfaceContainerHigh
    } else {
        theme.surface
    }
    MochiListCard(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        colors = MochiListDefaults.colors(
            container = sheetCardColor(container),
            accent = expressive?.onSurfaceVariant ?: MiuixTheme.colorScheme.onSurfaceVariantSummary,
        ),
        showDividers = false,
        content = content,
    )
}

@Composable
internal fun SheetSongHeader(song: Song, expressive: PlayerExpressiveColors?, trailing: (@Composable () -> Unit)? = null) {
    val foreground = sheetForeground()
    SheetActionCard(expressive) {
        Row(
            Modifier.fillMaxWidth().padding(SheetCardRowPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(
                song.artwork,
                Modifier.size(if (expressive != null) 56.dp else 58.dp),
                cornerRadius = if (expressive != null) 16.dp else ListArtworkCornerRadius,
            )
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(
                    text = song.title,
                    color = expressive?.onSurface ?: foreground,
                    fontWeight = if (expressive != null) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitle = listOf(song.artist, song.album).filter(String::isNotBlank).joinToString(" · ")
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        color = expressive?.secondaryInk ?: foreground.copy(alpha = .68f),
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            trailing?.invoke()
        }
    }
}

private fun fallbackDownloadOptions(song: Song): List<CloudQuality> {
    val levels = when {
        song.isQq -> listOf(StreamQuality.STANDARD, StreamQuality.HIGHER, StreamQuality.HIGH, StreamQuality.LOSSLESS)
        song.isBodian -> listOf(StreamQuality.STANDARD, StreamQuality.HIGH, StreamQuality.LOSSLESS)
        song.isLx -> StreamQuality.entries
        else -> listOf(StreamQuality.STANDARD, StreamQuality.HIGHER, StreamQuality.HIGH, StreamQuality.LOSSLESS)
    }
    return levels.map { CloudQuality(it, AudioDetails()) }
}

/** Download options belong to the song whose actions were opened. */
@Composable
internal fun SongDownloadPreference(
    model: AuraViewModel,
    song: Song,
    active: Boolean,
    expressive: PlayerExpressiveColors? = null,
) {
    val context = LocalContext.current
    var levels by remember(song.key) { mutableStateOf<List<CloudQuality>>(emptyList()) }
    var loading by remember(song.key) { mutableStateOf(true) }
    var failed by remember(song.key) { mutableStateOf(false) }
    var retry by remember(song.key) { mutableIntStateOf(0) }
    var confirmReplace by remember(song.key) { mutableStateOf<StreamQuality?>(null) }
    val downloadRevision = remember { mutableIntStateOf(0) }
    DisposableEffect(context) {
        val prefs = MusicDownloads.completedPreferences(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> downloadRevision.intValue++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    LaunchedEffect(active, song.key, retry) {
        if (!active || !song.cloud) return@LaunchedEffect
        loading = true; failed = false
        try {
            val fetched = when {
                song.isQq -> model.app.qq.qualityDetails(song.qqMid())
                song.isBodian || song.isLx -> emptyList()
                else -> model.app.api.qualityDetails(song.id)
            }
            levels = fetched.ifEmpty { fallbackDownloadOptions(song) }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) {
            levels = fallbackDownloadOptions(song)
            failed = levels.isEmpty()
        } finally { loading = false }
    }
    val actual = if (model.current?.key == song.key) streamQuality(model.streamInfo) else streamQuality(PlaybackStreams.forSong(song))
    val localRecord = remember(song.key, downloadRevision.intValue) { MusicDownloads.findLocal(context, song) }
    val localQuality = localRecord?.quality?.let { level -> StreamQuality.entries.firstOrNull { it.level == level } }
    val options = (levels + listOfNotNull(actual, localQuality?.let { CloudQuality(it, AudioDetails()) }))
        .distinctBy { it.quality }
    val current = options.firstOrNull { it.quality == localQuality }
        ?: options.firstOrNull { it.quality == model.quality }
        ?: options.lastOrNull()
    fun label(value: CloudQuality): String {
        val details = cloudDownloadText(value, song)
        return if (localRecord?.quality == value.quality.level) "${tr("downloaded", "已下载")} · $details" else details
    }
    val title = tr("download", "下载")
    MochiSheetPageLink(
        title = title,
        enabled = active,
        anchor = { open, enabled ->
            SheetActionRow(
                icon = MiuixIcons.Symbol.Download.toImageVector(),
                title = title,
                summary = current?.let(::label)
                    ?: if (loading) tr("loading", "加载中…") else tr("select_quality", "选择音质"),
                enabled = enabled,
                expressive = expressive,
                onClick = open,
            )
        },
    ) { onBack ->
        val openedSongKey = remember { song.key }
        if (song.key != openedSongKey) {
            LaunchedEffect(song.key) { onBack() }
            return@MochiSheetPageLink
        }
        var selectedQuality by remember(song.key) { mutableStateOf<StreamQuality?>(null) }
        val choice = options.firstOrNull { it.quality == selectedQuality } ?: current
        val startDownload: (StreamQuality) -> Unit = { quality ->
            model.enqueueDownloads(listOf(song), quality) { succeeded, failureCount, _ ->
                val text = when {
                    succeeded > 0 && failureCount == 0 -> tr("download_queued", "已加入下载队列")
                    succeeded > 0 -> "${tr("download_queued_partial", "已加入")} $succeeded，${tr("download_failed_count", "失败")} $failureCount"
                    else -> tr("download_prepare_failed", "下载准备失败，可在下载管理中重试")
                }
                Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
            }
            onBack()
        }
        AuraSheetListCard {
            for (option in options) {
                MochiSheetListRow(
                    title = label(option),
                    checked = option.quality == choice?.quality,
                    enabled = true,
                    onClick = { selectedQuality = option.quality },
                )
            }
            if (loading && options.isEmpty()) {
                MochiSheetListRow(title = tr("loading", "加载中…"), loading = true)
            }
            if (!loading && (failed || options.isEmpty())) {
                MochiSheetListRow(
                    title = tr("quality_retry", "获取音质失败，点击重试"),
                    enabled = true,
                    onClick = { retry++ },
                )
            }
        }
        MochiButton(
            onClick = {
                val target = choice ?: return@MochiButton
                if (MusicDownloads.findLocal(context, song) != null) {
                    confirmReplace = target.quality
                } else {
                    startDownload(target.quality)
                }
            },
            modifier = Modifier.fillMaxWidth(),
            enabled = choice != null,
        ) {
            MochiText(title, style = MochiTheme.textStyles.body)
        }
        val pendingReplace = confirmReplace
        if (pendingReplace != null) {
            AuraConfirmationDialog(
                show = true,
                title = tr("replace_download_title", "已有本地文件"),
                summary = tr("replace_download_summary", "继续下载会替换当前已下载的文件，只保留最新一份。"),
                confirmLabel = tr("continue_download", "继续下载"),
                onDismissRequest = { confirmReplace = null },
                onConfirm = {
                    confirmReplace = null
                    startDownload(pendingReplace)
                },
            )
        }
    }
}
