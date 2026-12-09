# Data Model: Therapist AI Copilot

**Feature**: `002-therapist-copilot` | **Date**: 2026-12-09 | **Spec**: [spec.md](spec.md) | **Research**: [research.md](research.md)

This feature adds two fields to existing documents, one Function-only collection, and two shapes that exist only in requests and responses. Spec 001's [data model](../001-physio-self-guided-rehab/data-model.md) stays the reference for everything else.

## Changed: Exercise (`exercises/{exerciseId}`)

| Field | Type | Rules | Requirement |
|---|---|---|---|
| `aiAssisted` | bool, optional | Written by the author only. Missing means `false`. | FR-015 |
| `aiReviewedAt` | int (ms), optional | Written by the author only. Required, and not in the future, when `aiAssisted == true` and `status == 'published'`. Reset to absent whenever the app inserts a new AI draft into the text. | FR-013, FR-015 |

- **Publish gate** (`firestore.rules` `validExercise`): `status == 'published' && aiAssisted == true` needs `aiReviewedAt is int`. Drafts may have `aiAssisted == true` without it.
- **Shown to patients** (exercise detail): "Drafted with AI assistance, reviewed by @{authorUsername} on {date of aiReviewedAt}".
- `aiAssisted` stays `true` after later manual edits; the latest review date is shown.

## Changed: Therapist link (`therapistLinks/{linkId}`)

| Field | Type | Rules | Requirement |
|---|---|---|---|
| `aiNotesAllowed` | bool, optional | Set from the patient's choice by the `acceptTherapistLink` callable (default `true` when a category is shared, `false` when nothing is shared, from 2026-12-10; links made earlier keep the value they have); afterwards changed only by the patient while the link is active. Missing means `false`. | FR-026 |

- Turning it on is allowed only when at least one of `sharedCategories` is `true` (spec User Story 3, scenario 3); the rule and the app both check this.
- Turning off every shared category also turns `aiNotesAllowed` off (the app sends both in one write; the progress-note function also refuses when nothing is shared).
- Ending the link needs no change: the function refuses for any link that is not `active`.

## New: Copilot usage (`copilotUsage/{uid}_{yyyymmdd}`)

Written only by Cloud Functions; no client read or write (rules: `allow read, write: if false`).

| Field | Type | Notes |
|---|---|---|
| `uid` | string | The physiotherapist |
| `day` | string `yyyy-mm-dd` (UTC) | |
| `count` | int | Requests started this day, all kinds; the limit is 50 (FR-034) |
| `byKind` | map `{exerciseText: int, progressNote: int}` | |
| `outcomes` | map of outcome code → int | Codes from [contracts/copilot-functions.md](contracts/copilot-functions.md); no text (FR-033) |
| `updatedAt` | int (ms) | |

- Incremented in a transaction before the model is called; a request refused before that point (auth, consent, empty notes) is not counted.
- Removed by a daily scheduled clean-up after 30 days, and by `deleteUserData` for the user (FR-038).

## Request-only shapes (never stored)

### Exercise text request and draft

- **Request**: `title` (1–80), `bodyArea`, `goal` (≤60), `notes` (1–1,000 characters), and which sections to draft (`purpose`, `instructions`, `commonMistakes`, `precautions`; default all).
- **Draft**: `purpose` (≤500), `instructions` (≤12 items), `commonMistakes` (≤8), `precautions` (≤10), each item ≤200 characters, plus `withheld` (the sections removed by the safety check) and `precautionAdded` (true when the standard stop-if-pain line was appended). The same limits as manual content in spec 001.

### Progress note

- **Input sent to the model**: the `patientSummaries/{linkId}` figures for the shared categories only, with `exerciseId`s removed: `adherence {plannedDays, completedDays, streak}`, `painTrend [{date, level}]`, `formQuality [{date, goodRepRate}]`, `recentSessions [{date, repsGood, repsTotal}]`, and the window's first and last dates. No username, uid, link id, notes or recovery context (FR-022).
- **Draft returned**: `summary` (≤600), `sections [{category, text ≤400}]` (only shared categories), `pointsToDiscuss` (≤5 items, ≤200 each), `coveredCategories`, `from`, `to`, plus `withheld`.

## State: AI draft in the exercise editor (app only)

```text
no draft ──request──▶ drafting ──ok──▶ AI draft (unreviewed) ──therapist ticks "reviewed"──▶ reviewed
                          │                    │                                              │
                          └─error──▶ no draft  └─new AI draft inserted──▶ AI draft (unreviewed)◀┘
```

- `AI draft (unreviewed)`: `aiAssisted = true`, `aiReviewedAt` absent; Save as draft allowed, Publish blocked (FR-013).
- `reviewed`: `aiReviewedAt = now`; Publish allowed.
