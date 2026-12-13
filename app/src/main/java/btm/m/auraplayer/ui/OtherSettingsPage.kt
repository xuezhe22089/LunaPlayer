package btm.m.auraplayer.ui

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.CUSTOM_HAPTIC_STRENGTH_TENTHS_RANGE
import btm.m.auraplayer.data.DEFAULT_HAPTIC_STRENGTH_TENTHS
import btm.m.auraplayer.data.HapticStrength
import kotlin.math.roundToInt

@Composable
internal fun OtherSettingsPage(model: AuraViewModel, padding: PaddingValues, open: (String) -> Unit) {
    val settings = model.settings.value
    val view = LocalView.current
    val strengths = HapticStrength.entries
    val hapticTitle = tr("haptic_strength", "触感强度")

    LazyColumn(
        modifier = pageContentModifier(),
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item("general") {
            Group(tr("other_general", "常规")) {
                Preference(tr("performance_monitor", "性能监控")) { open("performance_monitor") }
                SettingsHighlightItem("haptic_strength") {
                    GlassDropdownPreference(
                        title = hapticTitle,
                        items = strengths.map { it.label() },
                        selectedIndex = settings.hapticStrength.ordinal,
                        backdrop = LocalToolbarBackdrop.current,
                    ) { index ->
                        model.updateSettings { it.copy(hapticStrength = strengths[index]) }
                        view.performAuraHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                    }
                }
                if (settings.hapticStrength == HapticStrength.CUSTOM) {
                    val range = CUSTOM_HAPTIC_STRENGTH_TENTHS_RANGE
                    val multiplier = settings.customHapticStrengthTenths / 10f
                    EditableSliderPreference(
                        value = multiplier,
                        onValueChange = { value ->
                            val tenths = (value * 10).roundToInt()
                            if (tenths != model.settings.value.customHapticStrengthTenths) {
                                model.updateSettings { it.copy(customHapticStrengthTenths = tenths) }
                            }
                        },
                        onValueChangeFinished = {
                            view.performAuraHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                        },
                        title = tr("haptic_custom_strength", "自定义强度"),
                        valueText = tr("haptic_strength_multiplier", "%1\$.1fx").format(multiplier),
                        valueRange = range.first / 10f..range.last / 10f,
                        steps = range.last - range.first - 1,
                        defaultValue = DEFAULT_HAPTIC_STRENGTH_TENTHS / 10f,
                    )
                }
            }
        }
        item("previews") {
            Group(tr("other_interface_previews", "界面预览")) {
                Preference(tr("interface_elements", "界面元素")) { open("interface_elements") }
                Preference(tr("icon_catalog", "图标")) { open("icon_catalog") }
            }
        }
    }
}

private fun HapticStrength.label(): String = when (this) {
    HapticStrength.OFF -> tr("haptic_off", "关闭")
    HapticStrength.VERY_LIGHT -> tr("haptic_very_light", "极弱")
    HapticStrength.LIGHT -> tr("haptic_light", "弱")
    HapticStrength.DEFAULT -> tr("default", "默认")
    HapticStrength.STRONG -> tr("haptic_strong", "强")
    HapticStrength.VERY_STRONG -> tr("haptic_very_strong", "极强")
    HapticStrength.CUSTOM -> tr("custom", "自定义")
}
