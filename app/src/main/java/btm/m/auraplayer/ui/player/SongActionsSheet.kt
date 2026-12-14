package btm.m.auraplayer.ui.player

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.R
import btm.m.auraplayer.data.*
import btm.m.auraplayer.ui.*
import com.kyant.backdrop.Backdrop
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.AddFolder
import top.yukonga.miuix.kmp.icon.symbol.Album2
import top.yukonga.miuix.kmp.icon.symbol.ContactsCircle
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.File
import top.yukonga.miuix.kmp.icon.symbol.Hide
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Layers
import top.yukonga.miuix.kmp.icon.symbol.Merge
import top.yukonga.miuix.kmp.icon.symbol.Playlist
import top.yukonga.miuix.kmp.icon.symbol.UploadCloud
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.Text as MochiText
import java.util.UUID

internal data class SongActionRequest(val song: Song, val backdrop: Backdrop?, val remove: (() -> Unit)? = null)
internal val LocalSongActions = staticCompositionLocalOf<(SongActionRequest) -> Unit> { {} }
internal val LocalOpenTagEditor = staticCompositionLocalOf<(Song) -> Unit> { {} }

@Composable
internal fun SongActionsSheet(model: AuraViewModel, request: SongActionRequest, show: Boolean,
                              dismiss: () -> Unit, onDismissFinished: () -> Unit,
                              openPage: (String) -> Unit = {}) {
    val song = request.song
    val showCloudUpload = !song.cloud && model.showLocalCloudUpload
    val editTags = LocalOpenTagEditor.current
    val expressive = if (LocalAppUiStyle.current == AppUiStyle.MATERIAL) {
        LocalAuraExpressiveScheme.current?.toPlayerExpressiveColors()
    } else null
    var artists by remember(song.key) { mutableStateOf(song.creditedArtists()) }
    var playlistOpen by remember(song.key) { mutableStateOf(false) }
    var playlistMounted by remember(song.key) { mutableStateOf(false) }
    var audioInfoOpen by remember(song.key) { mutableStateOf(false) }
    var blockConfirmOpen by remember(song.key) { mutableStateOf(false) }
    LaunchedEffect(show) {
        if (!show) {
            audioInfoOpen = false
            blockConfirmOpen = false
        }
    }
    LaunchedEffect(song.key) { artists = model.resolveSongArtists(song) }
    val historyRevision = model.history.revision
    val favorite = model.isFavorite(song)
    AuraActionSheet(
        show = show,
        onDismissRequest = dismiss,
        onDismissFinished = onDismissFinished,
        initiallyExpanded = true,
        contentPadding = PaddingValues(top = 20.dp, bottom = 12.dp),
        spaceShortContent = true,
        containerColor = expressive?.surfaceContainerLow ?: Color.Unspecified,
        dismissEnabled = !model.downloadBusy && !playlistOpen && !audioInfoOpen && !blockConfirmOpen,
        enableDropdownNavigation = true,
        compactControls = true,
    ) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            SheetSongHeader(song, expressive) {
                PlayerButton(
                    icon = if (favorite) R.drawable.ic_player_favorite_on else R.drawable.ic_player_favorite,
                    label = if (favorite) tr("unfavorite", "取消收藏") else tr("favorite", "收藏"),
                    color = expressive?.onSurface ?: sheetForeground(),
                    iconSize = 32.dp,
                    touchSize = 48.dp,
                    onClick = { model.toggleFavorite(song) },
                )
            }
            SheetActionCard(expressive) {
                if (song.netease) SongDownloadPreference(model, song, show, expressive = expressive)
                SheetActionRow(MiuixIcons.Symbol.Layers.toImageVector(), tr("play_next", "下一首播放"),
                    expressive = expressive) { model.enqueueNext(song); dismiss() }
                SheetActionRow(MiuixIcons.Symbol.Playlist.toImageVector(), tr("add_to_queue", "添加到播放队列"),
                    expressive = expressive) { model.enqueue(song); dismiss() }
                SheetActionRow(MiuixIcons.Symbol.AddFolder.toImageVector(), tr("add_to_playlist", "收藏到歌单"),
                    expressive = expressive) { playlistMounted = true; playlistOpen = true }
                if (showCloudUpload) {
                    SheetActionRow(
                        MiuixIcons.Symbol.UploadCloud.toImageVector(),
                        tr("netease_cloud_upload", "上传到音乐云盘"),
                        enabled = model.neteaseCloudUploadProgress == null,
                        expressive = expressive,
                    ) {
                        model.uploadLocalSongsToNetease(listOf(song))
                        dismiss()
                    }
                }
                request.remove?.let { remove ->
                    SheetActionRow(MiuixIcons.Symbol.Delete.toImageVector(), tr("remove_from_playlist", "从歌单移除"),
                        expressive = expressive) { remove(); dismiss() }
                }
            }
            SheetActionCard(expressive) {
                SheetActionRow(MiuixIcons.Symbol.Album2.toImageVector(), tr("album", "专辑"), song.album, song.albumId > 0 || !song.cloud,
                    expressive = expressive) { model.openSongAlbum(song); dismiss() }
                if (artists.size > 1) SheetDropdown(MiuixIcons.Symbol.ContactsCircle.toImageVector(), tr("artist", "艺术家"), song.artist,
                    DropdownEntry(artists.map { artist -> DropdownItem(artist.name, enabled = !song.cloud || artist.id > 0,
                        icon = { Artwork(artist.artwork, it.size(30.dp), circular = true) },
                        onClick = { model.openSongArtist(song, artist); dismiss() }) }), expressive = expressive)
                else SheetActionRow(MiuixIcons.Symbol.ContactsCircle.toImageVector(), tr("artist", "艺术家"), song.artist, song.artistId > 0 || !song.cloud,
                    expressive = expressive) { model.openSongArtist(song); dismiss() }
                if (song.cloud) {
                    SheetActionRow(
                        MiuixIcons.Symbol.Merge.toImageVector(),
                        tr("production_team", "制作团队"),
                        expressive = expressive,
                    ) {
                        model.rememberSongForCredits(song)
                        dismiss()
                        openPage(songCreditsRoute(song))
                    }
                } else {
                    SheetActionRow(MiuixIcons.Symbol.File.toImageVector(), tr("tag_editor", "标签编辑器"),
                        expressive = expressive) { dismiss(); editTags(song) }
                    SheetActionRow(MiuixIcons.Symbol.Info.toImageVector(), tr("audio_info", "音频信息"),
                        expressive = expressive) { audioInfoOpen = true }
                }
            }
            if (!song.cloud) {
                SheetActionCard(expressive) {
                    SheetActionRow(
                        icon = MiuixIcons.Symbol.Hide.toImageVector(),
                        title = tr("block_song", "屏蔽该歌曲"),
                        expressive = expressive,
                        destructive = true,
                        onClick = { blockConfirmOpen = true },
                    )
                }
            }
            SheetActionCard(expressive) {
                MochiSheetListRow(
                    title = tr("view_lyrics", "查看歌词"),
                    leading = { ui.feice.mochi.icons.MochiIonicon("reader", style = ui.feice.mochi.icons.MochiIconStyle.Filled, tint = ui.feice.mochi.theme.MochiTheme.colorScheme.onSurface) },
                    onClick = {
                        model.rememberSongForLyrics(song)
                        dismiss()
                        openPage(btm.m.auraplayer.ui.lyricReaderRoute(song))
                    },
                )
            }
        }
    }
    if (playlistMounted) SongPlaylistPicker(model, song, playlistOpen,
        dismiss = { playlistOpen = false }, onDismissFinished = { playlistMounted = false })
    if (!song.cloud) {
        AudioInfoDialog(
            song = song,
            show = show && audioInfoOpen,
            playingFormat = model.audioFormat.takeIf { model.current?.key == song.key },
            onDismissRequest = { audioInfoOpen = false },
        )
        AuraConfirmationDialog(
            show = show && blockConfirmOpen,
            title = tr("block_song_confirm_title", "屏蔽该歌曲？"),
            summary = tr(
                "block_song_confirm_summary",
                "屏蔽后，「%s」将不会在本地音乐库中显示，你可以在“设置 - 音频 - 扫描 - 已屏蔽的歌曲”中随时取消屏蔽。",
            ).format(song.title.ifBlank { tr("unknown_title", "未命名歌曲") }),
            confirmLabel = tr("block_song_confirm_action", "屏蔽"),
            destructive = true,
            onDismissRequest = { blockConfirmOpen = false },
            onConfirm = {
                blockConfirmOpen = false
                model.blockSong(song)
                dismiss()
            },
        )
    }
}

@Composable
internal fun SongPlaylistPicker(
    model: AuraViewModel,
    song: Song,
    show: Boolean,
    dismiss: () -> Unit,
    onDismissFinished: () -> Unit,
    localOnly: Boolean = false,
) {
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var createOpen by remember { mutableStateOf(false) }
    val cloud = model.cloudPlaylists.filter { it.creatorId == model.account?.userId && it.specialType != 5 }
    AuraActionSheet(
        show = show,
        title = tr("add_to_playlist", "收藏到歌单"),
        onDismissRequest = dismiss,
        onDismissFinished = onDismissFinished,
        dismissEnabled = !busy && !createOpen,
        initiallyExpanded = true,
        contentPadding = PaddingValues(top = 20.dp, bottom = 12.dp),
        spaceShortContent = true,
    ) {
        val secondary = MiuixTheme.colorScheme.onSurfaceVariantSummary
        val rowMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
        val context = androidx.compose.ui.platform.LocalContext.current
        if (!localOnly && song.cloud && song.netease) {
            if (model.account == null) Text(tr("login_required", "请先登录网易云音乐"), Modifier.padding(rowMargin), color = secondary)
            if (cloud.isNotEmpty()) SheetActionCard() {
                for (playlist in cloud) {
                    MochiSheetListRow(
                        title = playlist.name,
                        subtitle = tr("cloud_playlist", "云端歌单"),
                        enabled = !busy,
                        leading = { Artwork(playlist.artwork, Modifier.size(36.dp), cornerRadius = ListArtworkCornerRadius) },
                        leadingSize = 36.dp,
                        chevron = true,
                        onClick = {
                            busy = true
                            failed = false
                            model.addSongToCloudPlaylist(playlist, song) { success ->
                                busy = false
                                failed = !success
                                if (success) dismiss()
                            }
                        },
                    )
                }
            }
            if (model.cloudPlaylistsHasMore || model.cloudPlaylistsLoading || model.cloudPlaylistsFailed) {
                CloudPagingFooter(model.cloudPlaylistsLoading, model.cloudPlaylistsFailed, model::loadMoreCloudPlaylists)
            }
            if (model.account != null && cloud.isEmpty() && !model.cloudPlaylistsLoading) {
                Text(tr("no_playlists", "暂无可用歌单"), Modifier.padding(rowMargin), color = secondary)
            }
        } else if (!localOnly && song.isBodian) {
            // 波点歌曲可以加入账号的红心歌单和自建歌单。其他平台的歌没有波点 id，加不进去。
            if (model.bodianAccount == null) {
                Text(tr("bodian_login_required", "请先登录波点音乐"), Modifier.padding(rowMargin), color = secondary)
            } else {
                LaunchedEffect(Unit) {
                    if (model.bodianPlaylists.isEmpty() && !model.bodianLoading) model.refreshBodian()
                }
                LaunchedEffect(model.bodianPlaylists) {
                    model.bodianPlaylists.forEach { model.loadBodianPlaylistTrackIds(it) }
                }
                Text(
                    tr("bodian_playlists", "波点歌单"),
                    Modifier.padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
                    color = secondary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (model.bodianPlaylists.isNotEmpty()) SheetActionCard() {
                    for (playlist in model.bodianPlaylists) {
                        val alreadyIn = song.id in (model.bodianPlaylistTrackIds[playlist.id] ?: emptySet())
                        MochiSheetListRow(
                            title = playlist.name,
                            subtitle = if (alreadyIn) tr("already_in_playlist_tap_remove", "已在歌单中 · 点击移除")
                            else "${tr("bodian_music", "波点音乐")} · ${playlist.count} ${tr("song_count", "首歌曲")}",
                            enabled = !busy,
                            leading = { Artwork(playlist.artwork, Modifier.size(36.dp), cornerRadius = ListArtworkCornerRadius) },
                            leadingSize = 36.dp,
                            chevron = true,
                            onClick = {
                                busy = true
                                failed = false
                                if (alreadyIn) {
                                    model.removeSongsFromBodianPlaylist(playlist, listOf(song)) { success ->
                                        busy = false
                                        failed = !success
                                        if (success) {
                                            android.widget.Toast.makeText(
                                                context,
                                                tr("removed_from_named_playlist", "已从「%s」移除").format(playlist.name),
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    }
                                } else {
                                    model.addSongsToBodianPlaylist(playlist, listOf(song)) { success ->
                                        busy = false
                                        failed = !success
                                        if (success) {
                                            android.widget.Toast.makeText(
                                                context,
                                                tr("added_to_named_playlist", "已收藏到「%s」").format(playlist.name),
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                            dismiss()
                                        }
                                    }
                                }
                            },
                        )
                    }
                } else if (!model.bodianLoading) {
                    Text(tr("no_playlists", "暂无可用歌单"), Modifier.padding(rowMargin), color = secondary)
                }
            }
        } else if (!localOnly && song.cloud) {
            Text(
                tr("cloud_playlist_unsupported", "当前平台的歌曲暂不支持收藏到云端歌单，可以收藏到下方的本地歌单"),
                Modifier.padding(rowMargin),
                color = secondary,
            )
        }
        // 本地歌单对所有歌曲开放：网易云、波点的云端歌单接不了，这里是兜底，不需要先下载到本地。
        val playlistRows = model.localPlaylistRows()
        Text(
            tr("local_playlists", "本地歌单"),
            Modifier.padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 6.dp),
            color = secondary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
        SheetActionCard() {
            for ((playlist, tracks) in playlistRows) {
                MochiSheetListRow(
                    title = playlist.name,
                    subtitle = "${tr("local_playlist", "本地歌单")} · ${tracks.size} ${tr("song_count", "首歌曲")}",
                    enabled = !busy,
                    leading = { Artwork(tracks.firstOrNull()?.artwork.orEmpty(), Modifier.size(36.dp), cornerRadius = ListArtworkCornerRadius) },
                    leadingSize = 36.dp,
                    chevron = true,
                    onClick = {
                        model.addSongsToLocalPlaylist(playlist.id, listOf(song))
                        dismiss()
                    },
                )
            }
            MochiSheetListRow(
                title = tr("new_playlist", "新建歌单"),
                chevron = true,
                onClick = { createOpen = true },
            )
        }
        if (busy) Text(tr("saving", "正在保存…"), Modifier.padding(rowMargin), color = secondary)
        if (failed) Text(tr("playlist_add_failed", "添加失败，请点击歌单重试"), Modifier.padding(rowMargin), color = MiuixTheme.colorScheme.error)
    }
    PlaylistNameSheet(createOpen, name, { name = it }, onDismissRequest = { createOpen = false }) {
        model.createLocalPlaylistWithSongs(name.trim(), listOf(song))
        createOpen = false
        dismiss()
    }
}
