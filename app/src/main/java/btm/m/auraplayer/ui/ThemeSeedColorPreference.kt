// SPDX-License-Identifier: AGPL-3.0-or-later
// HyperChanger theme seed picker, retained without Xposed settings transport.
package btm.m.auraplayer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.ColorPalette
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ThemeSeedColorPreference(
    title: String,
    color: Int,
    onPreviewColor: (Int) -> Unit,
    onDismissPreview: () -> Unit,
    onColorChange: (Int) -> Unit,
) {
    var showPicker by remember { mutableStateOf(false) }
    var draftColor by remember { mutableIntStateOf(color or 0xFF000000.toInt()) }

    fun closePicker() {
        showPicker = false
        onDismissPreview()
    }

    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable {
                draftColor = color or 0xFF000000.toInt()
                showPicker = true
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body1)
        Box(
            Modifier.size(28.dp)
                .background(MiuixTheme.colorScheme.outline.copy(alpha = .45f), CircleShape)
                .padding(2.dp)
                .background(Color(color), CircleShape),
        )
    }

    AuraInputSheet(
        show = showPicker,
        title = title,
        onDismissRequest = ::closePicker,
        onConfirm = {
            onColorChange(draftColor)
            closePicker()
        },
    ) {
        ColorPalette(
            color = Color(draftColor),
            onColorChanged = { selected ->
                draftColor = selected.toArgb() or 0xFF000000.toInt()
                onPreviewColor(draftColor)
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
