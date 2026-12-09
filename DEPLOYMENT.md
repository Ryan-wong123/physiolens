# Deploying and releasing PhysioLens

Everything needed to deploy the Firebase backend and to release the Android
app on Google Play, in order. Tick items off as you go.

## Release checklist

**Code (in this repo)**
- [ ] Final application ID set (see [Application ID](#1-application-id))
- [ ] Contact line filled in on `public/delete-account.html`
- [ ] Privacy policy written and published

**Keys and signing**
- [ ] Upload key created and stored safely
- [ ] Upload key added to GitHub secrets
- [ ] Play App Signing turned on

**Firebase Console**
- [ ] New Android app registered with the final ID, `google-services.json` replaced
- [ ] SHA-1 and SHA-256 of the upload key **and** the Play app signing key added
- [ ] Password policy: at least 8 characters; email enumeration protection on
- [ ] App Check: Play Integrity registered, metrics checked, then enforced

**Google Cloud Console**
- [ ] Functions allowed to sign group video links ([one-time setup](#one-time-google-cloud-permissions))
- [ ] Storage rules allowed to read Firestore ([one-time setup](#one-time-google-cloud-permissions))
- [ ] Android API key restricted to the package name and SHA-1
- [ ] Budget alerts, and alerts on function errors

**GitHub**
- [ ] `main` protected
- [ ] Required reviewers on the `production` environment
- [ ] Secret scanning on
- [ ] Billing working, so CI and automatic deploys run

**Play Console**
- [ ] Privacy policy URL
- [ ] Data safety form
- [ ] Account deletion URL
- [ ] Exact alarm declaration
- [ ] Foreground service (`dataSync`) declaration

**Testing and rollout**
- [ ] Signed release build tested on real phones
- [ ] 16 KB page size check
- [ ] Internal testing track, then production

---

## Deploying the Firebase backend

### Automatically (normal case)

`.github/workflows/firebase.yml` runs the Cloud Function tests, the
Firestore/Storage rules tests and the migration tests (on the emulators) on
every pull request and push to `main`. On pushes to
`main` it then deploys indexes, Storage rules, functions and Hosting, and the
Firestore rules last.

**Before merging the Phase 13 cleanup to `main`:** the deploy uses `--force`,
so it deletes indexes, functions and rules missing from the repository. Keep
this order (`specs/001-physio-self-guided-rehab/tasks.md`, Dependencies):
archive and remove the dance data and rebuild the leaderboard first (T129 to T132,
T156 to T158, procedure in `scripts/migrate-dance/README.md`), then deploy the code and index removals
(T134, T135, T137), then the rules removals (T136). Setting up its service account is described in the
README under **Automatic Firebase deploys**.

> **Do not push to `main` until the dance data migration and the leaderboard rebuild have run on the
> live project.**
> T135 (dance Cloud Functions and the `/dance/**` Hosting rewrite) and T136 (dance Firestore
> and Storage rules) are removed in the repository (2026-12-09) while `chorevo-dea05` still
> holds the dance data. A push to `main` runs the deploy above at once: `--force` deletes the
> dance functions, Storage rules close the dance media and the Firestore rules close the dance
> collections. The owner's order is: (1) export a backup of the live project, (2) run the
> migration there, (3) rebuild the leaderboard there, (4) record the counts (T132), and only then
> (5) push to `main` or deploy by hand. The exact commands are in `scripts/migrate-dance/README.md`,
> "Live run on chorevo-dea05" (backup, migration dry run, real run and final dry run, leaderboard dry
> run and real run). All three scripts have an owner-only live mode for `chorevo-dea05`
> (`migrate.js` T156, `rebuildLeaderboard.js` T157, `restore.js` T158): `--apply --live-apply`, your
> own credentials, a fresh live dry-run report, a verified archive outside the repository (the
> migration and the leaderboard) and a typed project id. Rollback is in the same README, "Rollback":
> `restore.js` (never overwrites) or `gcloud firestore import` from your backup.

If GitHub Actions can't run (for example a billing problem), deploy by hand.

### One-time Google Cloud permissions

Two features need permissions that a deploy doesn't set up by itself. Do
both **before** deploying the functions and Storage rules that use them, or
group videos and exercise demo videos stop loading.

1. **Signing group video links** (`groupMediaUrls`). Group videos are played
   through links that expire after an hour; the functions sign them with
   their service account.
   - Google Cloud Console → APIs & Services → enable **IAM Service Account
     Credentials API**.
   - IAM & Admin → Service Accounts → the functions' runtime account (by
     default **Default compute service account**,
     `<project-number>-compute@developer.gserviceaccount.com`) →
     Permissions → Grant access → principal: that same account, role:
     **Service Account Token Creator**.
2. **Storage rules reading Firestore** (exercise demo videos and reference
   files are readable only by people who can read the exercise; private
   ones need an access record). The first deploy of these Storage rules asks
   to grant Cloud Storage for Firebase access to Firestore; answer **yes**.
   If you deploy from the console or non-interactively, open Firebase
   Console → Storage → Rules once and accept the prompt, or grant the
   **Firebase Rules Firestore Service Agent** role to
   `service-<project-number>@gcp-sa-firebasestorage.iam.gserviceaccount.com`
   in IAM.

Check afterwards: a group video plays from another account, and a patient
can start live feedback on a public exercise written by someone else.

### Release order for private group videos

App versions from before short-lived group video links read the permanent
links stored on each post. Once `lockGroupPostMedia` and the nightly
`refreshDiscovery` catch-up run, those links stop working, so **older apps
can no longer play group videos**. Release the updated app first, give users
time to update, then deploy the functions.

### Room database schemas (once, then with every schema change)

The app exports its Room schema to `app/schemas/` so future versions can
ship tested migrations instead of wiping local data. After pulling this
change, build once (`./gradlew assembleDebug`) and commit the generated
`app/schemas/` folder. Whenever `AppDb`'s `version` goes up, add a
`Migration` and commit the new schema file with it.

### By hand

From the repository root, on an up-to-date `main`, with the Firebase CLI
signed in to an account with access to `chorevo-dea05`:

```
cd functions && npm ci && npm test && cd ..
cd rules-tests && npm ci && npm test && cd ..
cd functions && npm run test:migration && cd ..

# 1. Everything except the Firestore rules
firebase deploy --project chorevo-dea05 \
  --only firestore:indexes,storage,functions,hosting --non-interactive --force

# 2. Firestore rules last, so they never see documents without the fields they need
firebase deploy --project chorevo-dea05 --only firestore:rules --non-interactive
```

Deploy only what changed if you prefer, e.g. `--only functions` or
`--only hosting`.

---

## Building the release

### Upload key (once)

Release builds are signed with your **upload key** when it is configured;
otherwise the release APK is unsigned and can't be installed. The key is never
committed (`*.jks`, `*.keystore` and `keystore.properties` are gitignored).

1. Create the key and keep it, and its passwords, somewhere safe (a password
   manager). If you lose it, you have to ask Google to reset the upload key.
   ```
   keytool -genkeypair -v -keystore physiolens-upload-key.jks -alias upload \
     -keyalg RSA -keysize 2048 -validity 10000
   ```
2. **Local builds:** copy `keystore.properties.example` to
   `keystore.properties` and fill it in. `./gradlew assembleRelease` then
   produces a signed, installable APK, and `./gradlew bundleRelease` produces
   the App Bundle for Play.
3. **CI:** add these repository secrets (GitHub → Settings → Secrets and
   variables → Actions):
   - `RELEASE_KEYSTORE_BASE64`: the output of `base64 -w0 physiolens-upload-key.jks`
     (on macOS, `base64 -i physiolens-upload-key.jks`)
   - `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS` (`upload`) and
     `RELEASE_KEY_PASSWORD`

   With these set, the Android CI build job signs the release APK and also
   uploads a signed `physiolens-release-aab` for Play. Secrets aren't available
   to pull requests from forks, so those builds stay unsigned.
4. Get the key's fingerprints (for Firebase and `assetlinks.json`):
   `keytool -list -v -keystore physiolens-upload-key.jks -alias upload`.

Signed release builds also upload their R8 mapping file to Crashlytics, so
crash reports from users are readable. Unsigned builds skip that upload.

---

## Before the first release

### 1. Application ID

`com.example.chorevo` is rejected by Play.

1. Choose the final ID (for example `com.yourname.physiolens`) and set
   `applicationId` in `app/build.gradle.kts`.
2. Update `public/.well-known/assetlinks.json` and `ANDROID_PACKAGE` in
   `public/js/*.js`, then deploy Hosting.
3. In Firebase Console → Project settings → Your apps, add an Android app with
   the new ID and replace `app/google-services.json` with the downloaded file.

### 2. Play App Signing and fingerprints

1. In Play Console, create the app and turn on **Play App Signing**. Google
   re-signs the app for users with its app signing key; yours stays the upload
   key.
2. Copy the SHA-1 and SHA-256 of **both** keys: yours (see above) and the app
   signing key (Play Console → Test and release → App integrity).
3. Add all four to the Firebase Android app (Project settings → Your apps →
   Add fingerprint). Google sign-in and App Check need them.
4. Add both SHA-256 values to `public/.well-known/assetlinks.json` (App
   Links), then deploy Hosting.

### 3. Firebase Authentication

Firebase Console → Authentication → Settings:
- Password policy: at least 8 characters (the app already asks for 8).
- Keep **email enumeration protection** on.

### 4. App Check

1. Firebase Console → App Check: register the Android app with **Play
   Integrity** (this needs Play Console linked to the Firebase project).
2. Register your debug token for development builds (it appears in Logcat on
   first launch of a debug build).
3. Watch the App Check metrics for a few days after release. When almost all
   requests are verified, **enforce** App Check on Firestore, Storage and
   Authentication.

### 5. Google Cloud Console

- **API key:** APIs & Services → Credentials → the Android key: restrict it to
  Android apps with your package name and SHA-1, and to only the Firebase APIs
  the app uses.
- **Budget alerts:** Billing → Budgets & alerts: add a monthly budget with
  email alerts (e.g. at 50%, 90% and 100%).
- **Function alerts:** Monitoring → Alerting: alert on Cloud Functions error
  rate and unusual invocation counts.

### 6. GitHub

Repository → Settings:
- **Branches:** protect `main` (require pull requests and passing checks).
- **Environments → production:** add required reviewers, so deploys need an
  approval.
- **Code security:** turn on secret scanning (and push protection).
- **Billing:** make sure Actions can run; otherwise CI and automatic deploys
  are skipped.
- Prefer Workload Identity Federation over a JSON key for
  `FIREBASE_SERVICE_ACCOUNT` when you have time.

### 7. Play Console declarations

Play Console → your app → Policy and programs → App content.

**Privacy policy:** publish it at a public URL (for example a page on
`chorevo-dea05.web.app`) and enter the URL. It must match the Data safety
answers below.

**Account deletion:** enter
`https://chorevo-dea05.web.app/delete-account.html`. Fill in the page's
contact line first (it is still a placeholder) and deploy Hosting.

**Exact alarms:** declare that the app uses `SCHEDULE_EXACT_ALARM` for the
user's daily practice reminder at the time they choose.

**Foreground service:** declare the `dataSync` foreground service type. Use:
"After a physiotherapist adds a demo video to an exercise, the app analyses
the movement in the background, showing a 'Preparing live feedback'
notification, so patients can get live form feedback on that exercise. It
starts only from the therapist's upload."

**Data safety:**

| Question | Answer |
|---|---|
| Does the app collect or share required user data types? | Yes |
| Is all user data encrypted in transit? | Yes (HTTPS to Firebase) |
| Account creation methods | Username and password; OAuth (Google) |
| Can users request deletion? | Yes: Settings → Delete account, and the deletion URL above |

Tick only these data types. For every one: **Shared: No** (Firebase processes
data on your behalf, which is not sharing) and **Processed ephemerally: No**.

| Category → type | Required or optional | Purposes |
|---|---|---|
| Personal info → Name | Required | App functionality, Account management |
| Personal info → Email address | Required | App functionality, Account management |
| Personal info → User IDs (account ID, username) | Required | App functionality, Account management, Analytics |
| Photos and videos → Photos (profile photo) | Optional | App functionality |
| Photos and videos → Videos (exercise demo videos, group videos) | Optional | App functionality |
| Health and fitness → Health info (pain levels and notes, body areas being recovered, condition label, clinician clearance) | Optional | App functionality |
| Health and fitness → Fitness info (exercise sessions, form scores, streaks, programs followed) | Required | App functionality |
| Files and docs (a therapist's licence document for verification; deleted after the decision) | Optional | App functionality, Fraud prevention, security, and compliance |
| App activity → App interactions (analytics events) | Required | Analytics |
| App activity → Other user-generated content (exercises and programs written by therapists, comments, group posts and replies, reports) | Optional | App functionality |
| App activity → Other actions (likes, group joins) | Optional | App functionality |
| App info and performance → Crash logs | Required | Analytics |
| App info and performance → Diagnostics | Required | Analytics |
| Device or other IDs → Device or other IDs (push token, Firebase installation and analytics IDs) | Required | App functionality, Analytics |

Not collected: the camera feed (practice pose detection runs on the phone and
frames never leave it), location, contacts, and financial info. Firebase's
"Data disclosure for Google Play" pages list what each SDK collects, if you
want to double-check.

Health data reaches a physiotherapist only when the patient links with them
and turns on a category; review with the privacy policy whether Play treats
that user-initiated transfer as sharing. Update this table whenever the app
starts collecting something new.

---

## Testing and rollout

1. **Release build on real phones:** install a signed `assembleRelease` and
   check sign-in (email and Google), onboarding and the safety notice, an
   exercise with live feedback and in timer mode, a program, pain logging,
   therapist verification, exercise authoring (including a 3–5 minute demo
   video), linking and assigning a program, groups, push notifications and
   reminders. Unit
   tests don't run R8, so this is the only check that shrinking didn't break
   anything.
2. **16 KB pages:** Play requires native libraries to support 16 KB page
   sizes for Android 15+ targets. Check TensorFlow Lite, MediaPipe and
   Filament with the APK Analyzer or `zipalign -c -P 16 -v 4 app-release.apk`.
3. **Internal testing:** upload the App Bundle (`physiolens-release-aab` from CI,
   or `./gradlew bundleRelease`) to the internal testing track and have a few
   people use it for a few days.
4. **Production:** promote the build, ideally as a staged rollout (e.g. 10%,
   then 50%, then 100%).

## After release

- **Crashlytics** (Firebase Console → Crashlytics): new crashes and handled
  errors, readable thanks to the uploaded mapping files.
- **Analytics** (Firebase Console → Analytics → Events): sign-ups, exercise
  sessions, programs and community activity. The event list is defined in
  the app's telemetry code (`app/src/main/java/com/example/physiolens/core/telemetry/`)
  and must carry no health data (see the constitution, principle II).
- **App Check** metrics, until enforcement is on.
- **Billing** and function alerts.
