// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.graphics.ColorSpace
import android.os.Build
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.data.DEFAULT_HDR_PEAK_GAIN

internal val LocalHdrControlPeakGain = compositionLocalOf { 1f }
internal val LocalHdrLyricPeakGain = compositionLocalOf { 1f }
internal val LocalHdrCoverArt = compositionLocalOf { false }
internal val LocalHdrCoverPreview = compositionLocalOf<((Float?) -> Unit)?> { null }

@Composable
internal fun ProvideHdrHighlights(
    window: Window,
    requested: Boolean,
    coverArt: Boolean,
    controlPeakGain: Float,
    content: @Composable () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val display = LocalView.current.display
    val supported = Build.VERSION.SDK_INT >= 34 && configuration.isScreenWideColorGamut &&
        display?.isHdrSdrRatioAvailable == true
    val preview = remember { mutableStateOf<Float?>(null) }
    val previewPeak by preview
    val setPreview = remember(preview) { { peak: Float? -> preview.value = peak } }
    val enabled = requested && supported
    val highlightPeak = if (enabled) controlPeakGain else 1f
    val lyricPeak = if (enabled) DEFAULT_HDR_PEAK_GAIN else 1f
    val interfaceHeadroom = maxOf(highlightPeak, lyricPeak)
    SideEffect {
        val mode = if (enabled || (supported && previewPeak != null)) ActivityInfo.COLOR_MODE_HDR else ActivityInfo.COLOR_MODE_DEFAULT
        if (Build.VERSION.SDK_INT >= 35) {
            val headroom = when {
                enabled && coverArt -> 0f
                supported && previewPeak != null -> maxOf(previewPeak ?: 1f, interfaceHeadroom)
                enabled -> interfaceHeadroom
                else -> 0f
            }
            if (window.desiredHdrHeadroom != headroom) window.desiredHdrHeadroom = headroom
        }
        if (window.colorMode != mode) window.colorMode = mode
    }
    CompositionLocalProvider(
        LocalHdrControlPeakGain provides highlightPeak,
        LocalHdrLyricPeakGain provides lyricPeak,
        LocalHdrCoverArt provides (enabled && coverArt),
        LocalHdrCoverPreview provides setPreview.takeIf { supported },
        content = content,
    )
}

internal fun Color.hdrHighlight(peakGain: Float, strength: Float = 1f): Color {
    if (peakGain <= 1f) return this
    val linear = convert(ColorSpaces.LinearExtendedSrgb)
    val gain = 1f + (peakGain - 1f) * strength.coerceIn(0f, 1f)
    return linear.copy(red = linear.red * gain, green = linear.green * gain, blue = linear.blue * gain)
}

private val linearExtendedSrgb = ColorSpace.get(ColorSpace.Named.LINEAR_EXTENDED_SRGB)

internal fun Color.toHdrColorLong(peakGain: Float, strength: Float = 1f): Long {
    val linear = hdrHighlight(peakGain, strength).convert(ColorSpaces.LinearExtendedSrgb)
    return AndroidColor.pack(linear.red, linear.green, linear.blue, linear.alpha, linearExtendedSrgb)
}

@Composable
internal fun Modifier.hdrGlassHighlight(shape: () -> Shape, strength: () -> Float): Modifier {
    val peakGain = LocalHdrControlPeakGain.current
    if (peakGain <= 1f) return this
    return drawWithCache {
        val outline = shape().createOutline(size, layoutDirection, this)
        val light = Color.White.hdrHighlight(peakGain)
        val brush = Brush.verticalGradient(
            0f to light,
            .16f to light.copy(alpha = .65f),
            .45f to light.copy(alpha = 0f),
        )
        val stroke = Stroke(.75.dp.toPx())
        onDrawWithContent {
            drawContent()
            val alpha = (strength() * 1.4f).coerceIn(0f, 1f)
            if (alpha > 0f) drawOutline(outline, brush, alpha = alpha, style = stroke)
        }
    }
}
