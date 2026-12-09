# Contract: Cloud Functions (functions/)

Region `us-central1`, App Check enforced on callables. Each function needs a test in `functions/test/` (node:test, `npm test`). Errors use `HttpsError` with generic messages (no health detail).

## Callable

| Name | Caller | Input | Behaviour | Errors |
|---|---|---|---|---|
| `submitTherapistVerification` | signed-in user | body, licenceRef, optional document path (`verification/{uid}/{file}` only) | writes `therapistVerification/{uid}` as `pending` (replaces a rejected request); ignores status or reviewer fields sent by the caller | `already-exists` if pending or verified; `failed-precondition` if suspended; `invalid-argument` |
| `reviewTherapist` | admin | uid, decision (`verify`, `reject`, `suspend`, `restore`), note (optional, <= 300, stored as `reviewNote`) | allowed transitions: verify and reject from `pending`, suspend from `verified`, restore from `suspended`; sets or clears the `therapist` claim first, then the status, `reviewedAt`, `reviewerUid`; suspend sets `hidden: true, hiddenReason: "suspension"` on the therapist's public exercises and programs, restore clears only those. Also usable through `scripts/admin/reviewTherapist.js` (same logic) | `permission-denied` for non-admin; `failed-precondition` for other transitions; `not-found` |
| `createTherapistInvite` | verified therapist | none | creates a 7-day 8-character code in `therapistInvites` (max 20 open); returns the code and its expiry | `resource-exhausted` |
| `acceptTherapistLink` | patient | invite code (no username linking) | creates link `active` with the `sharedCategories`, `alertsOptIn` and (spec 002) `aiNotesAllowed` the patient chose in the accept screen (default all false; `aiNotesAllowed` refused when nothing is shared), marks invite used | `not-found`, `failed-precondition` (expired, used) |
| `assignProgram` | verified therapist | patientUid, programId, adjustments, note, startDate | requires active link; writes patient enrollment (snapshot, `source` therapist, `assignedByUsername`, `therapistNote`), ends the patient's other open enrollments, records the assignment on the link; per-patient `adjustments` (sets, reps, hold, rest, rest days) apply to the copy only; a neutral push ("Your physiotherapist updated your plan.") goes to the patient | `permission-denied` if no active link |
| `updateAssignment` | verified therapist | patientUid, enrollmentId, note (<= 500), status (`active`, `paused`, `ended`) | same link check; only therapist-assigned enrollments of that therapist; raises `assignmentVersion`, updates the link's assignment pointer, sends the same neutral push. Re-adjusting the schedule after assigning is not offered; assign again instead | `permission-denied`, `failed-precondition` (already ended) |
| `moderateContent` | admin | targetPath, action (`restore`, `delete`) | clears `hidden` or deletes target and its reports | `permission-denied` |
| `draftExerciseText`, `draftProgressNote` | verified therapist | see spec 002 `contracts/copilot-functions.md` | the AI copilot (Gemini on Vertex AI): exercise text drafts and 30-day progress notes for a patient who allows AI-assisted notes; 50 a day; nothing stored or logged except counts and outcome codes | see spec 002 |
| `weeklyGoals` | patient | none | creates or refreshes the week's goal from the active enrollment (replaces `weeklyChallenges`) | |

## Triggers

| Name | Trigger | Behaviour |
|---|---|---|
| `consistencyFromSession` | create or delete `users/{uid}/exerciseSessions/{id}` | transaction (recomputes on delete): update day completion, streak (rest days skip), weekly counts, milestones; clamp values; at most 30 sessions per user per day count; replaces `rewardsFromSession` |
| `pointsFromSession` | create or delete `users/{uid}/exerciseSessions/{id}` (also refreshed by `weeklyGoals`) | rebuilds `users/{uid}/rewards/current` from the person's sessions: points (counted session: form score x 50 plus good-rep share x 50, at most 100; timer or manual: 20), at most 30 sessions per day rewarded, badges (kept once earned), distinct active days, this week's days as a Monday-first bit mask; idempotent; written only here (T166) |
| `summaryFromSession` | create session, create or delete pain log, link update | rebuilds `patientSummaries/{linkId}` for each active link, including only shared categories; deletes the summary when the link ends or a category is turned off |
| `summaryFromLink` | write `therapistLinks/{linkId}` | rebuilds the summary when sharing changes, deletes it when the link ends or nothing is shared (so ending a link removes access at once, SC-016) |
| `painAlert` | create pain log with level >= 8, or session with a severe pain event | if link active and `alertsOptIn`, sends neutral push to therapist (username only); max 3 per patient per day |
| `exerciseDerivedFields` | write `exercises/{id}` | enforce author fields and `createdAt`, version never decreasing and increased on a published content edit, `hidden` and counter defaults; hides public published content whose author's verification is not `verified` (`hiddenReason` `suspension` or `unverified`; covers tokens issued before a suspension); on delete removes likes, comments, `exerciseMedia/{author}/{id}/` and `exerciseRefs/{id}/`; replaces `danceDerivedFields` |
| `programDerivedFields` | write `programs/{id}` | same as `exerciseDerivedFields` for programs, plus the schedule checks rules cannot loop over (sets 1-10, reps 1-50, hold 0-120 s, rest >= 0, at most 7 days per week, rest days 0-6, at most 200 items, every referenced exercise exists); an invalid program is hidden with `hiddenReason: "invalid"` until fixed (added 2026-12-08, T059) |
| `exerciseLikeCount`, `exerciseCommentCount`, `programLikeCount`, `programCommentCount` | likes and comments writes | maintain exact counters on exercises and programs; comment counts exclude `hidden` comments |
| `accessOnAssignment` | enrollment create or end | create or delete `exerciseAccess` and `programAccess` records |
| `onReport` | create `reports/{id}` | hide target when threshold reached (reporter is a verified therapist or the owner of the target's group: 1 report, per research R10; otherwise 3 distinct reporters, the author never counting); write `adminQueue` item and send a neutral admin push. A reported group member (T164) is only queued, never hidden or removed automatically; the administrator's `moderateContent` `restore` keeps them and `delete` removes them from the group (refused for the owner) |
| `purgeVerificationDocs` | `therapistVerification` status change from `pending` to `verified` or `rejected` | delete every file under `verification/{uid}/` and the `documentPath` field (retried on failure) |
| `copilotUsageCleanup` | schedule (daily) | delete `copilotUsage` documents more than 30 days old (spec 002 FR-038) |
| `purgeRejectedVerifications` | schedule (daily) | delete rejected records (and leftover files) 30 days after `reviewedAt` |
| `blockedWordFilter` | create comment, post, reply | set `hidden: true` on match; matches list lives in `functions/` config, not in code logic |
| `leaderboardFromProfile` | write profile | create or remove `leaderboardStats/{uid}`: present for anyone with a username unless `leaderboardOptIn` is `false` (joined by default, T167) |
| `leaderboardFromConsistency` | write consistency record | refresh stats for everyone on the board (not those who left) |
| `exerciseShare` (HTTP) | GET | renders a minimal page for a public exercise or program (name, install link); private items return a neutral not-found; replaces `danceShare` |
| `refreshDiscovery` | schedule | rebuilds discovery lists for public exercises and programs, excluding hidden items |
| `deleteUserData` | Auth onDelete | extended to delete recovery, consents, enrollments, sessions, pain logs, consistency, links and summaries (both roles), authored content, verification record and document, reports filed. As built (T133): also access records in both roles, the `adminQueue/verification_{uid}` item, `painAlertCounts` for the user, authored exercises' and programs' likes and comments, `exerciseMedia/{uid}/` and each authored exercise's `exerciseRefs/{id}/`; a patient keeps the enrollment snapshot of a program a deleted therapist assigned (R18). Reports filed by others about the deleted content are left for the admin queue. Spec 002: also the user's `copilotUsage` documents |

## Retired

`rewardsFromSession`, `weeklyChallenges`, `danceDerivedFields`, `danceShare`, `danceLikeCount`, dance branches of `refreshDiscovery` and `revokeLinksWhenPrivate` (replaced by exercise equivalents). Removal happens after migration step 4.

As built (T135, 2026-12-09, not deployed): all of these are removed from `functions/index.js` with their modules (`rewards.js`, `discovery.js`, `privacy.js`, `render.js`, `dance.html`, `public/js/dance.js`) and tests, the dance jobs of `maintenance.js` and `scripts/backfill.js`, `leaderboardEntry` in `leaderboard.js`, and the `/dance/**` Hosting rewrite (old links now get the Hosting 404 page). `refreshDiscovery` keeps its name and runs the group-media, exercise-discovery and profile-email catch-ups. `deleteUserData` still removes a person's legacy dances and dance media, in case a restore from the migration archive brings them back. The next deploy (`--force`) deletes the removed functions; it must wait until the migration has run on the live project (`tasks.md` Dependencies).

## Non-functional

- No function logs health values; only ids and counts.
- Push payloads contain no health detail.
- Idempotent: session and link triggers can run twice without double counting.
