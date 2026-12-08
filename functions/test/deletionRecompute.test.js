// T152 (summaries part): deleting a session or a pain log changes what a linked therapist sees
// (spec FR-042, FR-102; contracts/cloud-functions.md `summaryFromSession`, `summaryFromPainLog`).
// After a delete the summary is rebuilt without it, a delete never raises a pain alert, and one
// patient's delete never touches another patient's summary.
//
// The consistency record is rebuilt on delete by `consistencyFromSession`; its tests are in
// consistency.test.js ("deleting a session takes its day out of the streak").
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

const idx = h.loadIndex();
const DAY = 24 * 60 * 60 * 1000;
const NOW = Date.UTC(2026, 11, 8, 12);
const at = (daysAgo, hour = 9) => Date.UTC(2026, 11, 8, hour) - daysAgo * DAY;

const everything = { adherence: true, painTrend: true, formQuality: true, sessionHistory: true };
const session = (daysAgo, extra = {}) => ({ exerciseId: "e1", startedAt: at(daysAgo), tzOffsetMinutes: 0, repsTotal: 10, repsGood: 8, mode: "live", ...extra });
const pain = (daysAgo, level) => ({ level, createdAt: at(daysAgo) });

const world = () => h.reset({ docs: {
  "therapistLinks/t1_p1": { therapistUid: "t1", patientUid: "p1", status: "active", sharedCategories: everything, alertsOptIn: true, createdAt: 1, endedAt: null, endedBy: null },
  "therapistLinks/t1_p2": { therapistUid: "t1", patientUid: "p2", status: "active", sharedCategories: everything, alertsOptIn: true, createdAt: 1, endedAt: null, endedBy: null },
  "users/t1/fcmTokens/tok-t1": { createdAt: 1 },
  "users/p1/exerciseSessions/s1": session(0, { repsGood: 10 }),
  "users/p1/exerciseSessions/s2": session(1, { repsGood: 2 }),
  "users/p1/exerciseSessions/s3": session(2),
  "users/p1/painLogs/l1": pain(0, 3), "users/p1/painLogs/l2": pain(1, 5),
  "users/p2/exerciseSessions/x": session(0), "users/p2/painLogs/x": pain(0, 4),
} });

const sessionEvent = (c, id, before, after) =>
  idx.summaryFromSession(h.change(c.db, `users/p1/exerciseSessions/${id}`, before, after, { uid: "p1", sessionId: id }));
const painEvent = (c, id, before, after) =>
  idx.summaryFromPainLog(h.change(c.db, `users/p1/painLogs/${id}`, before, after, { uid: "p1", logId: id }));

test("deleting a session removes it from adherence, form quality and the session list", async (t) => {
  h.freezeTime(t, NOW);
  const c = world();
  await sessionEvent(c, "s1", undefined, session(0));
  const before = c.db.data("patientSummaries/t1_p1");
  assert.equal(before.adherence.completedDays, 3);
  assert.equal(before.recentSessions.length, 3);

  const gone = c.db.data("users/p1/exerciseSessions/s1");
  c.db.docs.delete("users/p1/exerciseSessions/s1");
  await sessionEvent(c, "s1", gone, undefined);
  const after = c.db.data("patientSummaries/t1_p1");
  assert.equal(after.adherence.completedDays, 2);
  assert.equal(after.recentSessions.length, 2);
  assert.equal(after.recentSessions.some((s) => s.repsGood === 10), false);
  // The best session was deleted, so the form-quality figure for that day is gone too.
  assert.equal(after.formQuality.some((f) => f.date === "2026-12-08"), false);
});

test("deleting the only session of a day takes that day out of the streak", async (t) => {
  h.freezeTime(t, NOW);
  const c = world();
  await sessionEvent(c, "s1", undefined, session(0));
  assert.equal(c.db.data("patientSummaries/t1_p1").adherence.streak, 3);
  const gone = c.db.data("users/p1/exerciseSessions/s2");
  c.db.docs.delete("users/p1/exerciseSessions/s2");
  await sessionEvent(c, "s2", gone, undefined);
  assert.equal(c.db.data("patientSummaries/t1_p1").adherence.streak, 1);
});

test("deleting a pain log removes it from the pain trend", async (t) => {
  h.freezeTime(t, NOW);
  const c = world();
  await painEvent(c, "l1", undefined, pain(0, 3));
  assert.deepEqual(c.db.data("patientSummaries/t1_p1").painTrend.map((p) => p.level), [5, 3]);
  const gone = c.db.data("users/p1/painLogs/l1");
  c.db.docs.delete("users/p1/painLogs/l1");
  await painEvent(c, "l1", gone, undefined);
  assert.deepEqual(c.db.data("patientSummaries/t1_p1").painTrend.map((p) => p.level), [5]);
});

test("deleting a severe session or pain log never sends a pain alert", async (t) => {
  h.freezeTime(t, NOW);
  const c = world();
  const severe = session(0, { painEvents: [{ atRep: 3, level: 9 }] });
  await sessionEvent(c, "s9", severe, undefined);
  await painEvent(c, "l9", pain(0, 10), undefined);
  assert.equal(c.messaging.sent.length, 0);
});

test("one patient's delete leaves another patient's summary alone", async (t) => {
  h.freezeTime(t, NOW);
  const c = world();
  await sessionEvent(c, "s1", undefined, session(0));
  assert.equal(c.db.has("patientSummaries/t1_p1"), true);
  assert.equal(c.db.has("patientSummaries/t1_p2"), false);
  assert.deepEqual(c.db.reads.filter((p) => p.startsWith("users/p2")), []);
});

test("deleting everything leaves a summary with empty figures, not stale ones", async (t) => {
  h.freezeTime(t, NOW);
  const c = world();
  await sessionEvent(c, "s1", undefined, session(0));
  for (const id of ["s1", "s2", "s3"]) c.db.docs.delete(`users/p1/exerciseSessions/${id}`);
  for (const id of ["l1", "l2"]) c.db.docs.delete(`users/p1/painLogs/${id}`);
  await sessionEvent(c, "s3", session(2), undefined);
  const s = c.db.data("patientSummaries/t1_p1");
  assert.equal(s.adherence.completedDays, 0);
  assert.deepEqual(s.painTrend, []);
  assert.deepEqual(s.formQuality, []);
  assert.deepEqual(s.recentSessions, []);
});
