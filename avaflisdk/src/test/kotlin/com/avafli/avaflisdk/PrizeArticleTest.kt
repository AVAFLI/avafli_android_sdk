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
}
