const test = require("node:test");
const assert = require("node:assert");
const { leaderboardEntry, isOptedIn, consistencyEntry, syncEntry, syncFromProfile, syncFromConsistency } = require("../leaderboard");
const { FakeFirestore } = require("./support/harness");
const { userStoragePrefixes } = require("../account");

test("leaderboardEntry uses the profile and clamps forged values", () => {
  const e = leaderboardEntry("u1", { displayName: "  Ana  ", photoUrl: "https://lh3.googleusercontent.com/a" }, 12, 0.8, 5, 1000);
  assert.deepStrictEqual(e, {
    uid: "u1", displayName: "Ana", photoUrl: "https://lh3.googleusercontent.com/a",
    totalPracticeSessions: 12, avgSimilarityScore: 0.8, streakDays: 5, totalActiveDays: 5, updatedAt: 1000,
  });
  const forged = leaderboardEntry("u1", { displayName: "x".repeat(500), photoUrl: "javascript:alert(1)" }, 3, 99, 1e9, 1);
  assert.strictEqual(forged.displayName.length, 60);
  assert.strictEqual(forged.photoUrl, null);
  assert.strictEqual(forged.avgSimilarityScore, 1);
  assert.strictEqual(forged.totalActiveDays, 3); // can't exceed sessions
});

test("leaderboardEntry handles users without sessions or names", () => {
  const e = leaderboardEntry("u2", {}, 0, null, undefined, 1);
  assert.strictEqual(e.displayName, "User");
  assert.strictEqual(e.totalPracticeSessions, 0);
  assert.strictEqual(e.avgSimilarityScore, 0);
  assert.strictEqual(e.totalActiveDays, 0);
});

test("account deletion covers every per-user Storage folder", () => {
  const prefixes = userStoragePrefixes("u1");
  for (const folder of ["danceVideos", "danceThumbnails", "danceTemplates", "groupVideos", "groupThumbnails", "profilePhotos"]) {
    assert.ok(prefixes.includes(`${folder}/u1/`), folder);
  }
  assert.ok(prefixes.every((p) => p.endsWith("/u1/")));
});

// ── T116 (US10, FR-114, FR-110): the consistency leaderboard is opt-in and shows usernames only ──

const NOW = 1_800_000_000_000;
const CONSISTENCY = { streak: 4, bestStreak: 9, weekPlanned: 5, weekCompleted: 3, milestones: ["streak-3"] };
const seed = (extra = {}) => new FakeFirestore({
  "users/u1": { username: "knee_ann", leaderboardOptIn: true, displayName: "Ann Lee", photoUrl: "https://x/p.png" },
  "users/u1/consistency/current": CONSISTENCY,
  ...extra,
});

test("isOptedIn needs the choice and a username", () => {
  assert.equal(isOptedIn({ leaderboardOptIn: true, username: "ann" }), true);
  assert.equal(isOptedIn({ leaderboardOptIn: true, username: "   " }), false);
  assert.equal(isOptedIn({ leaderboardOptIn: true }), false);
  assert.equal(isOptedIn({ leaderboardOptIn: false, username: "ann" }), false);
  assert.equal(isOptedIn({ leaderboardOptIn: "true", username: "ann" }), false);
  assert.equal(isOptedIn(undefined), false);
});

test("consistencyEntry holds the username and habit numbers and nothing else", () => {
  const e = consistencyEntry("u1", { username: " knee_ann ", displayName: "Ann Lee", photoUrl: "https://x", email: "a@b.c" }, CONSISTENCY, NOW);
  assert.deepStrictEqual(e, { uid: "u1", username: "knee_ann", streak: 4, bestStreak: 9, weekCompleted: 3, weekPlanned: 5, updatedAt: NOW });
  assert.equal(JSON.stringify(e).includes("Ann"), false);
});

test("consistencyEntry clamps forged numbers, keeps best >= current and copes with no record", () => {
  const forged = consistencyEntry("u1", { username: "x".repeat(99) }, { streak: 12, bestStreak: 3, weekCompleted: -4, weekPlanned: "7" }, NOW);
  assert.equal(forged.username.length, 30);
  assert.equal(forged.bestStreak, 12);
  assert.equal(forged.weekCompleted, 0);
  assert.equal(forged.weekPlanned, 7);
  assert.deepStrictEqual(consistencyEntry("u1", { username: "a" }, null, NOW), { uid: "u1", username: "a", streak: 0, bestStreak: 0, weekCompleted: 0, weekPlanned: 0, updatedAt: NOW });
});

test("leaderboardFromProfile: opting in creates the entry from the consistency record", async () => {
  const db = seed();
  const out = await syncFromProfile(db, "u1", { username: "knee_ann", leaderboardOptIn: false }, db.data("users/u1"), NOW);
  assert.equal(out, "written");
  assert.deepStrictEqual(db.data("leaderboardStats/u1"), { uid: "u1", username: "knee_ann", streak: 4, bestStreak: 9, weekCompleted: 3, weekPlanned: 5, updatedAt: NOW });
});

test("leaderboardFromProfile: opting out removes the entry", async () => {
  const db = seed({ "leaderboardStats/u1": { uid: "u1", username: "knee_ann", streak: 4 } });
  const after = { ...db.data("users/u1"), leaderboardOptIn: false };
  assert.equal(await syncFromProfile(db, "u1", db.data("users/u1"), after, NOW), "removed");
  assert.equal(db.has("leaderboardStats/u1"), false);
});

test("leaderboardFromProfile: a missing username also removes the entry", async () => {
  const db = seed({ "leaderboardStats/u1": { uid: "u1" } });
  assert.equal(await syncFromProfile(db, "u1", { leaderboardOptIn: true, username: "ann" }, { leaderboardOptIn: true, username: "" }, NOW), "removed");
  assert.equal(db.has("leaderboardStats/u1"), false);
});

test("leaderboardFromProfile: a username change refreshes an opted-in entry", async () => {
  const db = seed({ "leaderboardStats/u1": { uid: "u1", username: "old", streak: 1 } });
  const after = { ...db.data("users/u1"), username: "new_name" };
  assert.equal(await syncFromProfile(db, "u1", db.data("users/u1"), after, NOW), "written");
  assert.equal(db.data("leaderboardStats/u1").username, "new_name");
});

test("leaderboardFromProfile: unrelated profile changes and account deletion do nothing", async () => {
  const db = seed();
  const before = db.data("users/u1");
  assert.equal(await syncFromProfile(db, "u1", before, { ...before, displayName: "Ann L" }, NOW), "ignored");
  assert.equal(await syncFromProfile(db, "u1", before, undefined, NOW), "ignored");
  assert.equal(db.has("leaderboardStats/u1"), false);
});

test("leaderboardFromProfile: someone who never opted in never gets an entry", async () => {
  const db = seed({ "users/u2": { username: "bob" } });
  assert.equal(await syncFromProfile(db, "u2", undefined, db.data("users/u2"), NOW), "none");
  assert.equal(db.has("leaderboardStats/u2"), false);
});

test("leaderboardFromConsistency: refreshes the entry of an opted-in person", async () => {
  const db = seed({ "leaderboardStats/u1": { uid: "u1", username: "knee_ann", streak: 1 } });
  db.docs.set("users/u1/consistency/current", { ...CONSISTENCY, streak: 5 });
  assert.equal(await syncFromConsistency(db, "u1", NOW), "written");
  assert.equal(db.data("leaderboardStats/u1").streak, 5);
});

test("leaderboardFromConsistency: never creates an entry for someone who has not opted in", async () => {
  const db = seed({ "users/u3": { username: "cy", leaderboardOptIn: false }, "users/u3/consistency/current": CONSISTENCY });
  assert.equal(await syncFromConsistency(db, "u3", NOW), "none");
  assert.equal(db.has("leaderboardStats/u3"), false);
  assert.equal(await syncFromConsistency(db, "ghost", NOW), "none");
});

test("syncEntry removes a stale entry of someone who is not opted in", async () => {
  const db = seed({ "users/u3": { username: "cy", leaderboardOptIn: false }, "leaderboardStats/u3": { uid: "u3" } });
  assert.equal(await syncEntry(db, "u3", db.data("users/u3"), NOW), "removed");
  assert.equal(db.has("leaderboardStats/u3"), false);
});
