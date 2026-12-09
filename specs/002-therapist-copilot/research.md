# Research: Therapist AI Copilot

**Feature**: `002-therapist-copilot` | **Date**: 2026-12-09 | **Spec**: [spec.md](spec.md)

Each item: decision, rationale, alternatives considered. Facts about Google Cloud were checked on 2026-12-09 against Google's documentation (links at the end).

## C1. Model

- **Decision**: `gemini-3.8-flash`, set through a Functions parameter (`COPILOT_MODEL`) so it can be changed without a code change.
- **Rationale**: It is on Google's list of generally available Gemini models on Vertex AI (released 2 September 2026, retirement "September 2, 2027 or later"). The drafts are short, structured text, which suits a Flash model's speed and cost (spec SC-002, 15 s). The `gemini-2.5-flash` used in Google's quickstart samples retires on 20 October 2026, so it is not an option.
- **Alternatives**: `gemini-3.5-flash` (GA, retirement May 2027 or later) as a fallback value for the parameter; a Pro model (slower and dearer than these short drafts need); preview models such as `gemini-3-flash-preview` (no stability promise, rejected for health-adjacent text).

## C2. Endpoint location (data residency)

- **Decision**: The `us` multi-region endpoint by default, set through a Functions parameter (`COPILOT_LOCATION`). Not the `global` endpoint.
- **Rationale**: Google states that the global endpoint "doesn't support data residency requirements". The app's Functions already run in `us-central1`, so `us` keeps the AI processing in the same jurisdiction as the rest of the backend. Google's location table lists the 3.x Flash models for the `us` multi-region. Multi-region endpoints use the `aiplatform.us.rep.googleapis.com` host; the SDK client must be set up for it (task to verify on the first emulator-free run).
- **Alternatives**: `global` (better availability, no residency; rejected for patient-derived data); a single region such as `us-central1` or `asia-southeast1` (Singapore). Google's table could not confirm 3.8 Flash in `asia-southeast1` from the docs read; moving there is a parameter change once confirmed, and the owner may prefer it because the team is in Singapore.

## C3. SDK and where the call runs

- **Decision**: Call Gemini from two new callable Cloud Functions with Google's Gen AI SDK for Node (`@google/genai`, current version 3.8.0, needs Node 22 or later, which the functions already use), with `vertexai: true` and the project's service account (no API key).
- **Rationale**: Constitution principle III and spec FR-030: no credential in the app. Using Vertex AI through the project's own service account means no secret to store at all; IAM grants `roles/aiplatform.user` to the functions' service account. The older `@google-cloud/vertexai` package is superseded by the Gen AI SDK in Google's current quickstarts.
- **Alternatives**: Firebase AI Logic client SDK from the app (puts the call on the device, prompts could be altered by the client, and progress notes would need the patient data on the therapist's phone first; rejected by FR-030 and FR-022); an API-key Gemini Developer API (key to manage, data terms differ from Vertex; rejected).

## C4. Data use and retention

- **Decision**: Rely on Vertex AI's training restriction, and before the feature is enabled, (1) turn off project-level data caching and (2) record whether the project is in scope of prompt logging for abuse monitoring and, if so, request the exception. Never use Grounding with Google Search or Maps, the Live API or stored sessions.
- **Rationale**: Spec FR-031 says requests must not be used for training or kept beyond processing. Google's terms say it will not use customer data to train or fine-tune models without permission, for all managed Vertex models. Google also says Gemini inputs are cached for up to 24 hours by default, and that zero data retention needs caching turned off; grounding with Google Search stores prompts and cannot be turned off. These are project settings, so they are operations tasks with a check in the quickstart.
- **Alternatives**: Accept the default 24-hour cache (conflicts with FR-031 "not kept beyond processing"); rejected.

## C5. Structured output and the safety check

- **Decision**: Ask the model for JSON with a fixed response schema (exercise: `purpose`, `instructions[]`, `commonMistakes[]`, `precautions[]`; note: `summary`, `sections[]`, `pointsToDiscuss[]`), low temperature, and a system instruction listing what it must not write. Then run a deterministic server-side check before anything is returned (FR-032): length and count limits from spec 001's data model; a deny-list for diagnosis wording, medicine names and dose units, promises of results, and instructions addressed to the patient; and, for exercise precautions, the app's standard stop-if-pain sentence is appended if the model left it out (FR-014). A section that fails is returned empty with a flag.
- **Rationale**: Schema-constrained output makes the result parseable and bounded. A deterministic check is testable without the model (constitution V), so the safety rules do not depend on the model behaving. Appending the fixed precaution is safer than rejecting the whole draft.
- **Alternatives**: A second model call to judge safety (slower, non-deterministic, not testable offline); free-text output parsed afterwards (fragile).

## C6. Progress-note figures (FR-022, FR-023)

- **Decision**: Build the note only from the existing `patientSummaries/{linkId}` document, which already holds only the shared categories for the last 30 days. The function reads it, removes `exerciseId`s, and sends the figures with no username, uid, link id or names. The spec was narrowed from a chosen 1–90 day period to these 30 days (spec FR-020 amendment).
- **Rationale**: This is exactly what the therapist can see, so the figures match by construction. It needs no new reads of the patient's sessions or pain logs, and the existing rules and Functions already keep it consent-limited. Adherence is stored only as a 30-day total, so other periods would need new aggregation that the therapist could not check.
- **Alternatives**: Recompute summaries for any period from raw sessions (new data paths, figures the therapist cannot see; rejected).

## C7. Patient AI permission

- **Decision**: A new boolean `aiNotesAllowed` on `therapistLinks/{linkId}`, default `false`; set by the `acceptTherapistLink` callable (`links.js` `acceptInvite`) from the patient's choices and changeable by the patient later, through the existing patient-update rule extended with this one key. A link without the field counts as `false`.
- **Rationale**: The link already holds the patient's sharing choices and alert opt-in, and its update rule already limits who changes what. Constitution II and spec FR-026.
- **Alternatives**: A separate consent document (extra reads and rules for no gain).

## C8. Daily limit and usage records

- **Decision**: One Function-only document per physiotherapist per UTC day, `copilotUsage/{uid}_{yyyymmdd}`, holding counts by kind and outcome codes only, incremented in a transaction before the model is called; 50 a day. A scheduled clean-up removes documents older than 30 days; `deleteUserData` removes the user's.
- **Rationale**: FR-034 (server-enforced limit), FR-033 (no text), FR-038 (deletion). A transaction stops two parallel calls from passing the limit.
- **Alternatives**: Cloud Logging metrics (cannot enforce a limit); counting in the app (not trustworthy, constitution III).

## C9. AI marker on exercises and the publish gate

- **Decision**: Two new optional exercise fields, `aiAssisted` (bool) and `aiReviewedAt` (ms). `firestore.rules` `validExercise` accepts them, and a published exercise with `aiAssisted == true` must have `aiReviewedAt` set by its author. The app sets `aiReviewedAt` when the therapist ticks "I have reviewed the AI-drafted text", and the exercise screen shows the attribution line (FR-015).
- **Rationale**: Constitution III: the publish gate (FR-013) must hold even for a client that skips the app's own check. The author is already the reviewer (FR-013 of spec 001), so no new reviewer field is needed.
- **Alternatives**: A gate in the app only (bypassable); rejected.

## C10. Personal details in exercise notes (FR-016)

- **Decision**: The app warns before sending when the notes match an email address, a phone number, or a date in a day/month/year form; the server refuses the request if it finds an email or phone number.
- **Rationale**: Exercise drafting must stay free of patient data. Names cannot be detected reliably, so the warning text tells therapists not to include them.
- **Alternatives**: Name detection with a model (unreliable, and would itself send the text out).

## Sources

- Vertex AI model versions (latest available models, retirement dates): https://docs.cloud.google.com/vertex-ai/generative-ai/docs/learn/model-versions
- Deployments and endpoints (global, multi-region, regional; data residency): https://docs.cloud.google.com/gemini-enterprise-agent-platform/resources/locations
- Vertex AI and zero data retention (training restriction, data caching, grounding): https://docs.cloud.google.com/vertex-ai/generative-ai/docs/data-governance
- Gen AI SDK for Node (`@google/genai`, `vertexai: true`): https://docs.cloud.google.com/vertex-ai/generative-ai/docs/start/quickstart
