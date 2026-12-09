# Dance data migration (research R15, tasks T129-T132, T156-T158)

Owner-run scripts that retire the Chorevo dance data. They use the Firebase Admin SDK installed in
`functions/` (run `npm ci` there first). Nothing here runs from the app or a deployed function.

| Script | Task | What it does |
|---|---|---|
| `migrate.js` | T129, T156 | Archives, then removes, the dance data (R15 step 2); emulators, or the live project `chorevo-dea05` by the owner (T156) |
| `rebuildLeaderboard.js` | T131, T157 | Rebuilds `leaderboardStats` as consistency stats for opted-in users only (R15 step 3); emulators, or `chorevo-dea05` by the owner (T157) |
| `restore.js` | T129, T158 | Puts a `migrate.js` archive back (rollback), never overwriting; emulators, or `chorevo-dea05` by the owner (T158) |
| `seedFixture.js` | T132 prep | Loads a synthetic, production-shaped fixture (or a local copy of Storage files) into the emulators |
| `safety.js`, `archive.js` | | Shared safety gates and the archive format |
| `firebase.test.json`, `storage.test.rules` | T130 | Emulator config for the tests (ports 8180, 9299, 4410, 4510; deny-all Storage rules) |

## What is retired and what is kept

Retired (archived, then deleted): `danceLibrary/*` with every subcollection (likes, comments);
under each user `danceLearningSessions`, `points`, `sessionRewards`, `achievements` (badges),
`weeklyChallenges`, `streaks` and the legacy `streak`; `meta/danceCategories`; Storage
`danceVideos/`, `danceThumbnails/`, `danceTemplates/` (uploader-scoped and legacy root files).

Kept: `users`, `usernames`, `groups` (members, bans, posts, replies), `groupInvites`,
`groupInvitations`, `communityPosts`, `friends`, push tokens, every PhysioLens collection, the rest of
`meta`, `profilePhotos/`, `groupVideos/`, `groupThumbnails/`, exercise media and references.
`leaderboardStats` is left to `rebuildLeaderboard.js`. `achievements`, `streaks` and `streak` are not
named in T129's text; they are dance reward state written by `rewardsFromSession` and replaced by the
consistency record (spec scope table: "Points, levels and badges", "Streaks and weekly challenges").

## Safety model

- `--project <id>` is always required. There is no default project.
- Without `--apply` a script only reads (dry run) and prints counts. The dry run is the default. No
  document content is printed.
- **Emulator real run:** `--apply --confirm-emulator`, and `FIRESTORE_EMULATOR_HOST` and
  `FIREBASE_STORAGE_EMULATOR_HOST` (or `STORAGE_EMULATOR_HOST`) must both point at this machine.
  Emulator runs refuse to start while `GOOGLE_APPLICATION_CREDENTIALS` is set.
- **Live dry run:** `--confirm-live-read <same id>` and the owner's own credentials (below). It reads
  production data and never writes. `--write-dry-run-report <new file outside the repo>` keeps its
  counts for the real run.
- **Live real run (`chorevo-dea05` only): `migrate.js` (T156), `rebuildLeaderboard.js` (T157) and
  `restore.js` (T158).** All three use the same gate in `safety.js`. All of these are required, and each
  one has a refusal test (`functions/test/migrateDance.test.js`, "Part 1b", "Part 1c", "T156", "T157",
  "T158"):
  - `--apply --live-apply` (an explicit flag on top of `--apply`), and `--confirm-live-read chorevo-dea05`;
  - a project on the allow-list in `safety.js` (`LIVE_APPLY_PROJECTS`: only `chorevo-dea05`);
  - no emulator variable set, and no CI variable (`CI`, `GITHUB_ACTIONS` and others): the owner runs it
    on their own machine;
  - the owner's own credentials: `GOOGLE_APPLICATION_CREDENTIALS` set to an absolute path of an existing
    key file (a service account key must be for `chorevo-dea05`), or the gcloud application-default file
    from `gcloud auth application-default login`. With neither, the run is refused, so ambient
    credentials (a metadata server, a CI identity) are never used;
  - `--dry-run-report <file>` from a live dry run **of the same script**, project and bucket, at most 24
    hours old (written with `--write-dry-run-report <new file outside the repository>`). Reports hold
    counts and SHA-256 hashes only: no names, emails, photo links, paths or document content. The data
    at the start of the real run must match the report exactly; if anything changed, nothing is written:
    run the dry run again;
  - then a **typed confirmation**: the script shows a summary (counts and the archive folder) and asks
    for the project id on the terminal. Anything else, or no interactive terminal, stops the run with
    nothing written or deleted.
- **`migrate.js` (T156)** also needs `--archive-dir <new folder outside the repository>`: the archive is
  written, read back and checked (checksums, the bucket's MD5, exactly the inventoried documents and
  files, the same counts and digest as the dry run) before anything is deleted. The report's digest
  covers every retired document path and every file's name, size and MD5.
- **`rebuildLeaderboard.js` (T157)** also needs:
  - `--archive-dir <new folder outside the repository>`: every existing `leaderboardStats` document is
    archived, read back and checked (exactly the current entries, same content) before anything is
    written, so the old entries can be put back;
  - `--migration-report <file>`: the report of a live `migrate.js` dry run (same project and `--bucket`,
    at most 24 hours old) that found **no retired dance data left**, so the rebuild runs after the
    migration. `--skip-migration-check` skips this on purpose (the typed confirmation is still required
    and the prompt says the check was skipped);
  - the report's hashes cover every existing entry and its content, every planned removal and every
    planned entry, so a changed opt-in, username, consistency record or entry stops the run;
  - afterwards it reads the board again: only consistency entries for opted-in users with a username (the
    same `consistencyEntry` the deployed triggers write), no `displayName` or `photoUrl`, and the number
    of entries the dry run planned. Otherwise it ends `incomplete` (exit 1).
- **`restore.js` (T158)** puts back only an archive written by `migrate.js` (its manifest says so), for the
  same project and bucket, after its manifest and checksums verify, and only if every entry is under the
  retired dance paths `migrate.js` removes. It never overwrites: if any target document or file exists,
  it refuses and lists the conflicting counts (this version has no overwrite option). Afterwards it
  reads every archived path again; the restored counts must equal the archive's. See "Rollback".
- `--archive-dir` must be a new or empty folder **outside the repository**. The archive holds user
  content (dance metadata, comments, practice scores, uids). Keep it private, never commit it,
  and delete it once the owner decides rollback is no longer needed (record that decision in
  `specs/001-physio-self-guided-rehab/progress.md`).

A real run: inventory → archive (`manifest.json`, `firestore.jsonl`, `storage/<n>.bin`, with SHA-256
and the bucket's MD5) → re-read and check the archive → delete exactly the archived documents
and files → inventory again. It ends `done` only when nothing retired is left and every kept count is
unchanged. Otherwise it ends `incomplete` (exit 1). Run it again with a new `--archive-dir`.
Documents written after the inventory are not deleted. Old app versions can still write dance data
until the rules are removed (T136), so the rerun picks them up. A live real run additionally stops
before archiving when the data differs from the dry run, and asks for the typed project id after the
archive is verified.

## Order (research R15)

1. `migrate.js` dry run, then real run (keep the archive).
2. `rebuildLeaderboard.js` dry run, then real run.
3. Only then: deploy the removal of the retired functions (T135) and rules (T136). (The Room table drop,
   T153, is in the app.)

## Tests (T130)

```
cd functions
npm test                 # part 1 (no emulator); the emulator cases show as skipped
npm run test:migration   # everything, on the emulators (firebase-tools from rules-tests/node_modules)
```

CI sets `MIGRATION_TESTS_REQUIRE_EMULATOR=1`, so a missing emulator fails the run and cannot pass as
skipped. On Windows, `emulators:exec` can leave the Firestore emulator's Java process running after
it ends. Stop it before the next run, or the port is reported as taken.

## Rehearsal on the emulators

```
node rules-tests/node_modules/firebase-tools/lib/bin/firebase.js emulators:start \
  --config scripts/migrate-dance/firebase.test.json --only firestore,storage --project demo-physiolens
# in another terminal:
export FIRESTORE_EMULATOR_HOST=127.0.0.1:8180 FIREBASE_STORAGE_EMULATOR_HOST=127.0.0.1:9299
node scripts/migrate-dance/seedFixture.js --project demo-physiolens --apply --confirm-emulator --users 40
node scripts/migrate-dance/migrate.js --project demo-physiolens
node scripts/migrate-dance/migrate.js --project demo-physiolens --apply --confirm-emulator --archive-dir <new folder>
node scripts/migrate-dance/rebuildLeaderboard.js --project demo-physiolens --apply --confirm-emulator
```

## Live run on chorevo-dea05 (owner only, T156, T157)

Run these yourself, on your own machine, in this order. Nothing here may run from CI or by an agent.
The commands are for Git Bash from the repository root; in PowerShell use `$env:NAME = "value"` and
`Remove-Item Env:NAME` instead of `export` and `unset`. `~/dance-migration` stands for any private
folder **outside the repository**. Run steps 2 to 7 in one sitting: every report is valid for 24
hours, and each real run must follow its dry run straight away.

```
# 0. Tools and credentials (once)
cd functions && npm ci && cd ..
gcloud auth login
gcloud auth application-default login            # or: export GOOGLE_APPLICATION_CREDENTIALS=/abs/path/key.json
gcloud auth application-default set-quota-project chorevo-dea05
unset FIRESTORE_EMULATOR_HOST FIREBASE_STORAGE_EMULATOR_HOST STORAGE_EMULATOR_HOST
gcloud storage ls --project chorevo-dea05        # note the default bucket name
#    If it is not chorevo-dea05.firebasestorage.app (for example chorevo-dea05.appspot.com),
#    add --bucket <name> to every migrate.js, rebuildLeaderboard.js and restore.js command below.
mkdir -p ~/dance-migration
D=$(date +%Y%m%d)

# 1. Backup (your own, independent of the scripts' archives)
gcloud firestore export gs://<backup-bucket>/dance-migration/$D --project chorevo-dea05
gcloud firestore export gs://<backup-bucket>/dance-migration/$D-leaderboard \
  --collection-ids=leaderboardStats --project chorevo-dea05
gcloud firestore operations list --project chorevo-dea05     # wait until both exports are SUCCESSFUL
gcloud storage cp -r gs://chorevo-dea05.firebasestorage.app/danceVideos \
  gs://chorevo-dea05.firebasestorage.app/danceThumbnails \
  gs://chorevo-dea05.firebasestorage.app/danceTemplates ~/dance-migration/storage-backup/

# 2. Migration dry run (reads only); keep the report. Record its counts for T132.
node scripts/migrate-dance/migrate.js --project chorevo-dea05 --confirm-live-read chorevo-dea05 \
  --write-dry-run-report ~/dance-migration/migrate-dry-1.json

# 3. Migration real run, straight after step 2. It checks the report, writes and verifies the archive,
#    shows the totals, then asks you to type: chorevo-dea05
node scripts/migrate-dance/migrate.js --project chorevo-dea05 --confirm-live-read chorevo-dea05 \
  --apply --live-apply --dry-run-report ~/dance-migration/migrate-dry-1.json \
  --archive-dir ~/dance-migration/migrate-archive-1

# 4. Migration final dry run: must find 0 documents and 0 files to retire. Its report is the
#    migration check for step 6.
node scripts/migrate-dance/migrate.js --project chorevo-dea05 --confirm-live-read chorevo-dea05 \
  --write-dry-run-report ~/dance-migration/migrate-final.json

# 5. Leaderboard dry run (reads only); keep the report. Record its counts.
node scripts/migrate-dance/rebuildLeaderboard.js --project chorevo-dea05 --confirm-live-read chorevo-dea05 \
  --write-dry-run-report ~/dance-migration/leaderboard-dry-1.json

# 6. Leaderboard real run, straight after step 5. It checks both reports, archives and verifies every
#    current leaderboardStats entry, shows the counts, then asks you to type: chorevo-dea05
node scripts/migrate-dance/rebuildLeaderboard.js --project chorevo-dea05 --confirm-live-read chorevo-dea05 \
  --apply --live-apply --dry-run-report ~/dance-migration/leaderboard-dry-1.json \
  --migration-report ~/dance-migration/migrate-final.json \
  --archive-dir ~/dance-migration/leaderboard-archive-1

# 7. Check: a new leaderboard dry run must plan no removals and only "refreshed" entries, with
#    0 entries holding a display name or photo.
node scripts/migrate-dance/rebuildLeaderboard.js --project chorevo-dea05 --confirm-live-read chorevo-dea05
```

- A real run says "changed since the dry run": something was written in between (old app versions
  still write dance data, and people keep exercising, which changes consistency records). Nothing was
  written. Repeat the dry run with a new report file (`-2.json`) and the real run with it straight away.
- Step 3 or 6 ends `incomplete` (exit 1): read the printed counts and problems, then repeat that dry run
  and real run with a new report and a new `--archive-dir` (`-2`).
- Step 4 still finds dance data (old app versions wrote more after step 3): repeat steps 2 to 4 with new
  file names. Step 6 refuses a migration report that is not at 0.
- You typed something other than the project id: nothing was written or deleted; the archive is kept
  (delete it, and use a new folder next time).
- `--skip-migration-check` exists for a rebuild you decide to run without step 4; it still asks for the
  typed project id and says the check was skipped. Not part of the normal sequence.
- Record the counts of steps 2 to 7 in `specs/001-physio-self-guided-rehab/progress.md` (counts only)
  and tick T132 only then. Only after that: push to `main` or deploy (`DEPLOYMENT.md`), which removes
  the dance functions and rules (T135, T136). Do it soon after step 7: until the deploy, the dance-era
  functions still deployed on the live project (in this repository's history, `rewardsFromSession`
  wrote `leaderboardStats` from dance sessions) can write a name-and-photo entry again when an old app
  version finishes a dance session.
- After the deploy, run step 7 once more. If it plans any removal or replacement, run steps 5 and 6
  again with new file names (and a fresh step 4 report).
- The archives hold user data (`migrate-archive-*`: dance content, comments, uids; `leaderboard-archive-*`:
  names, photo links, uids). Keep them private, never commit them, and delete them once you decide
  rollback is no longer needed (record that in `progress.md`).

## Rollback (owner only, T158)

Prefer `restore.js`: it puts back exactly the dance data one `migrate.js` archive holds, and nothing
else. It refuses if any of those documents or files exist again (for example written by an old app
version since the migration), and lists how many, by collection and folder; this version never
overwrites.

```
# R1. Restore dry run (reads only): checks the archive, lists what would be restored and any conflicts.
node scripts/migrate-dance/restore.js --project chorevo-dea05 --confirm-live-read chorevo-dea05 \
  --archive-dir ~/dance-migration/migrate-archive-1 \
  --write-dry-run-report ~/dance-migration/restore-dry-1.json

# R2. Restore real run, straight after R1. Shows the counts and the warning below, then asks you to
#     type: chorevo-dea05. Afterwards it reads every path again; the counts must equal the archive's.
node scripts/migrate-dance/restore.js --project chorevo-dea05 --confirm-live-read chorevo-dea05 \
  --archive-dir ~/dance-migration/migrate-archive-1 \
  --apply --live-apply --dry-run-report ~/dance-migration/restore-dry-1.json
```

**Warning (also printed by `restore.js`):** after T135 and T136 are deployed, restored dance data has no
Cloud Functions and no client rules: only the Admin SDK can read it and the app cannot show it.
`deleteUserData` still removes it per user (their dances with likes and comments, their likes and
comments, everything under `users/{uid}`, their own dance media folders). `meta/danceCategories` and
root-level `danceTemplates` files belong to no user and stay until `migrate.js` runs again. A restore
therefore only makes sense before the deploy, or to hand data back to the owner.

If there were several migration runs (`migrate-archive-1`, `-2`), restore each archive. `restore.js`
refuses an archive that does not verify, that `rebuildLeaderboard.js` wrote, that is for another
project or bucket, or that holds anything outside the retired dance paths.

**The gcloud alternative** (if `restore.js` cannot be used, or for the leaderboard):

- Dance data: `gcloud firestore import gs://<backup-bucket>/dance-migration/<date> --project chorevo-dea05`
  writes **every** exported document back over the same path (newer versions of those documents, of any
  collection, are replaced by the backup; documents created since are not deleted). Then copy the media
  back: `gcloud storage cp -r ~/dance-migration/storage-backup/* gs://chorevo-dea05.firebasestorage.app/`.
- Leaderboard: `gcloud firestore import gs://<backup-bucket>/dance-migration/<date>-leaderboard
  --project chorevo-dea05` puts back the step 1 `leaderboardStats` entries (it does not remove entries
  created since). `restore.js` does not restore leaderboard archives; `leaderboard-archive-1` is a second,
  verified copy of the same entries. After the deploy the triggers replace an old entry whenever that
  person's profile or consistency record changes.

## T132 procedure: a production-shaped copy (owner steps)

T132 asks for the script to run on a copy of production-shaped data. Every step that reads
production needs the owner's credentials and authorization. Do not run these steps without both.

1. **Firestore copy.** Export, then download:
   `gcloud firestore export gs://<bucket>/migration-copy/<date> --project chorevo-dea05`, then
   `gsutil -m cp -r gs://<bucket>/migration-copy/<date> <copy>/firestore_export`.
   Add `<copy>/firebase-export-metadata.json` so the emulator can import it:
   `{"version":"<firebase-tools version>","firestore":{"version":"<emulator version>","path":"firestore_export","metadata_file":"firestore_export/<date>.overall_export_metadata"}}`
   (use the name of the `.overall_export_metadata` file in the download). This import format has
   not been checked against a real export yet. Confirm it during the run.
2. **Storage copy.** Download the dance and kept prefixes to `<copy>/storage/`, for example
   `gsutil -m cp -r gs://<bucket>/danceVideos gs://<bucket>/danceThumbnails gs://<bucket>/danceTemplates gs://<bucket>/profilePhotos gs://<bucket>/groupVideos gs://<bucket>/groupThumbnails <copy>/storage/`.
3. **Load into the emulators:** start them with `--import <copy>` (Firestore), then
   `node scripts/migrate-dance/seedFixture.js --project demo-physiolens --apply --confirm-emulator --no-synthetic --storage-dir <copy>/storage`.
4. **Record "before" counts** (`migrate.js --json` dry run, and `rebuildLeaderboard.js` dry run).
   Then run both for real and record the "after" counts and the archive totals in `progress.md`
   (counts only, no personal data).
5. Delete `<copy>` and the archive when done, and record that in `progress.md`.

The copy contains personal data. Keep it on the owner's machine, outside the repository.
