// T166: points, badges and the week's days, rebuilt from the person's exercise sessions
// (`pointsFromSession`, `weeklyGoals`). A personal tally: nothing compares people.
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");
const { buildRewards, sessionPoints, MAX_REWARDED_SESSIONS_PER_DAY, UNTRACKED_POINTS } = require("../rewards");

const idx = h.loadIndex();
const DAY = 24 * 60 * 60 * 1000;
const NOW = Date.UTC(2026, 11, 8, 12); // Tuesday 8 Dec 2026, midday UTC; the week began Monday 7 Dec
const at = (daysAgo, hour = 9) => Date.UTC(2026, 11, 8, hour) - daysAgo * DAY;
const live = (daysAgo, extra = {}) => ({
  exerciseId: "e1", startedAt: at(daysAgo), tzOffsetMinutes: 0, mode: "live", repsTotal: 10, repsGood: 9, formScore: 0.9, ...extra,
});
const timer = (daysAgo) => ({ exerciseId: "e1", startedAt: at(daysAgo), tzOffsetMinutes: 0, mode: "timer", repsTotal: 0, repsGood: 0, formScore: 0 });
const build = (sessions, previous) => buildRewards({ sessions, now: NOW, previous });

test("an empty history gives an empty record", () => {
  assert.deepEqual(build([]), {
    totalPoints: 0, sessionCount: 0, totalActiveDays: 0, weekStart: "2026-12-07", weekDaysMask: 0, badges: [],
  });
});

test("a counted session earns form x 50 plus good reps x 50, at most 100; an untracked one a flat amount", () => {
  assert.equal(sessionPoints(live(0)), 90);
  assert.equal(sessionPoints(live(0, { formScore: 1, repsGood: 10 })), 100);
  assert.equal(sessionPoints(live(0, { formScore: 5, repsGood: 99 })), 100); // out-of-range values are clamped
  assert.equal(sessionPoints(live(0, { formScore: -1, repsGood: -3 })), 0);
  assert.equal(sessionPoints(timer(0)), UNTRACKED_POINTS);
});

test("points add up across sessions and the week's days are marked from Monday", () => {
  const r = build([live(0), live(1), timer(3)]); // Tue, Mon, Sat last week
  assert.equal(r.totalPoints, 90 + 90 + UNTRACKED_POINTS);
  assert.equal(r.sessionCount, 3);
  assert.equal(r.totalActiveDays, 3);
  assert.equal(r.weekDaysMask, 0b11); // Monday and Tuesday of this week
});

test("sessions beyond the daily limit earn nothing, and bad clock data is ignored", () => {
  const many = Array.from({ length: MAX_REWARDED_SESSIONS_PER_DAY + 20 }, (_, i) => timer(0));
  assert.equal(build(many).totalPoints, MAX_REWARDED_SESSIONS_PER_DAY * UNTRACKED_POINTS);
  assert.equal(build([live(0, { startedAt: Date.UTC(2019, 0, 1) }), live(0, { startedAt: NOW + 5 * DAY })]).sessionCount, 0);
});

test("badges are earned from the sessions and from points, and once earned they stay", () => {
  assert.deepEqual(build([timer(0)]).badges, ["FIRST_SESSION"]);
  const good = build([live(0, { repsTotal: 10, repsGood: 10, formScore: 0.97 })]).badges;
  assert.deepEqual(good, ["FIRST_SESSION", "GOOD_FORM", "CLEAN_REPS", "HIGH_SCORER"]);
  // A few reps are not enough for the form and clean-rep badges.
  assert.deepEqual(build([live(0, { repsTotal: 3, repsGood: 3, formScore: 1 })]).badges, ["FIRST_SESSION", "HIGH_SCORER"]);
  const kept = build([timer(0)], { badges: ["ELITE"] }).badges;
  assert.deepEqual(kept, ["FIRST_SESSION", "ELITE"]);
});

test("points milestones and week badges", () => {
  const six = Array.from({ length: 6 }, (_, i) => live(i % 2, { repsGood: 10, formScore: 1 })); // 600 points
  assert.ok(build(six).badges.includes("DEDICATED"));
  assert.equal(build(six).badges.includes("ELITE"), false);
  const twelve = Array.from({ length: 12 }, (_, i) => live(i % 2, { repsGood: 10, formScore: 1 })); // 1200 points
  assert.ok(build(twelve).badges.includes("ELITE"));
  // Two days in the week are not enough for the streak badge.
  assert.equal(build([live(0), live(1)]).badges.includes("STREAK_STARTER"), false);
  // Monday, Tuesday and Thursday of one week are three different days.
  const thu = Date.UTC(2026, 11, 10, 12);
  const days = [Date.UTC(2026, 11, 7, 9), Date.UTC(2026, 11, 8, 9), Date.UTC(2026, 11, 10, 9)].map((startedAt) => ({ ...live(0), startedAt }));
  const r = buildRewards({ sessions: days, now: thu });
  assert.equal(r.weekDaysMask, 0b1011);
  assert.ok(r.badges.includes("STREAK_STARTER"));
  assert.equal(r.badges.includes("WEEK_WARRIOR"), false);
});

test("a new week clears the week's days but keeps the totals", () => {
  const nextMonday = Date.UTC(2026, 11, 14, 12);
  const r = buildRewards({ sessions: [live(0)], now: nextMonday });
  assert.equal(r.weekDaysMask, 0);
  assert.equal(r.weekStart, "2026-12-14");
  assert.equal(r.totalPoints, 90);
});

// ── The trigger ─────────────────────────────────────────────
const world = (docs = {}) => h.reset({ docs: { "users/p1": { username: "p" }, ...docs } });
const event = (c, id, before, after) =>
  idx.pointsFromSession(h.change(c.db, `users/p1/exerciseSessions/${id}`, before, after, { uid: "p1", sessionId: id }));

test("creating a session writes the record, and running it again changes nothing", async (t) => {
  h.freezeTime(t, NOW);
  const c = world({ "users/p1/exerciseSessions/a": live(0), "users/p1/exerciseSessions/b": live(1) });
  await event(c, "a", undefined, live(0));
  const r = c.db.data("users/p1/rewards/current");
  assert.equal(r.totalPoints, 180);
  assert.equal(r.weekDaysMask, 0b11);
  const writes = c.db.writesTo("users/p1/rewards/current").length;
  await event(c, "a", undefined, live(0));
  assert.equal(c.db.writesTo("users/p1/rewards/current").length, writes);
});

test("deleting a session takes its points out but keeps earned badges", async (t) => {
  h.freezeTime(t, NOW);
  const best = live(0, { repsGood: 10, formScore: 1 });
  const c = world({ "users/p1/exerciseSessions/a": best, "users/p1/exerciseSessions/b": live(1) });
  await event(c, "a", undefined, best);
  assert.ok(c.db.data("users/p1/rewards/current").badges.includes("HIGH_SCORER"));
  c.db.docs.delete("users/p1/exerciseSessions/a");
  await event(c, "a", best, undefined);
  const r = c.db.data("users/p1/rewards/current");
  assert.equal(r.totalPoints, 90);
  assert.ok(r.badges.includes("HIGH_SCORER"));
});

test("an edit is ignored, and a person being deleted gets no record", async (t) => {
  h.freezeTime(t, NOW);
  const c = world({ "users/p1/exerciseSessions/a": live(0) });
  await event(c, "a", live(0), live(0, { repsTotal: 4 }));
  assert.equal(c.db.has("users/p1/rewards/current"), false);
  const gone = h.reset({ docs: { "users/p1/exerciseSessions/a": live(0) } });
  await idx.pointsFromSession(h.change(gone.db, "users/p1/exerciseSessions/a", undefined, live(0), { uid: "p1", sessionId: "a" }));
  assert.equal(gone.db.has("users/p1/rewards/current"), false);
});

test("one person's session never touches another person's record", async (t) => {
  h.freezeTime(t, NOW);
  const c = world({ "users/p1/exerciseSessions/a": live(0), "users/p2": {}, "users/p2/exerciseSessions/x": live(0) });
  await event(c, "a", undefined, live(0));
  assert.equal(c.db.has("users/p2/rewards/current"), false);
});

test("weeklyGoals moves a stale record into the new week", async (t) => {
  h.freezeTime(t, NOW);
  const c = world({
    "users/p1/exerciseSessions/a": live(10), "users/p1/exerciseSessions/b": live(9),
    "users/p1/rewards/current": { totalPoints: 180, sessionCount: 2, totalActiveDays: 2, weekStart: "2026-11-23", weekDaysMask: 0b11, badges: ["FIRST_SESSION"], updatedAt: 1 },
  });
  await idx.weeklyGoals({ auth: { uid: "p1" }, data: {} });
  const r = c.db.data("users/p1/rewards/current");
  assert.equal(r.weekStart, "2026-12-07");
  assert.equal(r.weekDaysMask, 0);
  assert.equal(r.totalPoints, 180);
});
