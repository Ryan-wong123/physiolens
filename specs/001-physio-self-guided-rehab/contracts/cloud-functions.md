# Contract: Cloud Functions (functions/)

Region `us-central1`, App Check enforced on callables. Each function needs a test in `functions/test/` (node:test, `npm test`). Errors use `HttpsError` with generic messages (no health detail).

## Callable

| Name | Caller | Input | Behaviour | Errors |
|---|---|---|---|---|
| `submitTherapistVerification` | signed-in user | body, licenceRef, optional document path (`verification/{uid}/{file}` only) | writes `therapistVerification/{uid}` as `pending` (replaces a rejected request); ignores status or reviewer fields sent by the caller | `already-exists` if pending or verified; `failed-precondition` if suspended; `invalid-argument` |
| `reviewTherapist` | admin | uid, decision (`verify`, `reject`, `suspend`, `restore`), note (optional, <= 300, stored as `reviewNote`) | allowed transitions: verify and reject from `pending`, suspend from `verified`, restore from `suspended`; sets or clears the `therapist` claim first, then the status, `reviewedAt`, `reviewerUid`; suspend sets `hidden: true, hiddenReason: "suspension"` on the therapist's public exercises and programs, restore clears only those. Also usable through `scripts/admin/reviewTherapist.js` (same logic) | `permission-denied` for non-admin; `failed-precondition` for other transitions; `not-found` |
| `createTherapistInvite` | verified therapist | none | creates a 7-day code in `therapistInvites` (max 20 open) | `resource-exhausted` |
| `acceptTherapistLink` | patient | invite code (no username linking) | creates link `active` with the `sharedCategories` and `alertsOptIn` the patient chose in the accept screen (default all false), marks invite used | `not-found`, `failed-precondition` (expired, used) |
| `assignProgram` | verified therapist | patientUid, programId, adjustments, note, startDate | requires active link; writes patient enrollment (snapshot), access records for private items | `permission-denied` if no active link |
| `updateAssignment` | verified therapist | enrollmentId, adjustments, note, status | same checks; records new version, notifies patient | same |
| `moderateContent` | admin | targetPath, action (`restore`, `delete`) | clears `hidden` or deletes target and its reports | `permission-denied` |
| `weeklyGoals` | patient | none | creates or refreshes the week's goal from the active enrollment (replaces `weeklyChallenges`) | |

## Triggers

| Name | Trigger | Behaviour |
|---|---|---|
| `consistencyFromSession` | create or delete `users/{uid}/exerciseSessions/{id}` | transaction (recomputes on delete): update day completion, streak (rest days skip), weekly counts, milestones; clamp values; at most 30 sessions per user per day count; replaces `rewardsFromSession` |
| `summaryFromSession` | create session, create or delete pain log, link update | rebuilds `patientSummaries/{linkId}` for each active link, including only shared categories; deletes the summary when the link ends or a category is turned off |
| `painAlert` | create pain log with level >= 8, or session with a severe pain event | if link active and `alertsOptIn`, sends neutral push to therapist (username only); max 3 per patient per day |
| `exerciseDerivedFields` | write `exercises/{id}` | enforce author fields and `createdAt`, version never decreasing and increased on a published content edit, `hidden` and counter defaults; hides public published content whose author's verification is not `verified` (`hiddenReason` `suspension` or `unverified`; covers tokens issued before a suspension); on delete removes likes, comments, `exerciseMedia/{author}/{id}/` and `exerciseRefs/{id}/`; replaces `danceDerivedFields` |
| `programDerivedFields` | write `programs/{id}` | same as `exerciseDerivedFields` for programs, plus the schedule checks rules cannot loop over (sets 1-10, reps 1-50, hold 0-120 s, rest >= 0, at most 7 days per week, rest days 0-6, at most 200 items, every referenced exercise exists); an invalid program is hidden with `hiddenReason: "invalid"` until fixed (added 2026-12-08, T059) |
| `exerciseLikeCount`, `exerciseCommentCount`, `programLikeCount`, `programCommentCount` | likes and comments writes | maintain exact counters on exercises and programs; comment counts exclude `hidden` comments |
| `accessOnAssignment` | enrollment create or end | create or delete `exerciseAccess` and `programAccess` records |
| `onReport` | create `reports/{id}` | hide target when threshold reached (author is group owner or therapist: 1 report; otherwise 3 distinct reporters); write `adminQueue` item and send a neutral admin push |
| `purgeVerificationDocs` | `therapistVerification` status change from `pending` to `verified` or `rejected` | delete every file under `verification/{uid}/` and the `documentPath` field (retried on failure) |
| `purgeRejectedVerifications` | schedule (daily) | delete rejected records (and leftover files) 30 days after `reviewedAt` |
| `blockedWordFilter` | create comment, post, reply | set `hidden: true` on match; matches list lives in `functions/` config, not in code logic |
| `leaderboardFromProfile` | write profile | create or remove `leaderboardStats/{uid}` based on `leaderboardOptIn` |
| `leaderboardFromConsistency` | write consistency record | refresh stats for opted-in users only |
| `exerciseShare` (HTTP) | GET | renders a minimal page for a public exercise or program (name, install link); private items return a neutral not-found; replaces `danceShare` |
| `refreshDiscovery` | schedule | rebuilds discovery lists for public exercises and programs, excluding hidden items |
| `deleteUserData` | Auth onDelete | extended to delete recovery, consents, enrollments, sessions, pain logs, consistency, links and summaries (both roles), authored content, verification record and document, reports filed |

## Retired

`rewardsFromSession`, `weeklyChallenges`, `danceDerivedFields`, `danceShare`, `danceLikeCount`, dance branches of `refreshDiscovery` and `revokeLinksWhenPrivate` (replaced by exercise equivalents). Removal happens after migration step 4.

## Non-functional

- No function logs health values; only ids and counts.
- Push payloads contain no health detail.
- Idempotent: session and link triggers can run twice without double counting.
