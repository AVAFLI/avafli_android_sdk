# Changelog

All notable changes to the Avafli Android SDK are documented in this file.
Entries for 2.9.6 and earlier predate the Avafli rename (see 3.0.0) and use
the product's former names.

## 3.4.3 — 2026-12-10

### Changed
- **Every open names its build.** `getActiveGiveaway` now sends `platformOS` and `sdkVersion` (the same two fields a daily claim has always sent). The Avafli dashboard’s "SDK version adoption" chart counts players who opened the SDK each week, by platform and version; builds before this one are counted from their check-ins only. Nothing the player sees changes; no new data about the player.

## 3.4.2 — 2026-12-10

### Added
- **Drawer views are reported.** The first time the giveaway drawer is on screen each day, the SDK tells the backend (`recordDrawerView`, fire-and-forget, nothing the player sees waits on it). This lets the Avafli and publisher dashboards separate players who opened the app with the SDK loaded, players who actually saw the drawer, and players who entered — so a drawer placed where nobody opens it no longer looks like players who saw it and declined. Sent at most once per local day per device; the server also counts one view per player per day in the publisher's time zone. No new permissions, no new data about the player beyond the timestamp.

## 3.4.1 — 2026-12-08

### Fixed

- **Winner splash and share line.** The splash under "You've won:" read the
  Day-1 strip's "Win 15,000 GEMS"; it now names the prize as won: "15,000
  GEMS", "A Trip to Italy", "An iPhone 16", "A $500 Amazon Gift Card" (cash
  keeps "$1,000.00 CASH PRIZE"). The share line reads "I just won a $500
  Amazon Gift Card in {app}!" / "I just won $1,000.00 in cash in {app}!"
  instead of "I just won Win …". A prize description that itself starts with
  "Win " no longer doubles up anywhere, the Day-1 strip included.

## 3.4.0 — 2026-12-08

### Added

- **Paste code.** When the clipboard holds text, the code screen shows an
  underlined "Paste code" shortcut under the field. A tap reads the clipboard
  and fills and submits the first six-digit code in it ("Your code is 123 456"
  works); when there is none, a short "No code on the clipboard" note shows
  for a couple of seconds. The shortcut only checks the clip *description*
  until the tap, so it never triggers Android's clipboard-access toast on its
  own, and it re-checks when the app comes back from the mail app.
- **Haptic feedback.** Buttons, text links, icon buttons (close, ?, back) and
  checkboxes tick on the tap; an accepted email, a verified code and a
  submitted winner claim give a confirm pulse; a wrong code or a failed submit
  gives a reject pulse; the daily-claim reveal plays a short two-beat pattern.
  Everything respects the device's touch-feedback setting. New option
  `AvafliOptions.hapticsEnabled` (default `true`) turns it all off.

### Changed

- **Code screen while checking.** The VERIFY pill now dims, stops taking taps
  and shows a spinner beside "CHECKING…" instead of only changing its label.
  The field ignores edits during the check but keeps focus and the keyboard;
  "Send a new code" is dimmed and disabled while a check or a resend is in
  flight (the link reads "Sending…" during a resend).
- **Code entry.** The field takes focus as the screen opens so the number pad
  (and any code the keyboard offers from an SMS or the clipboard) is up at
  once; it is marked as a one-time code for autofill on every flow, not only
  the winner's. Typing or pasting is digits-only, submits once on the sixth
  digit, and a paste of "123 456" lands as 123456. After a wrong code the
  field clears for a fresh attempt while the error copy stays.

## 3.3.11 — 2026-12-08

3.3.10 was skipped so the Android version number lines up with the web SDK
(3.3.11); this release carries the web SDK's 3.3.10 and 3.3.11 changes.

### Changed

- **One drawer height rule for every screen.** The drawer is now sized to its
  content, capped at the near-full height, on every screen: the loading
  skeleton, the email form, the check-your-email code screen (adoption, soft
  verification and the winner's code), the dashboard, how-it-works and the
  status screens (nothing to show, not available in your location, session
  expired, offline — these have a 300dp floor so they read as a drawer rather
  than a strip). The dashboard (3.3.4), how-it-works (3.3.9) and, in the web
  SDK, the email form (3.3.10) had moved over one at a time; the rest still
  took the full fixed height, so the drawer changed height from screen to
  screen and the code screen opened with a void under "Send a new code". The
  winner claim flow and the in-experience legal page keep the fixed height
  (sliding form pages and a full-surface webview need a definite one), as
  does the delete-my-data confirmation.
- **Legal lines sit under the form.** On the email and code screens the
  Official Rules / Privacy Policy lines and "Powered by" follow the button
  (or the resend / cancel row) a few dp down instead of being pushed to the
  bottom of the drawer.
- **The drawer animates between heights.** Moving from one screen to another
  (and opening or closing the legal page) glides the drawer to the new height
  over 320ms instead of snapping. Off when the system animator duration scale
  is 0 (Android's "remove animations").
- **Keyboard behaviour on the email and code screens.** While a field has
  focus the keyboard inset grows the drawer towards the cap and the focused
  field, checkboxes and button are scrolled clear of the keyboard, as before;
  when the keyboard closes the drawer returns to its content height. Height
  changes within a screen follow the keyboard inset directly (not animated),
  so the drawer never trails the keyboard.

## 3.3.9 — 2026-12-08

3.3.7 and 3.3.8 were skipped so the Android version number lines up with the
web SDK (both ship these two changes as 3.3.9 today).

### Added

- **Prize art without the headline band.** When the prize image a publisher
  uploaded already carries the prize text, the admin can flag it and the
  Day 2+ card drops the headline band: stats strip + the whole 3:1 art, nothing
  else. No API change on the SDK side — the giveaway payload gains an optional
  `hidePrizeHeadline` (only ever `true`, only with `prizeImageUrl`), parsed
  into `Giveaway.hidePrizeHeadline` (default `false`) and honoured by the card
  only in the publisher-art layout. The bundled default art always keeps its
  headline, and the band is kept whenever a sponsor-of-record line
  (`sponsorDisclosure`) has to show, since that line rides in it. Mirrors web
  SDK 3.3.8.

### Changed

- **How it works screen matches the dashboard.** It now sits on the same
  gunmetal as the dashboard (it was the near-black `panel`), and its drawer is
  sized to its content like the dashboard's — header, "HOW IT WORKS" strip,
  the three steps, tagline and button — instead of always the near-full
  height; on a short phone it still hits the cap and scrolls. Visit-mode
  giveaways also get the remaining mode-aware copy: step 1 ("…instantly.
  Every visit after that earns you more."), step 3's title ("KEEP COMING
  BACK") and the button ("GOT IT - START EARNING"). Daily-streak copy is
  unchanged.

## 3.3.6 — 2026-12-07

### Changed

- The attribution line under the legal links on the entry form now reads
  “Powered by © <year> AVAFLI, LLC” (year computed at runtime), matching the
  website footer. Was “Powered by © Avafli”. No API change.

## 3.3.5 — 2026-12-07

### Added

- **`publisherUserId` on registration.** `AvafliUser.id` — the publisher's own
  id for the signed-in player — now rides on `registerDevice`, not only on
  `submitEmail` and `submitUserProfile`. The backend stamps it as
  `pub_user_id` and uses it as the fallback lookup when the device fingerprint
  misses, so a known player who shows up on a new device (reinstall, second
  phone, cleared app data) resolves to their existing account server-side
  instead of starting over as a Day-1 stranger. Additive and backwards
  compatible: `AvafliUser.GUEST` sends nothing (the SDK's own minted
  `avafli_guest_…` id identifies an install, not a person) and the request body
  is otherwise unchanged. No new configuration — `AvafliUser.id` was always the
  option. Mirrors web SDK 3.3.6.

## 3.3.4 — 2026-12-04

### Fixed

- **The dashboard drawer is content-sized.** It was a fixed near-full height
  with GOT IT pushed to the bottom by a spacer, which left a void above the
  button on tall phones. The dashboard drawer is now exactly header + prize
  card + rail + come-back bar + footer, capped at the old height; when the
  screen is shorter the body scrolls and GOT IT stays pinned
  (`AvafliV2PinnedFooterLayout`). The capture and claim screens, and the
  legal webview / delete confirmation overlays, keep the fixed drawer.

## 3.3.3 — 2026-12-04

### Fixed

- **Day-1 capture form sits under the prize strip.** The 2.9.6 "split the free
  height" layout left a dead block between the prize strip and the email field
  on tall phones. The form now follows the strip directly, as on iOS and
  Flutter; the free height goes below the CTA with the legal block anchored to
  the drawer's bottom.

### Example app

- Uses a per-install random user id (so clearing the app's data replays Day 1)
  and the Avafli demo publisher key, like the iOS and Flutter examples.

## 3.3.2 — 2026-12-04

### Fixed

- **A publisher's prize image is shown whole.** The prize card drew the stats
  strip over the top of the art and the prize headline (on a dark scrim) over
  its bottom, so a banner with its own title lost most of it. With a
  `prizeImageUrl` the card now stacks the stats strip, the image at 3:1 with
  nothing over it (a 3:1 banner fits exactly; other shapes are cropped to the
  centre), then the headline and value line in a black band below. The bundled
  default art keeps the full-bleed overlay design. Mirrors web SDK 3.3.3.
- **No "a" before a count in the prize headline.** "5,000 Gems" reads
  "Win 5,000 Gems", not "Win a 5,000 Gems"; a description that already starts
  with an article gets no second one.

## 3.3.1 — 2026-11-13

### Removed

- **`Avafli.optOut()` — breaking for any app that called it.** A host app can
  no longer erase a person's Avafli data on their behalf. The only deletion
  path is the person's own "Delete my data & stop participating" action on
  the Privacy Policy screen inside the experience, which still performs the
  same identity-wide erasure, silences the drawer on that device, and allows
  a rejoin as a brand-new participant after 24 hours (`optedOutUntil`
  handling unchanged). If your app called `optOut()` from its own
  delete-account flow, remove the call; there is nothing to replace it with
  and nothing else for the host app to do. (`AvafliError.NotInitialized` is
  now raised only by `present()` before `configure()`.)

### Docs

- README rewritten against the 3.3.x code: requirements (minSdk 26,
  compileSdk 35, Kotlin 2.0+, no Compose needed in the host app), exact
  JitPack coordinate, `Application.onCreate` configuration with the sandbox
  key in debug builds, the user-facing flow (capture, streak ladder, visit
  mode, winner claim with the 6-digit code and the 3-day default claim
  window, shared-giveaway sponsor line, in-drawer "Delete my data" + 24-hour
  rejoin), presentation control, FCM forwarding, the analytics events and
  their parameters, a testing checklist and a complete host-facing API
  reference with the `AvafliError` cases.
- Example app: the SDK is now configured in `ExampleApplication.onCreate`
  (registered in the manifest) with placeholder sandbox/live keys selected by
  `BuildConfig.DEBUG` — the committed live key and the certificate-pinning
  override are gone — and `MainActivity` gains an "Open Avafli" button that
  demonstrates `Avafli.present(activity)` with its callback.
- KDoc: `AvafliConfiguration` parameters and `AvafliEnvironment` describe the
  sandbox-key model (Production is the only backend).


## 3.3.0 — 2026-11-08

### Added

- **Shared giveaway sponsor disclosure.** The giveaway payload (the
  `giveaway` object on `registerDevice` and `getActiveGiveaway`) may now carry
  `scope: "network"` and `sponsorDisclosure` (e.g. "Sponsored by Avafli LLC")
  when the app is served the shared giveaway, for which Avafli LLC is
  the Sponsor of Record. Both are exposed on `Giveaway` (`scope`,
  `sponsorDisclosure`, plus an `isNetwork` convenience), and the SDK shows
  the sponsor line as a small muted single line directly under the prize on
  the dashboard prize card and the Day-1 email-capture prize strip (the same
  views auto-open / `present()` show). No change for exclusive giveaways:
  when the field is absent nothing is rendered and no layout shifts. Nothing
  for the host app to do.
- Winner splash and claim screens show the sponsor line from the claim block.
  The `prizeClaim` block carries the same optional `scope` /
  `sponsorDisclosure` fields (the draw clears the app's network pointer, so
  the winner's `giveaway` payload cannot supply them); both are exposed on
  `PrizeClaimBlock` and absent for exclusive giveaways.

## 3.2.2 — 2026-10-19

### Fixed

- **A device whose account was reset on the server is no longer stuck on Day 1.**
  The SDK cached the "email submitted" flag, the streak snapshot and the
  adoption-code stamp and never re-checked them. When the account they
  described was deleted or reset server-side (data erasure, a database reset,
  a record that went away), the next `registerDevice` minted a fresh user and
  the SDK — still trusting the stale flags — skipped email capture and
  auto-claimed; the backend refused every claim with "email required" and
  nothing was ever recorded (Skape, Oct 2026). The server's answer now wins:
  a `registerDevice` that reports `isNewUser: true` drops every identity-scoped
  key and any queued claim retry (a genuine first install has nothing to drop);
  a `registerDevice` or status response that reports `emailConsentStatus: false`
  with no parked adoption drops the email flag, so the drawer lands on email
  capture, whose Day-1 path claims right after the submit. Older backends that
  omit these fields leave local state alone; an opted-out account is left to
  the 24-hour rejoin. Mirrors web 3.1.10 / Flutter 3.2.2. Nothing for the host
  app to do.

### Added

- `RegisterDeviceResponse.emailConsentStatus` (the backend has always sent it).

## 3.2.1 — 2026-10-15

### Changed

- **Infrastructure refusals are retried instead of surfaced.** When a traffic
  step outruns warm backend instances the platform refuses the overflow at
  once with HTTP 429 or 5xx and a plain-text body ("The request was aborted
  because there was no available instance.") — instances arrive within
  ~10–30 s. The SDK now classifies every non-2xx response: a body that is a
  callable error (`{"error":{…}}`) is an app error and is surfaced exactly as
  before (our own rate limiters, resend cooldowns, geo, consent,
  already-claimed — including our own 429s); a 429/500/502/503/504 with a
  non-callable body (plain text, HTML, empty) is an infrastructure refusal and
  is retried with exponential backoff and full jitter — base delays 1 s, 2 s,
  4 s, 8 s (4 retries, ≈15 s worst case), each `random(0, base)` + a 250 ms
  floor, a `Retry-After` header honoured up to 10 s. Retrying is safe:
  idempotency is server-side (claims dedup per day; reads are pure).
  - Unchanged: the 401 refresh-once path, transport failures
    (`AvafliError.NetworkError`), other 4xx, and the final error type once the
    schedule is exhausted (`AvafliError.ServerError`).
  - The offline queue's transport-only classifier is unchanged — an exhausted
    infrastructure refusal is still NOT queued (the server answered; it was
    just busy).
  - Each retry is logged at debug level with the status, attempt and delay.
  - Nothing for the host app to do.

## 3.2.0 — 2026-09-29

### Added

- **Prize claims: a 6-digit code before the claim form.** Official Rules §7:
  nobody receives a prize until they prove they control the inbox on file. A
  winner now enters a six-digit code emailed to their registered address
  between the winner splash and the claim form; people who proved the inbox
  earlier skip it. Nothing for the host app to do.
  - Driven by the new optional `prizeClaim.verification` block. When the block
    is absent (older backend, or the platform flag is off) the flow is exactly
    what it was.
  - The server holds all state — the SDK persists nothing about this step. A
    winner who closes the drawer, kills the app, switches device or reinstalls
    resumes where they were (live code still valid, a fresh code if it
    expired, or the form if already verified).
  - Reuses the cross-device code screen: numeric field, paste, auto-submit on
    the sixth digit, one-time-code autofill hint, "Send a new code" with a
    live countdown, and a "Can't get to this email? Contact info@avafli.com"
    line. Back returns to the splash and sends nothing.
  - Every failure has a way on: tries left after a wrong code, the fresh code
    the server already sent when one expired or ran out of tries, a retry when
    a send fails, the countdown when a limit is hit.
  - `submitPrizeClaim` now sends `supportsClaimVerification: true`. If the
    server answers `claim_verification_required`, everything typed into the
    form is kept in memory through the code screen and back.
  - New callables: `sendClaimVerificationCode`, `confirmClaimVerificationCode`.
- **Rejoin 24 hours after "Delete my data".** Deleting still erases the
  person's data and forfeits entries and streaks; for 24 hours that email and
  that device cannot register. After 24 hours the person may join again as a
  brand-new participant.
  - The SDK stores when the block lifts (`optedOutUntil` from the server, or
    the deletion moment + 24 h when the SDK performed it). An opt-out cached
    by an earlier version has no time: it is stamped on first sight and lifts
    24 hours later.
  - On `configure()` and on return to the foreground, a block that has run out
    is lifted: the opt-out and every piece of the old session (auth token,
    refresh token, user id, email-submitted flag, streak, once-per-day
    auto-open mark, impression counter, adoption stamp, queued retries) are
    cleared, the device id is kept, and the device registers afresh.
  - Before that moment nothing changes. If the server still reports the
    opt-out, its time is adopted and the next attempt waits for it.
- **Winners can always reopen a pending claim.** The auto-open gated on the
  once-per-day mark alone, so a winner who closed the drawer could not get
  back to their claim until the next calendar day. While the latest
  `registerDevice` / `getActiveGiveaway` response carries a pending
  `prizeClaim`:
  - the auto-open bypasses the once-per-day mark, the unregistered impression
    cap (no impression is counted) and `RETURNING_USERS_ONLY` (client and
    server);
  - it still respects `holdAutoOpen()`, the opt-out, a suspended account, the
    `autoOpenEnabled` kill switch and `NEVER` (client or server) — a publisher
    on `NEVER` opens the winner flow with `Avafli.present(activity)`, which
    lands on the winner splash;
  - so it is not a nag, it opens once per app launch, and on return to the
    foreground only if 30 minutes have passed since the last such open (its
    own timestamp; the daily mark is not used for the throttle).
  - Once the claim is submitted, the normal once-per-day rules apply again.
- **A pending claim opens without an active giveaway.** A giveaway has ended
  by the time its winner is drawn, so the status response is normally
  `{ giveaway: null, prizeClaim: {...} }` — and both the auto-open and
  `present()` declined on the missing giveaway, leaving that winner with no
  way to the claim.
  - With a pending claim, the auto-open and `Avafli.present(activity)` open
    the drawer on the winner splash even when no giveaway is running. Every
    other rule (hold, opt-out, suspension, kill switch, `NEVER`, throttle)
    still applies.
  - Leaving the winner flow with no giveaway behind it closes the drawer —
    including when the claim turns out to be expired or unavailable. No
    dashboard or empty state is painted behind the winner flow. With a
    giveaway running, behaviour is unchanged.
  - Opened for a pending claim while offline with nothing cached: a retry
    state ("We couldn't reach the server." / RETRY) instead of a blank
    dashboard.
  - No pending claim and no giveaway: unchanged (nothing opens; `present()`
    reports `NoGiveaway`).

### Changed

- The delete confirmation now reads: "This permanently erases your
  information and ends your participation. Entries and streaks are forfeited
  and cannot be restored. You can join again as a new participant after 24
  hours."
- `PrizeClaimBlock` gains `verification: ClaimVerificationBlock?` (new public
  type, default `null`).

## 3.1.4 — 2026-09-24

### Added

- **Publisher presentation control.** The default is unchanged (register on
  `configure()`, auto-open once per calendar day when eligible), and device
  registration / analytics run on `configure()` in every mode.
  - `AvafliConfiguration.autoOpen: AvafliAutoOpen` — `ALWAYS` (default),
    `RETURNING_USERS_ONLY` (skip the auto-open for the session in which the
    device registered for the first time — `registerDevice.isNewUser`; absent
    on older backends → treated as returning), `NEVER` (the publisher calls
    `present()`).
  - Server-side `sdkConfig.experience.autoOpenMode` (`always` /
    `returningUsersOnly` / `never`; unknown values ignored). Effective mode =
    most restrictive of the server kill switch, the server mode and the client
    mode.
  - `Avafli.present(activity, callback?)` is now public: publisher-initiated
    open with the auto-open's guards, waits for an in-flight registration,
    bypasses the once-per-day mark and the impression cap without counting an
    impression, and writes the once-per-day mark on close.
  - `Avafli.holdAutoOpen()` / `Avafli.releaseAutoOpen()` — defer the
    once-a-day auto-open (nothing burned while held; `present()` still works)
    and re-run the eligibility check on release. Safe before `configure()`.

### Fixed

- **Token refresh is single-flight.** Concurrent authed calls with a dead
  token (cold open after days away) shared a 1-second sleep instead of the
  refresh itself, so parallel `refreshToken` calls could race the same
  refresh token. Callers now await one in-flight refresh; the JWT `exp`
  pre-check window is 60 s.
- **Boot resilience.** If the configure-time status fetch / registration
  fails with a network error, the next host-activity resume re-runs it and
  the auto-open check (previously the drawer stayed dark until the next cold
  start). Nothing is marked or counted on a failed boot.
- Wire `sdk_version` (`AvafliApi.SDK_VERSION`) and the Maven publish version
  were stuck at 3.1.2; both now track the release (3.1.4).

## 3.1.3 — 2026-09-06

### Fixed

- **A parked cross-device link now opens on the code screen first.** A device
  that typed an email already owned by another device (and never entered the
  6-digit code) could paint the cached dashboard first, and — once the backend
  had echoed the shell user's consent on an earlier open — skip the code
  screen entirely on later opens and claim on the wrong record. The re-entry
  now runs before the email gate, the code screen is the first frame, and the
  consent echo is ignored while a link is parked.
- **Code re-sends are rate-limited** to once per 10 minutes across opens;
  "Send a new code" still always sends.

## 3.1.1 — 2026-09-02

### Fixed

- **Keyboard (IME) handling hardened on every text-input screen** (email
  capture, adoption / email-verification OTP entry, all prize-claim form
  steps incl. the Places address autocomplete, and the post-submit story
  box), via a shared helper set (`AvafliV2ImeSupport.kt`):
  - `imePadding()` now precedes `verticalScroll()` (viewport-shrinking
    order). Previously the padding sat INSIDE the scrollable, so the scroll
    viewport still extended under the keyboard and `bringIntoView()` treated
    keyboard-covered fields as already visible — focused fields near the
    bottom of the sheet could stay hidden behind the IME.
  - Focused fields are re-scrolled above the keyboard as the IME inset
    animates (not just once after a fixed delay), so the field lands clear
    of the FINAL keyboard height; the address-autocomplete suggestion list
    stays visible above the keyboard while typing.
  - Keyboard action keys are wired: Next moves focus to the next field
    (which scrolls itself clear), Done closes the keyboard (claim-form
    fields, email capture, OTP entry).
  - Tapping empty background now clears focus and dismisses the keyboard,
    per Android convention, on every input screen.
- **Copy: "part of a Avafli streak" → "part of an Avafli streak"** on the
  adoption code-entry subtitle (now centralized as
  `AvafliV2Strings.adoptionSubtitle` and pinned by a unit test).


## 3.1.0 — 2026-09-01

### Added

- **Offline resilience: same-day automatic retry of registration/claims on
  connectivity regain; offline analytics event buffering.** A NETWORK-class
  failure (offline/timeout — never a backend rejection) of `registerDevice`
  or `claimDailyEntries` now persists a pending intent and retries it
  automatically on connectivity regain (`ConnectivityManager` default
  network callback), activity resume, and a capped exponential backoff
  (hard max 5 attempts per session). The intent is dropped when its local
  calendar day ends — cross-midnight replay is deliberately out of scope
  (server-authoritative day windows). Duplicate retries are safe: the
  backend dedups daily claims and an "already claimed" answer is treated
  as success. Publisher analytics events emitted while offline are
  buffered (bounded ring buffer of 100, persisted) and flushed on
  reconnect / next launch carrying their original timestamps
  (`original_timestamp` / `original_timestamp_ms`). No new UI — an open
  experience reconciles through the existing load path when a queued
  claim lands.


## 3.0.3 — 2026-09-01

### Changed

- **The "WE HAVE A WINNER!" dashboard banner is now server-flag-gated and
  hidden by default** (Aug 31 GTM decision — keeps the GOT IT button above the
  fold). The banner — and the winner-feed modal, whose only entry point is the
  banner's + button — renders only when the server sends
  `sdkConfig.experience.winnerBannerEnabled: true`; absent, `false`, or `null`
  hides it. Admin enables per publisher.

### Fixed

- **`smsConsent` is never transmitted unless the user actually expressed it.**
  The user-update call previously defaulted `smsConsent` to `false` and always
  sent it, which the server recorded as an explicit opt-out (stamping a
  spurious `sms_optout_ts`). The field is now tri-state (`Boolean?`, default
  `null`) and is omitted from the payload when unset.

### Docs

- README and docs now show the current API key prefixes
  (`avafli_test_` / `avafli_live_`), and the rename-era "Migrating from 2.x
  (WINR SDK)" section is removed (the 3.0.0 CHANGELOG entry keeps the
  migration table).


## 3.0.2 — 2026-08-31

### Changed

- **Legal pages now load from `sdk.avafli.com`; no `winrmedia.com` references
  remain.** The fallback Privacy Policy URL (`AvafliConstants.PRIVACY_URL`) is
  now `https://sdk.avafli.com/sdk/privacy` — the `?app=1` in-app build and the
  delete-bridge flow are unchanged, and the legacy `winr://delete` bridge
  navigation is still honored alongside `avafli://delete`. With no legacy
  installed base, no `winrmedia.com` compatibility is retained.


## 3.0.1 — 2026-08-28

### Removed

- **Google advertising ID collection.** The SDK no longer reads the GAID
  (the reflection-based `AdvertisingIdClient` lookup is gone) and sends no
  advertising identifier. The backend `maid_id` field remains optional-absent
  on the wire for a future opt-in attribution feature.

### Fixed

- **Status-state pills take the publisher accent.** The empty, geo-blocked,
  and session-expired full-drawer states hardcoded the Avafli default blue on
  their CTA pill, so a publisher-themed drawer flashed off-brand on those
  screens. The resolved accent (`sdkConfig.branding.primaryColor`) now threads
  from the root into these states — matching iOS and web.


## 3.0.0 — 2026-08-25

**Full brand rename: WINR → Avafli.** Behavior, backend, and API keys are
unchanged — this release renames the SDK's coordinates, packages, and public
symbols. The **2.9.x line stays functional but frozen**: existing integrations
keep working against the same backend, but all new features and fixes ship as
Avafli 3.x only.

- **Gradle coordinates** — the module is now `:avaflisdk` and the Maven
  artifact `com.avafli:avafli-sdk`; via JitPack:
  `com.github.AVAFLI:avafli_android_sdk:v3.0.0`
  (was `com.github.AVAFLI:winr_android_sdk:v2.9.6`).
- **Package** — `com.avafli.winrsdk` → `com.avafli.avaflisdk`.
- **Public API symbols renamed:**

  | 2.x (WINR) | 3.x (Avafli) |
  | ---------- | ------------ |
  | `WINR.configure(...)` | `Avafli.configure(...)` |
  | `WINRConfiguration` | `AvafliConfiguration` |
  | `WINRUser` / `WINRUser.GUEST` | `AvafliUser` / `AvafliUser.GUEST` |
  | `WINROptions` | `AvafliOptions` |
  | `WINREnvironment` | `AvafliEnvironment` |
  | `WINRError` | `AvafliError` |
  | `WINR.optOut()` | `Avafli.optOut()` |
  | `WINR.registerForPushNotifications(...)` | `Avafli.registerForPushNotifications(...)` |
  | `WINR.onNewToken(...)` | `Avafli.onNewToken(...)` |
  | Analytics events `winr_*` (`winr_daily_entry_claimed`, `winr_opted_out`, `winr_email_verified`, `winr_winner_claim_shown`, `winr_prize_claim_submitted`, `winr_adoption_restaged`) | `avafli_*` equivalents |
  | Share links `utm_medium=winr_share` | `utm_medium=avafli_share` |
  | New guest ids minted as `winr_guest_…` | Minted as `avafli_guest_…` |

  Guest ids already persisted on a device are **not rewritten** — stored
  identity is never migrated, so existing installs keep their
  `winr_guest_…` id (and their streaks and attribution) verbatim; only
  freshly minted ids carry the new prefix. Adopted platform-wide to match
  the web SDK 3.0; the backend performs no validation or aggregation on
  event names, the UTM tag, or the guest-id prefix.

- **Internal symbols, resources, and the example app** renamed to the Avafli
  prefix throughout (`WinrApi` → `AvafliApi`, `WINRV2*`/`V2*` composables →
  `AvafliV2*`, `winr_*` resources → `avafli_*`).
- **Delete bridge accepts both schemes** — the in-app privacy page's
  delete-my-data bridge is intercepted as `avafli://delete` AND the legacy
  `winr://delete`, so either build of the hosted page works.
- **User-visible branding** — all "WINR" / "WINR Media" strings in the
  experience and the example app now read Avafli.
- **Unchanged on purpose (compatibility):** legal document URLs remain on
  `winrmedia.com`; API key prefixes remain `winr_live_` / `winr_test_`;
  on-device storage (prefs file names and keys, including the stored guest
  id) is unchanged so existing installs keep their streaks, entries, auth,
  guest identity, and opt-out state across the upgrade.


## 2.9.6 — 2026-08-18

- **Taller drawer: dashboard and capture fit without scrolling; bottom
  insets respected** — the V2 sheet now rises to just below the status bar
  (small reveal of the host app, matching the iOS feel) instead of a fixed
  90% of the screen, and everything inside the drawer is inset above the
  navigation bars, so nothing renders under the gesture bar. On tall
  gesture-nav phones the old geometry clipped the capture screen's legal
  fine print mid-line and pushed the dashboard's legal row out of view
  entirely; now the full dashboard (winner banner, prize card, progress
  tiles, streak callout, GOT IT, legal row) and the capture screen fit with
  no scrolling on typical phones — scrolling remains as a fallback for very
  short screens. The capture screen's leftover height also no longer pools
  as one dead block above the footer: it splits evenly around the form, and
  the dashboard's GOT IT + legal row anchor to the drawer's bottom.
- **Reveal-beat crash fixed (API 34/35)** — a platform race in
  `AnimatedImageDrawable`'s animation-end dispatch (the posted callback
  lambda re-reads the callback list without a null check; tearing down a
  confetti burst on the same frame the GIF ends nulls it) could crash the
  app right after the daily celebration. The decoded GIF now keeps a
  permanent no-op animation callback registered so the framework's posted
  dispatch always has a list to iterate.

## 2.9.5 — 2026-08-18

- **Delete confirmation presents over the experience** — on the privacy
  page's `winr://delete` bridge the legal webview now closes FIRST, and the
  destructive delete confirmation raises over the SDK screen the user came
  from (matching iOS/web). Cancel therefore returns to that screen, not the
  privacy page.
- **"Privacy choices" link removed from How it works** — redundant now that
  the delete path lives inside the Privacy Policy webview, which stays
  findable via the OFFICIAL RULES • PRIVACY POLICY rows (dashboard and
  code-entry screens) and the capture screen's inline links.

## 2.9.4 — 2026-08-18

- **Legal documents open inside the experience** — Official Rules and the
  Privacy Policy now present in an in-drawer WebView screen (slim header with
  the document title + X, gunmetal chrome, loading indicator, simple error +
  retry) instead of bouncing the user out to a browser (`ACTION_VIEW`). Every
  legal affordance routes there: the capture screen's inline consent-sentence
  links, the OFFICIAL RULES • PRIVACY POLICY rows (dashboard and code-entry
  screens), and the how-it-works fine print. Rules load the configured
  `rulesUrl`; Privacy loads `WINRConstants.PRIVACY_URL` with `?app=1`
  appended (okhttp HttpUrl building, so existing query strings extend
  correctly) — the parallel in-app build of the page.
- **"Delete my data" moved into the privacy webview** — the native "Privacy
  choices" dialog is gone. The how-it-works "Privacy choices" fine print now
  opens the privacy webview directly, whose `?app=1` build renders the
  delete-my-data section; choosing delete there navigates `winr://delete`,
  which the WebView intercepts (no manifest change, no exported component, no
  scheme registration — and no JavaScript interface objects; JS is enabled
  for the page but the bridge is navigation-only) and raises the EXISTING
  destructive confirmation + authenticated erasure flow, now rendered at the
  V2 root over whatever screen is up.
- **Share-link UTM tagging** — when the publisher's `shareUrl` is included
  in a share action, the SDK appends `utm_source={network}&utm_medium=winr_share`
  ({network} = x | facebook | instagram | snapchat | tiktok, per the tapped
  button; system-share-sheet paths keep their network's value). Built with
  okhttp's HttpUrl so URLs with existing query strings extend correctly, and
  a shareUrl that already carries a `utm_source` param is left untouched
  (publisher tagging wins). Share-text URLs only — nothing else changes.


## 2.9.3 — 2026-08-17

- **Claim review: legal sentence removed** — the "By submitting you agree to
  the Official Rules / Privacy Policy" sentence (and its links) is gone from
  the "ALMOST DONE" review screen entirely (Ryan's direction, Joe's updated
  Figma). The screen keeps only the optional likeness checkbox, the submit
  CTA, and the secure-and-encrypted note; the legal linking lives on the
  capture screen.
- **Likeness consent names the publisher** — the optional checkbox now reads
  "I authorize {name} and its promotional partners…" where {name} is the
  server-fed `sdkConfig.appName` (new field) when present, else the host
  app's launcher label (the same source as the share line), else the previous
  generic "this app's publisher" wording.
- **Winner splash confetti** — the CONGRATULATIONS! splash gains a confetti
  animation layer per Joe's frame: the winner-modal gold drift behind the
  content plus a one-shot celebration burst (Joe's Figma GIF, same machinery
  as the Day 2+ tile reveal) over the trophy on appearance — both
  non-blocking.
- **Capture screen brand accents** — in the "VISIT. EARN. WIN." title the
  word "EARN." now renders in the publisher's primary brand color, and the
  two consent checkboxes (18+ age gate and marketing consent) are tinted the
  same primary: checked is a primary fill with a contrasting check, unchecked
  a primary-tinted border.
- **Claim confirmation matches Joe's frame (5386:5807)** — the "YOUR PRIZE
  CLAIM HAS BEEN SUBMITTED" screen gains the same confetti celebration as the
  winner splash (gold drift layer + one-shot burst on appearance,
  non-blocking); the "3-5 Business Days" card is now a solid gunmetal card
  with a subtle border and the envelope icon inside a publisher-accent-stroked
  circle (the business-days text already used the accent); and the gold
  winner card's OFFICIAL / WINNER labels render in the publisher's primary
  accent while the card body and typography stay gold-family.
- **Top glow removed everywhere** — the blue radial top gradient
  (`WINRV2TopGlow`) is gone from every screen, not just capture: the
  code-entry screen (the last holdout, kept in 2.9) now uses the same flat
  gunmetal drawer background, and the unused glow component is deleted. The
  gold sparkle prize art on the winner-flow screens is untouched.

## 2.9.2 — 2026-08-14

- **Capture screen: one legal text, anchored to the bottom** — the email
  capture screen no longer shows its legal text twice. "Official Rules" and
  "Privacy Policy" inside the consent sentence are now underlined tappable
  links, and the separate "OFFICIAL RULES • PRIVACY POLICY" links row is
  gone from this screen only — the code-entry and claim screens keep theirs.
  The legal block (sentence + "Powered by © WINR Media") is anchored to the
  bottom of the drawer via a weighted spacer instead of sitting congested
  under the CTA; with the keyboard open or on short screens it degrades to
  the normal scrolling behavior and never overlaps the button.
- **Privacy Policy links open the Privacy Policy** — every "Privacy Policy"
  affordance (capture sentence span, the OFFICIAL RULES • PRIVACY POLICY rows
  on code entry and the dashboard, the claim-review consent sentence, and the
  "Privacy choices" dialog — whose combined "Official Rules & Privacy Policy"
  link is now two independent links, matching iOS)
  previously opened the rules URL — a latent cross-platform bug. They now open
  `WINRConstants.PRIVACY_URL` (`https://winrmedia.com/sdk/privacy`, mirroring
  iOS `WINRConstants.privacyURL`); "Official Rules" keeps the configured
  rules URL. The claim-review sentence's two phrases are now independent
  link spans instead of one whole-line tap target.

## 2.9.1 — 2026-08-14

- **Official brand share icons** — the winner claim "Share on Social Media:"
  row (X / Facebook / Instagram / Snapchat / TikTok) now renders the official
  WINR brand glyph set from Figma instead of the hand-drawn approximations.
  White vector fills on the same dark button chrome; sizing and share behavior
  unchanged.

## 2.9.0 — 2026-08-14

The 14 Aug team decisions.

- **Keyboard never blocks fields** — every text-input screen (email capture,
  6-digit code entry, winner claim names/address/story) stays fully scrollable
  with the IME open: `imePadding()` on the scrolling form columns, focused
  fields scroll themselves above the keyboard (`BringIntoViewRequester`), and
  `WINRExperienceActivity` pins `adjustResize` (manifest + window).
- **Capture screen background** — the blue radial gradient is gone; the email
  capture screen now uses the same flat gunmetal the streak dashboard drawer
  uses.
- **Claim review ("ALMOST DONE!")** — the "information is accurate" and "agree
  to Official Rules" checkboxes are removed (the rules/privacy links stay
  tappable). Only the likeness/promo checkbox remains, OPTIONAL and unchecked
  by default — SUBMIT never gates on it. Its state rides the payload as the
  new `promoConsentGranted: Boolean` on `submitPrizeClaim`.
- **Share step last** — "PLEASE SHARE A LITTLE" now shows AFTER a successful
  submit (form is 3 steps + review); closing it loses nothing. A story typed
  there posts after submit via the new `attachClaimStory` callable
  (`{ story }` → `{ saved }`), fired on DONE and on any dismiss/close/back so
  a swipe-away never loses it — fire-and-forget with one retry, never blocking
  the flow.
- **Real share actions** — X opens `twitter.com/intent/tweet?text=` prefilled
  with "I just won {prize} in {appName}!" plus the publisher's new OPTIONAL
  `sdkConfig.shareUrl`; Facebook opens `sharer.php` with the shareUrl only
  (platform rule: no prefilled text); Instagram/Snapchat/TikTok use the system
  share sheet with text + link.
- **Address autocomplete on the claim form** — when the new OPTIONAL
  `sdkConfig.placesApiKey` is present, the claim address step's street field
  suggests US street addresses as you type (Google Places API New over the
  SDK's existing HTTP stack — no Places SDK dependency; debounced ~300ms,
  min 3 chars, up to 5 suggestions with a "powered by Google" attribution
  row). Tapping a suggestion fills street/city/state/zip; everything stays
  hand-editable, any Places failure degrades silently to plain typing, and
  an absent key keeps the previous behavior exactly.
- **Zip field no longer clipped** — the State/Zip row now splits by weight
  instead of a fixed zip width.
- **Privacy choices surface** — "Delete my data" is no longer direct from
  "How it works"; the Privacy choices surface hosts the policy link and the
  delete action (existing destructive confirmation unchanged).
- **Adoption re-entry** — when the register/status response carries the new
  OPTIONAL `adoptionPending: true`, the next open calls the new
  `restageAdoption` callable (response `{ sent }`) and resumes at the code
  screen with a "pick up where you left off" subtitle; "Send a new code"
  restages again.

All new response fields are optional/nullable against current production.

## 2.8.0 — 2026-08-13

- Version alignment with the 2.8.0 platform release. No functional changes; `environment` already defaulted to `Production`, and sandbox API keys (`winr_test_…`) are the supported way to test.
## 2.7.0 — 2026-08-11

2.7.0 — 'Verify your email' soft-verification: a persistent chip on the streak
dashboard lets users confirm a newly-typed email (reusing the code screen);
never blocks daily play, only prize-draw eligibility.


## 2.6.3 — 2026-08-11

2.6.3 — firstName/lastName are now optional on WINRUser; pass only the identity
data you have and the SDK captures the rest (email via the capture screen).

## 2.6.2 — 2026-08-11

Age-gate text honors publisher config; push notifications functional on
Android/web; resend keeps the code screen; error screens pick up publisher
branding.

- **Age-gate label honors server config** — the capture screen no longer
  hardcodes "I confirm I am 18 years of age or older". It renders the
  publisher's `ageGateText` verbatim when present (nested `emailCapture` copy
  wins over the flat legacy field), and otherwise BUILDS the sentence from the
  server's `ageGateMinAge` (new top-level `SdkConfig` field, default 18). 18 is
  never asserted over a publisher-configured minimum. Matches web/Flutter.
- **Push notifications actually register** — `PushNotificationManager`
  resolves the FCM token through the real `FirebaseMessaging.getInstance().token`
  API (success/failure listeners) instead of a reflection stub that always
  returned null. Added the `POST_NOTIFICATIONS` manifest permission and an
  Android 13+ (TIRAMISU) runtime permission request in
  `registerForPushNotifications`. All of it stays gated on
  `WINROptions.enablePushReminders`; a disabled host is a no-op.
- **Resend keeps the code screen up** — "Send a new code" no longer flips back
  to email capture before re-submitting, so a failed resend can't strand the
  user on capture. The code-entry screen stays up throughout; a transport
  failure surfaces in the code-error slot ("Couldn't send a new code…") and a
  success leaves the user ready to type. Original consents are reused.
- **Code-error taxonomy** — adoption-code failures now map three ways off the
  backend response: contains "expired" → "That code expired…", contains
  "attempts" → "Too many attempts. Request a new code.", otherwise → "That code
  didn't match…". Matches web/Flutter.
- **Impression counter no longer burned before render** — the unregistered
  auto-open impression count is incremented only AFTER a presentable Activity is
  confirmed, not before the check. A missing/finishing Activity no longer
  consumes one of the (default 3) unregistered impressions. Matches web/Flutter.

## 2.6.1 — 2026-08-11

In-experience privacy opt-out (delete my data); District of Columbia added to
the prize-claim form.

- **Privacy choices** — the how-it-works ("?") screen gains a muted "Privacy
  choices" link. It raises a destructive confirmation ("Delete my data & stop
  participating"); confirming performs the existing RTD opt-out against
  `/optOut`, persists the local silence flags, shows "Your data has been
  deleted.", and dismisses the experience. Failure keeps the confirmation up
  with "Something went wrong. Please check your connection and try again." —
  never a pretended success.
- **District of Columbia** in the prize-claim state dropdown, per the official
  rules' "50 states and the District of Columbia".

## 2.6.0 — 2026-08-10

User-facing error messaging per the Master Field List; honest failure states —
no fabricated claim success.

- **Inline field validation with real messages** (all copy centralized in
  `V2Strings`):
  - Email capture: "Please enter a valid email address." under the field,
    shown only after the field is touched or a submit is attempted.
  - Winner claim step 1: "Please enter a valid first name." / "Please enter a
    valid last name." (unicode letters, spaces, apostrophes, hyphens, periods;
    max 50). `WINRClaimStepField` gained an optional `errorText` slot.
  - Claim-form phone stays OPTIONAL, but a non-empty value must reduce to a
    valid 10-digit US number ("Please enter a valid 10-digit mobile number.");
    an invalid one blocks CONTINUE. The bare 10 digits are what's submitted.
- **Dedicated geo-blocked state.** The backend's US-only geo-fence rejection
  (permission-denied from `enforceGeoFence`) is now typed
  (`WINRError.GeoBlocked`) and rendered as "Not available in your location"
  with an explanation — no more generic empty state.
- **Dedicated session-expired state.** A failed token refresh shows "Your
  session has expired. Please try again." with a RETRY button that re-registers
  the device and reloads. All other errors keep the friendly empty state; raw
  backend error text is never rendered.
- **Duplicate same-day entry is said out loud.** When a claim comes back
  already-claimed and this device didn't know (raced another device/open), the
  dashboard shows a transient notice — "You've already entered today. Come back
  tomorrow to keep your streak going!" — instead of silently celebrating a
  grant that didn't happen.
- **Auto-claim transport failure is no longer silent.** The dashboard settles
  UNCLAIMED (as before — never a fake success) and now says so: "We couldn't
  record today's entry. Check your connection and try again." with a TRY AGAIN
  affordance.
- **Failed email submit no longer proceeds as success.** The user stays on the
  capture screen with "Something went wrong sending your email. Please try
  again." and can retry; the local "email submitted" flag is only persisted
  after the backend accepts.

## 2.5.1 — 2026-08-10

Consent correctness and cross-device security.

- **Marketing consent checkbox starts UNCHECKED** — consent is an affirmative
  act (pre-ticked boxes are invalid under GDPR and disfavored by US state
  regulators). Declining still blocks nothing.
- **Email pre-fill**: pass your signed-in user's email via `WINRUser.email` and
  the capture screen shows it read-only — the address the user consents for is
  always one they proved to you. Malformed values fall back to the editable
  field.
- **Guest sessions**: no account system, or the user is signed out? Use the
  guest sentinel (or omit the user on web). The SDK mints a stable per-install
  `winr_guest_…` id for attribution; re-configure with the real user later and
  the streak carries over.
- **Verified adoption**: typing an email that already belongs to an existing
  WINR account now requires a 6-digit code sent to that inbox before the
  streak transfers to the new device. Fresh signups and pre-filled partner
  emails never see it.

## [2.5.0] - 2026-08-06

### Breaking

`WINR.deleteAccount()` is **removed**. Use `WINR.optOut()`. Same reasoning as
the other WINR SDKs: the old call hard-deleted entry records (the evidence a
drawing was fair), left no tombstone so delete-and-re-register farmed entries,
and never cleaned prize-claim PII. `optOut()` is identity-wide and complete.

`StreakEngine.doubleEntries()` is also removed — it served the retired
rewarded-video flow and had no callers.

### Fixed

- **The example app never worked.** It shipped `apiKey = "YOUR_WINR_API_KEY"`,
  so registration failed and the experience silently never appeared.
- **Integration errors were reported as account suspension.** Any
  `PERMISSION_DENIED` was treated as a suspended publisher, but the backend
  returns that for four causes — invalid API key, unauthorized bundle id,
  suspended key, suspended publisher. A developer with a wrong key was told to
  check their billing. Suspension now requires the server to actually say so,
  and genuine integration failures log at ERROR with the server's own wording.

## [2.4.0] - 2026-08-05

### Added
- **Marketing-consent checkbox on the capture screen.** A second checkbox sits
  directly below the 18+ age gate, styled identically (same 20dp box, drawn
  check, spacing, and text treatment), reading the server-supplied
  `copy.emailCapture.emailConsentText` — falling back to the flat legacy
  `copy.emailConsentText`, then to "I agree to receive marketing emails from
  this app". The backend populates that key with a publisher-named string
  ("…from {PublisherName}"); the name is interpolated server-side, never in
  the SDK. The box is PRE-CHECKED by default and covers MARKETING email only:
  declining it affects neither entry nor winner contact. The CTA stays
  governed by the age gate plus a valid email, so a user may untick the
  marketing box and still enter, and a winner is still contacted about their
  prize — that is operational and no checkbox gates it.

### Changed
- **Age confirmation is now transmitted and stored server-side.** `submitEmail`
  sends the real state of both checkboxes as `ageConfirmed` and
  `marketingConsent` (previously the 18+ tick was a purely local gate that
  never left the device, and consent was hardcoded to `true`). `ageConfirmed`
  is always sent — the backend reads it to detect a 2.4.0+ client.

### Tests
- 3 new: both consent flags on the wire (including a declined marketing
  consent with a confirmed age) and the ViewModel forwarding the checkbox
  states verbatim.

## [2.3.3] - 2026-08-05

Load-experience defects found testing the SDK inside a real publisher app
(ports the Flutter/iOS 2.3.3 work).

### Fixed
- **The drawer no longer sits on a spinner for seconds.** It auto-opens ahead
  of its sequential network calls (`registerDevice` → `getActiveGiveaway` →
  claim). When the device already holds a giveaway config and a persisted
  streak, the real dashboard now paints IMMEDIATELY from that cache —
  synchronously with the Activity's `setContent`, before any request resolves
  — and the fresh response reconciles silently in place, the same no-replay
  reconcile the celebration staging already used. A celebration staged AFTER
  the cache render still fires exactly once: the come-back bar now accepts a
  late-arriving toast (one-shot guarded, so it can never play twice) instead
  of missing it. The email-capture gate is unchanged: an unconsented user
  never sees a cached dashboard. A local streak-engine failure after a
  successful cache render leaves the live dashboard up rather than replacing
  it with an error screen.
- **Cold start shows a skeleton, not a bare spinner.** With nothing cached to
  paint, the loading view is now a pulsing block-out of the real layout (grab
  handle, header, prize card, three streak tiles, come-back bar, CTA pill) in
  the drawer's own gunmetal, on one shared pulse so it reads as a single
  surface breathing — replacing the centered `CircularProgressIndicator` and
  "Loading…".
- **The prize image arrives with the card instead of popping in after it.**
  The publisher's `prizeImageUrl` and `branding.logoUrl` are now decoded into
  the SDK's image cache as soon as it learns the giveaway config — at
  registration, on every giveaway refresh, and once more when the experience
  root mounts, mirroring the bundled-GIF prewarm — so the card normally paints
  its art on its first frame. Warmed URLs are tracked so repeat refreshes are
  free, and a failed URL is dropped so the next refresh retries it. A cold URL
  fades in over ~200ms against the card's deep-charcoal placeholder rather
  than flashing, and a broken one falls back to the bundled cash hero.
- **Email consent cache is refreshed on submit.** A successful email submit
  now marks the SDK-level consent flag immediately rather than waiting for the
  next `getActiveGiveaway` to echo it back, so the unregistered-impression cap
  can never burn an auto-open on a user who just registered.

### Tests
- 15 new: the cache-render-vs-skeleton decision (including the email-gate
  bail-out, the silent reconcile, and the never-stomp-fresher-truth guard) and
  the image warmer (warm once, no-op on repeat, retry after failure).

## [2.3.0] - 2026-08-04

### Added
- **Winner prize-claim flow (Joe's stepped Figma design)** — when the backend marks the user as the drawn winner (`prizeClaim.status == "pending"` on `getActiveGiveaway`), the drawer opens on the winner splash instead of the dashboard: CONGRATULATIONS! + prize strip → the stepped form over the gold-sparkle backdrop — STEP 1 OF 4 "TELL US ABOUT YOURSELF" (names, the LOCKED masked winning email from `prizeClaim.maskedEmail` with a generic fallback, optional phone) → STEP 2 "WHERE SHOULD WE SEND YOUR PRIZE?" (US address, 50-state dropdown, Country locked to United States) → STEP 3 "SHOW OFF YOUR WIN!" (optional photo via the system photo picker — both UPLOAD PHOTO and TAKE PHOTO open it; the SDK adds no camera permission) → STEP 4 "PLEASE SHARE A LITTLE" (optional story + the Share on Social Media glyph row opening the system share sheet) → review "ALMOST DONE!" with the three consent checkboxes PRE-CHECKED (defaults true per the Aug 2026 CTO decision; unticking any disables SUBMIT) → `submitPrizeClaim` (now including `story`) → confirmation with the gold OFFICIAL WINNER card (trophy breaking the top border, serif name, "MONTH, YYYY • claimNumber") and RETURN TO APP. Progress dots + "STEP N OF 4", back chevron from step 2, one-direction horizontal slide between steps. Appears automatically; no integration work. The daily auto-claim still fires silently while the flow is up, and an already-submitted claim shows the normal dashboard. Full parity with iOS/web 2.3.0's stepped flow.

### Changed
- **First-frame celebration beat, Day 1 AND Day 2+ (unified)** — on a claim-day open the dashboard mounts with a grant already staged, so the celebration is the first visible frame. Day 2+ stages a PREDICTED grant from the pre-claim status (ladder math mirrors the backend) while the real claim runs in the background and reconciles totals/streak silently in place (no second celebration; failures settle back to server truth quietly). Day 1's "You're in!" welcome modal is GONE (CTO decision): after email submit the claim is awaited while the capture spinner is still up, and the dashboard mounts celebrating from the REAL grant — count-up 0 → N with burst, Day-1 tile explosion + check + falling confetti, toast-first bar headlined "YOU'RE IN!" (Day 2+ keeps "YOU'RE ON A ROLL!"; the subline is unchanged), GOT IT closes. The 2.2.0 "CLAIM N ENTRIES" tap is gone — nothing to press, the pill reads GOT IT throughout.
- **Toast-first come-back bar, new copy** — on celebration opens the bar's first visible state is the "YOU'RE ON A ROLL! / Your {N} entries have been added automatically." toast; it holds ~2.5s, then slides once to the resting come-back pitch. Non-celebration opens rest on the pitch; a late-arriving grant still slides the toast in and back.
- **Reveal-beat tile: confetti-burst explosion + restored check/confetti** — the active day tile keeps the drawn draw-on checkmark, falling-confetti field, and pulse glow, now topped by a one-shot confetti-burst GIF explosion that overflows the tile (the big-check tile-burst GIF was rejected and removed). The burst fires only on the reveal, never on a same-day reopen.
- **Count-up total with burst** — Total Entries counts up (ease-out) and pops a confetti burst as it lands.
- **Prize card — the Delta A/B visuals** — dark and full-bleed: the prize image fills the whole card, the streak/total-entries stats sit in a solid black strip inside the top edge, and the headline overlays the bottom over a black→transparent scrim, in two layouts (A: right-aligned "WIN $1,000 / CASH PRIZE" for cash; B: centered "Win a {Prize}" + accent value line otherwise). The capture screen's white prize strip is unchanged.

## [2.2.0] - 2026-08-04
### Changed
- **Day 2+ reveal flow** — the auto-claim still fires silently the moment the drawer opens, but returning users no longer get the celebration modal. The dashboard opens pinned to yesterday's numbers (streak N-1, pre-claim total, today's tile glowing with a flame and no checkmark) behind a "CLAIM N ENTRIES" button; tapping it is the celebration — the tile checks off with confetti, the streak label and total spring forward, and the button becomes GOT IT. Mirrors iOS `e7fae27`.
- Day 1 keeps the "You're in!" celebration modal as its reveal, and its GOT IT now dismisses the whole experience (previously it settled on the dashboard)
- Email-capture CTA renamed: "GET MY N ENTRIES" → "CLAIM MY N ENTRIES"

### Added
- New `Ready` streak-tile state (radial glow like active, white flame icon, no checkmark, no confetti) used pre-reveal

## [2.1.0] - 2026-08-04
### Removed (BREAKING)
- Manual launch API removed — `WINR.present(...)` and `WINR.isServiceAvailable()` are no longer public. The experience is exclusively auto-opened by the SDK (once per calendar day, after `configure()`); publishers cannot launch it manually.

### Fixed
- JitPack build: declare `maven-publish` via `id("maven-publish")` and run `:winrsdk:publishToMavenLocal` as an explicit `install` step in `jitpack.yml`, so JitPack no longer injects a duplicate `maven-publish` plugin (the 2.0.1 build failure).

## [2.0.1] - 2026-08-04
### Fixed
- Ship the Gradle wrapper + JitPack build config so `com.github.AVAFLI:winr_android_sdk` resolves from JitPack.

## [2.0.0] - 2026-08-03

### Added
- **V2 experience** — full port of the iOS V2 design (WINR-High-V2 Figma): gunmetal bottom drawer over the host app (dim backdrop, rounded top corners, spring slide-up), bundled Inter/Oswald fonts, prize card with cash lockup / prize headline, horizontally scrolling streak rail with accelerator milestone tiles, come-back bar, celebration modal (looping confetti, animated checkmark), and how-it-works screen — built with Jetpack Compose
- **Auto-open** — the experience presents itself on the first app-open of each calendar day (after registration and on activity resumes), always on; respects the server kill switch (`sdkConfig.experience.autoOpenEnabled`), the unregistered impression cap (default 3), and RTD opt-out
- **Auto-claim** — daily entries are claimed automatically when the experience opens; a celebration modal confirms the grant
- **Winner announcements** — "WE HAVE A WINNER!" banner and winner modal, driven by the giveaway's `latestWinner`
- **Visit mode** — `streakMode: "visit"` giveaways use a never-resetting streak with visit-based copy, for low-frequency apps
- **Ladder accelerators** — streak ladder math mirrors the backend exactly, including milestone accelerators beyond the explicit ladder
- **RTD opt-out** — new `WINR.optOut()` tombstones the person on the backend and permanently silences the experience on the device

### Changed
- Branding is server-driven and limited to logo, prize image, and primary color
- `WINR.present` is now optional — the default integration is `configure()` only

### Removed (BREAKING)
- Rewarded-video/bonus entry flow (`WINROptions.rewardedVideoProvider`, provider interface, bonus claim UI)
- The `autoPresent` option — auto-open is always on (server kill switch replaces it)
- V1 server-driven copy/media theming

## [1.0.0]

- Initial release: daily entry sweepstakes, streak system, email capture with age gate, rewarded video provider interface, FCM push reminders, server-driven SDK config, GDPR deletion, certificate pinning, analytics adapter system
