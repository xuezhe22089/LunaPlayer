package btm.m.auraplayer.ui

import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import btm.m.auraplayer.AuraApplication
import btm.m.auraplayer.data.HapticStrength
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@Composable
internal fun ProvideAuraHaptics(content: @Composable () -> Unit) {
    val view = LocalView.current
    val platform = LocalHapticFeedback.current
    val feedback = remember(view, platform) {
        object : HapticFeedback {
            override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
                val emphatic = when (hapticFeedbackType) {
                    HapticFeedbackType.LongPress, HapticFeedbackType.Confirm, HapticFeedbackType.Reject -> true
                    else -> false
                }
                view.performScaledHapticFeedback(emphatic) {
                    platform.performHapticFeedback(hapticFeedbackType)
                }
            }
        }
    }
    CompositionLocalProvider(LocalHapticFeedback provides feedback, content = content)
}

internal fun View.performAuraHapticFeedback(effect: Int) {
    val emphatic = effect == HapticFeedbackConstants.LONG_PRESS || effect == HapticFeedbackConstants.CONFIRM
    performScaledHapticFeedback(emphatic) { performHapticFeedback(effect) }
}

private inline fun View.performScaledHapticFeedback(emphatic: Boolean, platformFeedback: () -> Unit) {
    val settings = (context.applicationContext as? AuraApplication)?.settings?.value
    if (settings == null) {
        platformFeedback()
        return
    }
    val strength = settings.hapticStrength
    when (strength) {
        HapticStrength.OFF -> return
        HapticStrength.DEFAULT -> {
            platformFeedback()
            return
        }
        else -> Unit
    }

    if (!isHapticFeedbackEnabled ||
        Settings.System.getInt(context.contentResolver, Settings.System.HAPTIC_FEEDBACK_ENABLED, 1) == 0
    ) return

    val vibrator = context.getSystemService(VibratorManager::class.java)?.defaultVibrator ?: return
    if (!vibrator.hasVibrator()) return
    val multiplier = if (strength == HapticStrength.CUSTOM) {
        settings.customHapticStrengthTenths / 10f
    } else {
        strength.multiplier
    }
    val baseAmplitude = if (emphatic) 120 else 80
    val baseDuration = if (emphatic) 18 else 12
    val scaledAmplitude = baseAmplitude * multiplier
    val controlsAmplitude = vibrator.hasAmplitudeControl()
    val amplitude = if (controlsAmplitude) scaledAmplitude.roundToInt().coerceIn(1, 255)
        else VibrationEffect.DEFAULT_AMPLITUDE
    // Increase duration past the amplitude limit, or when the motor has fixed amplitude.
    val durationScale = if (controlsAmplitude) max(1f, scaledAmplitude / 255f) else multiplier
    val duration = (baseDuration * durationScale).roundToLong().coerceAtLeast(1L)
    vibrator.vibrate(VibrationEffect.createOneShot(duration, amplitude), TouchVibrationAttributes)
}

private val TouchVibrationAttributes = VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH)
