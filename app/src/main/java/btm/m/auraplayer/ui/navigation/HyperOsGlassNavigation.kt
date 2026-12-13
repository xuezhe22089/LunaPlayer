// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui.navigation

import android.view.HapticFeedbackConstants
import btm.m.auraplayer.ui.performAuraHapticFeedback
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.ui.auraTabImageVector
import btm.m.auraplayer.ui.hdrGlassHighlight
import btm.m.auraplayer.ui.rememberModuleNavigationMaterial
import btm.m.auraplayer.ui.tr
import btm.m.auraplayer.ui.translucentHyperGlass
import btm.m.auraplayer.ui.withMaterialShadow
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.material.EdgeStroke
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.sin

private val emptyIcon = ImageVector.Builder("Empty", 24.dp, 24.dp, 24f, 24f).build()

internal fun EdgeStroke.withNavigationHighlight(material: NavigationMaterial): EdgeStroke? {
    if (material.highlight == 0) return null
    val scale = material.highlight / 100f
    return copy(
        color = color.copy(alpha = material.light(color.alpha)),
        primary = primary.copy(intensity = primary.intensity * scale),
        secondary = secondary.copy(intensity = secondary.intensity * scale),
    )
}

@Composable
internal fun HyperOsGlassNavigation(
    tabIds: List<Int>,
    labels: List<String>,
    selectedIndex: Int,
    labelMode: LabelMode,
    height: Dp,
    backdrop: Backdrop?,
    accent: Color,
    modifier: Modifier = Modifier,
    onSelect: (Int) -> Unit,
) {
    val view = LocalView.current
    val recipe = rememberModuleNavigationMaterial(NavigationStyle.HYPER_OS.preferenceValue)
    val items = remember(tabIds, labels, labelMode) {
        tabIds.mapIndexed { index, id ->
            GlassNavigationItem(
                icon = if (labelMode == LabelMode.TEXT_ONLY) emptyIcon else auraTabImageVector(id),
                label = labels[index].takeUnless { labelMode == LabelMode.ICON_ONLY },
                contentDescription = labels[index],
            )
        }
    }
    GlassNavigationBar(
        items = items,
        selectedIndex = selectedIndex,
        onSelect = {
            view.performAuraHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
            onSelect(it)
        },
        backdrop = backdrop,
        modifier = modifier.hdrGlassHighlight({ CircleShape }) {
            if (backdrop == null) 0f else recipe.light(1f)
        },
        defaultWindowInsetsPadding = false,
        height = height,
        material = GlassNavigationBarDefaults.material().translucentHyperGlass(recipe),
        stroke = GlassNavigationBarDefaults.stroke().withNavigationHighlight(recipe),
        selectedColor = accent,
        shadow = GlassShadows.Float.takeIf { backdrop != null }?.withMaterialShadow(recipe),
    )
}

@Composable
internal fun HyperOsGlassSearchButton(
    backdrop: Backdrop?,
    size: Dp,
    closeProgress: Float,
    modifier: Modifier,
    enabled: Boolean,
    motionAlpha: Float,
    motionBlur: Dp,
    onClick: () -> Unit,
) {
    val view = LocalView.current
    val recipe = rememberModuleNavigationMaterial(NavigationStyle.HYPER_OS.preferenceValue)
    val color = MiuixTheme.colorScheme.onBackground
    val iconSize = GlassNavigationBarDefaults.IconSize
    val iconBlur = (sin(PI.toFloat() * closeProgress).coerceAtLeast(0f) * 5f).dp
    GlassIconButton(
        onClick = {
            if (enabled) {
                view.performAuraHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                onClick()
            }
        },
        modifier = modifier
            .graphicsLayer { alpha = motionAlpha }
            .blur(motionBlur, edgeTreatment = BlurredEdgeTreatment.Unbounded)
            .hdrGlassHighlight({ CircleShape }) { if (backdrop == null) 0f else recipe.light(1f) }
            .then(if (enabled) Modifier else Modifier.clearAndSetSemantics {}),
        inheritTopBarMaterial = false,
        backdrop = backdrop,
        material = GlassNavigationBarDefaults.material().translucentHyperGlass(recipe),
        size = size,
        fill = MiuixTheme.colorScheme.surfaceContainer,
        stroke = GlassNavigationBarDefaults.stroke().takeIf { backdrop != null }?.withNavigationHighlight(recipe),
        shadow = GlassShadows.Float.takeIf { backdrop != null }?.withMaterialShadow(recipe),
    ) {
        val closing = closeProgress >= .5f
        Icon(
            appleMusicTabIcon(4),
            if (closing) null else tr("category_search_open", "搜索音乐"),
            Modifier.size(iconSize).graphicsLayer { alpha = 1f - closeProgress }.blur(iconBlur),
            tint = color,
        )
        if (closeProgress > 0f) {
            Icon(
                MiuixIcons.Symbol.Close1.toImageVector(),
                if (closing) tr("category_search_close", "关闭搜索") else null,
                Modifier.size(iconSize).graphicsLayer { alpha = closeProgress }.blur(iconBlur),
                tint = color,
            )
        }
    }
}
