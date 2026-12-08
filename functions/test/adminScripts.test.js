// T057, T149: the owner-run admin scripts in scripts/admin/ (research R1, FR-090).
// They share functions/therapist.js with the callables; here they run against the fakes.
const test = require("node:test");
const assert = require("node:assert/strict");
const path = require("node:path");
const h = require("./support/harness");

h.install(); // stub the Firebase SDK before the scripts load functions/therapist.js
const scripts = path.join(__dirname, "..", "..", "scripts", "admin");
const review = require(path.join(scripts, "reviewTherapist.js"));
const listPending = require(path.join(scripts, "listPendingTherapists.js"));

const NOW = Date.UTC(2026, 11, 8, 3);
const ADMIN = { boss: { customClaims: { admin: true } }, t1: {}, t2: {} };

// ── reviewTherapist.js ──────────────────────────────────────────────────────

test("arguments: uid, decision and reviewer are required; the note is optional", () => {
  assert.deepEqual(review.parseArgs(["t1", "verify", "--reviewer", "boss"]), { uid: "t1", decision: "verify", reviewer: "boss", note: null });
  assert.deepEqual(review.parseArgs(["--reviewer", "boss", "t1", "reject", "--note", "Not on register"]), { uid: "t1", decision: "reject", reviewer: "boss", note: "Not on register" });
  for (const argv of [[], ["t1"], ["t1", "verify"], ["t1", "approve", "--reviewer", "boss"], ["t1", "verify", "--reviewer"], ["t1", "verify", "x", "--reviewer", "boss"], ["t1", "verify", "--reviewer", "boss", "--force"]]) {
    assert.throws(() => review.parseArgs(argv), /Usage|required|needs a value|Unknown option|Decision/, argv.join(" "));
  }
});

test("the script verifies a pending request with the same effect as the callable", async () => {
  const c = h.reset({ docs: { "therapistVerification/t1": { status: "pending", body: "Council", licenceRef: "PT-1", submittedAt: 1 } }, users: ADMIN });
  const out = await review.run(c, review.parseArgs(["t1", "verify", "--reviewer", "boss", "--note", "On register"]), NOW);
  assert.equal(out.status, "verified");
  const doc = c.db.data("therapistVerification/t1");
  assert.equal(doc.reviewerUid, "boss");
  assert.equal(doc.reviewedAt, NOW);
  assert.equal(doc.reviewNote, "On register");
  assert.equal(c.auth.claimsOf("t1").therapist, true);
});

test("a reviewer without the admin claim is refused and nothing changes", async () => {
  const c = h.reset({ docs: { "therapistVerification/t1": { status: "pending", body: "B", licenceRef: "L", submittedAt: 1 } }, users: ADMIN });
  await assert.rejects(review.run(c, review.parseArgs(["t1", "verify", "--reviewer", "t2"]), NOW), /admin claim/);
  assert.equal(c.db.data("therapistVerification/t1").status, "pending");
  assert.deepEqual(c.auth.claimWrites, []);
});

test("invalid transitions are refused by the shared logic", async () => {
  const c = h.reset({ docs: { "therapistVerification/t1": { status: "rejected", body: "B", licenceRef: "L", submittedAt: 1 } }, users: ADMIN });
  await assert.rejects(review.run(c, review.parseArgs(["t1", "verify", "--reviewer", "boss"]), NOW), (e) => e.code === "failed-precondition");
});

// ── listPendingTherapists.js ────────────────────────────────────────────────

const docs = {
  "therapistVerification/new": { status: "pending", body: "Council B", licenceRef: "PT-2", submittedAt: NOW },
  "therapistVerification/old": { status: "pending", body: "Council A", licenceRef: "PT-1", submittedAt: NOW - 86_400_000, documentPath: "verification/old/licence.pdf" },
  "therapistVerification/done": { status: "verified", body: "Council C", licenceRef: "PT-3", submittedAt: 1 },
  "therapistVerification/no": { status: "rejected", body: "Council D", licenceRef: "PT-4", submittedAt: 2 },
};

test("lists only pending requests, oldest first, as JSON", async () => {
  const c = h.reset({ docs });
  const rows = JSON.parse(await listPending.run(c, { json: true }));
  assert.deepEqual(rows.map((r) => r.uid), ["old", "new"]);
  assert.deepEqual(rows[0], { uid: "old", body: "Council A", licenceRef: "PT-1", submittedAt: NOW - 86_400_000, documentPath: "verification/old/licence.pdf" });
  assert.equal(rows[1].documentPath, null);
});

test("the readable list shows each request and how to decide, and says when there are none", async () => {
  const text = await listPending.run(h.reset({ docs }));
  assert.match(text, /2 pending verification requests/);
  assert.ok(text.indexOf("- old") < text.indexOf("- new"));
  assert.match(text, /document: verification\/old\/licence\.pdf/);
  assert.match(text, /document: none/);
  assert.match(text, /reviewTherapist\.js/);
  assert.equal(await listPending.run(h.reset()), "No pending verification requests.");
});

test("listing reads only verification records (no Storage access)", async () => {
  const c = h.reset({ docs, files: { "verification/old/licence.pdf": { metadata: {} } } });
  await listPending.run(c);
  assert.deepEqual(c.bucket.signed, []);
  assert.deepEqual(c.bucket.deleted, []);
  assert.deepEqual(c.db.log, []);
});
