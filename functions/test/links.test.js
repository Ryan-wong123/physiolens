// T077: createTherapistInvite, acceptTherapistLink, assignProgram, updateAssignment and the access
// records (contracts/cloud-functions.md; spec FR-100, FR-101; data-model.md Invite code.expiresAt, Link).
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

const idx = h.loadIndex();
const links = require("../links"); // after loadIndex: the SDK stubs must be installed first
const NOW = Date.UTC(2026, 11, 8, 3);
const DAY = 24 * 60 * 60 * 1000;
const rejectsWith = (p, code) => assert.rejects(p, (e) => e instanceof h.HttpsError && e.code === code);
const call = (uid, data, claims = {}) => ({ auth: uid ? { uid, token: { ...claims } } : undefined, data });
const asTherapist = (data, uid = "t1") => call(uid, data, { therapist: true });

const item = (id, sets = 3, reps = 10) => ({ exerciseId: id, exerciseVersion: 1, sets, reps, holdSeconds: 0, restSeconds: 30 });
const weeks = () => [
  { days: [{ items: [item("e1"), item("e2", 2, 8)] }, { items: [item("e1")] }], restDays: [6] },
  { days: [{ items: [item("e1", 3, 12)] }], restDays: [6] },
];
const baseDocs = (extra = {}) => ({
  "therapistVerification/t1": { status: "verified" },
  "users/t1": { username: "physio_amy" },
  "users/p1": { username: "pat_one" },
  "exercises/e1": { title: "Sit to stand", authorUid: "t1" },
  "exercises/e2": { title: "Heel slide", authorUid: "t1" },
  "programs/prog1": { authorUid: "t1", title: "Knee basics", status: "published", visibility: "private", version: 3, durationWeeks: 2, weeks: weeks() },
  ...extra,
});
const activeLink = (extra = {}) => ({
  "therapistLinks/t1_p1": {
    therapistUid: "t1", patientUid: "p1", status: "active",
    sharedCategories: { adherence: false, painTrend: false, formQuality: false, sessionHistory: false },
    alertsOptIn: false, createdAt: 1, endedAt: null, endedBy: null, ...extra,
  },
});
const invite = (extra = {}) => ({ "therapistInvites/ABCD2345": { therapistUid: "t1", therapistUsername: "physio_amy", createdAt: NOW - DAY, expiresAt: NOW + DAY, usedBy: null, ...extra } });

// ── Settings ────────────────────────────────────────────────────────────────

test("the four callables enforce App Check and run in us-central1", () => {
  for (const fn of [idx.createTherapistInvite, idx.acceptTherapistLink, idx.assignProgram, idx.updateAssignment]) {
    assert.equal(typeof fn, "function");
    assert.equal(fn.options.enforceAppCheck, true);
    assert.equal(fn.options.region, "us-central1");
  }
});

test("only a verified therapist can create an invite, assign or update; a patient cannot", async () => {
  h.reset({ docs: baseDocs(activeLink()) });
  await rejectsWith(idx.createTherapistInvite(call("p1", {})), "permission-denied");
  await rejectsWith(idx.assignProgram(call("p1", { patientUid: "p1", programId: "prog1" })), "permission-denied");
  await rejectsWith(idx.updateAssignment(call("p1", { patientUid: "p1", enrollmentId: "x", note: "n" })), "permission-denied");
  await rejectsWith(idx.createTherapistInvite(call(null, {})), "unauthenticated");
  await rejectsWith(idx.acceptTherapistLink(call(null, { code: "ABCD2345" })), "unauthenticated");
});

// ── createTherapistInvite ───────────────────────────────────────────────────

test("an invite is an 8-character code that expires in 7 days and is unused", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs() });
  const out = await idx.createTherapistInvite(asTherapist({}));
  assert.match(out.code, /^[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{8}$/);
  assert.equal(out.expiresAt, NOW + 7 * DAY);
  assert.deepEqual(c.db.data(`therapistInvites/${out.code}`), {
    therapistUid: "t1", therapistUsername: "physio_amy", createdAt: NOW, expiresAt: NOW + 7 * DAY, usedBy: null,
  });
});

test("a therapist may have at most 20 open codes; used and expired ones do not count", async (t) => {
  h.freezeTime(t, NOW);
  const docs = baseDocs();
  for (let i = 0; i < 20; i++) docs[`therapistInvites/OPEN${String(i).padStart(4, "0")}`] = { therapistUid: "t1", createdAt: NOW, expiresAt: NOW + DAY, usedBy: null };
  h.reset({ docs });
  await rejectsWith(idx.createTherapistInvite(asTherapist({})), "resource-exhausted");

  const docs2 = baseDocs();
  for (let i = 0; i < 25; i++) {
    docs2[`therapistInvites/OLD${String(i).padStart(5, "0")}`] = i % 2
      ? { therapistUid: "t1", createdAt: NOW, expiresAt: NOW + DAY, usedBy: "someone" }
      : { therapistUid: "t1", createdAt: NOW - 9 * DAY, expiresAt: NOW - 2 * DAY, usedBy: null };
  }
  docs2["therapistInvites/OTHER001"] = { therapistUid: "t2", createdAt: NOW, expiresAt: NOW + DAY, usedBy: null };
  h.reset({ docs: docs2 });
  const out = await idx.createTherapistInvite(asTherapist({}));
  assert.ok(out.code);
});

// ── acceptTherapistLink ─────────────────────────────────────────────────────

test("accepting creates an active link with nothing shared and no alerts by default, and marks the code used", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs(invite()) });
  const out = await idx.acceptTherapistLink(call("p1", { code: "ABCD2345" }));
  assert.deepEqual(out, { linkId: "t1_p1" });
  assert.deepEqual(c.db.data("therapistLinks/t1_p1"), {
    therapistUid: "t1", patientUid: "p1", status: "active",
    sharedCategories: { adherence: false, painTrend: false, formQuality: false, sessionHistory: false },
    alertsOptIn: false, aiNotesAllowed: false, therapistUsername: "physio_amy", patientUsername: "pat_one",
    createdAt: NOW, endedAt: null, endedBy: null,
  });
  assert.equal(c.db.data("therapistInvites/ABCD2345").usedBy, "p1");
});

// Spec 002 T024 (FR-026; data-model.md Therapist link.aiNotesAllowed).
test("the patient's AI-notes choice is stored, and is on when not given while something is shared", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs(invite()) });
  await idx.acceptTherapistLink(call("p1", { code: "ABCD2345", sharedCategories: { adherence: true }, aiNotesAllowed: true }));
  assert.equal(c.db.data("therapistLinks/t1_p1").aiNotesAllowed, true);

  const c2 = h.reset({ docs: baseDocs(invite()) });
  await idx.acceptTherapistLink(call("p1", { code: "ABCD2345", sharedCategories: { painTrend: true } }));
  assert.equal(c2.db.data("therapistLinks/t1_p1").aiNotesAllowed, true);

  const c3 = h.reset({ docs: baseDocs(invite()) });
  await idx.acceptTherapistLink(call("p1", { code: "ABCD2345", sharedCategories: { painTrend: true }, aiNotesAllowed: false }));
  assert.equal(c3.db.data("therapistLinks/t1_p1").aiNotesAllowed, false); // the patient said no

  const c4 = h.reset({ docs: baseDocs(invite()) });
  await idx.acceptTherapistLink(call("p1", { code: "ABCD2345", sharedCategories: {} }));
  assert.equal(c4.db.data("therapistLinks/t1_p1").aiNotesAllowed, false); // nothing shared: nothing to use
});

test("AI notes cannot be allowed with nothing shared, and the choice must be true or false", async (t) => {
  h.freezeTime(t, NOW);
  for (const extra of [
    { aiNotesAllowed: true },
    { aiNotesAllowed: true, sharedCategories: { adherence: false, painTrend: false } },
    { aiNotesAllowed: "true", sharedCategories: { adherence: true } },
    { aiNotesAllowed: 1, sharedCategories: { adherence: true } },
    { aiNotesAllowed: null, sharedCategories: { adherence: true } },
  ]) {
    const c = h.reset({ docs: baseDocs(invite()) });
    await rejectsWith(idx.acceptTherapistLink(call("p1", { code: "ABCD2345", ...extra })), "invalid-argument");
    assert.equal(c.db.has("therapistLinks/t1_p1"), false, JSON.stringify(extra));
    assert.equal(c.db.data("therapistInvites/ABCD2345").usedBy, null);
  }
});

test("the patient's chosen categories and alert choice are stored (the node:test check T083 asks for)", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs(invite()) });
  await idx.acceptTherapistLink(call("p1", { code: "abcd-2345", sharedCategories: { adherence: true, painTrend: false, sessionHistory: true }, alertsOptIn: true }));
  const link = c.db.data("therapistLinks/t1_p1");
  assert.deepEqual(link.sharedCategories, { adherence: true, painTrend: false, formQuality: false, sessionHistory: true });
  assert.equal(link.alertsOptIn, true);
});

test("a malformed choice is refused and nothing is written", async (t) => {
  h.freezeTime(t, NOW);
  for (const extra of [
    { sharedCategories: { adherence: "yes" } }, { sharedCategories: { notes: true } }, { sharedCategories: [] },
    { sharedCategories: null }, { alertsOptIn: "true" },
  ]) {
    const c = h.reset({ docs: baseDocs(invite()) });
    await rejectsWith(idx.acceptTherapistLink(call("p1", { code: "ABCD2345", ...extra })), "invalid-argument");
    assert.equal(c.db.has("therapistLinks/t1_p1"), false);
    assert.equal(c.db.data("therapistInvites/ABCD2345").usedBy, null);
  }
});

test("an unknown, malformed, expired or used code is refused without saying which therapist it was", async (t) => {
  h.freezeTime(t, NOW);
  h.reset({ docs: baseDocs(invite()) });
  for (const code of ["ZZZZ2345", "short", "", null, 12345678, "ABCD234O"]) {
    await rejectsWith(idx.acceptTherapistLink(call("p1", { code })), "not-found");
  }
  h.reset({ docs: baseDocs(invite({ expiresAt: NOW - 1 })) });
  await rejectsWith(idx.acceptTherapistLink(call("p1", { code: "ABCD2345" })), "failed-precondition");
  h.reset({ docs: baseDocs(invite({ usedBy: "p2" })) });
  await rejectsWith(idx.acceptTherapistLink(call("p1", { code: "ABCD2345" })), "failed-precondition");
});

test("a therapist cannot link with themselves, and a code of a no-longer-verified therapist does not work", async (t) => {
  h.freezeTime(t, NOW);
  h.reset({ docs: baseDocs(invite()) });
  await rejectsWith(idx.acceptTherapistLink(call("t1", { code: "ABCD2345" })), "invalid-argument");
  h.reset({ docs: { ...baseDocs(invite()), "therapistVerification/t1": { status: "suspended" } } });
  await rejectsWith(idx.acceptTherapistLink(call("p1", { code: "ABCD2345" })), "failed-precondition");
});

test("accepting again while a link is active is refused; after the link ended a new code links again", async (t) => {
  h.freezeTime(t, NOW);
  h.reset({ docs: baseDocs({ ...invite(), ...activeLink() }) });
  await rejectsWith(idx.acceptTherapistLink(call("p1", { code: "ABCD2345" })), "already-exists");

  const c = h.reset({ docs: baseDocs({ ...invite(), ...activeLink({ status: "ended", endedAt: 5, endedBy: "p1" }) }) });
  await idx.acceptTherapistLink(call("p1", { code: "ABCD2345", sharedCategories: { painTrend: true } }));
  const link = c.db.data("therapistLinks/t1_p1");
  assert.equal(link.status, "active");
  assert.equal(link.endedAt, null);
  assert.equal(link.endedBy, null);
  assert.equal(link.sharedCategories.painTrend, true);
});

test("one code links only one patient", async (t) => {
  h.freezeTime(t, NOW);
  h.reset({ docs: baseDocs(invite()) });
  await idx.acceptTherapistLink(call("p1", { code: "ABCD2345" }));
  await rejectsWith(idx.acceptTherapistLink(call("p2", { code: "ABCD2345" })), "failed-precondition");
});

// ── assignProgram ───────────────────────────────────────────────────────────

const assign = (extra = {}) => asTherapist({ patientUid: "p1", programId: "prog1", ...extra });

test("assigning writes a therapist enrollment snapshot the patient follows", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs(activeLink()) });
  const { enrollmentId } = await idx.assignProgram(assign({ note: "  Go gently  ", startDate: "2026-12-10" }));
  const e = c.db.data(`users/p1/enrollments/${enrollmentId}`);
  assert.equal(e.source, "therapist");
  assert.equal(e.assignedBy, "t1");
  assert.equal(e.therapistNote, "Go gently");
  assert.equal(e.programId, "prog1");
  assert.equal(e.programVersion, 3);
  assert.equal(e.programTitle, "Knee basics");
  assert.equal(e.durationWeeks, 2);
  assert.equal(e.startDate, "2026-12-10");
  assert.equal(e.status, "active");
  assert.equal(e.assignmentVersion, 1);
  assert.deepEqual(e.exerciseTitles, { e1: "Sit to stand", e2: "Heel slide" });
  assert.deepEqual(e.weeks, weeks());
  assert.equal(e.createdAt, NOW);
  assert.equal(e.assignedByUsername, "physio_amy");
  // The therapist cannot read the enrollment, so the link tells them which assignment is current.
  assert.deepEqual(c.db.data("therapistLinks/t1_p1").assignment, {
    enrollmentId, programId: "prog1", programTitle: "Knee basics", startDate: "2026-12-10", status: "active",
    assignmentVersion: 1, note: "Go gently", updatedAt: NOW,
  });
});

test("the start date defaults to today and must be a real date in a sensible range", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs(activeLink()) });
  const { enrollmentId } = await idx.assignProgram(assign());
  assert.equal(c.db.data(`users/p1/enrollments/${enrollmentId}`).startDate, "2026-12-08");
  for (const startDate of ["2026-02-30", "08/12/2026", 20261208, "2020-01-01", "2030-01-01"]) {
    h.reset({ docs: baseDocs(activeLink()) });
    await rejectsWith(idx.assignProgram(assign({ startDate })), "invalid-argument");
  }
});

test("per-patient adjustments change a copy of the schedule, not the program", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs(activeLink()) });
  const { enrollmentId } = await idx.assignProgram(assign({
    adjustments: [{ week: 0, day: 0, exerciseId: "e1", sets: 2, reps: 6, holdSeconds: 5, restSeconds: 45 }, { week: 1, restDays: [5, 6, 5] }],
  }));
  const e = c.db.data(`users/p1/enrollments/${enrollmentId}`);
  assert.deepEqual(e.weeks[0].days[0].items[0], { exerciseId: "e1", exerciseVersion: 1, sets: 2, reps: 6, holdSeconds: 5, restSeconds: 45 });
  assert.deepEqual(e.weeks[0].days[0].items[1], item("e2", 2, 8));
  assert.deepEqual(e.weeks[1].restDays, [5, 6]);
  assert.deepEqual(c.db.data("programs/prog1").weeks, weeks());
});

test("adjustments outside the program or the program limits are refused", async (t) => {
  h.freezeTime(t, NOW);
  const bad = [
    [{ week: 5, day: 0, exerciseId: "e1", sets: 2 }], [{ week: 0, day: 9, exerciseId: "e1" }], [{ week: 0, day: 0, exerciseId: "nope", reps: 5 }],
    [{ week: 0, day: 0, exerciseId: "e1", sets: 0 }], [{ week: 0, day: 0, exerciseId: "e1", sets: 11 }], [{ week: 0, day: 0, exerciseId: "e1", reps: 51 }],
    [{ week: 0, day: 0, exerciseId: "e1", holdSeconds: 121 }], [{ week: 0, day: 0, exerciseId: "e1", restSeconds: -1 }],
    [{ week: 0, restDays: [7] }], [{ week: 0, restDays: "all" }], "all", [null], Array(101).fill({ week: 0, restDays: [] }),
  ];
  for (const adjustments of bad) {
    const c = h.reset({ docs: baseDocs(activeLink()) });
    await rejectsWith(idx.assignProgram(assign({ adjustments })), "invalid-argument");
    assert.deepEqual(c.db.paths("users/p1/enrollments"), []);
  }
});

test("assigning needs an active link; ended, missing and other patients' links are denied", async (t) => {
  h.freezeTime(t, NOW);
  h.reset({ docs: baseDocs() });
  await rejectsWith(idx.assignProgram(assign()), "permission-denied");
  h.reset({ docs: baseDocs(activeLink({ status: "ended" })) });
  await rejectsWith(idx.assignProgram(assign()), "permission-denied");
  h.reset({ docs: baseDocs(activeLink()) });
  await rejectsWith(idx.assignProgram(assign({ patientUid: "p2" })), "permission-denied");
  await rejectsWith(idx.assignProgram(assign({ patientUid: "" })), "invalid-argument");
  // Another therapist with their own program cannot use this link.
  await rejectsWith(idx.assignProgram(asTherapist({ patientUid: "p1", programId: "prog1" }, "t2")), "permission-denied");
});

test("only the therapist's own published program can be assigned", async (t) => {
  h.freezeTime(t, NOW);
  for (const program of [
    { authorUid: "t2" }, { status: "draft" },
  ]) {
    h.reset({ docs: baseDocs({ ...activeLink(), "programs/prog1": { ...baseDocs()["programs/prog1"], ...program } }) });
    await rejectsWith(idx.assignProgram(assign()), "not-found");
  }
  h.reset({ docs: baseDocs(activeLink()) });
  await rejectsWith(idx.assignProgram(assign({ programId: "missing" })), "not-found");
  await rejectsWith(idx.assignProgram(assign({ programId: 5 })), "invalid-argument");
});

test("the note is limited to 500 characters and must be text", async (t) => {
  h.freezeTime(t, NOW);
  h.reset({ docs: baseDocs(activeLink()) });
  await rejectsWith(idx.assignProgram(assign({ note: "n".repeat(501) })), "invalid-argument");
  await rejectsWith(idx.assignProgram(assign({ note: 5 })), "invalid-argument");
  await idx.assignProgram(assign({ note: "n".repeat(500) }));
});

test("assigning ends the patient's other open programs and keeps them as history", async (t) => {
  h.freezeTime(t, NOW);
  const old = { source: "self", status: "active", programId: "x", weeks: [], updatedAt: 1 };
  const c = h.reset({ docs: baseDocs({
    ...activeLink(),
    "users/p1/enrollments/old1": old,
    "users/p1/enrollments/old2": { ...old, status: "paused" },
    "users/p1/enrollments/done": { ...old, status: "completed" },
  }) });
  const { enrollmentId } = await idx.assignProgram(assign());
  assert.equal(c.db.data("users/p1/enrollments/old1").status, "ended");
  assert.equal(c.db.data("users/p1/enrollments/old2").status, "ended");
  assert.equal(c.db.data("users/p1/enrollments/done").status, "completed");
  assert.equal(c.db.data(`users/p1/enrollments/${enrollmentId}`).status, "active");
});

test("a program that needs a deleted exercise is not assigned", async (t) => {
  h.freezeTime(t, NOW);
  const docs = baseDocs(activeLink());
  delete docs["exercises/e2"];
  const c = h.reset({ docs });
  await rejectsWith(idx.assignProgram(assign()), "failed-precondition");
  assert.deepEqual(c.db.paths("users/p1/enrollments"), []);
});

test("the patient gets one neutral push that names no program, adjustment or note", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs({ ...activeLink(), "users/p1/fcmTokens/tok1": { createdAt: 1 } }) });
  await idx.assignProgram(assign({ note: "secret note about my knee" }));
  assert.equal(c.messaging.sent.length, 1);
  const msg = c.messaging.sent[0];
  assert.deepEqual(msg.tokens, ["tok1"]);
  const text = JSON.stringify(msg);
  for (const leak of ["Knee", "knee", "secret", "prog1", "p1", "Sit to stand"]) assert.equal(text.includes(leak), false, `push leaks ${leak}`);
  assert.equal(msg.notification.body, "Your physiotherapist updated your plan.");
});

test("a failing push does not undo the assignment", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs({ ...activeLink(), "users/p1/fcmTokens/tok1": {} }) });
  c.messaging.sendEachForMulticast = async () => { throw new Error("fcm down"); };
  const { enrollmentId } = await idx.assignProgram(assign());
  assert.equal(c.db.data(`users/p1/enrollments/${enrollmentId}`).status, "active");
});

// ── updateAssignment ────────────────────────────────────────────────────────

const assigned = (extra = {}) => baseDocs({
  ...activeLink({ assignment: { enrollmentId: "en1", programId: "prog1", programTitle: "Knee basics", startDate: "2026-12-08", status: "active", assignmentVersion: 1, note: "old", updatedAt: 1 } }),
  "users/p1/enrollments/en1": {
    source: "therapist", assignedBy: "t1", status: "active", programId: "prog1", programVersion: 3, programTitle: "Knee basics",
    durationWeeks: 2, weeks: weeks(), exerciseTitles: { e1: "Sit to stand", e2: "Heel slide" }, startDate: "2026-12-08",
    therapistNote: "old", assignmentVersion: 1, createdAt: 1, updatedAt: 1, ...extra,
  },
});
const update = (extra) => asTherapist({ patientUid: "p1", enrollmentId: "en1", ...extra });

test("updating applies adjustments to the patient's snapshot, replaces the note and records a new version", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: assigned() });
  const out = await idx.updateAssignment(update({ adjustments: [{ week: 0, day: 1, exerciseId: "e1", reps: 8 }], note: "Easier this week" }));
  assert.deepEqual(out, { assignmentVersion: 2 });
  const e = c.db.data("users/p1/enrollments/en1");
  assert.equal(e.weeks[0].days[1].items[0].reps, 8);
  assert.equal(e.therapistNote, "Easier this week");
  assert.equal(e.assignmentVersion, 2);
  assert.equal(e.updatedAt, NOW);
  assert.equal(e.programId, "prog1");
  const shown = c.db.data("therapistLinks/t1_p1").assignment;
  assert.equal(shown.assignmentVersion, 2);
  assert.equal(shown.note, "Easier this week");
});

test("pausing or ending is reflected on the link's assignment summary", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: assigned() });
  await idx.updateAssignment(update({ status: "paused" }));
  assert.equal(c.db.data("therapistLinks/t1_p1").assignment.status, "paused");
  assert.equal(c.db.data("therapistLinks/t1_p1").assignment.note, "old");
});

test("a note can be cleared and the plan paused, resumed or ended by the therapist", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: assigned() });
  await idx.updateAssignment(update({ note: "" }));
  assert.equal(c.db.data("users/p1/enrollments/en1").therapistNote, null);
  await idx.updateAssignment(update({ status: "paused" }));
  assert.equal(c.db.data("users/p1/enrollments/en1").status, "paused");
  await idx.updateAssignment(update({ status: "active" }));
  await idx.updateAssignment(update({ status: "ended" }));
  assert.equal(c.db.data("users/p1/enrollments/en1").status, "ended");
  await rejectsWith(idx.updateAssignment(update({ status: "active" })), "failed-precondition");
});

test("updating needs a change, a valid status and an assignment this therapist made for a linked patient", async (t) => {
  h.freezeTime(t, NOW);
  h.reset({ docs: assigned() });
  await rejectsWith(idx.updateAssignment(update({})), "invalid-argument");
  await rejectsWith(idx.updateAssignment(update({ status: "completed" })), "invalid-argument");
  await rejectsWith(idx.updateAssignment(update({ note: "n".repeat(501) })), "invalid-argument");
  await rejectsWith(idx.updateAssignment(asTherapist({ patientUid: "p1", enrollmentId: "a/b", note: "x" })), "invalid-argument");
  await rejectsWith(idx.updateAssignment(update({ enrollmentId: "missing", note: "x" })), "permission-denied");
  await rejectsWith(idx.updateAssignment(asTherapist({ patientUid: "p1", enrollmentId: "en1", note: "x" }, "t2")), "permission-denied");
  h.reset({ docs: assigned({ assignedBy: "t2" }) });
  await rejectsWith(idx.updateAssignment(update({ note: "x" })), "permission-denied");
  h.reset({ docs: assigned({ source: "self" }) });
  await rejectsWith(idx.updateAssignment(update({ note: "x" })), "permission-denied");
  h.reset({ docs: { ...assigned(), "therapistLinks/t1_p1": { ...assigned()["therapistLinks/t1_p1"], status: "ended" } } });
  await rejectsWith(idx.updateAssignment(update({ note: "x" })), "permission-denied");
});

test("an update sends the same neutral push", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: { ...assigned(), "users/p1/fcmTokens/tok1": {} } });
  await idx.updateAssignment(update({ note: "Please rest your knee" }));
  assert.equal(c.messaging.sent.length, 1);
  assert.equal(JSON.stringify(c.messaging.sent[0]).includes("knee"), false);
});

// ── accessOnAssignment ──────────────────────────────────────────────────────

const access = (c, before, after, id = "en1", uid = "p1") =>
  idx.accessOnAssignment(h.change(c.db, `users/${uid}/enrollments/${id}`, before, after, { uid, enrollmentId: id }));
const therapistEnrollment = (extra = {}) => assigned(extra)["users/p1/enrollments/en1"];

test("an open therapist assignment gives the patient access records for its program and exercises", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs() });
  await access(c, undefined, therapistEnrollment());
  assert.deepEqual(c.db.data("programAccess/prog1_p1"), { programId: "prog1", patientUid: "p1", therapistUid: "t1", createdAt: NOW });
  assert.deepEqual(c.db.data("exerciseAccess/e1_p1"), { exerciseId: "e1", patientUid: "p1", therapistUid: "t1", createdAt: NOW });
  assert.ok(c.db.has("exerciseAccess/e2_p1"));
});

test("a self-started program and unrelated writes create no access records", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs() });
  await access(c, undefined, therapistEnrollment({ source: "self", assignedBy: undefined }));
  await access(c, therapistEnrollment({ source: "self" }), therapistEnrollment({ source: "self", status: "ended" }));
  assert.deepEqual(c.db.paths("programAccess"), []);
  assert.deepEqual(c.db.paths("exerciseAccess"), []);
});

test("ending the assignment removes the records, unless another open assignment from the same therapist still needs them", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs() });
  await access(c, undefined, therapistEnrollment());
  await access(c, therapistEnrollment(), therapistEnrollment({ status: "ended" }));
  assert.deepEqual(c.db.paths("programAccess"), []);
  assert.deepEqual(c.db.paths("exerciseAccess"), []);

  // A second open assignment from the same therapist uses e1 only.
  const other = therapistEnrollment({ programId: "prog2", weeks: [{ days: [{ items: [item("e1")] }], restDays: [] }] });
  const c2 = h.reset({ docs: { ...baseDocs(), "users/p1/enrollments/en2": other } });
  await access(c2, undefined, therapistEnrollment());
  await access(c2, therapistEnrollment(), therapistEnrollment({ status: "ended" }));
  assert.equal(c2.db.has("programAccess/prog1_p1"), false);
  assert.equal(c2.db.has("exerciseAccess/e2_p1"), false);
  assert.equal(c2.db.has("exerciseAccess/e1_p1"), true, "e1 is still needed by the other assignment");
});

test("deleting an open assignment also removes the records, and running twice changes nothing more", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: baseDocs() });
  await access(c, undefined, therapistEnrollment());
  await access(c, therapistEnrollment(), undefined);
  assert.deepEqual(c.db.paths("programAccess"), []);
  await access(c, therapistEnrollment(), undefined);
  assert.deepEqual(c.db.paths("programAccess"), []);
});

// ── Pure helpers ────────────────────────────────────────────────────────────

test("codes are normalised: case, spaces and dashes are ignored, look-alike letters are rejected", () => {
  assert.equal(links.normaliseCode(" abcd-2345 "), "ABCD2345");
  assert.equal(links.normaliseCode("ABCD 2345"), "ABCD2345");
  for (const bad of ["ABCD234", "ABCD23456", "ABCD2340", "ABCDI345", "ABCDL345", "ABCDO345", null, undefined, 5, {}]) assert.equal(links.normaliseCode(bad), null);
});
