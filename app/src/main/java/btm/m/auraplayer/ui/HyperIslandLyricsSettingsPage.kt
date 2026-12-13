// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.data.DeviceProfile
import btm.m.auraplayer.data.HYPER_ISLAND_BYPASS_DURATION_DEFAULT_MS
import btm.m.auraplayer.data.HYPER_ISLAND_BYPASS_DURATION_MAX_MS
import btm.m.auraplayer.data.HYPER_ISLAND_BYPASS_DURATION_MIN_MS
import btm.m.auraplayer.data.HYPER_ISLAND_MAX_CHARS_DEFAULT
import btm.m.auraplayer.data.HYPER_ISLAND_MAX_CHARS_MAX
import btm.m.auraplayer.data.HYPER_ISLAND_MAX_CHARS_MIN
import btm.m.auraplayer.data.HYPER_ISLAND_UPDATE_INTERVAL_DEFAULT_MS
import btm.m.auraplayer.data.HYPER_ISLAND_UPDATE_INTERVAL_MAX_MS
import btm.m.auraplayer.data.HYPER_ISLAND_UPDATE_INTERVAL_MIN_MS
import btm.m.auraplayer.data.HyperIslandBypassMode
import btm.m.auraplayer.data.HyperIslandColorMode
import btm.m.auraplayer.data.HyperIslandExpandedStyle
import btm.m.auraplayer.data.HyperIslandLeftIconMode
import btm.m.auraplayer.data.HyperIslandLyricsConfig
import btm.m.auraplayer.data.HyperIslandLyricsProvider
import btm.m.auraplayer.data.HyperIslandLyricsSettings
import btm.m.auraplayer.data.HyperIslandSummaryLayout
import btm.m.auraplayer.playback.HyperIslandPostResult
import btm.m.auraplayer.playback.HyperIslandXmsfBypass
import btm.m.auraplayer.playback.LyriconProviderConnection
import btm.m.auraplayer.playback.queryHyperFocusPermission
import btm.m.auraplayer.playback.queryHyperFocusProtocolVersion
import btm.m.auraplayer.rear.RearPrivilegeState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal fun islandLyricsTitle(): String = if (DeviceProfile.isHyperOs) {
    tr("island_lyrics_title", "超级岛歌词")
} else {
    tr("island_lyrics_generic_title", "歌词岛")
}

internal fun liveUpdateLyricsSummary(): String = tr(
    "island_lyrics_live_update_summary", "通过 Android 实时通知逐句显示当前歌词",
)

@Composable
fun HyperIslandLyricsSettingsPage(padding: PaddingValues) {
    val context = LocalContext.current
    val app = context.applicationContext as AuraApplication
    val store = app.hyperIslandLyrics
    val controller = app.hyperIslandLyricsController
    val privilegeManager = app.rearPrivilege
    val config by store.state.collectAsState()
    val provider = config.effectiveProvider
    val isAuraProvider = provider == HyperIslandLyricsProvider.AURA_PLAYER
    val isLiveUpdate = provider == HyperIslandLyricsProvider.LIVE_UPDATE
    val supportsPromotion = Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA
    val previewColor by store.previewColor.collectAsState()
    val privilegeState by privilegeManager.state.collectAsState()
    val bypassActive by HyperIslandXmsfBypass.active.collectAsState()
    val lyriconConnection by app.lyriconProviderController.connection.collectAsState()
    val islandPosted by controller.islandPosted.collectAsState()
    val backdrop = LocalToolbarBackdrop.current
    val scope = rememberCoroutineScope()

    var hasNotifPerm by remember { mutableStateOf(controller.hasNotificationPermission()) }
    var canPostLiveUpdates by remember { mutableStateOf(controller.canPostLiveUpdates()) }
    var protocolVersion by remember { mutableIntStateOf(0) }
    var hasFocusPerm by remember { mutableStateOf<Boolean?>(null) }
    var shizukuBinder by remember { mutableStateOf(false) }
    var shizukuReady by remember { mutableStateOf(false) }
    var pendingEnableAfterPerm by remember { mutableStateOf(false) }
    var sendingTest by remember { mutableStateOf(false) }

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasNotifPerm = granted && controller.hasNotificationPermission()
        if (pendingEnableAfterPerm && hasNotifPerm) {
            pendingEnableAfterPerm = false
            store.update { it.copy(enabled = true) }
        } else {
            pendingEnableAfterPerm = false
        }
    }

    fun refreshEnvironment() {
        hasNotifPerm = controller.hasNotificationPermission()
        canPostLiveUpdates = controller.canPostLiveUpdates()
        controller.notifyPlaybackChanged()
        if (!isAuraProvider) return
        protocolVersion = queryHyperFocusProtocolVersion(context)
        shizukuBinder = HyperIslandXmsfBypass.hasShizukuBinder()
        shizukuReady = HyperIslandXmsfBypass.isShizukuReady()
        scope.launch {
            privilegeManager.refresh(forceRootProbe = false)
            hasFocusPerm = withContext(Dispatchers.IO) { queryHyperFocusPermission(context) }
            shizukuBinder = HyperIslandXmsfBypass.hasShizukuBinder()
            shizukuReady = HyperIslandXmsfBypass.isShizukuReady()
        }
    }

    LifecycleResumeEffect(provider) {
        refreshEnvironment()
        onPauseOrDispose {}
    }

    DisposableEffect(Unit) {
        onDispose { store.setPreviewColor(null) }
    }

    val bypassCapable = shizukuReady || privilegeState.isAuthorized

    val leftIconLabels = listOf(
        tr("island_lyrics_icon_app", "应用图标"),
        tr("island_lyrics_icon_cover", "歌曲封面"),
    )
    val providerLabels = listOf(
        tr("island_lyrics_provider_aura", "Aura Player 自有实现"),
        tr("island_lyrics_provider_hyperlyrics_enhanced", "HyperLyrics Enhanced 兼容实现"),
        tr("island_lyrics_provider_live_update", "Android 实时通知（Live Updates）"),
    )
    val summaryLayoutLabels = listOf(
        tr("island_lyrics_layout_icon_lyric", "左图标 + 右歌词"),
        tr("island_lyrics_layout_lyric_ring", "左图标歌词 + 右进度环"),
        tr("island_lyrics_layout_title_lyric", "左图标歌名 + 右歌词"),
    )
    val expandedStyleLabels = listOf(
        tr("island_lyrics_expanded_progress", "封面歌词与进度条"),
        tr("island_lyrics_expanded_actions", "图文与快捷播放按钮"),
        tr("island_lyrics_expanded_compact", "简洁图文卡片"),
    )
    val colorModeLabels = listOf(
        tr("cutout_ring_color_follow_cover", "跟随封面取色"),
        tr("cutout_ring_color_follow_theme", "跟随主题色"),
        tr("floating_lyrics_color_white", "经典纯白"),
        tr("cutout_ring_color_custom", "自定义颜色"),
    )
    val bypassModeLabels = listOf(
        tr("island_lyrics_bypass_off", "关闭（直接投放）"),
        tr("island_lyrics_bypass_standard", "标准 100ms"),
        tr("island_lyrics_bypass_aggressive", "加强 500ms"),
        tr("island_lyrics_bypass_custom", "自定义时长"),
    )

    val protocolLabel = when {
        protocolVersion >= 3 -> tr("island_lyrics_protocol_os3", "HyperOS 3 超级岛协议（v%d）").format(protocolVersion)
        protocolVersion == 2 -> tr("island_lyrics_protocol_os2", "HyperOS 2 焦点通知协议（v2）")
        protocolVersion == 1 -> tr("island_lyrics_protocol_os1", "HyperOS 1 焦点通知协议（v1）")
        else -> tr("island_lyrics_protocol_unknown", "未检测到超级岛协议标识（仍可尝试投放）")
    }
    val focusPermLabel = when (hasFocusPerm) {
        true -> tr("island_lyrics_focus_perm_on", "焦点通知权限：已开启")
        false -> tr("island_lyrics_focus_perm_off", "焦点通知权限：未授权（可尝试系统设置或下方 Shizuku 绕过）")
        null -> tr("island_lyrics_focus_perm_checking", "焦点通知权限：检测中…")
    }

    val shizukuStatusSummary = when {
        shizukuReady -> tr("island_lyrics_shizuku_ready", "Shizuku 已连接并授权，可启用 XMSF 临时断网绕过")
        privilegeState == RearPrivilegeState.ROOT -> tr("island_lyrics_root_ready", "已获得 Root 权限，可通过系统防火墙绕过限制")
        shizukuBinder -> tr("island_lyrics_shizuku_need_auth", "检测到 Shizuku 正在运行，点击申请授权")
        else -> tr("island_lyrics_shizuku_not_running", "未检测到 Shizuku（非必需，不授权也会直接尝试投放超级岛歌词）")
    }

    LazyColumn(
        pageContentModifier(),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (DeviceProfile.isHyperOs) item("island_lyrics_provider") {
            SeamlessCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 26.dp,
                insideMargin = PaddingValues(0.dp),
            ) {
                GlassDropdownPreference(
                    title = tr("island_lyrics_provider", "超级岛歌词实现"),
                    items = providerLabels,
                    selectedIndex = provider.ordinal,
                    backdrop = backdrop,
                ) { index ->
                    store.update { it.copy(provider = HyperIslandLyricsProvider.entries[index]) }
                }
            }
        }

        // Master switch stays separate from the implementation selector.
        item("island_lyrics_master") {
            SeamlessCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 26.dp,
                insideMargin = PaddingValues(0.dp),
            ) {
                SwitchPreference(
                    title = islandLyricsTitle(),
                    summary = when (provider) {
                        HyperIslandLyricsProvider.HYPERLYRICS_ENHANCED -> tr(
                            "island_lyrics_provider_hyperlyrics_enhanced_summary",
                            "当前以 Lyricon Provider 身份向 Lyricon Central 注册，向 HyperLyrics Enhanced 提供 Aura Player 歌词。",
                        )
                        HyperIslandLyricsProvider.AURA_PLAYER -> if (hasNotifPerm) {
                            tr(
                                "island_lyrics_master_summary",
                                "通过小米超级岛 / 焦点通知实时同步当前歌词，支持自定义摘要态图标与展开卡片",
                            )
                        } else {
                        tr(
                            "island_lyrics_notif_perm_needed",
                            "需要授予通知权限后才能向小米超级岛投放歌词通知",
                        )
                        }
                        HyperIslandLyricsProvider.LIVE_UPDATE -> if (hasNotifPerm) {
                            liveUpdateLyricsSummary()
                        } else {
                            tr("island_lyrics_live_update_needs_permission", "允许 Aura Player 发送通知后，歌词才会显示")
                        }
                    },
                    checked = config.enabled &&
                        (provider == HyperIslandLyricsProvider.HYPERLYRICS_ENHANCED || hasNotifPerm),
                ) { checked ->
                    if (!checked) {
                        pendingEnableAfterPerm = false
                        store.update { it.copy(enabled = false) }
                    } else if (provider == HyperIslandLyricsProvider.HYPERLYRICS_ENHANCED) {
                        store.update { it.copy(enabled = true) }
                    } else if (controller.hasNotificationPermission()) {
                        hasNotifPerm = true
                        store.update { it.copy(enabled = true) }
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        pendingEnableAfterPerm = true
                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        openNotificationSettings(context)
                    }
                }
            }
        }

        // Lyricon Provider connection state is shown only in HyperLyrics Enhanced mode.
        item("island_lyrics_status_group") {
            BlurAnimatedVisibility(
                visible = config.enabled && provider == HyperIslandLyricsProvider.HYPERLYRICS_ENHANCED,
                label = "lyricon-provider-status",
            ) {
                Group(tr("lyricon_provider_group", "HyperLyrics Enhanced / Lyricon 状态")) {
                    val connectionLabel = when (lyriconConnection) {
                        LyriconProviderConnection.DISABLED -> tr("lyricon_provider_disabled", "未启用")
                        LyriconProviderConnection.CONNECTING -> tr("lyricon_provider_connecting", "正在连接 Lyricon Central")
                        LyriconProviderConnection.CONNECTED -> tr("lyricon_provider_connected", "已注册为 Lyricon Provider")
                        LyriconProviderConnection.DISCONNECTED -> tr("lyricon_provider_disconnected", "等待 Lyricon Central，正在自动重试")
                    }
                    Preference(
                        title = tr("lyricon_provider_status", "Lyricon Provider 连接"),
                        summary = connectionLabel,
                    ) { app.lyriconProviderController.retryRegistration() }
                }
            }

            BlurAnimatedVisibility(
                visible = isAuraProvider || isLiveUpdate,
                label = "aura-island-status-and-test",
            ) {
            Group(tr("island_lyrics_group_status", "设备状态与测试")) {
                if (isAuraProvider) {
                    Preference(
                        title = tr("island_lyrics_env_title", "超级岛环境检测"),
                        summary = "$protocolLabel\n$focusPermLabel",
                    ) {
                        refreshEnvironment()
                        Toast.makeText(
                            context,
                            tr("island_lyrics_env_refreshed", "已刷新超级岛环境状态"),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                } else if (isLiveUpdate) {
                    Preference(
                        title = tr("island_lyrics_provider_live_update", "Android 实时通知（Live Updates）"),
                        summary = when {
                            !supportsPromotion -> tr("island_lyrics_live_update_legacy", "歌词显示在通知栏。状态栏歌词需要 Android 16 或更高版本")
                            !canPostLiveUpdates -> tr("island_lyrics_live_update_disabled", "歌词显示在通知栏。点击前往系统设置，允许在状态栏显示实时通知")
                            else -> tr("island_lyrics_live_update_allowed", "系统已允许实时通知。点击管理显示权限")
                        },
                    ) { openNotificationSettings(context, promotion = supportsPromotion) }
                }

                if (!hasNotifPerm) {
                    Preference(
                        title = tr("island_lyrics_notif_perm_title", "通知权限"),
                        summary = tr("island_lyrics_notif_perm_missing", "未开启应用通知权限，点击前往授予"),
                    ) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            openNotificationSettings(context)
                        }
                    }
                }

                Preference(
                    title = tr("island_lyrics_test_send", "发送测试歌词通知"),
                    summary = if (sendingTest) {
                        tr("island_lyrics_test_sending", "正在发送测试歌词通知…")
                    } else {
                        tr(
                            "island_lyrics_test_send_summary",
                            "发送一条测试通知，查看当前的歌词显示效果",
                        )
                    },
                    enabled = !sendingTest,
                ) {
                    if (!controller.hasNotificationPermission()) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            openNotificationSettings(context)
                        }
                        return@Preference
                    }
                    sendingTest = true
                    scope.launch {
                        val result = controller.sendTestIsland()
                        sendingTest = false
                        val message = when (result) {
                            HyperIslandPostResult.POSTED -> tr("island_lyrics_test_sent", "已发送测试歌词通知")
                            HyperIslandPostResult.POSTED_WITH_BYPASS -> tr("island_lyrics_test_sent_bypass", "已触发 Shizuku 绕过并投放超级岛歌词")
                            HyperIslandPostResult.NO_NOTIFICATION_PERMISSION -> tr("island_lyrics_test_no_perm", "请先授予通知权限")
                            HyperIslandPostResult.CHANNEL_DISABLED -> tr("island_lyrics_test_channel_disabled", "歌词通知渠道已关闭，请在系统通知设置中开启")
                            HyperIslandPostResult.FAILED -> tr("island_lyrics_test_failed", "投放失败，请检查通知权限与通道状态")
                        }
                        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                    }
                }

                BlurAnimatedVisibility(
                    visible = islandPosted,
                    label = "island-lyrics-dismiss-btn",
                ) {
                    Preference(
                        title = tr("island_lyrics_dismiss_now", "撤下当前歌词通知"),
                        summary = tr("island_lyrics_dismiss_now_summary", "清除当前显示的歌词通知"),
                    ) {
                        controller.dismissCurrentIsland()
                        Toast.makeText(
                            context,
                            tr("island_lyrics_dismissed", "已撤下当前歌词通知"),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
            }
        }

        // Appearance: Summary & Expanded customization
        item("island_lyrics_appearance_group") {
            BlurAnimatedVisibility(
                visible = isAuraProvider,
                label = "aura-island-appearance-settings",
            ) {
            Group(tr("island_lyrics_group_appearance", "摘要态与展开态")) {
                GlassDropdownPreference(
                    title = tr("island_lyrics_left_icon", "摘要态左侧图标"),
                    items = leftIconLabels,
                    selectedIndex = config.leftIconMode.ordinal,
                    backdrop = backdrop,
                ) { index ->
                    store.update { it.copy(leftIconMode = HyperIslandLeftIconMode.entries[index]) }
                }

                GlassDropdownPreference(
                    title = tr("island_lyrics_summary_layout", "摘要态布局"),
                    items = summaryLayoutLabels,
                    selectedIndex = config.summaryLayout.ordinal,
                    backdrop = backdrop,
                ) { index ->
                    store.update { it.copy(summaryLayout = HyperIslandSummaryLayout.entries[index]) }
                }

                SwitchPreference(
                    title = tr("island_lyrics_small_ring", "小岛显示环形播放进度"),
                    summary = tr(
                        "island_lyrics_small_ring_summary",
                        "切换至小岛形态时在图标外圈环绕显示当前歌曲播放进度",
                    ),
                    checked = config.smallIslandProgressRing,
                ) { checked ->
                    store.update { it.copy(smallIslandProgressRing = checked) }
                }

                GlassDropdownPreference(
                    title = tr("island_lyrics_expanded_style", "展开态样式"),
                    items = expandedStyleLabels,
                    selectedIndex = config.expandedStyle.ordinal,
                    backdrop = backdrop,
                ) { index ->
                    store.update { it.copy(expandedStyle = HyperIslandExpandedStyle.entries[index]) }
                }

                GlassDropdownPreference(
                    title = tr("island_lyrics_accent_color", "强调色与进度条颜色"),
                    items = colorModeLabels,
                    selectedIndex = config.colorMode.ordinal,
                    backdrop = backdrop,
                ) { index ->
                    store.setPreviewColor(null)
                    store.update { it.copy(colorMode = HyperIslandColorMode.entries[index]) }
                }

                BlurAnimatedVisibility(
                    visible = config.colorMode == HyperIslandColorMode.CUSTOM,
                    label = "island-lyrics-custom-color",
                ) {
                    ThemeSeedColorPreference(
                        title = tr("island_lyrics_custom_color", "自定义强调颜色"),
                        color = previewColor ?: config.customColor,
                        onPreviewColor = { store.setPreviewColor(it) },
                        onDismissPreview = { store.setPreviewColor(null) },
                        onColorChange = { color ->
                            store.update {
                                it.copy(
                                    colorMode = HyperIslandColorMode.CUSTOM,
                                    customColor = color,
                                )
                            }
                        },
                    )
                }

                SwitchPreference(
                    title = tr("island_lyrics_highlight_summary", "摘要态歌词使用强调色"),
                    summary = tr(
                        "island_lyrics_highlight_summary_desc",
                        "为大岛摘要态歌词文案应用当前强调色，关闭则保持系统默认高对比白色",
                    ),
                    checked = config.highlightSummaryText,
                ) { checked ->
                    store.update { it.copy(highlightSummaryText = checked) }
                }

                SliderPreference(
                    title = tr("island_lyrics_max_chars", "摘要态最大字数"),
                    value = config.maxSummaryChars.toFloat(),
                    range = HYPER_ISLAND_MAX_CHARS_MIN.toFloat()..HYPER_ISLAND_MAX_CHARS_MAX.toFloat(),
                    valueText = tr("island_lyrics_chars_unit", "%d 字").format(config.maxSummaryChars),
                    steps = HYPER_ISLAND_MAX_CHARS_MAX - HYPER_ISLAND_MAX_CHARS_MIN - 1,
                    defaultValue = HYPER_ISLAND_MAX_CHARS_DEFAULT.toFloat(),
                ) { value ->
                    store.update { it.copy(maxSummaryChars = value.roundToInt()) }
                }

                IslandTranslationPreferences(config, store)

                SwitchPreference(
                    title = tr("island_lyrics_first_float", "首次上岛自动展开"),
                    summary = tr(
                        "island_lyrics_first_float_summary",
                        "对应 islandFirstFloat，关闭则直接以摘要胶囊形态静默上岛",
                    ),
                    checked = config.firstFloat,
                ) { checked ->
                    store.update { it.copy(firstFloat = checked) }
                }

                SwitchPreference(
                    title = tr("island_lyrics_outer_glow", "超级岛外发光效果"),
                    summary = tr(
                        "island_lyrics_outer_glow_summary",
                        "附加外发光扩展参数（需系统或相关增强模块支持）",
                    ),
                    checked = config.outerGlow,
                ) { checked ->
                    store.update { it.copy(outerGlow = checked) }
                }
            }
            }
        }

        // Display behavior card
        item("island_lyrics_behavior_group") {
            BlurAnimatedVisibility(
                visible = isAuraProvider || isLiveUpdate,
                label = "aura-island-behavior-settings",
            ) {
            Group(tr("island_lyrics_group_behavior", "显示与刷新行为")) {
                if (isLiveUpdate) IslandTranslationPreferences(config, store)

                SwitchPreference(
                    title = tr("island_lyrics_hide_in_app", "应用内自动隐藏"),
                    summary = tr(
                        "island_lyrics_hide_in_app_summary",
                        "Aura Player 在前台时撤下歌词通知，切到后台后恢复",
                    ),
                    checked = config.hideInApp,
                ) { checked ->
                    store.update { it.copy(hideInApp = checked) }
                }

                SwitchPreference(
                    title = tr("island_lyrics_hide_when_paused", "暂停播放时自动撤下"),
                    summary = tr(
                        "island_lyrics_hide_when_paused_summary",
                        "暂停片刻后撤下歌词通知，恢复播放后重新显示",
                    ),
                    checked = config.hideWhenPaused,
                ) { checked ->
                    store.update { it.copy(hideWhenPaused = checked) }
                }

                SwitchPreference(
                    title = tr("island_lyrics_fallback_track", "无歌词时显示歌名与歌手"),
                    summary = tr(
                        "island_lyrics_fallback_track_summary",
                        "纯音乐或没有时间轴歌词时，显示当前歌曲信息",
                    ),
                    checked = config.fallbackToTrackInfo,
                ) { checked ->
                    store.update { it.copy(fallbackToTrackInfo = checked) }
                }

                SliderPreference(
                    title = tr("island_lyrics_update_interval", "最小刷新间隔"),
                    value = config.minUpdateIntervalMs.toFloat(),
                    range = HYPER_ISLAND_UPDATE_INTERVAL_MIN_MS.toFloat()..HYPER_ISLAND_UPDATE_INTERVAL_MAX_MS.toFloat(),
                    valueText = "${config.minUpdateIntervalMs} ms",
                    steps = ((HYPER_ISLAND_UPDATE_INTERVAL_MAX_MS - HYPER_ISLAND_UPDATE_INTERVAL_MIN_MS) / 100) - 1,
                    defaultValue = HYPER_ISLAND_UPDATE_INTERVAL_DEFAULT_MS.toFloat(),
                ) { value ->
                    store.update { it.copy(minUpdateIntervalMs = value.roundToInt()) }
                }
            }
            }
        }

        // Optional Shizuku restriction bypass card (NoRootIsland-style)
        item("island_lyrics_shizuku_group") {
            BlurAnimatedVisibility(
                visible = isAuraProvider,
                label = "aura-island-shizuku-settings",
            ) {
            Group(tr("island_lyrics_group_shizuku", "Shizuku 限制绕过（可选）")) {
                Preference(
                    title = tr("island_lyrics_shizuku_status", "Shizuku 权限状态"),
                    summary = if (bypassActive) {
                        tr("island_lyrics_shizuku_blocking_now", "当前正在短暂阻断 XMSF，网络将立即自动恢复")
                    } else {
                        shizukuStatusSummary
                    },
                ) {
                    scope.launch {
                        val outcome = privilegeManager.requestOrRefresh()
                        shizukuBinder = HyperIslandXmsfBypass.hasShizukuBinder()
                        shizukuReady = HyperIslandXmsfBypass.isShizukuReady()
                        if (!shizukuReady && shizukuBinder && !outcome.requestedShizukuDialog) {
                            HyperIslandXmsfBypass.requestShizukuPermission()
                        } else if (!shizukuReady && !outcome.state.isAuthorized && !shizukuBinder) {
                            val opened = openShizukuApp(context)
                            if (!opened) {
                                Toast.makeText(
                                    context,
                                    tr("island_lyrics_shizuku_open_guide", "请先安装并启动 Shizuku 服务，或直接关闭绕过尝试原生投放"),
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                    }
                }

                GlassDropdownPreference(
                    title = tr("island_lyrics_bypass_mode", "绕过模式"),
                    items = bypassModeLabels,
                    selectedIndex = config.shizukuBypassMode.ordinal,
                    enabled = bypassCapable || config.shizukuBypassMode != HyperIslandBypassMode.DISABLED,
                    backdrop = backdrop,
                ) { index ->
                    val picked = HyperIslandBypassMode.entries[index]
                    store.update { it.copy(shizukuBypassMode = picked) }
                    if (picked == HyperIslandBypassMode.DISABLED) {
                        HyperIslandXmsfBypass.restoreNow(context)
                    }
                }

                BlurAnimatedVisibility(
                    visible = config.shizukuBypassMode == HyperIslandBypassMode.CUSTOM,
                    label = "island-lyrics-bypass-duration",
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        SliderPreference(
                            title = tr("island_lyrics_bypass_duration", "自定义断网时长"),
                            value = config.shizukuBypassDurationMs.toFloat(),
                            range = HYPER_ISLAND_BYPASS_DURATION_MIN_MS.toFloat()..HYPER_ISLAND_BYPASS_DURATION_MAX_MS.toFloat(),
                            valueText = "${config.shizukuBypassDurationMs} ms",
                            steps = ((HYPER_ISLAND_BYPASS_DURATION_MAX_MS - HYPER_ISLAND_BYPASS_DURATION_MIN_MS) / 50) - 1,
                            defaultValue = HYPER_ISLAND_BYPASS_DURATION_DEFAULT_MS.toFloat(),
                        ) { value ->
                            store.update { it.copy(shizukuBypassDurationMs = value.roundToInt()) }
                        }
                    }
                }

                BlurAnimatedVisibility(
                    visible = config.shizukuBypassMode != HyperIslandBypassMode.DISABLED,
                    label = "island-lyrics-bypass-initial-only",
                ) {
                    SwitchPreference(
                        title = tr("island_lyrics_bypass_initial_only", "仅首次上岛与切歌时触发绕过"),
                        summary = tr(
                            "island_lyrics_bypass_initial_only_summary",
                            "减少 XMSF 断网频次；若歌词逐句更新时被系统拦截，可关闭此项",
                        ),
                        checked = config.shizukuBypassInitialOnly,
                    ) { checked ->
                        store.update { it.copy(shizukuBypassInitialOnly = checked) }
                    }
                }

                Preference(
                    title = tr("island_lyrics_open_notif_settings", "系统通知管理"),
                    summary = tr(
                        "island_lyrics_open_notif_settings_summary",
                        "前往系统设置检查焦点通知开关与「超级岛歌词」通知通道状态",
                    ),
                ) {
                    openNotificationSettings(context)
                }
            }
            }
        }
    }
}

@Composable
private fun IslandTranslationPreferences(config: HyperIslandLyricsConfig, store: HyperIslandLyricsSettings) {
    SwitchPreference(
        title = tr("island_lyrics_show_translation", "展开态优先显示翻译 / 音译"),
        summary = tr(
            "island_lyrics_show_translation_summary",
            "展开时优先展示译文或音译，无译文时显示歌手与曲名",
        ),
        checked = config.showTranslation,
    ) { checked ->
        store.update { it.copy(showTranslation = checked) }
    }

    SwitchPreference(
        title = tr("island_lyrics_prefer_translation_summary", "摘要态优先显示翻译"),
        summary = tr(
            "island_lyrics_prefer_translation_summary_desc",
            "状态栏胶囊优先展示当前句译文",
        ),
        checked = config.preferTranslationInSummary,
    ) { checked ->
        store.update { it.copy(preferTranslationInSummary = checked) }
    }
}

private fun openNotificationSettings(context: Context, promotion: Boolean = false) {
    if (promotion && Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
        val promotionIntent = Intent(Settings.ACTION_APP_NOTIFICATION_PROMOTION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(promotionIntent) }.isSuccess) return
    }
    val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
        putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    if (runCatching { context.startActivity(intent) }.isFailure) {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

private fun openShizukuApp(context: Context): Boolean {
    val candidates = listOf(
        Intent("moe.shizuku.manager.intent.action.MAIN"),
        context.packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api"),
    ).filterNotNull()
    for (intent in candidates) {
        val launched = runCatching {
            context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        if (launched) return true
    }
    return false
}
