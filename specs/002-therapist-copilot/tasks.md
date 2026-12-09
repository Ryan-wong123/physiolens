# Tasks: Therapist AI Copilot

**Input**: Design documents from `/specs/002-therapist-copilot/`

**Prerequisites**: plan.md, spec.md, research.md, data-model.md, contracts/, quickstart.md

**Tests**: Included. Constitution principle V requires tests for every requirement, and quickstart.md lists them. Within each story, write the tests first and see them fail before implementing.

**Organization**: Tasks are grouped by user story. User Story 3 (patient AI permission, P2) comes before User Story 2 (progress note, P2) because the note cannot be offered without it.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: Can run in parallel (different files, no dependencies on incomplete tasks)
- **[Story]**: US1, US2 or US3 from spec.md

## Path Conventions

- App: `APP/` = `app/src/main/java/com/example/physiolens/`; unit tests `app/src/test/java/com/example/physiolens/`; UI tests `app/src/androidTest/java/com/example/physiolens/`
- Backend: `functions/`, tests `functions/test/`
- Rules: `firestore.rules`, tests `rules-tests/`

---

## Phase 1: Setup (Shared Infrastructure)

**Purpose**: Dependency, configuration and cloud prerequisites

- [x] T001 Add `@google/genai` (3.x) to `functions/package.json` and `functions/package-lock.json` with `npm install`; confirm `npm test` still passes (research C3) **Done 2026-12-09: `@google/genai` ^3.8.0 in package.json and package-lock.json; functions suite passes in the agent workspace (progress.md). Run `npm ci` in `functions` on each PC.**
- [x] T002 [P] Define Functions parameters `COPILOT_MODEL` (default `gemini-3.8-flash`) and `COPILOT_LOCATION` (default `us`) with `defineString` in `functions/copilotModel.js` (research C1, C2) **Done 2026-12-09 (progress.md).**
- [ ] T003 [P] Owner-only, not run by an agent: enable the Vertex AI API, grant `roles/aiplatform.user` to the Functions runtime service account, turn off Vertex AI data caching, and check abuse-monitoring logging scope; record each result in `specs/002-therapist-copilot/progress.md` (research C4, quickstart Prerequisites)

---

## Phase 2: Foundational (Blocking Prerequisites)

**Purpose**: Model wrapper, usage limit, safety check and the shared app repository, used by every story

**⚠️ CRITICAL**: No user story work can begin until this phase is complete

- [x] T004 Write failing tests in `functions/test/copilot.test.js` for the shared core: unverified caller refused (`not-verified`); the daily limit counted in a transaction, so 50 pass and the 51st fails with `limit-reached` and `resetsAt`; usage documents hold counts and outcome codes only (`data-model.md` Copilot usage.count, Copilot usage.byKind, Copilot usage.outcomes, Copilot usage.day); a model time-out maps to `model-timeout` and bad JSON to `bad-model-output`; no request text appears in any logger call (contracts/copilot-functions.md) **Done 2026-12-09 (progress.md).**
- [x] T005 Implement `functions/copilotModel.js`: a thin `@google/genai` client (`vertexai: true`, project from the environment, `COPILOT_LOCATION`, the multi-region host for `us`/`eu`), `generateJson({system, prompt, schema, timeoutMs: 14000})`, temperature 0.2, no grounding or tools, and an injectable fake for tests (research C1–C3, C5) **Done 2026-12-09; no grounding or tools; the SDK picks the `aiplatform.us.rep.googleapis.com` host itself (progress.md).**
- [x] T006 Implement the shared core in `functions/copilot.js`: `requireVerifiedTherapist` reuse from `functions/roles.js`, `takeQuota(db, uid, kind, now)` transaction on `copilotUsage/{uid}_{yyyymmdd}` (limit 50), `recordOutcome`, outcome codes, and the `HttpsError` mapping from contracts/copilot-functions.md; make T004 pass **Done 2026-12-09 (progress.md).**
- [x] T007 Write failing tests in `functions/test/copilotSafety.test.js` for the deterministic safety check: diagnosis wording, medicine names and dose units, promises of results and instructions addressed to the patient are withheld per section; item and length limits enforced; text unrelated to the request withheld (research C5, spec FR-032) **Done 2026-12-09 (progress.md).**
- [x] T008 Implement the safety check `checkDraft` in `functions/copilot.js` (deny-lists, limits, `withheld` list); make T007 pass **Done 2026-12-09 (progress.md).**
- [x] T009 Add a daily scheduled clean-up of `copilotUsage` documents older than 30 days and add the user's `copilotUsage` documents to `deleteUserData` in `functions/index.js`, with tests in `functions/test/copilot.test.js` and `functions/test/index.deleteUserData.test.js` (`data-model.md` Copilot usage, spec FR-038) **Done 2026-12-09 (progress.md).**
- [x] T010 [P] Add the `copilotUsage/{id}` match with `allow read, write: if false` to `firestore.rules`, and a rules test that no client can read or write it in `rules-tests/copilot.test.js` (contracts/firestore-changes.md) **Done 2026-12-09 (progress.md).**
- [x] T011 [P] Create `APP/therapist/CopilotRepository.kt` (Hilt-injected `FirebaseFunctions` callables, a typed result per kind, and mapping each error reason to the messages in contracts/copilot-functions.md) with unit tests in `app/src/test/java/com/example/physiolens/therapist/CopilotRepositoryTest.kt` **Done 2026-12-09 (progress.md).**

**Checkpoint**: The shared copilot core is tested; user stories can start

---

## Phase 3: User Story 1 - Draft exercise text from notes (Priority: P1) 🎯 MVP

**Goal**: A verified physiotherapist drafts an exercise's purpose, instructions, common mistakes and precautions from notes, reviews them and publishes; patients see the attribution line.

**Independent Test**: A verified therapist drafts, edits, ticks reviewed and publishes; a patient sees the exercise with the AI-assistance line; publishing without the review tick is impossible in the app and in the rules.

### Tests for User Story 1 ⚠️

- [x] T012 [P] [US1] Failing function tests for `draftExerciseText` in `functions/test/copilot.test.js`: input limits (`data-model.md` Exercise text request and draft.title, .goal, .notes); email or phone in notes refused with `personal-details` and not counted; draft within the limits (`data-model.md` Exercise text request and draft.purpose, .instructions, .commonMistakes, .precautions); the stop-if-pain precaution appended when missing (`precautionAdded`, spec FR-014); only requested sections returned **Done 2026-12-09 (progress.md).**
- [x] T013 [P] [US1] Failing rules tests in `rules-tests/copilot.test.js`: an author saves a draft exercise with `aiAssisted: true` and no `aiReviewedAt`, cannot publish it, can publish once `aiReviewedAt` is set; a future `aiReviewedAt` refused; nobody else sets either field; existing exercise documents without the fields stay valid (`data-model.md` Exercise.aiAssisted, Exercise.aiReviewedAt) **Done 2026-12-09 (progress.md).**
- [x] T014 [P] [US1] Failing app unit tests in `app/src/test/java/com/example/physiolens/therapist/CopilotDraftTest.kt`: merging a draft never overwrites the therapist's text without a choice (FR-012); inserting a draft clears `aiReviewedAt` and sets `aiAssisted`; Publish disabled while AI text is unreviewed (FR-013); the personal-details detector flags emails, phone numbers and day/month/year dates (research C10) **Done 2026-12-09 (progress.md).**
- [x] T015 [P] [US1] Failing UI tests in `app/src/androidTest/java/com/example/physiolens/therapist/CopilotUiTest.kt`: "Draft with AI" shown only to verified therapists; drafted fields show the "AI draft" label; the review tick enables Publish; the error message per reason; readable at 200% font with TalkBack labels and 48dp targets (FR-036, FR-037) **Done 2026-12-09 (progress.md).**
- [x] T016 [P] [US1] Failing UI test in `app/src/androidTest/java/com/example/physiolens/exercise/ExerciseDetailTest.kt`: a published AI-assisted exercise shows "Drafted with AI assistance, reviewed by @… on …"; one without it shows no such line (FR-015) **Done 2026-12-09 (progress.md).**

### Implementation for User Story 1

- [x] T017 [US1] Implement `buildExercisePrompt` and the `draftExerciseText` logic in `functions/copilot.js` (system instruction, JSON schema, `checkDraft`, precaution append) and export the `draftExerciseText` callable (`us-central1`, `enforceAppCheck`, 30 s) in `functions/index.js`; make T012 pass **Done 2026-12-09 (progress.md).**
- [x] T018 [US1] Extend `validExercise` in `firestore.rules` with `aiAssisted` and `aiReviewedAt` and the publish condition (`data-model.md` Exercise.aiAssisted, Exercise.aiReviewedAt; contracts/firestore-changes.md); make T013 pass **Done 2026-12-09 (progress.md).**
- [x] T019 [P] [US1] Add `aiAssisted` and `aiReviewedAt` to `APP/exercise/ExerciseModels.kt`, `APP/therapist/ContentMappers.kt` and `APP/therapist/ExerciseRepository.kt` save and load (`data-model.md` Exercise.aiAssisted, Exercise.aiReviewedAt) **Done 2026-12-09 (progress.md).**
- [x] T020 [US1] Implement `APP/therapist/CopilotDraft.kt` (draft merge, review state machine from data-model.md, personal-details detector); make T014 pass **Done 2026-12-09 (progress.md).**
- [x] T021 [US1] Add copilot editor state and actions (request, insert sections, confirm review, error) to `APP/therapist/TherapistViewModels.kt` **Done 2026-12-09 (progress.md).**
- [x] T022 [US1] Add the notes field, "Draft with AI" button, AI-draft labels, replace-or-keep prompt, review tick and publish gate to `APP/therapist/ExerciseAuthoringWizard.kt`; make T015 pass **Done 2026-12-09 (progress.md).**
- [x] T023 [US1] Add the attribution line to `APP/exercise/ExerciseDetailScreen.kt`; make T016 pass **Done 2026-12-09 (progress.md).**

**Checkpoint**: User Story 1 is usable and testable on its own (MVP)

---

## Phase 4: User Story 3 - Patient controls AI use of their shared data (Priority: P2)

**Goal**: Patients choose, off by default, whether their physiotherapist may use AI on the categories they share, and can change it at any time.

**Independent Test**: Accept a link with AI off; turn it on with a category shared; turn it off; the switch is unavailable with nothing shared; the therapist cannot change it.

### Tests for User Story 3 ⚠️

- [x] T024 [P] [US3] Failing function tests in `functions/test/links.test.js`: `acceptTherapistLink` stores `aiNotesAllowed` from the patient's choices, default `false`, refused if not a boolean or if `true` with nothing shared (`data-model.md` Therapist link.aiNotesAllowed) **Done 2026-12-09 (progress.md).**
- [x] T025 [P] [US3] Failing rules tests in `rules-tests/copilot.test.js`: the patient turns `aiNotesAllowed` on with a shared category and off at any time; cannot turn it on with nothing shared; the therapist cannot change it; no change on an ended link; existing link tests unchanged (`data-model.md` Therapist link.aiNotesAllowed) **Done 2026-12-09 (progress.md).**
- [x] T026 [P] [US3] Failing UI tests in `app/src/androidTest/java/com/example/physiolens/therapist/LinkAssignTest.kt`: the AI choice is off by default on accepting a link, shows the FR-027 explanation, is disabled with nothing shared, and turning off every category turns it off too **Done 2026-12-09 (progress.md).**

### Implementation for User Story 3

- [x] T027 [US3] Extend `parseChoices` and `acceptInvite` in `functions/links.js` with `aiNotesAllowed`; make T024 pass **Done 2026-12-09 (progress.md).**
- [x] T028 [US3] Extend the patient branch of the `therapistLinks` update rule in `firestore.rules` with `aiNotesAllowed` (contracts/firestore-changes.md); make T025 pass **Done 2026-12-09 (progress.md).**
- [x] T029 [US3] Add `aiNotesAllowed` to the link model, accept call and update in `APP/therapist/TherapistLink.kt` and `APP/therapist/LinkRepository.kt`, and the state in `APP/therapist/LinkViewModels.kt` (`data-model.md` Therapist link.aiNotesAllowed) **Done 2026-12-09 (progress.md).**
- [x] T030 [US3] Add the AI switch with its one-sentence explanation to the accept step and the link settings in `APP/therapist/PatientLinkScreen.kt`; make T026 pass **Done 2026-12-09 (progress.md).**

**Checkpoint**: User Stories 1 and 3 work independently

---

## Phase 5: User Story 2 - Draft a progress note for a linked patient (Priority: P2)

**Goal**: A physiotherapist drafts a 30-day progress note from a linked patient's shared summary, only with the patient's AI permission; edits, copies or shares it; nothing is stored.

**Independent Test**: With a linked patient sharing some categories and AI allowed, the note covers only those categories, every figure matches the summary, the note is gone after leaving the screen, and the request fails once the patient withdraws AI permission.

### Tests for User Story 2 ⚠️

- [x] T031 [P] [US2] Failing function tests for `draftProgressNote` in `functions/test/copilot.test.js`: refused without a link (`no-link`), without AI permission (`ai-not-allowed`), with nothing shared (`nothing-shared`) and with an empty summary (`nothing-to-summarise`, not counted); the model input holds no uid, username, link id or `exerciseId` and only shared categories, for every combination of categories (SC-004; `data-model.md` Progress note); a link ended or AI withdrawn during the call returns `access-ended`; a section with a number not in the input is withheld (SC-006, FR-023); the response fields within their limits (`data-model.md` Progress note.summary, .sections, .pointsToDiscuss) **Done 2026-12-09 (progress.md).**
- [x] T032 [P] [US2] Failing UI tests in `app/src/androidTest/java/com/example/physiolens/therapist/CopilotUiTest.kt`: "Draft progress note" is shown only for a linked patient who allows AI, otherwise the "hasn't allowed" text; the note sheet shows the "AI draft – check before use" label, the categories and dates covered, edit, copy and share actions; leaving the sheet discards the note (FR-025) **Done 2026-12-10 (progress.md).**

### Implementation for User Story 2

- [x] T033 [US2] Implement `buildNoteInput` (from `patientSummaries/{linkId}`, shared categories only, identifiers and `exerciseId` removed), `buildNotePrompt`, the figure check and the `draftProgressNote` logic with the second link read in `functions/copilot.js`, and export the callable in `functions/index.js`; make T031 pass (research C6) **Done 2026-12-09 (progress.md).**
- [x] T034 [US2] Add the note request, result and error state to `APP/therapist/LinkViewModels.kt`, using `CopilotRepository` **Done 2026-12-10 (progress.md).**
- [x] T035 [US2] Add the "Draft progress note" button and the note sheet (editable text, copy, share through the system share sheet, discarded on close) to `APP/therapist/PatientDetailScreen.kt`; make T032 pass **Done 2026-12-10 (progress.md).**

**Checkpoint**: All three stories work independently

---

## Phase 6: Polish & Cross-Cutting Concerns

**Purpose**: Documentation, full verification and the release gate

- [x] T036 [P] Update spec 001's `contracts/firestore-access-matrix.md` and `contracts/cloud-functions.md` with the new fields, collection and callables, and its `data-model.md` Exercise and Therapist link entries, pointing to spec 002 **Done 2026-12-10: spec 001 access matrix, cloud-functions contract and data model updated (progress.md).**
- [x] T037 [P] Draft the AI-processing section of the privacy policy (what is sent, to whom, that physiotherapists review drafts, that patients can withdraw permission) in `docs/privacy-ai-processing.md` for spec 001's T147 legal review; the repository has no privacy policy file yet **Done 2026-12-10: draft in `docs/privacy-ai-processing.md`, waiting for legal review (T040).**
- [x] T038 Run all suites and record the counts in `specs/002-therapist-copilot/progress.md`: `cd functions && npm test`, `cd rules-tests && npm test`, `./gradlew :app:testDebugUnitTest`, and the copilot UI tests (quickstart scenarios 1–6) **Done 2026-12-10: functions 445/418 pass/0 fail/27 skipped, rules 277/277, app unit BUILD SUCCESSFUL, phone 20/20 (progress.md).**
- [ ] T039 Owner-only, real model: run quickstart scenarios 7 and 8 (live exercise draft and live progress note, response time under 15 s, function logs carry outcome codes only) and record them in `specs/002-therapist-copilot/progress.md` (SC-002)
- [ ] T040 Release gate: a physiotherapist review of 20 exercise drafts and 20 progress notes (SC-005, SC-006) and the legal sign-off of T037, recorded in `specs/002-therapist-copilot/progress.md`
- [ ] T041 Pilot measurement for SC-001 and SC-007 (time to write exercise text with and without the copilot; usefulness rating), added to spec 001's `pilot-plan.md` method
- [x] T042 Found in the live run: refresh the therapist's My Patients list as soon as the screen comes back into view, not only after 15 s, in `APP/therapist/LinkRoutes.kt`; verify on the phone that a newly linked patient appears straight away **Done 2026-12-10: reinstalled on the phone and reported working by the owner (progress.md).**
- [x] T043 Owner request 2026-12-10 (MVP): AI-assisted notes are on by default when the patient shares something: `functions/links.js` defaults `aiNotesAllowed` to true when a category is shared and false when none is, the patient's accept screen starts with the switch on (`LinkViewModels.kt`, `PatientLinkScreen.kt`), and the patient can still turn it off at any time. Existing links keep their stored value. Amends FR-026. Verified: `links.test.js`, `LinkTest.kt`, `LinkAssignTest` on the phone.

---

## Dependencies & Execution Order

### Phase Dependencies

- **Setup (Phase 1)**: none. T003 is owner-only and needed only for real-model runs (T039).
- **Foundational (Phase 2)**: after T001–T002; blocks every story.
- **User Story 1 (Phase 3)**: after Phase 2. No dependency on other stories.
- **User Story 3 (Phase 4)**: after Phase 2. No dependency on User Story 1.
- **User Story 2 (Phase 5)**: after Phase 2 and User Story 3 (it needs `aiNotesAllowed`).
- **Polish (Phase 6)**: after the stories it covers; T039 and T040 need T003.

### User Story Dependencies

- **US1 (P1)**: independent; the MVP.
- **US3 (P2)**: independent of US1.
- **US2 (P2)**: depends on US3.

### Within Each User Story

- Tests first, seen failing; then server and rules; then the app model, ViewModel and UI.
- Each story ends at its checkpoint with its own tests passing.

### Parallel Opportunities

- T002 and T003 in Setup; T010 and T011 in Foundational.
- In each story, all `[P]` test tasks together (different files).
- US1 and US3 can proceed in parallel after Phase 2, by different people.
- T036 and T037 in Polish.

---

## Parallel Example: User Story 1

```bash
# Tests for User Story 1, together (different files):
Task: "T012 Failing function tests for draftExerciseText in functions/test/copilot.test.js"
Task: "T013 Failing rules tests in rules-tests/copilot.test.js"
Task: "T014 Failing app unit tests in app/src/test/.../therapist/CopilotDraftTest.kt"
Task: "T015 Failing UI tests in app/src/androidTest/.../therapist/CopilotUiTest.kt"
Task: "T016 Failing UI test in app/src/androidTest/.../exercise/ExerciseDetailTest.kt"

# Then, in parallel where files differ:
Task: "T019 Add aiAssisted and aiReviewedAt to ExerciseModels.kt, ContentMappers.kt, ExerciseRepository.kt"
```

---

## Implementation Strategy

### MVP First (User Story 1 only)

1. Phase 1 (T001, T002) and Phase 2.
2. Phase 3: exercise text drafts.
3. Stop and validate with quickstart scenarios 1–4 and 6, using the fake model; then, once the owner has done T003, a real-model run (scenario 7).
4. Demo-ready: "AI drafts, the physiotherapist approves".

### Incremental Delivery

1. Setup and Foundational → the core is tested.
2. US1 → test → demo (MVP).
3. US3 → patient permission works with no AI call at all.
4. US2 → progress notes → test → demo.
5. Polish → full verification, documentation and the release gate.

---

## Notes

- `[P]` tasks touch different files and have no dependency on incomplete tasks.
- Check a task off only after its tests actually pass (constitution V); record counts in `specs/002-therapist-copilot/progress.md`.
- Owner-only tasks (T003, T039, T040) touch the real Google Cloud project or need outside reviewers; an agent never runs them.
- Nothing is deployed by these tasks. A deploy follows spec 001's rules (the deploy secret stays unset until spec 001 T132).
