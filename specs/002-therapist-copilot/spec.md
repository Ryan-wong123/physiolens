# Feature Specification: Therapist AI Copilot

**Feature Branch**: `002-therapist-copilot` (directory name; no branch was created by this command)

**Created**: 2026-12-09

**Status**: Draft

**Input**: User description: "Therapist AI copilot (LLM): help verified physiotherapists draft exercise text (description, steps, common mistakes, precautions) from a few notes, and draft a progress note for a linked patient from the data that patient has agreed to share. The physiotherapist reviews and approves everything; patients never receive AI output directly. AI provider: Gemini through the project's own Firebase/Google Cloud project, called only from the server."

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Draft exercise text from notes (Priority: P1)

A verified physiotherapist creating or editing an exercise types a few short notes (for example "mini squat, knee rehab, keep knees behind toes, stop if sharp pain") and asks the copilot for a draft. Within seconds the purpose, step-by-step instructions, common mistakes and precautions are filled in as an editable draft, clearly marked "AI draft – review before publishing". The physiotherapist edits the text, confirms they have reviewed it, and publishes as usual. The published exercise shows the physiotherapist as its author and notes that it was drafted with AI assistance.

**Why this priority**: Writing clear exercise text is the slowest part of authoring (spec 001, FR-091). This saves physiotherapists time on every exercise, involves no patient data, and is the safest place to introduce generative AI, so it is a viable product on its own.

**Independent Test**: A verified physiotherapist enters notes, requests a draft, edits it and publishes; a patient then sees the exercise with the physiotherapist's attribution and the AI-assistance note, and never sees unreviewed text.

**Acceptance Scenarios**:

1. **Given** a verified physiotherapist on the exercise editor with notes typed, **When** they request a draft, **Then** the purpose, steps, common mistakes and precautions fields are filled with editable text marked as an AI draft, and nothing is saved or published automatically.
2. **Given** fields that already contain the physiotherapist's own text, **When** they request a draft, **Then** the system asks before replacing any of that text and keeps it if they decline.
3. **Given** a draft that has not been confirmed as reviewed, **When** the physiotherapist tries to publish, **Then** publishing is blocked until they confirm they have reviewed the AI-drafted text.
4. **Given** a published exercise whose text was drafted with AI, **When** a patient opens it, **Then** it shows the physiotherapist as author and reviewer, with the review date and the note "Drafted with AI assistance, reviewed by the physiotherapist".
5. **Given** a physiotherapist who is not verified, **When** they open the exercise editor, **Then** the copilot is not offered and the editor works as before.

---

### User Story 2 - Draft a progress note for a linked patient (Priority: P2)

A physiotherapist viewing a linked patient asks the copilot for a progress note over the last 30 days, the same period the patient summary shows. The copilot drafts a short clinical-style note (summary, adherence, pain trend, form quality and points to discuss) using only the data categories that patient has agreed to share and has allowed to be used with AI. Every figure in the note matches the figures shown on the patient's summary. The physiotherapist edits the note and copies or shares it into their own records; the app does not keep it.

**Why this priority**: It saves physiotherapists time between appointments and makes shared data more useful, but it touches patient health data, so it depends on consent and comes after the content-only story.

**Independent Test**: With a linked patient who shares some categories and has allowed AI use, a physiotherapist requests a note and gets a draft whose figures match the patient summary, that mentions no unshared category, and that disappears when the screen is closed unless copied or shared.

**Acceptance Scenarios**:

1. **Given** a linked patient who shares adherence and pain trend and has allowed AI use, **When** the physiotherapist requests a note, **Then** the draft covers adherence and pain trend only, every figure matches the patient summary, and the draft is marked "AI draft – check before use".
2. **Given** a linked patient who has turned AI use off, **When** the physiotherapist opens that patient, **Then** the progress-note option is not available and the screen says the patient has not allowed AI-assisted notes.
3. **Given** a patient who ends the link or withdraws AI permission while a note is being drafted, **When** the draft would be returned, **Then** it is not shown and the physiotherapist sees that access has ended.
4. **Given** a patient with no shared data in the last 30 days, **When** the physiotherapist requests a note, **Then** no AI request is made and the screen says there is nothing to summarise yet.
5. **Given** a rising pain trend in the shared data, **When** the note is drafted, **Then** it lists the trend as a point to discuss and gives no diagnosis, treatment change or instruction for the patient.

---

### User Story 3 - Patient controls AI use of their shared data (Priority: P2)

When accepting a link with a physiotherapist, and later in the link settings, a patient chooses whether their physiotherapist may use the AI copilot on the categories they share. The default is off. The patient can turn it off at any time, which takes effect immediately.

**Why this priority**: Story 2 cannot be offered without it; constitution principle II requires sharing health data with anyone to be an explicit, revocable patient choice limited to chosen categories.

**Independent Test**: A patient accepts a link with AI use left off, the physiotherapist cannot draft a note; the patient turns AI use on, the physiotherapist can; the patient turns it off, the next request is refused.

**Acceptance Scenarios**:

1. **Given** a patient accepting a link, **When** they reach the sharing choices, **Then** they see a separate choice "Let my physiotherapist use AI to summarise what I share", off by default, with a one-sentence explanation of what is sent and to whom.
2. **Given** a patient who has turned AI use on, **When** they turn it off, **Then** any later note request for that patient is refused at once.
3. **Given** a patient who shares no categories, **When** they view the AI choice, **Then** it is shown as unavailable until they share at least one category.

---

### Edge Cases

- The AI service is slow, unavailable or over its limit: the physiotherapist sees a plain message, their notes and existing text are kept, and the editor and patient screens work without the copilot.
- The physiotherapist's notes are empty or too short: no request is made, and they are asked to add a few words.
- The draft contains something it must not (a diagnosis, a medicine or dose, a promise of results, removal of the stop-if-pain precaution, or text that is not about the exercise): the draft is not shown as usable; the affected section is left empty and flagged for the physiotherapist to write.
- The physiotherapist's notes contain a patient's name or other personal details: the system warns that notes for exercise drafting must not include patient information.
- A physiotherapist reaches the daily limit: further requests are refused until the next day, with the time the limit resets.
- The physiotherapist's verification is revoked, or the link ends, while a request is in progress: the result is discarded.
- Text written in another language: version 1 drafts in English only and says so.
- Large text and screen readers: AI-draft labels, review confirmations and error messages are readable and announced (spec 001, FR-080).

## Requirements *(mandatory)*

### Functional Requirements

**Access and scope**

- **FR-001**: The copilot MUST be available only to physiotherapists verified under spec 001 FR-090, and MUST NOT be offered to patients or unverified accounts.
- **FR-002**: The copilot MUST offer exactly two kinds of draft in this version: exercise text (purpose, instructions, common mistakes, precautions) and a patient progress note. It MUST NOT answer patients, change programs, assign anything or publish anything.
- **FR-003**: Every copilot request MUST be checked on the server at the time it is made (verification for both kinds; for progress notes also an active link, at least one shared category and the patient's AI permission), and a failed check MUST refuse the request without calling the AI service.

**Exercise text drafts (User Story 1)**

- **FR-010**: A physiotherapist MUST be able to request an exercise text draft from free-text notes of up to 1,000 characters plus the exercise's title, body area and goal.
- **FR-011**: The draft MUST fill only the purpose, instructions, common mistakes and precautions, within the same limits as manually written content (spec 001 data model: purpose up to 500 characters, at most 12 instructions, 8 common mistakes, 10 precautions).
- **FR-012**: The draft MUST NOT overwrite text the physiotherapist already wrote without asking first.
- **FR-013**: Drafted text MUST be marked as an AI draft in the editor until the physiotherapist confirms they have reviewed it; an exercise with unconfirmed AI-drafted text MUST NOT be publishable.
- **FR-014**: Every exercise precautions draft MUST keep the advice to stop and seek professional help if pain, dizziness or other warning signs occur (constitution principle I).
- **FR-015**: A published exercise whose text was drafted with AI MUST show the physiotherapist as author and reviewer with the review date (spec 001 FR-013) and the note "Drafted with AI assistance, reviewed by the physiotherapist".
- **FR-016**: Exercise text requests MUST NOT include any patient data. The system MUST warn the physiotherapist when their notes appear to contain personal details (a name, phone number, email or date of birth).

**Progress note drafts (User Stories 2 and 3)**

- **FR-020**: A physiotherapist MUST be able to request a progress note draft for a linked patient covering the last 30 days, the same period as the patient summary they can see (spec 001). *Amended 2026-12-09 during planning: was "a chosen period of 1 to 90 days"; the patient summary keeps adherence only as a 30-day total, so other periods could not match it (FR-023).*
- **FR-021**: The note MUST use only the categories the patient currently shares (spec 001 FR-102) and MUST mention no other category.
- **FR-022**: The data sent for a note MUST be limited to the aggregated figures for the shared categories (for example sessions planned and completed, average and trend of pain levels, form-quality scores). It MUST NOT include the patient's username, real name, email, account id, free-text pain notes, recovery context or any camera data.
- **FR-023**: Every figure in the note MUST match the figures the physiotherapist can see on the patient's summary; the note MUST list which categories and dates it covers.
- **FR-024**: The note MUST NOT contain a diagnosis, a medicine, a change to the program or an instruction addressed to the patient; it MAY list points for the physiotherapist to discuss.
- **FR-025**: The note MUST NOT be stored by the system. The physiotherapist MUST be able to edit it, copy it and share it to another app through an explicit action; it disappears when they leave the screen.
- **FR-026**: Patients MUST be able to allow or refuse AI use of their shared categories, separately from the categories themselves, when accepting a link and at any time in the link settings. The default MUST be allowed when the patient shares at least one category (amended 2026-12-10 at the owner's request, MVP; the patient sees the switch on and can turn it off). A change MUST take effect for the next request.
- **FR-027**: The AI permission choice MUST explain in plain language what is sent (aggregated figures of the shared categories, no name or notes), who processes it (an AI service operated under the app's own cloud agreement), and that the physiotherapist reviews the result.

**Safety, privacy and reliability (both kinds)**

- **FR-030**: All AI requests MUST go through the app's server; no AI service credential may be present in the app.
- **FR-031**: The AI service MUST be one operated under the app's own cloud agreement that does not use requests to train models and does not keep them beyond processing.
- **FR-032**: The system MUST check every draft before showing it and MUST withhold any section that contains a diagnosis, a medicine or dose, a promise of results, removal of the stop-if-pain precaution, or text unrelated to the request; withheld sections are shown empty and flagged.
- **FR-033**: Request inputs and drafts MUST NOT appear in logs, analytics events or crash reports (constitution principle II; spec 001 FR-062). Only counts, durations and outcome codes may be recorded.
- **FR-034**: Each physiotherapist MUST be limited to 50 copilot requests per day (all kinds together); the limit MUST be enforced on the server.
- **FR-035**: When a draft cannot be produced (service error, time-out, limit reached, withheld content), the physiotherapist MUST see a plain-language message and keep all text they typed.
- **FR-036**: Every AI-drafted text MUST be labelled as AI-generated wherever it appears before review.
- **FR-037**: All copilot screens and controls MUST meet spec 001 FR-080 (large text, screen-reader labels, 48dp touch targets).
- **FR-038**: Account deletion (spec 001 FR-061) MUST remove the user's copilot usage counts and the patient's AI permission choice.

### Key Entities *(include if feature involves data)*

- **Copilot request**: one draft request by a physiotherapist; its kind (exercise text or progress note), when it was made, how long it took and its outcome code. Holds no text. Used for the daily limit and service monitoring.
- **Exercise text draft**: the proposed purpose, instructions, common mistakes and precautions for one exercise, shown in the editor only; becomes part of the exercise when the physiotherapist saves it, with a marker that AI assisted and the review confirmation (who and when).
- **AI assistance marker** (on an exercise): whether its text was drafted with AI, and who reviewed it and when; shown to patients with the exercise's attribution.
- **Progress note draft**: a short note for one linked patient over the last 30 days, listing the categories and dates covered; exists only on the physiotherapist's screen and is never stored.
- **AI permission** (on a patient–therapist link): the patient's allow or refuse choice for AI use of their shared categories, default refuse, with when it was last changed.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: In a pilot, physiotherapists complete the text of a new exercise (purpose, instructions, common mistakes, precautions) at least 50% faster with the copilot than without it (median time, at least 5 physiotherapists, same exercises).
- **SC-002**: 95% of draft requests show a result or a clear error within 15 seconds.
- **SC-003**: No AI-drafted text reaches a patient without the physiotherapist's review confirmation, verified by tests of every publish path.
- **SC-004**: No progress-note request carries a patient identifier, free-text note, recovery context or unshared category, verified by tests of the data sent for every combination of shared categories.
- **SC-005**: In a review of 20 exercise drafts and 20 progress notes by at least 2 physiotherapists, at least 80% are rated "usable with minor edits" and none contains unsafe advice.
- **SC-006**: In the same review, 100% of figures in the progress notes match the patient summary.
- **SC-007**: Physiotherapists in the pilot rate the copilot at least 4 out of 5 for usefulness.

## Assumptions

- Builds on spec 001: verified physiotherapists (FR-090), exercise authoring (FR-091), linking and shared categories (FR-100 to FR-105), patient summaries and attribution (FR-013). Nothing in spec 001 changes except the link consent screen (FR-026) and the exercise attribution line (FR-015).
- The AI provider is Gemini, used through the project's own Firebase/Google Cloud project as the owner chose on 2026-12-09; the exact model and region are planning decisions, recorded in the plan.
- English only in version 1, matching the app.
- The daily limit of 50 requests per physiotherapist and the 15-second response target are defaults chosen for a first version and can be tuned after the pilot.
- Progress notes are not stored because the app is not a clinical record system; physiotherapists keep notes in their own records.
- The privacy policy and the health copy for this feature go through the same legal review as spec 001 (T147), and the physiotherapist review of drafts (SC-005) happens before release. Whether AI-assisted drafting changes the app's regulatory position is for that legal review to confirm.
- Patients never receive AI output directly; any future patient-facing AI is a separate feature.
