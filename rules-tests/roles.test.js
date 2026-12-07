// Rules tests for roles (research R1, R2; spec FR-090, SC-015 groundwork):
// the profile `role` field is only a sign-up preference and grants nothing.
// Capabilities come from the `therapist` and `admin` custom claims.
//
// The "a role field alone cannot publish a public exercise" case needs the
// exercise rules (task T058) and runs in rules-tests/exercises-programs.test.js (T052).
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const { doc, getDoc, setDoc, updateDoc } = require("firebase/firestore");

let env;
const root = path.join(__dirname, "..");

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo-roles",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
  });
});

test.after(async () => {
  await env?.cleanup();
});

const as = (uid, claims) => env.authenticatedContext(uid, claims).firestore();
const now = () => Date.now();

test.beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, "users/legacy"), { uid: "legacy", displayName: "Legacy", role: "USER" });
    await setDoc(doc(db, "users/pat"), { uid: "pat", displayName: "Pat", role: "PATIENT" });
    await setDoc(doc(db, "therapistVerification/applicant"), {
      status: "pending", body: "Example Board", licenceRef: "L-1", submittedAt: now(),
    });
  });
});

const profile = (uid, extra = {}) => ({ uid, displayName: "New", lastSeen: now(), ...extra });

test("a new profile may choose PATIENT or THERAPIST as its sign-up preference", async () => {
  await assertSucceeds(setDoc(doc(as("n1"), "users/n1"), profile("n1", { role: "PATIENT" })));
  await assertSucceeds(setDoc(doc(as("n2"), "users/n2"), profile("n2", { role: "THERAPIST" })));
});

test("a profile cannot carry any other role value", async () => {
  for (const role of ["ADMIN", "admin", "therapist", "USER", "", "PATIENT ", null, 1, true]) {
    await assertFails(setDoc(doc(as("n3"), "users/n3"), profile("n3", { role })));
  }
});

test("an existing profile cannot be changed to an admin or unknown role", async () => {
  await assertFails(updateDoc(doc(as("pat"), "users/pat"), { role: "ADMIN" }));
  await assertFails(updateDoc(doc(as("pat"), "users/pat"), { role: "SUPERUSER" }));
  await assertSucceeds(updateDoc(doc(as("pat"), "users/pat"), { role: "THERAPIST" }));
});

test("a profile written before the roles change keeps working while its role is untouched", async () => {
  await assertSucceeds(updateDoc(doc(as("legacy"), "users/legacy"), { displayName: "Legacy Two" }));
  // Writing the same legacy value back is not a change, so it is allowed.
  await assertSucceeds(updateDoc(doc(as("legacy"), "users/legacy"), { role: "USER", displayName: "Again" }));
  // Any real change must move to one of the two allowed values.
  await assertFails(updateDoc(doc(as("legacy"), "users/legacy"), { role: "ADMIN" }));
  await assertSucceeds(updateDoc(doc(as("legacy"), "users/legacy"), { role: "PATIENT" }));
});

test("claims cannot be smuggled in through the profile document", async () => {
  for (const extra of [{ therapist: true }, { admin: true }, { claims: { admin: true } }, { verified: true }]) {
    await assertFails(setDoc(doc(as("n4"), "users/n4"), profile("n4", { role: "PATIENT", ...extra })));
    await assertFails(updateDoc(doc(as("pat"), "users/pat"), extra));
  }
});

test("leaderboardOptIn is a boolean the owner controls", async () => {
  await assertSucceeds(updateDoc(doc(as("pat"), "users/pat"), { leaderboardOptIn: true }));
  await assertSucceeds(updateDoc(doc(as("pat"), "users/pat"), { leaderboardOptIn: false }));
  await assertFails(updateDoc(doc(as("pat"), "users/pat"), { leaderboardOptIn: "yes" }));
  await assertFails(updateDoc(doc(as("pat"), "users/pat"), { leaderboardOptIn: 1 }));
});

test("someone else cannot change another user's role or opt-in", async () => {
  await assertFails(updateDoc(doc(as("legacy"), "users/pat"), { role: "THERAPIST" }));
  await assertFails(updateDoc(doc(as("legacy"), "users/pat"), { leaderboardOptIn: true }));
});

test("a THERAPIST role preference alone opens nothing that needs a claim", async () => {
  await setDoc(doc(as("n5"), "users/n5"), profile("n5", { role: "THERAPIST" }));
  // Another person's verification request is private to its owner and admins.
  await assertFails(getDoc(doc(as("n5"), "therapistVerification/applicant")));
  await assertFails(setDoc(doc(as("n5"), "therapistVerification/applicant"), {
    status: "verified", body: "X", licenceRef: "Y", submittedAt: now(),
  }));
});

test("the therapist claim is not an admin: it cannot read other people's verification requests", async () => {
  await assertFails(getDoc(doc(as("t1", { therapist: true }), "therapistVerification/applicant")));
});

test("only the admin claim reads other people's verification requests", async () => {
  await assertSucceeds(getDoc(doc(as("boss", { admin: true }), "therapistVerification/applicant")));
  await assertFails(getDoc(doc(as("boss", { admin: "true" }), "therapistVerification/applicant")));
  await assertFails(getDoc(doc(as("boss", { admin: false }), "therapistVerification/applicant")));
});

test("signed-out callers get nothing", async () => {
  const anon = env.unauthenticatedContext().firestore();
  await assertFails(getDoc(doc(anon, "users/pat")));
  await assertFails(getDoc(doc(anon, "therapistVerification/applicant")));
});
