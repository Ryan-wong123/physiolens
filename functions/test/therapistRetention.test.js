// T151: retention of therapist verification data (constitution II; contracts/cloud-functions.md
// purgeVerificationDocs). The uploaded document is deleted once a decision is made, and
// rejected records are purged 30 days after the decision.
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

const idx = h.loadIndex();
const DAY = 24 * 60 * 60 * 1000;
const NOW = Date.UTC(2026, 11, 8, 3);

const record = (extra = {}) => ({ status: "pending", body: "Council", licenceRef: "PT-1", submittedAt: 1, ...extra });
const files = (uid) => ({
  [`verification/${uid}/licence.pdf`]: { metadata: {} },
  [`verification/${uid}/older-upload.jpg`]: { metadata: {} },
});
const decided = (c, before, after, uid = "t1") =>
  idx.purgeVerificationDocs(h.change(c.db, `therapistVerification/${uid}`, before, after, { uid }));

// ── After a decision ────────────────────────────────────────────────────────

for (const status of ["verified", "rejected"]) {
  test(`a ${status} decision deletes every uploaded verification file and the stored path`, async () => {
    const after = record({ status, documentPath: "verification/t1/licence.pdf", reviewedAt: NOW });
    const c = h.reset({ docs: { "therapistVerification/t1": after }, files: { ...files("t1"), ...files("t2") } });
    await decided(c, record({ documentPath: "verification/t1/licence.pdf" }), after);
    assert.deepEqual(c.bucket.deleteFilesCalls, ["verification/t1/"]);
    assert.deepEqual([...c.bucket.files.keys()].sort(), Object.keys(files("t2")).sort(), "another user's files are untouched");
    const doc = c.db.data("therapistVerification/t1");
    assert.equal(doc.documentPath, undefined);
    assert.equal(doc.status, status);
  });
}

test("no cleanup while the request is pending, or on suspend and restore", async () => {
  const cases = [
    [undefined, record()],
    [record(), record({ body: "Other" })],
    [record({ status: "verified" }), record({ status: "suspended" })],
    [record({ status: "suspended" }), record({ status: "verified" })],
    [record({ status: "verified" }), record({ status: "verified" })],
  ];
  for (const [before, after] of cases) {
    const c = h.reset({ docs: { "therapistVerification/t1": after }, files: files("t1") });
    await decided(c, before, after);
    assert.deepEqual(c.bucket.deleteFilesCalls, []);
    assert.equal(c.bucket.files.size, 2);
  }
});

test("a decision on a request without a document still clears the folder and writes nothing else", async () => {
  const after = record({ status: "verified", reviewedAt: NOW });
  const c = h.reset({ docs: { "therapistVerification/t1": after } });
  await decided(c, record(), after);
  assert.deepEqual(c.bucket.deleteFilesCalls, ["verification/t1/"]);
  assert.deepEqual(c.db.writesTo("therapistVerification/t1"), []);
});

test("if deleting the files fails the path is kept and the error is raised so the event is retried", async () => {
  const after = record({ status: "rejected", documentPath: "verification/t1/licence.pdf", reviewedAt: NOW });
  const c = h.reset({ docs: { "therapistVerification/t1": after }, files: files("t1") });
  c.bucket.failDeleteFilesPrefix.add("verification/t1/");
  await assert.rejects(decided(c, record(), after));
  assert.equal(c.db.data("therapistVerification/t1").documentPath, "verification/t1/licence.pdf");
  assert.equal(idx.purgeVerificationDocs.options.retry, true);
});

test("the cleanup's own update (path removed, status unchanged) does nothing more", async () => {
  const before = record({ status: "verified", documentPath: "verification/t1/licence.pdf" });
  const after = record({ status: "verified" });
  const c = h.reset({ docs: { "therapistVerification/t1": after } });
  await decided(c, before, after);
  assert.deepEqual(c.bucket.deleteFilesCalls, []);
});

// ── 30-day purge of rejected records ────────────────────────────────────────

test("rejected records are deleted 30 days after the decision, with any files left behind", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({
    docs: {
      "therapistVerification/old": record({ status: "rejected", reviewedAt: NOW - 31 * DAY }),
      "therapistVerification/edge": record({ status: "rejected", reviewedAt: NOW - 30 * DAY }),
      "therapistVerification/recent": record({ status: "rejected", reviewedAt: NOW - 29 * DAY }),
      "therapistVerification/nodate": record({ status: "rejected" }),
      "therapistVerification/pending": record({ submittedAt: NOW - 90 * DAY }),
      "therapistVerification/verified": record({ status: "verified", reviewedAt: NOW - 90 * DAY }),
      "therapistVerification/suspended": record({ status: "suspended", reviewedAt: NOW - 90 * DAY }),
    },
    files: files("old"),
  });
  const out = await idx.purgeRejectedVerifications();
  assert.deepEqual(c.db.paths("therapistVerification/"), [
    "therapistVerification/nodate", "therapistVerification/pending", "therapistVerification/recent",
    "therapistVerification/suspended", "therapistVerification/verified",
  ]);
  assert.deepEqual(c.bucket.deleteFilesCalls.sort(), ["verification/edge/", "verification/old/"]);
  assert.equal(c.bucket.files.size, 0);
  assert.deepEqual(out, { purged: 2, failed: 0, skippedWithoutDate: 1 });
  assert.equal(idx.purgeRejectedVerifications.options.schedule, "every 24 hours");
});

test("a failure on one record does not stop the others and is logged without personal data", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({
    docs: {
      "therapistVerification/a": record({ status: "rejected", reviewedAt: NOW - 40 * DAY, body: "Secret Board" }),
      "therapistVerification/b": record({ status: "rejected", reviewedAt: NOW - 40 * DAY }),
    },
  });
  c.bucket.failDeleteFilesPrefix.add("verification/a/");
  const out = await idx.purgeRejectedVerifications();
  assert.equal(c.db.has("therapistVerification/a"), true, "kept for the next run");
  assert.equal(c.db.has("therapistVerification/b"), false);
  assert.equal(out.purged, 1);
  assert.equal(out.failed, 1);
  assert.ok(!JSON.stringify(c.logger.entries).includes("Secret Board"));
});
