# Tasks: Self-Guided Physiotherapy Revamp

**Input**: Design documents from `specs/001-physio-self-guided-rehab/`

**Prerequisites**: plan.md, spec.md, research.md, data-model.md, contracts/, quickstart.md, `.specify/memory/constitution.md` (v1.1.0)

**Tests**: Included. The plan and constitution require verified tasks (rules tests, node:test, unit, UI and accessibility checks). A task is checked only after its verification passes (AGENTS.md section 5.1).

**Organization**: Grouped by user story. Priority P1 stories are ordered by dependency: US3 (safety), US1 (live exercise), US8 (therapist authoring), US2 (programs), US9 (therapist link and assignment).

## Format: `- [ ] T### [P?] [US#?] Description with file path`

- **[P]**: can run in parallel (different files, no unfinished dependency)
- **[US#]**: user story from spec.md
- Paths are relative to the repository root. `APP` means `app/src/main/java/com/example/physiolens`. `TEST` means `app/src/test/java/com/example/physiolens`. `ATEST` means `app/src/androidTest/java/com/example/physiolens`. (The Kotlin package was renamed from `com.example.chorevo` on 2026-12-07; the Gradle `applicationId` and Firebase registration stay `com.example.chorevo` — see `plan.md` Structure Decision.)
- Field limits live in `data-model.md`; tasks cite `data-model.md` `Entity.field` instead of repeating limits.
- Mapping to plan.md phases: Phase 1-2 = plan phase 1; US3, US1 = plan phase 2; US2, US4, US5 = plan phase 3; US8, US9 = plan phase 4; US10, US7, US6 = plan phase 5; Phase 13 = plan phase 6; Phase 14 = plan phase 7.

---

## Phase 1: Setup

**Purpose**: Confirm the toolchain, baseline and scaffolding. No behavior changes.

- [x] T001 Verify and record available tooling (Java 17, Node, Gradle wrapper, Firebase CLI and emulators, Android emulator or device, `python`) in `specs/001-physio-self-guided-rehab/progress.md`; list any missing item as an open verification gap
- [x] T002 Run the baseline checks before any change (`./gradlew :app:testDebugUnitTest`, `functions` node:test, `rules-tests` suite) and record pass/fail counts in `specs/001-physio-self-guided-rehab/progress.md`
- [x] T003 [P] Measure the current pose pipeline on a baseline device (frames per second, inference latency, CPU) and record the numbers used to set performance targets in `specs/001-physio-self-guided-rehab/progress.md`
- [x] T004 [P] Create empty feature packages with package-info comments: `APP/exercise/`, `APP/program/`, `APP/progress/`, `APP/safety/`, `APP/therapist/`
- [x] T005 [P] Add test fixture folders `app/src/test/resources/pose-fixtures/` and `functions/test/support/` placeholders per `contracts/exercise-reference-format.md`
- [x] T006 Confirm `.gitignore` covers emulator data, `keystore.properties` and local env files; add missing entries in `.gitignore`

---

## Phase 2: Foundational (blocks all user stories)

**Purpose**: Roles, claims, rules scaffolding, shared models, navigation shell and privacy hygiene.

**CRITICAL**: No user story starts until this phase is complete.

### Roles, claims and rules

- [x] T007 Add admin bootstrap and claim helpers (`setClaims`, `requireAdmin`, `requireTherapist`) in `functions/roles.js` with node:test tests in `functions/test/roles.test.js` (R1, R2)
- [x] T008 Update `firestore.rules`: restrict `users/{uid}.role` to `PATIENT`/`THERAPIST` and ensure no rule authorizes from it; add `leaderboardOptIn`; add helper functions `isVerifiedTherapist()`, `isAdmin()` (FR-090); cite `data-model.md` `User profile.role`
- [x] T009 [P] Write rules tests for role escalation in `rules-tests/roles.test.js`: the profile `role` accepts only `PATIENT`/`THERAPIST` and grants nothing; claims cannot be written through the profile; only the `admin` claim reads other people's verification requests (spec SC-015 groundwork). Revised 2026-12-07: the case "a user who writes `role: "THERAPIST"` cannot publish publicly; a claims-holder can" needs the exercise rules, so it moved to T052 (`rules-tests/exercises-programs.test.js`) and T052 stays open until it passes
- [x] T010 Add `therapistVerification/{uid}` and `users/{uid}/consents/safety` rules per `contracts/firestore-access-matrix.md` in `firestore.rules`; cite `data-model.md` `Therapist verification.status` and `Safety consent.version`
- [x] T011 [P] Write rules tests for verification and consent paths in `rules-tests/consent-verification.test.js` (owner-only read, create-once, no client status change)
- [x] T012 Add `verification/{uid}/*` and `exerciseMedia`, `exerciseRefs` path rules in `storage.rules` per the matrix; add `rules-tests/storage-exercise-media.test.js`

### App foundations

- [x] T013 Add Room entities `ExerciseSessionEntity` and `PainLogEntity`, DAOs and an additive migration (new tables only; the dance table drop is T153), in `APP/core/database/` and `TEST/core/database/MigrationTest.kt`; cite `data-model.md` `Exercise session.syncState`, `Exercise session.romDegrees` and `Pain log.syncState` (FR-027, R15)
- [x] T014 [P] Create shared domain models in `APP/exercise/ExerciseModels.kt` and `APP/program/ProgramModels.kt` matching `data-model.md` `Exercise` and `Program`; cite `data-model.md` `Program.weeks` (sets, reps, hold limits)
- [x] T015 [P] Extend `APP/firebase/AuthModels.kt` and the sign-up flow in `APP/firebase/AuthScreen.kt` with the patient or physiotherapist choice and `APP/firebase/viewmodel` state; unit test in `TEST/firebase/`; keeps existing email and Google sign-in unchanged (FR-001); cite `data-model.md` `User profile.role`
- [x] T016 Replace bottom navigation destinations and routes with patient set (Home plan, Exercises, Progress, Community, Profile) and therapist set (My Content, My Patients, Community, Profile) in `APP/core/AppBottomNavBar.kt` and `APP/core/routes/`; keep the existing back behavior: system back goes to the parent screen, tab destinations go back to Home, settings sub-screens go back to Profile, Home and sign-in leave the app, and the predictive back gesture (Android 13+) stays supported; use temporary placeholder screens for destinations that are built in later phases so navigation never points at missing screens
- [x] T017 [P] Apply the new brand (product name PhysioLens, application id unchanged): strings, app name, icon and colors in `app/src/main/res/` and `APP/ui/theme/`; no dance wording remains in user-visible resources (FR-070)
- [x] T018 Audit telemetry in `APP/core/telemetry/` so events carry no pain, notes, condition or exercise-session details; add a unit test in `TEST/core/telemetry/PrivacyEventsTest.kt` asserting a forbidden-field list and in Firebase Crashlytics: no custom keys, logs or exception messages with health fields, with scrubbing and a unit test in `TEST/core/telemetry/CrashReportingPrivacyTest.kt` (FR-062, constitution II)
- [x] T019 [P] Add function logging guard in `functions/logging.js` (ids and counts only) and a node:test test `functions/test/logging.test.js` (constitution II)

**Checkpoint**: roles, claims, base rules, models and navigation are in place; stories can start. T020 (Phase 3) is the one open item tied to this phase: its positive controls need T049 and T099.

---

## Phase 3: User Story 3 - Safe onboarding and safety guardrails (Priority: P1)

**Goal**: No exercise before the notice and readiness check; pain stop flow works.

**Independent Test**: New user cannot reach an exercise until acknowledged; tapping pain pauses a session and severe pain shows stop advice.

### Tests

- [x] T020 [P] [US3] Rules test: a session or pain log cannot be created without `consents/safety` in `rules-tests/consent-gate.test.js` (FR-002, SC-004). Denial cases and both positive controls pass (the controls use the session and pain-log rules added early under T049 and T099)
- [x] T021 [P] [US3] Unit test for the safety gate ViewModel and pain-flow state machine in `TEST/safety/SafetyViewModelTest.kt` (FR-006, FR-007, SC-005)
- [x] T022 [P] [US3] UI test for onboarding gating and pain stop dialog in `ATEST/safety/SafetyFlowTest.kt`

### Implementation

- [x] T023 [US3] Implement safety notice and readiness check screen in `APP/safety/SafetyNoticeScreen.kt` with copy that makes no diagnostic claim (FR-002, FR-008)
- [x] T024 [US3] Implement `SafetyRepository` storing the acknowledgement in `users/{uid}/consents/safety` and DataStore in `APP/safety/SafetyRepository.kt`; cite `data-model.md` `Safety consent.acknowledgedAt` (FR-002)
- [x] T025 [US3] Gate first launch and exercise start on acknowledgement; show the new onboarding to existing signed-in users on first launch after update, in `APP/core/routes/` and `APP/firebase/OnboardingScreen.kt` (FR-071)
- [x] T026 [US3] Add "Review safety notice" entry in settings in `APP/notification/SettingsScreen.kt` (FR-003)
- [x] T027 [US3] Implement recovery context screen and repository in `APP/safety/RecoveryContextScreen.kt` and `APP/safety/RecoveryContextRepository.kt`, editable and deletable; cite `data-model.md` `Recovery context.conditionLabel` and `Recovery context.bodyAreas` (FR-004)
- [x] T028 [US3] Implement the pain stop flow (pause, rate, stop, rest or continue, severe advice) in `APP/safety/PainStopFlow.kt` and wire a one-tap "I'm in pain" control placeholder for the session screen (FR-006, FR-007)
- [x] T029 [US3] Add rules for `users/{uid}/recovery/*` in `firestore.rules` with tests in `rules-tests/recovery.test.js`; cite `data-model.md` `Recovery context.conditionLabel` and `Recovery context.bodyAreas`
- [x] T030 [US3] Add precaution display component `APP/exercise/PrecautionsPanel.kt` used before any exercise starts (FR-005)

**Checkpoint**: US3 verified independently.

---

## Phase 4: User Story 1 - Do an exercise with live form guidance (Priority: P1) MVP

**Goal**: Rep counting, form cues and session summary with offline save.

**Independent Test**: Open an exercise, do 10 reps, see count, cue on a bad rep and a saved summary.

### Tests

- [ ] T031 [P] [US1] Record landmark fixtures for three rep styles (squat-like, raise-like, hold) with expected counts in `app/src/test/resources/pose-fixtures/` and a README of how they were produced
- [x] T032 [P] [US1] Unit tests for `RepCounter` against fixtures (within 10 percent, SC-002) in `TEST/exercise/RepCounterTest.kt`
- [x] T033 [P] [US1] Unit tests for `FormRuleEvaluator` (cue within 2 seconds of deviation, severity handling, SC-003) in `TEST/exercise/FormRuleEvaluatorTest.kt`
- [x] T034 [P] [US1] Unit tests for `RangeOfMotionTracker` and framing check in `TEST/exercise/RangeOfMotionTest.kt` (FR-020, FR-028)
- [x] T035 [P] [US1] Rules tests for session create (scores, reps, readable exercise, consent) in `rules-tests/exercise-sessions.test.js`; cite `data-model.md` `Exercise session.repsGood`, `Exercise session.formScore` **Done 2026-12-09: `rules-tests/exercise-sessions.test.js` covers scores, reps, readable exercise (private, access record, draft, hidden, missing) and consent; rules suite 225 pass, 0 fail.**
- [x] T036 [P] [US1] UI test for tracking-lost pause and resume in `ATEST/exercise/LiveSessionTest.kt`

### Implementation

- [x] T037 [US1] Implement reference file parser and models per `contracts/exercise-reference-format.md` in `APP/exercise/ExerciseReference.kt`, ignoring unknown fields and embedding the existing `PoseTemplateJson` track
- [x] T038 [P] [US1] Implement `RepCounter` in `APP/exercise/RepCounter.kt` (smoothed angle, thresholds, min rep time, hold) (FR-021)
- [x] T039 [P] [US1] Implement `FormRuleEvaluator` in `APP/exercise/FormRuleEvaluator.kt` with cues of at most 60 characters (FR-022, FR-023)
- [x] T040 [P] [US1] Implement `RangeOfMotionTracker` in `APP/exercise/RangeOfMotionTracker.kt` (FR-028)
- [x] T041 [US1] Implement framing check using `framing.requiredJoints` and single-person selection (closest to centre) in `APP/exercise/FramingChecker.kt` and `APP/posedetection/` (FR-020, edge case: several people)
- [x] T042 [US1] Build the live exercise screen with camera, overlay, rep counter, cues and pain control in `APP/exercise/ExerciseSessionScreen.kt` and `ExerciseSessionViewModel.kt`, reusing `APP/core/CameraBinder.kt` and `APP/posedetection/PoseLandmarkerHelper.kt` with lifecycle cleanup
- [x] T043 [US1] Add audio cues (spoken or tone) with a settings toggle in `APP/exercise/AudioCues.kt` (FR-024, FR-081)
- [x] T044 [US1] Implement timer-only and manual-log modes and the camera-permission-denied path in `APP/exercise/TimerSessionScreen.kt` (FR-026, FR-014)
- [x] T045 [US1] Implement degrade-gracefully behavior (reduce inference rate, tell the user) using `APP/posedetection/GpuSupport.kt` in `APP/exercise/PerformanceGovernor.kt` (edge case: low-end phone)
- [x] T046 [US1] Implement interruption handling (call or app switch pauses, resume or discard) in `ExerciseSessionViewModel.kt`
- [x] T047 [US1] Implement `ExerciseSessionRepository` saving to Room first and syncing to `users/{uid}/exerciseSessions`, adapting `APP/firebase/AutoRetryUploaderService.kt`, with no duplicates after reconnect in `APP/exercise/ExerciseSessionRepository.kt`; cite `data-model.md` `Exercise session.painEvents` (FR-027, SC-007)
- [x] T048 [US1] Add session summary screen (reps, good-form reps, duration, range of motion) in `APP/exercise/SessionSummaryScreen.kt` (FR-023)
- [x] T049 [US1] Add Firestore rules for `users/{uid}/exerciseSessions` per matrix in `firestore.rules` (consent required, create only); **Partly done early (2026-12-08): consent gate, field limits, create-once and owner delete are in `firestore.rules` and tested in `rules-tests/consent-gate.test.js`; the "exercise must be readable by the user" check was closed 2026-12-09 in `firestore.rules` (`exerciseReadable`: own, public and published, or an access record) and tested in `rules-tests/exercise-sessions.test.js` (225 pass, 0 fail, 0 todo).** cite `data-model.md` `Exercise session.repsGood`, `Exercise session.formScore`, `Exercise session.mode`; allow owner delete (FR-042)
- [x] T050 [US1] Verify no camera frame is stored or transmitted: add a unit or instrumented check and manual network trace note in `TEST/exercise/NoFrameLeakTest.kt` (FR-025, SC-010)

**Checkpoint**: US1 verified independently using seeded exercises and fixtures.

---

## Phase 5: User Story 8 - Physiotherapist creates exercises and programs (Priority: P1)

**Goal**: Verified therapists author, review and publish exercises and programs.

**Independent Test**: A verified therapist publishes an exercise with an approved reference and a two-exercise program; a patient sees and starts them.

### Tests

- [x] T051 [P] [US8] node:test tests for `submitTherapistVerification` and `reviewTherapist` in `functions/test/therapistVerification.test.js`
- [x] T052 [P] [US8] Rules tests for exercises and programs (public needs claim, private access, precautions required, immutable author, version only increases) in `rules-tests/exercises-programs.test.js`; cite `data-model.md` `Exercise.precautions`, `Exercise.version`, `Program.weeks`; include the case moved from T009: a user whose profile says `role: "THERAPIST"` without the claim cannot create a public or published exercise, and a user with the `therapist` claim can
- [x] T053 [P] [US8] node:test tests for `exerciseDerivedFields` and like and comment counters in `functions/test/exercises.test.js`
- [x] T054 [P] [US8] Unit tests for reference proposal (primary joint, thresholds from an angle signal) in `TEST/therapist/ReferenceProposalTest.kt`

### Implementation

- [x] T055 [US8] Implement `submitTherapistVerification` and `reviewTherapist` callables in `functions/therapist.js` and export them in `functions/index.js` (FR-090); cite `data-model.md` `Therapist verification.body` and `Therapist verification.licenceRef`; callables set `enforceAppCheck: true` and the node:test test checks it
- [x] T056 [US8] Implement therapist verification submission screen and status view in `APP/therapist/VerificationScreen.kt` with private document upload to `verification/{uid}/` (FR-090)
- [x] T057 [US8] Add admin review script or callable usage notes in `scripts/admin/review-therapist.md` and `scripts/admin/reviewTherapist.js` (planning decision R1)
- [x] T149 [US8] Add `scripts/admin/listPendingTherapists.js` to list pending verifications, and document how an administrator receives the `admin` claim in `scripts/admin/review-therapist.md` (FR-090)
- [x] T151 [US8] Implement retention for verification data: delete the uploaded document after a decision, purge rejected records after 30 days, in `functions/therapist.js` with a node:test test in `functions/test/therapistRetention.test.js` (constitution II)
- [x] T058 [US8] Add `exercises` and `programs` rules plus `exerciseAccess`, `programAccess` rules in `firestore.rules` per matrix; cite `data-model.md` `Exercise.precautions`, `Exercise.title`, `Exercise.instructions`, `Exercise.commonMistakes`, `Exercise.difficulty`, `Exercise.feedbackMode`, `Exercise.visibility`, `Exercise.status`, `Program.weeks`, `Program.targetAudience`, `Program.visibility`, `Program.status` (FR-030)
- [x] T059 [US8] Implement `exerciseDerivedFields`, `exerciseLikeCount`, `exerciseCommentCount` in `functions/exercises.js`, replacing the dance equivalents in `functions/index.js` registration (the dance versions stay until Phase 13)
- [x] T060 [US8] Adapt `APP/videouploads/VideoUploadActivityScreen.kt` and `UploadWizard.kt` into an exercise authoring wizard (demo upload, instructions, purpose, mistakes, precautions, difficulty, visibility) in `APP/therapist/ExerciseAuthoringWizard.kt` (FR-091, FR-092, FR-011); client validation mirrors `data-model.md` `Exercise.title`, `Exercise.difficulty`, `Exercise.instructions`, `Exercise.commonMistakes`, `Exercise.precautions`, `Exercise.visibility`
- [x] T061 [US8] Adapt `VideoTemplateGenerationWorker.kt` to produce the pose track and propose `repModel` and `formRules` (`APP/therapist/ReferenceProposal.kt`) (FR-093)
- [x] T062 [US8] Build the reference review screen (angle chart, draggable thresholds, rep preview, mark live or timer only) in `APP/therapist/ReferenceReviewScreen.kt` (FR-093, FR-014); approval requires a rep preview that counts within 10% of a human count of the recorded reps (SC-002: at least 1 human-counted rep and a count within 10%, so exact below 10; the 10-rep minimum was removed 2026-12-09, restored by T145 the same day, and removed again on the owner's instruction 2026-12-10, see T184 and progress.md); cite `data-model.md` `Exercise.feedbackMode`
- [x] T063 [US8] Implement publish, unpublish and delete with the verified-claim check and version bump in `APP/therapist/ExerciseRepository.kt` (FR-091, FR-095); cite `data-model.md` `Exercise.version`
- [x] T064 [US8] Build program builder (weeks, days, sets, reps, hold, rest days, progression note) in `APP/therapist/ProgramBuilderScreen.kt` and `ProgramRepository.kt`; cite `data-model.md` `Program.durationWeeks` (FR-094, FR-033); cite `data-model.md` `Program.targetAudience`, `Program.weeks`, `Program.visibility`
- [x] T065 [US8] Build "My Content" screen listing the therapist's exercises and programs with status in `APP/therapist/MyContentScreen.kt`
- [x] T066 [US8] Show change notes when a published exercise or program is edited, and keep in-progress sessions on their started version, in `APP/therapist/ExerciseRepository.kt` and `APP/exercise/ExerciseSessionViewModel.kt` (FR-095)
- [x] T154 [US8] Let the therapist choose the primary joint (from the proposal's candidate joints, with each one's angle chart and rep preview) on the reference review screen, and edit or remove proposed form rules before approval, in `APP/therapist/ReferenceReviewScreen.kt` and `ReferenceProposal.kt` (FR-093, research R7). Found in the 2026-12-08 emulator end-to-end run: for a lying knee-to-chest demo the proposer chose the left elbow (the arms pull the knee), and the therapist had no way to switch to the hip
- [x] T155 [US8] Make proposed form-rule cues describe the joint chain they measure (for example shoulder-hip-knee on the resting leg is not "Keep your back straight"), and only propose a steadiness rule on the moving side or the trunk, in `APP/therapist/ReferenceProposal.kt` with `TEST/therapist/ReferenceProposalTest.kt` (constitution I: cues are guidance on form, worded accurately). Found in the same run

**Checkpoint**: US8 verified independently.

---

## Phase 6: User Story 2 - Follow a personal recovery program (Priority: P1)

**Goal**: Patients choose a program and work through today's plan.

**Independent Test**: Select a program, see today's exercises with targets, complete one and see progress update.

### Tests

- [x] T067 [P] [US2] Unit tests for schedule resolution (today's plan, rest days, week progression, missed days resume) in `TEST/program/ScheduleResolverTest.kt` (FR-032, FR-033, FR-035)
- [x] T068 [P] [US2] Rules tests for enrollments (self enrollment, status-only updates, program readable) in `rules-tests/enrollments.test.js`
- [x] T069 [P] [US2] UI test for first-time choose-program then today's plan in `ATEST/program/TodayPlanTest.kt`

### Implementation

- [x] T070 [US2] Implement program browse and detail screens with audience description in `APP/program/ProgramBrowseScreen.kt` and `ProgramDetailScreen.kt` (FR-031)
- [x] T071 [US2] Implement enrollment with schedule and exercise-version snapshot in `APP/program/EnrollmentRepository.kt`; cite `data-model.md` `Enrollment.status` (FR-031, R5); cite `data-model.md` `Enrollment.source`
- [x] T072 [US2] Implement `ScheduleResolver` in `APP/program/ScheduleResolver.kt` (local date, time zone changes, rest days, no-penalty resume)
- [x] T073 [US2] Build Home "today's plan" with set and rep targets and completion state in `APP/program/TodayPlanScreen.kt` (FR-032, SC-006)
- [x] T074 [US2] Add pause, restart, switch program and day-complete handling in `APP/program/EnrollmentViewModel.kt` (FR-031, FR-035)
- [x] T075 [US2] Show "what changed" before a session when targets change in `APP/program/ChangeNoticeDialog.kt` (FR-034)
- [x] T076 [US2] Add enrollments rules in `firestore.rules` per matrix

**Checkpoint**: US2 verified independently.

---

## Phase 7: User Story 9 - Therapist assigns a program to a linked patient (Priority: P1)

**Goal**: Consent-based link, assignment and consent-scoped summaries.

**Independent Test**: Invite, accept, assign, patient sees plan, therapist sees only shared categories, link end removes access.

### Tests

- [x] T077 [P] [US9] node:test tests for `createTherapistInvite`, `acceptTherapistLink`, `assignProgram`, `updateAssignment` in `functions/test/links.test.js`
- [x] T078 [P] [US9] node:test tests for `summaryFromSession` (only shared categories, delete on end, idempotent) in `functions/test/summaries.test.js`
- [x] T079 [P] [US9] node:test tests for `painAlert` (threshold, opt-in, rate limit, neutral payload) in `functions/test/painAlert.test.js`
- [x] T080 [P] [US9] Rules tests for links, invites, summaries, access records, including all denial cases in `contracts/firestore-access-matrix.md` in `rules-tests/therapist-links.test.js` (SC-015, SC-016); include a case showing a suspended therapist's access is unchanged while the link is active
- [x] T081 [P] [US9] UI test for invite, accept and assign flow in `ATEST/therapist/LinkAssignTest.kt`

### Implementation

- [x] T082 [US9] Add rules for `therapistInvites`, `therapistLinks`, `patientSummaries`, `exerciseAccess`, `programAccess` in `firestore.rules`; cite `data-model.md` `Link.sharedCategories`, `Link.status`
- [x] T083 [US9] Implement `createTherapistInvite`, `acceptTherapistLink`, `assignProgram`, `updateAssignment` in `functions/links.js` and export in `functions/index.js` (FR-100, FR-101); cite `data-model.md` `Invite code.expiresAt`; callables set `enforceAppCheck: true`; `acceptTherapistLink` takes the patient's chosen `sharedCategories` and `alertsOptIn` and the node:test tests check it
- [x] T084 [US9] Implement `accessOnAssignment` trigger in `functions/links.js` for access records on assignment start and end (R4)
- [x] T085 [US9] Implement `summaryFromSession` trigger in `functions/summaries.js` building `patientSummaries/{linkId}` from shared categories only; also runs on pain log create or delete, session delete and link updates; deletes on end (FR-102, FR-103); cite `data-model.md` `Patient summary.recentSessions`
- [x] T086 [US9] Implement `painAlert` trigger in `functions/painAlert.js` with neutral push and rate limit (FR-104, R13)
- [x] T087 [US9] Build patient "My therapist" screens: accept invite by code (and ask which categories to share, default none, before activating), sharing toggles per category, alerts toggle, end link, in `APP/therapist/PatientLinkScreen.kt` and `LinkRepository.kt` (FR-100, FR-102, FR-104)
- [x] T088 [US9] Build therapist "My Patients" list, invite creation (code and QR using `APP/community/InviteQr.kt`), and patient detail view of the summary in `APP/therapist/MyPatientsScreen.kt` and `PatientDetailScreen.kt` (FR-105)
- [x] T089 [US9] Build assign-program flow with per-patient adjustments and note in `APP/therapist/AssignProgramScreen.kt`; show assigning therapist in the patient's plan in `APP/program/TodayPlanScreen.kt` (FR-101, constitution I)
- [x] T090 [US9] Notify the patient of assignment changes (neutral wording) via `APP/notification/PhysioLensMessagingService.kt` and `functions/links.js`

**Checkpoint**: US9 verified independently; P1 scope complete.

---

## Phase 8: User Story 4 - Track pain and recovery progress (Priority: P2)

**Goal**: Pain logs and trends.

**Independent Test**: After several sessions with pain check-ins, Progress shows trends matching input.

### Tests

- [x] T091 [P] [US4] Unit tests for trend computation and the pain-upward rule (average rise of 2 or more over 3 sessions) in `TEST/progress/TrendsTest.kt` (FR-043)
- [x] T092 [P] [US4] Rules tests for pain logs (consent, owner only, delete) in `rules-tests/pain-logs.test.js`; cite `data-model.md` `Pain log.level`
- [x] T093 [P] [US4] UI test for logging pain in under 15 seconds and empty state in `ATEST/progress/PainLogTest.kt` **Done 2026-12-09: `PainLogTest` 7 of 7 passed on the phone (SM-A576B).**

### Implementation

- [x] T094 [US4] Implement `PainLogRepository` with Room-first sync in `APP/progress/PainLogRepository.kt` (FR-040); cite `data-model.md` `Pain log.level`
- [x] T095 [US4] Add post-session pain prompt (skippable) and manual log entry in `APP/progress/PainLogSheet.kt` (FR-040); cite `data-model.md` `Pain log.note`
- [x] T096 [US4] Implement trend calculations in `APP/progress/Trends.kt` and charts moving the chart composables from `APP/analytics/` into `APP/progress/` in `APP/progress/ProgressScreen.kt` for week, month, all time (FR-041)
- [x] T097 [US4] Add session history with view and delete in `APP/progress/SessionHistoryScreen.kt` (FR-042)
- [x] T152 [US4] Handle session and pain-log deletion: owner delete rules, recompute of consistency record and patient summaries on delete, and a node:test test in `functions/test/deletionRecompute.test.js` (FR-042) **Done 2026-12-09: owner delete rules (T092), delete from History (device), summary rebuild (`deletionRecompute.test.js`) and the consistency record rebuild on delete (`consistencyFromSession`, `consistency.test.js`, checked live) all verified.**
- [x] T098 [US4] Add gentle clinician suggestion banner when the pain rule triggers in `APP/progress/ProgressScreen.kt` (FR-043)
- [x] T099 [US4] Add pain logs rules to `firestore.rules` per matrix; cite `data-model.md` `Pain log.level` and `data-model.md` `Pain log.note`

**Checkpoint**: US4 verified independently.

---

## Phase 9: User Story 5 - Reminders and adherence streaks (Priority: P2)

**Goal**: Reminders follow the schedule; consistency streak without penalty.

**Independent Test**: Reminder fires on a planned day; completing the day extends the streak; rest day keeps it.

### Tests

- [x] T100 [P] [US5] node:test tests for `consistencyFromSession` (streak, rest days, clamps, 30 sessions per day, idempotent) in `functions/test/consistency.test.js` (FR-051) **Done 2026-12-09: 17 tests in `functions/test/consistency.test.js` pass.**
- [x] T101 [P] [US5] Unit tests for reminder scheduling from enrollment schedule in `TEST/notification/ReminderScheduleTest.kt` (FR-050)

### Implementation

- [x] T102 [US5] Implement `consistencyFromSession` and `weeklyGoals` in `functions/consistency.js`, adapting `functions/rewards.js` and `functions/test/support`; cite `data-model.md` `Consistency record.streak` (FR-051, FR-052); callables set `enforceAppCheck: true` **Done 2026-12-09: `consistencyFromSession` and `weeklyGoals` deployed (`weeklyGoals` with `invoker: "public"`); the app's refresh call ran with App Check and auth VALID.**
- [x] T103 [US5] Add `users/{uid}/consistency/*` rules (Fn only) in `firestore.rules` with a case in `rules-tests/consistency.test.js` **Done 2026-12-09: `rules-tests/consistency.test.js` 3 pass; rules deployed.**
- [x] T104 [US5] Tie `APP/notification/ReminderScheduler.kt` to active enrollment days with neutral notification text and no health detail on the lock screen (FR-050, FR-053)
- [x] T105 [US5] Build consistency streak card and milestone messages (no ranking) in `APP/progress/ConsistencyCard.kt` replacing `APP/weeklychallenge/WeeklyChallengeSummaryCard.kt` usage (FR-052)

**Checkpoint**: US5 verified independently. **Verified 2026-12-09:** T100–T105 done; streak card, `weeklyGoals`, neutral lock-screen notification and rest-day skip checked on a device (see progress.md).

---

## Phase 10: User Story 6 - Learn about the exercise and condition (Priority: P3)

**Goal**: Rich exercise pages and short education.

**Independent Test**: Open an exercise and find demo, steps, purpose, mistakes, precautions.

- [x] T106 [P] [US6] UI test for exercise detail content in `ATEST/exercise/ExerciseDetailTest.kt` **Done 2026-12-09: `ExerciseDetailTest` (6 tests) pass on a device.**
- [x] T107 [US6] Build the exercise library (browse by body area and goal, search by name, difficulty) in `APP/exercise/ExerciseLibraryScreen.kt` adapting `APP/dancelibrarylist/` discovery code (FR-010) **Done 2026-12-09: `ExerciseLibraryScreen.kt`, `ExerciseBrowse.kt` (12 unit tests); checked on a device.**
- [x] T108 [US6] Build exercise detail with demo, numbered steps, purpose, common mistakes, precautions and author attribution in `APP/exercise/ExerciseDetailScreen.kt` (FR-011, FR-013) **Done 2026-12-09: `ExerciseDetailScreen.kt` (moved from `ExercisesRoute.kt`, adds difficulty, author and date, demo); checked on a device.**
- [x] T109 [US6] Add slow-speed and replay controls to the demo player in `APP/core/SharedPlayerView.kt` (FR-012) **Done 2026-12-09: `DemoPlayer` in `SharedPlayerView.kt`; storage rule lets readers of an exercise watch its demo (rules deployed, 3 rules tests); speeds and replay checked on a device.**
- [ ] T110 [US6] Add short recovery education cards (pain versus discomfort, rest) as static resources in `app/src/main/res/` and `APP/exercise/EducationCards.kt`, reviewed by a physiotherapist before release **Built 2026-12-09, left open: `EducationCards.kt` and `res/values/education_cards.xml` show on the library (since T171 as the last page of the exercise feed); texts still need a physiotherapist review (`EducationCards.REVIEWED_BY`) before this can be ticked.**

**Checkpoint**: US6 verified.

---

## Phase 11: User Story 7 - Share a progress summary with a clinician (Priority: P3)

**Goal**: User-initiated summary export.

**Independent Test**: Generate a summary for a date range and share it; nothing leaves the account otherwise.

- [x] T111 [P] [US7] Unit tests for summary generation and full data export contents in `TEST/progress/SummaryExportTest.kt` (FR-060, FR-061) **Done 2026-12-09: `SummaryExportTest` (19) and `DataExportRepositoryTest` (4) pass.**
- [x] T112 [US7] Implement recovery summary generation (date range, readable text or PDF-free formatted file) in `APP/progress/RecoverySummary.kt` **Done 2026-12-09: `RecoverySummary.kt`; plain text, notes opt-in, no ids.**
- [x] T113 [US7] Implement system share-sheet action with an explicit confirm step in `APP/progress/ShareSummaryDialog.kt` (FR-060) **Done 2026-12-09: `ShareSummaryDialog.kt`, button on Progress; `ShareSummaryDialogTest` (6) pass; on the phone the dialog previews the summary and Share opens the system share sheet.**
- [x] T114 [US7] Implement on-device full data export (own Firestore documents plus Room) to one JSON file in `APP/progress/DataExport.kt` and a settings entry (FR-061, R14) **Done 2026-12-09: `DataExport.kt`, `DataExportRepository.kt`, `DataExportCard.kt` in Settings; on the phone it asks first, writes a valid JSON file and offers Share. Limit: cloud part is profile, enrollments, consistency only (account deletion of new data is T133).**

**Checkpoint**: US7 verified (2026-12-09).

---

## Phase 12: User Story 10 - Recovery community around exercise (Priority: P3)

**Goal**: Usernames, likes, comments, groups, consistency-only leaderboard with moderation.

**Independent Test**: Set username, join group, post, like, comment, report, opt in and out of the leaderboard.

### Tests

- [x] T115 [P] [US10] node:test tests for `onReport` thresholds and `blockedWordFilter` in `functions/test/moderation.test.js`
- [x] T116 [P] [US10] node:test tests for `leaderboardFromProfile` and `leaderboardFromConsistency` (opt-in only, removal on opt-out) in `functions/test/leaderboard.test.js`
- [x] T117 [P] [US10] Rules tests for hidden content, reports, exercise likes and comments in `rules-tests/community-moderation.test.js`; cite `data-model.md` `Report.reason`; also assert reported content is hidden within 1 minute (SC-018)
- [x] T118 [P] [US10] UI test for posting warning and no auto-included health data in `ATEST/community/PostPrivacyTest.kt` (FR-115, FR-116, SC-017)

### Implementation

- [x] T119 [US10] Implement `onReport`, `blockedWordFilter` and `moderateContent` in `functions/moderation.js` and export them (FR-113, R10); the callable sets `enforceAppCheck: true`
- [x] T150 [US10] Add an `adminQueue` collection written by `onReport` and verification submissions, an admin push notification with no health content, and `scripts/admin/listReports.js` for the review queue, with node:test tests in `functions/test/adminQueue.test.js` (FR-113, planning decision R10); add `adminQueue` rules (admin read, Fn write) in `firestore.rules` with `rules-tests/admin-queue.test.js`, and `scripts/admin/moderate.js` to restore or delete hidden content through `moderateContent`
- [x] T120 [US10] Add `reports` rules and `hidden` handling to group posts, replies, comments in `firestore.rules`; cite `data-model.md` `Report.reason`, `Report.note`
- [x] T121 [US10] Adapt likes and comments from dances to exercises and programs in `APP/exercise/ExerciseSocialRepository.kt` and UI in `ExerciseDetailScreen.kt` (FR-111); cite `data-model.md` `Comment.text`
- [x] T122 [US10] Reframe groups for recovery (copy, `therapistOwned` flag, owner removal tools) in `APP/community/` (FR-112)
- [x] T123 [US10] Add report and hide actions plus a pre-post warning about personal health information in `APP/community/ReportDialog.kt` and `GroupDetailScreen.kt` (FR-113, FR-116)
- [x] T124 [US10] Ensure post, comment and share composers never prefill pain, notes, condition or session data in `APP/community/` and `APP/core/share/` (FR-115)
- [x] T125 [US10] Adapt the leaderboard to consistency only with opt-in and leave controls in `APP/leaderboard/` and `functions/leaderboard.js` (FR-114)
- [x] T126 [US10] Replace `danceShare` with `exerciseShare` (public items only, neutral not-found for private) in `functions/index.js`, `functions/render.js` and `public/` (FR-117)
- [x] T127 [US10] Keep usernames behavior and verify identity shown to others is username only in `APP/firebase/Usernames.kt` and UI audit (FR-110)
- [x] T128 [US10] Update `refreshDiscovery` for public exercises and programs excluding hidden items in `functions/discovery.js`

**Checkpoint**: US10 verified. (Ticked 2026-12-09; see progress.md Phase 12 for what was and was not exercised live.)

---

## Phase 13: Migration and cleanup

**Purpose**: Retire dance data and code after replacements pass (research R15). Depends on Phases 3-12.

- [x] T129 Write the dance data archive and removal script with dry-run in `scripts/migrate-dance/migrate.js`, covering `danceLibrary`, likes, comments, `danceLearningSessions`, points, session rewards, challenges, dance media and templates; keeps users, usernames, groups, members, posts, invites (FR-070) **Done 2026-12-09: dry run by default; real run only with `--apply --confirm-emulator` on emulators at localhost (live real runs refused in this version); CLI rehearsal on the emulators archived and removed 473 documents and 61 files with kept counts unchanged (progress.md, Phase 13).**
- [x] T130 [P] Add node:test tests for the migration against emulator data in `functions/test/migrateDance.test.js` (dry run changes nothing; real run keeps kept collections) **Done 2026-12-09: 20 of 20 pass on the emulators (`npm run test:migration`); mutation-checked.**
- [x] T131 Recompute `leaderboardStats` as consistency stats for opted-in users in `scripts/migrate-dance/rebuildLeaderboard.js` **Done 2026-12-09: emulator test and CLI rehearsal pass; uses the deployed triggers' `consistencyEntry`.**
- [ ] T132 Run the script on a copy of production-shaped data and record counts before and after in `specs/001-physio-self-guided-rehab/progress.md` (quickstart scenario 15)
- [x] T133 Extend `deleteUserData` for all new collections, links, summaries, therapist content, verification document and reports in `functions/index.js`, with tests in `functions/test/index.deleteUserData.test.js` (FR-061, SC-008) **Done 2026-12-09: every PhysioLens data type, both roles, tested with the fakes (seen failing first, mutation-checked); not deployed, so the live function is unchanged until a deploy is authorized.**
- [x] T134 Remove retired app code and resources: `APP/danceactivity/`, `APP/dancelibrarylist/`, `APP/analytics/` leftovers, `APP/weeklychallenge/`, dance avatar assets; ensure the app still builds (`./gradlew :app:assembleDebug`) (FR-070)
- [x] T153 Drop the old dance session Room table with an explicit migration and show a one-time notice that unsynced dance sessions are discarded, in `APP/core/database/` and `APP/core/routes/` (research R15)
- [x] T156 Add an owner-authorized live mode to `scripts/migrate-dance/migrate.js` and `safety.js` for `chorevo-dea05` only (added 2026-12-09 on the owner's instruction, reviewed change): dry run stays the default; a live real run needs `--apply --live-apply`, `--confirm-live-read` and a typed confirmation of the project id, the owner's own credentials (`GOOGLE_APPLICATION_CREDENTIALS` or application-default; refused otherwise and on CI), an archive outside the repository verified before any delete, and archive counts equal to a live dry-run report; tests for every refusal path on the emulators only (`functions/test/migrateDance.test.js`); README with the exact command sequence. Never run against the live project by an agent; T132 stays open (research R15, data policy) **Done 2026-12-09: `safety.js` live gate and `migrate.js` live path built; migration tests 45 of 45 on the emulators (25 new), functions suite 332 pass, 0 fail, 14 skipped; 7 mutation checks caught. Not run against the live project; T132 still open.**
- [x] T157 Add an owner-authorized live mode to `scripts/migrate-dance/rebuildLeaderboard.js` for `chorevo-dea05` only (added 2026-12-09 on the owner's instruction, reviewed change), reusing the T156 live gate in `safety.js`: dry run stays the default; a live real run needs `--apply --live-apply`, `--confirm-live-read chorevo-dea05`, the owner's own credentials (refused otherwise, on CI, and for a service-account key of another project) and a typed confirmation of the project id after the summary; a live dry-run report (`--write-dry-run-report`, new file outside the repository, counts and per-item hashes only) that the real run uses only if it is for the same project, at most 24 hours old and still matches the data exactly; archive every existing `leaderboardStats` document outside the repository and verify it before writing; leave only `consistencyEntry` entries for opted-in users with a username and delete every other entry, including dance entries with `displayName` or `photoUrl`; refuse unless a live `migrate.js` dry run reports no retired dance data left (`--migration-report`), or `--skip-migration-check` with the typed confirmation; re-read afterwards (no `displayName` or `photoUrl`, counts as in the dry-run report); output counts only; tests for every refusal path and the live flow on the emulators only, with mutation checks (`functions/test/migrateDance.test.js`); README live sequence. Never run against the live project by an agent; T132 stays open (research R15, data policy) **Done 2026-12-09: live mode built on the shared `safety.js` gate; migration tests 69 of 69 on the emulators (24 new across T157 and T158), functions suite 343 pass, 0 fail, 27 skipped; all 9 rebuild mutation checks caught (progress.md). Not run against the live project; T132 still open.**
- [x] T158 Add an owner-authorized live mode to `scripts/migrate-dance/restore.js` for `chorevo-dea05` only (added 2026-12-09 on the owner's instruction, reviewed change), with the same gate, credentials, live dry-run report and typed confirmation as T157: restore only from an archive written by `migrate.js`, after its manifest and checksums verify, refusing any entry outside the retired dance paths; refuse by default if any target document or Storage file exists and list the conflicting counts (no overwrite option); warn in the summary and the README that after T135 and T136 are deployed restored dance data has no functions or client rules (Admin SDK only) and that `deleteUserData` still removes it per user; re-read afterwards and confirm the restored counts equal the archive's; output counts only; tests for every refusal path and the live flow on the emulators only, with mutation checks; README rollback section with the `gcloud firestore import` alternative. Never run against the live project by an agent; T132 stays open (research R15, data policy) **Done 2026-12-09: live restore built on the shared `safety.js` gate; all 13 restore, no-overwrite and shared-confirmation mutation checks caught, each run alone on the emulators with `git diff` clean after each (progress.md); migration tests 69 of 69 on the emulators, functions suite 343 pass, 0 fail, 27 skipped. Not run against the live project; T132 still open.** **Re-confirmed 2026-12-09 18:13 on a second PC with `scripts/migrate-dance/mutation-check.js`: 15 of 15 caught (R8 and R9 split into two checks each), baseline 69 of 69.**
- [x] T135 Remove retired functions (`rewardsFromSession`, `weeklyChallenges`, `danceDerivedFields`, `danceShare`, `danceLikeCount`, dance branches) and their tests after migration step 4 in `functions/` **Done 2026-12-09 in the repository only (owner waived the T132 gate; see Dependencies): functions, modules and tests removed, `/dance/**` rewrite removed; functions 314 pass, 0 fail, 7 skipped; migration 20 of 20; rules 271 of 271. Not deployed.**
- [x] T136 Remove rules for `danceLibrary`, `danceLearningSessions`, points, session rewards from `firestore.rules`, `storage.rules`, and delete or update tests in `rules-tests/dance-privacy.test.js` and `rules-tests/firestore-gaps.test.js` **Done 2026-12-09 in the repository only (owner waived the T132 gate; see Dependencies): dance collections, reward subcollections, dance collection-group rules, the group-post dance kind and the dance Storage folders removed; `dance-privacy.test.js` replaced by `retired-dance.test.js`; rules 254 of 254 (mutation-checked), functions 314 pass, 0 fail, 7 skipped. Not deployed.**
- [x] T137 Update `firestore.indexes.json` for new queries (exercises by body area and visibility, programs, reports, summaries) and remove dance indexes **Done 2026-12-09: added `exercises` and `programs` (visibility, status, hidden, bodyArea); removed the 16 dance composite indexes and the `danceLearningSessions` field override; reports, admin queue, summaries and the consistency board need only automatic single-field indexes; spec validated with firebase-tools. Not deployed (see Dependencies).**
- [x] T138 Update the remaining root documents to match the built PhysioLens app and remove dance-era content: `README.md`, `DEPLOYMENT.md`, the package list in `coding_guidelines.md`, and this folder's `SECURITY.md` (new roles, links, summaries, moderation, retention; moved here from the repository root on 2026-12-07); do not recreate `prd.md`, `architecture.md`, `agent.md`, `tasks.md`, `testcase.md`, `briefs/chorevo.md` or `personas.json` because `specs/001-physio-self-guided-rehab/` (spec, plan, tasks, quickstart) is the single source of truth; verify with a search that no root document describes dance features as current or points to a deleted file **Done 2026-12-09: README, DEPLOYMENT, coding_guidelines (intro, package list, Firebase, persistence and pose rules) and SECURITY rewritten for PhysioLens; leftover dance packages, functions and indexes described only as being removed; AGENT_BRIEF.md flagged as needing a persona file (personas.json stays deleted). Search: every remaining dance term is a removal or migration note, a real class name or a real ID; 93 path references resolve except the flagged personas.json; none of the deleted files was recreated.**
- [x] T139 Update CI workflows `.github/workflows/android.yml` and `firebase.yml` for new test suites and the Firebase emulator; leave `.github/workflows/ios.yml` unchanged because iOS is out of scope, and confirm no edits to `shared/` are needed (constitution technical constraints) **Done 2026-12-09: firebase.yml test job runs `npm run test:migration` with MIGRATION_TESTS_REQUIRE_EMULATOR=1 after the rules tests; deploy job and triggers unchanged (compared after parsing). android.yml unchanged: its Gradle tasks already run every new JVM and instrumented suite and no app test uses the Firebase emulators. ios.yml unchanged; shared/ needs no edits (no Firebase, dance or migration code). All three workflows parse.**

---

## Phase 14: Polish, verification and acceptance

**Purpose**: Cross-cutting checks from `quickstart.md`. Do not check a task if its check could not run; record the gap.

- [ ] T140 [P] Accessibility pass: run `python scripts/a11y.py`, TalkBack walkthrough, 200 percent font, touch targets on exercise, plan, progress and therapist screens; fix findings (FR-080, FR-081, SC-011)
- [ ] T141 [P] Privacy pass: capture network traffic in a full session and confirm no frames leave the device; grep logs, analytics and push payloads for health fields (SC-010, FR-062)
- [x] T142 [P] Security review against constitution II and III: re-read rules versus `contracts/firestore-access-matrix.md`, run the full `rules-tests` suite, record results in `progress.md` **Done 2026-12-09: rules read against the matrix (every row matched; LOW doc gaps only); full suite 254 of 254 pass, 0 fail, 0 todo on the emulators (`rules-tests/rules-results.txt`); see progress.md, Phase 14.**
- [ ] T143 Performance check on baseline and low-end devices against targets recorded in T003; set final numeric targets and record outcome in `progress.md`
- [ ] T144 Run all 15 quickstart scenarios on emulators and record pass or fail per scenario in `progress.md`
- [x] T145 Run `/speckit-analyze` and resolve inconsistencies among spec, plan and tasks; reconcile task checkboxes with evidence **Done 2026-12-09: report produced; every finding fixed or accepted with a reason (progress.md); SC-002 10-rep minimum restored on the owner's decision, verified by the unit suite (873 tests, 0 failures) and `TherapistContentUiTest` 10 of 10 on a CPH2293 phone (Android 13); follow-up T162.**
- [x] T146 Run `/speckit-converge` to compare implementation with spec and append any unbuilt work as new tasks (new IDs) **Done 2026-12-09: two passes (partial pass appended Phase 15, T159-T161; full pass over all 63 FRs appended Phase 16, T163-T165); method and evidence in progress.md. Behaviour on a device is still checked by T144.**
- [ ] T147 Seed content and legal gate: confirm reviewed physiotherapist seed exercises and programs cover the launch body areas, and legal review of health copy and privacy policy is recorded (spec assumptions; plan risks)
- [x] T148 Pilot measurement plan: define how SC-001, SC-006, SC-009, SC-012, SC-013 and SC-014 are measured and who collects them in `specs/001-physio-self-guided-rehab/pilot-plan.md` **Done 2026-12-09: plan written (method, start and stop points, pass rule, roles and data handling per criterion, no analytics or camera recording); participant numbers are proposals and role holders are named by the owner before the pilot; the pilot itself has not run.**

---

## Dependencies and Execution Order

- Phase 1 then Phase 2 (blocks everything).
- US3 (Phase 3) before US1 UI work that starts exercises, but US1 tests and pure units (T031-T040) can start after Phase 2.
- US1 needs exercise models from T014 and seeded exercises; US8 delivers real content but US1 can use fixtures.
- US2 needs US8 programs (or seeded programs) and US1 session saving.
- US9 needs US8 content, US2 enrollments and US1 sessions.
- US4 needs US1 sessions; US5 needs US2 enrollments and US1 sessions.
- US6 needs US8 exercise data; US7 needs US4 data; US10 needs exercises (US8) and consistency (US5) for the leaderboard.
- Phase 13 needs all earlier stories; T135-T136 run only after T129-T132; T153 runs after T134.
- T134 and T153 may run before T132 (amended 2026-12-09 on the owner's instruction; was "T134-T136 run only after T129-T132"): they change only the app, which is R15 step 1 (release the new app; the old collections stay readable but unused), and delete no server data. Server-side removals (T135, T136) and the T137 index deploy still wait as stated.
- T135 and T136 may be done in the repository before T132 (amended 2026-12-09: the owner waived the T132 gate for the repository only). The live project (`chorevo-dea05`) still holds the dance data, and the owner will export a backup, run the migration there and then deploy, in that order. T132 stays open until that run's counts are recorded. **Nothing may be pushed to `main` until the migration and the leaderboard rebuild have run on the live project** (extended 2026-12-09 from "until the migration has run"): a push to `main` runs `.github/workflows/firebase.yml`, which deploys with `--force` (removing the dance functions) and then the Firestore rules (closing the dance collections), so a push before the migration would take away the functions and client access while the dance data is still live, and a push before the rebuild would leave the dance-era leaderboard entries (names and photos) with nothing to replace them until each person's profile or consistency record changes. The exact owner sequence (backup, migration dry run, real run and final dry run, leaderboard dry run and real run) is in `scripts/migrate-dance/README.md`, "Live run on chorevo-dea05", and the rollback (`restore.js`, T158, or `gcloud firestore import`) in its "Rollback" section. See `DEPLOYMENT.md`.
- Pushing to `main` before T132 is allowed (amended 2026-12-09 on the owner's instruction, for the Phase 14 push) **only while the GitHub `production` environment requires a reviewer**, so the `firebase.yml` deploy job waits for approval. No deploy may be approved until the live migration and the leaderboard rebuild have run (T132) and their counts are recorded. Without the reviewer requirement, the earlier rule stands: nothing goes to `main` until T132.
- Deploy the T137 `firestore.indexes.json` only after T134 and T135 (added 2026-12-09): it drops the `danceLibrary` (`educatorUid`, `createdAt`) index that `VideoUploadsRepository.loadVideos` (used by `GroupsViewModel`) needed; T134 removed that code from this app, but app versions already installed still use it until people update, and the CI deploy runs `firestore:indexes` with `--force`, which deletes indexes missing from the file.
- Phase 14 last.

### Parallel opportunities

- Phase 2: T009, T011, T012, T014, T015, T017, T018, T019 can run in parallel after T007 and T008.
- US1: T031-T036 tests in parallel; T038, T039, T040 in parallel.
- US8 and US1 can run in parallel after Phase 2 if rules and contracts are stable (plan).
- US4, US5 and US6 can run in parallel once US1 and US2 are done.
- Phase 14: T140, T141, T142 in parallel.

## Implementation Strategy

- **MVP**: Phases 1-2, US3, then US1 with seeded exercises. This delivers safe onboarding plus live guided exercise.
- **Increment 2**: US8 and US2 (real content and plans).
- **Increment 3**: US9 (therapist link and assignment), completing P1 scope.
- **Increment 4**: US4 and US5, then P3 stories US6, US7, US10.
- **Release gate**: Phase 13 and Phase 14, including seed content and legal review.

## Notes

- Never check a task without passing verification; record evidence in `progress.md` (AGENTS.md 5.1).
- Preserve task IDs; append new tasks with unused IDs (next is T204).
- Do not commit, push or deploy without explicit authorization.

## Phase 15: Convergence

**Purpose**: Remaining work found by `/speckit-converge` on 2026-12-09 (T146). Scope of that run and its evidence: `progress.md`, Phase 14 entry.

- [ ] T159 Have a physiotherapist confirm the severe-pain threshold (level 8 or higher on the 0-10 scale, and the in-session "severe pain" choice) before release, record the decision in `progress.md`, and if it changes update `functions/painAlert.js` (`SEVERE_LEVEL`), the app pain flow and their tests per FR-007 (partial)
- [x] T160 Screen the message text as well as the metadata in `functions/logging.js`, so a log message containing a forbidden health fragment is replaced by a neutral phrase, with tests in `functions/test/logging.test.js` per Constitution II (partial) **Done 2026-12-09: a message naming a health term becomes "Log message withheld (health term)"; 3 new tests (health words caught, near-misses kept, every message the functions log today unchanged); seen failing first and mutation-checked; functions 374 tests, 347 pass, 0 fail, 27 skipped (emulator-only). Not deployed.**
- [x] T161 Let sessions of the debug demo exercises (`demo-*`, not in Firestore) either sync or stay local with a visible note, so the `exerciseReadable` rule does not leave them queued forever in emulator runs of quickstart scenario 4, in `APP/exercise/` per SC-007 (partial) **Done 2026-12-09: demo sessions are skipped by sync and labelled as kept on the phone; unit suite 873 tests, 0 failures (2 new T161 tests pass) on the team's PC.**
- [x] T162 Superseded 2026-12-10, not performed: it asked to re-review exercises approved while the 1-repetition rule was in force and set them back to timer only; the 1-repetition rule is back in force (T184), so those approvals stand. Original text kept in git history.

## Phase 16: Convergence

**Purpose**: Remaining work found by the full `/speckit-converge` pass on 2026-12-09 (T146). Evidence: `progress.md`, T146 entry.

- [x] T163 Add a share action for public exercises and programs that sends `https://chorevo-dea05.web.app/exercise/<id>` or `/program/<id>` (the `exerciseShare` page from T126), with the link builders in `APP/core/share/ShareLinks.kt`, the button on the exercise and program detail screens, and unit tests for the links; private, draft and hidden items offer no share per FR-117 (partial) **Done 2026-12-09 (rebuilt after the lost first build): ShareLinksTest 10/10, ExerciseDetailTest on the phone; progress.md.**
- [x] T164 Let users report a group member (target `groups/{groupId}/members/{uid}`) in `APP/community/Moderation.kt` and the member list, `firestore.rules` `reports` targets with rules tests, and `functions/moderation.js` `onReport` handling with tests; or, with the owner's approval, amend FR-113 to the content-only reporting that is built per FR-113 (partial) **Done 2026-12-09: member reports in app, rules (+2 rules tests) and onReport (+4 function tests); ModerationTest 11/11, GroupDetailScreenTest on the phone; progress.md.**
- [x] T165 Replace the dance-era `DancingFigure` animation on the sign-in and onboarding screens with a neutral exercise illustration in `APP/core/` and `APP/firebase/` (unrequested) **Done 2026-12-09: ExerciseFigure replaces DancingFigure on sign-in and onboarding; progress.md.**
- [x] T166 Restore the full old profile page with exercise wording for both roles: streak-ring avatar, stats row (Exercises or Sessions, Liked, Streak x/7, Points), weekly streak card, achievements (points, levels, badges) and tabs (patient: Liked, Activity, Pain; physiotherapist: Exercises, Private, Liked, Activity, Patients) in `APP/firebase/UserProfileScreen.kt`, `APP/firebase/viewmodel/ProfileViewModel.kt`, `APP/progress/Rewards.kt`, `APP/exercise/LikedExercisesRepository.kt` and `APP/core/routes/ProfileSectionRoute.kt`; server `functions/rewards.js` (`pointsFromSession`, also run by `weeklyGoals`) writing `users/{uid}/rewards/current`; `firestore.rules` (rewards owner-read, own-likes collection-group read) with tests (FR-070 amended, FR-051, FR-052); owner request 2026-12-09. **Done 2026-12-09 (code and tests; not deployed): functions 359 pass (27 emulator tests skipped), rules 259 of 259 with the emulator, `ProfileViewModelTest` 8 of 8, `RewardsTest` 6 of 6, `UserProfileScreenTest` 20 of 20 on the phone (R5GL43QPYMB), and the screen seen on the phone as patient1. Deploying `functions` and `firestore.rules` is a separate step: until then Points stay 0 and the Liked list relies on the rules now live.**
- [x] T167 Make the consistency board joined by default and move it from the profile to a Board tab left of My groups in Community: `functions/leaderboard.js` (`isOptedIn` true unless `leaderboardOptIn === false`), `APP/leaderboard/` (default and wording), `APP/community/GroupsScreen.kt` and `GroupModels.kt` (`GroupsTab.BOARD`), `APP/core/routes/CommunityRoute.kt`; remove the profile button and the standalone `LEADERBOARD` screen; FR-114 amended, owner request 2026-12-09. **Done 2026-12-09 (code and tests; not deployed): functions 360 pass (27 emulator tests skipped), unit suite 886 of 886, `UserProfileScreenTest` 20, `AppRouterTest` 28 and `GroupsScreenTest` 28 (one new) on the phone R5GL43QPYMB, and the Board tab and the profile seen on the phone. Deploying `functions` is separate: until then only people who had already joined appear.**
- [x] T168 Move "My therapist" from a profile button and its own screen into a fourth patient profile tab, Therapist, beside Liked, Activity and Pain: `APP/firebase/UserProfileScreen.kt` (`ProfileTab.THERAPIST`, `therapist` slot), `APP/therapist/PatientLinkScreen.kt` and `LinkRoutes.kt` (`embedded`), `APP/core/routes/ProfileSectionRoute.kt`; remove `Screen.MY_THERAPIST` and `openMyTherapist`; US9, FR-100; owner request 2026-12-09. **Done 2026-12-09 (code and tests; nothing to deploy): unit suite 886 of 886, `UserProfileScreenTest` 20, `AppRouterTest` 26, `LinkAssignTest` 4 on the phone R5GL43QPYMB, and the Therapist tab seen on the phone as patient1.**
- [x] T169 Give the consistency board the original leaderboard layout without dance wording: podium for the top three with medals and a crown, ranked rows, Streak and This week chips (`BoardMetric`), pinned "Your position" card, shimmer and empty states, usernames and initials only, in `APP/leaderboard/ConsistencyBoardScreen.kt`, `ConsistencyBoard.kt` and `viewmodel/ConsistencyBoardViewModel.kt`; FR-114 and FR-110 unchanged (no sessions or similarity metrics, no photos or real names); the dance Global and Friends tabs are not restored; owner request 2026-12-09. **Done 2026-12-09 (code and tests; nothing to deploy): unit suite 888 of 888, `ConsistencyBoardScreenTest` 6 (new) and `GroupsScreenTest` 28 on the phone R5GL43QPYMB, and the podium seen on the phone.**
- [x] T170 Remove the leave and rejoin option from the consistency board and the Consistency card from the profile (the Weekly Streak card stays): `APP/leaderboard/` (`BoardStore.optedIn` and `setOptIn`, the opt-in card and view model state removed; a note asks people without a username to choose one), `APP/firebase/UserProfileScreen.kt` (`consistency` slot removed); FR-114 amended (no way to leave in the app; an earlier choice to leave is still honoured by `functions/leaderboard.js`); owner request 2026-12-09. **Done 2026-12-09 (code and tests; nothing to deploy): unit suite 886 of 886, `ConsistencyBoardScreenTest` 7, `UserProfileScreenTest` 20, `GroupsScreenTest` 28 and `AppRouterTest` 26 on the phone R5GL43QPYMB, and both screens seen on the phone.**
- [x] T171 [US6] Exercises tab as a vertical video feed with three drop-down filters: `APP/exercise/ExerciseLibraryScreen.kt` (body area, goal and difficulty drop-downs side by side at the top with the spoken-cues toggle; full-screen `VerticalPager` of exercises with demo video, like, comment sheet, share, details and an Open exercise button; the education cards (T110) are the last page), `ExercisesRoute.kt` (filters held across opening an exercise, feed demo URLs, social state), `ExerciseListViewModel.prefetchFeedDemo`, `ShareLinks.exerciseLink`; the name search box is removed (FR-010 amended); owner request 2026-12-09. **Done 2026-12-09: unit suite passes; on the phone R5GL43QPYMB `ExerciseLibraryScreenTest` 8, `ExerciseDetailTest` 6 (two library tests rewritten for the drop-downs and the feed), `AppRouterTest` 26; the feed seen playing a demo on the phone.**
- [x] T172 [US4] Remove the post-session "How does it feel now? / Log pain" card: `APP/exercise/SessionSummaryScreen.kt` (`onLogPain` and the sheet removed), `ExercisesRoute.kt` (pain view model removed); the in-session pain button and the Progress tab's Log pain stay; T095's post-session prompt is superseded; FR-040 amended; owner request 2026-12-09. **Done 2026-12-09: compiles, unit suite and checks below.**
- [x] T173 [US8] Physiotherapist profile: verified tick beside `@username` (`APP/firebase/UserProfileScreen.kt`, `ProfileUiState.verified` from `TherapistClaims`), Exercises tab as a three-column grid of video previews with a full-screen preview (`APP/firebase/ExerciseGrid.kt`, `APP/core/VideoThumbnailTile.kt` restored without dance wording), Private tab removed, verified banner hidden on My Content once verified (`APP/therapist/MyContentScreen.kt`); FR-091 amended; owner request 2026-12-09. **Done 2026-12-09 (code and tests): unit suite passes; on the phone `UserProfileScreenTest` 23 (three new, one rewritten) and `AppRouterTest` 26; the physiotherapist profile itself not yet seen on a phone (only a patient account is signed in).**
- [x] T174 [US8] Physiotherapist profile follow-up: audience drop-down (Everyone or My patients only) on the Exercises tab, Edit and Delete (with confirmation) in the exercise preview, Draft and Hidden labels on tiles, weekly streak and achievements removed for physiotherapists: `APP/firebase/ExerciseGrid.kt`, `UserProfileScreen.kt`, `viewmodel/ProfileViewModel.kt` (`deleteExercise`), `core/routes/ProfileSectionRoute.kt`, `therapist/TherapistContentRoute.kt` (`startExerciseId`, `onExit`: the existing editor opens from the profile and returns to it); FR-091 amended; owner request 2026-12-09. **Done 2026-12-09 (code and tests): unit suite passes; on the phone `UserProfileScreenTest` 28 and `AppRouterTest` 26; the editor and delete not yet used on a real physiotherapist account.**
- [x] T175 [US8] Physiotherapist profile: Liked tab and Liked count removed; like and comment counts shown on each exercise tile: `APP/firebase/UserProfileScreen.kt`, `APP/core/VideoThumbnailTile.kt` (`likes`, `comments`), `APP/firebase/ExerciseGrid.kt`; FR-091 amended; owner request 2026-12-09. **Done 2026-12-09 (code and tests): unit suite passes; on the phone `UserProfileScreenTest` and `AppRouterTest` `UserProfileScreenTest` 30 and `AppRouterTest` 26 pass.**
- [x] T176 [US8] Physiotherapist profile: Activity tab, Streak and Points figures and the streak ring badge removed (`APP/firebase/UserProfileScreen.kt`); the profile now has the Exercises and Patients tabs and an Exercises count; FR-091 amended; owner request 2026-12-09. **Done 2026-12-09 (code and tests): unit suite passes; on the phone `UserProfileScreenTest` 31 and `AppRouterTest` 26.**
- [x] T177 [US8] Physiotherapist profile stats row shows the Patients count beside the Exercises count (`APP/firebase/UserProfileScreen.kt`; counts active linked patients); owner request 2026-12-09. **Done 2026-12-09: `UserProfileScreenTest` 32 and `AppRouterTest` 26 pass on the phone; unit suite passes.**
- [x] T178 Physiotherapist accounts have no Community tab: `APP/core/AppBottomNavBar.kt` (`forRole`), `APP/core/viewmodel/AppViewModel.kt` (`openCommunity`, group invite links and invitation notifications are ignored for a physiotherapist); the bar is My Content, My Patients, Profile; owner request 2026-12-09. **Done 2026-12-09: unit suite passes (new guard test); on the phone `AppRouterTest` 26, `UserProfileScreenTest` 32 and `GroupsScreenTest` 28 pass.**
- [x] T179 [US8] Physiotherapist profile: Patients tab removed (the list of linked patients stays in My Patients; the Patients count stays in the stats row) and the tab row hidden when only one tab is left: `APP/firebase/UserProfileScreen.kt`; FR-091 amended; owner request 2026-12-09. **Done 2026-12-09: see progress.md for test counts.**
- [x] T180 [US8] Modern My Content page for physiotherapists: summary tiles (Published, Drafts, Programs), Exercises / Programs pill tabs, full-width New exercise / New program buttons, rounded cards with an icon, status pills (icon plus words, never colour alone), Edit and Publish or Unpublish buttons, and a more menu holding Live feedback and Delete (still confirms); behaviour, data and permissions unchanged (`APP/therapist/MyContentScreen.kt`); owner request 2026-12-09. **Done 2026-12-09: unit suite passes; on the phone `TherapistContentUiTest` 10 and `AppRouterTest` 26 pass.**
- [x] T181 [US1] Live exercise screen draws a skeleton over the detected pose landmarks with colour feedback: white before counting, green while form is right, amber for a tip (info rule), red for a broken warn or stop rule on that rule's joints; mirrored and cropped to match the front-camera preview; hidden when paused or nobody is in view; the cue text and spoken cues remain (`APP/exercise/PoseSkeletonOverlay.kt`, `FormRuleEvaluator.kt` `flaggedJoints`, `LiveSessionEngine.kt` `overlay`, `ExerciseSessionScreen.kt`); owner request 2026-12-09. **Done 2026-12-09: unit suite passes (new `PoseSkeletonOverlayTest`); on the phone `LiveSessionTest` 5 pass.**
- [x] T182 [US8] When a demo video shows more than one person (for example a helper), the live-feedback review step asks who the patient is: the analysis keeps up to four people, the review shows one skeleton card per person with the time in view, the first is preselected, and choosing another rebuilds the proposal (main joint, thresholds, preview count, form rules) from that person (`APP/therapist/ExerciseReferenceWorker.kt`, `TherapistViewModels.kt` `choosePerson`, `ReferenceReviewScreen.kt` `PatientPicker`, `exercise/PoseSkeletonOverlay.kt` `fitToUnitBox`); owner request 2026-12-10. **Done 2026-12-10: unit suite passes (new `DemoPeopleTest`, `PoseSkeletonFitTest`); on the phone `TherapistContentUiTest` 12, `AppRouterTest` 26 and `LiveSessionTest` 5 pass.**
- [x] T183 [US8] The reference review screen says why "Approve live feedback" is disabled, right above the button (empty cue, no count, fewer than 10, or more than 10% from the app's count, naming both numbers); the SC-002 gate itself is unchanged (`APP/therapist/TherapistViewModels.kt` `approveBlocker`, `ReferenceReviewScreen.kt`); owner report 2026-12-10. **Done 2026-12-10: unit suite passes (new `ApproveBlockerTest`); on the phone `TherapistContentUiTest` 12 pass.**
- [x] T184 SC-002: removed the 10-repetition minimum again on the owner's instruction (2026-12-10): `RepCountCheck.MIN_HUMAN_REPS` is 1, the review screen and the approve-blocker reason say "at least 1" and that below 10 reps the counts must match exactly; `spec.md` SC-002, T062 and T162 amended; tests updated (`ReferenceProposalTest`, `ApproveBlockerTest`, `TherapistContentUiTest`). **Done 2026-12-10: see progress.md for test results.**
- [x] T185 [US8] The reference review screen says how many people the analysis found in the demo ("1 person found ..." with a hint to analyse again, or "N people found" above the patient picker) (`APP/therapist/TherapistViewModels.kt` `peopleFound`, `ReferenceReviewScreen.kt`); owner request 2026-12-10. **Done 2026-12-10: see progress.md for test results.**
- [x] T186 [US8] "Generate from demo" and "Review" on a new exercise save it as a private draft first instead of being disabled until Save (`APP/therapist/TherapistViewModels.kt` `saveNow`, `generateReference`, `reviewReference`; `ExerciseAuthoringWizard.kt`); if it cannot be saved (for example no title) the reason is shown and nothing starts; nothing is published. Owner request 2026-12-10. **Done 2026-12-10: see progress.md for test results.**
- [x] T187 [US1] The safety notice depends on the account role: patients keep the not-medical-advice notice and readiness check; physiotherapists see their own notice (clinical judgement, publishing responsibility, camera feedback is not a measurement, patient privacy) with no readiness question (`APP/safety/SafetyModels.kt` `noticePoints`, `SafetyViewModel.bind(uid, role)`, `SafetyNoticeScreen.kt`, `AppRouter.kt`, `SettingsScreen.kt`); FR-002 amended. Owner request 2026-12-10. **Done 2026-12-10: unit suite passes; on the phone `SafetyFlowTest` 14 and `SettingsSafetyEntriesTest` 2 pass.**
- [x] T188 [US7] Signing up with Google now saves the role chosen on the sign-up form for a new account (it was ignored, so a physiotherapist who used Google became a patient and saw the patient notice); an existing account's role is never changed by signing in (`APP/firebase/repository/FirebaseAuthRepository.kt` `signInWithGoogle`, `AuthViewModel.completeGoogleSignIn`). Owner report 2026-12-10. **Done 2026-12-10: unit suite passes (`FirebaseAuthRepositoryTest`); not tried with a real Google account.**
- [x] T189 [US7] A new account gets its username from the name entered at sign-up, so the app no longer asks for one: "Ryan Wong" becomes `ryan_wong` (a number is added when taken, `member` when the name has fewer than 3 usable characters); applies to email and new Google accounts; if it cannot be claimed the existing prompt still appears (`APP/firebase/repository/FirebaseAuthRepository.kt` `withAutoUsername`; FR-110 unchanged, username rules in `Usernames`). Owner request 2026-12-10. **Done 2026-12-10: unit suite passes (`FirebaseAuthRepositoryTest` checks `mark` is claimed); not tried with a real sign-up.**
- [x] T190 [US8] An administrator can verify or reject physiotherapist requests inside the app, without the owner's scripts: Settings shows an Administrator card only to accounts with the `admin` claim; it lists pending requests, opens the private document through a new admin-only `verificationDocumentUrl` function (five-minute signed link), and verifies or rejects after a confirmation (`APP/therapist/AdminReview.kt`, `AdminReviewScreen.kt`, `SettingsScreen.kt`; `functions/therapist.js` `documentLink`, `functions/index.js`; `scripts/admin/review-therapist.md` section 1a); FR-090 amended. Suspend and restore stay in the scripts. Owner request 2026-12-10. **Implemented and tested here; not deployed and not tried against the live project, so the claim, the function and a real review still need the owner's check.**
- [x] T191 [US8] An account with the administrator claim gets a dedicated admin experience instead of the patient and physiotherapist app: after sign-in the router shows only the physiotherapist requests page (list, view document, verify or reject, reload, sign out) and skips the safety notice, username prompt, tabs and every other screen; the Settings admin card from T190 is removed (`APP/core/routes/AppRouter.kt`, `APP/therapist/AdminReview.kt` `start(uid)`, `AdminReviewScreen.kt` `AdminReviewHome`). The claim is read from the cached token so start-up never waits for the network. Owner request 2026-12-10. **Done 2026-12-10: unit suite passes; on the phone `AdminReviewScreenTest` 4, `SettingsSafetyEntriesTest` 2 and `AppRouterTest` 26 pass; not seen with the real admin account.**
- [x] T192 One App Check debug token for every debug build on the owner's PC, so a new phone or emulator no longer needs its own token added in the Firebase console: the token in `appcheck-debug.properties` (committed on purpose for the MVP; `local.properties` or `APP_CHECK_DEBUG_TOKEN` override it) becomes a debug-only `BuildConfig` field and `src/debug/.../AppCheckInstaller.kt` stores it as the provider's secret; release builds carry an empty value and use Play Integrity (`app/build.gradle.kts`). Owner request 2026-12-10. **Done 2026-12-10: the token is registered in the Firebase console and the phone's log shows it using that token with no attestation error; the Play Integrity setup for release is not done.**
- [x] T193 [US8] A physiotherapist an administrator has just verified (or suspended) sees the new status automatically, without pressing "Check status": My Content compares the server's status with the sign-in token's claim when it loads and each time the app comes back to the front, and refreshes the token only when they disagree (`APP/therapist/TherapistViewModels.kt` `resolveVerification`, `recheckVerification`; `TherapistContentRoute.kt`); FR-090 behaviour, no requirement change. Owner request 2026-12-10. **Done 2026-12-10: unit suite passes (`MyContentVerificationTest` 5); on the phone `TherapistContentUiTest` 12 and `AppRouterTest` 26 pass; not seen with a real verification.**
- [x] T194 [US1] The end-of-session summary uses the look of the old dance results screen, tweaked for exercise (FR-023): a form-score ring that counts up, a phrase instead of an S/A/B/C grade, tiles for reps, good form, time and range of motion, a personal-best banner kept on the phone, no points, levels, badges or share card; camera sessions only are scored (`app/.../exercise/SessionResult.kt`, `SessionResultView.kt`, `SessionSummaryScreen.kt`). Owner request 2026-12-10. **Done 2026-12-10: unit `SessionResultTest` 8, `SessionResultUiTest` 8 on the phone; looked at on the phone; not seen with a real camera session.**
- [x] T195 [US1] A patient can reopen the summary of any past session from History (expand a session, "View summary"; `progress/SessionHistoryScreen.kt`, `ProgressRoute.kt`) and from Profile > Activity (tap a session; `firebase/UserProfileScreen.kt`, `core/routes/ProfileSectionRoute.kt`); the Activity tab was missed at first and added when the owner could not find the summary there. **Done 2026-12-10: covered by `SessionResultUiTest` and `UserProfileScreenTest` (33, one new); `PainLogTest` still passes.**
- [x] T196 [US9] A linked physiotherapist can open the same summary from a recent session when the patient shares session history: recent-session rows carry `mode`, `durationSec` and `romDegrees` (`functions/summaries.js`, `data-model.md` Patient summary), and the patient page opens `SessionResultView` from a row (`therapist/PatientDetailScreen.kt`, `TherapistLink.kt` `SessionRow`); an older summary without them shows reps and says more detail appears after the next session (FR-102). **Done in code and tests 2026-12-10: functions suite +1 test, `SessionResultUiTest`, `LinkAssignTest` pass. The function change is NOT deployed, so the physiotherapist sees time, range of motion and the mode only after `summaryFromSession`, `summaryFromPainLog` and `summaryFromLink` are deployed and the patient's next session.**
- [x] T197 [US9] The summary of a camera session also shows its breakdown over time, as the old dance summary did (FR-023, FR-102): while a session runs the engine groups the counted reps into at most 10 segments (about two or more reps each, pauses left out) and logs the cues shown (text up to 60 characters, repeats within 5 seconds dropped, at most 20); the segments appear as a donut with a legend, a Timeline breakdown bar with cue ticks and rows (good from 80% of reps with good form, OK from 50%, else needs work), a form line and a cue list (`exercise/SessionTimeline.kt`, `SessionTimelineView.kt`, shown by `SessionResultView`); stored as `segments`/`cues` on the session (data-model.md Exercise session; Room version 9 with `MIGRATION_8_9`; `firestore.rules` `validSession` allows up to 12 segments and 20 cues) and passed to the physiotherapist's recent-session rows under session history only (`functions/summaries.js`). Timer and logged sessions and older sessions show no breakdown. Verified: unit tests, rules tests, functions tests, on-device migration and UI tests (see progress.md).
- [x] T198 [US9] The patient profile no longer has a Pain tab (it keeps Liked, Activity and Therapist; `firebase/UserProfileScreen.kt`, `ProfileViewModel` no longer loads pain entries); pain stays in Progress and in each session. A camera session's summary shows when pain was logged: `TimelineBuilder.painMarks` turns each in-session pain entry's rep number into a time inside its segment, shown as markers on the timeline bar and a "Pain logged" list (time, level, rep). Only on the patient's own phone: the physiotherapist's summary carries no pain entries. Supersedes the Pain tab named in T166 and T168. Verified: unit tests, `SessionResultUiTest` 12, `UserProfileScreenTest` 33.
- [x] T199 [US9] The physiotherapist sees where pain was logged on a camera session's timeline when the patient shares both session history and pain trend (FR-102): `functions/summaries.js` adds `pain` [{atRep, level}] (<=20, valid entries only) to a camera session's recent-session row only under both categories, never with session history alone; `SessionRow.pain` is read in `TherapistLink.kt` and placed by `TimelineBuilder.painMarks` in `PatientDetailScreen.kt`. Verified: functions tests, unit tests, `SessionResultUiTest`.
- [x] T200 [US9] The physiotherapist's patient page is simplified (owner request 2026-12-10): the patient is shown by name without an "@"; the "What the patient shares" section is gone (a note says when nothing is shared); adherence is a progress bar with the days and streak; pain trend and form quality are line graphs (`therapist/TrendChart.kt`); recent sessions read "date, time: exercise name" (the time is the patient's own, a new `time` field on each row built by `functions/summaries.js`). Verified: functions tests, `LinkAssignTest` 7, `SessionResultUiTest` 13, `CopilotUiTest` 14, rendered on the phone.
- [x] T201 [US7] The patient's Progress screen no longer has the "Log pain" and "History" buttons (owner request 2026-12-10): pain is logged with the in-session pain button, and a past session's summary is opened from Profile > Activity (`progress/ProgressScreen.kt`, `ProgressRoute.kt`). `PainLogSheet`, `SessionHistoryScreen` and `ProgressViewModel.logPain` stay in the code, unused by the app. Supersedes the standalone pain logging in FR-040. Verified: unit suite, `PainLogTest` 7, `SessionResultUiTest` 13, `UserProfileScreenTest` 33.
- [x] T202 [US7] Delete moved from History to Profile > Activity (FR-042, owner request 2026-12-10): a patient opens a session's summary from Activity and uses "Delete this session", confirmed in a dialog, which removes it from the phone and the account (`firebase/UserProfileScreen.kt`, `ProfileViewModel.deleteSession`, `core/routes/ProfileSectionRoute.kt`); a failed delete removes nothing and says so. The History screen (`SessionHistoryScreen`), `PainLogSheet`, and the Progress view model's delete and log-pain functions are removed. Verified: unit suite (`ProfileViewModelTest`), `UserProfileScreenTest` 34, `PainLogTest` 3, `SessionResultUiTest` 12.
- [x] T203 [US8] The patient profile's Liked tab shows liked exercises as the same video-tile grid the physiotherapist's profile uses (three to a row, tap for the full-screen video preview, no edit or delete), instead of text rows (owner request 2026-12-10): `firebase/UserProfileScreen.kt` uses `exerciseGrid`; `ProfileViewModel` now looks up the demo video address of liked exercises as well as a physiotherapist's own. Verified: unit suite (`ProfileViewModelTest`), `UserProfileScreenTest` 35.
