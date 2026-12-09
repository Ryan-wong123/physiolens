// T051: submitTherapistVerification and reviewTherapist (contracts/cloud-functions.md;
// research R1; spec FR-090; data-model.md Therapist verification.body / .licenceRef).
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

const idx = h.loadIndex();
const NOW = Date.UTC(2026, 11, 8, 3);
const rejectsWith = (p, code) => assert.rejects(p, (e) => e instanceof h.HttpsError && e.code === code);

const call = (uid, data, claims = {}) => ({ auth: uid ? { uid, token: { ...claims } } : undefined, data });
const asAdmin = (data) => call("boss", data, { admin: true });
const submission = (extra = {}) => ({ body: "Allied Health Professions Council", licenceRef: "PT-12345", ...extra });

// ── Callable settings ───────────────────────────────────────────────────────

test("the callables enforce App Check and run in us-central1", () => {
  for (const fn of [idx.submitTherapistVerification, idx.reviewTherapist, idx.verificationDocumentUrl]) {
    assert.equal(typeof fn, "function");
    assert.equal(fn.options.enforceAppCheck, true);
    assert.equal(fn.options.region, "us-central1");
  }
});

// ── submitTherapistVerification ─────────────────────────────────────────────

test("submit writes a pending request with trimmed fields and the server time", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset();
  const out = await idx.submitTherapistVerification(call("t1", submission({ body: "  Council  ", licenceRef: " PT-1 " })));
  assert.deepEqual(out, { status: "pending" });
  assert.deepEqual(c.db.data("therapistVerification/t1"), {
    status: "pending", body: "Council", licenceRef: "PT-1", submittedAt: NOW,
  });
});

test("submit stores an optional document only inside the caller's own verification folder", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset();
  await idx.submitTherapistVerification(call("t1", submission({ documentPath: "verification/t1/licence.pdf" })));
  assert.equal(c.db.data("therapistVerification/t1").documentPath, "verification/t1/licence.pdf");

  for (const documentPath of ["verification/t2/licence.pdf", "verification/t1/a/b.pdf", "exerciseMedia/t1/x.mp4", "verification/t1/", "../t1/x.pdf", 7]) {
    h.reset();
    await rejectsWith(idx.submitTherapistVerification(call("t1", submission({ documentPath }))), "invalid-argument");
  }
});

test("submit needs a signed-in caller", async () => {
  h.reset();
  await rejectsWith(idx.submitTherapistVerification(call(null, submission())), "unauthenticated");
});

test("submit validates body (1-100) and licence reference (1-60)", async () => {
  const bad = [
    submission({ body: "" }), submission({ body: "   " }), submission({ body: "b".repeat(101) }), submission({ body: 5 }),
    submission({ licenceRef: "" }), submission({ licenceRef: "l".repeat(61) }), submission({ licenceRef: null }),
    { body: "x" }, null,
  ];
  for (const data of bad) {
    h.reset();
    await rejectsWith(idx.submitTherapistVerification(call("t1", data)), "invalid-argument");
  }
  const c = h.reset();
  await idx.submitTherapistVerification(call("t1", submission({ body: "b".repeat(100), licenceRef: "l".repeat(60) })));
  assert.equal(c.db.data("therapistVerification/t1").body.length, 100);
});

test("submit ignores any status or reviewer field the caller sends", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset();
  await idx.submitTherapistVerification(call("t1", submission({ status: "verified", reviewerUid: "t1", therapist: true })));
  const doc = c.db.data("therapistVerification/t1");
  assert.equal(doc.status, "pending");
  assert.equal(doc.reviewerUid, undefined);
  assert.equal(doc.therapist, undefined);
  assert.deepEqual(c.auth.claimWrites, []);
});

test("submit refuses with already-exists while a request is pending or the account is verified", async () => {
  for (const status of ["pending", "verified"]) {
    const c = h.reset({ docs: { "therapistVerification/t1": { status, body: "Old", licenceRef: "OLD", submittedAt: 1 } } });
    await rejectsWith(idx.submitTherapistVerification(call("t1", submission())), "already-exists");
    assert.equal(c.db.data("therapistVerification/t1").body, "Old");
  }
});

test("a suspended account cannot clear its suspension by submitting again", async () => {
  const c = h.reset({ docs: { "therapistVerification/t1": { status: "suspended", body: "Old", licenceRef: "OLD", submittedAt: 1 } } });
  await rejectsWith(idx.submitTherapistVerification(call("t1", submission())), "failed-precondition");
  assert.equal(c.db.data("therapistVerification/t1").status, "suspended");
});

test("after a rejection the user may submit a new request, which replaces the old one", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: { "therapistVerification/t1": { status: "rejected", body: "Old", licenceRef: "OLD", submittedAt: 1, reviewedAt: 2, reviewerUid: "boss", reviewNote: "unreadable" } } });
  await idx.submitTherapistVerification(call("t1", submission()));
  assert.deepEqual(c.db.data("therapistVerification/t1"), {
    status: "pending", body: "Allied Health Professions Council", licenceRef: "PT-12345", submittedAt: NOW,
  });
});

test("submit never logs the body, licence reference or document path", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset();
  await idx.submitTherapistVerification(call("t1", submission({ documentPath: "verification/t1/licence.pdf" })));
  const logged = JSON.stringify(c.logger.entries);
  for (const secret of ["Allied Health", "PT-12345", "licence.pdf"]) assert.ok(!logged.includes(secret), secret);
});

// ── reviewTherapist ─────────────────────────────────────────────────────────

const pendingDocs = (extra = {}) => ({
  "therapistVerification/t1": { status: "pending", body: "Council", licenceRef: "PT-1", submittedAt: 1, ...extra },
});

test("only an admin can review; a therapist or a profile role is not enough", async () => {
  for (const req of [call("t2", { uid: "t1", decision: "verify" }, { therapist: true }), call("t2", { uid: "t1", decision: "verify" }, { role: "ADMIN" }), call(null, { uid: "t1", decision: "verify" })]) {
    const c = h.reset({ docs: pendingDocs(), users: { t1: {} } });
    await assert.rejects(idx.reviewTherapist(req), (e) => e instanceof h.HttpsError && ["permission-denied", "unauthenticated"].includes(e.code));
    assert.equal(c.db.data("therapistVerification/t1").status, "pending");
    assert.deepEqual(c.auth.claimWrites, []);
  }
});

test("verify sets the status, reviewer fields and the therapist claim, and keeps other claims", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: pendingDocs(), users: { t1: { customClaims: { beta: true } } } });
  const out = await idx.reviewTherapist(asAdmin({ uid: "t1", decision: "verify", note: "Checked register" }));
  assert.deepEqual(out, { status: "verified" });
  const doc = c.db.data("therapistVerification/t1");
  assert.equal(doc.status, "verified");
  assert.equal(doc.reviewedAt, NOW);
  assert.equal(doc.reviewerUid, "boss");
  assert.equal(doc.reviewNote, "Checked register");
  assert.deepEqual(c.auth.claimsOf("t1"), { beta: true, therapist: true });
});

test("reject sets the status and leaves no therapist claim", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: pendingDocs(), users: { t1: {} } });
  await idx.reviewTherapist(asAdmin({ uid: "t1", decision: "reject", note: "Licence number not found" }));
  assert.equal(c.db.data("therapistVerification/t1").status, "rejected");
  assert.equal(c.auth.claimsOf("t1").therapist, undefined);
});

test("suspend removes the claim and hides the therapist's public content only", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({
    docs: {
      ...pendingDocs({ status: "verified" }),
      "exercises/e1": { authorUid: "t1", visibility: "public", status: "published", hidden: false },
      "exercises/e2": { authorUid: "t1", visibility: "private", status: "published", hidden: false },
      "exercises/e3": { authorUid: "t9", visibility: "public", status: "published", hidden: false },
      "exercises/e4": { authorUid: "t1", visibility: "public", status: "published", hidden: true, hiddenReason: "report" },
      "programs/p1": { authorUid: "t1", visibility: "public", status: "published", hidden: false },
    },
    users: { t1: { customClaims: { therapist: true } } },
  });
  await idx.reviewTherapist(asAdmin({ uid: "t1", decision: "suspend" }));
  assert.equal(c.db.data("therapistVerification/t1").status, "suspended");
  assert.equal(c.auth.claimsOf("t1").therapist, undefined);
  assert.deepEqual(c.db.data("exercises/e1"), { authorUid: "t1", visibility: "public", status: "published", hidden: true, hiddenReason: "suspension" });
  assert.equal(c.db.data("exercises/e2").hidden, false, "private content stays with assigned patients");
  assert.equal(c.db.data("exercises/e3").hidden, false, "other authors untouched");
  assert.equal(c.db.data("exercises/e4").hiddenReason, "report", "a moderation hide is not relabelled");
  assert.equal(c.db.data("programs/p1").hidden, true);
});

test("restore gives the claim back and un-hides only what the suspension hid", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({
    docs: {
      ...pendingDocs({ status: "suspended" }),
      "exercises/e1": { authorUid: "t1", visibility: "public", hidden: true, hiddenReason: "suspension" },
      "exercises/e4": { authorUid: "t1", visibility: "public", hidden: true, hiddenReason: "report" },
      "programs/p1": { authorUid: "t1", visibility: "public", hidden: true, hiddenReason: "suspension" },
    },
    users: { t1: {} },
  });
  await idx.reviewTherapist(asAdmin({ uid: "t1", decision: "restore" }));
  assert.equal(c.db.data("therapistVerification/t1").status, "verified");
  assert.equal(c.auth.claimsOf("t1").therapist, true);
  assert.deepEqual(c.db.data("exercises/e1"), { authorUid: "t1", visibility: "public", hidden: false });
  assert.equal(c.db.data("exercises/e4").hidden, true);
  assert.equal(c.db.data("programs/p1").hidden, false);
});

test("only the allowed status changes are accepted", async () => {
  const refused = [
    ["verified", "verify"], ["rejected", "verify"], ["suspended", "verify"],
    ["verified", "reject"], ["rejected", "reject"], ["suspended", "reject"],
    ["pending", "suspend"], ["rejected", "suspend"], ["suspended", "suspend"],
    ["pending", "restore"], ["verified", "restore"], ["rejected", "restore"],
  ];
  for (const [status, decision] of refused) {
    const c = h.reset({ docs: pendingDocs({ status }), users: { t1: {} } });
    await rejectsWith(idx.reviewTherapist(asAdmin({ uid: "t1", decision })), "failed-precondition");
    assert.equal(c.db.data("therapistVerification/t1").status, status, `${status} + ${decision}`);
    assert.deepEqual(c.auth.claimWrites, []);
  }
});

test("review validates its input and reports a missing request as not-found", async () => {
  for (const data of [{ uid: "", decision: "verify" }, { uid: "t1", decision: "approve" }, { uid: "t1" }, { uid: "t1", decision: "verify", note: "n".repeat(301) }, null]) {
    h.reset({ docs: pendingDocs(), users: { t1: {} } });
    await rejectsWith(idx.reviewTherapist(asAdmin(data)), "invalid-argument");
  }
  h.reset({ users: { t1: {} } });
  await rejectsWith(idx.reviewTherapist(asAdmin({ uid: "t1", decision: "verify" })), "not-found");
});

test("if setting the claim fails the status is not changed (no half-verified account)", async () => {
  const c = h.reset({ docs: pendingDocs() }); // no auth user t1: setCustomUserClaims throws
  await assert.rejects(idx.reviewTherapist(asAdmin({ uid: "t1", decision: "verify" })));
  assert.equal(c.db.data("therapistVerification/t1").status, "pending");
});

// ── verificationDocumentUrl (admin opens a request's private document) ───────

test("an administrator gets a short-lived link to the document the request names", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset();
  await idx.submitTherapistVerification(call("t1", submission({ documentPath: "verification/t1/licence.pdf" })));
  const out = await idx.verificationDocumentUrl(asAdmin({ uid: "t1" }));
  assert.equal(typeof out.url, "string");
  assert.equal(out.expiresAt, NOW + 5 * 60 * 1000);
  assert.ok(c.bucket, "the harness bucket exists");
});

test("the document link is for administrators only and needs a request with a document", async (t) => {
  h.freezeTime(t, NOW);
  h.reset();
  await idx.submitTherapistVerification(call("t1", submission()));
  await rejectsWith(idx.verificationDocumentUrl(call("t1", { uid: "t1" })), "permission-denied");
  await rejectsWith(idx.verificationDocumentUrl(call("t1", { uid: "t1" }, { therapist: true })), "permission-denied");
  await rejectsWith(idx.verificationDocumentUrl(call(null, { uid: "t1" })), "unauthenticated");
  await rejectsWith(idx.verificationDocumentUrl(asAdmin({ uid: "t1" })), "not-found"); // no document attached
  await rejectsWith(idx.verificationDocumentUrl(asAdmin({ uid: "nobody" })), "not-found");
  await rejectsWith(idx.verificationDocumentUrl(asAdmin({ uid: "" })), "invalid-argument");
  await rejectsWith(idx.verificationDocumentUrl(asAdmin({})), "invalid-argument");
});

test("a stored path outside the requester's own folder is never signed", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset();
  await c.db.doc("therapistVerification/t1").set({ status: "pending", body: "B", licenceRef: "L", submittedAt: NOW, documentPath: "verification/t2/licence.pdf" });
  await rejectsWith(idx.verificationDocumentUrl(asAdmin({ uid: "t1" })), "not-found");
});
