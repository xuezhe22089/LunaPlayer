// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.ui.navigation.NavigationStyle
import btm.m.auraplayer.ui.navigation.appleMusicTabIcon
import btm.m.auraplayer.ui.player.miniPlayerMaterial
import btm.m.auraplayer.ui.player.playerMorphSpring
import com.kyant.backdrop.Backdrop
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.blur.Backdrop as MiuixBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val SEARCH_GLASS_BLUR = 8.dp
internal val SEARCH_GLASS_REFRACTION = 40.dp

/** The dock button and the expanding surface share the player's material morph. */
@Composable
internal fun SearchEntrySurface(
    backdrop: Backdrop,
    navigationBackdrop: MiuixBackdrop?,
    style: String,
    radius: Dp,
    expansion: Float,
    modifier: Modifier,
    onClick: (() -> Unit)?,
) {
    val shape = RoundedCornerShape(radius)
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && onClick != null) .95f else 1f, playerMorphSpring)
    val view = LocalView.current
    Box(
        modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }.miniPlayerMaterial(
            backdrop, style, shape, expansion, searchPageSurfaceColor(),
            navigationBackdrop = navigationBackdrop,
            colorTransitionEnd = SEARCH_BUTTON_MATERIAL_END,
        ).clip(shape).then(
            if (onClick == null) Modifier else Modifier.clickable(
                interactionSource = interactions, indication = null, role = Role.Button,
            ) {
                if (style == NavigationStyle.HYPER_OS.preferenceValue) {
                    view.performAuraHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                }
                onClick()
            },
        ),
        contentAlignment = Alignment.Center,
    ) {
        val iconVisibility = 1f - (expansion / .16f).coerceIn(0f, 1f)
        Icon(
            appleMusicTabIcon(4),
            if (onClick != null) tr("category_search_open", "搜索音乐") else null,
            Modifier.size(24.dp).graphicsLayer {
                alpha = iconVisibility
                val blur = (1f - iconVisibility) * 5.dp.toPx()
                renderEffect = if (blur > .01f) BlurEffect(blur, blur, TileMode.Clamp) else null
            },
            tint = MiuixTheme.colorScheme.onSurface,
        )
    }
}
