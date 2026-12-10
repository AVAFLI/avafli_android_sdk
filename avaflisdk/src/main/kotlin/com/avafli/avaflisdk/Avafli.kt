package com.avafli.avaflisdk

import android.Manifest
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.avafli.avaflisdk.domain.DailyEntryGrant
import com.avafli.avaflisdk.domain.Giveaway
import com.avafli.avaflisdk.domain.SdkConfig
import com.avafli.avaflisdk.network.NetworkClient
import com.avafli.avaflisdk.network.AvafliApi
import com.avafli.avaflisdk.offline.AvafliOfflineResilience
import com.avafli.avaflisdk.offline.OfflineErrorClassifier
import com.avafli.avaflisdk.offline.PendingIntent
import com.avafli.avaflisdk.offline.RetryOutcome
import com.avafli.avaflisdk.services.Logger
import com.avafli.avaflisdk.services.PushNotificationManager
import com.avafli.avaflisdk.storage.PreferencesStorage
import com.avafli.avaflisdk.storage.SecureStorage
import com.avafli.avaflisdk.ui.AvafliExperienceActivity
import com.avafli.avaflisdk.ui.AvafliExperienceViewModel
import com.avafli.avaflisdk.ui.v2.AvafliV2ImageWarmer
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.lang.ref.WeakReference
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.util.TimeZone

/**
 * Main public API for the Avafli SDK.
 * Singleton — initialize once via [configure]; the V2 experience then auto-opens
 * on the first app-open of each calendar day. Publishers that need to control
 * WHEN the drawer appears set [AvafliConfiguration.autoOpen] and/or call
 * [present], [holdAutoOpen] and [releaseAutoOpen] — the default is unchanged.
 */
object Avafli {

    /** Request code for the Android 13+ POST_NOTIFICATIONS runtime prompt. */
    private const val REQUEST_CODE_POST_NOTIFICATIONS = 0x7717

    /** 24-hour rejoin (3.2.0): how long "Delete my data" blocks this device. */
    internal const val OPT_OUT_BLOCK_MS = 24 * 60 * 60 * 1000L

    /**
     * When the server still reports the block after the local time passed
     * (clock skew, sweep lag), the next attempt waits at least this long —
     * a server time that is already behind this device's clock can never
     * turn every foreground into a registration attempt.
     */
    internal const val OPT_OUT_RECHECK_FLOOR_MS = 15 * 60 * 1000L

    /**
     * Pending prize claim (3.2.0): the least time between two auto-opens made
     * on host-activity resume because a claim is waiting. A cold start
     * ([configure]) always gets one.
     */
    internal const val CLAIM_REOPEN_INTERVAL_MS = 30 * 60 * 1000L

    private var config: AvafliConfiguration? = null
    private var secureStorage: SecureStorage? = null
    private var preferencesStorage: PreferencesStorage? = null
    private var networkClient: NetworkClient? = null
    private var api: AvafliApi? = null
    private var logger: Logger? = null
    private var pushManager: PushNotificationManager? = null
    private var cachedGiveaway: Giveaway? = null
    private var cachedSdkConfig: SdkConfig? = null
    private var pendingCallback: ((Result<DailyEntryGrant>) -> Unit)? = null

    /**
     * Cached "publisher suspended" flag. Set when device registration fails with a
     * suspended/revoked error so repeat launches short-circuit without re-hitting the
     * backend. When true, the experience is never presented.
     */
    @Volatile
    private var isSuspended: Boolean = false

    /**
     * RTD opt-out — from the backend or the persisted local flag. While true the
     * experience is never presented. Since 3.2.0 the block lifts 24 hours after
     * the deletion (see [liftOptOutIfDue]).
     */
    @Volatile
    private var cachedOptedOut: Boolean = false

    /** Single-flight guard for the foreground rejoin (see [rejoinIfOptOutLapsed]). */
    private var rejoinJob: Job? = null

    /** Wall clock — a seam so tests can move time past the 24-hour block. */
    internal var nowMs: () -> Long = { System.currentTimeMillis() }

    /**
     * Backend truth for whether this person has confirmed email + consent
     * (drives the unregistered impression cap for auto-present).
     */
    @Volatile
    private var cachedEmailConsent: Boolean? = null

    /**
     * Adoption re-entry (2.9): the register/status response reported a parked
     * verification-gated adoption (`adoptionPending: true`, OPTIONAL field).
     * The experience resumes at the code screen (via `restageAdoption`)
     * instead of email capture. Cleared when the adoption completes.
     */
    @Volatile
    private var cachedAdoptionPending: Boolean = false

    /**
     * Pending prize claim (3.2.0): the latest registerDevice / getActiveGiveaway
     * response carried `prizeClaim.status == "pending"`. While true the
     * auto-open is not held back by the once-per-day mark, the unregistered
     * impression cap or RETURNING_USERS_ONLY — a winner who closed the drawer
     * can always get back to their claim. Cleared by any later response
     * without a pending claim.
     */
    @Volatile
    private var cachedClaimPending: Boolean = false

    /**
     * This launch still owes the winner its pending-claim auto-open: set by
     * [configure], spent when that open is presented. Until then the
     * 30-minute throttle does not apply.
     */
    @Volatile
    private var claimOpenOwedThisLaunch: Boolean = false

    /** Registration finished (success or failure) — auto-present waits for it. */
    @Volatile
    private var registrationComplete: Boolean = false

    /**
     * Completes when the configure-time registration finishes (success or
     * failure) so a publisher's [present] call can wait for it instead of
     * racing `registerDevice`. Replaced on every [configure].
     */
    private var registrationGate: CompletableDeferred<Unit> = CompletableDeferred()

    /**
     * Presentation control (3.1.4): this session's `registerDevice` created the
     * device's user record (`isNewUser: true`). [AvafliAutoOpen.RETURNING_USERS_ONLY]
     * skips the auto-open for exactly this session. Absent flag → false (returning).
     */
    @Volatile
    private var isNewUserSession: Boolean = false

    /** [holdAutoOpen] is in effect — the once-a-day auto-open is deferred. */
    @Volatile
    private var autoOpenHeld: Boolean = false

    /**
     * The experience Activity is on screen (set on launch, cleared when it
     * finishes) — a second [present] while open is a no-op.
     */
    @Volatile
    private var experienceOnScreen: Boolean = false

    /**
     * Boot resilience (3.1.4): the configure-time status fetch / registration
     * failed with a NETWORK-class error, so the next host-activity resume
     * re-runs it (and the auto-open check) instead of staying dark until the
     * next cold start. Nothing is marked or counted on a failed boot.
     */
    @Volatile
    private var bootRefreshPending: Boolean = false
    private var bootRetryJob: Job? = null

    private var currentActivity: WeakReference<Activity>? = null
    private var lifecycleCallbacksRegistered = false

    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())

    /** Lenient parser for extracting structured error codes from server error bodies. */
    private val suspendedJson = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * @internal JVM-unit-test seam: the storage + API layer that [configure]
     * otherwise builds from the host Context (EncryptedSharedPreferences needs
     * the Android Keystore). Never set in production.
     */
    internal class TestDependencies(
        val secureStorage: SecureStorage,
        val preferencesStorage: PreferencesStorage,
        val api: AvafliApi,
    )

    internal var testDependencies: TestDependencies? = null

    /**
     * Configure the Avafli SDK.
     *
     * This is the single entry point — call once at app launch. Registers the
     * device (always — DAU/MAU tracking does not depend on the presentation
     * mode), then auto-presents the experience (at most once per calendar day)
     * per the V2 flow and [AvafliConfiguration.autoOpen]. Auto-open is on
     * unless the server kill-switch (sdkConfig.experience.autoOpenEnabled) or
     * the effective auto-open mode turns it off.
     *
     * @param configuration A [AvafliConfiguration] with your API key, environment, and options.
     */
    fun configure(configuration: AvafliConfiguration) {
        val appContext = configuration.context.applicationContext

        // Store config with application context
        val resolvedConfig = configuration.copy(context = appContext)

        this.config = resolvedConfig
        this.logger = Logger(resolvedConfig.isDebug)
        this.secureStorage = testDependencies?.secureStorage ?: SecureStorage(appContext)
        this.preferencesStorage = testDependencies?.preferencesStorage ?: PreferencesStorage(appContext)
        this.networkClient = NetworkClient(resolvedConfig, secureStorage!!, logger!!)
        this.api = testDependencies?.api ?: AvafliApi(networkClient!!, logger!!)
        this.pushManager = PushNotificationManager(api!!, logger!!)

        // Re-check suspension state on every configure — a previously suspended
        // publisher may have been re-enabled since the last launch.
        isSuspended = false
        registrationComplete = false
        isNewUserSession = false
        bootRefreshPending = false
        claimOpenOwedThisLaunch = true
        // A present() parked on the previous gate re-checks and re-parks on
        // the new one (registrationComplete is false again).
        registrationGate.complete(Unit)
        registrationGate = CompletableDeferred()
        // Restore the persisted RTD flag so an opted-out user stays suppressed
        // even before (or without) a network round-trip.
        cachedOptedOut = preferencesStorage?.isOptedOut() ?: false

        logger?.info("Avafli SDK configured (env: ${resolvedConfig.environment.name}, debug: ${resolvedConfig.isDebug})")

        // Offline resilience (launch item 15): connectivity monitor + persisted
        // same-day retry queue + offline analytics buffering.
        val offline = AvafliOfflineResilience.activate(
            context = appContext,
            store = preferencesStorage!!,
            scope = scope,
            logger = logger,
        )
        offline.coordinator.retryHandler = { kind -> performOfflineRetry(kind) }
        // Next-launch flush of analytics buffered during a previous offline run.
        offline.flushAnalyticsBuffer()

        // 24-hour rejoin (3.2.0): a block that has run out is lifted BEFORE
        // the registration below, which then starts a brand-new participant.
        liftOptOutIfDue()

        // Auto-present on activity resumes too (covers the "app stayed in memory
        // overnight" case — a new day should re-open the experience).
        registerLifecycleCallbacks(appContext)

        // Register device and submit user profile in background
        val user = resolvedConfig.user
        logger?.debug(if (user.isGuest) "User set: guest session" else "User set: ${user.id}")

        scope.launch {
            try {
                registerDeviceIfNeeded(appContext)
            } catch (e: AvafliError.ServiceUnavailable) {
                // Publisher suspended/revoked — cache so repeat launches short-circuit and
                // notify any custom-UI callback awaiting the result. Not logged as an
                // error: this is an expected degrade.
                isSuspended = true
                logger?.info("Publisher account suspended; Avafli experience unavailable")
                consumePendingCallback()?.invoke(Result.failure(e))
            } catch (e: Exception) {
                // An integration mistake (wrong API key, bundle ID not registered to this
                // publisher) lands here rather than in the suspension branch above, and is
                // logged at ERROR with the server's own wording — it is the developer's
                // problem to fix and they need to be told what it actually is.
                logger?.error("Avafli device registration failed — the experience will not appear. ${e.message}", e)
                // NETWORK-class failure (offline/timeout): queue a same-day retry
                // on connectivity regain / resume / capped backoff. Backend
                // rejections are NOT queued — they'd only be rejected again.
                if (OfflineErrorClassifier.isRetriable(e)) {
                    AvafliOfflineResilience.shared?.coordinator?.enqueue(PendingIntent.Kind.REGISTRATION)
                }
            }
            registrationComplete = true
            registrationGate.complete(Unit)
            autoPresentIfEligible()
            // Launch trigger for the offline retry queue: a pending same-day
            // claim persisted before a kill retries now that the session is
            // (re)established.
            AvafliOfflineResilience.shared?.coordinator?.noteLaunch()

            // Submit user profile once we have a token
            if (secureStorage?.getToken() != null) {
                try {
                    // Advertising-id collection removed Aug 2026: the SDK collects no
                    // Google advertising ID (GAID). The backend maid_id field remains
                    // optional-absent for a future opt-in attribution feature.
                    api?.submitUserProfile(
                        firstName = user.firstName,
                        lastName = user.lastName,
                        phone = user.phone,
                        // Guests get the SDK-minted stable id; a later configure
                        // with the signed-in user overwrites it in place.
                        publisherUserId = if (user.isGuest) {
                            secureStorage?.loadOrCreateGuestId() ?: "avafli_guest_unpersisted"
                        } else user.id
                    )
                } catch (e: Exception) {
                    logger?.error("Failed to submit user profile: ${e.message}", e)
                }
            }
        }
    }

    // ── Auto-present (V2 experience: open once per calendar day on app open) ──

    private fun registerLifecycleCallbacks(appContext: Context) {
        if (lifecycleCallbacksRegistered) return
        val application = appContext as? Application ?: return
        lifecycleCallbacksRegistered = true
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) = onHostActivityResumed(activity)

            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /**
     * A host (non-Avafli) Activity resumed. Split out of the lifecycle callback
     * so JVM tests can drive it directly.
     */
    internal fun onHostActivityResumed(activity: Activity) {
        if (activity is AvafliExperienceActivity) return
        currentActivity = WeakReference(activity)
        retryBootRefreshIfNeeded()
        rejoinIfOptOutLapsed()
        autoPresentIfEligible()
        // Foreground trigger for the offline retry queue + buffered-
        // analytics flush.
        AvafliOfflineResilience.shared?.coordinator?.noteForeground()
        AvafliOfflineResilience.shared?.flushAnalyticsBuffer()
    }

    /**
     * Boot resilience (3.1.4): re-run the failed configure-time registration /
     * status fetch on foreground, then the auto-open check. Single-flight, and
     * only once the boot attempt itself has finished.
     */
    private fun retryBootRefreshIfNeeded() {
        if (!bootRefreshPending || !registrationComplete) return
        if (bootRetryJob?.isActive == true) return
        val context = config?.context ?: return
        bootRetryJob = scope.launch {
            try {
                registerDeviceIfNeeded(context)
            } catch (e: AvafliError.ServiceUnavailable) {
                // Same degrade as the configure path: suspended/revoked.
                isSuspended = true
                logger?.info("Publisher account suspended; Avafli experience unavailable")
            } catch (e: Exception) {
                logger?.warn("Boot refresh retry failed: ${e.message}")
            }
            autoPresentIfEligible()
        }
    }

    // ── 24-hour rejoin after "Delete my data" (3.2.0) ──

    /**
     * Lifts a local opt-out whose 24 hours have passed: clears the flag and
     * every piece of the deleted profile's session (tokens, user id,
     * email-submitted flag, streak, once-per-day mark, impression counter,
     * adoption stamp, queued retries, in-memory caches) and keeps the device
     * id. The next registration then mints a brand-new participant, who sees
     * the normal email capture under the normal rules.
     *
     * Before that moment this changes nothing. An opt-out cached before 3.2.0
     * has no stored time: it is stamped "now + 24 hours" here and lifts then.
     *
     * @return true when the opt-out was lifted by this call.
     */
    private fun liftOptOutIfDue(): Boolean {
        if (!cachedOptedOut) return false
        val prefs = preferencesStorage ?: return false
        val now = nowMs()
        val until = prefs.getOptedOutUntil()?.takeIf { it > 0L }
            ?: (now + OPT_OUT_BLOCK_MS).also { prefs.saveOptedOutUntil(it) }
        if (now < until) return false

        logger?.info("Opt-out block has lifted — rejoining as a new participant")
        secureStorage?.clearSession()
        prefs.clearForRejoin()
        AvafliOfflineResilience.shared?.coordinator?.let {
            it.clear(PendingIntent.Kind.CLAIM)
            it.clear(PendingIntent.Kind.REGISTRATION)
        }
        cachedOptedOut = false
        cachedGiveaway = null
        cachedClaimPending = false
        cachedEmailConsent = null
        cachedAdoptionPending = false
        isNewUserSession = false
        return true
    }

    /**
     * Foreground half of the rejoin: the app stayed in memory past the 24
     * hours, so there is no `configure()` to lift the block. Single-flight;
     * a no-op (no network, nothing presented) until the time has passed.
     */
    private fun rejoinIfOptOutLapsed() {
        if (!cachedOptedOut || !registrationComplete) return
        if (rejoinJob?.isActive == true) return
        if (!liftOptOutIfDue()) return
        val context = config?.context ?: return
        rejoinJob = scope.launch {
            try {
                registerDeviceIfNeeded(context)
            } catch (e: AvafliError.ServiceUnavailable) {
                // Same degrade as the configure path: suspended/revoked.
                isSuspended = true
                logger?.info("Publisher account suspended; Avafli experience unavailable")
            } catch (e: Exception) {
                logger?.warn("Registration after the opt-out lifted failed: ${e.message}")
                if (OfflineErrorClassifier.isRetriable(e)) {
                    AvafliOfflineResilience.shared?.coordinator?.enqueue(PendingIntent.Kind.REGISTRATION)
                }
            }
            autoPresentIfEligible()
        }
    }

    /**
     * The backend reports this person as opted out. Caches the flag and the
     * moment it lifts: the server's `optedOutUntil` when it sent one (never
     * sooner than [OPT_OUT_RECHECK_FLOOR_MS] from now, so a rejoin attempt
     * that was answered "still opted out" is retried after that time, once —
     * never in a loop), else the time already stored, else 24 hours from now.
     */
    private fun noteServerOptOut(optedOutUntil: String?) {
        cachedOptedOut = true
        val prefs = preferencesStorage ?: return
        prefs.saveOptedOut(true)
        val now = nowMs()
        val serverUntil = optedOutUntil?.let { iso ->
            runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull()
                ?: runCatching { OffsetDateTime.parse(iso).toInstant().toEpochMilli() }.getOrNull()
        }
        val until = when {
            serverUntil != null -> maxOf(serverUntil, now + OPT_OUT_RECHECK_FLOOR_MS)
            else -> prefs.getOptedOutUntil()?.takeIf { it > now } ?: (now + OPT_OUT_BLOCK_MS)
        }
        prefs.saveOptedOutUntil(until)
    }

    /**
     * Presents the experience automatically, at most once per calendar day, when
     * all conditions allow. Called after registration completes and on each
     * activity resume. All short-circuits are silent by design:
     * - server kill-switch: sdkConfig.experience.autoOpenEnabled
     * - effective auto-open mode (most restrictive of the server's
     *   experience.autoOpenMode and [AvafliConfiguration.autoOpen]): NEVER
     *   never auto-opens; RETURNING_USERS_ONLY skips the first-registration session
     * - [holdAutoOpen] in effect (nothing is marked or counted while held)
     * - unregistered (no email) users: at most experience.unregisteredImpressionCap
     *   (default 3) auto-opens ever, then silence until registered
     * - opted-out (RTD) users never see it (until the 24-hour block lifts)
     *
     * Pending prize claim (3.2.0): while the latest status response carries a
     * pending claim, the once-per-day mark, the unregistered impression cap
     * (nothing is counted) and RETURNING_USERS_ONLY no longer hold the drawer
     * back. Everything else above still does — NEVER included: that publisher
     * owns the timing and opens the winner flow with [present]. So it is not
     * a nag, such an open happens once per cold start, and on resume only
     * [CLAIM_REOPEN_INTERVAL_MS] after the last one.
     */
    private fun autoPresentIfEligible() {
        val currentConfig = config ?: return
        if (!registrationComplete || isSuspended || cachedOptedOut) return
        val claimPending = cachedClaimPending
        val experience = cachedSdkConfig?.experience
        if (experience?.autoOpenEnabled == false) return
        when (AvafliAutoOpen.effective(experience?.autoOpenEnabled, experience?.autoOpenMode, currentConfig.autoOpen)) {
            AvafliAutoOpen.NEVER -> return
            AvafliAutoOpen.RETURNING_USERS_ONLY -> if (isNewUserSession && !claimPending) {
                logger?.debug("Auto-present skipped: first-registration session (returningUsersOnly)")
                return
            }
            AvafliAutoOpen.ALWAYS -> Unit
        }
        if (autoOpenHeld) return
        if (experienceOnScreen) return
        // A winner's giveaway has usually ENDED by the time they are drawn:
        // a pending claim opens the drawer with no active giveaway at all.
        if (cachedGiveaway == null && !claimPending) return
        val prefs = preferencesStorage ?: return

        // Pending claim: due on this launch's first chance, then again once
        // the throttle has run out (its own timestamp, never the daily mark).
        val now = nowMs()
        val claimOpenDue = claimPending && (
            claimOpenOwedThisLaunch ||
                prefs.getLastClaimAutoPresentAt().let { last ->
                    last == null || now < last || now - last >= CLAIM_REOPEN_INTERVAL_MS
                }
            )

        // Once per calendar day (mark keyed by package name inside prefs).
        val today = LocalDate.now().toString()
        if (!claimOpenDue && prefs.getLastAutoPresentDay() == today) return

        // Unregistered users (no confirmed email) see the auto-open at most N
        // times (default 3 per the MVP decision), then the SDK goes quiet until
        // they register. Only CHECK the cap here — the counter is incremented
        // BELOW, once presentation is certain, so an unavailable/finishing
        // Activity never burns an impression the user never actually saw.
        // Mirrors web/Flutter: check first, then count.
        // A winner is never capped or counted while their claim is pending.
        val unregistered = cachedEmailConsent != true && !claimPending
        if (unregistered) {
            val cap = experience?.unregisteredImpressionCap ?: 3
            if (prefs.getUnregisteredImpressions() >= cap) {
                logger?.debug("Auto-present skipped: unregistered impression cap ($cap) reached")
                return
            }
        }

        val activity = currentActivity?.get() ?: return
        if (activity.isFinishing || activity.isDestroyed || activity is AvafliExperienceActivity) return

        // Presentation is now certain — count the impression (unregistered
        // users only) and mark the day, then present.
        if (unregistered) {
            prefs.saveUnregisteredImpressions(prefs.getUnregisteredImpressions() + 1)
        }
        prefs.saveLastAutoPresentDay(today)
        if (claimOpenDue) {
            prefs.saveLastClaimAutoPresentAt(now)
            claimOpenOwedThisLaunch = false
            logger?.info("Auto-presenting Avafli experience (prize claim pending)")
        } else {
            logger?.info("Auto-presenting Avafli experience (first open of the day)")
        }
        present(activity)
    }

    /**
     * Defer the once-a-day auto-open. May be called before [configure] (e.g.
     * from `Application.onCreate` ahead of an onboarding flow). While held,
     * nothing is burned — no once-per-day mark, no impression — and [present]
     * still works. Call [releaseAutoOpen] to let the auto-open run.
     */
    fun holdAutoOpen() {
        autoOpenHeld = true
        logger?.debug("Auto-open held")
    }

    /**
     * Clear a [holdAutoOpen] and immediately re-run the auto-open eligibility
     * check (which applies the effective auto-open mode, once-per-day mark and
     * impression cap as usual). Safe before [configure]; idempotent.
     */
    fun releaseAutoOpen() {
        autoOpenHeld = false
        logger?.debug("Auto-open released")
        autoPresentIfEligible()
    }

    /**
     * Present the Avafli experience now — publisher-initiated (a button, a
     * "rewards" screen, the end of onboarding). Pair with
     * [AvafliConfiguration.autoOpen] `NEVER` / `RETURNING_USERS_ONLY` to take
     * full control of when the drawer appears.
     *
     * Same guards as the auto-open: the SDK must be configured; opted-out (RTD)
     * users, suspended publishers and a missing active giveaway decline
     * (logged, [callback] gets a failure — never thrown). A pending prize claim
     * needs no active giveaway: the drawer opens on the winner splash. If the configure-time
     * registration is still in flight, the call waits for it and then presents;
     * if registration failed, it declines the same way. A second call while the
     * experience is already on screen is a no-op ([callback] is not invoked).
     *
     * Explicit invocation bypasses the once-per-calendar-day mark and the
     * unregistered impression cap, and does not count an impression. When the
     * experience closes, the once-per-day mark is written so a later auto-open
     * that same day does not pop again.
     *
     * @param activity The activity from which to present
     * @param callback Called with the result of the daily entry claim
     */
    fun present(activity: Activity, callback: ((Result<DailyEntryGrant>) -> Unit)? = null) {
        if (config == null) {
            callback?.invoke(Result.failure(AvafliError.NotInitialized()))
            return
        }

        // Never race registerDevice: park until the boot registration settles.
        if (!registrationComplete) {
            logger?.debug("present() before registration settled — waiting")
            val gate = registrationGate
            scope.launch {
                gate.await()
                present(activity, callback)
            }
            return
        }

        // If the publisher has been suspended/revoked, silently decline to present.
        if (isSuspended) {
            logger?.info("Publisher suspended; declining to present Avafli experience")
            callback?.invoke(Result.failure(AvafliError.ServiceUnavailable()))
            return
        }

        // RTD: an opted-out person does not see the experience (the block
        // lifts 24 hours after the deletion, on configure / foreground).
        if (cachedOptedOut) {
            logger?.info("Avafli present suppressed: user opted out (RTD)")
            callback?.invoke(Result.failure(AvafliError.OptedOut()))
            return
        }

        if (experienceOnScreen) {
            logger?.debug("present() ignored: experience already on screen")
            return
        }

        // No giveaway (or registration failed and left us without one): decline
        // — unless a prize claim is pending, which needs no active giveaway
        // (the winner flow reads everything from the prizeClaim block).
        if (cachedGiveaway == null && !cachedClaimPending) {
            logger?.info("present() declined: no active giveaway")
            callback?.invoke(Result.failure(AvafliError.NoGiveaway()))
            return
        }

        if (activity.isFinishing || activity.isDestroyed) {
            logger?.debug("present() ignored: activity is finishing")
            callback?.invoke(Result.failure(AvafliError.Unknown("Activity is finishing")))
            return
        }

        this.pendingCallback = callback

        val intent = Intent(activity, AvafliExperienceActivity::class.java)
        activity.startActivity(intent)
        // Flagged only once the launch is actually dispatched, so a throwing
        // startActivity can never leave present() permanently blocked.
        experienceOnScreen = true
        // The V2 drawer animates itself (slide-up spring inside a transparent
        // activity) — suppress the system activity transition.
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(0, 0)
    }

    /**
     * @internal The experience Activity is on screen (3.4.2). Tells the server
     * once per local day so the dashboards can separate "opened the app with
     * the SDK" from "actually saw the drawer". Fire and forget: nothing the
     * player sees waits on it, and a failure simply leaves the mark unset so
     * the next open tries again. Pure day gate is [drawerViewReportDue].
     */
    internal fun noteExperienceShown() {
        val currentApi = api ?: return
        val prefs = preferencesStorage ?: return
        if (secureStorage?.getToken() == null) return      // not registered yet: the server could not file it
        val today = LocalDate.now().toString()
        if (!drawerViewReportDue(prefs.getLastDrawerSeenDay(), today)) return
        scope.launch {
            try {
                currentApi.recordDrawerView()
                prefs.saveLastDrawerSeenDay(today)
            } catch (e: Exception) {
                logger?.debug("Drawer view not reported: ${e.message}")
            }
        }
    }

    /** Whether today's drawer view still has to be reported. */
    internal fun drawerViewReportDue(lastReportedDay: String?, today: String): Boolean = lastReportedDay != today

    /**
     * @internal The experience Activity finished. Writes the once-per-day mark
     * (so a publisher-initiated open counts as today's open for the auto-open
     * engine) and clears the on-screen flag.
     */
    internal fun noteExperienceClosed() {
        experienceOnScreen = false
        preferencesStorage?.saveLastAutoPresentDay(LocalDate.now().toString())
    }

    /**
     * Whether the Avafli experience is currently available.
     *
     * Returns false once device registration has failed with a suspended/revoked
     * error, or when the user has opted out (RTD). Internal — auto-open makes
     * this decision itself; there is no publisher-facing availability gate.
     */
    internal fun isServiceAvailable(): Boolean = !isSuspended && !cachedOptedOut

    /**
     * @internal Records the RTD flag in the in-process cache when the opt-out
     * was performed elsewhere (the in-experience "Privacy choices" flow calls
     * the backend and persists the preference itself) so [isServiceAvailable]
     * and auto-present go quiet immediately, not just after restart.
     */
    internal fun noteOptedOut() {
        cachedOptedOut = true
    }

    /**
     * @internal Right-To-Delete erasure — NOT part of the public API (3.3.1).
     * A host app must never be able to erase a person's Avafli data; the only
     * deletion path is the person's own "Delete my data & stop participating"
     * action on the Privacy Policy screen inside the experience. That path is
     * the legal WebView's `avafli://delete` (legacy `winr://delete`) bridge →
     * [AvafliExperienceViewModel.showOptOutConfirmation] →
     * [AvafliExperienceViewModel.confirmOptOut], which performs these same
     * steps against the ViewModel's own api/prefs. This entry point is the
     * singleton-scoped equivalent, kept internal for the SDK's own use and its
     * tests.
     *
     * Erases the person on the backend (identity-wide, PII anonymized; entries
     * and streaks are forfeited and cannot be restored) and silences the
     * experience on this device. For 24 hours that email and this device
     * cannot register; after that the person may join again as a brand-new
     * participant with no connection to the old profile.
     */
    internal suspend fun optOut(): Result<Unit> {
        val currentApi = api ?: return Result.failure(AvafliError.NotInitialized())
        return try {
            currentApi.optOut()
            cachedOptedOut = true
            preferencesStorage?.saveOptedOut(true)
            // 24-hour rejoin (3.2.0): the block lifts a day from now.
            preferencesStorage?.saveOptedOutUntil(nowMs() + OPT_OUT_BLOCK_MS)
            logger?.info("User opted out of Avafli (RTD) — experience silenced for 24 hours")
            Result.success(Unit)
        } catch (e: Exception) {
            logger?.error("Opt-out failed: ${e.message}", e)
            Result.failure(e)
        }
    }

    /**
     * Register for push notifications (streak reminders).
     * The host app must have Firebase Cloud Messaging configured.
     * No-op if [AvafliOptions.enablePushReminders] is false.
     */
    fun registerForPushNotifications(context: Context) {
        if (config?.options?.enablePushReminders != true) {
            logger?.debug("Push reminders disabled in options")
            return
        }
        // Android 13+ (TIRAMISU) requires the runtime POST_NOTIFICATIONS grant
        // before notifications can be posted. Request it when we have an
        // Activity to host the system dialog and the permission isn't already
        // granted. All of this is gated on enablePushReminders above.
        maybeRequestNotificationPermission(context)
        pushManager?.getCurrentToken(context) { token ->
            token?.let { onNewToken(it) }
        }
    }

    /**
     * Prompt for POST_NOTIFICATIONS on Android 13+ when not yet granted. Only
     * an Activity context can raise the system dialog; with any other context
     * we skip silently (the token still registers, but the host must obtain the
     * grant itself). No-op below API 33, where the permission is install-time.
     */
    private fun maybeRequestNotificationPermission(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val permission = Manifest.permission.POST_NOTIFICATIONS
        if (ContextCompat.checkSelfPermission(context, permission) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val activity = (context as? Activity) ?: currentActivity?.get()
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            logger?.debug("POST_NOTIFICATIONS not granted and no Activity to request it; skipping prompt")
            return
        }
        logger?.debug("Requesting POST_NOTIFICATIONS runtime permission")
        ActivityCompat.requestPermissions(
            activity,
            arrayOf(permission),
            REQUEST_CODE_POST_NOTIFICATIONS,
        )
    }

    /**
     * Called when a new FCM token is received.
     * Call this from your FirebaseMessagingService.onNewToken().
     */
    fun onNewToken(token: String) {
        if (config?.options?.enablePushReminders != true) return
        pushManager?.registerToken(token)
    }

    // --- Right-to-be-Forgotten (GDPR/CCPA) ---
    //
    // `deleteAccount()` was REMOVED. It called a backend hard-delete that wiped the
    // user's entries, leaving no tombstone — so delete -> re-register -> claim again
    // the same day farmed unlimited entries. It also destroyed the records proving the
    // drawing was fair, and left prize-claim PII orphaned.
    //
    // The in-experience "Delete my data" action (AvafliExperienceViewModel
    // .confirmOptOut, raised by the Privacy Policy WebView's delete bridge) is
    // the one erasure: identity-wide, PII scrubbed everywhere including prize
    // claims, tombstoned so it survives a reinstall, and the email and device
    // stay blocked for 24 hours (3.2.0) — long enough that delete -> re-register
    // can never farm a second entry the same day. 3.3.1 removed the public
    // `optOut()` as well: a host app cannot erase a person's data on their behalf.

    // --- Internal API for Activity/ViewModel ---

    internal fun createExperienceViewModel(): AvafliExperienceViewModel? {
        val currentApi = api ?: return null
        val currentPrefs = preferencesStorage ?: return null
        val currentLogger = logger ?: return null

        return AvafliExperienceViewModel(
            currentApi,
            currentPrefs,
            currentLogger,
            // Route publisher analytics through the offline buffering wrapper
            // so events emitted while offline are queued (bounded, persisted)
            // and flushed on reconnect with their original timestamps.
            AvafliOfflineResilience.shared?.analyticsAdapter(config?.options?.analyticsAdapter)
                ?: config?.options?.analyticsAdapter
        )
    }

    internal fun getSdkConfig(): SdkConfig? = cachedSdkConfig

    internal fun getCachedGiveaway(): Giveaway? = cachedGiveaway

    /** The experience keeps the SDK-level config cache fresh after each load. */
    internal fun updateSdkConfig(sdkConfig: SdkConfig) {
        cachedSdkConfig = sdkConfig
    }

    /**
     * The experience confirmed email consent (submit or backend echo) — keeps the
     * unregistered-impression counter from consuming further auto-opens.
     */
    internal fun noteEmailConsent() {
        cachedEmailConsent = true
    }

    /**
     * 3.2.2: reconciles identity-scoped local state with what the server just
     * said about THIS account — see [IdentityReconcile] for the rules and the
     * field report behind them.
     */
    private fun reconcileLocalIdentity(
        isNewUser: Boolean?,
        emailConsentStatus: Boolean?,
        adoptionPending: Boolean?,
        optedOut: Boolean?,
    ) {
        when (IdentityReconcile.plan(isNewUser, emailConsentStatus, adoptionPending, optedOut)) {
            IdentityReconcile.Plan.LEAVE_ALONE -> Unit
            IdentityReconcile.Plan.DROP_ACCOUNT_STATE -> {
                preferencesStorage?.clearForServerReset()
                clearOfflineClaimRetry()
                cachedEmailConsent = emailConsentStatus ?: false
                logger?.info("Fresh account from the server — stale local identity state dropped")
            }
            IdentityReconcile.Plan.DROP_EMAIL_FLAG -> {
                preferencesStorage?.saveEmailSubmitted(false)
                cachedEmailConsent = false
                logger?.info("Server reports no email on file — stale local email flag dropped")
            }
        }
    }

    /**
     * Pending prize claim (3.2.0): the experience's own status fetch (or a
     * submitted claim) updates the flag, so the auto-open stops reopening the
     * drawer the moment the claim is no longer pending.
     */
    internal fun notePrizeClaimPending(pending: Boolean) {
        cachedClaimPending = pending
    }

    /** Whether the latest status response carried a pending prize claim. */
    internal fun isPrizeClaimPending(): Boolean = cachedClaimPending

    /** Adoption re-entry (2.9): whether a parked adoption awaits its code. */
    internal fun isAdoptionPending(): Boolean = cachedAdoptionPending

    /** The parked adoption completed (code verified) — stop restaging. */
    internal fun clearAdoptionPending() {
        cachedAdoptionPending = false
    }

    internal fun consumePendingCallback(): ((Result<DailyEntryGrant>) -> Unit)? {
        val cb = pendingCallback
        pendingCallback = null
        return cb
    }

    internal fun getPublisherUserId(): String? = config?.user?.id

    /**
     * Session-expired recovery for the experience's RETRY affordance: the
     * refresh token was rejected (or missing) and the NetworkClient cleared the
     * local tokens, so [registerDeviceIfNeeded] takes the full registration
     * path and mints fresh tokens for the same device fingerprint. Returns
     * true when a usable session exists afterwards.
     */
    internal suspend fun reRegisterAfterSessionExpiry(): Boolean {
        val context = config?.context ?: return false
        return try {
            registerDeviceIfNeeded(context)
            secureStorage?.getToken() != null
        } catch (e: Exception) {
            logger?.warn("Re-registration after session expiry failed: ${e.message}")
            false
        }
    }

    /** Host-app-provided identity — prefills the winner prize-claim form. */
    internal fun getConfiguredUser(): AvafliUser? = config?.user

    /** [AvafliOptions.hapticsEnabled]; on when the SDK is not configured yet. */
    internal fun hapticsEnabled(): Boolean = config?.options?.hapticsEnabled ?: true

    // ── Offline retry execution ──

    /**
     * @internal A background offline-claim retry just landed — an open
     * experience registers here so it can reconcile through its existing
     * load path (no new UI). Cleared in the ViewModel's onCleared().
     */
    @Volatile
    internal var onOfflineClaimRecovered: (() -> Unit)? = null

    /**
     * @internal A claim transport failure in the experience. Queues a
     * same-day automatic retry when (and only when) it was a NETWORK-class
     * failure; backend rejections never queue.
     */
    internal fun enqueueOfflineClaimRetry(e: Throwable) {
        if (!OfflineErrorClassifier.isRetriable(e)) return
        AvafliOfflineResilience.shared?.coordinator?.enqueue(PendingIntent.Kind.CLAIM)
    }

    /**
     * @internal Today's claim is definitively recorded on the backend; drop
     * any queued claim retry.
     */
    internal fun clearOfflineClaimRetry() {
        AvafliOfflineResilience.shared?.coordinator?.clear(PendingIntent.Kind.CLAIM)
    }

    /**
     * Executes one queued offline retry.
     *
     * Duplicate-claim safety (verified in the backend claim transaction):
     * `claimDailyEntries` dedups server-side by the canonical user's
     * local-day entry window and `daily_last_claimed === today`, throwing an
     * `already-exists` callable error — so a duplicate retry can never
     * double-grant, and an already-claimed rejection is treated as SUCCESS.
     */
    internal suspend fun performOfflineRetry(kind: PendingIntent.Kind): RetryOutcome {
        val context = config?.context ?: return RetryOutcome.RETRIABLE_FAILURE
        return when (kind) {
            PendingIntent.Kind.REGISTRATION -> try {
                registerDeviceIfNeeded(context)
                if (secureStorage?.getToken() != null) {
                    // Boot resilience: the session is (re)established — run
                    // the auto-open check the failed boot never reached.
                    withContext(Dispatchers.Main) { autoPresentIfEligible() }
                    RetryOutcome.SUCCESS
                } else {
                    RetryOutcome.RETRIABLE_FAILURE
                }
            } catch (e: Exception) {
                if (OfflineErrorClassifier.isRetriable(e)) {
                    RetryOutcome.RETRIABLE_FAILURE
                } else {
                    // Backend rejection (bad key, suspension…) — retrying
                    // would only repeat it.
                    RetryOutcome.PERMANENT_FAILURE
                }
            }

            PendingIntent.Kind.CLAIM -> {
                val currentApi = api ?: return RetryOutcome.RETRIABLE_FAILURE
                if (secureStorage?.getToken() == null) {
                    // Registration has to land first — its own retry restores
                    // the session; keep the claim queued for the next trigger.
                    return RetryOutcome.RETRIABLE_FAILURE
                }
                try {
                    val response = currentApi.claimDailyEntries(TimeZone.getDefault().id)
                    // Persist the claimed state the same way the experience
                    // does, so the next open renders today as claimed.
                    preferencesStorage?.saveStreakDay(response.streakDay)
                    preferencesStorage?.saveTotalEntries(response.totalEntries)
                    preferencesStorage?.saveLastClaimDate(LocalDate.now().toString())
                    // Publisher-facing analytics for the recovered claim
                    // (through the buffering wrapper, like every emission).
                    AvafliOfflineResilience.shared
                        ?.analyticsAdapter(config?.options?.analyticsAdapter)
                        ?.trackEvent(
                            "avafli_daily_entry_claimed",
                            mapOf(
                                "day" to response.streakDay,
                                "entries" to response.entries,
                                "recovered_offline" to true,
                            ),
                        )
                    logger?.info("Offline claim retry recorded today's entry (+${response.entries})")
                    // An open experience reconciles via its existing load path.
                    withContext(Dispatchers.Main) { onOfflineClaimRecovered?.invoke() }
                    RetryOutcome.SUCCESS
                } catch (e: Exception) {
                    if (isAlreadyClaimedRejection(e)) {
                        // Server-side daily dedup already holds today's entry —
                        // the original attempt (or another device) landed.
                        preferencesStorage?.saveLastClaimDate(LocalDate.now().toString())
                        logger?.info("Offline claim retry: already claimed — treating as success")
                        RetryOutcome.SUCCESS
                    } else if (OfflineErrorClassifier.isRetriable(e)) {
                        RetryOutcome.RETRIABLE_FAILURE
                    } else {
                        RetryOutcome.PERMANENT_FAILURE
                    }
                }
            }
        }
    }

    /**
     * The backend's `already-exists` dedup messages: "Already claimed daily
     * entries today" / "Already claimed today" / "You've already entered
     * today on another device…".
     */
    internal fun isAlreadyClaimedRejection(e: Throwable): Boolean {
        if (e is AvafliError.AlreadyClaimed) return true
        val msg = e.message ?: return false
        return msg.contains("already claimed", ignoreCase = true) ||
            msg.contains("already entered today", ignoreCase = true)
    }

    // --- Private helpers ---

    private suspend fun registerDeviceIfNeeded(context: Context) {
        // Skip if we already have a valid token
        if (secureStorage?.getToken() != null) {
            logger?.debug("Device already registered, skipping")
            // Fetch latest giveaway + sdkConfig + claim/consent status
            try {
                val response = api?.getActiveGiveaway()
                bootRefreshPending = false
                cachedGiveaway = response?.giveaway
                cachedClaimPending = response?.prizeClaim?.isPending == true
                cachedSdkConfig = response?.sdkConfig ?: cachedSdkConfig
                cachedEmailConsent = response?.emailConsentStatus
                response?.adoptionPending?.let { cachedAdoptionPending = it }
                if (response?.optedOut == true) {
                    noteServerOptOut(response.optedOutUntil)
                }
                // 3.2.2: an explicit "no email on file" drops the stale local flag
                // (the status call never mints a user).
                reconcileLocalIdentity(
                    isNewUser = null,
                    emailConsentStatus = response?.emailConsentStatus,
                    adoptionPending = response?.adoptionPending,
                    optedOut = response?.optedOut,
                )
                prewarmPublisherArt()
            } catch (e: AvafliError) {
                if (isSuspendedError(e)) throw AvafliError.ServiceUnavailable()
                logger?.warn("Failed to refresh giveaway: ${e.message}")
                noteBootRefreshFailure(e)
            } catch (e: Exception) {
                logger?.warn("Failed to refresh giveaway: ${e.message}")
                noteBootRefreshFailure(e)
            }
            return
        }

        val currentApi = api ?: throw AvafliError.NotInitialized()
        val apiKey = config?.apiKey ?: throw AvafliError.InvalidPublisherKey()
        val deviceFingerprint = getDeviceFingerprint(context)
        val bundleId = context.packageName
        val timezone = TimeZone.getDefault().id
        // The publisher's player id rides on registration (3.3.5, as web 3.3.6)
        // so a known player on a new device is recognised on day one — but
        // never the SDK's own minted guest id, which identifies an install,
        // not a person. Guests send nothing, exactly as before.
        val publisherUserId = config?.user?.takeUnless { it.isGuest }?.id

        logger?.debug("Registering device...")

        val response = try {
            currentApi.registerDevice(
                apiKey = apiKey,
                deviceFingerprint = deviceFingerprint,
                bundleId = bundleId,
                timezone = timezone,
                publisherUserId = publisherUserId,
            )
        } catch (e: AvafliError) {
            // Map a suspended/revoked publisher into the dedicated ServiceUnavailable error
            // so the caller can degrade gracefully.
            if (isSuspendedError(e)) {
                throw AvafliError.ServiceUnavailable()
            }
            noteBootRefreshFailure(e)
            throw e
        }

        bootRefreshPending = false
        secureStorage?.saveToken(response.token)
        secureStorage?.saveRefreshToken(response.refreshToken)
        secureStorage?.saveUuid(response.uuid)

        cachedGiveaway = response.giveaway
        cachedClaimPending = response.prizeClaim?.isPending == true
        cachedSdkConfig = response.sdkConfig
        // Adoption re-entry (2.9): OPTIONAL flag — absent on older backends.
        response.adoptionPending?.let { cachedAdoptionPending = it }
        // Presentation control (3.1.4): OPTIONAL — absent → returning user.
        if (response.isNewUser == true) isNewUserSession = true
        if (response.optedOut == true) {
            noteServerOptOut(response.optedOutUntil)
        }
        // 3.2.2: the server's identity answer outranks anything cached here.
        reconcileLocalIdentity(
            isNewUser = response.isNewUser,
            emailConsentStatus = response.emailConsentStatus,
            adoptionPending = response.adoptionPending,
            optedOut = response.optedOut,
        )

        prewarmPublisherArt()

        // Do not log the uuid (PII-linked identifier) at info level.
        logger?.info("Device registered successfully")
        logger?.debug("Registered uuid present: ${response.uuid.isNotEmpty()}")
        // Registration is definitively on the backend — drop any queued retry.
        AvafliOfflineResilience.shared?.coordinator?.clear(PendingIntent.Kind.REGISTRATION)
    }

    /**
     * A NETWORK-class boot failure (offline / timeout) leaves the SDK without a
     * giveaway; flag it so the next host-activity resume retries. Backend
     * rejections are not retried — they would only be rejected again.
     */
    private fun noteBootRefreshFailure(e: Throwable) {
        if (OfflineErrorClassifier.isRetriable(e) && cachedGiveaway == null) {
            bootRefreshPending = true
        }
    }

    /**
     * Decodes the publisher's remote art (prize hero + logo) into the shared
     * image cache as soon as the SDK learns the giveaway config — at
     * registration and on every giveaway refresh, mirroring the bundled-GIF
     * prewarm — so the drawer paints the prize card complete on its first frame
     * instead of the art popping in after everything else. Fire-and-forget;
     * failures just fall back to loading at display time.
     */
    private fun prewarmPublisherArt() {
        AvafliV2ImageWarmer.prewarm(cachedGiveaway?.prizeImageUrl)
        AvafliV2ImageWarmer.prewarm(cachedSdkConfig?.branding?.logoUrl)
    }

    /**
     * Determine whether [e] represents a suspended/revoked publisher rejection.
     *
     * Prefers the server's structured error code/status (parsed from the ServerError JSON
     * body) and falls back to message-substring matching ("suspended" / "revoked") only as
     * a last resort, mirroring the detection strategy used for already-claimed errors.
     */
    private fun isSuspendedError(e: Throwable): Boolean {
        // Already mapped.
        if (e is AvafliError.ServiceUnavailable) return true

        // Structured server error: parse the JSON body for an error code/status field.
        if (e is AvafliError.ServerError) {
            val structured = try {
                val body = e.message ?: ""
                val start = body.indexOf('{')
                if (start >= 0) {
                    val obj = suspendedJson.parseToJsonElement(body.substring(start)).jsonObject
                    val code = (obj["error"]?.jsonObject?.get("status")
                        ?: obj["error"]?.jsonObject?.get("code")
                        ?: obj["code"]
                        ?: obj["status"])?.jsonPrimitive?.contentOrNull
                    // PERMISSION_DENIED alone is NOT suspension. The backend returns it
                    // for four distinct causes — invalid API key, unauthorized bundle ID,
                    // suspended key, suspended publisher — and only the last two are a
                    // degrade the SDK should absorb silently. The first two are
                    // integration mistakes, and reporting them as "account suspended"
                    // sends a developer to check their billing when their key is wrong.
                    // Require the message to actually say so.
                    val msgField = (obj["error"]?.jsonObject?.get("message")
                        ?: obj["message"])?.jsonPrimitive?.contentOrNull ?: ""
                    val saysSuspended = msgField.contains("suspend", ignoreCase = true) ||
                        msgField.contains("revoke", ignoreCase = true)
                    code?.uppercase()?.let {
                        (it == "PERMISSION_DENIED" && saysSuspended) || it == "SUSPENDED" || it == "REVOKED"
                    } ?: false
                } else false
            } catch (_: Exception) {
                false
            }
            if (structured) return true
        }

        // Last-resort fallback: legacy message-substring match.
        val msg = e.message ?: return false
        return msg.contains("suspended", ignoreCase = true) ||
            msg.contains("revoked", ignoreCase = true)
    }

    /** @internal Clears all singleton state between JVM unit tests. */
    internal fun resetForTests() {
        bootRetryJob?.cancel()
        bootRetryJob = null
        rejoinJob?.cancel()
        rejoinJob = null
        nowMs = { System.currentTimeMillis() }
        config = null
        secureStorage = null
        preferencesStorage = null
        networkClient = null
        api = null
        logger = null
        pushManager = null
        cachedGiveaway = null
        cachedClaimPending = false
        claimOpenOwedThisLaunch = false
        cachedSdkConfig = null
        pendingCallback = null
        isSuspended = false
        cachedOptedOut = false
        cachedEmailConsent = null
        cachedAdoptionPending = false
        registrationComplete = false
        registrationGate.complete(Unit)
        registrationGate = CompletableDeferred()
        isNewUserSession = false
        autoOpenHeld = false
        experienceOnScreen = false
        bootRefreshPending = false
        currentActivity = null
        testDependencies = null
        AvafliOfflineResilience.resetForTests()
    }

    @Suppress("DEPRECATION")
    private fun getDeviceFingerprint(context: Context): String {
        return Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ANDROID_ID
        ) ?: "unknown"
    }

}
