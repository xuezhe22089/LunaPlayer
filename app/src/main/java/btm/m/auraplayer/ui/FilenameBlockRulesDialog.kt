package btm.m.auraplayer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.data.FilenameBlockRules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.MochiSwitch
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.theme.MochiTheme

@Composable
internal fun FilenameBlockRulesDialog(initial: FilenameBlockRules, onSave: (FilenameBlockRules) -> Unit, onDismiss: () -> Unit) {
    var enabled by rememberSaveable { mutableStateOf(initial.enabled) }
    var keywords by rememberSaveable { mutableStateOf(initial.keywords) }
    var patterns by rememberSaveable { mutableStateOf(initial.patterns) }
    var sample by rememberSaveable { mutableStateOf("") }
    val matcher = remember(keywords, patterns) { FilenameBlockRules(keywords = keywords, patterns = patterns).compile() }
    val invalidLine = matcher.invalidPatternLine
    val match by produceState<Boolean?>(null, matcher, sample) {
        value = null
        if (invalidLine == null && sample.isNotBlank()) {
            delay(150)
            value = withContext(Dispatchers.Default) { matcher.blocks(sample.trim()) }
        }
    }
    val keyboardOptions = KeyboardOptions(autoCorrectEnabled = false)

    AuraInputSheet(
        show = true,
        title = tr("scan_filename_block", "文件名屏蔽"),
        onDismissRequest = onDismiss,
        onConfirm = { onSave(FilenameBlockRules(enabled, keywords, patterns).normalized()) },
        confirmEnabled = invalidLine == null,
        confirmLabel = tr("save", "保存"),
    ) {
        AuraSheetListCard {
            MochiSheetListRow(
                title = tr("scan_filename_enable", "启用文件名屏蔽"),
                trailing = { MochiSwitch(enabled, { enabled = it }) },
            )
        }
        MochiFormField(keywords, { keywords = it }, Modifier.heightIn(max = 112.dp),
            label = tr("scan_filename_keywords", "关键词（每行一条）"), keyboardOptions = keyboardOptions)
        MochiFormField(patterns, { patterns = it }, Modifier.heightIn(max = 112.dp),
            label = tr("scan_filename_patterns", "正则表达式（每行一条）"), keyboardOptions = keyboardOptions)
        if (invalidLine != null) {
            MochiText(tr("scan_filename_pattern_error", "第 %d 行不是有效的正则表达式").format(invalidLine),
                color = MochiTheme.colorScheme.error, style = MochiTheme.textStyles.bodyMedium,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            MochiText(tr("scan_filename_examples", "正则示例"), style = MochiTheme.textStyles.bodyMedium)
            val examples = listOf(
                tr("scan_filename_example_recordings", "录音文件名前缀") to "^(录音|recording|voice[_ -])",
                tr("scan_filename_example_extensions", "匹配语音文件扩展名") to "\\.(amr|m4r)$",
            )
            AuraSheetListCard {
                for ((title, example) in examples) {
                    MochiSheetListRow(title = title, subtitle = example, onClick = {
                        if (patterns.lineSequence().none { it.trim() == example }) {
                            patterns = listOf(patterns.trimEnd(), example).filter(String::isNotEmpty).joinToString("\n")
                        }
                    })
                }
            }
        }
        MochiFormField(sample, { sample = it }, singleLine = true,
            label = tr("scan_filename_test", "试匹配文件名（含扩展名）"), keyboardOptions = keyboardOptions)
        match?.let { blocked ->
            val result = when {
                !blocked -> tr("scan_filename_test_no_match", "未命中文件名规则")
                !enabled -> tr("scan_filename_test_paused", "已命中，但规则已暂停")
                else -> tr("scan_filename_test_blocked", "已命中：文件会被屏蔽")
            }
            MochiText(result, style = MochiTheme.textStyles.bodyMedium, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
    }
}
