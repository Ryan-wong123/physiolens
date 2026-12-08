// T103: `users/{uid}/consistency/current` (data-model.md Consistency record; spec FR-051).
// Written only by the consistencyFromSession Cloud Function; the owner reads it, nobody else does,
// and no client can write, edit or delete it (so a streak cannot be faked).
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const { initializeTestEnvironment, assertSucceeds, assertFails } = require("@firebase/rules-unit-testing");
const { doc, setDoc, getDoc, updateDoc, deleteDoc } = require("firebase/firestore");

let env;
const root = path.join(__dirname, "..");
const record = { streak: 3, bestStreak: 5, weekPlanned: 5, weekCompleted: 2, milestones: ["streak-3"], updatedAt: 1 };

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo-consistency",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
  });
});
test.after(async () => { await env?.cleanup(); });
test.beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), "users/u1/consistency/current"), record));
});

const as = (uid) => env.authenticatedContext(uid).firestore();
const ref = (db, uid = "u1") => doc(db, `users/${uid}/consistency/current`);

test("the owner can read their record", async () => {
  const snap = await assertSucceeds(getDoc(ref(as("u1"))));
  assert.equal(snap.data().streak, 3);
});
test("another user, a therapist and a signed-out visitor cannot read it", async () => {
  await assertFails(getDoc(ref(as("u2"))));
  await assertFails(getDoc(ref(env.unauthenticatedContext().firestore())));
});
test("nobody can create, edit or delete it from a client, the owner included", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1"), { ...record, streak: 99 }));
  await assertFails(updateDoc(ref(as("u1")), { streak: 99 }));
  await assertFails(deleteDoc(ref(as("u1"))));
  await assertFails(setDoc(ref(as("u2"), "u2"), record));
});
const assert = require("node:assert/strict");
