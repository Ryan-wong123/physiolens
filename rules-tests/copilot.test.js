// Therapist AI copilot rules (specs/002-therapist-copilot T010, T013, T025; contracts/firestore-changes.md;
// data-model.md Exercise.aiAssisted, Exercise.aiReviewedAt, Therapist link.aiNotesAllowed, Copilot usage).
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const { initializeTestEnvironment, assertSucceeds, assertFails } = require("@firebase/rules-unit-testing");
const { doc, getDoc, setDoc, updateDoc, deleteDoc, deleteField, collection, getDocs } = require("firebase/firestore");

let env;
const root = path.join(__dirname, "..");

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo-copilot",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
  });
});
test.after(async () => { await env?.cleanup(); });
test.beforeEach(async () => { await env.clearFirestore(); });

const THERAPIST = { therapist: true };
const ADMIN = { admin: true };
const as = (uid, claims) => env.authenticatedContext(uid, claims).firestore();
const anon = () => env.unauthenticatedContext().firestore();
const now = () => Date.now();
const DAY = 24 * 60 * 60 * 1000;
const seed = (p, data) => env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), p), data));

const exercise = (extra = {}) => {
  const t = now();
  return {
    authorUid: "t1", authorUsername: "physio_amy", title: "Sit to stand", bodyArea: "KNEE", goal: "strength",
    difficulty: 1, purpose: "Builds leg strength", instructions: ["Sit near the edge", "Stand up slowly"],
    commonMistakes: ["Knees falling inwards"], precautions: ["Stop if you feel sharp pain"],
    demoVideoPath: "exerciseMedia/t1/e1/demo.mp4", thumbPath: "exerciseMedia/t1/e1/thumb.jpg",
    feedbackMode: "timer", referencePath: null, version: 1, visibility: "private", status: "draft",
    hidden: false, likeCount: 0, commentCount: 0, createdAt: t, updatedAt: t, ...extra,
  };
};
const published = (extra = {}) => exercise({ visibility: "public", status: "published", ...extra });
const eref = (db, id = "e1") => doc(db, `exercises/${id}`);

// ── copilotUsage: Cloud Functions only (T010, FR-034) ────────────────────────

test("no client can read, list, create, update or delete copilot usage counts", async () => {
  await seed("copilotUsage/t1_20261209", { uid: "t1", day: "2026-12-09", count: 3, byKind: { exerciseText: 3 }, outcomes: { ok: 3 }, updatedAt: now() });
  for (const db of [as("t1", THERAPIST), as("t1"), as("a1", ADMIN), as("t2", THERAPIST), anon()]) {
    await assertFails(getDoc(doc(db, "copilotUsage/t1_20261209")));
    await assertFails(getDocs(collection(db, "copilotUsage")));
    await assertFails(setDoc(doc(db, "copilotUsage/t1_20261210"), { uid: "t1", day: "2026-12-10", count: 0 }));
    await assertFails(updateDoc(doc(db, "copilotUsage/t1_20261209"), { count: 0 }));
    await assertFails(deleteDoc(doc(db, "copilotUsage/t1_20261209")));
  }
});

// ── Exercise AI marker and the publish gate (T013, FR-013, FR-015) ───────────

test("the author can save a draft with aiAssisted and no review time, but cannot publish it", async () => {
  const db = as("t1", THERAPIST);
  await assertSucceeds(setDoc(eref(db), exercise({ aiAssisted: true })));
  await assertFails(updateDoc(eref(db), { visibility: "public", status: "published", updatedAt: now() }));
  await assertFails(setDoc(eref(db, "e2"), published({ aiAssisted: true, demoVideoPath: "exerciseMedia/t1/e2/demo.mp4", thumbPath: null })));
});

test("the author can publish AI-assisted text once the review time is set", async () => {
  const db = as("t1", THERAPIST);
  await assertSucceeds(setDoc(eref(db), exercise({ aiAssisted: true })));
  await assertSucceeds(updateDoc(eref(db), { aiReviewedAt: now(), visibility: "public", status: "published", updatedAt: now() }));
  await assertSucceeds(setDoc(eref(db, "e2"), published({
    aiAssisted: true, aiReviewedAt: now() - 1000, demoVideoPath: "exerciseMedia/t1/e2/demo.mp4", thumbPath: null,
  })));
});

test("a published AI-assisted exercise cannot drop its review time", async () => {
  const db = as("t1", THERAPIST);
  await assertSucceeds(setDoc(eref(db), published({ aiAssisted: true, aiReviewedAt: now() })));
  await assertFails(updateDoc(eref(db), { aiReviewedAt: deleteField(), updatedAt: now() }));
  await assertFails(updateDoc(eref(db), { aiReviewedAt: null, updatedAt: now() }));
  // Back to draft, it may (the app clears it when a new AI draft is inserted).
  await assertSucceeds(updateDoc(eref(db), { status: "draft", visibility: "private", aiReviewedAt: deleteField(), updatedAt: now() }));
});

test("a review time in the future, of the wrong type or zero is refused", async () => {
  const db = as("t1", THERAPIST);
  for (const aiReviewedAt of [now() + DAY, String(now()), 0, -5, true]) {
    await assertFails(setDoc(eref(db), exercise({ aiAssisted: true, aiReviewedAt })));
  }
  await assertSucceeds(setDoc(eref(db), exercise({ aiAssisted: true, aiReviewedAt: now() + 60 * 1000 }))); // phone clock a minute ahead
});

test("aiAssisted must be true or false", async () => {
  const db = as("t1", THERAPIST);
  for (const aiAssisted of ["yes", 1, null]) await assertFails(setDoc(eref(db), exercise({ aiAssisted })));
  await assertSucceeds(setDoc(eref(db), exercise({ aiAssisted: false })));
});

test("an exercise without AI text publishes as before; aiAssisted false needs no review time", async () => {
  const db = as("t1", THERAPIST);
  await assertSucceeds(setDoc(eref(db), published()));
  await assertSucceeds(setDoc(eref(db, "e2"), published({ aiAssisted: false, demoVideoPath: "exerciseMedia/t1/e2/demo.mp4", thumbPath: null })));
});

test("existing exercise documents without the fields stay valid for the author's edits", async () => {
  await seed("exercises/e1", published());
  const db = as("t1", THERAPIST);
  await assertSucceeds(updateDoc(eref(db), { visibility: "private", updatedAt: now() }));
});

test("nobody but the author can set either field", async () => {
  await seed("exercises/e1", exercise({ aiAssisted: true }));
  for (const db of [as("t2", THERAPIST), as("a1", ADMIN), as("p1"), anon()]) {
    await assertFails(updateDoc(eref(db), { aiReviewedAt: now(), updatedAt: now() }));
    await assertFails(updateDoc(eref(db), { aiAssisted: false, updatedAt: now() }));
  }
});

// ── Patient AI permission on a link (T025, FR-026) ─────────────────────────────

const none = { adherence: false, painTrend: false, formQuality: false, sessionHistory: false };
const link = (extra = {}) => ({
  therapistUid: "t1", patientUid: "p1", status: "active", sharedCategories: { ...none, adherence: true },
  alertsOptIn: false, therapistUsername: "physio_amy", patientUsername: "pat_one", createdAt: 1, endedAt: null, endedBy: null, ...extra,
});
const lref = (db, id = "t1_p1") => doc(db, `therapistLinks/${id}`);

test("the patient turns AI-assisted notes on while sharing a category, and off at any time", async () => {
  await seed("therapistLinks/t1_p1", link());
  const db = as("p1");
  await assertSucceeds(updateDoc(lref(db), { aiNotesAllowed: true }));
  await assertSucceeds(updateDoc(lref(db), { aiNotesAllowed: false }));
  await assertSucceeds(updateDoc(lref(db), { aiNotesAllowed: true }));
});

test("AI-assisted notes cannot be on with nothing shared", async () => {
  await seed("therapistLinks/t1_p1", link({ sharedCategories: none }));
  await assertFails(updateDoc(lref(as("p1")), { aiNotesAllowed: true }));
  await assertFails(updateDoc(lref(as("p1")), { aiNotesAllowed: true, sharedCategories: none }));
  // Turning something on in the same write is fine.
  await assertSucceeds(updateDoc(lref(as("p1")), { aiNotesAllowed: true, sharedCategories: { ...none, painTrend: true } }));
});

test("turning off the last shared category must turn AI-assisted notes off in the same write", async () => {
  await seed("therapistLinks/t1_p1", link({ aiNotesAllowed: true }));
  const db = as("p1");
  await assertFails(updateDoc(lref(db), { sharedCategories: none }));
  await assertSucceeds(updateDoc(lref(db), { sharedCategories: none, aiNotesAllowed: false }));
});

test("the choice must be true or false", async () => {
  await seed("therapistLinks/t1_p1", link());
  for (const aiNotesAllowed of ["yes", 1, null]) await assertFails(updateDoc(lref(as("p1")), { aiNotesAllowed }));
});

test("the therapist, another patient or an admin cannot change the AI choice", async () => {
  await seed("therapistLinks/t1_p1", link({ aiNotesAllowed: false }));
  for (const db of [as("t1", THERAPIST), as("p2"), as("a1", ADMIN), anon()]) {
    await assertFails(updateDoc(lref(db), { aiNotesAllowed: true }));
  }
  await seed("therapistLinks/t1_p1", link({ aiNotesAllowed: true }));
  await assertFails(updateDoc(lref(as("t1", THERAPIST)), { aiNotesAllowed: false }));
});

test("the AI choice cannot change on an ended link", async () => {
  await seed("therapistLinks/t1_p1", link({ status: "ended", endedAt: 1, endedBy: "p1" }));
  await assertFails(updateDoc(lref(as("p1")), { aiNotesAllowed: true }));
  await assertFails(updateDoc(lref(as("p1")), { aiNotesAllowed: false }));
});

test("a link without the field still allows the patient's other changes and ending it", async () => {
  await seed("therapistLinks/t1_p1", link());
  const db = as("p1");
  await assertSucceeds(updateDoc(lref(db), { alertsOptIn: true }));
  await assertSucceeds(updateDoc(lref(db), { status: "ended", endedBy: "p1", endedAt: now() }));
});
