# PhysioLens Constitution

PhysioLens (formerly Chorevo) is being revamped from a dance-learning app into a self-guided physiotherapy exercise app for
people recovering from injury or surgery. This constitution governs every specification, plan, task and
change in this repository. It applies together with `AGENTS.md` and the policies in `.agent/policies/`.

## Core Principles

### I. Patient Safety First (NON-NEGOTIABLE)
The app itself MUST NOT diagnose, prescribe or claim to replace a clinician. Programs and
exercises come from verified physiotherapists, and anything assigned to a patient MUST show the
assigning therapist. Every exercise flow MUST show a
clear "not medical advice" notice before first use, and the app MUST tell users to stop and seek
professional help when pain, dizziness or other warning signs are reported. Exercise content MUST carry
a source or reviewer attribution. Automated feedback (pose scoring, rep counting) MUST be worded as
guidance on form, never as a clinical assessment. Rationale: users are vulnerable and may injure
themselves by following wrong guidance.

### II. Privacy and Health-Data Protection (NON-NEGOTIABLE)
Health, pain, recovery and camera data are sensitive. Data MUST be private by default and collected
only when a requirement needs it. Camera frames MUST be processed on device and MUST NOT be uploaded or
stored unless a spec explicitly requires it and the user consents. Users MUST be able to export and
delete all their data (account deletion MUST remove it server-side). No health data may appear in logs,
analytics events or crash reports. Sharing health data with anyone (for example a linked therapist) MUST be an
explicit, revocable patient action limited to the categories the patient chose. Social features MUST
show only a username and MUST NOT expose health data. Leaderboards MUST rank consistency only.

### III. Security by Rules, Not by Client Trust
Anyone can call Firebase directly with the public config, so protection MUST live in `firestore.rules`,
`storage.rules`, Cloud Functions and App Check. Every new collection or file path MUST ship with rules
(deny by default, owner-only for personal data) and rules tests under `rules-tests/`. Server-derived
values (progress, streaks, adherence) MUST be computed by Cloud Functions, not trusted from the client.
Secrets, keystores and tokens MUST NOT be committed; follow `specs/001-physio-self-guided-rehab/SECURITY.md`.

### IV. Preserve Working Behavior and Infrastructure
This is a revamp, not a blank slate. Reusable infrastructure (auth, Firebase setup, camera and
MediaPipe pose pipeline, Room offline sync, WorkManager, reminders, theming, CI) MUST be reused unless a
spec justifies replacing it. Existing dance features MUST be listed in the spec as kept, adapted or removed, with data
migration or deletion handled. Social features (usernames, likes, comments, groups, leaderboards)
may be kept only when reframed for exercise and compliant with principle II. Unchanged requirements MUST keep
their stable identifiers.

### V. Specification-Driven, Test-Verified Delivery
Work follows constitution, specify, clarify, plan, tasks, analyze, implement. Each requirement MUST have
measurable acceptance criteria. A task is checked off only after its required build, unit, instrumented
or rules tests actually pass; unexecuted checks MUST NOT be reported as passed. Bug fixes MUST include a
regression test. Specifications MUST NOT be weakened to match broken code.

### VI. Maintainable Android Architecture
Follow `coding_guidelines.md`: Kotlin, Jetpack Compose with Material 3, Hilt, coroutines and
`StateFlow`, repositories as the only external data access, one feature package per capability, no
business logic in composables. Camera, player and MediaPipe resources MUST be released on lifecycle end.
Long work MUST NOT run on the main thread. Dependencies MUST be justified and kept minimal.

### VII. Accessible, Low-Friction Experience
Users may be in pain, elderly or have limited mobility. Screens MUST support large text, TalkBack
labels, touch targets of at least 48dp, sufficient contrast in light and dark themes, and
one-handed use during exercises. Exercise screens MUST work with clear audio or visual cues so the user
need not look at the phone. Loading, empty, error and offline states MUST be explicit.

## Technical Constraints

- Platform: Android only (min SDK 26), single `:app` module, Kotlin, Jetpack Compose. iOS is out of
  scope; the `iosApp/` and `shared/` folders MUST NOT receive new work.
- Backend: Firebase Authentication, Firestore, Storage, App Check and Cloud Functions only.
- Roles: patient and physiotherapist. Role-based access MUST be enforced in rules and Functions, and
  physiotherapists MUST be verified before publishing publicly or assigning programs.
- On-device ML: MediaPipe Tasks Vision (pose) via CameraX; inference MUST run locally and degrade
  gracefully on low-end devices.
- Offline: exercise sessions MUST be saved locally first (Room) and synced later with retry.
- Performance: exercise camera screens MUST remain responsive; targets are set per feature in its spec.
- Privacy and legal: account deletion, data export and a published privacy policy are required before
  any public release. Medical-device or regulatory claims are forbidden unless a spec adds them.

## Development Workflow and Quality Gates

- Resolve the active feature in `.specify/feature.json` before running any Spec Kit skill.
- Every change passes: build, lint, unit tests, and Firebase rules tests where rules change.
- Changes touching health data, permissions, rules or Cloud Functions require a security review against
  principles II and III before completion.
- Update existing living specs, plans and tasks in place; create a new feature folder only for a
  logically distinct capability.
- Do not commit, push, deploy or rewrite history without explicit authorization.

## Governance

This constitution supersedes other practices. Amendments require a written change, rationale and a
review of affected specs, plans and tasks. Versioning is semantic: MAJOR for removed or redefined
principles, MINOR for new principles or materially expanded guidance, PATCH for clarifications. Every
plan MUST include a constitution check, and reviews MUST verify compliance with principles I to VII.
Complexity that violates a principle MUST be justified in the plan's complexity table. Runtime guidance
lives in `AGENTS.md`, `.agent/policies/`, `coding_guidelines.md` and `specs/001-physio-self-guided-rehab/SECURITY.md`.

**Version**: 1.1.1 | **Ratified**: 2026-12-07 | **Last Amended**: 2026-12-07
