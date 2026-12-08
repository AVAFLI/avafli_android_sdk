package com.avafli.avaflisdk.ui.v2

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.avafli.avaflisdk.ui.ExperienceScreen
import com.avafli.avaflisdk.ui.OptOutPhase
import com.avafli.avaflisdk.ui.AvafliExperienceViewModel
import kotlinx.coroutines.delay

// Root router for the V2 experience, ported from iOS AvafliV2ExperienceRoot:
// dimmed host app behind a dark drawer flush to the screen bottom + sides,
// TOP corners rounded 30dp, near-full height (small top reveal below the
// status bar, 2.9.6), slide-up spring-in.

@Composable
internal fun AvafliV2ExperienceRoot(
    viewModel: AvafliExperienceViewModel,
    onDismiss: () -> Unit,
) {
    val ui by viewModel.uiState.collectAsState()
    val accent = avafliV2Accent(ui.sdkConfig?.branding?.primaryColor)
    val logoUrl = ui.sdkConfig?.branding?.logoUrl
    val rulesUrl = ui.giveaway?.rulesUrl ?: ui.sdkConfig?.rulesUrl
    val visitMode = ui.giveaway?.streakMode == "visit"

    var drawerAppeared by remember { mutableStateOf(false) }
    var showWinnerModal by remember { mutableStateOf(false) }
    // In-experience legal webview (2.9.4): non-null while Official Rules or
    // the Privacy Policy is presented inside the drawer.
    var legalPage by remember { mutableStateOf<AvafliLegalPage?>(null) }
    val context = LocalContext.current
    // 3.4.0: outcome haptics (email accepted, code verified / rejected, claim
    // submitted, the daily reveal) come from the ViewModel as events; the
    // drawer's view plays them. Gesture haptics fire at the control itself.
    val hostView = LocalView.current
    LaunchedEffect(viewModel) {
        viewModel.hapticEvents.collect { kind -> AvafliHaptics.perform(hostView, kind) }
    }
    // 3.4.0: the streak dashboard arriving without a celebration to play gets
    // a light tick so the screen change is felt as well as seen.
    LaunchedEffect(ui.screen::class) {
        if (ui.screen is ExperienceScreen.Streak && ui.pendingRevealGrant == null) {
            AvafliHaptics.perform(hostView, AvafliHaptics.Kind.Tap)
        }
    }
    LaunchedEffect(Unit) {
        drawerAppeared = true
        // Same idea for the publisher's remote art: normally already warm (the
        // SDK warms it at registration/refresh), but a drawer opened before
        // that landed gets one more chance to have it decoded before the prize
        // card paints.
        AvafliV2ImageWarmer.prewarm(ui.giveaway?.prizeImageUrl)
        AvafliV2ImageWarmer.prewarm(logoUrl)
        // Decode Joe's Figma confetti-burst GIF off-main NOW so mounting it at
        // the reveal beat is instant.
        AvafliV2GifAssets.prewarm(context)
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenHeight = maxHeight
        // 2.9.6 (Ryan's device review): near-full-height drawer — the sheet
        // rises to just below the status bar with a small reveal of the host
        // app, replacing the fixed 90% proportion. On tall gesture-nav phones
        // the old 90% (whose bottom slice the nav inset then ate) clipped the
        // capture footer and forced the dashboard to scroll; the goal is that
        // every screen fits WITHOUT scrolling on typical phones (scrolling
        // remains the fallback for very short ones).
        val statusBarTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val drawerHeight = screenHeight - statusBarTop - 14.dp

        // Dimmed host app behind the drawer.
        val scrimAlpha by animateFloatAsState(
            if (drawerAppeared) 0.45f else 0f,
            tween(300),
            label = "avafliScrim",
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
        )

        // Slide-up spring-in (iOS spring: response 0.45, damping 0.9).
        val drawerOffset by animateDpAsState(
            if (drawerAppeared) 0.dp else screenHeight,
            spring(dampingRatio = 0.9f, stiffness = 195f),
            label = "avafliDrawer",
        )
        // 3.3.11: ONE sizing rule for every screen (web SDK 3.3.11). The
        // drawer is exactly as tall as its content, capped at drawerHeight —
        // min(content, cap) — and the body scrolls under the cap. The
        // dashboard (3.3.4), how-it-works (3.3.9) and email capture (3.3.10)
        // got there one at a time; now the loading skeleton, the code / verify
        // screen and the status screens (which carry a 300dp floor, see
        // AvafliV2StatusState) follow the same rule, so the drawer no longer
        // changes height from screen to screen for no reason and the code
        // screen has no void under "Send a new code".
        // EXCEPTIONS keep the fixed near-full height they are designed
        // around: the winner claim flow (its stepped form slides pages that
        // need a definite height, and the splash / code / share / confirmation
        // steps crossfade inside the same screen), the legal webview (a
        // full-surface page) and the opt-out confirmation.
        // The capture and code screens' imePadding sits inside the cap, so
        // while a field is focused the drawer grows by the keyboard inset
        // towards drawerHeight and shrinks back when the IME closes.
        val contentSized = ui.screen !is ExperienceScreen.WinnerClaim &&
            legalPage == null && ui.optOutPhase == OptOutPhase.Idle
        // 3.3.11: the drawer glides between heights when the screen (or an
        // overlay that changes the sizing rule) changes — 320ms ease-out, as
        // on web. Height changes within a screen (keyboard inset, inline
        // errors) are applied immediately; see avafliAnimatedDrawerHeight.
        val drawerHeightKey = Triple(ui.screen::class, legalPage != null, ui.optOutPhase != OptOutPhase.Idle)
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .then(
                    if (contentSized) Modifier.heightIn(max = drawerHeight)
                    else Modifier.height(drawerHeight),
                )
                .offset(y = drawerOffset)
                .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                .background(AvafliV2Color.gunmetal)
                .avafliAnimatedDrawerHeight(drawerHeightKey),
        ) {
            // The gunmetal sheet bleeds under the gesture-nav bar (flush to the
            // physical bottom), but CONTENT never renders beneath it (2.9.6):
            // everything inside — screens, the legal webview, the delete
            // confirmation — is inset above the navigation bars.
            Box(
                Modifier
                    .fillMaxWidth()
                    .then(if (contentSized) Modifier else Modifier.fillMaxHeight())
                    .navigationBarsPadding(),
            ) {
                CompositionLocalProvider(LocalAvafliLegalOpener provides { legalPage = it }) {
                    DrawerContent(
                        ui = ui,
                        accent = accent,
                        logoUrl = logoUrl,
                        rulesUrl = rulesUrl,
                        visitMode = visitMode,
                        viewModel = viewModel,
                        onDismiss = onDismiss,
                        onWinnerTap = { showWinnerModal = true },
                    )
                }

                // Legal webview overlay, inside the drawer chrome. The privacy
                // page's winr://delete bridge closes the webview FIRST, then
                // raises the EXISTING opt-out confirmation over the SDK experience
                // (matching iOS/web, 2.9.5) — so Cancel returns the user to the
                // screen they came from, not the privacy page.
                legalPage?.let { page ->
                    AvafliV2LegalWebViewScreen(
                        accent = accent,
                        page = page,
                        onDeleteBridge = {
                            legalPage = null
                            viewModel.showOptOutConfirmation()
                        },
                        onClose = { legalPage = null },
                    )
                }

                // Destructive delete confirmation (+ in-flight/failed/deleted
                // states) — root-level since 2.9.4 so the webview bridge can raise
                // it (after the webview closes) over any screen. Done holds the
                // success copy a beat, then dismisses the WHOLE experience.
                if (ui.optOutPhase != OptOutPhase.Idle) {
                    AvafliV2OptOutConfirmDialog(
                        phase = ui.optOutPhase,
                        onConfirm = { viewModel.confirmOptOut() },
                        onCancel = { viewModel.cancelOptOut() },
                    )
                }
                // The winner flow ended with no giveaway behind it: close the
                // drawer as it stands.
                LaunchedEffect(ui.dismissRequested) {
                    if (ui.dismissRequested) onDismiss()
                }
                LaunchedEffect(ui.optOutPhase) {
                    if (ui.optOutPhase == OptOutPhase.Done) {
                        delay(AvafliExperienceViewModel.OPT_OUT_SUCCESS_HOLD_MS)
                        onDismiss()
                    }
                }
            }
        }

        if (showWinnerModal) {
            ui.giveaway?.latestWinner?.let { winner ->
                AvafliV2WinnerModal(accent = accent, winner = winner) {
                    showWinnerModal = false
                }
            }
        }
    }
}

@Composable
private fun DrawerContent(
    ui: com.avafli.avaflisdk.ui.ExperienceUiState,
    accent: Color,
    logoUrl: String?,
    rulesUrl: String?,
    visitMode: Boolean,
    viewModel: AvafliExperienceViewModel,
    onDismiss: () -> Unit,
    onWinnerTap: () -> Unit,
) {
    when (val screen = ui.screen) {
        is ExperienceScreen.Loading -> AvafliV2LoadingSkeleton()

        // Unrecognized errors keep the FRIENDLY empty state — raw backend/
        // AvafliError text is never rendered. Geo-block and session expiry are
        // routed to their dedicated states below.
        is ExperienceScreen.NoActiveGiveaway,
        is ExperienceScreen.Error -> EmptyState(accent, onDismiss)

        is ExperienceScreen.GeoBlocked -> GeoBlockedState(accent, onDismiss)

        is ExperienceScreen.SessionExpired -> SessionExpiredState(
            accent = accent,
            onRetry = { viewModel.retryAfterSessionExpiry() },
            onDismiss = onDismiss,
        )

        is ExperienceScreen.Offline -> OfflineState(
            accent = accent,
            onRetry = { viewModel.retryAfterOffline() },
            onDismiss = onDismiss,
        )

        is ExperienceScreen.CodeEntry -> AvafliV2CodeEntryScreen(
            accent = accent,
            logoUrl = logoUrl,
            rulesUrl = rulesUrl,
            email = screen.email,
            isVerifying = ui.isVerifyingCode,
            errorText = ui.codeError,
            onSubmit = { viewModel.submitVerificationCode(it) },
            onResend = { viewModel.resendVerificationCode() },
            onInfo = { viewModel.showHowItWorks() },
            onClose = onDismiss,
            isResending = ui.isResendingCode,
            fieldResetSignal = ui.codeFieldReset,
            oneTimeCode = true,
            // Adoption re-entry (2.9): a parked adoption resumes here on a
            // later open — the raw email is unknown, so the default subtitle
            // (which names it) is replaced with the pick-up-where-you-left-off
            // copy.
            subtitle = if (screen.restaged) AvafliV2Strings.ADOPTION_RESTAGE_SUBTITLE else null,
        )

        // Soft email verification (2.7.0): the reused code screen, but dismissible
        // (onCancel) and with verify-specific copy. It gates nothing.
        is ExperienceScreen.EmailVerify -> AvafliV2CodeEntryScreen(
            accent = accent,
            logoUrl = logoUrl,
            rulesUrl = rulesUrl,
            email = "",
            isVerifying = ui.isVerifyingCode,
            errorText = ui.codeError,
            onSubmit = { viewModel.submitEmailVerificationCode(it) },
            onResend = { viewModel.resendEmailVerificationCode() },
            onInfo = { viewModel.showHowItWorks() },
            onClose = onDismiss,
            isResending = ui.isResendingCode,
            fieldResetSignal = ui.codeFieldReset,
            oneTimeCode = true,
            title = AvafliV2Strings.VERIFY_EMAIL_TITLE,
            subtitle = AvafliV2Strings.VERIFY_EMAIL_SUBTITLE,
            onCancel = { viewModel.cancelEmailVerification() },
        )

        is ExperienceScreen.EmailCapture -> AvafliV2CaptureScreen(
            accent = accent,
            logoUrl = logoUrl,
            rulesUrl = rulesUrl,
            giveaway = ui.giveaway,
            isSubmitting = ui.isSubmittingEmail,
            // Nested per-screen copy wins over the flat legacy field; the
            // screen falls back to its own default when both are absent. The
            // config KEY stays `emailConsentText` for wire compatibility — it
            // now carries the publisher-named MARKETING consent string.
            emailConsentText = ui.sdkConfig?.copy?.emailCapture?.emailConsentText
                ?: ui.sdkConfig?.copy?.emailConsentText,
            // Age-gate label: nested per-screen copy wins over the flat legacy
            // field; the screen builds the sentence from ageGateMinAge (default
            // 18) only when the server sent no verbatim text. Compliance copy —
            // must honor the publisher's configured minimum age.
            ageGateText = ui.sdkConfig?.copy?.emailCapture?.ageGateText
                ?: ui.sdkConfig?.copy?.ageGateText,
            ageGateMinAge = ui.sdkConfig?.ageGateMinAge ?: 18,
            prefilledEmail = viewModel.prefilledEmail(),
            submitError = ui.emailSubmitError,
            onSubmit = { email, ageConfirmed, marketingConsent ->
                viewModel.submitEmail(
                    email = email,
                    marketingConsent = marketingConsent,
                    ageConfirmed = ageConfirmed,
                )
            },
            onInfo = { viewModel.showHowItWorks() },
            onClose = onDismiss,
        )

        is ExperienceScreen.Streak -> {
            // Predicted-reveal flow (Day 2+): the ViewModel stages a PREDICTED
            // grant BEFORE entering this state and flips claimRevealed one
            // composition beat (~0.15s) after mount, so the celebration is the
            // dashboard's first visible frame — the total springs from the
            // pre-claim baseline to the predicted value while the tile checks
            // off with confetti and the bar opens on the toast. The real claim
            // reconciles the numbers silently when it returns. No claim tap
            // (Joe's prototype).
            // The single pre-reveal baseline frame shows yesterday's numbers:
            // it is what the springs animate FROM.
            val preReveal = !ui.claimRevealed &&
                (ui.pendingRevealGrant != null || !ui.claimedToday)
            val targetTotal =
                if (preReveal) ui.preClaimTotalEntries ?: screen.streakState.totalEntries
                else screen.streakState.totalEntries
            val animatedTotal by animateIntAsState(
                targetTotal,
                spring(dampingRatio = 0.9f, stiffness = 195f),
                label = "avafliRevealTotal",
            )
            AvafliV2DashboardScreen(
                accent = accent,
                logoUrl = logoUrl,
                rulesUrl = rulesUrl,
                giveaway = ui.giveaway,
                streakDay = screen.streakState.currentDay.coerceAtLeast(1),
                totalEntries = animatedTotal,
                entriesToday = screen.entriesToday,
                ladder = screen.ladder,
                claimedToday = ui.claimedToday,
                onInfo = { viewModel.showHowItWorks() },
                onClose = onDismiss,
                onWinnerTap = onWinnerTap,
                // Winner banner is server-flag-gated, default hidden (Aug 31
                // GTM): only an explicit true shows it (and thereby the winner
                // feed — the banner is the feed's only entry point).
                winnerBannerEnabled = ui.sdkConfig?.experience?.winnerBannerEnabled == true,
                // Soft email verification (2.7.0): persistent, non-blocking chip.
                showVerifyChip = ui.unverified,
                onVerifyTap = { viewModel.showEmailVerification() },
                pendingClaimEntries = ui.pendingRevealGrant?.entries,
                revealed = ui.claimRevealed,
                notice = ui.dashboardNotice?.message,
                onNoticeRetry = if (ui.dashboardNotice?.retryable == true) {
                    { viewModel.retryDailyClaim() }
                } else null,
            )
        }

        is ExperienceScreen.WinnerClaim -> AvafliV2WinnerClaimFlow(
            ui = ui,
            claim = screen.claim,
            accent = accent,
            logoUrl = logoUrl,
            appName = ui.sdkConfig?.appName,
            shareUrl = ui.sdkConfig?.shareUrl,
            placesApiKey = ui.sdkConfig?.placesApiKey,
            rulesUrl = rulesUrl,
            claimFormPrefill = viewModel.claimFormPrefill(),
            onContinue = { viewModel.winnerClaimContinue() },
            onCodeSubmit = { viewModel.submitClaimCode(it) },
            onCodeResend = { viewModel.resendClaimCode() },
            onCodeSendRetry = { viewModel.retryClaimCodeSend() },
            onCodeBack = { viewModel.claimCodeBack() },
            onSubmit = { form -> viewModel.submitPrizeClaim(form) },
            // Post-submit story attach (2.9): fire-and-forget on BOTH exits —
            // a typed story is never lost to a swipe-away.
            onShareDone = { story ->
                viewModel.attachClaimStory(story)
                viewModel.winnerShareDone()
            },
            onShareClosed = { story ->
                viewModel.attachClaimStory(story)
                onDismiss()
            },
            onClose = onDismiss,
        )

        // 2.9.5: no opt-out plumbing here — the "Privacy choices" fine print
        // is gone; delete is reached through the Privacy Policy webview
        // (legal-links rows / capture inline links) and its winr://delete
        // bridge, with the confirmation rendered at the root.
        is ExperienceScreen.HowItWorks -> AvafliV2HowItWorksScreen(
            accent = accent,
            logoUrl = logoUrl,
            day1Entries = ui.giveaway?.streakLadder?.firstOrNull() ?: 10,
            visitMode = visitMode,
            onDone = { viewModel.hideHowItWorks() },
            onClose = onDismiss,
        )
    }
}

/** Nothing to pitch (or opted out / unrecognized error) — quiet empty state. */
@Composable
private fun EmptyState(accent: Color, onDismiss: () -> Unit) {
    AvafliV2StatusState(
        accent = accent,
        headline = AvafliV2Strings.EMPTY_HEADLINE,
        body = AvafliV2Strings.EMPTY_BODY,
        primaryTitle = AvafliV2Strings.CLOSE,
        onPrimary = onDismiss,
    )
}

/** US-only geo-fence rejection — the person learns WHY nothing is available. */
@Composable
private fun GeoBlockedState(accent: Color, onDismiss: () -> Unit) {
    AvafliV2StatusState(
        accent = accent,
        headline = AvafliV2Strings.GEO_BLOCKED_HEADLINE,
        body = AvafliV2Strings.GEO_BLOCKED_BODY,
        primaryTitle = AvafliV2Strings.CLOSE,
        onPrimary = onDismiss,
    )
}

/** Token refresh failed — RETRY re-registers the device and reloads. */
@Composable
private fun SessionExpiredState(accent: Color, onRetry: () -> Unit, onDismiss: () -> Unit) {
    AvafliV2StatusState(
        accent = accent,
        headline = AvafliV2Strings.SESSION_EXPIRED,
        body = null,
        primaryTitle = AvafliV2Strings.RETRY,
        onPrimary = onRetry,
        secondaryTitle = AvafliV2Strings.CLOSE,
        onSecondary = onDismiss,
    )
}

/** Status fetch failed with nothing cached to show — RETRY fetches again. */
@Composable
private fun OfflineState(accent: Color, onRetry: () -> Unit, onDismiss: () -> Unit) {
    AvafliV2StatusState(
        accent = accent,
        headline = AvafliV2Strings.OFFLINE_HEADLINE,
        body = AvafliV2Strings.OFFLINE_BODY,
        primaryTitle = AvafliV2Strings.RETRY,
        onPrimary = onRetry,
        secondaryTitle = AvafliV2Strings.CLOSE,
        onSecondary = onDismiss,
    )
}

/**
 * Shared status layout: bold headline, optional body, primary pill, optional
 * secondary text action (the EmptyState look, generalized). The pill takes
 * the PUBLISHER accent (branding parity — never the Avafli default blue when
 * the publisher has themed the drawer).
 *
 * 3.3.11: content-sized like every other screen, with a floor so the centred
 * copy still reads as a credible drawer rather than a strip (web: 300px).
 * Under a cap shorter than the floor the cap wins.
 */
@Composable
internal fun AvafliV2StatusState(
    accent: Color,
    headline: String,
    body: String?,
    primaryTitle: String,
    onPrimary: () -> Unit,
    secondaryTitle: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = AVAFLI_STATUS_FLOOR)
            .padding(horizontal = 30.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            headline,
            style = AvafliV2Font.inter(
                20.sp, FontWeight.Bold,
                color = Color.White,
                textAlign = TextAlign.Center,
            ),
        )
        if (body != null) {
            Text(
                body,
                style = AvafliV2Font.inter(
                    14.sp,
                    color = AvafliV2Color.textTertiary,
                    textAlign = TextAlign.Center,
                ),
                modifier = Modifier.padding(top = 12.dp),
            )
        }
        AvafliV2PillButton(
            accent = accent,
            title = primaryTitle,
            modifier = Modifier.padding(top = 24.dp).width(220.dp),
        ) { onPrimary() }
        if (secondaryTitle != null && onSecondary != null) {
            val haptic = rememberAvafliHaptic()
            Text(
                secondaryTitle,
                style = AvafliV2Font.inter(14.sp, FontWeight.Bold, color = AvafliV2Color.textTertiary),
                modifier = Modifier
                    .padding(top = 16.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        haptic(AvafliHaptics.Kind.Tap)
                        onSecondary()
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
    }
}

/** 3.3.11: minimum drawer height for the centred status screens. */
internal val AVAFLI_STATUS_FLOOR = 300.dp
