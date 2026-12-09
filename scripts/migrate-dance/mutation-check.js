#!/usr/bin/env node
// Mutation checks for the dance restore safety rules (T158). Each mutation breaks one safety rule
// in restore.js, archive.js or safety.js, runs the migration tests, and puts the file back byte for
// byte. A mutation is "caught" when at least one test fails. Development tool only: it never
// touches Firebase itself; the tests run against the local emulators.
//
//   cd functions
//   node ../scripts/migrate-dance/mutation-check.js            (all mutations, emulator suite)
//   node ../scripts/migrate-dance/mutation-check.js --unit     (no emulators: unit tests only)
//   node ../scripts/migrate-dance/mutation-check.js R1 A2      (only the named mutations)
//
// Close Android Studio and the Android emulator first: each run starts the Firebase emulators.
const fs = require("node:fs");
const path = require("node:path");
const { spawnSync } = require("node:child_process");

const DIR = __dirname;
const FUNCTIONS = path.join(DIR, "..", "..", "functions");

const MUTATIONS = [
  { id: "R1", what: "restore: archive source (migrate.js) not checked", file: "restore.js",
    from: "if (manifest.source !== migrate.ARCHIVE_SOURCE) {", to: "if (false) {" },
  { id: "R2", what: "restore: entries outside the dance paths allowed", file: "restore.js",
    from: "if (outsideDocs || outsideFiles) {", to: "if (false) {" },
  { id: "R3", what: "restore: existing targets (conflicts) not refused", file: "restore.js",
    from: "if (p.conflicts.totalDocuments || p.conflicts.totalFiles) {", to: "if (false) {" },
  { id: "R4", what: "restore: no comparison with the dry run", file: "restore.js",
    from: "if (expected && p.digest !== expected.digest) {", to: "if (false) {" },
  { id: "R5", what: "restore: no typed confirmation on a live run", file: "restore.js",
    from: "  if (live) {\n    await safety.confirmProjectId(", to: "  if (false) {\n    await safety.confirmProjectId(" },
  { id: "R6", what: "restore: restored counts not checked after the run", file: "restore.js",
    from: 'status: matches && !out.failedDocuments && !out.failedFiles ? "done" : "incomplete",', to: 'status: "done",' },
  { id: "R7", what: "restore: dry-run report's archive digest not checked", file: "restore.js",
    from: "if (data.archiveDigest !== src.archiveDigest) throw", to: "if (false) throw" },
  { id: "R8", what: "restore: archive bucket not checked", file: "restore.js",
    from: "if (manifest.bucket !== target.bucketName) {", to: "if (false) {" },
  { id: "R8b", what: "restore: dry-run report bucket not checked", file: "restore.js",
    from: "if (data.bucket !== target.bucketName) throw", to: "if (false) throw" },
  { id: "R9", what: "restore CLI: no interactive-terminal check", file: "restore.js",
    from: "      safety.requireInteractive(deps);\n", to: "" },
  { id: "R9b", what: "restore run(): no confirmation function required", file: "restore.js",
    from: 'if (target.apply && live && typeof opts.confirm !== "function") {', to: "if (false) {" },
  { id: "R10", what: "restore: archive project not checked", file: "restore.js",
    from: "if (manifest.projectId !== target.projectId) throw", to: "if (false) throw" },
  { id: "A1", what: "archive: documents written with set (overwrite) instead of create", file: "archive.js",
    from: "writer.create(db.doc(d.path), decode(d.data, db))", to: "writer.set(db.doc(d.path), decode(d.data, db))" },
  { id: "A2", what: "archive: files saved even if they already exist", file: "archive.js",
    from: "      if ((await target.exists())[0]) { failedFiles += 1; continue; }\n", to: "" },
  { id: "S1", what: "safety: any typed answer accepted", file: "safety.js",
    from: 'if (typeof answer !== "string" || answer.trim() !== projectId) {', to: 'if (typeof answer !== "string") {' },
];

function runTests(unit) {
  const env = { ...process.env };
  const args = unit
    ? [process.execPath, ["--test", "test/migrateDance.test.js"]]
    : [process.platform === "win32" ? "npm.cmd" : "npm", ["run", "test:migration"]];
  if (!unit) env.MIGRATION_TESTS_REQUIRE_EMULATOR = "1";
  const res = spawnSync(args[0], args[1], { cwd: FUNCTIONS, env, encoding: "utf8", shell: process.platform === "win32" && !unit, maxBuffer: 64 * 1024 * 1024 });
  const out = `${res.stdout || ""}\n${res.stderr || ""}`;
  const num = (name) => { const m = out.match(new RegExp(`^# ${name} (\\d+)`, "m")); return m ? Number(m[1]) : null; };
  return { code: res.status, pass: num("pass"), fail: num("fail"), skipped: num("skipped"), out };
}

function main() {
  const argv = process.argv.slice(2);
  const unit = argv.includes("--unit");
  const only = argv.filter((a) => !a.startsWith("--"));
  const chosen = only.length ? MUTATIONS.filter((m) => only.includes(m.id)) : MUTATIONS;

  // Every mutation must apply to exactly one place, or the check means nothing.
  for (const m of chosen) {
    const text = fs.readFileSync(path.join(DIR, m.file), "utf8").replace(/\r\n/g, "\n");
    const count = text.split(m.from).length - 1;
    if (count !== 1) { console.error(`${m.id}: expected the code once in ${m.file}, found ${count}. Stopped; nothing changed.`); process.exit(2); }
  }

  console.log(`Baseline run (${unit ? "unit tests only" : "emulator suite"})...`);
  const base = runTests(unit);
  console.log(`  pass ${base.pass}, fail ${base.fail}, skipped ${base.skipped}`);
  if (base.fail !== 0 || base.pass === null) {
    console.error("The tests do not pass before any change; fix that first. Last output lines:");
    console.error(base.out.split("\n").slice(-30).join("\n"));
    process.exit(2);
  }

  const results = [];
  for (const m of chosen) {
    const file = path.join(DIR, m.file);
    const original = fs.readFileSync(file);
    const crlf = original.includes(Buffer.from("\r\n"));
    const text = original.toString("utf8").replace(/\r\n/g, "\n").replace(m.from, m.to);
    try {
      fs.writeFileSync(file, crlf ? text.replace(/\n/g, "\r\n") : text);
      process.stdout.write(`${m.id} ${m.what} ... `);
      const r = runTests(unit);
      const caught = r.fail !== null && r.fail > 0;
      console.log(caught ? `caught (${r.fail} failed)` : `NOT caught (pass ${r.pass}, fail ${r.fail})`);
      results.push({ ...m, caught, failed: r.fail });
    } finally {
      fs.writeFileSync(file, original);
      if (!fs.readFileSync(file).equals(original)) { console.error(`Could not restore ${m.file}; put it back from git.`); process.exit(3); }
    }
  }

  console.log("\nResult:");
  for (const r of results) console.log(`  ${r.id.padEnd(4)} ${r.caught ? "caught" : "NOT caught"}  ${r.what}`);
  const caught = results.filter((r) => r.caught).length;
  console.log(`\n${caught} of ${results.length} caught (${unit ? "unit tests only" : "emulator suite"}). Files restored byte for byte.`);
  process.exitCode = caught === results.length ? 0 : 1;
}

main();
