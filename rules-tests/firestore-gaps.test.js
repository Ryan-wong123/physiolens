// Firestore rules not covered by the other files: friends, the retired forum's deletes,
// and the default deny for unknown collections. The weekly challenge, legacy streak and
// dance like/comment cases moved to retired-dance.test.js when those rules were removed (T136).
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const {
  doc, getDoc, setDoc, updateDoc, deleteDoc, collection, getDocs,
} = require("firebase/firestore");

let env;
const root = path.join(__dirname, "..");

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo-firestore-gaps",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
  });
});

test.after(async () => {
  await env?.cleanup();
});

const as = (uid) => env.authenticatedContext(uid).firestore();
const anon = () => env.unauthenticatedContext().firestore();
const now = () => Date.now();

test.beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, "users/alice"), { uid: "alice", displayName: "Alice" });
    await setDoc(doc(db, "users/alice/friends/bob"), { uid: "bob", displayName: "Bob" });
    await setDoc(doc(db, "communityPosts/p1"), { uid: "alice", body: "old forum post" });
    await setDoc(doc(db, "communityPosts/p1/replies/r1"), { uid: "bob", body: "old reply" });
  });
});

// ── Friends ─────────────────────────────────────────────────────────────────

test("friends: the owner manages their own list, nobody else can read or write it", async () => {
  await assertSucceeds(getDoc(doc(as("alice"), "users/alice/friends/bob")));
  await assertSucceeds(getDocs(collection(as("alice"), "users/alice/friends")));
  await assertSucceeds(setDoc(doc(as("alice"), "users/alice/friends/carol"), { uid: "carol" }));
  await assertSucceeds(deleteDoc(doc(as("alice"), "users/alice/friends/carol")));
  await assertFails(getDoc(doc(as("bob"), "users/alice/friends/bob")));
  await assertFails(getDocs(collection(as("bob"), "users/alice/friends")));
  await assertFails(setDoc(doc(as("bob"), "users/alice/friends/bob2"), { uid: "bob2" }));
  await assertFails(deleteDoc(doc(as("bob"), "users/alice/friends/bob")));
  await assertFails(getDoc(doc(anon(), "users/alice/friends/bob")));
});

// ── Retired forum ───────────────────────────────────────────────────────────

test("retired forum: readable when signed in, only authors can delete their posts and replies", async () => {
  await assertSucceeds(getDoc(doc(as("bob"), "communityPosts/p1")));
  await assertSucceeds(getDoc(doc(as("bob"), "communityPosts/p1/replies/r1")));
  await assertFails(getDoc(doc(anon(), "communityPosts/p1")));
  await assertFails(updateDoc(doc(as("alice"), "communityPosts/p1"), { body: "edit" }));
  await assertFails(deleteDoc(doc(as("bob"), "communityPosts/p1")));
  await assertFails(deleteDoc(doc(as("alice"), "communityPosts/p1/replies/r1")));
  await assertFails(setDoc(doc(as("bob"), "communityPosts/p1/replies/r2"), { uid: "bob", body: "new" }));
  await assertSucceeds(deleteDoc(doc(as("bob"), "communityPosts/p1/replies/r1")));
  await assertSucceeds(deleteDoc(doc(as("alice"), "communityPosts/p1")));
});

// ── Default deny ────────────────────────────────────────────────────────────

test("collections without a rule are closed to everyone", async () => {
  await assertFails(setDoc(doc(as("alice"), "secrets/s1"), { a: 1 }));
  await assertFails(getDoc(doc(as("alice"), "secrets/s1")));
  await assertFails(getDocs(collection(as("alice"), "secrets")));
  await assertFails(setDoc(doc(as("alice"), "users/alice/unknownSub/x"), { a: 1 }));
  await assertFails(getDoc(doc(as("alice"), "users/alice/unknownSub/x")));
});
