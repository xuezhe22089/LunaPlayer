// SPDX-License-Identifier: AGPL-3.0-or-later
// Copyright 2026 btm_m
@file:Suppress("INVISIBLE_REFERENCE", "INVISIBLE_MEMBER")

package btm.m.auraplayer.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.layout.DialogDefaults
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.theme.Colors
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.basic.MochiBarIconButton
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetContent
import ui.feice.mochi.basic.MochiSheetDetent
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiSheetScaffold
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.anim.MochiMotionTokens
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.list.MochiListCard
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListColors
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.navigation.MochiNavDefaults
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiNavigator
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.theme.MochiColorScheme
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.LocalMochiTextStyles
import ui.feice.mochi.theme.LocalTextStyle
import ui.feice.mochi.theme.MochiTheme

internal val LocalAuraSheetBackground = staticCompositionLocalOf { Color.Unspecified }
internal val LocalAuraSheetBottomInset = staticCompositionLocalOf { 0.dp }
private const val AuraSheetRootRoute = "aura.sheet.root"
private const val AuraSheetMenuRoute = "aura.sheet.menu"

internal object AuraSheetSystemBars {
    private class Entry(val lightNavigationBars: Boolean)

    private val entries = mutableStateListOf<Entry>()

    val lightNavigationBars: Boolean?
        get() = entries.lastOrNull()?.lightNavigationBars

    fun push(lightNavigationBars: Boolean): Any = Entry(lightNavigationBars).also { entries.add(it) }

    fun remove(token: Any) {
        entries.remove(token)
    }
}

@Composable
internal fun PaddingValues.withSheetBottomInset(): PaddingValues {
    val bottom = LocalAuraSheetBottomInset.current
    if (bottom <= 0.dp) return this
    val layoutDirection = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(layoutDirection),
        top = calculateTopPadding(),
        end = calculateEndPadding(layoutDirection),
        bottom = calculateBottomPadding() + bottom,
    )
}

@Composable
internal fun AuraMochiSheetContent(
    modifier: Modifier = Modifier,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val bottomInset = LocalAuraSheetBottomInset.current
    if (bottomInset <= 0.dp) {
        MochiSheetContent(
            modifier = modifier,
            verticalArrangement = verticalArrangement,
            content = content,
        )
    } else {
        MochiSheetContent(
            modifier = modifier,
            verticalArrangement = Arrangement.Top,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = bottomInset),
                verticalArrangement = verticalArrangement,
                content = content,
            )
        }
    }
}

@Composable
internal fun AuraMochiSheetScaffold(
    header: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    scrollState: ScrollState = rememberScrollState(),
    contentPadding: PaddingValues? = null,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val bottomInset = LocalAuraSheetBottomInset.current
    if (contentPadding != null) {
        MochiSheetScaffold(
            header = header,
            modifier = modifier,
            scrollState = scrollState,
            contentPadding = contentPadding.withSheetBottomInset(),
            verticalArrangement = verticalArrangement,
            content = content,
        )
    } else if (bottomInset <= 0.dp) {
        MochiSheetScaffold(
            header = header,
            modifier = modifier,
            scrollState = scrollState,
            contentPadding = null,
            verticalArrangement = verticalArrangement,
            content = content,
        )
    } else {
        MochiSheetScaffold(
            header = header,
            modifier = modifier,
            scrollState = scrollState,
            contentPadding = null,
            verticalArrangement = Arrangement.Top,
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = bottomInset),
                verticalArrangement = verticalArrangement,
                content = content,
            )
        }
    }
}

private class AuraSheetPage(
    val title: String,
    val content: @Composable ColumnScope.(onBack: () -> Unit) -> Unit,
)

private val LocalAuraSheetPageOpen =
    staticCompositionLocalOf<((AuraSheetPage) -> Unit)?> { null }

@Composable
internal fun MochiSheetListRow(
    title: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    subtitle: String? = null,
    value: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    chevron: Boolean = false,
    checked: Boolean = false,
    loading: Boolean = false,
    enabled: Boolean = true,
    destructive: Boolean = false,
    titleTrailing: (@Composable () -> Unit)? = null,
    status: (@Composable () -> Unit)? = null,
    leadingStyle: MochiListLeadingStyle = MochiListLeadingStyle.Tile,
    leadingSize: Dp = MochiListDefaults.LeadingSize,
    colors: MochiListColors? = null,
) {
    val rowColors = colors ?: MochiListDefaults.colors(accent = MochiTheme.colorScheme.onSurfaceVariant)
    MochiListRow(
        title = title,
        modifier = modifier,
        onClick = onClick,
        subtitle = subtitle,
        value = value,
        leading = leading,
        trailing = trailing,
        chevron = chevron,
        checked = checked,
        loading = loading,
        enabled = enabled,
        destructive = destructive,
        colors = rowColors,
        titleTrailing = titleTrailing,
        status = status,
        leadingStyle = leadingStyle,
        leadingSize = leadingSize,
    )
}

@Composable
internal fun AuraInputSheet(
    show: Boolean,
    title: String?,
    onDismissRequest: () -> Unit,
    onConfirm: () -> Unit,
    summary: String? = null,
    confirmEnabled: Boolean = true,
    confirmLabel: String = tr("ok", "确定"),
    dismissEnabled: Boolean = true,
    showHeaderActions: Boolean = true,
    initiallyExpanded: Boolean = false,
    content: @Composable () -> Unit,
) {
    AuraMochiSheet(show, onDismissRequest, dismissEnabled, initiallyExpanded = initiallyExpanded) {
        if (showHeaderActions) {
            AuraMochiSheetHeader(
                title = title.orEmpty(),
                onClose = onDismissRequest,
                onConfirm = onConfirm,
                closeEnabled = dismissEnabled,
                confirmEnabled = confirmEnabled,
                confirmLabel = confirmLabel,
            )
        } else {
            MochiSheetHeader(title.orEmpty())
        }
        AuraMochiSheetContent(
            modifier = Modifier.align(Alignment.CenterHorizontally)
                .widthIn(max = DialogDefaults.MaxWidth)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            summary?.let {
                Text(it, color = MochiTheme.colorScheme.onSurfaceVariant, style = MochiTheme.textStyles.bodyMedium)
            }
            content()
            if (!showHeaderActions) {
                MochiButton(onConfirm, Modifier.fillMaxWidth(), enabled = confirmEnabled) { Text(confirmLabel) }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AuraMochiSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    dismissEnabled: Boolean = true,
    onDismissFinished: (() -> Unit)? = null,
    containerColor: Color = Color.Unspecified,
    initiallyExpanded: Boolean = false,
    navigator: MochiNavigator? = null,
    expandForChild: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val sheet = rememberMochiSheetState(
        detents = listOf(MochiSheetDetent.Medium, MochiSheetDetent.Large),
        initial = if (initiallyExpanded) MochiSheetDetent.Large else MochiSheetDetent.Medium,
    )
    var mounted by remember { mutableStateOf(false) }

    LaunchedEffect(show) {
        if (show) sheet.show() else sheet.hide()
    }
    if (!show && !mounted) return

    LaunchedEffect(show, dismissEnabled) {
        if (show && !dismissEnabled) {
            // Mochi reports gesture dismissal after its animation and has no veto callback.
            snapshotFlow { sheet.isVisible }.collect { if (!it) sheet.show() }
        }
    }

    LaunchedEffect(show, expandForChild) {
        if (show && expandForChild && sheet.isVisible && !sheet.top.value.isNaN() &&
            sheet.top.value > sheet.largeTop + 0.5f
        ) {
            sheet.top.animateTo(sheet.largeTop, MochiMotionTokens.Present)
            if (sheet.isVisible) sheet.bottomFilled = true
        }
    }

    val contentDensity = LocalDensity.current
    AuraMochiTheme {
        val colors = MochiTheme.colorScheme
        val defaultBackground = MochiDefaults.sheetBackground()
        val background = when {
            containerColor != Color.Unspecified && containerColor.luminance() < .5f -> containerColor
            colors.isDark || defaultBackground.alpha < 1f ->
                if (containerColor == Color.Unspecified) defaultBackground else containerColor
            else -> lerp(
                lerp(Color.White, colors.onSurface, .05f),
                if (containerColor == Color.Unspecified) defaultBackground else containerColor,
                .15f,
            )
        }
        val sheetHasLightSurface = if (background.alpha >= 1f) {
            background.luminance() >= .5f
        } else {
            !colors.isDark
        }
        val coversNavigationBar by remember(sheet, initiallyExpanded) {
            derivedStateOf {
                sheet.isVisible && (sheet.largeness > .5f || (initiallyExpanded && sheet.top.value.isNaN()))
            }
        }
        DisposableEffect(coversNavigationBar, sheetHasLightSurface) {
            if (!coversNavigationBar) return@DisposableEffect onDispose {}
            val token = AuraSheetSystemBars.push(sheetHasLightSurface)
            onDispose { AuraSheetSystemBars.remove(token) }
        }
        MochiSheet(
            state = sheet,
            color = background,
            hideNavigationBar = false,
            navigator = navigator,
            onDismiss = {
                mounted = false
                if (show && !dismissEnabled) {
                    sheet.show()
                } else {
                    if (show) onDismissRequest()
                    onDismissFinished?.invoke()
                }
            },
        ) {
            SideEffect { mounted = true }
            val navInsets = WindowInsets.navigationBarsIgnoringVisibility
            val imeInsets = WindowInsets.ime
            val overlayDensity = LocalDensity.current
            val reclaimableNavPx = (navInsets.getBottom(overlayDensity) - imeInsets.getBottom(overlayDensity))
                .coerceAtLeast(0)
            val immersiveBottom by remember(sheet, initiallyExpanded) {
                derivedStateOf {
                    sheet.largeness > .5f || (initiallyExpanded && sheet.isVisible && sheet.top.value.isNaN())
                }
            }
            val bottomInsetDp = if (immersiveBottom) {
                with(contentDensity) { reclaimableNavPx.toDp() }
            } else {
                0.dp
            }
            // Mochi 0.3.0 applies bottom navigation bar padding to its inner Column even in Large detent;
            // reclaim that bottom band when expanded so scrollable content extends behind the nav bar.
            Column(
                modifier = Modifier
                    .layout { measurable, constraints ->
                        val navPx = navInsets.getBottom(this)
                        val imePx = imeInsets.getBottom(this)
                        val reclaimable = (navPx - imePx).coerceAtLeast(0)
                        val factor = if (initiallyExpanded && sheet.isVisible && sheet.top.value.isNaN()) {
                            1f
                        } else {
                            sheet.largeness.coerceIn(0f, 1f)
                        }
                        val extraBottom = (reclaimable * factor).roundToInt()
                        val childConstraints = if (constraints.hasBoundedHeight && extraBottom > 0) {
                            constraints.copy(maxHeight = constraints.maxHeight + extraBottom)
                        } else {
                            constraints
                        }
                        val placeable = measurable.measure(childConstraints)
                        val reportedHeight = if (constraints.hasBoundedHeight) {
                            placeable.height.coerceAtMost(constraints.maxHeight)
                        } else {
                            placeable.height
                        }
                        layout(placeable.width, reportedHeight) {
                            placeable.place(0, 0)
                        }
                    }
                    .fillMaxSize(),
            ) {
                // Mochi hosts the panel in a separate ComposeView with its own density.
                CompositionLocalProvider(
                    LocalDensity provides contentDensity,
                    LocalAuraSheetBackground provides background,
                    LocalAuraSheetBottomInset provides bottomInsetDp,
                ) {
                    content()
                }
            }
        }
    }
}

@Composable
internal fun sheetCardColor(preferred: Color): Color {
    val background = LocalAuraSheetBackground.current
    return if (background != Color.Unspecified && background.alpha == 1f && background.luminance() >= .5f) {
        Color.White
    } else {
        preferred
    }
}

@Composable
internal fun AuraSheetListCard(
    animateHeight: Boolean = true,
    content: @Composable () -> Unit,
) {
    MochiListCard(
        colors = MochiListDefaults.colors(container = sheetCardColor(MochiDefaults.groupedContainer())),
        showDividers = false,
        animateHeight = animateHeight,
        content = content,
    )
}

@Composable
internal fun AuraActionSheet(
    show: Boolean,
    onDismissRequest: () -> Unit,
    title: String? = null,
    dismissEnabled: Boolean = true,
    onDismissFinished: (() -> Unit)? = null,
    containerColor: Color = Color.Unspecified,
    initiallyExpanded: Boolean = false,
    contentPadding: PaddingValues? = null,
    spaceShortContent: Boolean = false,
    summary: String? = null,
    showCloseButton: Boolean = false,
    enableDropdownNavigation: Boolean = false,
    compactControls: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!enableDropdownNavigation) {
        AuraMochiSheet(show, onDismissRequest, dismissEnabled, onDismissFinished, containerColor, initiallyExpanded) {
            AuraActionSheetBody(
                title = title,
                dismissEnabled = dismissEnabled,
                contentPadding = contentPadding,
                spaceShortContent = spaceShortContent,
                summary = summary,
                showCloseButton = showCloseButton,
                onDismissRequest = onDismissRequest,
                content = content,
            )
        }
        return
    }

    val navigator = rememberMochiNavigator(AuraSheetRootRoute)
    var page by remember { mutableStateOf<AuraSheetPage?>(null) }
    LaunchedEffect(show) {
        if (!show) page = null
        if (page == null) navigator.popTo(0)
    }
    val openPage: (AuraSheetPage) -> Unit = { requested ->
        if (navigator.current == AuraSheetRootRoute) {
            page = requested
            navigator.push(AuraSheetMenuRoute)
        }
    }
    AuraMochiSheet(
        show = show,
        onDismissRequest = onDismissRequest,
        dismissEnabled = dismissEnabled,
        onDismissFinished = onDismissFinished,
        containerColor = containerColor,
        initiallyExpanded = initiallyExpanded,
        navigator = navigator,
        expandForChild = navigator.canPop,
    ) {
        val surface = LocalAuraSheetBackground.current
        val styles = MochiTheme.textStyles
        val controlStyles = if (compactControls) {
            styles.copy(
                body = styles.body.copy(fontSize = 15.sp, lineHeight = 20.sp),
                subhead = styles.subhead.copy(fontSize = 13.sp, lineHeight = 18.sp),
            )
        } else {
            styles
        }
        CompositionLocalProvider(
            LocalAuraSheetPageOpen provides openPage,
            LocalMochiTextStyles provides controlStyles,
            LocalTextStyle provides if (compactControls) {
                controlStyles.bodyLarge.copy(fontSize = 15.sp, lineHeight = 20.sp)
            } else {
                LocalTextStyle.current
            },
        ) {
            MochiNavHost(
                navigator = navigator,
                modifier = Modifier.fillMaxSize(),
                spec = MochiNavDefaults.spec(pushBackdrop = surface),
                windowGlass = false,
            ) { route ->
                if (route == AuraSheetMenuRoute) {
                    page?.let { activePage ->
                        key(activePage) {
                            MochiSheetSubpage(activePage) {
                                if (page === activePage && navigator.current == AuraSheetMenuRoute) {
                                    navigator.pop()
                                }
                            }
                        }
                    }
                } else {
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                        AuraActionSheetBody(
                            title = title,
                            dismissEnabled = dismissEnabled,
                            contentPadding = contentPadding,
                            spaceShortContent = spaceShortContent,
                            summary = summary,
                            showCloseButton = showCloseButton,
                            onDismissRequest = onDismissRequest,
                            content = content,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.AuraActionSheetBody(
    title: String?,
    dismissEnabled: Boolean,
    contentPadding: PaddingValues?,
    spaceShortContent: Boolean,
    summary: String?,
    showCloseButton: Boolean,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (showCloseButton) {
        AuraMochiSheetHeader(title.orEmpty(), onDismissRequest, onConfirm = null, closeEnabled = dismissEnabled)
    } else if (title != null) {
        MochiSheetHeader(title, Modifier.semantics { paneTitle = title })
    }
    val contentModifier = Modifier.align(Alignment.CenterHorizontally)
        .widthIn(max = DialogDefaults.MaxWidth)
        .padding(top = if (title == null) 6.dp else 0.dp)
    if (contentPadding == null) {
        AuraMochiSheetContent(
            modifier = contentModifier,
            verticalArrangement = Arrangement.spacedBy(0.dp),
        ) {
            summary?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    modifier = Modifier.padding(bottom = 12.dp),
                    color = MochiTheme.colorScheme.onSurfaceVariant,
                    style = MochiTheme.textStyles.bodyMedium,
                )
            }
            content()
        }
    } else {
        val spacingModifier = if (spaceShortContent) {
            Modifier.layout { measurable, constraints ->
                val body = measurable.measure(constraints)
                val topSpace = if (constraints.hasBoundedHeight) {
                    ((constraints.maxHeight - body.height) / 4).coerceIn(0, 64.dp.roundToPx())
                } else {
                    0
                }
                layout(body.width, body.height + topSpace) { body.placeRelative(0, topSpace) }
            }
        } else {
            Modifier
        }
        Column(
            modifier = contentModifier.fillMaxWidth()
                .then(spacingModifier)
                .verticalScroll(rememberScrollState())
                .padding(contentPadding.withSheetBottomInset()),
            content = content,
        )
    }
}

@Composable
private fun MochiSheetSubpage(
    page: AuraSheetPage,
    onBack: () -> Unit,
) {
    AuraMochiSheetScaffold(
        modifier = Modifier.fillMaxSize().background(LocalAuraSheetBackground.current),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        header = {
            AuraMochiSheetHeader(
                title = page.title,
                onClose = onBack,
                onBack = onBack,
                onConfirm = null,
            )
        },
    ) {
        page.content(this, onBack)
    }
}

@Composable
private fun MochiSheetMenuRows(items: List<DropdownItem>, onSelection: () -> Unit) {
    AuraSheetListCard {
        for (item in items) {
            MochiSheetListRow(
                title = item.text,
                checked = item.selected,
                enabled = item.enabled,
                leading = item.icon?.let { icon -> { icon(Modifier.size(28.dp)) } },
                onClick = {
                    item.onClick?.invoke()
                    onSelection()
                },
            )
        }
    }
}

@Composable
internal fun MochiSheetDropdown(
    items: List<DropdownItem>,
    title: String,
    enabled: Boolean = true,
    dismissOnSelection: Boolean = true,
    anchor: @Composable (onClick: () -> Unit, enabled: Boolean) -> Unit,
) {
    MochiSheetPageLink(title, enabled && items.isNotEmpty(), anchor) { onBack ->
        MochiSheetMenuRows(items) { if (dismissOnSelection) onBack() }
    }
}

@Composable
internal fun MochiSheetPageLink(
    title: String,
    enabled: Boolean,
    anchor: @Composable (onClick: () -> Unit, enabled: Boolean) -> Unit,
    content: @Composable ColumnScope.(onBack: () -> Unit) -> Unit,
) {
    var fallbackOpen by remember { mutableStateOf(false) }
    val openInParent = LocalAuraSheetPageOpen.current
    val latestContent by rememberUpdatedState(content)
    anchor(
        {
            if (enabled) {
                if (openInParent != null) {
                    openInParent(AuraSheetPage(title) { onBack -> latestContent(this, onBack) })
                } else {
                    fallbackOpen = true
                }
            }
        },
        enabled,
    )
    if (openInParent == null) {
        AuraMochiSheet(
            show = fallbackOpen,
            onDismissRequest = { fallbackOpen = false },
            initiallyExpanded = true,
        ) {
            MochiSheetSubpage(AuraSheetPage(title, content)) { fallbackOpen = false }
        }
    }
}

@Composable
internal fun MochiSheetChoice(
    title: String,
    items: List<String>,
    selectedIndex: Int,
    enabled: Boolean = true,
    showValueAsSubtitle: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    MochiSheetDropdown(
        items = items.mapIndexed { index, item ->
            DropdownItem(item, selected = index == selectedIndex, onClick = { onSelect(index) })
        },
        title = title,
        enabled = enabled,
    ) { toggle, available ->
        val selected = items.getOrNull(selectedIndex)
        MochiSheetListRow(
            title = title,
            subtitle = selected.takeIf { showValueAsSubtitle },
            value = selected.takeUnless { showValueAsSubtitle },
            chevron = true,
            enabled = available,
            onClick = toggle,
        )
    }
}

@Composable
internal fun AuraMochiSheetHeader(
    title: String,
    onClose: () -> Unit,
    onConfirm: (() -> Unit)?,
    closeEnabled: Boolean = true,
    confirmEnabled: Boolean = true,
    confirmLabel: String = tr("ok", "确定"),
    navigationIcon: (@Composable () -> Unit)? = null,
    onBack: (() -> Unit)? = null,
    trailingActions: (@Composable () -> Unit)? = null,
) {
    val navigationLabel = if (onBack == null) tr("close", "关闭") else tr("back_to_previous", "返回上一级")
    val barColors = MochiButtonDefaults.barColors()
    MochiSheetHeader(
        title = title,
        modifier = Modifier.semantics { if (title.isNotEmpty()) paneTitle = title },
        navigationIcon = navigationIcon ?: {
            MochiBarIconButton(
                onClick = onBack ?: onClose,
                enabled = closeEnabled,
                colors = barColors,
                modifier = Modifier.semantics { contentDescription = navigationLabel },
                navId = "sheet.leading",
                contentKey = if (onBack == null) "close" else "back",
            ) { SheetActionIcon(check = false, back = onBack != null) }
        },
        actions = trailingActions ?: onConfirm?.let { confirm ->
            {
                MochiBarIconButton(
                    onClick = confirm,
                    enabled = confirmEnabled,
                    colors = MochiButtonDefaults.colors(MochiButtonStyle.Filled),
                    modifier = Modifier.semantics { contentDescription = confirmLabel },
                    navId = "sheet.trailing",
                    contentKey = "confirm",
                ) { SheetActionIcon(check = true) }
            }
        },
    )
}

@Composable
private fun SheetActionIcon(check: Boolean, back: Boolean = false) {
    val color = LocalContentColor.current
    Canvas(Modifier.size(22.dp)) {
        fun segment(x1: Float, y1: Float, x2: Float, y2: Float) {
            fun x(fraction: Float) = size.width * if (back && layoutDirection == LayoutDirection.Rtl) 1f - fraction else fraction
            drawLine(
                color,
                Offset(x(x1), size.height * y1),
                Offset(x(x2), size.height * y2),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        if (check) {
            segment(.20f, .50f, .42f, .72f)
            segment(.42f, .72f, .81f, .30f)
        } else if (back) {
            segment(.61f, .24f, .35f, .50f)
            segment(.35f, .50f, .61f, .76f)
        } else {
            segment(.25f, .25f, .75f, .75f)
            segment(.25f, .75f, .75f, .25f)
        }
    }
}

@Composable
internal fun MochiFormField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    useLabelAsPlaceholder: Boolean = false,
    enabled: Boolean = true,
    singleLine: Boolean = false,
    maxLines: Int = if (singleLine) 1 else 6,
    secure: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (label.isNotEmpty() && !useLabelAsPlaceholder) {
            Text(label, style = MochiTheme.textStyles.bodyMedium, color = MochiTheme.colorScheme.onSurfaceVariant)
        }
        MochiTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.fillMaxWidth(),
            placeholder = label,
            enabled = enabled,
            singleLine = singleLine,
            maxLines = maxLines,
            secure = secure,
            clearButton = false,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
        )
    }
}

@Composable
internal fun AuraMochiTheme(content: @Composable () -> Unit) {
    // Mochi 0.3.0's generated defaults call a MaterialKolor 4.x constructor.
    val auraColors = MiuixTheme.colorScheme
    val colors = remember(auraColors) { auraColors.toMochiColors() }
    MochiTheme(colors = colors, systemBarAppearance = false, content = content)
}

private fun Colors.toMochiColors(): MochiColorScheme = MochiColorScheme(
    isDark = surface.luminance() < 0.5f,
    primary = primary,
    onPrimary = onPrimary,
    primaryContainer = primaryContainer,
    onPrimaryContainer = onPrimaryContainer,
    inversePrimary = primaryVariant,
    secondary = secondary,
    onSecondary = onSecondary,
    secondaryContainer = lerp(surface, onSurface.copy(alpha = 1f), if (surface.luminance() < .5f) .19f else .11f),
    onSecondaryContainer = onSurface.copy(alpha = 1f),
    tertiary = tertiaryContainer,
    onTertiary = onTertiaryContainer,
    tertiaryContainer = tertiaryContainer,
    onTertiaryContainer = onTertiaryContainer,
    background = background,
    onBackground = onBackground,
    surface = surface,
    onSurface = onSurface,
    surfaceVariant = surfaceVariant,
    onSurfaceVariant = onSurfaceVariantSummary,
    surfaceTint = primary,
    inverseSurface = onSurface,
    inverseOnSurface = surface,
    error = error,
    onError = onError,
    errorContainer = errorContainer,
    onErrorContainer = onErrorContainer,
    outline = outline,
    outlineVariant = dividerLine,
    scrim = Color.Black,
    shadow = Color.Black,
    surfaceBright = surface,
    surfaceDim = background,
    surfaceContainerLowest = background,
    surfaceContainerLow = surface,
    surfaceContainer = surfaceContainer,
    surfaceContainerHigh = surfaceContainerHigh,
    surfaceContainerHighest = surfaceContainerHighest,
)
