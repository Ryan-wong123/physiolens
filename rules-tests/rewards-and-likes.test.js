// T166: `users/{uid}/rewards/current` (points, badges, week) and a person's own likes.
// The rewards record is written only by the pointsFromSession Cloud Function: the owner reads it,
// nobody else does, and no client can write, edit or delete it, so points cannot be faked.
// A person may list the likes they gave with a collection-group query filtered on their own uid.
const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const { initializeTestEnvironment, assertSucceeds, assertFails } = require("@firebase/rules-unit-testing");
const { doc, setDoc, getDoc, updateDoc, deleteDoc, collectionGroup, query, where, getDocs } = require("firebase/firestore");

let env;
const root = path.join(__dirname, "..");
const record = { totalPoints: 180, sessionCount: 2, totalActiveDays: 2, weekStart: "2026-12-07", weekDaysMask: 3, badges: ["FIRST_SESSION"], updatedAt: 1 };

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo-rewards",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
  });
});
test.after(async () => { await env?.cleanup(); });
test.beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, "users/u1/rewards/current"), record);
    await setDoc(doc(db, "exercises/ex1/likes/u1"), { uid: "u1", createdAt: 1 });
    await setDoc(doc(db, "exercises/ex1/likes/u2"), { uid: "u2", createdAt: 1 });
    await setDoc(doc(db, "programs/pr1/likes/u1"), { uid: "u1", createdAt: 1 });
  });
});

const as = (uid) => env.authenticatedContext(uid).firestore();
const rewards = (db, uid = "u1") => doc(db, `users/${uid}/rewards/current`);

test("the owner can read their rewards record", async () => {
  const snap = await assertSucceeds(getDoc(rewards(as("u1"))));
  assert.equal(snap.data().totalPoints, 180);
});

test("another user and a signed-out visitor cannot read it", async () => {
  await assertFails(getDoc(rewards(as("u2"))));
  await assertFails(getDoc(rewards(env.unauthenticatedContext().firestore())));
});

test("nobody can create, edit or delete it from a client, the owner included", async () => {
  await assertFails(setDoc(rewards(as("u1")), { ...record, totalPoints: 99999 }));
  await assertFails(updateDoc(rewards(as("u1")), { totalPoints: 99999 }));
  await assertFails(deleteDoc(rewards(as("u1"))));
  await assertFails(setDoc(rewards(as("u2"), "u2"), record));
});

test("a person can list the likes they gave, and only those", async () => {
  const mine = await assertSucceeds(getDocs(query(collectionGroup(as("u1"), "likes"), where("uid", "==", "u1"))));
  assert.deepEqual(mine.docs.map((d) => d.ref.path).sort(), ["exercises/ex1/likes/u1", "programs/pr1/likes/u1"]);
});

test("nobody can list another person's likes, or every like, or list while signed out", async () => {
  await assertFails(getDocs(query(collectionGroup(as("u1"), "likes"), where("uid", "==", "u2"))));
  await assertFails(getDocs(collectionGroup(as("u1"), "likes")));
  await assertFails(getDocs(query(collectionGroup(env.unauthenticatedContext().firestore(), "likes"), where("uid", "==", "u1"))));
});
