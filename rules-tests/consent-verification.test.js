// Rules tests for therapist verification requests and the safety consent
// (contracts/firestore-access-matrix.md; research R1, R12; spec FR-002, FR-090, SC-004).
const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const { doc, getDoc, setDoc, updateDoc, deleteDoc } = require("firebase/firestore");

let env;
const root = path.join(__dirname, "..");

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo-consent-verification",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
  });
});

test.after(async () => {
  await env?.cleanup();
});

const as = (uid, claims) => env.authenticatedContext(uid, claims).firestore();
const now = () => Date.now();
const HOUR = 60 * 60 * 1000;

test.beforeEach(async () => {
  await env.clearFirestore();
});

// ── Therapist verification ──────────────────────────────────────────────────

const request = (extra = {}) => ({
  status: "pending", body: "Example Physio Board", licenceRef: "LIC-12345", submittedAt: now(), ...extra,
});
const vref = (db, uid) => doc(db, `therapistVerification/${uid}`);

test("a user can submit one pending verification request for themselves", async () => {
  await assertSucceeds(setDoc(vref(as("t1"), "t1"), request()));
});

test("a request may name a private document in the owner's own verification folder", async () => {
  await assertSucceeds(setDoc(vref(as("t1"), "t1"), request({ documentPath: "verification/t1/licence.pdf" })));
});

test("a request cannot name another user's folder, a nested path or an odd file name", async () => {
  for (const documentPath of ["verification/t2/licence.pdf", "verification/t1/a/b.pdf", "exerciseMedia/t1/x.mp4", "verification/t1/", "", 5]) {
    await assertFails(setDoc(vref(as("t1"), "t1"), request({ documentPath })));
  }
});

test("nobody can submit a request on behalf of someone else", async () => {
  await assertFails(setDoc(vref(as("t2"), "t1"), request()));
  await assertFails(setDoc(vref(env.unauthenticatedContext().firestore(), "t1"), request()));
});

test("a submission cannot choose its own status", async () => {
  for (const status of ["verified", "rejected", "suspended", "", null]) {
    await assertFails(setDoc(vref(as("t1"), "t1"), request({ status })));
  }
});

test("a submission cannot include reviewer fields or any unknown field", async () => {
  for (const extra of [{ reviewedAt: now() }, { reviewerUid: "boss" }, { therapist: true }, { notes: "hi" }]) {
    await assertFails(setDoc(vref(as("t1"), "t1"), request(extra)));
  }
});

test("body and licence reference must be present and within their length limits", async () => {
  await assertFails(setDoc(vref(as("t1"), "t1"), request({ body: "" })));
  await assertFails(setDoc(vref(as("t1"), "t1"), request({ body: "b".repeat(101) })));
  await assertSucceeds(setDoc(vref(as("t1"), "t1"), request({ body: "b".repeat(100) })));
  await assertFails(setDoc(vref(as("t2"), "t2"), request({ licenceRef: "" })));
  await assertFails(setDoc(vref(as("t2"), "t2"), request({ licenceRef: "l".repeat(61) })));
  await assertSucceeds(setDoc(vref(as("t2"), "t2"), request({ licenceRef: "l".repeat(60) })));
  await assertFails(setDoc(vref(as("t3"), "t3"), request({ body: 7 })));
  await assertFails(setDoc(vref(as("t3"), "t3"), request({ licenceRef: null })));
});

test("the submission time must be close to the server time", async () => {
  await assertFails(setDoc(vref(as("t1"), "t1"), request({ submittedAt: now() - 3 * HOUR })));
  await assertFails(setDoc(vref(as("t1"), "t1"), request({ submittedAt: now() + 3 * HOUR })));
  await assertFails(setDoc(vref(as("t1"), "t1"), request({ submittedAt: "now" })));
});

test("only the owner and admins can read a request", async () => {
  await setDoc(vref(as("t1"), "t1"), request());
  await assertSucceeds(getDoc(vref(as("t1"), "t1")));
  await assertSucceeds(getDoc(vref(as("boss", { admin: true }), "t1")));
  await assertFails(getDoc(vref(as("t2"), "t1")));
  await assertFails(getDoc(vref(as("t2", { therapist: true }), "t1")));
  await assertFails(getDoc(vref(env.unauthenticatedContext().firestore(), "t1")));
});

test("a client can never change or delete a request: status changes belong to Cloud Functions", async () => {
  await setDoc(vref(as("t1"), "t1"), request());
  await assertFails(updateDoc(vref(as("t1"), "t1"), { status: "verified" }));
  await assertFails(updateDoc(vref(as("t1"), "t1"), { licenceRef: "NEW" }));
  await assertFails(deleteDoc(vref(as("t1"), "t1")));
  await assertFails(updateDoc(vref(as("boss", { admin: true }), "t1"), { status: "verified" }));
  await assertFails(deleteDoc(vref(as("boss", { admin: true }), "t1")));
  let status;
  await env.withSecurityRulesDisabled(async (ctx) => {
    status = (await getDoc(vref(ctx.firestore(), "t1"))).data().status;
  });
  assert.equal(status, "pending");
});

test("a request cannot be replaced by writing the same id again", async () => {
  await setDoc(vref(as("t1"), "t1"), request());
  await assertFails(setDoc(vref(as("t1"), "t1"), request({ licenceRef: "OTHER" })));
});

// ── Safety consent ──────────────────────────────────────────────────────────

const consent = (extra = {}) => ({ version: 1, acknowledgedAt: now(), ...extra });
const cref = (db, uid) => doc(db, `users/${uid}/consents/safety`);

test("a user can record their own safety acknowledgement", async () => {
  await assertSucceeds(setDoc(cref(as("p1"), "p1"), consent()));
  await assertSucceeds(getDoc(cref(as("p1"), "p1")));
});

test("nobody else can create, read or change someone's acknowledgement", async () => {
  await assertFails(setDoc(cref(as("p2"), "p1"), consent()));
  await setDoc(cref(as("p1"), "p1"), consent());
  await assertFails(getDoc(cref(as("p2"), "p1")));
  await assertFails(getDoc(cref(as("boss", { admin: true }), "p1")));
  await assertFails(updateDoc(cref(as("p2"), "p1"), { version: 2, acknowledgedAt: now() }));
  await assertFails(getDoc(cref(env.unauthenticatedContext().firestore(), "p1")));
});

test("the acknowledgement needs an integer version of at least 1", async () => {
  for (const version of [0, -1, 1.5, "1", null]) {
    await assertFails(setDoc(cref(as("p1"), "p1"), consent({ version })));
  }
});

test("the acknowledgement time must be close to the server time", async () => {
  await assertFails(setDoc(cref(as("p1"), "p1"), consent({ acknowledgedAt: now() - 2 * HOUR })));
  await assertFails(setDoc(cref(as("p1"), "p1"), consent({ acknowledgedAt: now() + 2 * HOUR })));
  await assertFails(setDoc(cref(as("p1"), "p1"), consent({ acknowledgedAt: "today" })));
  await assertSucceeds(setDoc(cref(as("p1"), "p1"), consent({ acknowledgedAt: now() - 10 * 60 * 1000 })));
});

test("the acknowledgement carries no other fields", async () => {
  for (const extra of [{ notes: "x" }, { accepted: true }, { userId: "p1" }]) {
    await assertFails(setDoc(cref(as("p1"), "p1"), consent(extra)));
  }
});

test("an acknowledgement can only be replaced by a higher notice version", async () => {
  await setDoc(cref(as("p1"), "p1"), consent({ version: 2 }));
  await assertFails(updateDoc(cref(as("p1"), "p1"), { version: 2, acknowledgedAt: now() }));
  await assertFails(updateDoc(cref(as("p1"), "p1"), { version: 1, acknowledgedAt: now() }));
  await assertFails(setDoc(cref(as("p1"), "p1"), consent({ version: 1 })));
  await assertSucceeds(updateDoc(cref(as("p1"), "p1"), { version: 3, acknowledgedAt: now() }));
});

test("an acknowledgement cannot be deleted by the client", async () => {
  await setDoc(cref(as("p1"), "p1"), consent());
  await assertFails(deleteDoc(cref(as("p1"), "p1")));
});

test("only the fixed document id 'safety' exists under consents", async () => {
  await assertFails(setDoc(doc(as("p1"), "users/p1/consents/other"), consent()));
});
