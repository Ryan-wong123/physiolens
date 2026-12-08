// T092: `users/{uid}/painLogs/{painId}` (contracts/firestore-access-matrix.md;
// data-model.md Pain log.level, Pain log.note).
// Owner only, after the safety consent, level 0 to 10 as an integer, note up to 500 characters,
// no edits; the owner may read and delete. Nobody else may read, create or delete.
//
// The documents have the exact shape the app writes (PainLogMapper.toFirestore: integers as
// integers, absent optional fields left out).
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const { doc, setDoc, getDoc, updateDoc, deleteDoc, collection, getDocs } = require("firebase/firestore");

let env;
const root = path.join(__dirname, "..");

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo-pain-logs",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
  });
});

test.after(async () => {
  await env?.cleanup();
});

test.beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled((ctx) =>
    setDoc(doc(ctx.firestore(), "users/u1/consents/safety"), { version: 1, acknowledgedAt: Date.now() }));
});

const as = (uid) => env.authenticatedContext(uid).firestore();
const anon = () => env.unauthenticatedContext().firestore();
const ref = (db, uid = "u1", id = "p1") => doc(db, `users/${uid}/painLogs/${id}`);
const entry = (over = {}) => ({ level: 4, createdAt: Date.now() - 1000, ...over });
const seed = (uid, id, data) =>
  env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), `users/${uid}/painLogs/${id}`), data));

test("the owner can log pain after the safety consent, with and without the optional fields", async () => {
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "a"), entry()));
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "b"), entry({ note: "sore after stairs", sessionId: "s1" })));
});

test("a pain log needs the safety consent", async () => {
  await assertFails(setDoc(ref(as("u2"), "u2"), entry()));
});

test("only the owner can create, read or delete", async () => {
  await seed("u1", "p1", entry());
  await assertFails(setDoc(ref(as("u2"), "u1", "x"), entry()));
  await assertFails(getDoc(ref(as("u2"))));
  await assertFails(getDocs(collection(as("u2"), "users/u1/painLogs")));
  await assertFails(deleteDoc(ref(as("u2"))));
  await assertFails(getDoc(ref(anon())));
  await assertFails(setDoc(ref(anon(), "u1", "y"), entry()));
});

test("the owner can read and list their own logs", async () => {
  await seed("u1", "p1", entry());
  await assertSucceeds(getDoc(ref(as("u1"))));
  await assertSucceeds(getDocs(collection(as("u1"), "users/u1/painLogs")));
});

test("the level must be an integer from 0 to 10", async () => {
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "lo"), entry({ level: 0 })));
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "hi"), entry({ level: 10 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "neg"), entry({ level: -1 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "over"), entry({ level: 11 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "frac"), entry({ level: 4.5 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "str"), entry({ level: "4" })));
});

test("the level and the time are required", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1", "nolevel"), { createdAt: Date.now() - 1000 }));
  await assertFails(setDoc(ref(as("u1"), "u1", "notime"), { level: 4 }));
});

test("the note is at most 500 characters", async () => {
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "n500"), entry({ note: "x".repeat(500) })));
  await assertFails(setDoc(ref(as("u1"), "u1", "n501"), entry({ note: "x".repeat(501) })));
  await assertFails(setDoc(ref(as("u1"), "u1", "nnum"), entry({ note: 5 })));
});

test("no extra fields are allowed", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1", "extra"), entry({ diagnosis: "x" })));
});

test("the time cannot be far in the future or zero", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1", "future"), entry({ createdAt: Date.now() + 3 * 60 * 60 * 1000 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "zero"), entry({ createdAt: 0 })));
});

test("a log cannot be edited, even by its owner", async () => {
  await seed("u1", "p1", entry());
  await assertFails(updateDoc(ref(as("u1")), { level: 9 }));
  await assertFails(setDoc(ref(as("u1")), entry({ level: 9 })));
});

test("the owner can delete a log", async () => {
  await seed("u1", "p1", entry());
  await assertSucceeds(deleteDoc(ref(as("u1"))));
  await env.withSecurityRulesDisabled(async (ctx) => {
    const gone = await getDoc(doc(ctx.firestore(), "users/u1/painLogs/p1"));
    if (gone.exists()) throw new Error("the log should be gone");
  });
});
