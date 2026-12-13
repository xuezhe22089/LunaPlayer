package btm.m.auraplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.data.HyperIslandLyricsProvider
import btm.m.auraplayer.lyrics.LyricReaderBackgroundColorMode
import btm.m.auraplayer.lyrics.LyricReaderBackgroundStyle
import btm.m.auraplayer.lyrics.LyricReaderPreferences
import btm.m.auraplayer.playback.LyricCopyMode
import btm.m.auraplayer.playback.PlaybackPreferences
import btm.m.auraplayer.playback.PlaybackService

@Composable
fun LyricsSettingsPage(
    padding: PaddingValues,
    open: (String) -> Unit = {},
    readerPreferences: LyricReaderPreferences,
) {
    val context = LocalContext.current
    val app = context.applicationContext as AuraApplication
    val store = app.nowPlaying
    val floatingStore = app.floatingLyrics
    val floatingController = app.floatingLyricsController
    val islandStore = app.hyperIslandLyrics
    val llmState by app.llmTranslation.state.collectAsState()
    val libraryEntries by app.lyricLibrary.entriesState.collectAsState()
    val state by store.state.collectAsState()
    val floatingConfig by floatingStore.state.collectAsState()
    val islandConfig by islandStore.state.collectAsState()
    val playbackPreferences = remember(app) { PlaybackPreferences(app) }
    var bluetoothLyricsEnabled by remember(playbackPreferences) {
        mutableStateOf(playbackPreferences.bluetoothLyricsEnabled)
    }
    var readerBackground by remember(readerPreferences) { mutableStateOf(readerPreferences.backgroundStyle) }
    var readerBackgroundColorMode by remember(readerPreferences) { mutableStateOf(readerPreferences.backgroundColorMode) }
    var readerBackgroundColor by remember(readerPreferences) { mutableIntStateOf(readerPreferences.backgroundColor) }
    var readerUsesOklab by remember(readerPreferences) { mutableStateOf(readerPreferences.useOklabCoverColor) }
    var canDrawFloatingLyrics by remember { mutableStateOf(FloatingLyricsBrandAdapter.canDrawOverlays(context)) }
    var pendingFloatingLyricsEnable by remember { mutableStateOf(false) }
    var showFloatingLyricsPermDialog by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        val granted = FloatingLyricsBrandAdapter.canDrawOverlays(context)
        canDrawFloatingLyrics = granted
        if (pendingFloatingLyricsEnable && granted) {
            pendingFloatingLyricsEnable = false
            floatingStore.update { it.copy(enabled = true, locked = false) }
        } else if (!granted && floatingConfig.enabled) {
            floatingStore.update { it.copy(enabled = false, locked = false) }
        }
        floatingController.onOverlayPermissionMayHaveChanged()
        onPauseOrDispose {}
    }

    val listState = rememberLazyListState()
    HandleSettingsHighlightScroll(listState) { targetId ->
        when (targetId) {
            "prefer_lyric_library", "lyric_library", "prefer_embedded_lyrics", "lyric_reader_background_style" -> 0
            "llm_translation", "lyric_copy_mode" -> 1
            "floating_lyrics", "bluetooth_lyrics", "island_lyrics" -> 2
            else -> null
        }
    }

    LazyColumn(
        pageContentModifier(),
        state = listState,
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "lyrics_source_library") {
            Group(tr("lyrics_group_source_library", "来源与歌词库")) {
                SettingsHighlightItem("prefer_lyric_library") {
                    SwitchPreference(
                        title = tr("prefer_lyric_library", "优先使用歌词库内歌词"),
                        summary = tr(
                            "prefer_lyric_library_summary",
                            "开启后，歌词库匹配到歌曲时优先使用歌词库内的歌词，覆盖内置与网络歌词",
                        ),
                        checked = state.preferLyricLibrary,
                    ) { enabled ->
                        store.update { it.copy(preferLyricLibrary = enabled) }
                        app.lyricsRepository.clear()
                    }
                }
                SettingsHighlightItem("lyric_library") {
                    Preference(
                        title = tr("lyric_library", "歌词库"),
                        summary = if (libraryEntries.isNotEmpty()) {
                            tr("lyric_library_count_summary", "已管理 %d 首本地歌词").format(libraryEntries.size)
                        } else {
                            tr("lyric_library_empty_summary", "导入与管理本地 LRC / TTML 歌词文件，支持批量导出")
                        },
                    ) { open("lyric_library") }
                }
                SettingsHighlightItem("prefer_embedded_lyrics") {
                    SwitchPreference(
                        title = tr("player_prefer_embedded_lyrics", "优先显示音频内置歌词"),
                        summary = tr(
                            "player_prefer_embedded_lyrics_summary",
                            "本地歌曲包含内置歌词时优先显示，关闭后将优先匹配网络歌词",
                        ),
                        checked = state.preferEmbeddedLyrics,
                    ) { enabled ->
                        store.update { it.copy(preferEmbeddedLyrics = enabled) }
                        app.lyricsRepository.clear()
                    }
                }
                SettingsHighlightItem("lyric_reader_background_style") {
                    GlassDropdownPreference(
                        title = tr("lyric_reader_background_style", "查看歌词界面背景样式"),
                        items = LyricReaderBackgroundStyle.entries.map { style ->
                            when (style) {
                                LyricReaderBackgroundStyle.DEFAULT -> tr("default", "默认")
                                LyricReaderBackgroundStyle.AURORA -> tr("player_theme_aurora", "流光")
                                LyricReaderBackgroundStyle.BLUR -> tr("player_theme_blur", "模糊")
                                LyricReaderBackgroundStyle.AURORA_BLUR -> tr("player_theme_aurora_blur", "流光模糊")
                                LyricReaderBackgroundStyle.COLOR -> tr("player_theme_color", "颜色")
                            }
                        },
                        selectedIndex = readerBackground.ordinal,
                        backdrop = LocalToolbarBackdrop.current,
                    ) { index ->
                        readerBackground = LyricReaderBackgroundStyle.entries[index]
                        readerPreferences.backgroundStyle = readerBackground
                    }
                }
                if (readerBackground == LyricReaderBackgroundStyle.COLOR) {
                    GlassDropdownPreference(
                        title = tr("lyric_reader_background_color", "查看歌词界面背景颜色"),
                        items = listOf(tr("default", "默认"), tr("follow_cover", "跟随封面"), tr("custom", "自定义")),
                        selectedIndex = readerBackgroundColorMode.ordinal,
                        backdrop = LocalToolbarBackdrop.current,
                    ) { index ->
                        readerBackgroundColorMode = LyricReaderBackgroundColorMode.entries[index]
                        readerPreferences.backgroundColorMode = readerBackgroundColorMode
                    }
                    if (readerBackgroundColorMode == LyricReaderBackgroundColorMode.FOLLOW_COVER) {
                        val useOklab = readerUsesOklab ?: app.settings.value.isOklabColor
                        GlassDropdownPreference(
                            title = tr("color_extraction_mode", "取色模式"),
                            items = listOf(
                                tr("color_extraction_oklab", "Oklab 颜色"),
                                tr("color_extraction_monet", "Monet 颜色"),
                            ),
                            selectedIndex = if (useOklab) 0 else 1,
                            backdrop = LocalToolbarBackdrop.current,
                        ) { index ->
                            val selectedOklab = index == 0
                            readerPreferences.useOklabCoverColor = selectedOklab
                            readerUsesOklab = selectedOklab
                        }
                    }
                    if (readerBackgroundColorMode == LyricReaderBackgroundColorMode.CUSTOM) {
                        ThemeSeedColorPreference(
                            title = tr("choose_color", "选择颜色"),
                            color = readerBackgroundColor,
                            onPreviewColor = {},
                            onDismissPreview = {},
                        ) { color ->
                            readerPreferences.backgroundColor = color
                            readerBackgroundColor = color
                        }
                    }
                }
            }
        }
        item(key = "lyrics_translation_interaction") {
            Group(tr("lyrics_group_translation_interaction", "翻译与交互")) {
                SettingsHighlightItem("llm_translation") {
                    Preference(
                        title = tr("llm_translation", "大模型翻译"),
                        summary = if (llmState.enabled) {
                            llmState.activeModel().ifBlank {
                                tr("llm_translation_enabled_summary", "使用兼容大模型智能翻译歌词")
                            }
                        } else {
                            null
                        },
                    ) { open("llm_translation") }
                }
                SettingsHighlightItem("lyric_copy_mode") {
                    GlassDropdownPreference(
                        title = tr("player_lyric_copy_mode", "歌词复制方式"),
                        items = lyricCopyModeLabels(),
                        selectedIndex = state.lyricCopyMode.ordinal,
                        backdrop = LocalToolbarBackdrop.current,
                    ) { index ->
                        store.update { it.copy(lyricCopyMode = LyricCopyMode.entries[index]) }
                    }
                }
            }
        }
        item(key = "lyrics_external_display") {
            Group(tr("lyrics_group_external_lyrics", "桌面与系统歌词")) {
                SettingsHighlightItem("floating_lyrics") {
                    SwitchPreference(
                        title = tr("floating_lyrics_title", "悬浮歌词"),
                        summary = when {
                            !canDrawFloatingLyrics -> tr(
                                "floating_lyrics_perm_needed_summary",
                                "需要授予悬浮窗权限，开启后可在应用外浮窗同步显示歌词并在系统媒体控件中快捷开关",
                            )
                            floatingConfig.enabled && floatingConfig.locked -> tr(
                                "floating_lyrics_locked_summary",
                                "已开启（当前已锁定防误触，可在通知栏或设置中解锁）",
                            )
                            floatingConfig.enabled -> tr(
                                "floating_lyrics_enabled_summary",
                                "已开启，轻触悬浮歌词可展开控制条并拖动调整位置",
                            )
                            else -> tr(
                                "floating_lyrics_disabled_summary",
                                "在应用外通过悬浮窗同步显示歌词，并联动系统媒体控件「词」按钮",
                            )
                        },
                        checked = floatingConfig.enabled && canDrawFloatingLyrics,
                    ) { checked ->
                        if (!checked) {
                            pendingFloatingLyricsEnable = false
                            floatingStore.update { it.copy(enabled = false, locked = false) }
                        } else if (FloatingLyricsBrandAdapter.canDrawOverlays(context)) {
                            canDrawFloatingLyrics = true
                            floatingStore.update { it.copy(enabled = true) }
                        } else {
                            showFloatingLyricsPermDialog = true
                        }
                    }
                }
                SettingsHighlightItem("bluetooth_lyrics") {
                    SwitchPreference(
                        title = tr("bluetooth_lyrics", "蓝牙歌词"),
                        summary = tr("bluetooth_lyrics_summary", "在支持的蓝牙车机或音响上，通过歌曲标题栏同步显示当前歌词"),
                        checked = bluetoothLyricsEnabled,
                    ) { enabled ->
                        playbackPreferences.bluetoothLyricsEnabled = enabled
                        bluetoothLyricsEnabled = enabled
                        PlaybackService.activeInstance?.refreshBluetoothLyrics()
                    }
                }
                BlurAnimatedVisibility(
                    visible = floatingConfig.enabled && canDrawFloatingLyrics,
                    label = "lyrics-floating-lyrics-customize",
                ) {
                    Preference(
                        title = tr("floating_lyrics_customize", "悬浮歌词外观与适配"),
                        summary = tr(
                            "floating_lyrics_customize_summary",
                            "样式、双行显示、逐字动画、字号颜色、锁定与主流机型权限适配",
                        ),
                    ) { open("floating_lyrics") }
                }
                SettingsHighlightItem("island_lyrics") {
                    Preference(
                        title = islandLyricsTitle(),
                        summary = when (islandConfig.effectiveProvider) {
                            HyperIslandLyricsProvider.LIVE_UPDATE -> liveUpdateLyricsSummary()
                            HyperIslandLyricsProvider.HYPERLYRICS_ENHANCED -> tr(
                                "island_lyrics_provider_hyperlyrics_enhanced",
                                "HyperLyrics Enhanced 兼容实现",
                            )
                            HyperIslandLyricsProvider.AURA_PLAYER -> if (islandConfig.enabled) {
                                tr(
                                    "island_lyrics_entry_enabled_summary",
                                    "已开启，点击配置摘要态图标、展开样式与 Shizuku 限制绕过",
                                )
                            } else {
                                tr(
                                    "island_lyrics_entry_summary",
                                    "在小米超级岛同步显示实时歌词，支持摘要态图标、展开卡片与可选 Shizuku 绕过",
                                )
                            }
                        },
                    ) { open("island_lyrics") }
                }
            }
        }
    }

    FloatingLyricsOverlayPermissionDialog(
        show = showFloatingLyricsPermDialog,
        onDismiss = { showFloatingLyricsPermDialog = false },
        onGrantClick = {
            showFloatingLyricsPermDialog = false
            pendingFloatingLyricsEnable = true
            FloatingLyricsBrandAdapter.openOverlayPermissionSettings(context)
        },
    )
}
