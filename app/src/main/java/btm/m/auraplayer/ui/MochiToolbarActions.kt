// SPDX-License-Identifier: AGPL-3.0-or-later

@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package btm.m.auraplayer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.shadow.Shadow
import top.yukonga.miuix.kmp.glass.GlassPopupDefaults
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.symbol.toImageVector
import ui.feice.mochi.basic.MochiBarGroup
import ui.feice.mochi.basic.MochiBarGroupItem
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiIconButton
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.parts.MochiGlyphs
import ui.feice.mochi.shape.MochiCapsule
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.shape.mochiBorder
import ui.feice.mochi.theme.LocalMochiTextStyles
import ui.feice.mochi.theme.MochiTheme

// Two 44dp touch targets, the capsule padding, and clearance from the title.
internal val MochiToolbarGroupTitleInset = 104.dp

internal data class ToolbarAction(
    val icon: ImageVector,
    val label: String,
    val onClick: () -> Unit,
)

internal data class ToolbarMenuItem(
    val label: String,
    val icon: ImageVector? = null,
    val checked: Boolean? = null,
    val closeOnClick: Boolean = true,
    val onClick: () -> Unit,
)

internal data class ToolbarMenuSelection(
    val label: String,
    val icon: ImageVector,
    val options: List<ToolbarMenuItem>,
    val selectedIndex: Int,
)

@Composable
internal fun MochiToolbarActionGroup(first: ToolbarAction, second: ToolbarAction) {
    AuraMochiTheme {
        val backdrop = toolbarMaterialBackdrop(LocalToolbarBackdrop.current)
        val tint = MochiTheme.colorScheme.onSurface
        ToolbarGroup(backdrop) {
            MochiBarGroupItem(onClick = first.onClick) { ToolbarIcon(first.icon, first.label, tint) }
            MochiBarGroupItem(onClick = second.onClick) { ToolbarIcon(second.icon, second.label, tint) }
        }
    }
}

@Composable
internal fun MochiToolbarIconButton(
    icon: ImageVector,
    description: String,
    contentPadding: PaddingValues = PaddingValues(horizontal = 2.dp),
    onClick: () -> Unit,
) {
    AuraMochiTheme {
        val backdrop = toolbarMaterialBackdrop(LocalToolbarBackdrop.current)
        val colors = MochiButtonDefaults.barColors()
        MochiIconButton(
            onClick = onClick,
            modifier = Modifier.padding(contentPadding),
            size = MochiButtonDefaults.BarItemSize,
            colors = colors.copy(container = Color.Transparent),
        ) {
            ToolbarButtonFace(backdrop) { ToolbarIcon(icon, description, colors.content) }
        }
    }
}

@Composable
internal fun MochiToolbarMenu(
    actions: List<ToolbarMenuItem>,
    companion: ToolbarAction? = null,
    selections: List<ToolbarMenuSelection> = emptyList(),
    icon: ImageVector = AuraMoreHorizontalIcon,
    description: String = tr("more", "更多"),
    triggerIcon: @Composable (Color) -> Unit = { tint -> ToolbarIcon(icon, null, tint) },
) {
    var expanded by remember { mutableStateOf(false) }
    var selectionIndex by remember { mutableStateOf<Int?>(null) }
    var afterClose by remember { mutableStateOf<(() -> Unit)?>(null) }
    val options = selectionIndex?.let(selections::getOrNull)
    val rows = if (options != null) {
        val back = ToolbarMenuItem(tr("返回", "返回"), MiuixIcons.Symbol.ChevronBackward.toImageVector()) {
            selectionIndex = null
            expanded = true
        }
        listOf(back) + options.options.mapIndexed { index, option ->
            option.copy(checked = index == options.selectedIndex)
        }
    } else {
        actions + selections.mapIndexed { index, selection ->
            ToolbarMenuItem(selection.label, selection.icon) {
                selectionIndex = index
                expanded = true
            }
        }
    }
    val selectedIndex = options?.selectedIndex?.takeIf { it in options.options.indices }?.plus(1) ?: -1
    val showLeading = rows.any { it.icon != null || it.checked != null }
    val items = rows.map { row ->
        MochiItem(
            label = row.label,
            icon = if (showLeading) {
                { tint ->
                    if (row.checked == true) MochiGlyphs.Check(tint, size = 18.dp)
                    else if (row.checked == null && row.icon != null) ToolbarIcon(row.icon, null, tint, size = 20.dp)
                }
            } else null,
        )
    }
    val onExpandedChange: (Boolean) -> Unit = { open ->
        if (!open) {
            expanded = false
        } else if (!expanded && afterClose == null) {
            selectionIndex = null
            expanded = true
        }
    }
    val onItemClick: (Int) -> Unit = click@{ index ->
        if (!expanded || afterClose != null) return@click
        val row = rows.getOrNull(index) ?: return@click
        if (row.closeOnClick) {
            afterClose = row.onClick
            expanded = false
        } else {
            row.onClick()
        }
    }
    AuraMochiTheme {
        val backdrop = toolbarMaterialBackdrop(LocalToolbarBackdrop.current)
        val ink = MochiTheme.colorScheme.onSurface
        val typography = MochiTheme.textStyles
        val menuTypography = remember(typography) {
            typography.copy(bodyLarge = typography.bodyLarge.copy(
                fontSize = 16.sp,
                lineHeight = 21.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.sp,
            ))
        }
        CompositionLocalProvider(LocalMochiTextStyles provides menuTypography) {
            key(selectionIndex) {
                MochiToolbarDropdown(
                    expanded = expanded,
                    onExpandedChange = onExpandedChange,
                    items = items,
                    onItemClick = onItemClick,
                    onClosed = {
                        val action = afterClose
                        afterClose = null
                        action?.invoke()
                    },
                    initialFocusIndex = selectedIndex,
                    backdrop = backdrop,
                    buttonColor = toolbarButtonColor(),
                    grouped = companion != null,
                    description = description,
                    trigger = { menuGesture ->
                        if (companion == null) {
                            Box(menuGesture) {
                                ToolbarButtonFace(backdrop) { triggerIcon(ink) }
                            }
                        } else {
                            ToolbarGroup(backdrop, modifier = Modifier) {
                                MochiBarGroupItem(onClick = companion.onClick) {
                                    ToolbarIcon(companion.icon, companion.label, ink)
                                }
                                Box(menuGesture.size(MochiButtonDefaults.BarItemSize), contentAlignment = Alignment.Center) {
                                    triggerIcon(ink)
                                }
                            }
                        }
                    },
                ) { index ->
                    if (companion != null && index == 0) ToolbarIcon(companion.icon, null, ink)
                    else triggerIcon(ink)
                }
            }
        }
    }
    BackHandler(enabled = expanded && options != null) {
        if (afterClose == null) afterClose = rows.first().onClick
        expanded = false
    }
}

@Composable
private fun ToolbarGroup(
    backdrop: Backdrop?,
    modifier: Modifier = Modifier.padding(horizontal = 2.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val colors = MochiButtonDefaults.barColors()
    val fill = toolbarButtonColor()
    MochiBarGroup(
        modifier = modifier,
        colors = colors.copy(
            container = if (backdrop == null) fill else Color.Transparent,
            outline = if (backdrop == null) toolbarButtonOutline() else Color.Transparent,
        ),
    ) {
        if (backdrop == null) {
            content()
        } else {
            Row(Modifier.toolbarSurface(backdrop, fill), verticalAlignment = Alignment.CenterVertically, content = content)
        }
    }
}

@Composable
private fun ToolbarButtonFace(backdrop: Backdrop?, content: @Composable () -> Unit) {
    val fill = toolbarButtonColor()
    val surface = Modifier.toolbarSurface(backdrop, fill)
    Box(Modifier.size(MochiButtonDefaults.BarItemSize).then(surface), contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun ToolbarIcon(icon: ImageVector, description: String?, tint: Color, size: Dp = 22.dp) {
    Image(icon, description, Modifier.size(size), colorFilter = ColorFilter.tint(tint))
}

@Composable
private fun toolbarButtonColor(): Color {
    val colors = MochiTheme.colorScheme
    return if (colors.isDark) colors.surfaceContainerHigh else lerp(colors.surfaceContainerLowest, colors.onSurface, .035f)
}

@Composable
private fun toolbarButtonOutline(): Color = MochiTheme.colorScheme.onSurface.copy(alpha = .08f)

@Composable
private fun toolbarMaterialBackdrop(backdrop: Backdrop?): Backdrop? =
    backdrop.takeIf { LocalAdvancedMaterialEnabled.current && isRuntimeShaderSupported() }

@Composable
internal fun Modifier.toolbarSurface(backdrop: Backdrop?, fill: Color, panelCorners: CornerSize? = null): Modifier {
    val panel = panelCorners != null
    val shape: Shape = if (panelCorners == null) MochiCapsule else remember(panelCorners) {
        MochiRoundedRectangle(0.dp).copy(panelCorners, panelCorners, panelCorners, panelCorners)
    }
    if (backdrop == null) return background(fill, shape).mochiBorder(1.dp, toolbarButtonOutline(), shape)
    val roundedShape = if (panelCorners == null) CircleShape else RoundedCornerShape(panelCorners)
    val shadow = { Shadow.Default.copy(radius = if (panel) 8.dp else 3.dp, alpha = .13f) }
    val parameters = globalMaterialParameters()
    return when {
        usesHyperGlass() -> if (panel) {
            hyperGlassSurface(backdrop, roundedShape, material = GlassPopupDefaults.material(), fill = fill)
        } else {
            hyperGlassSurface(backdrop, roundedShape, shadow = null, fill = fill)
        }.clip(shape).drawBehind { drawRect(fill.copy(alpha = parameters.alpha(if (panel) .36f else .14f))) }
        usesMochiGlass() -> mochiGlassBackdrop(
            backdrop, shape, thick = panel,
            tint = fill.copy(alpha = if (panel) .33f else .14f),
            shadowAlpha = { .13f },
        ).hdrGlassHighlight({ shape }) { parameters.light(.48f) }
        usesSoftGlass() -> softGlassSurface(backdrop, roundedShape, fill = fill, thick = panel, shadow = shadow)
        else -> drawLiquidGlassBackdrop(
            backdrop = backdrop,
            shape = { shape },
            thick = panel,
            shadow = shadow,
            highlight = { toolbarGlassHighlight().copy(alpha = .48f) },
            effects = {
                vibrancy()
                materialBlur((if (panel) 14.dp else 9.dp).toPx(), it)
                toolbarGlassLens(parameters = it)
            },
            onDrawSurface = { drawRect(fill.copy(alpha = it.alpha(if (panel) .44f else .20f))) },
        )
    }
}
