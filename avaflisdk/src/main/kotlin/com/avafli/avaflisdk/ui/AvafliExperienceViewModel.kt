package com.avafli.avaflisdk.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.avafli.avaflisdk.Avafli
import com.avafli.avaflisdk.IdentityReconcile
import com.avafli.avaflisdk.AvafliError
import com.avafli.avaflisdk.AvafliUser
import com.avafli.avaflisdk.domain.DailyEntryGrant
import com.avafli.avaflisdk.domain.AvafliFieldValidation
import com.avafli.avaflisdk.domain.ClaimVerificationBlock
import com.avafli.avaflisdk.domain.Giveaway
import com.avafli.avaflisdk.domain.PrizeClaimBlock
import com.avafli.avaflisdk.domain.PrizeClaimForm
import com.avafli.avaflisdk.domain.SdkConfig
import com.avafli.avaflisdk.domain.StreakEngine
import com.avafli.avaflisdk.domain.StreakState
import com.avafli.avaflisdk.network.AvafliApi
import com.avafli.avaflisdk.network.NetworkClient
import com.avafli.avaflisdk.services.Logger
import com.avafli.avaflisdk.services.analytics.AnalyticsAdapter
import com.avafli.avaflisdk.storage.PreferencesStorage
import com.avafli.avaflisdk.ui.v2.AvafliHaptics
import com.avafli.avaflisdk.ui.v2.AvafliV2Strings
import com.avafli.avaflisdk.ui.v2.AvafliV2ImageWarmer
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.TimeZone

// ── V2 state machine (mirrors iOS AvafliExperienceViewModel) ──
//
// loading → emailCapture (until consent) → streak dashboard, with an automatic
// claim on open. Day 1 AND Day 2+ celebrate IN PLACE (the Day-1 "You're in!"
// modal is gone): the dashboard mounts as the first-frame celebration — Day 1
// stages the REAL grant from the awaited email-path claim, Day 2+ stages a
// PREDICTED grant from the pre-claim status response (reveal ~0.15s after
// mount — no pinned pre-claim flash, no claim tap) while the real claim runs
// in the background and reconciles silently. Only the toast headline differs
// ("YOU'RE IN!" vs "YOU'RE ON A ROLL!"). The rewarded-video bonus flow is
// parked (Phase 1) and has been removed.

internal sealed class ExperienceScreen {
    object Loading : ExperienceScreen()
    object NoActiveGiveaway : ExperienceScreen()
    object EmailCapture : ExperienceScreen()

    /** Verified adoption: the typed email matches an existing account; the
     *  merge waits on the 6-digit code sent to that inbox. [restaged] marks the
     *  2.9 adoption re-entry path (a previous open started this adoption and
     *  never finished): the raw email is unknown on this open, so the screen
     *  shows the "pick up where you left off" subtitle instead. */
    data class CodeEntry(val email: String, val restaged: Boolean = false) : ExperienceScreen()

    /**
     * Soft email verification (2.7.0): the person tapped the "Verify your email"
     * chip. Reuses the adoption 6-digit code screen but is DISMISSIBLE — it
     * gates nothing (daily play, auto-claim, streak all continue), only draw
     * eligibility. Cancel returns to the dashboard.
     */
    object EmailVerify : ExperienceScreen()
    data class Streak(
        val streakState: StreakState,
        val entriesToday: Int,
        val ladder: List<Int>
    ) : ExperienceScreen()

    object HowItWorks : ExperienceScreen()

    /**
     * This person is the drawn winner and hasn't submitted their claim yet —
     * the drawer shows the winner splash → claim form → confirmation flow
     * instead of the dashboard. Takes precedence on open.
     */
    data class WinnerClaim(val claim: PrizeClaimBlock) : ExperienceScreen()

    /**
     * The backend geo-fence rejected this person (US-only promotion, fails
     * closed on inconclusive lookups). Dedicated state — never the generic
     * empty state — so the user learns WHY nothing is available.
     */
    object GeoBlocked : ExperienceScreen()

    /**
     * Token refresh failed (refresh token missing/rejected — local tokens are
     * cleared by the NetworkClient). The RETRY affordance re-registers the
     * device and reloads.
     */
    object SessionExpired : ExperienceScreen()

    /**
     * The drawer was opened for a pending prize claim with no active giveaway
     * and the status fetch failed: there is nothing cached to fall back on, so
     * say so and offer RETRY — never an empty dashboard.
     */
    object Offline : ExperienceScreen()

    data class Error(val message: String) : ExperienceScreen()
}

/**
 * A non-blocking notice rendered as a banner on the streak dashboard.
 * [retryable] notices carry a TRY AGAIN affordance and persist until retried
 * or cleared; non-retryable ones auto-dismiss after a few seconds.
 */
internal data class DashboardNotice(val message: String, val retryable: Boolean)

/**
 * The "Delete my data & stop participating" flow:
 *
 *     Idle → Confirming → InFlight → Done → (root dismisses the experience)
 *                     ↘ Failed (inline error, retryable) ↗
 *
 * 2.9.4: [Confirming] is raised by the in-app privacy webview — the ?app=1
 * build of the policy page carries the "Delete my data" section and hands
 * control back via a `winr://delete` navigation the webview intercepts. The
 * native "Privacy choices" dialog that used to sit in front is gone.
 *
 * Failure NEVER pretends success — the confirmation stays up with the error
 * and the destructive button remains available to retry.
 */
internal sealed class OptOutPhase {
    /** Nothing showing. */
    object Idle : OptOutPhase()

    /** The destructive confirmation is up. */
    object Confirming : OptOutPhase()

    /** DELETE MY DATA tapped; the /optOut round-trip is in flight. */
    object InFlight : OptOutPhase()

    /** The round-trip failed — confirmation stays up with this inline error. */
    data class Failed(val message: String) : OptOutPhase()

    /**
     * Deleted. "Your data has been deleted." holds briefly, then the whole
     * experience dismisses.
     */
    object Done : OptOutPhase()
}

/** Sub-screen of the winner claim flow (`screen is WinnerClaim`). */
internal sealed class WinnerClaimStep {
    object Splash : WinnerClaimStep()

    /**
     * 3.2.0: the six-digit email-ownership code, between the splash and the
     * form — shown only while `prizeClaim.verification.required` is true.
     */
    object Code : WinnerClaimStep()
    object Form : WinnerClaimStep()

    /**
     * 2.9: "PLEASE SHARE A LITTLE" shows AFTER a successful submit — the claim
     * is already in, so abandoning this screen loses nothing. DONE advances to
     * [Confirmation] with the same receipt values.
     */
    data class Share(val claimNumber: String, val submittedAt: String) : WinnerClaimStep()
    data class Confirmation(val claimNumber: String, val submittedAt: String) : WinnerClaimStep()
}

/**
 * The claim code's send call, as the code screen shows it inline (3.2.0).
 * Memory only — the server holds the real state.
 */
internal sealed class ClaimCodeSend {
    /** Nothing to say (also: a live code was re-used, `sent: false`). */
    object Idle : ClaimCodeSend()
    object Sending : ClaimCodeSend()

    /** This call put a code in the inbox. */
    object Sent : ClaimCodeSend()

    /**
     * Inline failure; the code field stays usable. [retryable] adds the retry
     * action, which re-attempts the same kind of send ([resend]).
     */
    data class Failed(
        val message: String,
        val retryable: Boolean,
        val resend: Boolean = false,
    ) : ClaimCodeSend()
}

internal data class ExperienceUiState(
    val screen: ExperienceScreen = ExperienceScreen.Loading,
    val claimedToday: Boolean = false,
    val giveaway: Giveaway? = null,
    val sdkConfig: SdkConfig? = null,
    val isSubmittingEmail: Boolean = false,
    val isVerifyingCode: Boolean = false,
    val codeError: String? = null,
    /** A "Send a new code" request is in flight (3.4.0): the link is disabled meanwhile. */
    val isResendingCode: Boolean = false,
    /**
     * Bumped when a typed code was rejected (3.4.0) so the adoption / soft-
     * verification code screen clears its field for a fresh attempt — the
     * error copy stays. The winner flow has its own [claimCodeFieldReset].
     */
    val codeFieldReset: Int = 0,
    /**
     * Transport failure of the email submit itself — surfaced inline on the
     * capture screen (the user stays there and can retry; a failed submit is
     * never silently treated as success).
     */
    val emailSubmitError: String? = null,
    /** Non-blocking dashboard banner (duplicate-entry / claim-transport notices). */
    val dashboardNotice: DashboardNotice? = null,
    /** The delete-my-data flow (raised by the privacy webview's delete bridge). */
    val optOutPhase: OptOutPhase = OptOutPhase.Idle,
    /** Current streak day for display (backend truth, falling back to local). */
    val displayStreakDay: Int = 1,
    val displayTotalEntries: Int = 0,

    /**
     * Soft email verification (2.7.0). True ONLY when the backend reported an
     * explicit `emailVerified == false` (a brand-new, unconfirmed typed email):
     * drives the persistent, non-blocking "Verify your email" dashboard chip.
     * Never gates daily play/auto-claim/streak — purely the UI affordance.
     */
    val unverified: Boolean = false,

    // ── V2 reveal flow (Day 1 AND Day 2+, unified) — mirrors iOS ──
    //
    // The celebration is the dashboard's FIRST visible frame: before the
    // dashboard state is entered, a grant is staged — Day 1 the REAL grant
    // from the awaited email-path claim, Day 2+ a PREDICTED grant (ladder
    // value for today's streak day) from the pre-claim status response — and
    // the reveal fires on the first composition (~0.15s after mount): the day
    // tile checks off with confetti, the totals count up, and the bar opens
    // ON the toast ("YOU'RE IN!" on Day 1, "YOU'RE ON A ROLL!" on Day 2+).
    // Any background claim reconciles the numbers silently (no second
    // celebration; a failure settles back to server truth quietly). The pill
    // reads "GOT IT" the whole time — there is no claim tap.

    /**
     * The grant staged for the auto-reveal (null when nothing is pending):
     * the PREDICTED grant at load, replaced by the real grant (base + all
     * streak bonuses) when the background claim lands.
     */
    val pendingRevealGrant: DailyEntryGrant? = null,
    /** Whether the in-place celebration has played. */
    val claimRevealed: Boolean = false,
    /** Total entries as of before today's claim, for the pre-reveal frame. */
    val preClaimTotalEntries: Int? = null,

    // ── Winner prize claim (mirrors iOS) ──

    /** Which screen of the winner claim flow is showing. */
    val winnerClaimStep: WinnerClaimStep = WinnerClaimStep.Splash,
    /** Spinner state for the claim form's SUBMIT pill. */
    val isSubmittingClaim: Boolean = false,
    /**
     * Transport-level submit failure surfaced inline on the form ("Not the
     * winner"/"Already submitted" instead fall back to the dashboard silently).
     */
    val claimSubmitError: String? = null,
    /** The submitted form, kept for the confirmation screen's winner card. */
    val submittedClaimForm: PrizeClaimForm? = null,
    /**
     * The winner flow ended with no active giveaway to go back to (the claim
     * turned out to be unavailable): the root dismisses the whole drawer
     * rather than painting a dashboard or an empty state behind it.
     */
    val dismissRequested: Boolean = false,

    // ── Winner claim: email-ownership code (3.2.0) ──
    //
    // Everything here is view-model memory. Nothing about this step is ever
    // persisted: the next open reads `prizeClaim.verification` and resumes
    // from that. The code check itself reuses isVerifyingCode / codeError.

    /** Inline state of the send call ("Sending your code…", "Code sent", failure). */
    val claimCodeSend: ClaimCodeSend = ClaimCodeSend.Idle,
    /** Neutral inline notice (the backend replaced a dead code; cooldown) — not an error. */
    val claimCodeInfo: String? = null,
    /** Epoch ms at which "Send a new code" re-enables; null → enabled now. */
    val claimCodeResendAtMs: Long? = null,
    /** Bumped to make the code screen clear its field (wrong or replaced code). */
    val claimCodeFieldReset: Int = 0,
    /** The brief "Email verified ✓" beat before the claim form opens. */
    val claimCodeVerified: Boolean = false,
    /**
     * What the person had typed when the backend answered
     * `claim_verification_required` — the form reopens with it after the code.
     */
    val claimFormDraft: PrizeClaimForm? = null,
)

internal class AvafliExperienceViewModel(
    private val api: AvafliApi,
    private val preferencesStorage: PreferencesStorage,
    private val logger: Logger,
    private val analytics: AnalyticsAdapter? = null,
) : ViewModel() {

    companion object {
        /** See [adoptionCodeIsStale]. */
        internal const val ADOPTION_CODE_RESEND_COOLDOWN_MS = 10 * 60 * 1000L

        /**
         * Delay between staging the (predicted) grant and the celebration
         * firing — one composition beat, so the dashboard's first visible
         * frame IS the celebration: the springs get a baseline frame to
         * animate from, with no perceptible pre-claim flash.
         */
        internal const val AUTO_REVEAL_DELAY_MS = 150L

        /** How long a non-retryable dashboard notice stays up before auto-dismissing. */
        internal const val DASHBOARD_NOTICE_AUTO_DISMISS_MS = 6_000L

        /**
         * How long "Your data has been deleted." holds before the experience
         * dismisses itself (opt-out success).
         */
        internal const val OPT_OUT_SUCCESS_HOLD_MS = 1_400L

        /** The backend's resend cooldown (claimverify.ts CLAIM_RESEND_COOLDOWN_MS). */
        internal const val CLAIM_CODE_RESEND_COOLDOWN_MS = 60 * 1000L

        /** How long "Email verified ✓" holds before the claim form opens. */
        internal const val CLAIM_CODE_VERIFIED_HOLD_MS = 900L

        // `details.reason` values (claimverify.ts ClaimVerificationReason).
        private const val REASON_VERIFICATION_REQUIRED = "claim_verification_required"
        private const val REASON_CODE_MISMATCH = "code_mismatch"
        private const val REASON_FRESH_CODE_SENT = "fresh_code_sent"
        private const val REASON_RESEND_COOLDOWN = "resend_cooldown"
        private const val REASON_SEND_LIMIT = "send_limit"
        private const val REASON_SEND_FAILED = "send_failed"
        private const val REASON_NO_EMAIL_ON_FILE = "no_email_on_file"
    }

    /** Wall clock — a seam so tests can move time past the resend cooldown. */
    internal var nowMs: () -> Long = { System.currentTimeMillis() }

    private val _uiState = MutableStateFlow(ExperienceUiState())
    val uiState: StateFlow<ExperienceUiState> = _uiState.asStateFlow()

    /**
     * Haptics for outcomes the screens cannot see as a gesture (3.4.0): an
     * email accepted, a code verified or rejected, the claim submitted, the
     * daily reveal. The root collects this and plays each on the drawer's
     * view (AvafliHaptics). Buffered so a result landing before the collector
     * is up is not lost; never suspends the caller.
     */
    private val _hapticEvents = MutableSharedFlow<AvafliHaptics.Kind>(extraBufferCapacity = 8)
    val hapticEvents: SharedFlow<AvafliHaptics.Kind> = _hapticEvents.asSharedFlow()

    private fun haptic(kind: AvafliHaptics.Kind) {
        _hapticEvents.tryEmit(kind)
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private var onResult: ((Result<DailyEntryGrant>) -> Unit)? = null
    private var publisherUserId: String? = null

    private var activeGiveaway: Giveaway? = null
    private var sdkConfig: SdkConfig? = null
    private var cachedBackendClaimedToday: Boolean? = null
    private var cachedBackendStreakDay: Int? = null
    private var cachedBackendTotalEntries: Int? = null
    private var isClaimingDaily = false

    /** One-shot guard for the "already claimed on another device" re-sync. */
    private var didResyncAfterAlreadyClaimed = false

    /**
     * Set after a "Not the winner"/"Already submitted" rejection so the next
     * load skips the winner flow and lands on the normal dashboard.
     */
    private var suppressWinnerClaim = false

    /** Consents from the ORIGINAL submit — resend must reuse them (fabricating
     *  values would overwrite the person's real marketing choice). Memory only. */
    private var pendingVerification: Triple<String, Boolean, Boolean>? = null

    /**
     * Adoption re-entry (2.9): the register/status response reported a parked
     * verification-gated adoption (`adoptionPending: true`). The next load
     * calls `restageAdoption` (fresh code to the inbox on file) and shows the
     * code screen with the "pick up where you left off" subtitle instead of
     * email capture.
     */
    private var adoptionPendingFlag = false

    /**
     * Cooldown between automatic code re-sends for a parked link: every open
     * lands on the code screen, but the e-mail goes out at most once per
     * window (the code itself lives 10 minutes). "Send a new code" always sends.
     */
    private val adoptionCodeSentAtKey = PreferencesStorage.KEY_ADOPTION_CODE_SENT_AT

    private fun adoptionCodeIsStale(): Boolean {
        val last = preferencesStorage.getString(adoptionCodeSentAtKey)?.toLongOrNull() ?: 0L
        return System.currentTimeMillis() - last >= ADOPTION_CODE_RESEND_COOLDOWN_MS
    }

    private fun markAdoptionCodeSent() {
        preferencesStorage.putString(adoptionCodeSentAtKey, System.currentTimeMillis().toString())
    }

    fun setAdoptionPending(pending: Boolean) {
        adoptionPendingFlag = pending
    }

    /**
     * The SDK opened the drawer knowing a prize claim is pending (possibly
     * with no active giveaway). Only consulted when the status fetch fails.
     */
    private var prizeClaimPendingFlag = false

    fun setPrizeClaimPending(pending: Boolean) {
        prizeClaimPendingFlag = pending
    }

    init {
        // A background offline-claim retry landed while the drawer is open —
        // reconcile through the existing loadInternal() refresh path (no new
        // UI; totals/streak update in place exactly like any other reconcile).
        Avafli.onOfflineClaimRecovered = {
            if (_uiState.value.screen is ExperienceScreen.Streak) {
                viewModelScope.launch { loadInternal() }
            }
        }
    }

    override fun onCleared() {
        Avafli.onOfflineClaimRecovered = null
        super.onCleared()
    }

    /** Host-app-provided identity used to prefill the claim form. */
    private var prefillUser: AvafliUser? = null

    /** Saved primary screen so "How It Works" can navigate back. */
    private var lastPrimaryScreen: ExperienceScreen? = null

    fun setSdkConfig(config: SdkConfig?) {
        sdkConfig = config
        _uiState.value = _uiState.value.copy(sdkConfig = config)
    }

    fun setResultCallback(callback: ((Result<DailyEntryGrant>) -> Unit)?) {
        onResult = callback
    }

    fun setPublisherUserId(id: String?) {
        publisherUserId = id
    }

    fun setPrefillUser(user: AvafliUser?) {
        prefillUser = user
    }

    /**
     * Partner-authenticated email for the capture screen's read-only pre-fill.
     * Null when the publisher didn't supply one via AvafliUser.email.
     */
    fun prefilledEmail(): String? = prefillUser?.email

    /** Prefill for the claim form (host-app-provided identity). */
    fun claimFormPrefill(): PrizeClaimForm = PrizeClaimForm(
        firstName = prefillUser?.firstName ?: "",
        lastName = prefillUser?.lastName ?: "",
        phone = prefillUser?.phone ?: "",
    )

    // ── Display helpers ──

    /** The effective reward ladder (giveaway config, else Android defaults). */
    private val displayLadder: List<Int>
        get() = activeGiveaway?.streakLadder?.takeIf { it.isNotEmpty() }
            ?: Giveaway(id = "", title = "", prizeDescription = "").streakLadder

    // ── Load ──

    fun load(cachedGiveaway: Giveaway? = null) {
        // Paint the dashboard from cache on the FIRST frame — before any
        // network call resolves — then let [loadInternal] reconcile silently.
        hydrateFromCache(cachedGiveaway)
        viewModelScope.launch { loadInternal(cachedGiveaway) }
    }

    // ── Cache-first render ──

    /**
     * True once the dashboard has been painted from cached values, so the
     * network reconcile knows it is updating a LIVE dashboard rather than
     * replacing a loading screen.
     */
    private var hydratedFromCache = false

    /**
     * Renders the dashboard IMMEDIATELY from cached state (the giveaway config
     * the SDK already holds from registration + the persisted streak), skipping
     * the loading phase entirely.
     *
     * The drawer used to sit on a spinner for as long as its `getActiveGiveaway`
     * → claim round-trips took (seconds on a slow network) even though every
     * value it needed was already on the device. Everything here is a LOCAL
     * read, so it lands synchronously with the Activity's `setContent`;
     * [loadInternal] then reconciles the same way the celebration staging
     * already does — silently, in place, with the reveal flags untouched so a
     * staged celebration still fires exactly once.
     *
     * Bails out (leaving the skeleton up) when anything is missing or when a
     * fresh response already resolved the screen: a first-ever open, an
     * unconsented user who must see email capture first, or a cold cache all
     * take the genuine loading path.
     */
    internal fun hydrateFromCache(cachedGiveaway: Giveaway? = null) {
        // Never stomp fresher truth.
        if (_uiState.value.screen !is ExperienceScreen.Loading) return

        // A parked cross-device link OWNS this open: the code screen is the
        // FIRST frame — never a cached dashboard that sits there for the
        // network round-trips and reads as "day 1" to a person who then
        // closes the sheet having seen no code prompt (while the code e-mail
        // is already on its way). loadInternal re-affirms the screen and
        // handles the cooled-down resend.
        if (adoptionPendingFlag) {
            cachedGiveaway?.let { activeGiveaway = it }
            _uiState.value = _uiState.value.copy(
                screen = ExperienceScreen.CodeEntry(email = "", restaged = true),
                codeError = null,
                giveaway = activeGiveaway,
                sdkConfig = sdkConfig,
            )
            return
        }

        val giveaway = cachedGiveaway ?: activeGiveaway ?: return

        // Day 1 / unconsented users must land on email capture, never on a
        // cached dashboard.
        if (!preferencesStorage.isEmailSubmitted()) return

        val day = preferencesStorage.getStreakDay()
        if (day <= 0) return

        activeGiveaway = giveaway
        val ladder = displayLadder
        val entriesToday = ladder[(day - 1).coerceIn(0, ladder.size - 1)]
        val total = preferencesStorage.getTotalEntries()
        val lastClaimDate = preferencesStorage.getLastClaimDate()
        val claimedToday = lastClaimDate == LocalDate.now().toString()
        val state = StreakState(
            currentDay = day,
            claimedToday = claimedToday,
            totalEntries = total,
            lastClaimDate = lastClaimDate,
            completedDays = preferencesStorage.getCompletedDays(),
        )

        hydratedFromCache = true
        // pendingRevealGrant / claimRevealed are deliberately left alone: this
        // is a plain resting dashboard, and the celebration (if today has one)
        // is staged by the network path exactly as it always was.
        _uiState.value = _uiState.value.copy(
            screen = ExperienceScreen.Streak(state, entriesToday, ladder),
            claimedToday = claimedToday,
            giveaway = giveaway,
            sdkConfig = sdkConfig,
            displayStreakDay = day,
            displayTotalEntries = total,
        )
        logger.debug("Dashboard painted from cache (day $day) — reconciling in background")
    }

    private suspend fun loadInternal(
        cachedGiveaway: Giveaway? = null,
        claimBeforeDashboard: Boolean = false,
    ) {
        // Always fetch fresh claim status from the backend. The giveaway config
        // may already be cached, but claimedToday can change between opens.
        var backendClaimedToday: Boolean? = null
        var backendStreakDay: Int? = null
        var pendingPrizeClaim: PrizeClaimBlock? = null

        try {
            val response = api.getActiveGiveaway()

            // Keeps the SDK's pending-claim flag on the latest status, so the
            // auto-open reopens the drawer for a waiting claim and stops once
            // it is submitted (or was rejected as not this person's).
            Avafli.notePrizeClaimPending(
                response.prizeClaim?.isPending == true && !suppressWinnerClaim,
            )

            // RTD: an opted-out person never sees the experience content.
            if (response.optedOut == true) {
                setScreen(ExperienceScreen.NoActiveGiveaway)
                return
            }

            // Winner prize claim: a PENDING block takes precedence over the
            // dashboard on open (routed below, once the caches are synced).
            // A "submitted" block is ignored — the normal dashboard shows.
            if (response.prizeClaim?.isPending == true && !suppressWinnerClaim) {
                pendingPrizeClaim = response.prizeClaim
            }

            // Check if backend returned no active giveaway. (A pending prize
            // claim outlives its giveaway — a giveaway has ended by the time
            // its winner is drawn — and the winner flow still shows.)
            if (response.giveaway == null) {
                activeGiveaway = null
                if (pendingPrizeClaim == null) {
                    setScreen(ExperienceScreen.NoActiveGiveaway)
                    return
                }
            }

            response.giveaway?.let {
                activeGiveaway = it
                // Keep the prize art warm across prize changes mid-session.
                AvafliV2ImageWarmer.prewarm(it.prizeImageUrl)
            }
            response.sdkConfig?.let {
                sdkConfig = it
                Avafli.updateSdkConfig(it)
                AvafliV2ImageWarmer.prewarm(it.branding?.logoUrl)
            }
            backendClaimedToday = response.claimedToday
            backendStreakDay = response.streakDay
            cachedBackendTotalEntries = response.totalEntries

            // Adoption re-entry (2.9): the status response may echo the parked
            // adoption. Only an explicit value updates the flag.
            response.adoptionPending?.let { adoptionPendingFlag = it }

            // Soft email verification (2.7.0): the status response is
            // authoritative. ONLY an explicit `false` means unverified — absent/
            // null (verified, partner-passed, adoption-verified, no email) leaves
            // the chip hidden. Set on _uiState now so every later copy() below
            // preserves it into the dashboard state.
            _uiState.value = _uiState.value.copy(unverified = response.emailVerified == false)

            // Backend is the source of truth for email consent. If it confirms an
            // email on file, seed the local "submitted" flag so a user whose local
            // flag was lost (e.g. reinstall) isn't re-prompted for email.
            // ...unless a cross-device link is parked: the backend echoes the
            // shell user's consent, and seeding the flag from it let the next
            // open bypass the code screen into a cached dashboard (Sept 2026).
            if (response.emailConsentStatus == true && response.adoptionPending != true) {
                preferencesStorage.saveEmailSubmitted(true)
                Avafli.noteEmailConsent()
            } else if (IdentityReconcile.plan(
                    isNewUser = null,
                    emailConsentStatus = response.emailConsentStatus,
                    adoptionPending = response.adoptionPending,
                    optedOut = response.optedOut,
                ) == IdentityReconcile.Plan.DROP_EMAIL_FLAG
            ) {
                // 3.2.2: an explicit "no email on file" means the local flag is
                // stale (the account was reset server-side). Drop it so the gate
                // below lands on email capture instead of an auto-claim the
                // backend will refuse — which left the person on a Day-1
                // dashboard that never advanced (Skape, Oct 2026).
                preferencesStorage.saveEmailSubmitted(false)
            }
        } catch (e: AvafliError.GeoBlocked) {
            // US-only geo-fence: a dedicated, honest state — never the generic
            // empty state (and never raw backend text).
            logger.info("Geo-fence rejection on load — showing the geo-blocked state")
            setScreen(ExperienceScreen.GeoBlocked)
            return
        } catch (e: AvafliError.TokenRefreshFailed) {
            // The refresh token is gone/rejected and local tokens were cleared:
            // every subsequent call would fail. Surface the dedicated state with
            // the RETRY (re-register + reload) affordance.
            logger.info("Session expired on load — showing the session-expired state")
            setScreen(ExperienceScreen.SessionExpired)
            return
        } catch (e: Exception) {
            // Offline fallback: use the cached giveaway.
            if (activeGiveaway == null) activeGiveaway = cachedGiveaway
            // Opened for a pending claim with no giveaway at all: there is
            // nothing to fall back on. Retry state, never a blank dashboard.
            if (activeGiveaway == null && prizeClaimPendingFlag) {
                logger.info("Status fetch failed with a claim pending and no giveaway — showing retry")
                setScreen(ExperienceScreen.Offline)
                return
            }
            logger.debug("Using cached giveaway (offline): ${e.message}")
        }

        cachedBackendClaimedToday = backendClaimedToday
        cachedBackendStreakDay = backendStreakDay

        // Winner prize claim takes precedence over auto-claim/dashboard on open —
        // but the daily auto-claim still fires silently in the background so the
        // winner's entries keep accruing. Shown even before the email gate: the
        // claim is keyed to the account server-side.
        pendingPrizeClaim?.let { claim ->
            _uiState.value = _uiState.value.copy(
                screen = ExperienceScreen.WinnerClaim(claim),
                winnerClaimStep = WinnerClaimStep.Splash,
                giveaway = activeGiveaway,
                sdkConfig = sdkConfig,
            )
            analytics?.trackEvent(
                "avafli_winner_claim_shown",
                mapOf("giveaway_id" to claim.giveawayId),
            )
            // (Nothing to claim into when no giveaway is running.)
            if (backendClaimedToday != true && activeGiveaway != null &&
                preferencesStorage.isEmailSubmitted()
            ) {
                silentDailyClaim()
            }
            return
        }

        // Adoption re-entry (2.9; hardened Sept 2026): a parked verification-
        // gated adoption resumes at the code screen — BEFORE the email gate,
        // because an earlier open may have seeded the local flag from the
        // backend's consent echo for the shell user. Screen first, then a
        // cooled-down resend. A backend that reports nothing pending clears
        // the flag and takes the normal path; a failed send keeps the code
        // screen up ("Send a new code" re-attempts).
        if (adoptionPendingFlag) {
            _uiState.value = _uiState.value.copy(
                screen = ExperienceScreen.CodeEntry(email = "", restaged = true),
                codeError = null,
                giveaway = activeGiveaway,
                sdkConfig = sdkConfig,
            )
            if (!adoptionCodeIsStale()) return
            val sent: Boolean? = try {
                api.restageAdoption()
            } catch (e: Exception) {
                logger.warn("restageAdoption failed — code screen kept, resend available: ${e.message}")
                null
            }
            when (sent) {
                true -> {
                    markAdoptionCodeSent()
                    analytics?.trackEvent("avafli_adoption_restaged")
                    return
                }
                null -> return
                false -> {
                    adoptionPendingFlag = false
                    Avafli.clearAdoptionPending()
                    // fall through to the normal gate below
                }
            }
        }

        // Email-capture gate: shown until the user completes the consent flow.
        if (!preferencesStorage.isEmailSubmitted()) {
            _uiState.value = _uiState.value.copy(
                screen = ExperienceScreen.EmailCapture,
                giveaway = activeGiveaway,
                sdkConfig = sdkConfig,
            )
            return
        }

        // Email path (Day 1): claim FIRST, while the capture view's spinner is
        // still up. On success the celebration is staged from the REAL
        // response (synchronous with the transition — no prediction needed)
        // and the caches below already reflect the claim, so the predicted
        // staging is naturally skipped. On failure this is a no-op and the
        // normal predict → auto-claim → reconcile path takes over.
        if (claimBeforeDashboard && backendClaimedToday == false) {
            claimAndStageBeforeDashboard()
            backendClaimedToday = cachedBackendClaimedToday
            backendStreakDay = cachedBackendStreakDay
        }

        computeStreakAndMoveToDashboard(backendClaimedToday, backendStreakDay)

        // V2 experience: entries are granted automatically when the drawer opens —
        // no tap required. Registered + consented + not-yet-claimed → claim now.
        // Judged against SERVER truth, not the UI flag: the Day 2+ predicted
        // reveal stages claimedToday=true optimistically while the real claim
        // still needs to fire. Failures reconcile quietly.
        val unclaimed = backendClaimedToday == false ||
            (backendClaimedToday == null && !_uiState.value.claimedToday)
        if (_uiState.value.screen is ExperienceScreen.Streak && unclaimed) {
            claimDailyEntries(auto = true)
        }
    }

    // ── Dashboard state ──

    private fun computeStreakAndMoveToDashboard(
        backendClaimedToday: Boolean? = null,
        backendStreakDay: Int? = null,
    ) {
        val ladder = displayLadder

        // ─── Backend is source of truth for claim status ───
        if (backendClaimedToday != null) {
            val day = backendStreakDay
                ?: preferencesStorage.getStreakDay().takeIf { it > 0 }
                ?: 1
            val entriesToday = ladder[(day - 1).coerceIn(0, ladder.size - 1)]
            val total = cachedBackendTotalEntries ?: preferencesStorage.getTotalEntries()

            // Sync local state with the backend — always SERVER truth, never
            // the prediction below (seed running totals from the backend so
            // entries claimed on OTHER devices are reflected).
            val today = LocalDate.now().toString()
            val state = StreakState(
                currentDay = day,
                claimedToday = backendClaimedToday,
                totalEntries = total,
                lastClaimDate = if (backendClaimedToday) today else preferencesStorage.getLastClaimDate(),
            )
            saveStreakState(state)

            // V2 predicted reveal (Day 1 AND Day 2+ unclaimed): the
            // celebration is the dashboard's FIRST visible frame — no pinned
            // pre-claim flash and no wait for the claim round-trip. Stage a
            // PREDICTED grant from the pre-claim response (the ladder value
            // for today's streak day) BEFORE entering the dashboard state and
            // arm the reveal for the first composition; the real claim
            // (kicked off by the caller) reconciles silently when it returns.
            // Day 1 normally never reaches this — the email path claims
            // before the dashboard — but an interrupted Day-1 open (killed
            // app between email submit and claim) falls through here and
            // still celebrates in place.
            if (!backendClaimedToday && day >= 1) {
                val predictedEntries = entriesToday
                val predictedTotal = total + predictedEntries
                val predictedState = StreakState(
                    currentDay = day,
                    claimedToday = true,
                    totalEntries = predictedTotal,
                    lastClaimDate = today,
                )
                _uiState.value = _uiState.value.copy(
                    screen = ExperienceScreen.Streak(predictedState, entriesToday, ladder),
                    claimedToday = true,
                    giveaway = activeGiveaway,
                    sdkConfig = sdkConfig,
                    displayStreakDay = day,
                    displayTotalEntries = predictedTotal,
                    pendingRevealGrant = DailyEntryGrant(
                        entries = predictedEntries,
                        streakDay = day,
                        totalEntries = predictedTotal,
                    ),
                    claimRevealed = false,
                    preClaimTotalEntries = total,
                )
                scheduleAutoReveal()
                return
            }

            _uiState.value = _uiState.value.copy(
                screen = ExperienceScreen.Streak(state, entriesToday, ladder),
                claimedToday = backendClaimedToday,
                giveaway = activeGiveaway,
                sdkConfig = sdkConfig,
                displayStreakDay = day,
                displayTotalEntries = total,
            )
            // Email-path Day 1: the grant staged from the awaited claim fires
            // as the dashboard's first frame. No-op without a staged grant
            // (plain already-claimed reopens).
            scheduleAutoReveal()
            return
        }

        // ─── Offline fallback: local streak engine ───
        val local = runCatching {
            val engine = StreakEngine(
                activeGiveaway ?: Giveaway(id = "", title = "", prizeDescription = "")
            )
            engine.setState(loadStreakState())
            engine.checkStreakReset()
            engine
        }.getOrElse { e ->
            // A cache-rendered dashboard is already on screen and correct
            // enough — a local streak-engine hiccup is not worth replacing it
            // with an error screen.
            if (hydratedFromCache) {
                logger.debug("Local streak engine failed after a cache render — keeping the dashboard: ${e.message}")
            } else {
                logger.error("Local streak engine failed: ${e.message}", e)
                setScreen(ExperienceScreen.Error(e.message ?: "Failed to load your streak"))
            }
            return
        }

        val state = local.getState()
        val claimed = local.hasClaimedToday()
        val day = state.currentDay.coerceAtLeast(1)
        val entriesToday = ladder[(day - 1).coerceIn(0, ladder.size - 1)]

        _uiState.value = _uiState.value.copy(
            screen = ExperienceScreen.Streak(state, entriesToday, ladder),
            claimedToday = claimed,
            giveaway = activeGiveaway,
            sdkConfig = sdkConfig,
            displayStreakDay = day,
            displayTotalEntries = state.totalEntries,
        )
    }

    /**
     * V2 reveal (Day 2+): flips the UI into the celebration state. The staged
     * grant is (typically) the PREDICTED one — the real claim reconciles the
     * numbers silently when it lands; the springs on the dashboard (total
     * count-up, tile check + confetti burst, toast-first bar) animate the
     * flip. Idempotent — double-fires are harmless.
     */
    fun revealClaim() {
        val ui = _uiState.value
        if (ui.pendingRevealGrant == null || ui.claimRevealed) return
        _uiState.value = ui.copy(claimRevealed = true)
        haptic(AvafliHaptics.Kind.Celebrate)
    }

    /**
     * Schedules the automatic celebration one composition beat after the
     * grant is staged (Joe's prototype — no claim tap). Armed when the
     * predicted grant is staged at load, and again from the claim success
     * path for the rare open where no prediction was staged (offline-cache
     * load whose claim still reached the server) — [revealClaim] is
     * idempotent, so double-arming is harmless.
     */
    private fun scheduleAutoReveal() {
        val ui = _uiState.value
        if (ui.pendingRevealGrant == null || ui.claimRevealed) return
        viewModelScope.launch {
            delay(AUTO_REVEAL_DELAY_MS)
            revealClaim()
        }
    }

    /**
     * Email path (Day 1): awaited claim BEFORE the dashboard ever mounts. On
     * success the celebration is staged from the REAL response, so the first
     * dashboard frame counts 0 → N under the "YOU'RE IN!" toast. On failure
     * this is a no-op — loadInternal falls through to the predicted staging
     * and the silent auto-claim retry, the same as any other open.
     */
    private suspend fun claimAndStageBeforeDashboard() {
        try {
            val response = api.claimDailyEntries(TimeZone.getDefault().id)
            val grantEntries = response.entries +
                (response.weeklyBonusEntries ?: 0) +
                (response.monthlyBonusEntries ?: 0) +
                (response.milestone?.bonusEntries ?: 0) +
                (response.monthlyMilestone?.bonusEntries ?: 0)

            cachedBackendTotalEntries = response.totalEntries
            cachedBackendStreakDay = response.streakDay
            cachedBackendClaimedToday = true

            saveStreakState(
                StreakState(
                    currentDay = response.streakDay,
                    claimedToday = true,
                    totalEntries = response.totalEntries,
                    lastClaimDate = LocalDate.now().toString(),
                )
            )

            _uiState.value = _uiState.value.copy(
                pendingRevealGrant = DailyEntryGrant(
                    entries = grantEntries,
                    streakDay = response.streakDay,
                    totalEntries = response.totalEntries,
                    weeklyBonusEntries = response.weeklyBonusEntries,
                    monthlyBonusEntries = response.monthlyBonusEntries,
                    milestone = response.milestone,
                ),
                claimRevealed = false,
                preClaimTotalEntries = response.totalEntries - grantEntries,
            )

            analytics?.trackEvent(
                "avafli_daily_entry_claimed",
                buildMap {
                    put("day", response.streakDay)
                    put("entries", response.entries)
                    response.weeklyBonusEntries?.let { put("weekly_bonus", it) }
                    response.monthlyBonusEntries?.let { put("monthly_bonus", it) }
                    response.milestone?.let { put("milestone_day", it.day) }
                }
            )
            Avafli.clearOfflineClaimRetry()
        } catch (e: Exception) {
            logger.info("Day-1 claim after email submit failed (dashboard will retry): ${e.message}")
            Avafli.enqueueOfflineClaimRetry(e)
        }
    }

    // ── Email capture ──

    /**
     * [ageConfirmed] and [marketingConsent] are the capture screen's two
     * checkbox states, transmitted verbatim. The age gate must be ticked for
     * the CTA to enable; the marketing-email checkbox is unchecked by default
     * and optional — declining it affects neither entry nor winner contact.
     *
     * Both parameters default to FALSE on purpose. A default of true meant a
     * caller omitting the argument silently recorded consent the user never
     * gave — and for [ageConfirmed], fabricated an age attestation. Absence of
     * an affirmation must never become an affirmation.
     */
    fun submitEmail(
        email: String,
        marketingConsent: Boolean = false,
        ageConfirmed: Boolean = false,
    ) {
        if (email.isEmpty()) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isSubmittingEmail = true, emailSubmitError = null)

            try {
                // Cross-device streak unification: if this email already belonged to
                // an existing user under this publisher, AvafliApi switches to the
                // canonical user's credentials internally (adopted == true).
                val result = api.submitEmail(
                    email = email,
                    marketingConsent = marketingConsent,
                    publisherUserId = publisherUserId,
                    ageConfirmed = ageConfirmed,
                )
                if (result.verificationRequired) {
                    // The merge is parked until the person proves the inbox is
                    // theirs. Raw email stays in view-model memory only.
                    pendingVerification = Triple(email, ageConfirmed, marketingConsent)
                    markAdoptionCodeSent()
                    _uiState.value = _uiState.value.copy(
                        isSubmittingEmail = false,
                        codeError = null,
                        screen = ExperienceScreen.CodeEntry(email),
                    )
                    haptic(AvafliHaptics.Kind.Success)
                    return@launch
                }
                haptic(AvafliHaptics.Kind.Success)
                // Persist the non-PII "email submitted" flag only AFTER the
                // backend accepted the submit. (The raw email is deliberately
                // never stored locally — PII-High.) Setting it before/despite
                // a failed submit fabricated a registration that never
                // happened: the next open skipped capture and the person was
                // never actually entered.
                preferencesStorage.saveEmailSubmitted(true)
                // Refresh the SDK-level consent cache HERE, on the submit
                // itself, rather than waiting for the next getActiveGiveaway
                // to echo emailConsentStatus back. Today a stale `false` is
                // masked because auto-present checks the once-per-day mark
                // before the consent flag, so the unregistered-impression
                // counter never gets the chance to burn an open on a user who
                // just registered — but correctness must not depend on that
                // ordering.
                Avafli.noteEmailConsent()
                // Soft email verification (2.7.0): a brand-new typed email comes
                // back unverified (emailVerified == false, often with a
                // verification email dispatched). Show the chip immediately; the
                // reload below reconciles against authoritative status.
                _uiState.value = _uiState.value.copy(
                    unverified = result.emailVerified == false || result.emailVerificationSent,
                )
                logger.debug("Email submitted to backend")
            } catch (e: Exception) {
                logger.error("Email submit to backend failed: ${e.message}", e)
                when (e) {
                    // Geo-fenced on submitEmail (the backend blocks BEFORE any
                    // PII is stored) — dedicated state, not an inline error.
                    is AvafliError.GeoBlocked -> setScreen(ExperienceScreen.GeoBlocked)
                    is AvafliError.TokenRefreshFailed -> setScreen(ExperienceScreen.SessionExpired)
                    // Everything else: stay on capture with an inline error and
                    // let the person retry — a failed submit must never proceed
                    // as if it succeeded.
                    else -> _uiState.value = _uiState.value.copy(
                        emailSubmitError = AvafliV2Strings.EMAIL_SUBMIT_FAILED,
                    )
                }
                haptic(AvafliHaptics.Kind.Error)
                _uiState.value = _uiState.value.copy(isSubmittingEmail = false)
                return@launch
            }

            _uiState.value = _uiState.value.copy(isSubmittingEmail = false)

            // Re-load so the (possibly switched) canonical user's authoritative
            // streak + claim status drive the UI. The Day-1 claim is awaited
            // INSIDE the load (capture spinner stays up) so the dashboard
            // mounts already celebrating — never an uncelebrated streak page.
            loadInternal(claimBeforeDashboard = true)
        }
    }

    /** Check the 6-digit adoption code; approved → the API has switched the
     *  session to the canonical user, so reload into the dashboard. */
    fun submitVerificationCode(code: String) {
        if (_uiState.value.isVerifyingCode) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isVerifyingCode = true, codeError = null)
            try {
                api.verifyAdoptionCode(code)
                // The merge completed — the email is on file for the (now
                // canonical) user, so the registration flag is earned here.
                preferencesStorage.saveEmailSubmitted(true)
                Avafli.noteEmailConsent()
                pendingVerification = null
                // Adoption re-entry (2.9): the parked adoption is resolved.
                adoptionPendingFlag = false
                Avafli.clearAdoptionPending()
                preferencesStorage.remove(adoptionCodeSentAtKey)
                _uiState.value = _uiState.value.copy(isVerifyingCode = false)
                haptic(AvafliHaptics.Kind.Success)
                loadInternal(claimBeforeDashboard = true)
            } catch (e: Exception) {
                logger.error("Adoption code check failed: ${e.message}", e)
                // Three-way taxonomy off whatever the backend returned (the
                // ServerError message carries the raw response body). NEVER
                // render raw backend text — map to fixed copy. Mirrors web/Flutter.
                val message = e.message ?: ""
                val codeError = when {
                    message.contains("expired", ignoreCase = true) -> AvafliV2Strings.CODE_EXPIRED
                    message.contains("attempts", ignoreCase = true) -> AvafliV2Strings.CODE_TOO_MANY_ATTEMPTS
                    else -> AvafliV2Strings.CODE_MISMATCH
                }
                _uiState.value = _uiState.value.copy(
                    isVerifyingCode = false,
                    codeError = codeError,
                    codeFieldReset = _uiState.value.codeFieldReset + 1,
                )
                haptic(AvafliHaptics.Kind.Error)
            }
        }
    }

    /**
     * Request a fresh code by re-submitting the ORIGINAL email + consents. The
     * code-entry screen STAYS UP throughout: a failed resend surfaces in the
     * code-error slot rather than dropping the user back on email capture with
     * no explanation, and a successful resend leaves them on code entry ready to
     * type. Mirrors the web reference (controller.resendVerificationCode).
     *
     * Re-submitting the original consent values is idempotent (same person, same
     * choices) and re-triggers the OTP send; fabricating values here would
     * overwrite the marketing choice the user actually made.
     */
    fun resendVerificationCode() {
        // Adoption re-entry (2.9): on the RESTAGED code screen the original
        // email/consents are unknown (memory-only, and this is a later open) —
        // resend goes through restageAdoption instead of re-submitting.
        if (pendingVerification == null) {
            val screen = _uiState.value.screen as? ExperienceScreen.CodeEntry ?: return
            if (!screen.restaged || _uiState.value.isVerifyingCode || _uiState.value.isResendingCode) return
            viewModelScope.launch {
                _uiState.value = _uiState.value.copy(codeError = null, isResendingCode = true)
                try {
                    api.restageAdoption().also { if (it) markAdoptionCodeSent() }
                } catch (e: Exception) {
                    logger.error("Restage resend failed: ${e.message}", e)
                    _uiState.value = _uiState.value.copy(codeError = AvafliV2Strings.CODE_RESEND_FAILED)
                } finally {
                    _uiState.value = _uiState.value.copy(isResendingCode = false)
                }
            }
            return
        }
        val (email, age, marketing) = pendingVerification ?: return
        if (_uiState.value.isVerifyingCode || _uiState.value.isResendingCode) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(codeError = null, isResendingCode = true)
            try {
                val result = api.submitEmail(
                    email = email,
                    marketingConsent = marketing,
                    publisherUserId = publisherUserId,
                    ageConfirmed = age,
                )
                if (result.verificationRequired) {
                    // Fresh code sent — stay on the code screen, ready for input.
                    pendingVerification = Triple(email, age, marketing)
                    _uiState.value = _uiState.value.copy(isResendingCode = false)
                    return@launch
                }
                // Verification is no longer required (e.g. the merge already
                // completed) — proceed exactly like a plain successful submit.
                preferencesStorage.saveEmailSubmitted(true)
                Avafli.noteEmailConsent()
                _uiState.value = _uiState.value.copy(isResendingCode = false)
                loadInternal(claimBeforeDashboard = true)
            } catch (e: Exception) {
                logger.error("Resend verification code failed: ${e.message}", e)
                _uiState.value = _uiState.value.copy(
                    codeError = AvafliV2Strings.CODE_RESEND_FAILED,
                    isResendingCode = false,
                )
            }
        }
    }

    // ── Soft email verification (2.7.0) ──
    //
    // The "Verify your email" chip on the dashboard opens the reused 6-digit
    // code screen. Entirely dismissible — it gates nothing (daily play,
    // auto-claim, and streak keep running while unverified); verifying only
    // clears the chip and, server-side, restores prize-draw eligibility.

    /** Saved dashboard screen so Cancel/verify-success returns to it. */
    private var screenBeforeEmailVerify: ExperienceScreen? = null

    /** "Verify your email" chip tapped — open the reused code screen. */
    fun showEmailVerification() {
        if (_uiState.value.screen is ExperienceScreen.EmailVerify) return
        screenBeforeEmailVerify = _uiState.value.screen
        _uiState.value = _uiState.value.copy(
            screen = ExperienceScreen.EmailVerify,
            codeError = null,
            isVerifyingCode = false,
        )
    }

    /** Cancel/back on the verification screen — dismiss to the dashboard. */
    fun cancelEmailVerification() {
        if (_uiState.value.screen !is ExperienceScreen.EmailVerify) return
        val previous = screenBeforeEmailVerify
        if (previous != null) {
            setScreen(previous)
        } else {
            setScreen(ExperienceScreen.Loading)
            load()
        }
    }

    /**
     * Check the 6-digit soft-verification code. Approved → clear the unverified
     * flag (chip disappears), show a brief "Email verified ✓" confirmation, and
     * return to the dashboard. Failures map to the SAME code-error taxonomy as
     * the adoption flow and keep the person on the code screen.
     */
    fun submitEmailVerificationCode(code: String) {
        if (_uiState.value.isVerifyingCode) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isVerifyingCode = true, codeError = null)
            try {
                val verified = api.confirmEmailVerification(code)
                if (!verified) {
                    // Envelope said not-verified without throwing — treat as a
                    // plain mismatch rather than silently succeeding.
                    _uiState.value = _uiState.value.copy(
                        isVerifyingCode = false,
                        codeError = AvafliV2Strings.CODE_MISMATCH,
                        codeFieldReset = _uiState.value.codeFieldReset + 1,
                    )
                    haptic(AvafliHaptics.Kind.Error)
                    return@launch
                }
                analytics?.trackEvent("avafli_email_verified")
                haptic(AvafliHaptics.Kind.Success)
                val previous = screenBeforeEmailVerify ?: _uiState.value.screen
                _uiState.value = _uiState.value.copy(
                    isVerifyingCode = false,
                    codeError = null,
                    unverified = false,
                    screen = previous,
                )
                // Reuse the dashboard's transient notice as the "Email verified ✓"
                // confirmation (auto-dismisses).
                postDashboardNotice(AvafliV2Strings.EMAIL_VERIFIED, retryable = false)
            } catch (e: Exception) {
                logger.error("Email verification code check failed: ${e.message}", e)
                val message = e.message ?: ""
                val codeError = when {
                    message.contains("expired", ignoreCase = true) -> AvafliV2Strings.CODE_EXPIRED
                    message.contains("attempts", ignoreCase = true) -> AvafliV2Strings.CODE_TOO_MANY_ATTEMPTS
                    else -> AvafliV2Strings.CODE_MISMATCH
                }
                _uiState.value = _uiState.value.copy(
                    isVerifyingCode = false,
                    codeError = codeError,
                    codeFieldReset = _uiState.value.codeFieldReset + 1,
                )
                haptic(AvafliHaptics.Kind.Error)
            }
        }
    }

    /**
     * Request a fresh soft-verification email. The code screen STAYS UP: a
     * failed resend surfaces in the code-error slot, a successful one leaves the
     * person ready to type. Mirrors the adoption resend's stay-on-screen fix.
     */
    fun resendEmailVerificationCode() {
        if (_uiState.value.isVerifyingCode || _uiState.value.isResendingCode) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(codeError = null, isResendingCode = true)
            try {
                api.resendEmailVerification()
            } catch (e: Exception) {
                logger.error("Resend email verification failed: ${e.message}", e)
                _uiState.value = _uiState.value.copy(codeError = AvafliV2Strings.CODE_RESEND_FAILED)
            } finally {
                _uiState.value = _uiState.value.copy(isResendingCode = false)
            }
        }
    }

    // ── How It Works ──

    fun showHowItWorks() {
        lastPrimaryScreen = _uiState.value.screen
        setScreen(ExperienceScreen.HowItWorks)
    }

    fun hideHowItWorks() {
        val previous = lastPrimaryScreen
        if (previous != null) {
            setScreen(previous)
        } else {
            setScreen(ExperienceScreen.Loading)
            load()
        }
    }

    // ── RTD opt-out (raised by the privacy webview's winr://delete bridge) ──

    /**
     * Raise the destructive delete confirmation. Since 2.9.4 the caller is
     * the in-app privacy webview intercepting the page's `winr://delete`
     * navigation ("Delete my data" section of the ?app=1 build).
     */
    fun showOptOutConfirmation() {
        if (_uiState.value.optOutPhase == OptOutPhase.Idle) {
            _uiState.value = _uiState.value.copy(optOutPhase = OptOutPhase.Confirming)
        }
    }

    /** Cancel / tap-outside. A no-op while in flight or after the deletion. */
    fun cancelOptOut() {
        when (_uiState.value.optOutPhase) {
            OptOutPhase.Confirming, is OptOutPhase.Failed ->
                _uiState.value = _uiState.value.copy(optOutPhase = OptOutPhase.Idle)
            else -> Unit
        }
    }

    /**
     * DELETE MY DATA tapped (initial attempt or retry after failure): performs
     * the RTD opt-out against the backend, persists the local silence flag
     * and the moment it lifts (3.2.0: 24 hours on),
     * and lands on [OptOutPhase.Done] — the V2 root then holds the success copy
     * for [OPT_OUT_SUCCESS_HOLD_MS] and dismisses the whole experience.
     * Failure keeps the confirmation up with [AvafliV2Strings.OPT_OUT_FAILED]; we
     * never pretend the deletion succeeded.
     */
    fun confirmOptOut() {
        when (_uiState.value.optOutPhase) {
            OptOutPhase.Confirming, is OptOutPhase.Failed -> Unit
            else -> return
        }
        _uiState.value = _uiState.value.copy(optOutPhase = OptOutPhase.InFlight)
        viewModelScope.launch {
            try {
                val ok = api.optOut()
                if (!ok) throw IllegalStateException("optOut returned success=false")
                preferencesStorage.saveOptedOut(true)
                // 24-hour rejoin (3.2.0): the block lifts a day from now.
                preferencesStorage.saveOptedOutUntil(nowMs() + Avafli.OPT_OUT_BLOCK_MS)
                Avafli.noteOptedOut()
                analytics?.trackEvent("avafli_opted_out")
                logger.info("User opted out of Avafli (RTD) — experience silenced for 24 hours")
                _uiState.value = _uiState.value.copy(optOutPhase = OptOutPhase.Done)
            } catch (e: Exception) {
                logger.error("Opt-out failed: ${e.message}", e)
                _uiState.value = _uiState.value.copy(
                    optOutPhase = OptOutPhase.Failed(AvafliV2Strings.OPT_OUT_FAILED),
                )
            }
        }
    }

    // ── Daily claim (V2: automatic on open) ──

    fun claimDailyEntries(auto: Boolean = false) {
        val screen = _uiState.value.screen as? ExperienceScreen.Streak ?: return
        if (isClaimingDaily) return
        isClaimingDaily = true

        viewModelScope.launch {
            try {
                val response = api.claimDailyEntries(TimeZone.getDefault().id)

                // Bonus entries from all sources (weekly/monthly bonuses, milestones).
                val streakBonusEntries = (response.weeklyBonusEntries ?: 0) +
                    (response.monthlyBonusEntries ?: 0) +
                    (response.milestone?.bonusEntries ?: 0) +
                    (response.monthlyMilestone?.bonusEntries ?: 0)

                val grant = DailyEntryGrant(
                    entries = response.entries,
                    streakDay = response.streakDay,
                    totalEntries = response.totalEntries,
                    weeklyBonusEntries = response.weeklyBonusEntries,
                    monthlyBonusEntries = response.monthlyBonusEntries,
                    milestone = response.milestone,
                )

                // Keep the display caches in sync so the post-celebration dashboard
                // shows the fresh totals (not the pre-claim snapshot).
                cachedBackendTotalEntries = response.totalEntries
                cachedBackendStreakDay = response.streakDay
                cachedBackendClaimedToday = true

                val updatedStreak = StreakState(
                    currentDay = response.streakDay,
                    claimedToday = true,
                    totalEntries = response.totalEntries,
                    lastClaimDate = LocalDate.now().toString(),
                )
                saveStreakState(updatedStreak)

                // The grant's entries carry base + streak bonuses so the
                // celebration ("YOU EARNED N" / "N ENTRIES ADDED") is complete.
                val grantEntries = response.entries + streakBonusEntries

                // V2 auto-claim routing (Day 1 AND Day 2+, unified — the
                // Day-1 celebration modal is gone): the celebration already
                // played (or is playing) at mount off the staged grant —
                // reconcile the staged numbers with server truth SILENTLY:
                // totals/streak update in place. claimRevealed is deliberately
                // left untouched — the celebration is never replayed. Day 1
                // only differs in the toast headline ("YOU'RE IN!" instead of
                // "YOU'RE ON A ROLL!").
                _uiState.value = _uiState.value.copy(
                    screen = ExperienceScreen.Streak(updatedStreak, response.entries, displayLadder),
                    claimedToday = true,
                    displayStreakDay = response.streakDay,
                    displayTotalEntries = response.totalEntries,
                    pendingRevealGrant = grant.copy(entries = grantEntries),
                    preClaimTotalEntries = response.totalEntries - grantEntries,
                    // A successful claim supersedes any "couldn't record your
                    // entry" notice (e.g. the retry just worked).
                    dashboardNotice = null,
                )
                // No-op if the reveal already played; arms the celebration
                // for the offline-cache open that staged no prediction.
                scheduleAutoReveal()
                isClaimingDaily = false
                Avafli.clearOfflineClaimRetry()

                analytics?.trackEvent(
                    "avafli_daily_entry_claimed",
                    buildMap {
                        put("day", response.streakDay)
                        put("entries", response.entries)
                        response.weeklyBonusEntries?.let { put("weekly_bonus", it) }
                        response.monthlyBonusEntries?.let { put("monthly_bonus", it) }
                        response.milestone?.let { put("milestone_day", it.day) }
                    }
                )
                onResult?.invoke(Result.success(grant))
            } catch (e: Exception) {
                isClaimingDaily = false
                handleClaimFailure(e, screen, auto)
            }
        }
    }

    private suspend fun handleClaimFailure(
        e: Exception,
        screen: ExperienceScreen.Streak,
        auto: Boolean,
    ) {
        // "Already claimed" means the user already got their entries today —
        // settle the dashboard into the claimed state. When local state did
        // NOT already know (this open predicted/celebrated a fresh grant, but
        // another device or an earlier open beat it), tell the user honestly
        // instead of silently celebrating entries this claim never granted.
        if (isAlreadyClaimedError(e)) {
            logger.debug("Already claimed today — updating local state")
            // The entry exists server-side — a queued offline retry is moot.
            Avafli.clearOfflineClaimRetry()
            val today = LocalDate.now().toString()
            val localAlreadyKnew = preferencesStorage.getLastClaimDate() == today
            val updated = screen.streakState.copy(
                claimedToday = true,
                lastClaimDate = today,
            )
            saveStreakState(updated)
            _uiState.value = _uiState.value.copy(
                screen = ExperienceScreen.Streak(updated, screen.entriesToday, screen.ladder),
                claimedToday = true,
                // Drop any staged celebration: it was for a grant this claim
                // did not make. The one-shot resync below pulls server truth.
                pendingRevealGrant = null,
                claimRevealed = false,
                preClaimTotalEntries = null,
            )
            if (!localAlreadyKnew) {
                postDashboardNotice(AvafliV2Strings.ALREADY_ENTERED_TODAY, retryable = false)
            }
            // Another device beat us between the status fetch and the claim, so
            // our cached totals are one claim behind — re-load once to pull the
            // authoritative streak/total. One-shot: never loop if status + claim
            // keep disagreeing.
            if (auto && !didResyncAfterAlreadyClaimed) {
                didResyncAfterAlreadyClaimed = true
                loadInternal()
            }
            return
        }

        // Geo-fence / expired-session rejections get their dedicated states —
        // an auto-claim that can never succeed must not fail silently.
        if (e is AvafliError.GeoBlocked) {
            logger.info("Geo-fence rejection on claim — showing the geo-blocked state")
            setScreen(ExperienceScreen.GeoBlocked)
            if (!auto) onResult?.invoke(Result.failure(e))
            return
        }
        if (e is AvafliError.TokenRefreshFailed) {
            logger.info("Session expired on claim — showing the session-expired state")
            setScreen(ExperienceScreen.SessionExpired)
            if (!auto) onResult?.invoke(Result.failure(e))
            return
        }

        // Auto-claim transport failure: settle back to server truth — drop the
        // predicted grant (if one was staged) and rest on the pre-claim numbers
        // in the UNCLAIMED state (never fake a local success) — and say so with
        // a non-blocking notice that carries a retry affordance.
        if (auto) {
            logger.debug("Auto-claim declined: ${e.message}")
            // Offline resilience: queue a same-day automatic retry (connectivity
            // regain / resume / capped backoff) so a transient drop can't cost
            // the streak if the user closes the drawer without tapping TRY
            // AGAIN. No-op for backend rejections (classifier-guarded).
            Avafli.enqueueOfflineClaimRetry(e)
            val settled = screen.streakState.copy(
                claimedToday = false,
                totalEntries = _uiState.value.preClaimTotalEntries
                    ?: screen.streakState.totalEntries,
                lastClaimDate = preferencesStorage.getLastClaimDate(),
            )
            _uiState.value = _uiState.value.copy(
                screen = ExperienceScreen.Streak(settled, screen.entriesToday, screen.ladder),
                claimedToday = false,
                displayTotalEntries = settled.totalEntries,
                pendingRevealGrant = null,
                claimRevealed = false,
                preClaimTotalEntries = null,
            )
            // "Check your connection" + TRY AGAIN is only true for failures a
            // retry can fix (transport drops, 5xx outages). A structured 4xx
            // backend rejection (giveaway ended/paused mid-session, upgrade-
            // required, opt-out) can never succeed on retry — settle silently
            // and re-load once so the drawer renders the truthful state (e.g.
            // the friendly no-giveaway screen). Matches iOS.
            val permanentRejection = e is AvafliError.ServerError && e.code in 400..499
            if (permanentRejection) {
                if (!didResyncAfterAlreadyClaimed) {
                    didResyncAfterAlreadyClaimed = true
                    loadInternal()
                }
            } else {
                postDashboardNotice(AvafliV2Strings.ENTRY_NOT_RECORDED, retryable = true)
            }
            return
        }

        logger.error("Failed to claim entries: ${e.message}", e)
        // Manual-claim transport failure also queues the same-day retry
        // (classifier-guarded no-op for backend rejections).
        Avafli.enqueueOfflineClaimRetry(e)
        setScreen(ExperienceScreen.Error(e.message ?: "Failed to claim entries"))
        onResult?.invoke(Result.failure(e))
    }

    // ── Dashboard notices ──

    /**
     * Posts a non-blocking dashboard banner. Non-retryable notices are
     * transient (auto-dismiss); retryable ones persist until retried/cleared.
     */
    private fun postDashboardNotice(message: String, retryable: Boolean) {
        _uiState.value = _uiState.value.copy(
            dashboardNotice = DashboardNotice(message, retryable),
        )
        if (!retryable) {
            viewModelScope.launch {
                delay(DASHBOARD_NOTICE_AUTO_DISMISS_MS)
                if (_uiState.value.dashboardNotice?.message == message) {
                    clearDashboardNotice()
                }
            }
        }
    }

    fun clearDashboardNotice() {
        _uiState.value = _uiState.value.copy(dashboardNotice = null)
    }

    /** TRY AGAIN on the "couldn't record today's entry" notice. */
    fun retryDailyClaim() {
        clearDashboardNotice()
        claimDailyEntries(auto = true)
    }

    /** RETRY on the offline state: fetch the status again. */
    fun retryAfterOffline() {
        if (_uiState.value.screen !is ExperienceScreen.Offline) return
        viewModelScope.launch {
            setScreen(ExperienceScreen.Loading)
            loadInternal()
        }
    }

    /**
     * Leaves the winner flow because the claim is not (or no longer) this
     * person's to make. With a giveaway running that is the normal dashboard,
     * reloaded; with none there is nothing behind the winner flow, so the
     * drawer is dismissed as it stands — no dashboard, no empty state.
     *
     * @return true when the drawer is being dismissed.
     */
    private suspend fun leaveWinnerFlow(): Boolean {
        suppressWinnerClaim = true
        Avafli.notePrizeClaimPending(false)
        if (activeGiveaway == null) {
            _uiState.value = _uiState.value.copy(
                isSubmittingClaim = false,
                isVerifyingCode = false,
                dismissRequested = true,
            )
            return true
        }
        _uiState.value = _uiState.value.copy(
            isSubmittingClaim = false,
            screen = ExperienceScreen.Loading,
            winnerClaimStep = WinnerClaimStep.Splash,
            claimCodeSend = ClaimCodeSend.Idle,
            claimCodeInfo = null,
            claimCodeResendAtMs = null,
            codeError = null,
        )
        loadInternal()
        return false
    }

    /**
     * RETRY on the session-expired state: re-registers the device (the expired
     * session's tokens are already cleared, so registration mints fresh ones
     * for the same device fingerprint) and reloads the experience.
     */
    fun retryAfterSessionExpiry() {
        if (_uiState.value.screen !is ExperienceScreen.SessionExpired) return
        viewModelScope.launch {
            setScreen(ExperienceScreen.Loading)
            val reRegistered = Avafli.reRegisterAfterSessionExpiry()
            if (!reRegistered) {
                setScreen(ExperienceScreen.SessionExpired)
                return@launch
            }
            loadInternal()
        }
    }

    /**
     * Determine whether [e] represents an "already claimed today" rejection.
     * Prefers the server's structured error code/type (parsed from the ServerError
     * body) and falls back to message-substring matching only as a last resort.
     */
    private fun isAlreadyClaimedError(e: Throwable): Boolean {
        if (e is com.avafli.avaflisdk.AvafliError.AlreadyClaimed) return true

        if (e is com.avafli.avaflisdk.AvafliError.ServerError) {
            val structured = try {
                val body = e.message ?: ""
                val start = body.indexOf('{')
                if (start >= 0) {
                    val obj = json.parseToJsonElement(body.substring(start)).jsonObject
                    val code = (obj["error"]?.jsonObject?.get("status")
                        ?: obj["error"]?.jsonObject?.get("code")
                        ?: obj["code"]
                        ?: obj["status"])?.jsonPrimitive?.contentOrNull
                    // ONLY the backend's real already-claimed status. Matching
                    // FAILED_PRECONDITION here fabricated a success ("already
                    // entered today" + lastClaimDate persisted) for permanent
                    // rejections: UPGRADE_REQUIRED, "Giveaway is not active",
                    // opt-out — silently killing the user's streak.
                    code?.uppercase()?.let {
                        it == "ALREADY_CLAIMED" || it == "ALREADY_EXISTS"
                    } ?: false
                } else false
            } catch (_: Exception) {
                false
            }
            if (structured) return true
        }

        return e.message?.contains("Already claimed", ignoreCase = true) == true
    }

    // ── Winner prize claim ──

    /**
     * Fire-and-forget daily claim while the winner flow is on screen — the
     * winner still accrues their streak entries, but nothing is revealed.
     */
    private fun silentDailyClaim() {
        viewModelScope.launch {
            try {
                val response = api.claimDailyEntries(TimeZone.getDefault().id)
                cachedBackendClaimedToday = true
                cachedBackendStreakDay = response.streakDay
                cachedBackendTotalEntries = response.totalEntries
                _uiState.value = _uiState.value.copy(claimedToday = true)
                logger.debug("Silent daily claim during winner flow: +${response.entries}")
                Avafli.clearOfflineClaimRetry()
            } catch (e: Exception) {
                logger.debug("Silent daily claim declined during winner flow: ${e.message}")
                Avafli.enqueueOfflineClaimRetry(e)
            }
        }
    }

    /**
     * Splash CONTINUE → the claim form, or (3.2.0) the email-ownership code
     * first when the block says it is required. An absent block is an older
     * backend or the platform flag off — straight to the form, as before.
     */
    fun winnerClaimContinue() {
        val screen = _uiState.value.screen as? ExperienceScreen.WinnerClaim ?: return
        if (screen.claim.verification?.required == true) {
            openClaimCodeStep()
            return
        }
        _uiState.value = _uiState.value.copy(winnerClaimStep = WinnerClaimStep.Form)
    }

    // ── Winner claim: email-ownership code (3.2.0) ──
    //
    // The server holds all state. Opening the step asks the backend for a
    // code (idempotent — a live one is re-used), and every answer carries the
    // verification block this screen then renders from.

    /** One send at a time — a Back/CONTINUE bounce must not double-send. */
    private var claimCodeSendInFlight = false

    /**
     * Shows the code screen — painted at once from the block in hand — and
     * makes the idempotent send call behind it.
     */
    private fun openClaimCodeStep() {
        val screen = _uiState.value.screen as? ExperienceScreen.WinnerClaim ?: return
        _uiState.value = _uiState.value.copy(
            winnerClaimStep = WinnerClaimStep.Code,
            isVerifyingCode = false,
            codeError = null,
            claimCodeInfo = null,
            claimCodeVerified = false,
            claimCodeSend = if (claimCodeSendInFlight) ClaimCodeSend.Sending else ClaimCodeSend.Idle,
            claimCodeResendAtMs = resendAtFrom(screen.claim.verification),
        )
        requestClaimCode(resend = false)
    }

    /** Back from the code screen → the splash. Sends and invalidates nothing. */
    fun claimCodeBack() {
        if (_uiState.value.winnerClaimStep != WinnerClaimStep.Code) return
        if (_uiState.value.claimCodeVerified) return
        _uiState.value = _uiState.value.copy(winnerClaimStep = WinnerClaimStep.Splash)
    }

    /** "Send a new code" — ignored until the cooldown has run out. */
    fun resendClaimCode() {
        if (_uiState.value.winnerClaimStep != WinnerClaimStep.Code) return
        val resendAt = _uiState.value.claimCodeResendAtMs
        if (resendAt != null && nowMs() < resendAt) return
        requestClaimCode(resend = true)
    }

    /** Retry beside an inline send failure — re-attempts the send that failed. */
    fun retryClaimCodeSend() {
        if (_uiState.value.winnerClaimStep != WinnerClaimStep.Code) return
        val failed = _uiState.value.claimCodeSend as? ClaimCodeSend.Failed ?: return
        if (!failed.retryable) return
        requestClaimCode(resend = failed.resend)
    }

    private fun requestClaimCode(resend: Boolean) {
        val screen = _uiState.value.screen as? ExperienceScreen.WinnerClaim ?: return
        if (claimCodeSendInFlight) return
        claimCodeSendInFlight = true
        _uiState.value = _uiState.value.copy(
            claimCodeSend = ClaimCodeSend.Sending,
            claimCodeInfo = null,
        )
        viewModelScope.launch {
            try {
                val response = api.sendClaimVerificationCode(screen.claim.giveawayId, resend)
                claimCodeSendInFlight = false
                val block = response.verification
                if (block != null && !block.required) {
                    // Proven in the meantime (another device, an earlier
                    // code) — nothing to enter.
                    claimInboxProven(block, celebrate = false)
                    return@launch
                }
                adoptClaimVerification(block)
                _uiState.value = _uiState.value.copy(
                    // A re-used live code (`sent: false`) says nothing extra.
                    claimCodeSend = if (response.sent) ClaimCodeSend.Sent else ClaimCodeSend.Idle,
                    claimCodeResendAtMs = resendAtFrom(block),
                    codeError = if (response.sent) null else _uiState.value.codeError,
                )
            } catch (e: Exception) {
                claimCodeSendInFlight = false
                logger.error("Claim code send failed: ${e.message}", e)
                handleClaimCodeSendFailure(e, resend)
            }
        }
    }

    private suspend fun handleClaimCodeSendFailure(e: Exception, resend: Boolean) {
        if (leftClaimCodeStep(e)) return
        val error = NetworkClient.callableError(e)
        val retryAt = error?.detailInt("retryAfterSeconds")
            ?.takeIf { it > 0 }
            ?.let { nowMs() + it * 1000L }
        _uiState.value = when (error?.reason) {
            // Not a failure to fix — the countdown on the button is the way on.
            REASON_RESEND_COOLDOWN -> _uiState.value.copy(
                claimCodeSend = ClaimCodeSend.Idle,
                claimCodeInfo = AvafliV2Strings.CLAIM_CODE_COOLDOWN,
                claimCodeResendAtMs = retryAt ?: (nowMs() + CLAIM_CODE_RESEND_COOLDOWN_MS),
            )
            REASON_SEND_LIMIT -> _uiState.value.copy(
                claimCodeSend = ClaimCodeSend.Failed(
                    error.message.orFallback(AvafliV2Strings.CLAIM_CODE_SEND_LIMIT),
                    retryable = false,
                ),
                claimCodeResendAtMs = retryAt ?: _uiState.value.claimCodeResendAtMs,
            )
            REASON_NO_EMAIL_ON_FILE -> _uiState.value.copy(
                claimCodeSend = ClaimCodeSend.Failed(
                    error.message.orFallback(AvafliV2Strings.CLAIM_NO_EMAIL_ON_FILE),
                    retryable = false,
                ),
            )
            REASON_SEND_FAILED -> _uiState.value.copy(
                claimCodeSend = ClaimCodeSend.Failed(
                    error.message.orFallback(AvafliV2Strings.CLAIM_CODE_SEND_FAILED),
                    retryable = true,
                    resend = resend,
                ),
            )
            else -> _uiState.value.copy(
                claimCodeSend = ClaimCodeSend.Failed(
                    if (e is AvafliError.NetworkError) AvafliV2Strings.CLAIM_CODE_NETWORK
                    else AvafliV2Strings.CLAIM_CODE_SEND_FAILED,
                    retryable = true,
                    resend = resend,
                ),
            )
        }
    }

    /**
     * Check the six-digit claim code. Approved → a brief confirmation, then
     * the claim form. Every failure leaves a way on: the tries left, the fresh
     * code the backend already sent, the resend countdown, or a retry.
     */
    fun submitClaimCode(code: String) {
        val screen = _uiState.value.screen as? ExperienceScreen.WinnerClaim ?: return
        if (_uiState.value.winnerClaimStep != WinnerClaimStep.Code) return
        if (_uiState.value.isVerifyingCode || _uiState.value.claimCodeVerified) return
        _uiState.value = _uiState.value.copy(
            isVerifyingCode = true,
            codeError = null,
            claimCodeInfo = null,
            // "Code sent" has done its job once a code is being checked.
            claimCodeSend = _uiState.value.claimCodeSend
                .takeUnless { it is ClaimCodeSend.Sent } ?: ClaimCodeSend.Idle,
        )
        viewModelScope.launch {
            try {
                val response = api.confirmClaimVerificationCode(screen.claim.giveawayId, code)
                if (!response.verified) {
                    // Envelope said not-verified without throwing — a plain
                    // mismatch, never a silent success.
                    _uiState.value = _uiState.value.copy(
                        isVerifyingCode = false,
                        codeError = AvafliV2Strings.CODE_MISMATCH,
                        claimCodeFieldReset = _uiState.value.claimCodeFieldReset + 1,
                    )
                    haptic(AvafliHaptics.Kind.Error)
                    return@launch
                }
                claimInboxProven(
                    response.verification ?: ClaimVerificationBlock(required = false),
                    celebrate = true,
                )
            } catch (e: Exception) {
                logger.error("Claim code check failed: ${e.message}", e)
                handleClaimCodeCheckFailure(e)
            }
        }
    }

    private suspend fun handleClaimCodeCheckFailure(e: Exception) {
        _uiState.value = _uiState.value.copy(isVerifyingCode = false)
        if (leftClaimCodeStep(e)) return
        val error = NetworkClient.callableError(e)
        val ui = _uiState.value
        val retryAt = error?.detailInt("retryAfterSeconds")
            ?.takeIf { it > 0 }
            ?.let { nowMs() + it * 1000L }
        _uiState.value = when (error?.reason) {
            REASON_CODE_MISMATCH -> ui.copy(
                codeError = AvafliV2Strings.claimCodeMismatch(error.detailInt("attemptsRemaining")),
                claimCodeFieldReset = ui.claimCodeFieldReset + 1,
            )
            // The code was dead and the backend has ALREADY sent a new one —
            // a notice, not an error; the countdown restarts from its block.
            REASON_FRESH_CODE_SENT -> {
                val block = AvafliApi.parseClaimVerification(error.detailObject("verification"))
                adoptClaimVerification(block)
                _uiState.value.copy(
                    claimCodeInfo = error.message.orFallback(AvafliV2Strings.CLAIM_CODE_FRESH_SENT),
                    claimCodeSend = ClaimCodeSend.Idle,
                    claimCodeResendAtMs = resendAtFrom(block)
                        ?: (nowMs() + CLAIM_CODE_RESEND_COOLDOWN_MS),
                    claimCodeFieldReset = ui.claimCodeFieldReset + 1,
                )
            }
            // The code was dead and its replacement could not go out yet.
            REASON_RESEND_COOLDOWN -> ui.copy(
                claimCodeInfo = AvafliV2Strings.CLAIM_CODE_COOLDOWN,
                claimCodeSend = ClaimCodeSend.Idle,
                claimCodeResendAtMs = retryAt ?: (nowMs() + CLAIM_CODE_RESEND_COOLDOWN_MS),
                claimCodeFieldReset = ui.claimCodeFieldReset + 1,
            )
            REASON_SEND_LIMIT -> ui.copy(
                claimCodeSend = ClaimCodeSend.Failed(
                    error.message.orFallback(AvafliV2Strings.CLAIM_CODE_SEND_LIMIT),
                    retryable = false,
                ),
                claimCodeResendAtMs = retryAt ?: ui.claimCodeResendAtMs,
                claimCodeFieldReset = ui.claimCodeFieldReset + 1,
            )
            REASON_SEND_FAILED -> ui.copy(
                claimCodeSend = ClaimCodeSend.Failed(
                    error.message.orFallback(AvafliV2Strings.CLAIM_CODE_SEND_FAILED),
                    retryable = true,
                    resend = true,
                ),
                claimCodeFieldReset = ui.claimCodeFieldReset + 1,
            )
            REASON_NO_EMAIL_ON_FILE -> ui.copy(
                claimCodeSend = ClaimCodeSend.Failed(
                    error.message.orFallback(AvafliV2Strings.CLAIM_NO_EMAIL_ON_FILE),
                    retryable = false,
                ),
            )
            else -> when {
                error?.status == "INVALID_ARGUMENT" -> ui.copy(
                    codeError = AvafliV2Strings.CLAIM_CODE_INVALID,
                    claimCodeFieldReset = ui.claimCodeFieldReset + 1,
                )
                // Transport failure, or anything unrecognized: what they
                // typed stays in the field and VERIFY tries it again.
                e is AvafliError.NetworkError -> ui.copy(codeError = AvafliV2Strings.CLAIM_CODE_NETWORK)
                else -> ui.copy(codeError = AvafliV2Strings.CLAIM_CODE_FAILED)
            }
        }
        haptic(AvafliHaptics.Kind.Error)
    }

    /**
     * Failures that end the code step altogether. Returns true when [e] was
     * one (the screen has already moved on).
     *
     * A claim that expired, was withdrawn, or is not this person's has no
     * code to enter: fall back to the dashboard the same way a rejected
     * submit does, with the backend's own sentence as the notice so the
     * person learns why.
     */
    private suspend fun leftClaimCodeStep(e: Exception): Boolean {
        when (e) {
            is AvafliError.GeoBlocked -> {
                setScreen(ExperienceScreen.GeoBlocked)
                return true
            }
            is AvafliError.TokenRefreshFailed -> {
                setScreen(ExperienceScreen.SessionExpired)
                return true
            }
            else -> Unit
        }
        val error = NetworkClient.callableError(e) ?: return false
        if (error.reason != null) return false
        val claimGone = error.status == "FAILED_PRECONDITION" ||
            error.message?.contains("Not the winner") == true
        if (!claimGone) return false

        logger.info("Prize claim no longer open (${error.message}) — leaving the winner flow")
        if (leaveWinnerFlow()) return true
        val reason = error.message?.takeIf { it.isNotBlank() && it != "Not the winner" }
        if (reason != null && _uiState.value.screen is ExperienceScreen.Streak) {
            postDashboardNotice(reason, retryable = false)
        }
        return true
    }

    /**
     * The inbox is proven. Updates the in-memory block so the rest of the
     * session never re-asks, then opens the form — after the brief
     * confirmation when the person just entered the code ([celebrate]).
     */
    private suspend fun claimInboxProven(block: ClaimVerificationBlock, celebrate: Boolean) {
        adoptClaimVerification(block.copy(required = false))
        _uiState.value = _uiState.value.copy(
            isVerifyingCode = false,
            codeError = null,
            claimCodeInfo = null,
            claimCodeSend = ClaimCodeSend.Idle,
            claimCodeResendAtMs = null,
            claimCodeVerified = celebrate,
        )
        if (celebrate) {
            haptic(AvafliHaptics.Kind.Success)
            delay(CLAIM_CODE_VERIFIED_HOLD_MS)
        }
        // Only from the code screen: a person who went Back to the splash
        // meanwhile reaches the form on their next CONTINUE.
        val ui = _uiState.value
        _uiState.value = if (
            ui.screen is ExperienceScreen.WinnerClaim && ui.winnerClaimStep == WinnerClaimStep.Code
        ) {
            ui.copy(winnerClaimStep = WinnerClaimStep.Form, claimCodeVerified = false)
        } else {
            ui.copy(claimCodeVerified = false)
        }
    }

    /** Replaces the in-memory `prizeClaim.verification` with the backend's latest. */
    private fun adoptClaimVerification(block: ClaimVerificationBlock?) {
        block ?: return
        val screen = _uiState.value.screen as? ExperienceScreen.WinnerClaim ?: return
        _uiState.value = _uiState.value.copy(
            screen = ExperienceScreen.WinnerClaim(screen.claim.copy(verification = block)),
        )
    }

    /**
     * When "Send a new code" re-enables, from the block's `resendAvailableAt`.
     * Null → now. The backend's cooldown is 60 seconds, so a device clock
     * that disagrees with the server can never stretch the wait beyond that.
     */
    private fun resendAtFrom(block: ClaimVerificationBlock?): Long? {
        val at = block?.resendAvailableAt?.let(::parseIsoMs) ?: return null
        val now = nowMs()
        if (at <= now) return null
        return minOf(at, now + CLAIM_CODE_RESEND_COOLDOWN_MS)
    }

    private fun parseIsoMs(iso: String): Long? =
        runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
            ?: runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull()

    private fun String?.orFallback(fallback: String): String =
        this?.takeIf { it.isNotBlank() } ?: fallback

    /** DONE on the post-submit share screen → the confirmation card (2.9). */
    fun winnerShareDone() {
        val share = _uiState.value.winnerClaimStep as? WinnerClaimStep.Share ?: return
        _uiState.value = _uiState.value.copy(
            winnerClaimStep = WinnerClaimStep.Confirmation(
                claimNumber = share.claimNumber,
                submittedAt = share.submittedAt,
            ),
        )
    }

    /** One-shot guard so DONE-then-close (or double taps) never double-posts. */
    private var claimStoryPosted = false

    /**
     * Post-submit story attach (2.9): the share screen shows AFTER submit, so
     * a typed story rides the new `attachClaimStory` callable instead of the
     * claim payload. Called on DONE and on any share-screen dismiss/close —
     * the claim must never lose the story because the person swiped away.
     *
     * Fire-and-forget with ONE retry: failures are logged, never block the
     * flow, and never surface an error (the claim itself is already in).
     * ATOMIC start + NonCancellable so the post survives the drawer (and the
     * ViewModel) being torn down right after a dismiss-triggered call.
     */
    fun attachClaimStory(story: String) {
        val trimmed = story.trim()
        if (trimmed.isEmpty() || claimStoryPosted) return
        claimStoryPosted = true
        viewModelScope.launch(start = CoroutineStart.ATOMIC) {
            withContext(NonCancellable) {
                repeat(2) { attempt ->
                    try {
                        if (api.attachClaimStory(trimmed)) {
                            logger.debug("Claim story attached")
                            return@withContext
                        }
                        logger.debug("attachClaimStory returned saved=false (attempt ${attempt + 1})")
                    } catch (e: Exception) {
                        logger.debug("attachClaimStory failed (attempt ${attempt + 1}): ${e.message}")
                    }
                }
            }
        }
    }

    /**
     * SUBMIT on the claim form. Success → confirmation screen. A backend
     * "Not the winner"/"Already submitted" rejection falls back to the normal
     * dashboard silently (logged); transport failures surface inline.
     *
     * 3.2.0: `claim_verification_required` (the state changed underneath us)
     * keeps the typed form in memory and detours through the code screen.
     */
    fun submitPrizeClaim(form: PrizeClaimForm) {
        val screen = _uiState.value.screen as? ExperienceScreen.WinnerClaim ?: return
        if (_uiState.value.isSubmittingClaim) return
        if (!form.isValid) return
        _uiState.value = _uiState.value.copy(claimSubmitError = null, isSubmittingClaim = true)

        viewModelScope.launch {
            try {
                val response = api.submitPrizeClaim(
                    giveawayId = screen.claim.giveawayId,
                    firstName = form.firstName.trim(),
                    lastName = form.lastName.trim(),
                    // Send the bare validated 10-digit number (blank → omitted).
                    phone = AvafliFieldValidation.normalizedPhoneOrNull(form.phone),
                    street = form.street.trim(),
                    apt = form.apt.trim().ifEmpty { null },
                    city = form.city.trim(),
                    state = form.state.trim(),
                    zip = form.zip.trim(),
                    country = form.country,
                    photoBase64 = form.photoBase64,
                    story = form.story.trim().ifEmpty { null },
                    // 2.9: the single OPTIONAL likeness/promo checkbox state.
                    promoConsentGranted = form.authorizesLikeness,
                )
                // 2.9: the share step comes AFTER submit — the claim is safely
                // in, so abandoning the share screen loses nothing.
                // The claim is in — nothing is pending any more.
                Avafli.notePrizeClaimPending(false)
                haptic(AvafliHaptics.Kind.Success)
                _uiState.value = _uiState.value.copy(
                    isSubmittingClaim = false,
                    submittedClaimForm = form,
                    claimFormDraft = null,
                    winnerClaimStep = WinnerClaimStep.Share(
                        claimNumber = response.claimNumber,
                        submittedAt = response.submittedAt,
                    ),
                )
                analytics?.trackEvent(
                    "avafli_prize_claim_submitted",
                    mapOf(
                        "giveaway_id" to screen.claim.giveawayId,
                        "claim_number" to response.claimNumber,
                    ),
                )
            } catch (e: Exception) {
                if (NetworkClient.callableError(e)?.reason == REASON_VERIFICATION_REQUIRED) {
                    // The inbox still has to be proven. Nothing typed is
                    // lost: the form reopens from this draft after the code.
                    logger.info("Prize claim needs the email code first — showing the code screen")
                    val current = _uiState.value.screen as? ExperienceScreen.WinnerClaim ?: screen
                    _uiState.value = _uiState.value.copy(
                        isSubmittingClaim = false,
                        claimFormDraft = form,
                        screen = ExperienceScreen.WinnerClaim(
                            current.claim.copy(
                                verification = (current.claim.verification ?: ClaimVerificationBlock())
                                    .copy(required = true),
                            ),
                        ),
                    )
                    openClaimCodeStep()
                    return@launch
                }
                val message = e.message ?: ""
                if (message.contains("Not the winner") || message.contains("Already submitted")) {
                    // Stale/duplicate winner state — never trap the user in the
                    // claim flow. Fall back to the normal dashboard silently.
                    logger.info("Prize claim rejected ($message) — leaving the winner flow")
                    leaveWinnerFlow()
                    return@launch
                }
                logger.error("Prize claim submit failed: ${e.message}", e)
                _uiState.value = _uiState.value.copy(
                    isSubmittingClaim = false,
                    claimSubmitError = AvafliV2Strings.CLAIM_SUBMIT_FAILED,
                )
            }
        }
    }

    // ── Helpers ──

    private fun setScreen(screen: ExperienceScreen) {
        _uiState.value = _uiState.value.copy(
            screen = screen,
            giveaway = activeGiveaway ?: _uiState.value.giveaway,
            sdkConfig = sdkConfig ?: _uiState.value.sdkConfig,
        )
    }

    private fun loadStreakState(): StreakState = StreakState(
        currentDay = preferencesStorage.getStreakDay(),
        totalEntries = preferencesStorage.getTotalEntries(),
        lastClaimDate = preferencesStorage.getLastClaimDate(),
        completedDays = preferencesStorage.getCompletedDays(),
    )

    private fun saveStreakState(state: StreakState) {
        preferencesStorage.saveStreakDay(state.currentDay)
        preferencesStorage.saveTotalEntries(state.totalEntries)
        state.lastClaimDate?.let { preferencesStorage.saveLastClaimDate(it) }
        preferencesStorage.saveCompletedDays(state.completedDays)
    }
}
