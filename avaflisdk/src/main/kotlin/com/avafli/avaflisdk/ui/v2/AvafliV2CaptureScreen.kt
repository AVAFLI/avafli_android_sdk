package com.avafli.avaflisdk.ui.v2

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.AutofillNode
import androidx.compose.ui.autofill.AutofillType
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalAutofill
import androidx.compose.ui.platform.LocalAutofillTree
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalFocusManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.avafli.avaflisdk.R
import com.avafli.avaflisdk.domain.Giveaway
import com.avafli.avaflisdk.domain.AvafliFieldValidation
import kotlinx.coroutines.delay

// New-user capture ("VISIT. EARN. WIN."), ported from iOS AvafliV2CaptureView.

@Composable
internal fun AvafliV2CaptureScreen(
    accent: Color,
    logoUrl: String?,
    rulesUrl: String?,
    giveaway: Giveaway?,
    isSubmitting: Boolean,
    emailConsentText: String? = null,
    /**
     * Publisher-configured age-gate label. Rendered verbatim when present and
     * non-blank; otherwise the sentence is BUILT from [ageGateMinAge]. A
     * compliance string — 18 is never hardcoded over publisher config.
     */
    ageGateText: String? = null,
    /** Minimum age for the fallback age-gate sentence (default 18). */
    ageGateMinAge: Int = 18,
    /**
     * Partner-authenticated email (AvafliUser.email). Well-formed → rendered
     * pre-filled and READ-ONLY; malformed or null → the editable field.
     */
    prefilledEmail: String? = null,
    /** Transport failure of a previous submit — inline near the CTA; the user
     *  stays here and can retry. */
    submitError: String? = null,
    onSubmit: (String, Boolean, Boolean) -> Unit,
    onInfo: () -> Unit,
    onClose: () -> Unit,
) {
    var email by remember { mutableStateOf("") }
    // Inline-error gating: the email error shows only after the field was
    // touched (gained focus once, then lost it holding an invalid non-empty
    // value) or after a submit attempt — never while a first entry is still
    // being typed.
    var emailFieldHadFocus by remember { mutableStateOf(false) }
    var emailTouched by remember { mutableStateOf(false) }
    var submitAttempted by remember { mutableStateOf(false) }
    // Age gate requires an affirmative tick; marketing consent never gates the CTA.
    var isAdult by remember { mutableStateOf(false) }
    // Unchecked by default: consent must be an affirmative act (pre-ticked boxes
    // are invalid under GDPR and disfavored by US state regulators).
    var wantsMarketing by remember { mutableStateOf(false) }

    // Shape check only — the server revalidates. Its job is to pick pre-fill vs
    // editable, so a partner bug degrades to the normal typed flow instead of
    // locking a garbage value into a read-only field.
    val lockedEmail = prefilledEmail?.trim()?.lowercase()?.takeIf {
        it.contains("@") && it.contains(".") && it.length in 6..254
    }

    val haptic = rememberAvafliHaptic()

    val day1Entries = giveaway?.streakLadder?.firstOrNull() ?: 10
    val emailValid = lockedEmail != null || AvafliFieldValidation.isValidEmail(email)
    val canSubmit = isAdult && emailValid
    val showEmailError = lockedEmail == null && !emailValid && (emailTouched || submitAttempted)

    // 2.9: flat dark background — the same gunmetal the streak dashboard's
    // drawer uses — replacing the blue radial gradient (AvafliV2TopGlow).
    // 3.1: a tap on empty background clears focus → keyboard dismisses.
    // 3.3.11: CONTENT-SIZED like every screen (one drawer rule, web 3.3.11).
    // Nothing here fills the height: the root caps the drawer with
    // heightIn(max) and the scroll Column wraps header + titles + prize strip
    // + form + CTA + legal, so a tall phone gets a drawer exactly that tall
    // (no void between the button and the legal text) and a short one hits
    // the cap and scrolls.
    // With the keyboard open, imePadding (applied BEFORE verticalScroll, see
    // avafliImeScrollable) adds the IME inset under the scroll viewport: the
    // drawer grows by the keyboard height towards the cap, the viewport that
    // is left above the keyboard still scrolls, so the focused field,
    // checkboxes and CTA stay clear of it, and when the IME closes the inset
    // animates back to 0 and the drawer returns to content height.
    Box(
        Modifier
            .fillMaxWidth()
            .background(AvafliV2Color.gunmetal)
            .avafliClearFocusOnTap()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // IME never blocks fields (2.9, hardened 3.1): imePadding
                // BEFORE verticalScroll shrinks the scroll VIEWPORT above the
                // keyboard, so bring-into-view really scrolls the email field
                // clear and checkboxes/CTA/footer stay reachable by scrolling.
                .avafliImeScrollable(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            AvafliV2Header(
                logoUrl = logoUrl,
                onInfo = onInfo,
                onClose = onClose,
                modifier = Modifier.padding(top = 18.dp),
            )

            Column(
                modifier = Modifier.padding(horizontal = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                // 2.9.3: "EARN." (with its period) renders in the publisher's
                // primary brand color — the same accent the CTAs use; "VISIT."
                // and "WIN." stay white.
                AvafliAutoSizeText(
                    buildAnnotatedString {
                        append("VISIT. ")
                        withStyle(SpanStyle(color = accent)) { append("EARN.") }
                        append(" WIN.")
                    },
                    style = AvafliV2Font.inter(40.sp, FontWeight.Black, tracking = (-1.2).sp, color = Color.White),
                    minScale = 0.7f,
                )
                Text(
                    "VISIT DAILY.  EARN ENTRIES.  WIN BIG!",
                    style = AvafliV2Font.inter(15.sp, FontWeight.Bold, color = Color.White),
                )
            }

            PrizeStrip(giveaway)

            // 3.3.3: the form sits directly under the prize strip, as on iOS
            // and Flutter (the 2.9.6 even split left a dead block above the
            // email field on tall phones). 3.3.11: the legal block follows
            // the CTA directly — the drawer is content-sized, so there is no
            // free height to push it to the bottom any more.
            Column(
                modifier = Modifier.padding(horizontal = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    EmailField(
                        lockedEmail ?: email,
                        onValueChange = { email = it },
                        locked = lockedEmail != null,
                        onFocusChanged = { focused ->
                            if (focused) {
                                emailFieldHadFocus = true
                            } else if (emailFieldHadFocus && email.isNotEmpty() &&
                                !AvafliFieldValidation.isValidEmail(email)
                            ) {
                                emailTouched = true
                            }
                        },
                    )
                    if (showEmailError) {
                        Text(
                            AvafliV2Strings.INVALID_EMAIL,
                            style = AvafliV2Font.inter(13.sp, color = Color(0xFFFF6B63)),
                            modifier = Modifier.padding(start = 8.dp),
                        )
                    }
                }
                ConsentCheckbox(
                    accent = accent,
                    checked = isAdult,
                    // Server text wins verbatim; otherwise build the sentence
                    // from the publisher's configured minimum age. Never a
                    // hardcoded "18" over server config (compliance).
                    text = ageGateText?.takeIf { it.isNotBlank() }
                        ?: "I confirm I am $ageGateMinAge years of age or older",
                ) { isAdult = !isAdult }
                ConsentCheckbox(
                    accent = accent,
                    checked = wantsMarketing,
                    text = emailConsentText ?: DEFAULT_MARKETING_CONSENT_TEXT,
                ) { wantsMarketing = !wantsMarketing }
                AvafliV2PillButton(
                    accent = accent,
                    title = "CLAIM MY $day1Entries ENTRIES",
                    isLoading = isSubmitting,
                    // Tappable even while invalid (only the spinner blocks it):
                    // a submit attempt with a bad email surfaces the inline
                    // error instead of a dead button. The alpha dim still
                    // communicates "not ready".
                    enabled = !isSubmitting,
                    modifier = Modifier.alpha(if (canSubmit) 1f else 0.5f),
                ) {
                    submitAttempted = true
                    if (canSubmit) {
                        onSubmit(lockedEmail ?: email.trim(), isAdult, wantsMarketing)
                    }
                }
                if (submitError != null) {
                    Text(
                        submitError,
                        style = AvafliV2Font.inter(13.sp, color = Color(0xFFFF6B63), textAlign = TextAlign.Center),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }

            // 3.3.11: the legal block sits a fixed 6dp under the CTA (on top
            // of the stack's 18dp gap — 24dp in all, as on web), instead of
            // being pushed to the bottom of a fixed-height drawer by a
            // weighted Spacer. The 24dp bottom padding is kept.
            Column(
                modifier = Modifier
                    .padding(top = 6.dp, bottom = 24.dp)
                    .testTag("avafli_capture_legal"),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                // ONE instance of the legal text (Ryan's call): the sentence itself
                // carries underlined tappable "Official Rules" / "Privacy Policy"
                // spans, replacing the separate OFFICIAL RULES • PRIVACY POLICY
                // links row this screen used to stack beneath it. Official Rules
                // opens rulesUrl; Privacy Policy opens AvafliConstants.PRIVACY_URL
                // with ?app=1 — both INSIDE the experience via the legal
                // webview (2.9.4). Other screens keep their AvafliV2LegalLinks row.
                val openLegal = rememberAvafliLegalOpener()
                val linkStyles = TextLinkStyles(
                    style = SpanStyle(
                        color = AvafliV2Color.textTertiary,
                        textDecoration = TextDecoration.Underline,
                    ),
                )
                Text(
                    buildAnnotatedString {
                        append("Your email lets us contact you if you win. By entering you agree to the ")
                        withLink(
                            LinkAnnotation.Clickable("rules", linkStyles) {
                                haptic(AvafliHaptics.Kind.Tap)
                                openLegal(AvafliV2Strings.OFFICIAL_RULES_LINK, rulesUrl)
                            },
                        ) {
                            append("Official Rules")
                        }
                        append(" & ")
                        withLink(
                            LinkAnnotation.Clickable("privacy", linkStyles) {
                                haptic(AvafliHaptics.Kind.Tap)
                                openLegal(
                                    AvafliV2Strings.PRIVACY_POLICY_LINK,
                                    AvafliLegalWebPolicy.privacyUrlForApp(),
                                )
                            },
                        ) {
                            append("Privacy Policy")
                        }
                    },
                    style = AvafliV2Font.inter(12.sp, color = AvafliV2Color.textTertiary, textAlign = TextAlign.Center),
                    modifier = Modifier.padding(horizontal = 30.dp),
                )
                Text(
                    AvafliV2Strings.poweredBy,
                    style = AvafliV2Font.inter(12.sp, color = AvafliV2Color.textTertiary),
                )
            }
        }
    }
}

/**
 * PRIZE-derived white strip (Joe's Day-1 examples):
 * cash → "$1,000.00 CASH PRIZE"; other → "Win a $500 Amazon Gift Card" + value.
 */
@Composable
private fun PrizeStrip(giveaway: Giveaway?) {
    val description = giveaway?.prizeDescription ?: ""
    val value = giveaway?.prizeValue?.toDoubleOrNull()?.toInt() ?: 0
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val isCash = AvafliV2PrizeText.isCash(description)
        AvafliAutoSizeText(
            AvafliV2PrizeText.stripHeadline(description, value),
            style = AvafliV2Font.inter(
                if (isCash) 24.sp else 23.sp,
                FontWeight.Black,
                tracking = (-0.7).sp,
                color = AvafliV2Color.gunmetal,
            ),
            minScale = 0.6f,
        )
        // The value subtitle is redundant when the prize name already
        // states the amount ("$500 Amazon Gift Card").
        if (!isCash && AvafliV2PrizeText.showsValueLine(description, value)) {
            Text(
                "$${value.avafliFormatted()}.00 Value!",
                style = AvafliV2Font.inter(16.sp, color = AvafliV2Color.gunmetal),
            )
        }
        // 3.3.0: shared-giveaway sponsor line directly under the prize.
        // Null for exclusive giveaways → nothing rendered, strip unchanged.
        AvafliV2SponsorDisclosure(
            text = giveaway?.sponsorDisclosure,
            color = AvafliV2Color.gunmetal.copy(alpha = 0.7f),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun EmailField(
    value: String,
    onValueChange: (String) -> Unit,
    locked: Boolean = false,
    onFocusChanged: (Boolean) -> Unit = {},
) {
    // IME never blocks fields (2.9): scroll this row above the keyboard when
    // it gains focus (and as the keyboard animates in — shared 3.1 helper).
    val bringIntoView = remember {
        androidx.compose.foundation.relocation.BringIntoViewRequester()
    }
    val focusManager = LocalFocusManager.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .bringIntoViewRequester(bringIntoView)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.avafli_mail),
            contentDescription = null,
            tint = AvafliV2Color.gunmetal.copy(alpha = 0.6f),
            modifier = Modifier.size(width = 22.dp, height = 18.dp),
        )
        Box(Modifier.weight(1f)) {
            if (locked) {
                // Read-only but VISIBLE: the user must see exactly which address
                // they are consenting for. Text, not a disabled field, so no
                // keyboard affordance appears.
                Text(
                    value,
                    style = AvafliV2Font.inter(16.sp, color = AvafliV2Color.gunmetal),
                    maxLines = 1,
                )
            } else {
                if (value.isEmpty()) {
                    Text(
                        "Enter your email address",
                        style = AvafliV2Font.inter(16.sp, color = AvafliV2Color.gunmetal.copy(alpha = 0.5f)),
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    textStyle = AvafliV2Font.inter(16.sp, color = AvafliV2Color.gunmetal),
                    singleLine = true,
                    cursorBrush = SolidColor(AvafliV2Color.gunmetal),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Email,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    // Done just closes the keyboard — the age-gate checkbox
                    // still stands between typing and the CTA.
                    keyboardActions = KeyboardActions(
                        onDone = { focusManager.clearFocus() },
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .avafliBringIntoViewOnFocus(bringIntoView, onFocusChanged),
                )
            }
        }
        if (locked) {
            Icon(
                painter = painterResource(R.drawable.avafli_lock),
                contentDescription = "Email provided by this app",
                tint = AvafliV2Color.gunmetal.copy(alpha = 0.45f),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * Offline/no-config fallback for the marketing-consent row. In practice the
 * backend populates the `emailConsentText` config key with a publisher-named
 * string ("I agree to receive marketing emails from {PublisherName}") — the
 * name is interpolated SERVER-side, never here.
 */
private const val DEFAULT_MARKETING_CONSENT_TEXT = "I agree to receive marketing emails from this app"

/**
 * The capture screen's checkbox row — shared verbatim by the 18+ age gate and
 * the marketing consent so both have identical box, check, spacing, and text
 * treatment. 2.9.3: tinted the publisher's primary [accent] — checked is an
 * accent fill with a contrasting check (white, or gunmetal over light
 * accents), unchecked an accent-tinted border.
 */
@Composable
private fun ConsentCheckbox(accent: Color, checked: Boolean, text: String, onToggle: () -> Unit) {
    val haptic = rememberAvafliHaptic()
    Row(
        modifier = Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = {
                haptic(AvafliHaptics.Kind.Select)
                onToggle()
            },
        ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // SF checkmark.square.fill / square equivalent, drawn at 20dp.
        Canvas(Modifier.size(20.dp)) {
            val corner = androidx.compose.ui.geometry.CornerRadius(3.dp.toPx())
            if (checked) {
                drawRoundRect(accent, cornerRadius = corner)
                val check = Path().apply {
                    moveTo(size.width * 0.24f, size.height * 0.52f)
                    lineTo(size.width * 0.43f, size.height * 0.71f)
                    lineTo(size.width * 0.78f, size.height * 0.3f)
                }
                drawPath(
                    check,
                    // Contrast against the publisher's fill: dark check over
                    // light accents, white otherwise.
                    if (accent.luminance() > 0.55f) AvafliV2Color.gunmetal else Color.White,
                    style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
                )
            } else {
                drawRoundRect(
                    accent,
                    cornerRadius = corner,
                    style = Stroke(1.5.dp.toPx()),
                )
            }
        }
        Text(
            text,
            style = AvafliV2Font.inter(14.sp, color = Color.White),
        )
    }
}

/**
 * Verification code entry — one numeric field, auto-submits at 6 digits.
 * Shared by three flows:
 *  - adoption OTP (typed email matches an EXISTING account);
 *  - soft email verification (2.7.0), via the dashboard "Verify your email"
 *    chip, which overrides [title]/[subtitle] and supplies [onCancel] to make
 *    the screen dismissible (it gates nothing); and
 *  - the winner's email-ownership code before the claim form (3.2.0), which
 *    adds the inline send status, the resend countdown, the contact line and
 *    a back chevron. Those parameters all default to "off", so the first two
 *    flows render exactly as before.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun AvafliV2CodeEntryScreen(
    accent: Color,
    logoUrl: String?,
    rulesUrl: String?,
    email: String,
    isVerifying: Boolean,
    errorText: String?,
    onSubmit: (String) -> Unit,
    onResend: () -> Unit,
    onInfo: () -> Unit,
    onClose: () -> Unit,
    /** Header. Defaults to the adoption copy; overridden for email verification. */
    title: String = "CHECK YOUR EMAIL",
    /** Subtitle. When null, the adoption sentence (referencing [email]) is used. */
    subtitle: String? = null,
    /** When set, renders a dismiss control (soft-verification is not a gate). */
    onCancel: (() -> Unit)? = null,
    /** When set, the header's "?" becomes a back chevron (system back follows it). */
    onBack: (() -> Unit)? = null,
    /** Neutral inline line under the field ("Sending your code…", "Code sent", a notice). */
    statusText: String? = null,
    /** Inline send failure (error styling); [onRetry] adds the retry action beside it. */
    sendErrorText: String? = null,
    onRetry: (() -> Unit)? = null,
    /** Epoch ms at which "Send a new code" re-enables — a live countdown until then. */
    resendAvailableAtMs: Long? = null,
    /** Bumped by the caller to clear the field (a wrong or replaced code). Focus is kept. */
    fieldResetSignal: Int = 0,
    /** Shows the "Can't get to this email?" contact line (mailto). */
    showContactHelp: Boolean = false,
    /** Marks the field as a one-time code for the platform's autofill. */
    oneTimeCode: Boolean = false,
    /** A "Send a new code" request is in flight: the link is dimmed and disabled. */
    isResending: Boolean = false,
    /**
     * Whether the clipboard currently holds text (drives the "Paste code"
     * shortcut). Null → read the system clipboard; tests pass a value.
     */
    clipboardHasText: Boolean? = null,
) {
    var code by remember { mutableStateOf("") }
    LaunchedEffect(fieldResetSignal) {
        if (fieldResetSignal > 0) code = ""
    }
    // Live resend countdown: whole seconds left until resendAvailableAtMs.
    var resendSecondsLeft by remember { mutableIntStateOf(0) }
    LaunchedEffect(resendAvailableAtMs) {
        while (true) {
            val leftMs = (resendAvailableAtMs ?: 0L) - System.currentTimeMillis()
            resendSecondsLeft = ((leftMs + 999) / 1000).toInt().coerceAtLeast(0)
            if (leftMs <= 0) break
            delay(leftMs % 1000 + 1)
        }
    }
    // 3.4.0: the link is a control only while nothing is in flight — not
    // during the cooldown, not while a resend is out, not while VERIFY is
    // checking (a new code would invalidate the one being checked).
    val resendEnabled = resendSecondsLeft <= 0 && !isResending && !isVerifying
    if (onBack != null) androidx.activity.compose.BackHandler(onBack = onBack)
    // IME never blocks fields (2.9): scroll the code box above the keyboard
    // when it gains focus.
    val bringIntoView = remember {
        androidx.compose.foundation.relocation.BringIntoViewRequester()
    }
    val focusManager = LocalFocusManager.current
    val haptic = rememberAvafliHaptic()

    // 3.4.0: the field takes focus as the screen appears, so the number pad
    // (and any code the keyboard offers from the clipboard or an SMS/autofill
    // service) is up before the person reaches for it.
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (_: IllegalStateException) {
            // Not attached yet (a transition frame) — the field is still
            // tappable; nothing to recover.
        }
    }

    // 3.4.0: "Paste code" shortcut. Availability comes from the clip
    // DESCRIPTION (no clipboard-access toast on Android 12+; reading the text
    // does show one, which is fine on the person's own tap), re-checked when
    // the app comes back to the foreground — the copy usually happens in the
    // mail app in between.
    val context = LocalContext.current
    var clipHasText by remember { mutableStateOf(clipboardHasText ?: false) }
    var pasteNotice by remember { mutableStateOf<String?>(null) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, clipboardHasText) {
        fun refresh() {
            clipHasText = clipboardHasText ?: AvafliV2Clipboard.hasText(context)
        }
        refresh()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(pasteNotice) {
        if (pasteNotice != null) {
            delay(2500)
            pasteNotice = null
        }
    }

    // One path for every way a code lands in the field (typing, a paste into
    // the field, the Paste code shortcut, autofill): digits only, six at most,
    // submitted once on the sixth. Nothing changes while a check is running.
    fun acceptInput(raw: String) {
        if (isVerifying) return
        val digits = AvafliV2CodeText.digitsForField(raw)
        code = digits
        if (digits.length == 6) onSubmit(digits)
    }

    // Flat gunmetal drawer background (2.9.3) — the blue top glow is gone from
    // every screen, matching the capture screen's 2.9 treatment.
    // 3.1: a tap on empty background clears focus → keyboard dismisses.
    // 3.3.11: CONTENT-SIZED like the capture screen (one drawer rule): the
    // root caps the drawer with heightIn(max) and the scroll Column wraps
    // header + title + subtitle + code box + VERIFY + resend + legal, so the
    // drawer ends under the legal lines instead of trailing off into a void.
    // The imePadding inside avafliImeScrollable grows the drawer by the
    // keyboard inset towards the cap while the code box is focused and lets
    // it shrink back when the number pad closes.
    Box(
        Modifier
            .fillMaxWidth()
            .background(AvafliV2Color.gunmetal)
            .avafliClearFocusOnTap()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                // IME never blocks fields (2.9, hardened 3.1): viewport-
                // shrinking order — see avafliImeScrollable. VERIFY, "Send a
                // new code", Cancel, and the legal footer all stay reachable
                // by scrolling with the number pad open.
                .avafliImeScrollable(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            AvafliV2Header(
                logoUrl = logoUrl,
                showsBack = onBack != null,
                onBack = { onBack?.invoke() },
                onInfo = onInfo,
                onClose = onClose,
                modifier = Modifier.padding(top = 18.dp),
            )

            Text(
                title,
                style = AvafliV2Font.inter(28.sp, FontWeight.Black, color = Color.White),
                textAlign = TextAlign.Center,
            )
            Text(
                subtitle ?: AvafliV2Strings.adoptionSubtitle(email),
                style = AvafliV2Font.inter(14.sp, color = Color.White.copy(alpha = 0.75f)),
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(horizontal = 26.dp),
            )

            Column(
                modifier = Modifier.padding(horizontal = 22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .bringIntoViewRequester(bringIntoView)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White)
                        .padding(horizontal = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                        if (code.isEmpty()) {
                            Text(
                                "••••••",
                                style = AvafliV2Font.inter(22.sp, FontWeight.Bold, color = AvafliV2Color.gunmetal.copy(alpha = 0.4f)),
                            )
                        }
                        BasicTextField(
                            value = code,
                            // Edits are ignored (not refused with readOnly,
                            // which would drop the keyboard) while a check
                            // runs; the field keeps focus and the pad stays up.
                            onValueChange = { new -> acceptInput(new) },
                            textStyle = AvafliV2Font.inter(22.sp, FontWeight.Bold, color = AvafliV2Color.gunmetal)
                                .copy(textAlign = TextAlign.Center),
                            singleLine = true,
                            cursorBrush = SolidColor(AvafliV2Color.gunmetal),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Number,
                                autoCorrectEnabled = false,
                                imeAction = ImeAction.Done,
                            ),
                            // Done closes the number pad; a complete code
                            // already auto-submitted at the sixth digit.
                            keyboardActions = KeyboardActions(
                                onDone = { focusManager.clearFocus() },
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .focusRequester(focusRequester)
                                .testTag("avafli_code_field")
                                .avafliBringIntoViewOnFocus(bringIntoView)
                                .then(
                                    if (oneTimeCode) {
                                        Modifier.avafliOneTimeCodeAutofill { filled -> acceptInput(filled) }
                                    } else Modifier
                                ),
                        )
                    }
                }

                // 3.4.0: one-tap paste of a copied code. Shown only while the
                // clipboard holds text; a tap reads the clip and submits the
                // first six-digit code in it, or says there was none.
                if (clipHasText || pasteNotice != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (clipHasText) {
                            Text(
                                AvafliV2Strings.CODE_PASTE,
                                style = AvafliV2Font.inter(14.sp, FontWeight.Bold, color = Color(0xFF7FB0FF))
                                    .copy(textDecoration = TextDecoration.Underline),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable(enabled = !isVerifying) {
                                        haptic(AvafliHaptics.Kind.Tap)
                                        val found = AvafliV2CodeText.extractCode(
                                            AvafliV2Clipboard.readText(context),
                                        )
                                        if (found != null) {
                                            acceptInput(found)
                                        } else {
                                            haptic(AvafliHaptics.Kind.Warning)
                                            pasteNotice = AvafliV2Strings.CODE_PASTE_EMPTY
                                        }
                                    }
                                    .alpha(if (isVerifying) 0.5f else 1f)
                                    .padding(6.dp)
                                    .testTag("avafli_code_paste"),
                            )
                        }
                        if (pasteNotice != null) {
                            Text(
                                pasteNotice!!,
                                style = AvafliV2Font.inter(13.sp, color = Color.White.copy(alpha = 0.75f)),
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }

                if (statusText != null) {
                    Text(
                        statusText,
                        style = AvafliV2Font.inter(13.sp, color = Color.White.copy(alpha = 0.75f)),
                        textAlign = TextAlign.Center,
                    )
                }

                if (sendErrorText != null) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            sendErrorText,
                            style = AvafliV2Font.inter(13.sp, color = Color(0xFFFF6B63)),
                            textAlign = TextAlign.Center,
                        )
                        if (onRetry != null) {
                            Text(
                                AvafliV2Strings.CLAIM_CODE_RETRY,
                                style = AvafliV2Font.inter(14.sp, FontWeight.Bold, color = Color(0xFF7FB0FF))
                                    .copy(textDecoration = TextDecoration.Underline),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        haptic(AvafliHaptics.Kind.Tap)
                                        onRetry()
                                    }
                                    .padding(6.dp),
                            )
                        }
                    }
                }

                if (errorText != null) {
                    Text(
                        errorText,
                        style = AvafliV2Font.inter(13.sp, color = Color(0xFFFF6B63)),
                        textAlign = TextAlign.Center,
                    )
                }

                // 3.4.0: busy = dimmed, not clickable, spinner + "CHECKING…"
                // (the pill handles all three from isLoading).
                AvafliV2PillButton(
                    accent = accent,
                    title = "VERIFY",
                    isLoading = isVerifying,
                    loadingTitle = AvafliV2Strings.CODE_CHECKING,
                    enabled = !isVerifying && code.length == 6,
                    onClick = { if (code.length == 6) onSubmit(code) },
                )

                // Two-tone: the question reads as copy, the underlined action reads
                // as a control.
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = resendEnabled) {
                            haptic(AvafliHaptics.Kind.Tap)
                            onResend()
                        }
                        .alpha(if (resendEnabled) 1f else 0.5f)
                        .padding(6.dp)
                        .testTag("avafli_code_resend"),
                ) {
                    Text(
                        "Didn't get it? ",
                        style = AvafliV2Font.inter(14.sp, color = Color.White.copy(alpha = 0.65f)),
                    )
                    if (resendSecondsLeft > 0) {
                        // Cooling down: the action reads as a countdown, not a link.
                        Text(
                            AvafliV2Strings.claimCodeResendCountdown(resendSecondsLeft),
                            style = AvafliV2Font.inter(14.sp, FontWeight.Bold, color = Color(0xFF7FB0FF)),
                        )
                    } else {
                        Text(
                            if (isResending) AvafliV2Strings.CODE_RESENDING else "Send a new code",
                            style = AvafliV2Font.inter(14.sp, FontWeight.Bold, color = Color(0xFF7FB0FF))
                                .copy(textDecoration = if (resendEnabled) TextDecoration.Underline else TextDecoration.None),
                        )
                    }
                }

                if (showContactHelp) ContactHelpLine()

                // Soft-verification only: a dismiss control back to the dashboard.
                // Adoption OTP omits this — that flow completes a required merge.
                if (onCancel != null) {
                    Text(
                        AvafliV2Strings.VERIFY_EMAIL_CANCEL,
                        style = AvafliV2Font.inter(14.sp, FontWeight.Bold, color = AvafliV2Color.textTertiary),
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                haptic(AvafliHaptics.Kind.Tap)
                                onCancel()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }

                // Same legal footer as the capture screen — one consent flow, one
                // footer. 3.3.11: it sits a fixed 6dp under the last control (on
                // top of the stack's 14dp gap — 20dp in all, as on web) instead
                // of behind a weighted Spacer; the 24dp bottom padding is kept.
                AvafliV2LegalLinks(
                    rulesUrl = rulesUrl,
                    showPoweredBy = true,
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .testTag("avafli_code_legal"),
                )
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

/**
 * "Can't get to this email? Contact info@avafli.com" — the address opens the
 * person's mail app. A device with no mail app simply does nothing.
 */
@Composable
private fun ContactHelpLine() {
    val context = LocalContext.current
    val haptic = rememberAvafliHaptic()
    Text(
        buildAnnotatedString {
            append(AvafliV2Strings.CLAIM_CODE_HELP_PREFIX)
            withLink(
                LinkAnnotation.Clickable(
                    "support",
                    TextLinkStyles(
                        style = SpanStyle(
                            color = Color(0xFF7FB0FF),
                            textDecoration = TextDecoration.Underline,
                        ),
                    ),
                ) {
                    haptic(AvafliHaptics.Kind.Tap)
                    try {
                        context.startActivity(
                            Intent(
                                Intent.ACTION_SENDTO,
                                Uri.parse("mailto:${AvafliV2Strings.SUPPORT_EMAIL}"),
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                        )
                    } catch (_: Exception) {
                        // No mail app — the address is still on screen to copy.
                    }
                },
            ) {
                append(AvafliV2Strings.SUPPORT_EMAIL)
            }
        },
        style = AvafliV2Font.inter(13.sp, color = Color.White.copy(alpha = 0.65f), textAlign = TextAlign.Center),
    )
}

/**
 * Tells the platform's autofill that this field takes a one-time code
 * (`AUTOFILL_HINT_SMS_OTP`), so a code the keyboard or an autofill service
 * offers can be filled in one tap. Purely additive: with no autofill service
 * the field behaves exactly as without it.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Modifier.avafliOneTimeCodeAutofill(onFill: (String) -> Unit): Modifier {
    val autofill = LocalAutofill.current
    // The node outlives recompositions; always call the latest handler.
    val currentOnFill by rememberUpdatedState(onFill)
    val node = remember {
        AutofillNode(listOf(AutofillType.SmsOtpCode), onFill = { currentOnFill(it) })
    }
    LocalAutofillTree.current += node
    return this
        .onGloballyPositioned { node.boundingBox = it.boundsInWindow() }
        .onFocusChanged { state ->
            // requestAutofillForNode needs the bounds; they arrive with layout.
            if (node.boundingBox == null) return@onFocusChanged
            autofill?.run {
                if (state.isFocused) requestAutofillForNode(node) else cancelAutofillForNode(node)
            }
        }
}
