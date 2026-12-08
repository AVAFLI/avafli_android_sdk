package com.avafli.avaflisdk.ui.v2

import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 3.3.11 — the drawer glides between heights when the SCREEN changes (web
 * SDK 3.3.11 `animateSheetHeight`: 0.32s ease-out). Same idea as
 * `Modifier.animateContentSize`, with one difference that matters here: a
 * height change is animated only when [screenKey] changed with it (or an
 * animation is already in flight, which is then retargeted instead of
 * snapped). A change within one screen — the capture or code screen growing
 * by the keyboard inset, an inline error line appearing, the logo image
 * landing — is applied immediately, so the drawer follows the IME inset
 * frame-for-frame exactly as it did before and never trails the keyboard.
 *
 * The child is measured at its target size and placed at the top; the
 * modifier reports the animated height to its parent. Apply it INSIDE the
 * drawer's clip and background (both outer to it), so the rounded corners and
 * the gunmetal sit on the animated frame at every step.
 *
 * Off (snaps) when the system animator duration scale is 0 — the Android
 * "remove animations" / developer-options setting; there is no other
 * reduce-motion signal on Android.
 */
@Composable
internal fun Modifier.avafliAnimatedDrawerHeight(screenKey: Any?): Modifier {
    val scope = rememberCoroutineScope()
    val state = remember { DrawerHeightAnimation() }
    val animationsEnabled = remember { ValueAnimator.areAnimatorsEnabled() }
    return this.layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        val height = state.heightFor(
            target = placeable.height,
            key = screenKey,
            enabled = animationsEnabled,
            scope = scope,
        )
        layout(placeable.width, height) { placeable.placeRelative(0, 0) }
    }
}

internal const val AVAFLI_DRAWER_HEIGHT_ANIM_MS = 320

private class DrawerHeightAnimation {
    private var lastTarget = -1
    private var lastKey: Any? = Unset
    private var animating = false
    private var job: Job? = null
    private var anim: Animatable<Int, AnimationVector1D> = Animatable(0, Int.VectorConverter)

    /** Called from measure: returns the height to report for [target]. */
    fun heightFor(target: Int, key: Any?, enabled: Boolean, scope: CoroutineScope): Int {
        if (lastTarget < 0) {
            // First layout: the drawer is sliding in, nothing to animate from.
            lastTarget = target
            lastKey = key
            return target
        }
        if (target != lastTarget) {
            val keyChanged = key != lastKey
            if (enabled && animating) {
                // Retarget in flight, keeping the current value and velocity.
                job = scope.launch { anim.animateTo(target, SPEC); animating = false }
            } else if (enabled && keyChanged) {
                anim = Animatable(lastTarget, Int.VectorConverter)
                animating = true
                job = scope.launch { anim.animateTo(target, SPEC); animating = false }
            } else {
                job?.cancel()
                job = null
                animating = false
            }
            lastTarget = target
        }
        lastKey = key
        // Reading anim.value subscribes this measure pass to the animation.
        return if (animating) anim.value else target
    }

    private companion object {
        val Unset = Any()
        val SPEC = tween<Int>(AVAFLI_DRAWER_HEIGHT_ANIM_MS, easing = FastOutSlowInEasing)
    }
}
