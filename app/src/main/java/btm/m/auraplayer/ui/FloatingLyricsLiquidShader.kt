// SPDX-License-Identifier: AGPL-3.0-or-later
package btm.m.auraplayer.ui

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader

/**
 * Pure Android AGSL RuntimeShader for razor-sharp border-only diagonal rim highlight
 * (matching Aura Player's bottom nav bar & icon buttons) plus RenderNode Gaussian blur
 * helper for the in-app material preview card.
 */
internal object FloatingLyricsEdgeShaderSource {
    const val EDGE_HIGHLIGHT_AGSL = """
uniform float2 size;
uniform float2 origin;
uniform float radius;
uniform float density;
uniform float highlightScale;
uniform float lightAngle;
uniform float masterAlpha;

float2 safeNormal(float2 v) { return v / max(length(v), 0.0001); }

half4 main(float2 fragCoord) {
    float2 local = fragCoord - origin;
    float2 hs = size * 0.5;
    float2 cc = local - hs;
    float r = min(radius, min(hs.x, hs.y));
    float2 q = abs(cc) - (hs - r);
    float sd = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
    float edge = max(0.55 * density, 0.65);
    if (sd > edge) return half4(0.0);

    float rimWidth = max(1.35 * density, 1.4);
    float rimBand = (1.0 - smoothstep(0.0, rimWidth, -sd)) * (1.0 - smoothstep(-edge, edge, sd));
    if (rimBand <= 0.001) return half4(0.0);

    float2 s = mix(float2(-1.0), float2(1.0), step(float2(0.0), cc));
    float2 g = max(q, 0.0);
    if (length(g) > 0.0001) g = s * safeNormal(g);
    else g = s * (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));

    float2 lightDir = float2(cos(lightAngle), sin(lightAngle));
    float diag = dot(g, lightDir);
    float topLeft = pow(max(diag, 0.0), 1.35);
    float bottomRight = pow(max(-diag, 0.0), 1.75) * 0.62;
    float a = clamp(rimBand * (0.14 + 0.86 * topLeft + bottomRight) * highlightScale * 0.62 * masterAlpha, 0.0, 0.94);
    return half4(a, a, a, a);
}
"""
}

/** Draws crisp border-only diagonal rim highlight on Blur capsules (zero interior wash). */
internal class FloatingLyricsEdgeHighlightRenderer {
    private var shader: RuntimeShader? = null
    private var failed = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(
        canvas: Canvas,
        rect: RectF,
        cornerRadiusPx: Float,
        density: Float,
        highlightPercent: Int,
        masterAlpha: Float,
        lightAngleRad: Float = -2.3561945f, // top-left 45 deg diagonal
    ) {
        if (highlightPercent <= 0 || masterAlpha <= 0.003f || rect.width() <= 1f || rect.height() <= 1f) return
        val activeShader = ensureShader() ?: return
        activeShader.setFloatUniform("size", rect.width(), rect.height())
        activeShader.setFloatUniform("origin", rect.left, rect.top)
        activeShader.setFloatUniform("radius", cornerRadiusPx)
        activeShader.setFloatUniform("density", density)
        activeShader.setFloatUniform("highlightScale", highlightPercent / 100f)
        activeShader.setFloatUniform("lightAngle", lightAngleRad)
        activeShader.setFloatUniform("masterAlpha", masterAlpha.coerceIn(0f, 1f))
        paint.shader = activeShader
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        canvas.drawRect(rect.left, rect.top, rect.right, rect.bottom, paint)
    }

    private fun ensureShader(): RuntimeShader? {
        if (failed) return null
        shader?.let { return it }
        return runCatching {
            RuntimeShader(FloatingLyricsEdgeShaderSource.EDGE_HIGHLIGHT_AGSL).also { shader = it }
        }.onFailure { failed = true }.getOrNull()
    }
}

/** RenderNode Gaussian blur helper for the material preview card. */
internal class FloatingLyricsPreviewBlurRenderer {
    private val blurNode = RenderNode("FloatingLyricsPreviewBlur")
    private val clipPath = Path()

    fun drawBlurBackdrop(
        canvas: Canvas,
        sceneWidth: Int,
        sceneHeight: Int,
        cardRect: RectF,
        cornerRadiusPx: Float,
        blurRadiusPx: Float,
        recordBackdrop: (Canvas) -> Unit,
    ): Boolean {
        if (!canvas.isHardwareAccelerated || sceneWidth <= 0 || sceneHeight <= 0) return false
        blurNode.setPosition(0, 0, sceneWidth, sceneHeight)
        val rec = blurNode.beginRecording(sceneWidth, sceneHeight)
        recordBackdrop(rec)
        blurNode.endRecording()
        blurNode.setRenderEffect(
            if (blurRadiusPx > 0.5f) {
                RenderEffect.createBlurEffect(blurRadiusPx, blurRadiusPx, Shader.TileMode.CLAMP)
            } else {
                null
            },
        )
        val save = canvas.save()
        clipPath.reset()
        clipPath.addRoundRect(cardRect, cornerRadiusPx, cornerRadiusPx, Path.Direction.CW)
        canvas.clipPath(clipPath)
        canvas.drawRenderNode(blurNode)
        canvas.restoreToCount(save)
        return true
    }

    fun release() {
        blurNode.setRenderEffect(null)
        blurNode.discardDisplayList()
    }
}
