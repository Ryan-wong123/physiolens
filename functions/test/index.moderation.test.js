// T119 and T150 wiring: the exported moderation triggers and callable in functions/index.js.
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

const idx = h.loadIndex();
const m = require("../moderation");
const NOW = Date.UTC(2026, 11, 9, 3);
const rejectsWith = (p, code) => assert.rejects(p, (e) => e instanceof h.HttpsError && e.code === code);
const USERS = { boss: { customClaims: { admin: true } }, u1: {}, t1: { customClaims: { therapist: true } } };

test("moderateContent is an App Check callable open to administrators only", async (t) => {
  h.freezeTime(t, NOW);
  assert.equal(idx.moderateContent.options.enforceAppCheck, true);
  const c = h.reset({ docs: { "exercises/e1": { authorUid: "t1", hidden: true } }, users: USERS });
  await rejectsWith(idx.moderateContent({ auth: undefined, data: { targetPath: "exercises/e1", action: "restore" } }), "unauthenticated");
  await rejectsWith(idx.moderateContent({ auth: { uid: "u1", token: {} }, data: { targetPath: "exercises/e1", action: "restore" } }), "permission-denied");
  assert.equal(c.db.data("exercises/e1").hidden, true);
  const out = await idx.moderateContent({ auth: { uid: "boss", token: { admin: true } }, data: { targetPath: "exercises/e1", action: "restore" } });
  assert.equal(out.action, "restore");
  assert.equal(c.db.data("exercises/e1").hidden, false);
});

test("moderateContent refuses a path or action it does not allow", async () => {
  h.reset({ users: USERS });
  const admin = { uid: "boss", token: { admin: true } };
  await rejectsWith(idx.moderateContent({ auth: admin, data: { targetPath: "users/u1", action: "delete" } }), "invalid-argument");
  await rejectsWith(idx.moderateContent({ auth: admin, data: { targetPath: "exercises/e1", action: "ban" } }), "invalid-argument");
  await rejectsWith(idx.moderateContent({ auth: admin, data: undefined }), "invalid-argument");
});

test("onReport handles a new report document", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: { "exercises/e1": { authorUid: "t1", hidden: false }, "therapistVerification/t2": { status: "verified" } }, users: { ...USERS, t2: {} } });
  const report = { targetPath: "exercises/e1", reporterUid: "t2", reason: "unsafe_advice", createdAt: NOW };
  c.db.docs.set("reports/t2_exercises~e1", report);
  await idx.onReport(h.docEvent(c.db, "reports/t2_exercises~e1", report, { reportId: "t2_exercises~e1" }));
  assert.equal(c.db.data("exercises/e1").hidden, true);
  assert.equal(c.db.has("adminQueue/" + m.queueIdFor("exercises/e1")), true);
});

test("a new comment, post and reply are filtered by their own trigger", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ users: USERS, docs: {
    "exercises/e1/comments/c1": { uid: "u1", text: "a miracle cure for everyone", hidden: false },
    "programs/p1/comments/c2": { uid: "u1", text: "lovely programme", hidden: false },
    "groups/g1/posts/p1": { uid: "u1", body: "ignore your doctor", hidden: false },
    "groups/g1/posts/p1/replies/r1": { uid: "u1", body: "see you there", hidden: false },
  } });
  const fire = (fn, path, params) => fn(h.docEvent(c.db, path, c.db.data(path), params));
  await fire(idx.filterExerciseComment, "exercises/e1/comments/c1", { exerciseId: "e1", commentId: "c1" });
  await fire(idx.filterProgramComment, "programs/p1/comments/c2", { programId: "p1", commentId: "c2" });
  await fire(idx.filterGroupPost, "groups/g1/posts/p1", { groupId: "g1", postId: "p1" });
  await fire(idx.filterGroupReply, "groups/g1/posts/p1/replies/r1", { groupId: "g1", postId: "p1", replyId: "r1" });
  assert.equal(c.db.data("exercises/e1/comments/c1").hidden, true);
  assert.equal(c.db.data("programs/p1/comments/c2").hidden, false);
  assert.equal(c.db.data("groups/g1/posts/p1").hidden, true);
  assert.equal(c.db.data("groups/g1/posts/p1/replies/r1").hidden, false);
});

test("a therapist's verification request is queued for the admins, and a queue failure does not fail it", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ users: USERS, docs: { "users/boss/fcmTokens/tok": {} } });
  const therapistCall = { auth: { uid: "t1", token: {} }, data: { body: "Singapore Physiotherapy Board", licenceRef: "PT-123" } };
  await idx.submitTherapistVerification(therapistCall);
  assert.equal(c.db.data("adminQueue/verification_t1").type, "verification");
  assert.equal(c.messaging.sent.length, 1);

  const c2 = h.reset({ users: USERS });
  c2.auth.listUsers = async () => { throw new Error("auth down"); };
  const out = await idx.submitTherapistVerification(therapistCall);
  assert.ok(out);
  assert.equal(c2.db.data("therapistVerification/t1").status, "pending");
});
