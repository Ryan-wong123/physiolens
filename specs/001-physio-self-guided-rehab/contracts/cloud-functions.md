# Contract: Cloud Functions (functions/)

Region `us-central1`, App Check enforced on callables. Each function needs a jest test in `functions/test/`. Errors use `HttpsError` with generic messages (no health detail).

## Callable

| Name | Caller | Input | Behaviour | Errors |
|---|---|---|---|---|
| `submitTherapistVerification` | signed-in user | body, licenceRef, optional document path | writes `therapistVerification/{uid}` as `pending` | `already-exists` if pending or verified |
| `reviewTherapist` | admin | uid, decision (`verify`, `reject`, `suspend`, `restore`), note | updates status, sets or clears `therapist` claim, hides or restores public content on suspend | `permission-denied` for non-admin |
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
| `exerciseDerivedFields` | write `exercises/{id}` | enforce author fields, version increment, `hidden` default; replaces `danceDerivedFields` |
| `exerciseLikeCount` / `commentCount` | likes and comments writes | maintain counters on exercises and programs |
| `accessOnAssignment` | enrollment create or end | create or delete `exerciseAccess` and `programAccess` records |
| `onReport` | create `reports/{id}` | hide target when threshold reached (author is group owner or therapist: 1 report; otherwise 3 distinct reporters); write `adminQueue` item and send a neutral admin push |
| `purgeVerificationDocs` | `therapistVerification` status change | delete the uploaded document after verify or reject; purge rejected records after 30 days |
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
