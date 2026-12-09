# Draft: AI processing section of the PhysioLens privacy policy

**Status:** draft for legal review (spec 001 T147, spec 002 T037 and T040). Not yet approved or published. The repository has no privacy policy file yet. This section is meant to slot into it once that policy is written.

**Source of the facts below:** `specs/002-therapist-copilot/spec.md` (FR-010 to FR-038), `research.md` (C1 to C8) and the code as built on 2026-12-10. Points marked **[to confirm]** depend on project settings or contracts the owner still has to confirm (spec 002 T003).

---

## How PhysioLens uses AI

PhysioLens has an optional AI assistant for physiotherapists. It does two things:

1. **Exercise text drafts.** A physiotherapist writes short notes about an exercise. The assistant drafts the exercise's purpose, steps, common mistakes and precautions. These notes are about the exercise, not about a patient, and the app asks physiotherapists not to include patient details. The app refuses notes that contain an email address or a phone number.
2. **Progress-note drafts.** A physiotherapist can ask for a draft note about a linked patient's last 30 days. This is possible only if that patient has turned on **AI-assisted notes**.

The AI writes drafts only. A physiotherapist reads, edits and confirms every draft before anyone else sees it. An exercise with AI-drafted text cannot be published until the physiotherapist confirms they reviewed it. Patients then see "Drafted with AI assistance, reviewed by" and the physiotherapist's name and the date.

## Your choice as a patient

- AI-assisted notes are **off** unless you turn them on. You choose when you link with a physiotherapist, and you can change it at any time in your link settings.
- You can turn them on only while you share at least one category (adherence, pain trend, form quality or session history). If you stop sharing everything, AI-assisted notes turn off too.
- Turning them off takes effect for the next request. If a request is in progress when you turn them off or end the link, its draft is thrown away.

## What is sent, and what is not

For a progress note, the app sends only the totals and trends you already share with your physiotherapist, for the last 30 days. That means:
- days planned and completed, and your streak;
- the pain levels you recorded, with their dates;
- the share of repetitions with good form, by day;
- the repetitions per session.

Nothing else is sent. That excludes your name, username, email, account id, your free-text pain notes, your recovery details, any camera images or video, and which exercises you did.

For an exercise text draft, only the exercise's title, body area, goal and the physiotherapist's notes are sent.

## Who processes it

The drafts are produced by Google's Gemini model on **Google Cloud Vertex AI**, under the app's own Google Cloud agreement. The requests are handled in Google's **United States** multi-region, the same region as the rest of the app's server.

The app calls the AI only from its own server. No AI key or service account is in the app.

## How long it is kept

- **By PhysioLens:** the app does not store the notes you send or the drafts it receives. A progress note exists only on the physiotherapist's screen until they close it; they may copy or share it themselves. The server keeps only daily counts of requests and short outcome codes (for example "ok" or "time-out"), for at most 30 days, to enforce a limit of 50 requests per physiotherapist per day. Account deletion removes these counts.
- **By Google:** Google states that it does not use customer data to train its models without permission. Google may hold Gemini inputs in a cache for up to 24 hours unless caching is turned off; it is turned off for this project **[to confirm: spec 002 T003, step 5]**. Google may also keep prompts for abuse monitoring unless an exception is granted **[to confirm: spec 002 T003, step 6]**. The app does not use features that make Google store requests, such as grounding with Google Search or Maps.

## Safety checks on every draft

Before a draft reaches the physiotherapist, the server checks it. It removes any part that:
- contains a diagnosis, a medicine or a dose;
- promises results;
- contains text unrelated to the request;
- in a progress note, tells the patient what to do or suggests changing the program;
- in a progress note, contains a number that is not in the patient's shared figures.

The physiotherapist sees which parts were removed and writes those parts themselves.

---

## Notes for the legal reviewer

- Confirm the wording against the final privacy policy, Google Cloud's data processing terms and the Vertex AI data governance page: https://docs.cloud.google.com/vertex-ai/generative-ai/docs/data-governance
- Confirm the lawful basis for processing aggregated health-related figures under the laws that apply (for example Singapore's PDPA). The patient's switch is designed as explicit, withdrawable consent.
- Decide whether processing in the US needs extra wording for transfers out of the patient's country. Moving to a Singapore region would be a configuration change (`COPILOT_LOCATION`), once Google confirms the model is available there (spec 002 research C2).
- Spec 002 T040 also needs a physiotherapist's review of 20 exercise drafts and 20 progress notes before release.
