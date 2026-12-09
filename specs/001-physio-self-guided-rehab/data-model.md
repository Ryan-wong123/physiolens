# Data Model: Self-Guided Physiotherapy Revamp

Cloud: Firestore (F) and Storage (S). Device: Room (R) and DataStore (D). "Fn" means written only by Cloud Functions. Field lists are logical; exact validation is in `contracts/firestore-access-matrix.md`.

## Users and roles

| Entity | Where | Key fields | Written by |
|---|---|---|---|
| User profile | F `users/{uid}` (kept) | uid, displayName, photoUrl, username, role (`PATIENT` or `THERAPIST`, preference only), lastSeen, leaderboardOptIn | owner |
| Recovery context | F `users/{uid}/recovery/context` | bodyAreas[] (values `KNEE`, `HIP`, `ANKLE_FOOT`, `SHOULDER`, `ELBOW_WRIST`, `BACK`, `NECK`, `OTHER`; at most 8), conditionLabel (free text, 100 chars, optional), clinicianCleared (bool), updatedAt (within 1 hour of server time) | owner; editable and deletable; no therapist or admin read |
| Safety consent | F `users/{uid}/consents/safety` | version, acknowledgedAt (server time) | owner; created once, replaced only by a higher version |
| Therapist verification | F `therapistVerification/{uid}` | status (`pending`, `verified`, `rejected`, `suspended`), body (1-100), licenceRef (1-60), submittedAt, documentPath (optional, `verification/{uid}/{file}`; removed after a decision), reviewedAt, reviewerUid, reviewNote (optional, <= 300, shown to the therapist) | owner creates `pending` submission; status changes Fn; rejected records deleted 30 days after the decision |
| Verification document | S `verification/{uid}/{file}` | image or PDF, size capped | owner write; readable by owner and admin Fn only |
| Custom claims | Firebase Auth token | therapist (bool), admin (bool) | Fn |

State: `pending` -> `verified` | `rejected`; `verified` -> `suspended` -> `verified`. Suspension hides the therapist's public content and ends no links automatically, but blocks new assignments.

## Content (therapist authored)

| Entity | Where | Key fields |
|---|---|---|
| Exercise | F `exercises/{exerciseId}` | authorUid, authorUsername (<=60), title (<=80), bodyArea (same values as Recovery context.bodyAreas), goal (<=60), difficulty (1-3), purpose (<=500), instructions[] (<=12), commonMistakes[] (<=8), precautions[] (>=1 when published, <=10), demoVideoPath, thumbPath, feedbackMode (`live` or `timer`), referencePath, version (int), visibility (`public` or `private`), status (`draft` or `published`), changeNote (optional, <=200: what changed in the latest published version, FR-095), likeCount, commentCount, hidden, hiddenReason (Fn: `suspension`, `unverified`, `invalid`, `report`), createdAt, updatedAt, aiAssisted (bool, optional) and aiReviewedAt (ms, optional): spec 002 AI copilot marker and review time, see `specs/002-therapist-copilot/data-model.md` |
| Exercise reference | S `exerciseRefs/{exerciseId}/v{n}.json` | see `contracts/exercise-reference-format.md` |
| Exercise media | S `exerciseMedia/{authorUid}/{exerciseId}/...` | demo video, thumbnail |
| Program | F `programs/{programId}` | authorUid, authorUsername, title (<=80), targetAudience (<=200), bodyArea, durationWeeks (1-26), weeks[] (<= durationWeeks; each: days[] (<=7) with items[] of exerciseId, exerciseVersion, sets, reps, holdSeconds, restSeconds; restDays[] (0-6)), progressionNote (<=500), visibility, status, version, changeNote (optional, <=200), likeCount, commentCount, hidden, hiddenReason, createdAt, updatedAt |
| Access record | F `exerciseAccess/{exerciseId}_{patientUid}`, `programAccess/{programId}_{patientUid}` | exerciseId or programId, patientUid, therapistUid, createdAt; Fn only |

Rules: publishing a `public` item needs the verified therapist claim. Sets 1-10, reps 1-50, hold 0-120 s, at most 200 items per program (checked by `programDerivedFields`, since rules cannot loop over nested lists). A published exercise must have at least one precaution and a demo, and a published live-feedback exercise its reference file. `likeCount`, `commentCount`, `hidden` and `hiddenReason` are Fn only. Editing the content of a published item raises its `version` and sets `changeNote`.

## Therapist-patient link

| Entity | Where | Key fields |
|---|---|---|
| Invite code | F `therapistInvites/{code}` | therapistUid, therapistUsername, createdAt, expiresAt (7 days), usedBy; code is 8 characters from `ABCDEFGHJKMNPQRSTUVWXYZ23456789`; Fn writes only |
| Link | F `therapistLinks/{therapistUid}_{patientUid}` | therapistUid, patientUid, status (`invited`, `active`, `ended`), sharedCategories {adherence, painTrend, formQuality, sessionHistory} (bool each), alertsOptIn (bool), aiNotesAllowed (bool, optional, default false; spec 002), createdAt, endedAt, endedBy, therapistUsername, patientUsername (display only), assignment {enrollmentId, programId, programTitle, startDate, status, assignmentVersion, note, updatedAt} (Fn only; the therapist's pointer to the current assignment, since enrollments are private to the patient) |
| Patient summary | F `patientSummaries/{linkId}` | adherence {plannedDays, completedDays, streak}, painTrend [{date, level}] (only if shared), formQuality [{date, goodRepRate}] (only if shared), recentSessions [{date, exerciseId, repsGood, repsTotal, mode?, durationSec?, romDegrees?, segments?, cues?}] (<=30, only if shared; mode, durationSec and romDegrees added by T196 so the therapist sees the same session summary as the patient; segments [{startMs, endMs, reps, good}] (<=12) and cues [{tMs, text}] (<=20) added by T197 for camera sessions; time "HH:mm" in the patient's own time added by T200; pain [{atRep, level}] (<=20) added by T199 only when painTrend is shared as well), updatedAt; Fn only |

State: invite -> `invited` -> `active` (patient accepts) -> `ended` (either side). Only the patient can set `sharedCategories`, `alertsOptIn` and `aiNotesAllowed` (spec 002; `true` only while a category is shared). Ended links keep no summary (Fn deletes it).

## Patient programs and sessions

| Entity | Where | Key fields |
|---|---|---|
| Enrollment | F `users/{uid}/enrollments/{id}` | programId, programVersion, programTitle (1-80), durationWeeks (1-26), schedule snapshot `weeks` (as `Program.weeks`, at most `durationWeeks`), exerciseTitles (map id to title, <= 200 entries, so today's plan reads offline), source (`self` or `therapist`), assignedBy (therapist uid), adjustments, therapistNote, startDate (local calendar date `yyyy-MM-dd`), status (`active`, `paused`, `completed`, `ended`), createdAt, updatedAt |
| Exercise session | F `users/{uid}/exerciseSessions/{sessionId}`; R `ExerciseSessionEntity` | exerciseId, exerciseVersion, enrollmentId, startedAt, tzOffsetMinutes, durationMs, mode (`live`, `timer`, `manual`), repsTotal, repsGood, formScore 0-1, romDegrees (nullable), painEvents[] {atRep, level}, segments[] {startMs, endMs, reps, good} (optional, <=12, camera sessions only, T197), cues[] {tMs, text<=60} (optional, <=20, only with segments; the rule cue wording shown during the session), syncState (R only; R also has segmentsJson and cuesJson, database version 9) |
| Pain log | F `users/{uid}/painLogs/{id}`; R `PainLogEntity` | level 0-10, note (<=500, optional), sessionId (optional), createdAt, syncState (R only) |
| Consistency record | F `users/{uid}/consistency/current` | streak, bestStreak, weekPlanned, weekCompleted, milestones[]; Fn only |
| Rewards record | F `users/{uid}/rewards/current` | totalPoints, sessionCount, totalActiveDays, weekStart (ISO Monday), weekDaysMask (bit 0 Monday, 0-127), badges[]; Fn only, owner read (T166) |
| Leaderboard entry | F `leaderboardStats/{uid}` (kept) | uid, username, streak, bestStreak, weekCompleted, weekPlanned, updatedAt (no name or photo); exists when a username is set and the person has not left (`users/{uid}.leaderboardOptIn` is not `false`; absent means joined, T167); Fn only |
| Reminder settings | D (kept) | time, days, enabled |

Sessions are immutable once uploaded; the owner may delete them. A session may only be created if the safety consent exists.

## Community (adapted)

| Entity | Where | Notes |
|---|---|---|
| Username | F `usernames/{handle}` (kept) | unique, claimed together with the profile |
| Like | F `exercises/{id}/likes/{uid}`, `programs/{id}/likes/{uid}` | same shape as the old dance likes |
| Comment | F `exercises/{id}/comments/{id}`, `programs/{id}/comments/{id}` | uid, username, text <=1000, hidden; no edits |
| Group, member, invite, invitation, post, reply | F `groups/...`, `communityPosts/...`, `groupInvites`, `groupInvitations` (kept) | add `hidden` to posts and replies; groups gain optional `therapistOwned` flag |
| Admin queue item | F `adminQueue/{id}` | type (`verification` or `report`), refPath, createdAt; no health data; Fn only, admin read |
| Report | F `reports/{reportId}` | targetPath, reporterUid, `Report.reason` (enum: `spam`, `abuse`, `unsafe_advice`, `personal_info`, `other`), `Report.note` (optional, <=300), createdAt; id is `reporterUid_` + target path with `/` as `~` (one report per person per item); create-only by signed-in users for an existing exercise, programme, comment, post or reply, or for a group member by another member of the same group (`groups/{groupId}/members/{uid}`, added 2026-12-09, T164); readable by administrators only |

## Retired (dance) data

`danceLibrary` and its likes and comments, `danceLearningSessions`, `users/{uid}/points`, `sessionRewards`, weekly challenges, dance media in Storage, dance pose templates, and the old Room dance session table. See research R15 for the phased removal.

## Relationships

- Therapist 1..* Exercise, Therapist 1..* Program, Program *..* Exercise (by id and version).
- Therapist *..* Patient through Link; Link 1..1 Patient Summary.
- Patient 1..* Enrollment, Enrollment 1..* Session; Session 0..* Pain events; Pain log 0..1 Session.
- Enrollment (source `therapist`) creates Program and Exercise access records for private content.
- A person has at most one open (`active` or `paused`) enrollment. Starting another program, restarting, or moving to a newer program version creates a new enrollment and ends the old one (history stays). Today's plan follows what was done, not the calendar: the next unfinished training day of the snapshot, with rest weekdays (0 = Monday) taken from the current week (`ScheduleResolver`).
