package com.avafli.avaflisdk.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import com.avafli.avaflisdk.ui.v2.AvafliV2DashboardScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 3.3.4: the dashboard is CONTENT-SIZED under a heightIn(max) cap — header +
 * card + rail + come-back bar + pinned footer — and on a short cap the body
 * shrinks (scrolls) while GOT IT stays pinned at the bottom.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DashboardContentSizedTest {
    @get:Rule val compose = createComposeRule()

    private fun setDashboard(cap: Int) {
        compose.setContent {
            Box(Modifier.width(393.dp).heightIn(max = cap.dp).testTag("drawer")) {
                AvafliV2DashboardScreen(
                    accent = Color(0xFF268FFF),
                    logoUrl = null,
                    rulesUrl = null,
                    giveaway = null,
                    streakDay = 2,
                    totalEntries = 1870,
                    entriesToday = 20,
                    ladder = listOf(10, 20, 30, 40, 50, 60, 70),
                    claimedToday = true,
                    onInfo = {},
                    onClose = {},
                )
            }
        }
    }

    @Test
    fun tallScreen_drawerIsContentHeight_footerFlushAtBottom() {
        setDashboard(1200)
        val drawer = compose.onNodeWithTag("drawer").getBoundsInRoot()
        val pill = compose.onNodeWithText("GOT IT").getBoundsInRoot()
        assertTrue("content-sized, not the cap: ${drawer.height}", drawer.height.value < 1000f)
        assertTrue("has real content: ${drawer.height}", drawer.height.value > 300f)
        assertTrue("pill near the bottom: ${drawer.bottom.value - pill.bottom.value}", drawer.bottom.value - pill.bottom.value < 60f)
    }

    @Test
    fun shortScreen_drawerTakesTheCap_gotItStillPinned() {
        setDashboard(300)
        val drawer = compose.onNodeWithTag("drawer").getBoundsInRoot()
        val pill = compose.onNodeWithText("GOT IT").getBoundsInRoot()
        assertEquals(300f, drawer.height.value, 0.5f)
        assertTrue(pill.bottom.value <= drawer.bottom.value + 0.5f)
        assertTrue(pill.top.value > drawer.top.value)
    }
}
