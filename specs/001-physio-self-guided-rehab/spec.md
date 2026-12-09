# Feature Specification: Self-Guided Physiotherapy Revamp (PhysioLens)

**Feature Branch**: `001-physio-self-guided-rehab`

**Created**: 2026-12-07

**Status**: Draft

**Input**: User description: "Revamp the existing Chorevo Android app (a dance-learning app) into a self-guided physiotherapy exercise app for recovering patients doing rehab exercises at home. Guided exercise library, live camera feedback on form and rep counting, recovery programs, pain and progress tracking, reminders and adherence streaks. Re-evaluate every dance-specific feature (keep, adapt or remove). Android only, Firebase backend."

## Product Context

The existing app lets people learn dance routines with live camera pose feedback. This revamp keeps the proven core idea (watch a reference, practise in front of the camera, get feedback, stay motivated) and changes the audience and purpose: **people recovering from injury or surgery who must repeat prescribed exercises correctly and consistently at home, without a therapist watching.**

The app is a self-help companion with two kinds of people in it: **patients** and **physiotherapists**. Physiotherapists create exercises and programs and can assign programs to patients who have agreed to be linked to them. The app itself does not diagnose, prescribe or replace a clinician; any prescription comes from a human physiotherapist.

## Source of truth

This folder (`specs/001-physio-self-guided-rehab/`) is the single source of truth. The previous `prd.md`, `architecture.md`, `agent.md`, `tasks.md`, `testcase.md`, `briefs/chorevo.md` and `personas.json` were removed on 2026-12-07, and `SECURITY.md` was moved into this folder the same day; the old app's behavior is documented only by the code itself.

## Terms

- **Physiotherapist** and **therapist** mean the same role.
- **Adherence** is the share of planned days a patient completed. **Consistency** is the streak and weekly completion built from adherence; the leaderboard ranks consistency.

## Clarifications

### Session 2026-12-07

- Q: Which social features survive the revamp? → A: Likes and comments, groups, leaderboards and usernames are all kept, reframed around exercise (not dance).
- Q: Who creates exercises and programs? → A: Physiotherapists, through their own accounts (not a fixed app-team library).
- Q: Which body areas and conditions are in the first release? → A: Full body.
- Q: How much does a therapist take part at launch? → A: Full therapist accounts that assign programs to linked patients.

## User Scenarios & Testing *(mandatory)*

### User Story 1 - Do an exercise with live form guidance (Priority: P1)

A recovering patient picks an exercise (for example a knee extension or shoulder pendulum), watches a short demonstration, then performs it in front of the phone camera. The app counts repetitions and tells them in real time when their form drifts from the demonstration (for example "straighten your back", "lift a little higher"). At the end they see a simple summary.

**Why this priority**: This is the heart of the product and the biggest reuse of the existing camera and pose-feedback capability. Without it there is no self-guided value.

**Independent Test**: With only an exercise library of a few exercises and no accounts beyond sign-in, a tester can open an exercise, perform 10 reps, and see rep count, form feedback and a session summary.

**Acceptance Scenarios**:

1. **Given** a signed-in user on an exercise, **When** they start a session and stand in frame, **Then** the app confirms they are fully visible before counting starts.
2. **Given** an active session, **When** the user completes a correct repetition, **Then** the rep counter increases by one within 1 second.
3. **Given** an active session, **When** the user's movement deviates from the safe range for the exercise, **Then** a plain-language cue appears within 2 seconds and the repetition is not counted as good form.
4. **Given** the user leaves frame or the camera is blocked, **When** tracking is lost, **Then** counting pauses and the user is told how to resume.
5. **Given** the user ends the session, **When** the summary appears, **Then** it shows reps completed, reps with good form, and duration, and is saved even if the phone is offline.

---

### User Story 2 - Follow a personal recovery program (Priority: P1)

A patient chooses a recovery program for their situation (for example "Knee replacement, weeks 1-6" or "Lower back pain, beginner"). The program lays out which exercises to do each day, how many sets and reps, and how it progresses week to week. Each day the app shows "today's plan" and the patient works through it.

**Why this priority**: Rehab succeeds through a structured routine, not isolated exercises. It turns the exercise library into a usable recovery path.

**Independent Test**: A tester selects a program, sees today's list of exercises with targets, completes one and sees it ticked off and the day's progress update.

**Acceptance Scenarios**:

1. **Given** a user with no program, **When** they open the app, **Then** they are guided to choose a program from the available list with a short description of who it is for.
2. **Given** an active program, **When** the user opens Home, **Then** they see today's exercises with set and rep targets and completion status.
3. **Given** the user completes all of today's exercises, **When** they finish the last one, **Then** the day is marked complete and the next scheduled day is shown.
4. **Given** the user misses days, **When** they return, **Then** the app resumes at the correct point without shaming language and offers to repeat or continue.
5. **Given** a program week advances, **When** exercise targets change, **Then** the user is told what changed before they start.

---

### User Story 3 - Safe onboarding and safety guardrails (Priority: P1)

On first use the patient is told clearly that the app is not medical advice, answers a short health-readiness check (for example whether a clinician has cleared them to exercise), and can confirm. During every exercise they can report pain, and the app responds safely.

**Why this priority**: Users are vulnerable and can hurt themselves. Safety messaging is a precondition to shipping any exercise content.

**Independent Test**: A new user cannot reach an exercise until the notice and readiness check are acknowledged; reporting high pain during a session stops the session and shows safety advice.

**Acceptance Scenarios**:

1. **Given** a first-time user, **When** they sign up, **Then** they must read and acknowledge the not-medical-advice notice and readiness check before exercising.
2. **Given** an active session, **When** the user taps "I'm in pain", **Then** the session pauses and they can rate pain and choose to stop, rest or continue.
3. **Given** the user reports severe pain or warning symptoms, **When** they confirm, **Then** the app advises stopping and contacting a healthcare professional, and does not push them to continue.
4. **Given** any exercise, **When** it is shown, **Then** it displays its precautions and who should not do it.

---

### User Story 4 - Track pain and recovery progress (Priority: P2)

The patient logs how they feel (pain level, stiffness, optional note) before or after exercising, and sees their recovery over time: pain trend, completed sessions, rep quality trend and, where measurable, range-of-motion improvement.

**Why this priority**: Visible progress keeps patients motivated and gives them something to show a clinician. It builds on completed sessions from Story 1.

**Independent Test**: After a few sessions with pain check-ins, a tester opens Progress and sees a pain trend line and session history that match what they entered.

**Acceptance Scenarios**:

1. **Given** a finished session, **When** the user is asked how they feel, **Then** they can log pain from 0 to 10 and an optional note in under 15 seconds, or skip.
2. **Given** several logged sessions, **When** the user opens Progress, **Then** they see pain, adherence and form-quality trends for a chosen period (week, month, all time).
3. **Given** the user has no data yet, **When** they open Progress, **Then** an empty state explains how to start.
4. **Given** pain trends sharply upward over consecutive sessions, **When** the user views Progress, **Then** a gentle suggestion to consult a clinician is shown.

---

### User Story 5 - Reminders and adherence streaks (Priority: P2)

The patient sets when they exercise and gets reminders. The app tracks consistency (days with planned exercises completed) and celebrates milestones, supporting habit-building without pressure.

**Why this priority**: Adherence is the main driver of recovery outcomes, and reminder and streak infrastructure already exists.

**Independent Test**: Setting a reminder time produces a notification at that time on a planned day; completing the day extends the streak.

**Acceptance Scenarios**:

1. **Given** an active program, **When** the user sets a daily reminder time, **Then** a notification arrives at that time on planned exercise days.
2. **Given** the user completed the day's plan, **When** the day ends, **Then** their consistency streak increases.
3. **Given** a rest day in the program, **When** it occurs, **Then** the streak is not broken.
4. **Given** the user reaches a milestone, **When** it is achieved, **Then** a short congratulation is shown.

---

### User Story 6 - Learn about the exercise and condition (Priority: P3)

Each exercise page includes a clear demonstration, step-by-step instructions, the purpose of the exercise, common mistakes and when to stop. Short education pieces explain recovery basics (for example pain versus discomfort, rest, icing).

**Why this priority**: It supports "self-learning" but is lower urgency than doing and tracking exercises.

**Independent Test**: A tester opens an exercise and finds the demo, instructions, purpose, mistakes and precautions without leaving the screen flow.

**Acceptance Scenarios**:

1. **Given** an exercise, **When** the user opens its page, **Then** they see a demo, numbered steps, purpose, common mistakes and precautions.
2. **Given** an exercise has a demo video, **When** the user plays it, **Then** it can be slowed down and replayed.

---

### User Story 7 - Share a progress summary with a clinician (Priority: P3)

The patient can export or share a summary of their recovery (sessions, adherence, pain trend) with a therapist or doctor, only when they choose to.

**Why this priority**: Useful for care continuity but not required for self-guided use.

**Independent Test**: A tester generates a summary for a date range and shares it through the phone's sharing options; nothing is shared without that action.

**Acceptance Scenarios**:

1. **Given** the user has session history, **When** they choose "Share summary" and a date range, **Then** a readable summary is produced.
2. **Given** a summary was created, **When** the user has not chosen to share it, **Then** no data leaves their account.

---

### User Story 8 - Physiotherapist creates exercises and programs (Priority: P1)

A physiotherapist signs up as a therapist, is verified, then creates exercises (demo video, instructions, precautions, targets) and builds programs from them. They choose whether each exercise or program is published to all patients or kept private to their own patients.

**Why this priority**: With physiotherapists as the content source, the app has no exercise library or programs without this story.

**Independent Test**: A verified therapist uploads a demo, publishes an exercise, builds a two-exercise program, and a patient account can see and start them.

**Acceptance Scenarios**:

1. **Given** a new therapist account, **When** it has not been verified, **Then** it cannot publish content visible to others.
2. **Given** a verified therapist, **When** they upload a demo video and complete the required fields (instructions, purpose, precautions, difficulty), **Then** the exercise can be published.
3. **Given** a published exercise, **When** the live-feedback reference is generated, **Then** the therapist can review it and mark the exercise as "live feedback available" or "timer only".
4. **Given** a therapist's program, **When** they choose public or private, **Then** public programs appear in the library and private ones are visible only to patients they assign it to.
5. **Given** a therapist edits a published exercise, **When** they save, **Then** patients on programs using it see the updated version with a note of what changed.

---

### User Story 9 - Therapist assigns a program to a linked patient (Priority: P1)

A patient links to their physiotherapist using an invitation code the therapist creates, and accepts the link. The therapist assigns a program with tailored sets, reps and schedule, sees the patient's adherence, pain trend and form quality, and adjusts the plan.

**Why this priority**: This is the main use of therapist accounts and what makes the app useful alongside real treatment.

**Independent Test**: A therapist invites a patient, the patient accepts, the therapist assigns a program, the patient sees it as today's plan, and the therapist sees the resulting sessions.

**Acceptance Scenarios**:

1. **Given** a therapist and a patient, **When** the patient accepts a link invitation, **Then** the link is active and either side can end it at any time.
2. **Given** a linked patient, **When** the therapist assigns a program, **Then** it appears as the patient's active plan with the therapist's name and any notes.
3. **Given** a linked patient, **When** the therapist opens that patient's page, **Then** they see only adherence, pain trend, form quality and session history for what the patient has agreed to share.
4. **Given** a patient who has not linked to a therapist, **When** a therapist tries to open that patient's data, **Then** access is denied.
5. **Given** a patient ends the link, **When** it is removed, **Then** the therapist immediately loses access to that patient's data; assigned programs stay with the patient unless they delete them.
6. **Given** a patient reports severe pain, **When** the patient has opted in to alerts, **Then** the linked therapist is notified.

---

### User Story 10 - Recovery community around exercise (Priority: P3)

Patients choose a unique username, join recovery groups, post encouragement and tips, like and comment on exercises, programs and posts, and see a consistency leaderboard, which they are on by default.

**Why this priority**: These features already exist and support motivation, but recovery works without them.

**Independent Test**: A tester sets a username, joins a group, posts, likes an exercise, comments, and views the consistency leaderboard.

**Acceptance Scenarios**:

1. **Given** a user, **When** they choose a username, **Then** it must be unique and is the only identity shown to other users (no real name, email or health context).
2. **Given** a group, **When** a member posts, **Then** other members can like and reply, and the post can be reported.
3. **Given** a user opts in to the leaderboard, **When** it is shown, **Then** it ranks consistency (days of plan completed) only, and the user can opt out at any time, which removes them from the board.
4. **Given** a comment or post, **When** it is reported or contains blocked content, **Then** it is hidden for review.
5. **Given** a user shares a post, **When** it is created, **Then** it never automatically includes pain levels, notes, condition or session details.

---

### Edge Cases

- A therapist account is suspended: their public exercises and programs are hidden, new assignments are blocked, and existing patient assignments and links continue with the snapshot already assigned, and linked therapists keep access to the summaries their patients chose to share until the patient ends the link (decision 2026-12-07). A therapist account is deleted: their authored content is deleted, links end, and assigned programs stay with patients as snapshots.
- A therapist edits an exercise a patient is mid-way through: the patient finishes the session with the version they started.
- A patient links to several therapists: each sees only what the patient agreed to share with them.
- Someone claims to be a physiotherapist without being one: unverified accounts cannot publish publicly or assign programs.
- A comment or post reveals health details: it can be reported and hidden; users are warned before posting about not sharing personal health information.
- Poor lighting, cluttered background or partial visibility: the app explains the problem and how to fix it instead of giving wrong feedback.
- Several people appear in frame: only the person closest to the centre is tracked, and the user is warned.
- Camera permission denied: the user can still read instructions and log a session manually, with clear explanation of what is lost.
- Low-end phone cannot keep up: the app reduces its feedback rate and tells the user rather than freezing.
- Exercise cannot be judged by camera (for example seated or floor positions out of view): the user is guided to position the phone, or the exercise is flagged as "no live feedback" and offers timer-only mode.
- Session interrupted by a call or app switch: the session pauses and can resume or be discarded; no partial data is lost.
- Offline at session end: the session saves locally and syncs later without duplicates.
- User reports pain in the middle of a set: counting stops immediately.
- User changes or restarts a program mid-way: previous history is retained and not mixed into the new program.
- Account deletion requested: all personal and health data is removed.
- Existing users with dance data: their account continues, dance content is retired as described in Scope (see Migration).
- Time zone change or travel: daily plans and streaks follow the user's local date and do not break unfairly.

## Requirements *(mandatory)*

### Scope of change: what happens to existing features

| Existing feature | Decision | Notes |
|---|---|---|
| Email and Google sign-in, profile, account deletion | **Keep** | Same behaviour; profile gains an optional recovery context (see FR-004) |
| Vertical dance video feed | **Adapt** | Becomes the exercise library, browsed by body area and goal, with demo videos |
| Dance creator uploads, public/private visibility | **Adapt** | Becomes physiotherapist exercise authoring: upload a demo video, add instructions and precautions, publish to everyone or keep private to the author's own patients |
| Pose template generation from uploaded videos | **Adapt** | Reused when a physiotherapist publishes an exercise, to create its live-feedback reference movement; the therapist confirms the result |
| Live AR practice with instructor avatar and scoring | **Adapt** | Becomes live form feedback and rep counting per exercise |
| Hand and finger tracking | **Adapt** | Kept only for hand and wrist rehab exercises |
| Session analytics | **Adapt** | Becomes Progress: pain, adherence, form quality, range of motion |
| Points, levels and badges | **Adapt** | Reduced to gentle adherence milestones, no competitive framing. **Amended 2026-12-09 (owner request, T166):** points, levels and badges are back on the profile in exercise wording, worked out on the server from the person's own sessions and shown only to them; they are never ranked or compared |
| Streaks and weekly challenges | **Adapt** | Becomes consistency streaks and weekly goals tied to the program |
| Reminders | **Keep** | Tied to program schedule |
| Offline save and retry sync | **Keep** | Applies to sessions and pain logs |
| Likes, comments | **Adapt** | On exercises and programs: likes and supportive comments, with moderation and reporting; never attached to pain or health data |
| Community groups, invitations, posts | **Adapt** | Recovery support groups (for example "Knee replacement recovery"); members share encouragement and exercise tips; groups may be run by a physiotherapist |
| Public leaderboard and friends ranking | **Adapt** | Ranks consistency (adherence), never reps, speed or intensity; joined by default with no way to leave in the app (amended 2026-12-09); no pressure to exceed limits |
| Share dance links to other apps | **Adapt** | Exercise and program links can be shared; plus the private clinician summary share (Story 7) |
| Usernames | **Keep** | Used as the display identity in social features instead of real names or health context |
| Dance-specific copy, branding, icon, onboarding | **Replace** | New physiotherapy identity and onboarding |

### Functional Requirements

**Account, onboarding and safety**

- **FR-001**: Users MUST be able to create an account, sign in, sign out and reset their password using the existing sign-in methods.
- **FR-002**: Before first exercise, the system MUST show a not-medical-advice notice and a health-readiness check, and MUST record the user's acknowledgement and its date. The notice and check depend on the account role: a patient sees the not-medical-advice notice and the readiness question; a physiotherapist sees a notice about professional responsibility and patient privacy and is not asked the readiness question.
- **FR-003**: Users MUST be able to review the safety notice again at any time from settings.
- **FR-004**: Users MUST be able to optionally record their recovery context (body area, condition or surgery type, whether a clinician has cleared them) to receive suitable programs. This context MUST be editable and deletable.
- **FR-005**: Every exercise MUST display precautions and who should not perform it before it can be started.
- **FR-006**: During any session users MUST be able to report pain in one tap; the session MUST pause immediately and offer stop, rest or continue.
- **FR-007**: When severe pain or warning symptoms are reported, the system MUST advise stopping and seeking professional help and MUST NOT encourage continuing. "Severe pain" means a reported level of 8 or higher on the 0-10 scale, or the user choosing "severe pain" during a session (threshold to be confirmed by a physiotherapist before release).
- **FR-008**: The system MUST NOT present any output as a diagnosis, prescription or medical assessment.

**Exercise library**

- **FR-010**: Users MUST be able to browse exercises by body area, goal (for example mobility, strength, balance) and difficulty, each chosen from a drop-down, with the three drop-downs side by side at the top of the Exercises tab. Exercises are shown as a full-screen vertical feed (swipe for the next one) that plays the demonstration video and offers like, comment and share, with a button to open the exercise. *(Amended 2026-12-09, owner request: drop-down filters and the feed layout replace the chips, list and name search.)*
- **FR-011**: Each exercise MUST have a demonstration, numbered instructions, purpose, common mistakes, precautions and a difficulty level.
- **FR-012**: Demonstrations MUST be playable at reduced speed and replayable.
- **FR-013**: Exercise content MUST show who authored or reviewed it and when.
- **FR-014**: Exercises MUST be marked as either "live feedback available" or "timer only".

**Live exercise session**

- **FR-020**: The system MUST check that the user is fully visible in camera before counting starts and tell them how to adjust if not.
- **FR-021**: The system MUST count repetitions during a session and update the counter within 1 second of completion.
- **FR-022**: The system MUST show plain-language form cues when movement leaves the exercise's safe range, within 2 seconds.
- **FR-023**: The system MUST distinguish repetitions with good form from those without and report both in the summary. A camera session's summary also shows how the session went over time: segments of a few reps coloured good, OK or needs work, a timeline bar, a form line and the cues shown (older sessions and timer or logged sessions have none). The end-of-session summary shows a form score (good-form reps out of counted reps, 0-100) as a ring with a plain phrase ("Great form", "Good form", "Getting there", "Keep practising"; never a letter grade), the reps, good-form reps, time and range of motion, and a "new personal best" banner when the patient beats their earlier best form score for that exercise. Only camera sessions are scored; timer and logged sessions show their reps and say form is not scored. The patient can reopen the same summary for any past session from their history (T194, T195). There are no points, levels, badges or share card in it.
- **FR-024**: The system MUST offer audio cues so users do not need to watch the screen.
- **FR-025**: Camera images MUST be processed on the device and MUST NOT be stored or uploaded.
- **FR-026**: If the camera is unavailable or permission is denied, users MUST still be able to complete the exercise in timer-only or manual-log mode.
- **FR-027**: Sessions MUST be saved locally first and synced later, without losing or duplicating data.
- **FR-028**: Where an exercise measures it, the system MUST record range of motion for the session.

**Programs and daily plan**

- **FR-030**: Programs MUST be authored by verified physiotherapists; patients cannot create public programs.
- **FR-031**: Users MUST be able to choose, start, pause, restart and switch a recovery program, with past history retained.
- **FR-032**: The Home screen MUST show today's exercises with set and rep targets and completion state.
- **FR-033**: Programs MUST define weekly progression, rest days and per-exercise targets.
- **FR-034**: Users MUST be told before a session if their targets have changed.
- **FR-035**: Missed days MUST be handled without penalty and the user MUST be able to resume or repeat.

**Progress and tracking**

- **FR-040**: Users MUST be able to log pain (0 to 10) and an optional note, and skip it (from 2026-12-10 the Progress tab has no Log pain button, so pain is logged with the in-session pain button). Pain reported with the in-session pain button is saved with that session; no extra pain prompt follows the session. *(Amended 2026-12-09, owner request: the post-session prompt is removed, so people are not asked twice.)*
- **FR-041**: The Progress screen MUST show pain, adherence and form-quality trends over week, month and all time.
- **FR-042**: Users MUST be able to view and delete individual sessions and pain logs. *(Amended 2026-12-10, owner request: the Progress History screen is gone; a patient views a session from Profile > Activity and deletes it from its summary, which also removes the pain logged in it. Standalone pain entries can no longer be created, so there is no separate screen for them; any older ones are removed with account deletion (SC-008).)*
- **FR-043**: The system MUST show a gentle suggestion to consult a clinician if pain trends upward over a defined run of sessions (threshold in Assumptions).

**Reminders and consistency**

- **FR-050**: Users MUST be able to set daily reminders that follow the program's schedule.
- **FR-051**: The system MUST track a consistency streak that does not break on scheduled rest days.
- **FR-052**: The system MUST show milestone messages for adherence, with no ranking against other users.
- **FR-053**: Reminders MUST use neutral, supportive wording and MUST NOT include health details on the lock screen.

**Sharing and data control**

- **FR-060**: Users MUST be able to generate a recovery summary for a chosen date range and share it only through an explicit action.
- **FR-061**: Users MUST be able to export all their data and delete their account and all data.
- **FR-062**: Health and pain data MUST be private to the user by default and MUST NOT appear in logs or analytics events.

**Roles and physiotherapist accounts**

- **FR-090**: Every account MUST have a role of patient or physiotherapist, chosen at sign-up. Physiotherapist accounts MUST be verified before they can publish public content or assign programs. Verification is manual review by an administrator (see research.md R1). An administrator MUST be able to do this review inside the app (list waiting requests, view the private document, verify or reject), without running scripts. An administrator account sees only this review page, not the patient or physiotherapist app, and only accounts with the administrator claim see it.
- **FR-091**: Verified physiotherapists MUST be able to create, edit, publish, unpublish and delete their own exercises, including uploading a demo video. A verified physiotherapist MUST be shown with a tick beside their username on their profile (the My Content page no longer carries a verified banner); the profile's Exercises tab MUST list their exercises as a grid of video previews with a drop-down to show those for Everyone (public) or for My patients only (private), MUST let them open an exercise to edit or delete it (delete asks first), MUST NOT have a Private tab, MUST show each exercise's like and comment counts on its tile, and MUST NOT show the weekly streak, achievements, points, streak figure, Activity tab or a Liked tab and count to a physiotherapist and MUST NOT have a Patients tab (the profile shows only the Exercises grid, with the Patients count in the stats row). *(Amended 2026-12-09, owner request, five times.)*
- **FR-092**: Physiotherapists MUST be able to mark each exercise and program as public or private to their own patients.
- **FR-093**: When an exercise is published, the system MUST generate its live-feedback reference movement and let the therapist review it before it is used for patient feedback.
- **FR-094**: Physiotherapists MUST be able to build programs from exercises with sets, reps, schedule, weekly progression and rest days.
- **FR-095**: Editing a published exercise or program MUST show affected patients what changed and MUST NOT disrupt a session already in progress.

**Therapist-patient link**

- **FR-100**: A patient and a therapist MUST be linked only after the patient accepts an invitation code created by that therapist (there is no linking by username), and either side MUST be able to end the link at any time.
- **FR-101**: Linked therapists MUST be able to assign a program to a patient, with per-patient adjustments to sets, reps and schedule.
- **FR-102**: Linked therapists MUST be able to see only the data categories the patient has agreed to share (adherence, pain trend, form quality, session history); they MUST NOT see anything else, such as private notes, unless the patient chooses. When accepting a link, the patient MUST be asked which categories to share; the default is none. For shared session history the therapist can open the same session summary the patient sees (form score, reps, time, range of motion, how it was done), built only from numbers in the shared row; pain reports and notes are not part of it (T196).
- **FR-103**: Ending a link MUST remove the therapist's access immediately.
- **FR-104**: Patients MUST be able to choose whether linked therapists are alerted about severe pain reports.
- **FR-105**: Therapists MUST NOT be able to find or view any patient they are not linked to.

**Community (adapted from existing features)**

- **FR-110**: Users MUST have a unique username used as their only public identity; real names, emails and health context MUST NOT be shown to other users. A new account's username is set automatically from the name entered at sign-up (made unique if taken) and the person is not asked to choose one; they can change it later in their profile.
- **FR-111**: Users MUST be able to like and comment on public exercises and programs.
- **FR-112**: Users MUST be able to create, join, leave and be invited to recovery groups, and to post and reply within them; group owners (including physiotherapists) MUST be able to remove members and posts.
- **FR-113**: The system MUST let users report comments, posts and members, and MUST hide reported content for review.
- **FR-114**: The leaderboard MUST rank consistency only (days of plan completed), MUST include every person with a username by default (amended 2026-12-09 by the owner, T167; it was opt-in), and MUST NOT rank reps, speed or intensity. The app no longer offers a way to leave it (amended 2026-12-09 by the owner, T170; it was leave-and-rejoin at any time), so everyone with a username is on it, and an older choice to leave (`leaderboardOptIn` `false`) is still honoured. It MUST show only the username and consistency numbers, and it is shown in the Community tab, not on the profile.
- **FR-115**: Posts, comments and shared links MUST NOT automatically include pain levels, notes, conditions or session details.
- **FR-116**: Users MUST be warned before posting that they should not share personal health information.
- **FR-117**: Exercise and program links MUST be shareable to other apps; recipients without the app see a simple page with the exercise name and a link to install.

**Migration and removal**

- **FR-070**: Dance-specific content, templates, scores and badges MUST be retired per a documented migration plan; social data (likes, comments, groups, usernames) MAY be retained where it can be reframed for exercise.
- **FR-071**: Existing signed-in users MUST keep their accounts and see the new onboarding on first launch after update.

**Accessibility**

- **FR-080**: All screens MUST support large text, screen-reader labels and touch targets of at least 48dp.
- **FR-081**: Exercise sessions MUST be usable one-handed and without reading the screen, using audio cues.

### Key Entities *(include if feature involves data)*

- **User profile**: account identity, optional recovery context, safety acknowledgement date.
- **Exercise**: name, body area, goal, difficulty, demo, instructions, purpose, mistakes, precautions, feedback mode, author/reviewer.
- **Program**: name, target audience, duration, weekly structure with exercises, sets, reps, rest days and progression.
- **User program enrollment**: which program a user follows, start date, current week, status (active, paused, completed).
- **Exercise session**: user, exercise, date, reps total, reps with good form, duration, range of motion, pain events, sync state.
- **Pain log**: user, date, level 0-10, optional note, linked session if any.
- **Reminder setting**: time, days, on/off.
- **Consistency record**: streak count, milestones reached.
- **Recovery summary**: generated report for a date range (not stored unless the user saves it).
- **Physiotherapist profile**: verification status, display name, credentials details, public or private content settings.
- **Therapist-patient link**: therapist, patient, status (invited, active, ended), data categories the patient shares, alert preference.
- **Program assignment**: program, patient, assigning therapist, per-patient adjustments, notes.
- **Username**: unique public identity.
- **Group, post, comment, like, report**: community content, each with author username and moderation status.
- **Leaderboard entry**: whether the user has left, and consistency score.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A new user can go from install to completing their first guided exercise in under 5 minutes.
- **SC-002**: Every exercise marked "live feedback available" passes a rep-count check before release: the counted total is within 10% of the number of repetitions a person counted in the demo, with at least 1 counted repetition (so with fewer than 10 the two counts must match exactly). *History: on 2026-12-09 the minimum of 10 recorded repetitions was lowered to 1 on the owner's instruction; a later change the same day (T145) restored 10 after the analysis flagged the removal as a weakening under constitution principle V; on 2026-12-10 the owner instructed removal again. No further reason was given for the change; the analysis finding stays on record in progress.md.*
- **SC-003**: Form cues appear within 2 seconds of the deviation in at least 95% of observed cases.
- **SC-004**: 100% of users must acknowledge the safety notice before their first exercise; 0 sessions can start without it.
- **SC-005**: 100% of pain reports during a session pause the session immediately.
- **SC-006**: At least 80% of test participants can find today's plan and start it within 15 seconds of opening the app.
- **SC-007**: 100% of sessions completed offline appear in Progress after reconnecting, with no duplicates.
- **SC-008**: Account deletion removes all health and session data, verified for every data type.
- **SC-009**: At least 70% of test participants rate the form feedback as "understandable" or better.
- **SC-010**: No camera frame is stored or transmitted in any tested flow.
- **SC-011**: All screens pass an accessibility review for large text, screen-reader labels and touch target size.
- **SC-012**: Among pilot users, at least 60% complete 5 or more planned sessions in their first two weeks.
- **SC-013**: A verified therapist can publish an exercise with a demo and live-feedback reference in under 10 minutes.
- **SC-014**: A therapist can invite a patient and assign a program in under 3 minutes after the patient accepts.
- **SC-015**: 0 cases in testing where a therapist can see data of an unlinked patient or data categories the patient did not share.
- **SC-016**: After a patient ends a link, the therapist loses access within 1 minute in 100% of tests.
- **SC-017**: 100% of tested posts, comments and shared links exclude pain and health details unless typed by the user.
- **SC-018**: Reported content is hidden for review within 1 minute in 100% of tests.

## Assumptions

- Target users are adults recovering from common musculoskeletal injuries or surgery who have been told by a clinician that exercise is appropriate.
- The app is for self-guided use and complements, not replaces, professional care.
- The phone is propped up so the camera sees the user's full or relevant body area.
- The app stays Android only, on the current Firebase backend; iOS is out of scope.
- Existing sign-in, profile, camera and pose detection, offline sync and reminder capabilities are reused.
- A pain trend counts as "sharply upward" when the average pain rises by 2 or more points over 3 consecutive sessions (to be validated with a clinician).
- Exercise content and program medical accuracy will be reviewed by a qualified physiotherapist before release.
- English is the only language at launch.
- Launch covers the full body, so the library depends on physiotherapists contributing content; the product needs enough seed content from reviewed physiotherapists at launch.
- Direct chat between therapist and patient is out of scope; communication is through assigned programs and notes.
- Physiotherapist verification is manual at launch (details decided in planning).
- Content moderation at launch combines user reports with a blocked-word filter and manual review.

## Open Questions

None blocking. The three planning items were resolved in `plan.md` and `research.md` (R1 verification, R10 moderation, R11 therapist tooling). The analysis follow-up decisions were also made: suspended therapists' content is hidden and deleted accounts' content is deleted, links use invite codes only, and the product name is PhysioLens.
