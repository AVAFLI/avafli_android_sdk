package com.avafli.avaflisdk

import android.content.Context
import com.avafli.avaflisdk.domain.Giveaway
import com.avafli.avaflisdk.network.AvafliApi
import com.avafli.avaflisdk.network.NetworkClient
import com.avafli.avaflisdk.services.Logger
import com.avafli.avaflisdk.storage.PreferencesStorage
import com.avafli.avaflisdk.storage.SecureStorage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test

/**
 * `publisherUserId` on registration (3.3.5, mirrors web SDK 3.3.6).
 *
 * `AvafliUser.id` — the publisher's own id for the signed-in player — rides on
 * `registerDevice` so the backend (`pub_user_id`) can recognise a known player
 * on a brand-new device. Non-negotiables: a guest sends nothing (the SDK's
 * minted `avafli_guest_…` id identifies an install, not a person), and the
 * request body is byte-for-byte what 3.3.4 sent when no id is given.
 */

// ── Request payload (AvafliApi → NetworkClient) ──

class PublisherUserIdRegisterPayloadTest {

    private lateinit var networkClient: NetworkClient
    private lateinit var api: AvafliApi
    private val bodySlot = slot<Map<String, JsonElement>>()

    private val okResponse = Json.parseToJsonElement(
        """{"token":"t","refreshToken":"r","uuid":"u","giveaway":null}"""
    ).jsonObject

    @Before
    fun setup() {
        networkClient = mockk()
        coEvery { networkClient.post("registerDevice", capture(bodySlot)) } returns okResponse
        api = AvafliApi(networkClient, Logger(isDebug = false))
    }

    @Test
    fun `publisherUserId is sent verbatim when given`() = runTest {
        api.registerDevice("key", "fp", "com.example", "UTC", publisherUserId = "player-42")
        assertEquals("player-42", bodySlot.captured["publisherUserId"]?.jsonPrimitive?.content)
    }

    @Test
    fun `the rest of the body is unchanged by the new field`() = runTest {
        api.registerDevice("key", "fp", "com.example", "UTC", publisherUserId = "player-42")
        val body = bodySlot.captured
        assertEquals("key", body["apiKey"]?.jsonPrimitive?.content)
        assertEquals("fp", body["deviceFingerprint"]?.jsonPrimitive?.content)
        assertEquals("com.example", body["bundleId"]?.jsonPrimitive?.content)
        assertEquals("UTC", body["timezone"]?.jsonPrimitive?.content)
        assertEquals("Android", body["platformOS"]?.jsonPrimitive?.content)
        assertEquals(AvafliApi.SDK_VERSION, body["sdkVersion"]?.jsonPrimitive?.content)
        assertEquals(7, body.size)
    }

    @Test
    fun `no publisherUserId means the key is absent, not null`() = runTest {
        api.registerDevice("key", "fp", "com.example", "UTC")
        assertFalse(bodySlot.captured.containsKey("publisherUserId"))
        assertEquals(6, bodySlot.captured.size)
    }

    @Test
    fun `an explicit null or blank id is dropped`() = runTest {
        api.registerDevice("key", "fp", "com.example", "UTC", publisherUserId = null)
        assertFalse(bodySlot.captured.containsKey("publisherUserId"))
        api.registerDevice("key", "fp", "com.example", "UTC", publisherUserId = "   ")
        assertFalse(bodySlot.captured.containsKey("publisherUserId"))
    }
}

// ── configure() → registerDevice wiring ──

@OptIn(ExperimentalCoroutinesApi::class)
class PublisherUserIdConfigureTest {

    private val dispatcher = StandardTestDispatcher()

    private lateinit var api: AvafliApi
    private lateinit var secureStorage: SecureStorage
    private lateinit var prefs: PreferencesStorage

    private var storedToken: String? = null

    private fun registerResponse() = AvafliApi.RegisterDeviceResponse(
        token = "tok",
        refreshToken = "ref",
        uuid = "uuid",
        giveaway = Giveaway(id = "gw", title = "Win", prizeDescription = "Cash"),
        sdkConfig = null,
    )

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        Avafli.resetForTests()
        storedToken = null

        api = mockk()
        coEvery { api.registerDevice(any(), any(), any(), any(), any()) } returns registerResponse()
        coEvery { api.submitUserProfile(any(), any(), any(), any(), any(), any()) } returns true

        secureStorage = mockk(relaxed = true)
        every { secureStorage.getToken() } answers { storedToken }
        every { secureStorage.saveToken(any()) } answers { storedToken = firstArg() }
        every { secureStorage.loadOrCreateGuestId() } returns "avafli_guest_abc123"

        prefs = mockk(relaxed = true)
        every { prefs.isOptedOut() } returns false
        every { prefs.getString(any()) } returns null

        Avafli.testDependencies = Avafli.TestDependencies(secureStorage, prefs, api)
    }

    @After
    fun tearDown() {
        Avafli.resetForTests()
        Dispatchers.resetMain()
    }

    private fun configure(user: AvafliUser) {
        val context = mockk<Context>(relaxed = true)
        every { context.applicationContext } returns context
        every { context.packageName } returns "com.example.host"
        Avafli.configure(
            AvafliConfiguration(
                context = context,
                apiKey = "avafli_test_key",
                user = user,
                options = AvafliOptions(enableCertificatePinning = false, enablePushReminders = false),
                autoOpen = AvafliAutoOpen.NEVER,
            )
        )
    }

    @Test
    fun `a signed-in user's id rides on registerDevice`() = runTest(dispatcher) {
        configure(AvafliUser(id = "user_123"))
        advanceUntilIdle()
        coVerify(exactly = 1) {
            api.registerDevice("avafli_test_key", any(), "com.example.host", any(), "user_123")
        }
    }

    @Test
    fun `the same id still goes on submitUserProfile`() = runTest(dispatcher) {
        configure(AvafliUser(id = "user_123", firstName = "Jane"))
        advanceUntilIdle()
        coVerify(exactly = 1) {
            api.submitUserProfile("Jane", any(), any(), any(), any(), publisherUserId = "user_123")
        }
    }

    @Test
    fun `a guest sends no publisherUserId on registerDevice`() = runTest(dispatcher) {
        configure(AvafliUser.GUEST)
        advanceUntilIdle()
        coVerify(exactly = 1) {
            api.registerDevice("avafli_test_key", any(), any(), any(), isNull())
        }
        // The minted guest id is still what the profile write carries — unchanged.
        coVerify(exactly = 1) {
            api.submitUserProfile(any(), any(), any(), any(), any(), publisherUserId = "avafli_guest_abc123")
        }
    }

    @Test
    fun `re-configuring from guest to a signed-in user upgrades the id in place`() = runTest(dispatcher) {
        configure(AvafliUser.GUEST)
        advanceUntilIdle()
        Avafli.resetForTests()
        Avafli.testDependencies = Avafli.TestDependencies(secureStorage, prefs, api)
        storedToken = null
        configure(AvafliUser(id = "user_123"))
        advanceUntilIdle()
        coVerify(exactly = 1) {
            api.registerDevice("avafli_test_key", any(), any(), any(), "user_123")
        }
    }
}
