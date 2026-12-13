// SPDX-License-Identifier: AGPL-3.0-or-later

@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package btm.m.auraplayer.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.kyant.backdrop.Backdrop
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import ui.feice.mochi.basic.MochiAlign
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiOpenMode
import ui.feice.mochi.basic.MochiStyle
import ui.feice.mochi.basic.menu.AnchorTracker
import ui.feice.mochi.basic.menu.DropdownScroller
import ui.feice.mochi.basic.menu.MochiEngine
import ui.feice.mochi.basic.menu.MochiList
import ui.feice.mochi.basic.menu.MochiPx
import ui.feice.mochi.basic.menu.MorphCloseSeconds
import ui.feice.mochi.basic.menu.MorphFrame
import ui.feice.mochi.basic.menu.MorphOpenSeconds
import ui.feice.mochi.basic.menu.computeTarget
import ui.feice.mochi.basic.menu.morphBlur
import ui.feice.mochi.basic.menu.morphClose
import ui.feice.mochi.basic.menu.morphOpen
import ui.feice.mochi.basic.menu.rememberMochiEngine
import ui.feice.mochi.basic.mochiStyle
import ui.feice.mochi.effect.elastic.rememberMochiRubberBandState
import ui.feice.mochi.effect.elastic.rubberStretched
import ui.feice.mochi.effect.metaball.MochiBlob
import ui.feice.mochi.effect.metaball.MochiMetaballColors
import ui.feice.mochi.effect.metaball.MochiMetaballFrame
import ui.feice.mochi.effect.metaball.MochiMetaballShadow
import ui.feice.mochi.effect.metaball.drawMochiMetaball
import ui.feice.mochi.effect.metaball.rememberMochiMetaballRenderer
import ui.feice.mochi.gesture.MochiController
import ui.feice.mochi.overlay.InWindowOverlay
import ui.feice.mochi.shape.G2RectClipShape
import ui.feice.mochi.theme.MochiTheme
import ui.feice.mochi.utils.windowOriginOnScreen

private val MenuWidth = 272.dp
private val MenuRadius = 36.dp
private val ScreenMargin = 12.dp

@Composable
internal fun MochiToolbarDropdown(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    items: List<MochiItem>,
    onItemClick: (Int) -> Unit,
    onClosed: () -> Unit,
    initialFocusIndex: Int,
    backdrop: Backdrop?,
    buttonColor: Color,
    grouped: Boolean,
    description: String,
    trigger: @Composable (Modifier) -> Unit,
    glyphs: @Composable (Int) -> Unit,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val ink = MochiTheme.colorScheme.onSurface
    val panelColor = MochiTheme.colorScheme.surfaceContainerHigh
    val colors = MochiDropdownDefaults.iconDropdownColors(buttonColor, ink, panelColor)
    val align = if (direction == LayoutDirection.Ltr) MochiAlign.End else MochiAlign.Start
    val behavior = MochiDropdownDefaults.iconBehavior(align = align)
    val physics = MochiDropdownDefaults.physics()
    val rowHeight = with(density) { maxOf(50.dp, 21.sp.toPx().toDp() + 18.dp) * .8928f }
    val style: MochiStyle = remember(colors, behavior, physics, rowHeight) {
        mochiStyle(colors, behavior, physics, MenuWidth).copy(
            panelCornerRadius = MenuRadius,
            panelPadding = 10.dp,
            itemHeight = rowHeight,
        )
    }
    val source = remember { AnchorTracker() }
    val button = remember { AnchorTracker() }
    val motion = MochiTheme.motionScheme.menu
    val engine: MochiEngine = rememberMochiEngine(
        expanded = expanded,
        onExpandedChange = onExpandedChange,
        onItemClick = onItemClick,
        itemCount = items.size,
        style = style,
        motion = motion,
        dismissDelayMillis = behavior.dismissDelayMillis,
        anchorSize = { source.rect.size },
    )
    val controller: MochiController = engine.controller
    val currentExpanded by rememberUpdatedState(expanded)
    val currentSetExpanded by rememberUpdatedState(onExpandedChange)
    val currentItemClick by rememberUpdatedState(onItemClick)
    val currentClosed by rememberUpdatedState(onClosed)
    val scope = rememberCoroutineScope()
    val press: (Boolean) -> Unit = remember(engine, scope) {
        { down ->
            scope.launch { engine.press.animateTo(if (down) 1.06f else 1f, tween(140)) }
        }
    }
    val select: (Int) -> Unit = remember(view) {
        { index ->
            if (currentExpanded) {
                view.performAuraHapticFeedback(HapticFeedbackConstants.CONFIRM)
                currentItemClick(index)
            }
        }
    }
    LaunchedEffect(engine) {
        var opened = false
        snapshotFlow { currentExpanded || engine.overlayVisible }.collect { visible ->
            if (visible) {
                opened = true
            } else if (opened) {
                opened = false
                currentClosed()
            }
        }
    }

    val trackAnchor = expanded || engine.overlayVisible
    source.tracking = trackAnchor
    button.tracking = trackAnchor
    Box(
        Modifier.padding(horizontal = 2.dp)
            .onGloballyPositioned { source.update(Rect(it.positionInWindow() + view.windowOriginOnScreen(), it.size.toSize())) }
            .graphicsLayer { alpha = if (engine.overlayReady) 0f else 1f },
    ) {
        trigger(
            Modifier.onGloballyPositioned {
                button.update(Rect(it.positionInWindow() + view.windowOriginOnScreen(), it.size.toSize()))
            }.toolbarMenuButtonGesture(controller, { button.rect.topLeft }, { currentSetExpanded(true) }, press, select)
                .semantics {
                    role = Role.Button
                    contentDescription = description
                    onClick {
                        onExpandedChange(!currentExpanded)
                        true
                    }
                },
        )
    }
    if (engine.overlayVisible) {
        val anchor = source.observed()
        val triggerBounds = button.observed()
        InWindowOverlay(leaving = { !currentExpanded }) {
            CompositionLocalProvider(LocalDensity provides density, LocalLayoutDirection provides direction) {
                ToolbarDropdownOverlay(
                    engine, anchor, triggerBounds, items, initialFocusIndex, backdrop, grouped,
                    onDismiss = { currentSetExpanded(false) }, onSelect = select, glyphs = glyphs,
                )
            }
        }
    }
}

@Composable
private fun ToolbarDropdownOverlay(
    engine: MochiEngine,
    anchor: Rect,
    triggerBounds: Rect,
    items: List<MochiItem>,
    initialFocusIndex: Int,
    backdrop: Backdrop?,
    grouped: Boolean,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit,
    glyphs: @Composable (Int) -> Unit,
) {
    val view = LocalView.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val controller: MochiController = engine.controller
    val currentDismiss by rememberUpdatedState(onDismiss)
    val currentSelect by rememberUpdatedState(onSelect)
    val scroller: DropdownScroller = remember(controller, density) { DropdownScroller(controller, scope, density) }
    DisposableEffect(scroller) { onDispose { scroller.stop() } }
    var origin by remember { mutableStateOf(Offset.Unspecified) }
    var viewport by remember { mutableStateOf(Size.Zero) }
    Box(
        Modifier.fillMaxSize()
            .onGloballyPositioned {
                origin = it.positionInWindow() + view.windowOriginOnScreen()
                viewport = it.size.toSize()
            }
            .pointerInput(Unit) { detectTapGestures { currentDismiss() } },
        contentAlignment = AbsoluteAlignment.TopLeft,
    ) {
        if (origin == Offset.Unspecified || viewport == Size.Zero || anchor.width <= 0f) return@Box
        val source = anchor.translate(-origin)
        val menuButton = triggerBounds.translate(-origin)
        val insets = WindowInsets.safeDrawing
        val safeTop = insets.getTop(density).toFloat()
        val safeBottom = insets.getBottom(density).toFloat()
        val direction = LocalLayoutDirection.current
        val safeLeft = insets.getLeft(density, direction).toFloat()
        val safeRight = insets.getRight(density, direction).toFloat()
        val style: MochiStyle = engine.style
        val availableWidth = (viewport.width - safeLeft - safeRight).coerceAtLeast(1f)
        val menuWidth = with(density) {
            val fittedWidth = (availableWidth.toDp() - ScreenMargin * 2).coerceAtMost(MenuWidth)
            (fittedWidth * .8878f).coerceAtLeast(1.dp)
        }
        val px: MochiPx = remember(style, density, menuWidth) { MochiPx(style.copy(menuWidth = menuWidth), density) }
        val (safeTarget, upward) = computeTarget(
            source.translate(-safeLeft, 0f), Size(availableWidth, viewport.height), items.size,
            MochiOpenMode.Cover, px, matchAnchorWidth = false, safeTop = safeTop, safeBottom = safeBottom,
        )
        val target = safeTarget.translate(safeLeft, 0f)
        val listHeight = (target.height - px.panelPadding * 2).coerceAtLeast(1f)
        SideEffect {
            controller.panelOnScreen = target.translate(origin)
            controller.upward = upward
            controller.maxScroll = (items.size * px.itemHeight - listHeight).coerceAtLeast(0f)
            scroller.viewport = listHeight
        }
        LaunchedEffect(scroller) {
            val initialScroll = if (initialFocusIndex >= 0) {
                initialFocusIndex * px.itemHeight - (listHeight - px.itemHeight) / 2f
            } else 0f
            scroller.snapTo(initialScroll)
            engine.overlayReady = true
        }
        LaunchedEffect(scroller, target, origin) {
            snapshotFlow { controller.autoScroll && controller.pointer != null }.collectLatest { active ->
                if (!active) return@collectLatest
                var previousFrame = withFrameNanos { it }
                while (true) {
                    val frame = withFrameNanos { it }
                    val elapsed = (frame - previousFrame) / 1e9f
                    previousFrame = frame
                    val point = controller.pointer ?: continue
                    val panel = controller.panelOnScreen
                    if (controller.maxScroll <= 0f || point.x !in panel.left..panel.right) continue
                    val top = panel.top + px.panelPadding + px.itemHeight
                    val bottom = panel.bottom - px.panelPadding - px.itemHeight
                    val speed = when {
                        point.y < top && controller.scroll > 0f -> -(top - point.y) / px.itemHeight
                        point.y > bottom && controller.scroll < controller.maxScroll -> (point.y - bottom) / px.itemHeight
                        else -> 0f
                    }
                    if (point.y in panel.top..panel.bottom && speed != 0f) {
                        scroller.scrollByClamped(speed.coerceIn(-1f, 1f) * elapsed * px.itemHeight * 6f)
                        controller.track(point)
                    }
                }
            }
        }

        val rubber = rememberMochiRubberBandState(
            pointer = { controller.pointer },
            bounds = { controller.panelOnScreen },
            maxPull = style.rubberMax,
        )
        // Mochi supplies both moving shapes and their fusion radius. Aura supplies the surface materials.
        val morph by remember(engine, source, target, px, density, grouped) {
            derivedStateOf<MorphFrame> {
                val press = if (grouped) 1f else engine.press.value
                val half = Offset(source.width, source.height) * (press / 2f)
                val pressedSource = Rect(source.center - half, source.center + half)
                val start = if (press == 1f) source else pressedSource
                val closeFrom = engine.closeFrom
                if (closeFrom != null) {
                    val elapsed = (1f - engine.progress.value / closeFrom).coerceIn(0f, 1f) * MorphCloseSeconds
                    val openingTime = (closeFrom * MorphOpenSeconds).takeIf { closeFrom < 1f }
                    return@derivedStateOf morphClose(elapsed, openingTime, start, target, px.panelRadius, density.density)
                }
                morphOpen(engine.progress.value * MorphOpenSeconds, start, target, px.panelRadius, density.density)
            }
        }
        val panel by remember(engine, rubber, source, target, px, density) {
            derivedStateOf { morph.platter.rubberStretched(rubber.pull * (morph.settled * engine.elastic)) }
        }
        val dark = MochiTheme.colorScheme.isDark
        val renderer = rememberMochiMetaballRenderer()
        Box(Modifier.fillMaxSize().drawBehind {
            val f = morph
            if (backdrop != null && f.settled >= 1f) return@drawBehind
            val tint = lerp(style.buttonColor, style.panelColor, f.settled)
            val body = if (backdrop == null) tint else tint.copy(alpha = .48f * (1f - f.settled))
            val shadow = if (backdrop == null) {
                MochiMetaballShadow.elevated(this, 10.dp.toPx(), dark, f.settled)
            } else MochiMetaballShadow.None
            drawMochiMetaball(
                renderer,
                MochiMetaballFrame(MochiBlob(f.droplet, f.droplet.height / 2f), MochiBlob(panel, f.radius), f.blend),
                MochiMetaballColors(body, body, style.shadowColor),
                shadow,
                smoothing = style.g2Smoothing,
                glow = engine.glow.takeIf { backdrop == null },
                glowOrigin = origin,
            )
        })

        if (backdrop != null) {
            val corners = remember(source, target, px, density) {
                object : CornerSize {
                    override fun toPx(shapeSize: Size, density: Density): Float =
                        morph.radius.coerceIn(0f, shapeSize.minDimension / 2f)
                }
            }
            Box(Modifier.layoutInMenuFrame { panel }
                .graphicsLayer { alpha = morph.settled.coerceIn(0f, 1f) }
                .toolbarSurface(backdrop, style.panelColor, corners))
            val showDroplet by remember(source, target, px, density) { derivedStateOf { morph.glyphAlpha > .001f } }
            if (showDroplet) {
                Box(Modifier.layoutInMenuFrame { morph.droplet }
                    .graphicsLayer { alpha = morph.glyphAlpha }
                    .toolbarSurface(backdrop, style.buttonColor))
            }
        }
        Row(
            Modifier.absoluteOffset { source.topLeft.roundToIntOffset() }
                .size(with(density) { source.width.toDp() }, with(density) { source.height.toDp() })
                .graphicsLayer {
                    val f = morph
                    translationX = f.droplet.center.x - source.center.x
                    translationY = f.droplet.center.y - source.center.y
                    scaleX = f.droplet.width / source.width
                    scaleY = f.droplet.height / source.height
                    alpha = f.glyphAlpha
                    renderEffect = morphBlur(f.glyphBlur * density.density)
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(if (grouped) 2 else 1) { index ->
                Box(Modifier.weight(1f).size(MochiButtonDefaults.BarItemSize), contentAlignment = Alignment.Center) {
                    glyphs(index)
                }
            }
        }

        Box(
            Modifier.absoluteOffset { menuButton.topLeft.roundToIntOffset() }
                .size(with(density) { menuButton.width.toDp() }, with(density) { menuButton.height.toDp() })
                .pointerInput(Unit) { detectTapGestures { currentDismiss() } },
        )
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                clip = true
                shape = G2RectClipShape(panel, morph.radius, style.g2Smoothing)
            },
            contentAlignment = AbsoluteAlignment.TopLeft,
        ) {
            Box(
                Modifier.absoluteOffset { target.topLeft.roundToIntOffset() }
                    .size(with(density) { target.width.toDp() }, with(density) { target.height.toDp() })
                    .toolbarDropdownGestures(controller, scroller, { controller.panelOnScreen.topLeft }, { currentSelect(it) })
                    .graphicsLayer {
                        val f = morph
                        alpha = f.reveal
                        scaleX = f.contentScale
                        scaleY = f.contentScale
                        translationX = panel.center.x - target.center.x
                        translationY = panel.center.y - target.center.y
                        renderEffect = morphBlur(f.blur * density.density)
                    },
            ) {
                MochiList(
                    items = items,
                    selectedIndex = -1,
                    style = style,
                    px = px,
                    motion = MochiTheme.motionScheme.menu,
                    upward = upward,
                    hover = { controller.hover },
                    pointer = { controller.pointer },
                    contentOrigin = { controller.panelOnScreen.topLeft + Offset(px.panelPadding, px.panelPadding) },
                    effects = { 1f },
                    onSelect = onSelect,
                    modifier = Modifier.fillMaxSize().padding(style.panelPadding),
                    scroll = { controller.scroll },
                    window = (listHeight / px.itemHeight).toInt() + 3,
                )
            }
        }
    }
}

private fun Offset.roundToIntOffset(): IntOffset = IntOffset(x.roundToInt(), y.roundToInt())

private fun Modifier.layoutInMenuFrame(frame: () -> Rect): Modifier =
    absoluteOffset { frame().topLeft.roundToIntOffset() }.layout { measurable, constraints ->
        val bounds = frame()
        val width = bounds.width.roundToInt().coerceIn(1, constraints.maxWidth)
        val height = bounds.height.roundToInt().coerceIn(1, constraints.maxHeight)
        val child = measurable.measure(Constraints.fixed(width, height))
        layout(width, height) { child.place(0, 0) }
    }

private fun Modifier.toolbarDropdownGestures(
    controller: MochiController,
    scroller: DropdownScroller,
    origin: () -> Offset,
    onSelect: (Int) -> Unit,
): Modifier = pointerInput(controller, scroller) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false)
        val caught = scroller.stop()
        if (!caught) {
            controller.track(origin() + down.position)
        }
        down.consume()
        val velocity = VelocityTracker()
        velocity.addPosition(down.uptimeMillis, down.position)
        var scrolling = false
        try {
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                velocity.addPosition(change.uptimeMillis, change.position)
                if (!scrolling && controller.maxScroll > 0f && abs(change.position.y - down.position.y) > viewConfiguration.touchSlop) {
                    scrolling = true
                    controller.pointer = null
                    controller.hover = -1
                }
                if (scrolling) {
                    scroller.dragBy(change.position.y - change.previousPosition.y)
                } else if (!caught) {
                    controller.track(origin() + change.position)
                }
                change.consume()
                if (!change.pressed) {
                    when {
                        scrolling -> scroller.fling(-velocity.calculateVelocity().y)
                        caught -> scroller.settle()
                        controller.hover >= 0 -> onSelect(controller.hover)
                    }
                    break
                }
            }
        } finally {
            controller.pointer = null
            controller.hover = -1
        }
    }
}

private fun Modifier.toolbarMenuButtonGesture(
    controller: MochiController,
    origin: () -> Offset,
    onOpen: () -> Unit,
    onPress: (Boolean) -> Unit,
    onSelect: (Int) -> Unit,
): Modifier = pointerInput(controller, onPress, onSelect) {
    awaitEachGesture {
        val down = awaitFirstDown()
        val start = origin() + down.position
        controller.touchOnScreen = start
        down.consume()
        onPress(true)
        onOpen()
        try {
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                val point = origin() + change.position
                if (!controller.autoScroll && (point - start).getDistance() > viewConfiguration.touchSlop) {
                    controller.autoScroll = true
                }
                if (controller.autoScroll) controller.track(point)
                change.consume()
                if (!change.pressed) {
                    if (controller.autoScroll && controller.hover >= 0) onSelect(controller.hover)
                    break
                }
            }
        } finally {
            controller.autoScroll = false
            controller.pointer = null
            controller.hover = -1
            onPress(false)
        }
    }
}
