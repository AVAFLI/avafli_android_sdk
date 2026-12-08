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
import com.avafli.avaflisdk.ui.v2.AvafliV2CaptureScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 3.3.11: the email-capture screen is CONTENT-SIZED under a heightIn(max) cap
 * like every other screen — header + titles + prize strip + form + CTA + legal
 * block + 24dp — with the legal block directly under the CTA (no weighted
 * Spacer pushing it to the drawer's bottom). On a short cap it takes the cap
 * and scrolls.
 */
@RunWith(RobolectricTestRunner::class)
// A tall window: the drawer must be sized by its content, not by the device.
@Config(sdk = [34], qualifiers = "w393dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CaptureContentSizedTest {
    @get:Rule val compose = createComposeRule()

    private val cta = "CLAIM MY 10 ENTRIES"

    private fun setScreen(cap: Int) {
        compose.setContent {
            Box(Modifier.width(393.dp).heightIn(max = cap.dp).testTag("drawer")) {
                AvafliV2CaptureScreen(
                    accent = Color(0xFF268FFF),
                    logoUrl = null,
                    rulesUrl = null,
                    giveaway = null,
                    isSubmitting = false,
                    onSubmit = { _, _, _ -> },
                    onInfo = {},
                    onClose = {},
                )
            }
        }
    }

    @Test
    fun tallScreen_drawerIsContentHeight_legalEndsTheDrawer() {
        setScreen(1400)
        val drawer = compose.onNodeWithTag("drawer").getBoundsInRoot()
        val legal = compose.onNodeWithTag("avafli_capture_legal").getBoundsInRoot()
        assertTrue("content-sized, not the cap: ${drawer.height}", drawer.height.value < 1200f)
        assertTrue("has real content: ${drawer.height}", drawer.height.value > 400f)
        // The legal block's text (its tag sits inside the padding) + the 24dp
        // bottom padding end the drawer.
        assertEquals(24f, drawer.bottom.value - legal.bottom.value, 1f)
        compose.onNodeWithText(cta).assertIsDisplayed()
    }

    @Test
    fun tallScreen_legalBlockSitsDirectlyUnderTheCta() {
        setScreen(1400)
        val pill = compose.onNodeWithText(cta).getBoundsInRoot()
        val legal = compose.onNodeWithTag("avafli_capture_legal").getBoundsInRoot()
        // Stack gap (18dp) + the block's own 6dp top padding, and nothing else.
        assertEquals(24f, legal.top.value - pill.bottom.value, 1f)
    }

    @Test
    fun shortScreen_drawerTakesTheCap() {
        setScreen(300)
        val drawer = compose.onNodeWithTag("drawer").getBoundsInRoot()
        assertEquals(300f, drawer.height.value, 0.5f)
        compose.onNodeWithText("VISIT DAILY.  EARN ENTRIES.  WIN BIG!").assertIsDisplayed()
    }
}
