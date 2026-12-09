# Contract: Copilot Cloud Functions

**Feature**: `002-therapist-copilot` | Shapes: [data-model.md](../data-model.md)

Both are HTTPS callables in `us-central1` with `enforceAppCheck: true`, a 30-second function time-out and a 14-second time-out on the model call. Neither stores request text or drafts, and neither logs them (FR-033): logs carry only the outcome code, the kind and the duration.

## Common checks, in this order

1. Signed in, with the verified-therapist claim (`roles.js` `requireVerifiedTherapist`) → else `permission-denied` / `not-verified`.
2. Input valid (types, lengths) → else `invalid-argument` / `invalid-input`.
3. Kind-specific checks (below).
4. Daily limit: transaction on `copilotUsage/{uid}_{day}`; at 50 → `resource-exhausted` / `limit-reached`, with `resetsAt` (next UTC midnight, ms).
5. Model call (`COPILOT_MODEL` at `COPILOT_LOCATION`, JSON response schema, temperature 0.2).
6. Safety check (research C5) → sections that fail are emptied and listed in `withheld`.
7. Usage outcome recorded; response returned.

## `draftExerciseText`

**Request**

```json
{ "title": "Mini squat", "bodyArea": "knee", "goal": "strength",
  "notes": "knee rehab, keep knees behind toes, stop if sharp pain",
  "sections": ["purpose", "instructions", "commonMistakes", "precautions"] }
```

**Kind-specific check**: `notes` must not contain an email address or phone number → `invalid-argument` / `personal-details`.

**Response**

```json
{ "purpose": "…", "instructions": ["…"], "commonMistakes": ["…"], "precautions": ["…"],
  "withheld": [], "precautionAdded": false, "model": "gemini-3.8-flash" }
```

## `draftProgressNote`

**Request**: `{ "linkId": "…" }`

**Kind-specific checks**, each a fresh server read:

| Check | Error code / reason |
|---|---|
| `therapistLinks/{linkId}` exists, `status == 'active'`, `therapistUid == caller` | `permission-denied` / `no-link` |
| `aiNotesAllowed == true` | `failed-precondition` / `ai-not-allowed` |
| At least one shared category | `failed-precondition` / `nothing-shared` |
| `patientSummaries/{linkId}` has data for a shared category | `failed-precondition` / `nothing-to-summarise` (no model call, not counted) |

After the model call, the link is read again; if it ended or AI permission was withdrawn meanwhile, the draft is dropped and `permission-denied` / `access-ended` is returned (spec User Story 2, scenario 3).

**Response**

```json
{ "summary": "…", "sections": [{ "category": "adherence", "text": "…" }],
  "pointsToDiscuss": ["…"], "coveredCategories": ["adherence", "painTrend"],
  "from": "2026-11-10", "to": "2026-12-09", "withheld": [], "model": "gemini-3.8-flash" }
```

**Figure check** (FR-023): before returning, every number in the note's text is compared with the figures sent; a section whose numbers are not among them is withheld.

## Outcome codes (usage records and logs)

`ok`, `ok-withheld` (returned with at least one section withheld), `limit-reached`, `model-timeout`, `model-error`, `bad-model-output` (not valid JSON for the schema), `access-ended`.

## App error messages

| Reason | Message to the physiotherapist |
|---|---|
| `limit-reached` | "You've used today's 50 AI drafts. You can draft again after {local time}." |
| `model-timeout`, `model-error`, `bad-model-output` | "The AI draft isn't available right now. Your text is unchanged; try again or write it yourself." |
| `personal-details` | "Remove contact details from your notes. Notes for exercise drafts must not include patient information." |
| `ai-not-allowed` | "This patient hasn't allowed AI-assisted notes." |
| `nothing-shared`, `nothing-to-summarise` | "There's nothing this patient shares to summarise yet." |
| `access-ended`, `no-link` | "You no longer have access to this patient's data." |
| `not-verified` | (option not shown) |
| withheld sections | "Some parts weren't drafted because they didn't pass the safety check. Please write them yourself." |
