# Implementation Plan: Therapist AI Copilot

**Branch**: `002-therapist-copilot` | **Date**: 2026-12-09 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/002-therapist-copilot/spec.md`

## Summary

Verified physiotherapists get two AI drafts: exercise text from a few notes (P1), and a progress note for a linked patient from the figures that patient already shares and has allowed AI to use (P2). Patients control that permission, off by default (P2). Gemini (`gemini-3.8-flash`, `us` multi-region) on Vertex AI is called only from two new callable Cloud Functions using the project's own service account, so no credential reaches the app. The functions check claims, consent and a daily limit of 50, request schema-shaped JSON, and run a deterministic safety check before returning anything. Nothing is stored except per-day usage counts. Two optional fields (`exercises.aiAssisted` and `aiReviewedAt`; `therapistLinks.aiNotesAllowed`) and one Function-only collection (`copilotUsage`) are added, each with rules and tests. During planning the progress-note period was narrowed to the 30-day window of the existing patient summary, so its figures always match what the therapist sees (spec FR-020 amendment; research C6).

## Technical Context

**Language/Version**: Kotlin 2.3 (Android app, as spec 001) and JavaScript on Node.js 22 (Cloud Functions); Firestore rules v2.

**Primary Dependencies**: Existing: Jetpack Compose, Hilt, Firebase Auth, Firestore, Functions client and App Check (app); `firebase-functions` 7 and `firebase-admin` 14 (functions). New: `@google/genai` 3.x in `functions/` only (Gen AI SDK, `vertexai: true`). No new app dependency.

**Storage**: Firestore. Two optional fields on existing documents, plus `copilotUsage/{uid}_{yyyymmdd}` (counts only). No drafts or notes are stored.

**Testing**: `node --test` for functions (model replaced by an injected fake; no network); `@firebase/rules-unit-testing` on the emulator for rules; JUnit and Compose UI tests for the app, the same suites as spec 001.

**Target Platform**: Android, min SDK 26, target SDK 36 (as spec 001); Cloud Functions 2nd gen in `us-central1`; Vertex AI `us` multi-region endpoint.

**Project Type**: Mobile app plus serverless backend (existing project).

**Performance Goals**: 95% of drafts return a result or a clear error within 15 s (SC-002). Function time-out 30 s; model call time-out 14 s.

**Constraints**: No credential in the app (FR-030). No request text or draft in logs (FR-033; T160 message screen in `functions/logging.js`). No patient identifiers in note input (FR-022). Server-enforced limit of 50 a day (FR-034). Vertex AI data caching off (FR-031; research C4).

**Scale/Scope**: Pilot scale, tens of physiotherapists, at most 50 requests each a day. Two callables, three new screens or panels (editor draft panel, note sheet, patient AI switch), one attribution line.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle | How this plan complies | Result |
|---|---|---|
| I. Patient Safety First | Patients never receive AI output. Every draft is reviewed by the physiotherapist; Publish is blocked until they confirm the review, in the app and in the rules (FR-013, research C9). The stop-if-pain precaution is always kept (FR-014). Notes contain no diagnosis, medicine or instruction to the patient (FR-024), checked deterministically (research C5). Published exercises keep author and reviewer attribution, plus the AI-assistance line (FR-015). | Pass |
| II. Privacy and Health-Data Protection | Exercise drafting uses no patient data. Progress notes need a separate patient permission, default off and revocable (FR-026). Input is limited to aggregated figures already shared, with no identifiers (FR-022, research C6). No storage of drafts (FR-025), no logging of text (FR-033). The provider does not train on requests; caching is turned off (research C4). No camera data. | Pass |
| III. Security by Rules | Calls only through callables with App Check and the verified-therapist claim; consent re-read on every call and after the model returns. New fields and collection ship with rules and rules tests ([contracts/firestore-changes.md](contracts/firestore-changes.md)). Limit enforced in a server transaction. No secret anywhere (service-account IAM). | Pass |
| IV. Preserve Working Behavior | Reuses the exercise editor, link and patient-summary flows; documents without the new fields stay valid; no existing screen loses behavior. | Pass |
| V. Spec-Driven, Test-Verified | Spec, plan, tasks, then tests first for functions, rules and app. The safety check is deterministic so it is tested without the model. The spec change found here is recorded as an amendment. | Pass |
| VI. Maintainable Android Architecture | Copilot calls in a repository plus ViewModel state; no logic in composables; network work off the main thread. One new dependency, server side only, justified in research C3. | Pass |
| VII. Accessible, Low-Friction | New controls meet large text, TalkBack and 48dp (FR-037); plain-language errors; manual writing always available. | Pass |
| Technical constraints | Android only (no `iosApp/` or `shared/` work); roles enforced in rules and Functions; verified-only access. | Pass |

**Post-design re-check (after Phase 1)**: Pass. The design adds no unlisted data path. The only spec change (FR-020) narrows scope so that FR-023 can be met; no requirement or test was weakened.

## Project Structure

### Documentation (this feature)

```text
specs/002-therapist-copilot/
├── spec.md
├── plan.md              # This file
├── research.md          # Phase 0: C1–C10
├── data-model.md        # Phase 1
├── quickstart.md        # Phase 1: validation scenarios and release gate
├── contracts/
│   ├── copilot-functions.md   # draftExerciseText, draftProgressNote, outcome codes, messages
│   └── firestore-changes.md   # rules deltas and rules tests
├── checklists/
│   └── requirements.md
└── tasks.md             # Phase 2 (/speckit-tasks, not created here)
```

### Source Code (repository root)

```text
functions/
├── copilot.js                 # NEW: request checks, prompt building, safety check, figure check, usage limit
├── copilotModel.js            # NEW: thin @google/genai wrapper (injectable for tests)
├── index.js                   # + draftExerciseText, draftProgressNote callables; + copilotUsage clean-up schedule
├── links.js                   # acceptInvite: + aiNotesAllowed choice (default false)
├── account.js / index.js      # deleteUserData: + copilotUsage for the user
├── package.json               # + @google/genai
└── test/
    ├── copilot.test.js        # NEW
    └── links.test.js          # + aiNotesAllowed cases

firestore.rules                # validExercise + aiAssisted/aiReviewedAt; therapistLinks patient update + aiNotesAllowed; copilotUsage deny-all
rules-tests/
└── copilot.test.js            # NEW

app/src/main/java/com/example/physiolens/
├── therapist/
│   ├── CopilotRepository.kt        # NEW: callables, error mapping
│   ├── CopilotDraft.kt             # NEW: draft merge, personal-details detector, review state
│   ├── ExerciseAuthoringWizard.kt  # + notes field, "Draft with AI", AI-draft labels, review tick, publish gate
│   ├── TherapistViewModels.kt      # + copilot state for the editor
│   ├── PatientDetailScreen.kt      # + "Draft progress note" sheet (edit, copy, share)
│   ├── LinkViewModels.kt           # + note state; patient AI permission
│   ├── PatientLinkScreen.kt        # + AI permission switch on accept and in link settings
│   ├── LinkRepository.kt           # + aiNotesAllowed in accept and update
│   ├── ContentMappers.kt           # + aiAssisted, aiReviewedAt
│   └── ExerciseRepository.kt       # + the two fields on save
└── exercise/
    ├── ExerciseModels.kt           # + aiAssisted, aiReviewedAt
    └── ExerciseDetailScreen.kt     # + attribution line
app/src/test/…/therapist/CopilotDraftTest.kt              # NEW
app/src/androidTest/…/therapist/CopilotUiTest.kt          # NEW
```

**Structure Decision**: The existing single Android app plus `functions/` backend from spec 001. The copilot sits in the `therapist` package (it is a therapist tool), and its server logic in a new `functions/copilot.js` module wired in `index.js`, like the existing `links.js` and `moderation.js` modules.

## Complexity Tracking

No constitution violations to justify.
