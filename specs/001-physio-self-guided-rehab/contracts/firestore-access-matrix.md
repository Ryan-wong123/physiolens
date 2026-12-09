# Contract: Firestore and Storage Access Matrix

Default is deny. "Verified therapist" means `request.auth.token.therapist == true`. "Admin" means `request.auth.token.admin == true`. "Link active" means `therapistLinks/{linkId}.status == "active"` read with `get()`. Every row needs a test in `rules-tests/`.

## Firestore

| Path | Read | Write | Validation highlights |
|---|---|---|---|
| `users/{uid}` | signed-in, single get, no list | owner | no email; `role` in `PATIENT`/`THERAPIST` (grants nothing); `leaderboardOptIn` bool; username claim as today |
| `users/{uid}/recovery/context` | owner | owner create, update, delete (only the document named `context`) | conditionLabel <=100; bodyAreas only from `KNEE`, `HIP`, `ANKLE_FOOT`, `SHOULDER`, `ELBOW_WRIST`, `BACK`, `NECK`, `OTHER` (<=8); clinicianCleared bool; updatedAt within 1 hour; no other fields |
| `users/{uid}/consents/safety` | owner | owner create; update only to a higher `version` (re-acknowledgement of a newer notice); no delete | version int >= 1; acknowledgedAt within 1 hour of server time; no other fields |
| `users/{uid}/enrollments/{id}` | owner (no therapist or admin read under any link state) | owner for `source == "self"`: create (status `active`) and status-only updates of an open enrollment (`active` or `paused` to `active`, `paused`, `completed` or `ended`, never a repeat); no delete (history); Fn for `source == "therapist"` | program must be public, published and not hidden, or have a program access record; programId matches `[A-Za-z0-9_-]{1,128}`; programVersion int >= 1; programTitle 1-80; durationWeeks 1-26; 1 to durationWeeks `weeks`; exerciseTitles <= 200; startDate `yyyy-MM-dd`; createdAt and updatedAt not in the future (they may be sent later from the offline queue); no other fields |
| `users/{uid}/exerciseSessions/{id}` | owner | owner create (only if `consents/safety` exists) and delete | scores 0-1; reps >= 0 and <= 500; repsGood <= repsTotal; painEvents <= 20; exercise must be readable by the user |
| `users/{uid}/painLogs/{id}` | owner | owner create and delete, and only if `consents/safety` exists | level 0-10; note <=500 |
| `users/{uid}/consistency/*` | owner | Fn only | |
| `users/{uid}/fcmTokens/{token}` | owner | owner create, update, delete | fields `token`, `platform`, `updatedAt` only; `token` equals the document id (added 2026-12-09, T145: rule existed without a row) |
| `users/{uid}/friends/{friendUid}` | owner | owner | kept from the earlier app, as today (added 2026-12-09, T145) |
| `therapistVerification/{uid}` | owner, admin | owner create (status `pending` only), no client update or delete; status changes Fn | body 1-100; licenceRef 1-60; submittedAt within 1 hour; optional `documentPath` must be `verification/{uid}/{file}`; no reviewer fields |
| `exercises/{id}` | public, published and not hidden: signed-in; a missing id: any signed-in user (the app checks a new id before creating it; ids are random); otherwise author and holders of `exerciseAccess` (assigned patients keep access after a suspension hides public content) | author; `visibility == "public"` or `status == "published"` needs verified therapist (an unverified author keeps private drafts only); new items start at version 1; version only increases and must increase when a published item's content changes; counters, `hidden`, `hiddenReason`, `createdAt`, author are Fn or immutable; author may delete without the claim | every data-model field validated; precautions >=1, a demo and (live) a reference of this exercise when published; array sizes capped (element text length is checked by the app only); media paths must be the author's own for this exercise; spec 002: optional `aiAssisted` (bool) and `aiReviewedAt` (int, not in the future), and a published exercise with `aiAssisted == true` needs `aiReviewedAt` |
| `exercises/{id}/likes/{uid}`, `comments/{id}` | whoever can read the exercise; hidden comments only to author, exercise author, admin | as the old dance rules | text 1-1000; no edits; author or exercise owner may delete |
| `programs/{id}` (+ likes, comments) | same pattern as exercises, with `programAccess` | create and update: verified therapist author only (same version and server-field rules as exercises); author may delete without the claim | weeks <= durationWeeks <= 26 and at least one week when published (rules); items <=200 total, per-item limits and referenced exercises existing are checked by `programDerivedFields`, which hides an invalid program until fixed |
| `exerciseAccess/*`, `programAccess/*` | the patient it names, the therapist it names | Fn only | |
| `therapistInvites/{code}` | single get by any signed-in user | Fn only (`createTherapistInvite` for a verified therapist; `acceptTherapistLink` sets `usedBy` once); clients never write | expires in 7 days |
| `therapistLinks/{linkId}` | the therapist and the patient of that link | create: Fn (accept flow); patient may update `sharedCategories`, `alertsOptIn`, `aiNotesAllowed` (spec 002), `status` -> `ended`; therapist may update `status` -> `ended` only | no other field changes; `aiNotesAllowed` bool and `true` only while a category is shared |
| `patientSummaries/{linkId}` | therapist of the link while link active (suspension does not change this) | Fn only | |
| `adminQueue/{id}` | admin only | Fn only | type `verification` or `report`; ids and paths only, no health data |
| `reports/{id}` | admin only | signed-in create | reason from enum; target path must exist; one report per reporter per target; a member target (`groups/{g}/members/{uid}`) only by a member of that group and never about yourself (T164) |
| `usernames/*`, `groups/*`, `members/*`, `groupInvites/*`, `groupInvitations/*`, `communityPosts/*` | as today | as today | add `hidden` handling; hidden posts and replies readable only by author, group owner, admin |
| `leaderboardStats/{uid}` | signed-in | Fn only | document exists for people with a username who have not left (`leaderboardOptIn` is not `false`) |
| `copilotUsage/{uid}_{yyyymmdd}` | none | Fn only (`allow read, write: if false`) | spec 002: AI copilot daily counts and outcome codes, no text |
| `meta/{docId}` | signed-in | Fn only | exercise discovery document (added 2026-12-09, T145: rule existed without a row) |
| `communityPosts/*` (+ replies) | signed-in | no create or update; author may delete | legacy forum kept read-only; no `hidden` handling because nothing new can be posted (added 2026-12-09, T145) |
| `danceLibrary/*`, `danceLearningSessions`, `users/{uid}/points`, `sessionRewards` | read-only (transition) | none after release | removed after migration step 4. As built (T136, repository only, not deployed): no rule for these, `achievements`, `streaks`, `streak`, `weeklyChallenges`, the dance collection-group rules, or the `danceVideos/`, `danceThumbnails/`, `danceTemplates/` Storage folders; clients get the default deny. Deploy only after the live migration (`DEPLOYMENT.md`) |

## Storage

| Path | Read | Write | Limits |
|---|---|---|---|
| `exerciseMedia/{authorUid}/{exerciseId}/*` | author by path; others who can read the exercise (public, published and not hidden, or with an access record) by path or download URL; no listing | verified therapist (claim) in their own folder; author may delete without the claim | video `.mp4` <=100 MB, image `.jpg/.jpeg/.png/.webp` <=5 MB, type checked |
| `exerciseRefs/{exerciseId}/*` | signed-in (by path, no listing) | verified therapist who is `authorUid` of `exercises/{exerciseId}` (checked with a Firestore lookup); author may delete | file name `v{n}.json`, JSON <=2 MB |
| `verification/{uid}/*` | owner, admin Fn | owner | image or PDF <=10 MB; never public |
| `profilePhotos/{uid}/*` | as today | as today | |
| group media | as today | as today | |

## Required denial tests (examples)

- A user who writes `role: "THERAPIST"` still cannot create a public exercise.
- A therapist cannot read a patient's `exerciseSessions`, `painLogs`, `recovery` or `enrollments` under any link state.
- A therapist cannot read `patientSummaries/{linkId}` after the patient ends the link.
- A patient cannot change another patient's link or edit `status` from `ended` back to `active`.
- A session cannot be created without the safety consent.
- A private exercise is unreadable without an access record.
- A hidden comment is unreadable to ordinary users.
- A user who left the board has no `leaderboardStats` document, and a client cannot create one.
