# Brief: Chorevo (dance-learning app with AI pose feedback)

Read AGENT_BRIEF.md first: its tools, rules and final report all apply.
This brief replaces the generic "what to check" list with Chorevo's features.

## Ground rules
- Sign up with `success+<persona>@simulator.amazonses.com` (min 8-char password). Do NOT use
  "Continue with Google" (no Google account on the emulator): note it only if it crashes.
- Backend is a shared Firebase project. Prefix everything you create with `QA-<persona>-`
  (comments, group names, upload titles) and make uploads **private**.
- Never use Settings -> Delete account, and never touch other users' content.
- The emulator has a virtual camera, not a person: pose scores will be low or empty. Judge
  whether the practice screen behaves sensibly (permission prompt, camera preview, avatar,
  no crash, can exit), not whether the score is accurate.
- Budget is about 30 actions: do the flows in order, skip ahead if one is blocked.

## Flows (in priority order)
1. **Onboarding and auth**: 3-page welcome carousel (Skip and "Get started"), then Create
   Account. Try a 5-char password and a malformed e-mail first (error messages should be
   inline and clear), then a valid sign-up. Check "Forgot password?" accepts an e-mail.
2. **Home feed**: vertical video feed plays; swipe to the next video; like (button and
   double-tap), open Comments and post `QA-<persona>-hello`; tabs For You / Trending / New;
   search a word with a typo (e.g. "slasa"); tap a category chip, then tap it again to
   clear; search for nonsense and check the empty state with "Clear filters".
3. **Practice (pose detection)**: tap "Practice" on a dance, then Start Practice. Grant or
   deny the camera permission (try both across runs if you can: denying must not trap you).
   Check the camera preview, instructor avatar, any score/combo UI, then leave with Back
   and with the on-screen control. Check the results screen / grade if you reach one, and
   that the session appears afterwards under Profile -> Activity.
4. **Upload (chore creation equivalent)**: tap the raised "+" button. Walk the upload steps:
   pick a video (the emulator may have none: report that, and what the empty state says),
   fill title / description / dance type, set visibility **Private**, step back through the
   steps with Back (state should be kept), leave one required field empty and try to continue.
5. **Profile and Settings**: stats row, tabs (Uploads, Private, Liked, Activity, Learners),
   Weekly Challenges, achievements. In Settings switch Appearance Dark -> Light, leave and
   re-open to confirm it stuck; toggle Notifications and open the reminder time picker.
6. **Groups and Score**: open the Score (leaderboard) tab, then Groups: browse, open a
   group, check empty states. Create a group only if easy: `QA-<persona>-group`.
7. **Navigation**: the floating bottom bar hides on sign-in and practice; Back from each tab
   returns Home, from Home leaves the app. Rotate/background and return during practice
   and during upload.

## Look especially for
Crashes and ANRs, endless shimmer placeholders, dark/light contrast problems, text cut off
at your persona's font size or in your language, controls hidden behind the floating bottom
bar or keyboard, back-button traps, and unclear error messages when offline or on a slow
network.
