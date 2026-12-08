// T080: rules for therapistInvites, therapistLinks, patientSummaries, exerciseAccess and
// programAccess (contracts/firestore-access-matrix.md rows 20-23 and the "never" list;
// spec FR-100 to FR-105, SC-015, SC-016).
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const { initializeTestEnvironment, assertSucceeds, assertFails } = require("@firebase/rules-unit-testing");
const { doc, getDoc, setDoc, updateDoc, deleteDoc, collection, getDocs, query, where } = require("firebase/firestore");

let env;
const root = path.join(__dirname, "..");

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo-links",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
  });
});
test.after(async () => { await env?.cleanup(); });
test.beforeEach(async () => { await env.clearFirestore(); });

const as = (uid, claims) => env.authenticatedContext(uid, claims).firestore();
const therapist = (uid = "t1") => as(uid, { therapist: true });
// A suspended therapist has no `therapist` claim any more (research R1): the same as a plain user.
const anon = () => env.unauthenticatedContext().firestore();
const now = () => Date.now();
const seed = (p, data) => env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), p), data));

const none = { adherence: false, painTrend: false, formQuality: false, sessionHistory: false };
const link = (extra = {}) => ({
  therapistUid: "t1", patientUid: "p1", status: "active", sharedCategories: { ...none, adherence: true },
  alertsOptIn: false, therapistUsername: "physio_amy", patientUsername: "pat_one", createdAt: 1, endedAt: null, endedBy: null, ...extra,
});
const seedLink = (extra = {}, id = "t1_p1") => seed(`therapistLinks/${id}`, link(extra));
const lref = (db, id = "t1_p1") => doc(db, `therapistLinks/${id}`);
const sref = (db, id = "t1_p1") => doc(db, `patientSummaries/${id}`);
const summary = () => ({ adherence: { plannedDays: 5, completedDays: 4, streak: 2 }, updatedAt: now() });

// ── Invitation codes ────────────────────────────────────────────────────────

test("any signed-in user can look up one code; nobody can list, create, change or delete codes", async () => {
  await seed("therapistInvites/ABCD2345", { therapistUid: "t1", therapistUsername: "physio_amy", createdAt: 1, expiresAt: now() + 1000, usedBy: null });
  await assertSucceeds(getDoc(doc(as("p1"), "therapistInvites/ABCD2345")));
  await assertFails(getDoc(doc(anon(), "therapistInvites/ABCD2345")));
  await assertFails(getDocs(collection(as("p1"), "therapistInvites")));
  await assertFails(getDocs(query(collection(therapist(), "therapistInvites"), where("therapistUid", "==", "t1"))));
  for (const db of [as("p1"), therapist(), as("admin", { admin: true })]) {
    await assertFails(setDoc(doc(db, "therapistInvites/NEWCODE22"), { therapistUid: "t1", createdAt: 1, expiresAt: 2, usedBy: null }));
    await assertFails(updateDoc(doc(db, "therapistInvites/ABCD2345"), { usedBy: "p1" }));
    await assertFails(deleteDoc(doc(db, "therapistInvites/ABCD2345")));
  }
});

// ── Links: reading ──────────────────────────────────────────────────────────

test("only the therapist and the patient of a link can read it", async () => {
  await seedLink();
  await assertSucceeds(getDoc(lref(as("p1"))));
  await assertSucceeds(getDoc(lref(therapist())));
  await assertFails(getDoc(lref(as("p2"))));
  await assertFails(getDoc(lref(therapist("t2"))));
  await assertFails(getDoc(lref(anon())));
  await assertFails(getDoc(lref(as("admin", { admin: true }))));
});

test("a person can list their own links by their own id, but not other people's (FR-105)", async () => {
  await seedLink();
  await seedLink({ patientUid: "p2" }, "t1_p2");
  await assertSucceeds(getDocs(query(collection(as("p1"), "therapistLinks"), where("patientUid", "==", "p1"))));
  await assertSucceeds(getDocs(query(collection(therapist(), "therapistLinks"), where("therapistUid", "==", "t1"))));
  await assertFails(getDocs(query(collection(as("p1"), "therapistLinks"), where("patientUid", "==", "p2"))));
  await assertFails(getDocs(query(collection(therapist("t2"), "therapistLinks"), where("therapistUid", "==", "t1"))));
  await assertFails(getDocs(collection(as("p1"), "therapistLinks")));
});

// ── Links: creating and deleting ────────────────────────────────────────────

test("nobody can create or delete a link from the app: linking happens only through the accept function", async () => {
  for (const db of [as("p1"), therapist(), as("admin", { admin: true })]) {
    await assertFails(setDoc(lref(db), link()));
  }
  await seedLink();
  for (const db of [as("p1"), therapist()]) await assertFails(deleteDoc(lref(db)));
});

// ── Links: the patient's changes ────────────────────────────────────────────

test("the patient can change what is shared and the alert choice while the link is active", async () => {
  await seedLink();
  await assertSucceeds(updateDoc(lref(as("p1")), { sharedCategories: { ...none, painTrend: true, sessionHistory: true } }));
  await assertSucceeds(updateDoc(lref(as("p1")), { alertsOptIn: true }));
  await assertSucceeds(updateDoc(lref(as("p1")), { sharedCategories: none, alertsOptIn: false }));
});

test("the patient can end the link, naming themselves and a current time", async () => {
  await seedLink();
  await assertSucceeds(updateDoc(lref(as("p1")), { status: "ended", endedBy: "p1", endedAt: now() }));
});

test("ending needs the right endedBy, a real current time and nothing else besides", async () => {
  await seedLink();
  const p = as("p1");
  await assertFails(updateDoc(lref(p), { status: "ended" }));
  await assertFails(updateDoc(lref(p), { status: "ended", endedBy: "t1", endedAt: now() }));
  await assertFails(updateDoc(lref(p), { status: "ended", endedBy: "p1", endedAt: now() + 3 * 3600 * 1000 }));
  await assertFails(updateDoc(lref(p), { status: "ended", endedBy: "p1", endedAt: 5 }));
  await assertFails(updateDoc(lref(p), { status: "ended", endedBy: "p1", endedAt: "today" }));
  await assertFails(updateDoc(lref(p), { status: "invited" }));
  await assertFails(updateDoc(lref(p), { status: "paused" }));
  await assertFails(updateDoc(lref(p), { status: "ended", endedBy: "p1", endedAt: now(), therapistUid: "t9" }));
});

test("the patient cannot touch identity fields, add fields or write malformed sharing choices", async () => {
  await seedLink();
  const p = as("p1");
  for (const change of [
    { therapistUid: "t9" }, { patientUid: "p9" }, { createdAt: 5 }, { therapistUsername: "x" }, { patientUsername: "x" }, { extra: 1 },
    { endedAt: now() }, { endedBy: "p1" },
    { sharedCategories: { adherence: true, painTrend: true, formQuality: true } },
    { sharedCategories: { ...none, notes: true } },
    { sharedCategories: { ...none, adherence: "yes" } },
    { sharedCategories: "all" }, { sharedCategories: null }, { alertsOptIn: "true" }, { alertsOptIn: null },
  ]) {
    await assertFails(updateDoc(lref(p), change));
  }
});

test("another patient cannot change a link", async () => {
  await seedLink();
  await assertFails(updateDoc(lref(as("p2")), { alertsOptIn: true }));
  await assertFails(updateDoc(lref(as("p2")), { status: "ended", endedBy: "p2", endedAt: now() }));
  await assertFails(updateDoc(lref(anon()), { alertsOptIn: true }));
});

test("an ended link cannot be changed or reactivated from the app", async () => {
  await seedLink({ status: "ended", endedAt: 5, endedBy: "p1" });
  await assertFails(updateDoc(lref(as("p1")), { status: "active" }));
  await assertFails(updateDoc(lref(as("p1")), { alertsOptIn: true }));
  await assertFails(updateDoc(lref(as("p1")), { sharedCategories: { ...none, adherence: true } }));
  await assertFails(updateDoc(lref(therapist()), { status: "active" }));
});

// ── Links: the therapist's changes ──────────────────────────────────────────

test("the therapist can end the link and cannot change anything else", async () => {
  await seedLink();
  const t = therapist();
  await assertFails(updateDoc(lref(t), { sharedCategories: { ...none, painTrend: true } }));
  await assertFails(updateDoc(lref(t), { alertsOptIn: true }));
  await assertFails(updateDoc(lref(t), { status: "ended" }));
  await assertFails(updateDoc(lref(t), { status: "ended", endedBy: "p1", endedAt: now() }));
  await assertFails(updateDoc(lref(t), { status: "ended", endedBy: "t1", endedAt: now(), alertsOptIn: true }));
  await assertFails(updateDoc(lref(t), { patientUid: "p9" }));
  await assertSucceeds(updateDoc(lref(t), { status: "ended", endedBy: "t1", endedAt: now() }));
});

test("a therapist who is no longer verified can still end their own links", async () => {
  await seedLink();
  await assertSucceeds(updateDoc(lref(as("t1")), { status: "ended", endedBy: "t1", endedAt: now() }));
});

test("another therapist cannot change or end the link", async () => {
  await seedLink();
  await assertFails(updateDoc(lref(therapist("t2")), { status: "ended", endedBy: "t2", endedAt: now() }));
});

// ── Summaries ───────────────────────────────────────────────────────────────

test("the therapist of an active link reads its summary", async () => {
  await seedLink();
  await seed("patientSummaries/t1_p1", summary());
  await assertSucceeds(getDoc(sref(therapist())));
});

test("a suspended therapist keeps the same access while the link is active (no claim is checked)", async () => {
  await seedLink();
  await seed("patientSummaries/t1_p1", summary());
  await assertSucceeds(getDoc(sref(as("t1"))));
});

test("the summary is not readable by the patient, another therapist, another patient, an admin or the signed-out", async () => {
  await seedLink();
  await seed("patientSummaries/t1_p1", summary());
  for (const db of [as("p1"), therapist("t2"), as("p2"), as("admin", { admin: true }), anon()]) await assertFails(getDoc(sref(db)));
});

test("ending the link cuts access to the summary at once, with no function in between (SC-016)", async () => {
  await seedLink();
  await seed("patientSummaries/t1_p1", summary());
  await assertSucceeds(getDoc(sref(therapist())));
  await assertSucceeds(updateDoc(lref(as("p1")), { status: "ended", endedBy: "p1", endedAt: now() }));
  await assertFails(getDoc(sref(therapist())));
  await assertFails(getDoc(sref(as("t1"))));
});

test("a summary with no link document is unreadable, and an ended link's summary stays unreadable", async () => {
  await seed("patientSummaries/t1_p1", summary());
  await assertFails(getDoc(sref(therapist())));
  await seedLink({ status: "ended", endedAt: 5, endedBy: "t1" });
  await assertFails(getDoc(sref(therapist())));
});

test("a therapist cannot read a summary through someone else's link id", async () => {
  await seedLink({ patientUid: "p2", therapistUid: "t2" }, "t2_p2");
  await seed("patientSummaries/t2_p2", summary());
  await assertFails(getDoc(sref(therapist("t1"), "t2_p2")));
});

test("nobody can write or list summaries from the app", async () => {
  await seedLink();
  await seed("patientSummaries/t1_p1", summary());
  for (const db of [as("p1"), therapist(), as("admin", { admin: true })]) {
    await assertFails(setDoc(sref(db), summary()));
    await assertFails(updateDoc(sref(db), { updatedAt: 1 }));
    await assertFails(deleteDoc(sref(db)));
    await assertFails(getDocs(collection(db, "patientSummaries")));
  }
});

// ── Access records ──────────────────────────────────────────────────────────

test("an access record is readable by the patient and the therapist it names and by no one else; nobody writes it", async () => {
  const record = { programId: "prog1", patientUid: "p1", therapistUid: "t1", createdAt: 1 };
  await seed("programAccess/prog1_p1", record);
  await seed("exerciseAccess/e1_p1", { exerciseId: "e1", patientUid: "p1", therapistUid: "t1", createdAt: 1 });
  for (const p of ["programAccess/prog1_p1", "exerciseAccess/e1_p1"]) {
    await assertSucceeds(getDoc(doc(as("p1"), p)));
    await assertSucceeds(getDoc(doc(therapist(), p)));
    await assertFails(getDoc(doc(as("p2"), p)));
    await assertFails(getDoc(doc(therapist("t2"), p)));
    await assertFails(getDoc(doc(anon(), p)));
    for (const db of [as("p1"), therapist(), as("admin", { admin: true })]) {
      await assertFails(setDoc(doc(db, p), record));
      await assertFails(updateDoc(doc(db, p), { createdAt: 2 }));
      await assertFails(deleteDoc(doc(db, p)));
    }
  }
});

// ── What no link opens (access matrix "never" list) ─────────────────────────

test("a therapist cannot read a patient's sessions, pain logs, recovery, enrollments or consents under any link state", async () => {
  const paths = [
    "users/p1", "users/p1/exerciseSessions/s1", "users/p1/painLogs/l1", "users/p1/recovery/r1", "users/p1/enrollments/en1",
    "users/p1/consents/safety", "users/p1/consistency/c1",
  ];
  for (const p of paths) await seed(p, { createdAt: 1, status: "active", level: 3 });
  for (const state of [{}, { status: "ended", endedAt: 5, endedBy: "p1" }]) {
    await seedLink({ sharedCategories: { adherence: true, painTrend: true, formQuality: true, sessionHistory: true }, alertsOptIn: true, ...state });
    for (const p of paths.slice(1)) {
      await assertFails(getDoc(doc(therapist(), p)));
      await assertFails(getDoc(doc(as("t1"), p)));
    }
    await assertFails(getDocs(collection(therapist(), "users/p1/exerciseSessions")));
    await assertFails(getDocs(collection(therapist(), "users/p1/painLogs")));
    await assertFails(getDocs(collection(therapist(), "users/p1/enrollments")));
  }
});

test("a therapist cannot write into a patient's enrollments, so an assignment can only come from the function", async () => {
  await seedLink();
  const e = { programId: "prog1", programVersion: 1, programTitle: "x", source: "therapist", assignedBy: "t1", durationWeeks: 1, weeks: [], startDate: "2026-12-08", status: "active", createdAt: now(), updatedAt: now() };
  await assertFails(setDoc(doc(therapist(), "users/p1/enrollments/en1"), e));
  await assertFails(setDoc(doc(as("p1"), "users/p1/enrollments/en1"), e));
});

test("the pain-alert counters are server-only", async () => {
  await seed("painAlertCounts/p1_20261208", { count: 1, patientUid: "p1" });
  for (const db of [as("p1"), therapist(), as("admin", { admin: true })]) {
    await assertFails(getDoc(doc(db, "painAlertCounts/p1_20261208")));
    await assertFails(setDoc(doc(db, "painAlertCounts/p1_20261208"), { count: 0 }));
  }
});
