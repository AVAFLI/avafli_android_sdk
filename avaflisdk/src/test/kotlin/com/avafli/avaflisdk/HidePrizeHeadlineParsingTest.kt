package com.avafli.avaflisdk

import com.avafli.avaflisdk.domain.Giveaway
import com.avafli.avaflisdk.network.AvafliApi
import com.avafli.avaflisdk.network.NetworkClient
import com.avafli.avaflisdk.services.Logger
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 3.3.9 — contract tests for the optional `hidePrizeHeadline` flag on the
 * giveaway payload: present as `true` → parsed true; absent (every giveaway
 * before 3.3.9, and every one without publisher art) → false. The flag also
 * survives a serialize/deserialize round trip, which is what any cache of the
 * domain object goes through.
 */
class HidePrizeHeadlineParsingTest {

    private lateinit var networkClient: NetworkClient
    private lateinit var api: AvafliApi

    @Before
    fun setup() {
        networkClient = mockk()
        api = AvafliApi(networkClient, Logger(isDebug = false))
    }

    private fun jsonObj(raw: String) = Json.parseToJsonElement(raw).jsonObject

    private fun giveawayJson(extraFields: String = ""): String = """
        {
          "id": "gw_1",
          "title": "Weekly Prize",
          "prizeDescription": "25,000 GEMS",
          "prizeValue": "300"
          $extraFields
        }
    """

    private fun enqueueActiveGiveaway(giveawayJson: String) {
        coEvery { networkClient.authenticatedPost("getActiveGiveaway", any()) } returns jsonObj(
            """{ "giveaway": $giveawayJson, "claimedToday": false }"""
        )
    }

    private fun enqueueRegisterDevice(giveawayJson: String) {
        coEvery { networkClient.post("registerDevice", any()) } returns jsonObj(
            """{ "token": "t", "refreshToken": "r", "uuid": "u", "giveaway": $giveawayJson }"""
        )
    }

    @Test
    fun `hidePrizeHeadline true parses true alongside prizeImageUrl`() = runTest {
        enqueueActiveGiveaway(
            giveawayJson(""", "prizeImageUrl": "https://cdn.example.com/prize.png", "hidePrizeHeadline": true """)
        )
        val giveaway = api.getActiveGiveaway().giveaway!!
        assertTrue(giveaway.hidePrizeHeadline)
        assertEquals("https://cdn.example.com/prize.png", giveaway.prizeImageUrl)
    }

    @Test
    fun `absent hidePrizeHeadline parses false`() = runTest {
        enqueueActiveGiveaway(giveawayJson(""", "prizeImageUrl": "https://cdn.example.com/prize.png" """))
        assertFalse(api.getActiveGiveaway().giveaway!!.hidePrizeHeadline)
    }

    @Test
    fun `pre-3_3_9 payload without art parses false and nothing else changes`() = runTest {
        enqueueActiveGiveaway(giveawayJson())
        val giveaway = api.getActiveGiveaway().giveaway!!
        assertFalse(giveaway.hidePrizeHeadline)
        assertEquals("25,000 GEMS", giveaway.prizeDescription)
        assertEquals("300", giveaway.prizeValue)
    }

    @Test
    fun `registerDevice giveaway parses the flag too`() = runTest {
        enqueueRegisterDevice(
            giveawayJson(""", "prizeImageUrl": "https://cdn.example.com/prize.png", "hidePrizeHeadline": true """)
        )
        assertTrue(api.registerDevice("key", "fp", "com.example", "UTC").giveaway!!.hidePrizeHeadline)
    }

    @Test
    fun `flag round-trips through serialization`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val original = Giveaway(
            id = "gw_1",
            title = "Weekly Prize",
            prizeDescription = "25,000 GEMS",
            prizeImageUrl = "https://cdn.example.com/prize.png",
            hidePrizeHeadline = true,
        )
        val restored = json.decodeFromString(Giveaway.serializer(), json.encodeToString(Giveaway.serializer(), original))
        assertTrue(restored.hidePrizeHeadline)
        assertEquals(original, restored)
    }
}
