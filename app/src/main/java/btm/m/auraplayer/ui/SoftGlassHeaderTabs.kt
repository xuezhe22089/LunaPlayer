// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.ui.navigation.NavigationMaterial
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.shapes.Capsule
import kotlinx.collections.immutable.toImmutableList
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults

internal data class SoftGlassHeaderTabsColors(
    val surfaceTint: Color,
    val selectedContainer: Color,
    val selectedContent: Color,
    val unselectedContent: Color,
)

internal fun resolveSoftGlassHeaderTabsColors(
    surface: Color,
    surfaceContainer: Color,
    primary: Color,
    primaryContainer: Color,
    onSurface: Color,
    selectionOpacity: Int = 100,
    dynamicColorEnabled: Boolean = true,
): SoftGlassHeaderTabsColors {
    if (!dynamicColorEnabled) {
        return SoftGlassHeaderTabsColors(
            surfaceTint = surfaceContainer,
            selectedContainer = onSurface.copy(alpha = (.10f * selectionOpacity / 100f).coerceIn(0f, .88f)),
            selectedContent = onSurface,
            unselectedContent = onSurface,
        )
    }
    val dark = surface.luminance() < .5f
    val baseSelectedAlpha = if (dark) .46f else .38f
    return SoftGlassHeaderTabsColors(
        surfaceTint = lerp(surfaceContainer, primaryContainer, if (dark) .22f else .16f),
        selectedContainer = lerp(primaryContainer, primary, if (dark) .28f else .16f)
            .copy(alpha = (baseSelectedAlpha * selectionOpacity / 100f).coerceIn(0f, .88f)),
        selectedContent = primary,
        unselectedContent = onSurface.copy(alpha = .72f),
    )
}

@Composable
internal fun SoftGlassHeaderTabs(
    tabs: List<String>,
    selected: Int,
    scrollable: Boolean = false,
    navigationStyle: String = "",
    material: NavigationMaterial? = null,
    onSelected: (Int) -> Unit,
) {
    AuraSegmentedControl(
        tabs = tabs,
        selected = selected,
        modifier = Modifier.fillMaxWidth().padding(horizontal = LocalAuraLayout.current.pageMargin, vertical = 8.dp),
        height = 44.dp,
        scrollable = scrollable,
        navigationStyle = navigationStyle,
        material = material,
        onSelected = onSelected,
    )
}

@Composable
internal fun AuraSegmentedControl(
    tabs: List<String>,
    selected: Int,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalToolbarBackdrop.current,
    height: Dp = 40.dp,
    scrollable: Boolean = false,
    navigationStyle: String = "",
    material: NavigationMaterial? = null,
    onSelected: (Int) -> Unit,
) {
    if (tabs.isEmpty()) return
    val scheme = MiuixTheme.colorScheme
    val dark = scheme.surface.luminance() < .5f
    val colorStyle = LocalAppInterfaceStyle.current == AppInterfaceStyle.COLOR
    val glassSpec = material?.let {
        resolveFloatingGlassMaterialSpec(navigationStyle, it, dark, colorStyle)
    }
    val colors = resolveSoftGlassHeaderTabsColors(
        surface = scheme.surface,
        surfaceContainer = scheme.surfaceContainer,
        primary = scheme.primary,
        primaryContainer = scheme.primaryContainer,
        onSurface = scheme.onSurface,
        selectionOpacity = material?.selectionOpacity ?: 100,
        dynamicColorEnabled = LocalAuraColorStyle.current.isDynamicEnabled,
    )
    val surfaceTint by animateColorAsState(colors.surfaceTint, tween(320, easing = FastOutSlowInEasing), label = "tabsSurfaceTint")
    val shape = remember { Capsule() }
    val glass = if (backdrop != null && LocalAdvancedMaterialEnabled.current && isRuntimeShaderSupported()) Modifier.drawAppGlassBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            if (glassSpec != null) {
                blur(glassSpec.blurRadius.toPx())
                lens(
                    glassSpec.refractionHeight.toPx(),
                    glassSpec.refractionAmount.toPx(),
                    depthEffect = glassSpec.depthEffect,
                    chromaticAberration = glassSpec.chromaticAberration,
                )
            } else {
                materialBlur(3.dp.toPx(), it)
                materialLens(10.dp.toPx(), 24.dp.toPx(), it, depthEffect = true, chromaticAberration = true)
            }
        },
        highlight = { Highlight.Default.copy(alpha = glassSpec?.highlightAlpha ?: .62f) },
        shadow = null,
        onDrawSurface = { drawRect(surfaceTint.copy(alpha = glassSpec?.surfaceAlpha ?: it.alpha(.45f))) },
        parameters = if (material != null) DefaultGlobalMaterialParameters else globalMaterialParameters(),
    ) else null

    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val items = remember(tabs, rtl) { (if (rtl) tabs.asReversed() else tabs).toImmutableList() }
    val index = selected.coerceIn(tabs.indices)
    val visualIndex = if (rtl) tabs.lastIndex - index else index
    val select = { item: Int -> onSelected(if (rtl) tabs.lastIndex - item else item) }
    val onSelect by rememberUpdatedState(select)

    AuraMochiTheme {
        BoxWithConstraints(modifier.selectableGroup(), contentAlignment = Alignment.Center) {
            val estimatedPerSegment = remember(tabs) {
                val maxUnits = tabs.maxOfOrNull { label ->
                    label.sumOf { ch -> if (ch.code > 127) 2 else 1 }
                } ?: 4
                (maxUnits * 7.5f + 24f).coerceIn(72f, 112f).dp
            }
            val adaptiveTotalWidth = estimatedPerSegment * tabs.size
            val effectiveScrollable = scrollable && adaptiveTotalWidth > maxWidth
            val scroll = if (effectiveScrollable) rememberScrollState() else null
            val controlModifier = if (scroll != null) {
                val viewport = scroll.viewportSize
                val overflow = scroll.maxValue
                val inset = with(LocalDensity.current) { MochiSegmentInset.roundToPx() }
                LaunchedEffect(index, tabs.size, viewport, overflow, inset) {
                    if (viewport > 0 && overflow in 1 until Int.MAX_VALUE) {
                        val segment = (viewport + overflow - inset * 2f) / tabs.size
                        val center = inset + segment * (index + .5f)
                        val start = (center - segment / 2f).toInt()
                        val end = (center + segment / 2f).toInt()
                        val target = when {
                            start < scroll.value -> start
                            end > scroll.value + viewport -> end - viewport
                            else -> scroll.value
                        }
                        if (target != scroll.value) scroll.animateScrollTo(target.coerceIn(0, overflow))
                    }
                }
                Modifier.width(maxWidth).horizontalScroll(scroll).width(adaptiveTotalWidth.coerceAtLeast(maxWidth))
                    .scrollableSegmentTaps(scroll, tabs.size) { onSelect(it) }
            } else {
                Modifier.fillMaxWidth()
            }
            if (glass != null) Box(Modifier.matchParentSize().then(glass))
            MochiSegmentedControl(
                selectedIndex = visualIndex,
                onSelect = select,
                items = items,
                modifier = controlModifier,
                colors = MochiSegmentedDefaults.colors(
                    track = if (glass == null) surfaceTint else Color.Transparent,
                    thumb = colors.selectedContainer,
                    selectedContent = colors.selectedContent,
                    content = colors.unselectedContent,
                ),
                behavior = MochiSegmentedDefaults.behavior(
                    height = height,
                    segmentPadding = if (tabs.size >= 4) 6.dp else 8.dp,
                ),
            )
        }
    }
}

// Mochi consumes moves while a segment is pressed. Reserve drags for the viewport when it overflows.
private fun Modifier.scrollableSegmentTaps(
    scroll: ScrollState,
    count: Int,
    onTap: (Int) -> Unit,
): Modifier = pointerInput(scroll, count) {
    awaitEachGesture {
        val down = awaitFirstDown(pass = PointerEventPass.Initial)
        if (!scroll.canScrollForward && !scroll.canScrollBackward) return@awaitEachGesture
        down.consume()
        awaitPointerEvent(PointerEventPass.Final)
        val up = waitForUpOrCancellation(pass = PointerEventPass.Final) ?: return@awaitEachGesture
        val inset = MochiSegmentInset.roundToPx()
        val segment = (size.width - inset * 2f) / count
        if (segment > 0f) {
            up.consume()
            onTap(((up.position.x - inset) / segment).toInt().coerceIn(0, count - 1))
        }
    }
}

// Mochi 0.3.0 internally insets the first and last segment by this amount.
private val MochiSegmentInset = 2.dp
