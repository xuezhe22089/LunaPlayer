// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.data.FLOATING_LYRICS_FONT_SIZE_DEFAULT_SP
import btm.m.auraplayer.data.FLOATING_LYRICS_FONT_SIZE_MAX_SP
import btm.m.auraplayer.data.FLOATING_LYRICS_FONT_SIZE_MIN_SP
import btm.m.auraplayer.data.FLOATING_LYRICS_OPACITY_MAX
import btm.m.auraplayer.data.FLOATING_LYRICS_OPACITY_MIN
import btm.m.auraplayer.data.FloatingLyricsAlignment
import btm.m.auraplayer.data.FloatingLyricsBackgroundMaterial
import btm.m.auraplayer.data.FloatingLyricsColorMode
import btm.m.auraplayer.data.FloatingLyricsLineMode
import btm.m.auraplayer.data.FloatingLyricsStyle
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun FloatingLyricsSettingsPage(padding: PaddingValues, open: (String) -> Unit = {}) {
    val context = LocalContext.current
    val app = context.applicationContext as AuraApplication
    val store = app.floatingLyrics
    val controller = app.floatingLyricsController
    val config by store.state.collectAsState()
    val previewColor by store.previewColor.collectAsState()
    val backdrop = LocalToolbarBackdrop.current

    var canDrawOverlays by remember { mutableStateOf(FloatingLyricsBrandAdapter.canDrawOverlays(context)) }
    var ignoringBatteryOpt by remember {
        mutableStateOf(FloatingLyricsBrandAdapter.isIgnoringBatteryOptimizations(context))
    }
    var pendingOverlayPermissionEnable by remember { mutableStateOf(false) }
    var showOverlayPermissionDialog by remember { mutableStateOf(false) }

    val detectedBrand = remember { FloatingLyricsBrandAdapter.detectBrand() }
    val brandName = FloatingLyricsBrandAdapter.brandDisplayName(detectedBrand)
    val brandGuide = FloatingLyricsBrandAdapter.brandPermissionGuide(detectedBrand)

    DisposableEffect(Unit) {
        controller.setSettingsPreview(true)
        onDispose {
            store.setPreviewColor(null)
            controller.setSettingsPreview(false)
        }
    }

    LifecycleResumeEffect(Unit) {
        val granted = FloatingLyricsBrandAdapter.canDrawOverlays(context)
        canDrawOverlays = granted
        ignoringBatteryOpt = FloatingLyricsBrandAdapter.isIgnoringBatteryOptimizations(context)
        if (pendingOverlayPermissionEnable && granted) {
            pendingOverlayPermissionEnable = false
            store.update { it.copy(enabled = true, locked = false) }
        } else if (!granted && config.enabled) {
            store.update { it.copy(enabled = false, locked = false) }
        }
        controller.onOverlayPermissionMayHaveChanged()
        onPauseOrDispose {}
    }

    val styleLabels = listOf(
        tr("floating_lyrics_style_text", "悬浮纯字（轻触展开背景条）"),
        tr("floating_lyrics_style_glass", "常驻背景胶囊"),
    )
    val backgroundMaterialLabels = listOf(
        tr("floating_lyrics_material_solid", "纯色"),
        tr("floating_lyrics_material_blur", "模糊"),
    )
    val lineModeLabels = listOf(
        tr("floating_lyrics_lines_dual", "双行歌词"),
        tr("floating_lyrics_lines_single", "单行歌词"),
    )
    val alignmentLabels = listOf(
        tr("cutout_ring_align_center", "居中对齐"),
        tr("cutout_ring_align_left", "左对齐"),
        tr("cutout_ring_align_right", "右对齐"),
    )
    val colorModeLabels = listOf(
        tr("cutout_ring_color_follow_cover", "跟随封面取色"),
        tr("cutout_ring_color_follow_theme", "跟随主题色"),
        tr("floating_lyrics_color_white", "经典纯白"),
        tr("cutout_ring_color_custom", "自定义颜色"),
    )

    LazyColumn(
        pageContentModifier(),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Standalone master toggle card (matches CutoutRingSettingsPage aesthetic)
        item("floating_lyrics_master_toggle") {
            SeamlessCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 26.dp,
                insideMargin = PaddingValues(0.dp),
            ) {
                SwitchPreference(
                    title = tr("floating_lyrics_title", "悬浮歌词"),
                    summary = if (canDrawOverlays) {
                        tr(
                            "floating_lyrics_master_summary",
                            "在应用外通过悬浮窗同步显示歌词，并联动系统媒体控件「词」按钮",
                        )
                    } else {
                        tr(
                            "floating_lyrics_perm_needed_summary",
                            "需要授予悬浮窗权限，开启后可在应用外浮窗同步显示歌词并在系统媒体控件中快捷开关",
                        )
                    },
                    checked = config.enabled && canDrawOverlays,
                ) { checked ->
                    if (!checked) {
                        pendingOverlayPermissionEnable = false
                        store.update { it.copy(enabled = false, locked = false) }
                    } else if (FloatingLyricsBrandAdapter.canDrawOverlays(context)) {
                        canDrawOverlays = true
                        store.update { it.copy(enabled = true) }
                    } else {
                        showOverlayPermissionDialog = true
                    }
                }
            }
        }

        item("floating_lyrics_settings_body") {
            BlurAnimatedVisibility(
                visible = config.enabled && canDrawOverlays,
                label = "floating-lyrics-options",
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Card 1: Display & Typography
                    Group(tr("floating_lyrics_group_appearance", "外观与动效")) {
                        GlassDropdownPreference(
                            title = tr("floating_lyrics_style", "浮窗形态"),
                            items = styleLabels,
                            selectedIndex = config.style.ordinal,
                            backdrop = backdrop,
                        ) { index ->
                            store.update { it.copy(style = FloatingLyricsStyle.entries[index]) }
                        }

                        GlassDropdownPreference(
                            title = tr("floating_lyrics_background_material", "背景材质"),
                            items = backgroundMaterialLabels,
                            selectedIndex = config.backgroundMaterial.ordinal,
                            backdrop = backdrop,
                        ) { index ->
                            store.update {
                                it.copy(backgroundMaterial = FloatingLyricsBackgroundMaterial.entries[index])
                            }
                        }

                        Preference(
                            title = tr("floating_lyrics_material_title", "背景材质参数调整"),
                            summary = tr(
                                "floating_lyrics_material_entry_summary",
                                "分别调整纯色与模糊的材质细节并实时预览",
                            ),
                        ) { open("floating_lyrics_material") }

                        GlassDropdownPreference(
                            title = tr("floating_lyrics_line_mode", "歌词行数"),
                            items = lineModeLabels,
                            selectedIndex = config.lineMode.ordinal,
                            backdrop = backdrop,
                        ) { index ->
                            store.update { it.copy(lineMode = FloatingLyricsLineMode.entries[index]) }
                        }

                        BlurAnimatedVisibility(
                            visible = config.lineMode == FloatingLyricsLineMode.DUAL_LINE,
                            label = "floating-lyrics-translation-toggle",
                        ) {
                            SwitchPreference(
                                title = tr("floating_lyrics_show_translation", "第二行优先显示翻译 / 音译"),
                                summary = tr(
                                    "floating_lyrics_show_translation_summary",
                                    "存在翻译或音译时优先显示，否则自动预览下一句歌词",
                                ),
                                checked = config.showTranslation,
                            ) { checked ->
                                store.update { it.copy(showTranslation = checked) }
                            }
                        }

                        SwitchPreference(
                            title = tr("floating_lyrics_word_sweep", "逐字流光扫过动画"),
                            summary = tr(
                                "floating_lyrics_word_sweep_summary",
                                "带有逐字时间轴的歌词启用柔和羽化扫光，还原 Aura 歌词质感",
                            ),
                            checked = config.wordByWordSweep,
                        ) { checked ->
                            store.update { it.copy(wordByWordSweep = checked) }
                        }

                        SwitchPreference(
                            title = tr("floating_lyrics_text_shadow", "文本阴影"),
                            summary = tr(
                                "floating_lyrics_text_shadow_summary",
                                "为悬浮歌词文字添加柔和投影与描边，在复杂亮色背景下更易读",
                            ),
                            checked = config.textShadow,
                        ) { checked ->
                            store.update { it.copy(textShadow = checked) }
                        }

                        GlassDropdownPreference(
                            title = tr("floating_lyrics_alignment", "文本对齐"),
                            items = alignmentLabels,
                            selectedIndex = config.alignment.ordinal,
                            backdrop = backdrop,
                        ) { index ->
                            store.update { it.copy(alignment = FloatingLyricsAlignment.entries[index]) }
                        }

                        GlassDropdownPreference(
                            title = tr("floating_lyrics_color_mode", "高亮歌词颜色"),
                            items = colorModeLabels,
                            selectedIndex = config.colorMode.ordinal,
                            backdrop = backdrop,
                        ) { index ->
                            store.setPreviewColor(null)
                            store.update { it.copy(colorMode = FloatingLyricsColorMode.entries[index]) }
                        }

                        BlurAnimatedVisibility(
                            visible = config.colorMode == FloatingLyricsColorMode.CUSTOM,
                            label = "floating-lyrics-custom-color",
                        ) {
                            ThemeSeedColorPreference(
                                title = tr("floating_lyrics_custom_color", "自定义高亮颜色"),
                                color = previewColor ?: config.customColor,
                                onPreviewColor = { store.setPreviewColor(it) },
                                onDismissPreview = { store.setPreviewColor(null) },
                                onColorChange = { color ->
                                    store.update {
                                        it.copy(
                                            colorMode = FloatingLyricsColorMode.CUSTOM,
                                            customColor = color,
                                        )
                                    }
                                },
                            )
                        }

                        SliderPreference(
                            title = tr("floating_lyrics_font_size", "字体大小"),
                            value = config.fontSizeSp,
                            range = FLOATING_LYRICS_FONT_SIZE_MIN_SP..FLOATING_LYRICS_FONT_SIZE_MAX_SP,
                            valueText = formatSp(config.fontSizeSp),
                            steps = 29,
                            defaultValue = FLOATING_LYRICS_FONT_SIZE_DEFAULT_SP,
                        ) { value ->
                            store.update { it.copy(fontSizeSp = value) }
                        }

                        SliderPreference(
                            title = tr("floating_lyrics_opacity", "歌词不透明度"),
                            value = config.opacityPercent.toFloat(),
                            range = FLOATING_LYRICS_OPACITY_MIN.toFloat()..FLOATING_LYRICS_OPACITY_MAX.toFloat(),
                            valueText = "${config.opacityPercent}%",
                            steps = FLOATING_LYRICS_OPACITY_MAX - FLOATING_LYRICS_OPACITY_MIN - 1,
                            defaultValue = 96f,
                        ) { value ->
                            store.update { it.copy(opacityPercent = value.roundToInt()) }
                        }
                    }

                    // Card 2: Interaction & Behavior
                    Group(tr("floating_lyrics_group_behavior", "交互与行为")) {
                        SwitchPreference(
                            title = tr("floating_lyrics_lock", "锁定悬浮歌词（防误触穿透）"),
                            summary = tr(
                                "floating_lyrics_lock_summary",
                                "锁定后点击将直接穿透至下层应用，可在通知栏或此处随时解锁",
                            ),
                            checked = config.locked,
                        ) { checked ->
                            store.update { it.copy(locked = checked) }
                        }

                        SwitchPreference(
                            title = tr("floating_lyrics_hide_in_app", "应用内自动隐藏"),
                            summary = tr(
                                "floating_lyrics_hide_in_app_summary",
                                "处于 Aura Player 应用内时自动隐藏悬浮歌词（当前设置页预览除外）",
                            ),
                            checked = config.hideInApp,
                        ) { checked ->
                            store.update { it.copy(hideInApp = checked) }
                        }

                        SwitchPreference(
                            title = tr("floating_lyrics_hide_when_paused", "暂停播放时自动隐藏"),
                            summary = tr(
                                "floating_lyrics_hide_when_paused_summary",
                                "暂停片刻后柔和淡出，恢复播放时自动浮现",
                            ),
                            checked = config.hideWhenPaused,
                        ) { checked ->
                            store.update { it.copy(hideWhenPaused = checked) }
                        }

                        SwitchPreference(
                            title = tr("floating_lyrics_hide_in_landscape", "横屏时自动隐藏"),
                            summary = tr(
                                "floating_lyrics_hide_in_landscape_summary",
                                "横屏观影或游戏时自动隐藏，避免遮挡画面",
                            ),
                            checked = config.hideInLandscape,
                        ) { checked ->
                            store.update { it.copy(hideInLandscape = checked) }
                        }

                        Preference(
                            title = tr("floating_lyrics_reset_position", "重置悬浮歌词位置"),
                            summary = tr(
                                "floating_lyrics_reset_position_summary",
                                "将悬浮歌词恢复至屏幕顶部安全区默认高度",
                            ),
                        ) {
                            store.update { it.resetPosition() }
                            Toast.makeText(
                                context,
                                tr("floating_lyrics_reset_position_done", "已重置悬浮歌词位置"),
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                    }
                }
            }
        }

        // Card 3: Mainstream Android Brand Adaptation & Permissions (always accessible)
        item("floating_lyrics_brand_compat") {
            Group(tr("floating_lyrics_group_brand", "机型权限与后台适配")) {
                Preference(
                    title = tr("floating_lyrics_detected_brand", "当前适配机型环境"),
                    summary = "$brandName\n$brandGuide",
                ) {
                    FloatingLyricsBrandAdapter.openBrandPermissionsSettings(context)
                }

                Preference(
                    title = tr("floating_lyrics_overlay_permission", "悬浮窗权限"),
                    summary = if (canDrawOverlays) {
                        tr("floating_lyrics_perm_granted", "已授予「显示在其他应用上层」权限")
                    } else {
                        tr("floating_lyrics_perm_missing", "未授予悬浮窗权限，点击前往系统设置开启")
                    },
                ) {
                    FloatingLyricsBrandAdapter.openOverlayPermissionSettings(context)
                }

                Preference(
                    title = tr("floating_lyrics_battery_opt", "电池与后台运行优化"),
                    summary = if (ignoringBatteryOpt) {
                        tr("floating_lyrics_battery_unrestricted", "已允许后台无限制运行，切后台更稳定")
                    } else {
                        tr("floating_lyrics_battery_restricted", "建议设为不受限制，减少后台切歌时被系统回收")
                    },
                ) {
                    FloatingLyricsBrandAdapter.openBatteryOptimizationSettings(context)
                }
            }
        }
    }

    FloatingLyricsOverlayPermissionDialog(
        show = showOverlayPermissionDialog,
        onDismiss = { showOverlayPermissionDialog = false },
        onGrantClick = {
            showOverlayPermissionDialog = false
            pendingOverlayPermissionEnable = true
            FloatingLyricsBrandAdapter.openOverlayPermissionSettings(context)
        },
    )
}

@Composable
internal fun FloatingLyricsOverlayPermissionDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onGrantClick: () -> Unit,
) {
    val brandGuide = remember { FloatingLyricsBrandAdapter.brandPermissionGuide() }
    WindowDialog(
        show = show,
        title = tr("cutout_ring_overlay_perm_title", "需要悬浮窗权限"),
        summary = tr(
            "floating_lyrics_overlay_perm_message",
            "开启悬浮歌词需要授予「显示在其他应用上层」权限，以便在其他应用顶部同步显示歌词并支持拖动与锁屏穿透。",
        ) + "\n\n" + brandGuide,
        onDismissRequest = onDismiss,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassDialogButton(
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            ) {
                Text(tr("cancel", "取消"))
            }
            GlassDialogButton(
                onClick = onGrantClick,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColorsPrimary(),
            ) {
                Text(tr("cutout_ring_overlay_perm_go", "前往授权"))
            }
        }
    }
}

private fun formatSp(value: Float): String {
    val rounded = (value * 2f).roundToInt() / 2f
    return if (rounded == rounded.roundToInt().toFloat()) {
        "${rounded.roundToInt()} sp"
    } else {
        String.format(Locale.US, "%.1f sp", rounded)
    }
}
