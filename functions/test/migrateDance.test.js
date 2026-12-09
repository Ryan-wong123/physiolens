// T130 (and T131, T156, T157, T158): tests for the dance migration scripts in scripts/migrate-dance/ (research R15).
//
// Part 1 needs nothing: argument parsing, the safety gates, archive encoding, archive folder checks.
// Part 2 runs against the Firebase emulators only (never a live project):
//   cd functions && npm run test:migration
// Under plain `npm test` part 2 is reported as skipped. With MIGRATION_TESTS_REQUIRE_EMULATOR=1
// (CI) a missing emulator fails the run instead, so it cannot be skipped silently.
const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const os = require("node:os");
const path = require("node:path");

const scripts = path.join(__dirname, "..", "..", "scripts", "migrate-dance");
const safety = require(path.join(scripts, "safety.js"));
const archive = require(path.join(scripts, "archive.js"));
const migrate = require(path.join(scripts, "migrate.js"));
const rebuild = require(path.join(scripts, "rebuildLeaderboard.js"));
const restoreCli = require(path.join(scripts, "restore.js"));

const EMU = { FIRESTORE_EMULATOR_HOST: "127.0.0.1:8180", FIREBASE_STORAGE_EMULATOR_HOST: "127.0.0.1:9299" };
const args = (...a) => safety.parseArgs(a);
const quietly = async (fn) => {
  const original = console.error;
  console.error = () => {};
  try { return await fn(); } finally { console.error = original; }
};

// Owner credentials for the live-mode gate tests: a temporary folder with fake credential files.
// Nothing here talks to Google: checkTarget only reads the file's `type` and `project_id`.
const credDir = fs.mkdtempSync(path.join(os.tmpdir(), "dance-creds-"));
const credFile = (name, content) => {
  const file = path.join(credDir, name);
  fs.writeFileSync(file, typeof content === "string" ? content : JSON.stringify(content));
  return file;
};
const SA_KEY = credFile("sa.json", { type: "service_account", project_id: "chorevo-dea05", private_key: "not-a-real-key" });
const ADC_HOME = path.join(credDir, "home");
fs.mkdirSync(path.join(ADC_HOME, ".config", "gcloud"), { recursive: true });
fs.writeFileSync(path.join(ADC_HOME, ".config", "gcloud", "application_default_credentials.json"), JSON.stringify({ type: "authorized_user" }));
const EMPTY_HOME = path.join(credDir, "empty-home");
fs.mkdirSync(EMPTY_HOME);
const OWNER = { GOOGLE_APPLICATION_CREDENTIALS: SA_KEY }; // a live environment with the owner's key file
const LIVE = "chorevo-dea05";
const liveArgs = (...extra) => safety.parseArgs(
  ["--project", LIVE, "--confirm-live-read", LIVE, "--apply", "--live-apply", "--archive-dir", "x", "--dry-run-report", "r.json", ...extra],
  { "--archive-dir": "value", "--live-apply": "flag", "--dry-run-report": "value" },
);
const live = (opts, env = OWNER, extra = {}) => safety.checkTarget(opts, env, { allowLiveApply: true, platform: "linux", ...extra });
test.after(() => fs.rmSync(credDir, { recursive: true, force: true }));

// ── Part 1: no emulator needed ──────────────────────────────────────────────

test("--project is always required and there is no default project", () => {
  assert.throws(() => safety.parseArgs([]), /--project <id> is required/);
  assert.throws(() => safety.parseArgs(["--apply"]), /--project <id> is required/);
  assert.throws(() => safety.parseArgs(["--project"]), /needs a value/);
  assert.throws(() => safety.parseArgs(["--project", "Bad_Id"]), /Not a valid project id/);
  assert.throws(() => safety.parseArgs(["--project", "demo-x1", "--force"]), /Unknown option/);
  assert.throws(() => safety.parseArgs(["--project", "demo-x1", "--project", "demo-x2"]), /given twice/);
  assert.deepEqual(safety.parseArgs(["--project", "demo-x1"]), { project: "demo-x1" });
});

test("without --apply the run is a dry run, on the emulators", () => {
  const t = safety.checkTarget(args("--project", "demo-x1"), EMU);
  assert.equal(t.mode, "emulator");
  assert.equal(t.apply, false);
});

test("a real run needs --confirm-emulator as well as --apply", () => {
  assert.throws(() => safety.checkTarget(args("--project", "demo-x1", "--apply"), EMU), /needs --confirm-emulator/);
  const t = safety.checkTarget(args("--project", "demo-x1", "--apply", "--confirm-emulator"), EMU);
  assert.equal(t.apply, true);
  assert.equal(t.mode, "emulator");
});

test("a real run is refused when the emulators are not configured, even with every flag", () => {
  assert.throws(() => safety.checkTarget(args("--project", "chorevo-dea05", "--apply", "--confirm-emulator"), {}), /emulator variables are not set/);
  assert.throws(() => safety.checkTarget(args("--project", "chorevo-dea05", "--apply"), {}), /only allowed against the Firebase emulators/);
  assert.throws(() => safety.checkTarget(args("--project", "chorevo-dea05", "--apply", "--confirm-live-read", "chorevo-dea05"), {}), /only allowed against the Firebase emulators/);
});

test("half-configured or remote emulators are refused", () => {
  assert.throws(() => safety.checkTarget(args("--project", "demo-x1"), { FIRESTORE_EMULATOR_HOST: "127.0.0.1:8180" }), /Set both/);
  assert.throws(() => safety.checkTarget(args("--project", "demo-x1"), { FIREBASE_STORAGE_EMULATOR_HOST: "127.0.0.1:9299" }), /Set both/);
  assert.throws(() => safety.checkTarget(args("--project", "demo-x1"), { ...EMU, FIRESTORE_EMULATOR_HOST: "10.0.0.5:8080" }), /must point at this machine/);
  assert.throws(() => safety.checkTarget(args("--project", "demo-x1"), { ...EMU, FIREBASE_STORAGE_EMULATOR_HOST: "emu.example.com:9199" }), /must point at this machine/);
  for (const host of ["localhost:8080", "[::1]:8080", "http://127.0.0.1:9199"]) {
    assert.equal(safety.checkTarget(args("--project", "demo-x1"), { FIRESTORE_EMULATOR_HOST: host, STORAGE_EMULATOR_HOST: host }).mode, "emulator", host);
  }
});

test("emulator runs refuse to start while live credentials are configured", () => {
  assert.throws(() => safety.checkTarget(args("--project", "demo-x1"), { ...EMU, GOOGLE_APPLICATION_CREDENTIALS: "key.json" }), /Unset GOOGLE_APPLICATION_CREDENTIALS/);
});

test("a dry run against a live project needs the project id repeated and the owner's credentials, and never allows writes", () => {
  assert.throws(() => safety.checkTarget(args("--project", "chorevo-dea05"), OWNER), /--confirm-live-read chorevo-dea05/);
  assert.throws(() => safety.checkTarget(args("--project", "chorevo-dea05", "--confirm-live-read", "other-project"), OWNER), /--confirm-live-read chorevo-dea05/);
  assert.throws(() => safety.checkTarget(args("--project", "chorevo-dea05", "--confirm-live-read", "chorevo-dea05"), { HOME: EMPTY_HOME }, { platform: "linux" }), /No credentials set/);
  const t = safety.checkTarget(args("--project", "chorevo-dea05", "--confirm-live-read", "chorevo-dea05"), OWNER);
  assert.deepEqual([t.mode, t.apply, t.liveApply], ["live", false, false]);
  assert.deepEqual(t.credentials, { source: "GOOGLE_APPLICATION_CREDENTIALS", type: "service_account" });
  assert.throws(() => safety.checkTarget(args("--project", "demo-x1", "--confirm-live-read", "demo-x1"), EMU), /for live projects/);
});

test("a non-demo project on the emulators is allowed with a warning", () => {
  const t = safety.checkTarget(args("--project", "chorevo-dea05"), EMU);
  assert.equal(t.mode, "emulator");
  assert.match(t.warnings[0], /does not start with "demo-"/);
});

test("the CLIs exit with code 2 and touch nothing when refused", async () => {
  await quietly(async () => {
    assert.equal(await migrate.main(["--project", "chorevo-dea05", "--apply", "--confirm-emulator", "--archive-dir", os.tmpdir()], {}), 2);
    assert.equal(await migrate.main(["--project", "demo-x1", "--apply", "--archive-dir", os.tmpdir()], EMU), 2);
    assert.equal(await migrate.main(["--project", "demo-x1", "--archive-dir", os.tmpdir()], EMU), 2); // archive dir without --apply
    assert.equal(await migrate.main([], EMU), 2);
    assert.equal(await rebuild.main(["--project", "chorevo-dea05", "--apply"], {}), 2);
    assert.equal(await rebuild.main(["--project", "demo-x1", "--apply"], EMU), 2);
    assert.equal(await restoreCli.main(["--project", "demo-x1"], EMU), 2);
    assert.equal(await restoreCli.main(["--project", "chorevo-dea05", "--archive-dir", os.tmpdir(), "--apply", "--confirm-emulator"], {}), 2);
  });
});

test("archive encoding keeps every Firestore type and round-trips", () => {
  const { Timestamp, GeoPoint } = safety.firestoreTypes();
  const fakeDb = { doc: (p) => ({ path: p, fake: true }) };
  const value = {
    t: new Timestamp(1_700_000_000, 123), g: new GeoPoint(1.5, -2.25), b: Buffer.from([0, 255, 7]),
    n: NaN, inf: -Infinity, nested: [1, { x: null, y: "s" }], tricky: { __fs: "timestamp", seconds: 1 },
  };
  const enc = archive.encode(value);
  const json = JSON.parse(JSON.stringify(enc));
  assert.deepEqual(json.t, { __fs: "timestamp", seconds: 1_700_000_000, nanoseconds: 123 });
  assert.deepEqual(json.tricky.__fs, "map"); // a real map with an __fs key is wrapped
  const dec = archive.decode(json, fakeDb);
  assert.ok(dec.t instanceof Timestamp && dec.t.isEqual(value.t));
  assert.ok(dec.g instanceof GeoPoint && dec.g.isEqual(value.g));
  assert.deepEqual([...dec.b], [0, 255, 7]);
  assert.ok(Number.isNaN(dec.n));
  assert.equal(dec.inf, -Infinity);
  assert.deepEqual(dec.nested, [1, { x: null, y: "s" }]);
  assert.deepEqual(dec.tricky, { __fs: "timestamp", seconds: 1 });
  assert.throws(() => archive.decode({ __fs: "mystery" }, fakeDb), /Unknown archived type/);
});

test("the archive folder must be new or empty and outside the repository", () => {
  assert.throws(() => archive.prepareArchiveDir(undefined, safety.repoRoot), /--archive-dir/);
  assert.throws(() => archive.prepareArchiveDir(path.join(safety.repoRoot, "archive-test"), safety.repoRoot), /outside the repository/);
  assert.throws(() => archive.prepareArchiveDir(safety.repoRoot, safety.repoRoot), /outside the repository/);
  assert.equal(fs.existsSync(path.join(safety.repoRoot, "archive-test")), false);
  const base = fs.mkdtempSync(path.join(os.tmpdir(), "dance-archive-"));
  fs.writeFileSync(path.join(base, "x.txt"), "x");
  assert.throws(() => archive.prepareArchiveDir(base, safety.repoRoot), /not empty/);
  const fresh = archive.prepareArchiveDir(path.join(base, "new"), safety.repoRoot);
  assert.ok(fs.statSync(path.join(fresh, "storage")).isDirectory());
  fs.rmSync(base, { recursive: true, force: true });
});

test("a damaged archive is detected before it is trusted", () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "dance-archive-"));
  fs.mkdirSync(path.join(dir, "storage"));
  return archive.writeArchive(dir, { projectId: "demo-x1", docs: [{ path: "danceLibrary/d1", data: { a: 1 } }], files: [] }).then(() => {
    assert.equal(archive.readArchive(dir).docs.length, 1);
    fs.appendFileSync(path.join(dir, "firestore.jsonl"), "{\"path\":\"x/y\",\"data\":{}}\n");
    assert.throws(() => archive.readArchive(dir), /checksum/);
    fs.rmSync(dir, { recursive: true, force: true });
  });
});

// ── Part 1b: the owner-authorized live real run (T156), every refusal path ──

test("live real run: only a script that passes allowLiveApply may ask for it (migrate.js, and since T157/T158 the other two)", async () => {
  const opts = liveArgs();
  assert.throws(() => safety.checkTarget(opts, OWNER), /only allowed against the Firebase emulators/);
  assert.equal(live(opts).liveApply, true);
  await quietly(async () => {
    // Incomplete live real runs of the other scripts are still refused (their full refusal lists are in Part 1c).
    assert.equal(await rebuild.main(["--project", LIVE, "--confirm-live-read", LIVE, "--apply", "--live-apply"], OWNER), 2);
    assert.equal(await restoreCli.main(["--project", LIVE, "--confirm-live-read", LIVE, "--archive-dir", os.tmpdir(), "--apply", "--live-apply"], OWNER), 2);
    assert.equal(await rebuild.main(["--project", LIVE, "--confirm-live-read", LIVE, "--apply"], OWNER), 2);
  });
});

test("live real run: --apply without --live-apply, and --live-apply without --apply, are refused", () => {
  const o = liveArgs();
  assert.throws(() => live({ ...o, liveApply: undefined }), /needs --live-apply as well as --apply/);
  assert.throws(() => live({ ...o, apply: undefined }), /--live-apply only makes sense with --apply/);
});

test("live real run: --live-apply is refused while the emulator variables are set", () => {
  assert.throws(() => live({ ...liveArgs(), confirmLiveRead: undefined }, EMU), /--live-apply is for the live project/);
  assert.throws(() => live({ ...liveArgs(), confirmLiveRead: undefined, confirmEmulator: true }, EMU), /--live-apply is for the live project/);
  assert.throws(() => live({ ...liveArgs(), confirmEmulator: true }, {}), /emulator variables are not set/);
});

test("live real run: only chorevo-dea05 is authorized", () => {
  assert.deepEqual([...safety.LIVE_APPLY_PROJECTS], ["chorevo-dea05"]);
  for (const project of ["other-project1", "chorevo-dea06", "demo-physiolens"]) {
    assert.throws(() => live({ ...liveArgs(), project, confirmLiveRead: project }), /only authorized for chorevo-dea05/, project);
  }
});

test("live real run: the project id must be repeated with --confirm-live-read", () => {
  assert.throws(() => live({ ...liveArgs(), confirmLiveRead: undefined }), /--confirm-live-read chorevo-dea05/);
  assert.throws(() => live({ ...liveArgs(), confirmLiveRead: "chorevo-dea06" }), /--confirm-live-read chorevo-dea05/);
});

test("live real run: --archive-dir and --dry-run-report are required", () => {
  assert.throws(() => live({ ...liveArgs(), archiveDir: undefined }), /needs --archive-dir/);
  assert.throws(() => live({ ...liveArgs(), dryRunReport: undefined }), /needs --dry-run-report/);
});

test("live runs refuse without the owner's credentials: nothing set, or ambient credentials only", () => {
  for (const env of [{}, { HOME: EMPTY_HOME }, { CLOUDSDK_CONFIG: EMPTY_HOME }]) {
    assert.throws(() => live(liveArgs(), env), /No credentials set/, JSON.stringify(env));
  }
  // Windows looks under %APPDATA%\gcloud; missing APPDATA is refused too.
  assert.throws(() => live(liveArgs(), {}, { platform: "win32" }), /No credentials set/);
  assert.throws(() => live(liveArgs(), { APPDATA: EMPTY_HOME }, { platform: "win32" }), /No credentials set/);
});

test("live runs refuse a GOOGLE_APPLICATION_CREDENTIALS that is relative, missing, unreadable or untyped", () => {
  assert.throws(() => live(liveArgs(), { GOOGLE_APPLICATION_CREDENTIALS: "key.json" }), /must be an absolute path/);
  assert.throws(() => live(liveArgs(), { GOOGLE_APPLICATION_CREDENTIALS: path.join(credDir, "missing.json") }), /does not exist/);
  assert.throws(() => live(liveArgs(), { GOOGLE_APPLICATION_CREDENTIALS: credDir }), /does not exist/); // a folder
  assert.throws(() => live(liveArgs(), { GOOGLE_APPLICATION_CREDENTIALS: credFile("bad.json", "not json") }), /not a readable JSON/);
  assert.throws(() => live(liveArgs(), { GOOGLE_APPLICATION_CREDENTIALS: credFile("untyped.json", { project_id: LIVE }) }), /no credential type/);
  const badAdc = path.join(credDir, "bad-adc");
  fs.mkdirSync(badAdc);
  fs.writeFileSync(path.join(badAdc, "application_default_credentials.json"), "{");
  assert.throws(() => live(liveArgs(), { CLOUDSDK_CONFIG: badAdc }), /application-default credentials file is not a readable JSON/);
});

test("live runs refuse a service account key for another project", () => {
  const other = credFile("other.json", { type: "service_account", project_id: "someone-else-1" });
  assert.throws(() => live(liveArgs(), { GOOGLE_APPLICATION_CREDENTIALS: other }), /belongs to another project/);
});

test("live runs refuse on a CI runner, even with credentials", () => {
  for (const name of safety.CI_VARIABLES) {
    assert.throws(() => live(liveArgs(), { ...OWNER, [name]: "true" }), new RegExp(`${name} is set`), name);
  }
});

test("live runs accept the owner's key file or their gcloud application-default login", () => {
  assert.deepEqual(live(liveArgs()).credentials, { source: "GOOGLE_APPLICATION_CREDENTIALS", type: "service_account" });
  assert.deepEqual(live(liveArgs(), { HOME: ADC_HOME }).credentials, { source: "application-default", type: "authorized_user" });
  assert.deepEqual(live(liveArgs(), { CLOUDSDK_CONFIG: path.join(ADC_HOME, ".config", "gcloud") }).credentials, { source: "application-default", type: "authorized_user" });
  assert.deepEqual(live(liveArgs(), { APPDATA: path.join(ADC_HOME, ".config") }, { platform: "win32" }).credentials, { source: "application-default", type: "authorized_user" });
  const t = live(liveArgs());
  assert.deepEqual([t.mode, t.apply, t.liveApply, t.projectId], ["live", true, true, LIVE]);
});

const NOW_DATE = new Date("2026-12-09T12:00:00Z");
const LIVE_TARGET = { mode: "live", apply: true, liveApply: true, projectId: LIVE, bucketName: `${LIVE}.firebasestorage.app` };
const goodReport = (extra = {}) => ({
  format: "physiolens-dance-dry-run", version: 1, projectId: LIVE, bucket: `${LIVE}.firebasestorage.app`, mode: "live", createdAt: "2026-12-09T11:00:00Z",
  retired: { documents: { danceLibrary: 1 }, files: {}, totalDocuments: 1, totalFiles: 0, digest: "abc" }, kept: {}, ...extra,
});

test("the dry-run report must be this script's, for this project, from a live run, recent and complete", () => {
  const check = (r) => migrate.checkDryRunReport(r, LIVE_TARGET, NOW_DATE);
  assert.equal(check(goodReport()).digest, "abc");
  assert.throws(() => check(null), /not one this script wrote/);
  assert.throws(() => check(goodReport({ format: "something-else" })), /not one this script wrote/);
  assert.throws(() => check(goodReport({ version: 2 })), /not one this script wrote/);
  assert.throws(() => check(goodReport({ projectId: "demo-physiolens" })), /is for demo-physiolens, not chorevo-dea05/);
  assert.throws(() => check(goodReport({ mode: "emulator" })), /comes from an emulator run/);
  assert.throws(() => check(goodReport({ bucket: "chorevo-dea05.appspot.com" })), /is for bucket chorevo-dea05.appspot.com/);
  assert.throws(() => check(goodReport({ bucket: undefined })), /is for bucket undefined/);
  assert.throws(() => check(goodReport({ createdAt: "yesterday-ish" })), /no valid creation time/);
  assert.throws(() => check(goodReport({ createdAt: "2026-12-09T12:05:00Z" })), /dated in the future/);
  assert.throws(() => check(goodReport({ createdAt: "2026-12-08T11:59:59Z" })), /more than 24 hours old/);
  assert.throws(() => check(goodReport({ retired: { totalDocuments: 1 } })), /no usable retired counts/);
  assert.throws(() => check(goodReport({ retired: { ...goodReport().retired, totalFiles: "0" } })), /no usable retired counts/);
});

test("the dry-run report goes to a new file outside the repository and holds counts, never paths", () => {
  assert.throws(() => migrate.checkReportPath(path.join(safety.repoRoot, "report.json")), /outside the repository/);
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "dance-report-"));
  const existing = path.join(dir, "old.json");
  fs.writeFileSync(existing, "{}");
  assert.throws(() => migrate.checkReportPath(existing), /already exists/);
  const counts = migrate.countsOf(["danceLibrary/d1", "users/u1/points/current"], [{ name: "danceVideos/u1/d1.mp4", size: 3, md5Hash: "m" }]);
  const file = migrate.writeDryRunReport(path.join(dir, "report.json"),
    { projectId: LIVE, bucket: LIVE_TARGET.bucketName, mode: "live", retired: counts, kept: { users: 1 } }, NOW_DATE);
  const text = fs.readFileSync(file, "utf8");
  assert.equal(/u1|d1\.mp4|danceLibrary\/d1/.test(text), false, "no document path or file name in the report");
  const back = migrate.checkDryRunReport(migrate.readDryRunReport(file), LIVE_TARGET, NOW_DATE);
  assert.equal(migrate.sameCounts(back, counts), true);
  assert.throws(() => migrate.writeDryRunReport(file, { projectId: LIVE, mode: "live", retired: counts, kept: {} }), /already exists/);
  assert.throws(() => migrate.readDryRunReport(path.join(dir, "missing.json")), /could not be read/);
  fs.rmSync(dir, { recursive: true, force: true });
});

test("the digest changes when any item changes, and not when the order does", () => {
  const files = [{ name: "danceVideos/u1/a.mp4", size: 3, md5Hash: "m1" }, { name: "danceThumbnails/u1/a.jpg", size: 1, md5Hash: "m2" }];
  const base = migrate.digestOf(["danceLibrary/a", "danceLibrary/b"], files);
  assert.equal(migrate.digestOf(["danceLibrary/b", "danceLibrary/a"], [...files].reverse()), base);
  assert.notEqual(migrate.digestOf(["danceLibrary/a", "danceLibrary/c"], files), base);
  assert.notEqual(migrate.digestOf(["danceLibrary/a", "danceLibrary/b"], [{ ...files[0], md5Hash: "changed" }, files[1]]), base);
  assert.notEqual(migrate.digestOf(["danceLibrary/a", "danceLibrary/b"], [{ ...files[0], size: 4 }, files[1]]), base);
});

test("the archive is verified against the inventory and the dry run before anything is deleted", async () => {
  const docs = [{ path: "danceLibrary/d1", data: { a: 1 } }, { path: "users/u1/points/current", data: { p: 2 } }];
  const inv = { docs, files: [], counts: migrate.countsOf(docs.map((d) => d.path), []) };
  const write = async (projectId, archived) => {
    const dir = path.join(fs.mkdtempSync(path.join(os.tmpdir(), "dance-archive-")), "run");
    fs.mkdirSync(path.join(dir, "storage"), { recursive: true });
    await archive.writeArchive(dir, { projectId, docs: archived, files: [] });
    return dir;
  };
  const ok = await write(LIVE, docs);
  assert.equal(migrate.verifyArchive(ok, { projectId: LIVE, inventory: inv, expected: inv.counts }).totalDocuments, 2);
  // Internally consistent (checksums fine) but missing a document: refused.
  const partial = await write(LIVE, docs.slice(0, 1));
  assert.throws(() => migrate.verifyArchive(partial, { projectId: LIVE, inventory: inv, expected: null }), /does not hold exactly what was found/);
  // Same number of documents, different items: refused.
  const swapped = await write(LIVE, [docs[0], { path: "users/u2/points/current", data: {} }]);
  assert.throws(() => migrate.verifyArchive(swapped, { projectId: LIVE, inventory: inv, expected: null }), /does not hold exactly what was found/);
  // Written for another project: refused.
  const other = await write("demo-physiolens", docs);
  assert.throws(() => migrate.verifyArchive(other, { projectId: LIVE, inventory: inv, expected: null }), /another project/);
  // Matches the inventory but not the dry run: refused.
  const expected = migrate.countsOf(["danceLibrary/d1"], []);
  assert.throws(() => migrate.verifyArchive(ok, { projectId: LIVE, inventory: inv, expected }), /do not match the dry run/);
  // Changed after writing: refused by the checksums.
  fs.appendFileSync(path.join(ok, "firestore.jsonl"), "{}\n");
  assert.throws(() => migrate.verifyArchive(ok, { projectId: LIVE, inventory: inv, expected: null }), /checksum/);
  for (const d of [ok, partial, swapped, other]) fs.rmSync(path.dirname(d), { recursive: true, force: true });
});

test("the typed confirmation needs an interactive terminal", async () => {
  await assert.rejects(migrate.promptTyped("Type it: ", { input: { isTTY: false }, output: process.stderr }), /needs an interactive terminal/);
});

test("run() refuses a live real run without a valid report or a confirmation, before reading anything", async () => {
  const untouchable = new Proxy({}, { get() { throw new Error("must not be read"); } });
  const svc = { db: untouchable, bucket: untouchable, target: LIVE_TARGET };
  await assert.rejects(migrate.run(svc, { apply: true, now: NOW_DATE, confirm: async () => LIVE }), /not one this script wrote/);
  await assert.rejects(migrate.run(svc, { apply: true, now: NOW_DATE, dryRunReport: goodReport() }), /typed confirmation/);
  await assert.rejects(migrate.run({ ...svc, target: { ...LIVE_TARGET, liveApply: false } }, { apply: true, dryRunReport: goodReport(), confirm: async () => LIVE }), /--live-apply/);
  await assert.rejects(migrate.run({ ...svc, target: { ...LIVE_TARGET, apply: false } }, { apply: true, dryRunReport: goodReport(), confirm: async () => LIVE }), /checked with --apply/);
  await assert.rejects(migrate.run({ ...svc, target: { ...LIVE_TARGET, mode: "staging" } }, { apply: true, dryRunReport: goodReport(), confirm: async () => LIVE }), /Unknown target mode/);
});

test("the migrate CLI refuses every incomplete live real run with exit 2, before any Firebase service exists", async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), "dance-cli-"));
  const report = path.join(dir, "report.json");
  fs.writeFileSync(report, JSON.stringify(goodReport({ createdAt: new Date(Date.now() - 60_000).toISOString() })));
  const stale = path.join(dir, "stale.json");
  fs.writeFileSync(stale, JSON.stringify(goodReport({ createdAt: "2020-01-01T00:00:00Z" })));
  const never = () => { throw new Error("adminServices must not be reached"); };
  // A confirm function is supplied so the terminal check cannot hide the check each case is about.
  const deps = { adminServices: never, confirm: async () => LIVE };
  const base = ["--project", LIVE, "--confirm-live-read", LIVE, "--apply", "--live-apply", "--archive-dir", path.join(dir, "a")];
  const cases = [
    [[...base], OWNER], // no --dry-run-report
    [[...base, "--dry-run-report", path.join(dir, "missing.json")], OWNER],
    [[...base, "--dry-run-report", stale], OWNER],
    [[...base, "--dry-run-report", report], { HOME: EMPTY_HOME }], // no credentials
    [[...base, "--dry-run-report", report], { ...OWNER, GITHUB_ACTIONS: "true" }],
    [[...base, "--dry-run-report", report], { ...OWNER, ...EMU }],
    [["--project", LIVE, "--confirm-live-read", LIVE, "--apply", "--archive-dir", path.join(dir, "a"), "--dry-run-report", report], OWNER], // no --live-apply
    [["--project", "other-project1", "--confirm-live-read", "other-project1", "--apply", "--live-apply", "--archive-dir", path.join(dir, "a"), "--dry-run-report", report], OWNER],
    [["--project", LIVE, "--apply", "--live-apply", "--archive-dir", path.join(dir, "a"), "--dry-run-report", report], OWNER], // no --confirm-live-read
    [["--project", LIVE, "--confirm-live-read", LIVE, "--dry-run-report", report], OWNER], // report without a real run
    [["--project", LIVE, "--confirm-live-read", LIVE, "--write-dry-run-report", path.join(safety.repoRoot, "r.json")], OWNER],
    [["--project", LIVE, "--confirm-live-read", LIVE, "--write-dry-run-report", report], OWNER], // existing file
    [[...base, "--dry-run-report", report, "--write-dry-run-report", path.join(dir, "new.json")], OWNER],
  ];
  await quietly(async () => {
    for (const [argv, env] of cases) {
      assert.equal(await migrate.main(argv, { ...env, HOME: env.HOME || EMPTY_HOME }, deps), 2, argv.join(" "));
    }
    // Everything valid, but no interactive terminal under the test runner and no confirm supplied.
    if (!process.stdin.isTTY) {
      assert.equal(await migrate.main([...base, "--dry-run-report", report], OWNER, { adminServices: never }), 2);
    }
  });
  assert.equal(fs.existsSync(path.join(dir, "a")), false);
  assert.equal(fs.existsSync(path.join(safety.repoRoot, "r.json")), false);
  fs.rmSync(dir, { recursive: true, force: true });
});

// ── Part 1c: live real runs of rebuildLeaderboard.js (T157) and restore.js (T158), every refusal path ──
// No emulator: the shared gate, the report and archive checks and the CLIs (which must refuse before
// any Firebase service exists; adminServices throws if it is reached).

const sha = (s) => require("node:crypto").createHash("sha256").update(s).digest("hex");
const tmp = (prefix) => fs.mkdtempSync(path.join(os.tmpdir(), prefix));
const goodLbReport = (extra = {}) => ({
  format: rebuild.REPORT_FORMAT, version: 1, projectId: LIVE, mode: "live", createdAt: "2026-12-09T11:00:00Z",
  counts: { entriesBefore: 0, withPersonalFields: 0, optedIn: 0, remove: {}, write: {} }, items: [], digest: sha(""), ...extra,
});
const zeroMigrationReport = (extra = {}) => goodReport({
  retired: { documents: {}, files: {}, totalDocuments: 0, totalFiles: 0, digest: migrate.digestOf([], []) }, ...extra,
});
/** A fake bucket File for archive.writeArchive (no emulator): name, contents and the metadata the bucket reports. */
const fakeFile = (name, text = `bytes of ${name}`) => {
  const buf = Buffer.from(text);
  return {
    name,
    getMetadata: async () => [{ size: String(buf.length), md5Hash: require("node:crypto").createHash("md5").update(buf).digest("base64"), contentType: "application/octet-stream" }],
    download: async () => [buf],
  };
};
/** Writes a small archive the way migrate.js does (or with other [opts]) and returns its folder. */
async function fakeArchive(opts = {}) {
  const dir = path.join(tmp("dance-src-"), "run");
  fs.mkdirSync(path.join(dir, "storage"), { recursive: true });
  await archive.writeArchive(dir, {
    projectId: LIVE, source: migrate.ARCHIVE_SOURCE, bucket: LIVE_TARGET.bucketName,
    docs: [{ path: "danceLibrary/d1", data: { title: "Salsa" } }, { path: "users/u1/points/current", data: { totalPoints: 5 } }],
    files: [fakeFile("danceVideos/u1/d1.mp4")],
    ...opts,
  });
  return dir;
}
const rmTmp = (...dirs) => { for (const d of dirs) fs.rmSync(path.basename(d) === "run" ? path.dirname(d) : d, { recursive: true, force: true }); };

test("T157/T158: the shared gate lets rebuildLeaderboard.js and restore.js ask for a live real run, with the same checks", async () => {
  // Without allowLiveApply checkTarget still refuses; both scripts now pass it, so they reach the live checks.
  assert.throws(() => safety.checkTarget(liveArgs(), OWNER), /only allowed against the Firebase emulators/);
  for (const src of ["rebuildLeaderboard.js", "restore.js"]) {
    const text = fs.readFileSync(path.join(scripts, src), "utf8");
    assert.match(text, /safety\.checkTarget\(opts, env, \{ allowLiveApply: true \}\)/, src);
    assert.equal(/function checkLiveCredentials|CI_VARIABLES\s*=|LIVE_APPLY_PROJECTS\s*=/.test(text), false, `${src} reuses the gate in safety.js`);
  }
});

test("T157/T158: the typed confirmation accepts only the project id and needs a terminal", async () => {
  const prompts = [];
  const ask = (answer) => async (q) => { prompts.push(q); return answer; };
  await safety.confirmProjectId(ask(` ${LIVE}\n`), LIVE, "Summary.", "nothing was written.");
  assert.match(prompts[0], /^Summary\.\nType the project id \(chorevo-dea05\)/);
  for (const answer of ["chorevo-dea06", "", "yes", undefined, null, 42]) {
    await assert.rejects(safety.confirmProjectId(ask(answer), LIVE, "S", "nothing was written."), /did not match; nothing was written\./, String(answer));
  }
  await assert.rejects(safety.confirmProjectId(undefined, LIVE, "S", "nothing was written."), /needs a typed confirmation/);
  assert.throws(() => safety.requireInteractive({}, { isTTY: false }), /needs an interactive terminal/);
  safety.requireInteractive({}, { isTTY: true });
  safety.requireInteractive({ confirm: async () => LIVE }, { isTTY: false });
  await assert.rejects(safety.promptTyped("Type it: ", { input: { isTTY: false } }), /needs an interactive terminal/);
  assert.equal(safety.stableStringify({ b: 1, a: { d: 2, c: 3 } }), safety.stableStringify({ a: { c: 3, d: 2 }, b: 1 }));
});

test("T158: only the retired dance paths count as restorable", () => {
  for (const p of ["danceLibrary/d1", "danceLibrary/d1/likes/u2", "danceLibrary/ghost/comments/c1", "users/u1/points/current",
    "users/u1/danceLearningSessions/s1", "users/u1/streak/current", "users/u1/weeklyChallenges/w1/items/i1", "meta/danceCategories"]) {
    assert.equal(migrate.isRetiredDocPath(p), true, p);
  }
  for (const p of ["users/u1", "users/u1/consistency/current", "users/u1/exerciseSessions/s1", "leaderboardStats/u1", "meta/exerciseDiscovery",
    "meta/danceCategoriesX", "groups/g1/posts/p1", "exercises/e1/likes/u1", "danceLibrary", "danceLibrary/d1/likes", "danceLibrary//x",
    "danceLibrary/../users", "users/u1/points/../../x", "", null]) {
    assert.equal(migrate.isRetiredDocPath(p), false, String(p));
  }
  for (const n of ["danceVideos/u1/d1.mp4", "danceThumbnails/u1/d1.jpg", "danceTemplates/old.json"]) assert.equal(migrate.isRetiredFileName(n), true, n);
  for (const n of ["profilePhotos/u1/me.jpg", "groupVideos/u1/p1.mp4", "danceVideos/", "danceVideos/../profilePhotos/u1/me.jpg", "danceVideos//x", "/danceVideos/x", "dance/x", 7]) {
    assert.equal(migrate.isRetiredFileName(n), false, String(n));
  }
});

test("T158: restore.js refuses an archive that does not verify, is not from migrate.js, or reaches outside the dance paths", async () => {
  const check = (dir, target = LIVE_TARGET) => restoreCli.checkSourceArchive(dir, target);
  const ok = await fakeArchive();
  const src = check(ok);
  assert.deepEqual([src.counts.totalDocuments, src.counts.totalFiles], [2, 1]);
  assert.match(src.archiveDigest, /^[0-9a-f]{64}$/);

  const missing = path.join(tmp("dance-src-"), "nothing-here");
  assert.throws(() => check(missing), /does not verify \(a file is missing\)/);
  const damaged = await fakeArchive();
  fs.appendFileSync(path.join(damaged, "firestore.jsonl"), "{}\n");
  assert.throws(() => check(damaged), /does not verify \(firestore\.jsonl does not match its checksum/);
  const badFile = await fakeArchive();
  fs.appendFileSync(path.join(badFile, "storage", "0.bin"), "x");
  assert.throws(() => check(badFile), /does not verify \(Archived file storage\/0\.bin is incomplete or changed/);
  const leaderboard = await fakeArchive({ source: rebuild.ARCHIVE_SOURCE, docs: [{ path: "leaderboardStats/u1", data: {} }], files: [] });
  assert.throws(() => check(leaderboard), /not written by migrate\.js/);
  const unmarked = await fakeArchive({ source: null });
  assert.throws(() => check(unmarked), /not written by migrate\.js/);
  assert.throws(() => check(ok, { ...LIVE_TARGET, projectId: "demo-physiolens" }), /made from project chorevo-dea05, not demo-physiolens/);
  assert.throws(() => check(ok, { ...LIVE_TARGET, bucketName: "chorevo-dea05.appspot.com" }), /came from bucket chorevo-dea05\.firebasestorage\.app/);
  const outsideDoc = await fakeArchive({ docs: [{ path: "danceLibrary/d1", data: {} }, { path: "users/u1", data: { role: "admin" } }] });
  assert.throws(() => check(outsideDoc), /holds 1 document\(s\) and 0 file\(s\) outside the retired dance paths/);
  const outsideFile = await fakeArchive({ files: [fakeFile("danceVideos/u1/d1.mp4"), fakeFile("profilePhotos/u1/me.jpg")] });
  assert.throws(() => check(outsideFile), /holds 0 document\(s\) and 1 file\(s\) outside the retired dance paths/);
  const twice = await fakeArchive({ docs: [{ path: "danceLibrary/d1", data: {} }, { path: "danceLibrary/d1", data: { x: 1 } }] });
  assert.throws(() => check(twice), /lists a document or file twice/);
  rmTmp(ok, path.dirname(missing), damaged, badFile, leaderboard, unmarked, outsideDoc, outsideFile, twice);
});

test("T157: the leaderboard archive must hold exactly the current entries, from this script, for this project", async () => {
  const entries = [
    { path: "leaderboardStats/u1", data: { uid: "u1", displayName: "Ann Real", photoUrl: "https://example.invalid/a.jpg" } },
    { path: "leaderboardStats/u2", data: { uid: "u2", username: "bob", streak: 1 } },
  ];
  const write = async (opts) => {
    const dir = path.join(tmp("dance-lb-"), "run");
    fs.mkdirSync(path.join(dir, "storage"), { recursive: true });
    await archive.writeArchive(dir, { projectId: LIVE, source: rebuild.ARCHIVE_SOURCE, docs: entries, files: [], ...opts });
    return dir;
  };
  const check = (dir) => rebuild.verifyArchive(dir, { projectId: LIVE, existingDocs: entries });
  const ok = await write({});
  assert.deepEqual(check(ok), { documents: 2 });
  const missing = await write({ docs: entries.slice(1) });
  assert.throws(() => check(missing), /does not hold exactly the current entries/);
  const changed = await write({ docs: [entries[0], { ...entries[1], data: { ...entries[1].data, streak: 2 } }] });
  assert.throws(() => check(changed), /does not hold exactly the current entries/);
  const extra = await write({ docs: [...entries, { path: "leaderboardStats/u3", data: {} }] });
  assert.throws(() => check(extra), /does not hold exactly the current entries/);
  const withFile = await write({ files: [fakeFile("danceVideos/u1/d1.mp4")] });
  assert.throws(() => check(withFile), /does not hold exactly the current entries/);
  const fromMigrate = await write({ source: migrate.ARCHIVE_SOURCE });
  assert.throws(() => check(fromMigrate), /not written by this script/);
  const other = await write({ projectId: "demo-physiolens" });
  assert.throws(() => check(other), /another project/);
  const damaged = await write({});
  fs.appendFileSync(path.join(damaged, "firestore.jsonl"), "{}\n");
  assert.throws(() => check(damaged), /checksum/);
  rmTmp(ok, missing, changed, extra, withFile, fromMigrate, other, damaged);
});

test("T157: the leaderboard dry-run report must be this script's, for this project, live, recent and intact", () => {
  const check = (r) => rebuild.checkDryRunReport(r, LIVE_TARGET, NOW_DATE);
  assert.equal(check(goodLbReport()).digest, sha(""));
  assert.throws(() => check(goodReport()), /not one this script wrote/); // a migrate.js report
  assert.throws(() => check(goodLbReport({ version: 2 })), /not one this script wrote/);
  assert.throws(() => check(goodLbReport({ projectId: "demo-physiolens" })), /is for demo-physiolens/);
  assert.throws(() => check(goodLbReport({ mode: "emulator" })), /comes from an emulator run/);
  assert.throws(() => check(goodLbReport({ createdAt: "2026-12-08T11:59:59Z" })), /more than 24 hours old/);
  assert.throws(() => check(goodLbReport({ createdAt: "2026-12-09T12:00:01Z" })), /dated in the future/);
  assert.throws(() => check(goodLbReport({ createdAt: "soon" })), /no valid creation time/);
  assert.throws(() => check(goodLbReport({ counts: undefined })), /no usable counts and item hashes/);
  assert.throws(() => check(goodLbReport({ items: ["u1"], digest: sha("u1") })), /no usable counts and item hashes/); // not a hash
  assert.throws(() => check(goodLbReport({ items: [sha("a")] })), /no usable counts and item hashes/); // digest does not match the items
});

test("T157: the leaderboard rebuild refuses unless the migration dry run found nothing left", () => {
  const check = (r) => rebuild.checkMigrationReport(r, LIVE_TARGET, NOW_DATE);
  assert.equal(check(zeroMigrationReport()).totalDocuments, 0);
  assert.throws(() => check(goodReport()), /still shows retired dance data \(1 document\(s\), 0 file\(s\)\)/);
  assert.throws(() => check(zeroMigrationReport({ retired: { ...zeroMigrationReport().retired, totalFiles: 2 } })), /still shows retired dance data/);
  assert.throws(() => check(goodLbReport()), /migration dry-run report is not one this script wrote/);
  assert.throws(() => check(zeroMigrationReport({ createdAt: "2026-12-08T11:00:00Z" })), /migration dry-run report is more than 24 hours old/);
  assert.throws(() => check(zeroMigrationReport({ projectId: "other-project1" })), /migration dry-run report is for other-project1/);
  assert.throws(() => check(zeroMigrationReport({ mode: "emulator" })), /migration dry-run report comes from an emulator run/);
  assert.throws(() => check(zeroMigrationReport({ bucket: "chorevo-dea05.appspot.com" })), /migration dry-run report is for bucket/);
  assert.throws(() => check(undefined), /migration dry-run report is not one this script wrote/);
});

test("T158: the restore dry-run report must be this script's, for this archive, live, recent and intact", async () => {
  const dir = await fakeArchive();
  const src = restoreCli.checkSourceArchive(dir, LIVE_TARGET);
  const good = (extra = {}) => ({
    format: restoreCli.REPORT_FORMAT, version: 1, projectId: LIVE, bucket: LIVE_TARGET.bucketName, mode: "live", createdAt: "2026-12-09T11:00:00Z",
    archiveDigest: src.archiveDigest, archive: { totalDocuments: 2, totalFiles: 1 }, conflicts: { totalDocuments: 0, totalFiles: 0 },
    items: [sha("a")], digest: sha(sha("a")), ...extra,
  });
  const check = (r) => restoreCli.checkDryRunReport(r, LIVE_TARGET, src, NOW_DATE);
  assert.equal(check(good()).archiveDigest, src.archiveDigest);
  assert.throws(() => check(goodReport()), /not one this script wrote/);
  assert.throws(() => check(good({ projectId: "demo-physiolens" })), /is for demo-physiolens/);
  assert.throws(() => check(good({ mode: "emulator" })), /comes from an emulator run/);
  assert.throws(() => check(good({ createdAt: "2026-12-08T11:59:59Z" })), /more than 24 hours old/);
  assert.throws(() => check(good({ bucket: "x-bucket" })), /is for bucket x-bucket/);
  assert.throws(() => check(good({ archiveDigest: "0".repeat(64) })), /made for a different archive/);
  assert.throws(() => check(good({ digest: sha("other") })), /no usable counts and item hashes/);
  assert.throws(() => check(good({ conflicts: undefined })), /no usable counts and item hashes/);
  rmTmp(dir);
});

test("T157/T158: run() refuses a live real run without valid reports or a confirmation, before reading anything", async () => {
  const untouchable = new Proxy({}, { get() { throw new Error("must not be read"); } });
  const svc = (target = LIVE_TARGET) => ({ db: untouchable, bucket: untouchable, target });
  const confirm = async () => LIVE;
  const lb = { dryRunReport: goodLbReport(), migrationReport: zeroMigrationReport(), confirm, now: NOW_DATE };
  await assert.rejects(rebuild.run(svc(), { ...lb, dryRunReport: undefined }), /not one this script wrote/);
  await assert.rejects(rebuild.run(svc(), { ...lb, migrationReport: undefined }), /migration dry-run report is not one this script wrote/);
  await assert.rejects(rebuild.run(svc(), { ...lb, migrationReport: goodReport() }), /still shows retired dance data/);
  await assert.rejects(rebuild.run(svc(), { ...lb, confirm: undefined }), /typed confirmation/);
  await assert.rejects(rebuild.run(svc(), { ...lb, skipMigrationCheck: true, migrationReport: undefined, confirm: undefined }), /typed confirmation/);
  await assert.rejects(rebuild.run(svc({ ...LIVE_TARGET, liveApply: false }), lb), /--live-apply/);
  await assert.rejects(rebuild.run(svc({ ...LIVE_TARGET, mode: "staging" }), lb), /Unknown target mode/);

  const dir = await fakeArchive();
  const source = restoreCli.checkSourceArchive(dir, LIVE_TARGET);
  await assert.rejects(restoreCli.run(svc(), { source, confirm, now: NOW_DATE }), /not one this script wrote/);
  await assert.rejects(restoreCli.run(svc(), { archiveDir: path.join(dir, "missing"), confirm }), /does not verify/);
  await assert.rejects(restoreCli.run(svc({ ...LIVE_TARGET, liveApply: false }), { source, confirm }), /--live-apply/);
  await assert.rejects(restoreCli.run(svc({ ...LIVE_TARGET, mode: "staging" }), { source, confirm }), /Unknown target mode/);
  const report = {
    format: restoreCli.REPORT_FORMAT, version: 1, projectId: LIVE, bucket: LIVE_TARGET.bucketName, mode: "live", createdAt: "2026-12-09T11:00:00Z",
    archiveDigest: source.archiveDigest, archive: {}, conflicts: {}, items: [], digest: sha(""),
  };
  await assert.rejects(restoreCli.run(svc(), { source, dryRunReport: report, now: NOW_DATE }), /typed confirmation/);
  rmTmp(dir);
});

test("T157: the rebuild CLI refuses every incomplete live real run with exit 2, before any Firebase service exists", async () => {
  const dir = tmp("dance-cli-lb-");
  const put = (name, data) => { const f = path.join(dir, name); fs.writeFileSync(f, JSON.stringify(data)); return f; };
  const recent = new Date(Date.now() - 60_000).toISOString();
  const lbReport = put("lb.json", goodLbReport({ createdAt: recent }));
  const migReport = put("mig.json", zeroMigrationReport({ createdAt: recent }));
  const migLeft = put("mig-left.json", goodReport({ createdAt: recent }));
  const migStale = put("mig-stale.json", zeroMigrationReport({ createdAt: "2020-01-01T00:00:00Z" }));
  const lbStale = put("lb-stale.json", goodLbReport({ createdAt: "2020-01-01T00:00:00Z" }));
  const never = () => { throw new Error("adminServices must not be reached"); };
  const deps = { adminServices: never, confirm: async () => LIVE };
  const a = path.join(dir, "a");
  const head = ["--project", LIVE, "--confirm-live-read", LIVE, "--apply", "--live-apply"];
  const full = [...head, "--archive-dir", a, "--dry-run-report", lbReport, "--migration-report", migReport];
  const cases = [
    [[...head, "--archive-dir", a, "--migration-report", migReport], OWNER], // no --dry-run-report
    [[...head, "--archive-dir", a, "--dry-run-report", path.join(dir, "missing.json"), "--migration-report", migReport], OWNER],
    [[...head, "--archive-dir", a, "--dry-run-report", lbStale, "--migration-report", migReport], OWNER],
    [[...head, "--archive-dir", a, "--dry-run-report", migReport, "--migration-report", migReport], OWNER], // a migrate.js report as the rebuild report
    [[...head, "--dry-run-report", lbReport, "--migration-report", migReport], OWNER], // no --archive-dir
    [[...head, "--archive-dir", a, "--dry-run-report", lbReport], OWNER], // neither --migration-report nor --skip-migration-check
    [[...full, "--skip-migration-check"], OWNER], // both
    [[...head, "--archive-dir", a, "--dry-run-report", lbReport, "--migration-report", migLeft], OWNER], // migration not done
    [[...head, "--archive-dir", a, "--dry-run-report", lbReport, "--migration-report", migStale], OWNER],
    [[...head, "--archive-dir", a, "--dry-run-report", lbReport, "--migration-report", path.join(dir, "nope.json")], OWNER],
    [[...full, "--bucket", "chorevo-dea05.appspot.com"], OWNER], // migration report for another bucket
    [full, { HOME: EMPTY_HOME }], // no credentials
    [full, { GOOGLE_APPLICATION_CREDENTIALS: credFile("lb-other.json", { type: "service_account", project_id: "someone-else-1" }) }],
    [full, { ...OWNER, CI: "true" }],
    [full, { ...OWNER, ...EMU }],
    [full.filter((x) => x !== "--live-apply"), OWNER],
    [["--project", "other-project1", "--confirm-live-read", "other-project1", ...full.slice(4)], OWNER],
    [full.filter((x, i) => i !== 2 && i !== 3), OWNER], // no --confirm-live-read
    [["--project", LIVE, "--confirm-live-read", LIVE, "--migration-report", migReport], OWNER], // migration report without a real run
    [["--project", LIVE, "--confirm-live-read", LIVE, "--skip-migration-check"], OWNER],
    [["--project", LIVE, "--confirm-live-read", LIVE, "--archive-dir", a], OWNER], // archive dir without --apply
    [["--project", LIVE, "--confirm-live-read", LIVE, "--write-dry-run-report", path.join(safety.repoRoot, "lb.json")], OWNER],
    [["--project", LIVE, "--confirm-live-read", LIVE, "--write-dry-run-report", lbReport], OWNER], // existing file
    [[...full, "--write-dry-run-report", path.join(dir, "new.json")], OWNER],
  ];
  await quietly(async () => {
    for (const [argv, env] of cases) {
      assert.equal(await rebuild.main(argv, { ...env, HOME: env.HOME || EMPTY_HOME }, deps), 2, argv.join(" "));
    }
    if (!process.stdin.isTTY) assert.equal(await rebuild.main(full, OWNER, { adminServices: never }), 2); // no terminal
    // Control: with everything valid the CLI gets as far as creating the services (so the cases above are real refusals).
    await assert.rejects(rebuild.main(full, OWNER, deps), /adminServices must not be reached/);
    await assert.rejects(rebuild.main([...full.slice(0, -2), "--skip-migration-check"], OWNER, deps), /adminServices must not be reached/);
  });
  assert.equal(fs.existsSync(a), false);
  assert.equal(fs.existsSync(path.join(safety.repoRoot, "lb.json")), false);
  rmTmp(dir);
});

test("T158: the restore CLI refuses every incomplete live real run and every bad archive with exit 2, before any Firebase service exists", async () => {
  const dir = tmp("dance-cli-restore-");
  const src = await fakeArchive();
  const leaderboard = await fakeArchive({ source: rebuild.ARCHIVE_SOURCE, docs: [{ path: "leaderboardStats/u1", data: {} }], files: [] });
  const outside = await fakeArchive({ docs: [{ path: "users/u1", data: {} }], files: [] });
  const damaged = await fakeArchive();
  fs.appendFileSync(path.join(damaged, "firestore.jsonl"), "{}\n");
  const source = restoreCli.checkSourceArchive(src, LIVE_TARGET);
  const recent = new Date(Date.now() - 60_000).toISOString();
  const report = (extra = {}) => ({
    format: restoreCli.REPORT_FORMAT, version: 1, projectId: LIVE, bucket: LIVE_TARGET.bucketName, mode: "live", createdAt: recent,
    archiveDigest: source.archiveDigest, archive: {}, conflicts: {}, items: [], digest: sha(""), ...extra,
  });
  const put = (name, data) => { const f = path.join(dir, name); fs.writeFileSync(f, JSON.stringify(data)); return f; };
  const good = put("good.json", report());
  const stale = put("stale.json", report({ createdAt: "2020-01-01T00:00:00Z" }));
  const otherArchive = put("other.json", report({ archiveDigest: "0".repeat(64) }));
  const never = () => { throw new Error("adminServices must not be reached"); };
  const deps = { adminServices: never, confirm: async () => LIVE };
  const head = ["--project", LIVE, "--confirm-live-read", LIVE, "--apply", "--live-apply"];
  const full = [...head, "--archive-dir", src, "--dry-run-report", good];
  const cases = [
    [[...head, "--archive-dir", src], OWNER], // no --dry-run-report
    [[...head, "--archive-dir", src, "--dry-run-report", path.join(dir, "missing.json")], OWNER],
    [[...head, "--archive-dir", src, "--dry-run-report", stale], OWNER],
    [[...head, "--archive-dir", src, "--dry-run-report", otherArchive], OWNER],
    [[...head, "--archive-dir", src, "--dry-run-report", put("lbr.json", goodLbReport({ createdAt: recent }))], OWNER],
    [[...head, "--dry-run-report", good], OWNER], // no --archive-dir
    [[...head, "--archive-dir", leaderboard, "--dry-run-report", good], OWNER],
    [[...head, "--archive-dir", outside, "--dry-run-report", good], OWNER],
    [[...head, "--archive-dir", damaged, "--dry-run-report", good], OWNER],
    [[...head, "--archive-dir", path.join(dir, "no-archive"), "--dry-run-report", good], OWNER],
    [[...full, "--bucket", "chorevo-dea05.appspot.com"], OWNER],
    [full, { HOME: EMPTY_HOME }],
    [full, { ...OWNER, GITHUB_ACTIONS: "true" }],
    [full, { ...OWNER, ...EMU }],
    [full.filter((x) => x !== "--live-apply"), OWNER],
    [["--project", "other-project1", "--confirm-live-read", "other-project1", ...full.slice(4)], OWNER],
    [full.filter((x, i) => i !== 2 && i !== 3), OWNER], // no --confirm-live-read
    [["--project", LIVE, "--confirm-live-read", LIVE, "--archive-dir", src, "--dry-run-report", good], OWNER], // report without a real run
    [["--project", LIVE, "--confirm-live-read", LIVE, "--archive-dir", leaderboard], OWNER], // even a dry run refuses a bad archive
    [["--project", LIVE, "--confirm-live-read", LIVE, "--archive-dir", src, "--write-dry-run-report", path.join(safety.repoRoot, "rr.json")], OWNER],
    [["--project", LIVE, "--confirm-live-read", LIVE, "--archive-dir", src, "--write-dry-run-report", good], OWNER],
    [[...full, "--write-dry-run-report", path.join(dir, "new.json")], OWNER],
  ];
  await quietly(async () => {
    for (const [argv, env] of cases) {
      assert.equal(await restoreCli.main(argv, { ...env, HOME: env.HOME || EMPTY_HOME }, deps), 2, argv.join(" "));
    }
    if (!process.stdin.isTTY) assert.equal(await restoreCli.main(full, OWNER, { adminServices: never }), 2);
    await assert.rejects(restoreCli.main(full, OWNER, deps), /adminServices must not be reached/); // control
  });
  assert.equal(fs.existsSync(path.join(safety.repoRoot, "rr.json")), false);
  rmTmp(dir, src, leaderboard, outside, damaged);
});

// ── Part 2: Firebase emulators ──────────────────────────────────────────────

const PROJECT = process.env.GCLOUD_PROJECT || "demo-physiolens";
const emulatorReady = Boolean(process.env.FIRESTORE_EMULATOR_HOST && (process.env.FIREBASE_STORAGE_EMULATOR_HOST || process.env.STORAGE_EMULATOR_HOST));
const requireEmulator = process.env.MIGRATION_TESTS_REQUIRE_EMULATOR === "1";
const skip = emulatorReady ? false : "needs the Firebase emulators: cd functions && npm run test:migration";

if (requireEmulator) {
  test("the emulator tests are required here and the emulators are configured", () => {
    assert.ok(emulatorReady, "MIGRATION_TESTS_REQUIRE_EMULATOR=1 but the emulator variables are not set");
    assert.ok(PROJECT.startsWith("demo-"), `emulator project must be a demo- project, got ${PROJECT}`);
  });
}

let svcCache;
function services() {
  if (!svcCache) {
    assert.ok(PROJECT.startsWith("demo-"), "emulator tests use a demo- project only");
    const dry = safety.adminServices(safety.checkTarget(args("--project", PROJECT)));
    const real = safety.adminServices(safety.checkTarget(args("--project", PROJECT, "--apply", "--confirm-emulator")));
    svcCache = { dry, real };
  }
  return svcCache;
}

async function clearAll() {
  const res = await fetch(`http://${process.env.FIRESTORE_EMULATOR_HOST}/emulator/v1/projects/${PROJECT}/databases/(default)/documents`, { method: "DELETE" });
  assert.equal(res.ok, true, "could not clear the Firestore emulator");
  const [files] = await services().real.bucket.getFiles();
  for (const f of files) await f.delete();
}

const RETIRED_FILES = ["danceVideos/u1/d1.mp4", "danceThumbnails/u1/d1.jpg", "danceTemplates/u1/d1.json", "danceTemplates/old.json"];
const KEPT_FILES = ["profilePhotos/u1/me.jpg", "groupVideos/u1/p1.mp4", "groupThumbnails/u1/p1.jpg", "exerciseMedia/t1/e1/demo.mp4", "exerciseRefs/e1/v1.json"];
const RETIRED_DOCS = [
  "danceLibrary/d1", "danceLibrary/d1/likes/u2", "danceLibrary/d1/comments/c1", "danceLibrary/d2", "danceLibrary/ghost/likes/u1",
  "users/u1/danceLearningSessions/s1", "users/u1/points/current", "users/u1/sessionRewards/s1", "users/u1/achievements/current",
  "users/u1/weeklyChallenges/2026-12-07", "users/u1/streaks/current", "users/u2/streak/current", "meta/danceCategories",
];

async function seed() {
  const { Timestamp, GeoPoint } = safety.firestoreTypes();
  const { db, bucket } = services().real;
  const docs = {
    "users/u1": { username: "ann", leaderboardOptIn: true, displayName: "Ann Real", createdAt: new Timestamp(1_700_000_000, 5) },
    "users/u2": { username: "bob", leaderboardOptIn: false },
    "users/u3": { leaderboardOptIn: true },
    "users/u4": { username: "dee", leaderboardOptIn: true },
    "usernames/ann": { uid: "u1" }, "usernames/bob": { uid: "u2" },
    "groups/g1": { name: "Knee recovery", visibility: "public" },
    "groups/g1/members/u1": { uid: "u1", role: "owner" },
    "groups/g1/posts/p1": { uid: "u1", text: "Hello", hidden: false },
    "groups/g1/posts/p1/replies/r1": { uid: "u2", text: "Hi", hidden: false },
    "groupInvites/ABCD2345": { groupId: "g1" },
    "groupInvitations/i1": { groupId: "g1", inviteeUid: "u2", inviterUid: "u1" },
    "communityPosts/c1": { uid: "u2", text: "old forum" },
    "communityPosts/c1/replies/r1": { uid: "u1" },
    "meta/exerciseDiscovery": { counts: { KNEE: 1 } },
    "exercises/e1": { title: "Heel slide", authorUid: "t1" },
    "exercises/e1/likes/u1": { uid: "u1", liked: true },
    "exercises/e1/comments/c1": { uid: "u1", text: "Helpful" },
    "users/u1/exerciseSessions/s1": { repsTotal: 10, mode: "live" },
    "users/u1/consistency/current": { streak: 3, bestStreak: 5, weekCompleted: 2, weekPlanned: 4 },
    "users/u1/fcmTokens/tok": { token: "tok", platform: "android" },
    "users/u1/friends/u2": { since: 1 },
    "leaderboardStats/u1": { uid: "u1", displayName: "Ann Real", photoUrl: null, totalPracticeSessions: 2, avgSimilarityScore: 0.8, streakDays: 1, totalActiveDays: 1, updatedAt: 1 },
    "leaderboardStats/u2": { uid: "u2", displayName: "Bob", photoUrl: null, totalPracticeSessions: 1, avgSimilarityScore: 0.5, streakDays: 1, totalActiveDays: 1, updatedAt: 1 },
    "leaderboardStats/gone": { uid: "gone", displayName: "Deleted", photoUrl: null, totalPracticeSessions: 1, avgSimilarityScore: 0.1, streakDays: 0, totalActiveDays: 0, updatedAt: 1 },
    // Retired
    "danceLibrary/d1": {
      educatorUid: "u1", title: "Salsa", createdAt: new Timestamp(1_690_000_000, 0), place: new GeoPoint(1.3, 103.8),
      owner: db.doc("users/u1"), thumb: Buffer.from([1, 2, 3]), score: NaN, tags: ["a", { b: 1 }], odd: { __fs: "not a tag" },
    },
    "danceLibrary/d1/likes/u2": { uid: "u2", liked: true, createdAt: 1 },
    "danceLibrary/d1/comments/c1": { uid: "u2", text: "Cool", commentId: "c1" },
    "danceLibrary/d2": { educatorUid: "u2", title: "Private", visibility: "private" },
    "danceLibrary/ghost/likes/u1": { uid: "u1", liked: true }, // its dance document is gone
    "users/u1/danceLearningSessions/s1": { alignmentScore: 0.8, analysis: { danceId: "d1" } },
    "users/u1/points/current": { totalPoints: 50 },
    "users/u1/sessionRewards/s1": { points: 50 },
    "users/u1/achievements/current": { badges: ["first"] },
    "users/u1/weeklyChallenges/2026-12-07": { items: [] },
    "users/u1/streaks/current": { totalStreakActivities: 2 },
    "users/u2/streak/current": { days: 1 },
    "meta/danceCategories": { counts: { salsa: 1 }, labels: { salsa: "Salsa" } },
  };
  const writer = db.bulkWriter();
  for (const [p, d] of Object.entries(docs)) writer.set(db.doc(p), d);
  await writer.close();
  for (const name of [...RETIRED_FILES, ...KEPT_FILES]) {
    await bucket.file(name).save(Buffer.from(`bytes of ${name}`), {
      resumable: false, contentType: "application/octet-stream", metadata: { metadata: { firebaseStorageDownloadTokens: `token-${name.length}` } },
    });
  }
}

/** Every document in the emulator, encoded so Firestore types compare as plain values. */
async function snapshotDocs() {
  const { db } = services().real;
  const out = {};
  const walk = async (ref) => {
    const snap = await ref.get();
    if (snap.exists) out[ref.path] = archive.encode(snap.data());
    for (const col of await ref.listCollections()) for (const child of await col.listDocuments()) await walk(child);
  };
  for (const col of await db.listCollections()) for (const ref of await col.listDocuments()) await walk(ref);
  return out;
}

async function snapshotFiles() {
  const [files] = await services().real.bucket.getFiles();
  const out = {};
  for (const f of files) {
    const [m] = await f.getMetadata();
    out[f.name] = { md5Hash: m.md5Hash, size: String(m.size), contentType: m.contentType, metadata: m.metadata || null };
  }
  return out;
}

const newArchiveDir = () => path.join(fs.mkdtempSync(path.join(os.tmpdir(), "dance-archive-")), "run");
const without = (obj, keys) => Object.fromEntries(Object.entries(obj).filter(([k]) => !keys.includes(k)));

test("emulator: the dry run changes nothing and reports exactly what it would retire", { skip }, async () => {
  await clearAll();
  await seed();
  const docsBefore = await snapshotDocs();
  const filesBefore = await snapshotFiles();

  const report = await migrate.run(services().dry, {});
  assert.equal(report.status, "dry-run");
  assert.deepEqual(await snapshotDocs(), docsBefore);
  assert.deepEqual(await snapshotFiles(), filesBefore);

  assert.equal(report.retired.totalDocuments, RETIRED_DOCS.length);
  assert.equal(report.retired.totalFiles, RETIRED_FILES.length);
  assert.deepEqual(report.retired.documents, {
    danceLibrary: 2, "danceLibrary/*/likes": 2, "danceLibrary/*/comments": 1,
    "users/*/danceLearningSessions": 1, "users/*/points": 1, "users/*/sessionRewards": 1, "users/*/achievements": 1,
    "users/*/weeklyChallenges": 1, "users/*/streaks": 1, "users/*/streak": 1, "meta/danceCategories": 1,
  });
  assert.deepEqual(report.retired.files, { "danceVideos/": 1, "danceThumbnails/": 1, "danceTemplates/": 2 });
  assert.equal(report.kept.users, 4);
  assert.equal(report.kept["*/likes (not dance)"], 1);
  assert.equal(report.kept.meta, 1);
});

test("emulator: even with --apply in the options, a dry-run target writes nothing", { skip }, async () => {
  await clearAll();
  await seed();
  const before = await snapshotDocs();
  const filesBefore = await snapshotFiles();
  const dir = newArchiveDir();
  await assert.rejects(migrate.run(services().dry, { apply: true, archiveDir: dir }), safety.RefusedError);
  await assert.rejects(rebuild.run({ ...services().dry, target: { ...services().dry.target, apply: true, mode: "live" } }), safety.RefusedError);
  assert.deepEqual(await snapshotDocs(), before);
  assert.deepEqual(await snapshotFiles(), filesBefore);
  assert.equal(fs.existsSync(dir), false);
  fs.rmSync(path.dirname(dir), { recursive: true, force: true });
});

test("emulator: the real run archives first, removes the dance data and keeps everything else unchanged", { skip }, async () => {
  await clearAll();
  await seed();
  const docsBefore = await snapshotDocs();
  const filesBefore = await snapshotFiles();
  const dir = newArchiveDir();

  const report = await migrate.run(services().real, { archiveDir: dir, apply: true });
  assert.equal(report.status, "done", JSON.stringify(report.keptChanges));
  assert.deepEqual(report.keptChanges, []);
  assert.equal(report.after.retired.totalDocuments, 0);
  assert.equal(report.after.retired.totalFiles, 0);

  // Kept data is byte-for-byte what it was; retired data is gone; nothing new appeared.
  assert.deepEqual(await snapshotDocs(), without(docsBefore, RETIRED_DOCS));
  assert.deepEqual(await snapshotFiles(), without(filesBefore, RETIRED_FILES));

  // The archive is complete and checks out.
  const { manifest, docs } = archive.readArchive(dir);
  assert.equal(manifest.projectId, PROJECT);
  assert.deepEqual(docs.map((d) => d.path).sort(), [...RETIRED_DOCS].sort());
  assert.deepEqual(manifest.storage.map((f) => f.name).sort(), [...RETIRED_FILES].sort());
  assert.deepEqual(report.archive, { dir, documents: RETIRED_DOCS.length, files: RETIRED_FILES.length });
  fs.rmSync(path.dirname(dir), { recursive: true, force: true });
});

test("emulator: the archive restores the dance data exactly (rollback)", { skip }, async () => {
  await clearAll();
  await seed();
  const docsBefore = await snapshotDocs();
  const filesBefore = await snapshotFiles();
  const dir = newArchiveDir();
  await migrate.run(services().real, { archiveDir: dir, apply: true });

  const out = await archive.restoreArchive(services().real, dir);
  assert.deepEqual(out, { documents: RETIRED_DOCS.length, files: RETIRED_FILES.length });
  assert.deepEqual(await snapshotDocs(), docsBefore); // types included: timestamp, geopoint, reference, bytes, NaN
  assert.deepEqual(await snapshotFiles(), filesBefore); // contents, content types and download tokens
  fs.rmSync(path.dirname(dir), { recursive: true, force: true });
});

test("emulator: a second real run finds nothing to do and writes no archive", { skip }, async () => {
  await clearAll();
  await seed();
  const first = newArchiveDir();
  await migrate.run(services().real, { archiveDir: first, apply: true });
  const docs = await snapshotDocs();
  const second = newArchiveDir();
  const report = await migrate.run(services().real, { archiveDir: second, apply: true });
  assert.equal(report.status, "nothing-to-do");
  assert.equal(fs.existsSync(second), false);
  assert.deepEqual(await snapshotDocs(), docs);
  for (const d of [first, second]) fs.rmSync(path.dirname(d), { recursive: true, force: true });
});

test("emulator: a bad archive folder stops the real run before anything is deleted", { skip }, async () => {
  await clearAll();
  await seed();
  const before = await snapshotDocs();
  const filesBefore = await snapshotFiles();
  await assert.rejects(migrate.run(services().real, { archiveDir: path.join(safety.repoRoot, "dance-archive"), apply: true }), /outside the repository/);
  await assert.rejects(migrate.run(services().real, { apply: true }), /--archive-dir/);
  assert.deepEqual(await snapshotDocs(), before);
  assert.deepEqual(await snapshotFiles(), filesBefore);
  assert.equal(fs.existsSync(path.join(safety.repoRoot, "dance-archive")), false);
});

test("emulator (T131): the leaderboard is rebuilt as consistency stats for opted-in users only", { skip }, async () => {
  await clearAll();
  await seed();
  const dir = newArchiveDir();
  await migrate.run(services().real, { archiveDir: dir, apply: true });
  const docsBefore = await snapshotDocs();

  const NOW = 1_765_000_000_000;
  const dry = await rebuild.run(services().dry, { nowMs: NOW });
  assert.equal(dry.status, "dry-run");
  assert.deepEqual(await snapshotDocs(), docsBefore);
  assert.deepEqual(dry.counts, {
    entriesBefore: 3, withPersonalFields: 3, optedIn: 2,
    remove: { "not-opted-in": 1, "no-account": 1 },
    write: { "replaced-dance-entry": 1, created: 1 },
  });

  const real = await rebuild.run(services().real, { nowMs: NOW });
  assert.equal(real.status, "done", JSON.stringify(real.problems));
  const { db } = services().real;
  const entries = await db.collection("leaderboardStats").get();
  assert.deepEqual(entries.docs.map((d) => d.id).sort(), ["u1", "u4"]);
  assert.deepEqual(entries.docs.find((d) => d.id === "u1").data(), { uid: "u1", username: "ann", streak: 3, bestStreak: 5, weekCompleted: 2, weekPlanned: 4, updatedAt: NOW });
  assert.deepEqual(entries.docs.find((d) => d.id === "u4").data(), { uid: "u4", username: "dee", streak: 0, bestStreak: 0, weekCompleted: 0, weekPlanned: 0, updatedAt: NOW });
  assert.deepEqual(await rebuild.verify(services().real), []);

  // Nothing but leaderboardStats changed.
  const after = await snapshotDocs();
  const notBoard = (o) => Object.fromEntries(Object.entries(o).filter(([k]) => !k.startsWith("leaderboardStats/")));
  assert.deepEqual(notBoard(after), notBoard(docsBefore));

  // Running it again only refreshes.
  const again = await rebuild.run(services().real, { nowMs: NOW + 1 });
  assert.deepEqual(again.counts.write, { refreshed: 2 });
  assert.deepEqual(again.counts.remove, {});
  fs.rmSync(path.dirname(dir), { recursive: true, force: true });
});

// ── Part 2b: the live real run's checks, exercised on the emulators (T156) ───
// The target is marked "live" so run() takes the live path, but the Admin SDK still talks to the
// emulators (the emulator variables are set and the project is a demo- project). Never a live project.

function liveServices() {
  const real = services().real;
  assert.ok(PROJECT.startsWith("demo-") && process.env.FIRESTORE_EMULATOR_HOST, "live-path tests run on the emulators only");
  return { db: real.db, get bucket() { return real.bucket; }, target: { ...real.target, mode: "live", apply: true, liveApply: true } };
}
function liveDryServices() {
  const l = liveServices();
  return { db: l.db, get bucket() { return l.bucket; }, target: { ...l.target, apply: false, liveApply: false } };
}

async function liveDryRunReport(now = new Date()) {
  const dry = await migrate.run(liveDryServices(), { now });
  assert.equal(dry.status, "dry-run");
  return JSON.parse(JSON.stringify(migrate.dryRunReport(dry, now)));
}

test("emulator (T156): the live path archives, verifies, asks for the project id, then deletes", { skip }, async () => {
  await clearAll();
  await seed();
  const docsBefore = await snapshotDocs();
  const filesBefore = await snapshotFiles();
  const report = await liveDryRunReport();
  assert.deepEqual(await snapshotDocs(), docsBefore); // the live dry run wrote nothing
  const dir = newArchiveDir();
  const prompts = [];
  const confirm = async (question) => {
    prompts.push(question);
    // At the prompt: the archive is complete and verified, and nothing has been deleted yet.
    assert.equal(archive.readArchive(dir).docs.length, RETIRED_DOCS.length);
    assert.deepEqual(await snapshotDocs(), docsBefore);
    return ` ${PROJECT} `;
  };
  const out = await migrate.run(liveServices(), { apply: true, archiveDir: dir, dryRunReport: report, confirm });
  assert.equal(out.status, "done", JSON.stringify(out.keptChanges));
  assert.equal(prompts.length, 1);
  assert.match(prompts[0], new RegExp(`Type the project id \\(${PROJECT}\\)`));
  assert.match(prompts[0], new RegExp(`${RETIRED_DOCS.length} document\\(s\\) and ${RETIRED_FILES.length} file\\(s\\)`));
  assert.deepEqual(await snapshotDocs(), without(docsBefore, RETIRED_DOCS));
  assert.deepEqual(await snapshotFiles(), without(filesBefore, RETIRED_FILES));
  fs.rmSync(path.dirname(dir), { recursive: true, force: true });
});

test("emulator (T156): a wrong or empty typed project id deletes nothing and keeps the verified archive", { skip }, async () => {
  for (const typed of ["chorevo-dea05", "", "yes", undefined]) {
    await clearAll();
    await seed();
    const docsBefore = await snapshotDocs();
    const filesBefore = await snapshotFiles();
    const report = await liveDryRunReport();
    const dir = newArchiveDir();
    await assert.rejects(migrate.run(liveServices(), { apply: true, archiveDir: dir, dryRunReport: report, confirm: async () => typed }),
      /typed project id did not match; nothing was deleted/);
    assert.deepEqual(await snapshotDocs(), docsBefore, String(typed));
    assert.deepEqual(await snapshotFiles(), filesBefore, String(typed));
    assert.equal(archive.readArchive(dir).docs.length, RETIRED_DOCS.length);
    fs.rmSync(path.dirname(dir), { recursive: true, force: true });
  }
});

test("emulator (T156): data that changed after the dry run stops the live path before anything is written", { skip }, async () => {
  await clearAll();
  await seed();
  const report = await liveDryRunReport();
  // An old app version adds a like after the dry run.
  await services().real.db.doc("danceLibrary/d2/likes/u3").set({ uid: "u3", liked: true });
  const docsBefore = await snapshotDocs();
  const dir = newArchiveDir();
  let asked = false;
  await assert.rejects(migrate.run(liveServices(), { apply: true, archiveDir: dir, dryRunReport: report, confirm: async () => { asked = true; return PROJECT; } }),
    /changed since the dry run/);
  assert.equal(asked, false);
  assert.equal(fs.existsSync(dir), false);
  assert.deepEqual(await snapshotDocs(), docsBefore);
  fs.rmSync(path.dirname(dir), { recursive: true, force: true });
});

test("emulator (T156): same counts but different items, or a changed file, also stop the live path", { skip }, async () => {
  await clearAll();
  await seed();
  const report = await liveDryRunReport();
  const { db, bucket } = services().real;
  // Swap one retired document for another: every count stays the same, the digest does not.
  await db.doc("users/u1/points/current").delete();
  await db.doc("users/u2/points/current").set({ totalPoints: 1 });
  const dir = newArchiveDir();
  await assert.rejects(migrate.run(liveServices(), { apply: true, archiveDir: dir, dryRunReport: report, confirm: async () => PROJECT }), /changed since the dry run/);
  assert.equal(fs.existsSync(dir), false);

  await clearAll();
  await seed();
  const report2 = await liveDryRunReport();
  await bucket.file("danceVideos/u1/d1.mp4").save(Buffer.from("different bytes"), { resumable: false });
  const dir2 = newArchiveDir();
  await assert.rejects(migrate.run(liveServices(), { apply: true, archiveDir: dir2, dryRunReport: report2, confirm: async () => PROJECT }), /changed since the dry run/);
  assert.equal(fs.existsSync(dir2), false);
  assert.ok((await bucket.file("danceVideos/u1/d1.mp4").exists())[0]);
  for (const d of [dir, dir2]) fs.rmSync(path.dirname(d), { recursive: true, force: true });
});

test("emulator (T156): a stale, foreign or emulator dry-run report stops the live path before anything is read", { skip }, async () => {
  await clearAll();
  await seed();
  const docsBefore = await snapshotDocs();
  const now = new Date();
  const report = await liveDryRunReport(now);
  const emulatorReport = JSON.parse(JSON.stringify(migrate.dryRunReport(await migrate.run(services().dry, {}), now)));
  const dir = newArchiveDir();
  const attempt = (r, at = now) => migrate.run(liveServices(), { apply: true, archiveDir: dir, dryRunReport: r, confirm: async () => PROJECT, now: at });
  await assert.rejects(attempt(report, new Date(now.getTime() + migrate.REPORT_MAX_AGE_MS + 1)), /more than 24 hours old/);
  await assert.rejects(attempt({ ...report, projectId: "chorevo-dea05" }), /is for chorevo-dea05/);
  await assert.rejects(attempt(emulatorReport), /comes from an emulator run/);
  await assert.rejects(attempt({ ...report, retired: { ...report.retired, digest: "0".repeat(64) } }), /changed since the dry run/);
  assert.equal(fs.existsSync(dir), false);
  assert.deepEqual(await snapshotDocs(), docsBefore);
  fs.rmSync(path.dirname(dir), { recursive: true, force: true });
});

test("emulator (T156): without a confirmation function the live path refuses before reading", { skip }, async () => {
  await clearAll();
  await seed();
  const docsBefore = await snapshotDocs();
  const report = await liveDryRunReport();
  const dir = newArchiveDir();
  await assert.rejects(migrate.run(liveServices(), { apply: true, archiveDir: dir, dryRunReport: report }), /typed confirmation/);
  assert.equal(fs.existsSync(dir), false);
  assert.deepEqual(await snapshotDocs(), docsBefore);
  fs.rmSync(path.dirname(dir), { recursive: true, force: true });
});

test("emulator (T156): an archive folder inside the repository stops the live path before anything is deleted", { skip }, async () => {
  await clearAll();
  await seed();
  const docsBefore = await snapshotDocs();
  const report = await liveDryRunReport();
  const inside = path.join(safety.repoRoot, "dance-archive-live");
  await assert.rejects(migrate.run(liveServices(), { apply: true, archiveDir: inside, dryRunReport: report, confirm: async () => PROJECT }), /outside the repository/);
  assert.equal(fs.existsSync(inside), false);
  assert.deepEqual(await snapshotDocs(), docsBefore);
});

// ── Part 2c: the live flows of rebuildLeaderboard.js (T157) and restore.js (T158), on the emulators ──
// As in Part 2b the target is marked "live" but the Admin SDK talks to the emulators only.

const LB_NOW = 1_765_000_000_000;
// Names, emails, photo links, uids, titles, document ids and file names (category names such as
// "users/*/points" are counts, as in the migrate.js report, and are allowed).
const PRIVATE_TEXT = /Ann Real|Dee Secret|Salsa|example\.invalid|https?:|@|u[0-9]|"ann"|"bob"|"dee"|danceLibrary\/d|\.mp4|\.jpg|old\.json/;

/** Seeds, migrates on the emulators, adds a dance-era entry with a photo link and an email for u4. */
async function migratedBoard() {
  await clearAll();
  await seed();
  const dir = newArchiveDir();
  const out = await migrate.run(services().real, { archiveDir: dir, apply: true });
  assert.equal(out.status, "done");
  await services().real.db.doc("leaderboardStats/u4").set({
    uid: "u4", displayName: "Dee Secret", photoUrl: "https://example.invalid/dee.jpg", email: "dee@example.invalid", totalPracticeSessions: 3, updatedAt: 1,
  });
  return { migrationArchive: dir, migrationReport: await liveDryRunReport() };
}

async function leaderboardDryRunReport(now = new Date()) {
  const dry = await rebuild.run(liveDryServices(), { nowMs: LB_NOW, now });
  assert.equal(dry.status, "dry-run");
  return JSON.parse(JSON.stringify(rebuild.dryRunReport(dry, now)));
}

async function boardSnapshot() {
  const snap = await services().real.db.collection("leaderboardStats").get();
  return Object.fromEntries(snap.docs.map((d) => [d.id, archive.encode(d.data())]));
}

test("emulator (T157): the live rebuild archives the old entries, asks for the project id, then leaves only consistency entries", { skip }, async () => {
  const { migrationArchive, migrationReport } = await migratedBoard();
  assert.equal(migrationReport.retired.totalDocuments + migrationReport.retired.totalFiles, 0);
  const boardBefore = await boardSnapshot();
  const docsBefore = await snapshotDocs();
  const report = await leaderboardDryRunReport();
  assert.deepEqual(await snapshotDocs(), docsBefore); // the live dry run wrote nothing
  assert.deepEqual(report.counts, {
    entriesBefore: 4, withPersonalFields: 4, optedIn: 2,
    remove: { "not-opted-in": 1, "no-account": 1 }, write: { "replaced-dance-entry": 2 },
  });
  assert.equal(PRIVATE_TEXT.test(JSON.stringify(report)), false, "the report holds counts and hashes only");
  assert.equal(report.items.length, 4 + 2 + 2);

  const dir = newArchiveDir();
  const prompts = [];
  const confirm = async (question) => {
    prompts.push(question);
    // At the prompt: the archive is complete and verified, and nothing has been written yet.
    assert.deepEqual(archive.readArchive(dir).docs.map((d) => d.path).sort(), Object.keys(boardBefore).map((id) => `leaderboardStats/${id}`).sort());
    assert.deepEqual(await boardSnapshot(), boardBefore);
    return ` ${PROJECT} `;
  };
  const out = await rebuild.run(liveServices(), { nowMs: LB_NOW, dryRunReport: report, migrationReport, archiveDir: dir, confirm });
  assert.equal(out.status, "done", JSON.stringify(out.problems));
  assert.equal(prompts.length, 1);
  assert.match(prompts[0], new RegExp(`Type the project id \\(${PROJECT}\\)`));
  assert.match(prompts[0], /archive of 4 leaderboard entr\(ies\).*removes 2 entr\(ies\) and writes 2 consistency entr\(ies\)/);
  assert.doesNotMatch(prompts[0], /SKIPPED/);

  const board = await boardSnapshot();
  assert.deepEqual(board, {
    u1: { uid: "u1", username: "ann", streak: 3, bestStreak: 5, weekCompleted: 2, weekPlanned: 4, updatedAt: LB_NOW },
    u4: { uid: "u4", username: "dee", streak: 0, bestStreak: 0, weekCompleted: 0, weekPlanned: 0, updatedAt: LB_NOW },
  });
  assert.equal(Object.values(board).some((e) => "displayName" in e || "photoUrl" in e), false);
  // The archive holds every old entry exactly, so they can be put back.
  const { manifest, docs } = archive.readArchive(dir);
  assert.equal(manifest.source, "rebuildLeaderboard.js");
  assert.deepEqual(Object.fromEntries(docs.map((d) => [d.path.split("/")[1], d.data])), JSON.parse(JSON.stringify(boardBefore)));
  assert.deepEqual(out.archive, { dir, documents: 4 });
  // Nothing outside leaderboardStats changed.
  const notBoard = (o) => Object.fromEntries(Object.entries(o).filter(([k]) => !k.startsWith("leaderboardStats/")));
  assert.deepEqual(notBoard(await snapshotDocs()), notBoard(docsBefore));
  rmTmp(dir, migrationArchive);
});

test("emulator (T157): a wrong or empty typed project id writes nothing and keeps the verified archive", { skip }, async () => {
  const { migrationArchive, migrationReport } = await migratedBoard();
  const boardBefore = await boardSnapshot();
  const report = await leaderboardDryRunReport();
  for (const typed of ["chorevo-dea05", "", "yes", undefined]) {
    const dir = newArchiveDir();
    await assert.rejects(rebuild.run(liveServices(), { nowMs: LB_NOW, dryRunReport: report, migrationReport, archiveDir: dir, confirm: async () => typed }),
      /typed project id did not match; nothing was written/);
    assert.deepEqual(await boardSnapshot(), boardBefore, String(typed));
    assert.equal(archive.readArchive(dir).docs.length, 4);
    rmTmp(dir);
  }
  rmTmp(migrationArchive);
});

test("emulator (T157): any change after the dry run (opt-in, consistency, entry content) stops the rebuild before anything is written", { skip }, async () => {
  const changes = {
    "an opt-in": (db) => db.doc("users/u2").update({ leaderboardOptIn: true }),
    "a consistency record (same counts)": (db) => db.doc("users/u1/consistency/current").update({ streak: 4 }),
    "an entry's photo link (same counts)": (db) => db.doc("leaderboardStats/u4").update({ photoUrl: "https://example.invalid/new.jpg" }),
    "a new entry": (db) => db.doc("leaderboardStats/zz").set({ uid: "zz", displayName: "Z" }),
  };
  for (const [what, change] of Object.entries(changes)) {
    const { migrationArchive, migrationReport } = await migratedBoard();
    const report = await leaderboardDryRunReport();
    await change(services().real.db);
    const boardBefore = await boardSnapshot();
    const dir = newArchiveDir();
    let asked = false;
    await assert.rejects(rebuild.run(liveServices(), { nowMs: LB_NOW, dryRunReport: report, migrationReport, archiveDir: dir, confirm: async () => { asked = true; return PROJECT; } }),
      /changed since the dry run/, what);
    assert.equal(asked, false, what);
    assert.equal(fs.existsSync(dir), false, what);
    assert.deepEqual(await boardSnapshot(), boardBefore, what);
    rmTmp(dir, migrationArchive);
  }
});

test("emulator (T157): before the migration the rebuild is refused, unless --skip-migration-check and the typed id", { skip }, async () => {
  await clearAll();
  await seed(); // not migrated: the migrate.js live dry run still finds dance data
  const notMigrated = await liveDryRunReport();
  assert.ok(notMigrated.retired.totalDocuments > 0);
  const boardBefore = await boardSnapshot();
  const report = await leaderboardDryRunReport();
  const dir = newArchiveDir();
  await assert.rejects(rebuild.run(liveServices(), { nowMs: LB_NOW, dryRunReport: report, migrationReport: notMigrated, archiveDir: dir, confirm: async () => PROJECT }),
    /still shows retired dance data/);
  await assert.rejects(rebuild.run(liveServices(), { nowMs: LB_NOW, dryRunReport: report, archiveDir: dir, confirm: async () => PROJECT }),
    /migration dry-run report is not one this script wrote/);
  assert.equal(fs.existsSync(dir), false);
  assert.deepEqual(await boardSnapshot(), boardBefore);

  // Skipped on purpose: still asks for the typed id (the prompt says the check was skipped); a wrong answer writes nothing.
  const prompts = [];
  await assert.rejects(rebuild.run(liveServices(), { nowMs: LB_NOW, dryRunReport: report, skipMigrationCheck: true, archiveDir: dir, confirm: async (q) => { prompts.push(q); return "no"; } }),
    /did not match; nothing was written/);
  assert.match(prompts[0], /migration check was SKIPPED/);
  assert.deepEqual(await boardSnapshot(), boardBefore);
  const dir2 = newArchiveDir();
  const out = await rebuild.run(liveServices(), { nowMs: LB_NOW, dryRunReport: report, skipMigrationCheck: true, archiveDir: dir2, confirm: async () => PROJECT });
  assert.equal(out.status, "done", JSON.stringify(out.problems));
  assert.deepEqual(Object.keys(await boardSnapshot()).sort(), ["u1", "u4"]);
  rmTmp(dir, dir2);
});

test("emulator (T157): a stale, foreign, emulator or altered dry-run report, no confirmation, or an archive in the repository writes nothing", { skip }, async () => {
  const { migrationArchive, migrationReport } = await migratedBoard();
  const boardBefore = await boardSnapshot();
  const now = new Date();
  const report = await leaderboardDryRunReport(now);
  const emulatorReport = JSON.parse(JSON.stringify(rebuild.dryRunReport(await rebuild.run(services().dry, { nowMs: LB_NOW }), now)));
  const dir = newArchiveDir();
  const attempt = (r, extra = {}) => rebuild.run(liveServices(), { nowMs: LB_NOW, dryRunReport: r, migrationReport, archiveDir: dir, confirm: async () => PROJECT, now, ...extra });
  await assert.rejects(attempt(report, { now: new Date(now.getTime() + safety.REPORT_MAX_AGE_MS + 1) }), /more than 24 hours old/);
  await assert.rejects(attempt({ ...report, projectId: "chorevo-dea05" }), /is for chorevo-dea05/);
  await assert.rejects(attempt(emulatorReport), /comes from an emulator run/);
  const otherItems = report.items.map((h, i) => (i === 0 ? "f".repeat(64) : h)).sort();
  await assert.rejects(attempt({ ...report, items: otherItems, digest: sha(otherItems.join("\n")) }), /changed since the dry run/);
  await assert.rejects(attempt(report, { confirm: undefined }), /typed confirmation/);
  assert.equal(fs.existsSync(dir), false);
  const inside = path.join(safety.repoRoot, "leaderboard-archive-live");
  await assert.rejects(attempt(report, { archiveDir: inside }), /outside the repository/);
  assert.equal(fs.existsSync(inside), false);
  assert.deepEqual(await boardSnapshot(), boardBefore);
  rmTmp(dir, migrationArchive);
});

test("emulator (T157): the check after the run catches a leftover name or photo and a count that differs from the dry run", { skip }, async () => {
  await clearAll();
  const { db } = services().real;
  await db.doc("users/u1").set({ username: "ann", leaderboardOptIn: true });
  await db.doc("leaderboardStats/u1").set({ uid: "u1", username: "ann", streak: 0, bestStreak: 0, weekCompleted: 0, weekPlanned: 0, updatedAt: 1 });
  assert.deepEqual(await rebuild.verify(services().real, { expectedEntries: 1 }), []);
  assert.deepEqual(await rebuild.verify(services().real, { expectedEntries: 2 }), ["1 entr(ies) on the board, expected 2 from the dry run"]);
  await db.doc("leaderboardStats/u1").update({ photoUrl: "https://example.invalid/a.jpg" });
  const problems = await rebuild.verify(services().real, { expectedEntries: 1 });
  assert.ok(problems.includes("1 entr(ies) still hold displayName or photoUrl"), JSON.stringify(problems));
  await db.doc("leaderboardStats/u1").set({ uid: "u1", displayName: "Ann" });
  assert.ok((await rebuild.verify(services().real)).includes("1 entr(ies) still hold displayName or photoUrl"));
});

/** Seeds, migrates on the emulators (archive from migrate.js) and returns the snapshots from before. */
async function migratedWithArchive() {
  await clearAll();
  await seed();
  const docsBefore = await snapshotDocs();
  const filesBefore = await snapshotFiles();
  const dir = newArchiveDir();
  assert.equal((await migrate.run(services().real, { archiveDir: dir, apply: true })).status, "done");
  return { dir, docsBefore, filesBefore };
}

async function restoreDryRunReport(dir, now = new Date()) {
  const dry = await restoreCli.run(liveDryServices(), { archiveDir: dir, now });
  assert.equal(dry.status, "dry-run");
  return { dry, report: JSON.parse(JSON.stringify(restoreCli.dryRunReport(dry, now))) };
}

test("emulator (T158): the live restore checks the archive, warns, asks for the project id, then restores exactly the archive", { skip }, async () => {
  const { dir, docsBefore, filesBefore } = await migratedWithArchive();
  const docsMigrated = await snapshotDocs();
  const filesMigrated = await snapshotFiles();
  const { dry, report } = await restoreDryRunReport(dir);
  assert.deepEqual(await snapshotDocs(), docsMigrated); // the live dry run wrote nothing
  assert.deepEqual([dry.archive.totalDocuments, dry.archive.totalFiles, dry.conflicts.totalDocuments, dry.conflicts.totalFiles], [RETIRED_DOCS.length, RETIRED_FILES.length, 0, 0]);
  assert.match(dry.warning, /no Cloud Functions and no client rules/);
  assert.equal(PRIVATE_TEXT.test(JSON.stringify(report)), false, "the report holds counts and hashes only");
  assert.equal(report.items.length, RETIRED_DOCS.length + RETIRED_FILES.length);

  const prompts = [];
  const confirm = async (question) => {
    prompts.push(question);
    assert.deepEqual(await snapshotDocs(), docsMigrated); // nothing restored yet
    assert.deepEqual(await snapshotFiles(), filesMigrated);
    return PROJECT;
  };
  const out = await restoreCli.run(liveServices(), { archiveDir: dir, dryRunReport: report, confirm });
  assert.equal(out.status, "done", JSON.stringify(out));
  assert.equal(prompts.length, 1);
  assert.match(prompts[0], new RegExp(`restores ${RETIRED_DOCS.length} document\\(s\\).* and ${RETIRED_FILES.length} file\\(s\\)`));
  assert.match(prompts[0], /only the Admin SDK can read it/);
  assert.match(prompts[0], /deleteUserData still removes it per user/);
  assert.match(prompts[0], new RegExp(`Type the project id \\(${PROJECT}\\)`));
  assert.deepEqual(out.restored, { totalDocuments: RETIRED_DOCS.length, totalFiles: RETIRED_FILES.length, failedDocuments: 0, failedFiles: 0 });
  assert.deepEqual(await snapshotDocs(), docsBefore); // types included
  assert.deepEqual(await snapshotFiles(), filesBefore); // contents, content types and download tokens
  rmTmp(dir);
});

test("emulator (T158): anything already in the target is listed by count and nothing is restored, live or on the emulators", { skip }, async () => {
  const { dir } = await migratedWithArchive();
  const { db, bucket } = services().real;
  await db.doc("danceLibrary/d2").set({ educatorUid: "u2", title: "Written again by an old app" });
  await bucket.file("danceVideos/u1/d1.mp4").save(Buffer.from("new upload"), { resumable: false });
  const docsNow = await snapshotDocs();
  const filesNow = await snapshotFiles();
  const { dry, report } = await restoreDryRunReport(dir);
  assert.deepEqual(dry.conflicts, { documents: { danceLibrary: 1 }, files: { "danceVideos/": 1 }, totalDocuments: 1, totalFiles: 1 });
  let asked = false;
  await assert.rejects(restoreCli.run(liveServices(), { archiveDir: dir, dryRunReport: report, confirm: async () => { asked = true; return PROJECT; } }),
    /Already in the target: 1 document\(s\) \{"danceLibrary":1\} and 1 file\(s\) \{"danceVideos\/":1\}\. Nothing was restored; this version has no overwrite option/);
  await assert.rejects(restoreCli.run(services().real, { archiveDir: dir }), /Already in the target: 1 document/);
  assert.equal(await quietly(() => restoreCli.main(["--project", PROJECT, "--archive-dir", dir, "--apply", "--confirm-emulator"], { ...process.env, GOOGLE_APPLICATION_CREDENTIALS: "" })), 2);
  assert.equal(asked, false);
  assert.deepEqual(await snapshotDocs(), docsNow);
  assert.deepEqual(await snapshotFiles(), filesNow);
  rmTmp(dir);
});

test("emulator (T158): a wrong typed id, a changed target, an altered or foreign report, or no confirmation restores nothing", { skip }, async () => {
  const { dir } = await migratedWithArchive();
  const docsMigrated = await snapshotDocs();
  const filesMigrated = await snapshotFiles();
  const now = new Date();
  const { report } = await restoreDryRunReport(dir, now);
  const attempt = (r, extra = {}) => restoreCli.run(liveServices(), { archiveDir: dir, dryRunReport: r, confirm: async () => PROJECT, now, ...extra });
  for (const typed of ["chorevo-dea05", "", "yes", undefined]) {
    await assert.rejects(attempt(report, { confirm: async () => typed }), /did not match; nothing was restored/, String(typed));
  }
  await assert.rejects(attempt(report, { confirm: undefined }), /typed confirmation/);
  await assert.rejects(attempt(report, { now: new Date(now.getTime() + safety.REPORT_MAX_AGE_MS + 1) }), /more than 24 hours old/);
  await assert.rejects(attempt({ ...report, mode: "emulator" }), /comes from an emulator run/);
  await assert.rejects(attempt({ ...report, archiveDigest: "0".repeat(64) }), /different archive/);
  const otherItems = report.items.map((h, i) => (i === 0 ? "e".repeat(64) : h)).sort();
  await assert.rejects(attempt({ ...report, items: otherItems, digest: sha(otherItems.join("\n")) }), /changed since the dry run/);
  assert.deepEqual(await snapshotDocs(), docsMigrated);
  assert.deepEqual(await snapshotFiles(), filesMigrated);
  // Something appears in the target after the dry run: refused (listed as a conflict), nothing restored.
  await services().real.db.doc("users/u1/points/current").set({ totalPoints: 1 });
  await assert.rejects(attempt(report), /Already in the target: 1 document/);
  assert.equal((await services().real.db.doc("danceLibrary/d1").get()).exists, false);
  rmTmp(dir);
});

test("emulator (T158): restore.js refuses a leaderboard archive and an archive with entries outside the dance paths", { skip }, async () => {
  const { dir } = await migratedWithArchive();
  const docsMigrated = await snapshotDocs();
  const lbDir = newArchiveDir();
  await rebuild.run(services().real, { nowMs: LB_NOW, archiveDir: lbDir }); // the emulator rebuild can keep an archive too
  assert.equal(archive.readArchive(lbDir).manifest.source, "rebuildLeaderboard.js");
  await assert.rejects(restoreCli.run(liveDryServices(), { archiveDir: lbDir }), /not written by migrate\.js/);
  // A migrate.js-marked archive with valid checksums that would overwrite a profile.
  const forged = path.join(fs.mkdtempSync(path.join(os.tmpdir(), "dance-archive-")), "run");
  fs.mkdirSync(path.join(forged, "storage"), { recursive: true });
  await archive.writeArchive(forged, {
    projectId: PROJECT, source: migrate.ARCHIVE_SOURCE, bucket: services().real.target.bucketName,
    docs: [{ path: "danceLibrary/d9", data: {} }, { path: "users/u1", data: { role: "admin" } }], files: [],
  });
  await assert.rejects(restoreCli.run(liveDryServices(), { archiveDir: forged }), /outside the retired dance paths/);
  await assert.rejects(restoreCli.run(services().real, { archiveDir: forged }), /outside the retired dance paths/);
  const afterRebuild = await snapshotDocs();
  assert.equal(afterRebuild["users/u1"].role, undefined);
  assert.equal(afterRebuild["danceLibrary/d9"], undefined);
  const notBoard = (o) => Object.fromEntries(Object.entries(o).filter(([k]) => !k.startsWith("leaderboardStats/")));
  assert.deepEqual(notBoard(afterRebuild), notBoard(docsMigrated));
  rmTmp(dir, lbDir, forged);
});

test("emulator (T158): the restore never overwrites, even if something appears between the check and the write", { skip }, async () => {
  const { dir } = await migratedWithArchive();
  const { db, bucket } = services().real;
  await db.doc("danceLibrary/d1").set({ title: "newer" });
  await bucket.file("danceTemplates/old.json").save(Buffer.from("newer"), { resumable: false });
  const out = await archive.restoreArchiveNoOverwrite(services().real, dir, archive.readArchive(dir));
  assert.deepEqual([out.failedDocuments, out.failedFiles], [1, 1]);
  assert.deepEqual([out.documents, out.files], [RETIRED_DOCS.length - 1, RETIRED_FILES.length - 1]);
  assert.deepEqual((await db.doc("danceLibrary/d1").get()).data(), { title: "newer" });
  assert.equal((await bucket.file("danceTemplates/old.json").download())[0].toString(), "newer");
  rmTmp(dir);
});

test("emulator (T157): an archive that does not match the board stops the rebuild before the prompt and before any write", { skip }, async () => {
  const { migrationArchive, migrationReport } = await migratedBoard();
  const boardBefore = await boardSnapshot();
  const report = await leaderboardDryRunReport();
  const dir = newArchiveDir();
  const original = archive.writeArchive;
  archive.writeArchive = (d, o) => original(d, { ...o, docs: o.docs.slice(1) }); // an archive missing one entry
  let asked = false;
  try {
    await assert.rejects(rebuild.run(liveServices(), { nowMs: LB_NOW, dryRunReport: report, migrationReport, archiveDir: dir, confirm: async () => { asked = true; return PROJECT; } }),
      /does not hold exactly the current entries; nothing was written/);
  } finally {
    archive.writeArchive = original;
  }
  assert.equal(asked, false);
  assert.deepEqual(await boardSnapshot(), boardBefore);
  rmTmp(dir, migrationArchive);
});

test("emulator (T158): a restore that leaves anything out is reported as incomplete by the check after the run", { skip }, async () => {
  const { dir } = await migratedWithArchive();
  const { report } = await restoreDryRunReport(dir);
  const original = archive.restoreArchiveNoOverwrite;
  archive.restoreArchiveNoOverwrite = (svc, d, src) => original(svc, d, { ...src, docs: src.docs.slice(1), manifest: { ...src.manifest, storage: src.manifest.storage.slice(1) } });
  let out;
  try {
    out = await restoreCli.run(liveServices(), { archiveDir: dir, dryRunReport: report, confirm: async () => PROJECT });
  } finally {
    archive.restoreArchiveNoOverwrite = original;
  }
  assert.equal(out.status, "incomplete");
  assert.deepEqual([out.restored.totalDocuments, out.restored.totalFiles], [RETIRED_DOCS.length - 1, RETIRED_FILES.length - 1]);
  rmTmp(dir);
});
