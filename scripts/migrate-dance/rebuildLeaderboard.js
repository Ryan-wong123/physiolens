#!/usr/bin/env node
// Rebuilds leaderboardStats as consistency stats for opted-in users only (T131, T157; spec FR-114;
// research R15 step 3). Uses the same logic as the deployed leaderboardFromProfile and
// leaderboardFromConsistency triggers (functions/leaderboard.js), so entries look the same.
//
// - Every entry whose user is not opted in (or has no username, or no account) is removed. This
//   includes the dance-era entries (displayName, photoUrl, practice sessions, similarity score).
// - Every opted-in user with a username gets { uid, username, streak, bestStreak, weekCompleted,
//   weekPlanned, updatedAt } from users/{uid}/consistency/current (zeros when there is none).
// Run after migrate.js.
//
//   Dry run (default, read only):
//     node scripts/migrate-dance/rebuildLeaderboard.js --project demo-physiolens                     (emulators)
//     node scripts/migrate-dance/rebuildLeaderboard.js --project <id> --confirm-live-read <id>      (live, read only)
//     add --write-dry-run-report <new file outside the repo> to keep the counts for a live real run
//   Real run on the emulators (--archive-dir is optional there):
//     node scripts/migrate-dance/rebuildLeaderboard.js --project demo-physiolens --apply --confirm-emulator
//   Real run on the live project (T157, owner only, chorevo-dea05 only; README.md "Live run"):
//     node scripts/migrate-dance/rebuildLeaderboard.js --project chorevo-dea05 --confirm-live-read chorevo-dea05 \
//       --apply --live-apply --dry-run-report <report> --migration-report <migrate.js final dry-run report> \
//       --archive-dir <new folder outside the repo>
//
// A live real run: the migration report must show no retired dance data left (unless
// --skip-migration-check) -> plan -> must equal the dry-run report (per-item hashes) -> archive every
// existing leaderboardStats document, read it back and check it -> typed confirmation of the project id
// -> delete and write -> re-read: only consistency entries, no displayName or photoUrl, counts as in the
// dry run. Output is counts only.
const path = require("node:path");
const safety = require("./safety");
const archive = require("./archive");
const migrate = require("./migrate");

const { isOptedIn, consistencyEntry } = require(path.join(safety.functionsDir, "leaderboard.js"));
const ENTRY_KEYS = ["uid", "username", "streak", "bestStreak", "weekCompleted", "weekPlanned", "updatedAt"].sort();
/** Dance-era fields that must not survive the rebuild (a real name and a photo link). */
const PERSONAL_FIELDS = ["displayName", "photoUrl"];
const REPORT_FORMAT = "physiolens-leaderboard-dry-run";
const REPORT_VERSION = 1;
const ARCHIVE_SOURCE = "rebuildLeaderboard.js";
const HEX64 = /^[0-9a-f]{64}$/;

const isConsistencyShaped = (data) => JSON.stringify(Object.keys(data || {}).sort()) === JSON.stringify(ENTRY_KEYS);
const hasPersonalFields = (data) => PERSONAL_FIELDS.some((k) => Object.prototype.hasOwnProperty.call(data || {}, k));
/** Hash of a document's data, with Firestore types encoded as in the archive. */
const dataHash = (data) => safety.sha256(safety.stableStringify(archive.encode(data)));

/** What the rebuild would do. Reads only. */
async function plan({ db }, nowMs) {
  const [entries, optedIn] = await Promise.all([
    db.collection("leaderboardStats").get(),
    db.collection("users").where("leaderboardOptIn", "==", true).get(),
  ]);
  const existing = new Map(entries.docs.map((d) => [d.id, d.data()]));
  const profiles = new Map(optedIn.docs.map((d) => [d.id, d.data()]));

  const removals = [];
  for (const [uid] of existing) {
    let profile = profiles.get(uid);
    if (!profile) {
      const snap = await db.doc(`users/${uid}`).get();
      profile = snap.exists ? snap.data() : null;
    }
    if (!isOptedIn(profile)) removals.push({ uid, reason: !profile ? "no-account" : profile.leaderboardOptIn === true ? "no-username" : "not-opted-in" });
  }

  const writes = [];
  for (const [uid, user] of profiles) {
    if (!isOptedIn(user)) continue;
    const consistency = await db.doc(`users/${uid}/consistency/current`).get();
    const entry = consistencyEntry(uid, user, consistency.exists ? consistency.data() : null, nowMs);
    const before = existing.get(uid);
    writes.push({ uid, entry, kind: !before ? "created" : isConsistencyShaped(before) ? "refreshed" : "replaced-dance-entry" });
  }

  // One hash per item (existing entry and its content, each removal, each planned entry without its
  // time), so a live real run can check that nothing changed since its dry run without the report
  // holding any uid, username, name, photo link or other content.
  const lines = [
    ...[...existing].map(([uid, data]) => `entry ${uid} ${dataHash(data)}`),
    ...removals.map((r) => `remove ${r.uid} ${r.reason}`),
    ...writes.map((w) => `write ${w.uid} ${w.kind} ${safety.sha256(safety.stableStringify({ ...w.entry, updatedAt: null }))}`),
  ];
  const items = lines.map((l) => safety.sha256(l)).sort();

  const tally = (list, key) => list.reduce((acc, x) => ({ ...acc, [x[key]]: (acc[x[key]] || 0) + 1 }), {});
  return {
    removals, writes,
    existingDocs: [...existing].map(([uid, data]) => ({ path: `leaderboardStats/${uid}`, data })),
    items, digest: safety.sha256(items.join("\n")),
    counts: {
      entriesBefore: existing.size,
      withPersonalFields: [...existing.values()].filter(hasPersonalFields).length,
      optedIn: writes.length,
      remove: tally(removals, "reason"),
      write: tally(writes, "kind"),
    },
  };
}

/**
 * Checks that the board matches the opt-ins exactly: one consistency-shaped entry per opted-in user
 * with a username, nothing else, and no displayName or photoUrl anywhere. [expectedEntries] (from the
 * plan or the dry-run report) must equal the number of entries. Returns problems (empty = good); the
 * problems name no user.
 */
async function verify({ db }, { expectedEntries } = {}) {
  const problems = [];
  const entries = await db.collection("leaderboardStats").get();
  const optedIn = await db.collection("users").where("leaderboardOptIn", "==", true).get();
  const wanted = new Set(optedIn.docs.filter((d) => isOptedIn(d.data())).map((d) => d.id));
  const personal = entries.docs.filter((d) => hasPersonalFields(d.data())).length;
  if (personal) problems.push(`${personal} entr(ies) still hold displayName or photoUrl`);
  for (const d of entries.docs) {
    if (!wanted.has(d.id)) problems.push(`entry for a user who is not opted in`);
    else if (!isConsistencyShaped(d.data())) problems.push(`entry with fields other than the consistency stats`);
  }
  const have = new Set(entries.docs.map((d) => d.id));
  for (const uid of wanted) if (!have.has(uid)) problems.push(`opted-in user without an entry`);
  for (const n of new Set([].concat(expectedEntries ?? []))) {
    if (entries.size !== n) problems.push(`${entries.size} entr(ies) on the board, expected ${n} from the dry run`);
  }
  return problems;
}

/** The dry-run report a live real run needs: counts and per-item hashes only. */
function dryRunReport(report, now = new Date()) {
  return {
    format: REPORT_FORMAT, version: REPORT_VERSION, projectId: report.projectId, mode: report.mode,
    createdAt: now.toISOString(), counts: report.counts, items: report.items, digest: report.digest,
  };
}

/** Checks a leaderboard dry-run report for a live real run of [target]. Returns it. */
function checkDryRunReport(data, target, now = new Date()) {
  safety.checkReportHeader(data, { format: REPORT_FORMAT, version: REPORT_VERSION, target, now });
  const c = data.counts;
  if (!c || !Number.isInteger(c.entriesBefore) || !Number.isInteger(c.optedIn) || !Array.isArray(data.items)
    || !data.items.every((h) => typeof h === "string" && HEX64.test(h)) || typeof data.digest !== "string"
    || data.digest !== safety.sha256(data.items.join("\n"))) {
    throw new safety.RefusedError("The dry-run report has no usable counts and item hashes.");
  }
  return data;
}

/**
 * The migration must be done first: [data] is the report of a live dry run of migrate.js
 * (--write-dry-run-report) for the same project and bucket, at most 24 hours old, that found no
 * retired dance data left.
 */
function checkMigrationReport(data, target, now = new Date()) {
  const label = "The migration dry-run report";
  const r = migrate.checkDryRunReport(data, target, now, label);
  if (r.totalDocuments !== 0 || r.totalFiles !== 0) {
    throw new safety.RefusedError(`${label} still shows retired dance data (${r.totalDocuments} document(s), ${r.totalFiles} file(s)). Run the migration first, then a new migrate.js dry run with --write-dry-run-report.`);
  }
  return r;
}

/** Reads a written leaderboard archive back: complete, for this project, holding exactly [existingDocs]. */
function verifyArchive(dir, { projectId, existingDocs }) {
  const { manifest, docs } = archive.readArchive(dir);
  if (manifest.source !== ARCHIVE_SOURCE) throw new Error("The leaderboard archive was not written by this script; nothing was written.");
  if (manifest.projectId !== projectId) throw new Error("The leaderboard archive was written for another project; nothing was written.");
  const wanted = new Map(existingDocs.map((d) => [d.path, safety.sha256(safety.stableStringify(archive.encode(d.data)))]));
  const archived = new Map(docs.map((d) => [d.path, safety.sha256(safety.stableStringify(d.data))]));
  if (manifest.storage.length !== 0 || archived.size !== docs.length || archived.size !== wanted.size
    || [...wanted].some(([p, h]) => archived.get(p) !== h)) {
    throw new Error("The leaderboard archive does not hold exactly the current entries; nothing was written.");
  }
  return { documents: docs.length };
}

/**
 * Runs the rebuild for a checked target. opts: { nowMs, now, archiveDir, dryRunReport, migrationReport,
 * skipMigrationCheck, confirm }. A live real run needs the parsed reports and [confirm] (shows a prompt,
 * returns what the owner typed). status: "dry-run", "done" or "incomplete" (problems listed).
 */
async function run(svc, opts = {}) {
  const target = svc.target;
  const nowMs = opts.nowMs ?? Date.now();
  const now = opts.now || new Date();
  const live = target.mode === "live";
  if (target.apply) {
    if (!live && target.mode !== "emulator") throw new safety.RefusedError("Unknown target mode; nothing was done.");
    if (live && !target.liveApply) throw new safety.RefusedError("A live real run needs a target checked with --apply --live-apply.");
  }
  // Checked before any read, so a refused live run touches nothing.
  let expected = null;
  if (target.apply && live) {
    expected = checkDryRunReport(opts.dryRunReport, target, now);
    if (!opts.skipMigrationCheck) checkMigrationReport(opts.migrationReport, target, now);
    if (typeof opts.confirm !== "function") throw new safety.RefusedError("A live real run needs a typed confirmation from an interactive terminal.");
  }

  const p = await plan(svc, nowMs);
  const report = { projectId: target.projectId, mode: target.mode, apply: target.apply, counts: p.counts };
  if (!target.apply) return { ...report, status: "dry-run", items: p.items, digest: p.digest };
  if (expected && p.digest !== expected.digest) {
    throw new safety.RefusedError("The leaderboard, the opt-ins or the consistency records changed since the dry run (counts or items differ); nothing was written. Run the dry run again, then the real run straight after it.");
  }

  let archived = null;
  if (live || opts.archiveDir) {
    const dir = archive.prepareArchiveDir(opts.archiveDir, safety.repoRoot);
    await archive.writeArchive(dir, { projectId: target.projectId, docs: p.existingDocs, files: [], now, source: ARCHIVE_SOURCE });
    archived = { dir, ...verifyArchive(dir, { projectId: target.projectId, existingDocs: p.existingDocs }) };
  }

  if (live) {
    const c = p.counts;
    await safety.confirmProjectId(
      opts.confirm, target.projectId,
      `The archive of ${c.entriesBefore} leaderboard entr(ies) in ${archived.dir} is complete. Going ahead removes ${p.removals.length}`
      + ` entr(ies) and writes ${p.writes.length} consistency entr(ies) on the live project (${c.withPersonalFields} entr(ies) with a`
      + ` display name or photo are removed or replaced).${opts.skipMigrationCheck ? " The migration check was SKIPPED (--skip-migration-check)." : ""}`,
      `nothing was written. The archive in ${archived.dir} is kept.`,
    );
  }

  const writer = svc.db.bulkWriter();
  for (const r of p.removals) writer.delete(svc.db.doc(`leaderboardStats/${r.uid}`));
  for (const w of p.writes) writer.set(svc.db.doc(`leaderboardStats/${w.uid}`), w.entry);
  await writer.close();

  const problems = await verify(svc, { expectedEntries: expected ? [p.writes.length, expected.counts.optedIn] : p.writes.length });
  return { ...report, status: problems.length ? "incomplete" : "done", problems, ...(archived ? { archive: archived } : {}) };
}

const USAGE = "Usage: node scripts/migrate-dance/rebuildLeaderboard.js --project <id> [--confirm-live-read <id>] [--write-dry-run-report <file>]"
  + " [--apply (--confirm-emulator [--archive-dir <dir>] | --live-apply --dry-run-report <file> (--migration-report <file> | --skip-migration-check)"
  + " --archive-dir <dir>)] [--bucket <name>] [--json]";

/** deps (tests): { adminServices, confirm, now, nowMs }. */
async function main(argv, env = process.env, deps = {}) {
  const adminServices = deps.adminServices || safety.adminServices;
  const confirm = deps.confirm || safety.promptTyped;
  const now = deps.now || new Date();
  let opts;
  let target;
  let reportData = null;
  let migrationData = null;
  try {
    opts = safety.parseArgs(argv, {
      "--archive-dir": "value", "--live-apply": "flag", "--dry-run-report": "value", "--write-dry-run-report": "value",
      "--migration-report": "value", "--skip-migration-check": "flag",
    });
    if (opts.archiveDir && !opts.apply) throw new safety.UsageError("--archive-dir is only used with --apply");
    if (opts.dryRunReport && !opts.liveApply) throw new safety.UsageError("--dry-run-report is only used with --apply --live-apply");
    if ((opts.migrationReport || opts.skipMigrationCheck) && !opts.liveApply) throw new safety.UsageError("--migration-report and --skip-migration-check are only used with --apply --live-apply");
    if (opts.migrationReport && opts.skipMigrationCheck) throw new safety.UsageError("Give --migration-report or --skip-migration-check, not both");
    if (opts.writeDryRunReport && opts.apply) throw new safety.UsageError("--write-dry-run-report is only used by a dry run (without --apply)");
    if (opts.writeDryRunReport) safety.checkReportPath(opts.writeDryRunReport);
    target = safety.checkTarget(opts, env, { allowLiveApply: true });
    if (target.liveApply) {
      // Everything that can refuse a live run is checked here, before any Firebase service exists.
      reportData = checkDryRunReport(safety.readReport(opts.dryRunReport), target, now);
      if (!opts.skipMigrationCheck) {
        if (!opts.migrationReport) {
          throw new safety.RefusedError("A live leaderboard rebuild runs after the migration: give --migration-report <file> from a live dry run of migrate.js (--write-dry-run-report) that found nothing left, or --skip-migration-check.");
        }
        migrationData = safety.readReport(opts.migrationReport, "The migration dry-run report");
        checkMigrationReport(migrationData, target, now);
      }
      safety.requireInteractive(deps);
    }
  } catch (err) {
    if (err instanceof safety.UsageError || err instanceof safety.RefusedError) {
      console.error(`Refused: ${err.message}`);
      console.error(USAGE);
      return 2;
    }
    throw err;
  }
  for (const w of target.warnings) console.error(`Warning: ${w}`);
  if (target.credentials) console.error(`Credentials: ${target.credentials.source} (${target.credentials.type}).`);
  if (opts.skipMigrationCheck) console.error("Warning: --skip-migration-check: the migration report is not checked.");
  let report;
  try {
    report = await run(adminServices(target), {
      nowMs: deps.nowMs, now, archiveDir: opts.archiveDir, dryRunReport: reportData, migrationReport: migrationData,
      skipMigrationCheck: !!opts.skipMigrationCheck, confirm,
    });
    if (opts.writeDryRunReport) {
      const file = safety.writeReport(opts.writeDryRunReport, dryRunReport(report, now));
      console.error(`Dry-run report written: ${file}`);
    }
  } catch (err) {
    if (err instanceof safety.RefusedError) {
      console.error(`Refused: ${err.message}`);
      return 2;
    }
    throw err;
  }
  if (opts.json) {
    const { items, digest, ...counts } = report; // item hashes go only into the report file
    console.log(JSON.stringify(counts, null, 2));
  } else {
    console.log(`Leaderboard rebuild: ${report.status} (${report.mode}, project ${report.projectId})`);
    console.log(`  entries before: ${report.counts.entriesBefore} (with a display name or photo: ${report.counts.withPersonalFields}); opted-in users with a username: ${report.counts.optedIn}`);
    console.log(`  ${report.apply ? "removed" : "would remove"}: ${JSON.stringify(report.counts.remove)}`);
    console.log(`  ${report.apply ? "written" : "would write"}: ${JSON.stringify(report.counts.write)}`);
    if (report.archive) console.log(`  archive: ${report.archive.dir} (${report.archive.documents} entr(ies))`);
    for (const p of report.problems || []) console.log(`  PROBLEM: ${p}`);
  }
  return report.status === "incomplete" ? 1 : 0;
}

if (require.main === module) {
  main(process.argv.slice(2))
    .then((code) => { process.exitCode = code; })
    .catch((err) => { console.error(`Failed: ${err.message || err}`); process.exitCode = 1; });
}

module.exports = {
  plan, verify, run, main, dryRunReport, checkDryRunReport, checkMigrationReport, verifyArchive,
  ENTRY_KEYS, PERSONAL_FIELDS, REPORT_FORMAT, ARCHIVE_SOURCE,
};
