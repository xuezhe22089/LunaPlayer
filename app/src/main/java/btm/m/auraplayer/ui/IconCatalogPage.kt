// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.R
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.*
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.icons.MochiIconStyle
import ui.feice.mochi.icons.MochiIonicon

private val catalogIonicons = listOf(
    "arrow-up-circle", "cloud", "color-palette", "copy", "disc",
    "ellipsis-horizontal-circle", "information-circle", "journal", "musical-notes",
    "people-circle", "phone-portrait", "play-circle", "search-circle", "text", "volume-medium", "wallet",
)

private val catalogPlayerIcons = listOf(
    R.drawable.ic_player_check, R.drawable.ic_player_cube, R.drawable.ic_player_favorite,
    R.drawable.ic_player_favorite_on, R.drawable.ic_player_forward, R.drawable.ic_player_heartbeat,
    R.drawable.ic_player_lyrics, R.drawable.ic_player_lyrics_on, R.drawable.ic_player_more,
    R.drawable.ic_player_next, R.drawable.ic_player_pause, R.drawable.ic_player_play,
    R.drawable.ic_player_previous, R.drawable.ic_player_queue, R.drawable.ic_player_queue_on,
    R.drawable.ic_player_reorder, R.drawable.ic_player_repeat, R.drawable.ic_player_repeat_one,
    R.drawable.ic_player_rewind, R.drawable.ic_player_roaming, R.drawable.ic_player_shuffle,
    R.drawable.ic_player_translate, R.drawable.ic_player_volume_full, R.drawable.ic_player_volume_muted,
)

private val catalogSymbols by lazy {
    with(MiuixIcons.Symbol) {
        listOf(
            Audio, Camera1, ChevronBackward, CloudFill, Financial, Info, MyDevice, RearScreen,
            Search, SharedMembers, Sidebar, SoundWave, Theme, Update, WeatherForecastPlay, Widget,
        ).map { it.toImageVector() }
    }
}

private enum class CatalogSource { MOCHI, MIUIX, PLAYER }

private data class IconSample(
    val name: String,
    val source: CatalogSource,
    val icon: @Composable () -> Unit,
)

@Composable
internal fun IconCatalogPage(padding: PaddingValues, query: String) {
    val resources = LocalContext.current.resources
    val sources = listOf("Mochi Icons", "MIUIX", tr("icon_catalog_player", "播放器"))
    val samples = remember(resources) {
        buildList {
            for (name in catalogIonicons) {
                add(IconSample(name, CatalogSource.MOCHI) {
                    MochiIonicon(name, style = MochiIconStyle.Filled, size = 32.dp, tint = MiuixTheme.colorScheme.onSurface)
                })
            }
            for (icon in catalogSymbols) {
                add(IconSample(icon.name, CatalogSource.MIUIX) {
                    Icon(icon, null, Modifier.size(32.dp), tint = MiuixTheme.colorScheme.onSurface)
                })
            }
            for (drawable in catalogPlayerIcons) {
                val name = resources.getResourceEntryName(drawable)
                add(IconSample(name, CatalogSource.PLAYER) {
                    Icon(painterResource(drawable), null, Modifier.size(32.dp), tint = MiuixTheme.colorScheme.onSurface)
                })
            }
        }
    }
    var sourceIndex by rememberSaveable { mutableIntStateOf(0) }
    val state = rememberLazyListState()
    LaunchedEffect(query, sourceIndex) { state.scrollToItem(0) }
    val results = remember(samples, query, sourceIndex, sources) {
        val tokens = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        samples.filter { entry ->
            (sourceIndex == 0 || entry.source.ordinal == sourceIndex - 1) &&
                tokens.all { token ->
                    entry.name.contains(token, ignoreCase = true) ||
                        sources[entry.source.ordinal].contains(token, ignoreCase = true)
                }
        }
    }

    val direction = LocalLayoutDirection.current
    BoxWithConstraints(pageContentModifier().imePadding()) {
        val contentWidth = maxWidth - padding.calculateStartPadding(direction) - padding.calculateEndPadding(direction)
        val columns = ((contentWidth + 8.dp) / 108.dp).toInt().coerceIn(1, 8)
        val rows = remember(results, columns) { results.chunked(columns) }
        LazyColumn(state = state, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("source") {
                SeamlessCard(Modifier.fillMaxWidth(), insideMargin = PaddingValues(0.dp)) {
                    GlassDropdownPreference(
                        title = tr("icon_catalog_source", "图标来源"),
                        items = listOf(tr("all", "全部")) + sources,
                        selectedIndex = sourceIndex,
                        backdrop = LocalToolbarBackdrop.current,
                    ) { sourceIndex = it }
                }
            }
            if (rows.isEmpty()) item("empty") {
                Text(tr("icon_catalog_empty", "没有匹配的图标"), Modifier.padding(16.dp))
            }
            items(rows) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { entry ->
                        SeamlessCard(Modifier.weight(1f), cornerRadius = 16.dp, insideMargin = PaddingValues(0.dp)) {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                entry.icon()
                                Text(
                                    entry.name,
                                    style = MiuixTheme.textStyles.body2,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
