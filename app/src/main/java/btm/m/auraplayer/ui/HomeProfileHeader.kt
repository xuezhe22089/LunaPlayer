// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.OverscrollEffect
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberOverscrollEffect
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import btm.m.auraplayer.AuraViewModel
import btm.m.auraplayer.data.*
import coil3.compose.AsyncImage
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.effects.blur as backdropBlur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.blur.ProgressiveBlur
import top.yukonga.miuix.kmp.blur.layerBackdrop as miuixLayerBackdrop
import top.yukonga.miuix.kmp.blur.progressiveTextureBlur
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop as rememberMiuixLayerBackdrop
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import ui.feice.mochi.icons.MochiIonicon

internal data class HomeBannerProfile(val avatar: String, val name: String, val signature: String) {
    fun isVisible(style: LocalBannerStyle): Boolean =
        style != LocalBannerStyle.NONE || avatar.isNotBlank() || name.isNotBlank() || signature.isNotBlank()
}

internal fun homeBannerProfile(model: AuraViewModel, source: HomeBannerTarget): HomeBannerProfile = when (source) {
    HomeBannerTarget.LOCAL -> {
        val settings = model.settings.value
        val account = model.account.takeIf { model.cloudEnabled }
        HomeBannerProfile(
            settings.localAvatarPath.ifBlank { account?.avatar.orEmpty() },
            settings.localUserName.ifBlank { account?.nickname.orEmpty() },
            settings.localHomeSignature,
        )
    }
    HomeBannerTarget.NETEASE -> {
        val account = model.account
        HomeBannerProfile(
            account?.avatar.orEmpty(),
            account?.nickname ?: tr("netease", "网易云音乐"),
            if (account == null) tr("account_manage", "管理账号与连接") else "",
        )
    }
    HomeBannerTarget.QQ -> {
        val account = model.qqAccount
        HomeBannerProfile(
            qqAccountAvatar(account),
            account?.nickname ?: tr("qq_music", "QQ音乐"),
            if (account != null && account.userId > 0L) "QQ ${account.userId}" else tr("account_manage", "管理账号与连接"),
        )
    }
}

@Composable
internal fun HomeProfileHeader(
    avatarUri: String,
    displayName: String,
    signature: String,
    bannerStyle: LocalBannerStyle,
    bannerUri: String,
    styleConfig: LocalBannerStyleConfig,
    immersiveTopPadding: Dp,
    pageMargin: Dp,
    motionPlayMode: BannerMotionPlayMode = BannerMotionPlayMode.LOOP,
    pullState: ImmersiveHomePullState? = null,
    onClick: (() -> Unit)? = null,
) {
    val motionInfo by produceState(MotionPhotoInfo(), bannerUri) {
        value = MotionPhotoSupport.inspectAsync(bannerUri)
    }
    val supportsMotionBackdrop = bannerStyle == LocalBannerStyle.ROUNDED_CARD ||
        bannerStyle == LocalBannerStyle.IMMERSIVE ||
        bannerStyle == LocalBannerStyle.IMMERSIVE_GLASS ||
        bannerStyle == LocalBannerStyle.GLASS_POSTER
    val canReplayMotion = supportsMotionBackdrop &&
        bannerUri.isNotBlank() &&
        motionInfo.isDynamic &&
        motionPlayMode != BannerMotionPlayMode.OFF
    var replayNonce by remember(bannerUri, motionPlayMode) { mutableIntStateOf(0) }
    val effectiveOnClick: (() -> Unit)? = if (canReplayMotion) {
        { replayNonce++ }
    } else {
        onClick
    }
    val clickModifier = if (effectiveOnClick != null) Modifier.clickable(onClick = effectiveOnClick) else Modifier
    val layout = LocalAuraLayout.current
    val bannerTheme = rememberHomeBannerTheme(bannerUri)
    val adaptiveTextColors = rememberAdaptiveBannerTextColors(
        bannerUri = bannerUri,
        bannerStyle = bannerStyle,
        styleConfig = styleConfig,
        bannerTheme = bannerTheme,
    )
    val adaptiveHeight = resolveAdaptiveBannerHeightDp(
        style = bannerStyle,
        configuredHeightDp = styleConfig.heightDp,
        viewportHeightDp = layout.height,
        isLandscape = layout.landscape,
        isTablet = layout.tablet,
        immersiveTopPaddingDp = immersiveTopPadding.value,
    )
    when (bannerStyle) {
        LocalBannerStyle.NONE -> HomeProfileRow(
            avatarUri = avatarUri,
            displayName = displayName,
            signature = signature,
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp).then(clickModifier),
        )
        LocalBannerStyle.ROUNDED_CARD -> {
            val darkBanner = bannerUri.isNotBlank()
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp)
                    .heightIn(min = adaptiveHeight)
                    .clip(RoundedCornerShape(26.dp))
                    .then(clickModifier),
            ) {
                HomeBannerBackdrop(
                    bannerUri = bannerUri,
                    motionPlayMode = motionPlayMode,
                    replayNonce = replayNonce,
                    modifier = Modifier.matchParentSize(),
                )
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            if (darkBanner) {
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    0.32f to Color.Black.copy(alpha = 0.16f),
                                    1f to Color.Black.copy(alpha = 0.72f),
                                )
                            } else {
                                Brush.verticalGradient(
                                    0f to Color.Transparent,
                                    1f to MiuixTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                                )
                            },
                        ),
                )
                HomeProfileRow(
                    avatarUri = avatarUri,
                    displayName = displayName,
                    signature = signature,
                    titleColor = adaptiveTextColors.titleColor,
                    subtitleColor = adaptiveTextColors.subtitleColor,
                    avatarRingColor = adaptiveTextColors.avatarRingColor,
                    modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp),
                )
            }
        }
        LocalBannerStyle.IMMERSIVE -> {
            val topPad = if (immersiveTopPadding > 0.dp) immersiveTopPadding + 10.dp else 18.dp
            val horizontalPad = if (immersiveTopPadding > 0.dp) pageMargin else 0.dp
            Box(
                Modifier
                    .fillMaxWidth()
                    .immersivePullHeight(adaptiveHeight, pullState)
                    .then(clickModifier),
            ) {
                ImmersiveHomeBannerBackdrop(
                    bannerUri = bannerUri,
                    motionPlayMode = motionPlayMode,
                    replayNonce = replayNonce,
                    backgroundStyle = styleConfig.backgroundStyle,
                    pullState = pullState,
                    modifier = Modifier.matchParentSize(),
                )
                HomeProfileRow(
                    avatarUri = avatarUri,
                    displayName = displayName,
                    signature = signature,
                    titleColor = adaptiveTextColors.titleColor,
                    subtitleColor = adaptiveTextColors.subtitleColor,
                    avatarRingColor = adaptiveTextColors.avatarRingColor,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .padding(top = topPad, start = horizontalPad, end = horizontalPad, bottom = 26.dp),
                )
            }
        }
        LocalBannerStyle.IMMERSIVE_GLASS -> {
            val surface = MiuixTheme.colorScheme.surface
            val dark = surface.luminance() < .5f
            val glassBackdrop = rememberLayerBackdrop { drawRect(surface); drawContent() }
            val topPad = if (immersiveTopPadding > 0.dp) immersiveTopPadding + 14.dp else 18.dp
            val horizontalPad = if (immersiveTopPadding > 0.dp) pageMargin else 0.dp
            val cardShape = RoundedCornerShape(resolveLocalBannerGlassCorner(22.dp, styleConfig.glassCorner))
            Box(
                Modifier
                    .fillMaxWidth()
                    .immersivePullHeight(adaptiveHeight, pullState)
                    .then(clickModifier),
            ) {
                ImmersiveHomeBannerBackdrop(
                    bannerUri = bannerUri,
                    motionPlayMode = motionPlayMode,
                    replayNonce = replayNonce,
                    backgroundStyle = styleConfig.backgroundStyle,
                    pullState = pullState,
                    modifier = Modifier.matchParentSize().layerBackdrop(glassBackdrop),
                )
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(top = topPad, start = horizontalPad, end = horizontalPad, bottom = 22.dp)
                        .clip(cardShape)
                        .then(
                            homeLiquidGlassModifier(
                                backdrop = glassBackdrop,
                                shape = cardShape,
                                surface = surface,
                                dark = dark,
                                config = styleConfig,
                            ),
                        )
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                ) {
                    HomeProfileRow(
                        avatarUri = avatarUri,
                        displayName = displayName,
                        signature = signature,
                        titleColor = adaptiveTextColors.titleColor,
                        subtitleColor = adaptiveTextColors.subtitleColor,
                        avatarRingColor = adaptiveTextColors.avatarRingColor,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        LocalBannerStyle.GLASS_POSTER -> {
            val surface = MiuixTheme.colorScheme.surface
            val dark = surface.luminance() < .5f
            val posterBackdrop = rememberLayerBackdrop { drawRect(surface); drawContent() }
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp)
                    .heightIn(min = adaptiveHeight)
                    .clip(RoundedCornerShape(24.dp))
                    .then(clickModifier),
            ) {
                Box(Modifier.matchParentSize().layerBackdrop(posterBackdrop)) {
                    HomeBannerBackdrop(
                        bannerUri = bannerUri,
                        motionPlayMode = motionPlayMode,
                        replayNonce = replayNonce,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                val dockShape = RoundedCornerShape(resolveLocalBannerGlassCorner(18.dp, styleConfig.glassCorner))
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(top = 12.dp, start = 10.dp, end = 10.dp, bottom = 10.dp)
                        .clip(dockShape)
                        .then(
                            homeLiquidGlassModifier(
                                backdrop = posterBackdrop,
                                shape = dockShape,
                                surface = surface,
                                dark = dark,
                                config = styleConfig,
                            ),
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    HomeProfileRow(
                        avatarUri = avatarUri,
                        displayName = displayName,
                        signature = signature,
                        titleColor = adaptiveTextColors.titleColor,
                        subtitleColor = adaptiveTextColors.subtitleColor,
                        avatarRingColor = adaptiveTextColors.avatarRingColor,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
        LocalBannerStyle.AURORA_AMBIENT -> {
            val surface = MiuixTheme.colorScheme.surfaceContainer
            val dark = MiuixTheme.colorScheme.surface.luminance() < .5f
            val auraStart = bannerTheme.auraStart
            val auraEnd = bannerTheme.auraEnd
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp, bottom = 4.dp)
                    .heightIn(min = adaptiveHeight)
                    .clip(RoundedCornerShape(26.dp))
                    .background(surface)
                    .then(clickModifier),
                contentAlignment = Alignment.Center,
            ) {
                if (bannerUri.isNotBlank()) {
                    AsyncImage(
                        model = bannerUri,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer { alpha = if (dark) 0.34f else 0.28f; scaleX = 1.12f; scaleY = 1.12f }
                            .blur(28.dp),
                    )
                }
                Box(
                    Modifier
                        .matchParentSize()
                        .background(
                            Brush.linearGradient(
                                listOf(
                                    auraStart.copy(alpha = 0.45f),
                                    auraEnd.copy(alpha = 0.28f),
                                    Color.Transparent,
                                ),
                            ),
                        ),
                )
                Row(
                    Modifier.fillMaxWidth().padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HomeProfileRow(
                        avatarUri = avatarUri,
                        displayName = displayName,
                        signature = signature,
                        titleColor = adaptiveTextColors.titleColor,
                        subtitleColor = adaptiveTextColors.subtitleColor,
                        avatarRingColor = adaptiveTextColors.avatarRingColor,
                        modifier = Modifier.weight(1f),
                    )
                    if (bannerUri.isNotBlank()) {
                        AsyncImage(
                            model = bannerUri,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .padding(start = 12.dp)
                                .size(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.dp, MiuixTheme.colorScheme.onSurface.copy(alpha = 0.12f), RoundedCornerShape(14.dp)),
                        )
                    }
                }
            }
        }
    }
}

internal fun resolveAdaptiveBannerHeightDp(
    style: LocalBannerStyle,
    configuredHeightDp: Int,
    viewportHeightDp: Float,
    isLandscape: Boolean,
    isTablet: Boolean,
    immersiveTopPaddingDp: Float,
): Dp {
    if (style == LocalBannerStyle.NONE) return 0.dp
    val clamped = configuredHeightDp.coerceIn(LOCAL_BANNER_HEIGHT_DP_RANGE).toFloat()
    val viewportCap = when {
        isLandscape -> (viewportHeightDp * 0.56f).coerceAtLeast(120f)
        isTablet -> (viewportHeightDp * 0.42f).coerceAtLeast(220f)
        else -> (viewportHeightDp * 0.52f).coerceAtLeast(240f)
    }
    val styleMinFloor = when (style) {
        LocalBannerStyle.NONE -> 0f
        LocalBannerStyle.IMMERSIVE -> immersiveTopPaddingDp + 76f
        LocalBannerStyle.IMMERSIVE_GLASS -> immersiveTopPaddingDp + 96f
        LocalBannerStyle.GLASS_POSTER -> 124f
        LocalBannerStyle.ROUNDED_CARD -> 100f
        LocalBannerStyle.AURORA_AMBIENT -> 80f
    }
    val effectiveMax = maxOf(viewportCap, styleMinFloor)
    val scaled = when {
        isLandscape && (style == LocalBannerStyle.IMMERSIVE || style == LocalBannerStyle.IMMERSIVE_GLASS) -> clamped * 0.85f
        isLandscape -> clamped * 0.82f
        else -> clamped
    }
    return scaled.coerceIn(styleMinFloor, effectiveMax).dp
}

private const val IMMERSIVE_PULL_MAX_DP = 240f
private const val IMMERSIVE_PULL_BLUR_REF_DP = 116f
private const val IMMERSIVE_PULL_MAX_BLUR_DP = 18f
private const val IMMERSIVE_PULL_RESISTANCE = 0.56f
private const val IMMERSIVE_PULL_MAX_ZOOM = 0.26f

internal class ImmersiveHomePullState(
    private val scope: CoroutineScope,
    private val maxPullPx: Float,
    private val blurRefPx: Float,
    private val delegate: OverscrollEffect?,
) {
    private var rawPullPx = 0f
    private var pullSettleJob: Job? = null
    private var blurSettleJob: Job? = null
    private val _pullOffsetPx = mutableFloatStateOf(0f)
    private val _blurRadiusDp = mutableFloatStateOf(0f)

    val pullOffsetPx: Float
        get() = _pullOffsetPx.floatValue

    val blurRadiusDp: Float
        get() = _blurRadiusDp.floatValue

    fun zoomScale(heightPx: Float): Float {
        val pull = pullOffsetPx
        if (pull <= 0.01f) return 1f
        val progress = (pull / blurRefPx.coerceAtLeast(1f)).coerceIn(0f, 1.35f)
        val heightRatio = if (heightPx > 0f) (pull / heightPx) * 0.12f else 0f
        return 1f + progress * IMMERSIVE_PULL_MAX_ZOOM + heightRatio
    }

    private fun dampedPull(raw: Float): Float {
        if (raw <= 0f || maxPullPx <= 0f) return 0f
        val linear = raw * IMMERSIVE_PULL_RESISTANCE
        return maxPullPx * (linear / (maxPullPx + linear))
    }

    private fun inverseDampedPull(damped: Float): Float {
        if (damped <= 0f || maxPullPx <= 0f) return 0f
        val clamped = damped.coerceAtMost(maxPullPx * 0.96f)
        val linear = maxPullPx * clamped / (maxPullPx - clamped)
        return linear / IMMERSIVE_PULL_RESISTANCE
    }

    private fun targetBlurDp(dampedPx: Float): Float {
        if (dampedPx <= 0.5f || blurRefPx <= 0f) return 0f
        val p = (dampedPx / blurRefPx).coerceIn(0f, 1f)
        return (p * p * 0.35f + p * 0.65f) * IMMERSIVE_PULL_MAX_BLUR_DP
    }

    private fun cancelSettle() {
        pullSettleJob?.cancel()
        pullSettleJob = null
        blurSettleJob?.cancel()
        blurSettleJob = null
    }

    private fun updatePull(newRawPx: Float) {
        rawPullPx = newRawPx.coerceAtLeast(0f)
        val damped = dampedPull(rawPullPx)
        _pullOffsetPx.floatValue = damped
        _blurRadiusDp.floatValue = targetBlurDp(damped)
    }

    private fun releasePull() {
        rawPullPx = 0f
        cancelSettle()
        val startPull = _pullOffsetPx.floatValue
        val startBlur = _blurRadiusDp.floatValue
        if (startPull > 0.01f) {
            pullSettleJob = scope.launch {
                animate(
                    initialValue = startPull,
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 260f),
                ) { value, _ ->
                    _pullOffsetPx.floatValue = value.coerceAtLeast(0f)
                }
                _pullOffsetPx.floatValue = 0f
            }
        } else {
            _pullOffsetPx.floatValue = 0f
        }
        if (startBlur > 0.01f) {
            blurSettleJob = scope.launch {
                animate(
                    initialValue = startBlur,
                    targetValue = 0f,
                    animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
                ) { value, _ ->
                    _blurRadiusDp.floatValue = value.coerceAtLeast(0f)
                }
                _blurRadiusDp.floatValue = 0f
            }
        } else {
            _blurRadiusDp.floatValue = 0f
        }
    }

    val overscrollEffect: OverscrollEffect = object : OverscrollEffect {
        override val isInProgress: Boolean
            get() = _pullOffsetPx.floatValue > 0.01f || (delegate?.isInProgress == true)

        override val node: DelegatableNode
            get() = delegate?.node ?: super.node

        override fun applyToScroll(
            delta: Offset,
            source: NestedScrollSource,
            performScroll: (Offset) -> Offset,
        ): Offset {
            if (_pullOffsetPx.floatValue <= 0.01f && delegate?.isInProgress == true) {
                return delegate.applyToScroll(delta, source, performScroll)
            }
            if (delta.y < 0f && (_pullOffsetPx.floatValue > 0.01f || rawPullPx > 0.01f)) {
                if (source == NestedScrollSource.UserInput) {
                    if (pullSettleJob?.isActive == true || blurSettleJob?.isActive == true) {
                        cancelSettle()
                        rawPullPx = inverseDampedPull(_pullOffsetPx.floatValue)
                    }
                    val consumedPullY = maxOf(delta.y, -rawPullPx)
                    updatePull(rawPullPx + consumedPullY)
                    val remainingY = delta.y - consumedPullY
                    val scrolled = if (remainingY < -0.01f) {
                        val remaining = Offset(delta.x, remainingY)
                        delegate?.applyToScroll(remaining, source, performScroll) ?: performScroll(remaining)
                    } else {
                        Offset.Zero
                    }
                    return Offset(scrolled.x, consumedPullY + scrolled.y)
                }
                return Offset.Zero
            }
            if (delta.y > 0f) {
                if (source == NestedScrollSource.UserInput && (_pullOffsetPx.floatValue > 0.01f || rawPullPx > 0.01f)) {
                    if (pullSettleJob?.isActive == true || blurSettleJob?.isActive == true) {
                        cancelSettle()
                        rawPullPx = inverseDampedPull(_pullOffsetPx.floatValue)
                    }
                    updatePull(rawPullPx + delta.y)
                    return Offset(0f, delta.y)
                }
                val scrolled = performScroll(delta)
                val unconsumedY = delta.y - scrolled.y
                if (unconsumedY > 0.01f && source == NestedScrollSource.UserInput) {
                    if (pullSettleJob?.isActive == true || blurSettleJob?.isActive == true) {
                        cancelSettle()
                        rawPullPx = inverseDampedPull(_pullOffsetPx.floatValue)
                    }
                    updatePull(rawPullPx + unconsumedY)
                    return Offset(scrolled.x, delta.y)
                }
                return scrolled
            }
            return delegate?.applyToScroll(delta, source, performScroll) ?: performScroll(delta)
        }

        override suspend fun applyToFling(
            velocity: Velocity,
            performFling: suspend (Velocity) -> Velocity,
        ) {
            if (_pullOffsetPx.floatValue > 0.01f || rawPullPx > 0.01f) {
                releasePull()
                return
            }
            if (delegate != null) {
                delegate.applyToFling(velocity, performFling)
            } else {
                performFling(velocity)
            }
        }
    }
}

@Composable
internal fun rememberImmersiveHomePullState(enabled: Boolean): ImmersiveHomePullState? {
    if (!enabled) return null
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val delegate = rememberOverscrollEffect()
    val maxPullPx = with(density) { IMMERSIVE_PULL_MAX_DP.dp.toPx() }
    val blurRefPx = with(density) { IMMERSIVE_PULL_BLUR_REF_DP.dp.toPx() }
    return remember(scope, maxPullPx, blurRefPx, delegate) {
        ImmersiveHomePullState(scope, maxPullPx, blurRefPx, delegate)
    }
}

private fun Modifier.immersivePullHeight(
    minHeight: Dp,
    pullState: ImmersiveHomePullState?,
): Modifier {
    if (pullState == null) return heightIn(min = minHeight)
    return layout { measurable, constraints ->
        val extraPx = pullState.pullOffsetPx.roundToInt().coerceAtLeast(0)
        val baseMinPx = minHeight.roundToPx()
        val targetMinPx = (baseMinPx + extraPx).coerceAtMost(constraints.maxHeight)
        val placeable = measurable.measure(constraints.copy(minHeight = targetMinPx))
        layout(placeable.width, placeable.height) {
            placeable.placeRelative(0, 0)
        }
    }
}

@Composable
private fun ImmersiveHomeBannerBackdrop(
    bannerUri: String,
    motionPlayMode: BannerMotionPlayMode,
    replayNonce: Int = 0,
    backgroundStyle: HomeBackgroundStyle,
    pullState: ImmersiveHomePullState? = null,
    modifier: Modifier = Modifier,
) {
    val bannerTheme = rememberHomeBannerTheme(bannerUri)
    ImmersiveBannerSurfaceBackdrop(
        bannerTheme = bannerTheme,
        backgroundStyle = backgroundStyle,
        modifier = modifier,
    ) {
        Box(Modifier.fillMaxSize().clipToBounds()) {
            HomeBannerBackdrop(
                bannerUri = bannerUri,
                motionPlayMode = motionPlayMode,
                replayNonce = replayNonce,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (pullState != null) {
                            val scale = pullState.zoomScale(size.height)
                            if (scale != 1f) {
                                scaleX = scale
                                scaleY = scale
                                transformOrigin = TransformOrigin(0.5f, 0.38f)
                            }
                            val blurPx = pullState.blurRadiusDp.dp.toPx()
                            renderEffect = if (blurPx > 0.25f) {
                                BlurEffect(blurPx, blurPx, TileMode.Clamp)
                            } else {
                                null
                            }
                        }
                    },
            )
        }
    }
}

@Composable
internal fun ImmersiveBannerSurfaceBackdrop(
    bannerTheme: HomeBannerTheme,
    backgroundStyle: HomeBackgroundStyle = HomeBackgroundStyle.COLOR,
    modifier: Modifier = Modifier,
    backdropContent: @Composable BoxScope.() -> Unit,
) {
    val surface = MiuixTheme.colorScheme.surface
    val dark = surface.luminance() < .5f
    val accentMix = bannerTheme.heroMixTint
    val fadeTarget = when (backgroundStyle) {
        HomeBackgroundStyle.DEFAULT -> surface
        HomeBackgroundStyle.COLOR -> bannerTheme.surfaceColor
        HomeBackgroundStyle.COLOR_BLUR -> Color.Transparent
    }
    val heroBackdrop = rememberMiuixLayerBackdrop { drawContent() }
    val featheredModifier = if (backgroundStyle == HomeBackgroundStyle.COLOR_BLUR) {
        modifier
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Black,
                        0.42f to Color.Black,
                        0.54f to Color.Black.copy(alpha = 0.93f),
                        0.65f to Color.Black.copy(alpha = 0.78f),
                        0.76f to Color.Black.copy(alpha = 0.54f),
                        0.86f to Color.Black.copy(alpha = 0.28f),
                        0.94f to Color.Black.copy(alpha = 0.08f),
                        1f to Color.Transparent,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            }
    } else {
        modifier
    }
    Box(featheredModifier) {
        Box(Modifier.matchParentSize().miuixLayerBackdrop(heroBackdrop), content = backdropContent)
        if (LocalAdvancedMaterialEnabled.current) {
            Box(
                Modifier
                    .matchParentSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .progressiveTextureBlur(
                        backdrop = heroBackdrop,
                        shape = RectangleShape,
                        blurRadius = if (backgroundStyle == HomeBackgroundStyle.COLOR_BLUR) 7.5f else 5.8f,
                        gradient = ProgressiveBlur.Bottom.copy(startFraction = 0.22f, endFraction = 0.96f),
                    )
                    .drawWithContent {
                        drawContent()
                        drawRect(
                            Brush.verticalGradient(
                                0f to Color.Transparent,
                                0.26f to Color.Transparent,
                                0.40f to Color.White.copy(alpha = 0.12f),
                                0.54f to Color.White.copy(alpha = 0.38f),
                                0.68f to Color.White.copy(alpha = 0.68f),
                                0.82f to Color.White.copy(alpha = 0.90f),
                                0.94f to Color.White.copy(alpha = 0.98f),
                                1f to Color.White,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    },
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .background(
                    if (backgroundStyle == HomeBackgroundStyle.COLOR_BLUR) {
                        Brush.verticalGradient(
                            0f to surface.copy(alpha = if (dark) 0.10f else 0.16f),
                            0.14f to surface.copy(alpha = if (dark) 0.03f else 0.05f),
                            0.28f to accentMix.copy(alpha = 0f),
                            0.48f to accentMix.copy(alpha = 0.10f),
                            0.66f to lerp(accentMix, bannerTheme.surfaceColor, 0.35f).copy(alpha = 0.20f),
                            0.82f to bannerTheme.surfaceColor.copy(alpha = 0.14f),
                            0.93f to bannerTheme.surfaceColor.copy(alpha = 0.05f),
                            1f to bannerTheme.surfaceColor.copy(alpha = 0f),
                        )
                    } else {
                        Brush.verticalGradient(
                            0f to fadeTarget.copy(alpha = if (dark) 0.10f else 0.16f),
                            0.14f to fadeTarget.copy(alpha = if (dark) 0.03f else 0.05f),
                            0.26f to accentMix.copy(alpha = 0f),
                            0.40f to accentMix.copy(alpha = 0.07f),
                            0.54f to lerp(accentMix, fadeTarget, 0.28f).copy(alpha = 0.22f),
                            0.66f to lerp(accentMix, fadeTarget, 0.50f).copy(alpha = 0.44f),
                            0.78f to lerp(accentMix, fadeTarget, 0.74f).copy(alpha = 0.70f),
                            0.88f to lerp(accentMix, fadeTarget, 0.90f).copy(alpha = 0.89f),
                            0.95f to fadeTarget.copy(alpha = 0.97f),
                            1f to fadeTarget,
                        )
                    },
                ),
        )
    }
}

private fun resolveLocalBannerGlassCorner(baseRadius: Dp, cornerOffset: Int): Dp =
    if (cornerOffset < 0) {
        baseRadius * ((cornerOffset.coerceAtLeast(-64) + 64f) / 64f)
    } else {
        baseRadius + (cornerOffset.coerceAtMost(96) * 0.25f).dp
    }

@Composable
private fun homeLiquidGlassModifier(
    backdrop: Backdrop,
    shape: Shape,
    surface: Color,
    dark: Boolean,
    config: LocalBannerStyleConfig,
): Modifier {
    val advancedMaterial = LocalAdvancedMaterialEnabled.current
    if (!advancedMaterial || !isRuntimeShaderSupported()) {
        return Modifier.background(
            surface.copy(alpha = if (!advancedMaterial) 1f else (0.78f * config.glassOpacity / 100f).coerceIn(0.25f, 1f)),
            shape,
        )
    }
    val blurDp = (3f * config.glassBlur / 100f).dp
    val refractionHeightDp = (16f * config.glassRefraction / 100f).dp
    val refractionAmountDp = (28f * config.glassRefraction / 100f).dp
    val surfaceAlpha = (0.42f * config.glassOpacity / 100f).coerceIn(0f, 1f)
    val highlightAlpha = ((if (dark) 0.56f else 0.72f) * config.glassHighlight / 100f).coerceIn(0f, 1f)
    return Modifier.drawAppGlassBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            vibrancy()
            if (blurDp > 0.dp) backdropBlur(blurDp.toPx())
            if (refractionHeightDp > 0.dp && refractionAmountDp > 0.dp) {
                lens(
                    refractionHeightDp.toPx(),
                    refractionAmountDp.toPx(),
                    depthEffect = true,
                    chromaticAberration = config.glassDispersion,
                )
            }
        },
        highlight = { Highlight.Default.copy(alpha = highlightAlpha) },
        onDrawSurface = { drawRect(surface.copy(alpha = surfaceAlpha)) },
    )
}

@Composable
private fun HomeProfileRow(
    avatarUri: String,
    displayName: String,
    signature: String,
    modifier: Modifier = Modifier,
    titleColor: Color = Color.Unspecified,
    subtitleColor: Color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    avatarRingColor: Color = Color.Transparent,
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val avatarModifier = Modifier.size(46.dp).clip(CircleShape)
            .background(MiuixTheme.colorScheme.surfaceContainer)
            .border(1.dp, avatarRingColor, CircleShape)
        Box(avatarModifier, contentAlignment = Alignment.Center) {
            if (avatarUri.isNotBlank()) {
                Artwork(avatarUri, Modifier.fillMaxSize(), circular = true)
            } else {
                MochiIonicon("person", tint = MiuixTheme.colorScheme.primary, size = 21.dp)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                displayName.ifBlank { tr("welcome", "欢迎，").trimEnd(',', '，') },
                style = MiuixTheme.textStyles.title3,
                fontWeight = FontWeight.Bold,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (signature.isNotBlank()) {
                Text(signature, style = MiuixTheme.textStyles.body2, color = subtitleColor,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
