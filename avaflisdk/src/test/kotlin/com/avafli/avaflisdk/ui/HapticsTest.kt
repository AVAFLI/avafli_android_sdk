package com.avafli.avaflisdk.ui

import android.view.View
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.avafli.avaflisdk.ui.v2.AvafliHaptics
import com.avafli.avaflisdk.ui.v2.AvafliV2CaptureScreen
import com.avafli.avaflisdk.ui.v2.AvafliV2CodeEntryScreen
import com.avafli.avaflisdk.ui.v2.AvafliV2PillButton
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 3.4.0: gesture haptics fire at the control, routed through
 * [AvafliHaptics.sink] so a test can see the kind for each event, and the
 * option switch silences everything.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class HapticsTest {
    @get:Rule val compose = createComposeRule()

    private val recorded = mutableListOf<AvafliHaptics.Kind>()
    private val recorder = AvafliHaptics.Sink { _: View, kind -> recorded += kind }

    @Before
    fun hookSink() {
        AvafliHaptics.sink = recorder
        AvafliHaptics.enabledProvider = { true }
    }

    @After
    fun restoreSink() {
        AvafliHaptics.sink = AvafliHaptics.SystemSink
        AvafliHaptics.enabledProvider = { com.avafli.avaflisdk.Avafli.hapticsEnabled() }
    }

    @Test
    fun pillClick_isATap_beforeTheHandler() {
        val order = mutableListOf<String>()
        AvafliHaptics.sink = AvafliHaptics.Sink { _, kind -> order += "haptic:$kind" }
        compose.setContent {
            Box(Modifier.width(393.dp)) {
                AvafliV2PillButton(accent = Color.Blue, title = "GO") { order += "click" }
            }
        }
        compose.onNodeWithText("GO").performClick()
        assertEquals(listOf("haptic:Tap", "click"), order)
    }

    @Test
    fun loadingPill_doesNotFire() {
        compose.setContent {
            Box(Modifier.width(393.dp)) {
                AvafliV2PillButton(accent = Color.Blue, title = "GO", isLoading = true) {}
            }
        }
        compose.onNodeWithTag("avafli_pill_loading").performClick()
        assertEquals(emptyList<AvafliHaptics.Kind>(), recorded)
    }

    @Test
    fun captureScreen_checkboxIsSelect_closeIsTap() {
        compose.setContent {
            Box(Modifier.width(393.dp)) {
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
        compose.onNodeWithText("I confirm I am 18 years of age or older").performClick()
        assertEquals(listOf(AvafliHaptics.Kind.Select), recorded)
        compose.onNodeWithContentDescription("Close").performClick()
        assertEquals(listOf(AvafliHaptics.Kind.Select, AvafliHaptics.Kind.Tap), recorded)
    }

    @Test
    fun codeScreen_resendAndPasteAreTaps_emptyClipIsAWarning() {
        compose.setContent {
            Box(Modifier.width(393.dp)) {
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
                    // Forced on with nothing actually in the clipboard.
                    clipboardHasText = true,
                )
            }
        }
        compose.onNodeWithTag("avafli_code_resend").performClick()
        assertEquals(listOf(AvafliHaptics.Kind.Tap), recorded)
        compose.onNodeWithTag("avafli_code_paste").performClick()
        compose.waitForIdle()
        assertEquals(
            listOf(AvafliHaptics.Kind.Tap, AvafliHaptics.Kind.Tap, AvafliHaptics.Kind.Warning),
            recorded,
        )
        // Typing into the field is not a haptic of its own.
        compose.onNodeWithTag("avafli_code_field").performTextInput("12")
        assertEquals(3, recorded.size)
    }

    @Test
    fun optionOff_silencesEverything() {
        AvafliHaptics.enabledProvider = { false }
        var clicks = 0
        compose.setContent {
            Box(Modifier.width(393.dp)) {
                AvafliV2PillButton(accent = Color.Blue, title = "GO") { clicks++ }
            }
        }
        compose.onNodeWithText("GO").performClick()
        assertEquals(1, clicks)
        assertEquals(emptyList<AvafliHaptics.Kind>(), recorded)
    }

    @Test
    fun systemSink_picksPlatformConstantsPerKind() {
        // API 34 here: CONFIRM / REJECT are available.
        assertEquals(android.view.HapticFeedbackConstants.CONFIRM, AvafliHaptics.SystemSink.constantFor(AvafliHaptics.Kind.Success))
        assertEquals(android.view.HapticFeedbackConstants.REJECT, AvafliHaptics.SystemSink.constantFor(AvafliHaptics.Kind.Error))
        assertEquals(android.view.HapticFeedbackConstants.KEYBOARD_TAP, AvafliHaptics.SystemSink.constantFor(AvafliHaptics.Kind.Tap))
        assertEquals(android.view.HapticFeedbackConstants.CLOCK_TICK, AvafliHaptics.SystemSink.constantFor(AvafliHaptics.Kind.Select))
    }
}
