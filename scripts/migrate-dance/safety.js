// Safety gates shared by the dance migration scripts (T129, T131, T156, T157, T158; research R15).
//
// Rules, checked before any Firebase call:
// - `--project <id>` is always required; there is no default project.
// - Without `--apply` a script only reads (dry run). The dry run is the default.
// - Emulator real run (`--apply`): needs `--confirm-emulator`, and the Firestore and Storage emulator
//   variables must point at this machine. GOOGLE_APPLICATION_CREDENTIALS must not be set, so no live
//   credentials can be loaded by accident.
// - Live dry run: needs `--confirm-live-read <same id>` and the owner's own credentials. It never writes.
// - Live real run (owner-authorized: migrate.js T156, rebuildLeaderboard.js T157, restore.js T158;
//   each passes allowLiveApply): needs `--apply --live-apply`, `--confirm-live-read <same id>`, a
//   project on LIVE_APPLY_PROJECTS (chorevo-dea05), the owner's own credentials
//   (GOOGLE_APPLICATION_CREDENTIALS or the gcloud application-default file; never ambient or CI
//   credentials), `--archive-dir` and `--dry-run-report`. The script then checks its live dry-run
//   report (the helpers below), its archive and a typed confirmation of the project id before it
//   writes or deletes anything (README.md). A script that does not pass allowLiveApply refuses.
const path = require("node:path");
const fs = require("node:fs");
const crypto = require("node:crypto");
const { createRequire } = require("node:module");

const repoRoot = path.resolve(__dirname, "..", "..");
const functionsDir = path.join(repoRoot, "functions");
const requireFromFunctions = createRequire(path.join(functionsDir, "index.js"));

const PROJECT_ID = /^[a-z][a-z0-9-]{4,61}[a-z0-9]$/;
const LOOPBACK = new Set(["localhost", "127.0.0.1", "::1", "[::1]", "0.0.0.0"]);
/** The only projects a live real run may target (owner-authorized, T156). */
const LIVE_APPLY_PROJECTS = new Set(["chorevo-dea05"]);
/** Environment variables that mean the run is on a CI runner, not on the owner's machine. */
const CI_VARIABLES = ["CI", "GITHUB_ACTIONS", "BUILD_ID", "BUILDKITE", "GITLAB_CI", "TF_BUILD", "JENKINS_URL"];

class UsageError extends Error {}
class RefusedError extends Error {}

/** The host part of "host:port", "[::1]:port" or "http://host:port"; null when it cannot be read. */
function hostOf(value) {
  if (typeof value !== "string" || value.trim() === "") return null;
  const raw = value.trim().replace(/^https?:\/\//, "");
  if (raw.startsWith("[")) {
    const end = raw.indexOf("]");
    return end > 0 ? raw.slice(0, end + 1) : null;
  }
  return raw.split(":")[0].split("/")[0] || null;
}

/**
 * Parses the options the scripts share. [extra] maps more flag names to "flag" or "value".
 * Throws UsageError on anything unknown, missing or repeated.
 */
function parseArgs(argv, extra = {}) {
  const spec = {
    "--project": "value", "--apply": "flag", "--confirm-emulator": "flag",
    "--confirm-live-read": "value", "--bucket": "value", "--json": "flag", ...extra,
  };
  const out = {};
  for (let i = 0; i < argv.length; i++) {
    const name = argv[i];
    const kind = spec[name];
    if (!kind) throw new UsageError(`Unknown option: ${name}`);
    const key = name.replace(/^--/, "").replace(/-([a-z])/g, (_, c) => c.toUpperCase());
    if (key in out) throw new UsageError(`${name} given twice`);
    if (kind === "flag") { out[key] = true; continue; }
    const value = argv[i + 1];
    if (value === undefined || value.startsWith("--")) throw new UsageError(`${name} needs a value`);
    out[key] = value;
    i += 1;
  }
  if (!out.project) throw new UsageError("--project <id> is required (there is no default project)");
  if (!PROJECT_ID.test(out.project)) throw new UsageError(`Not a valid project id: ${out.project}`);
  return out;
}

/** Where the gcloud application-default credentials file lives for this environment. */
function adcPath(env, platform = process.platform) {
  if (env.CLOUDSDK_CONFIG) return path.join(env.CLOUDSDK_CONFIG, "application_default_credentials.json");
  if (platform === "win32") return env.APPDATA ? path.join(env.APPDATA, "gcloud", "application_default_credentials.json") : null;
  return env.HOME ? path.join(env.HOME, ".config", "gcloud", "application_default_credentials.json") : null;
}

/** Reads a credentials file far enough to know its type and project. Never returns or prints secrets. */
function readCredentialInfo(file, label, fsApi) {
  let parsed;
  try {
    parsed = JSON.parse(fsApi.readFileSync(file, "utf8"));
  } catch {
    throw new RefusedError(`${label} is not a readable JSON credentials file.`);
  }
  const type = parsed && typeof parsed.type === "string" ? parsed.type : null;
  if (!type) throw new RefusedError(`${label} has no credential type; use a service account key or run gcloud auth application-default login.`);
  return { type, projectId: typeof parsed.project_id === "string" ? parsed.project_id : null };
}

/**
 * The owner's own credentials for a live run: GOOGLE_APPLICATION_CREDENTIALS (an existing file) or
 * the gcloud application-default file. Refuses when neither is set, so the Admin SDK can never fall
 * back to ambient credentials (metadata server, a CI identity). Refuses on CI runners, and a service
 * account key for a different project. Returns { source, type } (no secrets).
 */
function checkLiveCredentials(projectId, env, { fsApi = fs, platform = process.platform } = {}) {
  const ci = CI_VARIABLES.find((name) => env[name]);
  if (ci) throw new RefusedError(`${ci} is set: live runs must be started by the owner on their own machine, not on a CI runner.`);

  let info;
  let source;
  if (env.GOOGLE_APPLICATION_CREDENTIALS) {
    const file = env.GOOGLE_APPLICATION_CREDENTIALS;
    if (!path.isAbsolute(file)) throw new RefusedError("GOOGLE_APPLICATION_CREDENTIALS must be an absolute path to your key file.");
    if (!fsApi.existsSync(file) || !fsApi.statSync(file).isFile()) throw new RefusedError("GOOGLE_APPLICATION_CREDENTIALS points at a file that does not exist.");
    info = readCredentialInfo(file, "GOOGLE_APPLICATION_CREDENTIALS", fsApi);
    source = "GOOGLE_APPLICATION_CREDENTIALS";
  } else {
    const file = adcPath(env, platform);
    if (!file || !fsApi.existsSync(file)) {
      throw new RefusedError("No credentials set: set GOOGLE_APPLICATION_CREDENTIALS to your key file, or run `gcloud auth application-default login`. Ambient credentials are never used.");
    }
    info = readCredentialInfo(file, "The application-default credentials file", fsApi);
    source = "application-default";
  }
  if (info.type === "service_account" && info.projectId && info.projectId !== projectId) {
    throw new RefusedError(`The service account key belongs to another project, not ${projectId}.`);
  }
  return { source, type: info.type };
}

/**
 * Decides whether the run may go ahead, from the options and the environment only.
 * [allowLiveApply] is true only for migrate.js (T156); other scripts keep refusing live writes.
 * Returns { mode: "emulator" | "live", apply, liveApply, projectId, bucketName, credentials, warnings }.
 * Throws RefusedError with the reason when it may not.
 */
function checkTarget(opts, env = process.env, { allowLiveApply = false, fsApi = fs, platform = process.platform } = {}) {
  const firestoreHost = env.FIRESTORE_EMULATOR_HOST;
  const storageHost = env.FIREBASE_STORAGE_EMULATOR_HOST || env.STORAGE_EMULATOR_HOST;
  const anyEmulator = Boolean(firestoreHost || storageHost);
  const apply = opts.apply === true;
  const warnings = [];
  const bucketName = opts.bucket || `${opts.project}.firebasestorage.app`;

  if (anyEmulator) {
    if (!firestoreHost || !storageHost) {
      throw new RefusedError("Set both FIRESTORE_EMULATOR_HOST and FIREBASE_STORAGE_EMULATOR_HOST (one without the other would send part of the run to a live project).");
    }
    for (const [name, value] of [["FIRESTORE_EMULATOR_HOST", firestoreHost], ["FIREBASE_STORAGE_EMULATOR_HOST", storageHost]]) {
      if (!LOOPBACK.has(hostOf(value))) throw new RefusedError(`${name} must point at this machine (localhost); got a different host.`);
    }
    if (env.GOOGLE_APPLICATION_CREDENTIALS) {
      throw new RefusedError("Unset GOOGLE_APPLICATION_CREDENTIALS: emulator runs must not load live credentials.");
    }
    if (opts.confirmLiveRead) throw new RefusedError("--confirm-live-read is for live projects; this run targets the emulators.");
    if (opts.liveApply) throw new RefusedError("--live-apply is for the live project; this run targets the emulators. Unset the emulator variables for a live run.");
    if (apply && !opts.confirmEmulator) {
      throw new RefusedError("A real run needs --confirm-emulator (and the emulators running) as well as --apply.");
    }
    if (!opts.project.startsWith("demo-")) warnings.push(`Project "${opts.project}" does not start with "demo-"; the emulators are still used because the emulator variables are set.`);
    return { mode: "emulator", apply, liveApply: false, projectId: opts.project, bucketName, credentials: null, warnings };
  }

  if (opts.confirmEmulator) throw new RefusedError("--confirm-emulator was given but the emulator variables are not set; refusing so nothing reaches a live project.");
  if (opts.liveApply && !apply) throw new RefusedError("--live-apply only makes sense with --apply; without --apply the run is a dry run.");
  if (apply) {
    if (!allowLiveApply) {
      throw new RefusedError("A real run is only allowed against the Firebase emulators. Running it on a live project needs a separately authorized change (README.md).");
    }
    if (!opts.liveApply) {
      throw new RefusedError("A real run against a live project needs --live-apply as well as --apply (README.md, live run).");
    }
    if (!LIVE_APPLY_PROJECTS.has(opts.project)) {
      throw new RefusedError(`A live real run is only authorized for ${[...LIVE_APPLY_PROJECTS].join(", ")}, not ${opts.project}.`);
    }
  }
  if (opts.confirmLiveRead !== opts.project) {
    throw new RefusedError(`A run against the live project reads real data. Repeat the project id with --confirm-live-read ${opts.project} to confirm.`);
  }
  if (apply) {
    if (!opts.archiveDir) throw new RefusedError("A live real run needs --archive-dir <new folder outside the repository>.");
    if (!opts.dryRunReport) throw new RefusedError("A live real run needs --dry-run-report <file> from a live dry run of the same project (--write-dry-run-report).");
  }
  const credentials = checkLiveCredentials(opts.project, env, { fsApi, platform });
  return { mode: "live", apply, liveApply: apply, projectId: opts.project, bucketName, credentials, warnings };
}

// ── Live dry-run reports and the typed confirmation (shared by the live real runs) ──────────────
// A live real run uses the report of a live dry run made just before it: same project, live mode, at
// most REPORT_MAX_AGE_MS old. Each script adds its own content check (counts and hashes, never names,
// emails, photo URLs, paths or document content) and compares the current data with it before writing.

/** A live real run uses a dry-run report at most this old (and never one from the future). */
const REPORT_MAX_AGE_MS = 24 * 60 * 60 * 1000;

const sha256 = (value) => crypto.createHash("sha256").update(value).digest("hex");

/** JSON with object keys sorted at every level, so equal data always gives the same text (and hash). */
function stableStringify(value) {
  return JSON.stringify(value, (k, v) => (v && typeof v === "object" && !Array.isArray(v)
    ? Object.fromEntries(Object.entries(v).sort(([x], [y]) => (x < y ? -1 : x > y ? 1 : 0))) : v));
}

/** Where a dry-run report may go: a new file outside the repository. Returns the absolute path. */
function checkReportPath(file) {
  const abs = path.resolve(file);
  const rel = path.relative(repoRoot, abs);
  if (rel === "" || (!rel.startsWith("..") && !path.isAbsolute(rel))) {
    throw new RefusedError("The dry-run report must be written outside the repository.");
  }
  if (fs.existsSync(abs)) throw new RefusedError("The dry-run report file already exists; use a new file for every dry run.");
  return abs;
}

/** Writes [data] to a new file outside the repository (never overwrites). Returns the absolute path. */
function writeReport(file, data) {
  const abs = checkReportPath(file);
  fs.writeFileSync(abs, `${JSON.stringify(data, null, 2)}\n`, { flag: "wx" });
  return abs;
}

function readReport(file, label = "The dry-run report") {
  try {
    return JSON.parse(fs.readFileSync(file, "utf8"));
  } catch {
    throw new RefusedError(`${label} could not be read as JSON.`);
  }
}

/**
 * The checks every live dry-run report gets: written by this script ([format], [version]), for this
 * project, from a live run, with a valid creation time that is not in the future and at most 24 hours old.
 */
function checkReportHeader(data, { format, version, target, now = new Date(), label = "The dry-run report" }) {
  if (!data || data.format !== format || data.version !== version) {
    throw new RefusedError(`${label} is not one this script wrote (format or version differs).`);
  }
  if (data.projectId !== target.projectId) throw new RefusedError(`${label} is for ${data.projectId}, not ${target.projectId}.`);
  if (data.mode !== "live") throw new RefusedError(`${label} comes from an emulator run; make a live dry run of the project.`);
  const created = Date.parse(data.createdAt);
  if (!Number.isFinite(created)) throw new RefusedError(`${label} has no valid creation time.`);
  const age = now.getTime() - created;
  if (age < 0) throw new RefusedError(`${label} is dated in the future.`);
  if (age > REPORT_MAX_AGE_MS) throw new RefusedError(`${label} is more than 24 hours old; run the dry run again.`);
  return data;
}

/** Asks on the terminal and returns the typed line. Refuses when there is no interactive terminal. */
function promptTyped(question, { input = process.stdin, output = process.stderr } = {}) {
  if (!input.isTTY) {
    return Promise.reject(new RefusedError("The typed confirmation needs an interactive terminal (stdin is not a TTY); nothing was written."));
  }
  const readline = require("node:readline");
  const rl = readline.createInterface({ input, output });
  return new Promise((resolve) => rl.question(question, (answer) => { rl.close(); resolve(answer); }));
}

/** CLI check before any Firebase service exists: a live real run must be able to ask on a terminal. */
function requireInteractive(deps, stdin = process.stdin) {
  if (!deps.confirm && !stdin.isTTY) {
    throw new RefusedError("A live real run asks for the project id to be typed, so it needs an interactive terminal (stdin is not a TTY).");
  }
}

/**
 * Shows [summary], asks for the project id through [confirm] and throws RefusedError ([stopped]
 * explains what was left untouched) unless the trimmed answer is exactly the project id.
 */
async function confirmProjectId(confirm, projectId, summary, stopped) {
  if (typeof confirm !== "function") throw new RefusedError(`A live real run needs a typed confirmation from an interactive terminal; ${stopped}`);
  const answer = await confirm(`${summary}\nType the project id (${projectId}) to go ahead, or anything else to stop: `);
  if (typeof answer !== "string" || answer.trim() !== projectId) {
    throw new RefusedError(`The typed project id did not match; ${stopped}`);
  }
}

/** Admin SDK services for an already checked target. One named app per project, so tests can reuse it. */
function adminServices(target) {
  const { initializeApp, getApps } = requireFromFunctions("firebase-admin/app");
  const { getFirestore } = requireFromFunctions("firebase-admin/firestore");
  const { getStorage } = requireFromFunctions("firebase-admin/storage");
  const name = `migrate-dance-${target.projectId}`;
  const app = getApps().find((a) => a.name === name) || initializeApp({ projectId: target.projectId }, name);
  return {
    db: getFirestore(app),
    get bucket() { return getStorage(app).bucket(target.bucketName); },
    target,
  };
}

/** Firestore classes from the same SDK copy the scripts use (for archive encoding). */
function firestoreTypes() {
  return requireFromFunctions("firebase-admin/firestore");
}

module.exports = {
  UsageError, RefusedError, parseArgs, checkTarget, checkLiveCredentials, adcPath, adminServices, firestoreTypes, hostOf,
  repoRoot, functionsDir, LIVE_APPLY_PROJECTS, CI_VARIABLES,
  REPORT_MAX_AGE_MS, sha256, stableStringify, checkReportPath, writeReport, readReport, checkReportHeader,
  promptTyped, requireInteractive, confirmProjectId,
};
