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
