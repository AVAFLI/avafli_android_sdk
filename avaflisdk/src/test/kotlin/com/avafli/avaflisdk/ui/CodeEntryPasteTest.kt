package com.avafli.avaflisdk.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.avafli.avaflisdk.ui.v2.AvafliV2Clipboard
import com.avafli.avaflisdk.ui.v2.AvafliV2CodeEntryScreen
import com.avafli.avaflisdk.ui.v2.AvafliV2Strings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 3.4.0: the "Paste code" shortcut — hidden while the clipboard is empty,
 * shown when it holds text, and a tap fills and submits the first six-digit
 * code in the clip (or says there was none).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CodeEntryPasteTest {
    @get:Rule val compose = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val clipboard: ClipboardManager
        get() = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private val submitted = mutableListOf<String>()

    /** Reads the real (Robolectric) clipboard, like the app does. */
    private fun setScreen() {
        compose.setContent {
            Box(Modifier.width(393.dp)) {
                AvafliV2CodeEntryScreen(
                    accent = Color(0xFF268FFF),
                    logoUrl = null,
                    rulesUrl = null,
                    email = "jane@example.com",
                    isVerifying = false,
                    errorText = null,
                    onSubmit = { submitted += it },
                    onResend = {},
                    onInfo = {},
                    onClose = {},
                )
            }
        }
    }

    @Test
    fun clipboardHelper_describesAndReadsTheClip() {
        assertFalse(AvafliV2Clipboard.hasText(context))
        clipboard.setPrimaryClip(ClipData.newPlainText("code", "Your code is 123 456"))
        assertTrue(AvafliV2Clipboard.hasText(context))
        assertEquals("Your code is 123 456", AvafliV2Clipboard.readText(context))
    }

    @Test
    fun emptyClipboard_noPasteButton() {
        setScreen()
        compose.onNodeWithTag("avafli_code_paste").assertDoesNotExist()
        compose.onNodeWithText(AvafliV2Strings.CODE_PASTE).assertDoesNotExist()
    }

    @Test
    fun clipWithCode_tapFillsAndSubmits() {
        clipboard.setPrimaryClip(ClipData.newPlainText("code", "Your code is 123 456"))
        setScreen()
        compose.onNodeWithTag("avafli_code_paste").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(listOf("123456"), submitted)
        // The field shows the code (placeholder gone).
        compose.onNodeWithText("••••••").assertDoesNotExist()
    }

    @Test
    fun clipWithoutCode_tapShowsTheNoCodeNote() {
        clipboard.setPrimaryClip(ClipData.newPlainText("note", "see you at 5"))
        setScreen()
        compose.onNodeWithTag("avafli_code_paste").assertIsDisplayed().performClick()
        compose.waitForIdle()
        assertEquals(emptyList<String>(), submitted)
        compose.onNodeWithText(AvafliV2Strings.CODE_PASTE_EMPTY).assertIsDisplayed()
        compose.onNodeWithText("••••••").assertIsDisplayed()
    }
}
