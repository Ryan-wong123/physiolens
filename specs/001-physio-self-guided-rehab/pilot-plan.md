# Pilot measurement plan

**Feature**: `001-physio-self-guided-rehab` | **Task**: T148 | **Written**: 2026-12-09 | **Status**: draft, not yet run

This plan says how the six success criteria that need real people (spec SC-001, SC-006, SC-009, SC-012, SC-013, SC-014) are measured, who collects each one and what counts as a pass. Automated and emulator checks for the other criteria stay in `quickstart.md`. Results go in `progress.md` under T148's pilot entry, with denominators; this file only changes if the method changes.

## Ground rules

- **No product analytics for these measures.** Constitution II and FR-062 keep health and session data out of analytics, so the app has no events for sessions, reps or pain. Every measure below comes from observation, a questionnaire or data the participant chooses to hand over. Do not add analytics events to make measurement easier.
- **No camera recording.** Observers use a stopwatch and the record sheet. Do not screen-record or film the phone during an exercise: the preview shows the participant's body (SC-010 spirit). Screen recording is allowed only on screens without the camera, and only with written consent.
- **Consent first.** Each participant signs a pilot consent form before any session. The form and the participant information sheet go through the same legal review as T147. No pilot session runs before T147's legal sign-off.
- **Pseudonymous records.** The record sheet uses participant codes (P01, P02 … for patients, T01, T02 … for therapists). The key linking codes to people is kept separately by the pilot lead. Record sheets hold no names, emails, conditions or free-text pain notes.
- **Retention.** The owner sets how long record sheets and exports are kept and when they are deleted, before the pilot starts. Record the decision in `progress.md`. This plan does not set a period.
- **Build.** Use one release-candidate build for the whole pilot and record its version code. Content must be the reviewed seed content (T147), not debug `demo-*` exercises.
- **Stopping.** A participant can stop at any time. A severe pain report (FR-007) ends that participant's exercise part of the session; the facilitator follows the app's stop advice and tells the physiotherapist lead.

## Roles

Names are assigned by the owner before the pilot. One person may hold more than one role, except that the facilitator and the observer for a timed task are different people.

| Role | Does |
|---|---|
| Pilot lead | Recruits, holds consent forms and the code key, books sessions, compiles results into `progress.md` |
| Facilitator | Runs the session script, reads the task wording, gives no hints during a timed task |
| Observer | Times tasks with a stopwatch, fills in the record sheet, notes problems |
| Physiotherapist lead | Recruits therapist participants (SC-013, SC-014), checks the exercises used are suitable for the patient participants, is on hand for safety questions |
| Adherence contact | Contacts patient participants on day 14 for SC-012 and receives their export |

## Participants

Proposed numbers (owner to confirm before recruiting):

- **Patient participants**: at least 10 adults who have not used PhysioLens before, with a mix of ages and phone familiarity. Exclusion: anyone told by a clinician not to exercise unsupervised. They take part in SC-001, SC-006, SC-009 and SC-012.
- **Therapist participants**: at least 5 registered physiotherapists, verified in the pilot environment before their session (verification is not timed). They take part in SC-013 and SC-014.

Report every result as "x of n", never as a percentage alone. With these numbers the results show whether the targets are plausible; they are not statistically powered.

## Measures

### SC-001: install to first guided exercise in under 5 minutes

- **Setting**: in person, participant's own Android phone (or a supplied mid-range phone if theirs is unsupported; note which).
- **Start**: participant taps Install on the store page (or opens the downloaded APK for a closed pilot).
- **Stop**: the first exercise session summary screen appears (one set of any guided exercise, timer or live feedback).
- **Includes**: sign-up, safety notice, any onboarding, camera permission, choosing an exercise. Excludes download time over the network (the observer pauses the stopwatch from Install until the app icon appears, and records that time separately).
- **Pass**: all participants under 5:00. Report the median and the slowest time too.
- **Note**: the spec does not say whether "a new user" means every participant or a share of them. This plan uses every participant (the strict reading) and flags the gap for the T145 analysis; the owner may set a share instead, recorded in `progress.md` before the pilot.

### SC-006: find today's plan and start it within 15 seconds

- **Setting**: same session as SC-001, after a 5-minute break. Before it, the facilitator enrolls the participant in a reviewed seed program (or a therapist assigns one) so a plan exists for today.
- **Start**: the participant opens the app from the home screen (app already signed in, fully closed beforehand).
- **Task wording**: "Please start today's exercises."
- **Stop**: the participant taps the start control of the first item in today's plan.
- **Pass**: at least 80% of participants within 15 seconds.

### SC-009: form feedback rated understandable or better

- **Setting**: after the participant has done at least one set of a live-feedback exercise and seen at least one form cue. If no cue appeared, the facilitator asks them to do one more set with a deliberate small mistake shown in the exercise's "common mistakes".
- **Instrument**: one question, asked on paper straight after the set: "How easy was the feedback during the exercise to understand?" 1 Not understandable, 2 Hard to understand, 3 Understandable, 4 Clear, 5 Very clear. Plus an optional comment (kept free of health details; the observer drops any that mention a condition or pain).
- **Pass**: at least 70% of participants answer 3 or higher. Report the full distribution.

### SC-012: 5 or more planned sessions in the first two weeks

- **Setting**: at home, days 1 to 14 after the first session. The participant follows their enrolled or assigned program as they normally would; nobody prompts them apart from the app's own reminders if they turned them on.
- **Data source**: on day 14 the adherence contact asks the participant to use the in-app data export (FR-061) and send the file, or to show the Progress screen so the contact can read the count. The participant may decline; record a decline as "not reported", not as a fail.
- **Count**: sessions completed on days that were planned in their program, from the day of the first session to the end of day 14 (participant's own time zone). Sessions on rest days and repeat sessions on one planned day count once per day. The contact writes down only the count and the number of planned days, then deletes the export.
- **Pass**: at least 60% of reporting participants reach 5 or more. Report how many did not report.

### SC-013: verified therapist publishes an exercise with demo and live-feedback reference in under 10 minutes

- **Setting**: in person, therapist's own phone or a supplied one, therapist account already verified.
- **Preparation**: the therapist chooses an exercise in advance and has a short demo video of the exercise on the phone (recording the demo is not timed; the therapist may record it in the session, with the stopwatch paused).
- **Start**: therapist opens "New exercise".
- **Stop**: the exercise is published with live feedback approved and shows in the library on a second device.
- **Includes**: entering text, attaching the demo, waiting for the reference to be generated, reviewing and approving it.
- **Pass**: all therapist participants under 10:00 (same strict reading as SC-001, same note). Report the reference-generation wait on its own as well.

### SC-014: invite a patient and assign a program in under 3 minutes after the patient accepts

- **Setting**: a therapist participant and a patient participant (or the facilitator acting as patient) in the same room. The therapist already has one published program.
- **Start**: the moment the patient's app shows the link as accepted. The invitation code step before acceptance is observed but not part of the 3 minutes.
- **Stop**: the assigned program appears as today's plan on the patient's phone, with the therapist's name.
- **Pass**: all pairs under 3:00. Record the therapist-side time (start to assignment confirmation) separately, so a slow push can be told apart from a slow workflow.

## Record sheet

One row per participant and measure:

| Field | Example |
|---|---|
| Participant code | P04 |
| Measure | SC-006 |
| Date and build version code | 2026-12-15, 1042 |
| Device model and Android version | Pixel 6a, 14 |
| Time (m:ss) or rating or count | 0:11 |
| Pass for this participant (yes/no) | yes |
| Problems seen (no health details) | looked under Progress first |
| Observer code | O2 |

## Reporting

- The pilot lead adds a dated entry to `progress.md` with, for each criterion: method used, n, result, pass or fail, and anything that went differently from this plan.
- A failed criterion is not reworded or relaxed to pass. Any change to a target goes through the spec and the owner, recorded as a spec amendment, as constitution V requires.
- Problems seen during the pilot become new tasks in `tasks.md`.
