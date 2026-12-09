# Progress log: Therapist AI Copilot

Evidence for `tasks.md`. Status words: passed, failed, blocked, not run. Agents never run anything against the live Firebase project or the real model; owner-only tasks (T003, T039, T040) are recorded here by the owner.

## 2026-12-09 - MVP build: Phases 1-3 (User Story 1)

### What was built
- **Server** (`functions/`):
  - `copilotModel.js`: the Gemini wrapper on Vertex AI through `@google/genai` (`vertexai: true`, service account, no key). It has the Functions parameters `COPILOT_MODEL` (default `gemini-3.8-flash`) and `COPILOT_LOCATION` (default `us`), JSON output with a schema, temperature 0.2, no grounding or tools, and a 14 s time-out mapped to `timeout`, `error` or `bad-output`.
  - `copilot.js`: the shared core:
    - Verified-therapist check, with reason `not-verified`.
    - The 50-a-day limit, counted in a transaction on `copilotUsage/{uid}_{yyyymmdd}`. These documents hold counts and outcome codes only.
    - Outcome recording, and the HttpsError mapping, with `{reason, resetsAt}` in the details.
    - The deterministic safety check.
    - `draftExerciseText`.
  - `index.js`:
    - The `draftExerciseText` callable (`us-central1`, App Check, 30 s).
    - A daily `copilotUsageCleanup` that removes usage documents older than 30 days.
    - `deleteUserData` now also removes the user's `copilotUsage`.
- **Rules** (`firestore.rules`):
  - `validExercise` accepts `aiAssisted` (bool) and `aiReviewedAt` (int, > 0, at most 5 minutes ahead of server time for the phone's clock).
  - A published exercise with `aiAssisted == true` needs `aiReviewedAt`.
  - New `match /copilotUsage/{usageId}` with `allow read, write: if false`.
- **App**:
  - `Exercise.aiAssisted` and `aiReviewedAt` in `ExerciseModels.kt`, plus `needsAiReview` and a publish problem. `ExerciseMapper` writes the fields only for AI-assisted exercises.
  - `CopilotRepository.kt`: request, response parsing, reasons and the contract's messages.
  - `CopilotBackend.kt`: the Firebase callable and its Hilt binding.
  - `CopilotDraft.kt`: insert or keep, the review state and the personal-details detector.
  - The editor view model's copilot state and actions.
  - In the wizard: a "Draft with AI" card on the Basics step, "AI draft – check before use" labels, the replace-or-keep dialog, and the review tick on the Review step.
  - The attribution line on the exercise screen.

### Decisions made while building (for review)
- **Patient-addressed wording** (T007): the "instructions addressed to the patient" deny-list applies to progress notes only. Exercise text is written for the person doing the exercise ("Bend your knees"), so applying it there would withhold every draft. FR-024, which forbids instructions to the patient, is a progress-note requirement.
- **Limits** (T007, T008): a section over a length or count limit is withheld, not cut, so no sentence is cut short. Blank items are dropped. The stop-if-pain line is added when missing, and replaces the 10th item if the list is full.
- **Deny-lists are deliberately strict.** For example, "medication", "diagnosed" and "tablets" withhold a section. A physiotherapist can still write such text themselves.
- **Reused claim check** (T006): `roles.js` has `requireTherapist`, not `requireVerifiedTherapist`. The copilot uses its own copy so the app receives the `not-verified` reason. An admin without the therapist claim is refused.
- **Usage clean-up boundary** (T009): a document is removed when its day is more than 30 days before today (UTC). The fake Firestore in `test/support/harness.js` gained the `<` query operator for this.
- **Publish gate in the app** (T022): exercises are published from My Content, not in the wizard. The gate is therefore in `Exercise.publishProblems()`, which My Content's publish and the repository's published-edit path already use. The Review step lists it under "Before publishing", and the rules refuse it too.
- **Personal details** (C10): an email or phone number in the notes blocks sending in the app and on the server. A day/month/year date shows a warning with a "send" choice.
- **Test-first:** the tests and the code were written in the same pass. The tests were not observed failing before the code existed.

### Verification
| Check | Where | Result |
|---|---|---|
| Functions suite `node --test` (T001, T004-T009, T012, T017) | agent workspace, device copy of `functions/` plus these changes, `@google/genai` 3.8.0 installed | **passed**: 428 tests, 401 pass, 0 fail, 27 skipped (before: 391 / 364 / 0 / 27). New: `copilot.test.js` 22, `copilotSafety.test.js` 15; `index.deleteUserData.test.js` extended |
| SDK host check | same | `new GoogleGenAI({vertexai: true, location: "us"})` uses `https://aiplatform.us.rep.googleapis.com/` |
| App pure logic: `CopilotDraftTest` 11, `CopilotRepositoryTest` 7 | agent workspace, Kotlin 2.0.21 compiler + JUnit 4 (pure files only) | **passed**: 18 tests, 0 failures |
| Rules `rules-tests` full suite incl. `copilot.test.js` 9 (T010, T013, T018) | owner's PC, 2026-12-09 | **passed**: 270 tests, 270 pass, 0 fail |
| `./gradlew :app:testDebugUnitTest` (T011, T014, T019-T021) | owner's PC, 2026-12-09 | **passed**: BUILD SUCCESSFUL, no failures; `CopilotDraftTest` 11, `CopilotRepositoryTest` 7, `CopilotEditorTest` 9, `EditorSessionTest` 3 |
| `CopilotUiTest`, `ExerciseDetailTest`, `GroupDetailScreenTest` (T015, T016, T022, T023) | owner's PC, phone CPH2293 Android 13 | **passed**: 58 tests, 0 failed |
| Functions suite on the owner's PC | owner's PC, 2026-12-09 | **passed**: 428 tests, 401 pass, 0 fail, 27 skipped |

All Phase 1-3 tasks except T003 (owner-only) are now checked. User Story 1 (the MVP) is complete in code and tests; it has not been tried with the real model (needs T003, then T039).

### Before any deploy
- T003 must be done first: the Vertex AI API enabled, the role granted, data caching off, and the abuse-monitoring scope checked.
- Until then, a deployed `draftExerciseText` would return "isn't available right now" (`model-error`).
- The deploy secret stays unset (spec 001 T132).

## 2026-12-09 - User Story 3: patient AI permission (T024-T030)

### What was built
- **Server** (`functions/links.js`): `acceptTherapistLink` takes `aiNotesAllowed` (boolean, default `false`) and stores it on every new link. It refuses `true` when nothing is shared, and refuses any value that is not a boolean.
- **Rules** (`firestore.rules`, therapistLinks):
  - The patient's update may change `aiNotesAllowed`. It must be a bool, and it may be `true` only while at least one category is shared (`aiChoiceOk`).
  - The therapist's branch is unchanged, so they still cannot touch the field.
  - An ended link still cannot change.
  - A link without the field counts as off.
- **App**:
  - `TherapistLink.aiNotesAllowed`, read by `LinkMapper`. The FR-027 wording lives in `AiNotesConsent`.
  - `LinkRepository.accept(..., aiNotesAllowed)` sends `true` only while something is shared. `setShared` writes `aiNotesAllowed: false` in the same write when the last category goes off. There is a new `setAiNotes`.
  - `PatientLinkViewModel` adds `aiChoice` and `setAiChoice` on accept, and `setAiNotes` on an active link, rolled back if saving fails.
  - `PatientLinkScreen` has an "AI-assisted notes" switch with its explanation, on the accept step and on each link card. While nothing is shared it is disabled, with "Turn on something to share first." It is wired in `LinkRoutes.kt`.
- **FR-038:** account deletion already removes the user's links in both roles, so the choice goes with them.

### Verification
| Check | Where | Result |
|---|---|---|
| Functions suite (T024, T027) | agent workspace | **passed**: 430 tests, 403 pass, 0 fail, 27 skipped; `links.test.js` 34 (+2) |
| Rules full suite incl. `copilot.test.js` +7 (T025, T028) | owner's PC, 2026-12-09 | **passed**: 277 tests, 277 pass, 0 fail |
| `./gradlew :app:testDebugUnitTest`, `LinkTest.kt` +8 (T029) | owner's PC, 2026-12-09 | **passed**: BUILD SUCCESSFUL, no failures; `LinkRepositoryTest` and `LinkViewModelsTest` all pass |
| `LinkAssignTest` +2 (T026, T030) | owner's PC, phone CPH2293 Android 13 | **passed**: 6 tests, 0 failed |
| Functions suite on the owner's PC | owner's PC, 2026-12-09 | **passed**: 430 tests, 403 pass, 0 fail, 27 skipped |

The existing `links.test.js` test that compares the whole new link now also expects `aiNotesAllowed: false`.

User Story 3 is complete: T024-T030 checked.

## 2026-12-09 - User Story 2: progress note (T031-T035)

### What was built
- **Server** (`functions/copilot.js`, `index.js`): `draftProgressNote` callable (`us-central1`, App Check, 30 s). Checks run in the contract's order:
  1. Verified therapist.
  2. A valid `linkId`.
  3. A fresh link read: active and the caller's (`no-link`), `aiNotesAllowed` (`ai-not-allowed`), something shared (`nothing-shared`).
  4. Summary data (`nothing-to-summarise`). Steps 1-4 are refused before any count.
  5. The daily limit, then the model.
  6. A second link read. If the link ended, AI was withdrawn or nothing is shared any more, the draft is dropped with `access-ended`. A category no longer shared is left out.
  7. The checks below.
- **Model input** (`buildNoteInput`, FR-022): only the shared categories' figures from `patientSummaries/{linkId}`, with exercise ids removed, plus `from`/`to` (the 30-day window) and `windowDays`. No uid, username, link id, notes or recovery context.
- **Figure check** (FR-023, `allowedNumbers` and `figuresMatch`): a part is withheld if any number in it is not one of the following:
  - a figure that was sent;
  - a good-rep rate as a whole percentage;
  - a part of a date that was sent;
  - the window length;
  - a list length;
  - 10 (the pain scale), when a pain trend is present.

  Averages, differences and invented numbers are therefore withheld.
- **Safety check** (FR-024): the deny-lists, including the note-only patient-instruction and program-change lists. The diagnosis pattern was widened so it no longer needs "this/it/that" before "suggests", "indicates" or "consistent with" (found by the T031 test "Pain of 6 suggests a tendinopathy"). Withheld parts are named `summary`, a category, or `pointsToDiscuss`.
- **App**:
  - `CopilotRepository.draftProgressNote` and `ProgressNoteDraft.asText()`.
  - `MyPatientsViewModel` gains `draftNote`, `editNote` and `closeNote`. The note lives only in state; closing the sheet, leaving the patient or opening another patient discards it.
  - `PatientDetailScreen`:
    - A "Progress note" card. It shows "Draft progress note" only when the patient allows AI; otherwise it says "This patient hasn't allowed AI-assisted notes."
    - The note sheet: the "AI draft – check before use" label, the categories and dates covered, an editable text, Copy, Share (system share sheet), and Close.
  - A second constructor keeps `MyPatientsViewModel(repo)` working in older tests.

### Verification
| Check | Where | Result |
|---|---|---|
| Functions suite (T031, T033) | agent workspace | **passed**: 445 tests, 418 pass, 0 fail, 27 skipped; `copilot.test.js` 37 (+15) |
| `CopilotRepositoryTest` (11, +4) | agent workspace, Kotlin compiler + JUnit (pure files) | **passed**: 11 tests, 0 failures |
| `./gradlew :app:testDebugUnitTest` incl. `LinkTest` +5 (T034) | owner's PC, 2026-12-10 | **passed**: BUILD SUCCESSFUL, no failures |
| `CopilotUiTest` +5 (T032, T035) with `LinkAssignTest` | owner's PC, phone CPH2293 Android 13 | **passed**: 20 tests (14 + 6), 0 failed |
| Functions and rules suites on the owner's PC | owner's PC, 2026-12-10 | **passed**: functions 445 / 418 pass / 0 fail / 27 skipped; rules 277 / 277 |

User Story 2 is complete: T031-T035 checked. All three user stories are built and tested with a fake model; none has been run against the real model yet (T003, then T039).

## 2026-12-10 - First run with the real model, on the owner's PC (towards T003 and T039)

### Google Cloud setup (T003, partly)
- **Step 2 done:** the Vertex AI API (`aiplatform.googleapis.com`, now listed as "Agent Platform API") is enabled on chorevo-dea05.
- **Step 1:** project number 432503115723.
- **Step 3 not done:** the tester (kangpuruix@gmail.com) is an Editor, not an Owner, and cannot grant roles. The project Owner must grant `roles/aiplatform.user` to `432503115723-compute@developer.gserviceaccount.com`; only a deployed function needs it.
- **Step 4 not needed:** the Editor role includes Vertex AI use.
- **Steps 5 and 6 not recorded yet.** The Owner should confirm caching is off and the abuse-monitoring exception was requested.
- The owner's PC has application-default credentials with quota project chorevo-dea05. A direct `generateContent` call to `gemini-3.8-flash` at the `us` multi-region host answered ("Hello there, friend.", `modelVersion: gemini-3.8-flash`).

### Live run with the app
- **Setup:** functions, Firestore, Auth and Storage on the local emulators (`--project chorevo-dea05`), so no data was read from or written to the live project. Only the model call went to Vertex AI. The app was a debug build on the phone through `adb reverse` (`-Pphysiolens.useEmulators=true -Pphysiolens.emulatorHost=localhost`). The test therapist was made admin and verified on the emulator with `functions/scripts/bootstrap-admin.js` and `scripts/admin/reviewTherapist.js`.
- **Exercise text draft:** worked. The notes "knee rehab, keep knees behind toes" returned a purpose ("This exercise is designed for knee rehabilitation.") shown with the "AI draft – check before use" label (owner's screenshot).
- **Progress note:** the owner reported the flow done after a patient linked. Timing, the figure match and the log lines are not recorded yet, so T039 stays open until they are.
- **Found:**
  1. The debug network config allowed plain HTTP only to `10.0.2.2` (the Android emulator), so a real phone through `adb reverse` failed with "cleartext HTTP traffic to localhost not permitted". `localhost` and `127.0.0.1` were added to `app/src/debug/res/xml/network_security_config.xml`; release builds are unaffected.
  2. My Patients showed an empty list after a patient linked, while the profile counted 1 patient, until the 15 s refresh. `LinkRoutes.kt` now refreshes immediately whenever the screen starts. This is new task T042, open until checked on the phone.
- `functions/scripts/copilot-smoke.js` (an owner-run real-model smoke test) appeared in the repository during this session. It was not written or reviewed in this log, and no test covers it.

## 2026-12-10 - T036 and T037
- **T036:** spec 001 is updated:
  - `contracts/firestore-access-matrix.md`: the exercise fields, the link's `aiNotesAllowed`, and a new `copilotUsage` row.
  - `contracts/cloud-functions.md`: `acceptTherapistLink` with `aiNotesAllowed`; the `draftExerciseText` and `draftProgressNote` callables; `copilotUsageCleanup`; `deleteUserData` also removing `copilotUsage`.
  - `data-model.md`: Exercise `aiAssisted` and `aiReviewedAt`; Link `aiNotesAllowed`.

  Each change points to spec 002.
- **T037:** `docs/privacy-ai-processing.md` drafts the policy section: what the AI does, the patient's switch, what is and is not sent, who processes it and where, retention by the app and by Google, and the safety checks. Points that depend on T003 steps 5 and 6 are marked [to confirm], and there are notes for the legal reviewer. Legal sign-off is T040.

## 2026-12-10 - T038 final verification and T042
| Suite | Where | Result |
|---|---|---|
| Functions `npm test` | owner's PC | **passed**: 445 tests, 418 pass, 0 fail, 27 skipped |
| Rules `npm test` | owner's PC | **passed**: 277 tests, 277 pass, 0 fail |
| `./gradlew :app:testDebugUnitTest` | owner's PC | **passed**: BUILD SUCCESSFUL, no failures |
| `CopilotUiTest` and `LinkAssignTest` | phone CPH2293, Android 13 | **passed**: 20 tests, 0 failed |

- **T042:** the owner reinstalled the debug build with the My Patients fix and reported the step done (newly linked patient visible). There is no automated UI test for the screen-start refresh. `MyPatientsViewModel.refresh` is covered by the existing unit tests.
- **Still open:**
  - T003: the Owner's steps 3, 5 and 6.
  - T039: the timing, figure-match and log answers for the live run.
  - T040: physiotherapist and legal review.
  - T041: pilot measurement.

## 2026-12-10 - Copilot functions deployed to the live project (owner request, towards T039)
- **Found:** a verified physiotherapist saw "The AI draft isn't available right now" because `draftExerciseText`, `draftProgressNote` and `copilotUsageCleanup` had never been deployed (a direct call returned 404; the already-deployed `submitTherapistVerification` returned 401).
- **Done:** `firebase deploy --only functions:draftExerciseText,functions:draftProgressNote,functions:copilotUsageCleanup --project chorevo-dea05` from `main`; all three created in us-central1 (Node.js 22, 2nd gen). The Vertex AI API was already enabled; the compute service account has Editor, and `roles/aiplatform.user` was not added because it was not needed for this call. The six stale spec 001 functions were not touched. The functions read the model settings from the git-ignored `functions/.env.chorevo-dea05` (`gemini-3.8-flash`, `us`).
- **Verified:** the endpoints now answer 401 instead of 404; on the owner's phone (verified physiotherapist, live project) "Draft with AI" with the notes "lie on back slide heel towards buttock to bend knee after surgery" returned a draft in Purpose, Steps, Common mistakes and Precautions with the "AI draft - check before use" label.
- **Not verified:** the progress-note draft (`draftProgressNote`) on the live project, the timing and log answers T039 asks for, and the owner steps T003 5 and 6 (caching off, abuse-monitoring exception). T039 stays open.
