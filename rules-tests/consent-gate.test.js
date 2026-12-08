// The safety consent gate (spec FR-002, SC-004; contracts/firestore-access-matrix.md):
// an exercise session or a pain log can only be created after the owner has
// acknowledged the safety notice (`users/{uid}/consents/safety`).
//
// The denial cases only mean something because the positive controls below prove the same
// writes succeed once the consent exists.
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
    projectId: "demo-chorevo-consent-gate",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
  });
});

test.after(async () => {
  await env?.cleanup();
});

test.beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled((ctx) =>
    setDoc(doc(ctx.firestore(), "exercises/ex1"), { authorUid: "t1", visibility: "public", status: "published", hidden: false }));
});

const as = (uid) => env.authenticatedContext(uid).firestore();
const now = () => Date.now();

const session = () => ({
  exerciseId: "ex1", exerciseVersion: 1, startedAt: now(), tzOffsetMinutes: 0, durationMs: 60000,
  mode: "live", repsTotal: 10, repsGood: 8, formScore: 0.8, painEvents: [],
});
const painLog = () => ({ level: 3, createdAt: now() });

const giveConsent = (uid) =>
  env.withSecurityRulesDisabled((ctx) =>
    setDoc(doc(ctx.firestore(), `users/${uid}/consents/safety`), { version: 1, acknowledgedAt: now() }));

const sessionRef = (db, uid, id = "s1") => doc(db, `users/${uid}/exerciseSessions/${id}`);
const painRef = (db, uid, id = "p1") => doc(db, `users/${uid}/painLogs/${id}`);

// ── Denial: no consent, no write ────────────────────────────────────────────

test("an exercise session cannot be created without the safety consent", async () => {
  await assertFails(setDoc(sessionRef(as("u1"), "u1"), session()));
});

test("a pain log cannot be created without the safety consent", async () => {
  await assertFails(setDoc(painRef(as("u1"), "u1"), painLog()));
});

test("someone else's consent does not open the gate", async () => {
  await giveConsent("u2");
  await assertFails(setDoc(sessionRef(as("u1"), "u1"), session()));
  await assertFails(setDoc(painRef(as("u1"), "u1"), painLog()));
  await assertFails(setDoc(sessionRef(as("u1"), "u2"), session()));
  await assertFails(setDoc(painRef(as("u1"), "u2"), painLog()));
});

test("signed-out callers cannot create sessions or pain logs, consent or not", async () => {
  await giveConsent("u1");
  const anon = env.unauthenticatedContext().firestore();
  await assertFails(setDoc(sessionRef(anon, "u1"), session()));
  await assertFails(setDoc(painRef(anon, "u1"), painLog()));
});

test("the client cannot fake the gate by writing the consent and a session together under another user's path", async () => {
  await assertFails(setDoc(doc(as("u1"), "users/u2/consents/safety"), { version: 1, acknowledgedAt: now() }));
  await assertFails(setDoc(sessionRef(as("u1"), "u2"), session()));
});

// ── Positive controls: with consent the owner can write ─────────────────────

test("an exercise session can be created once the owner has acknowledged the notice", async () => {
  await giveConsent("u1");
  await assertSucceeds(setDoc(sessionRef(as("u1"), "u1"), session()));
});

test("a pain log can be created once the owner has acknowledged the notice", async () => {
  await giveConsent("u1");
  await assertSucceeds(setDoc(painRef(as("u1"), "u1"), painLog()));
});

// ── The rest of the contract for these two paths ────────────────────────────

test("the owner can read and delete their sessions and pain logs; nobody else can read them", async () => {
  await giveConsent("u1");
  await setDoc(sessionRef(as("u1"), "u1"), session());
  await setDoc(painRef(as("u1"), "u1"), painLog());
  await assertSucceeds(getDoc(sessionRef(as("u1"), "u1")));
  await assertSucceeds(getDoc(painRef(as("u1"), "u1")));
  await assertFails(getDoc(sessionRef(as("u2"), "u1")));
  const therapist = env.authenticatedContext("t1", { therapist: true }).firestore();
  await assertFails(getDoc(sessionRef(therapist, "u1")));
  await assertFails(getDoc(painRef(therapist, "u1")));
  await assertSucceeds(deleteDoc(sessionRef(as("u1"), "u1")));
  await assertSucceeds(deleteDoc(painRef(as("u1"), "u1")));
});

test("sessions and pain logs cannot be edited after they are written", async () => {
  await giveConsent("u1");
  await setDoc(sessionRef(as("u1"), "u1"), session());
  await setDoc(painRef(as("u1"), "u1"), painLog());
  await assertFails(setDoc(sessionRef(as("u1"), "u1"), { ...session(), repsGood: 9 }));
  await assertFails(setDoc(painRef(as("u1"), "u1"), { ...painLog(), level: 1 }));
});

test("session values are limited", async () => {
  await giveConsent("u1");
  const write = (over) => setDoc(sessionRef(as("u1"), "u1", "x" + Math.random()), { ...session(), ...over });
  await assertFails(write({ formScore: 1.5 }));
  await assertFails(write({ formScore: -0.1 }));
  await assertFails(write({ repsTotal: 501, repsGood: 10 }));
  await assertFails(write({ repsTotal: 5, repsGood: 6 }));
  await assertFails(write({ painEvents: new Array(21).fill({ atRep: 1, level: 3 }) }));
  await assertFails(write({ mode: "video" }));
  await assertFails(write({ extra: "x" }));
  await assertSucceeds(write({ painEvents: new Array(20).fill({ atRep: 1, level: 3 }), romDegrees: 95.5, enrollmentId: "en1" }));
});

test("pain log values are limited", async () => {
  await giveConsent("u1");
  const write = (over) => setDoc(painRef(as("u1"), "u1", "x" + Math.random()), { ...painLog(), ...over });
  await assertFails(write({ level: 11 }));
  await assertFails(write({ level: -1 }));
  await assertFails(write({ level: 2.5 }));
  await assertFails(write({ note: "x".repeat(501) }));
  await assertFails(write({ extra: "x" }));
  await assertSucceeds(write({ level: 10, note: "x".repeat(500), sessionId: "s1" }));
  await assertSucceeds(write({ level: 0 }));
});
