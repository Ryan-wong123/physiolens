# Implementation Plan: Self-Guided Physiotherapy Revamp (PhysioLens)

**Branch**: `001-physio-self-guided-rehab` | **Date**: 2026-12-07 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `/specs/001-physio-self-guided-rehab/spec.md`

## Summary

Turn the Chorevo dance app into a physiotherapy app with two roles. Patients follow programs, do exercises with live rep counting and form cues, log pain, and track consistency. Verified physiotherapists author exercises and programs, link to patients who accept, assign programs, and see consent-scoped progress. Usernames, likes, comments, groups and an opt-in consistency leaderboard stay, reframed for exercise.

Approach: reuse the existing Android stack, MediaPipe pose pipeline, Room offline sync, reminders, groups and rules infrastructure. Add joint-angle based rep counting and form rules driven by a therapist-approved reference file. Make authorization depend on server-set custom claims and on link or access records, never on client fields. Give therapists consent-scoped summary documents instead of raw patient data. Retire dance data in phases. Decisions and alternatives are in [research.md](research.md).

## Technical Context

**Language/Version**: Kotlin 2.3 (Android), JavaScript on Node for Cloud Functions

**Primary Dependencies**: Jetpack Compose (BOM 2024.09), Hilt, Firebase BoM 33.7 (Auth, Firestore, Storage, App Check, Messaging), CameraX 1.5, MediaPipe Tasks Vision 0.10.26.1, Media3 1.11, Room 2.7.2, WorkManager, DataStore, Coil. No new libraries planned (research R16).

**Storage**: Firestore and Storage (cloud); Room and DataStore (device). See [data-model.md](data-model.md).

**Testing**: JUnit unit tests (`app/src/test`), instrumented and Compose UI tests (`app/src/androidTest`), jest for `functions/test`, Firestore and Storage emulator tests in `rules-tests/`, `scripts/a11y.py`. See [quickstart.md](quickstart.md).

**Target Platform**: Android, min SDK 26, compile and target SDK 36. iOS out of scope.

**Project Type**: Mobile app plus Firebase backend (single `:app` module, `functions/`, rules files).

**Performance Goals**: Rep counter updates within 1 s and form cues within 2 s of the event (SC-002, SC-003); camera screen stays responsive on a low-end device by reducing inference rate rather than freezing. Exact frame-rate targets are set in `tasks.md` after measuring the current pipeline on a baseline device.

**Constraints**: On-device camera processing only, no frame leaves the device; offline-first sessions and pain logs; deny-by-default rules; no health data in logs, analytics or push payloads; large text and TalkBack support; Spec Kit and constitution v1.1.0 rules apply.

**Scale/Scope**: Launch targets are small (hundreds of therapists and patients). Rules and functions are sized for tens of thousands of users without redesign. About 12 new or changed screens for patients and 5 for therapists.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-checked after Phase 1 design.*

| Principle | Status | How the plan satisfies it |
|---|---|---|
| I. Patient safety | Pass | Safety notice and readiness check gate exercises; consent enforced in rules (R12); pain stop flow; cues are guidance; assigned programs show the therapist |
| II. Privacy | Pass | On-device inference; owner-only health data; summary-only therapist access scoped by patient consent (R3); neutral push (R13); client-side export and extended delete (R14); social features show username only and never auto-include health data |
| III. Security by rules | Pass | Claims-based roles (R1, R2); access matrix with denial tests; server-computed consistency and summaries; verification documents private |
| IV. Preserve working behavior | Pass | Reuses auth, pose pipeline, Room sync, reminders, groups, usernames, rules patterns; each dance feature has a kept, adapted or removed decision (spec scope table, R15) |
| V. Spec-driven, test-verified | Pass | Quickstart maps every scenario to spec items; fixtures for rep counting; tasks will carry verification |
| VI. Maintainable architecture | Pass | New code in feature packages with model, repository, ViewModel, UI; pure Kotlin units for counting; no new dependencies |
| VII. Accessible | Pass | Audio cues, large text, 48 dp targets, one-handed use are part of tasks and quickstart checks |

**Post-design re-check**: Pass. One justified addition is recorded in Complexity Tracking. Open risks are listed below; none is a gate failure.

## Project Structure

### Documentation (this feature)

```text
specs/001-physio-self-guided-rehab/
├── plan.md
├── research.md
├── data-model.md
├── quickstart.md
├── contracts/
│   ├── firestore-access-matrix.md
│   ├── cloud-functions.md
│   └── exercise-reference-format.md
├── checklists/requirements.md
└── tasks.md              # created by /speckit-tasks
```

### Source Code (repository root)

```text
app/src/main/java/com/example/physiolens/
├── exercise/              # NEW: library, exercise detail, live session screen, RepCounter,
│                          #      FormRuleEvaluator, RangeOfMotionTracker, reference loader
├── program/               # NEW: program browse, enrollment, today's plan, schedule snapshot
├── progress/              # NEW: pain logs, trends, session history, summary export
│                          #      (replaces analytics UI, reuses its chart code)
├── safety/                # NEW: safety notice, readiness check, pain stop flow, consent
├── therapist/             # NEW: verification submission, my content, authoring with
│                          #      reference review, my patients, patient detail, assign program
├── community/             # KEPT, adapted: groups reframed, hidden and report support
├── leaderboard/           # KEPT, adapted: consistency only, joined by default, shown in Community
├── firebase/              # KEPT: auth, profile, usernames; role choice at sign-up
├── notification/          # KEPT: reminders follow enrollment schedule, neutral text
├── posedetection/         # KEPT: landmarkers, templates; single-person selection
├── core/                  # KEPT: navigation changes, database migration, share links;
│                          #      core/media/ holds video capture and compression (from videouploads/)
│                          # RETIRED and deleted (T134): danceactivity/, dancelibrarylist/, analytics/,
│                          #      weeklychallenge/, videouploads/ (the therapist demo upload and the
│                          #      reference worker live in therapist/), the dance leaderboard, avatar
└── ui/theme               # new brand colours, copy and icon through resources

app/src/test/              # unit tests for counting, rules evaluation, mappers, Room migration
app/src/androidTest/       # UI tests for onboarding, session, plan, therapist flows
functions/                 # new callables and triggers (contracts/cloud-functions.md)
functions/test/            # jest tests per function
firestore.rules  storage.rules  firestore.indexes.json
rules-tests/               # new suites: roles, links, summaries, exercises, moderation
scripts/                   # migration script for dance data (admin only)
```

**Structure Decision**: Keep the single Android module and existing package conventions from `coding_guidelines.md`. The Kotlin source package was renamed `com.example.chorevo` → `com.example.physiolens` (directories, package declarations, and the `Chorevo`/`ChorevoMessagingService`/`ChorevoTheme` classes) on 2026-12-07; the Gradle `applicationId` and the Firebase project's registered `google-services.json` package name stay `com.example.chorevo`, since changing those requires re-registering the app in the Firebase console and would break existing deep links and Google Sign-In. Add feature packages instead of renaming the application id. Retire dance packages after replacements pass their tests, so the app keeps building throughout.

## Planning decisions for the spec's open items

| Item | Decision | Detail |
|---|---|---|
| Therapist verification | Manual review by an admin through a callable, status mirrored to a custom claim | research R1 |
| Moderation | Report-based auto-hide plus blocked-word filter, admin review within 48 hours | research R10 |
| Therapist tooling | Android app only, role-based screens, no web dashboard | research R11 |

## Implementation Phases (inputs for `/speckit-tasks`)

1. **Foundation**: roles and claims, safety consent, rules and tests for new core collections, brand and navigation shell.
2. **Core patient loop**: exercise model and library, reference file loader, rep counter and form rules with fixtures, live session screen, session sync, pain logging.
3. **Programs and progress**: program browse and enrollment, today's plan, consistency function, progress screens, reminders tied to schedule.
4. **Therapist**: verification flow, authoring with reference generation and review, publish, invites and links, assignments, consent-scoped summaries, pain alerts.
5. **Community adaptation**: exercise likes and comments, groups reframing, report and hide flow, consistency-only leaderboard, share links.
6. **Migration and cleanup**: Room migration, dance data script, retire dance packages, functions and rules, update the remaining root docs (`README.md`, `DEPLOYMENT.md`, `coding_guidelines.md`) and this folder's `SECURITY.md` (moved here from the repository root on 2026-12-07). The old `prd.md`, `architecture.md`, `agent.md`, `tasks.md`, `testcase.md`, `briefs/chorevo.md` and `personas.json` were deleted on 2026-12-07; `specs/001-physio-self-guided-rehab/` is the single source of truth for requirements, design and tasks.
7. **Acceptance**: quickstart run, accessibility and privacy checks, pilot measures.

Phases 2 and 4 can run in parallel after phase 1 if rules and contracts are stable.

## Risks and Mitigations

| Risk | Impact | Mitigation |
|---|---|---|
| Rep counting or form cues are wrong for some exercises | Harm or loss of trust | Therapist approval of references; fixtures per rep style; conservative `warn` thresholds; timer-only fallback; clear "guidance only" wording |
| Generated references are poor | Therapist friction | Authoring screen with chart and rep preview; allow timer-only |
| Privilege escalation through client-written fields | Fake therapists or leaked data | Claims only (R1, R2); denial tests in the matrix |
| Therapist access leaks health data | Privacy breach | Summary-only access; per-category tests; revocation test (SC-015, SC-016) |
| Health details posted in groups | Privacy | Warning before posting; no auto-included data; report and hide; blocked-word filter |
| Cold-start content problem with full-body launch | Empty library | Seed content from reviewed physiotherapists before release (spec assumption); release gate |
| Data migration deletes something wanted | Loss | Phased script with archive first and dry run; keep read-only rules until verified |
| Low-end devices cannot run inference | Poor experience | Reduce inference rate; use lite model; measure on a baseline device |
| Legal or regulatory status of health claims | Compliance | Constitution forbids medical claims; get legal review of copy and privacy policy before public release |
| Verification workload for admins | Delays therapists | Small launch cohort; clear queue; later registry integration |

## Complexity Tracking

| Addition | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| `patientSummaries` maintained by functions | Gives therapists consent-scoped data with immediate revocation | Direct rules on raw data are harder to prove safe and cost more reads (R3) |
| Access records for private content | Efficient `exists()` check in rules | Arrays on documents hit size limits and leak ids (R4) |
| Custom claims plus verification record | Safe role authorization | A client-written role is bypassable (R1, R2) |
