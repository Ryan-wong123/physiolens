# Reviewing physiotherapist verification requests

Owner and administrator notes for spec FR-090 and planning decision R1 (`specs/001-physio-self-guided-rehab/research.md`). Verification is a manual review by an administrator. Only the `therapist` custom claim lets an account publish public content or assign programs; the profile `role` field grants nothing.

## 1. Who is an administrator

An administrator is an account whose Firebase Auth token carries the custom claim `admin: true`. Nobody can give themselves this claim from the app, and no Firestore field grants it.

The project owner grants it once per administrator, from `functions/`, with owner credentials (a service-account key or `gcloud auth application-default login`):

```powershell
cd functions
npm ci
$env:GOOGLE_APPLICATION_CREDENTIALS = "C:\path\to\owner-credentials.json"   # never commit this file
node scripts/bootstrap-admin.js <adminUid>             # grant
node scripts/bootstrap-admin.js <adminUid> --revoke    # remove
```

Find the uid in the Firebase console (Authentication). The administrator must sign out and in again (or wait up to an hour for the token to refresh) before the claim takes effect. Keep the number of administrators small and revoke the claim when someone leaves.

## 1a. Reviewing in the app (no scripts needed)

An administrator signed in to the Android app does not see the patient or physiotherapist app at all: no tabs, no safety notice, no username prompt. They land directly on a **Physiotherapist requests** page with **Reload** and **Sign out**. It lists each waiting request (name, registration body, licence number, when it was sent). **View document** opens the private document for five minutes in the phone's viewer. **Verify** and **Reject** (with an optional note) each ask for a confirmation first, then call the same `reviewTherapist` function as the scripts. Nobody without the `admin` claim sees the card, and the server refuses their calls.

The administrator needs the claim once (section 1, the bootstrap script), then signs out and in. After that the scripts below are only a fallback. `suspend` and `restore` are not in the app yet; use the script for those.

The document link comes from the `verificationDocumentUrl` function, which must be deployed with the other functions: `firebase deploy --only functions:verificationDocumentUrl`.

## 2. See what is waiting

```powershell
node scripts/admin/listPendingTherapists.js          # readable list, oldest first
node scripts/admin/listPendingTherapists.js --json   # for tooling
```

Run from the repository root with `GOOGLE_APPLICATION_CREDENTIALS` set as above (the scripts use the Admin SDK installed in `functions/`). Each entry shows the uid, submission time, registration body, licence reference and the path of the optional document. The script does not download the document. Open it in the Firebase console under Storage, `verification/<uid>/`, and check the licence against the registration body's public register.

Verification data is personal data: do not copy documents or licence numbers into chat, email or tickets. Use the uid when you refer to a request.

## 3. Decide

```powershell
node scripts/admin/reviewTherapist.js <uid> verify  --reviewer <yourAdminUid>
node scripts/admin/reviewTherapist.js <uid> reject  --reviewer <yourAdminUid> --note "Licence number not found on the register"
node scripts/admin/reviewTherapist.js <uid> suspend --reviewer <yourAdminUid> --note "Registration lapsed"
node scripts/admin/reviewTherapist.js <uid> restore --reviewer <yourAdminUid>
```

| Decision | Allowed from | Result |
|---|---|---|
| `verify` | `pending` | status `verified`, `therapist` claim set |
| `reject` | `pending` | status `rejected`, no claim; the user may submit a new request |
| `suspend` | `verified` | status `suspended`, claim removed, the therapist's public exercises and programs hidden; existing patient links and assigned snapshots continue (spec edge cases) |
| `restore` | `suspended` | status `verified`, claim set again, content hidden by the suspension shown again (content hidden by moderation stays hidden) |

The script checks that `--reviewer` holds the admin claim and records it as `reviewerUid`. The optional note (at most 300 characters) is stored as `reviewNote` and shown to the therapist, so keep it factual and free of health or other personal details.

The same decisions are available as the `reviewTherapist` callable (admin claim and App Check required) for the in-app screen; both paths share `functions/therapist.js`.

The therapist's app sees the new claim after their ID token refreshes (they can sign out and in). Content hiding on `suspend` takes effect immediately.

## 4. What happens to the data afterwards (constitution II)

- After `verify` or `reject`, the `purgeVerificationDocs` function deletes every file under `verification/<uid>/` and removes `documentPath` from the record.
- `purgeRejectedVerifications` runs daily and deletes rejected records 30 days after the decision.
- Account deletion removes the record and folder (T133, Phase 13).

## 5. Queue

No review-time target has been set (plan risk "verification workload for admins": small launch cohort, clear queue). There is no automatic reminder yet; run the list script regularly. The admin queue and admin push notification arrive with T150.
