// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.content.res.Configuration
import android.graphics.Bitmap
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.R
import btm.m.auraplayer.data.DesktopWidgetConfig
import btm.m.auraplayer.data.WIDGET_BLUR_MAX
import btm.m.auraplayer.data.WIDGET_BLUR_MIN
import btm.m.auraplayer.data.WIDGET_CORNER_MAX_DP
import btm.m.auraplayer.data.WIDGET_CORNER_MIN_DP
import btm.m.auraplayer.data.WIDGET_COVER_CORNER_MAX_DP
import btm.m.auraplayer.data.WIDGET_COVER_CORNER_MIN_DP
import btm.m.auraplayer.data.WIDGET_OPACITY_MAX
import btm.m.auraplayer.data.WIDGET_OPACITY_MIN
import btm.m.auraplayer.data.WidgetBackgroundMode
import btm.m.auraplayer.data.WidgetColorMode
import btm.m.auraplayer.data.WidgetGlowProgressStyle
import btm.m.auraplayer.data.WidgetProgressStyle
import btm.m.auraplayer.data.WidgetSeedMode
import btm.m.auraplayer.data.WidgetStyle
import btm.m.auraplayer.data.WidgetTapAction
import btm.m.auraplayer.playback.GlowProgressStyle
import btm.m.auraplayer.widget.DEFAULT_WIDGET_SEED
import btm.m.auraplayer.widget.WidgetLayoutTier
import btm.m.auraplayer.widget.WidgetStylePalette
import btm.m.auraplayer.widget.WidgetThemeEngine
import btm.m.auraplayer.widget.WidgetUpdateCoordinator
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

internal fun widgetStyleLabel(style: WidgetStyle): String = when (style) {
    WidgetStyle.FOLLOW_PLAYER -> tr("widget_style_follow_player", "跟随正在播放界面")
    WidgetStyle.BLUR -> tr("widget_style_blur", "极简光影")
    WidgetStyle.MATERIAL -> tr("widget_style_material", "Material 胶囊")
    WidgetStyle.ONE -> tr("widget_style_one", "One UI")
}

internal fun formatDesktopWidgetEntrySummary(config: DesktopWidgetConfig): String =
    widgetStyleLabel(config.style)

@Composable
internal fun DesktopWidgetSettingsPage(
    model: AuraViewModel,
    padding: PaddingValues,
    selectedTierIndex: Int = 3,
) {
    val context = LocalContext.current
    val app = context.applicationContext as AuraApplication
    val store = app.desktopWidget
    val config by store.state.collectAsState()
    val previewSeedOverride by store.previewColor.collectAsState()
    val nowPlaying by app.nowPlaying.state.collectAsState()
    val appearance = model.settings.value
    val backdrop = LocalToolbarBackdrop.current
    val configuration = LocalConfiguration.current

    var previewPlaying by remember { mutableStateOf(model.playing || true) }
    var previewFavorite by remember { mutableStateOf(true) }
    var activeCount by remember { mutableIntStateOf(WidgetUpdateCoordinator.activeWidgetCount(context)) }
    var confirmReset by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose { store.setPreviewColor(null) }
    }

    LifecycleResumeEffect(Unit) {
        activeCount = WidgetUpdateCoordinator.activeWidgetCount(context)
        onPauseOrDispose {}
    }

    val tiers = remember {
        listOf(
            WidgetLayoutTier.SIZE_2X1,
            WidgetLayoutTier.SIZE_2X2,
            WidgetLayoutTier.SIZE_4X1,
            WidgetLayoutTier.SIZE_4X2,
            WidgetLayoutTier.SIZE_4X3,
            WidgetLayoutTier.SIZE_4X4,
        )
    }
    val selectedTier = tiers[selectedTierIndex.coerceIn(0, tiers.lastIndex)]

    val currentSong = model.current
    val previewTitle = currentSong?.title?.takeIf { it.isNotBlank() } ?: "Awake Now"
    val previewArtist = currentSong?.artist?.takeIf { it.isNotBlank() } ?: "雄之助 / 初音ミク"
    val nextTrack1 = remember(model.queue, model.queueIndex) {
        val nextIdx = model.queueIndex + 1
        model.queue.getOrNull(nextIdx)?.let { "${it.title} · ${it.artist}" }
            ?: "夜に駆ける · YOASOBI"
    }
    val nextTrack2 = remember(model.queue, model.queueIndex) {
        val nextIdx = model.queueIndex + 2
        model.queue.getOrNull(nextIdx)?.let { "${it.title} · ${it.artist}" }
            ?: "Twilight Neon · Kuroshio"
    }

    var coverBitmap by remember { mutableStateOf<Bitmap?>(null) }
    val artworkUri = currentSong?.artwork.orEmpty()
    LaunchedEffect(artworkUri) {
        coverBitmap = if (artworkUri.isBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                runCatching {
                    val result = SingletonImageLoader.get(context).execute(
                        ImageRequest.Builder(context)
                            .data(artworkUri)
                            .size(320)
                            .allowHardware(false)
                            .build(),
                    ) as? SuccessResult
                    result?.image?.toBitmap()
                }.getOrNull()
            }
        }
    }

    val isSystemDark = (configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    val appDark = when (appearance.theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemDark
    }
    val effectiveConfig = remember(config, previewSeedOverride) {
        if (previewSeedOverride != null && config.seedMode == WidgetSeedMode.CUSTOM) {
            config.copy(customSeedColor = previewSeedOverride!!)
        } else {
            config
        }
    }
    val effectiveStyle = effectiveConfig.resolveEffectiveStyle(nowPlaying)
    val effectiveBg = effectiveConfig.resolveEffectiveBackgroundMode(effectiveStyle)
    val seedArgb = remember(effectiveConfig.seedMode, effectiveConfig.customSeedColor, appearance.customColor, appearance.isOklabColor, coverBitmap) {
        when (effectiveConfig.seedMode) {
            WidgetSeedMode.CUSTOM -> effectiveConfig.customSeedColor
            WidgetSeedMode.FOLLOW_APP -> appearance.customColor
            WidgetSeedMode.FOLLOW_COVER -> {
                if (coverBitmap != null) {
                    if (appearance.isOklabColor) {
                        WidgetThemeEngine.extractOklabSeed(coverBitmap)
                    } else {
                        WidgetThemeEngine.extractMonetSeed(coverBitmap)
                    }
                } else {
                    when (effectiveStyle) {
                        WidgetStyle.BLUR -> 0xFFC8AF1C.toInt()
                        WidgetStyle.MATERIAL -> 0xFFB87074.toInt()
                        WidgetStyle.ONE -> 0xFFE59A9D.toInt()
                        WidgetStyle.FOLLOW_PLAYER -> DEFAULT_WIDGET_SEED
                    }
                }
            }
        }
    }
    val palette = remember(
        effectiveConfig,
        nowPlaying,
        appDark,
        seedArgb,
        previewPlaying,
        appearance.isOklabColor,
        appearance.palette,
    ) {
        WidgetThemeEngine.resolveStylePalette(
            widgetConfig = effectiveConfig,
            nowPlaying = nowPlaying,
            appDark = appDark,
            seedArgb = seedArgb,
            isPlaying = previewPlaying,
            useOklab = appearance.isOklabColor,
            paletteIndex = appearance.palette,
        )
    }

    val styleLabels = listOf(
        tr("widget_style_follow_player", "跟随正在播放界面"),
        tr("widget_style_blur", "极简光影"),
        tr("widget_style_material", "Material 胶囊"),
        tr("widget_style_one", "One UI"),
    )
    val colorModeLabels = listOf(
        tr("player_color_theme_follow_app", "跟随应用"),
        tr("light_mode", "浅色模式"),
        tr("dark_mode", "深色模式"),
    )
    val bgModeLabels = listOf(
        tr("widget_bg_auto", "跟随风格默认"),
        tr("widget_bg_blur_cover", "封面模糊"),
        tr("widget_bg_aurora_glow", "流光渐变"),
        tr("widget_bg_solid_tonal", "纯色材质"),
    )
    val seedModeLabels = listOf(
        tr("cutout_ring_color_follow_cover", "跟随封面取色"),
        tr("cutout_ring_color_follow_theme", "跟随主题色"),
        tr("cutout_ring_color_custom", "自定义颜色"),
    )
    val progressStyleLabels = listOf(
        tr("widget_progress_auto", "跟随风格"),
        tr("widget_progress_waveform", "波形曲线"),
        tr("widget_progress_linear", "简洁直线"),
    )
    val glowProgressLabels = listOf(
        tr("widget_style_follow_player", "跟随正在播放界面"),
        tr("player_glow_off", "不开启"),
        tr("player_glow_hyper", "Hyper"),
        tr("player_glow_one", "One"),
    )
    val tapActionLabels = listOf(
        tr("widget_tap_open_player", "打开正在播放界面"),
        tr("widget_tap_play_pause", "播放 / 暂停"),
        tr("widget_tap_open_app", "打开应用首页"),
    )

    LazyColumn(
        pageContentModifier(),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Standalone Preview Card (no SmallTitle, matching Aura settings convention).
        item(key = "widget_preview_card") {
            SeamlessCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 26.dp,
                insideMargin = PaddingValues(14.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Wallpaper-like preview stage so opacity & corners are clearly visible.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(
                                Brush.linearGradient(
                                    colors = if (palette.isDarkSurface) {
                                        listOf(Color(0xFF191D26), Color(0xFF12141B), Color(0xFF1E1924))
                                    } else {
                                        listOf(Color(0xFFDCE4F2), Color(0xFFEAE6F2), Color(0xFFD8E4EC))
                                    },
                                ),
                            )
                            .padding(horizontal = 12.dp, vertical = 18.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        WidgetLivePreview(
                            tier = selectedTier,
                            config = effectiveConfig,
                            palette = palette,
                            artwork = coverBitmap,
                            advancedMaterial = !appearance.disableAdvancedMaterial,
                            title = previewTitle,
                            artist = previewArtist,
                            nextTrack1 = nextTrack1,
                            nextTrack2 = nextTrack2,
                            isPlaying = previewPlaying,
                            isFavorite = previewFavorite,
                            onTogglePlay = { previewPlaying = !previewPlaying },
                            onToggleFavorite = { previewFavorite = !previewFavorite },
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = if (activeCount > 0) {
                                tr("widget_active_count", "桌面已添加 %d 个小组件").format(activeCount)
                            } else {
                                tr("widget_none_active", "点击右侧按钮可直接添加到桌面")
                            },
                            style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        GlassDialogButton(
                            onClick = {
                                val provider = WidgetUpdateCoordinator.providerClassForTier(selectedTier)
                                val pinned = WidgetUpdateCoordinator.requestPinWidget(context, provider)
                                if (!pinned) {
                                    Toast.makeText(
                                        context,
                                        tr("widget_pin_unsupported", "当前桌面不支持直接添加，请从桌面小部件列表添加 Aura Player"),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColorsPrimary(),
                        ) {
                            Text(tr("widget_add_to_home", "添加到桌面"))
                        }
                    }
                }
            }
        }

        // Group 1: Appearance & Style
        item(key = "widget_group_style") {
            Group(tr("widget_group_style", "外观与风格")) {
                GlassDropdownPreference(
                    title = tr("widget_style", "视觉风格"),
                    items = styleLabels,
                    selectedIndex = config.style.ordinal,
                    backdrop = backdrop,
                ) { index ->
                    store.update { it.copy(style = WidgetStyle.entries[index]) }
                }

                GlassDropdownPreference(
                    title = tr("player_color_theme", "颜色主题"),
                    items = colorModeLabels,
                    selectedIndex = config.colorMode.ordinal,
                    backdrop = backdrop,
                ) { index ->
                    store.update { it.copy(colorMode = WidgetColorMode.entries[index]) }
                }

                GlassDropdownPreference(
                    title = tr("widget_background_mode", "背景材质"),
                    items = bgModeLabels,
                    selectedIndex = config.backgroundMode.ordinal,
                    backdrop = backdrop,
                ) { index ->
                    store.update { it.copy(backgroundMode = WidgetBackgroundMode.entries[index]) }
                }

                BlurAnimatedVisibility(
                    visible = effectiveBg == WidgetBackgroundMode.BLUR_COVER && !appearance.disableAdvancedMaterial,
                    label = "widget-blur-strength",
                ) {
                    SliderPreference(
                        title = tr("widget_blur_strength", "背景模糊强度"),
                        value = config.blurStrength.toFloat(),
                        range = WIDGET_BLUR_MIN.toFloat()..WIDGET_BLUR_MAX.toFloat(),
                        valueText = "${config.blurStrength}%",
                        steps = 19,
                        defaultValue = 48f,
                    ) { v ->
                        store.update { it.copy(blurStrength = v.roundToInt()) }
                    }
                }

                GlassDropdownPreference(
                    title = tr("widget_seed_mode", "取色来源"),
                    items = seedModeLabels,
                    selectedIndex = config.seedMode.ordinal,
                    backdrop = backdrop,
                ) { index ->
                    val next = WidgetSeedMode.entries[index]
                    if (next != WidgetSeedMode.CUSTOM) store.setPreviewColor(null)
                    store.update { it.copy(seedMode = next) }
                }

                BlurAnimatedVisibility(
                    visible = config.seedMode == WidgetSeedMode.CUSTOM,
                    label = "widget-custom-color",
                ) {
                    ThemeSeedColorPreference(
                        title = tr("choose_color", "选择颜色"),
                        color = previewSeedOverride ?: config.customSeedColor,
                        onPreviewColor = { store.setPreviewColor(it) },
                        onDismissPreview = { store.setPreviewColor(null) },
                        onColorChange = { color ->
                            store.setPreviewColor(null)
                            store.update { it.copy(customSeedColor = color, seedMode = WidgetSeedMode.CUSTOM) }
                        },
                    )
                }
            }
        }

        // Group 2: Shape & Transparency
        item(key = "widget_group_geometry") {
            Group(tr("widget_group_geometry", "形状与透明度")) {
                SliderPreference(
                    title = tr("widget_bg_opacity", "背景不透明度"),
                    value = config.backgroundOpacityPercent.toFloat(),
                    range = WIDGET_OPACITY_MIN.toFloat()..WIDGET_OPACITY_MAX.toFloat(),
                    valueText = "${config.backgroundOpacityPercent}%",
                    steps = (WIDGET_OPACITY_MAX - WIDGET_OPACITY_MIN) / 5 - 1,
                    defaultValue = 100f,
                ) { v ->
                    val snapped = ((v.roundToInt() + 2) / 5) * 5
                    store.update { it.copy(backgroundOpacityPercent = snapped) }
                }

                SliderPreference(
                    title = tr("widget_corner_radius", "小组件圆角"),
                    value = config.cornerRadiusDp.toFloat(),
                    range = WIDGET_CORNER_MIN_DP.toFloat()..WIDGET_CORNER_MAX_DP.toFloat(),
                    valueText = "${config.cornerRadiusDp} dp",
                    steps = WIDGET_CORNER_MAX_DP - WIDGET_CORNER_MIN_DP - 1,
                    defaultValue = 24f,
                ) { v ->
                    store.update { it.copy(cornerRadiusDp = v.roundToInt()) }
                }

                SliderPreference(
                    title = tr("widget_cover_corner_radius", "封面圆角"),
                    value = config.coverCornerRadiusDp.toFloat(),
                    range = WIDGET_COVER_CORNER_MIN_DP.toFloat()..WIDGET_COVER_CORNER_MAX_DP.toFloat(),
                    valueText = "${config.coverCornerRadiusDp} dp",
                    steps = WIDGET_COVER_CORNER_MAX_DP - WIDGET_COVER_CORNER_MIN_DP - 1,
                    defaultValue = 14f,
                ) { v ->
                    store.update { it.copy(coverCornerRadiusDp = v.roundToInt()) }
                }

                SwitchPreference(
                    title = tr("widget_border_highlight", "边框微光描边"),
                    summary = tr("widget_border_highlight_summary", "为小组件边缘添加细腻的 1px 高光描边与顶部柔光"),
                    checked = config.borderHighlight,
                ) { checked ->
                    store.update { it.copy(borderHighlight = checked) }
                }
            }
        }

        // Group 3: Display Elements
        item(key = "widget_group_elements") {
            Group(tr("widget_group_elements", "显示元素")) {
                SwitchPreference(
                    title = tr("widget_show_progress", "显示进度条与时间"),
                    summary = tr("widget_show_progress_summary", "在 4×2 及更大尺寸小组件中展示播放进度与时长"),
                    checked = config.showProgress,
                ) { checked ->
                    store.update { it.copy(showProgress = checked) }
                }

                BlurAnimatedVisibility(
                    visible = config.showProgress,
                    label = "widget-glow-progress",
                ) {
                    Column {
                        GlassDropdownPreference(
                            title = tr("player_glow_progress", "炫光进度条"),
                            items = glowProgressLabels,
                            selectedIndex = config.glowProgress.ordinal,
                            backdrop = backdrop,
                        ) { index ->
                            store.update { it.copy(glowProgress = WidgetGlowProgressStyle.entries[index]) }
                        }

                        BlurAnimatedVisibility(
                            visible = palette.effectiveGlowProgress == GlowProgressStyle.OFF,
                            label = "widget-progress-style",
                        ) {
                            GlassDropdownPreference(
                                title = tr("widget_progress_style", "进度条样式"),
                                items = progressStyleLabels,
                                selectedIndex = config.progressStyle.ordinal,
                                backdrop = backdrop,
                            ) { index ->
                                store.update { it.copy(progressStyle = WidgetProgressStyle.entries[index]) }
                            }
                        }
                    }
                }

                SwitchPreference(
                    title = tr("widget_show_quality_badge", "显示音质标签"),
                    summary = tr("widget_show_quality_badge_summary", "显示无损、Hi-Res 或高品音质徽章"),
                    checked = config.showQualityBadge,
                ) { checked ->
                    store.update { it.copy(showQualityBadge = checked) }
                }

                SwitchPreference(
                    title = tr("widget_show_favorite", "显示收藏按钮"),
                    summary = tr("widget_show_favorite_summary", "在小组件右上角快捷收藏或取消收藏当前歌曲"),
                    checked = config.showFavoriteButton,
                ) { checked ->
                    store.update { it.copy(showFavoriteButton = checked) }
                }

                SwitchPreference(
                    title = tr("widget_show_aux_buttons", "显示循环与队列按钮"),
                    summary = tr("widget_show_aux_buttons_summary", "在控制栏两侧显示播放模式切换与队列入口"),
                    checked = config.showAuxiliaryButtons,
                ) { checked ->
                    store.update { it.copy(showAuxiliaryButtons = checked) }
                }

                SwitchPreference(
                    title = tr("widget_show_upcoming", "显示「下一首播放」卡片"),
                    summary = tr("widget_show_upcoming_summary", "在 4×3 与 4×4 尺寸底部展示即将播放的曲目并支持点击切歌"),
                    checked = config.showUpcoming,
                ) { checked ->
                    store.update { it.copy(showUpcoming = checked) }
                }
            }
        }

        // Group 4: Interaction & Management
        item(key = "widget_group_interaction") {
            Group(tr("widget_group_interaction", "交互与管理")) {
                GlassDropdownPreference(
                    title = tr("widget_cover_tap_action", "点击封面行为"),
                    items = tapActionLabels,
                    selectedIndex = config.coverTapAction.ordinal,
                    backdrop = backdrop,
                ) { index ->
                    store.update { it.copy(coverTapAction = WidgetTapAction.entries[index]) }
                }

                BlurAnimatedVisibility(
                    visible = config.showProgress,
                    label = "widget-periodic-progress",
                ) {
                    SwitchPreference(
                        title = tr("widget_periodic_progress", "播放时定时刷新进度"),
                        summary = tr("widget_periodic_progress_summary", "播放期间每隔 15 秒同步一次桌面小部件进度条与时间戳"),
                        checked = config.periodicProgressRefresh,
                    ) { checked ->
                        store.update { it.copy(periodicProgressRefresh = checked) }
                    }
                }

                Preference(
                    title = tr("widget_force_refresh", "立即刷新桌面小部件"),
                    summary = tr("widget_force_refresh_summary", "立即将当前样式与播放状态同步至桌面所有小组件"),
                ) {
                    WidgetUpdateCoordinator.requestUpdate(context)
                    activeCount = WidgetUpdateCoordinator.activeWidgetCount(context)
                    Toast.makeText(
                        context,
                        tr("widget_refreshed_toast", "已刷新桌面小部件"),
                        Toast.LENGTH_SHORT,
                    ).show()
                }

                Preference(
                    title = tr("widget_reset_defaults", "恢复默认设置"),
                    summary = tr("widget_reset_defaults_summary", "将所有桌面小部件样式与显示参数还原为初始值"),
                ) {
                    confirmReset = true
                }
            }
        }
    }

    WindowDialog(
        show = confirmReset,
        title = tr("widget_reset_confirm_title", "恢复小组件默认设置？"),
        summary = tr("widget_reset_confirm_summary", "将重置小组件的风格、透明度、圆角及显示元素设置"),
        onDismissRequest = { confirmReset = false },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassDialogButton({ confirmReset = false }, Modifier.weight(1f)) {
                Text(tr("cancel", "取消"))
            }
            GlassDialogButton(
                onClick = {
                    store.setPreviewColor(null)
                    store.reset()
                    confirmReset = false
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(tr("reset", "重置"))
            }
        }
    }
}

@Composable
private fun WidgetLivePreview(
    tier: WidgetLayoutTier,
    config: DesktopWidgetConfig,
    palette: WidgetStylePalette,
    artwork: Bitmap?,
    advancedMaterial: Boolean,
    title: String,
    artist: String,
    nextTrack1: String,
    nextTrack2: String,
    isPlaying: Boolean,
    isFavorite: Boolean,
    onTogglePlay: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    val (boxWidth, boxHeight, bgW, bgH) = when (tier) {
        WidgetLayoutTier.SIZE_2X1 -> Quad(184.dp, 84.dp, 368, 168)
        WidgetLayoutTier.SIZE_2X2 -> Quad(184.dp, 184.dp, 368, 368)
        WidgetLayoutTier.SIZE_4X1 -> Quad(336.dp, 84.dp, 672, 168)
        WidgetLayoutTier.SIZE_4X2 -> Quad(336.dp, 178.dp, 672, 356)
        WidgetLayoutTier.SIZE_4X3 -> Quad(336.dp, 268.dp, 672, 536)
        WidgetLayoutTier.SIZE_4X4 -> Quad(336.dp, 336.dp, 672, 672)
    }

    val bgBitmap = remember(bgW, bgH, artwork, config, palette, advancedMaterial) {
        WidgetThemeEngine.renderStyledBackgroundBitmap(
            widthPx = bgW,
            heightPx = bgH,
            artwork = artwork,
            widgetConfig = config,
            palette = palette,
            advancedMaterial = advancedMaterial,
            density = 2f,
        )
    }
    val progressBitmap = remember(config.showProgress, palette) {
        if (config.showProgress) {
            WidgetThemeEngine.renderProgressBarBitmap(
                widthPx = 600,
                heightPx = if (palette.effectiveGlowProgress != GlowProgressStyle.OFF) 48 else 36,
                progressFraction = 0.34f,
                progressStyle = palette.effectiveProgressStyle,
                palette = palette,
                glowStyle = palette.effectiveGlowProgress,
            )
        } else {
            null
        }
    }
    val nextUpBgBitmap = remember(palette) {
        WidgetThemeEngine.renderNextUpCardBitmap(
            widthPx = 600,
            heightPx = 104,
            cornerRadiusPx = (palette.cornerRadiusDp * 0.65f).coerceIn(10f, 18f) * 2f,
            bgColor = palette.queueCardBgColor,
            borderColor = palette.queueCardBorderColor,
            strokeWidthPx = 2f,
        )
    }

    val titleColor = Color(palette.titleColor)
    val artistColor = Color(palette.artistColor)
    val mutedColor = Color(palette.mutedColor)
    val qualityText = tr("quality_lossless", "无损")

    Box(
        modifier = Modifier
            .width(boxWidth)
            .height(boxHeight),
    ) {
        Image(
            bitmap = bgBitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )

        when (tier) {
            WidgetLayoutTier.SIZE_2X1 -> {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    PreviewCover(artwork, 52.dp, palette)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = titleColor,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(5.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            if (config.showQualityBadge && palette.effectiveStyle == WidgetStyle.MATERIAL) {
                                PreviewBadge(qualityText, palette)
                            } else {
                                Text(
                                    text = artist,
                                    color = artistColor,
                                    fontSize = 10.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                            PreviewControlButton(
                                iconRes = if (isPlaying) R.drawable.ic_player_pause else R.drawable.ic_player_play,
                                width = 30.dp,
                                height = 30.dp,
                                iconSize = 18.dp,
                                bgColor = if (palette.usesButtonContainers) Color(palette.playBgColor) else Color.Transparent,
                                iconColor = Color(palette.playIconColor),
                                cornerRadius = 10.dp,
                                onClick = onTogglePlay,
                            )
                        }
                    }
                }
            }

            WidgetLayoutTier.SIZE_2X2 -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Top,
                    ) {
                        PreviewCover(artwork, 60.dp, palette)
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (config.showFavoriteButton) {
                                PreviewFavoriteButton(28.dp, 16.dp, isFavorite, palette, onToggleFavorite)
                            }
                            if (config.showQualityBadge) {
                                PreviewBadge(qualityText, palette)
                            }
                        }
                    }
                    Column {
                        Text(
                            text = title,
                            color = titleColor,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = artist,
                            color = artistColor,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PreviewSecondaryButton(R.drawable.ic_player_previous, 36.dp, 34.dp, 18.dp, palette)
                        PreviewPlayButton(48.dp, 36.dp, 22.dp, isPlaying, palette, onTogglePlay)
                        PreviewSecondaryButton(R.drawable.ic_player_next, 36.dp, 34.dp, 18.dp, palette)
                    }
                }
            }

            WidgetLayoutTier.SIZE_4X1 -> {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    PreviewCover(artwork, 54.dp, palette)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = titleColor,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = artist,
                            color = artistColor,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        PreviewSecondaryButton(R.drawable.ic_player_previous, 34.dp, 34.dp, 18.dp, palette)
                        PreviewPlayButton(40.dp, 40.dp, 22.dp, isPlaying, palette, onTogglePlay)
                        PreviewSecondaryButton(R.drawable.ic_player_next, 34.dp, 34.dp, 18.dp, palette)
                    }
                }
            }

            WidgetLayoutTier.SIZE_4X2 -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(15.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PreviewCover(artwork, 56.dp, palette)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, color = titleColor, fontSize = 15.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(2.dp))
                            Text(artist, color = artistColor, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (config.showFavoriteButton) {
                            PreviewFavoriteButton(34.dp, 19.dp, isFavorite, palette, onToggleFavorite)
                        }
                    }

                    if (config.showProgress && progressBitmap != null) {
                        Column {
                            Image(
                                bitmap = progressBitmap.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (palette.effectiveGlowProgress != GlowProgressStyle.OFF) 24.dp else 18.dp),
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("0:47", color = mutedColor, fontSize = 10.sp)
                                if (config.showQualityBadge) {
                                    PreviewBadge(qualityText, palette)
                                }
                                Text("3:16", color = mutedColor, fontSize = 10.sp)
                            }
                        }
                    }

                    PreviewTransportRow(config.showAuxiliaryButtons, isPlaying, palette, onTogglePlay)
                }
            }

            WidgetLayoutTier.SIZE_4X3, WidgetLayoutTier.SIZE_4X4 -> {
                val showTwoUpcoming = tier == WidgetLayoutTier.SIZE_4X4
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(15.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        PreviewCover(artwork, if (showTwoUpcoming) 64.dp else 62.dp, palette)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, color = titleColor, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Spacer(Modifier.height(2.dp))
                            Text(artist, color = artistColor, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (config.showQualityBadge || config.showProgress) {
                                Spacer(Modifier.height(4.dp))
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (palette.effectiveStyle == WidgetStyle.BLUR) {
                                        val statusLabel = if (isPlaying) {
                                            tr("widget_status_playing", "正在播放")
                                        } else {
                                            tr("widget_status_paused", "已暂停")
                                        }
                                        val text = if (config.showQualityBadge) "$statusLabel · $qualityText" else statusLabel
                                        Text(text, color = Color(palette.accentColor), fontSize = 10.sp, fontWeight = FontWeight.Medium)
                                    } else {
                                        if (config.showQualityBadge) {
                                            PreviewBadge(qualityText, palette)
                                        }
                                        if (config.showProgress) {
                                            Text("0:47 / 3:16", color = mutedColor, fontSize = 10.sp)
                                        }
                                    }
                                }
                            }
                        }
                        if (config.showFavoriteButton) {
                            PreviewFavoriteButton(34.dp, 19.dp, isFavorite, palette, onToggleFavorite)
                        }
                    }

                    if (config.showProgress && progressBitmap != null) {
                        Column {
                            Image(
                                bitmap = progressBitmap.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(if (palette.effectiveGlowProgress != GlowProgressStyle.OFF) 24.dp else 18.dp),
                            )
                            if (palette.effectiveStyle == WidgetStyle.BLUR || showTwoUpcoming) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("0:47", color = mutedColor, fontSize = 10.sp)
                                    Text("3:16", color = mutedColor, fontSize = 10.sp)
                                }
                            }
                        }
                    }

                    PreviewTransportRow(config.showAuxiliaryButtons, isPlaying, palette, onTogglePlay)

                    if (config.showUpcoming) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            PreviewNextUpCard(
                                bgBitmap = nextUpBgBitmap,
                                label = tr("widget_up_next_short", "下一首播放"),
                                trackLine = nextTrack1,
                                artwork = artwork,
                                palette = palette,
                            )
                            if (showTwoUpcoming) {
                                PreviewNextUpCard(
                                    bgBitmap = nextUpBgBitmap,
                                    label = null,
                                    trackLine = nextTrack2,
                                    artwork = artwork,
                                    palette = palette,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@Composable
private fun PreviewCover(artwork: Bitmap?, size: Dp, palette: WidgetStylePalette) {
    val shape = RoundedCornerShape(palette.coverCornerDp.dp)
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(Color(palette.placeholderBgColor)),
        contentAlignment = Alignment.Center,
    ) {
        if (artwork != null) {
            Image(
                bitmap = artwork.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Image(
                painter = painterResource(R.drawable.ic_aura),
                contentDescription = null,
                colorFilter = ColorFilter.tint(Color(palette.placeholderIconColor)),
                modifier = Modifier.size(size * 0.44f),
            )
        }
    }
}

@Composable
private fun PreviewBadge(text: String, palette: WidgetStylePalette) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color(palette.badgeBgColor))
            .padding(horizontal = 7.dp, vertical = 1.5.dp),
    ) {
        Text(
            text = text,
            color = Color(palette.badgeTextColor),
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}

@Composable
private fun PreviewControlButton(
    iconRes: Int,
    width: Dp,
    height: Dp,
    iconSize: Dp,
    bgColor: Color,
    iconColor: Color,
    cornerRadius: Dp,
    onClick: (() -> Unit)? = null,
) {
    val mod = Modifier
        .width(width)
        .height(height)
        .clip(RoundedCornerShape(cornerRadius))
        .background(bgColor)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }
    Box(modifier = mod, contentAlignment = Alignment.Center) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = null,
            colorFilter = ColorFilter.tint(iconColor),
            modifier = Modifier.size(iconSize),
        )
    }
}

@Composable
private fun PreviewPlayButton(
    width: Dp,
    height: Dp,
    iconSize: Dp,
    isPlaying: Boolean,
    palette: WidgetStylePalette,
    onClick: () -> Unit,
) {
    val corner = if (palette.playUsesSquircle) 14.dp else 99.dp
    PreviewControlButton(
        iconRes = if (isPlaying) R.drawable.ic_player_pause else R.drawable.ic_player_play,
        width = width,
        height = height,
        iconSize = iconSize,
        bgColor = if (palette.usesButtonContainers) Color(palette.playBgColor) else Color.Transparent,
        iconColor = Color(palette.playIconColor),
        cornerRadius = corner,
        onClick = onClick,
    )
}

@Composable
private fun PreviewSecondaryButton(
    iconRes: Int,
    width: Dp,
    height: Dp,
    iconSize: Dp,
    palette: WidgetStylePalette,
) {
    val corner = if (palette.secondaryIsCircle) 99.dp else 13.dp
    PreviewControlButton(
        iconRes = iconRes,
        width = width,
        height = height,
        iconSize = iconSize,
        bgColor = if (palette.usesButtonContainers) Color(palette.secondaryBgColor) else Color.Transparent,
        iconColor = Color(palette.secondaryIconColor),
        cornerRadius = corner,
    )
}

@Composable
private fun PreviewFavoriteButton(
    size: Dp,
    iconSize: Dp,
    isFavorite: Boolean,
    palette: WidgetStylePalette,
    onClick: () -> Unit,
) {
    val bg = if (palette.usesButtonContainers) {
        Color(if (isFavorite) palette.favActiveBgColor else palette.favBgColor)
    } else {
        Color.Transparent
    }
    val fg = Color(if (isFavorite) palette.favActiveIconColor else palette.favIconColor)
    PreviewControlButton(
        iconRes = if (isFavorite) R.drawable.ic_player_favorite_on else R.drawable.ic_player_favorite,
        width = size,
        height = size,
        iconSize = iconSize,
        bgColor = bg,
        iconColor = fg,
        cornerRadius = 11.dp,
        onClick = onClick,
    )
}

@Composable
private fun PreviewTransportRow(
    showAux: Boolean,
    isPlaying: Boolean,
    palette: WidgetStylePalette,
    onTogglePlay: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
        if (showAux) {
            PreviewControlButton(
                iconRes = R.drawable.ic_player_repeat,
                width = 34.dp,
                height = 34.dp,
                iconSize = 18.dp,
                bgColor = if (palette.usesButtonContainers) Color(palette.auxBgColor) else Color.Transparent,
                iconColor = Color(palette.auxIconColor),
                cornerRadius = 99.dp,
            )
        }
        PreviewSecondaryButton(R.drawable.ic_player_previous, 44.dp, 38.dp, 22.dp, palette)
        PreviewPlayButton(54.dp, 42.dp, 26.dp, isPlaying, palette, onTogglePlay)
        PreviewSecondaryButton(R.drawable.ic_player_next, 44.dp, 38.dp, 22.dp, palette)
        if (showAux) {
            PreviewControlButton(
                iconRes = R.drawable.ic_player_queue,
                width = 34.dp,
                height = 34.dp,
                iconSize = 18.dp,
                bgColor = if (palette.usesButtonContainers) Color(palette.auxBgColor) else Color.Transparent,
                iconColor = Color(palette.auxIconColor),
                cornerRadius = 99.dp,
            )
        }
    }
}

@Composable
private fun PreviewNextUpCard(
    bgBitmap: Bitmap,
    label: String?,
    trackLine: String,
    artwork: Bitmap?,
    palette: WidgetStylePalette,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(50.dp),
    ) {
        Image(
            bitmap = bgBitmap.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.FillBounds,
            modifier = Modifier.fillMaxSize(),
        )
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PreviewCover(artwork, 34.dp, palette.copy(coverCornerDp = (palette.coverCornerDp * 0.65f).coerceIn(6f, 12f)))
            Column(modifier = Modifier.weight(1f)) {
                if (label != null) {
                    Text(
                        text = label,
                        color = Color(palette.queueLabelColor),
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
                Text(
                    text = trackLine,
                    color = Color(palette.titleColor),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            PreviewControlButton(
                iconRes = R.drawable.ic_player_next,
                width = 26.dp,
                height = 26.dp,
                iconSize = 15.dp,
                bgColor = if (palette.usesButtonContainers) Color(palette.queueSkipBgColor) else Color.Transparent,
                iconColor = Color(palette.queueSkipIconColor),
                cornerRadius = if (palette.secondaryIsCircle) 99.dp else 9.dp,
            )
        }
    }
}
