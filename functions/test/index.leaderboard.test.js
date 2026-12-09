// leaderboardFromProfile and leaderboardFromConsistency (index.js wiring).
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

const idx = h.loadIndex();
const NOW = Date.UTC(2026, 9, 14, 12); // Wednesday 14 Oct 2026, 12:00 UTC

// ── leaderboardFromProfile / leaderboardFromConsistency (T125: opt-in, consistency only) ──
// The rules of the leaderboard are tested in leaderboard.test.js. The dance leaderboard writer
// (rewardsFromSession) and weeklyChallenges were removed with their tests in T135.

const profileEvent = (c, before, after, uid = "u1") => h.change(c.db, `users/${uid}`, before, after, { uid });
const ON = { username: "knee_ann", leaderboardOptIn: true };

test("leaderboardFromProfile is wired to the opt-in rules: in creates, out removes, others untouched", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: { "users/u1": ON, "users/u1/consistency/current": { streak: 2, bestStreak: 2, weekPlanned: 3, weekCompleted: 1 } } });
  await idx.leaderboardFromProfile(profileEvent(c, { username: "knee_ann" }, ON));
  assert.equal(c.db.data("leaderboardStats/u1").streak, 2);
  assert.equal("displayName" in c.db.data("leaderboardStats/u1"), false);
  await idx.leaderboardFromProfile(profileEvent(c, ON, { ...ON, leaderboardOptIn: false }));
  assert.equal(c.db.has("leaderboardStats/u1"), false);
  await idx.leaderboardFromProfile(profileEvent(c, ON, undefined)); // account deleted
});

test("leaderboardFromProfile writes nothing when nothing relevant changed, and nothing for someone who left", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset();
  await idx.leaderboardFromProfile(profileEvent(c, { displayName: "A" }, { displayName: "B" }));
  assert.deepEqual(c.db.log, []);
  await idx.leaderboardFromProfile(profileEvent(c, undefined, { displayName: "Gone", username: "gone_one", leaderboardOptIn: false }));
  assert.equal(c.db.has("leaderboardStats/u1"), false);
});

test("leaderboardFromProfile: a new person with a username is on the board without choosing", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: { "users/u1": { displayName: "New", username: "new_one" } } });
  await idx.leaderboardFromProfile(profileEvent(c, undefined, { displayName: "New", username: "new_one" }));
  assert.equal(c.db.data("leaderboardStats/u1").username, "new_one");
});

test("leaderboardFromConsistency refreshes the entry of everyone on the board and ignores those who left", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: { "users/u1": ON, "users/u1/consistency/current": { streak: 6 }, "users/u2": { username: "bob", leaderboardOptIn: false }, "users/u2/consistency/current": { streak: 9 } } });
  await idx.leaderboardFromConsistency(h.change(c.db, "users/u1/consistency/current", {}, { streak: 6 }, { uid: "u1", docId: "current" }));
  await idx.leaderboardFromConsistency(h.change(c.db, "users/u2/consistency/current", {}, { streak: 9 }, { uid: "u2", docId: "current" }));
  assert.equal(c.db.data("leaderboardStats/u1").streak, 6);
  assert.equal(c.db.has("leaderboardStats/u2"), false);
});

test("leaderboardFromConsistency rejects when the leaderboard write fails", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: { "users/u1": ON, "users/u1/consistency/current": { streak: 1 } } });
  c.db.onWrite = () => { throw new Error("write failed"); };
  await assert.rejects(idx.leaderboardFromConsistency(h.change(c.db, "users/u1/consistency/current", {}, { streak: 1 }, { uid: "u1", docId: "current" })), /write failed/);
});
