// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import top.yukonga.miuix.kmp.basic.Card as MiuixCard
import top.yukonga.miuix.kmp.basic.CardColors
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.utils.PressFeedbackType

internal class SeamlessCardGeometry {
    var coordinates: LayoutCoordinates? = null
    var radius by mutableFloatStateOf(0f)
    var color by mutableStateOf(Color.Transparent)
    var squircle by mutableStateOf(false)
    var bottomPaddingPx = 0f
    fun bounds() = coordinates?.takeIf { it.isAttached }?.boundsInWindow(clipBounds = false)
}

internal val LocalSeamlessCard = staticCompositionLocalOf<SeamlessCardGeometry?> { null }

private val MiuixCardCornerRadius = 26.dp

/** Forward the original card behavior while making its actual clip available to row snapshots. */
@Composable
internal fun SeamlessCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = MiuixCardCornerRadius,
    insideMargin: PaddingValues = CardDefaults.InsideMargin,
    colors: CardColors = CardDefaults.defaultColors(),
    pressFeedbackType: PressFeedbackType = PressFeedbackType.None,
    showIndication: Boolean = false,
    holdDownState: Boolean = false,
    onClick: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val geometry = remember { SeamlessCardGeometry() }
    val uiStyle = LocalAppUiStyle.current
    val materialUi = uiStyle == AppUiStyle.MATERIAL
    val oneUi = uiStyle == AppUiStyle.ONE
    val miuixUi = uiStyle == AppUiStyle.HYPER
    val isDefaultRadius = cornerRadius == CardDefaults.CornerRadius || cornerRadius == MiuixCardCornerRadius
    val effectiveCornerRadius = when {
        oneUi && isDefaultRadius -> OneUiCardRadius
        materialUi && isDefaultRadius -> 22.dp
        else -> cornerRadius
    }
    val smoothShape = if (miuixUi) remember(effectiveCornerRadius) { SmoothRoundedCornerShape(effectiveCornerRadius) } else null
    // The outer clip owns the MIUIX outline while Card still supplies its press feedback and semantics.
    val nativeRadius = if (smoothShape != null) 0.dp else effectiveCornerRadius
    geometry.radius = with(LocalDensity.current) { effectiveCornerRadius.toPx() }
    geometry.bottomPaddingPx = with(LocalDensity.current) { insideMargin.calculateBottomPadding().toPx() }
    geometry.color = colors.color
    geometry.squircle = smoothShape != null
    CompositionLocalProvider(LocalSeamlessCard provides geometry) {
        val tracked = modifier.onGloballyPositioned { geometry.coordinates = it }
            .then(if (smoothShape != null) Modifier.clip(smoothShape) else Modifier)
        if (materialUi && insideMargin == PaddingValues(0.dp) &&
            onClick == null && onLongPress == null && pressFeedbackType == PressFeedbackType.None &&
            !showIndication && !holdDownState) {
            MaterialExpressiveSegmentedColumn(
                modifier = tracked,
                containerColor = colors.color,
                content = content,
            )
        } else if (oneUi && insideMargin == PaddingValues(0.dp) &&
            onClick == null && onLongPress == null && pressFeedbackType == PressFeedbackType.None &&
            !showIndication && !holdDownState) {
            OneUiCardColumn(
                modifier = tracked,
                containerColor = colors.color,
                cornerRadius = effectiveCornerRadius,
                content = content,
            )
        } else if (onClick == null && onLongPress == null && pressFeedbackType == PressFeedbackType.None &&
            !showIndication && !holdDownState) {
            MiuixCard(tracked, nativeRadius, insideMargin, colors, content)
        } else {
            MiuixCard(tracked, nativeRadius, insideMargin, colors, pressFeedbackType, showIndication,
                holdDownState, onClick, onLongPress, content)
        }
    }
}
