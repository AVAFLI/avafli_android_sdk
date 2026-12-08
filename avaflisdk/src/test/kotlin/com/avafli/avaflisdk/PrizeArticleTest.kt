package com.avafli.avaflisdk

import com.avafli.avaflisdk.ui.v2.AvafliV2PrizeText
import org.junit.Assert.assertEquals
import org.junit.Test

/** "Win a PlayStation 5" vs "Win 5,000 Gems" — a count or an existing article takes no "a". */
class PrizeArticleTest {
    @Test fun singleItemTakesAOrAn() {
        assertEquals("Win a PlayStation 5", AvafliV2PrizeText.winText("PlayStation 5"))
        assertEquals("Win an Apple Watch", AvafliV2PrizeText.winText("Apple Watch"))
        assertEquals("Win a \$500 Amazon Gift Card", AvafliV2PrizeText.winText("\$500 Amazon Gift Card"))
        assertEquals("Win a 4K TV", AvafliV2PrizeText.winText("4K TV"))
        assertEquals("Win a 2-Night Stay", AvafliV2PrizeText.winText("2-Night Stay"))
    }

    @Test fun countOrExistingArticleTakesNone() {
        assertEquals("Win 5,000 GEMS", AvafliV2PrizeText.stripHeadline("5,000 GEMS", 5000))
        assertEquals("Win 100+ Spins", AvafliV2PrizeText.winText("100+ Spins"))
        assertEquals("Win A Trip to Italy", AvafliV2PrizeText.winText("A Trip to Italy"))
    }

    @Test fun winTextNeverDoublesWin() {
        assertEquals("Win a Trip", AvafliV2PrizeText.winText("Win a Trip"))
        assertEquals("Win a Trip to Italy", AvafliV2PrizeText.winText("win a Trip to Italy"))
        assertEquals("Win 15,000 GEMS", AvafliV2PrizeText.winText("Win 15,000 GEMS"))
    }

    @Test fun wonHeadlineReadsAsThePrize() {
        assertEquals("15,000 GEMS", AvafliV2PrizeText.wonHeadline("15,000 GEMS", 0))
        assertEquals("A Trip to Italy", AvafliV2PrizeText.wonHeadline("Trip to Italy", 0))
        assertEquals("An iPhone 16", AvafliV2PrizeText.wonHeadline("iPhone 16", 0))
        assertEquals("A Trip to Italy", AvafliV2PrizeText.wonHeadline("A Trip to Italy", 0))
        assertEquals("A Trip to Italy", AvafliV2PrizeText.wonHeadline("Win a Trip to Italy", 0))
        assertEquals("A \$500 Amazon Gift Card", AvafliV2PrizeText.wonHeadline("\$500 Amazon Gift Card", 500))
        assertEquals("\$1,000.00 CASH PRIZE", AvafliV2PrizeText.wonHeadline("", 1000))
    }

    @Test fun wonShareTextReadsMidSentence() {
        assertEquals("a \$500 Amazon Gift Card", AvafliV2PrizeText.wonShareText("\$500 Amazon Gift Card", 500))
        assertEquals("15,000 GEMS", AvafliV2PrizeText.wonShareText("15,000 GEMS", 0))
        assertEquals("an iPhone 16", AvafliV2PrizeText.wonShareText("iPhone 16", 0))
        assertEquals("a Trip to Italy", AvafliV2PrizeText.wonShareText("A Trip to Italy", 0))
        assertEquals("a Trip to Italy", AvafliV2PrizeText.wonShareText("Win a Trip to Italy", 0))
        assertEquals("\$1,000.00 in cash", AvafliV2PrizeText.wonShareText("", 1000))
    }
}
