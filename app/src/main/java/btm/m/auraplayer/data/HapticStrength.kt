package btm.m.auraplayer.data

internal const val DEFAULT_HAPTIC_STRENGTH_TENTHS = 10
internal val CUSTOM_HAPTIC_STRENGTH_TENTHS_RANGE = 1..100

enum class HapticStrength(val preferenceValue: String, val multiplier: Float) {
    OFF("off", 0f),
    VERY_LIGHT("very_light", 0.25f),
    LIGHT("light", 0.5f),
    DEFAULT("default", 1f),
    STRONG("strong", 1.5f),
    VERY_STRONG("very_strong", 2.5f),
    CUSTOM("custom", 1f);

    companion object {
        internal fun fromPreference(value: String?): HapticStrength =
            entries.firstOrNull { it.preferenceValue == value } ?: DEFAULT
    }
}
