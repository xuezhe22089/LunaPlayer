package btm.m.auraplayer.ui.player

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.AudioSourceRoutingMode
import btm.m.auraplayer.data.LxQualities
import btm.m.auraplayer.data.LxQuality
import btm.m.auraplayer.data.ResolvedAudioChannel
import btm.m.auraplayer.data.isBodian
import btm.m.auraplayer.data.isQq
import btm.m.auraplayer.playback.CloudQuality
import btm.m.auraplayer.playback.StreamQuality
import btm.m.auraplayer.ui.MochiSheetListRow
import btm.m.auraplayer.ui.tr
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AppRecording
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun QualityManagementPage(
    model: AuraViewModel,
    expressive: PlayerExpressiveColors?,
    onBack: () -> Unit,
) {
    val song = model.current ?: return
    val mode = model.settings.value.audioSourceRoutingMode
    val officialFirst = mode == AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE ||
        mode == AudioSourceRoutingMode.OFFICIAL_ONLY
    val official = model.qualityDetails
    val privateQualities = model.currentLxQualityOptions()
    val requestedLevel = model.streamInfo?.level
    // 选中标记按实际播放档位判断；解码器尚未出声时退回解析结果。
    val (playingQuality, rawPlayingLevel) = model.actualStreamQuality()
    val playingLevel = playingQuality?.level ?: rawPlayingLevel ?: requestedLevel
    val currentChannel = model.currentResolvedChannel()
    var sourceModeExpanded by remember { mutableStateOf(false) }
    var wifiExpanded by remember { mutableStateOf(false) }
    var cellularExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { model.refreshQualities() }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SheetActionCard(expressive) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp)) {
                Text(
                    tr("current_playing", "当前播放"),
                    style = MiuixTheme.textStyles.body2,
                    color = sheetForeground().copy(alpha = .68f),
                )
                Text(
                    song.title.ifBlank { tr("unknown_title", "未命名歌曲") },
                    style = MiuixTheme.textStyles.title3,
                    color = sheetForeground(),
                )
                Text(
                    song.artist.ifBlank { tr("unknown_artist", "未知艺术家") },
                    style = MiuixTheme.textStyles.body2,
                    color = sheetForeground().copy(alpha = .68f),
                )
                Spacer(Modifier.height(8.dp))
                val resolvedSource = model.streamInfo?.resolvedBy?.takeIf { it.isNotBlank() }
                // 解析期间不按歌曲来源猜通道，按当前音源模式显示即将使用的通道，避免私有优先时误显示“官方音源”。
                val sourceLabel = resolvedSource ?: when {
                    mode == AudioSourceRoutingMode.PRIVATE_FIRST_FALLBACK_OFFICIAL ||
                        mode == AudioSourceRoutingMode.PRIVATE_ONLY -> tr("private_source_resolving", "私有音源 · 解析中")
                    else -> tr("official_source_resolving", "官方音源 · 解析中")
                }
                val (actualQuality, rawActualLevel) = model.actualStreamQuality()
                val qualityLabel = actualQuality?.let(::quickOrFullLabel)
                    ?: rawActualLevel?.let { level -> btm.m.auraplayer.data.LxQualities.of(level).label }
                    ?: tr("quality_waiting", "等待解析")
                val bitrate = model.audioFormat?.averageBitrate?.takeIf { it > 0 }
                    ?: model.streamInfo?.bitrate?.takeIf { it > 0 }
                val bitrateText = bitrate?.let { "${it / 1000} kbps" }
                val codecText = model.audioFormat?.sampleMimeType
                    ?.let { btm.m.auraplayer.playback.AudioDetails.codecFor(it) }
                    ?.takeIf { it.isNotBlank() }
                    ?: model.streamInfo?.codec?.takeIf { it.isNotBlank() }?.uppercase()
                // 请求档位高于实际播放档位时提示降级，请求档位来自播放地址里的 quality 参数。
                val requestedLevel = model.requestedStreamQualityLevel()?.let { level ->
                    StreamQuality.entries.firstOrNull { it.level == level }
                }
                val actualLevel = actualQuality
                val downgraded = requestedLevel != null && actualLevel != null &&
                    StreamQuality.entries.indexOf(requestedLevel) > StreamQuality.entries.indexOf(actualLevel)
                val localDownload = model.localDownloadForCurrent()
                Text(
                    buildString {
                        if (localDownload != null) {
                            val localQualityLabel = StreamQuality.entries.firstOrNull { it.level == localDownload.quality }
                                ?.let(::quickOrFullLabel)
                                ?: btm.m.auraplayer.data.LxQualities.of(localDownload.quality).label
                            append(localQualityLabel)
                            val localCodec = localDownload.codec.takeIf { it.isNotBlank() }?.uppercase()
                                ?: codecText
                            localCodec?.let { append(" · ").append(it) }
                            bitrateText?.let { append(" · ").append(it) }
                            append(" · ").append(tr("local_audio", "本地音频"))
                        } else {
                            append(sourceLabel).append(" · ").append(qualityLabel)
                            codecText?.let { append(" · ").append(it) }
                            bitrateText?.let { append(" · ").append(it) }
                            if (downgraded) append(" · ").append(tr("quality_downgraded", "已降级"))
                            if (model.manualQualityActive) append(" · ").append(tr("quality_manual", "手动选择"))
                        }
                    },
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.primary,
                )
            }
        }

        val probeItems = model.qualityProbeRows.map { row ->
            QualityRowData(
                title = buildString {
                    if (row.best) append("★ ")
                    append(row.sourceName).append(" · ").append(row.requestedLabel)
                },
                summary = buildString {
                    if (row.pending) {
                        append(tr("quality_probe_pending", "检测中…"))
                    } else if (!row.ok) {
                        append(row.error.ifBlank { tr("quality_probe_failed", "检测失败") })
                    } else {
                        val actual = row.actualLevel.takeIf { it.isNotBlank() }
                            ?.let(::probeLevelLabelOf) ?: row.requestedLabel
                        append(tr("quality_probe_actual", "实测 ")).append(actual)
                        if (row.codec.isNotBlank()) append(" · ").append(row.codec)
                        if (row.bitrate > 0) append(" · ").append(row.bitrate / 1000).append(" kbps")
                        if (row.isTrial) append(" · ").append(tr("quality_probe_trial", "试听片段"))
                    }
                    if (row.elapsedMs > 0) append(" · ").append(row.elapsedMs).append(" ms")
                },
                selected = model.selectedProbeKey == row.key,
                enabled = !row.pending && (
                    (row.channel == ResolvedAudioChannel.OFFICIAL && mode != AudioSourceRoutingMode.PRIVATE_ONLY) ||
                        (row.channel == ResolvedAudioChannel.PRIVATE && mode != AudioSourceRoutingMode.OFFICIAL_ONLY)
                    ),
                onClick = { model.selectQualityProbeRow(row) },
            )
        }
        SheetActionCard(expressive) {
            SheetActionRow(
                icon = MiuixIcons.Symbol.AppRecording.toImageVector(),
                title = tr("quality_probe_action", "检测全部音源"),
                summary = if (model.qualityProbeLoading) tr("quality_probe_running", "正在检测全部音源…")
                else tr("quality_probe_hint", "实测格式、码率、耗时，标出最佳音源"),
                expressive = expressive,
                onClick = { if (!model.qualityProbeLoading) model.probeQualitySources() },
            )
            probeItems.forEach { item ->
                QualityRow(item.title, item.summary, item.selected, item.enabled, item.onClick)
            }
        }

        SheetActionCard(expressive) {
            SheetActionRow(
                icon = MiuixIcons.Symbol.AppRecording.toImageVector(),
                title = tr("audio_source_mode", "音源模式"),
                summary = routingLabel(mode),
                expressive = expressive,
                onClick = { sourceModeExpanded = !sourceModeExpanded },
            )
            if (sourceModeExpanded) {
                for (item in AudioSourceRoutingMode.entries) {
                    ChoiceRow(
                        title = routingLabel(item),
                        selected = item == mode,
                        onClick = {
                            model.setAudioSourceRoutingMode(item)
                            sourceModeExpanded = false
                        },
                    )
                }
            }
            SheetActionRow(
                icon = MiuixIcons.Symbol.AppRecording.toImageVector(),
                title = tr("wifi_expected_quality", "Wi-Fi 期望音质"),
                summary = model.wifiQualityPreference?.let(::quickOrFullLabel)
                    ?: tr("quality_follow_default", "跟随默认"),
                expressive = expressive,
                onClick = { wifiExpanded = !wifiExpanded },
            )
            if (wifiExpanded) {
                ChoiceRow(
                    title = tr("quality_follow_default", "跟随默认"),
                    selected = model.wifiQualityPreference == null,
                    onClick = {
                        model.setWifiQuality(null)
                        wifiExpanded = false
                    },
                )
                for (quality in StreamQuality.entries) {
                    ChoiceRow(
                        title = quickOrFullLabel(quality),
                        selected = model.wifiQualityPreference == quality,
                        onClick = {
                            model.setWifiQuality(quality)
                            wifiExpanded = false
                        },
                    )
                }
            }
            SheetActionRow(
                icon = MiuixIcons.Symbol.AppRecording.toImageVector(),
                title = tr("cellular_quality", "移动网络音质上限"),
                summary = model.cellularQuality?.let(::quickOrFullLabel)
                    ?: tr("quality_follow_default", "跟随默认"),
                expressive = expressive,
                onClick = { cellularExpanded = !cellularExpanded },
            )
            if (cellularExpanded) {
                ChoiceRow(
                    title = tr("quality_follow_default", "跟随默认"),
                    selected = model.cellularQuality == null,
                    onClick = {
                        model.changeCellularQuality(null)
                        cellularExpanded = false
                    },
                )
                for (quality in StreamQuality.entries) {
                    ChoiceRow(
                        title = quickOrFullLabel(quality),
                        selected = model.cellularQuality == quality,
                        onClick = {
                            model.changeCellularQuality(quality)
                            cellularExpanded = false
                        },
                    )
                }
            }
        }

        val officialCard: @Composable () -> Unit = {
            QualitySection(
                title = buildString {
                    append(tr("official_source", "官方音源"))
                    if (model.current?.isQq == true) append(" · QQ 音乐")
                    else if (model.current?.isBodian == true) append(" · 波点音乐")
                    else append(" · 网易云音乐")
                },
                expressive = expressive,
                items = official.map { cloud ->
                    QualityRowData(
                        title = quickOrFullLabel(cloud.quality),
                        summary = cloudDetail(cloud, song.duration),
                        selected = currentChannel == ResolvedAudioChannel.OFFICIAL && cloud.quality.level == playingLevel,
                        enabled = mode != AudioSourceRoutingMode.PRIVATE_ONLY,
                        onClick = { model.selectQualityForCurrent(cloud.quality, ResolvedAudioChannel.OFFICIAL) },
                    )
                },
                emptyText = if (model.qualityLoading) tr("loading", "加载中…")
                else tr("quality_unavailable", "当前官方音源暂无可用档位"),
            )
        }
        val privateCard: @Composable () -> Unit = {
            QualitySection(
                title = buildString {
                    append(tr("private_source", "第三方与自定义音源"))
                    model.currentLxSourceName().takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                },
                expressive = expressive,
                items = privateQualities.map { quality ->
                    QualityRowData(
                        title = quality.label,
                        summary = quality.detail,
                        selected = currentChannel == ResolvedAudioChannel.PRIVATE && quality.stream.level == playingLevel,
                        enabled = mode != AudioSourceRoutingMode.OFFICIAL_ONLY,
                        onClick = { model.selectQualityForCurrent(quality.stream, ResolvedAudioChannel.PRIVATE) },
                    )
                },
                emptyText = tr("quality_no_private", "没有启用可解析当前歌曲的私有音源"),
            )
        }
        if (officialFirst) {
            officialCard()
            privateCard()
        } else {
            privateCard()
            officialCard()
        }

        MochiSheetListRow(
            title = tr("back_to_previous", "返回上一级"),
            chevron = false,
            onClick = onBack,
        )
    }
}

private data class QualityRowData(
    val title: String,
    val summary: String,
    val selected: Boolean,
    val enabled: Boolean,
    val onClick: () -> Unit,
)

@Composable
private fun QualityRow(
    title: String,
    summary: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    SheetActionRow(
        icon = MiuixIcons.Symbol.AppRecording.toImageVector(),
        title = title,
        summary = summary + if (selected) " · " + tr("quality_current", "当前") else "",
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
private fun ChoiceRow(
    title: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    MochiSheetListRow(
        title = title,
        checked = selected,
        chevron = false,
        onClick = onClick,
    )
}

@Composable
private fun QualitySection(
    title: String,
    expressive: PlayerExpressiveColors?,
    items: List<QualityRowData>,
    emptyText: String,
) {
    SheetActionCard(expressive) {
        Text(
            title,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            style = MiuixTheme.textStyles.title3,
            color = sheetForeground(),
        )
        if (items.isEmpty()) {
            Text(
                emptyText,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                style = MiuixTheme.textStyles.body2,
                color = sheetForeground().copy(alpha = .68f),
            )
        } else {
            items.forEach { item -> QualityRow(item.title, item.summary, item.selected, item.enabled, item.onClick) }
        }
    }
}

private fun quickOrFullLabel(value: StreamQuality): String = when (value) {
    StreamQuality.STANDARD -> tr("quality_quick_standard", "标准 128k")
    StreamQuality.HIGHER -> tr("quality_quick_higher", "较高 192k")
    StreamQuality.HIGH -> tr("quality_quick_high", "极高 320k")
    StreamQuality.LOSSLESS -> tr("quality_quick_lossless", "无损 FLAC")
    else -> qualityName(value)
}

private fun probeLevelLabelOf(level: String): String {
    StreamQuality.entries.firstOrNull { it.level == level }?.let { return quickOrFullLabel(it) }
    return LxQualities.of(level).label
}

private fun cloudDetail(cloud: CloudQuality, durationMs: Long): String {
    val audio = cloud.audio
    val bitrate = audio.bitrate.takeIf { it > 0 }?.let { "${it / 1000} kbps" }
    val codec = audio.codec.takeIf { it.isNotBlank() }
    val size = audio.bitrate.takeIf { it > 0 && durationMs > 0 }
        ?.let { it.toLong() * durationMs / 1000 / 8 }
        ?.takeIf { it > 0 }
        ?.let { String.format(java.util.Locale.US, "%.1f MB", it / 1024f / 1024f) }
    return listOfNotNull(codec, bitrate, size).joinToString(" · ").ifBlank { tr("quality_standard_detail", "标准音质") }
}

private fun routingLabel(mode: AudioSourceRoutingMode): String = when (mode) {
    AudioSourceRoutingMode.OFFICIAL_FIRST_FALLBACK_PRIVATE -> tr("routing_official_first", "官方优先")
    AudioSourceRoutingMode.OFFICIAL_ONLY -> tr("routing_official_only", "仅官方")
    AudioSourceRoutingMode.PRIVATE_FIRST_FALLBACK_OFFICIAL -> tr("routing_private_first", "私有优先")
    AudioSourceRoutingMode.PRIVATE_ONLY -> tr("routing_private_only", "仅私有")
}
