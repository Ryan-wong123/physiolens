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
| First frame after opening the screen | 49 s on the first run after a fresh install (model and GPU delegate load). **Correction 2026-12-09:** it recurs on every cold start, not only after an install (about 50 s on SM-A576B for the exercise session). See "Exercise session start-up" below |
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

> Restored 2026-12-09 (Phase 13 prerequisite audit): the three Phase 4 entries below were written in commit `9d01164` and lost when merge `e8ac39c` kept the other side of `progress.md`; the T036, T042-T044, T046, T048 and T050 checkboxes survived the merge but their evidence did not. Text copied unchanged from `git show 9d01164:specs/001-physio-self-guided-rehab/progress.md`.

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
## 2026-12-08 - Phase 5 (US8): therapist verification, content rules and functions (T051-T055, T057-T059, T063, T149, T151)

**Environment (this session, on the development PC):** JDK 17/23 on PATH, Android Studio JBR 21.0.10 used as `JAVA_HOME` for Gradle and the emulators; Node 24.8.0 (functions `engines` says 22; tests ran on 24); firebase-tools 15.24 (rules-tests `node_modules`). `functions/` and `rules-tests/` had no `node_modules`; installed with `npm ci` from the lockfiles (gitignored). No phone attached; an AVD `Pixel_9_Pro` exists.

**Dependencies checked first:** T014 (exercise and program models, `ExerciseModelsTest` 8 pass) and T007-T012 (claims helpers, role rules, verification rules, storage paths) are checked with evidence above. No blocker.

**Baselines before Phase 5 changes:** functions `npm test` 197 pass, 0 fail; rules `npm test` 153 tests, 152 pass, 0 fail, 1 todo (T035 readable-exercise case); Android `./gradlew :app:testDebugUnitTest` 938 tests, 0 failures, 0 errors.

| Task | Change | Evidence |
|---|---|---|
| T051 | `functions/test/therapistVerification.test.js` (18 tests): App Check and region on both callables, trimmed fields and server time, own-folder document only, length limits, ignored client status/reviewer fields, `already-exists` for pending/verified, suspended cannot resubmit, rejected can, nothing logged; admin only (therapist claim or a `role` token field refused), each decision's status and claim, suspend hides only public content and keeps moderation hides, restore un-hides only suspension hides, all 12 refused transitions, input validation, claim failure leaves status unchanged | 18 pass; failed before T055 existed |
| T055 | `functions/therapist.js` (`submitVerification`, `reviewVerification`, `setPublicContentHidden`), exported as `submitTherapistVerification` and `reviewTherapist` in `functions/index.js` with `enforceAppCheck: true`. The test harness now keeps the options passed to `onCall` and fakes `firebase-admin/auth` (additive; the 197 existing tests still pass) | T051 tests; `node -e "require('./functions/index.js')"` loads with the real SDK |
| T151 | `purgeVerificationDocs` (on decision from `pending`: deletes every file under `verification/{uid}/` and `documentPath`; retried on failure) and `purgeRejectedVerifications` (daily; rejected records 30 days after `reviewedAt`) | `functions/test/therapistRetention.test.js` 9 pass (one defect found and fixed: a restore from suspension was treated as a decision) |
| T053 | `functions/test/exercises.test.js` 24 tests: derived-field defaults, author/createdAt fixed, version never down and bumped on a published content edit, public content of a non-verified author hidden (`suspension`/`unverified`), delete cleans likes, comments, media and reference files, no exercise text logged; like and visible-comment counters for exercises and programs; `programDerivedFields` schedule checks | 24 pass |
| T059 | `functions/exercises.js`: `exerciseDerivedFields`, `exerciseLikeCount`, `exerciseCommentCount`, `programLikeCount`, `programCommentCount`, plus `programDerivedFields`. Registered in `functions/index.js`; dance functions stay until Phase 13 | T053 tests |
| T057, T149 | `scripts/admin/reviewTherapist.js`, `scripts/admin/listPendingTherapists.js`, `scripts/admin/adminContext.js` (Admin SDK from `functions/`), `scripts/admin/review-therapist.md` (granting the `admin` claim with `functions/scripts/bootstrap-admin.js`, listing, deciding, retention) | `functions/test/adminScripts.test.js` 7 pass (argument parsing, same effect as the callable, reviewer must hold the admin claim, pending list oldest first, no Storage access). Usage paths run for real (exit 2 with usage text). **Not run against the live project** (no owner credentials used) |
| T052 | `rules-tests/exercises-programs.test.js` 27 tests, including the case moved from T009 (profile `role: THERAPIST` without the claim cannot create public or published; the claim holder can) | 27 pass. Mutation check: replacing `needsTherapistClaim` with `false` made 2 tests fail; restored |
| T058 | `firestore.rules`: `exercises` (read: author, public+published+not hidden, or `exerciseAccess`; create/update validation of every data-model field, precautions/demo/reference when published, own media and reference paths, version >= old and > old on a published content edit, server fields immutable, claim for public or published; author delete), `programs` (claim for every write, limits that rules can check), `exerciseAccess` and `programAccess` (named patient or therapist read, Functions write) | Full rules suite: 180 tests, 179 pass, 0 fail, 1 todo (the pre-existing T035 case) |
| T063 | `APP/therapist/ExerciseRepository.kt` (save with version bump and change note, publish, unpublish, visibility, delete, demo upload, approve reference, timer only; claim read from a refreshed ID token), `ContentStore.kt` (Firestore, Storage and claims behind interfaces), `ContentMappers.kt` | `ExerciseRepositoryTest` 22 pass (fakes, same standard as T047); server side covered by T052 |

Also added for later tasks (not yet checked): `ReferenceProposal.kt` and `ExerciseReferenceJson.kt` (T054 subject, used by T061/T062): `ReferenceProposalTest` 17 pass, mutation check (start/peak swapped) made 4 fail; `ProgramRepository.kt` (`ProgramRepositoryTest` 8 pass); `ExerciseChangeNotice.kt`, `ExerciseSessionViewModel.keepsCurrentSession` and the patient Exercises tab reading published exercises from Firestore.

**Design decisions (recorded in the contract, data model and matrix):**
- Rules cannot loop over `weeks[].days[].items[]`, so the matrix's "items <= 200, referenced exercises must exist" and the per-item limits are enforced by a new `programDerivedFields` function, which hides an invalid program (`hiddenReason: "invalid"`) until it is fixed. Without it that requirement would have had no server enforcement.
- `hiddenReason` (`suspension`, `unverified`, `invalid`, later `report`) lets a restore un-hide only what a suspension hid; `changeNote` (<= 200) carries the "what changed" text for FR-095; `reviewNote` (<= 300) stores the admin's reason.
- An unverified account may keep private exercise drafts (contract: claim needed only for public or published); programs need the claim for every write (matrix). Authors may delete their own exercises and programs without the claim, so a suspended therapist can still clean up.
- `exerciseDerivedFields` also hides public published content of an author whose verification record is not `verified`: a suspended therapist's ID token keeps the claim for up to an hour.

**Security self-review (constitution II and III; not an independent review):** claims are the only authority (no rule or function reads `users.role`); verification fields are validated server-side and never logged (tests assert it); documents are deleted after a decision; counters, `hidden` and authorship are server-only in rules and re-checked by functions; private content needs an access record; error messages carry no content text. Open: `exerciseSessions` still lacks the "exercise is readable by the user" check (`TODO(T052)`, T049 and T035), which the new exercise rules now make possible; it was left for T049 because adding it would block syncing the debug demo sessions, whose exercise ids have no Firestore document.

## 2026-12-08 - Phase 5 (US8): therapist screens (T056, T060-T062, T064-T066) and checkpoint status

| Task | Change | Evidence |
|---|---|---|
| T056 | `APP/therapist/Verification.kt` (form rules, safe document names, backend: owner read of `therapistVerification/{uid}`, upload to `verification/{uid}/{file}`, `submitTherapistVerification` callable) and `VerificationScreen.kt` (status card, form, optional image/PDF <= 10 MB, refresh re-reads the claim) | `TherapistUiLogicTest` (form limits, safe names, status mapping, when a request can be sent); `TherapistContentUiTest` on the emulator: validation message, send, pending status, rejection reason shown. Not run against Firebase (fake backend, same standard as T024) |
| T065 | `MyContentScreen.kt` + `MyContentViewModel`: exercises and programs with status words (draft/published, public/private, version, why hidden), publish/unpublish, delete with confirmation, verification banner, "New program" only with the claim; replaces the My Content placeholder in `AppRouter` via `TherapistContentRoute.kt` | emulator UI test 2 cases; screenshot read. Defect found and fixed: status shown as disabled chips (low contrast, announced as disabled controls) replaced by full-contrast outlined labels |
| T064 | `ProgramBuilderScreen.kt` + `ProgramBuilderViewModel` (title, audience, body area, 1-26 weeks, week tabs, copy previous week, training days <= 7, rest days, per item sets/reps/hold/rest steppers clamped to data-model limits, progression note, visibility, change note on published edits) over `ProgramRepository` | `ProgramRepositoryTest` 8, `TherapistUiLogicTest` clamping; emulator UI test with the real ViewModel and repository over an in-memory store: add exercise, raise sets, mark Sunday rest, save; stored schedule checked. Screenshot read |
| T066 | Patient side: `ExerciseChangeNotice` + `ExerciseVersionsSeen` (DataStore, ids and versions only), "Updated since you last did it" card and author line on the exercise page; the Exercises tab pins the exercise a session started with; `ExerciseSessionViewModel.keepsCurrentSession`. Therapist side: published edits need a change note and raise the version (T063) | `ExerciseRepositoryTest` (notes, version pin), emulator UI test (card shown, then gone with no note); screenshot read. Program change notices to patients are T075 (US2) |
| T060 | **Left open.** `ExerciseAuthoringWizard.kt` + `ExerciseEditorViewModel` (5 steps adapted from the dance upload wizard; reuses `VideoCompressor` and `LocalVideoFrame`; demo uploaded to `exerciseMedia/{uid}/{id}/demo.mp4` on save; blank list entries dropped) | Emulator UI test walks all steps and checks the stored fields and the publish checklist; two copy defects found and fixed ("1 steps", disabled buttons without a reason). **Not verified:** picking, compressing and uploading a real demo video (no video on the emulator, no Firebase) |
| T061 | **Left open.** `ExerciseReferenceWorker.kt` (on-device analysis of the cached demo with the existing `VideoPoseTemplateGenerator`, 10 fps, local draft only, nothing uploaded before approval; new "Exercise analysis" notification channel) + `ReferenceProposal.kt` | `ReferenceProposalTest` 17 on synthetic tracks. **Not verified:** the worker on a real demo video and MediaPipe |
| T062 | **Left open.** `ReferenceReviewScreen.kt` + `ReferenceReviewViewModel` (angle chart with draggable start/peak lines and slider alternatives, live rep preview, human count, approval only when >= 10 human-counted reps and within 10 %, timer only) | Emulator UI test with a synthetic proposal: approve disabled at 9 and at 13, enabled at 10; timer only. **Not verified:** a proposal from a recorded demo (SC-002 requires recorded repetitions) and the approved file written to Storage |

Also: the patient Exercises tab now reads public, published, not hidden exercises from Firestore (plus the debug demo exercises), with an error state and retry.

**Checks run (this session):**
- Android unit suite `./gradlew :app:testDebugUnitTest`: 994 tests, 0 failures, 0 errors (938 before Phase 5).
- Functions `npm test`: 254 pass, 0 fail (197 before).
- Rules `npm test` (JDK 21): 180 tests, 179 pass, 0 fail, 1 todo (T035 readable-exercise case).
- Emulator `Pixel_9_Pro` (headless, API of that AVD), `adb shell am instrument`: `TherapistContentUiTest` 9 of 9 pass (three runs while fixing; test-only fixes: content description lookup; screen fixes: merged semantics on the status, problems and change-notice cards so TalkBack reads each as one).
- Full instrumented suite on the emulator: **stopped part-way** (the emulator was ended by the host for low memory). Before that: AppRouterTest 29, SafetyFlowTest 12, AuthScreenTest 8, SettingsSafetyEntriesTest 2, SettingsScreenTest 17, MigrationOnDeviceTest 1, LeaderboardScreenTest 20, group tests and others passed. **Pre-existing failures** in files Phase 5 does not change: `LiveSessionTest.trackingLost_pausesCounting_andSaysHowToResume` (T036, never passed on a device), `OnboardingScreenTest` 2 cases (expect the old dance copy), `UserProfileScreenTest.likedTab_withNoLikes_showsEmptyState`. Not run: videouploads and weeklychallenge instrumented classes.

**Checkpoint "US8 verified independently": not met.** It needs a real end-to-end run (therapist verified by an admin, uploads a demo, approves a reference, publishes an exercise and a two-exercise program, a patient sees and starts them) against the Firebase emulators or a test project, and T060-T062 on a real demo video. Program visibility to patients (US8 scenario 4) also needs US2 browse (T070) and US9 access records.

**Next:** run the US8 end-to-end scenario (quickstart 5 and 6) with a recorded demo of 10+ reps; then close T060-T062. T049 and T035 can now add the readable-exercise session rule (decide first how debug demo sessions sync). Fix or update the three pre-existing instrumented failures under their own tasks.

## 2026-12-08 - US8 end-to-end on the Firebase emulators and the Pixel_9_Pro AVD (T060, T061, T062; checkpoint)

**Setup.** Firebase emulators (Auth, Firestore, Storage, Functions; `firebase.emulators.json`, project id `chorevo-dea05`, all 24 functions loaded; no Pub/Sub emulator, so scheduled functions such as `purgeRejectedVerifications` did not run). AVD `Pixel_9_Pro`, API 35, 2 GB RAM, headless. The app was built **before** the AVD started (Gradle plus the AVD exhausted memory earlier), with the new debug-only switch `-Pphysiolens.useEmulators=true` (`app/src/debug/.../FirebaseEmulators.kt`, a release no-op, debug-only cleartext to 10.0.2.2). The AVD was stopped for the one rebuild in this run. The UI was driven through `adb` and the accessibility tree, and screenshots were read at each step (kept in the session scratchpad, not in the repository).

**Demo video.** `knee_hug_12reps.mp4`: lying knee-to-chest, 54 s, three-quarter view, 12 repetitions by the user's count. **It is a 2-repetition stock clip looped 6 times**, so it holds 2 distinct repetitions repeated, not 12 independent recorded ones. The rep-count result below is therefore weak evidence for SC-002 and does not replace recorded fixtures (T031) or a real therapist demo.

| Step | Result |
|---|---|
| Therapist signs up (Physiotherapist chip), acknowledges the notice, picks a username | passed; My Content shows "Verify your account…", New program disabled |
| Verification request from the app (T056) | **First attempt failed**: in emulator mode no App Check provider was installed and the callable's `enforceAppCheck` refused it. Fixed in the debug emulator wiring only (local unsigned token); the function is unchanged. Second attempt: `therapistVerification/{uid}` pending, screen "Waiting for review" |
| Admin via scripts against the emulators: `bootstrap-admin.js`, `listPendingTherapists.js`, `reviewTherapist.js … verify` | **Defect found and fixed**: `scripts/admin/adminContext.js` asked for the default Storage bucket, which exists only inside Cloud Functions, so both scripts crashed outside them (the fakes in `adminScripts.test.js` could not show it). The bucket is now named and created lazily. After the fix: the list showed the request, verify set the status and the `therapist` claim, and the list was then empty. T057 and T149 stay checked on this re-verification |
| App refreshes the token (Check status again) | "Verified. You can publish…" |
| Wizard (T060): title, body area, goal, purpose, 3 steps, mistake, precaution, Everyone; demo picked in the system photo picker, compressed, previewed | passed. **First Save failed**: the repository reads a new id before creating it, and the exercise read rule refused a missing document (neither the unit fakes nor the rules tests combined the two). Fixed in `firestore.rules` (a missing id is readable by a signed-in user) with a regression test in `rules-tests/exercises-programs.test.js`. Save then uploaded `exerciseMedia/{uid}/{id}/demo.mp4` and created the draft. (One step's text was merged by the test driver, not the app, and was corrected in the wizard.) |
| Worker (T061) | **First run failed**: the APK was installed with the AVD's primary x86_64 ABI and MediaPipe Tasks Vision has no x86_64 library (`UnsatisfiedLinkError`); the app showed the failure and offered timer only. Reinstalled with `--abi arm64-v8a` (ARM translation): the analysis finished in about 9.5 minutes, as a local draft only, nothing uploaded |
| Proposal and review (T062) | Primary joint **left elbow** (start 164°, peak 88°, tolerance 11°, min rep 1.3 s, no hold); the angle chart shows 12 dips in 6 identical pairs (the loop). Rep preview **11**; human count 12 → "within 10%", Approve enabled; approved. Reference `exerciseRefs/{id}/v1.json` (792 KB, 547 frames at 10 fps, approvedBy the therapist, camera tip stored); exercise `feedbackMode: live` |
| Publish the exercise; second exercise (timer only, same demo file reused, titled as test data); publish | passed; both Published, Public, not hidden after `exerciseDerivedFields` |
| Program (T064): 2 weeks, week 1 day 1 with both exercises (3×10 and 2×10), Sunday rest, week 2 copied, progression note, Everyone; publish | passed; stored schedule checked in Firestore; `programDerivedFields` left it visible |
| Patient signs up and acknowledges the notice; Exercises tab | both therapist exercises listed (plus the debug-only demo seeds); the detail shows author, steps, mistakes, precautions |
| Patient starts the live exercise | reference downloaded and parsed from the Storage emulator, camera granted, live screen with the therapist's camera tip and the counter (AVD virtual scene, no person); Finish saved a 0-rep `live` session with `exerciseVersion: 1`, synced to Firestore |
| Patient and the program | no patient program screen exists yet (US2, T070-T073). With the patient's ID token: `get programs/{id}` 200, the public library query returns it, creating a program 403 |

**Quality findings (new tasks):** T154: the proposer chose the elbow, not the hip, and the review screen cannot change the primary joint or edit or remove form rules, so a patient could count "reps" with the arms alone. T155: the proposed rule measured the resting leg's shoulder-hip-knee angle but was cued "Keep your back straight". As the test therapist I approved the proposal anyway so the rest of the flow could run; this reference is emulator test data only. Also seen: the patient list shows raw body-area codes ("HIP"), for T107.

**Ticked:** T060, T061, T062 (their stated criteria passed in this run, with the caveats above).

**Checkpoint "US8 verified independently": met for what US8 delivers.** A verified therapist uploaded a demo, approved a live reference, and published an exercise and a two-exercise program; a patient saw and started the exercise. Starting a *program* in the app needs the US2 screens (T070-T073); at the data level the patient can read and find the published program.

**Checks after the run:** rules suite 181 tests, 180 pass, 0 fail, 1 todo (the T035 case); functions 254 pass; Android unit suite 994 pass (run before the App Check change, which is debug-source only); `compileReleaseKotlin` and `compileDebugKotlin` clean. Nothing committed, pushed or deployed.

## 2026-12-08 - T154, T155 and the second US8 end-to-end run (hip chosen)

### T154 and T155 (tests first)

| Task | Change | Evidence |
|---|---|---|
| T154 | `ReferenceProposal` now carries `candidates` (every joint chain that moved at least 30° and could be fitted, each with its own rep model, chart series and preview count, largest movement first) and `steady` statistics; `withPrimary(joints)` switches the count to another candidate and proposes form rules again for it. `RuleEdits` (cue trimmed to 60 characters, range kept within 0-180 with min below max, remove, approval blocked while a cue is empty). Review screen: "Joint to count" chips ("Right hip · moves 51° · counts 12"), and a "Form checks" section where each check shows what it watches, an editable cue, a range slider and "Remove this check"; approval uses the edited checks. While typing, the cue is kept as typed and trimmed on approval (trimming each keystroke would have eaten the spaces between words; caught before it ran) | `JointChoiceAndCuesTest` 10 (written first; did not compile before the implementation): on a synthetic lying knee-hug skeleton the default is the elbow, the hip and knee are offered with their own previews, choosing the hip gives a hip model that counts 10 of 10 and moves the chart, a joint not offered is refused, rules are proposed again on the chosen side; rule edits. Emulator UI test `therapistChoosesTheHipThenEditsAndRemovesAFormCheck` (edit cue, remove check, choose hip, preview 10, approve enabled) passes; the class 10 of 10 |
| T155 | `ReferenceProposer.cueFor(joints)` names the measured joint and side ("Keep your left hip steady", "Keep your right knee steady"); `rulesFor` only proposes a steadiness rule on the primary joint's side, so the resting leg is no longer a check for the moving side | `JointChoiceAndCuesTest` cue and side cases; `ReferenceProposalTest` now pins the squat cue and asserts no rule for a right-side squat whose still leg is the left one. Mutation: removing the side filter made 2 tests fail; restored |

Trunk: no joint chain the app measures is a pure trunk angle (shoulder-hip-knee is the hip), so "moving side or the trunk" is implemented as "same side as the primary joint".

### Second end-to-end run

Same setup as the first run (Firebase emulators with `firebase.emulators.json`, fresh data; AVD Pixel_9_Pro, API 35, 2 GB, headless; app built with `-Pphysiolens.useEmulators=true` **before** the AVD started and installed with `--abi arm64-v8a`). Same demo: `knee_hug_12reps.mp4`, **a 2-repetition stock clip looped 6 times** (12 by the user's count), so the counts below come from 2 distinct repetitions repeated and are weak evidence for SC-002.

| Step | Result |
|---|---|
| Therapist signs up, verification request from the app; admin claim, list and verify with the scripts against the emulators | passed first time (the fixes from the first run hold) |
| Wizard: exercise with 3 steps, a mistake, a precaution, Everyone, demo picked, compressed and uploaded | Save passed first time (the missing-id rule fix holds) |
| Worker (T061) | analysis about 9.5 minutes under ARM translation; local draft only |
| Review default (T154) | Primary joint left elbow; offered joints: Left elbow moves 76° counts 11, **Right hip moves 51° counts 12**, Left ankle moves 48° counts 5, Left shoulder moves 42° counts 15, Right ankle moves 41° counts 11 |
| **Choose the hip** | Primary joint Right hip; chart shows 12 dips (start 94°, peak 44°: angles in the image plane of a three-quarter view, smaller than true hip flexion); one check on the right side: "Watches the right knee angle: 11° to 60°", cue **"Keep your right knee steady"** (T155) |
| **Rep preview vs 12** | **12 of 12** (elbow default had given 11); with the human count 12: "within 10%", approved |
| Reference file `exerciseRefs/{id}/v1.json` | `RIGHT_SHOULDER, RIGHT_HIP, RIGHT_KNEE`, start 94, peak 44, tolerance 8, min rep 1.8 s, side right; rule `RIGHT_HIP, RIGHT_KNEE, RIGHT_ANKLE` 11-60° "Keep your right knee steady" (warn); framing required joints = the hip chain; camera tip stored; 547 frames, 792 KB; approvedBy the therapist |
| Publish; second exercise (timer only, same demo file, titled as test data); program 2 weeks with both exercises (3×10, 2×10), Sunday rest, week 2 copied; publish | passed; stored schedule checked (both items at exercise version 1) |
| Patient signs up; Exercises tab | both exercises listed; detail shows the author |
| Patient starts the live exercise | reference loaded, camera granted, live screen with the camera tip and counter (AVD virtual scene, no person); Finish saved a 0-rep `live` session with `exerciseVersion 1`, synced |
| Patient and the program | `get programs/{id}` 200, public library query returns it, creating a program 403 (no patient program screen yet: US2) |

**Defects found in this run, fixed and regression-tested (AVD stopped for the rebuild; Firebase data kept):**
1. **A second "New exercise" (or "New program") in the same session reopened the previous one at its Review step**: binding with no id was treated as already bound. Fixed with a per-tap session key from `TherapistContentRoute` (saved across rotation). `EditorSessionTest` (2 cases; did not compile before the fix). Checked on the device afterwards: New exercise, type a title, Close, New exercise → blank, step 1. In the run, the stale screen plus keystrokes from the test driver triggered "Generate from demo" a second time (10:49); the extra analysis only rewrote the local draft, and the approved reference was not touched.
2. **Dragging the start and peak lines together gave start = peak = 180°**, which the reference format refuses. `sanitized()` now returns null for such an edit and the screen keeps the last valid model (approval had stayed blocked because the preview then counted 0, so no invalid file could be written). `EditorSessionTest` case.
3. Not reproduced: once in this run, after my driver's swipes landed on the chart and a typed "12" found no field, the joint choice showed the elbow again. Idle time, scrolling, chart drags and the same gestures replayed all kept the hip; the app process did not restart. Recorded as an open observation (no task) because the driver may have activated the elbow chip with keystrokes.

**Ticked:** T154, T155. **T061 and T062 stay ticked** (both passed again in this run).

**Checkpoint "US8 verified independently": met** for what US8 delivers, as in the first run, now with the hip as the counted joint and the preview matching the human count (12 of 12). Starting a program from the app needs the US2 screens (T070-T073).

**Checks after the run:** Android unit suite 1007 tests, 0 failures (994 + 10 T154/T155 + 3 regressions); `TherapistContentUiTest` 10 of 10 on the AVD (before the session-key fix, which it does not cover; checked on the device by hand); rules 181 tests, 180 pass, 0 fail, 1 todo (T035 case); functions 254 pass; `compileReleaseKotlin` clean. No Gradle build ran while the AVD was up. Nothing committed, pushed or deployed.

## 2026-12-08 - Phase 6 (US2): choose a program and follow today's plan

**Built:** program browse and detail, enrollment (snapshot of the program, restart and "move to new version" each create a new enrollment and end the old one), completion-driven `ScheduleResolver` (next unfinished training day; rest weekdays; no penalty after a break), Home "today's plan", pause / resume / stop / restart / choose another, "what changed" dialog, `enrollments` rules. Starting an exercise from the plan opens the same guided flow and saves with the enrollment id. Docs updated: `data-model.md` (Enrollment), `contracts/firestore-access-matrix.md`, `research.md` R5 ("As built").

**Ticked:** T067, T068, T069, T071, T072, T074, T076.
**Ticked after on-screen check (same day):** T070, T073, T075 (see below).

**Evidence**
| Check | Result |
|---|---|
| Android unit suite (`:app:testDebugUnitTest`) | 1086 tests, 0 failures (new in `program/`: ScheduleResolver 23, ProgramChange 9, EnrollmentRepository 24, EnrollmentViewModel 23) |
| Rules suite (emulators, JDK 21) | 196 tests: 195 pass, 0 fail, 1 todo (T035, Phase 4); `enrollments.test.js` 15 of 15 |
| Rules mutation check | removing `startableProgram` and the status-only `affectedKeys` restriction made 3 enrollment tests fail; rules restored from backup (diff = the 49-line enrollments block) |
| `TodayPlanTest` on a physical phone (R5GL43QPYMB) | 11 of 11 after fixing two test assertions that needed `substring = true` (test bug, not app) |
| `compileDebugKotlin`, `compileDebugAndroidTestKotlin` | clean |

Earlier full-suite attempts failed for environment reasons (Kotlin incremental cache corruption; emulator ports in use), not test failures; re-run after clearing the cache passed.

**Known limitations**
- Plan progress is derived from sessions saved on this phone (Room). There is no restore from the cloud, so a new device or reinstall restarts at day 1. Candidate follow-up task (next unused ID is T156).
- FR-035 "repeat": provided as per-exercise "Do it again" plus "Start this program again", not "repeat a day".
- Moving to a new program version happens when the person accepts, not at a day boundary.
- Starting an exercise offline still needs the catalog (Phase 4 limitation).
- `FirestoreEnrollmentStore` has not been exercised against the emulator or a device with real writes.
- Not run: release compile; nothing committed or deployed.

### On-screen check of T070, T073, T075 (physical phone R5GL43QPYMB, 1080x2340, dark theme)

The deployed Firebase project refused the public programs and exercises reads (`PERMISSION_DENIED` in logcat: the rules deployed there do not match this repo's), so the screens showed their error state against the live backend. Nothing was deployed. The check was done against the local Firebase emulators instead: debug build with `-Pphysiolens.useEmulators=true -Pphysiolens.emulatorHost=localhost` (new debug-only Gradle property, default `10.0.2.2`), `adb reverse` for ports 9099, 8080, 9199, 5001, one published program and two exercises seeded with the admin SDK. The normal build (emulators off) was reinstalled afterwards.

| Task | What was seen |
|---|---|
| T070 | Browse card: title, audience, "Knee · 2 weeks · 2 exercises", "By physio_amy, physiotherapist". Detail: who it is for, how it progresses, every week and day with targets ("Heel slide: 2 x 8, hold 5 s"), rest day, not-medical-advice line, large Start button and Back, all reachable above the floating nav bar after scrolling. Error state ("Programs could not be loaded", Try again) also seen. |
| T073 | "Today", program title, "Week 1 of 2 · Day 1", pain safety line, one card per exercise with the target in words, "Not started: 30 reps to do", Start; options below (Pause, Start again, Choose a different program). |
| T075 | After publishing version 2 (author note + lower week 1 reps) the dialog appeared on opening the app: author's note, "Week 1, day 1: Sit to stand 3 x 10 -> 2 x 8" per changed day, "You keep your place", Later and Use the new plan. The plan stayed unchanged behind it with an update banner. Use the new plan switched the plan to 2 x 8 / 16 reps. |

**Observations (not Phase 6 defects):**
- The progress bar track on the plan cards is a dim maroon on the dark background (low contrast); the "Not started / Done" text carries the state. Worth a theme check in the Phase 11 accessibility pass.
- The existing "Choose a username" prompt opens over Home for a new account. Not tested further.
- Not checked on screen: a finished day, rest day, paused and welcome-back states (covered by `TodayPlanTest`, 11 of 11 on this phone).
- Left running by me: the Firebase emulator processes (stopping them was not permitted from here).

## 2026-12-08 - Phase 7 (US9): therapist links, consent-scoped summaries, assignment (in progress)

**Done and verified: backend, rules, Android logic.** T077-T080, T082-T086 ticked. All T077-T090 ticked. T088 verified by a UI test of the invite code and QR (phone); T090 by `TherapistChannelTest` (channel exists, HIGH importance, chosen by push type) plus the function tests of the neutral payload. A real FCM push to a device was not sent.

**What was built**
- `functions/links.js`: `createTherapistInvite` (8-character code, 7 days, max 20 open), `acceptTherapistLink` (patient's choices, default none), `assignProgram` (snapshot enrollment, per-patient adjustments, ends the patient's other open enrollments, records `assignment` on the link), `updateAssignment` (note, active, paused, ended), `accessOnAssignment`. All callables `enforceAppCheck: true`, generic errors.
- `functions/summaries.js`: `summaryFromSession`, `summaryFromPainLog`, `summaryFromLink`; only shared categories are written; the summary is deleted when the link ends or nothing is shared.
- `functions/painAlert.js`: level >= 8 or a severe pain event, only when the link is active and the patient opted in, 3 per patient per day, neutral wording (username only).
- `firestore.rules`: `therapistInvites` (clients never write), `therapistLinks` (patient edits sharing and may end; therapist may only end; no re-activation), `patientSummaries` (read by the link's therapist while the link is active, re-checked on every read).
- App (`therapist/`): `TherapistLink.kt`, `LinkRepository.kt`, `LinkViewModels.kt`, `PatientLinkScreen.kt`, `MyPatientsScreen.kt`, `PatientDetailScreen.kt`, `AssignProgramScreen.kt`, `LinkRoutes.kt`; "My therapist" button on Profile for patients (`Screen.MY_THERAPIST`); "Assigned by @name" and the therapist's note on Today's plan, with the self-only actions (pause, restart, choose another, stop, resume) hidden for therapist plans; `InviteQr.scanRaw`; a `therapist_updates` notification channel chosen by push `type` (`assignment_update`, `pain_alert`).

**Verification actually run**
| Check | Result |
|---|---|
| `node --test` in `functions/` | 316 pass, 0 fail (links 32, summaries 19, painAlert 11) |
| Rules suite (emulators, JDK 21, `--test-concurrency=1`) | 220 tests: 219 pass, 0 fail, 1 todo (T035, Phase 4); `therapist-links.test.js` 24 tests, mutation checked |
| `:app:testDebugUnitTest` | 1108 tests, 0 failures, 0 errors; `LinkTest.kt` adds 22 (11 repository and code tests, 11 view model tests) |
| `compileDebugKotlin`, `compileDebugAndroidTestKotlin` | clean |
| `LinkAssignTest` (3 tests) on the phone R5GL43QPYMB | First attempt failed only because the phone was locked ("No compose hierarchies found"). After unlocking: OK, 3 of 3 (patient links, shares only what is on, ends the link; therapist detail shows only shared categories; assign with a per-patient change). |

**Not verified / limitations**
- On-screen check of the new screens and of the `assignment_update` / `pain_alert` push on a device: not done.
- The Phase 7 rules and functions are NOT deployed (rules and functions need a separate authorization). Linking on the live backend will fail until they are.
- The therapist UI changes the note and the state of an assignment; it does not re-adjust the schedule after assigning (assign again instead).
- The invite document is written by a function only (the access matrix row said "verified therapist create"; the matrix is updated to match).
- Candidate follow-up: the link list reads on demand; there is no live update when a patient changes sharing while the therapist is on the screen.

**Deployed (2026-12-08, authorised by the user): `chorevo-dea05`** Firestore rules and the eight new functions only (`createTherapistInvite`, `acceptTherapistLink`, `assignProgram`, `updateAssignment`, `accessOnAssignment`, `summaryFromSession`, `summaryFromPainLog`, `summaryFromLink`); all created successfully. No existing function was redeployed. The CLI first timed out reading the functions code; it worked with `FUNCTIONS_DISCOVERY_TIMEOUT=120`. The deployed callables have not been called from the app against the live project; the first live check is still to do. Instrumented tests after this: `LinkAssignTest` 4 of 4 and `TherapistChannelTest` 1 of 1 on the phone. Nothing committed.

**Live check on the phone against `chorevo-dea05` (2026-12-08, signed in as an existing patient account):** Profile shows the new "My therapist" button; the screen loaded the patient's links under the deployed rules ("You are not linked with a physiotherapist"); a made-up code returned "That code was not found" (the deployed `therapistInvites` read rule answered; nothing was written or linked). NOT done: creating an invite, accepting it, assigning a program, and receiving a real push. Those need a verified therapist account on the live project, and signing in or creating one means entering a password, which I do not do. Still open: the first live end-to-end link and assign run, and a real FCM push.

**First live link-and-assign run on `chorevo-dea05` (2026-12-09, phone R5GL43QPYMB; test accounts physio3 = therapist, patient1 = patient; the user typed every password)**

| Step | Result |
| --- | --- |
| Therapist verification | The review script needed owner credentials (`gcloud auth application-default login`) and an admin uid; `functions/scripts/bootstrap-admin.js` granted the `admin` claim to the reviewer, then `reviewTherapist.js` verified physio3. After sign-out and sign-in the app shows "Verified physiotherapist". |
| Missing deployments found | `submitTherapistVerification` and `reviewTherapist` (and `purgeRejectedVerifications`) had never been deployed, so the Verify form failed; deployed. `purgeVerificationDocs` is NOT deployed: it has a retry policy and Firebase needs `--force` for that (billing risk), not authorised. The six exercise/program count and derived-field triggers are also not deployed. |
| App Check | The debug build could not get a token (403), so every enforced callable was rejected (`app: MISSING`). The phone's debug token was added in the Firebase console (App Check, Manage debug tokens). The app itself still shows "Not registered" in App Check; a release build needs Play Integrity registered. |
| Storage rules | The live bucket still had the 6 Dec rules with no `exerciseMedia` rule, so saving an exercise failed with 403. A diff showed the repo file only adds rules (`exerciseMedia`, `exerciseRefs`, `verification`); deployed. Saving then worked. |
| Authoring | Exercise "exercise1" and program "TEST Knee basics" (private to my patients) created and published in the app. |
| Invite and accept | `createTherapistInvite` returned a code; patient1 accepted with all four categories and alerts on. Link `active`; `summaryFromLink` wrote `patientSummaries/{linkId}` within about 6 s. |
| Assign | `assignProgram` ran with App Check VALID; `assignment` is on the link; `accessOnAssignment` created 2 access records (program and exercise). Patient side shows "Assigned by @physio3" with the note, the exercise, and the therapist-managed text. |
| updateAssignment | Editing the note ran with App Check VALID and the app showed "The patient was told their plan changed." |
| Push | The function sent nothing: push tokens are stored under the signed-in user and removed at logout, and patient1 was signed out (0 tokens). The device half was checked separately: the exact payload (`PhysioLens`, "Your physiotherapist updated your plan.", `type: assignment_update`) sent by FCM from the Admin SDK to the phone's live token arrived on channel `therapist_updates` at importance High with that title and text. |

**Closed 2026-12-09:**

- Function push in one run: patient1 had no token, so a clearly labelled stand-in token (the phone's live token, `standIn: true`) was written under patient1, physio3 saved a note, and "Your physiotherapist updated your…" arrived on channel `therapist_updates`. The stand-in was deleted (patient1 has 0 tokens).
- `pain_alert` push: a severe test pain log (level >= 8) produced the push on the therapist's phone on `therapist_updates`; the test log and `painAlertCounts` doc were deleted.
- Live link list: `MyPatientsViewModel.refresh()` re-reads links every 15 s while the screen is visible (`LinkRefresh.INTERVAL_MS`), silently, and refetches the open patient's summary when sharing changes. Unit tests `aRefreshPicksUpNewLinksAndSharingChangesWithoutASpinner` and `aFailedRefreshKeepsWhatIsOnScreenAndShowsNoError` pass (13 in `LinkViewModelsTest`). On the phone, sharing was changed from the Admin SDK (stand-in for the patient) and the list changed from four categories to "Shares: adherence" within 22 s with no interaction; sharing was then restored.
- Rules-test todo: session create now requires a readable exercise (T049 ticked); 225 pass, 0 fail, 0 todo. Not yet deployed to `chorevo-dea05` (needs authorization).

**Also closed 2026-12-09:** `LinkAssignTest` ran on the phone (SM-A576B), 4 of 4 passed. `firestore.rules` with the readable-exercise check was deployed to `chorevo-dea05`; as patient1 on the phone, a Timer session on "exercise1" from Today showed "Saved to your account", the `exerciseSessions` doc exists in Firestore (mode `timer`), and `summaryFromSession` updated the patient summary (`completedDays` 1). The seven functions that were missing (`purgeVerificationDocs` with `--force`, and the exercise and program derived-field, like-count and comment-count triggers) were deployed; none was exercised live.

**Not done:** nothing committed. Test data left in the live project: accounts physio1, physio3, patient1, the invite, link, enrollment, exercise "exercise1", program "TEST Knee basics" and the App Check debug token "my phone".

## Phase 8 (US4, pain and progress) - done except T152 consistency part, 2026-12-09

Done and verified:

| Task | Evidence |
|---|---|
| T091 | `app/src/test/.../progress/TrendsTest.kt`, 20 tests pass: the rule (rise of 2 or more across the latest 3 sessions that have a pain figure; fewer than 3, flat, falling, skipped sessions, order, only the latest run), per-day pain, form and adherence for week, month and all time, period edges, local-day near midnight, pain-log clamping and the Firestore field set. |
| T092 | `rules-tests/pain-logs.test.js`, 11 tests; whole rules suite 236 pass, 0 fail, 0 todo. Covers consent, owner only, level 0 to 10 integer, note 500, required fields, no extra fields, future time, no edits, owner delete. |

Checked on the phone (SM-A576B, patient1) 2026-12-09:

- `PainLogTest` 7 of 7 passed. Skippable post-session prompt, pain log from Progress, trends for week/month/all, History list, delete of a pain log (cloud `painLogs` 0 afterwards) and delete of a session (cloud `exerciseSessions` 2 to 1) all worked.
- Found and fixed on device: Form quality showed 0% for a timer session (typed-in reps), so `formSeries` now counts live camera sessions only (test added); pain chips had no outline on the dark dialog, so a border was added and confirmed visually.
- T094 to T098 are ticked. T152 stays open: the consistency-record recompute needs `consistencyFromSession` (T102, Phase 9); summary recompute and delete rules are done.

Unit suites for progress and exercise re-run after the fixes: pass. Earlier full runs: app 1145, functions 322, rules 236, all pass.

Known gaps: `functions/summaries.js` still counts non-live sessions in formQuality (changing it needs a deploy, not authorised); no cloud-to-local download after a reinstall; the dance `analytics/` composables were not moved (left for cleanup). Nothing committed.

### Phase 8 follow-ups closed, 2026-12-09

- **T152 closed.** `functions/consistency.js` adds `consistencyFromSession` (part of T102): rebuilds `users/{uid}/consistency/current` (streak, bestStreak, weekPlanned, weekCompleted, milestones) from the person's sessions and enrollments on every session create or delete; rest days skip, a day counts once however many sessions it holds, bad clock data is ignored, unchanged records are not rewritten, a deleted account is left alone. `consistency.test.js` 17 pass; `deletionRecompute.test.js` still passes. T100 and T103 ticked (`rules-tests/consistency.test.js`, owner read, no client write). **T102 stays open: `weeklyGoals` is not built.**
- **Form quality fix:** `functions/summaries.js` now counts only `mode: live` sessions in the therapist's form quality (test added). Functions suite 340 pass; rules suite 239 pass; app unit tests 1151 pass.
- **Deployed to `chorevo-dea05` (authorised by "do it"):** `firestore.rules`, new `consistencyFromSession`, updated `summaryFromSession` and `summaryFromPainLog`. Live check as patient1: a session written with the Admin SDK produced `consistency/current` with streak 1, weekPlanned 5, weekCompleted 1.
- **Restore after reinstall:** `restoreFromCloud` on `ExerciseSessionRepository` and `PainLogRepository` (called from Progress and the Exercises list) brings back sessions and pain logs the cloud has and the phone lacks, as synced rows; 5 new unit tests pass. On-device check: see the next entry.
- **Restore checked on the phone (SM-A576B, patient1):** with the app's local database deleted, opening Progress brought the cloud session and pain log back (form quality 90%, pain 2.5, active 1 of 7 days). My test session and pain log were then deleted from the cloud with the Admin SDK, and the consistency record stayed at streak 1 (the earlier timer session is on the same day, so the figures are correct and the record was left unwritten); the temporary check script was removed.

## Phase 9 (US5) in progress, 2026-12-09

- **Built:** `ReminderPlan` (daily, per-program rest days, off), neutral notification text with a private lock-screen version, `ConsistencyCard` on Progress and Profile, `weeklyGoals` callable (App Check enforced, `invoker: "public"`).
- **Checks:** app unit tests 1170 pass; functions 342 pass; rules 239 pass.
- **Deployed (authorised "deploy it"):** `weeklyGoals`. The first revision returned 401 until `invoker: "public"` was set; then App Check was MISSING until the phone's new debug token was added in the console ("my phone 2"). After that the function log showed app VALID, auth VALID.
- **Checked on the phone (patient1):** consistency card on Progress and Profile shows "1 day in a row", "This week: 1 of 5 planned days", "Rest days do not break your streak", no ranking.
- **T104 checked on the phone (SM-A576B, patient1):** with push on and the exact-alarm permission granted, the app armed `ReminderReceiver` for the set time (09:00 by default; plan "program::", no rest days, nothing done). At 07:05 the alarm fired and posted id 1001 with title "PhysioLens", text "Your exercises are ready when you are.", visibility PRIVATE and a public version with no text; the locked screen showed no notification content.
- **Rest-day skip checked on the phone:** with Wednesday set as a rest day on patient1's test enrollment (Admin SDK, week 1 `restDays` `[2]`), Home showed "Rest day", the stored plan became `program:2:` and the alarm moved from Wed 09:00 to Thu 10 Dec 09:00. Restoring `restDays` to `[]` moved it back to Wed 09:00 and the plan to `program::`. Enrollment left as it was.
- **Not checked on the device:** the done-today skip (covered by `ReminderScheduleTest`, 15 tests).
- **Ticked:** T101, T102, T104, T105. **Phase 9 closed.** Left on the phone: push on, alarms permission on, reminder 9:00 AM, screen timeout 5 min (original not recorded).

## Phase 10 (US6), 2026-12-09

- **Built:** library with search, body area, goal and difficulty filters and a result count (`ExerciseLibraryScreen.kt`, `ExerciseBrowse.kt`); detail with difficulty, author and update date, demo video, steps, purpose, mistakes and precautions (`ExerciseDetailScreen.kt`); `DemoPlayer` with normal, half and quarter speed and replay (`SharedPlayerView.kt`); `ExerciseCatalog.demoUrl`; education cards (`EducationCards.kt`, `res/values/education_cards.xml`).
- **Gap found and fixed:** `storage.rules` let only the author read an exercise's demo, so patients could not watch one. `exerciseMedia` now allows a get when the exercise is public, published and not hidden, or an access record exists. 3 rules tests added; rules suite 242 pass.
- **Deployed (authorised):** `storage.rules`; and in the Firebase console, "Provision cross-service rules" (Storage service account gets the role to read Firestore). Before that, production returned 403 for every storage rule that reads Firestore (the emulator does not need it); the older dance-template rule was affected the same way.
- **Checks:** app unit tests 1182 pass (12 new); `ExerciseDetailTest` 6 pass, `PainLogTest` and `TherapistContentUiTest` 17 pass, run on the phone through `adb shell am instrument` so the app stayed installed and signed in. Also fixed a Phase 9 miss: `PainLogTest` still called `ProgressScreen` positionally after `consistency` was added.
- **Checked on the phone (SM-A576B, patient1):** library with filters (Knee plus Mobility shows the no-match message and Clear filters), "exercise1" detail with byline "By physio3, physiotherapist · Updated 9 Dec 2026", demo plays (6 s), half and quarter speed selectable (quarter speed showed 00:01 after about 4 s), Replay restarts it, education card shown under the list.
- **Open:** T110 needs a physiotherapist's review of the texts (`EducationCards.REVIEWED_BY`) before release. Goals are free text, so "for strength" and "strength" show as two goal chips (a data-quality point for authors).

## Phase 11 (US7), 2026-12-09

- **Built:** `RecoverySummary.kt` (plain-text summary for a week, month or all time: sessions, days, reps, form, pain, per exercise; no ids; pain notes only if ticked; ends with a not-a-medical-record line); `ShareSummaryDialog.kt` and a "Share a summary" button on Progress (preview, then Share opens the system share sheet; Cancel shares nothing); `DataExport.kt` (hand-written JSON, since `org.json` is a stub in JVM tests), `DataExportRepository.kt` (phone data from Room, profile, enrollments and consistency from Firestore, offline parts reported as missing, one export file kept in cache) and `DataExportCard.kt` in Settings (confirm, then a "ready" dialog with Share); `ExerciseNamesViewModel`.
- **Checks:** app unit tests 1205 pass, 0 fail (23 new: `SummaryExportTest` 19, `DataExportRepositoryTest` 4). UI tests on the phone: `ShareSummaryDialogTest` and `PainLogTest`, 13 pass (the first run failed on a test tag placed on a merged checkbox; the tag moved to the row).
- **Checked on the phone (SM-A576B, patient1):** the summary shows real data with the exercise name and no ids; Share opened the system share sheet (closed without sending); Settings > Export my data asked first, wrote one valid JSON file with profile, 1 session, consistency and enrollments, no missing-parts warning. The test file was then deleted from the app cache.
- **Open:** deleting the account does not yet cover the new collections (T133, Phase 13). The export's cloud part is limited to profile, enrollments and consistency.

## Phase 12 (US10) in progress, 2026-12-09

- **Built (backend, not deployed):** `functions/moderation.js` (`onReport` thresholds, `blockedWordFilter`, `moderateContent`, admin queue, neutral admin push), `functions/blockedWords.json`, consistency-only opt-in leaderboard (`syncFromProfile`, `syncFromConsistency` in `functions/leaderboard.js`), `functions/exerciseShare.js` + `exercise.html` + `public/js/exercise.js` (replaces the dance link for exercises and programmes; `danceShare` stays until Phase 13), exercise and programme discovery (`refreshExerciseDiscovery`, `meta/exerciseDiscovery`), hosting rewrites `/exercise/**` and `/program/**`, manifest filters, admin scripts `listReports.js` and `moderate.js`. All wired in `functions/index.js`.
- **Rules (not deployed):** `reports` (create-only, id `reporterUid_` + target path with `/` as `~`, `Report.reason` enum, `Report.note` up to 300, target must exist, admin read), `adminQueue` (admin read, no client write), `hidden` on group posts and replies, likes and comments for exercises and programmes with a hidden filter. A hidden item is readable only by its author, the person who answers for the place (group owner, exercise author) and administrators.
- **Checks:** functions `node --test` 398 pass, 0 fail; rules `npm test` 269 pass, 0 fail (27 new in `community-moderation.test.js`).
- **Decisions to know about:**
  - R10 says a trusted *reporter* (verified therapist or group owner) hides content with one report; `contracts/cloud-functions.md` words it as the *author* being the owner or therapist. I implemented the reporter reading (R10); the contract wording should be corrected.
  - The legacy `leaderboardFromProfile` tests (name and photo refresh for the dance board) were replaced: the handler now follows the opt-in consistency rules. `rewardsFromSession` still writes dance `leaderboardStats` entries until Phase 13.
  - Rules read `hidden` strictly (a list must ask `hidden == false`, and a document without the field is not listed), because a default value let an unfiltered list through (caught by the rules tests). New posts, replies and comments must therefore be written with `hidden: false`; **existing group posts and replies need a one-off backfill of `hidden: false` before the rules are deployed.**
- **Built (app, unit-tested, not yet run on the phone):** `community/Moderation.kt` (`ReportReason`, `ReportRules`, `PostSafety`, `communityName`), `ReportRepository.kt`, `ReportDialog.kt`; `exercise/ExerciseSocialRepository.kt`, `ExerciseSocialViewModel.kt`, `ExerciseSocialSection.kt` (like, comments, report on the exercise detail); groups now write `hidden: false`, list only visible posts and replies, show a Report action, a posting warning above the post box and a "Led by a verified physiotherapist" badge (`therapistOwned`, rules check the claim); community identity is the username only (no real name or photo); the leaderboard screen is replaced by the opt-in consistency board (`leaderboard/ConsistencyBoard*.kt`, join and leave). The old dance leaderboard classes stay, unused, until Phase 13.
- **Checks:** app unit tests 1227 pass, 0 fail (22 new: `ModerationTest`, `ExerciseSocialViewModelTest`); functions 399 pass; rules 271 pass (incl. `therapistOwned`). UI tests `PostPrivacyTest` (7) and `ExerciseSocialSectionTest` (8) compile (`assembleDebugAndroidTest`) but have **not been run**: no phone was connected.
- **Bug caught by tests:** the like counter let later snapshots overwrite the "already liked at start" baseline; fixed.
- **Before deploying:** run `node scripts/admin/backfillHidden.js --apply` (dry run first) so existing group posts and replies get `hidden: false`; deploy `firestore.indexes.json` (three new composite indexes: comments, posts, replies by `hidden` and `createdAt`), `firestore.rules`, functions and hosting.
- **Deployed (authorised "Deploy and verify"):** backfill (1 post got `hidden: false`), `firestore.indexes.json`, `firestore.rules`, all functions, hosting.
- **Checked live:** `/exercise/<public id>` 200 with title and description; draft and unknown ids give the same neutral 404; `meta/exerciseDiscovery` counts the public exercise and excludes the draft (T126, T128).
- **UI tests on the phone (SM-A576B):** `PostPrivacyTest`, `ExerciseSocialSectionTest`, `GroupDetailScreenTest`, `GroupsScreenTest`, `ExerciseDetailTest`: 87 pass. Eight failed first: old expectations changed on purpose (username-only identity, new empty-state copy), a mockk `Result` return in the fixture, and my finders; test code only, fixed.
- **Walk-through as patient1 on the phone:** liked and commented on "exercise1" (stored as `patient1`, counters 1 and 1 set by the functions); reported it (report stored, queue item 3 s later, one report does not hide); created a public group, saw the posting warning before typing; posted a normal message (stored with name `patient1`, no photo) and one with a blocked phrase (hidden within seconds, `hiddenReason: blocked_word`, queued with source `filter`, gone from the author's list); joined the consistency board (entry holds username, streak, best streak, week counts only) and left (entry removed, opt-in false).
- **Gap found and fixed:** the board had no way in. Added a "Consistency board" button on Profile.
- **Not exercised live:** the 3-report and trusted-reporter hide paths (unit-tested only; needs more accounts), a group created by a verified physiotherapist (badge and rules covered by UI and rules tests), program likes and comments, restore and delete through `moderate.js`. The author of a post held by the word filter sees it vanish with no explanation (`PostSafety.HELD` exists but is not shown yet).
- **Test data left in production** from the walk-through: group "Knee recovery test", one like and one comment on exercise1, one report and its queue item. Not removed: a bulk cleanup was refused by the permission check, and the reports and queue collections hold only this test data but are not mine to wipe unasked.
- **Ticked:** T115 to T128 and T150; US10 checkpoint.

## Phase 13 (migration and cleanup), 2026-12-09

Scope authorized by the user for this session: T129, T130, T131, T133, T137, T138, T139, in that order. Not started on purpose: T132 (needs a production-shaped copy; see below), T134, T135, T136, T153 (they delete code and data and follow T129-T132 per the Dependencies section). Nothing committed, pushed or deployed. Nothing was run against `chorevo-dea05`, no Google credentials were present in the environment (`GOOGLE_APPLICATION_CREDENTIALS` unset, no application-default credentials file), and every migration run used the emulators with project `demo-physiolens`.

### Prerequisite audit (Phases 3-12)

- 113 of 115 tasks in Phases 3-12 are checked. Unchecked: **T031** (recorded pose fixtures with a human count; only synthetic fixtures exist, so SC-002 is not met) and **T110** (education cards built; the physiotherapist review of the texts is still missing).
- T060, T061 and T062 are **checked**, with evidence in the two US8 end-to-end runs above (2026-12-08). Caveat already recorded there: the demo was a 2-repetition clip looped 6 times, so the 12-of-12 rep preview is weak evidence for SC-002.
- **Evidence gap found and fixed:** T036, T042, T043, T044, T046, T048 and T050 were checked, but their evidence entries were missing from this file. Merge `e8ac39c` kept the other side of `progress.md` and dropped the three entries written in `9d01164`. They are restored above (marked "Restored 2026-12-09"). The T042, T043, T046, T048 and T050 results were reported by the user in words ("all test and all good"). No screenshots or logs were captured.
- Effect on Phase 13: the Dependencies section says Phase 13 needs all earlier stories, so formally every Phase 13 task waits on T031 and T110. In substance none of them touches what T031 (pose fixtures) or T110 (education text review) cover. The user authorized proceeding with the tasks listed above. T031 and T110 remain open release items (Phase 14 and the release gate).

### Baselines (before Phase 13 changes)

| Check | Result |
|---|---|
| `cd functions && npm test` | 399 tests, 399 pass, 0 fail |
| `cd rules-tests && npm test` (Java 23, emulators) | 271 tests, 271 pass, 0 fail (exit 0; the rules-runtime NullPointerException printed at shutdown is the known emulator noise) |

### T129 dance archive and removal script, T130 tests, T131 leaderboard rebuild

| Task | Change | Evidence |
|---|---|---|
| T129 | `scripts/migrate-dance/migrate.js` (inventory, archive, archive check, delete exactly what was archived, inventory again; `done` only when nothing retired is left and every kept count is unchanged), `archive.js` (manifest, `firestore.jsonl` with Firestore types tagged, files under numbered names, SHA-256 and MD5 checks, `restoreArchive`), `restore.js` (rollback CLI), `safety.js` (gates), `README.md`. Covers `danceLibrary` with likes and comments, `danceLearningSessions`, points, session rewards, achievements, weekly challenges, the dance streaks, `meta/danceCategories`, `danceVideos/`, `danceThumbnails/`, `danceTemplates/`; keeps users, usernames, groups, members, posts, replies, invites and all PhysioLens data | Safety gates: dry run is the default; `--project` is always required; a real run needs `--apply --confirm-emulator` plus both emulator variables pointing at localhost, and refuses while `GOOGLE_APPLICATION_CREDENTIALS` is set; a real run against a live project is refused in this version; the archive folder must be new and outside the repository. CLI rehearsal on the emulators (synthetic fixture, 40 users): 741 documents and 77 files loaded; dry run listed 473 documents and 61 files to retire; real run `done`, archive 473 documents and 61 files, 0 left, kept counts unchanged; a second dry run found 0; `restore.js` dry check validated the archive. Refusals checked from the CLI: real run with no emulator variables (exit 2), live dry run without `--confirm-live-read` (exit 2) |
| T130 | `functions/test/migrateDance.test.js`: 12 tests that need nothing (argument parsing, every gate, archive encoding of timestamp, geopoint, reference, bytes and NaN, archive folder checks, damaged archive) and 8 emulator tests (dry run changes no document or file; a dry-run target refuses `apply`; the real run keeps every kept document and file byte for byte and removes exactly the retired set; restore puts back the original data including types and download tokens; a second run does nothing; a bad archive folder stops the run before anything is deleted; T131). `npm run test:migration` runs them on the emulators (`firebase.test.json`, ports 8180/9299, deny-all `storage.test.rules`); under plain `npm test` the emulator cases show as skipped, and `MIGRATION_TESTS_REQUIRE_EMULATOR=1` makes a missing emulator fail | Emulator run: **20 tests, 20 pass, 0 fail, 0 skipped**. Mutation checks, each restored afterwards (`diff` clean): skipping the Storage delete failed 2 tests; dropping custom metadata on restore failed 1; not requiring `--confirm-emulator` failed 2. `cd functions && npm test`: 418 tests, 411 pass, 0 fail, 7 skipped (the emulator cases) |
| T131 | `scripts/migrate-dance/rebuildLeaderboard.js`: removes every entry whose user is not opted in, has no username or no account (including all dance-era entries with name, photo and similarity score), and writes `{uid, username, streak, bestStreak, weekCompleted, weekPlanned, updatedAt}` for opted-in users with the same `isOptedIn` and `consistencyEntry` code as the deployed triggers; checks the board afterwards | Emulator test (in T130's file): dry run changes nothing; real run leaves only opted-in users, consistency fields only, zeros without a consistency record; a rerun only refreshes. CLI rehearsal: 35 entries before, 24 removed (not opted in), 11 dance entries replaced, 3 created |

Decision: `achievements`, `streaks` and `streak` are retired with the rest of the dance reward state, though T129's text does not name them. `rewardsFromSession` writes them, the consistency record replaces them, and the spec scope table retires "points, levels and badges" and the old streaks. `meta/backfill` (bookkeeping for the still-deployed `refreshDiscovery`) is kept until T135.

Environment note: on this Windows machine `firebase emulators:exec` leaves the Firestore emulator's Java process running after it exits. Two such processes are still running from this session (port 8080 from the rules baseline, port 8180 from the first migration run). Stopping them was not permitted from here. Later emulator runs reused the 8180 Firestore emulator, with Storage from `emulators:exec --only storage`. A clean `npm run test:migration` needs those ports free.

### T132 (not done; blocked on a production-shaped copy)

Prepared: `scripts/migrate-dance/seedFixture.js` (synthetic production-shaped fixture; `--no-synthetic --storage-dir <folder>` loads a local copy of Storage files into the emulators, checked: 2 files loaded, the dry run saw the dance file as retired and the profile photo as kept) and the owner procedure in `scripts/migrate-dance/README.md` ("T132 procedure"). The rehearsal above ran on the **synthetic** fixture only. No copy of production data exists here, and making one needs the owner's credentials and authorization. **T132 stays open.**

### T133 account deletion covers the PhysioLens data

| Change | Evidence |
|---|---|
| `functions/index.js` `deleteUserData` also removes: exercises and programs the user authored (with their likes and comments), therapist invites, `therapistVerification/{uid}` and `adminQueue/verification_{uid}`, therapist links and `patientSummaries` in both roles (summary first, so no trigger rebuilds it), `exerciseAccess` and `programAccess` in both roles, reports the user filed, the user's `painAlertCounts`. Consent, recovery context, sessions, pain logs, enrollments and consistency go with the profile's recursive delete, as before. `functions/account.js` adds `exerciseMedia/{uid}/` and `verification/{uid}/`, and each authored exercise's `exerciseRefs/{id}/` is cleared. The pain-alert counter count is logged as `alertCounters`, because the logging guard (T019) drops key names that mention pain | Tests written first and seen failing (4 failures before the change): `functions/test/index.deleteUserData.test.js` new case "removes every PhysioLens data type of the user (SC-008) and nobody else's" (each data type for both roles, with look-alike ids and other users' data that must stay, and the patient keeping an assigned snapshot), Storage case with `exerciseRefs`, log counts; `account.test.js` prefix list. After: 26 of 26 in `index.deleteUserData`, `account` and `leaderboard`. Mutation checks: not deleting patient-role links failed 2 tests; not deleting reports failed 1 (restored, `diff` clean). Full functions suite 419 tests, 412 pass, 0 fail, 7 skipped (the emulator cases). `require('./functions/index.js')` loads with the real SDK (42 exports) |

Limits: verified with the in-memory fakes (same standard as the other function tasks). Not run as an Auth trigger on the emulators and **not deployed**: until an authorized deploy, the live `deleteUserData` still leaves the PhysioLens data behind (constitution II; required before release). Reports other people filed about the deleted user's content stay for the admin queue. `contracts/cloud-functions.md` records the as-built list.

### T137 Firestore indexes

| Change | Evidence |
|---|---|
| `firestore.indexes.json`: added `exercises` and `programs` composites (visibility, status, hidden, bodyArea), which serve the library query (`ExerciseCatalog`, `ContentStore.publicPublished`: equality on the first three) and a body-area filter (FR-010). Removed the 15 `danceLibrary` and 1 `danceLearningSessions` composites and the `danceLearningSessions.analysis.educatorUid` field override (21 → 7 composites, 7 → 6 overrides). Kept: groups, and comments, posts and replies by `hidden` and `createdAt` (also used by exercise and program comments), plus the `uid` and `kind` collection-group overrides (`deleteUserData`, liked items, memberships) | Every query in `app/src/main` (dance packages excluded), `functions/` and `scripts/admin/` was listed. Composite indexes are needed only where equality is combined with an `orderBy` or range on another field, and those are all covered. Reports (`targetPath ==`), the admin queue (`status ==`), therapist links (`therapistUid`/`patientUid ==`), summaries (read by id; sessions and pain logs ordered by one field) and the consistency board (`orderBy streak`) use automatic single-field indexes, so no composite was added for them. `FirestoreApi.validateSpec` from the project's firebase-tools accepted the file and rejected a broken negative control. No dance collection is left in the file. The new index fields exist on `Exercise` and `Program` in `data-model.md` |

**Deploy order (recorded in tasks.md Dependencies):** do not deploy this file before T134 and T135. `GroupsViewModel` still calls `VideoUploadsRepository.loadVideos` (`danceLibrary` `educatorUid ==` with `orderBy createdAt`), whose index this file drops. The CI deploy job (`firebase.yml`, on push to main) runs `firestore:indexes` with `--force`, which deletes indexes missing from the file. The emulators do not check indexes, so no index was exercised against a real backend.

### T138 root documents

| Change | Evidence |
|---|---|
| `README.md`: describes PhysioLens (roles, user stories US1-US10 mapped to packages, structure incl. `functions/`, `rules-tests/`, `scripts/`), lists the leftover dance packages only as "being removed" (T134), replaces the dance index list and the outdated embedded dance rules with the T137 index table and pointers to `firestore.rules` and `storage.rules`, fixes the CI triggers (android.yml runs on pull requests only), models, permissions (camera, notifications, exact alarm, boot, dataSync foreground service; no media read), test suites, share links (`/exercise`, `/program`, `/join`). Build, test, release and fingerprint sections kept | Facts checked against the code: asset and model use (`ExercisePoseDetector`, `VideoPoseTemplateGenerator`), manifest permissions, foreground service text in `ExerciseReferenceWorker`, `firebase.json` rewrites, `backfill.js` and `maintenance.js` scope, `android.yml` triggers |
| `DEPLOYMENT.md`: Phase 13 merge order before an automatic `--force` deploy, one-time permissions and checks for exercise media, the foreground service declaration for "Preparing live feedback", Data safety rows for health info (pain, body areas, condition, clearance), fitness info, licence documents and therapist content, release test list, migration tests in the manual steps, example app ID | Data safety rows follow `data-model.md`; the sharing question is left for the owner to confirm with the privacy policy |
| `coding_guidelines.md`: new intro, the package list from the code, ownership and health-data logging rules, Room rule for sessions and pain logs, backend test commands, scope notes for the `posedetection/` sections that still use the type names `DancerTracker` and `ByteTrackDancerTracker` | Package list compared with `app/src/main/java/com/example/physiolens/` |
| `specs/001-physio-self-guided-rehab/SECURITY.md`: roles (claims, not the profile `role`), access table for consent, recovery context, sessions, pain logs, enrollments, exercises and programs, access records, invites, links, summaries, verification, reports, admin queue, consistency board; verification, links, summaries, pain alerts, moderation thresholds, deletion and logging; known limitations | Checked against `firestore.rules` (L16-22, L189-310, L753-770, L889-1135), `storage.rules`, `functions/moderation.js` (3 reporters or 1 trusted: verified therapist or group owner), `painAlert.js` (level 8+, 3 a day), `therapist.js`, `summaries.js`, `links.js` (7-day codes, 20 open) |
| `AGENT_BRIEF.md`: a note that it and the `agent-testers` workflow need a PhysioLens persona file; `personas.json` stays deleted (commit `336d618`) | The agent tooling (`scripts/matrix.py`, `scripts/summarize.py`, `scripts/ecr_trace.py`, `.github/workflows/agent-testers.yml`, default brief `briefs/chorevo.md`) still expects the deleted files: recorded as a blocker for that tooling, not fixed here |

Verification search (README, DEPLOYMENT, coding_guidelines, AGENT_BRIEF, AGENTS, CLAUDE, SECURITY): every hit for dance, choreo, educator, learner, badge, achievement, weekly challenge, points, AR practice and TikTok is a removal or migration note, a real class name, "points" in an unrelated sense, or a real ID (`com.example.chorevo`, `chorevo-dea05`, `CHOREVO_KEYSTORE_*`). The 93 backticked or linked paths all exist, except the flagged `personas.json`. None of `prd.md`, `architecture.md`, `agent.md`, `tasks.md` (root), `testcase.md`, `briefs/chorevo.md` or `personas.json` exists. `docs/mobile-agent-testers/` (not a root document) still mentions the old app, as its deleting commit noted.

### T139 CI workflows

- `firebase.yml`: the test job gains "Migration tests (emulator)" (`functions`, `npm run test:migration`, `MIGRATION_TESTS_REQUIRE_EMULATOR=1`) after the rules tests, whose `npm ci` provides firebase-tools. Parsed with js-yaml before and after: `deploy` job and triggers are identical.
- `android.yml`: no change. `testDebugUnitTest` and `connectedDebugAndroidTest` run every suite under `app/src/test` and `app/src/androidTest` (the new `exercise`, `program`, `progress`, `safety`, `therapist` and `community` packages included), and no app test uses the Firebase emulators (`USE_FIREBASE_EMULATORS` is a debug opt-in for manual end-to-end runs).
- `ios.yml`: unchanged (`git diff --quiet`). `shared/` tracked sources (platform stubs, `OneEuroLandmarkFilter`) have no Firebase, dance or migration code; no edits needed.
- The CI step was run locally as written, on ports shifted by a scratch copy of the config because earlier emulators still held the defaults: exit 0, 20 tests, 20 passed, 0 skipped. The Storage emulator prints a `NullPointerException` while shutting down; the exit code stays 0. Not yet run on GitHub Actions (no push).

### Phase 13 regression (2026-12-09, after T129-T139 changes)

| Check | Result |
|---|---|
| `cd functions && npm test` | exit 0; 419 tests, 412 pass, 0 fail, 7 skipped (the emulator tests, which pass under `test:migration`) |
| `npm run test:migration` equivalent (shifted ports, `MIGRATION_TESTS_REQUIRE_EMULATOR=1`) | exit 0; 20 of 20 pass |
| Rules suite (`node --test --test-concurrency=1` under `emulators:exec --only firestore,storage`, scratch config with free ports; the tests load `firestore.rules` and `storage.rules` themselves) | exit 0; 271 of 271 pass (baseline 271) |
| `firestore.indexes.json` | accepted by firebase-tools `validateSpec` |
| Workflows | firebase.yml, android.yml and ios.yml parse |
| App build and tests | not run: nothing under `app/` changed in Phase 13 |

**Environment note:** on this Windows machine each `emulators:exec` leaves its Firestore emulator (Java) listening after exit. Still listening: pid 23836 (8080), 57308 (8180), 2900 (8197), 50828 (8209), 58316 (8233). Stopping them was not permitted from the agent; the owner can end them (Task Manager, or `Stop-Process -Id <pid>`). `npm run test:migration` and `rules-tests` `npm test` need 8180 and 8080 free.

**Next eligible work (not started, per the request):** T132 (owner rehearsal on a production-shaped copy), then T134, T153, T135 and T136 in the Dependencies order; deploy T133 and T137 only as recorded there.

## Phase 13 continued: T134, T153, T135, T136 (2026-12-09)

Scope authorized: T134, T153, T135 and T136, in that order; T135 and T136 only once T129-T132 are checked. Nothing committed, pushed or deployed; emulators only (`demo-chorevo`).

### T134 retired app code removed

**Replacement check before deleting** (JVM suites, all passing at the start of the session):

| Removed dance feature | Replacement | Tests that cover it (passing) |
|---|---|---|
| Dance feed and library (`dancelibrarylist/`) | exercise library and detail (US6) | `exercise` package, 147 tests |
| AR practice (`danceactivity/`) | live exercise session (US1) | `ExerciseSessionControllerTest`, `ExerciseSessionRepositoryTest`, `ExerciseReferenceTest` |
| Streaks and weekly challenges (`weeklychallenge/`) | consistency card (US5, FR-051/052) | `progress` 62 incl. `ConsistencyTest` |
| Analytics dashboard (`analytics/`) | progress screen (US4) | `ProgressViewModelTest`, `PainLogRepositoryTest` |
| Uploads and template generation (`videouploads/`) | therapist authoring and `ExerciseReferenceWorker` (US8) | `therapist` 93 |
| Dance leaderboard | consistency board (US10, FR-114) | `ModerationTest` ranking (3), `ExerciseSocialViewModelTest` board (3). Correction: the 52 `leaderboard` tests in the baseline all covered the dance leaderboard and were deleted with it; they were not evidence for the board |
| Points, levels, badges | none by design (FR-070) | - |

**Removed** (`git rm`): `danceactivity/`, `dancelibrarylist/`, `analytics/`, `weeklychallenge/`, `videouploads/` (main, test, androidTest); the dance leaderboard (`LeaderboardModel`, `LeaderboardScreen`, `LeaderboardRepository`, `LeaderboardViewModel` and their tests; `ConsistencyBoard*` kept); dance-only `posedetection` code (`InstructorAvatarOverlay`, `DancerThumbnails`, `PoseOverlay`, `PoseTemplateStorage`, `HandSimilarityEvaluator`, `PoseSimilarityEvaluator`, `HolisticFrameSelector` and their tests); `assets/models/instructor.glb`; `TikTokVideoPlayer`, `VideoThumbnailTile`, `ShimmerGrid`, `Haptics`, `Ids`, `SegmentColors`, `ShareSheet`; `ProfileViewModel`/`ProfileUiState`; `DancePracticeRoute`, `HomeRoute`, `UploadRoute`; the SceneView dependency and its R8 rules; the `DanceLibraryModel`/`DanceComment` keep rules; `kspAndroidTest` Room (only `DanceSessionDaoTest` used it). Rationale for going beyond the five named folders: each was reachable only from dance code (checked with a reference scan) and FR-070 retires it.

**Moved/adapted:** `VideoCompressor` and `VideoCaptureFileProvider` to `core/media/` with `LocalVideoFrame` (used by therapist authoring and group videos). Profile rewritten: header, own consistency card, consistency board and My therapist buttons; no points, badges, challenges or video tabs. Navigation: `DANCE_PRACTICE`, `UPLOAD`, `WEEKLY_CHALLENGES` screens and the dance deep link (`/dance/`, `chorevo://dance`) removed; old dance links now open the web page only. Groups: dance posts can no longer be made; existing `dance` posts (kept data per R15) read as text. `AutoRetryUploaderService` retries exercise sessions only. Wording: notification channel text, account deletion dialog, pose-track labels ("Person 1"), username fallback ("member"); the old `dance_analysis` notification channel is deleted on start-up. Dance telemetry events removed. `dance_sessions` is kept as `core/database/LegacyDanceSessionEntity` until T153 (schema 7 unchanged).

**Evidence:**

| Check | Result |
|---|---|
| `./gradlew :app:assembleDebug :app:testDebugUnitTest :app:compileDebugAndroidTestKotlin :app:assembleRelease` | BUILD SUCCESSFUL; unit tests 852, 0 failed, 0 skipped (packages without dance code unchanged in count); instrumented sources compile; R8 release APK built |
| `app/schemas/.../7.json` | unchanged |
| `cd functions && npm test` | 419 tests, 412 pass, 0 fail, 7 skipped (emulator cases) |
| Rules suite (`emulators:exec --only firestore,storage`, scratch config on free ports 8333/9452) | 271 of 271 pass |
| Instrumented tests updated (`GroupDetailScreenTest`, `GroupsScreenTest`, `PostPrivacyTest`, `GroupsTestFixture`, `AppRouterTest`, `UserProfileScreenTest` rewritten, settings tests) | compiled only; see the device run under T153 |

Not changed on purpose: `camera-extensions` (already unused before this change), the pose-template R8 keep rules (harmless), `DanceGroup` and the `Dancer*` tracker type names (internal, recorded in `coding_guidelines.md`), the `DancingFigure` sign-in and onboarding animation (a looping pose skeleton drawn as a dancer; replacing it is a branding decision left to the owner, recorded as outstanding).

### T153 dance_sessions dropped with an explicit migration, one-time notice

| Change | Evidence |
|---|---|
| `AppDb` version 8: `LegacyDanceSessionEntity` removed; `AppDb.migration7To8(onDiscarded)` counts `dance_sessions` rows with `synced = 0`, runs `DROP TABLE IF EXISTS dance_sessions` (nothing else) and reports the count only when above 0. `DatabaseModule` chains 5→6→7→8 (no destructive fallback added). Exported `app/schemas/.../8.json` (no `dance_sessions`; `7.json` unchanged) | `Migration7To8Test` (5): versions 7→8, only the drop statement, count query before the drop, nothing reported at 0, schema 8 = schema 7 minus `dance_sessions`. Mutation check: reporting only above 100 failed 1 test (restored) |
| `LegacyDanceNotice` (SharedPreferences `legacy_dance_notice`, not in the backup allow-list): `recordDiscarded` saves with `commit()` inside the migration's transaction; `markShown` clears it | `LegacyDanceNoticeTest` (4): nothing stored at 0, synchronous save, survives a restart until shown, wording |
| `core/routes/LegacyDanceNoticeRoute.kt`: `LegacyDanceNoticeHost` (Hilt view model observing the count, so a migration that runs after the screen is up still shows it) and `LegacyDanceNoticeDialog` (count, what was removed, that account, groups and exercise progress are kept; only OK closes it). `AppRouter` shows it after sign-in and the safety notice, and not while the username dialog is open | `LegacyDanceNoticeDialogTest` on the emulator: pass |
| `MigrationOnDeviceTest` rewritten for v8 | Pixel_9_Pro AVD (API 35), real SQLite: v6 with 1 unsynced → v8, table gone, reported [1]; v7 with 2 unsynced and 3 synced → reported [2]; v7 all synced → nothing reported; exercise and pain DAOs work after. 3 of 3 pass |

Rationale: the notice is shown only when something was actually discarded; with nothing lost, telling people about a removed feature's local cache adds noise. T134 removed the dance upload retry, so T153 ships in the same change to keep unsynced sessions from vanishing silently.

**Checks after T153:** `./gradlew :app:assembleDebug :app:compileDebugAndroidTestKotlin` and `:app:testDebugUnitTest` pass (861 tests, 0 failed, 0 skipped); `cd functions && npm test` 419 tests, 412 pass, 0 fail, 7 skipped; rules suite 271 of 271 (scratch config, ports 8433/9552).

**Instrumented run on Pixel_9_Pro (API 35), classes changed in T134/T153:** 142 tests. First run: 123 pass, 19 fail, all in `SettingsScreenTest` and `SettingsSafetyEntriesTest` with "ComponentActivity does not implement GeneratedComponent": `SettingsScreen` has created `DataExportCard`'s Hilt view model since Phase 11 (`abf8395`), so these tests were already failing before this work. Fixed by a `dataExport` slot on `SettingsScreen` (default: the real card), stubbed in the two tests; rerun: 29 of 29 pass. (A first attempt failed to install the APK on the just-booted emulator, "Broken pipe"; the retry installed normally.)

**Full instrumented suite (`connectedDebugAndroidTest`, 215 tests): not completed.** First attempt: the emulator's system crashed after 21 tests ("INSTRUMENTATION_ABORTED: System has crashed"; 20 passed, the one failure was `GroupDetailScreenTest.header_privateGroupMember_showsInviteCodeAndQrButton`, which passed in the targeted run). Second attempt: the 200 MB debug APK failed to install ("Broken pipe"). The emulator has 3 GB RAM and ran at load average 11.7; retries stopped. The 142 tests in the classes changed by T134/T153 all pass (above). Outstanding: a complete `connectedDebugAndroidTest` run on a stabler device or in CI.

### T135 and T136: blocked (superseded below)

Not started in the first pass of this session: T132 was unchecked. The owner then waived the T132 gate for the repository only (next section).

### T135 and T136 done in the repository (2026-12-09, owner waived the T132 gate)

Owner's instruction: T135 and T136 may be done in the repository before T132. The live project (`chorevo-dea05`) still holds the dance data; the owner will export a backup, run the migration and then deploy, in that order. T132 stays unchecked. Nothing may be pushed to `main` until the migration has run on the live project (recorded in `tasks.md` Dependencies and `DEPLOYMENT.md`). No commit, push or deploy was made; every run used local fakes or the Firebase emulators (demo projects, no credentials).

Replacements confirmed before deleting (`node --test` on `consistency`, `exerciseShare`, `exercises`, `leaderboard`, and the leaderboard trigger tests: 87 of 87 pass): `rewardsFromSession` → `consistencyFromSession`; `weeklyChallenges` → `weeklyGoals`; `danceShare` → `exerciseShare`; `danceDerivedFields` → `exerciseDerivedFields`/`programDerivedFields`; `danceLikeCount` → `exerciseLikeCount`/`programLikeCount`; dance feed refresh → `refreshExerciseDiscovery`; dance leaderboard → `leaderboardFromProfile`/`leaderboardFromConsistency`; `revokeLinksWhenPrivate` → none needed (exercise media are read through rules checked against the exercise, not token URLs).

**T135 (functions):**

| Change | Evidence |
|---|---|
| `functions/index.js`: removed `danceShare`, `danceDerivedFields`, `revokeLinksWhenPrivate`, `danceLikeCount`, `rewardsFromSession`, `weeklyChallenges` and their helpers. `refreshDiscovery` keeps its name (a deploy updates it instead of replacing it) and runs only the group-media, exercise-discovery and profile-email catch-ups | `index.discovery.test.js` rewritten (5): retired exports absent and replacements present; the job runs its three catch-ups; it never reads or writes `danceLibrary`, `meta/danceCategories` or `meta/backfill`; a failing catch-up is logged and the rest still runs; a failing email cleanup rejects. Mutation checks: re-adding `weeklyChallenges` failed 1 test; writing `meta/danceCategories` in the job failed 1 test (both restored) |
| Deleted modules `rewards.js`, `discovery.js`, `privacy.js`, `render.js`, `dance.html`, `public/js/dance.js`, and the tests `rewards`, `discovery`, `privacy`, `render`, `index.share`, `index.rewards` | the 4 leaderboard trigger tests from `index.rewards.test.js` moved unchanged to `index.leaderboard.test.js` |
| `maintenance.js` keeps only `removeProfileEmails`; `scripts/backfill.js` (run by the deploy job) only runs it; the workflow step is renamed "Backfill (idempotent; profile email cleanup)" | `maintenance.test.js` (4): exports only the cleanup; the 3 cleanup tests unchanged |
| `leaderboard.js`: `leaderboardEntry` and `clampScore` (dance board) removed | `leaderboard.test.js`: the 2 `leaderboardEntry` tests replaced by one asserting they are gone; `rebuildLeaderboard.js` still imports `isOptedIn` and `consistencyEntry` (migration tests below) |
| `firebase.json`: `/dance/**` rewrite to `danceShare` removed; old links now get `public/404.html` | JSON parses; Hosting not deployed |
| Kept on purpose: `deleteUserData` still removes a person's legacy dances and the `danceVideos/`, `danceThumbnails/`, `danceTemplates/` prefixes (comments added), because `restore.js` can bring archived dance data back and account deletion must still remove it (FR-061, SC-008). Group functions keep refusing to delete dance media referenced by old group posts | `index.deleteUserData.test.js` and `account.test.js` unchanged and passing |

Test count: 419 → 321 = 102 dance tests removed (`rewards` 16, `discovery` 9, `privacy` 7, `render` 9, `index.share` 6, `index.rewards` 17, `index.discovery` 16 net, `maintenance` 17 net, `leaderboard` 1 net) + 4 moved to `index.leaderboard`. Checks after T135: `cd functions && npm test` 321 tests, 314 pass, 0 fail, 7 skipped (the migration tests skip without an emulator); `MIGRATION_TESTS_REQUIRE_EMULATOR=1 npm run test:migration` 20 of 20; rules suite 271 of 271 (scratch config, ports 8633/9752; rules not yet changed).

**T136 (rules):**

| Change | Evidence |
|---|---|
| `firestore.rules`: removed `danceLibrary` (with likes and comments), `users/{uid}/danceLearningSessions`, `points`, `sessionRewards`, `achievements`, `streaks`, `streak`, `weeklyChallenges`, the collection-group rules for dance sessions and liked videos (`{path=**}/likes`), the dance helper functions (`validSessionDoc`, `canReadDance`, `validDanceFields`, `serverManagedDanceFields` and others), and the `dance` kind and `danceId`/`danceTitle` fields of group posts. `meta`, `leaderboardStats`, `consistency`, `friends`, `fcmTokens` unchanged | `rules-tests/retired-dance.test.js` (7, replaces `dance-privacy.test.js`): dances, their likes and comments, the liked-videos query, dance sessions and every reward path are denied to everyone including owners; a group post cannot share a dance (even the poster's own) or carry `danceId`; kept neighbours (profile, consistency, friends, `meta/exerciseDiscovery` read) still work |
| `storage.rules`: removed `danceVideos/`, `danceThumbnails/`, `danceTemplates/` (scoped and legacy) and `canReadTemplate` | same file: upload, read, list and delete of all four dance paths denied for owner and others |
| Tests updated: `firestore-gaps` (weekly challenge, legacy streak and dance like/comment cases moved out), `security` (dance, session and reward cases moved out; Storage folder-privacy cases now use `groupVideos`/`groupThumbnails`), `groups` (dance post now refused), `storage-profile-photos` (dance thumbnail and template cases moved out) | 271 − 24 removed + 7 new = 254 |
| Mutation check: `retired-dance.test.js` against the HEAD rules | 6 of 7 fail (all dance-path tests), the kept-data test passes; the new rules were copied back and `git diff --stat` matched the pre-check state |

Checks after T136: rules suite 254 of 254 (ports 8633/9752); `cd functions && npm test` 321 tests, 314 pass, 0 fail, 7 skipped. Docs: `contracts/cloud-functions.md` (Retired, as built), `contracts/firestore-access-matrix.md`, `SECURITY.md`, `DEPLOYMENT.md`, `tasks.md` Dependencies. The app was not changed by T135/T136, so no Gradle build was rerun (last: `assembleDebug` and 861 unit tests after T153).

Open points for the owner:
- `scripts/migrate-dance/migrate.js --apply` refuses a live project by design (`safety.js checkTarget`, earlier instruction: emulator only). Running the migration on `chorevo-dea05` needs that guard changed in a separate, reviewed change, or another migration route of the owner's choosing.
- Public Hosting pages still use dance wording (`public/index.html`, `join.html`, `404.html`, `delete-account.html`, which lists dance data among what account deletion removes). Not in T135/T136; T138 or a new task should rebrand them.
- The emulator processes that `emulators:exec` left behind on Windows during these runs were stopped; none are listening now (pid 11768 from earlier is gone too).

### Notes for the owner

- `shared/build/` has been tracked since commit `7526d9c` (Phase 5; 294 files) and only `/build` is ignored at the root, so every build changes about 31 tracked files there. They are build noise, not part of this change; untracking them (`git rm -r --cached shared/build` plus an ignore rule) needs your decision.
- `DancingFigure` (sign-in and onboarding animation) still draws a dancer; replacing it is a branding choice.

### T156 owner-authorized live mode for the dance migration (2026-12-09)

Owner's instruction: add a reviewed live mode to `scripts/migrate-dance/migrate.js` and `safety.js` for `chorevo-dea05`; dry run stays the default; tests on the emulators only; no live run, commit, push or deploy; T132 stays unchecked. Classified as an incremental change to the T129 tooling (new task T156). No live project, live credentials or production data were used: the credential tests use fake files in a temporary folder, and the live path was exercised against the emulators with a target marked "live".

| Requirement | Built | Evidence (`functions/test/migrateDance.test.js`) |
|---|---|---|
| Dry run stays the default | unchanged: without `--apply` every mode only reads | existing tests; the live dry run returns `apply: false` |
| Explicit flag | `--live-apply` on top of `--apply`, plus `--confirm-live-read <id>`; only `migrate.js` passes `allowLiveApply`, so `rebuildLeaderboard.js` and `restore.js` still refuse live writes | refusals: `--apply` without `--live-apply`, `--live-apply` without `--apply`, `--live-apply` with emulator variables, `--confirm-emulator` without them, missing or wrong `--confirm-live-read`, project not on `LIVE_APPLY_PROJECTS` (only `chorevo-dea05`), the other two CLIs exit 2 |
| Typed confirmation of the project id | after the archive is verified and before any delete, the script shows the totals and archive folder and reads a line from the terminal; it must equal the project id. No interactive terminal → refused before any Firebase service is created | emulator: wrong, empty, other-project and missing answers delete nothing and keep a valid archive; the prompt is asked once, when the archive is complete and nothing is deleted yet; non-TTY refusals in `promptTyped` and the CLI |
| Archive outside the repo, verified before any delete | `prepareArchiveDir` (outside the repo, new folder) then `verifyArchive`: checksums and bucket MD5 (`readArchive`), the project, exactly the inventoried documents and files (counts and SHA-256 digest of paths and file name/size/MD5) | archive missing a document, swapped item with the same counts, another project, changed after writing (checksum), inside the repository: all refused before deleting |
| Archive counts match the dry run | `--write-dry-run-report` (new file outside the repo; counts, digest, bucket, kept counts, no paths) and `--dry-run-report` for the real run: same project, same bucket, live mode, at most 24 hours old; the inventory must match it before archiving and the archive must match it before deleting | report refusals: format, version, project, bucket, emulator mode, bad, future and stale dates, missing counts; emulator: an added like, a swapped document with equal counts, a changed file and a forged digest all stop the run with nothing written; the report holds no document path or file name |
| Credentials set by the owner | `GOOGLE_APPLICATION_CREDENTIALS` (absolute path to an existing JSON key; a service account key must be for `chorevo-dea05`) or the gcloud application-default file (same lookup as `google-auth-library`: `CLOUDSDK_CONFIG`, `%APPDATA%\gcloud`, `~/.config/gcloud`); otherwise refused, so ambient credentials are never used. Refused when a CI variable is set. Applies to live dry runs too | refusals: nothing set (Linux and Windows lookups), relative path, missing file, folder, non-JSON, untyped, bad application-default file, key for another project, each CI variable; accepted: key file and application-default on both platforms |
| README | Safety model rewritten; new "Live run on chorevo-dea05" section with the exact sequence: credentials, backup (`gcloud firestore export`, Storage copy), live dry run with report, live real run, check dry run, what to do on "changed", "incomplete" or a wrong answer, and rollback from the backup | n/a |

Mutation checks (each restored and re-verified): no credential check (6 tests failed), no project allow-list (1), no CI check (1), no early report check in the CLI (1, after giving the CLI cases a confirm function so the terminal check could not mask it), typed id ignored (1, emulator), no pre-archive comparison with the dry run (3, emulator). Also added: an unknown target mode is refused. Tests now remove their temporary folders (42 left by earlier runs were deleted; fixture data only).

Checks: `MIGRATION_TESTS_REQUIRE_EMULATOR=1 npm run test:migration` 45 of 45 (was 20); `cd functions && npm test` 346 tests, 332 pass, 0 fail, 14 skipped (the emulator-only tests). Rules and app unchanged by T156, so neither was rerun.

Open for the owner:
- The live leaderboard rebuild (`rebuildLeaderboard.js`, R15 step 3) and a live `restore.js` are not enabled. Until a separate authorized change, old dance `leaderboardStats` entries (display name, photo) stay after the migration, and rollback is from the owner's own Firestore export and Storage copy (README).
- `gcloud firestore export`/`import` and the Storage copy commands in the README are standard CLI usage but were not run here (they need the live project).

### T157 and T158: owner-authorized live modes for the leaderboard rebuild and the restore (2026-12-09)

Owner's instruction: add reviewed live modes to `rebuildLeaderboard.js` (T157) and `restore.js` (T158) for `chorevo-dea05` only, reusing the T156 gate; tests on the emulators only, mutation checks, full functions suite; README live sequence and rollback section; extend the push gate; T131, T156 untouched, T132 unchecked; no live run, commit, push or deploy. Classified as an incremental change to the T129/T131 tooling (new tasks T157, T158). No live project, live credentials or production data were used: the live paths ran against the emulators with targets marked "live", and the credential cases use fake files in a temporary folder.

Shared changes: `safety.js` now holds the report helpers that `migrate.js` had (report path outside the repository and new, header check: format, project, live mode, at most 24 hours old, not in the future), the typed prompt, the terminal check and `confirmProjectId`; `migrate.js` uses them with its messages and exports unchanged (all T156 tests pass unchanged). `checkTarget` is unchanged; both scripts pass `allowLiveApply: true`, so they get the same flags, allow-list, credential and CI refusals. `migrate.js` archives now record `source: "migrate.js"` and the bucket in the manifest (archives written before this change lack them and are refused by `restore.js`; none exist on the live project). `migrate.js` exports `isRetiredDocPath` and `isRetiredFileName`.

| Requirement | Built | Evidence (`functions/test/migrateDance.test.js`) |
|---|---|---|
| Gate (both) | flags, `chorevo-dea05` only, owner credentials, CI, emulator variables: the shared `checkTarget` | Part 1c CLI lists: each refusal exits 2 and never reaches `adminServices`; a control case with everything valid does reach it |
| Dry-run report (both) | `--write-dry-run-report`, new file outside the repository; counts and SHA-256 per-item hashes only; the real run refuses a report from another script, project, bucket, an emulator run, older than 24 hours, altered, or one the current data no longer matches | unit checks per field; emulator: the report text has no names, emails, photo links, uids, titles, document ids or file names; altered items with a recomputed digest refused |
| Typed confirmation (both) | after the summary (and, for the rebuild, after the archive is verified); anything but the project id, or no terminal, stops with nothing written | wrong, empty, other-project and missing answers on the emulators write nothing; asked once, at the right moment |
| T157 archive | every existing `leaderboardStats` document written outside the repository, read back, and checked to hold exactly the current entries (paths and content) before any write | `verifyArchive` unit test (missing, changed, extra entry, a file, wrong source, project, checksum); emulator: an archive missing one entry stops the run before the prompt |
| T157 result | only `consistencyEntry` entries for opted-in users with a username; every other entry deleted, including dance entries with `displayName`/`photoUrl` (and an email field) | emulator: board is exactly u1 and u4 with consistency stats; archive holds the 4 old entries byte for byte; nothing outside `leaderboardStats` changed |
| T157 migration check | `--migration-report` (a `migrate.js` live dry-run report, same project and bucket, at most 24 hours old) must show 0 documents and 0 files; `--skip-migration-check` instead still needs the typed id and the prompt says it was skipped | unit and CLI refusals; emulator: unmigrated data refused, skip with a wrong answer writes nothing, skip with the id succeeds |
| T157 check after the run | re-read: no `displayName` or `photoUrl`, opted-in set matches, entry count equals the plan and the dry-run report; otherwise `incomplete` | emulator `verify` test |
| T158 archive | only an archive whose manifest says `migrate.js`, for this project and bucket, that verifies (manifest, checksums, MD5) and holds only retired dance paths (no duplicates); checked before any Firebase call, dry runs too | unit refusals (missing, damaged JSONL, damaged file, leaderboard archive, unmarked, project, bucket, a profile document, a profile photo, a duplicate); emulator: leaderboard and forged archives refused, nothing written |
| T158 no overwrite | any existing target document or file: refused with counts per collection and folder; documents written with `create`, files skipped if they exist right before the save and saved with a generation-0 precondition | emulator: conflicts listed (`{"danceLibrary":1}`, `{"danceVideos/":1}`), refused live, on the emulators and from the CLI; race test: an existing document and file are not overwritten. The Storage emulator ignores the generation precondition (found here: it overwrote), so the existence check is what the tests cover; Cloud Storage enforces the precondition |
| T158 warning | in every summary, the prompt and the README: after T135 and T136 are deployed, restored data has no functions or client rules (Admin SDK only); `deleteUserData` still removes it per user (checked against `functions/index.js` and `account.js`; `meta/danceCategories` and root `danceTemplates` files are not per user, which the warning says) | emulator: prompt and dry-run report carry it |
| T158 check after the run | every archived path read again; restored counts must equal the archive's, else `incomplete` | emulator: full restore equals the data before the migration (types, file contents, content types, tokens); a restore missing one document and one file reports `incomplete` |

Mutation checks (each applied alone, the emulator suite run, the file restored byte for byte): rebuild run without the migration check (2 tests failed), CLI without it (1), no comparison with the dry run (2), archive not verified (1), no typed confirmation (3), no terminal check (1), `displayName`/`photoUrl` not checked after the run (1), count not compared (1), report header not checked (4): **9 of 9 caught**. The run was then **stopped by Claude Code because the system was low on memory**, during R1 (restore: archive source not checked). R1 was left applied in `restore.js` and was restored by hand (verified by search; the suite then passed 69 of 69). Not run: R1-R10 (restore: source, outside paths, conflicts, comparison with the dry run, typed confirmation, count check, archive digest in the report, bucket, terminal check, project), A1-A2 (no-overwrite documents and files), S1 (shared typed answer). **T158 stays unchecked until these run**; the harness is `mutate.js` in the session scratchpad (`node mutate.js R A S`).

Checks: `MIGRATION_TESTS_REQUIRE_EMULATOR=1 npm run test:migration` 69 of 69 (was 45; 24 new); `cd functions && npm test` 370 tests, 343 pass, 0 fail, 27 skipped (the emulator-only migration tests). Temporary folders: the tests clean up after themselves on a pass; 27 left by failing runs (the two first runs and the mutation runs; fixture data and fake credentials only) were deleted. Rules and app unchanged, not rerun.

Docs: README (safety model for all three scripts; "Live run on chorevo-dea05" with backup including a `leaderboardStats`-only export, migrate dry run, real run, final dry run, rebuild dry run, real run, and a check; separate "Rollback" with `restore.js` and the `gcloud firestore import` alternative and its caveat), `DEPLOYMENT.md` and the tasks.md Dependencies gate now read "until the migration and the leaderboard rebuild have run", `SECURITY.md` describes the live gate.

Still blocking T132 (owner only): the live backup, migration (T156) and leaderboard rebuild (T157) on `chorevo-dea05`, with counts recorded here; then the push or deploy, then the README step 7 check once more.

#### T158 mutation checks finished (2026-12-09)

Owner's instruction: finish T158 only by running the remaining mutation checks on the emulators, one at a time. The scratchpad harness (`mutate.js`, outside the repository) still existed and was reused, with two fixes: the ID filter now matches exactly (`R1` no longer also selects `R10`), and after each restore it fails unless `git diff` on `scripts` and `functions` is empty. Each of the 13 patterns was first confirmed to occur exactly once. Then, for each mutation in turn: apply it, kill any emulator on ports 8180/9299/4410/4510, run `MIGRATION_TESTS_REQUIRE_EMULATOR=1 npm run test:migration`, restore the file byte for byte (compared with the saved bytes), kill the emulators again and check `git diff --quiet`. Each run took about 1 m 50 s, in the foreground; there was no memory stop this time.

| Mutation | Failing tests (of 69) |
| --- | --- |
| R1 restore: archive source not checked | 2 (archive refusals; emulator leaderboard and outside-path archive) |
| R2 restore: paths outside the dance data allowed | 2 (same two) |
| R3 restore: conflicts not refused | 2 (emulator conflicts listed; emulator wrong id / changed target) |
| R4 restore: no comparison with the dry run | 1 (emulator changed target) |
| R5 restore: no typed confirmation | 2 (emulator live flow; emulator wrong id) |
| R6 restore: restored counts not compared with the archive | 1 (emulator incomplete restore) |
| R7 restore: report not tied to the archive (digest) | 3 (report checks; CLI refusals; emulator altered report) |
| R8 restore: bucket not checked | 1 (archive refusals) |
| R9 restore CLI: no terminal check | 1 (CLI refusals) |
| R10 restore: archive project not checked | 1 (archive refusals) |
| A1 no overwrite: documents written with `set` instead of `create` | 1 (emulator race test) |
| A2 no overwrite: existing files not skipped | 1 (emulator race test) |
| S1 shared `safety.js`: typed answer ignored | 5 (unit confirmation; emulator wrong id for T156, T157, T157 skip path, T158) |

**13 of 13 caught**, with no test added or changed; with the 9 rebuild checks above, 22 of 22. `git diff` was empty after every mutation.

Checks after the mutations: `MIGRATION_TESTS_REQUIRE_EMULATOR=1 npm run test:migration` 69 tests, 69 pass, 0 fail, 0 skipped; `cd functions && npm test` 370 tests, 343 pass, 0 fail, 27 skipped (the emulator-only migration tests). No emulator port was left open. Temporary folders: the failing mutation runs left 54 fixture folders in the system temp folder (`dance-archive-*` 19, `dance-src-*` 33, `dance-cli-restore-*` 2, all dated 2026-12-09, holding fake test data; the `chorevo-dea05` id in them is the test target, not live data). All were deleted; none remain. Nothing touched the live project, and nothing was committed, pushed or deployed. T158 checked off; T132 still open.

**Next eligible work:** the owner's live backup, migration (T156), leaderboard rebuild (T157; README "Live run") and T132 counts, then the deploy (push to `main`); T137 index deploy after T134 and T135 are live; a full `connectedDebugAndroidTest` run.

## Exercise session start-up and review-screen fixes (2026-12-09)
- **Report:** as patient1, "Allow camera" seemed to do nothing. **Cause:** the pose model's GPU delegate took about 50 s to start on every cold launch (log: repeated "Failed to import CPU host memory to GPU", `CameraX` opening only at +50 s), and the screen stayed on the permission panel throughout.
- **Fix:** the session shows the loading stage as soon as the camera is granted (`ExerciseSessionViewModel.onCameraPermissionResult`); `ExercisePoseDetector` now runs on the CPU (`useGpu = false`) and the session controller no longer assumes a GPU.
- **Measured on the phone (SM-A576B, cold start):** camera open under 1 s after the model (was about 50 s); detection averaged 34 ms per frame, maximum 84 ms, over 190 frames. **Caveat:** measured with the camera pointed at a wall, nobody in frame; with a person in view the pose stage costs more. Not re-measured under load or on a low-end phone.
- **Tests:** `CameraPermissionStageTest` (2); exercise UI tests 17 pass on the phone; unit suite 1237 pass.
- **Also in this change set (uncommitted):** reference-analysis progress, queued/stalled/failed states and Try again on the review screen (`AnalysisProgressTest`, 8 tests; therapist UI tests 10 pass); the 10-repetition approval minimum removed on the owner's instruction (SC-002 and T062 amended).

## Phase 14: polish, verification and acceptance (2026-12-09, partial)

Scope: the user asked to complete Phase 14. Done here: the static parts of T141 and T142, T145 (analysis report, no artifact remediation yet), T146 (converge, partial scope) and T148. Device and people work (T140, T143, T144, the T141 network capture, the T142 rules run, T147) is left to the team and the owner. Nothing committed, pushed or deployed.

### T141 privacy pass: static part done, one leak fixed; network capture not run
- **Found:** `summaryFromSession` and `summaryFromPainLog` in `functions/index.js` logged `"Pain alert"` with `patientUid`, so Cloud Logging showed which patient had reported severe pain (constitution II, FR-062). The guard in `functions/logging.js` cleans metadata keys but does not check the message text, and `patientUid` is not a forbidden key, so the line passed.
- **Fix:** both handlers now log `"Therapist alert"` with `{ sent, reason }` only. The push itself was already neutral and follows research R13 (username only, no level or body detail).
- **Test:** new case in `functions/test/painAlert.test.js` ("the alert is logged without the patient, the pain level or a health word"), for a severe pain log and a severe in-session event. It failed before the fix (1 fail of 12) and passes after.
- **Functions suite** (`cd functions && npm test`, Node 22.23.5, cloud workspace copy of the repository files): before the change 370 tests, 343 pass, 0 fail, 27 skipped; after it 371 tests, 344 pass, 0 fail, 27 skipped. The 27 skips are emulator-only cases (`npm run test:migration`), not run here.
- **App, read only:** in the files read, `Log.*` calls carry no health fields (reminder times, group listener errors, push-token failures). `AnalyticsEvents` has only sign-up, login and group events, and `TelemetryPrivacy` filters keys and scrubs crash messages. Push texts are neutral ("Your exercises are ready when you are.", "Your physiotherapist updated your plan.", the pain alert per R13). Not every app file was read. Covered: telemetry, notification, progress, safety, the exercise session path, therapist link and patient screens, enrollment and groups view models.
- **Still open for T141:** a network capture of a full live session showing no camera frame leaves the device (SC-010). The functions change is not deployed, so the live project still logs the old line until a deploy is authorized.

### T142 security review: static part done; rules suite not run here
- Read `firestore.rules` and `storage.rules` (device copies read 2026-12-09) against `contracts/firestore-access-matrix.md`. Every matrix row has a matching rule: owner-only health subcollections, consent-gated session and pain-log creates, the `exerciseReadable` check, claim-gated public or published content, Functions-only access records, invites, summaries, consistency, leaderboard and admin queue, link updates limited to the allowed fields, and summary reads that re-read the link on every access.
- **Doc gaps (LOW):** `users/{uid}/fcmTokens`, `users/{uid}/friends` and `meta/{docId}` have rules but no matrix row. Legacy `communityPosts` (create is closed) are readable by any signed-in user without `hidden` handling. Storage lets readers of an exercise get its media by path, where the matrix says "through download URLs": the effect is the same audience.
- **Rules suite (team's PC, finished 16:32 local, current `firestore.rules` and `storage.rules`):** `npm test` in `rules-tests`: 254 tests, 254 pass, 0 fail, 0 cancelled, 0 skipped, 0 todo (output saved as `rules-tests/rules-results.txt`). The "PERMISSION_DENIED" and "evaluation error" lines in the output are the expected denials; one Storage evaluation exception (`storage.rules` line 20, `visibility` undefined) is a denial path for a missing exercise, not a failure. The earlier "271 of 271" in the T135 line does not match this count; 254 is what the suite has now.
- **Earlier frozen run:** the first attempt hung after an `INTERNAL UNHANDLED ERROR: TypeError: object is not a function` inside protobufjs while the Firestore client loaded its protos, during `community-moderation.test.js`. That file on its own then passed 27 of 27 and the full suite passed. A load test here with the same versions (firebase 13.0.0, protobufjs 7.6.6, 120 connections) did not reproduce it. Most likely a one-off on a memory-pressed PC; if it recurs, rerun with the Android emulator closed.
- **T142 done.**

### T145 analyze: report produced (read only), remediation awaits the owner
Findings (severity, then summary):
- **HIGH: SC-002 amended to "at least 1" repetition** (2026-12-09, owner's instruction), and T062 was approved on a 2-rep clip looped 6 times. Constitution V says specifications must not be weakened to match code. The amendment is recorded as the owner's decision, but no constitution-level justification is recorded. Owner decision needed: keep it (and record why it is not a weakening) or restore a minimum.
- **HIGH: release gates still open while Phase 14 runs:** T110 (education cards need physiotherapist review), T132 (live migration counts), T158 (mutation checks unfinished) and T147. "Phase 14 last" is not literally met; the Phase 14 work that does not depend on them was done anyway.
- **MEDIUM (resolved): unit test counts disagreed** (852 and 861 after T134/T153, 1237 in the start-up fix entry). Fresh run on the team's PC, 2026-12-09 15:58 local: `./gradlew :app:testDebugUnitTest` 871 tests, 0 failures, 0 skipped (`app/build/reports/tests/testDebugUnitTest/index.html`). The "1237" in the start-up fix entry is wrong; 871 is the current count.
- **MEDIUM: full `connectedDebugAndroidTest` (215 tests) has never completed** in one run.
- **MEDIUM: SC-001 and SC-013 do not say whether "a user can" means every participant or a share.** `pilot-plan.md` uses every participant and flags it for the owner.
- **MEDIUM: 22 checked tasks** (T093, T095-T097, T106, T108, T109, T111-T114, T116-T125, T127) are not named by ID in this file. Their evidence is described in ranges ("T115 to T128") or in the task lines.
- **LOW: constrained fields are not cited as `data-model.md Entity.field` in tasks:** Exercise.goal, .purpose, .authorUsername, .changeNote, .bodyArea; Program.title, .progressionNote, .changeNote; Enrollment.programTitle, .durationWeeks, .startDate, .exerciseTitles; Comment.text; Therapist verification.reviewNote. All except reviewNote (written by a Function) are enforced in `firestore.rules`.
- **LOW: FR-117 "a simple page" is vague.** The `tasks.md` Notes line "next is T159" is stale after T146.
- **Coverage:** every FR (63) and SC (18) is referenced by at least one task. There are no undefined references and no placeholders in spec, plan or tasks.
T145 stays open until the owner decides the HIGH items and the remediation is applied.

### T146 converge: findings appended as Phase 15 (T159-T161); scope partial
- The assessment used the code read this session and the previous one: rules, all functions, the exercise session path, telemetry, notifications, progress, safety and therapist links. It did not inspect every FR in code.
- **Appended:**
  - T159: physiotherapist confirmation of the severe-pain threshold (FR-007 says it must be confirmed before release, and no task tracked it).
  - T160: the functions log guard should screen message text, which is how the T141 leak got through.
  - T161: debug `demo-*` sessions never sync under the `exerciseReadable` rule, because those exercises are not in Firestore.
- T146 stays open until a full per-requirement pass is done.

### T148 pilot plan: done
`pilot-plan.md` written: method, start and stop points, pass rule, roles and data handling for SC-001, SC-006, SC-009, SC-012, SC-013 and SC-014. It uses no analytics and no camera recording, and pilot sessions start only after the T147 legal sign-off. Participant numbers are proposals, and the owner names the role holders. The pilot has not run.

**Next eligible work:** rules suite run (T142); TalkBack, 200% font and touch-target pass (T140); network capture (T141); low-end performance run (T143); the 15 quickstart scenarios (T144); owner decisions on the T145 HIGH items; T159-T161; the release gates above.

### T160 log message screen: done (2026-12-09, 17:20 local)
- `functions/logging.js`: `cleanMessage` now replaces any message containing a health term (pain, note, condition, diagnos, injur, surg, symptom, medic, reps; and form score, ROM degrees, body area with spaces, underscores or hyphens removed) with "Log message withheld (health term)". Metadata cleaning is unchanged.
- Tests in `functions/test/logging.test.js`: health words in messages are withheld (14 phrasings); near-misses such as "Report handled" and "Cannot exceed the limit" are kept; every fixed message in `functions/*.js` passes unchanged (so no existing log line is hidden).
- Seen failing first (1 of 15). Mutation checks: without the message check 1 test fails; with "rep" instead of "reps" 2 fail (it would hide "Report handled").
- Functions suite (cloud workspace copy, Node 22.23.5): 374 tests, 347 pass, 0 fail, 27 skipped (emulator-only). Not deployed.

### T161 demo sessions stay on the phone: done
- `SeedExerciseIndex.isDemoId` (`demo-` prefix, the four bundled debug demos). `ExerciseSessionRepository.syncPending` skips those rows, because the `exerciseReadable` rule refuses them since the demos are not in Firestore. The summary says "Demo exercise: saved on this phone only, not uploaded." and history says "Demo exercise: kept on this phone only." Real sessions are unchanged.
- Two new unit tests in `ExerciseSessionRepositoryTest`: a demo session is never sent while a real one syncs once; the summary text for demo and real sessions.
- Verified on the team's PC, 2026-12-09 17:24 local: `./gradlew :app:testDebugUnitTest` BUILD SUCCESSFUL, 873 tests, 0 failures, 0 skipped; `ExerciseSessionRepositoryTest` 16 of 16 including both T161 tests. **T161 done.** Not yet checked by hand on the phone.

### T145 remediation (2026-12-09, owner approved: "complete 1, 2, 3"; SC-002 decided by the owner)
- **SC-002 (HIGH): minimum restored.** The owner chose to restore the 10-repetition minimum. `spec.md` SC-002 is back to "a human count of at least 10 recorded repetitions", with a history note. In the app, `RepCountCheck.MIN_HUMAN_REPS` is 10 again (`ReferenceProposal.kt`), and the review screen says a demo needs at least 10 repetitions and offers a timer instead (`ReferenceReviewScreen.kt`). `ReferenceProposalTest` now expects 9 of 9, 3 of 3 and 1 of 1 to fail. `TherapistContentUiTest` checks the message, and that a matching count of 9 still cannot approve. The T062 line now says the same. New task **T162**: re-review any exercise approved for live feedback while the 1-rep rule was in force (the clip approved on a looped 2-rep demo is one to check).
- **Release gates open during Phase 14 (HIGH): accepted.** T110, T132, T147 and T158 stay tracked as open release gates. Phase 14 work that does not depend on them went ahead; no release before they close.
- **Unit test count (MEDIUM): resolved** (871, then 873 after T161; see above).
- **Full instrumented run never completed (MEDIUM): still open**, now part of T144.
- **SC-001 and SC-013 wording (MEDIUM): resolved for measurement.** `pilot-plan.md` uses "every participant"; the owner may set a share instead before the pilot. The spec text is unchanged.
- **22 tasks without IDs in progress.md (MEDIUM): accepted.** Their evidence is in the range entries ("T115 to T128") and the task lines. No history rewritten.
- **Constrained fields not cited in tasks (LOW): accepted.** All are enforced in `firestore.rules` (reviewNote by a Function). Task lines not rewritten.
- **Access matrix gaps from T142 (LOW): fixed.** Rows added for `fcmTokens`, `friends`, `meta` and legacy `communityPosts`; the `exerciseMedia` read cell now matches the rules.
- **FR-117 "a simple page" (LOW): accepted** (the built page is `functions/exercise.html`). The `tasks.md` Notes line now says the next ID is T163.
- **Verified on the team's PC (2026-12-09):** `./gradlew :app:testDebugUnitTest` at 17:41 local: 873 tests, 0 failures, 0 skipped (`ReferenceProposalTest` 17 of 17). `connectedDebugAndroidTest` for `TherapistContentUiTest` at 17:46 local on a CPH2293 phone (Android 13): 10 of 10, including `approvalNeedsTenHumanCountedRepsWithinTenPercent`. **T145 done.**

### T146 converge, full pass: done (2026-12-09)
- **Method:** every FR in `spec.md` (63) was checked against code read this session: the session path, safety, progress, program, therapist, community, notification, telemetry and routing files, all functions, and both rules files. Where a checked task already showed tests for an FR, I confirmed the code is there; where none did, I read the screen or module. This is a code reading, not a device run; behaviour on a device is checked by T144.
- **Confirmed present** (examples): demo at half and quarter speed with replay (FR-012, `DemoSpeeds`); author and updated date (FR-013); search by name with body area, goal and difficulty filters (FR-010); pause, resume and restart of a program (FR-031); missed days shown without a count (FR-035); clinician suggestion on rising pain (FR-043); milestones (FR-052); summary for a chosen period, shared by an explicit action (FR-060); onboarding for existing users (FR-071); per-patient sets, reps and rest days on assignment (FR-101); pre-post health warning (FR-116); recovery context delete (FR-004); text-to-speech cues (FR-024).
- **Gaps appended as Phase 16:**
  - **T163 (FR-117, partial):** the server page for shared exercise and program links exists (T126), but the app has no share action and `ShareLinks` builds only group invite links.
  - **T164 (FR-113, partial):** members cannot be reported. App, rules and function accept exercises, programs, comments, posts and replies only. The fix is to add member reports or to amend FR-113 with the owner's approval.
  - **T165 (unrequested, LOW):** the sign-in and onboarding screens still show the dance-era `DancingFigure` animation.
- Not findings: the dance-named pose classes (`ByteTrackDancerTracker`, `HandTrackAssigner`, `HolisticLandmarkerHelper`) are still used by the reference generator; renaming them is not needed for the spec.
- The `tasks.md` Notes line now says the next ID is T166 (a note, not a task line).
- **T146 done.**

### T158 mutation checks: harness added, unit half run here
- `scripts/migrate-dance/mutation-check.js` (development tool, new) applies 15 mutations one at a time: R1-R10 plus R8b and R9b, which split R8 and R9 into their two code paths, and A1, A2 and S1. For each it runs the migration tests, then restores the file byte for byte and checks the restore. It never touches Firebase; with `--unit` it skips the emulators.
- **Run here with `--unit`** (Node 22.23.5, no emulators, 41 unit tests): 9 of 15 caught (R1, R2, R7, R8, R8b, R9, R9b, R10, S1). R3, R4, R5, R6, A1 and A2 are covered only by the emulator tests, which cannot run in the cloud workspace (the emulator download is blocked there). After the run all three files' SHA-256 matched the originals.
- **T158 stays open** until the full run (`node ../scripts/migrate-dance/mutation-check.js` in `functions`, emulators on the team's PC) reports every mutation caught.
- **First full run (17:46 local, team's PC):** stopped at the baseline, before any mutation. The unchanged suite had 34 pass and 35 fail, because `firebase-admin` could not be loaded (`safety.js` `adminServices`): `functions/node_modules` is missing on that PC. No file was changed by the harness. Next: `npm ci` in `functions`, then run it again.
- **Full run, team's PC, finished 18:13 local (`functions` packages installed with `npm ci`, emulators on the PC):** baseline 69 of 69 pass, then **15 of 15 mutations caught**: R1 (2 failed), R2 (2), R3 (2), R4 (1), R5 (2), R6 (1), R7 (3), R8 (1), R8b (1), R9 (1), R9b (1), R10 (1), A1 (1), A2 (1), S1 (5). Output in `functions/mutation-results.txt`. Afterwards `restore.js`, `archive.js` and `safety.js` were compared byte for byte with the copies read before the run: identical. **T158 done.** No live project was touched; T132 (the owner's live migration) stays open.

### Phase 14 push to main (2026-12-09, owner's decision)
- The owner chose to push the Phase 14 work to `main` before T132. Because a push to `main` deploys to `chorevo-dea05` with `--force` (`.github/workflows/firebase.yml`), the push depends on the `production` environment requiring a reviewer, so the deploy job waits and is not approved until T132 is done. The `tasks.md` Dependencies rule is amended to say so. Phase 14 is not complete: T140, T141, T143, T144 and T147 are open. The push was made by the owner; Claude did not commit, push or deploy.

### T166 profile restored without dance content (2026-12-09, owner request)
- After the Phase 13 pull the profile lost its stats, streak ring and tabs. They are back with physiotherapy data only: patient (Sessions, Day streak, This week; tabs Activity and Pain) and physiotherapist (Exercises, Programs, Patients; tabs Public, Private, Patients). Points, levels, achievements, weekly challenges and the Uploads, Liked and Learners tabs stay retired (FR-070); the consistency card covers milestones (FR-051, FR-052). No Liked list: the app has no query for liked exercises.
- **Verified:** `ProfileViewModelTest` 5 of 5 pass (JDK 17, `:app:testDebugUnitTest --tests`); `:app:assembleDebugAndroidTest` builds with the updated `UserProfileScreenTest`.
- **Not verified:** the instrumented `UserProfileScreenTest` has not run on a device (no phone connected), nor has the screen been seen on a phone. T166 stays open.
- Note: after the Android Studio update the old `Android Studio\jbr` folder is broken; the new install is `Android Studio1` (JDK 25). Builds here used JDK 17.

### T166 full old profile restored in exercise wording (2026-12-09, owner request)
- The owner asked for the full old profile page with dance wording changed to exercises, points and badges computed on the server, and a Liked tab backed by a query. Restored: streak-ring avatar, stats row (Exercises or Sessions, Liked, Streak x/7, Points), weekly streak card, achievements (levels Beginner to Champion, badges), tabs (patient: Liked, Activity, Pain; physiotherapist: Exercises, Private, Liked, Activity, Patients). Dance uploads, challenges and analytics stay gone (FR-070 and the spec's points row amended).
- Server: `functions/rewards.js`, `pointsFromSession` (renamed from the retired `rewardsFromSession`), also run by `weeklyGoals`; writes `users/{uid}/rewards/current`. `firestore.rules`: rewards owner-read, own-likes collection-group read (the existing `likes.uid` collection-group index is enough). `rules-tests/retired-dance.test.js` amended: a like is readable by its giver anywhere, never by anyone else.
- **Verified:** functions `node --test` 359 pass, 27 skipped (emulator tests), 0 fail; rules `npm test` with the emulator (JDK 25) 259 of 259; `ProfileViewModelTest` 8 of 8 and `RewardsTest` 6 of 6 (JDK 17); `:app:assembleDebugAndroidTest` builds after `:app:clean` (earlier attempts failed on a crashed Kotlin daemon and stale generated Hilt sources).
- **Not verified:** `UserProfileScreenTest` on a device (none connected); the screen on a phone; the full unit suite; the new function and rules are not deployed, so points stay 0 and Liked stays empty in production until `firebase deploy` of functions and rules. T166 stays open.
- **Device run (2026-12-09, 19:50 local, phone R5GL43QPYMB, signed in as patient1):** `UserProfileScreenTest` 20 of 20 pass (two of my own assertions had matched the stat and the tab title together; fixed). The screen shows the avatar with stats (3 Sessions, 1 Liked, 0/7 Streak, 0 Points), Weekly Streak, Achievements (Beginner, 200 to Mover), the Consistency card, Consistency board, My therapist, and the Liked tab listing one exercise. Points are 0 because `pointsFromSession` is not deployed. The Liked list loaded under the rules now live in production. The physiotherapist view was covered by the instrumented tests only, not seen on the phone. T166 ticked for code and tests; deployment is separate.

### T167 consistency board joined by default, moved to Community (2026-12-09, owner request)
- The board is now on by default: `functions/leaderboard.js` `isOptedIn` is true for anyone with a username unless `leaderboardOptIn === false`; the app reads the flag the same way. It is the first tab (Board, My groups, Discover) of Community; the profile button and the standalone `LEADERBOARD` screen and route are removed. FR-114, the contracts, access matrix, data model and plan updated.
- Privacy note for the owner: every signed-in user can now see a person's username, streak and weekly plan on the board unless they leave. Pain, notes and real names are never on it.
- **Verified:** functions `node --test` 360 pass, 0 fail, 27 skipped (three old opt-in tests rewritten, two added); full unit suite 886 tests, 0 failures; on the phone `UserProfileScreenTest` 20, `AppRouterTest` 28, `GroupsScreenTest` 28 (new `boardTab_isFirst_showsTheBoard_andHidesTheNewGroupButton`); Board tab (patient1 listed, "Leave the board") and the profile without the button seen on the phone.
- **Not verified:** leaving and rejoining on the phone; the physiotherapist view; the new default for people who never chose, until `functions` is deployed (people already on the board are unaffected). Rules tests not rerun, because the rules did not change.

### T168 My therapist as a profile tab (2026-12-09, owner request)
- Patients now see Liked, Activity, Pain and Therapist in one tab row. The Therapist tab holds the whole link flow (code or QR entry, sharing choices, alerts, end the link), shown inside the profile with its own scroll and heading turned off (`embedded`). The "My therapist" button, `Screen.MY_THERAPIST` and `openMyTherapist` are removed; the Home hint now says "Profile, Therapist". Physiotherapists have no Therapist tab.
- **Verified:** unit suite 886 tests, 0 failures; on the phone `UserProfileScreenTest` 20 (the button test replaced by a tab test and a hidden-for-physio test), `AppRouterTest` 26 (two My-therapist navigation tests removed with the screen), `LinkAssignTest` 4; the tab seen on the phone showing the linked physio, the plan, the sharing toggles and severe pain alerts.
- **Not verified:** entering a code, scanning a QR code and ending a link from inside the tab on the phone (the screen's own tests cover those flows unchanged).

### T169 board in the original leaderboard layout (2026-12-09, owner request)
- The Board tab now looks like the original leaderboard: podium (2nd, 1st raised with a crown, 3rd; gold, silver, bronze; blocks rise in), ranked rows, metric chips, pinned "Your position" card, shimmer and animated empty state. It ranks only consistency: chips are Streak and This week (`BoardMetric`; ties share a rank). People show as @username with an initial avatar (FR-110). The old Sessions, Similarity and Active Days metrics, photos, and the Global/Friends tabs with add-friend are deliberately not restored (FR-114 forbids ranking reps or form; friends was a dance feature).
- **Verified:** unit suite 888 tests, 0 failures (new ranking and view model tests); on the phone `ConsistencyBoardScreenTest` 6 (podium, pinned position, chips, leave, empty state, no dance wording) and `GroupsScreenTest` 28; the board seen on the phone with one person on it (patient1, #1, gold block, "Your position").
- **Not verified:** the podium with three or more people and the This week chip on a real device (covered by the screen and ranking tests, but only one real account is on the board); the Friends view, which was not built.

### T170 no leaving the board, no Consistency card on the profile (2026-12-09, owner request)
- The Board tab no longer has the "You are on the board" card or "Leave the board" and "Join again"; the store, view model and screen no longer read or write the choice. A person without a username sees a note to choose one. The profile no longer shows the Consistency card (streak and planned days); the Weekly Streak card, stats and achievements remain. FR-114 amended: there is no way to leave in the app.
- Privacy note for the owner: every signed-in user can see the username, streak and weekly plan of everyone with a username, with no opt-out in the app. Someone who had already left stays off the board (the server honours `leaderboardOptIn: false`) and now has no way back.
- **Verified:** unit suite 886 tests, 0 failures; on the phone `ConsistencyBoardScreenTest` 7 (new: no way to leave, username note), `UserProfileScreenTest` 20 (consistency test now asserts the card is absent and the weekly streak present), `GroupsScreenTest` 28, `AppRouterTest` 26; Board tab and profile seen on the phone.
- **Not verified:** the username note on a real account without a username.

### T171 Exercises tab as a video feed with drop-down filters (2026-12-09, owner request)
- Body area, goal and difficulty are now three drop-downs side by side at the top (first entry clears each). Below them the exercises are a full-screen vertical feed like the original dance feed, without dance wording: demo video plays, double-tap or the heart likes, comments open in a sheet, share sends the exercise link, and "Open exercise" opens the detail (precautions first, unchanged). The education cards are the last page. The name search box is gone.
- Filters and the feed position are kept when an exercise is opened and closed. Exercises without a demo video show a note instead of a player; the feed stays above the floating bar as before (no change to the navigation layout).
- **Verified:** unit suite passes; on the phone `ExerciseLibraryScreenTest` 8, `ExerciseDetailTest` 6 (two old library tests rewritten), `AppRouterTest` 26; the feed and an open drop-down seen on the phone with a demo video playing.
- **Not verified:** swiping through several videos and the comment and share sheets by hand on the phone (the comment sheet reuses the existing social section); only one exercise with a demo exists in the test data; the share link opens the exercise page only once `functions` and hosting are deployed.


### Deploy of functions and rules (2026-12-09, owner request)
- `firestore.rules` released to `chorevo-dea05`. All 38 functions defined in `functions/index.js` deployed (37 updated, `pointsFromSession` created), by name so nothing was deleted.
- Six functions still exist in production with no source and were NOT deleted (no authorisation): `danceDerivedFields`, `danceLikeCount`, `danceShare`, `revokeLinksWhenPrivate`, `rewardsFromSession`, `weeklyChallenges`. `rewardsFromSession` and `weeklyChallenges` may still write points or challenge data alongside the new code; the owner should decide whether to delete them.
- **Not verified after deploy:** points appearing for a real account, the Liked tab on a phone, and who is on the board under the default-joined rule.

### T172 no second pain button after the session (2026-12-09, owner request)
- The session summary no longer shows "How does it feel now? / Log pain". Pain reported with the in-session "I'm in pain" button is already saved with the session and still appears in the summary's pain note; pain can still be logged any time from Progress. FR-040 amended; T095's post-session prompt is superseded.
- **Verified:** unit suite passes; on the phone `PainLogTest` 7, `AppRouterTest` 26, `ExerciseDetailTest` 6, `ExerciseLibraryScreenTest` 8 (an earlier run failed only because adb dropped; rerun passed).
- **Not verified:** the summary screen after a real session on the phone (no existing test covers `SessionSummaryScreen`).

### T173 physiotherapist profile: verified tick, video grid, no Private tab (2026-12-09, owner request)
- A verified physiotherapist now has a tick beside `@username` on the profile; the My Content page no longer shows the "Verified physiotherapist" banner (it still shows for pending, rejected, suspended and unverified accounts, with the Verify button).
- The profile's Exercises tab is a three-column grid of video previews (frame from the demo video, play icon, title) as in the original profile; tapping one opens a full-screen preview with the video, title, purpose and chips. The Private tab is gone; drafts and private exercises are in My Content.
- Exercises without an uploaded demo (bundled debug demos) show a plain tile with an exercise icon instead of a frame.
- **Verified:** unit suite passes (new view-model test for the tick and preview addresses); on the phone `UserProfileScreenTest` 23 and `AppRouterTest` 26.
- **Not verified:** the physiotherapist profile on a real device with uploaded videos (no physiotherapist account is signed in on the phone); video frames loading from Storage addresses.

### T174 physiotherapist profile: audience drop-down, edit and delete, no streak or achievements (2026-12-09, owner request)
- The Exercises tab has a "Show: Everyone / My patients only" drop-down: Everyone lists public exercises, My patients only lists private ones (the physiotherapist's own patients). Drafts and hidden ones carry a Draft or Hidden label.
- Opening a tile shows the preview with Edit and Delete. Edit opens the existing exercise editor (and reference review) from the profile and returns to the profile when closed; Delete asks first, then removes the exercise and reloads; a failure shows a message.
- The Weekly streak card and the Achievements panel are no longer shown on a physiotherapist's profile (patients keep them). The Streak and Points figures in the stats row are still there for physiotherapists; the owner did not ask to remove them.
- **Verified:** unit suite passes (new delete test); on the phone `UserProfileScreenTest` 28 and `AppRouterTest` 26.
- **Not verified:** editing, saving and deleting on a real physiotherapist account (none is signed in on the phone); that returning from the editor shows the changed exercise.


### T175 physiotherapist profile: no Liked tab, likes and comments on tiles (2026-12-09, owner request)
- A physiotherapist's profile no longer has the Liked tab or the Liked figure in the stats row (patients keep both). Each exercise tile in the Exercises tab shows its like and comment counts at the bottom right.
- **Verified:** unit suite passes; on the phone `UserProfileScreenTest` 30 and `AppRouterTest` 26.
- **Not verified:** the counts on a real physiotherapist account with live likes and comments.

### T176 physiotherapist profile: no Activity tab, points or streaks (2026-12-09, owner request)
- A physiotherapist's profile no longer has the Activity tab, the Streak and Points figures, or the streak badge on the avatar. Their tabs are Exercises and Patients; the stats row shows only the Exercises count. Patients are unchanged.
- **Verified:** unit suite passes; on the phone `UserProfileScreenTest` 31 and `AppRouterTest` 26.
- **Not verified:** the physiotherapist profile on a real account.

### T177 Patients count on the physiotherapist profile (2026-12-09, owner request)
- The stats row now shows Exercises and Patients (active linked patients). **Verified:** `UserProfileScreenTest` 32 and `AppRouterTest` 26 on the phone; unit suite passes. **Not verified:** on a real physiotherapist account.

### T178 no Community for physiotherapists (2026-12-09, owner request)
- A physiotherapist's bottom bar is My Content, My Patients and Profile. Community cannot be reached by the tab, by a group invite link or by a group invitation notification (all ignored for a physiotherapist). Patients are unchanged. Physiotherapist data already in groups (posts, memberships) is untouched; nothing was deleted.
- **Verified:** unit suite passes; on the phone `AppRouterTest` 26, `UserProfileScreenTest` 32, `GroupsScreenTest` 28.
- **Not verified:** on a real physiotherapist account; whether a physiotherapist can still be added to a group by a patient or an old invite (the server rules were not changed).

### T179 Patients tab removed from the physiotherapist profile (2026-12-09, owner request)
- The physiotherapist profile no longer has a Patients tab (the linked patients are listed in My Patients). The Patients count stays in the stats row beside Exercises. With only the Exercises grid left, the tab row is not drawn.
- Read as the physiotherapist's Patients tab; if "patient section" meant something else, it is not what was changed.
- **Verified:** unit suite passes; on the phone `UserProfileScreenTest` and `AppRouterTest` 26 pass (profile count in the next line).
- **Not verified:** on a real physiotherapist account.

### T180 My Content page redesign for physiotherapists (2026-12-09, owner request)
- Visual and layout change only: header with a subtitle, three summary tiles, Exercises / Programs pill tabs (one list at a time), rounded cards with an icon and status pills, Edit and Publish/Unpublish as buttons on the card, and a three-dot menu for Live feedback and Delete (Delete still asks first). The verification banner keeps its states; the New program button stays disabled until verified, with the same explanation. No data, rules or permission changes.
- Tests changed to match: Delete is reached through the card menu; the Programs tab is opened before checking New program.
- **Verified:** unit suite passes; on the phone `TherapistContentUiTest` 10 and `AppRouterTest` 26; looked at the screenshots the tests save (verified list, programs tab, unverified).
- **Not verified:** on a real physiotherapist account; large-font and screen-reader passes by hand (status is text plus icon, the menu button has a content description).

### T181 Skeleton overlay with form colours on the live session (2026-12-09, owner request)
- The live screen draws bones and joints from the detected landmarks (numbers only; no image is stored). Colour: white until counting starts; then green, amber for an `info` rule, red for a `warn` or `stop` rule, on that rule's three joints and the bones between them. A rule colours the skeleton after 150 ms, shortly before its cue (300 ms). Mirrored and cropped like the front-camera preview; not drawn while paused or when nobody is in view. The cue banner and spoken cues are unchanged, so colour is never the only signal.
- **Verified:** unit suite passes (joint flagging, colours, mapping, incomplete frames); on the phone `LiveSessionTest` 5 pass (skeleton appears when counting starts and disappears on pause); looked at the screenshots of the neutral, green and red skeleton drawn from synthetic landmarks.
- **Not verified:** with a real person moving in front of the camera (alignment, colour timing, frame rate impact); a hand-held check of the performance governor with the extra drawing.

### T182 Who is the patient: person picker for demo videos (2026-12-10, owner request)
- Cause: the demo analysis tracked every person but the reference worker saved only the longest-visible one, with no way for the physiotherapist to choose. Now the draft keeps up to four people plus the default and the selection preview. The review step shows a "Who is the patient?" card per person (a skeleton drawn from landmark numbers, never an image) when there is more than one; choosing a person re-proposes the reference from that person's track, replacing earlier rule edits. A demo with one person is unchanged. Live sessions are unchanged: they follow the person nearest the middle and show the existing "more than one person" banner.
- **Verified:** unit suite passes (two people listed, default chosen, switching changes the primary joint, unknown person ignored, one-person demo shows no picker, figure fitting); on the phone `TherapistContentUiTest` 12 (picker shown, selection reported, none for one person), `AppRouterTest` 26, `LiveSessionTest` 5; looked at the picker screenshot.
- **Not verified:** with a real demo video that has a helper (how well the tracker separates two people standing close together or touching); drafts already saved before this change hold only one person, so such an exercise must be analysed again to get the picker.

### T183 Reason shown beside a disabled Approve button (2026-12-10, owner report)
- The owner could not press "Approve live feedback". The button is disabled by the SC-002 gate (a typed repetition count of at least 10, within 10% of the app's count, and no empty form cue); the reason was in a card further up the page. The same reason now also shows directly above the button ("Can't approve yet: ..."). The gate is unchanged: the 10-repetition minimum and the 10% tolerance are the approved acceptance criteria and were not loosened.
- **Verified:** unit suite passes; on the phone `TherapistContentUiTest` 12 pass. **Not verified:** which reason applied to the owner's exercise (not reported yet), or on a real physiotherapist account.

### T184 SC-002: 10-repetition minimum removed again (2026-12-10, owner instruction)
- The owner asked on 2026-12-09 to remove the rule of at least 10 repetitions (done, commit 266c000). A later change the same day (a8d76d3, T145 remediation) restored it after the analysis rated the removal HIGH under constitution principle V (no justification recorded). On 2026-12-10 the owner asked for it to be removed again. `RepCountCheck.MIN_HUMAN_REPS` is 1: a count of 0 still cannot be approved, and with fewer than 10 repetitions the app's count must match the person's exactly. The review screen and the reason above the Approve button say so. SC-002, T062 and T162 are amended (T162, the re-review of exercises approved under the 1-rep rule, is marked superseded because that rule is back in force).
- **No reason was given** with this instruction, so none is recorded; the principle V finding from T145 still stands in this file and the owner has chosen to override it.
- **Verified:** unit suite passes (`ReferenceProposalTest`, `ApproveBlockerTest`); on the phone `TherapistContentUiTest` 12 pass. **Not verified:** on a real physiotherapist account, or with a demo shorter than 10 repetitions end to end.

### T185 People found line on the reference review screen (2026-12-10, owner request)
- The review screen now says how many people the analysis found in the demo: "N people found in the demo." above the patient picker, or "1 person found in the demo. If someone else is in the video, run Generate from demo again." (drafts made before the picker was added hold only one person). **Verified:** unit suite passes (`DemoPeopleTest` checks the counts); on the phone `TherapistContentUiTest` 12 pass. **Not verified:** on a real physiotherapist account.

### T186 Generate and Review save a new exercise first (2026-12-10, owner request)
- Before, both buttons were disabled until the therapist pressed Save, because the analysis and the approval attach to the saved exercise. Now pressing either one on a new exercise saves it as a private draft (status DRAFT, nothing published) and carries on; an exercise that cannot be saved (for example an empty title) shows the reason and nothing starts. The hint under the buttons says so. **Verified:** unit suite passes (`EditorSessionTest`: review saves first, review without a title is refused, generate saves then starts the analysis); on the phone `TherapistContentUiTest` 12 pass. **Not verified:** the new buttons on the phone end to end with a real demo video, and a real physiotherapist account.

### T187 Role-specific safety notice (2026-12-10, owner request, branch physio-signup)
- Physiotherapists were shown the patient notice and the readiness question ("Has a doctor or physiotherapist said it is OK for you to exercise?"). The gate now reads the account role: patients are unchanged; physiotherapists get their own five points and a role-specific acknowledgement, with no readiness question (the button needs only the tick). Settings > Review safety notice shows the same role-specific text. `SAFETY_NOTICE_VERSION` stays 1, so nobody is asked to acknowledge again; physiotherapists who already acknowledged the patient wording are not re-prompted (raising the version would also re-prompt every patient; owner to decide).
- **Verified:** unit suite passes (`SafetyViewModelTest`: role gating, differing text); UI tests compile. **Phone:** `SafetyFlowTest` 14 pass (includes the physiotherapist and patient notice tests) and `SettingsSafetyEntriesTest` 2 pass. **Not verified:** a real physiotherapist account signing up. The onboarding carousel before sign-in is shared by both roles and unchanged. The physiotherapist wording is mine and needs the owner's or a clinician's review.

### T188 Google sign-up kept the patient role (2026-12-10, owner report, branch physio-signup)
- After T187 the owner still saw the readiness question when signing up as a physiotherapist. Cause: the email sign-up passed the chosen role, but the Google button did not, so a new Google account was always stored as a patient. Now the chosen role is saved when the Google sign-in creates the account, and only then. **Verified:** unit tests (new account gets THERAPIST; an existing account keeps its role and no role is written). **Not verified:** a real Google sign-up on the phone. Accounts already created as patients through Google stay patients; the role cannot be changed in the app.

### T189 Username set automatically at sign-up (2026-12-10, owner request, branch physio-signup)
- The sign-up form has no username field, only a display name, and the app then asked every new account to choose a username. Now the display name entered at sign-up becomes the username (lower case, spaces become underscores, other characters dropped, up to 20; a number is added if taken; `member` if under 3 usable characters), claimed together with the profile write so it stays unique. New Google accounts do the same from their Google name. Best effort: if the claim fails (offline, rules) the account has no username and the old prompt still appears, so nothing is blocked. Accounts that already exist without a username are unchanged and still get the prompt. **Verified:** unit suite (sign-up test claims `mark`). **Not verified:** a real sign-up on the phone, and Firestore rules behaviour for the claim (the same batch the prompt used).
### T163, T164, T165 restored onto the latest main (2026-12-09)
- The first build of these three tasks was lost when newer teammate work was pulled before it was committed; it was rebuilt on top of the current code, keeping the teammates' changes (their `exerciseLink`, rules and moderation updates).
- **T163 share action:** `ShareLinks.kt` gains `programLink`, `canShare(visibility, status, hidden)` and `shareText`; new `ShareLinkButton.kt` opens the system share sheet. The Share button appears on exercise and program detail only for public, published, not-hidden items (FR-117). Tests: 3 in `ShareLinksTest`, 2 in `ExerciseDetailTest` (share shown / not shown when hidden).
- **T164 member reports:** report target `groups/{groupId}/members/{uid}` in `Moderation.kt`; a Report button per member in the members dialog (not on yourself). `firestore.rules` accepts a member report only from a member of that group about someone else (+2 rules tests). `functions/moderation.js` queues member reports without hiding anything; a moderator's delete removes the membership but never the group owner (+4 function tests). Spec 001 `data-model.md`, `firestore-access-matrix.md` and `cloud-functions.md` updated to match.
- **T165:** `ExerciseFigure` (stand, mini squat, stand, arms raised) replaces `DancingFigure` on sign-in and onboarding.
- **Verified here:** functions suite with these changes: 391 tests, 364 pass, 0 fail, 27 skipped.
- **Verified on the owner's PC (2026-12-09 23:30, with the spec 002 copilot changes in the same tree):**
  - Functions `npm test`: 428 tests, 401 pass, 0 fail, 27 skipped.
  - Rules `npm test`: 270 tests, 270 pass, 0 fail.
  - `./gradlew :app:testDebugUnitTest`: BUILD SUCCESSFUL, no failures. `ShareLinksTest` 10/10, `ModerationTest` 11/11.
  - On the phone (CPH2293, Android 13), `ExerciseDetailTest`, `GroupDetailScreenTest` and `CopilotUiTest`: 58 tests, 0 failed.
- T163, T164 and T165 checked.

### T190 In-app physiotherapist review (2026-12-10, owner request, branch admin-review)
- Reviewing needed the owner's computer and scripts, which does not work once the app is released. Settings now has an Administrator card (admin claim only) with a review screen: waiting requests oldest first, View document, Verify and Reject with a confirmation and optional note. New server function `verificationDocumentUrl` (admin claim and App Check required) signs a five-minute link only for the path the request itself names inside that person's own `verification/<uid>/` folder. Reviewing reuses the existing `reviewTherapist` function; the list is read from `therapistVerification`, which the rules already let administrators read. The admin push notification from T150 is unchanged.
- **Verified:** functions suite 448 tests, 447 pass, 1 fail (`createModel uses Vertex AI...`, which also fails without my changes, so not caused by this); unit suite passes (`AdminReviewViewModelTest` 6); on the phone `AdminReviewScreenTest` 3 and `SettingsSafetyEntriesTest` 2 pass. `SettingsScreenTest` has 5 failures (sign out and delete account tests, 22 run) that fail identically on plain `main` without these changes, so they are older. Also fixed `EditorSessionTest`, which no longer compiled after the Copilot merge.
- **Not verified:** nothing was deployed; the function has not run against the live project; no account here holds the admin claim, so the card, the document link and a real Verify or Reject have not been seen end to end. To go live: deploy `verificationDocumentUrl`, run the bootstrap script once for the owner account, sign out and in.

- **Deployed 2026-12-10 (owner request):** `firebase deploy --only functions:verificationDocumentUrl --project chorevo-dea05` succeeded from branch `admin-review` (commit 35485cb); the function is live in us-central1 and no other function was touched. The deploy needed `COPILOT_MODEL` and `COPILOT_LOCATION`, which it asked for in non-interactive mode, so a git-ignored `functions/.env.chorevo-dea05` was created holding the defaults already written in `copilotModel.js` (`gemini-3.8-flash`, `us`). Still to do: give the owner account the admin claim and try one real review.

### T191 Dedicated admin experience (2026-12-10, owner request, branch admin-review)
- The admin account (claim granted to the owner's account the same day) should have its own whole display, not the patient or physiotherapist screens. The router now checks the admin claim right after sign-in, before the safety notice: an administrator gets only the Physiotherapist requests page with Reload and Sign out; anyone else continues as before. The check uses the cached token, so it never waits for the network, and is redone when a different account signs in. The Settings admin card from T190 is removed because an administrator no longer reaches Settings.
- **Verified:** unit suite (`AdminReviewViewModelTest` 7, including the recheck on another account); on the phone `AdminReviewScreenTest` 4 (sign out works, no Home, Exercises or Community on the page), `SettingsSafetyEntriesTest` 2, `AppRouterTest` 26. **Not verified:** the real admin account on the phone (it needs to sign out and in after the claim), and a real Verify or Reject. An administrator who also wants to use the app as a patient needs a second account, because the admin account no longer has those screens.

### T192 Fixed App Check debug token (2026-12-10, owner request)
- Cause of the failed Send for review on the test phone: App Check refused the debug build (`app: MISSING`, 403 attestation failed) because that phone's debug secret was not on the allow list. First fixed by registering that phone's token through the App Check API. Then, to stop repeating it per device, one fixed token was generated, saved only in the git-ignored `local.properties` (`appCheckDebugToken`) and registered once in the project. Debug builds write it into the provider's preference file before installing the provider; release builds get an empty value and use Play Integrity.
- **Verified:** on the phone the provider logs the fixed token and no `attestation failed` follows. **Not verified:** a second device or an emulator, and the real Send for review after this change. This relies on the SDK's stored-secret preference (`com.google.firebase.appcheck.debug.DEBUG_SECRET`), an internal detail that a Firebase update could change. **Not done:** the release setup (Play Integrity linked to the project and the app signed with the registered key). Another machine needs the token in its own `local.properties`; it is not in the repository.

### T193 Verification status updates itself (2026-12-10, owner request)
- After an administrator verified a physiotherapist, the app kept showing "not verified" until the person pressed Check status, because the sign-in token only gets the new claim when it is refreshed (about hourly) and My Content read the cached token. Now My Content reads the server status and, when it disagrees with the cached claim (verified on the server but not in the token, or the reverse after a suspension), fetches a fresh token. It does this on load and each time the app returns to the front; when they agree there is no extra network call, and offline the cached value is kept. **Verified:** unit tests (stale token fixed on open, later decision picked up on return, suspension, no refresh when they agree, offline). **Not verified:** a real verification on a device.
- **App Check debug token (owner decision 2026-12-10):** the owner chose to keep the token in the repository for the MVP, after being told it is public and that anyone with the token can pass App Check for the project. It is now in the committed `appcheck-debug.properties`; `local.properties` and `APP_CHECK_DEBUG_TOKEN` still override it. Debug builds only: release builds embed nothing and use Play Integrity. **Before launch:** delete this token in the Firebase console (App Check, Manage debug tokens), remove `appcheck-debug.properties`, and set up Play Integrity. A build without `local.properties` was checked to pick the token up from the file.

### T194-T196 Session summary in the dance results format, for the patient and the physiotherapist (2026-12-10, owner request)
- **Owner decisions:** keep the dance score ring but use a plain phrase instead of the S/A/B/C letter; the ring is the form score (good reps out of counted reps); keep the personal-best banner; drop points, levels, badges and the share card (it would show health information); patient sees it after each session and from past sessions, the physiotherapist opens the same view from the patient's recent sessions when the patient shares session history.
- **Built:** `SessionResult` (model, rating bands: 90+ Great form, 75+ Good form, 50+ Getting there, below Keep practising; `PersonalBests` on the phone: the first session and sessions under 3 counted reps never show the banner), `SessionResultView`, the end-of-session screen, "View summary" in History, and the physiotherapist's session dialog. Timer and logged sessions show their reps and say form is not scored (the physiotherapist's old line "0 of 10 reps with good form" for a timer session is now "10 reps").
- **Server:** `functions/summaries.js` adds `mode`, `durationSec` and `romDegrees` to each recent-session row (still only under session history, never pain, notes or ids); `summaries.test.js` changed the "no leaks" check (it used to forbid the word "mode") and added one test.
- **Verified:** unit suite 980 tests, 0 failures (`SessionResultTest` 8); `SessionResultUiTest` 8, `PainLogTest` 7, `LinkAssignTest` 6, `AppRouterTest` 26 pass on the owner's phone; functions suite 449 tests, 1 failure, the existing #66 (`createModel uses Vertex AI`); the summary was looked at on the phone.
- **Not verified:** a real camera session ending on the new screen; the physiotherapist's dialog with a real shared summary; the functions change is not deployed (`summaryFromSession`, `summaryFromPainLog`, `summaryFromLink`), so live summaries still lack the new fields until it is.
- **Deployed 2026-12-10 (owner request):** `firebase deploy --only functions:summaryFromSession,functions:summaryFromPainLog,functions:summaryFromLink --project chorevo-dea05`, from the `session-summary` branch with the changes uncommitted; all three updated in us-central1. Existing patient summaries are not rebuilt by the deploy: each gets `mode`, `durationSec` and `romDegrees` the next time the patient finishes a session, logs pain or changes the link. **Not verified:** a rebuilt live summary and the physiotherapist's dialog with real data.
- **Added after the owner's report (2026-12-10):** the owner could not open the summary from Profile > Activity, a second session list I had not changed (only Progress > History had the button). Tapping a session there now opens the same summary (`UserProfileScreen`, `exerciseNames` from `ExerciseNamesViewModel` in `ProfileSectionRoute`). **Verified:** unit suite passes, `UserProfileScreenTest` 33, `SessionResultUiTest` 8, `AppRouterTest` 26 on the phone; the new build is installed. **Not verified:** the owner tapping it on the phone.

## T197: timeline breakdown on the exercise summary (2026-12-10)

- **Why:** the owner wanted the old dance summary's timeline breakdown (segments donut, timeline bar, alignment line) on the new exercise summary.
- **What:** `LiveSessionEngine` logs each counted rep (good or not, in active time) and each cue shown; `TimelineBuilder` groups reps into at most 10 segments. `SessionResultView` shows `SessionTimelineView` (donut and legend, Timeline breakdown bar with cue ticks and per-segment rows, Form timeline line, cue list) for the patient after a session, from History and Activity, and for the physiotherapist's session dialog. Room version 9 adds `segmentsJson`/`cuesJson` (`MIGRATION_8_9`, schema `9.json`); `firestore.rules` `validSession` accepts optional `segments` (<=12) and `cues` (<=20); `summaries.js` passes them, cleaned, for live sessions under session history only. FR-023 amended; data-model.md updated.
- **Verified:** unit suite passes (new `SessionTimelineTest`, `LiveSessionTimelineTest`); rules tests 280 pass on JDK 23 (3 new); functions suite 450 tests, only the known #66 failure (`createModel uses Vertex AI…`); on the owner's phone `SessionResultUiTest` 10 pass, `MigrationOnDeviceTest` 3 pass at version 9 (6 and 7 upgrade to 9); the view was rendered on the phone and inspected.
- **Not verified:** a real camera session ending on the new screen; the physiotherapist's dialog with live data.
- **Deploy order:** `firestore.rules` must be deployed before phones with this build sync a session that carries segments, otherwise that session's upload is refused; then `summaryFromSession`, `summaryFromPainLog`, `summaryFromLink`.
- **Deployed 2026-12-10 (owner request):** `firestore.rules` (`firebase deploy --only firestore:rules`), then `functions:summaryFromSession,summaryFromPainLog,summaryFromLink`, project `chorevo-dea05`, from the `session-summary` working tree; all reported successful. Not exercised end to end with a real session.

## T198: Pain tab removed from the profile; pain shown on the session timeline (2026-12-10)

- **Why:** the owner asked for the patient profile's Pain section to go and for the session summary to show at which point the patient logged pain.
- **What:** Profile tabs for a patient are Liked, Activity, Therapist. `ProfileUiState.recentPain` and the pain repository dependency of `ProfileViewModel` are gone. `SessionResult.pain` (from `TimelineBuilder.painMarks`) feeds `SessionTimelineView`: purple markers under the timeline bar and a "Pain logged" card. A pain entry's rep number is placed by walking the segments' rep counts; rep 0 is the start, past the last rep is the end.
- **Limits:** the placement inside a segment is an estimate (reps are evenly spread in a segment); sessions without a camera timeline show the existing pain note only; the physiotherapist's dialog has no pain markers because pain is a separate sharing category and the summary carries no pain entries.
- **Verified:** unit suite passes (3 new `SessionTimelineTest` cases); on the owner's phone `SessionResultUiTest` 12 and `UserProfileScreenTest` 33 pass. **Not verified:** a real session with pain logged mid-exercise. Not committed or pushed.

## T199: pain markers in the physiotherapist's session dialog (2026-12-10)

- **What:** `summaries.js` adds `pain` [{atRep, level}] to a camera session's row only when the link shares both session history and pain trend; the app reads it into `SessionRow.pain` and places it with `TimelineBuilder.painMarks`, so the physio's dialog shows the same markers and "Pain logged" card as the patient. With session history alone nothing about pain is sent (tested).
- **Verified:** functions suite 451 tests, only the known #66 failure; unit suite passes; `SessionResultUiTest` 13 pass on the owner's phone.
- **Not deployed:** `summaryFromSession`, `summaryFromPainLog`, `summaryFromLink` need deploying before a physio sees pain markers; existing summaries gain them when rebuilt. Not committed.
- **Deployed 2026-12-10 (owner request):** `firebase deploy --only functions:summaryFromSession,functions:summaryFromPainLog,functions:summaryFromLink --project chorevo-dea05`, from the `session-summary` working tree. Not exercised end to end with a real shared session.

## T200: physiotherapist's patient page simplified; AI notes on by default (2026-12-10)

- **Asked for:** AI-assisted notes on by default; recent sessions with date and time and the exercise name instead of "N of N reps with good form"; line graphs for form quality and pain trend; adherence as a progress bar; the "What the patient shares" section removed; the "@" before the patient's name removed.
- **Done:** all of the above (`PatientDetailScreen.kt`, new `TrendChart.kt`). `summaries.js` adds `time` ("HH:mm", patient's own zone) to each recent-session row. AI notes: `links.js` now defaults `aiNotesAllowed` to true when something is shared; the accept screen starts with the switch on; the patient can turn it off. **Existing links keep their stored value**, so the patient who already linked with it off must switch it on in their link settings (or link again).
- **Not shown now:** the physiotherapist no longer sees which categories are shared or the severe-pain-alert setting on this page; a note says when nothing is shared.
- **Verified:** functions suite 425 tests, only the known #66 failure; unit suite passes; on the owner's phone `LinkAssignTest` 7, `SessionResultUiTest` 13, `CopilotUiTest` 14 pass; the page was rendered on the phone and inspected.
- **Not deployed, not committed:** `summaryFromSession`, `summaryFromPainLog`, `summaryFromLink` (time field) and `acceptTherapistLink` (AI default) need deploying; the new build is installed on the phone.
- **Deployed 2026-12-10 (owner request):** `firebase deploy --only functions:summaryFromSession,functions:summaryFromPainLog,functions:summaryFromLink,functions:acceptTherapistLink --project chorevo-dea05`, from the `session-summary` working tree. Not exercised end to end.

## T201: Progress screen without Log pain and History (2026-12-10)

- Removed both buttons from the patient Progress screen at the owner's request. Pain is now logged only with the in-session pain button; past summaries are opened from Profile > Activity. The standalone log-pain sheet and the History screen are kept in code but nothing in the app opens them.
- **Production data change (owner request):** the one active link (physio3 and patient1) had no `aiNotesAllowed`; I set only that field to `true` through the Firestore REST API so the AI progress note is available. No other field or link was touched.
- **Verified:** unit suite passes; on the owner's phone `PainLogTest` 7, `SessionResultUiTest` 13, `UserProfileScreenTest` 33 pass. Not committed.

## T202: delete a session from Profile > Activity; History removed (2026-12-10)

- **Why:** the owner removed the History and Log pain buttons from Progress; History was the only place to delete a session (FR-042), so deletion now lives in the session summary opened from Profile > Activity, and the unused History screen, pain sheet and Progress delete functions were deleted.
- **Gap, stated plainly:** standalone pain entries (made with the old Log pain button) can no longer be seen or deleted one by one; pain logged in a session goes with that session. Older standalone entries stay until account deletion. FR-042 amended to say so.
- **Verified:** unit suite passes (2 new `ProfileViewModelTest` cases); on the owner's phone `UserProfileScreenTest` 34, `PainLogTest` 3, `SessionResultUiTest` 12 pass. Not exercised: a real delete against the live account. Not committed.

## T203: Liked tab as a video grid (2026-12-10)

- Liked exercises in the patient profile now use the physiotherapist profile's video tiles and preview. Unit suite passes; `UserProfileScreenTest` 35 pass on the owner's phone. Not verified with real liked videos on the phone's live account. Not committed.
