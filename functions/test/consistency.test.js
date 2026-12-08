// T100: the consistency record (spec FR-051, FR-052; contracts/cloud-functions.md
// `consistencyFromSession`). Rebuilt from the sessions each time one is created or deleted:
// streak (a rest day neither adds nor breaks), best streak, this week's planned and completed
// days, milestones. Idempotent, and deleting a session takes its day out.
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");
const { buildConsistency } = require("../consistency");

const idx = h.loadIndex();
const DAY = 24 * 60 * 60 * 1000;
const NOW = Date.UTC(2026, 11, 8, 12); // Tuesday 8 Dec 2026, midday UTC
const at = (daysAgo, hour = 9) => Date.UTC(2026, 11, 8, hour) - daysAgo * DAY;
const sess = (daysAgo, extra = {}) => ({ exerciseId: "e1", startedAt: at(daysAgo), tzOffsetMinutes: 0, ...extra });
const build = (sessions, enrollments = [], previous) => buildConsistency({ sessions, enrollments, now: NOW, previous });

// A program started Monday 1 Dec with Saturday (5) and Sunday (6) as rest weekdays (0 = Monday).
const week = { days: [], restDays: [5, 6] };
const enrollment = (extra = {}) => ({ status: "active", startDate: "2026-12-01", weeks: [week, week, week], source: "self", ...extra });

test("an empty history gives an empty record", () => {
  assert.deepEqual(build([]), { streak: 0, bestStreak: 0, weekPlanned: 0, weekCompleted: 0, milestones: [] });
});

test("consecutive days make the streak, and today not yet done does not break it", () => {
  assert.equal(build([sess(0), sess(1), sess(2)]).streak, 3);
  assert.equal(build([sess(1), sess(2), sess(3)]).streak, 3); // today still to do
  assert.equal(build([sess(2), sess(3)]).streak, 0); // yesterday missed
});

test("several sessions in a day count once, even hundreds of them", () => {
  const many = Array.from({ length: 100 }, (_, i) => sess(0, { startedAt: at(0, 0) + i * 60_000 }));
  assert.equal(build(many).streak, 1);
  assert.equal(build([...many, sess(1)]).streak, 2);
});

test("a scheduled rest day does not break the streak and does not add to it", () => {
  // Sat 5 and Sun 6 Dec are rest days. Done Fri 4, Mon 7, Tue 8.
  const sessions = [sess(4), sess(1), sess(0)];
  assert.equal(build(sessions, [enrollment()]).streak, 3);
  // Without a program the weekend is simply missed days.
  assert.equal(build(sessions).streak, 2);
});

test("a missed training day still breaks the streak", () => {
  // Done Mon 7 and Tue 8, but not Fri 4 or Thu 3: Fri 4 is a training day, so the run stops at Mon.
  assert.equal(build([sess(1), sess(0), sess(5)], [enrollment()]).streak, 2);
});

test("the best streak survives a later break and is never below the current streak", () => {
  const r = build([sess(0), sess(10), sess(9), sess(8), sess(7)]);
  assert.equal(r.streak, 1);
  assert.equal(r.bestStreak, 4);
});

test("this week's planned and completed days follow the program and the local week", () => {
  const r = build([sess(0), sess(1)], [enrollment()]);
  assert.equal(r.weekPlanned, 5); // Mon to Fri
  assert.equal(r.weekCompleted, 2);
  assert.equal(build([sess(0)]).weekPlanned, 0);
});

test("an ended program no longer plans days after it ended", () => {
  const ended = enrollment({ status: "completed", updatedAt: at(3) }); // ended Sat 5 Dec
  assert.equal(build([], [ended]).weekPlanned, 0); // it ended before this week began
  const endedMonday = enrollment({ status: "completed", updatedAt: at(1) });
  assert.equal(build([], [endedMonday]).weekPlanned, 1);
});

test("milestones are reached at 3, 7, 14, 30 days of streak and are kept once earned", () => {
  const run = (n) => Array.from({ length: n }, (_, i) => sess(i));
  assert.deepEqual(build(run(2)).milestones, []);
  assert.deepEqual(build(run(7)).milestones, ["streak-3", "streak-7"]);
  assert.deepEqual(build([], [], { milestones: ["streak-3"] }).milestones, ["streak-3"]);
});

test("a day follows the zone the session was done in, so travel does not break the streak", () => {
  // 23:30 UTC on 7 Dec is 07:30 on 8 Dec in +8, the same local day as the 01:00 UTC session.
  const late = { exerciseId: "e", startedAt: Date.UTC(2026, 11, 7, 23, 30), tzOffsetMinutes: 480 };
  const morning = { exerciseId: "e", startedAt: Date.UTC(2026, 11, 8, 1), tzOffsetMinutes: 480 };
  assert.equal(build([late, morning]).streak, 1);
});

test("bad clock data is ignored: far future and before 2020", () => {
  const future = { exerciseId: "e", startedAt: NOW + 30 * DAY, tzOffsetMinutes: 0 };
  const ancient = { exerciseId: "e", startedAt: 5, tzOffsetMinutes: 0 };
  assert.equal(build([sess(0), future, ancient]).streak, 1);
});

test("the same input always gives the same record", () => {
  const sessions = [sess(0), sess(1), sess(5)];
  assert.deepEqual(build(sessions, [enrollment()]), build(sessions, [enrollment()]));
});

// ── The trigger ───────────────────────────────────────────────────────────
const world = (docs = {}) => h.reset({ docs: { "users/p1": { username: "p" }, ...docs } });
const event = (c, id, before, after) =>
  idx.consistencyFromSession(h.change(c.db, `users/p1/exerciseSessions/${id}`, before, after, { uid: "p1", sessionId: id }));

test("creating a session writes the record, and running it again changes nothing", async (t) => {
  h.freezeTime(t, NOW);
  const c = world({ "users/p1/exerciseSessions/a": sess(0), "users/p1/exerciseSessions/b": sess(1) });
  await event(c, "a", undefined, sess(0));
  assert.equal(c.db.data("users/p1/consistency/current").streak, 2);
  const writes = c.db.writesTo("users/p1/consistency/current").length;
  await event(c, "a", undefined, sess(0));
  assert.equal(c.db.writesTo("users/p1/consistency/current").length, writes);
});

test("deleting a session takes its day out of the streak", async (t) => {
  h.freezeTime(t, NOW);
  const c = world({ "users/p1/exerciseSessions/a": sess(0), "users/p1/exerciseSessions/b": sess(1), "users/p1/exerciseSessions/c": sess(2) });
  await event(c, "a", undefined, sess(0));
  assert.equal(c.db.data("users/p1/consistency/current").streak, 3);
  const gone = c.db.data("users/p1/exerciseSessions/b");
  c.db.docs.delete("users/p1/exerciseSessions/b");
  await event(c, "b", gone, undefined);
  const r = c.db.data("users/p1/consistency/current");
  assert.equal(r.streak, 1);
  assert.equal(r.weekCompleted, 1);
});

test("deleting the last session empties the record", async (t) => {
  h.freezeTime(t, NOW);
  const c = world({ "users/p1/exerciseSessions/a": sess(0) });
  await event(c, "a", undefined, sess(0));
  const gone = c.db.data("users/p1/exerciseSessions/a");
  c.db.docs.delete("users/p1/exerciseSessions/a");
  await event(c, "a", gone, undefined);
  const r = c.db.data("users/p1/consistency/current");
  assert.deepEqual([r.streak, r.bestStreak, r.weekCompleted], [0, 0, 0]);
});

test("an edit is ignored, and a deleted account is left alone", async (t) => {
  h.freezeTime(t, NOW);
  const c = world({ "users/p1/exerciseSessions/a": sess(0) });
  await event(c, "a", sess(0), sess(0, { repsTotal: 4 }));
  assert.equal(c.db.has("users/p1/consistency/current"), false);
  const gone = h.reset({ docs: { "users/p1/exerciseSessions/a": sess(0) } });
  await idx.consistencyFromSession(h.change(gone.db, "users/p1/exerciseSessions/a", undefined, sess(0), { uid: "p1", sessionId: "a" }));
  assert.equal(gone.db.has("users/p1/consistency/current"), false);
});

test("one person's session never touches another person's record", async (t) => {
  h.freezeTime(t, NOW);
  const c = world({ "users/p1/exerciseSessions/a": sess(0), "users/p2": {}, "users/p2/exerciseSessions/x": sess(0) });
  await event(c, "a", undefined, sess(0));
  assert.equal(c.db.has("users/p2/consistency/current"), false);
});

// ── weeklyGoals ───────────────────────────────────────────────────────────
test("weeklyGoals needs a signed-in person and refreshes only their own record", async (t) => {
  h.freezeTime(t, NOW);
  await assert.rejects(idx.weeklyGoals({ data: {} }), (e) => e.code === "unauthenticated");
  const c = world({ "users/p1/exerciseSessions/a": sess(1), "users/p2": {}, "users/p2/exerciseSessions/x": sess(0) });
  assert.equal((await idx.weeklyGoals({ auth: { uid: "p1" }, data: {} })).status, "written");
  assert.equal(c.db.data("users/p1/consistency/current").weekCompleted, 1);
  assert.equal(c.db.has("users/p2/consistency/current"), false);
});

test("weeklyGoals moves a stale record into the new week and ends a streak that was missed", async (t) => {
  h.freezeTime(t, NOW);
  // The record was written last week when the person had a 3-day streak; nothing since.
  const c = world({
    "users/p1/exerciseSessions/a": sess(10), "users/p1/exerciseSessions/b": sess(9), "users/p1/exerciseSessions/c": sess(8),
    "users/p1/consistency/current": { streak: 3, bestStreak: 3, weekPlanned: 5, weekCompleted: 3, milestones: ["streak-3"], updatedAt: 1 },
  });
  await idx.weeklyGoals({ auth: { uid: "p1" }, data: {} });
  const r = c.db.data("users/p1/consistency/current");
  assert.deepEqual([r.streak, r.bestStreak, r.weekCompleted], [0, 3, 0]);
  assert.deepEqual(r.milestones, ["streak-3"]);
  // Asking again changes nothing.
  assert.equal((await idx.weeklyGoals({ auth: { uid: "p1" }, data: {} })).status, "unchanged");
});
