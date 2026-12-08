package com.avafli.avaflisdk.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.avafli.avaflisdk.ui.v2.AvafliV2HowItWorksScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 3.3.9: the how-it-works screen is CONTENT-SIZED under a heightIn(max) cap
 * like the dashboard — header + strip + three steps + tagline + CTA + 30dp —
 * and on a short cap it takes the cap and scrolls. Also pins the visit-mode
 * copy for step 1, step 3's title and the button.
 */
@RunWith(RobolectricTestRunner::class)
// A tall window: the drawer must be sized by its content, not by the device.
@Config(sdk = [34], qualifiers = "w393dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HowItWorksContentSizedTest {
    @get:Rule val compose = createComposeRule()

    private fun setScreen(cap: Int, visitMode: Boolean = false) {
        compose.setContent {
            Box(Modifier.width(393.dp).heightIn(max = cap.dp).testTag("drawer")) {
                AvafliV2HowItWorksScreen(
                    accent = Color(0xFF268FFF),
                    logoUrl = null,
                    day1Entries = 10,
                    visitMode = visitMode,
                    onDone = {},
                    onClose = {},
                )
            }
        }
    }

    @Test
    fun tallScreen_drawerIsContentHeight_ctaNearTheBottom() {
        setScreen(1400)
        val drawer = compose.onNodeWithTag("drawer").getBoundsInRoot()
        val pill = compose.onNodeWithText("GOT IT - START MY STREAK").getBoundsInRoot()
        assertTrue("content-sized, not the cap: ${drawer.height}", drawer.height.value < 1200f)
        assertTrue("has real content: ${drawer.height}", drawer.height.value > 400f)
        // CTA + the 30dp bottom spacer end the drawer.
        assertEquals(30f, drawer.bottom.value - pill.bottom.value, 1f)
    }

    @Test
    fun shortScreen_drawerTakesTheCap() {
        setScreen(300)
        val drawer = compose.onNodeWithTag("drawer").getBoundsInRoot()
        assertEquals(300f, drawer.height.value, 0.5f)
        compose.onNodeWithText("HOW IT WORKS").assertIsDisplayed()
    }

    @Test
    fun dailyCopy() {
        setScreen(1400)
        compose.onNodeWithText("Submit your email to receive 10 entries instantly and start your streak.").assertIsDisplayed()
        compose.onNodeWithText("VISIT EVERY DAY").assertIsDisplayed()
        compose.onNodeWithText("KEEP YOUR STREAK GROWING").assertIsDisplayed()
        compose.onNodeWithText("GOT IT - START MY STREAK").assertIsDisplayed()
    }

    @Test
    fun visitModeCopy() {
        setScreen(1400, visitMode = true)
        compose.onNodeWithText("Submit your email to receive 10 entries instantly. Every visit after that earns you more.").assertIsDisplayed()
        compose.onNodeWithText("KEEP VISITING").assertIsDisplayed()
        compose.onNodeWithText("KEEP COMING BACK").assertIsDisplayed()
        compose.onNodeWithText("Every visit counts - your streak never resets.").assertIsDisplayed()
        compose.onNodeWithText("GOT IT - START EARNING").assertIsDisplayed()
    }
}
