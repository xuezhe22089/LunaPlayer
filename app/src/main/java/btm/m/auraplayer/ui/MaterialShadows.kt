// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.shadow.Shadow as ComposeShadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.ui.navigation.NavigationMaterial
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import top.yukonga.miuix.kmp.material.GlassShadow

internal val NavigationMaterial.hasCustomShadowGeometry: Boolean
    get() = shadowRadius != 100 || shadowOffset != 100

internal fun Shadow.withMaterialShadow(material: NavigationMaterial): Shadow? {
    if (material.shadowOpacity == 0 || alpha == 0f) return null
    if (material.shadowOpacity == 100 && !material.hasCustomShadowGeometry) return this
    return copy(
        radius = radius * (material.shadowRadius / 100f),
        offset = DpOffset(offset.x, offset.y * (material.shadowOffset / 100f)),
        color = color.copy(alpha = material.shade(color.alpha * alpha)),
        alpha = 1f,
    )
}

internal fun InnerShadow.withMaterialShadow(material: NavigationMaterial): InnerShadow? {
    if (material.shadowOpacity == 0 || alpha == 0f) return null
    if (material.shadowOpacity == 100 && !material.hasCustomShadowGeometry) return this
    return copy(
        radius = radius * (material.shadowRadius / 100f),
        offset = DpOffset(offset.x, offset.y * (material.shadowOffset / 100f)),
        color = color.copy(alpha = material.shade(color.alpha * alpha)),
        alpha = 1f,
    )
}

internal fun GlassShadow.withMaterialShadow(material: NavigationMaterial): GlassShadow? {
    if (material.shadowOpacity == 0) return null
    if (material.shadowOpacity == 100 && !material.hasCustomShadowGeometry) return this
    return copy(
        color = color.copy(alpha = material.shade(color.alpha)),
        radius = radius * (material.shadowRadius / 100f),
        offsetY = offsetY * (material.shadowOffset / 100f),
    )
}

internal fun Modifier.materialDropShadow(shape: Shape, shadow: Shadow): Modifier = dropShadow(
    shape,
    ComposeShadow(radius = shadow.radius, color = shadow.color, offset = shadow.offset, alpha = shadow.alpha),
)

internal fun Modifier.materialElevationShadow(
    shape: Shape,
    elevation: Dp,
    color: Color,
    material: NavigationMaterial,
): Modifier {
    if (material.shadowOpacity == 0) return this
    val tint = color.copy(alpha = material.shade(color.alpha))
    if (!material.hasCustomShadowGeometry) {
        return shadow(elevation, shape, clip = false, ambientColor = tint, spotColor = tint)
    }
    return dropShadow(
        shape,
        ComposeShadow(
            radius = elevation * (material.shadowRadius / 100f),
            // Match the lighter appearance of an elevation shadow.
            color = tint.copy(alpha = tint.alpha * .2f),
            offset = DpOffset(0.dp, elevation * .5f * (material.shadowOffset / 100f)),
        ),
    )
}
