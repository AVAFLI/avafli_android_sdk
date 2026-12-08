package com.avafli.avaflisdk.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.avafli.avaflisdk.ui.v2.AvafliV2CodeEntryScreen
import com.avafli.avaflisdk.ui.v2.AvafliV2Strings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 3.4.0: the code screen while a check is running — the VERIFY pill is busy
 * (spinner + "CHECKING…", not clickable), "Send a new code" is disabled, and
 * the field stops taking digits; a resend in flight also disables the link.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CodeEntryBusyStateTest {
    @get:Rule val compose = createComposeRule()

    private val submitted = mutableListOf<String>()
    private var resends = 0

    private fun setScreen(isVerifying: Boolean, isResending: Boolean = false) {
        compose.setContent {
            Box(Modifier.width(393.dp)) {
                AvafliV2CodeEntryScreen(
                    accent = Color(0xFF268FFF),
                    logoUrl = null,
                    rulesUrl = null,
                    email = "jane@example.com",
                    isVerifying = isVerifying,
                    errorText = null,
                    onSubmit = { submitted += it },
                    onResend = { resends++ },
                    onInfo = {},
                    onClose = {},
                    isResending = isResending,
                    clipboardHasText = false,
                )
            }
        }
    }

    @Test
    fun verifying_pillIsBusyAndNotClickable() {
        setScreen(isVerifying = true)
        compose.onNodeWithTag("avafli_pill_loading").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithText(AvafliV2Strings.CODE_CHECKING).assertIsDisplayed()
        compose.onNodeWithText("VERIFY").assertDoesNotExist()
        compose.onNodeWithTag("avafli_pill_loading").performClick()
        assertEquals(emptyList<String>(), submitted)
    }

    @Test
    fun verifying_resendIsDisabledAndFieldIgnoresInput() {
        setScreen(isVerifying = true)
        compose.onNodeWithTag("avafli_code_resend").assertIsNotEnabled().performClick()
        assertEquals(0, resends)
        compose.onNodeWithTag("avafli_code_field").performTextInput("123456")
        // Nothing accepted, nothing submitted — the placeholder is still up.
        assertEquals(emptyList<String>(), submitted)
        compose.onNodeWithText("••••••").assertIsDisplayed()
    }

    @Test
    fun resending_linkIsDisabledAndReadsSending() {
        setScreen(isVerifying = false, isResending = true)
        compose.onNodeWithTag("avafli_code_resend").assertIsNotEnabled()
        compose.onNodeWithText(AvafliV2Strings.CODE_RESENDING).assertIsDisplayed()
        compose.onNodeWithText("Send a new code").assertDoesNotExist()
    }

    @Test
    fun idle_resendIsEnabledAndVerifyNeedsSixDigits() {
        setScreen(isVerifying = false)
        compose.onNodeWithTag("avafli_code_resend").assertIsEnabled()
        compose.onNodeWithText("VERIFY").assertIsDisplayed().assertIsNotEnabled()
        compose.onNodeWithTag("avafli_code_field").performTextInput("123456")
        // Auto-submitted once on the sixth digit.
        assertEquals(listOf("123456"), submitted)
    }

    @Test
    fun pastedSpacedCodeIntoTheFieldSubmitsSixDigits() {
        setScreen(isVerifying = false)
        compose.onNodeWithTag("avafli_code_field").performTextInput("123 456")
        assertEquals(listOf("123456"), submitted)
    }

    @Test
    fun wrongCode_fieldClearsAndErrorStays() {
        var error by mutableStateOf<String?>(null)
        var reset by mutableStateOf(0)
        compose.setContent {
            Box(Modifier.width(393.dp)) {
                AvafliV2CodeEntryScreen(
                    accent = Color(0xFF268FFF),
                    logoUrl = null,
                    rulesUrl = null,
                    email = "jane@example.com",
                    isVerifying = false,
                    errorText = error,
                    onSubmit = { submitted += it },
                    onResend = {},
                    onInfo = {},
                    onClose = {},
                    fieldResetSignal = reset,
                    clipboardHasText = false,
                )
            }
        }
        compose.onNodeWithTag("avafli_code_field").performTextInput("123456")
        assertEquals(listOf("123456"), submitted)
        compose.onNodeWithText("••••••").assertDoesNotExist()
        // The ViewModel rejects it: error copy + a field reset.
        error = AvafliV2Strings.CODE_MISMATCH
        reset = 1
        compose.waitForIdle()
        compose.onNodeWithText(AvafliV2Strings.CODE_MISMATCH).assertIsDisplayed()
        compose.onNodeWithText("••••••").assertIsDisplayed()
    }
}
