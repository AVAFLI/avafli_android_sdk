package com.avafli.avaflisdk.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import com.avafli.avaflisdk.ui.v2.AvafliV2PrizeCard
import com.avafli.avaflisdk.ui.v2.AvafliV2PrizeCardTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Compose UI tests for the prize card, on the JVM under Robolectric (no
 * emulator). Publisher prize art is shown WHOLE (mirrors web SDK 3.3.3):
 * stats strip above it, the art at 3:1 with nothing over it, the headline in a
 * band below. The bundled default art keeps the 200dp full-bleed overlay card.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PrizeCardLayoutTest {
    @get:Rule val compose = createComposeRule()

    private fun setCard(url: String?, hideHeadline: Boolean = false, sponsorDisclosure: String? = null) {
        compose.setContent {
            Box(Modifier.width(331.dp)) {
                AvafliV2PrizeCard(
                    accent = Color(0xFF268FFF),
                    streakDay = 1,
                    totalEntries = 1850,
                    prizeImageUrl = url,
                    prizeValue = 300,
                    prizeDescription = "25,000 GEMS",
                    sponsorDisclosure = sponsorDisclosure,
                    hideHeadline = hideHeadline,
                )
            }
        }
    }

    /** The dashboard's rule: hide only with art and no sponsor-of-record line. */
    private fun dashboardHides(url: String?, flag: Boolean, sponsor: String?): Boolean =
        flag && !url.isNullOrBlank() && sponsor.isNullOrBlank()

    @Test
    fun publisherArtSitsWholeBetweenTheStatsStripAndTheHeadlineBand() {
        setCard("https://example.com/prize.png")
        val card = compose.onNodeWithTag(AvafliV2PrizeCardTags.CARD).getBoundsInRoot()
        val stats = compose.onNodeWithTag(AvafliV2PrizeCardTags.STATS).getBoundsInRoot()
        val art = compose.onNodeWithTag(AvafliV2PrizeCardTags.ART).getBoundsInRoot()
        val headline = compose.onNodeWithTag(AvafliV2PrizeCardTags.HEADLINE).getBoundsInRoot()

        compose.onNodeWithTag(AvafliV2PrizeCardTags.STATS).assertHeightIsEqualTo(46.dp)
        assertEquals("art spans the card", card.width.value, art.width.value, 0.5f)
        assertEquals("art is 3:1", art.width.value / 3f, art.height.value, 0.5f)
        assertEquals("art starts under the stats strip", stats.bottom.value, art.top.value, 0.5f)
        assertTrue("headline never overlaps the art", headline.top.value >= art.bottom.value - 0.5f)
        assertTrue("card ends after the headline band", card.bottom.value >= headline.bottom.value - 0.5f)
        compose.onNodeWithText("Win 25,000 GEMS").assertIsDisplayed()
        compose.onNodeWithText("$300.00 VALUE!").assertIsDisplayed()
    }

    @Test
    fun defaultArtKeepsTheFullBleedOverlayCard() {
        setCard(null)
        compose.onNodeWithTag(AvafliV2PrizeCardTags.CARD).assertHeightIsEqualTo(200.dp)
        val card = compose.onNodeWithTag(AvafliV2PrizeCardTags.CARD).getBoundsInRoot()
        val headline = compose.onNodeWithTag(AvafliV2PrizeCardTags.HEADLINE).getBoundsInRoot()
        // Overlay design: the headline rides the bottom edge of the 200dp card, over the art.
        assertEquals(card.bottom.value, headline.bottom.value, 0.5f)
        compose.onNodeWithTag(AvafliV2PrizeCardTags.ART).assertDoesNotExist()
        compose.onNodeWithText("Win 25,000 GEMS").assertIsDisplayed()
    }

    // 3.3.9: art flagged as already carrying the prize text drops the headline band.

    @Test
    fun hiddenHeadline_cardIsStatsStripPlusWholeArtOnly() {
        setCard("https://example.com/prize.png", hideHeadline = true)
        compose.onNodeWithTag(AvafliV2PrizeCardTags.HEADLINE).assertDoesNotExist()
        compose.onNodeWithText("Win 25,000 GEMS").assertDoesNotExist()
        val card = compose.onNodeWithTag(AvafliV2PrizeCardTags.CARD).getBoundsInRoot()
        val stats = compose.onNodeWithTag(AvafliV2PrizeCardTags.STATS).getBoundsInRoot()
        val art = compose.onNodeWithTag(AvafliV2PrizeCardTags.ART).getBoundsInRoot()
        assertEquals("art starts under the stats strip", stats.bottom.value, art.top.value, 0.5f)
        assertEquals("art is 3:1", art.width.value / 3f, art.height.value, 0.5f)
        assertEquals("card ends with the art", art.bottom.value, card.bottom.value, 0.5f)
    }

    @Test
    fun sponsorLineKeepsTheHeadlineBandEvenWhenFlagged() {
        val url = "https://example.com/prize.png"
        val sponsor = "Sponsored by Avafli LLC"
        setCard(url, hideHeadline = dashboardHides(url, flag = true, sponsor = sponsor), sponsorDisclosure = sponsor)
        compose.onNodeWithTag(AvafliV2PrizeCardTags.HEADLINE).assertIsDisplayed()
        compose.onNodeWithText(sponsor).assertIsDisplayed()
        compose.onNodeWithText("Win 25,000 GEMS").assertIsDisplayed()
    }

    @Test
    fun bundledArtNeverHidesTheHeadline() {
        setCard(null, hideHeadline = true)
        compose.onNodeWithTag(AvafliV2PrizeCardTags.CARD).assertHeightIsEqualTo(200.dp)
        compose.onNodeWithTag(AvafliV2PrizeCardTags.HEADLINE).assertIsDisplayed()
        compose.onNodeWithText("Win 25,000 GEMS").assertIsDisplayed()
    }
}
