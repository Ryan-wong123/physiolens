# Contract: Firestore Rules Changes

**Feature**: `002-therapist-copilot` | Builds on spec 001 [firestore-access-matrix.md](../../001-physio-self-guided-rehab/contracts/firestore-access-matrix.md)

| Path | Read | Write | Change |
|---|---|---|---|
| `exercises/{id}` | unchanged | unchanged, plus: `aiAssisted` (bool) and `aiReviewedAt` (int, not in the future) allowed; a published exercise with `aiAssisted == true` needs `aiReviewedAt` | `validExercise` key list and one extra condition (FR-013, FR-015) |
| `therapistLinks/{id}` | unchanged | patient update may also change `aiNotesAllowed` (bool); `true` only while at least one `sharedCategories` value is `true` | patient branch of `allow update` (FR-026) |
| `copilotUsage/{id}` | none | Functions only | new `match` with `allow read, write: if false` (FR-034) |

## Rules tests to add (`rules-tests/`)

- An author can save a draft exercise with `aiAssisted: true` and no `aiReviewedAt`, cannot publish it, and can publish once `aiReviewedAt` is set; `aiReviewedAt` in the future is refused; nobody else can set either field.
- A patient can turn `aiNotesAllowed` on with a shared category and off at any time; cannot turn it on with nothing shared; the therapist cannot change it; it cannot change on an ended link.
- No client can read or write `copilotUsage`.
- Existing exercise and link tests still pass unchanged (documents without the new fields stay valid).
