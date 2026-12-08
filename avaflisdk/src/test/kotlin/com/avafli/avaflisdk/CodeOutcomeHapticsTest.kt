package com.avafli.avaflisdk

import com.avafli.avaflisdk.domain.Giveaway
import com.avafli.avaflisdk.network.AvafliApi
import com.avafli.avaflisdk.services.Logger
import com.avafli.avaflisdk.storage.PreferencesStorage
import com.avafli.avaflisdk.ui.AvafliExperienceViewModel
import com.avafli.avaflisdk.ui.ExperienceScreen
import com.avafli.avaflisdk.ui.v2.AvafliHaptics
import com.avafli.avaflisdk.ui.v2.AvafliV2Strings
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 3.4.0: outcome haptics and the code-field reset come from the ViewModel —
 * a verified code emits Success, a rejected one emits Error and bumps
 * `codeFieldReset`; a resend holds `isResendingCode` while in flight.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CodeOutcomeHapticsTest {

    private val dispatcher = StandardTestDispatcher()
    private lateinit var api: AvafliApi
    private lateinit var storage: PreferencesStorage
    private lateinit var viewModel: AvafliExperienceViewModel

    private val giveaway = Giveaway(
        id = "g1",
        title = "Test",
        prizeDescription = "Win!",
        streakLadder = listOf(1, 2, 3, 5, 8, 13, 21),
    )

    @Before
    fun setup() {
        Dispatchers.setMain(dispatcher)
        api = mockk()
        storage = mockk(relaxed = true)
        every { storage.isEmailSubmitted() } returns true
        every { storage.getStreakDay() } returns 3
        every { storage.getTotalEntries() } returns 103
        every { storage.getLastClaimDate() } returns null
        coEvery { api.getActiveGiveaway() } returns AvafliApi.GetActiveGiveawayResponse(
            giveaway = giveaway,
            claimedToday = true,
            streakDay = 3,
            totalEntries = 103,
            emailVerified = false,
        )
        viewModel = AvafliExperienceViewModel(
            api = api,
            preferencesStorage = storage,
            logger = Logger(),
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun wrongCode_emitsErrorAndResetsTheField() = runTest(dispatcher) {
        val events = mutableListOf<AvafliHaptics.Kind>()
        // A foreground collector: advanceUntilIdle only drives backgroundScope
        // while foreground work is pending, and the emit is the last task here.
        val collector = launch { viewModel.hapticEvents.collect { events += it } }
        viewModel.load()
        advanceUntilIdle()
        viewModel.showEmailVerification()
        coEvery { api.confirmEmailVerification("000000") } throws Exception("Invalid code")

        viewModel.submitEmailVerificationCode("000000")
        advanceUntilIdle()
        collector.cancel()

        val ui = viewModel.uiState.value
        assertEquals(AvafliV2Strings.CODE_MISMATCH, ui.codeError)
        assertEquals(1, ui.codeFieldReset)
        assertFalse(ui.isVerifyingCode)
        assertEquals(listOf(AvafliHaptics.Kind.Error), events)
    }

    @Test
    fun rightCode_emitsSuccess() = runTest(dispatcher) {
        val events = mutableListOf<AvafliHaptics.Kind>()
        val collector = launch { viewModel.hapticEvents.collect { events += it } }
        viewModel.load()
        advanceUntilIdle()
        viewModel.showEmailVerification()
        coEvery { api.confirmEmailVerification("123456") } returns true

        viewModel.submitEmailVerificationCode("123456")
        advanceUntilIdle()
        collector.cancel()

        assertTrue(viewModel.uiState.value.screen is ExperienceScreen.Streak)
        assertEquals(0, viewModel.uiState.value.codeFieldReset)
        assertEquals(listOf(AvafliHaptics.Kind.Success), events)
    }

    @Test
    fun resend_holdsTheFlagWhileInFlight() = runTest(dispatcher) {
        viewModel.load()
        advanceUntilIdle()
        viewModel.showEmailVerification()
        coEvery { api.resendEmailVerification() } coAnswers {
            assertTrue(viewModel.uiState.value.isResendingCode)
            true
        }

        viewModel.resendEmailVerificationCode()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.isResendingCode)
        assertEquals(null, viewModel.uiState.value.codeError)
    }
}
