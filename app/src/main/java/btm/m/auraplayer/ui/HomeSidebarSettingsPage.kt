// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.ArchivePeriod
import btm.m.auraplayer.data.HOME_SIDEBAR_BLUR_OFFSET_RANGE
import btm.m.auraplayer.data.HOME_SIDEBAR_CORNER_DP_RANGE
import btm.m.auraplayer.data.HOME_SIDEBAR_TOP_ALBUM_LIMITS
import btm.m.auraplayer.data.HOME_SIDEBAR_TOP_SONG_LIMITS
import btm.m.auraplayer.data.HOME_SIDEBAR_WIDTH_PERCENT_RANGE
import btm.m.auraplayer.data.HomeSidebarConfig
import btm.m.auraplayer.data.ListeningSource
import btm.m.auraplayer.data.SidebarSwipeGesture
import kotlin.math.roundToInt

internal fun listeningSourceLabel(source: ListeningSource): String = when (source) {
    ListeningSource.LOCAL -> tr("local", "本地")
    ListeningSource.NETEASE -> tr("netease", "网易云音乐")
    ListeningSource.QQ -> tr("qq_music", "QQ音乐")
}

internal fun listeningSourceShortLabel(source: ListeningSource): String = when (source) {
    ListeningSource.LOCAL -> tr("local", "本地")
    ListeningSource.NETEASE -> tr("sidebar_source_netease_short", "网易云")
    ListeningSource.QQ -> tr("sidebar_source_qq_short", "QQ音乐")
}

internal fun formatListeningSourcesSummary(
    sources: Set<ListeningSource>,
    cloudDisabled: Boolean,
): String {
    val effective = if (cloudDisabled) {
        setOf(ListeningSource.LOCAL)
    } else {
        sources.ifEmpty { setOf(ListeningSource.LOCAL) }
    }
    val ordered = ListeningSource.entries.filter { it in effective }
    return ordered.joinToString(" + ") { listeningSourceShortLabel(it) }
}

internal fun archivePeriodLabel(period: ArchivePeriod): String = when (period) {
    ArchivePeriod.DAY -> tr("report_day", "日")
    ArchivePeriod.WEEK -> tr("report_week", "周")
    ArchivePeriod.MONTH -> tr("report_month", "月")
    ArchivePeriod.ALL -> tr("sidebar_period_all", "全部")
}

internal fun toggleListeningSource(
    current: Set<ListeningSource>,
    target: ListeningSource,
    cloudDisabled: Boolean,
): Set<ListeningSource> {
    if (cloudDisabled) return setOf(ListeningSource.LOCAL)
    val base = current.ifEmpty { setOf(ListeningSource.LOCAL) }
    return if (target in base) {
        val next = base - target
        next.ifEmpty { base }
    } else {
        base + target
    }
}

@Composable
internal fun HomeSidebarSettingsPage(model: AuraViewModel, padding: PaddingValues) {
    val settings = model.settings.value
    val sidebar = settings.homeSidebar
    val cloudDisabled = settings.cloudDisabled
    val backdrop = LocalToolbarBackdrop.current

    fun updateSidebar(transform: (HomeSidebarConfig) -> HomeSidebarConfig) {
        model.updateSettings { it.copy(homeSidebar = transform(it.homeSidebar).normalized()) }
    }

    LazyColumn(
        pageContentModifier(),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "general") {
            Group(tr("sidebar_settings_general", "常规")) {
                SwitchPreference(
                    title = tr("sidebar_enable", "启用首页听歌档案侧边栏"),
                    summary = tr("sidebar_enable_summary", "在首页右侧滑出个人听歌档案抽屉，汇总听歌时长、热力图与常听排行"),
                    checked = sidebar.enabled,
                    onCheckedChange = { checked -> updateSidebar { it.copy(enabled = checked) } },
                )
                BlurAnimatedVisibility(visible = sidebar.enabled, label = "sidebar-general-options") {
                    androidx.compose.foundation.layout.Column {
                        val gestureOptions = SidebarSwipeGesture.entries
                        val gestureLabels = listOf(
                            tr("sidebar_swipe_disabled", "禁用"),
                            tr("sidebar_swipe_left", "左滑"),
                            tr("sidebar_swipe_right", "右滑"),
                            tr("sidebar_swipe_both", "左右滑动均可"),
                        )
                        GlassDropdownPreference(
                            title = tr("sidebar_swipe_gesture", "首页手势呼出侧边栏"),
                            items = gestureLabels,
                            selectedIndex = gestureOptions.indexOf(sidebar.swipeGesture).coerceAtLeast(0),
                            backdrop = backdrop,
                        ) { index ->
                            updateSidebar { it.copy(swipeGesture = gestureOptions[index]) }
                        }
                        SwitchPreference(
                            title = tr("sidebar_header_button", "显示首页顶栏入口"),
                            summary = tr("sidebar_header_button_summary", "在首页顶部导航栏左侧显示侧边栏快捷按钮"),
                            checked = sidebar.showHeaderButton,
                            onCheckedChange = { checked -> updateSidebar { it.copy(showHeaderButton = checked) } },
                        )
                        SliderPreference(
                            title = tr("sidebar_width", "侧边栏宽度"),
                            value = sidebar.widthPercent.toFloat(),
                            range = HOME_SIDEBAR_WIDTH_PERCENT_RANGE.first.toFloat()..HOME_SIDEBAR_WIDTH_PERCENT_RANGE.last.toFloat(),
                            valueText = "${sidebar.widthPercent}%",
                            steps = HOME_SIDEBAR_WIDTH_PERCENT_RANGE.last - HOME_SIDEBAR_WIDTH_PERCENT_RANGE.first - 1,
                            defaultValue = 86f,
                        ) { value ->
                            updateSidebar { it.copy(widthPercent = value.roundToInt()) }
                        }
                        SwitchPreference(
                            title = tr("sidebar_follow_screen_corner", "跟随屏幕圆角"),
                            summary = tr("sidebar_follow_screen_corner_summary", "自动贴合设备屏幕物理圆角半径"),
                            checked = sidebar.followScreenCorner,
                            onCheckedChange = { checked -> updateSidebar { it.copy(followScreenCorner = checked) } },
                        )
                        BlurAnimatedVisibility(visible = !sidebar.followScreenCorner, label = "sidebar-corner-slider") {
                            SliderPreference(
                                title = tr("sidebar_corner_radius", "侧边栏圆角"),
                                value = sidebar.cornerRadiusDp.toFloat(),
                                range = HOME_SIDEBAR_CORNER_DP_RANGE.first.toFloat()..HOME_SIDEBAR_CORNER_DP_RANGE.last.toFloat(),
                                valueText = "${sidebar.cornerRadiusDp} dp",
                                steps = HOME_SIDEBAR_CORNER_DP_RANGE.last - HOME_SIDEBAR_CORNER_DP_RANGE.first - 1,
                                defaultValue = 28f,
                            ) { value ->
                                updateSidebar { it.copy(cornerRadiusDp = value.roundToInt()) }
                            }
                        }
                        SwitchPreference(
                            title = tr("sidebar_show_border", "显示边框"),
                            summary = tr("sidebar_show_border_summary", "为侧边栏边缘显示柔和玻璃描边"),
                            checked = sidebar.showBorder,
                            onCheckedChange = { checked -> updateSidebar { it.copy(showBorder = checked) } },
                        )
                        SliderPreference(
                            title = tr("sidebar_glass_blur", "侧边栏背景模糊"),
                            value = sidebar.sidebarBlurOffset.toFloat(),
                            range = HOME_SIDEBAR_BLUR_OFFSET_RANGE.first.toFloat()..HOME_SIDEBAR_BLUR_OFFSET_RANGE.last.toFloat(),
                            valueText = if (sidebar.sidebarBlurOffset > 0) "+${sidebar.sidebarBlurOffset}" else "${sidebar.sidebarBlurOffset}",
                            steps = HOME_SIDEBAR_BLUR_OFFSET_RANGE.last - HOME_SIDEBAR_BLUR_OFFSET_RANGE.first - 1,
                            defaultValue = 0f,
                            centerValue = 0f,
                        ) { value ->
                            updateSidebar { it.copy(sidebarBlurOffset = value.roundToInt()) }
                        }
                        SwitchPreference(
                            title = tr("sidebar_backdrop_blur", "全屏背景模糊"),
                            summary = tr("sidebar_backdrop_blur_summary", "展开侧边栏时柔和模糊背后的首页内容"),
                            checked = sidebar.backdropBlur,
                            onCheckedChange = { checked -> updateSidebar { it.copy(backdropBlur = checked) } },
                        )
                        BlurAnimatedVisibility(visible = sidebar.backdropBlur, label = "sidebar-fullscreen-blur-slider") {
                            SliderPreference(
                                title = tr("sidebar_fullscreen_blur_offset", "全屏模糊强度"),
                                value = sidebar.fullScreenBlurOffset.toFloat(),
                                range = HOME_SIDEBAR_BLUR_OFFSET_RANGE.first.toFloat()..HOME_SIDEBAR_BLUR_OFFSET_RANGE.last.toFloat(),
                                valueText = if (sidebar.fullScreenBlurOffset > 0) "+${sidebar.fullScreenBlurOffset}" else "${sidebar.fullScreenBlurOffset}",
                                steps = HOME_SIDEBAR_BLUR_OFFSET_RANGE.last - HOME_SIDEBAR_BLUR_OFFSET_RANGE.first - 1,
                                defaultValue = 0f,
                                centerValue = 0f,
                            ) { value ->
                                updateSidebar { it.copy(fullScreenBlurOffset = value.roundToInt()) }
                            }
                        }
                    }
                }
            }
        }

        item(key = "data_defaults") {
            BlurAnimatedVisibility(visible = sidebar.enabled, label = "sidebar-data-options") {
                Group(tr("sidebar_settings_data", "数据与默认项")) {
                    val availableSources = if (cloudDisabled) {
                        listOf(ListeningSource.LOCAL)
                    } else {
                        ListeningSource.entries
                    }
                    val activeSources = if (cloudDisabled) {
                        setOf(ListeningSource.LOCAL)
                    } else {
                        sidebar.sources.ifEmpty { setOf(ListeningSource.LOCAL) }
                    }
                    val selectedIndices = availableSources.mapIndexedNotNull { idx, src ->
                        idx.takeIf { src in activeSources }
                    }.toSet()
                    GlassMultiSelectDropdownPreference(
                        title = tr("sidebar_default_sources", "统计数据来源"),
                        items = availableSources.map { listeningSourceLabel(it) },
                        selectedIndices = selectedIndices,
                        summaryText = formatListeningSourcesSummary(activeSources, cloudDisabled),
                        enabled = !cloudDisabled,
                        backdrop = backdrop,
                    ) { index ->
                        val target = availableSources.getOrNull(index) ?: return@GlassMultiSelectDropdownPreference
                        updateSidebar {
                            it.copy(sources = toggleListeningSource(it.sources, target, cloudDisabled))
                        }
                    }

                    val periods = ArchivePeriod.entries
                    GlassDropdownPreference(
                        title = tr("sidebar_default_period", "默认统计周期"),
                        items = periods.map { archivePeriodLabel(it) },
                        selectedIndex = periods.indexOf(sidebar.defaultPeriod).coerceAtLeast(0),
                        backdrop = backdrop,
                    ) { index ->
                        updateSidebar { it.copy(defaultPeriod = periods[index]) }
                    }
                }
            }
        }

        item(key = "modules") {
            BlurAnimatedVisibility(visible = sidebar.enabled, label = "sidebar-module-options") {
                Group(tr("sidebar_settings_modules", "显示模块")) {
                    SwitchPreference(
                        title = tr("sidebar_module_duration", "听歌时长概览"),
                        summary = tr("sidebar_module_duration_summary", "展示总时长、播放次数、收听曲目与常听时段"),
                        checked = sidebar.showDurationCard,
                        onCheckedChange = { checked -> updateSidebar { it.copy(showDurationCard = checked) } },
                    )
                    SwitchPreference(
                        title = tr("sidebar_module_heatmap", "听歌热力图"),
                        summary = tr("sidebar_module_heatmap_summary", "展示近 30 天每日聆听活跃度分布"),
                        checked = sidebar.showHeatmap,
                        onCheckedChange = { checked -> updateSidebar { it.copy(showHeatmap = checked) } },
                    )
                    SwitchPreference(
                        title = tr("sidebar_module_top_songs", "常听单曲"),
                        checked = sidebar.showTopSongs,
                        onCheckedChange = { checked -> updateSidebar { it.copy(showTopSongs = checked) } },
                    )
                    BlurAnimatedVisibility(visible = sidebar.showTopSongs, label = "sidebar-top-songs-limit") {
                        GlassDropdownPreference(
                            title = tr("sidebar_top_songs_limit", "常听单曲显示数量"),
                            items = HOME_SIDEBAR_TOP_SONG_LIMITS.map { "TOP $it" },
                            selectedIndex = HOME_SIDEBAR_TOP_SONG_LIMITS.indexOf(sidebar.topSongsLimit).coerceAtLeast(0),
                            backdrop = backdrop,
                        ) { index ->
                            updateSidebar { it.copy(topSongsLimit = HOME_SIDEBAR_TOP_SONG_LIMITS[index]) }
                        }
                    }
                    SwitchPreference(
                        title = tr("sidebar_module_top_albums", "常听专辑"),
                        checked = sidebar.showTopAlbums,
                        onCheckedChange = { checked -> updateSidebar { it.copy(showTopAlbums = checked) } },
                    )
                    BlurAnimatedVisibility(visible = sidebar.showTopAlbums, label = "sidebar-top-albums-limit") {
                        GlassDropdownPreference(
                            title = tr("sidebar_top_albums_limit", "常听专辑显示数量"),
                            items = HOME_SIDEBAR_TOP_ALBUM_LIMITS.map { tr("sidebar_album_count_option", "%d 张").format(it) },
                            selectedIndex = HOME_SIDEBAR_TOP_ALBUM_LIMITS.indexOf(sidebar.topAlbumsLimit).coerceAtLeast(0),
                            backdrop = backdrop,
                        ) { index ->
                            updateSidebar { it.copy(topAlbumsLimit = HOME_SIDEBAR_TOP_ALBUM_LIMITS[index]) }
                        }
                    }
                }
            }
        }
    }
}
