package com.avafli.avaflisdk.ui.v2

import android.content.Context
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView
import com.avafli.avaflisdk.Avafli

/**
 * Haptic feedback for the experience (3.4.0).
 *
 * One entry point, [perform], keyed by what happened rather than by a platform
 * constant, so every tap, toggle and outcome in the drawer feels the same and
 * the mapping to the device's vibration patterns lives in one place:
 *
 *  - [Kind.Tap]       a button, text button or icon was pressed;
 *  - [Kind.Select]    a checkbox changed;
 *  - [Kind.Success]   something the person did went through (email accepted,
 *                     code verified, claim submitted);
 *  - [Kind.Warning]   a soft nudge (nothing on the clipboard);
 *  - [Kind.Error]     a wrong code or a failed submit;
 *  - [Kind.Celebrate] the daily-claim reveal — a short two-beat pattern.
 *
 * Everything goes through [View.performHapticFeedback] with the best constant
 * the API level offers (CONFIRM / REJECT on 30+, CONTEXT_CLICK / KEYBOARD_TAP /
 * CLOCK_TICK before that), so the system "Touch feedback" setting is honoured —
 * no FLAG_IGNORE_GLOBAL_SETTING anywhere. [Kind.Celebrate] uses the Vibrator
 * directly because no single constant plays a pattern; it checks the same
 * setting itself (and tags the vibration USAGE_TOUCH on 33+).
 *
 * Gated by [com.avafli.avaflisdk.AvafliOptions.hapticsEnabled] (default on).
 * Tests swap [sink] for a recorder and [enabledProvider] for a constant.
 */
internal object AvafliHaptics {

    enum class Kind { Tap, Select, Success, Warning, Error, Celebrate }

    /** Where a requested haptic goes. The default drives the device. */
    fun interface Sink {
        fun perform(view: View, kind: Kind)
    }

    /** Read on every call so a reconfigure is picked up without a restart. */
    @Volatile
    var enabledProvider: () -> Boolean = { Avafli.hapticsEnabled() }

    @Volatile
    var sink: Sink = SystemSink

    /** Fire [kind] on [view]. A no-op when haptics are off in the options. */
    fun perform(view: View, kind: Kind) {
        if (!enabledProvider()) return
        try {
            sink.perform(view, kind)
        } catch (_: Exception) {
            // Feedback is never worth a crash: a device without a vibrator, or
            // a view that has already left the window, just stays silent.
        }
    }

    /** The real thing: [View.performHapticFeedback] and, for Celebrate, the Vibrator. */
    object SystemSink : Sink {
        override fun perform(view: View, kind: Kind) {
            if (kind == Kind.Celebrate) {
                celebrate(view.context)
                return
            }
            view.performHapticFeedback(constantFor(kind))
        }

        /** The platform constant for [kind] on this API level. */
        fun constantFor(kind: Kind): Int {
            val api30 = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
            return when (kind) {
                Kind.Tap -> HapticFeedbackConstants.KEYBOARD_TAP
                Kind.Select -> HapticFeedbackConstants.CLOCK_TICK
                Kind.Success -> if (api30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CONTEXT_CLICK
                Kind.Warning -> HapticFeedbackConstants.CONTEXT_CLICK
                Kind.Error -> if (api30) HapticFeedbackConstants.REJECT else HapticFeedbackConstants.LONG_PRESS
                Kind.Celebrate -> if (api30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS
            }
        }

        /** Two short beats and a longer one — the reveal's "check + confetti". */
        private val celebratePattern = longArrayOf(0, 30, 60, 30, 60, 90)
        private val celebrateAmplitudes = intArrayOf(0, 120, 0, 160, 0, 255)

        private fun celebrate(context: Context) {
            // Respect the system touch-feedback switch like performHapticFeedback does.
            val hapticsOn = Settings.System.getInt(
                context.contentResolver,
                Settings.System.HAPTIC_FEEDBACK_ENABLED,
                1,
            ) != 0
            if (!hapticsOn) return
            val vibrator = vibrator(context) ?: return
            if (!vibrator.hasVibrator()) return
            val effect = if (vibrator.hasAmplitudeControl()) {
                VibrationEffect.createWaveform(celebratePattern, celebrateAmplitudes, -1)
            } else {
                VibrationEffect.createWaveform(celebratePattern, -1)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                vibrator.vibrate(
                    effect,
                    VibrationAttributes.createForUsage(VibrationAttributes.USAGE_TOUCH),
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect)
            }
        }

        private fun vibrator(context: Context): Vibrator? =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)
                    ?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            }
    }
}

/**
 * The composable-side handle: `val haptic = rememberAvafliHaptic()` then
 * `haptic(AvafliHaptics.Kind.Tap)` inside a click handler. Bound to the host
 * view at the call site, so it works from any composable in the drawer.
 */
@Composable
internal fun rememberAvafliHaptic(): (AvafliHaptics.Kind) -> Unit {
    val view = LocalView.current
    return remember(view) { { kind -> AvafliHaptics.perform(view, kind) } }
}
