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
import com.avafli.avaflisdk.ui.v2.AvafliV2CodeEntryScreen
import com.avafli.avaflisdk.ui.v2.AvafliV2Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 3.3.11: the code-entry / verify screen ("CHECK YOUR EMAIL") is CONTENT-SIZED
 * under a heightIn(max) cap like every other screen — header + title +
 * subtitle + code box + VERIFY + resend row + legal links + 24dp — with the
 * legal block directly under the last control. On a short cap it takes the
 * cap and scrolls.
 */
@RunWith(RobolectricTestRunner::class)
// A tall window: the drawer must be sized by its content, not by the device.
@Config(sdk = [34], qualifiers = "w393dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CodeEntryContentSizedTest {
    @get:Rule val compose = createComposeRule()

    private fun setScreen(cap: Int, withCancel: Boolean = false, withPaste: Boolean = false) {
        compose.setContent {
            Box(Modifier.width(393.dp).heightIn(max = cap.dp).testTag("drawer")) {
                AvafliV2CodeEntryScreen(
                    accent = Color(0xFF268FFF),
                    logoUrl = null,
                    rulesUrl = null,
                    email = "jane@example.com",
                    isVerifying = false,
                    errorText = null,
                    onSubmit = {},
                    onResend = {},
                    onInfo = {},
                    onClose = {},
                    onCancel = if (withCancel) ({}) else null,
                    clipboardHasText = withPaste,
                )
            }
        }
    }

    @Test
    fun tallScreen_drawerIsContentHeight_legalEndsTheDrawer() {
        setScreen(1400)
        val drawer = compose.onNodeWithTag("drawer").getBoundsInRoot()
        val legal = compose.onNodeWithTag("avafli_code_legal").getBoundsInRoot()
        assertTrue("content-sized, not the cap: ${drawer.height}", drawer.height.value < 1000f)
        assertTrue("has real content: ${drawer.height}", drawer.height.value > 300f)
        // Legal links, the stack gap (14dp) and the 24dp bottom spacer end the
        // drawer — the same bottom inset the fixed-height screen had.
        assertEquals(38f, drawer.bottom.value - legal.bottom.value, 1f)
        compose.onNodeWithText("VERIFY").assertIsDisplayed()
    }

    @Test
    fun tallScreen_legalBlockSitsDirectlyUnderTheResendRow() {
        setScreen(1400)
        val resend = compose.onNodeWithText("Send a new code").getBoundsInRoot()
        val legal = compose.onNodeWithTag("avafli_code_legal").getBoundsInRoot()
        // The stack gap (14dp) + the block's own 6dp top padding, and nothing
        // else: no weighted Spacer in between. (The clickable row's merged
        // semantics bounds include its 6dp padding; the legal tag sits inside
        // its padding.)
        assertEquals(20f, legal.top.value - resend.bottom.value, 1f)
    }

    @Test
    fun tallScreen_withCancel_legalFollowsCancel() {
        setScreen(1400, withCancel = true)
        val cancel = compose.onNodeWithText(AvafliV2Strings.VERIFY_EMAIL_CANCEL).getBoundsInRoot()
        val legal = compose.onNodeWithTag("avafli_code_legal").getBoundsInRoot()
        // 14dp gap + the block's 6dp top padding (Cancel's own padding is
        // inside its clickable bounds).
        assertEquals(20f, legal.top.value - cancel.bottom.value, 1f)
    }

    @Test
    fun tallScreen_withPasteButton_stillContentSized() {
        setScreen(1400, withPaste = true)
        val drawer = compose.onNodeWithTag("drawer").getBoundsInRoot()
        val legal = compose.onNodeWithTag("avafli_code_legal").getBoundsInRoot()
        compose.onNodeWithTag("avafli_code_paste").assertIsDisplayed()
        assertTrue("content-sized, not the cap: ${drawer.height}", drawer.height.value < 1000f)
        assertEquals(38f, drawer.bottom.value - legal.bottom.value, 1f)
    }

    @Test
    fun shortScreen_drawerTakesTheCap() {
        setScreen(300)
        val drawer = compose.onNodeWithTag("drawer").getBoundsInRoot()
        assertEquals(300f, drawer.height.value, 0.5f)
        compose.onNodeWithText("CHECK YOUR EMAIL").assertIsDisplayed()
    }
}
