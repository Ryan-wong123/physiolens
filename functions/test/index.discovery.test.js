// refreshDiscovery (scheduled maintenance) and the retired dance functions (T135, research R15).
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

const idx = h.loadIndex();
const NOW = Date.UTC(2026, 9, 14, 12);

// ── Retired dance functions ──────────────────────────────────────────────────

test("the retired dance functions are no longer exported, so a deploy removes them", () => {
  for (const name of [
    "danceShare", "danceDerivedFields", "revokeLinksWhenPrivate", "danceLikeCount",
    "rewardsFromSession", "weeklyChallenges",
  ]) {
    assert.equal(name in idx, false, name);
  }
  // Their replacements stay.
  for (const name of [
    "exerciseShare", "exerciseDerivedFields", "programDerivedFields", "exerciseLikeCount", "programLikeCount",
    "consistencyFromSession", "weeklyGoals", "leaderboardFromProfile", "leaderboardFromConsistency", "refreshDiscovery",
  ]) {
    assert.equal(typeof idx[name], "function", name);
  }
});

// ── refreshDiscovery ─────────────────────────────────────────────────────────

const seed = () => ({
  "exercises/e1": { visibility: "public", status: "published", hidden: false, bodyArea: "knee", likeCount: 2 },
  "groups/g1/posts/p1": { kind: "video", uid: "u9", storagePath: "groupVideos/u9/p1.mp4", videoUrl: "https://old" },
  "users/a": { displayName: "A", email: "a@x.com" },
  "users/b": { displayName: "B" },
  // Legacy dance data left behind (or restored): the job must not touch it any more.
  "danceLibrary/d1": { danceType: "Salsa", enabled: true, visibility: "public" },
  "danceLibrary/d1/likes/u1": { liked: true },
});
const files = () => ({
  "groupVideos/u9/p1.mp4": { metadata: { firebaseStorageDownloadTokens: "tok" } },
});

test("refreshDiscovery runs the group-media, exercise-discovery and email catch-ups", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: seed(), files: files() });
  await idx.refreshDiscovery();
  assert.equal(c.db.data("groups/g1/posts/p1").mediaLocked, true);
  assert.equal(c.bucket.files.get("groupVideos/u9/p1.mp4").metadata.firebaseStorageDownloadTokens, null);
  assert.ok(c.db.has("meta/exerciseDiscovery"));
  assert.equal("email" in c.db.data("users/a"), false);
  assert.equal(c.logger.entries.error.length, 0);
});

test("refreshDiscovery no longer reads or writes dance data", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: seed(), files: files() });
  await idx.refreshDiscovery();
  assert.equal(c.db.writesTo("danceLibrary/d1").length, 0);
  assert.equal(c.db.writesTo("danceLibrary/d1/likes/u1").length, 0);
  assert.equal(c.db.has("meta/danceCategories"), false);
  assert.equal(c.db.has("meta/backfill"), false);
  assert.deepEqual(c.db.data("danceLibrary/d1"), seed()["danceLibrary/d1"]);
});

test("refreshDiscovery logs a failing catch-up and still finishes the remaining work", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: seed(), files: files() });
  const good = c.bucket;
  Object.defineProperty(c, "bucket", { get() { throw new Error("storage down"); }, configurable: true });
  t.after(() => Object.defineProperty(c, "bucket", { value: good, writable: true, configurable: true }));
  await idx.refreshDiscovery();
  assert.equal(c.logger.entries.error.length, 1);
  assert.match(c.logger.entries.error[0][0], /Old group media failed/);
  assert.ok(c.db.has("meta/exerciseDiscovery")); // later steps still ran
  assert.equal("email" in c.db.data("users/a"), false);
});

test("refreshDiscovery rejects when the email cleanup fails so the scheduler retries", async () => {
  const c = h.reset({ docs: seed(), files: files() });
  c.db.onWrite = (op, p) => { if (p === "users/a") throw new Error("profile write failed"); };
  await assert.rejects(idx.refreshDiscovery(), /profile write failed/);
});
