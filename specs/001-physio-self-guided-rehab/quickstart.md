# Quickstart: Validating the Physio Revamp

Run after implementation tasks are done. Record actual results in `progress.md`; leave any check that could not run unchecked in `tasks.md`.

## Prerequisites

- Java 17, Node 20+, Android SDK with an emulator (API 34+) and a camera feed (virtual scene or recorded video), Firebase CLI with Firestore, Auth, Functions and Storage emulators. Confirm each with a version command first.
- `google-services.json` for a test project, or emulator config. No real credentials in the repo.

## 1. Unit and function tests

```powershell
./gradlew :app:testDebugUnitTest
cd functions; npm ci; npm test
```

Expect: rep counter, form rules, range of motion, consistency, summary and Room migration tests pass; function tests for every function in `contracts/cloud-functions.md` pass.

## 2. Rules tests on the emulator

```powershell
cd rules-tests; npm ci; npm test
```

Expect: every row in `contracts/firestore-access-matrix.md` has an allow or deny test passing, including the listed denial cases.

## 3. End-to-end scenarios on the emulator

Setup used on 2026-12-08 (US8 run, see progress.md):

```powershell
# 1. Build first (Gradle and the Android emulator together exhausted memory on the dev PC)
./gradlew :app:assembleDebug -Pphysiolens.useEmulators=true   # debug-only switch, default off
# 2. Firebase emulators (JDK 21 as JAVA_HOME); the project id must match the app's
rules-tests/node_modules/.bin/firebase emulators:start --config firebase.emulators.json --project chorevo-dea05 --only auth,firestore,storage,functions
# 3. Android emulator: install for ARM so MediaPipe loads (it has no x86_64 library)
adb install -r --abi arm64-v8a app/build/outputs/apk/debug/app-debug.apk
# 4. Admin claim and decisions against the emulators
$env:FIREBASE_AUTH_EMULATOR_HOST="127.0.0.1:9099"; $env:FIRESTORE_EMULATOR_HOST="127.0.0.1:8080"; $env:GCLOUD_PROJECT="chorevo-dea05"
node functions/scripts/bootstrap-admin.js <adminUid>
node scripts/admin/listPendingTherapists.js
node scripts/admin/reviewTherapist.js <uid> verify --reviewer <adminUid>
```

The emulator build points Auth, Firestore, Storage and Functions at 10.0.2.2 and uses a local unsigned App Check token (the Functions emulator does not verify signatures). Scheduled functions do not run (no Pub/Sub emulator).

| # | Scenario | Spec reference | Expected |
|---|---|---|---|
| 1 | New patient signs up, sees the safety notice, cannot start an exercise before acknowledging | Story 3, SC-004 | blocked until acknowledged; consent doc exists |
| 2 | Patient does 10 reps of a live-feedback exercise | Story 1, SC-002, SC-003 | count within 10% of 10; cue within 2 s on a deliberate bad rep; summary saved |
| 3 | Patient taps pain mid-set | Story 3, SC-005 | session pauses immediately; severe pain shows stop advice |
| 4 | Patient finishes a session offline, reconnects | SC-007 | session appears once in Progress |
| 5 | Therapist signs up, submits verification, admin verifies | Story 8 | cannot publish publicly before verification; can after |
| 6 | Therapist uploads demo, reviews generated reference, publishes | Story 8, SC-013 | exercise shows in library; live feedback only after approval |
| 7 | Therapist invites patient, patient accepts, therapist assigns program | Story 9, SC-014 | program appears as today's plan with therapist name |
| 8 | Patient shares only adherence; therapist opens patient page | Story 9, SC-015 | therapist sees adherence only; no pain or sessions |
| 9 | Patient ends link | SC-016 | therapist loses access within 1 minute; summary deleted |
| 10 | Patient reports severe pain with alerts on | Story 9 | neutral push to therapist; no health detail in payload |
| 11 | Patient sets username, joins group, posts, comments, reports a comment | Story 10, SC-017, SC-018 | no health data auto-included; reported comment hidden within 1 minute |
| 12 | Patient opts in then out of the leaderboard | Story 10 | entry appears then disappears; ranking is consistency only |
| 13 | Account deletion for a patient and for a therapist | SC-008 | all listed data types removed; checked per collection |
| 14 | Data export | FR-061 | one JSON file with all the user's own data |
| 15 | Dance migration script on a copy of data | R15 | users, usernames, groups kept; dance data archived then removed |

## 4. Non-functional checks

- Accessibility: `python scripts/a11y.py` plus manual TalkBack, 200% font and touch target review on the exercise, plan, progress and therapist screens (SC-011).
- Privacy: inspect network traffic in a full session and confirm no camera frame leaves the device (SC-010); grep logs and analytics events for pain, notes and condition fields.
- Performance: on a mid-range and a low-end device, cue latency and frame rate during an exercise stay within targets set in `tasks.md`.

## 5. Pilot measures

Time to first exercise (SC-001), find-today's-plan time (SC-006), feedback clarity rating (SC-009) and two-week adherence (SC-012) are measured with pilot users, not in automated tests.
