// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.CloudPlaylistContent
import btm.m.auraplayer.data.Song
import btm.m.auraplayer.data.SongSort
import btm.m.auraplayer.data.isBodian
import btm.m.auraplayer.data.netease
import btm.m.auraplayer.download.MusicDownloads
import btm.m.auraplayer.playback.CloudQuality
import btm.m.auraplayer.playback.StreamQuality
import btm.m.auraplayer.ui.player.SheetActionCard
import btm.m.auraplayer.ui.player.SheetActionRow
import btm.m.auraplayer.ui.player.SheetCardRowPadding
import btm.m.auraplayer.ui.player.cloudDownloadText
import btm.m.auraplayer.ui.player.qualityName
import btm.m.auraplayer.ui.player.sheetForeground
import kotlinx.coroutines.CancellationException
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.AddCircle
import top.yukonga.miuix.kmp.icon.symbol.AddFolder
import top.yukonga.miuix.kmp.icon.symbol.Bookmark
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.ConvertFile
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Download
import top.yukonga.miuix.kmp.icon.symbol.Edit
import top.yukonga.miuix.kmp.icon.symbol.Image as ImageSymbol
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.icon.symbol.UploadCloud
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text as MochiText

@Composable
internal fun SongMultiSelectFloatingToolbar(
    visible: Boolean,
    hasTracks: Boolean,
    selectedCount: Int,
    showDownload: Boolean,
    downloadEnabled: Boolean,
    showDelete: Boolean,
    deleteAsHide: Boolean = false,
    busy: Boolean,
    bottomPadding: Dp,
    onSelectAll: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onClose: () -> Unit,
    onUpload: (() -> Unit)? = null,
    uploadEnabled: Boolean = false,
) {
    Box(Modifier.padding(bottom = bottomPadding)) {
        AnimatedVisibility(
            visible = visible,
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
                        enabled = hasTracks && !busy,
                        onClick = onSelectAll,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            MiuixIcons.Symbol.SelectAll.toImageVector(),
                            tr("select_all", "全选"),
                            Modifier.size(24.dp),
                        )
                    }
                    if (showDownload) {
                        IconButton(
                            enabled = downloadEnabled && !busy,
                            onClick = onDownload,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                MiuixIcons.Symbol.Download.toImageVector(),
                                tr("download", "下载"),
                                Modifier.size(24.dp),
                            )
                        }
                    }
                    if (showDelete) {
                        IconButton(
                            enabled = selectedCount > 0 && !busy,
                            onClick = onDelete,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                if (deleteAsHide) MiuixIcons.Symbol.Hide.toImageVector() else MiuixIcons.Symbol.Delete.toImageVector(),
                                if (deleteAsHide) tr("block_song", "屏蔽该歌曲") else tr("delete", "删除"),
                                Modifier.size(24.dp),
                                tint = if (selectedCount > 0 && !busy) {
                                    Color(0xFFD32F2F)
                                } else {
                                    Color(0xFFD32F2F).copy(alpha = 0.38f)
                                },
                            )
                        }
                    }
                    IconButton(
                        enabled = selectedCount > 0 && !busy,
                        onClick = onAddToPlaylist,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            MiuixIcons.Symbol.AddFolder.toImageVector(),
                            tr("add_to_playlist", "收藏到歌单"),
                            Modifier.size(24.dp),
                        )
                    }
                    if (onUpload != null) {
                        IconButton(
                            enabled = uploadEnabled && !busy,
                            onClick = onUpload,
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                MiuixIcons.Symbol.UploadCloud.toImageVector(),
                                tr("netease_cloud_upload", "上传到音乐云盘"),
                                Modifier.size(24.dp),
                            )
                        }
                    }
                    IconButton(
                        enabled = !busy,
                        onClick = onClose,
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(
                            MiuixIcons.Symbol.Close1.toImageVector(),
                            tr("close", "关闭"),
                            Modifier.size(24.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BatchDeleteConfirmDialog(
    show: Boolean,
    title: String,
    summary: String,
    confirmLabel: String,
    busy: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    WindowDialog(
        show = show,
        title = title,
        summary = summary,
        dismissEnabled = !busy,
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MochiButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
                enabled = !busy,
                style = MochiButtonStyle.Tonal,
            ) { MochiText(tr("cancel", "取消")) }
            MochiButton(
                onClick = onConfirm,
                modifier = Modifier.weight(1f),
                enabled = !busy,
                style = MochiButtonStyle.Filled,
            ) {
                MochiText(if (busy) tr("saving", "正在保存…") else confirmLabel)
            }
        }
    }
}

@Composable
internal fun BatchDownloadQualitySheet(
    model: AuraViewModel,
    songs: List<Song>,
    show: Boolean,
    dismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onComplete: (succeeded: Int, failed: Int) -> Unit,
    onStarted: () -> Unit = {},
) {
    val context = LocalContext.current
    val foreground = sheetForeground()
    val expressive = if (LocalAppUiStyle.current == AppUiStyle.MATERIAL) {
        LocalAuraExpressiveScheme.current?.toPlayerExpressiveColors()
    } else null
    // 只要走云端音源就能下载，网易云和波点都算。音质列表只有网易云提供，其余音源用通用档位。
    val downloadableSongs = remember(songs) { songs.filter { it.cloud } }
    val bodianOnly = downloadableSongs.isNotEmpty() && downloadableSongs.all { it.isBodian }
    val singleSong = downloadableSongs.singleOrNull()?.takeIf { it.netease }
    var singleLevels by remember(singleSong?.key) { mutableStateOf<List<CloudQuality>>(emptyList()) }
    var loading by remember(singleSong?.key) { mutableStateOf(singleSong != null) }
    var failed by remember(singleSong?.key) { mutableStateOf(false) }
    var retry by remember(singleSong?.key) { mutableIntStateOf(0) }
    var pendingQuality by remember(show) { mutableStateOf<StreamQuality?>(null) }
    val existingLocalCount = remember(downloadableSongs, show) {
        downloadableSongs.count { MusicDownloads.findLocal(context, it) != null }
    }
    val startDownload: (StreamQuality) -> Unit = { quality ->
        // 选完音质立刻收起面板并退出多选，源解析和入队全部留在后台。
        onStarted()
        model.enqueueDownloads(downloadableSongs, quality) { ok, fail, _ -> onComplete(ok, fail) }
    }
    val pickQuality: (StreamQuality) -> Unit = { quality ->
        if (existingLocalCount > 0) pendingQuality = quality else startDownload(quality)
    }

    LaunchedEffect(show, singleSong?.key, retry) {
        val target = singleSong ?: run {
            loading = false
            failed = false
            return@LaunchedEffect
        }
        if (!show) return@LaunchedEffect
        loading = true
        failed = false
        try {
            singleLevels = model.app.api.qualityDetails(target.id)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }

    AuraActionSheet(
        show = show,
        initiallyExpanded = true,
        contentPadding = PaddingValues(top = 20.dp, bottom = 12.dp),
        spaceShortContent = true,
        title = tr("select_quality", "选择音质"),
        onDismissRequest = { dismiss() },
        onDismissFinished = onDismissFinished,
        containerColor = expressive?.surfaceContainerLow ?: Color.Unspecified,
        dismissEnabled = true,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
        ) {
            val subtitle = if (downloadableSongs.size <= 1 && singleSong != null) {
                singleSong.title
            } else {
                tr("batch_download_count", "已选择 %d 首可下载歌曲").format(downloadableSongs.size)
            }
            Text(
                text = subtitle,
                color = expressive?.secondaryInk ?: foreground.copy(alpha = .68f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            Spacer(Modifier.height(6.dp))
            if (downloadableSongs.isEmpty()) {
                Text(
                    text = tr("batch_download_unavailable", "所选歌曲暂无支持下载的云端音源"),
                    color = foreground.copy(alpha = .68f),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            } else if (bodianOnly) {
                // 波点音频接口本身支持三档，直接按它自己的档位给选项，不借用网易云的音质查询。
                SheetActionCard(expressive) {
                    listOf(
                        StreamQuality.STANDARD to tr("bodian_quality_standard", "标准 · 128k mp3"),
                        StreamQuality.HIGH to tr("bodian_quality_high", "高品质 · 320k mp3"),
                        StreamQuality.LOSSLESS to tr("bodian_quality_lossless", "无损 · FLAC（不可用时自动降级）"),
                    ).forEach { (quality, label) ->
                        BatchQualityOptionRow(
                            title = label,
                            selected = quality == model.neteaseQuality,
                            enabled = true,
                            expressive = expressive,
                            onClick = { pickQuality(quality) },
                        )
                    }
                }
            } else if (singleSong != null) {
                when {
                    loading && singleLevels.isEmpty() -> {
                        Text(
                            text = tr("loading", "正在加载…"),
                            color = foreground.copy(alpha = .68f),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        )
                    }
                    failed && singleLevels.isEmpty() -> {
                        SheetActionCard(expressive) {
                            SheetActionRow(
                                icon = MiuixIcons.Symbol.Refresh.toImageVector(),
                                title = tr("quality_retry", "获取音质失败，点击重试"),
                                enabled = true,
                                expressive = expressive,
                                onClick = { retry++ },
                            )
                        }
                    }
                    else -> {
                        val options = singleLevels.ifEmpty {
                            StreamQuality.entries.map { CloudQuality(it, btm.m.auraplayer.playback.AudioDetails()) }
                        }
                        SheetActionCard(expressive) {
                            options.forEach { option ->
                                val downloaded = MusicDownloads.isDownloaded(context, singleSong, option.quality)
                                val label = (if (downloaded) tr("downloaded", "已下载") + " · " else "") + cloudDownloadText(option, singleSong)
                                BatchQualityOptionRow(
                                    title = label,
                                    selected = option.quality == model.neteaseQuality,
                                    enabled = true,
                                    expressive = expressive,
                                    onClick = { pickQuality(option.quality) },
                                )
                            }
                        }
                    }
                }
            } else {
                val qualities = StreamQuality.entries
                SheetActionCard(expressive) {
                    qualities.forEach { quality ->
                        BatchQualityOptionRow(
                            title = qualityName(quality),
                            selected = quality == model.neteaseQuality,
                            enabled = true,
                            expressive = expressive,
                            onClick = { pickQuality(quality) },
                        )
                    }
                }
            }
            val pending = pendingQuality
            if (pending != null) {
                AuraConfirmationDialog(
                    show = true,
                    title = tr("replace_download_title", "已有本地文件"),
                    summary = "${tr("replace_download_summary_multi", "所选歌曲中有")} $existingLocalCount ${tr("replace_download_summary_multi_suffix", "首已下载，继续下载会替换原文件，只保留最新一份。")}",
                    confirmLabel = tr("continue_download", "继续下载"),
                    onDismissRequest = { pendingQuality = null },
                    onConfirm = {
                        pendingQuality = null
                        startDownload(pending)
                    },
                )
            }
        }
    }
}

@Composable
private fun BatchQualityOptionRow(
    title: String,
    selected: Boolean,
    enabled: Boolean,
    expressive: btm.m.auraplayer.ui.player.PlayerExpressiveColors?,
    onClick: () -> Unit,
) {
    SheetActionRow(
        icon = MiuixIcons.Symbol.Download.toImageVector(),
        title = title,
        summary = if (selected) tr("current_default_quality", "当前默认音质") else null,
        enabled = enabled,
        expressive = expressive,
        onClick = onClick,
    )
}

@Composable
internal fun BatchPlaylistPickerSheet(
    model: AuraViewModel,
    songs: List<Song>,
    show: Boolean,
    dismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    onCompleted: () -> Unit,
) {
    val context = LocalContext.current
    val foreground = sheetForeground()
    val revision = model.history.revision
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var createOpen by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    val localSongs = remember(songs) { songs.filter { !it.cloud } }
    val cloudSongs = remember(songs) { songs.filter { it.cloud } }
    val neteaseCloudSongs = remember(cloudSongs) { cloudSongs.filter { it.netease && it.id > 0L } }
    val bodianCloudSongs = remember(cloudSongs) { cloudSongs.filter { it.isBodian && it.id > 0L }.distinctBy { it.id } }
    val isCloudMode = cloudSongs.isNotEmpty() && localSongs.isEmpty()
    val ownedCloudPlaylists = model.cloudPlaylists.filter { it.creatorId == model.account?.userId && it.specialType != 5 }
    LaunchedEffect(bodianCloudSongs, model.bodianAccount) {
        if (bodianCloudSongs.isNotEmpty() && model.bodianAccount != null) {
            if (model.bodianPlaylists.isEmpty() && !model.bodianLoading) model.refreshBodian()
            model.bodianPlaylists.forEach { model.loadBodianPlaylistTrackIds(it) }
        }
    }

    val expressive = if (LocalAppUiStyle.current == AppUiStyle.MATERIAL) {
        LocalAuraExpressiveScheme.current?.toPlayerExpressiveColors()
    } else null
    AuraActionSheet(
        show = show,
        initiallyExpanded = true,
        contentPadding = PaddingValues(top = 20.dp, bottom = 12.dp),
        spaceShortContent = true,
        title = if (neteaseCloudSongs.isNotEmpty() || bodianCloudSongs.isNotEmpty()) tr("add_to_playlist", "收藏到歌单") else tr("add_to_local_playlist", "添加到本地歌单"),
        onDismissRequest = { if (!busy) dismiss() },
        onDismissFinished = onDismissFinished,
        dismissEnabled = !busy && !createOpen,
        containerColor = expressive?.surfaceContainerLow ?: Color.Unspecified,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
        ) {
            // 波点、落雪这类没有云端歌单的歌曲：一键收藏到本地「我的收藏」。
            val nonNeteaseCloudSongs = remember(cloudSongs) { cloudSongs.filter { !it.netease } }
            if (nonNeteaseCloudSongs.isNotEmpty()) {
                SheetActionCard(expressive) {
                    MochiSheetListRow(
                        title = tr("add_to_favorites", "收藏到「我的收藏」"),
                        subtitle = tr("local_playlist", "本地歌单"),
                        enabled = !busy,
                        leading = {
                            Image(
                                MiuixIcons.Symbol.Bookmark.toImageVector(),
                                null,
                                Modifier.size(22.dp),
                                colorFilter = ColorFilter.tint(foreground),
                            )
                        },
                        leadingStyle = ui.feice.mochi.list.MochiListLeadingStyle.Symbol,
                        chevron = true,
                        onClick = {
                            model.addSongsToLocalFavorites(nonNeteaseCloudSongs)
                            Toast.makeText(
                                context,
                                tr("added_to_playlist_count", "已添加到歌单（%d 首）").format(nonNeteaseCloudSongs.size),
                                Toast.LENGTH_SHORT,
                            ).show()
                            onCompleted()
                            dismiss()
                        },
                    )
                }
            }
            if (neteaseCloudSongs.isNotEmpty()) {
                when {
                    model.account == null -> {
                        Text(
                            tr("login_required", "请先登录网易云音乐"),
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            color = foreground,
                        )
                    }
                    else -> {
                        if (ownedCloudPlaylists.isNotEmpty()) SheetActionCard(expressive) {
                            ownedCloudPlaylists.forEach { playlist ->
                                MochiSheetListRow(
                                    title = playlist.name,
                                    subtitle = tr("cloud_playlist", "云端歌单"),
                                    enabled = !busy,
                                    leading = {
                                        Artwork(
                                            playlist.artwork,
                                            Modifier.size(36.dp),
                                            cornerRadius = ListArtworkCornerRadius,
                                        )
                                    },
                                    leadingSize = 36.dp,
                                    chevron = true,
                                    onClick = {
                                        busy = true
                                        failed = false
                                        model.addSongsToCloudPlaylist(playlist, neteaseCloudSongs) { success ->
                                            busy = false
                                            failed = !success
                                            if (success) {
                                                Toast.makeText(
                                                    context,
                                                    tr("added_to_playlist_count", "已添加到歌单（%d 首）").format(neteaseCloudSongs.size),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                                onCompleted()
                                                dismiss()
                                            }
                                        }
                                    },
                                )
                            }
                        }
                        if (model.cloudPlaylistsHasMore || model.cloudPlaylistsLoading || model.cloudPlaylistsFailed) {
                            CloudPagingFooter(model.cloudPlaylistsLoading, model.cloudPlaylistsFailed, model::loadMoreCloudPlaylists)
                        }
                        if (ownedCloudPlaylists.isEmpty() && !model.cloudPlaylistsLoading) {
                            Text(
                                tr("no_playlists", "暂无可用歌单"),
                                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                color = foreground.copy(alpha = .68f),
                            )
                        }
                    }
                }
            }
            // 波点歌曲可以加入账号的红心歌单和自建歌单。已在歌单里的歌曲会被跳过。
            if (bodianCloudSongs.isNotEmpty()) {
                if (model.bodianAccount == null) {
                    Text(
                        tr("bodian_login_required", "请先登录波点音乐"),
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        color = foreground,
                    )
                } else if (model.bodianPlaylists.isNotEmpty()) {
                    Text(
                        tr("bodian_playlists", "波点歌单"),
                        Modifier.padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                        color = foreground.copy(alpha = .6f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    SheetActionCard(expressive) {
                        model.bodianPlaylists.forEach { playlist ->
                            val known = model.bodianPlaylistTrackIds[playlist.id] ?: emptySet()
                            val freshCount = bodianCloudSongs.count { it.id !in known }
                            val allIn = freshCount == 0
                            MochiSheetListRow(
                                title = playlist.name,
                                subtitle = if (allIn) tr("already_in_playlist_tap_remove", "已在歌单中 · 点击移除")
                                else "${tr("bodian_music", "波点音乐")} · ${playlist.count} ${tr("song_count", "首歌曲")}",
                                enabled = !busy,
                                leading = {
                                    Artwork(
                                        playlist.artwork,
                                        Modifier.size(36.dp),
                                        cornerRadius = ListArtworkCornerRadius,
                                    )
                                },
                                leadingSize = 36.dp,
                                chevron = true,
                                onClick = {
                                    busy = true
                                    failed = false
                                    if (allIn) {
                                        model.removeSongsFromBodianPlaylist(playlist, bodianCloudSongs) { success ->
                                            busy = false
                                            failed = !success
                                            if (success) {
                                                Toast.makeText(
                                                    context,
                                                    tr("removed_from_named_playlist", "已从「%s」移除").format(playlist.name),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                            }
                                        }
                                    } else {
                                        model.addSongsToBodianPlaylist(playlist, bodianCloudSongs) { success ->
                                            busy = false
                                            failed = !success
                                            if (success) {
                                                Toast.makeText(
                                                    context,
                                                    tr("added_to_named_playlist", "已收藏到「%s」").format(playlist.name),
                                                    Toast.LENGTH_SHORT,
                                                ).show()
                                                onCompleted()
                                                dismiss()
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                } else if (!model.bodianLoading) {
                    Text(
                        tr("no_playlists", "暂无可用歌单"),
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        color = foreground.copy(alpha = .68f),
                    )
                }
            }
            // 本地歌单对所有选中歌曲开放，网易云、波点的云端歌单接不了，这里是兜底。
            val localPlaylists = remember(revision) { model.history.playlists() }
            Text(
                tr("local_playlists", "本地歌单"),
                Modifier.padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                color = foreground.copy(alpha = .6f),
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            SheetActionCard(expressive) {
                localPlaylists.forEach { playlist ->
                    val tracks = model.localPlaylistTracks(playlist.songKeys)
                    MochiSheetListRow(
                        title = playlist.name,
                        subtitle = "${tracks.size} ${tr("song_count", "首歌曲")}",
                        leading = {
                            Artwork(
                                tracks.firstOrNull()?.artwork.orEmpty(),
                                Modifier.size(36.dp),
                                cornerRadius = ListArtworkCornerRadius,
                            )
                        },
                        leadingSize = 36.dp,
                        chevron = true,
                        onClick = {
                            model.addSongsToLocalPlaylist(playlist.id, songs)
                            Toast.makeText(
                                context,
                                tr("added_to_playlist_count", "已添加到歌单（%d 首）").format(songs.size),
                                Toast.LENGTH_SHORT,
                            ).show()
                            onCompleted()
                            dismiss()
                        },
                    )
                }
                MochiSheetListRow(
                    title = tr("new_playlist", "新建歌单"),
                    leading = {
                        Image(
                            MiuixIcons.Symbol.Add.toImageVector(),
                            null,
                            Modifier.size(22.dp),
                            colorFilter = ColorFilter.tint(foreground),
                        )
                    },
                    leadingStyle = ui.feice.mochi.list.MochiListLeadingStyle.Symbol,
                    chevron = true,
                    onClick = {
                        newPlaylistName = ""
                        createOpen = true
                    },
                )
            }
            if (busy) Text(tr("saving", "正在保存…"), Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = foreground)
            if (failed) Text(tr("playlist_add_failed", "添加失败，请点击歌单重试"), Modifier.padding(horizontal = 16.dp, vertical = 12.dp), color = MiuixTheme.colorScheme.error)
        }
    }

    PlaylistNameSheet(
        show = createOpen,
        name = newPlaylistName,
        onNameChange = { newPlaylistName = it },
        onDismissRequest = { createOpen = false },
    ) {
        model.createLocalPlaylistWithSongs(newPlaylistName, songs)
        createOpen = false
        Toast.makeText(
            context,
            tr("added_to_playlist_count", "已添加到歌单（%d 首）").format(songs.size),
            Toast.LENGTH_SHORT,
        ).show()
        onCompleted()
        dismiss()
    }
}

@Composable
internal fun PlaylistNameSheet(
    show: Boolean,
    name: String,
    onNameChange: (String) -> Unit,
    onDismissRequest: () -> Unit,
    onCreate: () -> Unit,
) {
    AuraActionSheet(
        show = show,
        title = tr("new_playlist", "新建歌单"),
        onDismissRequest = onDismissRequest,
        initiallyExpanded = true,
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        MochiFormField(
            name,
            onNameChange,
            singleLine = true,
            label = tr("playlist_name", "歌单名称"),
            modifier = Modifier.fillMaxWidth(),
        )
        MochiButton(
            onClick = onCreate,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            enabled = name.isNotBlank(),
            style = MochiButtonStyle.Filled,
        ) {
            MochiText(tr("create", "创建"))
        }
    }
}

@Composable
internal fun PlaylistToolbarMenu(
    model: AuraViewModel,
    isLocalUserPlaylist: Boolean,
    cloud: CloudPlaylistContent?,
    isDailyCollection: Boolean,
    sortOrder: SongSort,
    companion: ToolbarAction?,
    onAddSongs: () -> Unit,
    onRename: () -> Unit,
    onChangeCover: () -> Unit,
    onDeletePlaylist: () -> Unit,
    onEnterMultiSelect: () -> Unit,
    onSelectSort: (SongSort) -> Unit,
) {
    SongSortToolbarMenu(
        actions = buildList {
            if (isLocalUserPlaylist) {
                add(ToolbarMenuItem(tr("add_songs", "添加歌曲"), MiuixIcons.Symbol.Add.toImageVector(), onClick = onAddSongs))
                add(ToolbarMenuItem(tr("rename_playlist", "编辑名称"), MiuixIcons.Symbol.Edit.toImageVector(), onClick = onRename))
                add(ToolbarMenuItem(tr("change_playlist_cover", "更换封面"), MiuixIcons.Symbol.ImageSymbol.toImageVector(), onClick = onChangeCover))
            } else {
                add(ToolbarMenuItem(tr("refresh", "刷新"), MiuixIcons.Symbol.Refresh.toImageVector()) {
                    when {
                        cloud != null -> if (!cloud.loading) model.refreshCloudSongs()
                        isDailyCollection -> model.refreshCloudDailyCollection()
                        else -> model.refreshLibrary()
                    }
                })
            }
            if (cloud?.source == "playlist") {
                add(ToolbarMenuItem(tr("copy_playlist_to_local", "复制到本地"), MiuixIcons.Symbol.Download.toImageVector()) {
                    model.copyCloudPlaylistToLocal(cloud)
                })
            }
            // 随机播放不放在这里：歌单头部播放键右侧已有独立入口，菜单里再放一次是重复功能。
            add(ToolbarMenuItem(tr("multi_select", "多选"), MiuixIcons.Symbol.SelectAll.toImageVector(), onClick = onEnterMultiSelect))
            if (isLocalUserPlaylist) {
                add(ToolbarMenuItem(tr("delete_playlist", "删除歌单"), MiuixIcons.Symbol.Delete.toImageVector(), onClick = onDeletePlaylist))
            }
        },
        sortOrder = sortOrder,
        onSelectSort = onSelectSort,
        companion = companion,
    )
}
