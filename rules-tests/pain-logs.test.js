// T092: `users/{uid}/painLogs/{painId}` (contracts/firestore-access-matrix.md;
// data-model.md Pain log.level). Create only after the safety consent, owner only, level 0-10,
// note at most 500 characters, no edits; the owner may read and delete.
//
// The documents below have the exact shape PainLogMapper.toFirestore writes
// (integers as integers, optional fields left out when null).
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const { doc, setDoc, getDoc, updateDoc, deleteDoc } = require("firebase/firestore");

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
const ref = (db, uid = "u1", id = "p1") => doc(db, `users/${uid}/painLogs/${id}`);

/** A pain log as the app sends it. */
const log = (over = {}) => ({
  level: 4,
  note: "felt a twinge",
  sessionId: "s1",
  createdAt: Date.now() - 60000,
  ...over,
});

const without = (obj, key) => {
  const copy = { ...obj };
  delete copy[key];
  return copy;
};

// ── What the app writes is accepted ─────────────────────────────────────────

test("a full pain log in the app's shape is accepted", async () => {
  await assertSucceeds(setDoc(ref(as("u1")), log()));
});

test("the minimal required fields (no note, no sessionId) are accepted", async () => {
  await assertSucceeds(setDoc(ref(as("u1")), without(without(log(), "note"), "sessionId")));
});

test("a null note or sessionId is accepted (manual log with nothing extra)", async () => {
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "a"), log({ note: null, sessionId: null })));
});

test("edge values: level 0, level 10, note of exactly 500 characters", async () => {
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "a"), log({ level: 0 })));
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "b"), log({ level: 10 })));
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "c"), log({ note: "x".repeat(500) })));
});

test("a log from a session done offline last week still uploads", async () => {
  await assertSucceeds(setDoc(ref(as("u1")), log({ createdAt: Date.now() - 7 * 24 * 3600000 })));
});

// ── Field validation ─────────────────────────────────────────────────────────

test("level must be a whole number from 0 to 10", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1", "a"), log({ level: 11 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "b"), log({ level: -1 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "c"), log({ level: 4.5 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "d"), log({ level: "4" })));
});

test("note over 500 characters is refused", async () => {
  await assertFails(setDoc(ref(as("u1")), log({ note: "x".repeat(501) })));
});

test("sessionId over 128 characters is refused", async () => {
  await assertFails(setDoc(ref(as("u1")), log({ sessionId: "x".repeat(129) })));
});

test("createdAt must be present and not in the future", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1", "a"), without(log(), "createdAt")));
  await assertFails(setDoc(ref(as("u1"), "u1", "b"), log({ createdAt: Date.now() + 3 * 3600000 })));
});

test("level is required", async () => {
  await assertFails(setDoc(ref(as("u1")), without(log(), "level")));
});

test("no extra fields: a diagnosis or free-form field beyond the schema is refused", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1", "a"), log({ diagnosis: "sprain" })));
  await assertFails(setDoc(ref(as("u1"), "u1", "b"), log({ frame: "data:image/jpeg;base64,AAAA" })));
});

// ── Consent gate ──────────────────────────────────────────────────────────

test("a pain log cannot be created without the safety consent", async () => {
  // u2 has no consents/safety document (only u1 gets one in beforeEach).
  await assertFails(setDoc(ref(as("u2"), "u2"), log()));
});

// ── Who can do what ────────────────────────────────────────────────────────

test("pain logs cannot be edited after they are created", async () => {
  await assertSucceeds(setDoc(ref(as("u1")), log()));
  await assertFails(updateDoc(ref(as("u1")), { level: 9 }));
});

test("only the owner can read or delete; others and signed-out callers cannot", async () => {
  await assertSucceeds(setDoc(ref(as("u1")), log()));
  await assertFails(getDoc(ref(as("u2"), "u1")));
  await assertFails(deleteDoc(ref(as("u2"), "u1")));
  await assertFails(getDoc(ref(env.unauthenticatedContext().firestore(), "u1")));
  await assertSucceeds(getDoc(ref(as("u1"))));
  await assertSucceeds(deleteDoc(ref(as("u1"))));
});

test("a therapist claim does not open a patient's pain logs", async () => {
  await assertSucceeds(setDoc(ref(as("u1")), log()));
  const therapist = env.authenticatedContext("t1", { therapist: true, role: "THERAPIST" }).firestore();
  await assertFails(getDoc(ref(therapist, "u1")));
});

test("a user cannot create a pain log under someone else's path", async () => {
  await env.withSecurityRulesDisabled((ctx) =>
    setDoc(doc(ctx.firestore(), "users/u2/consents/safety"), { version: 1, acknowledgedAt: Date.now() }));
  await assertFails(setDoc(ref(as("u1"), "u2"), log()));
});
