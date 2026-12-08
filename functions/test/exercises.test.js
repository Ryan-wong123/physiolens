// T053: exerciseDerivedFields and the like and comment counters on exercises and programs
// (contracts/cloud-functions.md; data-model.md Exercise.version, Exercise.hidden).
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

const idx = h.loadIndex();

const exercise = (extra = {}) => ({
  authorUid: "t1", authorUsername: "physio_amy", title: "Sit to stand", bodyArea: "KNEE", goal: "strength",
  difficulty: 1, purpose: "Leg strength", instructions: ["Sit", "Stand"], commonMistakes: [], precautions: ["Stop if pain"],
  demoVideoPath: "exerciseMedia/t1/e1/demo.mp4", feedbackMode: "timer", version: 1, visibility: "private", status: "draft",
  hidden: false, likeCount: 0, commentCount: 0, createdAt: 1000, updatedAt: 1000, ...extra,
});
const verified = { "therapistVerification/t1": { status: "verified" } };
const derive = (c, before, after, id = "e1") =>
  idx.exerciseDerivedFields(h.change(c.db, `exercises/${id}`, before, after, { exerciseId: id }));
const setup = (after, extraDocs = verified, files = {}) => h.reset({ docs: { ...extraDocs, ...(after ? { "exercises/e1": after } : {}) }, files });

// ── exerciseDerivedFields ───────────────────────────────────────────────────

test("a complete new exercise needs no changes, so the function writes nothing", async () => {
  const c = setup(exercise());
  await derive(c, undefined, exercise());
  assert.deepEqual(c.db.writesTo("exercises/e1"), []);
});

test("defaults: hidden false, counters 0, version 1", async () => {
  const raw = exercise();
  delete raw.hidden; delete raw.likeCount; delete raw.commentCount; delete raw.version;
  const c = setup(raw);
  await derive(c, undefined, raw);
  const doc = c.db.data("exercises/e1");
  assert.equal(doc.hidden, false);
  assert.equal(doc.likeCount, 0);
  assert.equal(doc.commentCount, 0);
  assert.equal(doc.version, 1);
});

test("the author and creation time cannot change after creation", async () => {
  const before = exercise();
  const after = exercise({ authorUid: "thief", createdAt: 5, title: "Changed" });
  const c = setup(after);
  await derive(c, before, after);
  const doc = c.db.data("exercises/e1");
  assert.equal(doc.authorUid, "t1");
  assert.equal(doc.createdAt, 1000);
  assert.equal(doc.title, "Changed");
});

test("the version never goes down", async () => {
  const before = exercise({ version: 4 });
  const after = exercise({ version: 2 });
  const c = setup(after);
  await derive(c, before, after);
  assert.equal(c.db.data("exercises/e1").version, 4);
});

test("editing a published exercise without a version bump gets one (FR-095)", async () => {
  const before = exercise({ status: "published", version: 3 });
  const after = exercise({ status: "published", version: 3, instructions: ["Sit tall", "Stand"] });
  const c = setup(after);
  await derive(c, before, after);
  assert.equal(c.db.data("exercises/e1").version, 4);
});

test("a published edit that already bumped the version is left alone", async () => {
  const before = exercise({ status: "published", version: 3 });
  const after = exercise({ status: "published", version: 4, precautions: ["Stop if pain", "Keep a chair behind you"], changeNote: "Added a precaution" });
  const c = setup(after);
  await derive(c, before, after);
  assert.deepEqual(c.db.writesTo("exercises/e1"), []);
});

test("draft edits and non-content changes (status, visibility, counters) do not bump the version", async () => {
  for (const [before, after] of [
    [exercise({ version: 2 }), exercise({ version: 2, title: "New title" })],
    [exercise({ status: "published", version: 2 }), exercise({ status: "draft", version: 2 })],
    [exercise({ status: "published", version: 2 }), exercise({ status: "published", version: 2, likeCount: 9, updatedAt: 2000 })],
  ]) {
    const c = setup(after);
    await derive(c, before, after);
    assert.equal(c.db.data("exercises/e1").version, 2);
  }
});

test("public published content of an author who is not verified is hidden (token issued before a suspension)", async () => {
  for (const [status, reason] of [["suspended", "suspension"], ["rejected", "unverified"], [null, "unverified"]]) {
    const after = exercise({ visibility: "public", status: "published" });
    const c = setup(after, status ? { "therapistVerification/t1": { status } } : {});
    await derive(c, undefined, after);
    const doc = c.db.data("exercises/e1");
    assert.equal(doc.hidden, true, String(status));
    assert.equal(doc.hiddenReason, reason);
  }
});

test("a verified author's public content and anyone's private content stay visible", async () => {
  for (const [after, docs] of [
    [exercise({ visibility: "public", status: "published" }), verified],
    [exercise({ visibility: "private", status: "published" }), {}],
    [exercise({ visibility: "public", status: "draft" }), {}],
  ]) {
    const c = setup(after, docs);
    await derive(c, undefined, after);
    assert.equal(c.db.data("exercises/e1").hidden, false);
  }
});

test("deleting an exercise removes its likes, comments, demo media and reference files", async () => {
  const before = exercise();
  const c = h.reset({
    docs: {
      "exercises/e1/likes/u1": { liked: true }, "exercises/e1/comments/c1": { text: "hi" },
      "exercises/e2/likes/u1": { liked: true },
    },
    files: {
      "exerciseMedia/t1/e1/demo.mp4": { metadata: {} }, "exerciseRefs/e1/v1.json": { metadata: {} },
      "exerciseMedia/t1/e2/demo.mp4": { metadata: {} },
    },
  });
  await derive(c, before, undefined);
  assert.deepEqual(c.db.paths("exercises/"), ["exercises/e2/likes/u1"]);
  assert.deepEqual([...c.bucket.files.keys()], ["exerciseMedia/t1/e2/demo.mp4"]);
});

test("the function never logs exercise text", async () => {
  const after = exercise({ visibility: "public", status: "published", title: "Secret title" });
  const c = setup(after, {});
  await derive(c, undefined, after);
  assert.ok(!JSON.stringify(c.logger.entries).includes("Secret title"));
});

// ── Like and comment counters ───────────────────────────────────────────────

const counterEvent = (c, kind, parent, child, before, after) =>
  h.change(c.db, `${kind}/p1/${parent}/${child}`, before, after, { exerciseId: "p1", programId: "p1", likerUid: child, commentId: child });

for (const [kind, likeFn, commentFn] of [
  ["exercises", "exerciseLikeCount", "exerciseCommentCount"],
  ["programs", "programLikeCount", "programCommentCount"],
]) {
  test(`${likeFn} recounts likes exactly (replayed events cannot drift)`, async () => {
    const c = h.reset({ docs: { [`${kind}/p1`]: { likeCount: 7 }, [`${kind}/p1/likes/u1`]: { liked: true }, [`${kind}/p1/likes/u2`]: { liked: true } } });
    await idx[likeFn](counterEvent(c, kind, "likes", "u2", undefined, { liked: true }));
    assert.equal(c.db.data(`${kind}/p1`).likeCount, 2);
    await idx[likeFn](counterEvent(c, kind, "likes", "u2", undefined, { liked: true }));
    assert.equal(c.db.data(`${kind}/p1`).likeCount, 2);
  });

  test(`${likeFn} ignores rewrites and a deleted parent`, async () => {
    const c = h.reset({ docs: { [`${kind}/p1`]: { likeCount: 1 } } });
    await idx[likeFn](counterEvent(c, kind, "likes", "u1", { liked: true }, { liked: true }));
    assert.deepEqual(c.db.writesTo(`${kind}/p1`), []);
    const gone = h.reset();
    await idx[likeFn](counterEvent(gone, kind, "likes", "u1", { liked: true }, undefined));
    assert.deepEqual(gone.db.log, []);
  });

  test(`${commentFn} counts visible comments only`, async () => {
    const c = h.reset({
      docs: {
        [`${kind}/p1`]: { commentCount: 0 },
        [`${kind}/p1/comments/a`]: { text: "x" }, [`${kind}/p1/comments/b`]: { text: "y", hidden: false },
        [`${kind}/p1/comments/c`]: { text: "z", hidden: true },
      },
    });
    await idx[commentFn](counterEvent(c, kind, "comments", "b", undefined, { text: "y" }));
    assert.equal(c.db.data(`${kind}/p1`).commentCount, 2);
  });

  test(`${commentFn} also recounts when a comment is hidden or shown`, async () => {
    const c = h.reset({ docs: { [`${kind}/p1`]: { commentCount: 1 }, [`${kind}/p1/comments/a`]: { text: "x", hidden: true } } });
    await idx[commentFn](counterEvent(c, kind, "comments", "a", { text: "x" }, { text: "x", hidden: true }));
    assert.equal(c.db.data(`${kind}/p1`).commentCount, 0);
  });
}

// ── programDerivedFields (schedule checks rules cannot do; access matrix "programs") ──

const item = (extra = {}) => ({ exerciseId: "e1", exerciseVersion: 1, sets: 2, reps: 10, holdSeconds: 0, restSeconds: 30, ...extra });
const program = (extra = {}) => ({
  authorUid: "t1", title: "Knee basics", targetAudience: "After knee surgery", bodyArea: "KNEE", durationWeeks: 2,
  weeks: [{ days: [{ items: [item(), item({ exerciseId: "e2" })] }], restDays: [6] }],
  progressionNote: "", visibility: "private", status: "draft", version: 1, hidden: false, likeCount: 0, commentCount: 0,
  createdAt: 1000, updatedAt: 1000, ...extra,
});
const progDocs = (p, extra = {}) => ({ ...verified, "exercises/e1": { title: "A" }, "exercises/e2": { title: "B" }, "programs/p1": p, ...extra });
const deriveProgram = (c, before, after) =>
  idx.programDerivedFields(h.change(c.db, "programs/p1", before, after, { programId: "p1" }));

test("a valid program needs no changes", async () => {
  const c = h.reset({ docs: progDocs(program()) });
  await deriveProgram(c, undefined, program());
  assert.deepEqual(c.db.writesTo("programs/p1"), []);
});

test("a program that breaks the item limits or names a missing exercise is hidden until fixed", async () => {
  const bad = [
    { weeks: [{ days: [{ items: [item({ sets: 11 })] }] }] },
    { weeks: [{ days: [{ items: [item({ reps: 0 })] }] }] },
    { weeks: [{ days: [{ items: [item({ reps: 51 })] }] }] },
    { weeks: [{ days: [{ items: [item({ holdSeconds: 121 })] }] }] },
    { weeks: [{ days: [{ items: [item({ restSeconds: -1 })] }] }] },
    { weeks: [{ days: [{ items: [item({ exerciseVersion: 0 })] }] }] },
    { weeks: [{ days: [{ items: [item({ exerciseId: "" })] }] }] },
    { weeks: [{ days: [{ items: [item({ exerciseId: "nope" })] }] }] },
    { weeks: [{ days: [{ items: Array(201).fill(item()) }] }] },
    { weeks: [{ days: Array(8).fill({ items: [item()] }) }] },
    { weeks: [{ days: [{ items: [item()] }], restDays: [7] }] },
  ];
  for (const extra of bad) {
    const p = program(extra);
    const c = h.reset({ docs: progDocs(p) });
    await deriveProgram(c, undefined, p);
    const doc = c.db.data("programs/p1");
    assert.equal(doc.hidden, true, JSON.stringify(extra).slice(0, 80));
    assert.equal(doc.hiddenReason, "invalid");
  }
  // 200 items is the limit, not over it.
  const ok = program({ weeks: [{ days: [{ items: Array(200).fill(item()) }] }] });
  const c = h.reset({ docs: progDocs(ok) });
  await deriveProgram(c, undefined, ok);
  assert.equal(c.db.data("programs/p1").hidden, false);
});

test("fixing an invalid program shows it again; other hide reasons are kept", async () => {
  const fixed = program({ hidden: true, hiddenReason: "invalid" });
  const c = h.reset({ docs: progDocs(fixed) });
  await deriveProgram(c, program({ hidden: true, hiddenReason: "invalid", title: "Old" }), fixed);
  assert.equal(c.db.data("programs/p1").hidden, false);
  assert.equal(c.db.data("programs/p1").hiddenReason, undefined);

  const suspended = program({ hidden: true, hiddenReason: "suspension" });
  const c2 = h.reset({ docs: progDocs(suspended) });
  await deriveProgram(c2, suspended, suspended);
  assert.equal(c2.db.data("programs/p1").hidden, true);
});

test("a published program edit without a version bump gets one; the author is fixed", async () => {
  const before = program({ status: "published", version: 2 });
  const after = program({ status: "published", version: 2, authorUid: "t9", progressionNote: "Faster" });
  const c = h.reset({ docs: progDocs(after) });
  await deriveProgram(c, before, after);
  const doc = c.db.data("programs/p1");
  assert.equal(doc.version, 3);
  assert.equal(doc.authorUid, "t1");
});

test("deleting a program removes its likes and comments", async () => {
  const c = h.reset({ docs: { "programs/p1/likes/u1": { liked: true }, "programs/p1/comments/a": { text: "x" } } });
  await deriveProgram(c, program(), undefined);
  assert.deepEqual(c.db.paths("programs/"), []);
});
