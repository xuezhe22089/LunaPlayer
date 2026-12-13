package btm.m.auraplayer.ui

import androidx.compose.runtime.Composable
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.SongSort
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ConvertFile
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.SelectAll
import top.yukonga.miuix.kmp.icon.symbol.Sort1
import top.yukonga.miuix.kmp.symbol.toImageVector

internal fun songSortLabel(sort: SongSort): String = when (sort) {
    SongSort.DEFAULT -> tr("sort_default", "默认")
    SongSort.TITLE_ASC -> tr("sort_az", "名称 A–Z")
    SongSort.TITLE_DESC -> tr("sort_za", "名称 Z–A")
    SongSort.ARTIST -> tr("sort_artist", "艺术家")
    SongSort.ALBUM -> tr("sort_album", "专辑")
    SongSort.YEAR -> tr("sort_year", "年份")
    SongSort.DATE_ADDED -> tr("sort_added", "添加日期")
    SongSort.DATE_MODIFIED -> tr("sort_modified", "修改日期")
    SongSort.COMPOSER -> tr("sort_composer", "作曲家")
    SongSort.ALBUM_ARTIST -> tr("sort_album_artist", "专辑艺术家")
    SongSort.DURATION -> tr("sort_duration", "时长")
}

@Composable
internal fun SongsToolbarMenu(
    model: AuraViewModel,
    companion: ToolbarAction?,
    onEnterMultiSelect: () -> Unit,
) {
    SongSortToolbarMenu(
        actions = listOf(
            ToolbarMenuItem(tr("refresh", "刷新"), MiuixIcons.Symbol.Refresh.toImageVector(), onClick = model::refreshLibrary),
            ToolbarMenuItem(tr("shuffle", "随机播放"), MiuixIcons.Symbol.ConvertFile.toImageVector()) {
                val songs = model.sortedSongs
                if (songs.isNotEmpty()) model.play(songs, shuffle = true)
            },
            ToolbarMenuItem(tr("multi_select", "多选"), MiuixIcons.Symbol.SelectAll.toImageVector(), onClick = onEnterMultiSelect),
        ),
        sortOrder = model.songSort.order,
        onSelectSort = model::sortSongs,
        companion = companion,
    )
}

@Composable
internal fun SongSortToolbarMenu(
    actions: List<ToolbarMenuItem>,
    sortOrder: SongSort,
    onSelectSort: (SongSort) -> Unit,
    companion: ToolbarAction?,
) {
    MochiToolbarMenu(
        actions = actions,
        companion = companion,
        selections = listOf(ToolbarMenuSelection(
            label = tr("sort", "排序"),
            icon = MiuixIcons.Symbol.Sort1.toImageVector(),
            options = SongSort.entries.map { sort ->
                ToolbarMenuItem(songSortLabel(sort)) { onSelectSort(sort) }
            },
            selectedIndex = SongSort.entries.indexOf(sortOrder),
        )),
    )
}
