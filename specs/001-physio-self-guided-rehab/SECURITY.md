# PhysioLens security

This is how PhysioLens protects its users and data. The authoritative access
rules are `firestore.rules` and `storage.rules` (tested in `rules-tests/`),
and the access matrix and function contracts in this folder (`plan.md`,
`data-model.md`, `contracts/`). The steps still to do in the Firebase, Google
Cloud, GitHub and Play consoles before the Play Store release are in
[DEPLOYMENT.md](../../DEPLOYMENT.md).

## Threat model

Anyone can install the app, create an account and call Firebase directly with
the public config in `google-services.json`. All protection therefore lives in
three places: the Firestore and Storage rules, the Cloud Functions, and App
Check. Nothing relies on the app behaving well.

PhysioLens holds health data (pain levels, body areas, a condition label,
exercise sessions). The constitution's principle II applies throughout: health
data stays with the patient unless they choose to share it, and it never
appears in logs, analytics events or notification text.

## Roles

| Role | How it is granted | What it adds |
|---|---|---|
| Patient | any signed-in account | own data only |
| Verified therapist | the `therapist` custom claim, set by `reviewTherapist` after an administrator approves a `therapistVerification` request | may publish exercises and programs, invite patients, assign programs |
| Administrator | the `admin` custom claim, set outside the app | reads verification requests, reports and the admin queue (`scripts/admin/`) |

The `role` field on a profile is only the sign-up preference. No rule
authorizes anything from it. A suspended therapist loses the claim (their
content is hidden), but an active link keeps working until either side ends it.

## Data access (firestore.rules, storage.rules)

| Data | Who can read | Who can write |
|---|---|---|
| `users/{uid}` profile | signed-in users, one document at a time (no listing) | the owner. Fields are validated: no email, name ≤ 60, https photo URL. A username must be claimed in `usernames/`, and the old one released. |
| `users/{uid}/consents/safety` | the owner | the owner, once; a later notice version may replace it. Sessions and pain logs can't be written without it. |
| `users/{uid}/recovery/context` (body areas, condition, clinician clearance) | the owner only, never a therapist under any link state | the owner; editable and deletable |
| `users/{uid}/exerciseSessions`, `painLogs` | the owner | the owner, create only, after the safety consent; the exercise must be readable by the patient. The owner may delete. |
| `users/{uid}/enrollments` | the owner | the owner for self-enrolment; therapist assignments only through `assignProgram` and `updateAssignment` |
| `exercises`, `programs` | public, published, not hidden: signed-in users; private: the author and patients with an access record | the author. Publishing needs the therapist claim; text, media paths and the schedule are validated. |
| `exerciseAccess`, `programAccess` | the patient and therapist named on it | Cloud Functions only (from an assignment) |
| `therapistInvites/{code}` | single lookup only | Cloud Functions only (`createTherapistInvite`; 7-day codes, at most 20 open) |
| `therapistLinks` | the two people on the link | created by `acceptTherapistLink` after the patient accepts. The patient alone changes what is shared (adherence, pain trend, form quality, session history) and pain alerts; either side may end it. |
| `patientSummaries/{linkId}` | the therapist, only while the link is active (checked on every read) | Cloud Functions only, and only the categories the patient shares |
| `therapistVerification/{uid}` | the owner and administrators | the owner creates a `pending` request; decisions by `reviewTherapist` only |
| likes, comments on exercises and programs | whoever can read the item | as yourself, on items you can read. Counters are kept by Cloud Functions. |
| groups, members, posts, replies | public groups: signed-in users; private groups: members | members only. Removed members are banned (`bans/`) and can't rejoin. |
| `reports` | administrators | create only, as yourself, once per item, about content that exists |
| `adminQueue` | administrators | Cloud Functions only (ids and paths, no content) |
| `leaderboardStats` (consistency board) | signed-in users | Cloud Functions only, only for users who opted in (streak and weekly plan counts, no health data) |
| `usernames` | single lookups, at most 20 per query | the claiming user only, together with their profile |
| Storage | **no folder listing anywhere**. Exercise demo videos and reference files: by path, for people who can read the exercise. Verification documents: the owner and administrators. Profile photos: signed-in users. | owner only, with type, size and file name checks |

All timestamps a client sets must be within 1 hour of the server's clock
(sessions and pain logs from the offline queue may be older, never in the
future).

## Server side (functions/)

- **Verification:** `submitTherapistVerification` and `reviewTherapist` set
  or remove the `therapist` claim. `purgeVerificationDocs` deletes the
  uploaded licence document once a request is decided, and
  `purgeRejectedVerifications` deletes rejected requests 30 days after the
  decision.
- **Links and assignments:** `createTherapistInvite`, `acceptTherapistLink`,
  `assignProgram` and `updateAssignment` check the claim, the link and its
  state on every call. `accessOnAssignment` grants and removes access records.
  An assigned program is copied into the patient's enrollment, so it keeps
  working if the therapist edits or deletes the original (research R18).
- **Summaries:** `summaryFromSession`, `summaryFromPainLog` and
  `summaryFromLink` rebuild `patientSummaries/{linkId}` from the last 30 days,
  with only the categories the patient shares. Turning a category off removes
  it from the summary.
- **Pain alerts:** a severe pain entry (level 8 or more) sends a linked,
  opted-in therapist a neutral push that names neither the level nor the body
  part, at most 3 per patient per day.
- **Moderation:** `onReport` hides an item after reports from 3 different
  people, or 1 from a trusted reporter (a verified therapist, or the owner of
  the group the item is in), and queues it for an administrator. `moderateContent`
  (administrators) restores or removes it. Comments, group posts and replies
  pass a word filter when created; a match is held for review.
- **Account deletion:** `deleteUserData` (Firebase Auth `onDelete`) removes
  the profile, username, everything under `users/{uid}`, authored exercises,
  programs and comments, likes, groups owned, memberships, posts, replies,
  invitations, links in both roles with their summaries and access records,
  reports the user made, the verification request, the consistency board entry
  and all of the user's Storage folders. Patients keep copies of programs that
  were assigned to them. Reports others made about the user's content stay for
  the administrators. See `contracts/cloud-functions.md`.
- **Logging:** function logs carry ids and counts only. The logging helper
  drops any field whose name suggests health data.
- `groupMediaUrls` signs hour-long links to a group's video posts only for
  people who can see the group.
- `exerciseShare` accepts only well-formed ids and renders only public,
  published exercises and programs. It escapes all text.
- All functions are capped at 10 instances (`setGlobalOptions`) to bound cost
  under abuse.

The functions from the dance version (`rewardsFromSession`,
`weeklyChallenges`, `danceDerivedFields`, `danceShare`, `danceLikeCount`,
`revokeLinksWhenPrivate`) are removed from the source (`tasks.md` T135) but stay
deployed on the live project until the next deploy, which must wait until the
dance data migration has run there. They don't touch PhysioLens data.

## Web (public/, firebase.json)

- Every page sends a strict Content-Security-Policy (scripts only from the
  site itself, no framing), plus `X-Frame-Options: DENY`, `nosniff`, HSTS,
  `Referrer-Policy` and `Permissions-Policy`.
- Page scripts live in `public/js/` rather than inline.
- `delete-account.html` is the public account-deletion page that Google Play
  requires. **Its contact line is a placeholder; fill it in.**

## App (app/)

- **Release build:** R8 shrinking and obfuscation are on (keep rules in
  `app/proguard-rules.pro`), and debug, info and verbose logs are stripped.
- **App Check:** release builds use Play Integrity; the debug provider exists
  only in debug builds.
- **Camera:** pose detection runs on the phone. Camera frames are never
  stored or uploaded; only the session's scores are synced.
- **Analytics:** telemetry events carry no health data
  (`core/telemetry/TelemetryPrivacy.kt`).
- **Backups:** they contain only the reminder and theme preferences, never the
  sign-in session, local database, Firestore cache or videos.
- **Sign-up and sign-in:**
  - Passwords need at least 8 characters, and sign-up sends a verification
    email.
  - A password reset link is available.
  - Error messages don't reveal which emails have accounts.
  - Google sign-in uses a fresh nonce for each request.
- **Account deletion:** Settings → Delete account. **Data export:** the
  Progress screen exports the user's own data.
- **Sign-out:** clears pending links, invite codes and the user's cached
  recordings.
- **Group media:** videos and covers in group posts are only loaded from this
  project's Storage, never from arbitrary URLs or local `file://` or
  `content://` URIs.
- **Invites:** a scanned QR code always asks for confirmation before
  joining a group, and copied invite codes are marked sensitive. A therapist
  invitation shows who it is from before the patient accepts.
- **Permissions:** unused photo permissions were removed. The camera
  permission is asked for only when a session needs it; timer mode works
  without it.

## CI (.github/)

- Third-party actions are pinned to commit SHAs, and Dependabot proposes
  updates weekly.
- The deploy job runs in the `production` environment and installs
  dependencies with `--ignore-scripts` before any credentials reach the
  runner.

## Release signing and Play Store checklist

Creating the upload key, signing, and every console step before releasing
(Firebase, Google Cloud, GitHub, Play Console including the Data safety
answers) are in [DEPLOYMENT.md](../../DEPLOYMENT.md).

## Known limitations

- Exercise form scores are computed on the phone. The server validates their
  range, but a modified app could still submit good scores. This affects only
  the patient's own record and what they choose to share.
- A suspended therapist keeps read access to active links until either side
  ends them (by design: the patient decides, see `firestore.rules`).
- A removed group member stays banned until the group owner unbans them
  (members dialog → Removed → Unban).
- The app no longer reads or writes dance data (T134), and the dance functions
  (T135) and dance rules (T136) are removed in the repository: the dance
  collections, user reward subcollections and dance Storage folders have no
  rule, so clients are denied by default (`rules-tests/retired-dance.test.js`).
  Until the dance data migration and the leaderboard rebuild have run on the live
  project (T132) and the
  next deploy follows it, the dance collections, rules and functions still
  exist in the deployed project (`DEPLOYMENT.md`).
- The owner-only scripts in `scripts/migrate-dance/` use the Admin SDK, which
  bypasses the rules. Their live real runs (`migrate.js` T156,
  `rebuildLeaderboard.js` T157, `restore.js` T158) share one gate in
  `safety.js`: `chorevo-dea05` only, `--apply --live-apply` and the project id
  repeated, the owner's own credentials (a key file for that project or their
  gcloud application-default login; refused on CI and never ambient
  credentials), a live dry-run report under 24 hours old that the data must
  still match, and the project id typed on a terminal before any write. The
  migration and the leaderboard are archived outside the repository and
  verified first; a restore takes only a verified `migrate.js` archive of the
  retired dance paths and never overwrites. Reports and output hold counts and
  hashes only. Archives hold user data: private, never committed, deleted
  once rollback is no longer needed (`scripts/migrate-dance/README.md`).
