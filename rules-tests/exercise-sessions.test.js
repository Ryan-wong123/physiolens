// T035: `users/{uid}/exerciseSessions/{sessionId}` (contracts/firestore-access-matrix.md;
// data-model.md Exercise session.repsGood, Exercise session.formScore, Exercise session.mode).
// Create only, owner only, after the safety consent; values inside the data-model limits;
// no edits; the owner may read and delete.
//
// The documents below have the exact shape the app writes
// (ExerciseSessionMapper.toFirestore: integers as integers, optional fields left out).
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
    projectId: "demo-chorevo-exercise-sessions",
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
  await env.withSecurityRulesDisabled((ctx) =>
    setDoc(doc(ctx.firestore(), "exercises/ex1"), { authorUid: "t1", visibility: "public", status: "published", hidden: false }));
});

const as = (uid) => env.authenticatedContext(uid).firestore();
const ref = (db, uid = "u1", id = "s1") => doc(db, `users/${uid}/exerciseSessions/${id}`);

/** A live session as the app sends it. */
const live = (over = {}) => ({
  exerciseId: "ex1",
  exerciseVersion: 2,
  startedAt: Date.now() - 120000,
  tzOffsetMinutes: 480,
  durationMs: 95000,
  mode: "live",
  repsTotal: 10,
  repsGood: 8,
  formScore: 0.8,
  romDegrees: 74.5,
  painEvents: [{ atRep: 6, level: 3 }],
  ...over,
});

const without = (obj, key) => {
  const copy = { ...obj };
  delete copy[key];
  return copy;
};

// ── What the app writes is accepted ─────────────────────────────────────────

test("live, timer and manual sessions in the app's shape are accepted", async () => {
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "a"), live()));
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "b"),
    without(live({ mode: "timer", repsGood: 0, formScore: 0, painEvents: [] }), "romDegrees")));
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "c"),
    without(live({ mode: "manual", repsGood: 0, formScore: 0 }), "romDegrees")));
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "d"), live({ enrollmentId: "en-1" })));
});

test("edge values: no reps, perfect score, 500 reps, 20 pain events, 6 hours", async () => {
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "e1"), live({ repsTotal: 0, repsGood: 0, formScore: 0, painEvents: [] })));
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "e2"), live({ repsTotal: 500, repsGood: 500, formScore: 1 })));
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "e3"),
    live({ painEvents: Array.from({ length: 20 }, (_, i) => ({ atRep: i, level: 2 })) })));
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "e4"), live({ durationMs: 6 * 3600000 })));
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "e5"), live({ romDegrees: null })));
});

test("a session done offline last week still uploads (start time only has to be in the past)", async () => {
  await assertSucceeds(setDoc(ref(as("u1")), live({ startedAt: Date.now() - 7 * 24 * 3600000 })));
});

// ── Scores and reps ─────────────────────────────────────────────────────────

test("good reps cannot exceed total reps", async () => {
  await assertFails(setDoc(ref(as("u1")), live({ repsTotal: 5, repsGood: 6 })));
});

test("form score must be between 0 and 1", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1", "a"), live({ formScore: 1.01 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "b"), live({ formScore: -0.1 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "c"), live({ formScore: "0.8" })));
});

test("reps must be whole numbers from 0 to 500", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1", "a"), live({ repsTotal: 501, repsGood: 0 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "b"), live({ repsTotal: -1, repsGood: 0 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "c"), live({ repsTotal: 10.5 })));
});

test("range of motion must be 0-360 degrees when present", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1", "a"), live({ romDegrees: 400 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "b"), live({ romDegrees: -5 })));
});

test("mode must be live, timer or manual", async () => {
  await assertFails(setDoc(ref(as("u1")), live({ mode: "dance" })));
});

test("at most 20 pain events", async () => {
  await assertFails(setDoc(ref(as("u1")),
    live({ painEvents: Array.from({ length: 21 }, (_, i) => ({ atRep: i, level: 2 })) })));
});

test("duration over 6 hours or negative is refused", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1", "a"), live({ durationMs: 6 * 3600000 + 1 })));
  await assertFails(setDoc(ref(as("u1"), "u1", "b"), live({ durationMs: -1 })));
});

test("start time in the future is refused", async () => {
  await assertFails(setDoc(ref(as("u1")), live({ startedAt: Date.now() + 3 * 3600000 })));
});

// ── Shape ──────────────────────────────────────────────────────────────────

test("required fields must be present", async () => {
  for (const key of ["exerciseId", "exerciseVersion", "startedAt", "tzOffsetMinutes", "durationMs",
    "mode", "repsTotal", "repsGood", "formScore", "painEvents"]) {
    await assertFails(setDoc(ref(as("u1"), "u1", `missing-${key}`), without(live(), key)));
  }
});

test("no extra fields: images, landmarks or notes cannot be stored on a session", async () => {
  await assertFails(setDoc(ref(as("u1"), "u1", "a"), live({ frame: "data:image/jpeg;base64,AAAA" })));
  await assertFails(setDoc(ref(as("u1"), "u1", "b"), live({ landmarks: [0.1, 0.2, 0, 0.9] })));
  await assertFails(setDoc(ref(as("u1"), "u1", "c"), live({ note: "knee hurt" })));
});

test("a null enrollmentId is refused (the app leaves the field out instead)", async () => {
  await assertFails(setDoc(ref(as("u1")), live({ enrollmentId: null })));
});

// ── Who can do what ────────────────────────────────────────────────────────

test("sessions cannot be edited after they are created", async () => {
  await assertSucceeds(setDoc(ref(as("u1")), live()));
  await assertFails(updateDoc(ref(as("u1")), { repsGood: 10 }));
  // A retry of the same create is refused too; the app then confirms the document exists.
  await assertFails(setDoc(ref(as("u1")), live()));
  await assertSucceeds(getDoc(ref(as("u1"))));
});

test("only the owner can read or delete; others and signed-out callers cannot", async () => {
  await assertSucceeds(setDoc(ref(as("u1")), live()));
  await assertFails(getDoc(ref(as("u2"), "u1")));
  await assertFails(deleteDoc(ref(as("u2"), "u1")));
  await assertFails(getDoc(ref(env.unauthenticatedContext().firestore(), "u1")));
  await assertSucceeds(deleteDoc(ref(as("u1"))));
});

test("a therapist claim does not open a patient's sessions", async () => {
  await assertSucceeds(setDoc(ref(as("u1")), live()));
  const therapist = env.authenticatedContext("t1", { therapist: true, role: "THERAPIST" }).firestore();
  await assertFails(getDoc(ref(therapist, "u1")));
});

test("a user cannot create a session under someone else's path", async () => {
  await env.withSecurityRulesDisabled((ctx) =>
    setDoc(doc(ctx.firestore(), "users/u2/consents/safety"), { version: 1, acknowledgedAt: Date.now() }));
  await assertFails(setDoc(ref(as("u1"), "u2"), live()));
});

// ── Still open ─────────────────────────────────────────────────────────────

/** Writes a document with the rules off (exercise and access fixtures). */
const seed = (path, data) => env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), path), data));

test("a session for a private exercise of another therapist with no access record is refused", async () => {
  await seed("exercises/private-ex", { authorUid: "t1", visibility: "private", status: "published", hidden: false });
  await assertFails(setDoc(ref(as("u1")), live({ exerciseId: "private-ex" })));
});

test("an access record from an assignment makes the private exercise usable", async () => {
  await seed("exercises/private-ex", { authorUid: "t1", visibility: "private", status: "published", hidden: false });
  await seed("exerciseAccess/private-ex_u1", { exerciseId: "private-ex", patientUid: "u1", therapistUid: "t1", createdAt: Date.now() });
  await assertSucceeds(setDoc(ref(as("u1")), live({ exerciseId: "private-ex" })));
});

test("someone else's access record does not open the exercise", async () => {
  await seed("exercises/private-ex", { authorUid: "t1", visibility: "private", status: "published", hidden: false });
  await seed("exerciseAccess/private-ex_u2", { exerciseId: "private-ex", patientUid: "u2", therapistUid: "t1", createdAt: Date.now() });
  await assertFails(setDoc(ref(as("u1")), live({ exerciseId: "private-ex" })));
});

test("a draft or hidden public exercise is not usable", async () => {
  await seed("exercises/draft-ex", { authorUid: "t1", visibility: "public", status: "draft", hidden: false });
  await seed("exercises/hidden-ex", { authorUid: "t1", visibility: "public", status: "published", hidden: true });
  await assertFails(setDoc(ref(as("u1"), "u1", "s1"), live({ exerciseId: "draft-ex" })));
  await assertFails(setDoc(ref(as("u1"), "u1", "s2"), live({ exerciseId: "hidden-ex" })));
});

test("a session for an exercise that does not exist is refused", async () => {
  await assertFails(setDoc(ref(as("u1")), live({ exerciseId: "no-such-exercise" })));
});

test("the author of a private exercise can log sessions for it", async () => {
  await seed("exercises/mine", { authorUid: "u1", visibility: "private", status: "draft", hidden: false });
  await assertSucceeds(setDoc(ref(as("u1")), live({ exerciseId: "mine" })));
});

// T197: the breakdown over time of a camera session (segments of a few reps, and the cues shown).
const segs = (n) => Array.from({ length: n }, (_, i) => ({ startMs: i * 9000, endMs: (i + 1) * 9000, reps: 2, good: 2 }));
const cues = (n) => Array.from({ length: n }, (_, i) => ({ tMs: i * 1000, text: "Keep your knee behind your toes" }));

test("a camera session may carry up to 12 segments and 20 cues", async () => {
  await assertSucceeds(setDoc(ref(as("u1")), live({ segments: segs(5), cues: cues(2) })));
  await assertSucceeds(setDoc(ref(as("u1"), "u1", "full"), live({ segments: segs(12), cues: cues(20) })));
});

test("more than 12 segments or 20 cues, or a value that is not a list, is refused", async () => {
  await assertFails(setDoc(ref(as("u1")), live({ segments: segs(13) })));
  await assertFails(setDoc(ref(as("u1")), live({ cues: cues(21) })));
  await assertFails(setDoc(ref(as("u1")), live({ segments: "lots" })));
  await assertFails(setDoc(ref(as("u1")), live({ cues: { 0: "x" } })));
});

test("the timeline fields are optional, and no other new field is allowed", async () => {
  await assertSucceeds(setDoc(ref(as("u1")), live()));
  await assertFails(setDoc(ref(as("u1")), live({ frames: [1, 2, 3] })));
});
