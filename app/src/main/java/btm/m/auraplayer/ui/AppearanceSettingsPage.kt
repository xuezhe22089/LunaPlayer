package btm.m.auraplayer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.R
import btm.m.auraplayer.data.AppGlassMaterial
import btm.m.auraplayer.data.DEFAULT_UI_SCALE_PERCENT
import btm.m.auraplayer.data.DEFAULT_HDR_PEAK_GAIN
import btm.m.auraplayer.data.HDR_PEAK_GAIN_RANGE
import btm.m.auraplayer.data.UI_SCALE_PERCENT_HUNDREDTHS_RANGE
import btm.m.auraplayer.data.UiScalePreset
import btm.m.auraplayer.ui.navigation.NavigationMaterialSettings
import btm.m.auraplayer.ui.navigation.NavigationStyle
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun AppearanceSettingsPage(
    model: AuraViewModel,
    padding: PaddingValues,
    open: (String) -> Unit,
) {
    val value = model.settings.value
    val navigation = NavigationStyle.fromPreference(value.navigation)
    val systemDark = isSystemInDarkTheme()
    val isFollowSystem = value.theme == "system"
    val isDarkSelected = when (value.theme) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }
    val listState = rememberLazyListState()
    var confirmHdr by rememberSaveable { mutableStateOf(false) }
    var confirmHdrCover by rememberSaveable { mutableStateOf(false) }
    HandleSettingsHighlightScroll(listState) { targetId ->
        when (targetId) {
            "theme_mode" -> 0
            "theme", "app_glass_material", "settings_icon_family", "settings_icon_style" -> 1
            "navigation_style", "navigation_material", "bottom_navigation_content",
            "navigation_labels", "nav_vertical_offset",
            -> 2
            "predictive_back", "back_maximum", "adapt_irregular_covers", "hdr_highlights", "hdr_cover_art",
            "hdr_cover_database", "hdr_control_peak_gain", "select_language", "ui_scale" -> 3
            else -> null
        }
    }

    LazyColumn(
        pageContentModifier(),
        state = listState,
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "appearance_color_mode") {
            SettingsHighlightItem("theme_mode") {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ColorModePreviewTile(
                            drawableRes = R.drawable.appearance_light_mode,
                            label = tr("light_mode", "浅色模式"),
                            selected = !isDarkSelected,
                            modifier = Modifier.weight(1f),
                            onClick = { model.updateSettings { it.copy(theme = "light") } },
                        )
                        ColorModePreviewTile(
                            drawableRes = R.drawable.appearance_dark_mode,
                            label = tr("dark_mode", "深色模式"),
                            selected = isDarkSelected,
                            modifier = Modifier.weight(1f),
                            onClick = { model.updateSettings { it.copy(theme = "dark") } },
                        )
                    }
                    Spacer(Modifier.height(16.dp))
                    SeamlessCard(
                        Modifier.fillMaxWidth(),
                        cornerRadius = 26.dp,
                        insideMargin = PaddingValues(0.dp),
                    ) {
                        SwitchPreference(
                            title = tr("follow_system", "跟随系统"),
                            checked = isFollowSystem,
                            onCheckedChange = { checked ->
                                val nextTheme = if (checked) "system" else if (systemDark) "dark" else "light"
                                model.updateSettings { it.copy(theme = nextTheme) }
                            },
                        )
                    }
                }
            }
        }
        item(key = "appearance_theme_and_material") {
            Group(tr("appearance_theme_and_material", "主题与材质")) {
                SettingsHighlightItem("theme") {
                    Preference(tr("theme_color", "主题与颜色")) { open("theme") }
                }
                InlineSettingControl(InlineSettingKey.APP_GLASS_MATERIAL, model)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val glassPreview = if (value.liquidGlassVersion == btm.m.auraplayer.data.LiquidGlassVersion.V27) {
                        R.drawable.material_preview_liquid_27
                    } else {
                        R.drawable.material_preview_liquid_26
                    }
                    ColorModePreviewTile(
                        drawableRes = glassPreview,
                        label = AppGlassMaterial.GLASS.label(),
                        selected = value.appGlassMaterial == AppGlassMaterial.GLASS,
                        modifier = Modifier.weight(1f),
                    ) { model.updateSettings { it.copy(appGlassMaterial = AppGlassMaterial.GLASS) } }
                    ColorModePreviewTile(
                        drawableRes = R.drawable.material_preview_hyper,
                        label = AppGlassMaterial.HYPER_GLASS.label(),
                        selected = value.appGlassMaterial == AppGlassMaterial.HYPER_GLASS,
                        modifier = Modifier.weight(1f),
                    ) { model.updateSettings { it.copy(appGlassMaterial = AppGlassMaterial.HYPER_GLASS) } }
                    ColorModePreviewTile(
                        drawableRes = R.drawable.material_preview_soft,
                        label = AppGlassMaterial.SOFT_GLASS.label(),
                        selected = value.appGlassMaterial == AppGlassMaterial.SOFT_GLASS,
                        modifier = Modifier.weight(1f),
                    ) { model.updateSettings { it.copy(appGlassMaterial = AppGlassMaterial.SOFT_GLASS) } }
                }
                if (value.appGlassMaterial == AppGlassMaterial.GLASS) {
                    InlineSettingControl(InlineSettingKey.LIQUID_GLASS_VERSION, model)
                }
                Preference(tr("global_material_title", "全局材质参数调整")) { open("global_material") }
                InlineSettingControl(InlineSettingKey.SETTINGS_ICON_FAMILY, model)
                InlineSettingControl(InlineSettingKey.SETTINGS_ICON_STYLE, model)
            }
        }
        item(key = "appearance_bottom_navigation") {
            Group(tr("appearance_bottom_navigation", "底部导航栏")) {
                InlineSettingControl(InlineSettingKey.NAVIGATION_STYLE, model)
                BlurAnimatedVisibility(
                    visible = navigation in NavigationMaterialSettings.styles,
                    label = "nav-material-setting",
                ) {
                    SettingsHighlightItem("navigation_material") {
                        Preference(tr("nav_material_title", "底部导航栏材质参数调整")) {
                            open("navigation_material")
                        }
                    }
                }
                InlineSettingControl(InlineSettingKey.BOTTOM_NAVIGATION_CONTENT, model)
                InlineSettingControl(InlineSettingKey.NAVIGATION_LABELS, model)
                InlineSettingControl(InlineSettingKey.NAV_VERTICAL_OFFSET, model)
            }
        }
        item(key = "appearance_gestures_and_display") {
            Group(tr("appearance_gestures_and_display", "手势与显示")) {
                InlineSettingControl(InlineSettingKey.PREDICTIVE_BACK, model)
                InlineSettingControl(InlineSettingKey.BACK_MAXIMUM, model)
                InlineSettingControl(InlineSettingKey.ADAPT_IRREGULAR_COVERS, model)
                SettingsHighlightItem("hdr_highlights") {
                    SwitchPreference(
                        title = tr("hdr_highlights", "HDR 高亮效果"),
                        summary = tr("hdr_highlights_summary", "在支持 HDR 的屏幕上增强界面的局部高光"),
                        checked = value.hdrHighlights,
                        onCheckedChange = { checked ->
                            if (checked) {
                                confirmHdr = true
                            } else {
                                confirmHdrCover = false
                                model.updateSettings { it.copy(hdrHighlights = false) }
                            }
                        },
                    )
                }
                BlurAnimatedVisibility(visible = value.hdrHighlights, label = "hdr-cover-settings") {
                    SettingsHighlightItem("hdr_cover_art") {
                        SwitchPreference(
                            title = tr("hdr_cover_art", "为歌曲封面添加 HDR 效果"),
                            checked = value.hdrCoverArt,
                            onCheckedChange = { checked ->
                                if (checked) confirmHdrCover = true
                                else model.updateSettings { it.copy(hdrCoverArt = false) }
                            },
                        )
                    }
                }
                BlurAnimatedVisibility(visible = value.hdrHighlights, label = "hdr-peak-gain-setting") {
                    SettingsHighlightItem("hdr_control_peak_gain") {
                        val savedGain = value.hdrControlPeakGain
                        var draftGain by remember(savedGain) { mutableStateOf(savedGain) }
                        EditableSliderPreference(
                            title = tr("hdr_control_peak_gain", "界面控件 HDR 峰值增益"),
                            value = draftGain,
                            valueText = String.format(Locale.US, "%.2f×", draftGain),
                            valueRange = HDR_PEAK_GAIN_RANGE,
                            steps = 59,
                            defaultValue = DEFAULT_HDR_PEAK_GAIN,
                            onValueChange = { draftGain = it },
                            onValueChangeFinished = {
                                if (draftGain != savedGain) model.updateSettings { it.copy(hdrControlPeakGain = draftGain) }
                            },
                        )
                    }
                }
                BlurAnimatedVisibility(visible = value.hdrCoverArtEnabled, label = "hdr-cover-database-setting") {
                    SettingsHighlightItem("hdr_cover_database") {
                        Preference(tr("hdr_cover_database", "HDR 封面数据库"), enabled = value.hdrCoverArtEnabled) {
                            open("hdr_cover_database")
                        }
                    }
                }
                InlineSettingControl(InlineSettingKey.SELECT_LANGUAGE, model)
                SettingsHighlightItem("ui_scale") { UiScalePreference(model) }
            }
        }
    }
    HdrEnableConfirmation(
        show = confirmHdr,
        title = tr("hdr_highlights", "HDR 高亮效果"),
        summary = tr(
            "hdr_highlights_warning",
            "开启后，支持 HDR 的屏幕会提高界面局部高光的亮度，可能增加屏幕功耗、加快电量消耗。你可以随时在外观设置中关闭此效果。",
        ),
        confirmLabel = tr("got_it", "了解"),
        onDismiss = { confirmHdr = false },
        onConfirm = {
            confirmHdr = false
            model.updateSettings { it.copy(hdrHighlights = true) }
        },
    )
    HdrEnableConfirmation(
        show = confirmHdrCover && value.hdrHighlights,
        title = tr("hdr_cover_art", "为歌曲封面添加 HDR 效果"),
        summary = tr(
            "hdr_cover_art_warning",
            "Aura 会自动计算歌曲封面的 HDR 增益，可能增加功耗、加快电量消耗。暂时不支持空间封面和动态封面。",
        ),
        confirmLabel = tr("hdr_cover_enable", "开启"),
        onDismiss = { confirmHdrCover = false },
        onConfirm = {
            confirmHdrCover = false
            model.updateSettings { it.copy(hdrCoverArt = it.hdrHighlights) }
        },
    )
}

@Composable
private fun HdrEnableConfirmation(
    show: Boolean,
    title: String,
    summary: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    var seconds by remember(show) { mutableIntStateOf(3) }
    LaunchedEffect(show) {
        if (show) {
            while (seconds > 0) {
                delay(1_000L)
                seconds--
            }
        }
    }
    AuraConfirmationDialog(
        show = show,
        title = title,
        summary = summary,
        confirmLabel = if (show && seconds > 0) {
            tr("hdr_highlights_countdown", "%1\$s (%2\$ds)").format(confirmLabel, seconds)
        } else confirmLabel,
        confirmEnabled = show && seconds == 0,
        onDismissRequest = onDismiss,
        onConfirm = onConfirm,
    )
}

@Composable
private fun UiScalePreference(model: AuraViewModel) {
    val settings = model.settings.value
    val presets = UiScalePreset.entries
    Column {
        GlassDropdownPreference(
            title = tr("ui_scale", "界面整体缩放"),
            items = presets.map { preset -> preset.percent?.let { "$it%" } ?: tr("custom", "自定义") },
            selectedIndex = settings.uiScalePreset.ordinal,
            backdrop = LocalToolbarBackdrop.current,
        ) { index ->
            model.updateSettings { it.copy(uiScalePreset = presets[index]) }
        }
        BlurAnimatedVisibility(
            visible = settings.uiScalePreset == UiScalePreset.CUSTOM,
            label = "ui-scale-custom-slider",
        ) {
            val savedPercent = settings.customUiScalePercentHundredths
            var draftPercent by remember(savedPercent) { mutableIntStateOf(savedPercent) }
            val range = UI_SCALE_PERCENT_HUNDREDTHS_RANGE
            EditableSliderPreference(
                title = tr("ui_scale_custom", "自定义缩放比例"),
                value = draftPercent / 100f,
                valueText = String.format(Locale.US, "%.2f%%", draftPercent / 100f),
                valueRange = (range.first / 100f)..(range.last / 100f),
                steps = if (LocalAppUiStyle.current == AppUiStyle.ONE) range.last - range.first - 1 else 0,
                defaultValue = DEFAULT_UI_SCALE_PERCENT.toFloat(),
                onValueChange = { draftPercent = (it * 100).roundToInt() },
                onValueChangeFinished = {
                    if (draftPercent != savedPercent) {
                        model.updateSettings { it.copy(customUiScalePercentHundredths = draftPercent) }
                    }
                },
            )
        }
    }
}

@Composable
private fun ColorModePreviewTile(
    drawableRes: Int,
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val primaryColor = MiuixTheme.colorScheme.primary
    val borderColor by animateColorAsState(
        targetValue = if (selected) primaryColor else Color.Transparent,
        animationSpec = tween(180),
        label = "color-mode-border",
    )
    val labelColor by animateColorAsState(
        targetValue = if (selected) primaryColor else MiuixTheme.colorScheme.onBackground,
        animationSpec = tween(180),
        label = "color-mode-label",
    )
    val outerShape = RoundedCornerShape(28.dp)
    val innerShape = RoundedCornerShape(23.dp)
    val interactionSource = remember { MutableInteractionSource() }

    Column(
        modifier = modifier
            .semantics { this.selected = selected }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .border(width = 2.5.dp, color = borderColor, shape = outerShape)
                .padding(5.dp)
                .clip(innerShape),
        ) {
            Image(
                painter = painterResource(drawableRes),
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = label,
            style = MiuixTheme.textStyles.body1,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = labelColor,
        )
    }
}
