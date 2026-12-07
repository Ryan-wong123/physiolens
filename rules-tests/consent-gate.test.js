// The safety consent gate (spec FR-002, SC-004; contracts/firestore-access-matrix.md):
// an exercise session or a pain log can only be created after the owner has
// acknowledged the safety notice (`users/{uid}/consents/safety`).
//
// Denial cases run against the current rules. The "allowed with consent" cases are the
// positive controls that make the denial cases meaningful, and they need the session
// rules (T049) and pain-log rules (T099); until those land they are reported as todo.
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const { doc, setDoc } = require("firebase/firestore");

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

// ── Positive controls: with consent the owner can write (pending T049 and T099) ──

test("an exercise session can be created once the owner has acknowledged the notice",
  { todo: "needs the exerciseSessions rules (T049)" }, async () => {
    await giveConsent("u1");
    await assertSucceeds(setDoc(sessionRef(as("u1"), "u1"), session()));
  });

test("a pain log can be created once the owner has acknowledged the notice",
  { todo: "needs the pain-log rules (T099)" }, async () => {
    await giveConsent("u1");
    await assertSucceeds(setDoc(painRef(as("u1"), "u1"), painLog()));
  });
