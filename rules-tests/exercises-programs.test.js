// T052: rules for exercises, programs and access records (contracts/firestore-access-matrix.md;
// research R1, R2, R4; spec FR-030, FR-090-FR-092, FR-095; data-model.md Exercise.precautions,
// Exercise.version, Program.weeks). Includes the case moved from T009: a profile that says
// role "THERAPIST" without the claim cannot publish, and a claim holder can.
const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const { initializeTestEnvironment, assertSucceeds, assertFails } = require("@firebase/rules-unit-testing");
const {
  doc, getDoc, setDoc, updateDoc, deleteDoc, collection, query, where, getDocs,
} = require("firebase/firestore");

let env;
const root = path.join(__dirname, "..");

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo-exercises-programs",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
  });
});
test.after(async () => { await env?.cleanup(); });
test.beforeEach(async () => { await env.clearFirestore(); });

const THERAPIST = { therapist: true };
const as = (uid, claims) => env.authenticatedContext(uid, claims).firestore();
const anon = () => env.unauthenticatedContext().firestore();
const now = () => Date.now();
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

const program = (extra = {}) => {
  const t = now();
  return {
    authorUid: "t1", authorUsername: "physio_amy", title: "Knee basics", targetAudience: "Adults after knee surgery, cleared to exercise",
    bodyArea: "KNEE", durationWeeks: 2,
    weeks: [
      { days: [{ items: [{ exerciseId: "e1", exerciseVersion: 1, sets: 2, reps: 10, holdSeconds: 0, restSeconds: 30 }, { exerciseId: "e2", exerciseVersion: 1, sets: 1, reps: 8, holdSeconds: 5, restSeconds: 30 }] }], restDays: [6] },
      { days: [{ items: [{ exerciseId: "e1", exerciseVersion: 1, sets: 3, reps: 10, holdSeconds: 0, restSeconds: 30 }] }], restDays: [6] },
    ],
    progressionNote: "Add a set in week 2", visibility: "private", status: "draft", version: 1,
    hidden: false, likeCount: 0, commentCount: 0, createdAt: t, updatedAt: t, ...extra,
  };
};
const pref = (db, id = "p1") => doc(db, `programs/${id}`);

// ── Publishing needs the claim (FR-090; moved from T009) ────────────────────

test("a profile with role THERAPIST but no claim cannot create a public or published exercise", async () => {
  await assertSucceeds(setDoc(doc(as("t1"), "users/t1"), { uid: "t1", displayName: "Amy", role: "THERAPIST" }));
  const db = as("t1", { role: "THERAPIST" }); // a token field that is not the claim
  await assertFails(setDoc(eref(db), exercise({ visibility: "public" })));
  await assertFails(setDoc(eref(db), exercise({ status: "published" })));
  await assertFails(setDoc(eref(db), published()));
});

test("the same account with the therapist claim can create a public published exercise", async () => {
  await assertSucceeds(setDoc(eref(as("t1", THERAPIST)), published()));
});

test("an unverified account may keep private drafts only", async () => {
  await assertSucceeds(setDoc(eref(as("t1")), exercise()));
  await assertFails(updateDoc(eref(as("t1")), { visibility: "public", updatedAt: now() }));
  await assertFails(updateDoc(eref(as("t1")), { status: "published", updatedAt: now() }));
});

test("nobody can create an exercise in someone else's name or signed out", async () => {
  await assertFails(setDoc(eref(as("t2", THERAPIST)), exercise()));
  await assertFails(setDoc(eref(anon()), exercise()));
});

// ── Content validation ──────────────────────────────────────────────────────

test("a published exercise needs at least one precaution and a demo video", async () => {
  const db = as("t1", THERAPIST);
  await assertFails(setDoc(eref(db), published({ precautions: [] })));
  await assertFails(setDoc(eref(db), published({ demoVideoPath: null })));
  const noDemo = published(); delete noDemo.demoVideoPath;
  await assertFails(setDoc(eref(db), noDemo));
  // A draft may still be missing them.
  await assertSucceeds(setDoc(eref(db), exercise({ precautions: [], demoVideoPath: null })));
  await assertFails(updateDoc(eref(db), { status: "published", updatedAt: now() }));
});

test("a published live-feedback exercise needs an approved reference file of its own", async () => {
  const db = as("t1", THERAPIST);
  await assertFails(setDoc(eref(db), published({ feedbackMode: "live", referencePath: null })));
  await assertFails(setDoc(eref(db), published({ feedbackMode: "live", referencePath: "exerciseRefs/e2/v1.json" })));
  await assertSucceeds(setDoc(eref(db), published({ feedbackMode: "live", referencePath: "exerciseRefs/e1/v1.json" })));
});

test("media paths must be the author's own files for this exercise", async () => {
  const db = as("t1", THERAPIST);
  for (const extra of [
    { demoVideoPath: "exerciseMedia/t2/e1/demo.mp4" }, { demoVideoPath: "exerciseMedia/t1/e9/demo.mp4" },
    { demoVideoPath: "exerciseMedia/t1/e1/demo.exe" }, { demoVideoPath: "https://evil.example/x.mp4" },
    { thumbPath: "exerciseMedia/t2/e1/thumb.jpg" }, { thumbPath: "exerciseMedia/t1/e1/thumb.mp4" },
  ]) {
    await assertFails(setDoc(eref(db), exercise(extra)));
  }
});

test("field limits from data-model.md are enforced", async () => {
  const db = as("t1", THERAPIST);
  const bad = [
    { title: "" }, { title: "t".repeat(81) }, { difficulty: 0 }, { difficulty: 4 }, { difficulty: 1.5 },
    { instructions: Array(13).fill("step") }, { commonMistakes: Array(9).fill("m") }, { precautions: Array(11).fill("p") },
    { feedbackMode: "video" }, { visibility: "friends" }, { status: "live" }, { bodyArea: "TAIL" },
    { purpose: "p".repeat(501) }, { goal: "g".repeat(61) }, { changeNote: "c".repeat(201) }, { surprise: true },
  ];
  for (const extra of bad) await assertFails(setDoc(eref(db), exercise(extra)), JSON.stringify(extra).slice(0, 60));
  await assertSucceeds(setDoc(eref(db), exercise({ title: "t".repeat(80), difficulty: 3, instructions: Array(12).fill("s"), commonMistakes: Array(8).fill("m") })));
});

test("a new exercise starts at version 1 with server fields at their defaults", async () => {
  const db = as("t1", THERAPIST);
  for (const extra of [{ version: 2 }, { hidden: true }, { likeCount: 5 }, { commentCount: 1 }, { hiddenReason: "x" }, { createdAt: 1 }]) {
    await assertFails(setDoc(eref(db), exercise(extra)), JSON.stringify(extra));
  }
});

// ── Updates: immutable author, version only increases (FR-095) ──────────────

test("the author cannot be changed and counters, hidden and creation time are server-only", async () => {
  await seed("exercises/e1", exercise());
  const db = as("t1", THERAPIST);
  for (const change of [{ authorUid: "t2" }, { likeCount: 99 }, { commentCount: 3 }, { hidden: true }, { hiddenReason: "x" }, { createdAt: 5 }]) {
    await assertFails(updateDoc(eref(db), { ...change, updatedAt: now() }), JSON.stringify(change));
  }
});

test("only the author can edit or delete an exercise", async () => {
  await seed("exercises/e1", exercise());
  await assertFails(updateDoc(eref(as("t2", THERAPIST)), { title: "Mine now", updatedAt: now() }));
  await assertFails(deleteDoc(eref(as("t2", THERAPIST))));
  await assertFails(deleteDoc(eref(as("admin", { admin: true }))));
});

test("the version never goes down", async () => {
  await seed("exercises/e1", exercise({ version: 3 }));
  await assertFails(updateDoc(eref(as("t1", THERAPIST)), { version: 2, updatedAt: now() }));
  await assertSucceeds(updateDoc(eref(as("t1", THERAPIST)), { version: 4, updatedAt: now() }));
});

test("editing the content of a published exercise requires a higher version; drafts do not", async () => {
  await seed("exercises/e1", published({ version: 2 }));
  const db = as("t1", THERAPIST);
  await assertFails(updateDoc(eref(db), { instructions: ["Sit tall", "Stand up"], updatedAt: now() }));
  await assertSucceeds(updateDoc(eref(db), { instructions: ["Sit tall", "Stand up"], version: 3, changeNote: "Clearer first step", updatedAt: now() }));

  await seed("exercises/e2", exercise({ demoVideoPath: "exerciseMedia/t1/e2/demo.mp4", thumbPath: null, version: 1 }));
  await assertSucceeds(updateDoc(eref(db, "e2"), { title: "Renamed draft", updatedAt: now() }));
});

test("unpublishing and deleting work for the author; a deleted claim still allows delete", async () => {
  await seed("exercises/e1", published());
  await assertSucceeds(updateDoc(eref(as("t1", THERAPIST)), { status: "draft", visibility: "private", updatedAt: now() }));
  await seed("exercises/e2", published({ demoVideoPath: "exerciseMedia/t1/e2/demo.mp4", thumbPath: null }));
  await assertSucceeds(deleteDoc(eref(as("t1"), "e2"))); // claim removed (suspended): can still clean up
});

test("an edit must carry a fresh updatedAt", async () => {
  await seed("exercises/e1", exercise());
  await assertFails(updateDoc(eref(as("t1", THERAPIST)), { title: "New", updatedAt: 1 }));
});

// ── Reading ─────────────────────────────────────────────────────────────────

test("public published exercises are readable by any signed-in user, not signed-out", async () => {
  await seed("exercises/e1", published());
  await assertSucceeds(getDoc(eref(as("p1"))));
  await assertFails(getDoc(eref(anon())));
});

test("a private exercise is unreadable without an access record (access matrix denial case)", async () => {
  await seed("exercises/e1", exercise({ status: "published" }));
  await assertFails(getDoc(eref(as("p1"))));
  await assertFails(getDoc(eref(as("t2", THERAPIST))));
  await seed("exerciseAccess/e1_p1", { exerciseId: "e1", patientUid: "p1", therapistUid: "t1", createdAt: now() });
  await assertSucceeds(getDoc(eref(as("p1"))));
  await assertFails(getDoc(eref(as("p2"))), "the record names p1 only");
});

test("drafts and hidden exercises are readable only by their author (or an access holder)", async () => {
  await seed("exercises/e1", published({ status: "draft" }));
  await seed("exercises/e2", published({ hidden: true, hiddenReason: "suspension", demoVideoPath: "exerciseMedia/t1/e2/demo.mp4", thumbPath: null }));
  for (const id of ["e1", "e2"]) {
    await assertFails(getDoc(eref(as("p1"), id)));
    await assertSucceeds(getDoc(eref(as("t1"), id)));
  }
  await seed("exerciseAccess/e2_p1", { exerciseId: "e2", patientUid: "p1", therapistUid: "t1", createdAt: now() });
  await assertSucceeds(getDoc(eref(as("p1"), "e2")), "assigned patients keep their snapshot after a suspension");
});

test("library and My Content queries work; an unfiltered list is refused", async () => {
  await seed("exercises/e1", published());
  await seed("exercises/e2", exercise({ demoVideoPath: "exerciseMedia/t1/e2/demo.mp4", thumbPath: null }));
  const lib = query(collection(as("p1"), "exercises"), where("visibility", "==", "public"), where("status", "==", "published"), where("hidden", "==", false));
  assert.equal((await assertSucceeds(getDocs(lib))).size, 1);
  const mine = query(collection(as("t1"), "exercises"), where("authorUid", "==", "t1"));
  assert.equal((await assertSucceeds(getDocs(mine))).size, 2);
  await assertFails(getDocs(collection(as("p1"), "exercises")));
  await assertFails(getDocs(query(collection(as("p1"), "exercises"), where("visibility", "==", "public"))));
});

// ── Programs (FR-030, FR-092, FR-094) ───────────────────────────────────────

test("only a verified therapist can create a program, in their own name, even a private draft", async () => {
  await assertFails(setDoc(pref(as("t1")), program()));
  await assertFails(setDoc(pref(as("t1", { role: "THERAPIST" })), program()));
  await assertFails(setDoc(pref(as("t2", THERAPIST)), program()));
  await assertSucceeds(setDoc(pref(as("t1", THERAPIST)), program()));
  await assertFails(setDoc(pref(as("p1")), program({ authorUid: "p1", visibility: "public", status: "published" })), "patients cannot create public programs");
});

test("program limits: duration 1-26 weeks, weeks no more than the duration, audience <= 200", async () => {
  const db = as("t1", THERAPIST);
  const week = program().weeks[0];
  const bad = [
    { durationWeeks: 0 }, { durationWeeks: 27 }, { durationWeeks: 1 }, { weeks: Array(27).fill(week), durationWeeks: 26 },
    { targetAudience: "a".repeat(201) }, { title: "" }, { title: "t".repeat(81) }, { weeks: "every day" },
    { visibility: "everyone" }, { status: "done" }, { version: 2 }, { hidden: true }, { likeCount: 1 }, { extra: 1 },
    { progressionNote: "n".repeat(501) },
  ];
  for (const extra of bad) await assertFails(setDoc(pref(db), program(extra)), JSON.stringify(extra).slice(0, 60));
  await assertSucceeds(setDoc(pref(db), program({ weeks: Array(26).fill(week), durationWeeks: 26, targetAudience: "a".repeat(200) })));
});

test("a published program needs at least one week", async () => {
  await assertFails(setDoc(pref(as("t1", THERAPIST)), program({ weeks: [], status: "published" })));
});

test("program updates: author only, claim needed, author and counters fixed, version only increases", async () => {
  await seed("programs/p1", program({ status: "published", version: 2 }));
  await assertFails(updateDoc(pref(as("t1")), { title: "No claim", version: 3, updatedAt: now() }));
  await assertFails(updateDoc(pref(as("t2", THERAPIST)), { title: "Not mine", version: 3, updatedAt: now() }));
  await assertFails(updateDoc(pref(as("t1", THERAPIST)), { authorUid: "t2", updatedAt: now() }));
  await assertFails(updateDoc(pref(as("t1", THERAPIST)), { likeCount: 50, updatedAt: now() }));
  await assertFails(updateDoc(pref(as("t1", THERAPIST)), { version: 1, updatedAt: now() }));
  await assertFails(updateDoc(pref(as("t1", THERAPIST)), { progressionNote: "Faster", updatedAt: now() }), "published edit without a new version");
  await assertSucceeds(updateDoc(pref(as("t1", THERAPIST)), { progressionNote: "Faster", version: 3, changeNote: "Quicker progression", updatedAt: now() }));
});

test("public programs are readable by signed-in users; private ones only by the author and assigned patients", async () => {
  await seed("programs/p1", program({ visibility: "public", status: "published" }));
  await seed("programs/p2", program({ status: "published" }));
  await assertSucceeds(getDoc(pref(as("u9"))));
  await assertFails(getDoc(pref(as("u9"), "p2")));
  await assertSucceeds(getDoc(pref(as("t1"), "p2")));
  await seed("programAccess/p2_u9", { programId: "p2", patientUid: "u9", therapistUid: "t1", createdAt: now() });
  await assertSucceeds(getDoc(pref(as("u9"), "p2")));
  const lib = query(collection(as("u9"), "programs"), where("visibility", "==", "public"), where("status", "==", "published"), where("hidden", "==", false));
  assert.equal((await assertSucceeds(getDocs(lib))).size, 1);
});

test("the author may delete a program; others may not", async () => {
  await seed("programs/p1", program());
  await assertFails(deleteDoc(pref(as("t2", THERAPIST))));
  await assertSucceeds(deleteDoc(pref(as("t1"))));
});

// ── Access records (research R4) ────────────────────────────────────────────

for (const [coll, idField] of [["exerciseAccess", "exerciseId"], ["programAccess", "programId"]]) {
  test(`${coll} is readable by the patient and therapist it names and written only by functions`, async () => {
    const rec = { [idField]: "x1", patientUid: "p1", therapistUid: "t1", createdAt: now() };
    await seed(`${coll}/x1_p1`, rec);
    await assertSucceeds(getDoc(doc(as("p1"), `${coll}/x1_p1`)));
    await assertSucceeds(getDoc(doc(as("t1", THERAPIST), `${coll}/x1_p1`)));
    await assertFails(getDoc(doc(as("p2"), `${coll}/x1_p1`)));
    await assertFails(getDoc(doc(anon(), `${coll}/x1_p1`)));
    await assertFails(setDoc(doc(as("p1"), `${coll}/x1_p1`), rec), "a patient cannot grant themselves access");
    await assertFails(setDoc(doc(as("t1", THERAPIST), `${coll}/x2_p1`), { ...rec, [idField]: "x2" }), "a therapist cannot write it directly");
    await assertFails(deleteDoc(doc(as("p1"), `${coll}/x1_p1`)));
    await assertFails(getDocs(collection(as("p1"), coll)), "no listing everyone's records");
  });
}

// Regression (found in the 2026-12-08 emulator end-to-end run): the app reads a new id before
// creating it; that read must not be refused, and must not reveal existing private items.
test("a signed-in author can look up a new id before creating it; missing ids reveal nothing else", async () => {
  await assertSucceeds(getDoc(eref(as("t1", THERAPIST), "brandNew")));
  await assertSucceeds(getDoc(pref(as("t1", THERAPIST), "brandNewProgram")));
  await assertFails(getDoc(eref(anon(), "brandNew")));
  await seed("exercises/e1", exercise());
  await assertFails(getDoc(eref(as("p1"), "e1")), "an existing private draft stays unreadable");
});
