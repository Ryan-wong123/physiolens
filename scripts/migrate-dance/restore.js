#!/usr/bin/env node
// Rollback for migrate.js (research R15; T129, T158): puts a migrate.js archive back. Without --apply
// it checks the archive and the target and prints what it would restore and what is in the way.
//
// Before anything is read from Firebase, the archive must verify (manifest, checksums, the bucket's
// MD5), come from migrate.js, be for this project and bucket, and hold only retired dance paths (the
// ones migrate.js removes). Nothing is overwritten: if any target document or Storage file already
// exists, the run is refused and the conflicting counts are listed (this version has no overwrite
// option). After the run every archived path is read again and the restored counts must equal the
// archive's.
//
//   node scripts/migrate-dance/restore.js --project demo-physiolens --archive-dir <dir>                        (dry run)
//   node scripts/migrate-dance/restore.js --project demo-physiolens --archive-dir <dir> --apply --confirm-emulator
//   Live (T158, owner only, chorevo-dea05 only; README.md "Rollback"):
//     node scripts/migrate-dance/restore.js --project chorevo-dea05 --confirm-live-read chorevo-dea05 \
//       --archive-dir <archive> --write-dry-run-report <new file outside the repo>                         (dry run)
//     node scripts/migrate-dance/restore.js --project chorevo-dea05 --confirm-live-read chorevo-dea05 \
//       --archive-dir <archive> --apply --live-apply --dry-run-report <report>     (then type the project id)
// Output is counts only.
const path = require("node:path");
const safety = require("./safety");
const archive = require("./archive");
const migrate = require("./migrate");

const REPORT_FORMAT = "physiolens-dance-restore-dry-run";
const REPORT_VERSION = 1;
const HEX64 = /^[0-9a-f]{64}$/;
const GET_ALL_CHUNK = 300;

/** Shown in every summary (and the README): what restored dance data is once T135 and T136 are deployed. */
const AFTER_DEPLOY_WARNING = "After T135 and T136 are deployed, restored dance data has no Cloud Functions and no client rules:"
  + " only the Admin SDK can read it and the app cannot show it. deleteUserData still removes it per user (their dances"
  + " with likes and comments, their likes and comments, everything under users/{uid}, their own dance media folders);"
  + " meta/danceCategories and root-level danceTemplates files belong to no user and stay until migrate.js runs again.";

/**
 * Reads and checks the archive in [dir] for [target] before any Firebase call. Returns
 * { dir, manifest, docs, files, counts, archiveDigest }. Throws RefusedError when it may not be used.
 */
function checkSourceArchive(dir, target) {
  let read;
  try {
    read = archive.readArchive(dir);
  } catch (err) {
    throw new safety.RefusedError(`The archive does not verify (${err.code === "ENOENT" ? "a file is missing" : err.message}); nothing is restored from it.`);
  }
  const { manifest, docs } = read;
  if (manifest.source !== migrate.ARCHIVE_SOURCE) {
    throw new safety.RefusedError("The archive was not written by migrate.js; restore.js only puts back a dance migration archive.");
  }
  if (manifest.projectId !== target.projectId) throw new safety.RefusedError(`The archive was made from project ${manifest.projectId}, not ${target.projectId}.`);
  if (manifest.bucket !== target.bucketName) {
    throw new safety.RefusedError(`The archive's files came from bucket ${manifest.bucket}, not ${target.bucketName}; use the same --bucket as the migration.`);
  }
  const outsideDocs = docs.filter((d) => !migrate.isRetiredDocPath(d.path)).length;
  const outsideFiles = manifest.storage.filter((f) => !migrate.isRetiredFileName(f.name)).length;
  if (outsideDocs || outsideFiles) {
    throw new safety.RefusedError(`The archive holds ${outsideDocs} document(s) and ${outsideFiles} file(s) outside the retired dance paths; nothing is restored from it.`);
  }
  const paths = docs.map((d) => d.path);
  const names = manifest.storage.map((f) => f.name);
  if (new Set(paths).size !== paths.length || new Set(names).size !== names.length) {
    throw new safety.RefusedError("The archive lists a document or file twice; nothing is restored from it.");
  }
  const files = manifest.storage.map((f) => ({ name: f.name, size: f.expectedSize, md5Hash: f.md5Hash }));
  const archiveDigest = safety.sha256(safety.stableStringify({
    projectId: manifest.projectId, firestore: manifest.firestore.sha256, storage: manifest.storage.map((f) => [f.name, f.sha256]),
  }));
  return { dir, manifest, docs, files, counts: migrate.countsOf(paths, files), archiveDigest };
}

/** Which archived documents and files already exist in the target. Reads only. */
async function existing({ db, bucket }, src) {
  const docs = new Set();
  for (let i = 0; i < src.docs.length; i += GET_ALL_CHUNK) {
    const refs = src.docs.slice(i, i + GET_ALL_CHUNK).map((d) => db.doc(d.path));
    for (const snap of await db.getAll(...refs)) if (snap.exists) docs.add(snap.ref.path);
  }
  const files = new Set();
  for (const f of src.files) if ((await bucket.file(f.name).exists())[0]) files.add(f.name);
  return { docs, files };
}

/** What the restore would do, with per-item hashes (archive item and whether its target exists). */
async function plan(svc, src) {
  const found = await existing(svc, src);
  const conflictCounts = migrate.countsOf([...found.docs], src.files.filter((f) => found.files.has(f.name)));
  const byName = new Map(src.manifest.storage.map((f) => [f.name, f.sha256]));
  const lines = [
    ...src.docs.map((d) => `doc ${d.path} ${safety.sha256(safety.stableStringify(d.data))} ${found.docs.has(d.path) ? 1 : 0}`),
    ...src.files.map((f) => `file ${f.name} ${byName.get(f.name)} ${found.files.has(f.name) ? 1 : 0}`),
  ];
  const items = lines.map((l) => safety.sha256(l)).sort();
  const pick = (c) => ({ documents: c.documents, files: c.files, totalDocuments: c.totalDocuments, totalFiles: c.totalFiles });
  return { archive: pick(src.counts), conflicts: pick(conflictCounts), items, digest: safety.sha256(items.join("\n")) };
}

/** The dry-run report a live restore needs: counts and hashes only (no paths, names or content). */
function dryRunReport(report, now = new Date()) {
  return {
    format: REPORT_FORMAT, version: REPORT_VERSION, projectId: report.projectId, bucket: report.bucket, mode: report.mode,
    createdAt: now.toISOString(), archiveDigest: report.archiveDigest, archive: report.archive, conflicts: report.conflicts,
    items: report.items, digest: report.digest,
  };
}

/** Checks a restore dry-run report for a live restore of [src] into [target]. Returns it. */
function checkDryRunReport(data, target, src, now = new Date()) {
  safety.checkReportHeader(data, { format: REPORT_FORMAT, version: REPORT_VERSION, target, now });
  if (data.bucket !== target.bucketName) throw new safety.RefusedError(`The dry-run report is for bucket ${data.bucket}, not ${target.bucketName}; use the same --bucket for both runs.`);
  if (!Array.isArray(data.items) || !data.items.every((h) => typeof h === "string" && HEX64.test(h))
    || typeof data.digest !== "string" || data.digest !== safety.sha256(data.items.join("\n")) || !data.archive || !data.conflicts) {
    throw new safety.RefusedError("The dry-run report has no usable counts and item hashes.");
  }
  if (data.archiveDigest !== src.archiveDigest) throw new safety.RefusedError("The dry-run report was made for a different archive; run the dry run again with this --archive-dir.");
  return data;
}

const describe = (c) => `${c.totalDocuments} document(s) ${JSON.stringify(c.documents)} and ${c.totalFiles} file(s) ${JSON.stringify(c.files)}`;

/**
 * Runs the restore for a checked target. opts: { source (from checkSourceArchive), archiveDir, now,
 * dryRunReport, confirm }. status: "dry-run", "done" or "incomplete" (restored counts differ).
 */
async function run(svc, opts = {}) {
  const target = svc.target;
  const now = opts.now || new Date();
  const live = target.mode === "live";
  if (target.apply) {
    if (!live && target.mode !== "emulator") throw new safety.RefusedError("Unknown target mode; nothing was done.");
    if (live && !target.liveApply) throw new safety.RefusedError("A live real run needs a target checked with --apply --live-apply.");
  }
  // Checked before any read, so a refused run touches nothing.
  const src = opts.source || checkSourceArchive(opts.archiveDir, target);
  const expected = target.apply && live ? checkDryRunReport(opts.dryRunReport, target, src, now) : null;
  if (target.apply && live && typeof opts.confirm !== "function") {
    throw new safety.RefusedError("A live real run needs a typed confirmation from an interactive terminal.");
  }

  const p = await plan(svc, src);
  const report = {
    projectId: target.projectId, bucket: target.bucketName, mode: target.mode, apply: target.apply,
    archive: p.archive, conflicts: p.conflicts, warning: AFTER_DEPLOY_WARNING,
  };
  if (!target.apply) return { ...report, status: "dry-run", archiveDigest: src.archiveDigest, items: p.items, digest: p.digest };
  if (p.conflicts.totalDocuments || p.conflicts.totalFiles) {
    throw new safety.RefusedError(`Already in the target: ${describe(p.conflicts)}. Nothing was restored; this version has no overwrite option.`);
  }
  if (expected && p.digest !== expected.digest) {
    throw new safety.RefusedError("The archive or the target changed since the dry run (items differ); nothing was restored. Run the dry run again, then the real run straight after it.");
  }
  if (live) {
    await safety.confirmProjectId(
      opts.confirm, target.projectId,
      `The archive verifies and nothing in it exists in the target. Going ahead restores ${describe(p.archive)} to the live project.\n${AFTER_DEPLOY_WARNING}`,
      "nothing was restored.",
    );
  }

  const out = await archive.restoreArchiveNoOverwrite(svc, src.dir, src);
  const after = await existing(svc, src);
  const restored = migrate.countsOf([...after.docs], src.files.filter((f) => after.files.has(f.name)));
  const matches = migrate.sameCounts(restored, src.counts);
  return {
    ...report,
    status: matches && !out.failedDocuments && !out.failedFiles ? "done" : "incomplete",
    restored: { totalDocuments: restored.totalDocuments, totalFiles: restored.totalFiles, failedDocuments: out.failedDocuments, failedFiles: out.failedFiles },
  };
}

const USAGE = "Usage: node scripts/migrate-dance/restore.js --project <id> --archive-dir <dir> [--confirm-live-read <id>] [--write-dry-run-report <file>]"
  + " [--apply (--confirm-emulator | --live-apply --dry-run-report <file>)] [--bucket <name>] [--json]";

/** deps (tests): { adminServices, confirm, now }. */
async function main(argv, env = process.env, deps = {}) {
  const adminServices = deps.adminServices || safety.adminServices;
  const confirm = deps.confirm || safety.promptTyped;
  const now = deps.now || new Date();
  let opts;
  let target;
  let source;
  let reportData = null;
  try {
    opts = safety.parseArgs(argv, {
      "--archive-dir": "value", "--live-apply": "flag", "--dry-run-report": "value", "--write-dry-run-report": "value",
    });
    if (!opts.archiveDir) throw new safety.UsageError("--archive-dir <archive folder> is required");
    if (opts.dryRunReport && !opts.liveApply) throw new safety.UsageError("--dry-run-report is only used with --apply --live-apply");
    if (opts.writeDryRunReport && opts.apply) throw new safety.UsageError("--write-dry-run-report is only used by a dry run (without --apply)");
    if (opts.writeDryRunReport) safety.checkReportPath(opts.writeDryRunReport);
    target = safety.checkTarget(opts, env, { allowLiveApply: true });
    // Everything that can refuse is checked here, before any Firebase service exists.
    source = checkSourceArchive(path.resolve(opts.archiveDir), target);
    if (target.liveApply) {
      reportData = checkDryRunReport(safety.readReport(opts.dryRunReport), target, source, now);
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
  let report;
  try {
    report = await run(adminServices(target), { source, now, dryRunReport: reportData, confirm });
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
    const { items, digest, archiveDigest, ...counts } = report; // hashes go only into the report file
    console.log(JSON.stringify(counts, null, 2));
  } else {
    console.log(`Dance restore: ${report.status} (${report.mode}, project ${report.projectId}, bucket ${report.bucket})`);
    console.log(`  archive: ${describe(report.archive)}`);
    console.log(`  already in the target: ${describe(report.conflicts)}`);
    if (report.restored) console.log(`  restored and read back: ${report.restored.totalDocuments} document(s), ${report.restored.totalFiles} file(s)`);
    if (!report.apply && (report.conflicts.totalDocuments || report.conflicts.totalFiles)) console.log("  A real run would be refused: nothing is overwritten.");
    console.log(`  Note: ${report.warning}`);
  }
  return report.status === "incomplete" ? 1 : 0;
}

if (require.main === module) {
  main(process.argv.slice(2))
    .then((code) => { process.exitCode = code; })
    .catch((err) => { console.error(`Failed: ${err.message || err}`); process.exitCode = 1; });
}

module.exports = { main, run, plan, checkSourceArchive, checkDryRunReport, dryRunReport, AFTER_DEPLOY_WARNING, REPORT_FORMAT };
