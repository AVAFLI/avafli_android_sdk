package com.avafli.avaflisdk.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.avafli.avaflisdk.ui.v2.avafliAnimatedDrawerHeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 3.3.11: the drawer glides between heights when the screen key changes
 * (320ms), and snaps when the content height changes within one screen (the
 * keyboard inset, an inline error) so it never trails the IME. The frame's
 * reported heights are recorded through onSizeChanged outside the modifier
 * while the test clock auto-advances through the animation.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DrawerHeightAnimationTest {
    @get:Rule val compose = createComposeRule()

    private var tall by mutableStateOf(false)
    private var screenKey by mutableStateOf("capture")
    private val heights = mutableListOf<Int>()

    private fun setDrawer() {
        compose.setContent {
            // The tag and the recorder sit OUTSIDE the modifier: they see the
            // animated frame, not the child measured at its target size.
            Box(
                Modifier
                    .testTag("drawer")
                    .onSizeChanged { heights += it.height }
                    .width(300.dp)
                    .avafliAnimatedDrawerHeight(screenKey),
            ) {
                Box(Modifier.width(300.dp).height(if (tall) 600.dp else 400.dp))
            }
        }
        compose.waitForIdle()
        assertEquals(400f, drawerHeight(), 0.5f)
        heights.clear()
    }

    private fun drawerHeight() = compose.onNodeWithTag("drawer").getBoundsInRoot().height.value

    @Test
    fun screenChange_glidesToTheNewHeight() {
        setDrawer()
        compose.runOnIdle { tall = true; screenKey = "code" }
        compose.waitForIdle()
        assertEquals(600f, drawerHeight(), 0.5f)
        val between = heights.filter { it > 400 && it < 600 }
        assertTrue("passed through intermediate heights: $heights", between.size >= 3)
        assertTrue("monotonic: $heights", heights.zipWithNext().all { (a, b) -> b >= a })
    }

    @Test
    fun sameScreen_snapsToTheNewHeight() {
        setDrawer()
        compose.runOnIdle { tall = true }
        compose.waitForIdle()
        assertEquals(600f, drawerHeight(), 0.5f)
        assertEquals("one step, no glide: $heights", listOf(600), heights)
    }

    @Test
    fun retargetInFlight_doesNotSnap() {
        setDrawer()
        compose.mainClock.autoAdvance = false
        compose.runOnIdle { tall = true; screenKey = "code" }
        // A few frames into the glide, the same screen grows again (an
        // inline error line): the running animation retargets, no jump.
        compose.mainClock.advanceTimeBy(96)
        compose.runOnIdle { }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(600f, drawerHeight(), 0.5f)
        assertTrue("monotonic: $heights", heights.zipWithNext().all { (a, b) -> b >= a })
    }
}
