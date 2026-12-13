package btm.m.auraplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Text
import kotlin.math.roundToInt

private enum class ElementPreview { MESSAGE, INPUT, SHEET }

@Composable
internal fun InterfaceElementsPage(padding: PaddingValues, query: String) {
    var preview by rememberSaveable { mutableStateOf<ElementPreview?>(null) }
    var enabled by rememberSaveable { mutableStateOf(true) }
    var checked by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var progress by rememberSaveable { mutableFloatStateOf(40f) }
    var input by rememberSaveable { mutableStateOf("") }
    val dismiss = { preview = null }
    val confirm = tr("ok", "确定")
    val message = tr("interface_preview_message", "这是 Aura Player 的界面预览。")
    val listState = rememberLazyListState()
    LaunchedEffect(query) { listState.scrollToItem(0) }

    val preferences = tr("interface_preview_preferences", "偏好项")
    val arrow = tr("interface_preview_arrow", "箭头偏好项")
    val toggle = tr("interface_preview_switch", "开关")
    val dropdown = tr("interface_preview_dropdown", "下拉菜单")
    val slider = tr("interface_preview_slider", "滑块")
    val checkbox = tr("interface_preview_checkbox", "复选框")
    val disabled = tr("interface_preview_disabled", "禁用状态")
    val overlays = tr("interface_preview_overlays", "弹窗与面板")
    val dialog = tr("interface_preview_dialog", "提示弹窗")
    val inputSheet = tr("interface_preview_input_sheet", "输入面板")
    val actionSheet = tr("interface_preview_action_sheet", "操作面板")
    val buttons = tr("interface_preview_buttons", "按钮与切换")
    val button = tr("interface_preview_button", "普通按钮")
    val primary = tr("interface_preview_primary", "主按钮")
    val segmented = tr("interface_preview_segmented", "分段切换")
    val tokens = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
    fun matches(labels: List<String>) = tokens.all { token ->
        labels.any { it.contains(token, ignoreCase = true) }
    }
    val showPreferences = matches(listOf(preferences, arrow, toggle, dropdown, slider, checkbox, disabled))
    val showOverlays = matches(listOf(overlays, dialog, inputSheet, actionSheet))
    val showButtons = matches(listOf(buttons, button, primary, segmented))

    LazyColumn(
        modifier = pageContentModifier().imePadding(),
        state = listState,
        contentPadding = padding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (showPreferences) item("preferences") {
            Group(preferences) {
                Preference(arrow) { preview = ElementPreview.MESSAGE }
                SwitchPreference(toggle, checked = enabled) { enabled = it }
                GlassDropdownPreference(
                    title = dropdown,
                    items = listOf(tr("follow_system", "跟随系统"), tr("light_mode", "浅色模式"), tr("dark_mode", "深色模式")),
                    selectedIndex = selected,
                    backdrop = LocalToolbarBackdrop.current,
                ) { selected = it }
                SliderPreference(
                    title = slider,
                    value = progress,
                    range = 0f..100f,
                    valueText = tr("interface_preview_percent", "%1\$d%%").format(progress.roundToInt()),
                    defaultValue = 40f,
                ) { progress = it }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(checkbox, modifier = Modifier.weight(1f))
                    AuraCheckbox(checked = checked, onCheckedChange = { checked = !checked })
                }
                Preference(disabled, enabled = false) {}
            }
        }
        if (showOverlays) item("overlays") {
            Group(overlays) {
                Preference(dialog) { preview = ElementPreview.MESSAGE }
                Preference(inputSheet) { preview = ElementPreview.INPUT }
                Preference(actionSheet) { preview = ElementPreview.SHEET }
            }
        }
        if (showButtons) item("buttons") {
            Group(buttons) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassDialogButton(
                            onClick = { preview = ElementPreview.MESSAGE },
                            modifier = Modifier.weight(1f),
                        ) { Text(button) }
                        GlassDialogButton(
                            onClick = { preview = ElementPreview.SHEET },
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.buttonColorsPrimary(),
                        ) { Text(primary) }
                    }
                }
                // This preview is inside the page backdrop recording and cannot sample it.
                AuraSegmentedControl(
                    tabs = listOf(tr("play", "播放"), tr("lyrics", "歌词"), tr("favorite", "收藏")),
                    selected = tab,
                    modifier = Modifier.fillMaxWidth()
                        .padding(horizontal = LocalAuraLayout.current.pageMargin, vertical = 8.dp),
                    backdrop = null,
                    height = 44.dp,
                ) { tab = it }
            }
        }
        if (!showPreferences && !showOverlays && !showButtons) item("empty") {
            Text(tr("interface_preview_empty", "没有匹配的界面元素"), Modifier.padding(vertical = 16.dp))
        }
    }

    WindowDialog(
        show = preview == ElementPreview.MESSAGE,
        title = dialog,
        summary = message,
        onDismissRequest = dismiss,
    ) {
        GlassDialogButton(dismiss, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColorsPrimary()) { Text(confirm) }
    }
    AuraInputSheet(
        show = preview == ElementPreview.INPUT,
        title = inputSheet,
        onDismissRequest = dismiss,
        onConfirm = dismiss,
        confirmEnabled = input.isNotBlank(),
    ) {
        MochiFormField(input, { input = it }, label = tr("interface_preview_input", "文本输入框"), singleLine = true)
    }
    AuraActionSheet(
        show = preview == ElementPreview.SHEET,
        title = actionSheet,
        onDismissRequest = dismiss,
        showCloseButton = true,
        summary = message,
    ) {
        MochiSheetListRow(title = confirm, onClick = dismiss)
    }
}
