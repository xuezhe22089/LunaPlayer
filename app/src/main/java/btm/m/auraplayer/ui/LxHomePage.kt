package btm.m.auraplayer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.MusicCollection
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 私有音源首页。
 *
 * 私有音源只负责解析播放地址，没有推荐流也没有云端歌单，所以这一页按播放器首页的样子做：
 * 搜索入口 + 歌单展示 + 音源状态。导入、启停、优先级、测速与日志都在
 * 「设置 → 云端 → 私有音源」的完整管理页里。
 */
@Composable
internal fun LxHomePage(
    model: AuraViewModel,
    padding: PaddingValues,
    immersiveTopPadding: Dp,
    onSearch: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val pageMargin = LocalAuraLayout.current.pageMargin
    val revision = model.history.revision
    val playlists = remember(revision) { model.history.playlists() }

    LazyColumn(
        pageContentModifier(),
        contentPadding = PaddingValues(
            top = immersiveTopPadding.coerceAtLeast(padding.calculateTopPadding()),
            bottom = padding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "lx_search") {
            SeamlessCard(
                Modifier.fillMaxWidth().padding(horizontal = pageMargin),
                cornerRadius = 26.dp,
                insideMargin = PaddingValues(0.dp),
            ) {
                ArrowPreference(
                    title = tr("search_audio_song", "搜索音源歌曲"),
                    summary = tr(
                        "search_audio_song_summary",
                        "在统一曲库中搜索，由私有音源解析播放",
                    ),
                    onClick = onSearch,
                )
            }
        }

        item(key = "lx_playlists_title") {
            Text(
                tr("my_playlists", "我的歌单"),
                fontWeight = FontWeight.SemiBold,
                style = MiuixTheme.textStyles.body1,
                modifier = Modifier.padding(horizontal = pageMargin + 4.dp, vertical = 4.dp),
            )
        }

        if (playlists.isEmpty()) {
            item(key = "lx_playlists_empty") {
                Text(
                    tr("lx_no_playlists", "还没有本地歌单。在歌曲的「收藏到歌单」里新建一个，歌单会出现在这里。"),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = pageMargin + 4.dp, vertical = 8.dp),
                )
            }
        }

        items(playlists.size, key = { playlists[it].id }) { index ->
            val playlist = playlists[index]
            val tracks = model.localPlaylistTracks(playlist.songKeys)
            SeamlessCard(
                Modifier.fillMaxWidth().padding(horizontal = pageMargin),
                cornerRadius = 26.dp,
                insideMargin = PaddingValues(0.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth()
                        .clickable {
                            model.openCollection(MusicCollection("playlist:${playlist.id}", playlist.name, "", tracks))
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Artwork(
                        tracks.firstOrNull()?.artwork.orEmpty(),
                        Modifier.size(52.dp),
                        cornerRadius = ListArtworkCornerRadius,
                    )
                    Column(Modifier.weight(1f).padding(start = 14.dp)) {
                        Text(playlist.name, fontWeight = FontWeight.SemiBold)
                        Text(
                            "${tracks.size} ${tr("song_count", "首歌曲")}",
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        )
                    }
                }
            }
        }

        item(key = "lx_manage") {
            SeamlessCard(
                Modifier.fillMaxWidth().padding(horizontal = pageMargin),
                cornerRadius = 26.dp,
                insideMargin = PaddingValues(0.dp),
            ) {
                ArrowPreference(
                    title = tr("manage_audio_sources", "管理音源"),
                    summary = tr(
                        "manage_audio_sources_summary",
                        "导入、启停、优先级、测速与脚本运行日志",
                    ),
                    onClick = onOpenSettings,
                )
            }
        }
    }
}
