// functions/maintenance.js: the profile-email cleanup shared by refreshDiscovery and scripts/backfill.js.
// The dance feed jobs and their tests were removed with the dance data (T135).
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

h.install(); // stubs firebase-admin/firestore (FieldValue) before maintenance.js loads it
const m = require("../maintenance");

test("maintenance exports only the profile-email cleanup", () => {
  assert.deepEqual(Object.keys(m), ["removeProfileEmails"]);
});

// ── removeProfileEmails ──────────────────────────────────────────────────────

test("removeProfileEmails strips stored emails and leaves other fields and users alone", async () => {
  const c = h.reset({ docs: {
    "users/a": { displayName: "A", email: "a@x.com" },
    "users/b": { displayName: "B", email: "b@x.com" },
    "users/c": { displayName: "C" },
    "users/d": { displayName: "D", email: null },
    "users/a/points/current": { email: "keep@x.com" }, // other collections untouched
  } });
  const result = await m.removeProfileEmails(c.db);
  assert.deepEqual(result, { profilesWithoutEmail: 2 });
  assert.deepEqual(c.db.data("users/a"), { displayName: "A" });
  assert.deepEqual(c.db.data("users/b"), { displayName: "B" });
  assert.deepEqual(c.db.data("users/c"), { displayName: "C" });
  assert.deepEqual(c.db.data("users/d"), { displayName: "D", email: null });
  assert.equal(c.db.data("users/a/points/current").email, "keep@x.com");
});

test("removeProfileEmails is idempotent and a no-op without users", async () => {
  const c = h.reset({ docs: { "users/a": { email: "a@x.com" } } });
  await m.removeProfileEmails(c.db);
  c.db.log.length = 0;
  assert.deepEqual(await m.removeProfileEmails(c.db), { profilesWithoutEmail: 0 });
  assert.deepEqual(c.db.log, []);
  assert.deepEqual(await m.removeProfileEmails(h.reset().db), { profilesWithoutEmail: 0 });
});

test("removeProfileEmails batches in groups of 400", async () => {
  const docs = {};
  for (let i = 0; i < 801; i++) docs[`users/u${i}`] = { email: `u${i}@x.com` };
  const c = h.reset({ docs });
  assert.equal((await m.removeProfileEmails(c.db)).profilesWithoutEmail, 801);
  assert.deepEqual(c.db.batchSizes, [400, 400, 1]);
  assert.ok(c.db.paths("users/").every((p) => !("email" in c.db.data(p))));
});
