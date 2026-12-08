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
import com.avafli.avaflisdk.ui.v2.AVAFLI_STATUS_FLOOR
import com.avafli.avaflisdk.ui.v2.AvafliV2StatusState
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
 * 3.3.11: the centred status screens (nothing to show / geo-blocked / session
 * expired / offline) are content-sized with a 300dp floor — a credible drawer,
 * not a strip — and the copy is centred inside that floor. Under a cap
 * shorter than the floor the cap wins.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h1600dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StatusStateFloorTest {
    @get:Rule val compose = createComposeRule()

    private fun setScreen(cap: Int, body: String? = AvafliV2Strings.EMPTY_BODY) {
        compose.setContent {
            Box(Modifier.width(393.dp).heightIn(max = cap.dp).testTag("drawer")) {
                AvafliV2StatusState(
                    accent = Color(0xFF268FFF),
                    headline = AvafliV2Strings.EMPTY_HEADLINE,
                    body = body,
                    primaryTitle = AvafliV2Strings.CLOSE,
                    onPrimary = {},
                )
            }
        }
    }

    @Test
    fun tallScreen_drawerIsTheFloor_copyCentred() {
        setScreen(1400)
        val drawer = compose.onNodeWithTag("drawer").getBoundsInRoot()
        assertEquals(AVAFLI_STATUS_FLOOR.value, drawer.height.value, 0.5f)
        val headline = compose.onNodeWithText(AvafliV2Strings.EMPTY_HEADLINE).getBoundsInRoot()
        val pill = compose.onNodeWithText(AvafliV2Strings.CLOSE).getBoundsInRoot()
        val above = headline.top.value - drawer.top.value
        val below = drawer.bottom.value - pill.bottom.value
        assertTrue("centred: $above vs $below", kotlin.math.abs(above - below) < 2f)
        assertTrue("not a strip: $above", above > 30f)
    }

    @Test
    fun shortScreen_capWinsOverTheFloor() {
        setScreen(200, body = null)
        val drawer = compose.onNodeWithTag("drawer").getBoundsInRoot()
        assertEquals(200f, drawer.height.value, 0.5f)
        compose.onNodeWithText(AvafliV2Strings.EMPTY_HEADLINE).assertIsDisplayed()
    }
}
