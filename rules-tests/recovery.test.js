// Recovery context rules (spec FR-004; contracts/firestore-access-matrix.md):
// `users/{uid}/recovery/context` is owner only, editable and deletable, with a short
// condition label and body areas from a fixed list. Nobody else can read it.
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const { doc, setDoc, getDoc, deleteDoc } = require("firebase/firestore");

let env;
const root = path.join(__dirname, "..");

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo-recovery",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
  });
});

test.after(async () => {
  await env?.cleanup();
});

test.beforeEach(async () => {
  await env.clearFirestore();
});

const as = (uid) => env.authenticatedContext(uid).firestore();
const anon = () => env.unauthenticatedContext().firestore();
const ref = (db, uid, id = "context") => doc(db, `users/${uid}/recovery/${id}`);
const valid = (over = {}) => ({
  bodyAreas: ["KNEE"], conditionLabel: "Knee replacement, week 2", clinicianCleared: true,
  updatedAt: Date.now(), ...over,
});
const seed = (uid, data = valid()) =>
  env.withSecurityRulesDisabled((ctx) => setDoc(ref(ctx.firestore(), uid), data));

test("the owner can create and read their recovery context", async () => {
  await assertSucceeds(setDoc(ref(as("u1"), "u1"), valid()));
  await assertSucceeds(getDoc(ref(as("u1"), "u1")));
});

test("the owner can edit and delete it", async () => {
  await seed("u1");
  await assertSucceeds(setDoc(ref(as("u1"), "u1"), valid({ conditionLabel: "Knee, week 3" })));
  await assertSucceeds(deleteDoc(ref(as("u1"), "u1")));
});

test("an empty context (no area, no label) is allowed because every part is optional", async () => {
  await assertSucceeds(setDoc(ref(as("u1"), "u1"), valid({ bodyAreas: [], conditionLabel: "", clinicianCleared: false })));
});

test("another user cannot read, write or delete it", async () => {
  await seed("u1");
  await assertFails(getDoc(ref(as("u2"), "u1")));
  await assertFails(setDoc(ref(as("u2"), "u1"), valid()));
  await assertFails(deleteDoc(ref(as("u2"), "u1")));
});

test("a signed-out user cannot read or write it", async () => {
  await seed("u1");
  await assertFails(getDoc(ref(anon(), "u1")));
  await assertFails(setDoc(ref(anon(), "u1"), valid()));
});

test("a verified therapist claim does not open a patient's recovery context", async () => {
  await seed("u1");
  const therapist = env.authenticatedContext("t1", { therapist: true }).firestore();
  await assertFails(getDoc(ref(therapist, "u1")));
});

test("the admin claim does not open it either", async () => {
  await seed("u1");
  const admin = env.authenticatedContext("a1", { admin: true }).firestore();
  await assertFails(getDoc(ref(admin, "u1")));
});

test("the condition label is limited to 100 characters", async () => {
  await assertSucceeds(setDoc(ref(as("u1"), "u1"), valid({ conditionLabel: "x".repeat(100) })));
  await assertFails(setDoc(ref(as("u1"), "u1"), valid({ conditionLabel: "x".repeat(101) })));
});

test("body areas must come from the allowed list", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1"), valid({ bodyAreas: ["LIVER"] })));
  await assertFails(setDoc(ref(as("u1"), "u1"), valid({ bodyAreas: "KNEE" })));
});

test("unknown fields and wrong types are rejected", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1"), valid({ diagnosis: "x" })));
  await assertFails(setDoc(ref(as("u1"), "u1"), valid({ clinicianCleared: "yes" })));
  await assertFails(setDoc(ref(as("u1"), "u1"), valid({ updatedAt: "now" })));
});

test("the timestamp must be close to server time", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1"), valid({ updatedAt: Date.now() - 3 * 3600 * 1000 })));
});

test("only the document named context is allowed", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1", "other"), valid()));
});
