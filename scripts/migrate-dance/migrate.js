#!/usr/bin/env node
// Dance data archive and removal (T129; spec FR-070; research R15 step 2).
//
// Retires: danceLibrary (with likes, comments and any other subcollection), and under each user
// danceLearningSessions, points, sessionRewards, achievements (badges), weeklyChallenges and the
// dance streaks (streaks, legacy streak); meta/danceCategories; Storage danceVideos/,
// danceThumbnails/ and danceTemplates/ (uploader-scoped and legacy).
// Keeps: users, usernames, groups (members, bans, posts, replies), groupInvites, groupInvitations,
// communityPosts, leaderboardStats (rebuilt by rebuildLeaderboard.js, T131), friends, push tokens,
// all PhysioLens data, profile photos and group media.
//
//   Dry run (default, read only):
//     node scripts/migrate-dance/migrate.js --project demo-physiolens          (emulators)
//     node scripts/migrate-dance/migrate.js --project <id> --confirm-live-read <id>   (live, read only)
//     add --write-dry-run-report <new file outside the repo> to keep the counts for a live real run
//   Real run on the emulators:
//     node scripts/migrate-dance/migrate.js --project demo-physiolens --apply --confirm-emulator \
//       --archive-dir <new folder outside the repo>
//   Real run on the live project (T156, owner only, chorevo-dea05 only; README.md "Live run"):
//     node scripts/migrate-dance/migrate.js --project chorevo-dea05 --confirm-live-read chorevo-dea05 \
//       --apply --live-apply --dry-run-report <report> --archive-dir <new folder outside the repo>
//
// A real run: inventory -> (live: must equal the dry-run report) -> archive -> re-read and check the
// archive against the inventory (and the report) -> (live: typed confirmation of the project id) ->
// delete exactly what was archived -> inventory again (retired data must be gone, kept data unchanged).
// Output is counts only; no document content is printed.
const crypto = require("node:crypto");
const safety = require("./safety");
const archive = require("./archive");

const REPORT_FORMAT = "physiolens-dance-dry-run";
const REPORT_VERSION = 1;
/** A live real run uses a dry-run report at most this old (shared with the other scripts, safety.js). */
const REPORT_MAX_AGE_MS = safety.REPORT_MAX_AGE_MS;
/** Written into every archive manifest this script makes; restore.js restores only these (T158). */
const ARCHIVE_SOURCE = "migrate.js";

const RETIRED = {
  rootCollections: ["danceLibrary"],
  userSubcollections: ["danceLearningSessions", "points", "sessionRewards", "achievements", "weeklyChallenges", "streaks", "streak"],
  docs: ["meta/danceCategories"],
  storagePrefixes: ["danceVideos/", "danceThumbnails/", "danceTemplates/"],
};

const KEPT = {
  collections: [
    "users", "usernames", "groups", "groupInvites", "groupInvitations", "communityPosts", "leaderboardStats",
    "meta", "exercises", "programs", "exerciseAccess", "programAccess", "therapistInvites", "therapistLinks",
    "patientSummaries", "therapistVerification", "reports", "adminQueue",
  ],
  collectionGroups: [
    "members", "bans", "posts", "replies", "fcmTokens", "friends", "consents", "recovery",
    "exerciseSessions", "painLogs", "enrollments", "consistency",
  ],
  // Groups that hold both retired (dance) and kept (exercise, program) documents.
  mixedGroups: ["likes", "comments"],
  storagePrefixes: ["profilePhotos/", "groupVideos/", "groupThumbnails/", "exerciseMedia/", "exerciseRefs/", "verification/"],
};

const PAGE = 500;

async function queryAll(query) {
  const { FieldPath } = safety.firestoreTypes();
  const out = [];
  let last = null;
  for (;;) {
    let q = query.orderBy(FieldPath.documentId()).limit(PAGE);
    if (last) q = q.startAfter(last);
    const snap = await q.get();
    out.push(...snap.docs);
    if (snap.size < PAGE) return out;
    last = snap.docs[snap.size - 1];
  }
}

/** The document (if it exists) and every document below it, including below missing parents. */
async function collectTree(ref, out) {
  const snap = await ref.get();
  if (snap.exists) out.push({ path: ref.path, data: snap.data() });
  for (const col of await ref.listCollections()) {
    for (const child of await col.listDocuments()) await collectTree(child, out);
  }
}

/** Which retired category a document path belongs to (for the counts). */
function categoryOf(path) {
  const s = path.split("/");
  if (s[0] === "danceLibrary") return s.length === 2 ? "danceLibrary" : `danceLibrary/*/${s[2]}`;
  if (s[0] === "users" && s.length >= 4) return `users/*/${s[2]}`;
  return path;
}

/**
 * True when [docPath] is a document the migration retires: in danceLibrary (any depth), in a retired
 * subcollection directly under a user (any depth below it), or meta/danceCategories (and below).
 * restore.js puts back only these paths (T158).
 */
function isRetiredDocPath(docPath) {
  if (typeof docPath !== "string") return false;
  const s = docPath.split("/");
  if (s.length < 2 || s.length % 2 !== 0 || s.some((x) => x === "" || x === "." || x === "..")) return false;
  if (RETIRED.rootCollections.includes(s[0])) return true;
  if (s[0] === "users" && s.length >= 4 && RETIRED.userSubcollections.includes(s[2])) return true;
  return RETIRED.docs.some((d) => docPath === d || docPath.startsWith(`${d}/`));
}

/** True when [name] is a Storage object under a retired prefix, with no empty or relative segment. */
function isRetiredFileName(name) {
  if (typeof name !== "string" || !RETIRED.storagePrefixes.some((p) => name.startsWith(p))) return false;
  const s = name.split("/");
  return s.length >= 2 && s.every((x) => x !== "" && x !== "." && x !== "..");
}

/** Per-category counts for document paths and Storage objects ({ name, size }). */
function countsOf(docPaths, files) {
  const counts = { documents: {}, files: {}, bytes: {} };
  for (const p of docPaths) {
    const c = categoryOf(p);
    counts.documents[c] = (counts.documents[c] || 0) + 1;
  }
  for (const f of files) {
    const prefix = RETIRED.storagePrefixes.find((p) => f.name.startsWith(p));
    counts.files[prefix] = (counts.files[prefix] || 0) + 1;
    counts.bytes[prefix] = (counts.bytes[prefix] || 0) + Number(f.size || 0);
  }
  counts.totalDocuments = docPaths.length;
  counts.totalFiles = files.length;
  counts.digest = digestOf(docPaths, files);
  return counts;
}

/**
 * SHA-256 over the sorted document paths and the sorted "name size md5" of each file. Ties a dry run,
 * a real run's inventory and its archive to exactly the same items without storing any path (paths
 * contain user ids) in the report.
 */
function digestOf(docPaths, files) {
  const lines = [
    ...[...docPaths].sort().map((p) => `doc ${p}`),
    ...files.map((f) => `file ${f.name} ${Number(f.size || 0)} ${f.md5Hash || ""}`).sort(),
  ];
  return crypto.createHash("sha256").update(lines.join("\n")).digest("hex");
}

/** Everything the script would retire, with counts. Reads only. */
async function inventory({ db, bucket }) {
  const docs = [];
  for (const name of RETIRED.rootCollections) {
    for (const ref of await db.collection(name).listDocuments()) await collectTree(ref, docs);
  }
  for (const name of RETIRED.userSubcollections) {
    const shape = new RegExp(`^users/[^/]+/${name}/[^/]+$`);
    for (const d of await queryAll(db.collectionGroup(name))) {
      if (shape.test(d.ref.path)) await collectTree(d.ref, docs);
    }
  }
  for (const p of RETIRED.docs) await collectTree(db.doc(p), docs);

  // A document can be reached twice (a retired user subcollection inside another); keep it once.
  const seen = new Set();
  const unique = docs.filter((d) => (seen.has(d.path) ? false : seen.add(d.path)));

  const files = [];
  for (const prefix of RETIRED.storagePrefixes) {
    const [found] = await bucket.getFiles({ prefix });
    files.push(...found);
  }

  const counts = countsOf(unique.map((d) => d.path), files.map(fileInfo));
  return { docs: unique, files, counts };
}

/** Counts of what must survive. Mixed groups exclude the documents [retired] would remove. */
async function keptCounts({ db, bucket }, retired) {
  const out = {};
  const count = async (q) => (await q.count().get()).data().count;
  for (const name of KEPT.collections) {
    const n = await count(db.collection(name));
    // meta/danceCategories is retired; the rest of meta is kept.
    out[name] = name === "meta" ? n - retired.docs.filter((d) => d.path.startsWith("meta/")).length : n;
  }
  for (const name of KEPT.collectionGroups) out[`*/${name}`] = await count(db.collectionGroup(name));
  for (const name of KEPT.mixedGroups) {
    const inRetired = retired.docs.filter((d) => {
      const s = d.path.split("/");
      return s.length % 2 === 0 && s[s.length - 2] === name;
    }).length;
    out[`*/${name} (not dance)`] = (await count(db.collectionGroup(name))) - inRetired;
  }
  for (const prefix of KEPT.storagePrefixes) {
    const [files] = await bucket.getFiles({ prefix });
    out[prefix] = files.length;
  }
  return out;
}

/** Name, size and MD5 of a bucket File from a listing (metadata as the bucket reported it). */
function fileInfo(f) {
  return { name: f.name, size: Number(f.metadata && f.metadata.size || 0), md5Hash: (f.metadata && f.metadata.md5Hash) || null };
}

/** The retired counts that must match between a dry run, an inventory and an archive. */
function comparable(counts) {
  return {
    documents: counts.documents, files: counts.files,
    totalDocuments: counts.totalDocuments, totalFiles: counts.totalFiles, digest: counts.digest,
  };
}

function sameCounts(a, b) {
  const norm = (c) => JSON.stringify(comparable(c), (k, v) => (v && typeof v === "object" && !Array.isArray(v)
    ? Object.fromEntries(Object.entries(v).sort(([x], [y]) => x.localeCompare(y))) : v));
  return norm(a) === norm(b);
}

/** The dry-run report a live real run needs: counts, digest and kept counts only (no paths, no content). */
function dryRunReport(report, now = new Date()) {
  return {
    format: REPORT_FORMAT, version: REPORT_VERSION, projectId: report.projectId, bucket: report.bucket, mode: report.mode,
    createdAt: now.toISOString(), retired: comparable(report.retired), kept: report.kept,
  };
}

/** Where a dry-run report may go: a new file outside the repository (shared check, safety.js). */
const checkReportPath = safety.checkReportPath;

/** Writes a dry-run report to a new file outside the repository. */
function writeDryRunReport(file, report, now = new Date()) {
  return safety.writeReport(file, dryRunReport(report, now));
}

/** Reads and checks a dry-run report for a live real run of [target]. Returns its retired counts. */
function checkDryRunReport(data, target, now = new Date(), label = "The dry-run report") {
  safety.checkReportHeader(data, { format: REPORT_FORMAT, version: REPORT_VERSION, target, now, label });
  if (data.bucket !== target.bucketName) throw new safety.RefusedError(`${label} is for bucket ${data.bucket}, not ${target.bucketName}; use the same --bucket for both runs.`);
  const r = data.retired;
  if (!r || typeof r.digest !== "string" || !Number.isInteger(r.totalDocuments) || !Number.isInteger(r.totalFiles)
    || typeof r.documents !== "object" || typeof r.files !== "object") {
    throw new safety.RefusedError(`${label} has no usable retired counts.`);
  }
  return r;
}

function readDryRunReport(file, label) {
  return safety.readReport(file, label);
}

/**
 * Checks a written archive before anything is deleted: complete and unchanged (checksums, via
 * readArchive), for this project, holding exactly the inventoried documents and files, and, for a
 * live run, with the same counts and digest as the dry run. Throws (nothing deleted) otherwise.
 */
function verifyArchive(dir, { projectId, inventory: inv, expected }) {
  const { manifest, docs } = archive.readArchive(dir);
  if (manifest.projectId !== projectId) throw new Error("The archive was written for another project; nothing was deleted.");
  const archivedPaths = docs.map((d) => d.path);
  const archivedFiles = manifest.storage.map((f) => ({ name: f.name, size: f.expectedSize, md5Hash: f.md5Hash }));
  const fromArchive = countsOf(archivedPaths, archivedFiles);
  if (!sameCounts(fromArchive, inv.counts)) {
    throw new Error("The archive does not hold exactly what was found; nothing was deleted.");
  }
  if (expected && !sameCounts(fromArchive, expected)) {
    throw new Error("The archive's counts do not match the dry run; nothing was deleted.");
  }
  return fromArchive;
}

function differences(before, after) {
  return Object.keys({ ...before, ...after })
    .filter((k) => before[k] !== after[k])
    .map((k) => ({ key: k, before: before[k], after: after[k] }));
}

/** Deletes exactly the archived documents (deepest first) and files. */
async function removeArchived({ db, bucket }, docs, files) {
  const writer = db.bulkWriter();
  const byDepth = [...docs].sort((a, b) => b.path.split("/").length - a.path.split("/").length);
  for (const d of byDepth) writer.delete(db.doc(d.path));
  await writer.close();
  for (const f of files) await bucket.file(f.name).delete({ ignoreNotFound: true });
}

/**
 * Runs the migration for a checked target. opts: { apply, archiveDir, now, dryRunReport, confirm }.
 * A live real run also needs [dryRunReport] (parsed report of a live dry run) and [confirm], an async
 * function that shows a prompt and returns what the owner typed. Returns a report: { mode, apply,
 * status, retired, kept, ... }. status is "dry-run", "nothing-to-do", "done", or "incomplete"
 * (something was left or a kept count changed; nothing is hidden).
 */
async function run(svc, opts = {}) {
  const target = svc.target;
  const now = opts.now || new Date();
  const live = target.mode === "live";
  if (opts.apply) {
    if (!target.apply) throw new safety.RefusedError("A real run needs a target checked with --apply.");
    if (!live && target.mode !== "emulator") throw new safety.RefusedError("Unknown target mode; nothing was done.");
    if (live && !target.liveApply) throw new safety.RefusedError("A live real run needs a target checked with --apply --live-apply.");
  }
  // Checked before any read, so a refused live run touches nothing.
  const expected = opts.apply && live ? checkDryRunReport(opts.dryRunReport, target, now) : null;
  if (opts.apply && live && typeof opts.confirm !== "function") {
    throw new safety.RefusedError("A live real run needs a typed confirmation from an interactive terminal.");
  }

  const before = await inventory(svc);
  const keptBefore = await keptCounts(svc, before);
  const report = {
    projectId: target.projectId, bucket: target.bucketName, mode: target.mode, apply: !!opts.apply, retired: before.counts, kept: keptBefore,
  };

  if (!opts.apply) return { ...report, status: "dry-run" };
  if (expected && !sameCounts(before.counts, expected)) {
    throw new safety.RefusedError("The retired data changed since the dry run (counts or items differ); nothing was written. Run the dry run again, then the real run straight after it.");
  }
  if (before.counts.totalDocuments === 0 && before.counts.totalFiles === 0) return { ...report, status: "nothing-to-do" };

  const dir = archive.prepareArchiveDir(opts.archiveDir, safety.repoRoot);
  const manifest = await archive.writeArchive(dir, {
    projectId: target.projectId, docs: before.docs, files: before.files, now, source: ARCHIVE_SOURCE, bucket: target.bucketName,
  });
  verifyArchive(dir, { projectId: target.projectId, inventory: before, expected });

  if (live) {
    const total = `${before.counts.totalDocuments} document(s) and ${before.counts.totalFiles} file(s)`;
    await safety.confirmProjectId(
      opts.confirm, target.projectId,
      `The archive in ${dir} is complete and matches the dry run (${total}). Going ahead deletes them from the live project.`,
      `nothing was deleted. The archive in ${dir} is kept.`,
    );
  }

  await removeArchived(svc, before.docs, before.files);

  const after = await inventory(svc);
  const keptAfter = await keptCounts(svc, after);
  const keptChanges = differences(keptBefore, keptAfter);
  const left = after.counts.totalDocuments + after.counts.totalFiles;
  return {
    ...report,
    status: left === 0 && keptChanges.length === 0 ? "done" : "incomplete",
    archive: { dir, documents: manifest.firestore.documents, files: manifest.storage.length },
    after: { retired: after.counts, kept: keptAfter },
    keptChanges,
  };
}

/** Asks on the terminal and returns the typed line (shared, safety.js). */
const promptTyped = safety.promptTyped;

function print(report, json) {
  if (json) { console.log(JSON.stringify(report, null, 2)); return; }
  const line = (k, v) => console.log(`  ${k.padEnd(32)} ${v}`);
  console.log(`Dance migration: ${report.status} (${report.mode}, project ${report.projectId}, bucket ${report.bucket})`);
  console.log(report.apply ? "Retired data found before the run:" : "Would archive and remove:");
  for (const [k, v] of Object.entries(report.retired.documents)) line(k, `${v} document(s)`);
  for (const [k, v] of Object.entries(report.retired.files)) line(k, `${v} file(s), ${report.retired.bytes[k]} bytes`);
  line("total", `${report.retired.totalDocuments} document(s), ${report.retired.totalFiles} file(s)`);
  console.log("Kept (must not change):");
  for (const [k, v] of Object.entries(report.kept)) line(k, v);
  if (report.archive) console.log(`Archive: ${report.archive.dir} (${report.archive.documents} document(s), ${report.archive.files} file(s))`);
  if (report.after) line("left after the run", `${report.after.retired.totalDocuments} document(s), ${report.after.retired.totalFiles} file(s)`);
  for (const c of report.keptChanges || []) line(`CHANGED ${c.key}`, `${c.before} -> ${c.after}`);
  if (report.status === "incomplete") console.log("Not everything went as expected: run again with a new --archive-dir, and check the changes above.");
}

const USAGE = "Usage: node scripts/migrate-dance/migrate.js --project <id> [--confirm-live-read <id>] [--write-dry-run-report <file>]"
  + " [--apply (--confirm-emulator | --live-apply --dry-run-report <file>) --archive-dir <dir>] [--bucket <name>] [--json]";

/** deps (tests): { adminServices, confirm, now }. */
async function main(argv, env = process.env, deps = {}) {
  const adminServices = deps.adminServices || safety.adminServices;
  const confirm = deps.confirm || promptTyped;
  let opts;
  let target;
  let reportData = null;
  try {
    opts = safety.parseArgs(argv, {
      "--archive-dir": "value", "--live-apply": "flag", "--dry-run-report": "value", "--write-dry-run-report": "value",
    });
    if (opts.archiveDir && !opts.apply) throw new safety.UsageError("--archive-dir is only used with --apply");
    if (opts.dryRunReport && !opts.liveApply) throw new safety.UsageError("--dry-run-report is only used with --apply --live-apply");
    if (opts.writeDryRunReport && opts.apply) throw new safety.UsageError("--write-dry-run-report is only used by a dry run (without --apply)");
    if (opts.writeDryRunReport) checkReportPath(opts.writeDryRunReport);
    target = safety.checkTarget(opts, env, { allowLiveApply: true });
    if (target.liveApply) {
      // Everything that can refuse a live run is checked here, before any Firebase service exists.
      reportData = readDryRunReport(opts.dryRunReport);
      checkDryRunReport(reportData, target, deps.now || new Date());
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
    report = await run(adminServices(target), {
      apply: target.apply, archiveDir: opts.archiveDir, dryRunReport: reportData, confirm, now: deps.now,
    });
    if (opts.writeDryRunReport) {
      const file = writeDryRunReport(opts.writeDryRunReport, report, deps.now);
      console.error(`Dry-run report written: ${file}`);
    }
  } catch (err) {
    if (err instanceof safety.RefusedError) {
      console.error(`Refused: ${err.message}`);
      return 2;
    }
    throw err;
  }
  print(report, opts.json);
  return report.status === "incomplete" ? 1 : 0;
}

if (require.main === module) {
  main(process.argv.slice(2))
    .then((code) => { process.exitCode = code; })
    .catch((err) => { console.error(`Failed: ${err.message || err}`); process.exitCode = 1; });
}

module.exports = {
  RETIRED, KEPT, ARCHIVE_SOURCE, REPORT_FORMAT, REPORT_VERSION, isRetiredDocPath, isRetiredFileName,
  inventory, keptCounts, run, main, categoryOf, countsOf, digestOf, sameCounts, dryRunReport,
  writeDryRunReport, checkReportPath, checkDryRunReport, readDryRunReport, verifyArchive, promptTyped, REPORT_MAX_AGE_MS,
};
