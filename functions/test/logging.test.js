// functions/logging.js: logs carry ids and counts only (FR-062, constitution II).
const test = require("node:test");
const assert = require("node:assert/strict");
const { sanitizeMeta, describeError, createLogger, isForbiddenKey, FORBIDDEN_FRAGMENTS } = require("../logging");

function fakeBase() {
  const calls = [];
  const rec = (level) => (...args) => calls.push({ level, args });
  return { calls, debug: rec("debug"), info: rec("info"), warn: rec("warn"), error: rec("error") };
}

const HEALTH = "Pain level 8, note: knee surgery";

test("health and personal keys are dropped, whatever their spelling", () => {
  const keys = [
    "pain", "painLevel", "pain_level", "note", "notes", "sessionNote", "condition", "diagnosis",
    "injury", "surgeryType", "symptoms", "medication", "reps", "formScore", "romDegrees",
    "exerciseId", "exercise_id", "sessionId", "enrollmentId", "programId", "bodyArea",
    "email", "phone", "licenceRef", "token", "password",
  ];
  for (const key of keys) {
    assert.ok(isForbiddenKey(key), key);
    assert.deepEqual(sanitizeMeta({ [key]: 5 }), {}, key);
  }
});

test("counts under text-like keys survive but the text itself never does", () => {
  assert.deepEqual(sanitizeMeta({ comments: 3, posts: 1, message: 2 }), { comments: 3, posts: 1, message: 2 });
  assert.deepEqual(sanitizeMeta({ comment: "okay", message: "hi", title: "Knee", name: "Ann", text: "x1" }), {});
});

test("ids, counts, booleans and codes survive", () => {
  const meta = { uid: "u1", count: 3, sent: 2, failed: 0, dryRun: true, errorCode: "permission-denied", path: "users/u1/files" };
  assert.deepEqual(sanitizeMeta(meta), meta);
});

test("free text, nested values and non-finite numbers are dropped even under harmless keys", () => {
  const out = sanitizeMeta({
    detail: HEALTH, ok: 1, nested: { pain: 3 }, list: [1, 2], nan: NaN, inf: Infinity, nothing: null,
    undef: undefined, spaced: "two words", address: "x",
  });
  assert.deepEqual(out, { ok: 1 });
});

test("a string that looks like an email or has spaces or is too long is dropped", () => {
  assert.deepEqual(sanitizeMeta({ who: "a@b.com" }), {});
  assert.deepEqual(sanitizeMeta({ who: "x".repeat(129) }), {});
  assert.deepEqual(sanitizeMeta({ who: "x".repeat(128) }), { who: "x".repeat(128) });
});

test("bad meta objects give an empty result", () => {
  for (const bad of [undefined, null, "text", 5, ["pain"]]) assert.deepEqual(sanitizeMeta(bad), {});
});

test("describeError keeps the type and code, never the message or stack text", () => {
  const err = Object.assign(new TypeError(HEALTH), { code: "invalid-argument" });
  const d = describeError(err);
  assert.deepEqual(d, { errorName: "TypeError", errorCode: "invalid-argument" });
  assert.ok(!JSON.stringify(d).includes("Pain"));
  assert.deepEqual(describeError({ code: HEALTH }), {});
  assert.deepEqual(describeError(null), {});
});

test("the guarded logger sanitizes metadata on every level", () => {
  const base = fakeBase();
  const log = createLogger(base);
  for (const level of ["debug", "info", "warn", "error"]) {
    log[level]("Something happened", { uid: "u1", painLevel: 8, error: HEALTH, count: 2 });
  }
  assert.equal(base.calls.length, 4);
  for (const c of base.calls) {
    assert.equal(c.args[0], "Something happened");
    assert.deepEqual(c.args[1], { uid: "u1", count: 2 });
  }
  assert.deepEqual(base.calls.map((c) => c.level), ["debug", "info", "warn", "error"]);
});

test("logging an Error object records its type and code but not its message", () => {
  const base = fakeBase();
  createLogger(base).error(Object.assign(new RangeError(HEALTH), { code: 7 }), { uid: "u1" });
  const [message, meta] = base.calls[0].args;
  assert.equal(message, "Error");
  assert.deepEqual(meta, { errorName: "RangeError", errorCode: 7, uid: "u1" });
});

test("messages are trimmed and stripped of control characters", () => {
  const base = fakeBase();
  const log = createLogger(base);
  log.info("line one\nline two\u0007", {});
  log.info("x".repeat(500), {});
  assert.equal(base.calls[0].args[0], "line one line two ");
  assert.equal(base.calls[1].args[0].length, 200);
});

test("calls without metadata still work", () => {
  const base = fakeBase();
  createLogger(base).info("Plain");
  assert.deepEqual(base.calls[0].args, ["Plain", {}]);
});

test("the forbidden list covers the health terms named in the privacy requirement", () => {
  for (const term of ["pain", "note", "condition"]) assert.ok(FORBIDDEN_FRAGMENTS.includes(term), term);
});

// T160 (constitution II, FR-062): the message itself is screened too, not only the metadata,
// so a message that names a health detail never reaches Cloud Logging.
test("a message with a health word is replaced by a neutral one, metadata still cleaned", () => {
  const base = fakeBase();
  const log = createLogger(base);
  for (const message of [
    "Pain alert", "Severe PAIN reported", "pain_level 8", "Session notes saved", "Knee surgery booked",
    "Injury recorded", "New diagnosis", "Symptoms logged", "Medication changed", "Condition updated",
    "10 reps done", "Form score low", "ROM degrees 40", "Body area KNEE",
  ]) {
    log.info(message, { uid: "u1", painLevel: 9 });
  }
  for (const c of base.calls) {
    assert.equal(c.args[0], "Log message withheld (health term)");
    assert.deepEqual(c.args[1], { uid: "u1" });
  }
});

test("everyday messages that only look close to a health word are kept", () => {
  const base = fakeBase();
  const log = createLogger(base);
  const kept = [
    "Therapist alert", "Could not delete user files", "Profile email cleanup", "Report handled",
    "Program hidden until fixed", "Verification reviewed", "Cannot exceed the limit", "Group invitation push",
  ];
  for (const message of kept) log.info(message, {});
  assert.deepEqual(base.calls.map((c) => c.args[0]), kept);
});

test("every message the functions log today passes the message screen unchanged", () => {
  const fs = require("node:fs");
  const path = require("node:path");
  const dir = path.join(__dirname, "..");
  const files = fs.readdirSync(dir).filter((f) => f.endsWith(".js"));
  const messages = [];
  for (const f of files) {
    const src = fs.readFileSync(path.join(dir, f), "utf8");
    for (const m of src.matchAll(/logger\.(?:info|warn|error|debug)\(\s*"([^"]+)"/g)) messages.push(m[1]);
  }
  assert.ok(messages.length >= 20, `found ${messages.length}`);
  const base = fakeBase();
  const log = createLogger(base);
  for (const message of messages) log.info(message, {});
  assert.deepEqual(base.calls.map((c) => c.args[0]), messages);
});
