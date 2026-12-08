// T068 / T076: rules for `users/{uid}/enrollments` (contracts/firestore-access-matrix.md;
// spec FR-031, FR-100; research R5). A person starts a public program themselves and afterwards
// may only change its status; therapist assignments are written by Cloud Functions and cannot be
// touched from the app; nobody but the owner can read them, under any link state.
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const { initializeTestEnvironment, assertSucceeds, assertFails } = require("@firebase/rules-unit-testing");
const { doc, getDoc, setDoc, updateDoc, deleteDoc, collection, getDocs } = require("firebase/firestore");

let env;
const root = path.join(__dirname, "..");

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo-enrollments",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
  });
});
test.after(async () => { await env?.cleanup(); });
test.beforeEach(async () => { await env.clearFirestore(); });

const as = (uid, claims) => env.authenticatedContext(uid, claims).firestore();
const anon = () => env.unauthenticatedContext().firestore();
const now = () => Date.now();
const seed = (p, data) => env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), p), data));

const weeks = () => [
  { days: [{ items: [{ exerciseId: "e1", exerciseVersion: 1, sets: 3, reps: 10, holdSeconds: 0, restSeconds: 30 }] }], restDays: [6] },
  { days: [{ items: [{ exerciseId: "e1", exerciseVersion: 1, sets: 3, reps: 12, holdSeconds: 0, restSeconds: 30 }] }], restDays: [6] },
];

const program = (extra = {}) => {
  const t = now();
  return {
    authorUid: "t1", authorUsername: "physio_amy", title: "Knee basics", targetAudience: "After knee surgery", bodyArea: "KNEE",
    durationWeeks: 2, weeks: weeks(), progressionNote: "", visibility: "public", status: "published", version: 3,
    hidden: false, likeCount: 0, commentCount: 0, createdAt: t, updatedAt: t, ...extra,
  };
};
const seedProgram = (id = "p1", extra = {}) => seed(`programs/${id}`, program(extra));

const enrollment = (extra = {}) => {
  const t = now();
  return {
    programId: "p1", programVersion: 3, programTitle: "Knee basics", source: "self", durationWeeks: 2, weeks: weeks(),
    exerciseTitles: { e1: "Knee bend" }, startDate: "2026-12-08", status: "active", createdAt: t, updatedAt: t, ...extra,
  };
};
const eref = (db, uid = "u1", id = "en1") => doc(db, `users/${uid}/enrollments/${id}`);

// ── Starting a program ──────────────────────────────────────────────────────

test("a signed-in user can start a public published program for themselves", async () => {
  await seedProgram();
  await assertSucceeds(setDoc(eref(as("u1")), enrollment()));
});

test("a program that is private, a draft, hidden or missing cannot be started", async () => {
  await seedProgram("pPrivate", { visibility: "private" });
  await seedProgram("pDraft", { status: "draft" });
  await seedProgram("pHidden", { hidden: true, hiddenReason: "suspension" });
  for (const id of ["pPrivate", "pDraft", "pHidden", "pMissing"]) {
    await assertFails(setDoc(eref(as("u1"), "u1", "en_" + id), enrollment({ programId: id })));
  }
});

test("a private program can be started by someone who holds its access record", async () => {
  await seedProgram("pPrivate", { visibility: "private" });
  await assertFails(setDoc(eref(as("u1")), enrollment({ programId: "pPrivate" })));
  await seed("programAccess/pPrivate_u1", { patientUid: "u1", therapistUid: "t1" });
  await assertSucceeds(setDoc(eref(as("u1")), enrollment({ programId: "pPrivate" })));
  // the record names one patient only
  await assertFails(setDoc(eref(as("u2"), "u2"), enrollment({ programId: "pPrivate" })));
});

test("nobody can start a program in someone else's account, and signed-out callers cannot", async () => {
  await seedProgram();
  await assertFails(setDoc(eref(as("u2"), "u1"), enrollment()));
  await assertFails(setDoc(eref(anon(), "u1"), enrollment()));
});

test("a therapist claim does not let anyone write a therapist enrollment from the app", async () => {
  await seedProgram();
  const t = as("t1", { therapist: true });
  await assertFails(setDoc(eref(t, "u1"), enrollment({ source: "therapist", assignedBy: "t1" })));
  await assertFails(setDoc(eref(as("u1")), enrollment({ source: "therapist", assignedBy: "t1", therapistNote: "x" })));
  await assertFails(setDoc(eref(as("u1")), enrollment({ source: "therapist" })));
});

test("a new enrollment must be active and hold exactly the allowed fields", async () => {
  await seedProgram();
  const db = as("u1");
  let n = 0;
  const w = (over, remove = []) => {
    const d = enrollment(over);
    remove.forEach((k) => delete d[k]);
    return setDoc(eref(db, "u1", "x" + ++n), d);
  };
  await assertFails(w({ status: "paused" }));
  await assertFails(w({ status: "completed" }));
  await assertFails(w({ extra: "x" }));
  await assertFails(w({ assignedBy: "t1" }));
  await assertFails(w({}, ["weeks"]));
  await assertFails(w({}, ["startDate"]));
  await assertFails(w({}, ["programTitle"]));
  await assertSucceeds(w({}, ["exerciseTitles"])); // titles are optional
  await assertSucceeds(w({}));
});

test("the values of a new enrollment are limited", async () => {
  await seedProgram();
  const db = as("u1");
  let n = 0;
  const w = (over) => setDoc(eref(db, "u1", "y" + ++n), enrollment(over));
  await assertFails(w({ programVersion: 0 }));
  await assertFails(w({ programVersion: "3" }));
  await assertFails(w({ programTitle: "" }));
  await assertFails(w({ programTitle: "x".repeat(81) }));
  await assertFails(w({ durationWeeks: 0 }));
  await assertFails(w({ durationWeeks: 27 }));
  await assertFails(w({ weeks: [] }));
  await assertFails(w({ durationWeeks: 1 })); // two weeks of schedule in a one-week program
  await assertFails(w({ weeks: "none" }));
  await assertFails(w({ startDate: "tomorrow" }));
  await assertFails(w({ startDate: "2026-1-8" }));
  await assertFails(w({ exerciseTitles: Object.fromEntries(Array.from({ length: 201 }, (_, i) => ["e" + i, "t"])) }));
  await assertFails(w({ createdAt: now() + 2 * 3600 * 1000 }));
  await assertFails(w({ updatedAt: now() + 2 * 3600 * 1000 }));
  await assertFails(w({ programId: "../users/u2" }));
  await assertFails(w({ programId: "a/b" }));
  await assertSucceeds(w({ exerciseTitles: Object.fromEntries(Array.from({ length: 200 }, (_, i) => ["e" + i, "t"])) }));
  await assertSucceeds(w({ createdAt: now() - 3 * 24 * 3600 * 1000, updatedAt: now() - 3 * 24 * 3600 * 1000 })); // queued offline, sent later
});

// ── Reading ─────────────────────────────────────────────────────────────────

test("only the owner can read or list their enrollments, whatever else they are", async () => {
  await seedProgram();
  await seed("users/u1/enrollments/en1", enrollment());
  await assertSucceeds(getDoc(eref(as("u1"))));
  await assertSucceeds(getDocs(collection(as("u1"), "users/u1/enrollments")));
  await assertFails(getDoc(eref(as("u2"), "u1")));
  await assertFails(getDoc(eref(as("t1", { therapist: true }), "u1")));
  await assertFails(getDoc(eref(as("a1", { admin: true }), "u1")));
  await assertFails(getDoc(eref(anon(), "u1")));
  await assertFails(getDocs(collection(as("u2"), "users/u1/enrollments")));
});

test("an active link does not let the therapist read the patient's enrollments", async () => {
  await seedProgram();
  await seed("users/u1/enrollments/en1", enrollment());
  await seed("therapistLinks/l1", { therapistUid: "t1", patientUid: "u1", status: "active", sharedCategories: ["adherence"], alertsOptIn: false });
  await assertFails(getDoc(eref(as("t1", { therapist: true }), "u1")));
});

// ── Changing status ─────────────────────────────────────────────────────────

const statusUpdate = (db, status, extra = {}) => updateDoc(eref(db), { status, updatedAt: now(), ...extra });

test("the owner can pause, resume, end and complete their own program", async () => {
  await seedProgram();
  await seed("users/u1/enrollments/en1", enrollment());
  const db = as("u1");
  await assertSucceeds(statusUpdate(db, "paused"));
  await assertSucceeds(statusUpdate(db, "active"));
  await assertSucceeds(statusUpdate(db, "ended"));
  await seed("users/u1/enrollments/en2", enrollment());
  await assertSucceeds(updateDoc(eref(db, "u1", "en2"), { status: "completed", updatedAt: now() }));
});

test("only the status and its time can change, never the schedule, program or start date", async () => {
  await seedProgram();
  await seed("users/u1/enrollments/en1", enrollment());
  const db = as("u1");
  await assertFails(statusUpdate(db, "paused", { weeks: weeks().slice(0, 1) }));
  await assertFails(statusUpdate(db, "paused", { programId: "p2" }));
  await assertFails(statusUpdate(db, "paused", { startDate: "2026-12-01" }));
  await assertFails(statusUpdate(db, "paused", { programVersion: 4 }));
  await assertFails(statusUpdate(db, "paused", { source: "therapist" }));
  await assertFails(statusUpdate(db, "paused", { assignedBy: "t1" }));
  await assertFails(updateDoc(eref(db), { weeks: weeks().slice(0, 1), updatedAt: now() }));
  await assertFails(updateDoc(eref(db), { startDate: "2026-12-01", updatedAt: now() }));
});

test("a finished run stays finished, and a status cannot be repeated or invented", async () => {
  await seed("users/u1/enrollments/ended", enrollment({ status: "ended" }));
  await seed("users/u1/enrollments/done", enrollment({ status: "completed" }));
  await seed("users/u1/enrollments/open", enrollment());
  const db = as("u1");
  await assertFails(updateDoc(eref(db, "u1", "ended"), { status: "active", updatedAt: now() }));
  await assertFails(updateDoc(eref(db, "u1", "done"), { status: "active", updatedAt: now() }));
  await assertFails(updateDoc(eref(db, "u1", "open"), { status: "active", updatedAt: now() })); // no change
  await assertFails(updateDoc(eref(db, "u1", "open"), { status: "weird", updatedAt: now() }));
  await assertFails(updateDoc(eref(db, "u1", "open"), { status: "paused", updatedAt: now() + 2 * 3600 * 1000 }));
});

test("a therapist's assignment cannot be paused, ended or completed from the app", async () => {
  await seed("users/u1/enrollments/assigned", enrollment({ source: "therapist", assignedBy: "t1", therapistNote: "Go gently" }));
  const db = as("u1");
  await assertSucceeds(getDoc(eref(db, "u1", "assigned")));
  await assertFails(updateDoc(eref(db, "u1", "assigned"), { status: "paused", updatedAt: now() }));
  await assertFails(updateDoc(eref(db, "u1", "assigned"), { status: "ended", updatedAt: now() }));
  await assertFails(updateDoc(eref(as("t1", { therapist: true }), "u1", "assigned"), { status: "ended", updatedAt: now() }));
});

test("someone else cannot change a person's enrollment", async () => {
  await seed("users/u1/enrollments/en1", enrollment());
  await assertFails(updateDoc(eref(as("u2"), "u1"), { status: "ended", updatedAt: now() }));
  await assertFails(updateDoc(eref(anon(), "u1"), { status: "ended", updatedAt: now() }));
});

test("enrollments are history: they cannot be deleted from the app", async () => {
  await seed("users/u1/enrollments/en1", enrollment({ status: "ended" }));
  await assertFails(deleteDoc(eref(as("u1"))));
  await seed("users/u1/enrollments/en2", enrollment());
  await assertFails(deleteDoc(eref(as("u1"), "u1", "en2")));
});
