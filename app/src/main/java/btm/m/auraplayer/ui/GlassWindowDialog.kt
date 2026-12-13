// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package btm.m.auraplayer.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.shapes.RoundedRectangle
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import top.yukonga.miuix.kmp.basic.ButtonColors
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.glass.GlassDialogDefaults
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.LocalDismissState
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiDialogAction
import ui.feice.mochi.basic.MochiDialogActionRole
import ui.feice.mochi.basic.MochiDialogDefaults
import ui.feice.mochi.basic.Text as MochiText
import ui.feice.mochi.effect.glass.GlassSource
import ui.feice.mochi.effect.glass.LocalGlassSources
import ui.feice.mochi.shape.MochiRoundedRectangle
import ui.feice.mochi.theme.LocalContentColor as MochiContentColor
import ui.feice.mochi.theme.MochiGlassDefaults
import ui.feice.mochi.theme.MochiMaterialsScope
import ui.feice.mochi.theme.MochiTheme

private val LocalMochiDialogContent = staticCompositionLocalOf { false }
private val DialogBodyInset = 24.dp
private val DialogActionSpacing = 20.dp

@Composable
private fun AuraDialog(
    show: Boolean,
    title: String,
    summary: String?,
    onDismissRequest: () -> Unit,
    dismissOnOutsideTap: Boolean,
    dismissEnabled: Boolean = true,
    actions: ImmutableList<MochiDialogAction> = persistentListOf(),
    modifier: Modifier = Modifier,
    content: (@Composable () -> Unit)? = null,
) {
    val density = LocalDensity.current
    val backdrop = LocalDialogBackdrop.current.takeIf {
        LocalAdvancedMaterialEnabled.current && isRuntimeShaderSupported()
    }
    val nativeGlass = backdrop != null && usesMochiGlass()
    AuraMochiTheme {
        CompositionLocalProvider(LocalDensity provides density) {
            val sources = LocalGlassSources.current
            val materials = MochiTheme.materials
            if (backdrop != null && !nativeGlass) {
                MochiDialog(
                    visible = show,
                    onDismissRequest = onDismissRequest,
                    title = "",
                    actions = persistentListOf(),
                    modifier = modifier,
                    dismissOnOutsideTap = dismissOnOutsideTap,
                    dismissOnBack = dismissEnabled,
                    colors = MochiDialogDefaults.colors(container = Color.Transparent),
                ) {
                    DialogMaterialContent(backdrop, title, summary, content, actions, onDismissRequest)
                }
            } else {
                val dialogSources = if (nativeGlass && backdrop != null && sources.window == null) {
                    remember(sources, backdrop) { sources.copy(window = GlassSource(backdrop, backdrop)) }
                } else {
                    sources
                }
                CompositionLocalProvider(LocalGlassSources provides dialogSources) {
                    MochiMaterialsScope(materials.copy(alert = if (nativeGlass) MochiGlassDefaults.Thick else null)) {
                        MochiDialog(
                            visible = show,
                            onDismissRequest = onDismissRequest,
                            title = title,
                            message = summary,
                            actions = actions,
                            modifier = modifier,
                            dismissOnOutsideTap = dismissOnOutsideTap,
                            dismissOnBack = dismissEnabled,
                            content = content?.let { body ->
                                {
                                    Column(Modifier.fillMaxWidth().dialogBodyInsets(), content = { body() })
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

private fun Modifier.dialogBodyInsets() = layout { measurable, constraints ->
    // Match Mochi's action insets when the caller provides its own buttons in the body slot.
    val side = (DialogBodyInset - MochiDialogDefaults.ButtonInset).roundToPx()
    val bottom = DialogActionSpacing.roundToPx()
    val body = measurable.measure(constraints.offset(horizontal = side * 2, vertical = bottom))
    layout(constraints.constrainWidth(body.width - side * 2), constraints.constrainHeight(body.height - bottom)) {
        body.placeRelative(-side, 0)
    }
}

@Composable
private fun DialogMaterialContent(
    backdrop: Backdrop,
    title: String,
    summary: String?,
    content: (@Composable () -> Unit)?,
    actions: ImmutableList<MochiDialogAction>,
    onDismissRequest: () -> Unit,
) {
    val colors = MochiDialogDefaults.colors()
    val inset = MochiDialogDefaults.ButtonInset
    val cornerRadius = MochiDialogDefaults.ButtonHeight / 2 + inset
    val shape = remember(cornerRadius) { MochiRoundedRectangle(cornerRadius) }
    val lensShape = remember(cornerRadius) { RoundedRectangle(cornerRadius) }
    val glass = when {
        usesHyperGlass() -> Modifier.hyperGlassSurface(
            backdrop, RoundedCornerShape(cornerRadius), GlassDialogDefaults.material(), GlassDialogDefaults.stroke(),
            shadow = null, fill = colors.container,
        )
        usesSoftGlass() -> Modifier.softGlassSurface(backdrop, shape, fill = colors.container, thick = true, shadow = null)
        else -> Modifier.drawLiquidGlassBackdrop(
            backdrop = backdrop,
            shape = { lensShape },
            thick = true,
            shadow = null,
            effects = {
                vibrancy()
                materialBlur(14.dp.toPx(), it)
                materialLens(16.dp.toPx(), 16.dp.toPx(), it, chromaticAberration = true)
            },
            onDrawSurface = { drawRect(colors.container.copy(alpha = it.alpha(.52f))) },
        )
    }
    // Mochi v0.3 gives the content slot 24 dp at the top and sides, and reserves
    // 20 dp plus the button inset below an empty action list. Paint through those margins.
    val bottomInset = DialogActionSpacing + inset
    Column(
        Modifier.fillMaxWidth().layout { measurable, constraints ->
            val side = DialogBodyInset.roundToPx()
            val bottom = bottomInset.roundToPx()
            val width = constraints.maxWidth + side * 2
            val surface = measurable.measure(Constraints.fixedWidth(width).copy(
                maxHeight = if (constraints.hasBoundedHeight) constraints.maxHeight + side + bottom else Constraints.Infinity,
            ))
            val contentHeight = constraints.constrainHeight((surface.height - side - bottom).coerceAtLeast(0))
            layout(constraints.maxWidth, contentHeight) { surface.placeRelative(-side, -side) }
        }.then(glass).padding(start = inset, end = inset, top = DialogBodyInset, bottom = inset),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val textMargin = Modifier.padding(horizontal = DialogBodyInset - inset)
        if (title.isNotEmpty()) MochiText(title, textMargin, style = MochiTheme.textStyles.navTitle, color = colors.title)
        summary?.let { MochiText(it, textMargin, style = MochiTheme.textStyles.bodyLarge, color = colors.message) }
        content?.invoke()
        if (actions.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(top = DialogActionSpacing - 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (action in actions) {
                    val style = if (action.role == MochiDialogActionRole.Primary) MochiButtonStyle.Filled else MochiButtonStyle.Tonal
                    MochiButton(
                        onClick = { action.onClick(); onDismissRequest() },
                        modifier = Modifier.weight(1f),
                        enabled = action.enabled,
                        style = style,
                        cornerRadius = MochiDialogDefaults.ButtonHeight / 2,
                        minHeight = MochiDialogDefaults.ButtonHeight,
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        behavior = MochiButtonDefaults.behavior(follow = 0.dp, maxGrow = 3.dp),
                    ) {
                        val color = if (action.role == MochiDialogActionRole.Destructive) colors.destructive else MochiContentColor.current
                        MochiText(action.label, color = color, style = MochiTheme.textStyles.navTitle, maxLines = 1)
                    }
                }
            }
        }
    }
}

@Composable
fun WindowDialog(
    show: Boolean,
    title: String? = null,
    summary: String? = null,
    onDismissRequest: () -> Unit,
    onDismissFinished: (() -> Unit)? = null,
    dismissEnabled: Boolean = true,
    content: @Composable () -> Unit,
) {
    val currentShow by rememberUpdatedState(show)
    val currentOnDismissFinished by rememberUpdatedState(onDismissFinished)
    AuraDialog(
        show, title.orEmpty(), summary, onDismissRequest,
        dismissOnOutsideTap = dismissEnabled,
        dismissEnabled = dismissEnabled,
        content = {
            DisposableEffect(Unit) {
                onDispose { if (!currentShow) currentOnDismissFinished?.invoke() }
            }
            CompositionLocalProvider(
                LocalDismissState provides onDismissRequest,
                LocalMochiDialogContent provides true,
                content = content,
            )
        },
    )
}

@Composable
internal fun AuraNoticeDialog(
    show: Boolean,
    title: String,
    summary: String?,
    onDismissRequest: () -> Unit,
) {
    AuraDialog(
        show, title, summary, onDismissRequest,
        dismissOnOutsideTap = false,
        actions = persistentListOf(MochiDialogAction(tr("ok", "确定"), MochiDialogActionRole.Primary)),
    )
}

@Composable
internal fun AuraConfirmationDialog(
    show: Boolean,
    title: String,
    summary: String?,
    confirmLabel: String,
    onDismissRequest: () -> Unit,
    destructive: Boolean = false,
    cancelLabel: String = tr("cancel", "取消"),
    confirmEnabled: Boolean = true,
    blurTransition: Boolean = false,
    onConfirm: () -> Unit,
) {
    val motion = if (blurTransition) {
        val blur by animateFloatAsState(
            targetValue = if (show) 0f else 8f,
            animationSpec = tween(215, delayMillis = if (show) 48 else 0),
            label = "confirmationBlur",
        )
        Modifier.graphicsLayer {
            val radius = blur.dp.toPx()
            renderEffect = if (radius > .5f) BlurEffect(radius, radius, TileMode.Clamp) else null
        }
    } else Modifier
    AuraDialog(
        show, title, summary, onDismissRequest,
        dismissOnOutsideTap = true,
        modifier = motion,
        actions = persistentListOf(
            MochiDialogAction(cancelLabel, MochiDialogActionRole.Cancel),
            MochiDialogAction(
                label = confirmLabel,
                role = if (destructive) MochiDialogActionRole.Destructive else MochiDialogActionRole.Primary,
                enabled = confirmEnabled,
                onClick = onConfirm,
            ),
        ),
    )
}

@Composable
fun GlassDialogButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    content: @Composable RowScope.() -> Unit,
) {
    if (LocalMochiDialogContent.current) {
        val primary = colors == ButtonDefaults.buttonColorsPrimary()
        val style = if (primary) MochiButtonStyle.Filled else MochiButtonStyle.Tonal
        val defaults = MochiButtonDefaults.colors(style)
        val mochiColors = if (primary || colors == ButtonDefaults.buttonColors()) {
            defaults
        } else {
            defaults.copy(
                container = colors.color,
                content = colors.contentColor,
                disabledContainer = colors.disabledColor,
                disabledContent = colors.disabledContentColor,
            )
        }
        MochiButton(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            style = style,
            colors = mochiColors,
            cornerRadius = MochiDialogDefaults.ButtonHeight / 2,
            minHeight = MochiDialogDefaults.ButtonHeight,
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
            behavior = MochiButtonDefaults.behavior(follow = 0.dp, maxGrow = 3.dp, yieldToScroll = true),
        ) {
            CompositionLocalProvider(LocalContentColor provides MochiContentColor.current) { content() }
        }
        return
    }
    when (LocalAppUiStyle.current) {
        AppUiStyle.MATERIAL -> {
            val isPrimary = colors == ButtonDefaults.buttonColorsPrimary()
            MaterialExpressiveButton(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                primary = isPrimary,
                colors = if (isPrimary || colors == ButtonDefaults.buttonColors()) null else colors,
                content = content,
            )
            return
        }
        AppUiStyle.ONE -> {
            val isPrimary = colors == ButtonDefaults.buttonColorsPrimary()
            OneUiButton(
                onClick = onClick,
                modifier = modifier,
                enabled = enabled,
                primary = isPrimary,
                colors = if (isPrimary || colors == ButtonDefaults.buttonColors()) null else colors,
                content = content,
            )
            return
        }
        AppUiStyle.HYPER -> Unit
    }
    top.yukonga.miuix.kmp.basic.Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        cornerRadius = 999.dp,
        colors = colors,
        content = content,
    )
}
