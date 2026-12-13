package btm.m.auraplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import btm.m.auraplayer.ui.miuixHyperGlassSurface
import btm.m.auraplayer.ui.mochiGlassBackdrop
import btm.m.auraplayer.ui.rememberKyantBackdropFromMiuix
import btm.m.auraplayer.ui.softGlassSurface
import btm.m.auraplayer.ui.usesHyperGlass
import btm.m.auraplayer.ui.usesMochiGlass
import btm.m.auraplayer.ui.usesSoftGlass
import top.yukonga.miuix.kmp.blur.*
import top.yukonga.miuix.kmp.material.EdgeStrokes
import top.yukonga.miuix.kmp.material.GlassEdgeStrokes
import top.yukonga.miuix.kmp.material.drawEdgeStroke

/** All player menu surfaces share the same native MIUIX blur, Monet mixing and soft edge light. */
@Composable
internal fun Modifier.playerMenuMaterial(backdrop: Backdrop, tint: Color, radius: androidx.compose.ui.unit.Dp = 26.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    val isLight = tint.luminance() >= 0.5f
    if (!btm.m.auraplayer.ui.LocalAdvancedMaterialEnabled.current) {
        val fallbackBase = if (isLight) Color(0xFFF3F3F7) else Color(0xFF222226)
        val solidColor = if (tint.alpha >= .99f) tint else lerp(fallbackBase, tint.copy(alpha = 1f), tint.alpha)
        return background(solidColor, shape)
    }
    if (usesHyperGlass()) {
        return miuixHyperGlassSurface(backdrop, shape, fill = tint.copy(alpha = 1f))
    }
    if (usesSoftGlass()) {
        return softGlassSurface(rememberKyantBackdropFromMiuix(backdrop), shape, fill = tint, thick = true, dark = !isLight)
    }
    if (usesMochiGlass()) {
        return mochiGlassBackdrop(
            rememberKyantBackdropFromMiuix(backdrop), shape, thick = true, tint = tint.copy(alpha = .32f), dark = !isLight,
        )
    }
    val colors = BlurDefaults.blurColors(listOf(BlendColorEntry(tint.copy(alpha = if (isLight) .72f else .62f))), saturation = 1.12f)
    return drawBackdrop(
        backdrop,
        shape = { shape },
        effects = {
            blur(7.dp.toPx())
            blendColors(colors)
            noiseDither(.004f)
        },
        onDrawFront = {
            if (isLight) drawEdgeStroke(shape, EdgeStrokes.Default, alpha = .55f)
            else drawEdgeStroke(shape, GlassEdgeStrokes.MiddleDark, alpha = .32f)
        },
    )
}
