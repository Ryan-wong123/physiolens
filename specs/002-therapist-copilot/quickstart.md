# Quickstart: Validate the Therapist AI Copilot

**Feature**: `002-therapist-copilot` | [spec.md](spec.md) · [contracts](contracts/) · [data-model.md](data-model.md)

## Prerequisites

- Spec 001's setup (`specs/001-physio-self-guided-rehab/quickstart.md`, sections 1–2): Android Studio, JDK 21, Node 22, `npm ci` in `functions` and `rules-tests`.
- For the live-model checks only (scenarios 7–8), done once by the owner in the Google Cloud project:
  1. Enable the Vertex AI API.
  2. Grant `roles/aiplatform.user` to the Cloud Functions runtime service account.
  3. Turn off Vertex AI data caching for the project and record the result in `progress.md` (research C4).
  4. Set the Functions parameters `COPILOT_MODEL` (default `gemini-3.8-flash`) and `COPILOT_LOCATION` (default `us`).
  5. For a local run against the real model: `gcloud auth application-default login` with the owner's account.

Scenarios 1–6 need no Google Cloud access: the model is replaced by a test double.

## Scenarios

| # | Check | How | Expected |
|---|---|---|---|
| 1 | Function checks and safety rules | `cd functions && npm test` | New `copilot*.test.js` cases pass: unverified caller refused; limit 50 enforced, the 51st refused with `resetsAt`; email or phone in notes refused; withheld sections for diagnosis, medicine/dose, promise wording; stop-if-pain line appended when missing; progress note refused without `aiNotesAllowed`, with nothing shared, on an ended link and when the link ends during the call; note input contains no uid, username, link id or `exerciseId` (SC-004); numbers not in the input are withheld (SC-006); no request text in any log line (T160 guard) |
| 2 | Rules | `cd rules-tests && npm test` | All tests in [contracts/firestore-changes.md](contracts/firestore-changes.md) pass, existing ones unchanged |
| 3 | App logic | `./gradlew :app:testDebugUnitTest` | Draft merge never overwrites the therapist's text without a choice; Publish disabled while AI text is unreviewed; personal-details detector; error messages per reason; AI toggle disabled with nothing shared |
| 4 | Exercise editor UI | `./gradlew :app:connectedDebugAndroidTest` (the copilot UI tests) | "Draft with AI" shown only to verified therapists; drafted fields carry the "AI draft" label; the review tick enables Publish; all controls readable at 200% font with TalkBack labels |
| 5 | Patient link UI | same | AI choice off by default on accepting a link; can be turned on with a category shared and off at any time; one-sentence explanation shown (FR-027) |
| 6 | Attribution | same | A published AI-assisted exercise shows "Drafted with AI assistance, reviewed by @… on …" to a patient |
| 7 | Live exercise draft (owner, real model, emulators for Auth/Firestore) | Verified therapist drafts "Mini squat" from short notes | Draft in under 15 s (SC-002); all four sections filled within limits; precautions include stop-if-pain; nothing appears in function logs except the outcome code |
| 8 | Live progress note (owner, real model) | Linked test patient sharing adherence and pain trend, AI allowed; therapist drafts a note | Only those two categories mentioned; every figure matches the patient summary screen; note gone after leaving the screen; turning AI off on the patient side makes the next request fail with "hasn't allowed" |

## Release gate

Before the feature is enabled for real users: the physiotherapist review of 20 exercise drafts and 20 notes (SC-005, SC-006), the legal review of the privacy policy text for AI processing (spec Assumptions; spec 001 T147), and the data-caching check from the prerequisites, each recorded in `progress.md`.
