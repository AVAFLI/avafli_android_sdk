package com.avafli.avaflisdk.ui.v2

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.avafli.avaflisdk.R
import com.avafli.avaflisdk.domain.Giveaway

// Return-user dashboard (Day 2+ drawer), ported from iOS AvafliV2DashboardView.

@Composable
internal fun AvafliV2DashboardScreen(
    accent: Color,
    logoUrl: String?,
    rulesUrl: String?,
    giveaway: Giveaway?,
    streakDay: Int,
    totalEntries: Int,
    entriesToday: Int,
    ladder: List<Int>,
    claimedToday: Boolean,
    onInfo: () -> Unit,
    onClose: () -> Unit,
    onWinnerTap: (() -> Unit)? = null,
    /**
     * Server flag gate for the "WE HAVE A WINNER!" banner (Aug 31 GTM
     * decision): the banner — and with it the winner-feed modal, whose only
     * entry point is the banner's + button — renders ONLY when
     * `sdkConfig.experience.winnerBannerEnabled` is exactly true. Default
     * false (absent/false/null → hidden), keeping GOT IT above the fold.
     */
    winnerBannerEnabled: Boolean = false,
    /**
     * Soft email verification (2.7.0): show the persistent "Verify your email"
     * chip while the typed email is unconfirmed. Non-blocking — it never covers
     * the streak content and gates nothing; tapping opens the code screen.
     */
    showVerifyChip: Boolean = false,
    onVerifyTap: (() -> Unit)? = null,
    /**
     * Reveal flow (Day 2+): the claim already succeeded server-side; the UI
     * mounts pinned to yesterday's numbers and the celebration (tile check +
     * confetti + totals update, bar → "N ENTRIES ADDED") fires on its own a
     * beat later — Joe's Slice prototype has no claim tap and no modal.
     */
    pendingClaimEntries: Int? = null,
    revealed: Boolean = true,
    /** Non-blocking banner text ("already entered today" / "couldn't record
     *  today's entry"); null hides the banner. */
    notice: String? = null,
    /** When set, the banner shows a TRY AGAIN affordance invoking this. */
    onNoticeRetry: (() -> Unit)? = null,
) {
    val visitMode = giveaway?.streakMode == "visit"
    // Pinned while today is unclaimed OR the reveal hasn't played — matching
    // the router (AvafliV2Root). Without the claimedToday clause the current tile
    // animates at claim-response time, ~1s BEFORE the count-up/toast beat.
    val preReveal = !revealed && (pendingClaimEntries != null || !claimedToday)

    fun ladderValue(day: Int): Int =
        AvafliV2Ladder.entries(day = day, ladder = ladder, milestones = giveaway?.milestones)

    val nextEntries = ladderValue(streakDay + 1)
    val railEntries = buildRailEntries(giveaway, streakDay, visitMode, preReveal, ::ladderValue)

    // 3.3.4: header / scrollable body / pinned footer, laid out so the whole
    // screen is CONTENT-SIZED: the body gets only what is left under the cap
    // after header and footer, so the drawer (heightIn(max)) wraps the content
    // on tall phones and the body scrolls — with GOT IT still pinned — on
    // short ones. A Column with weight() would always fill the cap.
    AvafliV2PinnedFooterLayout(
        modifier = Modifier
            .fillMaxWidth()
            .background(AvafliV2Color.gunmetal),
        header = {
            Column(
                modifier = Modifier.fillMaxWidth().padding(bottom = 15.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(15.dp),
            ) {
                AvafliV2TabGrabber(Modifier.padding(top = 15.dp))
                AvafliV2Header(logoUrl = logoUrl, onInfo = onInfo, onClose = onClose)
            }
        },
        footer = {
            // Anchored under the body (2.9.6, now pinned outside the scroll).
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 15.dp, bottom = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Always GOT IT (Slice prototype) — the celebration plays on
                // its own; the pill only ever closes.
                AvafliV2PillButton(
                    accent = accent,
                    title = "GOT IT",
                    modifier = Modifier.padding(horizontal = 30.dp),
                ) { onClose() }
                AvafliV2LegalLinks(rulesUrl = rulesUrl)
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(15.dp),
        ) {
            // Persistent, non-blocking nudge (2.7.0) — sits under the header,
            // above the prize card, so it reads as a gentle prompt, not an error.
            if (showVerifyChip && onVerifyTap != null) {
                VerifyEmailChip(accent = accent, onTap = onVerifyTap)
            }
            if (notice != null) {
                DashboardNoticeBanner(
                    accent = accent,
                    message = notice,
                    onRetry = onNoticeRetry,
                )
            }
            if (winnerBannerEnabled && giveaway?.latestWinner != null && onWinnerTap != null) {
                AvafliV2WinnerBanner(onTap = onWinnerTap)
            }
            AvafliV2PrizeCard(
                accent = accent,
                streakDay = if (preReveal) maxOf(streakDay - 1, 1) else streakDay,
                totalEntries = totalEntries,
                prizeImageUrl = giveaway?.prizeImageUrl,
                prizeValue = giveaway?.prizeValue?.toDoubleOrNull()?.toInt() ?: 0,
                prizeDescription = giveaway?.prizeDescription ?: "",
                visitMode = visitMode,
                // 3.3.0: shared-giveaway sponsor line (null → nothing rendered).
                sponsorDisclosure = giveaway?.sponsorDisclosure,
                // 3.3.9: art flagged as carrying the prize text drops the
                // headline band — never when the sponsor line must show.
                hideHeadline = giveaway?.hidePrizeHeadline == true &&
                    !giveaway.prizeImageUrl.isNullOrBlank() &&
                    giveaway.sponsorDisclosure.isNullOrBlank(),
                modifier = Modifier.padding(horizontal = 22.dp),
            )
            AvafliV2StreakRail(
                accent = accent,
                entries = railEntries,
                activeId = "day-$streakDay",
                visitMode = visitMode,
            )
            AvafliV2ComeBackBar(
                accent = accent,
                nextEntries = nextEntries,
                visitMode = visitMode,
                claimed = claimedToday && !preReveal,
                claimedEntries = pendingClaimEntries ?: entriesToday,
                firstDay = streakDay <= 1,
                // A staged, not-yet-revealed grant at composition time means
                // this open IS the celebration: the bar starts ON the toast
                // (never the pitch first) and slides once to the pitch.
                celebrationOpen = pendingClaimEntries != null && preReveal,
                // A staged grant AT ALL means this open celebrates. Kept
                // separate from [celebrationOpen] because the cache-first
                // render mounts the dashboard before the grant exists — the
                // bar must accept the celebration when it arrives, not only
                // when it was there at mount.
                celebrating = pendingClaimEntries != null,
            )
        }
    }
}

/**
 * Header / body / footer where the BODY is measured with whatever height is
 * left under the incoming max after header and footer, and the layout's own
 * height is the sum — so a parent with `heightIn(max)` wraps the content on
 * tall screens, and on short ones the body (a verticalScroll column) shrinks
 * while the footer stays pinned beneath it.
 */
@Composable
internal fun AvafliV2PinnedFooterLayout(
    modifier: Modifier = Modifier,
    header: @Composable () -> Unit,
    footer: @Composable () -> Unit,
    body: @Composable () -> Unit,
) {
    Layout(
        modifier = modifier,
        content = {
            Box { header() }
            Box { body() }
            Box { footer() }
        },
    ) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0)
        val headerP = measurables[0].measure(loose)
        val footerP = measurables[2].measure(loose)
        val remaining = if (constraints.hasBoundedHeight) {
            (constraints.maxHeight - headerP.height - footerP.height).coerceAtLeast(0)
        } else {
            Constraints.Infinity
        }
        val bodyP = measurables[1].measure(loose.copy(maxHeight = remaining))
        val height = headerP.height + bodyP.height + footerP.height
        layout(constraints.maxWidth, height) {
            headerP.placeRelative(0, 0)
            bodyP.placeRelative(0, headerP.height)
            footerP.placeRelative(0, headerP.height + bodyP.height)
        }
    }
}

/**
 * Soft email-verification chip (2.7.0). A subtle, tappable pill in the
 * publisher's accent color with a mail icon — an accent-tinted fill and accent
 * text/icon so it nudges without shouting like an error. Centered, compact, and
 * horizontally inset so it never covers the streak content below it.
 */
@Composable
private fun VerifyEmailChip(accent: Color, onTap: () -> Unit) {
    val haptic = rememberAvafliHaptic()
    Row(
        modifier = Modifier
            .padding(horizontal = 22.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(accent.copy(alpha = 0.14f))
            .clickable {
                haptic(AvafliHaptics.Kind.Tap)
                onTap()
            }
            .padding(horizontal = 16.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            painter = painterResource(R.drawable.avafli_mail),
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(width = 18.dp, height = 15.dp),
        )
        Text(
            AvafliV2Strings.VERIFY_EMAIL_CHIP,
            style = AvafliV2Font.inter(13.sp, FontWeight.Bold, color = accent),
        )
    }
}

/**
 * Non-blocking dashboard notice (duplicate same-day entry, claim transport
 * failure): claim-step field styling, white 13sp copy, optional accent
 * TRY AGAIN affordance. Sits above the winner banner; never covers content.
 */
@Composable
private fun DashboardNoticeBanner(
    accent: Color,
    message: String,
    onRetry: (() -> Unit)?,
) {
    val haptic = rememberAvafliHaptic()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp)
            .background(AvafliClaimStepTheme.fieldFill, RoundedCornerShape(10.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            message,
            style = AvafliV2Font.inter(13.sp, color = Color.White),
            modifier = Modifier.weight(1f),
        )
        if (onRetry != null) {
            Text(
                AvafliV2Strings.TRY_AGAIN,
                style = AvafliV2Font.inter(13.sp, FontWeight.Bold, color = accent),
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        haptic(AvafliHaptics.Kind.Tap)
                        onRetry()
                    }
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

/**
 * The rail: day tiles 1..max(31, streakDay+2) with accelerator power-up tiles
 * joined after each milestone day — identical construction to iOS.
 */
private fun buildRailEntries(
    giveaway: Giveaway?,
    streakDay: Int,
    visitMode: Boolean,
    preReveal: Boolean,
    ladderValue: (Int) -> Int,
): List<AvafliV2RailEntry> {
    val entries = mutableListOf<AvafliV2RailEntry>()
    val maxDay = maxOf(31, streakDay + 2)
    val milestoneDays: Map<Int, Int> =
        (giveaway?.milestones ?: emptyList()).associate { it.day to it.bonusEntries }
    for (day in 1..maxDay) {
        val state = when {
            day < streakDay -> AvafliV2TileState.Completed
            day == streakDay -> if (preReveal) AvafliV2TileState.Ready else AvafliV2TileState.Active
            else -> AvafliV2TileState.Locked
        }
        entries.add(
            AvafliV2RailEntry.Day(id = "day-$day", day = day, entries = ladderValue(day), state = state)
        )
        milestoneDays[day]?.let { bonus ->
            val label = when (day) {
                7 -> "1 WEEK"
                14 -> "2 WEEK"
                21 -> "3 WEEK"
                29, 30 -> "1 MONTH"
                else -> "DAY $day"
            }
            val footnote = if (day == streakDay) {
                "STARTING TOMORROW"
            } else {
                "STARTING AT ${if (visitMode) "VISIT" else "DAY"} ${day + 1}"
            }
            entries.add(
                AvafliV2RailEntry.PowerUp(id = "power-$day", label = label, bonus = bonus, footnote = footnote)
            )
        }
    }
    return entries
}
