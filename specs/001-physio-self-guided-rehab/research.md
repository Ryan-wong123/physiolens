# Research: Self-Guided Physiotherapy Revamp

Resolves every open technical question for `spec.md`. Each entry: Decision, Rationale, Alternatives.

## R1. Therapist verification (spec Open Question 1)

- **Decision**: Manual review at launch. A therapist submits registration body, licence number and an optional document (private Storage path). An admin reviews and sets the status through an admin-only callable function. Verified status is stored in a server-written record and mirrored as a Firebase Auth custom claim (`therapist: true`). Rules and functions trust only the claim and the server record.
- **Rationale**: Anyone can call Firebase directly (see `SECURITY.md`, in this same folder), so a client-written `role` field must never grant publishing or assignment rights. Manual review needs no external integration and fits a launch with a small number of therapists.
- **Alternatives**: Registry API checks (varies by country, not available for all, can be added later behind the same status field); invitation-only therapist signup (simple, but blocks organic onboarding); self-declared role (rejected, unsafe).

## R2. Roles and privilege escalation

- **Decision**: `users/{uid}.role` is only a sign-up preference (`PATIENT` or `THERAPIST`) and grants nothing. Capability comes from custom claims (`therapist`, `admin`) set only by Cloud Functions. The existing rule that lets the owner write `role` stays, but validated to the two allowed values, and no rule reads it for authorization.
- **Rationale**: Current rules already allow owners to write a `role` field; keeping authorization off that field closes the escalation path without a migration.
- **Alternatives**: Remove `role` from the profile (breaks old clients during rollout).

## R3. Consent-scoped therapist access

- **Decision**: Therapists never read raw patient sessions or pain logs. A Cloud Function maintains one `patientSummaries/{linkId}` document per active link, containing only categories the patient shared. Rules let the linked therapist read that document while `therapistLinks/{linkId}.status == "active"`. When the link ends or a category is turned off, a function deletes or trims the summary.
- **Rationale**: Rules that `get()` raw data per category are costly and brittle. A summary document is a smaller, easily testable access surface, and revocation is immediate because the rule re-checks link status on every read (satisfies SC-016).
- **Alternatives**: Direct rules on session and pain subcollections with per-category `get()` (more rule reads, harder to prove no leakage); therapist-side copy of raw data (violates data minimization).

## R4. Private exercise and program visibility

- **Decision**: Public exercises and programs are readable by any signed-in user. Private ones are readable by the author and by patients holding an access record `exerciseAccess/{exerciseId}_{patientUid}` (or `programAccess`), written only by functions when a therapist assigns a program and removed when the assignment ends.
- **Rationale**: Rules cannot efficiently test membership in a large array; an access document per patient-exercise pair is a single `exists()` check.
- **Alternatives**: `visibleTo` arrays on the exercise (hits size limits, leaks patient ids to readers of the document); copy of exercises into the patient's account (duplicates media, breaks edit propagation).

## R5. Program edits versus in-progress plans

- **Decision**: Enrollments store a snapshot of the program schedule and the exercise versions it references. A therapist's change creates a new program `version`; patients are told and the assignment moves to the new version at the next day boundary. A session already started keeps the exercise version it began with.
- **Rationale**: Prevents silent changes mid-session (spec FR-095) and keeps history reproducible.
- **As built (Phase 6, self-started programs)**: the app finds a newer published version whose targets differ, shows what changed (`ChangeNoticeDialog`) and moves only when the person accepts, never mid-session; "Later" keeps the current plan and the banner. Moving creates a new enrollment from the new version with the *original* start date and ends the old one, so the person keeps their place and the rules need no schedule edits (self enrollments allow status-only updates). Therapist assignments (Phase 7) are moved by a function at the day boundary as decided above.
- **Alternatives**: Live references to the latest exercise (simpler, but changes the plan unexpectedly).

## R6. Live rep counting and form feedback

- **Decision**: Add an `exercise` package with three pure Kotlin units on top of existing MediaPipe pose landmarks: `RepCounter` (state machine on a smoothed primary joint-angle signal with up and down thresholds and minimum rep time), `FormRuleEvaluator` (joint-angle range rules with plain-language cues and severity) and `RangeOfMotionTracker` (peak minus trough of the primary angle per rep). Rules and thresholds come from the exercise's reference file (see `contracts/exercise-reference-format.md`). The existing pose template similarity is kept as a secondary signal for timing and smoothness.
- **Rationale**: Dance scoring compared whole-body trajectories; rehab needs interpretable joint angles that a therapist can adjust and a patient can understand. Pure units are testable with recorded landmark fixtures.
- **Alternatives**: Train a rep classifier (needs data, hard to explain); reuse only similarity scoring (poor at counting, poor cue quality).

## R7. Reference generation and therapist review

- **Decision**: On publish, the existing template-generation worker produces a pose track from the demo video. A new step proposes a primary joint, thresholds and form rules by analysing the track's angle signal. The therapist reviews them in an authoring screen (angle chart with draggable thresholds, rep preview) before the exercise can be marked "live feedback available". If the proposal is unusable, the exercise stays "timer only".
- **Rationale**: Reuses the video pipeline and keeps a human clinician responsible for what counts as correct form.
- **Alternatives**: Fully manual thresholds (slow for therapists); fully automatic (unsafe, no clinical review).

## R8. Dancer-tracking components

- **Decision**: Keep pose and holistic landmarkers. For single-person rehab, replace the multi-dancer selection UI with "track the person closest to centre". Leave ByteTrack and the YOLO person detector in place at first, and review removal in a later cleanup task.
- **Rationale**: Minimizes risk and keeps the reference-generation path working while behaviour changes elsewhere.
- **Alternatives**: Remove tracking now (large change with little user-facing gain).

## R9. Consistency instead of points

- **Decision**: Replace `rewardsFromSession` with `consistencyFromSession`, which computes day completion against the active enrollment's schedule, the streak (rest days do not break it), the weekly goal and milestone messages. Points, levels and badges are retired. `leaderboardStats` holds consistency only and exists only for users who opted in.
- **Rationale**: Matches FR-051, FR-052 and FR-114. Reuses the transaction-per-session approach and anti-abuse clamps already in `functions/rewards.js`.
- **Alternatives**: Keep points but hide them (would leave unused, competitive data).

## R10. Moderation (spec Open Question 2)

- **Decision**: Reports are written to `reports/{reportId}`. A function hides the target (`hidden: true`) immediately on the first report from a group owner or therapist author, or after 3 distinct reporters otherwise, and also applies a blocked-word filter on create. Admins review hidden items through an admin-only callable (restore or delete). Target review time: 48 hours. Reviewer is the product owner or a delegate holding the `admin` claim.
- **Rationale**: Fast automatic containment with a human decision, using only existing Firebase pieces.
- **Alternatives**: Third-party moderation service (cost, extra data sharing, unneeded at launch); no moderation (unacceptable for health topics).

## R11. Therapist tooling surface (spec Open Question 3)

- **Decision**: Android app only. Therapist mode shows extra screens (My Content, My Patients, Patient detail, Verification status) based on the verified claim. No web dashboard at launch.
- **Rationale**: Constitution limits the platform to Android; a single codebase and auth model keeps scope controlled. Tablet-friendly layouts are an optimization, not a requirement.
- **Alternatives**: Web dashboard on Firebase Hosting (higher effort, second front end, more attack surface).

## R12. Safety acknowledgement enforcement

- **Decision**: Store `users/{uid}/consents/safety` with version and server time. The client gates exercise start on it; rules also require it to exist before an exercise session or pain log is created.
- **Rationale**: Gives a server-verifiable guarantee for SC-004 beyond UI gating.
- **Alternatives**: Client-only flag (bypassable).

## R13. Pain alerts to therapists

- **Decision**: A function triggers on severe pain reports (level 8 or higher, or an in-session "stop, severe pain" event) and, if the patient opted in and the link is active, sends a neutral push to the therapist ("A linked patient reported a pain alert") with the patient's username and no health details. Rate limited per patient.
- **Rationale**: Honors consent (FR-104) and constitution principle II, since notification payloads can appear on lock screens.
- **Alternatives**: Include the pain value in the push (leaks health data).

## R14. Export and delete

- **Decision**: Export runs on the device: the app reads the user's own documents and Room data, writes one JSON file and offers the system share sheet. Delete extends the existing `deleteUserData` function to cover new collections and to end therapist links.
- **Rationale**: All data is owner-readable already; no server-side export endpoint is needed. Extending the existing delete function is the lowest-risk path.
- **Alternatives**: Server export via signed URL (new surface to secure).

## R15. Migration of dance data

- **Decision**: Phased and non-destructive first.
  1. Release the new app with new collections; old collections stay readable but unused.
  2. A one-time admin script archives and then deletes `danceLibrary` content, likes and comments on dances, `danceLearningSessions`, points, session rewards, challenges and dance media; keeps `users`, `usernames`, groups, memberships, group posts and invites.
  3. `leaderboardStats` are recomputed as consistency stats for opted-in users only.
  4. Rules for retired collections are removed after the script has run.
  A Room migration drops the old dance session table; sessions not yet synced are discarded after the user is told.
- **Rationale**: Keeps users and community data, removes content that no longer fits, and allows rollback until step 2.
- **Alternatives**: Delete everything at release (irreversible); migrate dance data into exercises (no meaningful mapping).

## R16. Charts and new dependencies

- **Decision**: Draw pain, adherence and form-quality trends with the existing custom Compose chart code. No new Gradle dependencies are planned.
- **Rationale**: Avoids dependency review and licence work; `analytics` already contains timeline charts.
- **Alternatives**: Charting library (faster, but adds dependency and size).

## R17. Verification tooling availability

- **Decision**: Plan on four layers: JVM unit tests (rep counting, form rules, summaries, Room), Functions jest tests, Firestore and Storage rules tests on the emulator (`rules-tests/`), and instrumented or UI tests plus `scripts/a11y.py` for accessibility. Before implementation, confirm Java 17, Node, the Firebase emulator and an Android emulator are present and record anything missing.
- **Rationale**: AGENTS.md forbids claiming checks that cannot run. Repo already has all four test locations.
- **Alternatives**: none; gaps will be recorded as open verification items.

## R18. Decisions made after analysis (2026-12-07)

- **Suspended or deleted therapists**: suspension hides public content and blocks new assignments; existing assignments continue from their snapshots. Account deletion deletes authored content and ends links. Patients keep assigned snapshots.
- **Linking**: invite code only; the patient chooses shared categories when accepting.
- **Product name**: PhysioLens (strings only; application id unchanged).
- **Suspension and patient data access**: suspension does not change access to consent-scoped summaries; only the link status and the patient's choices do. A patient who is worried can end the link at any time.
