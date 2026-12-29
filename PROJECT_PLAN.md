# MustWake — Product, Market & Engineering Plan

**Status:** Active planning baseline  
**Last updated:** 2026-12-28  
**Repository:** https://github.com/mandeep811226-ship-it/Mustwakealarm  
**Working branch:** `main`

> This is the single source of truth for product decisions, market evidence, implementation order, release gates, and the running work log. Update it as decisions change; do not silently skip steps.

---

## 1. Product direction

**MustWake** is an Android alarm clock for people who struggle to wake up, built around reliable alarms, wake-up missions, and a persistent confirmation that the user stayed awake.

**Positioning:** *A mission-based alarm clock that helps heavy sleepers get out of bed and stay awake.*

### Product principles

1. Reliability before feature count. A missed alarm destroys trust.
2. Keep the essential alarm experience free and useful.
3. Charge for advanced capability, customization, and deeper routines—not for basic reliability or safety.
4. Offline-first and privacy-first. No account or cloud dependency for the core alarm.
5. Be honest about Android limits. Never promise alarms survive force-stop, device power-off, or every OEM restriction.
6. Build in a linear, testable sequence. Each phase must meet its exit criteria before the next phase expands scope.

## 2. Monetization decision

### Free tier — permanent

The free tier must be genuinely usable, not a crippled trial:

- Create and manage ordinary alarms.
- Repeat schedules, labels, standard alarm sounds and vibration.
- Reliable scheduling, ringing, reboot/time-change recovery, and permission status.
- Basic math/quiz mission options with sensible limits.
- Both **Light Mode and Dark Mode**, including System Default.
- Basic wake-up history and essential accessibility options.

**Non-negotiable:** alarm scheduling, alarm delivery, basic dismissal, critical reliability fixes, and emergency/accessibility paths are never paywalled. Do not put ads on the ringing screen.

### MustWake Basic — ₹50/month

Candidate benefits above the Free core:

- More alarms and flexible repeat/label/sound controls.
- Standard math and quiz mission configuration with more difficulty and question-count options.
- Basic wake-up history and routine presets.
- Basic customization and sound selection.

### MustWake Advanced — ₹100/month

Includes Basic, plus:

- Advanced mission library and mission combinations/sequences.
- QR/barcode and NFC wake-up missions, advanced photo missions, and advanced movement challenges.
- Persistent wake-up verification / configurable follow-up checks.
- Advanced anti-snooze controls and configurable challenge difficulty.
- Multiple wake-up profiles, advanced routines, and bedtime routines.
- Detailed analytics, trends, and advanced personalization.
- Premium sound packs (both Light and Dark themes remain free).

These are initial packaging hypotheses. Final feature allocation is subject to implementation cost, Play policy, user testing, and conversion data. Never promise a premium capability until it works reliably across supported devices.

### Initial India price hypotheses — validate, do not hard-code yet

- **Two monthly subscription levels** are the current pricing hypothesis:
- **MustWake Basic: ₹50/month** — expanded everyday alarm and basic mission experience.
- **MustWake Advanced: ₹100/month** — all Basic benefits plus advanced mission types, mission combinations, wake verification, advanced controls and analytics.
- Keep a limited but genuinely useful Free core for ordinary alarms, reliability, essential dismissal and both themes. Do not confuse Free with the paid Basic tier.
- Annual billing may be tested later, but no one-time/lifetime purchase is currently planned.
- Use Google Play Billing; entitlement checks must be secure and restore purchases correctly. Do not implement a home-grown payment flow.

**Pricing rule:** test willingness to pay with a small beta cohort. Track trial-to-paid conversion, refunds, churn, and support cost. Do not infer demand merely because a competitor charges.

## 3. Market research and competitive position

### Target segments

1. Students preparing for competitive exams and early classes.
2. Working professionals and people with fixed morning commitments.
3. Heavy sleepers and habitual snoozers.
4. People who want a structured morning routine without a complex sleep-tracking product.

### Competitor snapshot (research checked 2026-12-28)

| Competitor | Observed market signal | Product lessons |
|---|---|---|
| Alarmy | Google Play India listing shows 5Cr+ downloads, 4.7 rating and 22.3L reviews in the current listing snapshot. It advertises math, photo/barcode, shake/squat and powerful alarm missions. | Strong demand validation; do not copy its entire feature set. Differentiate on reliability, simple free basics, persistent wake verification and transparent pricing. |
| Alarmy Pro | Official help pages describe paid premium missions, multiple missions, walking/squat missions, wake-up checks, and other power-up features. | Advanced mission chains and follow-up checks are reasonable paid candidates. |
| Sleep as Android | Established sleep tracking, smart wake, wearable and sleep-analysis positioning (previous market audit). | Avoid competing on sleep-stage accuracy until we have validated sensor data and a real reason to collect it. |
| I Can't Wake Up! | Established task-based alarm competitor with multiple cognitive and physical challenge types (previous market audit). | Mission variety is not enough on its own; execution reliability and UX matter. |

### Market evidence and sources

- Alarmy India Google Play listing: https://play.google.com/store/apps/details?id=droom.sleepIfUCan&hl=en-IN
- Alarmy Pro subscription explanation: https://alarmy-android.zendesk.com/hc/en-us/articles/900000291503--Management-What-is-Alarmy-Pro-or-subscription
- Alarmy Premium feature explanation: https://alarmy-android.zendesk.com/hc/en-us/articles/900001614846-Let-me-introduce-to-you-Alarmy-Premium-features
- Sleep as Android Google Play listing: https://play.google.com/store/apps/details?id=com.urbandroid.sleep
- I Can't Wake Up! Google Play listing: https://play.google.com/store/apps/details?id=com.kog.alarmclock

### Positioning opportunity

Do not position MustWake as “Alarmy but cheaper.” Position it around **Proof of Wakefulness**:

1. Alarm rings reliably.
2. User completes a mission.
3. User optionally moves away from bed using a registered QR/NFC target.
4. MustWake checks again after a configured interval.
5. The user can review wake-up consistency and mission completion.

The follow-up verification is the product's strongest candidate differentiator, provided it is persisted and recoverable after process death.

### Go-to-market

- Initial market: India; English and Hindi support should be planned from the start.
- ASO hypothesis: **MustWake: Alarm for Heavy Sleepers**.
- Search themes: heavy sleeper alarm, mission alarm, math alarm, QR alarm, anti-snooze alarm, wake-up routine.
- Short-form creative: QR mission away from bed, quick math challenge, follow-up wake check, and a seven-day consistency challenge.
- Channels: YouTube Shorts, Instagram Reels, student/productivity communities, Android communities, and small creator reviews.
- Do not buy fake reviews or make unverified “never miss an alarm” claims.

### Market validation checklist

- [ ] Interview at least 15 target users across students, workers, and heavy sleepers.
- [ ] Review at least 100 recent competitor reviews and categorize complaints.
- [ ] Test willingness to pay at ₹50/month and ₹100/month; annual billing may be explored later, but no lifetime offer is planned.
- [ ] Test free-tier usefulness with users who never subscribe.
- [ ] Measure onboarding completion, alarm creation, successful ring, mission completion, wake-check completion, D1/D7 retention, paid conversion, refunds and churn.
- [ ] Revisit positioning after closed beta; do not assume the first hypothesis is correct.

## 4. Product experience and design system

### Two complete visual themes

MustWake will ship both themes:

- **Dark Mode:** OLED-friendly near-black background, charcoal surfaces, warm coral/amber primary accents, mint success states, high-contrast text.
- **Light Mode:** warm off-white background, white surfaces, dark charcoal text, restrained coral/amber accents, accessible contrast.
- **System Default:** follows Android's system theme.
- Theme selection is free. Do not put Light Mode or Dark Mode behind Plus.

The two modes must be designed as one design system, not two unrelated screens. Use semantic color tokens (background, surface, text, accent, warning, success, divider) so every screen adapts consistently.

### Main screens

1. Home: current time, next alarm, countdown, reliability/permission status, upcoming alarms, quick create.
2. Alarm editor: progressive sections for time, repeat, mission, sound, and advanced settings.
3. Mission library: task description, difficulty, expected duration, preview, and accessibility alternative.
4. Ringing: large readable clock, label, mission progress, clear instructions, no ads.
5. Statistics: successful wake-ups, missed alarms, mission time, snooze frequency, weekly consistency.
6. Settings: theme, permissions, sound, accessibility, backup/export, privacy, and Plus management.

### UX/accessibility requirements

- Large text and touch targets; screen-reader labels; reduced motion.
- Mobility-friendly alternatives to movement challenges.
- Never make camera, motion sensor, NFC or QR permissions mandatory for ordinary alarms.
- Avoid dark patterns and confusing paywalls. Clearly mark paid features before users configure them.

## 5. Current repository baseline

The existing application is native Android Kotlin with Jetpack Compose/Material 3, Room, AlarmManager, foreground service/receivers, and Media3 audio.

Current inspected configuration (main branch snapshot inspected 2026-12-28):
- `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`.
- Android Gradle Plugin 8.9.1; Kotlin 2.0.21; KSP 2.0.21-1.0.28; CI uses Gradle 8.11.1 through `gradle/actions/setup-gradle@v4`.
- Room 2.6.1; Compose BOM 2024.12.01; AndroidX Core 1.15.0; Media3 1.5.1.
- Manifest uses `SCHEDULE_EXACT_ALARM`; `USE_EXACT_ALARM`, overlay, and battery-optimization-exemption permissions have been removed.
- Unit tests now exist for deterministic alarm scheduling. CI runs unit tests, Android lint, and a debug APK build, and uploads lint/APK artifacts.
- A committed Gradle Wrapper is still absent; CI currently invokes the pinned Gradle runtime directly.
- Android instrumentation tests exist for Room migration and occurrence/diagnostic storage; execution remains subject to CI/emulator verification.
- Room is currently schema version 5 with exported schemas, migrations through 4→5, persistent alarm occurrences, mission progress fields, per-alarm verification settings, and a durable diagnostic event table.
- The current main branch has one app module with activity, data, service, UI screens/components, theme, and resources.

### Production blockers / risks to resolve

1. Migrate to Android 16 API 36 and validate behaviour changes. Google Play's stated deadline for new apps and updates is 31 August 2026.
2. Choose the correct exact-alarm permission for the app's Play eligibility. Do not declare both exact-alarm permissions. Handle revoked/unavailable access visibly and recover when access is granted.
3. Check full-screen-intent eligibility on Android 14+ and provide a strong notification fallback. Overlay permission is not a substitute for full-screen intent access.
4. Avoid relying on direct background Activity launches from alarm receivers/services.
5. Persist each alarm occurrence and follow-up verification state in Room; an Activity/Compose countdown is not durable enough.
6. Separate preview execution from real alarm scheduling; preview must never create a real future alarm.
7. Remove unnecessary broad media permissions if the Storage Access Framework picker is sufficient. Do not require overlay or battery exemption for basic use.
8. Reconcile alarms on reboot, app update, time change, timezone change, and exact-alarm permission change. Make reconciliation idempotent.
9. Handle missing/revoked custom audio URI access with a safe default sound.
10. Remove aggressive system-volume polling; do not claim a true volume lock or leave user volume altered.
11. Export Room schemas and write migration tests.
12. Add automated tests, lint, CI release validation, and real-device testing.

### Architecture direction

Move toward clear layers without a risky all-at-once rewrite:

- `data/database`: Room entities, DAOs, migrations.
- `data/repository`: persistence implementations.
- `domain/model` and `domain/usecase`: alarm and occurrence rules.
- `platform/alarm`: AlarmManager scheduling, receivers, reconciliation.
- `platform/audio`: audio playback and audio focus.
- `platform/notification`: alarm notification and full-screen-intent handling.
- `feature/home`, `alarm-editor`, `ringing`, `missions`, `analytics`, `settings`.
- `core/design-system`: semantic theme tokens and reusable Compose components.

Core services/components: AlarmRepository, AlarmScheduler, ScheduleReconciler, AlarmExecutionCoordinator, AlarmReceiver, AlarmRingingService, AudioController, MissionEngine, WakeVerificationManager, PermissionManager, AlarmEventLogger.

Persist an individual **AlarmOccurrence** with a stable execution ID and state transitions. Prevent duplicate rings and make recovery idempotent.

## 6. Linear implementation roadmap

Workstreams may proceed concurrently where files and dependencies are independent. Keep the roadmap ordered for dependencies, but do not idle one workstream while another waits for a build; integrate and validate continuously.

### MW-01 — Project plan and baseline / branch discipline

**Goal:** establish the single source of truth and keep implementation on `main`.

- [x] Create `PROJECT_PLAN.md` with product, market, pricing, design, architecture, roadmap and work log.
- [x] Begin implementation directly on `main` (no PR gate for this work).
- [x] Capture complete current source tree and static build configuration.
- [ ] Run and record a clean build/test baseline (not executable through the connected GitHub file interface; must be verified in Actions or a local Android build environment).
- [x] Confirm the plan against repository reality before implementation.

**Exit:** plan committed; current baseline reproducible; no unverified claims about build status.

### MW-02 — Android 16 and build foundation

- [x] Set `compileSdk = 36` and `targetSdk = 36`.
- [x] Upgrade Android Gradle Plugin to 8.9.1, Kotlin to 2.0.21, KSP to 2.0.21-1.0.28, and Gradle CI runtime to 8.11.1.
- [x] Align Compose compiler with the Kotlin Compose plugin and update Compose/AndroidX/Media3 dependencies.
- [x] Add unit-test and lint CI steps alongside the debug build.
- [ ] Commit a Gradle Wrapper and confirm the new toolchain with a successful CI run.
- [ ] Resolve any dependency/compiler issues revealed by CI.

**Exit:** debug and release variants compile; CI is reproducible; Android 16 compatibility issues are documented.

### MW-03 — Alarm permission and delivery reliability

- [x] Select `SCHEDULE_EXACT_ALARM` as the current user-granted exact-alarm strategy; `USE_EXACT_ALARM` has been removed pending a separate Play eligibility review.
- [x] Add exact-alarm access checks to onboarding and make the scheduler report when access is unavailable; deeper runtime recovery validation remains open.
- [x] Check full-screen-intent access on Android 14+ and avoid launching the ringing Activity when access is unavailable.
- [x] Add a notification content-intent fallback so the user can open the ringing screen when full-screen access is unavailable.
- [x] Remove overlay and battery-exemption permissions from the manifest and essential onboarding.
- [x] Static audit of PendingIntent identity, immutability, explicit component targeting and receiver/service export state; runtime OEM/Android-version delivery validation remains open.

**Exit:** alarm delivery and permission state are visible, testable, and fail safely.

### MW-04 — Scheduling recovery and event logging

- [x] Reconcile enabled alarms after reboot, app replacement, manual time changes, timezone changes and exact-alarm permission changes.
- [ ] Complete idempotent reconciliation tests; a durable local diagnostic event logger is now implemented, but reconciliation test coverage is still open.
- [ ] Complete event coverage for all lifecycle outcomes (scheduled, fired, dismissed, missed, follow-up triggered, permission failure); current logger records scheduling, delivery, service start/stop, recovery, verification transitions and exact-alarm permission failures.
- [ ] Use elapsed realtime for relative snooze timers where appropriate.
- [ ] Test DST, timezone changes, clock edits, duplicates and reboot recovery.

**Exit:** scheduled alarms recover deterministically without duplicate occurrences.

### MW-05 — Durable ringing and wake verification

- [x] Add persistent AlarmOccurrence state and execution IDs.
- [x] Persist mission progress and follow-up verification state (Room mission snapshots plus persisted per-alarm verification session/deadline; full reboot/process recovery validation remains open).
- [x] Schedule follow-up checks independently of the current Activity lifecycle.
- [ ] Verify recovery after process death, Activity recreation, and reboot on instrumentation and real devices.
- [x] Move alarm preview to transient storage with a reserved negative ID; it no longer writes to Room or schedules an AlarmManager alarm. Runtime verification remains open.
- [ ] Add accessibility alternatives and safe dismissal paths.

**Exit:** no mission or follow-up state depends solely on Compose memory; preview cannot create a real alarm.

### MW-06 — Product UI, themes and architecture

- [x] Add semantic design tokens for Dark, Light and System Default.
- [x] Add persisted System/Light/Dark appearance selection on the Home screen and apply the saved selection to the ringing screen.
- [x] Audit semantic theme-token usage across Home, Editor, Ringing, Mission, Permission and Diagnostics screens; Light/Dark/System schemes and semantic aliases are in place. Visual contrast/accessibility validation remains open.
- [ ] Add ViewModels/repositories incrementally; keep scheduling logic out of composables.
- [ ] Improve onboarding and permission explanations.
- [ ] Complete accessibility semantics, large-font/screen-reader validation, localization foundations and responsive-layout checks.
- [ ] Make free vs Plus feature labels clear without blocking essential alarm use.

**Exit:** both themes are complete and consistent; core screens pass Compose UI and accessibility checks.

### MW-07 — Monetization, advanced missions and beta readiness

- [ ] Define free/Plus entitlement matrix and feature flags.
- [ ] Integrate Google Play Billing; verify purchase, restore, cancellation, grace period and expiry.
- [ ] Validate the agreed ₹50/month Basic and ₹100/month Advanced subscriptions with users; no lifetime or one-time purchase is planned.
- [ ] Add paid advanced missions in a staged order: mission combinations, QR/barcode, NFC, advanced photo/movement challenges, advanced wake verification.
- [ ] Add basic free stats and Plus analytics.
- [ ] Run internal and closed beta across Pixel, Samsung, Xiaomi/HyperOS, OnePlus, Motorola, Vivo, OPPO and Realme.
- [ ] Prepare privacy policy, Play Data Safety disclosures, store listing, support and staged rollout.

**Exit:** billing entitlements are correct; no core reliability feature is paywalled; critical device matrix passes; beta feedback is reviewed.

## 7. Test strategy and release gates

### Automated

- Alarm time calculation and repeat-day logic.
- Exact-alarm permission state and scheduling decisions.
- Duplicate broadcast/idempotency tests.
- Room migration and occurrence state tests.
- Recovery after process death and reboot.
- Preview isolation tests.
- Mission correctness, invalid inputs and question uniqueness.
- Billing entitlement and restore tests.
- Compose UI tests for Light/Dark/System themes.
- Lint, dependency checks and release build.

### Real-device matrix

Test Android 10–16 and representative Pixel, Samsung, Xiaomi/HyperOS, OnePlus/OxygenOS, Motorola, Vivo, OPPO and Realme devices.

Scenarios: screen off/locked, app backgrounded, process killed, reboot, battery saver, notification denied, full-screen intent denied, exact-alarm access denied/revoked, missing custom audio, timezone/DST/manual clock change, mission interrupted, duplicate broadcasts and follow-up recovery.

### Release gates

- No known critical alarm delivery bug.
- No duplicate rings in automated recovery tests.
- No preview-generated production alarm.
- No lost follow-up state after process death.
- No broken basic alarm path when premium entitlement is absent.
- Both themes pass contrast and UI checks.
- Billing restore/cancel/expiry tested.
- Privacy and Play declarations reviewed.

Targets such as 99.9% crash-free sessions are goals to measure, not claims to advertise before evidence exists.

## 8. Security, privacy and policy

- Offline-first; no account required for basic alarms.
- Least-privilege permissions and clear explanations.
- Explicit immutable PendingIntents; non-exported internal receivers.
- SAF for user-selected audio where possible; handle URI revocation.
- No sensitive alarm labels or user content in logs.
- Protected signing keys and CI secrets; never commit credentials.
- User-controlled backup/export and deletion.
- Publish accurate privacy policy and complete Play Data Safety declarations.
- Do not add analytics or cloud sync until their value and privacy cost are justified.

## 9. Risks and decisions log

| ID | Risk / decision | Response |
|---|---|---|
| R-01 | Exact alarm access may be denied or revoked | Select one permission strategy, explain status, recover and provide fallback. |
| R-02 | OEM background restrictions vary | Test real devices; avoid “guaranteed” claims. |
| R-03 | Subscription willingness to pay is unvalidated | Test ₹50/month Basic and ₹100/month Advanced with a beta cohort; no lifetime price is planned. |
| R-04 | Paywall can damage trust | Keep basic alarm, delivery, safety, and both themes free. |
| R-05 | Too many missions increase complexity | Ship advanced missions in measured stages after reliability. |
| R-06 | Sleep tracking distracts from core value | Defer until validated and justified by user demand. |

## 10. Running work log

Append a dated entry for every meaningful implementation, research update, test result, and decision. Record the exact files changed, commit/PR, test command and outcome. Never mark work complete without evidence.

### 2026-12-28
- Inspected the complete recursive main-branch tree and key Gradle, manifest, and CI files.
- Baseline findings: API 34; AGP 8.3.1; Kotlin 1.9.23; CI-generated Gradle 8.7 wrapper; no committed wrapper files; debug-only workflow; no unit/instrumentation test source trees.
- Build execution remains unverified: the connected GitHub interface allowed source inspection and commits but did not provide a repository runner or local Android SDK. Do not mark the build green until GitHub Actions or a local Android environment confirms it.
- Confirmed product direction: free basic alarm experience; advanced mission and routine capabilities are candidates for MustWake Plus.
- Confirmed Light Mode and Dark Mode are both included in the free product; System Default is also planned.
- Recorded ₹50/month Basic and ₹100/month Advanced as the two recurring subscription hypotheses; no lifetime purchase.
- Work is being committed directly to `main`, as requested; no PR workflow is being used.
- Added this plan as the linear delivery baseline.
- Market check: current Alarmy India listing shows large scale and advertises mission-based wake-up features; official Alarmy help documents a Pro subscription and premium mission set.
- MW-01 static repository baseline is captured; its build-verification gate remains open.
- MW-02 compatibility research: Android Developers lists AGP 8.9.1 as the minimum for API 36; the existing AGP 8.3.1 is too old. Upgrade AGP/Gradle/Kotlin/KSP/Compose as a tested compatibility set, not by changing only `compileSdk`.
- Next: establish the pinned wrapper and compatible build toolchain, then move `compileSdk`/`targetSdk` to 36 with a reproducible build. Do not claim MW-01 fully closed until the baseline build is run.

### 2026-12-28 — implementation continuation
- Expanded CI verification to include an Android emulator instrumentation job after unit/lint/debug verification. Added the Room compiler to the Android-test KSP configuration so the v1 fixture database can be generated and migrated in instrumentation tests. The emulator job has not completed yet; no migration pass is claimed.
- Durable mission state: added a versioned `MissionProgress` snapshot codec and Room fields for main and backup mission progress. Math missions persist the current generated expression, answer, index and typed input; quiz missions persist the selected question set and current index so a restart does not silently reshuffle the quiz. Ringing Activity loads the active occurrence snapshot and the UI writes progress back as the user interacts. Added Room 2→3 migration for a separate backup-progress column and an Android instrumentation migration test that creates a real v1 Room database, upgrades through v2/v3, checks existing alarm preservation, and exercises occurrence storage. Test execution is pending; do not claim process-death recovery verified until instrumentation CI/device execution passes.
- Parallel UI pass: added live completion indicators to math and quiz missions; clarified the alarm-time section in the editor; enlarged repeat-day touch targets to 48dp and exposed checkbox semantics. The broader editor/ringing/settings theme and responsive audit remains open.
- UI pass resumed in parallel with alarm-engine work: Home now refreshes notification/exact-alarm permission state whenever the Activity returns to the foreground and surfaces a tappable permission warning instead of leaving a stale status. Math keypad and quiz answer targets now expose button semantics and use at least 52dp height. These are targeted accessibility/usability fixes, not completion of the UI audit; the editor, settings, ringing layouts, responsive states, text scaling and both-theme visual QA remain open.
- Room-backed occurrence tracking: added `AlarmOccurrenceEntity` with a stable `(alarmId, scheduledAtMillis)` execution identity, persisted state, timestamps, reserved mission-progress/follow-up fields, and indexes. Bumped Room to schema version 2 with a non-destructive 1→2 migration that preserves existing alarms. AlarmScheduler now passes the scheduled timestamp to AlarmReceiver; the receiver claims the occurrence transactionally before starting the ringing service, ignores duplicate deliveries, records ringing/failure state, and bounds occurrence history to 30 days. Added JVM tests for stable identity across duplicate deliveries and distinct alarms/occurrences. Mission progress is not yet written into the reserved field; migration/DAO integration tests and latest CI are still required.
- Alarm scheduling edge-case hardening: malformed repeat-day values are filtered to valid Calendar weekdays; if none remain, the schedule safely follows one-time alarm semantics instead of potentially returning a past trigger. Added tests for an exact target-minute boundary, malformed repeat-day data, and a repeating alarm exactly at its scheduled minute. CI verification is pending.
- Permission onboarding polish: removed an inaccurate “100% reliability” claim, fixed the notification-permission action so Android 13+ opens the runtime prompt without also launching Settings, and corrected the permission-card numbering. These are UX corrections; they do not remove Android/OEM delivery limitations.
- Wake-verification isolation: changed persisted post-wake sessions from a single global slot to per-alarm keys, so a second alarm cannot overwrite the first alarm's waiting/confirmation/backup state. Added one-time migration of the previous preference layout and retained alarm-specific PendingIntent identities. This prevents state collisions but does not yet replace SharedPreferences with Room or persist mission question progress.
- Boot reconciliation failure-path hardening: each enabled alarm restoration now checks the scheduler result and logs per-alarm failures; wake-verification rescheduling and database reconciliation are guarded so one failure does not abort the remaining alarms, and the asynchronous broadcast result is always finished. Permission denial remains a logged condition rather than a guaranteed-delivery fallback; user-visible recovery and device testing are still open.
- AlarmReceiver failure-path hardening: moved `goAsync()` setup ahead of foreground-service dispatch, wrapped service startup and Room/rescheduling work in guarded error handling, and guaranteed WakeLock/pending-result cleanup. A failed service start no longer marks a one-time alarm as consumed; repeating-alarm reschedule failures are logged rather than ignored. This is defensive handling, not a user-visible fallback: if Android refuses the foreground-service start, the alarm may still fail to sound and needs device-level validation.
- Fixed the API 27 lock-screen theme attribute lint issue by moving ringing theme attributes into `values-v27`; preserved the remaining ringing window attributes in the qualified resource.
- Updated CI so the debug APK build and lint report upload still run when lint fails, allowing independent build diagnosis.
- Simplified permission onboarding to require only notifications and exact-alarm access; removed overlay and battery-exemption permissions from the manifest and onboarding.
- Added a visible optional Android 14+ full-screen alarm access explanation and settings entry. The ringing service now respects full-screen-intent access and supplies a notification tap fallback.
- Changed `AlarmScheduler.scheduleAlarm` to return whether scheduling succeeded, rather than silently hiding exact-alarm access denial.
- Applied the saved Light/Dark/System theme selection to the ringing Activity.
- Isolated alarm preview using transient preferences and a reserved negative ID. Preview no longer inserts or updates a Room alarm and no longer schedules a future AlarmManager trigger.
- Latest verification run at this entry: pending; no build result claimed. The previous completed run passed unit tests but failed lint (5 errors, 31 warnings); debug APK build was skipped in that run.

- Follow-up from run `52240945584`: unit tests and debug APK build both succeeded; lint failed with 3 instances of the same `RestrictedApi` issue around `ComponentActivity.dispatchKeyEvent` (not an Android SDK download/link failure). Replaced that override with paired `onKeyDown`/`onKeyUp` volume-key handling in commit `8d9c8cc`. The lint rerun is pending; the prior run reported 34 warnings which still need review after errors are cleared.

- Follow-up UX audit: removed the "Hide Waiting Screen" action from the post-wake delay screen. It previously called the normal alarm-dismiss path and allowed users to bypass the backup check entirely. The waiting stage now remains active until the confirmation prompt; durable recovery across process death is still outstanding and is not claimed complete.
- Follow-up code hygiene: removed API-26 version guards that were redundant because minSdk is 26, and made clock/countdown formatting use Locale.ROOT to avoid device-locale surprises. These edits are committed on main; their CI runs are queued/pending, so no verification claim is made yet.
- Durable wake-check continuation: added `WakeVerificationStore` using app-private SharedPreferences to persist the post-wake waiting/confirmation/backup phase and an absolute wall-clock deadline. RingingScreen now restores that phase for the same alarm ID and drives countdowns from the stored deadline, so Activity recreation does not restart the delay. This is a limited recovery improvement only: it does not independently deliver the follow-up if the app process is killed while the ringing Activity is gone, and it does not yet persist individual mission question progress. Room-backed AlarmOccurrence plus an independent follow-up AlarmManager receiver remain required before claiming full process-death/reboot recovery.

- Added an explicit `WakeVerificationReceiver` and AlarmManager deadline scheduling for post-wake verification. Waiting and confirmation deadlines are persisted synchronously; the receiver advances waiting → confirmation → backup and starts the backup foreground service even if the ringing Activity is no longer present. The UI uses the same synchronized due-transition operation to avoid independently claiming the same stage. BootReceiver now re-registers an outstanding wake-verification deadline after reboot. Exact-alarm scheduling falls back to an inexact idle-allowed alarm if exact access is unavailable. This is an implementation step, not a guarantee against force-stop, OEM restrictions, or all process lifecycle races; CI/device verification is pending.

- Backup-stage crash-window recovery: persisted BACKUP state is queryable through `pendingBackupAlarmId`; BootReceiver does not start media playback from a boot broadcast because modern Android restricts foreground-service starts there. MainActivity now re-dispatches a pending backup stage only after a user-visible launch and critical alarm permissions are present. This narrows the crash/reboot gap but does not guarantee recovery before the user opens the app. Device/CI verification remains pending.

- Extracted post-wake stage advancement into a pure transition function and added JVM tests for waiting→confirmation, confirmation→backup, and early/terminal no-op cases. This tests the deadline/state rules independently of Android AlarmManager; it does not replace instrumentation tests for receiver delivery, process death, or OEM behaviour. CI verification is pending.
- Home-screen UI pass: renamed the overview card to “Next alarm”, added enabled/total alarm counts and a “Your alarms” section header. Existing semantic Material color tokens remain in use so the overview adapts to Light and Dark themes. Commit: `cb8695187a5f8e9f69d21913a8bc04eb354c8b71`.
- Alarm-editor copy pass: renamed the audio/volume section and replaced misleading “Locked Alarm Volume” / “Anti-Cheat Lock” wording with a clear alarm-volume target and a qualified explanation of the volume guard. No volume-engine behaviour was changed. Commit: `457242f279eea26dd353340471a55ea98fcf9514`.
- CI for both UI commits has been queued separately; compile/lint/test results are not yet available. The broader visual audit, responsive layouts, and both-theme device QA remain open.
- Ringing/post-wake UI pass: replaced the ambiguous “LEAVE CHECK RUNNING” button label with “RETURN TO ALARMS”, clarified that the scheduled check remains active and can be reopened from its notification, and made the next-check countdown a dedicated card. This is a copy/layout change only; callback behaviour and background delivery are not newly verified by this UI edit. Commit: `e67a6a07cec49e36e5ef77d86d511b04f1083642`.
- Mission UI pass: math and quiz screens now use clearer question progress labels and short task instructions; the math answer placeholder is less ambiguous. Commits: `8cdab18e14bf64244a986b7ccfe1a03f2f05803e`, `4c60d469802425e26b1e24db9496125cfe5cd666`.
- Verification for these UI commits is pending; do not treat copy/layout improvements as evidence that mission persistence or post-wake delivery works across process death.
- Permission setup UI/copy pass: clarified that notification access supports visible ongoing/check notifications, exact-alarm access is core scheduling access, and full-screen intent is separate optional special access. Full-screen status is now shown on Android 14+ whether granted or not. Commit: `13c04ca79368ef2b718d5f35f81ce0117591d88c`.
- Permission UI still requires device QA at narrow widths and both themes; this pass does not alter permission policy or background execution behaviour.
- Notification re-entry reliability fix: `.AlarmRingingActivity` uses `singleInstance`, so tapping its notification while the Activity already exists can deliver a new Intent through `onNewIntent` rather than `onCreate`. Added `onNewIntent` handling to update the Intent and recreate the UI, allowing alarm ID and backup-stage arguments to be re-read and mission progress to reload from durable occurrence storage. Commit: `ac4b051d889ec60942a19503eff00a45f70bf9f1`. This fix is not yet device-verified; add/perform a notification re-entry test.
- Post-wake leave action: changed the verification screen callback from `finishAndRemoveTask()` to `finish()`. This closes only the ringing Activity and avoids removing the app task; the separately persisted WakeVerificationStore session and AlarmManager receiver are left untouched. Commit: `532a125de60082c9dde90d2549b7b2f784ee1c81`. Device-level background delivery and notification reopening remain unverified.
- CI reliability: pinned both Android CI jobs to `ubuntu-24.04` instead of floating `ubuntu-latest` after the instrumentation runner used Ubuntu 26.04 and failed to bring up `emulator-5554` before its 900-second timeout. This is an infrastructure mitigation, not proof that instrumentation passes. Commit: `f902314c2a1ce3f62b0449d53d1e778761b3f16d`.
- UI polish pass: improved typography line-height/letter spacing for clearer hierarchy; changed repeat-day selectors to unambiguous two-letter labels (Su/Mo/Tu/We/Th/Fr/Sa); stacked alarm mission and ringtone chips so long labels do not compete horizontally on narrow devices; added a destructive-action confirmation before deleting an alarm. These are presentation/interaction-safety changes only; alarm scheduling and mission logic are unchanged. Commits: `a0a6f030138d98afe258fef3533fd10ea82ddc64`, `b7a29024f60e220c659520fdf351c85a717c3917`, `dbfe7fca325ba9d231b4af8423fc8f39cf8afb7b`, `c421c3120e344e3f3329b127d29e755ac6c5222f`.
- Visual QA still needed on small-screen devices and in both Light and Dark themes. No claim of full UI completion until screenshots/device review and CI confirm the pass.
- Additional UI pass: clarified repeat-day helper text (one-time/every-day/custom days), reduced repeat-day selector footprint, renamed backup-check controls for clarity, and reworked permission cards into stacked responsive layouts so long explanations no longer compete with action buttons on narrow screens. No permission or alarm logic changed. Commits: `eeb0a080555d68c903b668d51b44d3cb09290079`, `113112ebddc84ba5a5ba39ff98dde59831c3e77c`.
- Real-device validation update (user-reported): post-wake confirmation and backup mission both worked in testing. Background verification is no longer the active workstream unless new failures are reported.
- UI pass: added a guided first-alarm empty state with a direct create action; refined ringing-screen clock/label sizing for smaller displays; tightened math/quiz mission header and question typography to reduce overflow risk. Commits: `0c79896bef6c94e77684ddc9079fe7c4435bda31`, `f33cbbe3104f9265518ee4822b1765a22dec58e3`, `ac664f964169323fa0dd1d248ab9ba776b87cbd2`, `8694e725c7083df78d5649cf4365c7655852075a`.
- UI pass: added contextual descriptions to the mission selector (Off/Math/Quiz), made mission and difficulty chips horizontally scrollable on narrow screens, and restructured the Home next-alarm summary into a vertical hierarchy to avoid status/countdown crowding. No alarm scheduling or mission behaviour changed. Commits: `206e00beed6e2794afd46c4aa7029df024e6ce38`, `84df10a5ac5dd21e6282e54b68fc5723c39816d6`.
- UI pass: alarm time card now displays a prominent live-formatted time above the Material time input with a short interaction hint; ringtone selection now explains tap-to-choose and play-to-preview. Presentation only; persisted time and audio selection logic unchanged. Commit: `940dad20f863a9eddcdb1ad13504c2ccd6da68d2`.

- UI pass: refined the alarm editor's mission-length controls with clearer grouping, disabled boundary buttons, and horizontally scrollable presets; made backup-check copy reflect its enabled/disabled state, widened its delay choices for readability, and clarified backup question controls; reorganized volume target display, added fade-in behaviour descriptions, and made vibration status explicit. These are UI-only changes; stored values and alarm behaviour are unchanged. Commit: `ad0f94a641fd44414d987f5a56418ea347c74bc2`. Build/lint and device visual verification are pending.

- UI pass: alarm cards now show a clear ACTIVE/PAUSED state beneath the time, keep disabled alarm text more legible, and allow repeat-day text to wrap instead of competing with the Preview action on narrow widths. Alarm toggling, preview callbacks, and scheduling logic are unchanged. Commit: `40a67c3ded0405dddc729106b9a0ce7a4e11d04e`. Build and device visual verification are pending.

- UI pass: tightened math and quiz mission header hierarchy so progress indicators remain compact on narrow screens; adjusted the ringing status pill so its guidance text can wrap within the available width rather than forcing horizontal overflow. Mission progression, audio controls, and alarm behaviour are unchanged. Commits: `def1a001332ee63dbd31ebaa05892d336b231b05`, `da5526bae62c30323ca430472adf69b4731a4e52`, `b3f59f3a3402372b5cb55d7d6a5c2ac90c87c749`. Build and device visual verification are pending.

- Backup deadline reliability fix: the 45-second confirmation deadline is now scheduled as an exact AlarmManager foreground-service PendingIntent directly to AlarmRingingService, avoiding the receiver-to-service background-start handoff. The service validates/claims the persisted due transition before starting backup audio. The Ringing Activity now only updates its visible mission state and does not race a second service start. Exact-alarm denial is logged and the critical confirmation deadline is no longer silently downgraded to an inexact alarm. Requires real-device verification with the app backgrounded and screen locked; not yet confirmed fixed.

- Configurable repeated wake verification implementation: added per-alarm mode (Persistent or Limited), Limited backup-round cap (1–10), interval between completed backup missions (1/3/5/10/15/20 minutes), and confirmation window (15/30/45/60/90 seconds). New alarms default to Persistent, 4 rounds as the Limited cap, 5-minute repeat interval, and 45-second confirmation window. Room 3→4 migration preserves existing alarms' previous one-backup-check behaviour by setting them to Limited/1 round. Completing a backup mission now schedules another verification cycle in Persistent mode or until the configured Limited cap is reached; only the explicit I'M AWAKE action clears a Persistent session. The confirmation Activity now observes the service-owned exact deadline transition rather than racing it. Added migration assertions and a configurable-window transition test. Commits: `8ca82c4`, `0938e95`, `032ecd6`, `1d51d1a`, `447ce68`, `69c875d`, `5152904`, `e6e10c2`, `4be76c0`. Build and real-device repeated-cycle testing are pending; do not claim verified.
- Limited-mode editor copy clarified: the configured limit counts completed backup missions, not notification prompts. Commit: `0c6f76f`.

- Lifecycle safety pass: deleting an alarm or disabling it now clears any active post-wake verification session and cancels its pending exact alarms/ongoing notification, preventing orphaned backup checks after the user explicitly removes or disables that alarm. Commit: `af17fbf`. Runtime and device validation remain pending.

- MW-04 diagnostic logging implementation: added Room schema v5 diagnostic_events table with timestamp/level/category/event/details plus optional alarm and occurrence identifiers; added local in-app Diagnostic log screen reachable from Home; added share/export for the last four days. Retention is capped at 25,000 events and seven days, whichever limit is reached first. Logs remain local until the user explicitly shares them. Wired events for alarm scheduling, exact-alarm permission failures, receiver delivery/service startup failures, boot/time-change reconciliation, wake-verification transitions and backup-round completion, plus alarm service stop. Added instrumentation coverage for diagnostic table migration and readback. Commits: `604ed06`, `9333242`, `5da7990`, `d68c44f`, `c31556c`, `1a2a4ae`, `025552d`, `75e1d2c`, `4c0ec71`, `fbb9a23`, `f036913`, `35a5307`. CI and on-device verification pending; event coverage is not yet complete for every dismissed/missed path.

- Continued MW-04/MW-05 reliability work: deadline-triggered backup service now starts ringing only when that invocation successfully claims the CONFIRM→BACKUP transition, preventing duplicate deadline deliveries from restarting an active backup ring. Wake-check scheduling now logs exact-alarm denial, inexact WAITING fallback, fallback failure and general scheduling errors; notifications display the configured confirmation window and approximate next-check delay. Added alarm-dismissal and receiver-processing failure events, plus a service coroutine exception handler. Commits: `8535b0e`, `5e6bccc`, `59277e7`, `8243b23`, `3836ba6`.
- MW-03 permission hygiene: removed broad READ_EXTERNAL_STORAGE and READ_MEDIA_AUDIO permissions because custom audio selection uses ACTION_OPEN_DOCUMENT with persistable URI permission. Static audit confirmed explicit immutable PendingIntents and non-exported internal receivers/services. Commit: `ca63c1d`.
- CI diagnostics: unit-test, lint, debug-build and emulator-instrumentation output are now captured as downloadable build-diagnostics artifacts, and instrumentation is configured to run even if earlier verification fails. CI remains a final verification gate, not a reason to pause implementation. Commits: `d3f00b6`, `3ca6ca6`, `96c2f85`.

- MW-04 missed-delivery handling: if Android rejects the foreground ringing-service start after an alarm broadcast, the occurrence is recorded as missed; one-time alarms are disabled rather than silently replayed, while repeating alarms are rescheduled so a single service-start failure does not erase future days' alarms. Commit: `39b0026`. Needs emulator/device exercise for the failure path.

- MW-04/MW-05 policy testability: extracted the post-backup-round decision into a pure policy so Limited cap enforcement and Persistent continuation can be unit-tested without Android services. Added tests for stopping exactly at the Limited cap, scheduling below the cap, Persistent continuation beyond the cap, and clamping invalid settings. Commits: `d2a0aa5`, `dcad321`, `5336df9`.
- Recovery diagnostics: every BootReceiver reconciliation now emits a completion event from `finally`, including failure paths; wake-verification restore failures are separately recorded instead of being silently logged only to Logcat. Commit: `0f18076`.

- MW-05 lifecycle hardening: MainActivity now refreshes alarm permission state on resume from Android Settings and retries recovery of a persisted pending backup session when core permissions become available; recovery launch failures are written to diagnostics. Backup service starts are idempotent while the same backup is already ringing. Stale deadline deliveries no longer stop an already-running main or backup alarm service. Commits: `1765cb1`, `9659a64`, `6e05aa6`, `5533581`.

- Diagnostics export hardening: multi-day export now uses a bounded SQL query (maximum 25,000 rows) instead of loading every matching event before truncation. Export remains chronological and now includes a versioned format header plus app version, Android SDK/release, device manufacturer/model and timezone metadata to make reports actionable across devices. Updated the migration instrumentation test for the bounded query. Commits: `04a1592`, `4e32134`, `c4d6584`, `af99483`.

- MW-04 scheduler regression coverage: added deterministic repeated-reconciliation output coverage (same alarm + same wall clock yields the same occurrence time) and a daylight-saving spring-forward gap test (02:30 normalizes to the first valid local time, 03:30, in America/New_York). Added explicit `alarm_fired` and next-repeat-scheduling failure diagnostics. Commits: `260d8da`, `6562a86`.

- MW-04 terminal occurrence safety: any exception after an alarm occurrence is claimed now triggers a best-effort transition to `MISSED` and records the failure, instead of leaving the occurrence indefinitely in `STARTING`. If the database itself is unavailable, that secondary write failure is separately logged. Commit: `6cead5e`.

- MW-05 recovery gate correction: due backup-session recovery on a user-visible app launch no longer depends on notification permission being granted. Notification denial can hide the foreground-service notification, but should not by itself prevent recovery of the already-due backup audio/mission. The recovery attempt and failures remain logged. Commit: `5a4e47d`. This does not remove Android foreground-service start restrictions or OEM-specific limits.

- MW-04 occurrence classification correction: receiver processing now distinguishes a failed service dispatch from a later bookkeeping/rescheduling exception. It marks an occurrence `MISSED` only when the foreground ringing service was not dispatched; if dispatch already succeeded, it preserves the ringing occurrence and records `post_dispatch_processing_failed` instead of falsely classifying an active alarm as missed. Commit: `14cea5e`.
- MW-05 service lifecycle hardening: AlarmRingingService now rejects a sticky restart with a null Intent and records the event. A null restart cannot safely reconstruct the alarm ID or whether main/backup audio should resume, so the service stops rather than remaining as an idle foreground service. Commit: `a4d4ba4`.

- MW-05 Activity observer lifecycle: the confirmation-screen observer previously polled indefinitely until the persisted stage became `BACKUP`. If the user explicitly confirmed wakefulness from another notification/Activity path and the session was cleared, that observer could remain alive forever. It now exits when the session disappears and only enters backup UI when the persisted stage actually becomes `BACKUP`. Commit: `7422223`.


---

## 10. Spiritual Practice Engine — canonical roadmap (2026-12-29)

**Status:** Approved for implementation by the user. Implement sequentially without waiting for per-stage approval. Defer the consolidated test/QA pass until all implementation stages are complete, but do not claim runtime correctness before that pass. Keep all work aligned to this section; no unrelated feature scope.

### Product contract

- Build a reusable **Spiritual Practice Engine**, not a Waheguru-only feature.
- Built-in practices may include Waheguru Simran, Mool Mantar, Satnam Waheguru, and future curated practices.
- Users can create, save, edit, duplicate, and safely delete their own practices, then assign one to an alarm.
- Each alarm selects exactly one wake method: existing Wake-up Mission OR one Spiritual Practice. Never require both in one wake sequence.
- Shared session, progress, and audio infrastructure; practice-specific text, language, counting semantics, and recognition profiles.
- Support count targets, duration targets, or both; manual counting; hide/show count without resetting progress.
- Voice counting is available only when an appropriate recognition profile has been validated. Entering mantra text does not automatically create a reliable speech recognizer.
- Offline-first recognition; do not persist raw microphone recordings by default.
- Audio: off, bundled instrumental/ambience, or user-selected local file; optional own-voice counting with background playback, echo/noise handling, Bluetooth automatic routing and phone-speaker fallback.
- Practice completion is not wake confirmation. Require explicit I'M AWAKE before entering the existing post-wake verification flow. Preserve current verification semantics and existing alarm, mission, and uninstall-protection behavior.

### No-detection alarm re-ring policy

- Default no-valid-detection timeout: **15 seconds**; offer 10/15/20-second presets (or equivalent bounded configuration).
- Measure the interval from the last valid detected repetition/phrase, not from session start.
- If no valid practice utterance is detected for the configured interval, resume/retrigger the alarm sound while keeping the same practice session active.
- When valid practice is detected again, silence the alarm and continue the same session.
- Never reset, decrement, or discard accepted repetition progress when the alarm re-rings.
- Persist the last-valid-detection timestamp and timeout state so process death/recovery does not create duplicate alarm playback or silently reset the interval.
- Manual-count and duration-only practices must have an explicit policy: the no-detection re-ring applies only when voice detection is enabled; do not falsely treat manual UI taps as microphone recognition.

### Target architecture

- `spiritual/domain`: practice definitions, target policies, session state and counting semantics.
- `spiritual/catalog`: built-in catalog and custom-practice management.
- `spiritual/data`: Room entities, DAOs, repositories and migrations.
- `spiritual/recognition`: audio capture, VAD, phrase recognition, confidence validation and duplicate suppression.
- `spiritual/audio`: Media3 playback, local SAF sources, bundled audio, audio focus, routing and echo handling.
- `spiritual/session`: durable foreground session coordinator, timeout scheduler and process/reboot recovery.
- `spiritual/ui`: practice catalog, create/edit flow, audio settings, focus screen and completion.
- Integrate through the existing alarm editor/ringing/service flow with a strict Mission OR Spiritual Practice discriminator.

### Implementation stages (do not skip or reorder dependencies)

0. **Scope freeze and source audit:** inspect actual app structure, alarm lifecycle, Room schema/migrations, ringing service, editor, manifest, existing verification and CI. Record integration points and risks.
1. **Foundation/domain:** stable practice IDs, domain models, target/counting policies, built-in catalog contracts.
2. **Persistence:** Room tables/DAOs/repositories/migrations for built-in/custom practices, per-alarm selection, session/progress and timeout recovery.
3. **Practice management UI:** built-in selection; create/edit/duplicate/delete custom practices; assign to alarm.
4. **Progress engine:** count/duration/both, manual count, hidden count display, monotonic progress.
5. **Recognition prototype:** offline recognition profiles; validate real pronunciation and confidence/false-positive handling before enabling voice count for a practice.
6. **Audio engine:** local file picker, bundled library, playback/focus, Bluetooth routing/fallback, own-voice capture and echo/noise handling.
7. **Durable session engine:** foreground service, interruption handling, process-death/reboot recovery, configurable 10/15/20-second no-detection re-ring without count loss.
8. **Focus UI:** polished calm practice-specific UI with shared controls.
9. **Alarm integration:** Mission OR Spiritual Practice; ring/recognition transitions; explicit I'M AWAKE; preserve existing post-wake verification.
10. **Consolidated verification:** unit, migration, instrumentation, CI/APK and real-device regression tests for existing and new behavior.

### Execution rules for this workstream

- Implement sequentially and continue through stages without requiring a separate user "Go" after each stage, as explicitly requested on 2026-12-29.
- Keep the existing `main` working baseline and avoid force pushes or unnecessary dependency/version changes.
- Do not replace existing alarm/verification behavior with a parallel duplicate implementation.
- Record each stage's changed files, implementation status, and deferred verification items in the work log.
- Testing is consolidated at Stage 10 per user request. Static inspection and safe compile-oriented reasoning still apply during implementation; never report unrun tests as passed.
- If a platform/model limitation blocks a feature (especially offline custom-mantra speech recognition), implement a truthful fallback and record the limitation rather than faking support.

### Work log — Spiritual Practice Engine

- 2026-12-29: User approved continuous sequential implementation and deferred the consolidated test pass until the end. Added 15-second default no-detection re-ring requirement with 10/15/20-second choices; timeout restarts alarm audio without resetting accepted repetition count.
- 2026-12-29: Stage 0 initial repository audit confirmed a single-module Kotlin/Compose app, Room schema v5, existing AlarmEntity mission fields, AlarmRingingService Media3 alarm playback, and separate SharedPreferences-backed WakeVerificationStore. Detailed file-level integration audit and implementation remain in progress.


---

## Spiritual Practice Engine — Canonical implementation track (added 2026-12-29)

This is an approved product expansion, not a separate app. Keep the existing alarm, mission, uninstall-protection, and post-wake verification systems intact.

### Product rules

- Each alarm selects exactly one wake method: existing Mission OR one Spiritual Practice.
- Built-in practice catalog initially includes Waheguru Simran, Mool Mantar, and Satnam Waheguru.
- Users can create, edit, duplicate, and delete their own locally stored practices and assign them to alarms.
- Practice targets support count, duration, or both. Count visibility is independently configurable.
- Manual counting is available. Voice activity detection never increments repetitions.
- Strict offline phrase recognition may increment repetitions only after the practice-specific recognition profile is validated. Text entry alone never enables automatic voice counting.
- Audio is optional: none or a user-selected local file. Android's active output route is used automatically (Bluetooth when connected, device speaker otherwise). No raw microphone audio is persisted.
- Practice completion does not bypass the explicit I'M AWAKE confirmation or the existing post-wake verification policy.
- No-detection timeout presets are 10, 15, and 20 seconds; default is 15 seconds. Deadline is measured from the latest voice activity, not from app launch. If no voice activity is detected before the deadline, the alarm re-rings. Voice activity silences the re-ring and resets the deadline. Re-ringing never resets, decrements, or increments accepted Jaap repetitions.
- Voice activity detection and phrase recognition are separate. Voice activity only resets the timeout; it does not count a Jaap. Phrase counting remains manual until a validated offline phrase profile is available.

### Architecture

- `spiritual/domain`: practice IDs, target modes, session states, progress and timeout policies.
- `spiritual/catalog`: built-in practice definitions.
- `spiritual/data`: Room entities and DAO for practices, per-alarm settings, and durable sessions.
- `spiritual/recognition`: strict on-device phrase recognition adapter and per-practice profiles.
- `spiritual/audio`: local audio playback with Media3.
- `spiritual/session`: durable session coordinator, exact timeout scheduling, timeout receiver, and microphone voice-activity foreground service.
- `spiritual/ui`: practice management, alarm selection, and focus screen.
- Existing alarm ringing service owns alarm re-ring audio; existing wake-verification store owns post-practice verification.

### Stages and current implementation status

0. Project audit and scope freeze — completed by inspecting current Room v5 schema, alarm editor, alarm receiver/service, ringing Activity, and wake-verification store.
1. Domain foundation and stable practice catalog — implemented.
2. Room persistence and migration — implemented through Room schema v7 (migrations 5→6 spiritual tables and 6→7 per-alarm wake method fields).
3. Practice management UI and alarm selection — initial implementation added; custom create/edit/delete and Mission OR Spiritual Practice selector wired.
4. Progress and counting — manual count, count/duration/both target configuration, hide/show count, pause/resume, and elapsed progress persistence added.
5. Offline recognition — Android SpeechRecognizer has been replaced in the active focus flow by Whisper.cpp through CMake/JNI. A pinned Tiny Q8 multilingual model is downloaded once, SHA-256 verified and stored locally; 16 kHz mono PCM16 microphone capture feeds the in-memory VAD segmenter, then Whisper transcripts pass a strict exact-phrase allowlist before a repetition can be accepted. Built-in Waheguru Simran, Satnam Waheguru and Mool Mantar have explicit Gurmukhi/Hindi/Roman aliases. Custom practices remain blocked from voice counting until their own recognition profile is explicitly validated. Native compilation and real Punjabi accuracy still require final verification.
6. Audio — local file selection and Media3 playback added. A bundled instrumental library is still pending; do not claim it exists until actual assets are packaged.
7. Session engine — durable Room session state, timeout deadline scheduling, duplicate claim protection, voice-activity monitor and alarm re-ring/silence actions added. Device-level timing and foreground microphone behavior still require final verification.
8. Focus UI — initial distraction-free focus screen with manual counting, count visibility, pause/resume, timer, local playback and I'M AWAKE handoff added.
9. Alarm integration — alarm editor, spiritual focus routing, and handoff into existing post-wake verification added. End-to-end lifecycle still needs verification.
10. Final tests and release verification — IN PROGRESS. Latest prior CI run #427 passed unit tests, lint and debug APK build. The persistent-context and repetition-safety changes were committed afterward and require a fresh full CI run, followed by emulator/instrumentation and physical-device regression.

### Known remaining work (do not silently mark complete)

- Validate the integrated phrase-recognition profiles on real devices, confirm Punjabi (pa-IN) offline model availability, measure false positives/missed phrases, and add a guided profile-validation workflow before advertising voice counting as validated.
- Provide a packaged built-in ambience/instrumental library.
- Verify voice-activity threshold, echo cancellation, microphone foreground service restrictions, and timeout precision on real Android devices/OEMs.
- Verify alarm preview does not start a real spiritual session.
- Ensure recovery after process death/reboot preserves session state and re-arms deadlines.
- Ensure post-wake verification completion closes the spiritual session.
- Run full Stage 10 verification and inspect the generated APK; a successful CI run alone is not proof of correct real-device behavior.

- 2026-12-29: Fixed spiritual completion handoff so the original ringing service is stopped immediately when the user confirms I'M AWAKE, while the independent post-wake verification schedule remains active. Commit: `e124071`.
- 2026-12-29: Connected the existing on-device SpeechRecognizer adapter to the Spiritual Practice focus screen. Added phrase allowlists for built-in Waheguru Simran, Satnam Waheguru and Mool Mantar in Gurmukhi/Hindi/Roman forms; only exact normalized matches call the repetition-acceptance path. Speech onset resets the no-detection deadline but does not increment count. Removed the competing AudioRecord monitor from the active recognition path; unsupported on-device recognizer devices retain manual fallback. Commits: `c8e7d60`, `03f9063`, `fa860bb`, `83b1bb9`, `f54376d`.
- Validation still pending: CI run #392 and real-device offline Punjabi recognition, false-positive/missed-phrase testing, alarm stop/verification handoff timing, and full Stage 10 regression. Do not describe voice recognition as validated until these pass.


### Engineering audit implementation log — 2026-12-29

Source: *MustWake engineering and AI audit* (13 pages), scoped by the report to commit `33e4cdc`. The report is a static code review; its findings are not device-reproduced failures. The current branch was re-inspected before applying changes.

- Created isolated branch `audit/p0-p5-reliability-hardening`; main was not modified.
- Fixed the practice-screen entry path so opening the Spiritual Practice screen no longer sends the service command that silences the alarm. A new practice session now always uses `PracticeSessionManager.startSession`, including when microphone permission is denied, so the no-detection deadline is persisted and scheduled instead of creating an untimed manual session.
- Tightened offline phrase acceptance: a transcript now requires an explicit confidence score meeting the configured threshold. Missing confidence is not treated as a pass.
- Disabled voice-based repetition counting unless the practice is explicitly configured as VOICE and `voiceRecognitionValidated` is true. Removed partial aliases such as “satnam” that could count as the full “Satnam Waheguru” practice; custom practice names are not accepted as recognition phrases.
- Removed the unused microphone foreground service declaration and its foreground-service microphone permission. The runtime RECORD_AUDIO permission remains because the visible practice screen can request microphone access.
- Added startup reconciliation of every enabled alarm using the existing idempotent `AlarmScheduler.scheduleAlarm` path. Failures are logged as permission/recovery diagnostics rather than silently presented as successful schedules.

**Not yet implemented / deliberately not claimed complete:** Direct Boot with device-protected alarm data (requires a designed storage split, not just a manifest flag); bounded pause/re-ring policy; occurrence-ID commands and a persisted single alarm controller; full overlap-safe alarm queue; backup-round progress reset; migration fixtures for each genuine historical schema; separate audible wake-verification notification channel; Android 15-safe boot recovery of already-due backup stages; exact-alarm permission eligibility/UX review; transactional practice elapsed-time writes; per-occurrence practice sessions; protection against editing or disabling wake protection mid-session; tap-to-silence cap; preview isolation; volume restoration/polling redesign; uninstall matcher scoping; settings wiring; bounded diagnostics export; Gradle wrapper/release build/signing and complete CI hardening.

AI direction retained from the audit: no chatbot or cloud speech in the alarm path. Recognition remains a replaceable local input; deterministic app rules own counting, deadlines, re-ring and dismissal. Punjabi offline accuracy remains unmeasured and must not be represented as validated.

- Follow-up pause hardening: Spiritual Practice pause is now capped at 60 seconds. The durable pause deadline is re-armed in AlarmManager, recovered after process restart, and the timeout receiver can claim a re-ring while the session is PAUSED. This replaces the previous unlimited pause/snooze path in the practice session manager. Device timing remains unverified.

**Verification status:** Per user instruction, CI has not been run during implementation. No build, unit test, instrumentation test, emulator test, or physical-device test has been run for this branch. The final consolidated CI/build step remains pending after implementation work.


### Follow-up reliability implementation — 2026-12-29

- Added a dedicated audible notification channel for post-wake verification reminders. The existing alarm playback channel remains silent because alarm audio is owned by Media3; verification reminders now use a separate default-importance channel with the system notification sound and vibration. Android users can still override or mute channel behavior in system settings. Commit: `a6f3920`.
- The repository's existing occurrence entity and migration instrumentation coverage are partial foundations, not proof of full occurrence-scoped command routing or genuine historical-schema migration safety. The current migration test constructs a version-1 Room database using today's `AlarmEntity`, so it does not represent the actual historical v1 table shape; historical fixtures still need to be reconstructed from the repository's real versioned source history.
- Preview isolation currently has an Activity guard preventing the Spiritual Practice focus screen from being entered for the preview sentinel ID. This is a useful guard, but preview behavior still needs end-to-end isolation checks across service actions, session persistence, wake-verification state, and alarm dismissal.
- A push-triggered CI run was automatically queued by GitHub after the direct-to-main code commit (run #397). This happened because the existing workflow runs on every push to `main`; it was not manually dispatched. Subsequent implementation commits should use GitHub's `[skip ci]` commit-message convention so the consolidated CI pass can be intentionally started only after implementation is complete.

**Remaining implementation is still open:** backup mission progress reset and durable per-occurrence state; command routing by occurrence ID and overlap-safe alarm controller; Direct Boot storage split and locked-boot behavior; genuine historical Room schema fixtures; exact-alarm and Android 15 recovery handling; transactional/per-occurrence spiritual session updates; protection against editing/disabling active wake protection; volume restoration redesign; diagnostics privacy/retention/export review; uninstall matcher scoping; Gradle wrapper and release/signing pipeline. No final build, instrumentation pass, or device validation is claimed by this entry.


- 2026-12-29 follow-up: backup-round completion now clears the occurrence's persisted `backupMissionProgress` before advancing to the next verification round. This prevents a later backup round from restoring the previous round's solved answers. Commits: `8de69dc`, `0530a61`.
- 2026-12-29 follow-up: alarm playback now snapshots the user's current alarm-stream volume before applying the configured alarm level and restores that value when the ringing service shuts down or is destroyed. Restoration failures are recorded as diagnostics. Commit: `37c8dd5`. This is a first restoration safeguard; overlapping alarms still require a single controller before volume ownership is fully reliable.
- 2026-12-29 review: current service is a single-player/single-active-alarm implementation (`currentRingingAlarmId`, one ExoPlayer and one notification ID). The receiver persists occurrence IDs, but service commands, notification PendingIntents, and Activity lookups still primarily route by alarm ID. This is not overlap-safe; do not mark occurrence-scoped command routing complete.
- 2026-12-29 review: `BootReceiver` currently handles normal boot/time/timezone/package replacement/exact-alarm-access broadcasts, but is not Direct-Boot aware and relies on credential-protected Room data. Adding `LOCKED_BOOT_COMPLETED` alone would be unsafe; it needs a device-protected schedule store and a tested post-unlock reconciliation path. Android 15/target 36 boot restrictions and exact-alarm permission recovery remain open.
- 2026-12-29 review: `PracticeSessionManager` persists session rows and deadlines, but some DAO lookup paths remain alarm-ID scoped and elapsed-time updates need a transaction boundary. Per-occurrence isolation is not complete.
- 2026-12-29 review: Gradle wrapper scripts/properties/JAR are absent from the repository tree. Release currently has minification disabled and no configured signing pipeline. Do not call the project production-ready until wrapper, reproducible release signing, artifact validation and regression checks are in place.
- 2026-12-29: Consolidated test/CI pass remains deferred. GitHub automatically queued run #397 from the first normal push commit; later implementation commits use `[skip ci]`. No final build or APK validation is claimed.


- 2026-12-29: Scoped uninstall-protection accessibility matching to package-installer, OEM app-manager, and launcher surfaces, while explicitly excluding System UI, Settings, and MustWake itself. Added regression cases for unrelated app content and Settings help text. This reduces false triggers; OEM package coverage still needs device testing. Commits: `49d0022`, `81fcc4a`.


- 2026-12-29: Replaced the migration test's misleading "v1" fixture (which had used the current v7 entity shape) with a historical v1 alarm entity matching the repository's original v1 source definition. The test now genuinely exercises the v1→v7 migration chain. Separate start-version fixtures for v2→v6 are still desirable and remain open; no migration test has been run yet. Commit: `393e94b`.


- 2026-12-29: Alarm editing now uses the same active-verification protection policy as disable/delete. While protection is enabled and a persisted verification session is active, saving edits to that alarm is blocked; this prevents changing its wake method or mission configuration mid-verification. Commits: `12cf9ff`, `6bbd3ac`.


- 2026-12-29: Diagnostic event details are now sanitized before persistence and again during export: common Bearer credentials, API/access/refresh tokens, passwords, and content URIs are redacted, and detail length remains capped at 1,200 characters. Added unit tests for redaction and bounds. Commits: `e35567e`, `1304916`.
- 2026-12-29: CI now triggers only for `main`, pull requests into `main`, and manual dispatch; obsolete feature-branch push triggers were removed. Artifact retention is bounded (7 days for reports/logs, 14 days for debug APK). Commit: `b0db5f0`.
- Validation status: these latest changes have not been built or tested yet. Direct Boot, overlapping-alarm controller/occurrence routing, per-occurrence spiritual session migration, release signing, and device-level Android 15 verification remain open. Do not mark production-ready until the consolidated CI and device regression pass.


- 2026-12-29: Hardened the single-player ringing service against two concrete cross-alarm hazards: stop commands carrying an alarm ID are ignored when they target a different active alarm, and a second alarm delivery no longer replaces the first alarm's audio, notification, wake lock, or volume ownership. Rejected overlaps are explicitly recorded as errors. This is a containment guard, not a multi-alarm queue; simultaneous alarms are not yet both playable. Commits: `66fb5e4`, `7e65e6a`.
- 2026-12-29: Spiritual practice session lookup now prefers the matching alarm occurrence and the practice screen persists the occurrence ID when creating a session. Legacy sessions with null occurrence IDs remain eligible as fallback for migration continuity. Commits: `187ec2a`, `f3ea77d`, `99fed82`.
- Remaining architecture limitation: the app still depends on credential-protected Room data at boot. Direct Boot cannot be safely enabled by adding a manifest action alone; it requires a device-protected schedule mirror and a separate locked-boot delivery path that does not touch credential-protected storage. Full overlapping playback/queue ownership also remains unimplemented.


- 2026-12-29 implementation continuation: fixed a service-lifecycle bug in the overlap guard. Calling `stopSelf(startId)` for a rejected newer alarm delivery could stop the already-running service because that rejected request had the newest start ID. The active ringing service is now kept alive when a different alarm is rejected. All three AlarmRingingActivity stop paths now include the originating alarm ID. Commits: `116eb34`, `b3e4dac`.
- 2026-12-29 implementation continuation: reduced lost-update risk in spiritual practice progress. The one-second elapsed-time loop now updates only elapsed time through a targeted DAO query rather than replacing the entire session snapshot; pause updates elapsed time and state atomically; target completion changes only state. This prevents a stale Compose snapshot from overwriting repetition counts accepted by the voice-recognition callback. Commits: `1255b8f`, `f368e25`.
- Direct Boot remains intentionally unimplemented in this pass. Android requires a directBootAware receiver to use device-protected data before unlock; additionally Android 15 restricts starting a mediaPlayback foreground service from BOOT_COMPLETED receivers. The correct design needs a mirrored minimal schedule in device-protected storage and a locked-boot delivery path that does not access Room before unlock. References: Android Developers Intent ACTION_LOCKED_BOOT_COMPLETED and Android 15 foreground-service boot restrictions.
- Release pipeline remains incomplete: Gradle wrapper files are absent, release signing credentials are not configured (and must never be committed), and no signed release artifact is available. CI remains deferred per user instruction; no test/build/device result is claimed for these commits.

- 2026-12-29 Direct Boot implementation pass: added a metadata-only schedule mirror in device-protected SharedPreferences; regular alarm scheduling updates this mirror and cancellation removes it. Added a directBootAware locked-boot receiver that restores mirrored alarm-clock PendingIntents without opening Room, plus a directBootAware alarm receiver/service for a generic default-sound alarm before first unlock. Repeating schedules advance in the device-protected mirror. When credential-protected scheduling is restored after unlock, the pre-unlock PendingIntent is cancelled to prevent duplicate delivery. The pre-unlock path intentionally does not expose mission content, labels, custom audio URIs, or spiritual-practice data; user must unlock and use the normal app flow. It only schedules if exact-alarm access is available; no inexact fallback is represented as reliable. Commits: 905b7c0, a172d12, 0297d6c, e1561cb, d2390f0, a0a349c, d369935, 2208c6f, 36f9b26.
- 2026-12-29 overlap handling: added a durable FIFO queue for distinct alarm deliveries received while the single audio player is occupied. Queued alarms start after the current alarm is dismissed; cancelling/deleting an alarm removes its queued entries. A backup deadline transition is converted to a queued backup-start action after the transition is claimed, avoiding a second claim that would fail. This is serialized playback, not simultaneous multi-channel audio. Commits: e325fc5, 33583bc, 75d8703, bb8a8d6, 5a3c0c5.
- 2026-12-29 CI release coverage: added an unsigned assembleRelease build and 14-day unsigned APK artifact to the existing CI workflow. This validates release-variant compilation when CI is eventually run; it is not a signed or Play-uploadable release. Commit: f4385c9.
- Gradle Wrapper now added: POSIX and Windows scripts, wrapper JAR, and properties pin Gradle 8.11.1 with the official binary distribution SHA-256. CI now invokes ./gradlew and setup-gradle wrapper validation is enabled by default. Wrapper binary provenance was cross-checked against the Gradle-published 8.11.1 checksum. Commit: 108c89a. Remaining release work: no signing credentials are available/configured, and no secrets or signing keys will be committed. Add secure GitHub Actions signing only after repository secrets are deliberately configured by the owner.
- Verification remains deferred: no build, lint, unit tests, instrumentation tests, emulator tests, or device tests have been run for this implementation batch. Direct Boot generic alarm playback and queue recovery need emulator/physical-device verification, especially locked-state notification/action behavior and service hand-off. Android's exact-alarm API permits exact-alarm-triggered foreground-service starts; Android 15's BOOT_COMPLETED ban applies to mediaPlayback FGS starts from that receiver, which this implementation avoids by starting playback only from scheduled exact-alarm delivery. Sources: Android Developers Direct Boot guide, exact alarm scheduling guide, Android 15 behavior changes.
- 2026-12-29: Completed the Gradle Wrapper bootstrap. Replaced the initially sourced wrapper with the Gradle 8.11.1 wrapper JAR whose published SHA-256 is 2db75c40782f5e8ba1fc278a5574bab070adccb2d21ca5a6e5ed840888448046; pinned the official Gradle 8.11.1 binary distribution SHA-256 f397b287023acdba1e9f6fc5ea72d22dd63669d59ed4a289a29b1a76eee151c6. CI uses ./gradlew with gradle/actions/setup-gradle@v4 wrapper validation. Commit: 108c89a.

- 2026-12-29 final implementation additions: added instrumentation coverage for device-protected schedule mirror privacy/removal and pending alarm queue FIFO/deduplication/cancellation. Test file: app/src/androidTest/java/com/mustwake/alarm/service/AlarmRuntimeRecoveryTest.kt. Commit: c5d1def.
- Implementation status: Direct Boot has a constrained generic-sound pre-unlock path; normal mission UI, custom audio and spiritual practice remain available only after unlock. Overlapping alarm deliveries are serialized through a durable queue; they are not mixed simultaneously. Release build is unsigned because no owner-provided signing secrets are configured. Final CI/emulator run is now being started after implementation; results will be recorded separately and no device verification is implied.

- 2026-12-29 CI finding/fix: first consolidated run #398 exposed an escaping defect in the wrapper distribution URL (`https\\://` had been written with an extra backslash). Corrected the properties file to the standard single escaped colon form (`https\://`). Run #398 is not a passing validation; its Gradle tasks were masked by `continue-on-error`, and the final gate correctly failed. A fresh full run is being triggered against the corrected wrapper.

- 2026-12-29 CI follow-up: corrected the instrumentation job to use the committed Gradle Wrapper as well; both verification and emulator jobs now execute the same pinned wrapper instead of mixing wrapper and system Gradle. Commit: c859483. The corrected wrapper URL and unified invocation require a fresh full run.

- 2026-12-29 release signing pipeline: added optional secret-backed signing configuration. When all four GitHub Actions secrets are present (`ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`), CI decodes the keystore into runner temp storage with owner-only permissions and Gradle signs the release APK. Without these secrets, release build remains unsigned and CI uploads the unsigned APK. No keystore or credentials are committed. Commits: 44aab61, be73beb, 6243902.

- 2026-12-29 CI concurrency: changed the main verification workflow to cancel stale in-progress runs when a newer main commit arrives, preventing an old emulator job from blocking the final consolidated run. Commit: 9f93db6.

- 2026-12-29 release-signing DSL hardening: nullable signing secret values are explicitly asserted only inside the all-secrets-present branch; no credential is required for unsigned debug/release builds. Commit: 0e730fe.


- 2026-12-29 Whisper pipeline continuation: replaced per-utterance native model initialization with one persistent whisper_context per listening session; JNI now exposes create/transcribe/release, and release runs under NonCancellable cleanup so coroutine cancellation cannot leak the native model. AudioRecord capture now backs off briefly on zero-length reads. Commit: fde3bcda2cbf3a884b834c4baf11cdd125ef15d3.
- 2026-12-29 repetition safety: database acceptance now rejects duplicate valid-phrase callbacks inside a 250 ms guard window while preserving normal subsequent repetitions; custom practices without an explicitly validated profile are not allowed into voice recognition. Commit: 9d397bf5985a68b6e31ed3c3f4863fce3fa6428f.
- 2026-12-29 CI checkpoint: run #427 for commit 7a0956f completed unit tests, Android lint and debug APK build successfully. This predates persistent-context and duplicate-guard changes; run #430 for fde3bcda is pending. No physical microphone, Punjabi recognition accuracy, echo rejection, or Vivo OEM lifecycle result is claimed.
- Roadmap clarification: the approved Spiritual Practice Engine roadmap defines stages 0–10. There is no separately specified Stage 11 in that canonical section; do not invent a new stage or silently expand scope. Stage 10 remains the consolidated final verification gate.


---

## 2026-12-29 — Updated reduced execution plan (supersedes older open-task snapshots)

This is the current implementation order. Older roadmap entries above are retained as historical decision and work-log context; when they conflict with this section, this section is authoritative.

### Completed foundations already present on main
- Alarm scheduling/recovery, occurrence persistence, mission progress, durable backup queue, constrained Direct Boot generic-alarm path, and volume restoration safeguards.
- Persistent/Limited post-wake verification state and explicit awake-confirmation hand-off.
- Spiritual practice catalog/editor, durable session progress, configurable no-detection deadline, alarm re-ring/silence actions, native offline Whisper/JNI pipeline, strict phrase validation, and audio diagnostics.
- Gradle Wrapper, debug and unsigned release CI build paths, optional secret-backed release signing, and instrumentation coverage for selected recovery components.

### Remaining work — five gates
1. **CI stabilization:** fix the stale 12-second segmenter test so it asserts the configured 30-second boundary; run unit tests, lint, debug/release builds, and instrumentation. A passing compile alone is not completion.
2. **Offline voice validation:** verify Punjabi/Hindi/English language mapping, quiet/long speech, false positives, repeated callbacks, model download/checksum failures, microphone permission/lifecycle, and native resource cleanup on physical devices. Keep native Whisper as the single production recognition path; do not reintroduce the obsolete Android SpeechRecognizer adapter from PR #9.
3. **Spiritual-session reliability:** verify the configured 10/15/20-second no-detection timeout is measured from the last accepted phrase; timeout re-rings without losing accepted repetitions; a valid phrase silences the alarm; pause/resume, target completion, process recreation, and explicit “I’m Awake” hand-off remain correct.
4. **Alarm and wake-verification recovery:** verify reboot/locked boot/exact-alarm permission recovery, FIFO queued alarms, cancellation and stale commands, Persistent/Limited rounds, backup-round reset, and process-death recovery across supported Android versions and OEM behavior.
5. **Release readiness:** accessibility and device-size QA, diagnostics privacy/retention review, signed artifact verification when owner-provided secrets exist, and final device regression. Do not claim Play-ready status before these checks.

### PR #9 resolution policy
PR #9's built-in practice editing is already present on main. Its Android SpeechRecognizer implementation is obsolete and conflicts with the current native Whisper pipeline, so it must not replace or run alongside Whisper. Preserve the useful diagnostics intent by adding equivalent model-download/checksum diagnostics to WhisperModelManager. Keep the PR history reconciled with main, but resolve the obsolete adapter in favor of the current architecture.

### Current validation rule
A feature is complete only after its relevant automated tests pass and the required physical-device checks are recorded. CI success does not prove microphone accuracy, alarm delivery under OEM battery restrictions, or locked-boot playback.
