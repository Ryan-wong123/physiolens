# Progress log: Self-Guided Physiotherapy Revamp

Evidence for `tasks.md`. Status words: passed, failed, blocked, not run.

## 2026-12-07 - Phase 1 Setup

### T001 Tooling (passed; gaps listed)
| Tool | Result |
|---|---|
| Java | 17.0.12 (project default, JAVA_HOME) |
| JDK 21 | Android Studio bundled JBR 21.0.10; needed because firebase-tools 15 refuses Java below 21 |
| Node / npm | v22.14.0 / 11.1.0 (matches functions `engines` 22) |
| Python | 3.14.0 |
| Gradle | wrapper `./gradlew`; Android SDK at `%LOCALAPPDATA%\Android\Sdk` (platforms 30-36), `local.properties` created locally (gitignored) |
| Firebase CLI | not on PATH; used `rules-tests/node_modules` copy via `npm test` |
| adb | 1.0.41, no device attached |
| Android emulator | binary present, **no AVD defined** |

Open verification gaps: (1) no Android device or AVD, so instrumented/UI tests, a11y and T003 cannot run; (2) rules tests need JDK 21 on the machine, set `JAVA_HOME` to JDK 21 for that command only; (3) `functions` tests run with `node --test`, not jest.

### T002 Baseline before any change (passed)
| Check | Command | Result |
|---|---|---|
| Android unit tests | `./gradlew :app:testDebugUnitTest` | exit 0, 749 tests, 0 failures, 0 errors, 0 skipped (count from `app/build/test-results`) |
| Functions tests | `cd functions && npm test` | exit 0, 174 pass, 0 fail |
| Rules tests | `cd rules-tests && npm test` (JDK 21) | exit 0, 65 pass, 0 fail |

### T003 Pose pipeline measurement (passed, with caveats)
Device: Samsung SM-A576B, Android 16, arm64-v8a, 11.7 GB RAM. This is a mid-range phone and **not** a low-end baseline; treat the figures as a best case for supported devices. App: existing debug build, dance practice screen (`DanceARPracticeScreen`), second feed video ("yhh"), tester in front of the front camera. Method: `adb` sampling plus a temporary timing log in `PracticeViewModel.onCameraFrame` (removed afterwards; verified no `T003` text remains and the repository diff is empty).

| Metric | Result |
|---|---|
| Detection frames per second (live camera, person in view) | 9.3, 9.6 and 10.5 fps over three 5 s windows (about 10 fps) |
| Per-frame detection latency (holistic detect call, camera thread) | average 76.2 and 80.5 ms in steady state, worst frame about 600 ms |
| First frame after opening the screen | 49 s on the first run after a fresh install (model and GPU delegate load); not seen again |
| App CPU while tracking | 75-100% typical (about one core of eight), one spike to 203% |
| UI frame time | 50th 10-11 ms, 90th 14-18 ms; 3.0-3.3% janky frames; 99th percentile up to 150 ms |
| Battery temperature | about 34 C, no throttling seen |
| App memory | about 1.09 GB PSS |

Implications for targets (used by T143 and plan.md): the current pipeline sustains about 10 detections per second on this device, so a rep counter needs to work from roughly 10 samples per second and cue latency of 2 s (SC-003) is achievable; a 1 s rep counter update (SC-002) is achievable only if rep state is updated per detection and smoothed over a few samples. Low-end devices will be slower and must be measured separately in T143.

Limits: measured pre-start with the live tracker running (same per-frame call as in-session); the session itself auto-ended during earlier runs because the demo video is short; the timing log windows include a person at close range. Side effects: two practice sessions saved +50 points each to the tester's account (dance-era test data, retired in Phase 13).

Earlier runs on the first video and with no person in frame (CPU 89-218%, 3% janky frames) are consistent with the above.

Observed existing defect (dance era, not caused by this work): after a completed practice session, the results screen ("New personal best!") stopped responding. Android reported "Input dispatching timed out ... 10000ms" at 22:56, the app used about 113% CPU while idle on that screen, and the freeze happened again on Back. The cause was not captured (no stack trace without root). It did not reproduce on later runs. Candidate for the retired results and rewards flow; no action planned unless it recurs in the new session summary.

### T004-T006
- T004: `Package.kt` added in `exercise/`, `program/`, `progress/`, `safety/`, `therapist/`; `./gradlew :app:compileDebugKotlin` exit 0 afterwards.
- T005: README placeholders in `app/src/test/resources/pose-fixtures/` and `functions/test/support/`.
- T006: `.gitignore` already covered `keystore.properties`, `.env*`, `.firebase/`; added `*-debug.log`, `.runtimeconfig.json`, `/emulator-data/`, `/.firebase-emulator-data/`; verified with `git check-ignore`.

## 2026-12-07 - Phase 2 Foundational: roles, claims and rules (T007-T012)

| Task | Change | Evidence |
|---|---|---|
| T007 | `functions/roles.js` (`setClaims`, `bootstrapAdmin`, `requireSignedIn`, `requireAdmin`, `requireTherapist`), `functions/scripts/bootstrap-admin.js` (owner-run, not run against the live project; only its usage path was executed) | `functions/test/roles.test.js` 11 pass; full functions suite 185 pass, 0 fail |
| T008 | `firestore.rules`: `isVerifiedTherapist()`, `isAdmin()`; profile `role` limited to `PATIENT`/`THERAPIST` (unchanged legacy `USER` stays valid, any change must use the new values); `leaderboardOptIn` boolean; no rule authorizes from `users.role` (remaining `.role` matches are group-member roles) | `rules-tests/roles.test.js` |
| T009 | `rules-tests/roles.test.js`, 11 tests. Scope revised: the "role field cannot publish" case moved to T052 because exercise rules arrive with T058 | emulator run: 11 pass |
| T010 | `firestore.rules`: `therapistVerification/{uid}` (owner create pending only, owner/admin read, no client update/delete) and `users/{uid}/consents/safety` (owner create; update only to a higher version; no delete) | `rules-tests/consent-verification.test.js` |
| T011 | 19 tests for verification and consent denial paths | emulator run: 19 pass |
| T012 | `storage.rules`: `exerciseMedia`, `exerciseRefs`, `verification` paths with the therapist claim, author lookup, size and type limits | `rules-tests/storage-exercise-media.test.js`, 16 pass |

Full rules suite after the changes (`cd rules-tests && npm test`, JDK 21): 111 tests, 111 pass, 0 fail (65 baseline plus 46 new).

Notes: the Storage emulator resolves cross-service Firestore lookups against the project passed to `emulators:exec --project` (`demo-chorevo`), so `storage-exercise-media.test.js` uses that project id; before that was found the reference-file tests failed for that reason only. Document updates: `contracts/firestore-access-matrix.md` and `data-model.md` now record the consent re-acknowledgement rule, the verification `documentPath` field and the therapist-claim requirement for media uploads.

## 2026-12-08 - Phase 2 Foundational: data and models (T013-T015)

| Task | Change | Evidence |
|---|---|---|
| T013 | `ExerciseSessionEntity`, `PainLogEntity` and DAOs in `APP/progress/`; Room v7 with additive `MIGRATION_6_7` (new tables and indexes only); `app/schemas/.../7.json` committed | `MigrationTest` 5 pass: migration SQL equals the v7 schema additions, never drops, deletes or alters, dance table unchanged. Not run on a real SQLite file (needs a device) |
| T014 | `APP/exercise/ExerciseModels.kt`, `APP/program/ProgramModels.kt` with the data-model limits | `ExerciseModelsTest` 8 pass |
| T015 | `UserRole` is now `PATIENT`/`THERAPIST` (legacy `USER` reads as patient); role written once at sign-up; patient/physiotherapist chips on the sign-up form; `AuthViewModel.setRole` | `SignUpRoleTest` 6 pass; existing auth tests adapted. **Task left unchecked: the sign-up screen has not been looked at on the device** |

Full unit suite: 768 tests, 0 failures, 0 errors (`./gradlew :app:testDebugUnitTest`).

## 2026-12-08 - Phase 2 (continued): navigation, brand, telemetry (T016-T018)

| Task | Change | Evidence |
|---|---|---|
| T016 | `BottomNavItem.forRole/forScreen`; patient tabs Home, Exercises, Progress, Community, Profile and therapist tabs My Content, My Patients, Community, Profile; `Screen.rootFor(role)`, role-aware `backTarget(role)` and `AppViewModel.navigateBack`; four `PlaceholderRoute` screens; dance Upload and Score tabs removed from the bar; `AppRouterTest` (instrumented) updated | Unit: `NavigationDestinationsTest` 5 pass plus 4 new `AppViewModelTest` cases; full suite 777 pass, 0 fail; `compileDebugAndroidTestKotlin` OK. **Left unchecked: instrumented `AppRouterTest` not run and the bar not looked at on the device** |
| T017 | Warm coral replaces neon magenta (`Color.kt`, `Theme.kt`, icon gradient); launcher foreground and monochrome icons redrawn as a standing stretch pose; comments no longer say "stage" or "dancing" | `BrandResourcesTest` 3 pass (name PhysioLens, no dance/old-name wording in `res/`); debug build installed on the phone. **Left unchecked: icon and colours not yet looked at on the device.** Dance wording in Kotlin screens (groups, analytics) belongs to the community and retirement phases |
| T018 | `TelemetryPrivacy` (forbidden key fragments, parameter sanitising, event-name check, `scrub` keeps type and stack but drops message and cause, safe `where` label); `FirebaseTelemetry` uses it | `PrivacyEventsTest` 6 pass, `CrashReportingPrivacyTest` 7 pass |

Limitation (T018, since closed): an uncaught crash used to reach Crashlytics unscrubbed; `UncaughtCrashScrubber` now covers it (see the evidence-gaps entry below). Keep health text out of exception messages when writing later phases.

## 2026-12-08 - Phase 2 (continued): function logging guard (T019)

| Task | Change | Evidence |
|---|---|---|
| T019 | `functions/logging.js`: `createLogger`, `sanitizeMeta`, `describeError`. Metadata keeps only finite numbers, booleans and id/code-like strings; health, personal and secret key names are dropped; text-like keys keep counts only; error objects log type and code, never the message. `functions/index.js` now uses the guarded logger and `describeError` instead of logging `err.message` | `functions/test/logging.test.js` 12 pass (node:test, not jest: the project uses `node --test`); full functions suite 197 pass, 0 fail. Two existing tests were updated on purpose: `deleteUserData` still logs its `comments` count, and `danceShare` now asserts the error message is not logged and the code is |

Note: tasks.md T019 says "jest test"; the project's functions tests run on `node --test` (see T007), so the test follows that convention.

## 2026-12-08 - Device pass on the phone (SM-A576B) and T020

| Check | Result |
|---|---|
| Patient bar (screenshots) | Home, Exercises, Progress, Community, Profile all show; selected tab highlights. Defect found and fixed: the "Community" label was clipped, so tab labels are now 10 sp with no letter spacing; re-checked, fully visible |
| Placeholder screens (screenshots) | Exercises and Progress show a plain "arrives in a later update" message, no dead controls |
| Back behavior (device) | Profile then back goes to Home; back on Home leaves the app |
| `AppRouterTest` on device | 28 of 28 pass, including the therapist bar (My Content, My Patients, Community, Profile) and the patient bar, run with `adb shell am instrument`; the app was not uninstalled and the test package was removed afterwards |
| `AuthScreenTest` on device | 8 of 8 pass, including the new role-chip tests (Patient selected by default, Physiotherapist selectable with the verification note, no chips on login). The taller sign-up form pushes "Login here", the validation text and the buttons below the fold, so the tests now scroll to them (the screen itself scrolls) |
| Copy | Sign-in screen text said "keep dancing" and "Learn to dance"; now "Sign in to continue your exercises" and "Guided home exercises with live form feedback". The onboarding carousel and the animated dancer on the sign-in screen still say dance: later phases (T025 onboarding, T153 retirement) |

T016 is checked (patient flow viewed on the device, therapist bar covered by the instrumented test, not by a screenshot).
T015 and T017 stay open: the sign-up screen and the new icon and colours have not been looked at by eye. The sign-up screen needs a signed-out state, and the icon needs the app icon on a launcher screen; the user's launcher was not searched.

**T020** (`rules-tests/consent-gate.test.js`): 5 denial cases pass (no consent, someone else's consent, signed out, cross-user path). The 2 positive controls (session and pain log allowed with consent) are marked `todo`, because the rules for them arrive in T049 and T099. T020 stays unchecked until those controls pass.

## 2026-12-08 - T015 and T017 verified on the device; Phase 2 checkpoint

Screens were rendered on the phone by a temporary instrumented test (removed afterwards), screenshotted with `UiAutomation`, and read; the signed-in account was not touched and no launcher was searched.

- T015: sign-up screen shows "I am a" with Patient and Physiotherapist chips; Physiotherapist shows the verification note. Defect found and fixed: the selected chip was only a dark maroon colour change, so selection now also shows a tick and a teal tint (not colour alone). `AuthScreenTest` 8 of 8 pass on the device, three runs in a row; one flaky assertion (login error text below the fold) now scrolls to it.
- T017: launcher icon (standing pose figure on the teal-violet-coral gradient) rendered through circle and rounded-square masks and read; sign-in and sign-up screens show PhysioLens, coral/teal palette, and no dance wording in the copy. The animated figure on the sign-in screen is still the `DancingFigure` asset (an arms-up pose): rename or replace is part of the dance retirement (T153).
- Full unit suite: 793 tests, 0 failures, 0 errors. `AppRouterTest` 28 of 28 on the device. Functions 197 pass. Rules suite: 111 baseline plus 5 consent-gate denial tests pass; the 2 consent-gate positive controls are todo until T049 and T099.

Phase 2 checkpoint: T007-T019 all checked. Open from Phase 3: T020 stays unchecked until its two todo controls pass.

## 2026-12-08 - Phase 2 evidence gaps closed (T013, T018)

| Task | Gap | Change | Evidence |
|---|---|---|---|
| T013 | Migration was checked only through a fake database | `ATEST/core/database/MigrationOnDeviceTest.kt` builds a real version 6 SQLite file from `6.json` with a dance session row, opens it with Room at version 7 with `MIGRATION_5_6` and `MIGRATION_6_7` (Room validates the schema against v7), then checks the dance row survived and an exercise session and a pain log can be written and read | Run on the phone (SM-A576B) with `adb shell am instrument`: 1 of 1 pass. Test package removed afterwards; the app was not uninstalled |
| T018 | Uncaught crash messages were not scrubbed | `UncaughtCrashScrubber` (installed in `PhysioLens.onCreate` after Firebase init) passes Crashlytics' handler a copy with type and stack only, no message or cause | `UncaughtCrashScrubberTest` 3 pass; `PrivacyEventsTest` and `CrashReportingPrivacyTest` still pass. Not exercised with a real crash in a release build (Crashlytics collection is off in debug) |

Full unit suite after both changes: 796 tests, 0 failures, 0 errors.

Remaining limits for Phase 2: the therapist tab bar is covered by the instrumented test, not a screenshot; nothing is deployed or committed; `bootstrap-admin.js` has not been run live.

## 2026-12-08 - Phase 3: safe onboarding and safety guardrails (T021-T030; T020 open)

| Task | Change | Evidence |
|---|---|---|
| T029 | `firestore.rules`: `users/{uid}/recovery/context`, owner read, create, update and delete only; body areas from a fixed list (<=8), `conditionLabel` <=100, `clinicianCleared` bool, `updatedAt` within 1 hour, no other fields. `data-model.md` and the access matrix now list the allowed body areas | `rules-tests/recovery.test.js` 11 pass (owner create, read, edit, delete; empty context; another user, signed-out, therapist claim and admin claim all denied; label 100 vs 101; bad areas and types; stale time; wrong document id). Full rules suite: 130 tests, 128 pass, 0 fail, 2 todo |
| T024 | `SafetyRepository` and `FirebaseSafetyRepository`: acknowledgement in `users/{uid}/consents/safety` plus a per-account DataStore copy so the gate works offline; an offline acknowledgement is retried on the next lookup; a server copy is found on a new device | `SafetyRepositoryTest` 5 pass (write shape, offline then retried, new device, none, no repeat send). Not exercised against the live Firebase project (it would write to a real account) |
| T021, T023 | `SafetyViewModel` (gate status, readiness check, understood box), `SafetyNoticeScreen` (gate and read-only review modes). The copy says not medical advice and makes no diagnostic claim; "Not sure" and "No" show advice to check with a professional but still allow continuing | `SafetyViewModelTest` 20 pass (gate, version bump, lookup failure keeps the gate closed, account change resets, copy has no diagnostic wording, plus the pain flow cases below) |
| T028 | `PainStopFlow` state machine (pause, rate 0-10, confirm, stop, rest or continue), `PainStopDialog`, `PainStopHost`, `ImInPainButton`. Level 8 or higher, or the severe-symptom choice, hides "continue" and shows stop-and-get-help advice; the dialog cannot be dismissed by back or outside tap | Pain cases in `SafetyViewModelTest` (levels 8-10 refuse continue, symptom without a number, clamping, order) |
| T027 | `RecoveryContext`, `RecoveryContextRepository`, `RecoveryContextViewModel`, `RecoveryContextScreen` (body areas, label with counter, clearance switch, save, delete with confirmation) | `RecoveryContextTest` 8 pass |
| T030 | `PrecautionsPanel` (precautions as written, a "who should not do this" line, a fallback telling the user to ask a professional when none are listed) | `SafetyFlowTest` cases |
| T026 | Settings card "Safety and recovery" with "Review safety notice" and "Your recovery details"; the settings screen now scrolls | `SettingsSafetyEntriesTest` 2 pass on the device |
| T025 | `AppRouter` shows the notice and readiness check before anything else for a signed-in user who has not acknowledged the current notice version; people who were already signed in see it on their first launch after the update. The welcome carousel is rewritten for PhysioLens and uses a new DataStore key, so existing users see it once too, signed in or not | `AppRouterTest` 29 pass on the device (new case: a signed-in user who has not seen the new welcome gets it before the app). Real app launched on the phone with the existing signed-in account: the notice screen appeared first. Nothing was tapped, so no consent was written to that account |
| T022 | `SafetyFlowTest` | 12 of 12 pass on the phone: gate blocks the app, button disabled until the check is answered and the box ticked, acknowledged opens the app, "Not sure" advice, review mode, pain rating then mild advice with continue, severe advice with no continue, severe symptom, precautions panel with and without items, recovery edit, save and confirmed delete, label over the limit disables save |

Defects found by looking at the screens on the phone, and fixed: pain-level chips and the severe-symptom button had no visible edge, and selected chips were shown by colour only, so selected chips now carry a tick and unselected ones an edge; the "clinician cleared me" label crowded its switch. The old onboarding test expected the dance title and now expects the new one.

Totals after Phase 3: unit suite 829 pass, 0 fail, 0 errors; rules 130 tests (128 pass, 2 todo); device: `SafetyFlowTest` 12, `SettingsSafetyEntriesTest` 2, `AppRouterTest` 29, `AuthScreenTest` 8, `MigrationOnDeviceTest` 1, all pass.

**T020 stays open.** Its two positive controls need the exercise-session rules (T049) and the pain-log rules (T099), which belong to later phases. Phase 3's checkpoint (US3 verified independently) is met for T021-T030.

Limits: the signed-in gate in `AppRouter` is covered by a gate wired the same way in `SafetyFlowTest` and by the real launch, not by an `AppRouter` instrumented test (it needs Hilt). "I'm in pain" and `PrecautionsPanel` are components with no exercise screen to sit in yet; they are wired in by T042 and the exercise detail work. The recovery context and the acknowledgement have not been written to the live project. Nothing is deployed or committed. The phone now shows the new welcome carousel, then the notice, to the signed-in account on its next launch.

## 2026-12-08 - T020 closed; session and pain-log rules added early (T099 done, T049 partly)

At the user's request, T020 was closed now instead of waiting for T049 and T099.

| Item | Change | Evidence |
|---|---|---|
| `firestore.rules` `users/{uid}/exerciseSessions/{id}` | Create only with `consents/safety` present; fixed field list; scores 0-1; reps 0-500 and `repsGood <= repsTotal`; mode `live`, `timer` or `manual`; `painEvents` at most 20; no update; owner read and delete. The start time is only required not to be in the future, because sessions upload from the offline queue | `consent-gate.test.js` |
| `firestore.rules` `users/{uid}/painLogs/{id}` | Create only with the consent present; level an integer 0-10; note at most 500; optional `sessionId`; no update; owner read and delete | `consent-gate.test.js` |
| T020 | The two `todo` controls are now real tests and pass, plus read, delete, no-edit, therapist-claim-cannot-read, and value-limit cases | Rules suite: 134 tests, 134 pass, 0 fail, 0 todo |

Checked: T020 and T099 (the pain-log rules match the matrix and are covered by the tests above). T092 (dedicated `rules-tests/pain-logs.test.js`) stays open.
**Not done: T049 stays open.** The matrix also requires that the exercise is readable by the user. That needs the exercise rules (T052), so it is a `TODO(T052)` comment in the rules and the session test file T035 still has to add that case. Until then a signed-in owner with the consent can create a session that names any exercise id.
Nothing is deployed. The app has no code yet that uploads sessions or pain logs to Firestore, so these rules are tested in the emulator only.

## 2026-12-08 - Phase 4 (US1): live exercise with form guidance, T031-T050 (cloud session, not yet built with Gradle)

**Environment.** This work was done in a cloud session that can read and write the project folder but cannot run commands on the development PC. Its network blocks Google Maven, Maven Central, the Gradle distribution and the Firebase emulator download, so `./gradlew`, the rules emulator and the phone could not be used. What could be run: the Kotlin 2.0.21 compiler bundled with Gradle 8.14.3, JUnit 4.13.2 and Node 22. **No Phase 4 checkbox is ticked**: each task's required verification includes the project build (`./gradlew :app:testDebugUnitTest`), the rules suite or a device run, none of which ran here (AGENTS.md 5.1, section 8).

### What was built

| Task | Change |
|---|---|
| T037 | `APP/exercise/ExerciseReference.kt` (models + `ExerciseReferenceParser`), `PoseLandmarks.kt` (33 MediaPipe names, `PoseSample`, `JointAngles`). Unknown fields ignored; a malformed rep model or rule fails the whole file so the exercise falls back to timer mode. `PoseTemplateJson` gained `internal parseJsonValue` and `fromMap` (no behaviour change; `fromJson` calls them) so the embedded `poseTrack` uses the existing parser. Contract updated with the understood values (`side: either`, `appliesTo: duringRep/atPeak`, defaults) |
| T038 | `RepCounter.kt`: moving-average smoothing, start/peak tolerance zones in either direction, minimum rep time, hold time, gap reset, abort on lost tracking; events for counted, too fast, not far enough, hold too short, hold complete |
| T039 | `FormRuleEvaluator.kt`: 300 ms debounce, 4 s per-rule cooldown, phase scoping, `warn`/`stop` spoil the rep and `info` only cues, asymmetry stop rule, mirrored side, cue text limited to 60 characters |
| T040 | `RangeOfMotionTracker.kt`: per-rep range from the resting start angle to the peak; session `romDegrees` = largest counted range, 1 decimal |
| T041 | `FramingChecker.kt` (required joints visible and inside the image, plain guidance per body part, side choice for `either`) and `posedetection/CentralPersonSelector.kt` (person nearest the centre, larger on a tie) |
| T042 | `LiveSessionEngine.kt` (framing gate 1 s, lost tracking after 0.7 s, resume after 0.5 s back in view, pauses, summary), `ExerciseSessionController.kt` (engine + governor + pain flow + interruptions, no Android), `ExercisePoseDetector.kt` (pose model, up to 2 people), `ExerciseSessionViewModel.kt`, `ExerciseSessionScreen.kt` (camera, rep count with live region, good-form count, cue banner, framing advice, hold timer, pause/resume, finish, "I'm in pain" with the US3 `PainStopHost`, spoken-cues toggle, back asks finish/discard/keep going), `ExercisesRoute.kt` (Exercises tab: list, detail with `PrecautionsPanel`, live or timer, summary) wired into `AppRouter` in place of the Exercises placeholder |
| T043 | `AudioCues.kt` (text-to-speech, tone fallback when no voice), `AudioCuePlanner` in the controller (counts, cues, framing, hold done; nudges at most every 8 s), `ExerciseAudioPreferences` (on by default). Manifest: `TTS_SERVICE` query so Android 11+ can bind to the speech engine. **Deviation:** the toggle is on the Exercises tab header and the session screen, not in Settings (adding it to `SettingsScreen` needs `AppViewModel` wiring; left for the Settings owner) |
| T044 | `TimerSession.kt` (active time without pauses, +/- reps, pain events, manual log) and `TimerSessionScreen.kt` (timer tab and "log afterwards" tab, pain button). Offered for timer-only exercises, when the camera is refused, when the reference cannot load, and when the governor says live feedback is too slow. Timer and manual records store `repsGood` 0 and `formScore` 0 (form was not checked); **later progress views must use `mode == live` for form trends** |
| T045 | `PerformanceGovernor.kt`: average detection time; steps FULL -> REDUCED (150 ms) -> LOW (300 ms) after 3 s slow, back up after 3 s fast; starts at REDUCED without a GPU (`GpuSupport`); one "slowed" notice; timer-mode suggestion after 3 s above 600 ms at LOW. The measured phone (80 ms, T003) stays at FULL |
| T046 | Controller and screen: `ON_STOP` pauses with "Resume / Discard"; resume needs the user back in view; paused time is not counted; leaving the Exercises tab mid-session saves the reps done (nothing is saved for 0 reps) |
| T047 | `ExerciseSessionRecord.kt` (record, clamping to the rule limits, `ExerciseSessionMapper` for Room and Firestore), `ExerciseSessionRepository.kt` (Room first; sync with the session id as document id; on a refused write, asks the server whether the document exists and marks it synced, so a lost reply never sticks or duplicates), `FirestoreSessionStore.kt` (10 s timeout). `AutoRetryUploaderService` now also syncs exercise sessions when the app opens |
| T048 | `SessionSummaryScreen.kt` + `SessionSummaryRows.kt`: reps, good form (live only), time, range of motion, saved-on-phone or saved-to-account, pain advice without diagnosis |
| T050 | `TEST/exercise/NoFrameLeakTest.kt`: scans the frame path (exercise package, `ImageProxyUtils`, pose helper, camera helpers) for file, media store, capture, upload and network APIs; checks the only compression is the in-memory JPEG; checks a saved session holds only numbers and short codes. A planted `FileOutputStream` made it fail (then removed). Design note: the exercise screen converts frames **unmirrored** (`toUprightBitmap`), so MediaPipe LEFT/RIGHT match the user's own sides |
| T031 | Three **synthetic** fixtures (`squat_like.json`, `raise_like.json`, `hold.json`) from `generate_synthetic.py` (stick figure, seeded noise, dropouts, a background person, a 1.5 s absence), each marked `"synthetic": true`. Recorded fixtures with a human count are still needed (fixture README, "Still to do") |
| T035 | `rules-tests/exercise-sessions.test.js`: 18 cases plus 1 `todo` on the app's exact document shape (accepted modes and edge values, offline start times, score/reps/rom/mode/pain/duration limits, required fields, no image/landmark/note fields, null `enrollmentId` refused, no edits or re-creates, owner-only read and delete, therapist claim, other user's path); the readable-exercise case is `todo` until T052 |
| T036 | `ATEST/exercise/LiveSessionTest.kt`: tracking lost shows the pause message and keeps the count, back in view resumes without counting the abandoned rep; interruption dialog; controls present. Drives `ExerciseSessionContent` with a real controller and synthetic landmarks |
| Seed content | `app/src/debug/assets/seed-exercises/` (debug builds only): 3 live demo exercises using the fixture references and 1 timer exercise, each titled "(demo)" and described as not reviewed by a physiotherapist. A release build has no seed assets, so its Exercises list is empty (constitution I). Real content arrives with US8 |

### Checks actually run (cloud session)

| Check | Result |
|---|---|
| Kotlin 2.0.21 compile of all pure Phase 4 sources + tests (Room, `javax.inject`, `runTest` replaced by local stubs) | 0 errors |
| JUnit 4.13.2 on the new tests: `ExerciseReferenceTest` 16, `RepCounterTest` 15, `FormRuleEvaluatorTest` 13, `RangeOfMotionTest` 13, `LiveSessionEngineTest` 14, `ExerciseSessionControllerTest` 9, `ExerciseSessionRepositoryTest` 8, `PerformanceGovernorTest` 8, `TimerSessionTest` 9, `NoFrameLeakTest` 4 | **109 pass, 0 fail** |
| Fixture results | squat 10/10 reps, 8 good (bad reps 4 and 8 flagged); raise 10/10, 9 good, one tracking-lost pause and resume; hold 5/5 with one hold-too-short. Cue for a sustained deviation within 2 s (SC-003 logic); count updates within 1 s of reaching the start (FR-021 logic) |
| Existing tests touched by the `PoseTemplateJson` change: `PoseTemplateJsonTest`, `ExerciseModelsTest` | 18 pass |
| Type check of the Android-side, non-Compose files (`ExerciseSessionViewModel`, `ExerciseViewModels`, `ExerciseCatalog`, `AudioCues`, `ExercisePoseDetector`, `FirestoreSessionStore`) against hand-written API stubs | 0 errors (stubs are assumptions about the real APIs, so this is not a substitute for the build) |
| Seed index and the three seed references parsed | 4 exercises, 3 references valid |
| `node --check rules-tests/exercise-sessions.test.js` | syntax OK; **not run** (emulator download blocked: storage.googleapis.com 403) |

### Not verified (why every Phase 4 task stays unchecked)

1. **Compose screens were not compiled**: `ExerciseSessionScreen.kt`, `TimerSessionScreen.kt`, `SessionSummaryScreen.kt`, `ExercisesRoute.kt` and the `AppRouter` change. Hilt wiring was not processed. Run first: `./gradlew :app:compileDebugKotlin :app:testDebugUnitTest`.
2. Rules: `cd rules-tests && npm test` (JDK 21) for `exercise-sessions.test.js`.
3. Device: `LiveSessionTest` (instrumented) and a real session on the phone with the demo exercises: framing message, counting, a cue, pain button, leaving the app (resume/discard), finish, summary, airplane-mode save then sync (SC-007), spoken cues, TalkBack on the rep count.
4. Manual network trace during a live session for T050 (SC-010).
5. T031 recorded fixtures with a human count (SC-002); T049 readable-exercise rule (T052).

Suggested order to close: build and unit tests -> T037, T038, T039, T040, T041, T032, T033, T034, T045, T047 (unit-verified); rules suite -> T035; device run -> T036, T042, T043, T044, T046, T048, T050; recordings -> T031.

Nothing is committed, deployed or pushed.

## 2026-12-08 - Phase 4: project build and unit suite on the development PC

Run by the user on the development PC after creating `local.properties` (it was missing, so the first attempt stopped at "SDK location not found" before compiling): `.\gradlew.bat :app:compileDebugKotlin :app:testDebugUnitTest` - BUILD SUCCESSFUL. Results read from `app/build/test-results/testDebugUnitTest` (run at 2026-12-08 10:58 SGT): **88 test classes, 938 tests, 0 failures, 0 errors, 0 skipped** (829 before Phase 4 plus the 109 new ones). Every new exercise test class ran: ExerciseReferenceTest 16, RepCounterTest 15, FormRuleEvaluatorTest 13, RangeOfMotionTest 13, LiveSessionEngineTest 14, ExerciseSessionControllerTest 9, ExerciseSessionRepositoryTest 8, PerformanceGovernorTest 8, TimerSessionTest 9, NoFrameLeakTest 4. The Compose screens, Hilt wiring and the `AppRouter` change compiled.

Checked: T032, T033, T034, T037, T038, T039, T040, T041, T045, T047.
- T032 runs against the **synthetic** fixtures; recorded fixtures (T031) are added to the same tests when they exist, and SC-002 is only met then.
- T041, T045: logic unit-verified; the framing message and the "feedback slowed" notice on the phone are checked in the T042 device run.
- T047: Room and Firestore are fakes in the tests (same standard as T024); the real offline-then-sync run (SC-007) is part of the device checks.

Still open: T031 (recorded fixtures), T035 (rules suite not yet run), T036, T042, T043, T044, T046, T048, T050 (device run), T049 (needs T052).

## 2026-12-08 - Phase 4: rules suite on the development PC (T035, T049)

Run by the user: `cd rules-tests; npm install; npm test` (JAVA_HOME set to the Android Studio JBR for that window). Result: **153 tests, 152 pass, 0 fail, 1 todo** (134 before plus the 19 in `exercise-sessions.test.js`: 18 pass and the readable-exercise case is the `todo`). Script exited with code 0.

**T035 stays open**, as T020 did while it had `todo` controls: its description includes the "readable exercise" case, which needs the exercise rules (T052). Every other case it lists (scores, reps, consent) passes. **T049 stays open** for the same reason (`TODO(T052)` in `firestore.rules`). Both can be checked when T052 adds the rule and the `todo` becomes a real test.

## 2026-12-08 - Phase 4: instrumented UI test on the phone (T036)

First run (18:19, user's screenshot): `LiveSessionTest` 2 of 3 passed. `trackingLost_pausesCounting_andSaysHowToResume` failed on `assertTextContains("Paused")`: the rep count checks before it passed, but the `framingMessage` tag was on the banner's `Surface`, which does not merge its child `Text` into its own semantics node, so the node had no text. Fix in `ExerciseSessionScreen.kt` (`Banner`): the test tag moved from the `Surface` to the `Text`. No visible change.

Second run by the user: `.\gradlew.bat :app:connectedDebugAndroidTest "-Pandroid.testInstrumentationRunnerArguments.class=com.example.physiolens.exercise.LiveSessionTest"` on OPPO CPH2293, Android 13. Result file `app/build/outputs/androidTest-results/connected/debug/TEST-CPH2293 - 13-_app-.xml` (2026-12-08 18:20:32 SGT): **3 tests, 0 failures, 0 errors, 0 skipped** (`interruption_asksResumeOrDiscard`, `controls_areThere_andLargeEnough`, `trackingLost_pausesCounting_andSaysHowToResume`).

Checked: T036. The manual device checks for T042, T043, T044, T046, T048 and the network check for T050 are in progress.

## 2026-12-08 - Phase 4: manual device checks on the phone (T044)

Reported by the user after running the debug build on OPPO CPH2293 (Android 13), from the manual checklist:
- Row 9: airplane mode on, short Mini squat session, Finish: summary said "Saved on this phone. It will sync when you are online." - ok
- Row 10: airplane mode off, back to Exercises: the session synced to `users/{uid}/exerciseSessions` - ok (real-device evidence for the T047 offline-then-sync path, SC-007)
- Row 11: Ankle circles (demo, timer): timer counted, + reps, Finish, summary "Mode: Timer" - ok
- Row 12: camera permission denied, start Mini squat: "Camera needed..." with "Use timer instead" - ok

Checked: T044. The user also reported the Mini squat session as done (rows 1-8); per-row results for rows 1-8 and the network check (T050) are still to be confirmed, so T042, T043, T046, T048 and T050 stay open until then.

## 2026-12-08 - Phase 4: remaining manual device checks (T042, T043, T046, T048, T050)

Reported by the user ("all test and all good") for rows 1-8 of the manual checklist and the network check, on OPPO CPH2293 (Android 13), debug build:
1. Camera permission, then "Hold still..." / step-into-view guidance (FR-020)
2. Each squat counted and spoken (FR-021, FR-024)
3. Forward lean shows and speaks "Keep your chest up"; that rep not counted as good form (FR-022, FR-023)
4. Out of view shows "Paused...", counting resumes on return (US1 scenario 4)
5. "I'm in pain" pauses and continues (US3 flow inside the session)
6. Home then reopen shows Resume / Discard (T046)
7. Speaker icon turns spoken cues off and on (T043)
8. Finish shows the summary: reps, good form, time, range of motion (T048)
- Network Inspector during a live session: no image uploads (T050, SC-010), alongside `NoFrameLeakTest` (4 pass in the Gradle unit run above).

These results were reported by the user, not captured as screenshots or logs in the repository.

Checked: T042, T043, T046, T048, T050. Phase 4 now has 17 of 20 checked. Still open: T031 (recorded fixtures with a human count; SC-002), T035 and T049 (readable-exercise rule, needs T052).
