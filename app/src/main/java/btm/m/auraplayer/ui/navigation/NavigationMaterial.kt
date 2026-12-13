package btm.m.auraplayer.ui.navigation

import kotlin.math.roundToInt

internal const val MAX_NAVIGATION_MATERIAL_BLUR = 300
internal const val MAX_NAVIGATION_MATERIAL_OPACITY = 250
internal const val MAX_MATERIAL_SHADOW = 200

/** Shared recipe multipliers; 100 preserves the renderer's original per-style defaults. */
data class NavigationMaterial(
    val blur: Int = 100,
    val opacity: Int = 100,
    val refraction: Int = 100,
    val thickness: Int = 100,
    val highlight: Int = 100,
    val dispersion: Boolean? = null,
    val selectionOpacity: Int = 100,
    val pressBoost: Int = 100,
    val shadowOpacity: Int = 100,
    val shadowRadius: Int = 100,
    val shadowOffset: Int = 100,
) {
    fun normalized() = copy(blur = blur.coerceIn(0, MAX_NAVIGATION_MATERIAL_BLUR), opacity = opacity.coerceIn(0, MAX_NAVIGATION_MATERIAL_OPACITY),
        refraction = refraction.coerceIn(0, 200), thickness = thickness.coerceIn(0, 200),
        highlight = highlight.coerceIn(0, 200), selectionOpacity = selectionOpacity.coerceIn(0, 300), pressBoost = pressBoost.coerceIn(0, 200),
        shadowOpacity = shadowOpacity.coerceIn(0, MAX_MATERIAL_SHADOW),
        shadowRadius = shadowRadius.coerceIn(0, MAX_MATERIAL_SHADOW),
        shadowOffset = shadowOffset.coerceIn(0, MAX_MATERIAL_SHADOW))
    fun alpha(original: Float): Float = (original * opacity / 100f).coerceIn(0f, 1f)
    fun light(original: Float): Float = (original * highlight / 100f).coerceIn(0f, 1f)
    internal fun shade(original: Float): Float = (original * shadowOpacity / 100f).coerceIn(0f, 1f)

    // Opacity determines the displayed strength even when the geometry is customized.
    internal fun shadowStrengthPosition(): Int = (shadowOpacity / 2f).roundToInt()

    internal fun withShadowStrengthPosition(position: Int): NavigationMaterial {
        val strength = position.coerceIn(0, 100) * MAX_MATERIAL_SHADOW / 100
        return copy(shadowOpacity = strength, shadowRadius = strength, shadowOffset = strength)
    }

    internal fun withTranslucencyPosition(position: Int, defaults: NavigationMaterial): NavigationMaterial = copy(
        blur = interpolateMaterialDensity(position, defaults.blur, MAX_NAVIGATION_MATERIAL_BLUR),
        opacity = interpolateMaterialDensity(position, defaults.opacity, MAX_NAVIGATION_MATERIAL_OPACITY),
    )

    internal fun translucencyPosition(defaults: NavigationMaterial): Int {
        val density = backgroundDensity()
        val defaultDensity = defaults.backgroundDensity()
        val position = if (density <= defaultDensity) {
            50f * density / defaultDensity
        } else {
            50f + 50f * (density - defaultDensity) / (1f - defaultDensity)
        }
        return position.roundToInt().coerceIn(0, 100)
    }

    // Weight the two controls equally after normalizing their different ranges.
    private fun backgroundDensity(): Float =
        (blur.toFloat() / MAX_NAVIGATION_MATERIAL_BLUR + opacity.toFloat() / MAX_NAVIGATION_MATERIAL_OPACITY) / 2f
}

// The center reproduces the active style's default material values.
private fun interpolateMaterialDensity(position: Int, default: Int, max: Int): Int {
    val progress = position.coerceIn(0, 100) / 50f
    return if (progress <= 1f) (default * progress).roundToInt()
    else (default + (max - default) * (progress - 1f)).roundToInt()
}

object NavigationMaterialSettings {
    const val PREFIX = "navigation_material_"
    const val KEY_FOLLOW = "navigation_material_use_global"
    const val KEY_MODULE = "${PREFIX}module_enabled"
    const val PREVIEW_FILE = "navigation_material/preview.jpg"
    val styles = listOf(
        NavigationStyle.HYPER_OS_FLOATING,
        NavigationStyle.HARMONY_OS_FLOATING,
        NavigationStyle.LIQUID_GLASS,
        NavigationStyle.HYPER_OS,
        NavigationStyle.SOFT_GLASS,
    )
    private val fields = listOf("blur", "opacity", "refraction", "thickness", "highlight", "dispersion", "selection_opacity", "press_boost")
    fun defaults(style: NavigationStyle): NavigationMaterial = when (style) {
        NavigationStyle.HYPER_OS_FLOATING -> NavigationMaterial(
            blur = 244, opacity = 42, refraction = 0, thickness = 0,
            highlight = 160, selectionOpacity = 169, dispersion = false,
        )
        NavigationStyle.HARMONY_OS_FLOATING -> NavigationMaterial(
            blur = 160, opacity = 110, refraction = 61, thickness = 140,
            highlight = 155, dispersion = true,
        )
        NavigationStyle.SOFT_GLASS -> NavigationMaterial(selectionOpacity = 169)
        else -> NavigationMaterial()
    }
}
