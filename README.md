# PhysioLens

PhysioLens is an Android app for self-guided physiotherapy, built with Kotlin
and Jetpack Compose. Patients do their home exercises with live, on-device form
guidance, follow a recovery program, log pain and track progress. Verified
physiotherapists create exercises and programs, link with patients and assign
programs to them.

The requirements, design and task list are in
[`specs/001-physio-self-guided-rehab/`](specs/001-physio-self-guided-rehab/)
(`spec.md`, `plan.md`, `tasks.md`, `quickstart.md`). They are the single source
of truth; this README only explains how to build, test and set up the project.

> Kotlin package: `com.example.physiolens` (Gradle `applicationId` stays `com.example.chorevo`; see `specs/001-physio-self-guided-rehab/plan.md` Structure Decision)  
> Module: `:app`  
> Min SDK: `26`  
> Compile / Target SDK: `36`

PhysioLens is not a medical device and gives no diagnosis. Onboarding asks for
clinician clearance, and the app stops a session when the patient reports pain
(see the spec, User Story 3).

## What the App Does

- **Patients** sign in, confirm the safety notice, choose the body areas they
  are recovering, then do exercises with live form feedback (or a timer when
  the camera isn't used). They follow a program day by day, log pain, review
  their progress, get reminders, and can share a summary with a linked
  physiotherapist or export their data.
- **Physiotherapists** submit their licence details for verification. Once
  verified, they write exercises (with a demo video and a reference movement)
  and programs, invite patients, assign and adjust programs, and see only the
  data each patient chooses to share.
- **Everyone** can browse the public exercise library, comment on and like
  exercises and programs, join recovery groups, report content and opt in to
  the consistency board.

## Main Features

Each feature maps to a user story in `spec.md`.

| Feature | User story | Main packages |
|---|---|---|
| Exercise with live form guidance (camera pose detection on the phone, audio cues, pain stop) | US1 | `exercise`, `posedetection`, `safety` |
| Personal recovery programs and today's plan | US2 | `program` |
| Safe onboarding: safety notice, recovery context, pain-stop flow | US3 | `safety`, `firebase` |
| Pain logging and recovery progress | US4 | `progress` |
| Reminders and consistency streaks | US5 | `notification`, `progress` |
| Exercise library, detail and demo playback, education cards | US6 | `exercise` |
| Share a progress summary with a clinician, export my data | US7 | `progress`, `therapist` |
| Therapist verification, exercise and program authoring | US8 | `therapist` |
| Patient links and program assignment | US9 | `therapist`, `program` |
| Recovery community: groups, comments, reports, consistency board | US10 | `community`, `leaderboard` |

Notifications use Firebase Cloud Messaging. Exercise sessions and pain logs
are saved on the phone first (Room) and synced when online, so a session or
pain log is never lost offline.

## Project Structure

```text
.
├── .github/workflows/         android.yml, firebase.yml (CI and Firebase deploy)
├── app/                       the Android app (single module)
│   └── src/
│       ├── main/
│       │   ├── assets/        MediaPipe and YOLO model files
│       │   ├── java/com/example/physiolens/
│       │   └── res/
│       ├── test/              JVM unit tests
│       └── androidTest/       instrumented tests
├── functions/                 Cloud Functions (Node.js) and their tests
├── rules-tests/               Firestore and Storage rules tests (emulator)
├── scripts/admin/             admin CLI: therapist verification, moderation queue
├── scripts/migrate-dance/     one-off migration of the retired dance data (Phase 13)
├── public/                    Firebase Hosting: share pages, invite page, account deletion page
├── specs/001-physio-self-guided-rehab/   spec, plan, tasks, contracts, security notes
├── firebase.json, firestore.rules, firestore.indexes.json, storage.rules
└── gradle/, build.gradle.kts, settings.gradle.kts, gradlew
```

## Code Organization

The main source package is `app/src/main/java/com/example/physiolens/`.

### Entry points

- `PhysioLens.kt`: Application class. Initializes Firebase and installs the
  App Check debug provider in debug builds.
- `MainActivity.kt`: hosts the Compose UI and starts the top-level router.

### Packages

- `core/`: navigation routes, app-level UI state, camera and video player
  helpers, Room database, Hilt modules, telemetry.
- `exercise/`: exercise library, detail, live session controller, pose
  detector, audio cues, education cards.
- `program/`: programs, enrollments, schedule resolver, today's plan.
- `progress/`: pain logs, consistency streaks, progress screen, data export.
- `safety/`: safety notice, recovery context, pain-stop flow.
- `therapist/`: verification, exercise and program authoring, reference
  generation worker, patient links, program assignment.
- `community/`: groups, comments, reports and moderation.
- `leaderboard/`: the opt-in consistency board.
- `notification/`: reminders, notification channels, push tokens, settings.
- `firebase/`: sign-in, onboarding, profile, usernames.
- `posedetection/`: MediaPipe integration, pose templates, tracking and
  comparison.
- `ui/theme/`: Compose colors, typography and theme.

**Removed:** the dance packages left over from the app's earlier version
(`danceactivity/`, `dancelibrarylist/`, `analytics/`, `weeklychallenge/`,
`videouploads/`, the dance leaderboard and the 3D instructor avatar) were
deleted by `tasks.md` T134. `core/database/AppDb` version 8 drops the old
`dance_sessions` table and tells the person once if unsynced dance sessions
were discarded (T153). The matching functions and rules go with T135 and T136,
after the dance data migration.

## Important Files

- `app/build.gradle.kts`: Android config, SDK versions, dependencies, build
  types and test settings.
- `gradle/libs.versions.toml`: dependency and plugin version catalog.
- `app/src/main/AndroidManifest.xml`: permissions, receivers, services and
  the launcher activity.
- `app/google-services.json`: Firebase configuration needed at runtime.
- `firestore.rules`, `storage.rules`, `firestore.indexes.json`: Firebase
  security rules and indexes (see Firebase Setup).
- `.github/workflows/android.yml` and `firebase.yml`: CI (see CI).
- `DEPLOYMENT.md`: deploying Firebase by hand and the full Play Store release
  checklist.
- `specs/001-physio-self-guided-rehab/SECURITY.md`: how the app protects
  users and data, and known limitations.
- `coding_guidelines.md`: coding conventions for this repository.

## Build Requirements

To build and run the project, you need:

- Android Studio
- Android SDK
- JDK 17 for CI-compatible local builds
- a Firebase project with Auth, Firestore, and Storage enabled
- `app/google-services.json` configured for `com.example.chorevo`

The project currently uses:

- Java source/target compatibility: `11`
- Kotlin JVM target: `11`
- CI Java version: `17`

## How to Build

### Android Studio

1. Open the repository root in Android Studio.
2. Sync Gradle.
3. Ensure `app/google-services.json` is present.
4. Run the `app` configuration on an emulator or Android device.

### Command line

#### Windows

```bash
gradlew.bat assembleDebug
```

#### macOS / Linux

```bash
./gradlew assembleDebug
```

To assemble both debug and release builds:

#### Windows

```bash
gradlew.bat assembleDebug assembleRelease
```

#### macOS / Linux

```bash
./gradlew assembleDebug assembleRelease
```

## How to Test

### Unit tests

#### Windows

```bash
gradlew.bat testDebugUnitTest
```

#### macOS / Linux

```bash
./gradlew testDebugUnitTest
```

### Instrumentation tests

#### Windows

```bash
gradlew.bat connectedDebugAndroidTest
```

#### macOS / Linux

```bash
./gradlew connectedDebugAndroidTest
```

Instrumentation tests require an emulator or physical device.

## CI

GitHub Actions workflows:

- `.github/workflows/android.yml`: the app (jobs below).
- `.github/workflows/firebase.yml`: Cloud Functions, rules and migration
  tests, then the Firebase deploy on `main` (see Automatic Firebase deploys).
- `.github/workflows/ios.yml`: builds the `shared/` Kotlin module and the iOS
  app for the simulator. iOS is out of scope for PhysioLens; the workflow is
  left as is.

`android.yml` runs on every pull request (not on pushes). `firebase.yml`
runs its tests on every pull request and on pushes to `main`.

### CI jobs

1. `unit-tests`
   - runs `testDebugUnitTest`
2. `integration-tests`
   - runs `connectedDebugAndroidTest` on an Android emulator
   - depends on `unit-tests`
3. `build`
   - runs `assembleDebug assembleRelease`
   - depends on both test jobs

### CI environment

- runner: `ubuntu-latest`
- JDK: `temurin 17`
- emulator API level: `29`
- emulator architecture: `x86_64`

## Build Artifacts

### Local outputs

Generated APKs are placed under:

```text
app/build/outputs/apk/
```

Example:

```text
app/build/outputs/apk/debug/app-debug.apk
```

### CI-uploaded artifacts

Each Android CI run uploads (kept 3 days; an upload that fails, for example because the account's artifact storage is full, doesn't fail the build):

- `physiolens-debug-apk`: the debug APK, installable for testing.
- `physiolens-release-apk`: the release APK. It is signed and installable only
  when the release signing secrets are set (see Setup for Release); otherwise
  it is `app-release-unsigned.apk`, which Android won't install.
- `physiolens-release-aab`: the signed App Bundle for Google Play (only when
  the signing secrets are set).
- `instrumented-test-results`: emulator test reports (only when tests fail).

## Setup for Release

The full release checklist (keys, Firebase, Google Cloud, GitHub and Play
Console steps, including the Data safety answers) is in
[DEPLOYMENT.md](DEPLOYMENT.md). The signing setup in short:

Release builds are signed with your **upload key**. Without it, the release
build is left unsigned. The key and its passwords are never committed:
`*.jks`, `*.keystore` and `keystore.properties` are gitignored.

### 1. Create your upload key (once)

```bash
keytool -genkeypair -v -keystore physiolens-upload-key.jks -alias upload \
  -keyalg RSA -keysize 2048 -validity 10000
```

Keep the `.jks` file and its passwords somewhere safe, such as a password
manager. Never commit them. If you lose the key, you have to ask Google to
reset the upload key.

### 2. Build signed releases on your computer

Copy `keystore.properties.example` to `keystore.properties` in the project
root and fill in your passwords (and the path to the `.jks`). Then:

```bash
./gradlew assembleRelease   # signed, installable APK: app/build/outputs/apk/release/
./gradlew bundleRelease     # App Bundle for Play:     app/build/outputs/bundle/release/
```

### 3. Let CI sign releases

In GitHub, go to **Settings → Secrets and variables → Actions** and add:

| Secret | Value |
|---|---|
| `RELEASE_KEYSTORE_BASE64` | output of `base64 -w0 physiolens-upload-key.jks` (macOS: `base64 -i physiolens-upload-key.jks`) |
| `RELEASE_KEYSTORE_PASSWORD` | the keystore password |
| `RELEASE_KEY_ALIAS` | `upload` |
| `RELEASE_KEY_PASSWORD` | the key password |

From then on, the CI build job produces a signed, installable release APK and
a signed `physiolens-release-aab` you can upload to Play. The key only exists on
the build machine during the build and is deleted afterwards. Pull requests
from forks don't get secrets, so their builds stay unsigned.

### 4. Play App Signing and fingerprints

When you set up Play Console, turn on **Play App Signing**: Google signs the
app for users with its app signing key, and your key stays the upload key.
Then add the SHA-1 and SHA-256 fingerprints of **both** keys:

- to the Android app in the Firebase console (Google sign-in and App Check
  need them), and
- to `public/.well-known/assetlinks.json` (App Links for shared exercise,
  program and invite links), then deploy Hosting.

Your upload key's fingerprints:

```bash
keytool -list -v -keystore physiolens-upload-key.jks -alias upload
```

Google's app signing key fingerprints are in Play Console → Test and release →
App integrity → App signing.

The other steps before publishing (application ID, App Check enforcement, API
key restrictions, Data safety, privacy policy, testing the release build) are
in the release checklist in [DEPLOYMENT.md](DEPLOYMENT.md).

## Firebase Setup

1. Create a Firebase project.
2. Register an Android app with package name `com.example.chorevo`.
3. Download `google-services.json`.
4. Place it at `app/google-services.json`.
5. Enable:
   - Authentication
   - Firestore Database
   - Storage

### Google Sign-In fingerprint setup

Firebase Authentication with Google sign-in requires your Android app certificate fingerprint to be registered in Firebase. Without the correct SHA values, Google sign-in commonly fails with OAuth or client ID related errors.

#### Where to add the fingerprint in Firebase

1. Open Firebase Console.
2. Go to your project.
3. Click `Project settings`.
4. Under `Your apps`, select the Android app `com.example.chorevo`.
5. Click `Add fingerprint`.
6. Paste the `SHA-1`.
7. Paste the `SHA-256`.
8. Save.
9. Re-download `google-services.json`.
10. Replace `app/google-services.json`.

#### How to get the fingerprints

In Android Studio:

1. Open the `Gradle` panel.
2. Go to `Tasks`.
3. Open `android`.
4. Run `signingReport`.

Or from the project root in a terminal:

```powershell
.\gradlew.bat signingReport
```

You will see output similar to:

```text
Variant: debug
SHA1: ...
SHA-256: ...
```

#### Which fingerprints to use

- For local testing, add the `debug` fingerprint values.
- For release builds, also add the `release` fingerprint values.
- If you use Google Play App Signing, also add the Play signing certificate fingerprint from Play Console.

#### Important

- After adding fingerprints in Firebase, always download a fresh `google-services.json` again.
- Make sure the new file replaces the existing file at `app/google-services.json`.

#### Share links opening the app (App Links)

Share links (`https://chorevo-dea05.web.app/exercise/...`, `/program/...`) and invite links (`/join/...`) open the app directly only on builds whose signing certificate is listed in `public/.well-known/assetlinks.json`:

1. Copy the `SHA-256` value from `signingReport` (see above).
2. Add it to the `sha256_cert_fingerprints` array in `public/.well-known/assetlinks.json` (keep the file UTF-8).
3. Deploy Hosting: `firebase deploy --only hosting`.
4. Reinstall the app, or run `adb shell pm verify-app-links --re-verify com.example.chorevo`.

Builds signed with an unlisted key (including CI's per-run debug key) still open links, through the app chooser or the browser page.
- If the fingerprint is missing or wrong, Google sign-in may fail even if the app builds correctly.


### Firestore indexes

Composite indexes are defined in `firestore.indexes.json`, and Firestore's
automatic single-field indexes cover every other query. Deploy them after
creating or switching Firebase projects:

```bash
firebase login
firebase deploy --only firestore:indexes --project YOUR_FIREBASE_PROJECT_ID
```

| Collection | Fields | Used by |
|---|---|---|
| `exercises`, `programs` | visibility, status, hidden, bodyArea | the public library (published, public, not hidden), filtered by body area |
| `comments` | hidden, createdAt | comments under an exercise or program, oldest first |
| `posts` | hidden, createdAt descending | group posts, newest first |
| `replies` | hidden, createdAt | replies to a post |
| `groups` | visibility, memberCount descending; visibility, nameLower | group list and group search |

Collection-group field overrides on `uid` (likes, members, comments, posts,
replies) and `posts.kind` support account deletion and "my likes and groups"
queries.

**Deploy order:** this index file no longer includes the old dance indexes.
Don't deploy it to a project that still runs the dance code (before `tasks.md`
T134 and T135): the CI deploy uses `--force`, which deletes indexes missing
from the file.

### Firestore and Storage security rules

The rules are in `firestore.rules` and `storage.rules`. They are the
authoritative copy: don't paste rules into the Firebase Console. The rules
tests in `rules-tests/` run them against the Firebase emulator (see How to
Test), and the rules a client may rely on are listed in
`specs/001-physio-self-guided-rehab/contracts/`.

```bash
# Firestore rules go last, after functions and indexes (see DEPLOYMENT.md)
firebase deploy --only storage --project YOUR_FIREBASE_PROJECT_ID
firebase deploy --only firestore:rules --project YOUR_FIREBASE_PROJECT_ID
```

### Admin tasks

Therapist verification and the moderation queue are handled with the scripts
in `scripts/admin/` (there is no admin app). They need an authorized admin's
credentials; see `specs/001-physio-self-guided-rehab/quickstart.md`.

## Pose Landmark Models

All pose detection runs on the phone; camera frames never leave it. The model
files are in `app/src/main/assets/`:

- `pose_landmarker_full.task`: live form feedback during an exercise
  (`exercise/ExercisePoseDetector.kt`).
- `pose_landmarker_lite.task`, `pose_landmarker_full.task`,
  `pose_landmarker_heavy.task`, `holistic_landmarker.task` and
  `person_detector_yolo.tflite`: used by `posedetection/VideoPoseTemplateGenerator.kt`,
  which turns a therapist's demo video into the reference movement that live
  feedback compares against (`therapist/ExerciseReferenceWorker.kt`). The
  generator ignores face output: it never stores, scores, draws or uploads
  face landmarks.

## Permissions Used

| Permission | Why |
|---|---|
| `CAMERA` | live form feedback (optional: timer mode works without it) |
| `INTERNET` | Firebase |
| `POST_NOTIFICATIONS` | reminders and therapist or community notifications |
| `SCHEDULE_EXACT_ALARM`, `RECEIVE_BOOT_COMPLETED` | the daily reminder at the time the user picks, kept after a restart |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC` | analysing a therapist's demo video in the background ("Preparing live feedback") |

Camera features work best on a real device.

## Tests

| Suite | Command | Needs |
|---|---|---|
| App unit tests | `./gradlew testDebugUnitTest` | JDK 17 |
| Instrumented tests | `./gradlew connectedDebugAndroidTest` | emulator or device |
| Cloud Functions | `cd functions && npm ci && npm test` | Node 22 (in-memory fakes, no emulator) |
| Firestore and Storage rules | `cd rules-tests && npm ci && npm test` | Node 22, JDK 21 (starts the Firebase emulators) |
| Dance data migration | `cd functions && npm run test:migration` | the rules-tests install, JDK 21 (starts its own emulators) |

The test plan per user story is in `specs/001-physio-self-guided-rehab/tasks.md`.

## Notes

- The app is a single Android module; Hilt is used for dependency injection.
- Firebase App Check's debug provider is enabled in debug builds.
- Release builds use R8 (minify and resource shrinking); keep rules are in
  `app/proguard-rules.pro`.

## Automatic Firebase deploys

`.github/workflows/firebase.yml` runs the Cloud Function tests, the Firestore
and Storage rules tests and the migration tests on every pull request and
push to `main`. On pushes to `main` it then deploys Firestore indexes, Storage rules,
Cloud Functions and Hosting, runs `functions/scripts/backfill.js`, and deploys
the Firestore rules last. The backfill (safe to repeat) removes email
addresses that older app versions stored on profiles, and still fills fields
on the old dance documents; that dance part goes with the dance functions
(`tasks.md` T135).

The deploy needs a service account key stored as a GitHub secret. Without it the deploy job is skipped with a notice.

1. Google Cloud Console → IAM & Admin → Service Accounts (project `chorevo-dea05`) → Create service account, e.g. `github-deploy`.
2. Grant it these roles: Firebase Admin, Cloud Functions Admin, Service Account User, Cloud Scheduler Admin, Artifact Registry Administrator, and Cloud Datastore User (for the backfill).
3. Open the account → Keys → Add key → JSON. A file downloads.
4. GitHub → repository Settings → Secrets and variables → Actions → New repository secret: name `FIREBASE_SERVICE_ACCOUNT`, value = the whole JSON file.
5. Delete the downloaded key file. Merging to `main` now deploys.
