// deleteUserData: Auth onDelete cleanup.
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");
const { userStoragePrefixes } = require("../account");

const idx = h.loadIndex();
const UID = "u1";

const seed = () => ({
  // profile and everything under it
  "users/u1": { displayName: "Ann" },
  "users/u1/points/current": { totalPoints: 5 },
  "users/u1/fcmTokens/tok": { at: 1 },
  "users/u10": { displayName: "Someone with a similar id" },
  "leaderboardStats/u1": { uid: "u1" },
  "leaderboardStats/u2": { uid: "u2" },
  "pushRate/u1": { hour: 1, sent: 2 },
  "pushRate/u2": { hour: 1, sent: 2 },
  "usernames/ann": { uid: "u1" },
  "usernames/bob": { uid: "u2" },
  // their dances, with likes and comments
  "danceLibrary/mine": { educatorUid: "u1", title: "Mine" },
  "danceLibrary/mine/likes/u2": { uid: "u2" },
  "danceLibrary/mine/comments/c1": { uid: "u2" },
  "danceLibrary/theirs": { educatorUid: "u2", title: "Theirs" },
  "danceLibrary/theirs/likes/u1": { uid: "u1" },
  "danceLibrary/theirs/likes/u2": { uid: "u2" },
  "danceLibrary/theirs/comments/c1": { uid: "u1" },
  "danceLibrary/theirs/comments/c2": { uid: "u2" },
  // groups: owns gOwn, member of gMem
  "groups/gOwn": { name: "Mine" },
  "groups/gOwn/members/u1": { uid: "u1", role: "owner" },
  "groups/gOwn/members/u2": { uid: "u2", role: "member" },
  "groups/gMem": { name: "Theirs" },
  "groups/gMem/members/u1": { uid: "u1", role: "member" },
  "groups/gMem/members/u2": { uid: "u2", role: "owner" },
  "groups/gMem/posts/p1": { uid: "u1" },
  "groups/gMem/posts/p1/replies/r1": { uid: "u2" },
  "groups/gMem/posts/p2": { uid: "u2" },
  "groups/gMem/posts/p2/replies/r2": { uid: "u1" },
  "groups/gMem/posts/p2/replies/r3": { uid: "u2" },
  // invitations
  "groupInvitations/in1": { inviteeUid: "u1", inviterUid: "u2" },
  "groupInvitations/out1": { inviteeUid: "u2", inviterUid: "u1" },
  "groupInvitations/other": { inviteeUid: "u2", inviterUid: "u3" },
  // PhysioLens data under the profile (T133): goes with users/u1
  "users/u1/consents/safety": { version: 1, acknowledgedAt: 1 },
  "users/u1/recovery/context": { bodyAreas: ["KNEE"], conditionLabel: "ACL" },
  "users/u1/exerciseSessions/s1": { exerciseId: "eTheirs", repsTotal: 10 },
  "users/u1/painLogs/p1": { level: 4 },
  "users/u1/enrollments/en1": { programId: "pTheirs", source: "therapist", assignedBy: "u2", status: "active" },
  "users/u1/consistency/current": { streak: 2 },
  // u1 as a therapist: authored content (with others' likes and comments), invites, verification
  "exercises/eMine": { authorUid: "u1", title: "Mine" },
  "exercises/eMine/likes/u2": { uid: "u2" },
  "exercises/eMine/comments/c1": { uid: "u2", text: "Thanks" },
  "exercises/eTheirs": { authorUid: "u2", title: "Theirs" },
  "exercises/eTheirs/likes/u1": { uid: "u1" },
  "exercises/eTheirs/likes/u2": { uid: "u2" },
  "exercises/eTheirs/comments/c1": { uid: "u1", text: "Mine" },
  "exercises/eTheirs/comments/c2": { uid: "u2", text: "Theirs" },
  "programs/pMine": { authorUid: "u1", title: "Mine" },
  "programs/pMine/comments/c1": { uid: "u2", text: "Hi" },
  "programs/pTheirs": { authorUid: "u2", title: "Theirs" },
  "programs/pTheirs/likes/u1": { uid: "u1" },
  "therapistInvites/CODEMINE": { therapistUid: "u1", usedBy: null },
  "therapistInvites/CODETHEM": { therapistUid: "u2", usedBy: null },
  "therapistVerification/u1": { status: "verified", body: "Council", licenceRef: "PT-1" },
  "therapistVerification/u2": { status: "verified", body: "Council", licenceRef: "PT-2" },
  "adminQueue/verification_u1": { type: "verification", subjectUid: "u1", status: "open" },
  "adminQueue/verification_u2": { type: "verification", subjectUid: "u2", status: "open" },
  // links and summaries in both roles (u1 is the therapist of u3 and the patient of u2)
  "therapistLinks/u1_u3": { therapistUid: "u1", patientUid: "u3", status: "active" },
  "therapistLinks/u2_u1": { therapistUid: "u2", patientUid: "u1", status: "active" },
  "therapistLinks/u2_u3": { therapistUid: "u2", patientUid: "u3", status: "active" },
  "patientSummaries/u1_u3": { therapistUid: "u1", patientUid: "u3" },
  "patientSummaries/u2_u1": { therapistUid: "u2", patientUid: "u1" },
  "patientSummaries/u2_u3": { therapistUid: "u2", patientUid: "u3" },
  "users/u3/enrollments/en9": { programId: "pMine", source: "therapist", assignedBy: "u1", status: "active" }, // the patient keeps the snapshot
  // access records in both roles
  "programAccess/pMine_u3": { programId: "pMine", patientUid: "u3", therapistUid: "u1" },
  "exerciseAccess/eMine_u3": { exerciseId: "eMine", patientUid: "u3", therapistUid: "u1" },
  "programAccess/pTheirs_u1": { programId: "pTheirs", patientUid: "u1", therapistUid: "u2" },
  "exerciseAccess/eTheirs_u1": { exerciseId: "eTheirs", patientUid: "u1", therapistUid: "u2" },
  "exerciseAccess/eTheirs_u3": { exerciseId: "eTheirs", patientUid: "u3", therapistUid: "u2" },
  // reports filed by u1, and the pain-alert rate counter
  "reports/u1_groups~gMem~posts~p2": { reporterUid: "u1", targetPath: "groups/gMem/posts/p2", reason: "spam" },
  "reports/u2_exercises~eMine": { reporterUid: "u2", targetPath: "exercises/eMine", reason: "spam" },
  "painAlertCounts/u1_2026-12-09": { count: 1, patientUid: "u1" },
  "painAlertCounts/u3_2026-12-09": { count: 1, patientUid: "u3" },
  // AI copilot usage counts (spec 002 FR-038)
  "copilotUsage/u1_20261209": { uid: "u1", day: "2026-12-09", count: 2 },
  "copilotUsage/u1_20261208": { uid: "u1", day: "2026-12-08", count: 1 },
  "copilotUsage/u10_20261209": { uid: "u10", day: "2026-12-09", count: 1 },
});
const files = () => ({
  "danceVideos/u1/a.mp4": {}, "danceThumbnails/u1/a.jpg": {}, "danceTemplates/u1/a.json": {},
  "groupVideos/u1/a.mp4": {}, "groupThumbnails/u1/a.jpg": {}, "profilePhotos/u1/me.jpg": {},
  "exerciseMedia/u1/eMine/demo.mp4": {}, "exerciseRefs/eMine/v1.json": {}, "verification/u1/licence.pdf": {},
  "danceVideos/u10/a.mp4": {}, "profilePhotos/u2/you.jpg": {},
  "exerciseMedia/u2/eTheirs/demo.mp4": {}, "exerciseRefs/eTheirs/v1.json": {}, "verification/u10/licence.pdf": {},
});
const KEPT_FILES = [
  "danceVideos/u10/a.mp4", "exerciseMedia/u2/eTheirs/demo.mp4", "exerciseRefs/eTheirs/v1.json",
  "profilePhotos/u2/you.jpg", "verification/u10/licence.pdf",
];

test("deleteUserData removes the user's data everywhere and leaves other users' data alone", async () => {
  const c = h.reset({ docs: seed(), files: files() });
  await idx.deleteUserData({ uid: UID });

  assert.deepEqual(c.db.paths("users/u1"), ["users/u10"]); // profile + subcollections, not u10
  assert.equal(c.db.has("leaderboardStats/u1"), false);
  assert.equal(c.db.has("pushRate/u1"), false);
  assert.equal(c.db.has("usernames/ann"), false);
  assert.deepEqual(c.db.paths("danceLibrary/mine"), []);
  assert.deepEqual(c.db.paths("danceLibrary/theirs"), ["danceLibrary/theirs", "danceLibrary/theirs/comments/c2", "danceLibrary/theirs/likes/u2"]);
  assert.equal(c.db.has("groups/gOwn"), false); // owned group deleted (groupCleanup handles the rest)
  assert.equal(c.db.has("groups/gMem/members/u1"), false);
  assert.ok(c.db.has("groups/gMem/members/u2"));
  assert.ok(c.db.has("groups/gMem")); // not owned: group stays
  assert.deepEqual(c.db.paths("groups/gMem/posts/"), ["groups/gMem/posts/p2", "groups/gMem/posts/p2/replies/r3"]);
  assert.deepEqual(c.db.paths("groupInvitations/"), ["groupInvitations/other"]);

  for (const other of ["leaderboardStats/u2", "pushRate/u2", "usernames/bob", "groups/gOwn/members/u2"]) assert.ok(c.db.has(other), other);
});

test("deleteUserData removes every PhysioLens data type of the user (SC-008) and nobody else's", async () => {
  const c = h.reset({ docs: seed(), files: files() });
  await idx.deleteUserData({ uid: UID });

  // Health and session data lives under the profile and goes with it.
  for (const p of ["consents/safety", "recovery/context", "exerciseSessions/s1", "painLogs/p1", "enrollments/en1", "consistency/current"]) {
    assert.equal(c.db.has(`users/u1/${p}`), false, p);
  }
  // Authored content, with every like and comment on it; their likes and comments elsewhere.
  assert.deepEqual(c.db.paths("exercises/"), ["exercises/eTheirs", "exercises/eTheirs/comments/c2", "exercises/eTheirs/likes/u2"]);
  assert.deepEqual(c.db.paths("programs/"), ["programs/pTheirs"]);
  // Invites, verification record and its admin queue item.
  assert.deepEqual(c.db.paths("therapistInvites/"), ["therapistInvites/CODETHEM"]);
  assert.deepEqual(c.db.paths("therapistVerification/"), ["therapistVerification/u2"]);
  assert.deepEqual(c.db.paths("adminQueue/"), ["adminQueue/verification_u2"]);
  // Links and summaries in both roles; other people's links stay.
  assert.deepEqual(c.db.paths("therapistLinks/"), ["therapistLinks/u2_u3"]);
  assert.deepEqual(c.db.paths("patientSummaries/"), ["patientSummaries/u2_u3"]);
  // Access records in both roles.
  assert.deepEqual(c.db.paths("programAccess/"), []);
  assert.deepEqual(c.db.paths("exerciseAccess/"), ["exerciseAccess/eTheirs_u3"]);
  // Reports the user filed, and their pain-alert counter; a report by someone else stays.
  assert.deepEqual(c.db.paths("reports/"), ["reports/u2_exercises~eMine"]);
  assert.deepEqual(c.db.paths("painAlertCounts/"), ["painAlertCounts/u3_2026-12-09"]);
  // AI copilot usage counts of the user only (spec 002 FR-038).
  assert.deepEqual(c.db.paths("copilotUsage/"), ["copilotUsage/u10_20261209"]);
  // A patient keeps the snapshot of a program the deleted therapist assigned (research R18).
  assert.ok(c.db.has("users/u3/enrollments/en9"));
});

test("deleteUserData deletes all of the user's Storage folders, their exercises' reference files, and not look-alike ids", async () => {
  const c = h.reset({ docs: seed(), files: files() });
  await idx.deleteUserData({ uid: UID });
  assert.deepEqual(c.bucket.deleteFilesCalls, [...userStoragePrefixes(UID), "exerciseRefs/eMine/"]);
  assert.deepEqual([...c.bucket.files.keys()].sort(), KEPT_FILES);
});

test("deleteUserData deletes an owned group document but only the membership of groups owned by others", async () => {
  const c = h.reset({ docs: seed() });
  await idx.deleteUserData({ uid: UID });
  assert.ok(c.db.writesTo("groups/gOwn").some((w) => w.op === "delete"));
  assert.ok(c.db.writesTo("groups/gMem/members/u1").some((w) => w.op === "delete"));
  assert.equal(c.db.writesTo("groups/gMem").length, 0);
});

test("deleteUserData logs how much it removed", async () => {
  const c = h.reset({ docs: seed(), files: files() });
  await idx.deleteUserData({ uid: UID });
  const [msg, info] = c.logger.entries.info.at(-1);
  assert.equal(msg, "Deleted user data");
  assert.deepEqual(info, {
    uid: UID, dances: 1, likes: 3, comments: 2, posts: 1, replies: 1, invitationsReceived: 1, invitationsSent: 1, usernames: 1,
    exercises: 1, programs: 1, therapistInvites: 1, summaries: 2, links: 2, accessRecords: 4, reports: 1, alertCounters: 1, copilotUsage: 2,
  });
});

test("deleteUserData works for a user with no data and can be safely repeated", async () => {
  const c = h.reset();
  await idx.deleteUserData({ uid: "nobody" });
  const c2 = h.reset({ docs: seed(), files: files() });
  await idx.deleteUserData({ uid: UID });
  const after = new Map(c2.db.docs);
  await idx.deleteUserData({ uid: UID });
  assert.deepEqual(c2.db.docs, after);
  assert.equal(c.logger.entries.warn.length, 0);
});

test("deleteUserData logs a Storage folder that can't be cleared and still clears the others", async () => {
  const c = h.reset({ docs: seed(), files: files() });
  c.bucket.failDeleteFilesPrefix.add("groupVideos/u1/");
  await idx.deleteUserData({ uid: UID });
  assert.equal(c.logger.entries.warn.length, 1);
  assert.equal(c.logger.entries.warn[0][1].prefix, "groupVideos/u1/");
  assert.equal(c.bucket.files.has("danceVideos/u1/a.mp4"), false);
  assert.equal(c.bucket.files.has("profilePhotos/u1/me.jpg"), false);
  assert.ok(c.bucket.files.has("groupVideos/u1/a.mp4")); // the failed folder remains
  assert.equal(c.logger.entries.info.at(-1)[0], "Deleted user data");
});

test("deleteUserData rejects (so the failure is visible) when a Firestore delete fails", async () => {
  const c = h.reset({ docs: seed(), files: files() });
  c.db.onWrite = (op, p) => { if (op === "recursiveDelete" && p === "users/u1") throw new Error("recursive delete failed"); };
  await assert.rejects(idx.deleteUserData({ uid: UID }), /recursive delete failed/);
  assert.deepEqual(c.bucket.deleteFilesCalls, []); // storage not reached
});
