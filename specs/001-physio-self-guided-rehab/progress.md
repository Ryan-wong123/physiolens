# Progress log: Self-Guided Physiotherapy Revamp

Evidence for `tasks.md`. Status words: passed, failed, blocked, not run.

## 2026-12-07 - Phase 1 Setup

### T001 Tooling (passed; gaps listed)
| Tool | Result |
|---|---|
| Java | 17.0.12 (project default, JAVA_HOME) |
| JDK 21 | Android Studio bundled JBR 21.0.10; needed because firebase-tools 15 refuses Java below 21 |
| Node / npm | v22.14.0 / 11.1.0 (matches functions `engines` 22) |
| Python | 3.14.0 |
| Gradle | wrapper `./gradlew`; Android SDK at `%LOCALAPPDATA%\Android\Sdk` (platforms 30-36), `local.properties` created locally (gitignored) |
| Firebase CLI | not on PATH; used `rules-tests/node_modules` copy via `npm test` |
| adb | 1.0.41, no device attached |
| Android emulator | binary present, **no AVD defined** |

Open verification gaps: (1) no Android device or AVD, so instrumented/UI tests, a11y and T003 cannot run; (2) rules tests need JDK 21 on the machine, set `JAVA_HOME` to JDK 21 for that command only; (3) `functions` tests run with `node --test`, not jest.

### T002 Baseline before any change (passed)
| Check | Command | Result |
|---|---|---|
| Android unit tests | `./gradlew :app:testDebugUnitTest` | exit 0, 749 tests, 0 failures, 0 errors, 0 skipped (count from `app/build/test-results`) |
| Functions tests | `cd functions && npm test` | exit 0, 174 pass, 0 fail |
| Rules tests | `cd rules-tests && npm test` (JDK 21) | exit 0, 65 pass, 0 fail |

### T003 Pose pipeline measurement (passed, with caveats)
Device: Samsung SM-A576B, Android 16, arm64-v8a, 11.7 GB RAM. This is a mid-range phone and **not** a low-end baseline; treat the figures as a best case for supported devices. App: existing debug build, dance practice screen (`DanceARPracticeScreen`), second feed video ("yhh"), tester in front of the front camera. Method: `adb` sampling plus a temporary timing log in `PracticeViewModel.onCameraFrame` (removed afterwards; verified no `T003` text remains and the repository diff is empty).

| Metric | Result |
|---|---|
| Detection frames per second (live camera, person in view) | 9.3, 9.6 and 10.5 fps over three 5 s windows (about 10 fps) |
| Per-frame detection latency (holistic detect call, camera thread) | average 76.2 and 80.5 ms in steady state, worst frame about 600 ms |
| First frame after opening the screen | 49 s on the first run after a fresh install (model and GPU delegate load); not seen again |
| App CPU while tracking | 75-100% typical (about one core of eight), one spike to 203% |
| UI frame time | 50th 10-11 ms, 90th 14-18 ms; 3.0-3.3% janky frames; 99th percentile up to 150 ms |
| Battery temperature | about 34 C, no throttling seen |
| App memory | about 1.09 GB PSS |

Implications for targets (used by T143 and plan.md): the current pipeline sustains about 10 detections per second on this device, so a rep counter needs to work from roughly 10 samples per second and cue latency of 2 s (SC-003) is achievable; a 1 s rep counter update (SC-002) is achievable only if rep state is updated per detection and smoothed over a few samples. Low-end devices will be slower and must be measured separately in T143.

Limits: measured pre-start with the live tracker running (same per-frame call as in-session); the session itself auto-ended during earlier runs because the demo video is short; the timing log windows include a person at close range. Side effects: two practice sessions saved +50 points each to the tester's account (dance-era test data, retired in Phase 13).

Earlier runs on the first video and with no person in frame (CPU 89-218%, 3% janky frames) are consistent with the above.

Observed existing defect (dance era, not caused by this work): after a completed practice session, the results screen ("New personal best!") stopped responding. Android reported "Input dispatching timed out ... 10000ms" at 22:56, the app used about 113% CPU while idle on that screen, and the freeze happened again on Back. The cause was not captured (no stack trace without root). It did not reproduce on later runs. Candidate for the retired results and rewards flow; no action planned unless it recurs in the new session summary.

### T004-T006
- T004: `Package.kt` added in `exercise/`, `program/`, `progress/`, `safety/`, `therapist/`; `./gradlew :app:compileDebugKotlin` exit 0 afterwards.
- T005: README placeholders in `app/src/test/resources/pose-fixtures/` and `functions/test/support/`.
- T006: `.gitignore` already covered `keystore.properties`, `.env*`, `.firebase/`; added `*-debug.log`, `.runtimeconfig.json`, `/emulator-data/`, `/.firebase-emulator-data/`; verified with `git check-ignore`.
