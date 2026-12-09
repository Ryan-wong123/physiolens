// T078: summaryFromSession and friends. Only shared categories reach the summary, ending a link or
// turning every category off deletes it, and rebuilding is idempotent
// (contracts/cloud-functions.md; spec FR-102, FR-103; data-model.md Patient summary.recentSessions).
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

const idx = h.loadIndex();
const DAY = 24 * 60 * 60 * 1000;
const NOW = Date.UTC(2026, 11, 8, 12); // Tuesday 8 December 2026
const at = (daysAgo, hour = 9) => Date.UTC(2026, 11, 8, hour) - daysAgo * DAY;

const link = (extra = {}) => ({
  therapistUid: "t1", patientUid: "p1", status: "active",
  sharedCategories: { adherence: false, painTrend: false, formQuality: false, sessionHistory: false },
  alertsOptIn: false, createdAt: 1, endedAt: null, endedBy: null, ...extra,
});
const share = (...names) => Object.fromEntries(["adherence", "painTrend", "formQuality", "sessionHistory"].map((n) => [n, names.includes(n)]));
const session = (daysAgo, extra = {}) => ({ exerciseId: "e1", startedAt: at(daysAgo), tzOffsetMinutes: 0, repsTotal: 10, repsGood: 8, mode: "live", ...extra });
const pain = (daysAgo, level) => ({ level, createdAt: at(daysAgo) });
const plan = (extra = {}) => ({
  source: "therapist", assignedBy: "t1", status: "active", startDate: "2026-12-01", updatedAt: at(0),
  weeks: [{ days: [{ items: [] }], restDays: [6] }, { days: [{ items: [] }], restDays: [6] }], ...extra,
});
const rich = () => ({
  "therapistLinks/t1_p1": link({ sharedCategories: share("adherence", "painTrend", "formQuality", "sessionHistory") }),
  "users/p1/exerciseSessions/s1": session(0), "users/p1/exerciseSessions/s2": session(1), "users/p1/exerciseSessions/s3": session(3, { repsGood: 5 }),
  "users/p1/painLogs/l1": pain(0, 4), "users/p1/painLogs/l2": pain(2, 6),
  "users/p1/enrollments/en1": plan(),
});
const rebuild = (c) => idx.summaryFromLink(h.change(c.db, "therapistLinks/t1_p1", undefined, c.db.data("therapistLinks/t1_p1"), { linkId: "t1_p1" }));
const run = async (t, docs) => { h.freezeTime(t, NOW); const c = h.reset({ docs }); await rebuild(c); return c; };

test("the three triggers are registered", () => {
  for (const fn of ["summaryFromSession", "summaryFromPainLog", "summaryFromLink"]) assert.equal(typeof idx[fn], "function");
});

test("only the shared categories are written, nothing else", async (t) => {
  for (const names of [["adherence"], ["painTrend"], ["formQuality"], ["sessionHistory"], ["adherence", "formQuality"]]) {
    const c = await run(t, { ...rich(), "therapistLinks/t1_p1": link({ sharedCategories: share(...names) }) });
    const keys = Object.keys(c.db.data("patientSummaries/t1_p1")).sort();
    const want = { adherence: "adherence", painTrend: "painTrend", formQuality: "formQuality", sessionHistory: "recentSessions" };
    assert.deepEqual(keys, [...names.map((n) => want[n]), "updatedAt"].sort(), names.join("+"));
  }
});

test("nothing shared means no summary document at all", async (t) => {
  const c = await run(t, { ...rich(), "therapistLinks/t1_p1": link(), "patientSummaries/t1_p1": { adherence: { plannedDays: 9 }, updatedAt: 1 } });
  assert.equal(c.db.has("patientSummaries/t1_p1"), false);
});

test("the summary holds no free text, notes or ids", async (t) => {
  const docs = rich();
  docs["users/p1/exerciseSessions/s1"] = session(0, { note: "my private note", enrollmentId: "en1" });
  docs["users/p1/painLogs/l1"] = { ...pain(0, 4), note: "hurts at night", sessionId: "s1" };
  const c = await run(t, docs);
  const text = JSON.stringify(c.db.data("patientSummaries/t1_p1"));
  for (const leak of ["private note", "hurts at night", "en1", "t1", "p1", "painEvents", "enrollmentId"]) assert.equal(text.includes(leak), false, leak);
});

test("recent sessions list date, exercise and reps, newest first, at most 30 and only the last 30 days", async (t) => {
  const docs = { "therapistLinks/t1_p1": link({ sharedCategories: share("sessionHistory") }) };
  for (let i = 0; i < 40; i++) docs[`users/p1/exerciseSessions/s${i}`] = session(0, { startedAt: at(0) - i * 1000 });
  docs["users/p1/exerciseSessions/old"] = session(45);
  const c = await run(t, docs);
  const rows = c.db.data("patientSummaries/t1_p1").recentSessions;
  assert.equal(rows.length, 30);
  assert.deepEqual(rows[0], { date: "2026-12-08", exerciseId: "e1", repsGood: 8, repsTotal: 10, time: "09:00", mode: "live" });
  assert.equal(rows.some((r) => r.date < "2026-11-09"), false);
});

test("a recent session also carries how it was done, its time and its range of motion, and nothing about pain", async (t) => {
  const c = await run(t, {
    "therapistLinks/t1_p1": link({ sharedCategories: share("sessionHistory") }),
    "users/p1/exerciseSessions/a": session(0, { durationMs: 95_400, romDegrees: 74.6, painEvents: [{ atRep: 3, level: 8 }], formScore: 0.8 }),
    "users/p1/exerciseSessions/b": session(1, { mode: "timer", repsGood: 0, durationMs: 60_000 }),
    "users/p1/exerciseSessions/c": session(2, { mode: "weird", durationMs: -5, romDegrees: "x" }),
  });
  const rows = c.db.data("patientSummaries/t1_p1").recentSessions;
  assert.deepEqual(rows[0], { date: "2026-12-08", exerciseId: "e1", repsGood: 8, repsTotal: 10, time: "09:00", mode: "live", durationSec: 95, romDegrees: 75 });
  assert.deepEqual(rows[1], { date: "2026-12-07", exerciseId: "e1", repsGood: 0, repsTotal: 10, time: "09:00", mode: "timer", durationSec: 60 });
  assert.deepEqual(rows[2], { date: "2026-12-06", exerciseId: "e1", repsGood: 8, repsTotal: 10, time: "09:00" }); // unknown or invalid values are left out
  assert.equal(JSON.stringify(rows).includes("pain"), false);
  assert.equal(JSON.stringify(rows).includes("formScore"), false);
});

test("a session's time of day is the patient's own time, with the offset it was done in", async (t) => {
  const c = await run(t, {
    "therapistLinks/t1_p1": link({ sharedCategories: share("sessionHistory") }),
    "users/p1/exerciseSessions/a": session(0, { tzOffsetMinutes: 480 }),
    "users/p1/exerciseSessions/b": session(1, { tzOffsetMinutes: -330, startedAt: at(1, 3) }),
  });
  const rows = c.db.data("patientSummaries/t1_p1").recentSessions;
  assert.equal(rows[0].time, "17:00"); // 09:00 UTC at +08:00
  assert.equal(rows[1].time, "21:30"); // 03:00 UTC at -05:30, the evening before
  assert.equal(rows[1].date, "2026-12-06");
});

test("a camera session's segments and cues reach the summary, cleaned and capped; other modes never carry them", async (t) => {
  const seg = (i, over = {}) => ({ startMs: i * 1000, endMs: i * 1000 + 900, reps: 2, good: 1, ...over });
  const c = await run(t, {
    "therapistLinks/t1_p1": link({ sharedCategories: share("sessionHistory") }),
    "users/p1/exerciseSessions/a": session(0, {
      segments: [seg(0), seg(1, { good: 5 }), seg(2, { reps: 0 }), seg(3, { endMs: 1 }), { nope: true }, ...Array.from({ length: 20 }, (_, i) => seg(i + 10))],
      cues: [{ tMs: 500, text: "  Keep your back straight  " }, { tMs: -1, text: "bad time" }, { tMs: 5, text: "" }, { tMs: 9, text: "x".repeat(100) }],
    }),
    "users/p1/exerciseSessions/b": session(1, { mode: "timer", segments: [seg(0)], cues: [{ tMs: 1, text: "no" }] }),
    "users/p1/exerciseSessions/c": session(2, { segments: [seg(0, { reps: 0 })], cues: [{ tMs: 1, text: "orphan cue" }] }),
  });
  const rows = c.db.data("patientSummaries/t1_p1").recentSessions;
  assert.equal(rows[0].segments.length, 12); // invalid ones removed first, then capped at 12
  assert.deepEqual(rows[0].segments[0], { startMs: 0, endMs: 900, reps: 2, good: 1 });
  assert.equal(rows[0].segments.some((g) => g.good > g.reps || g.reps === 0), false);
  assert.deepEqual(rows[0].cues.map((x) => x.text), ["Keep your back straight", "x".repeat(60)]);
  assert.equal("segments" in rows[1] || "cues" in rows[1], false); // a timer session has no breakdown
  assert.equal("segments" in rows[2] || "cues" in rows[2], false); // no valid segment: no cues either
});

test("where pain was logged reaches a camera session's row only when the pain trend is shared too", async (t) => {
  const docs = {
    "users/p1/exerciseSessions/a": session(0, {
      segments: [{ startMs: 0, endMs: 9000, reps: 5, good: 4 }],
      painEvents: [{ atRep: 3, level: 8 }, { atRep: -1, level: 4 }, { atRep: 2, level: 11 }, { nope: 1 }],
    }),
    "users/p1/exerciseSessions/b": session(1, { mode: "timer", painEvents: [{ atRep: 1, level: 5 }] }),
    "users/p1/exerciseSessions/c": session(2, { segments: [{ startMs: 0, endMs: 9000, reps: 5, good: 4 }], painEvents: [] }),
  };
  const both = await run(t, { "therapistLinks/t1_p1": link({ sharedCategories: share("sessionHistory", "painTrend") }), ...docs });
  const rows = both.db.data("patientSummaries/t1_p1").recentSessions;
  assert.deepEqual(rows[0].pain, [{ atRep: 3, level: 8 }]); // invalid entries dropped
  assert.equal("pain" in rows[1], false); // a timer session has no timeline, so no pain markers
  assert.equal("pain" in rows[2], false); // none logged
  const historyOnly = await run(t, { "therapistLinks/t1_p1": link({ sharedCategories: share("sessionHistory") }), ...docs });
  assert.equal(JSON.stringify(historyOnly.db.data("patientSummaries/t1_p1")).includes("painEvents"), false);
  assert.equal(historyOnly.db.data("patientSummaries/t1_p1").recentSessions.some((r) => "pain" in r), false);
});

test("the date of a session uses the time zone it was done in", async (t) => {
  const c = await run(t, {
    "therapistLinks/t1_p1": link({ sharedCategories: share("sessionHistory") }),
    "users/p1/exerciseSessions/s1": session(0, { startedAt: Date.UTC(2026, 11, 7, 20), tzOffsetMinutes: 480 }), // 04:00 on the 8th, local
  });
  assert.equal(c.db.data("patientSummaries/t1_p1").recentSessions[0].date, "2026-12-08");
});

test("form quality is the good-rep rate per day, rounded to 2 places, between 0 and 1", async (t) => {
  const c = await run(t, {
    "therapistLinks/t1_p1": link({ sharedCategories: share("formQuality") }),
    "users/p1/exerciseSessions/a": session(0, { repsGood: 1, repsTotal: 3 }),
    "users/p1/exerciseSessions/b": session(0, { startedAt: at(0, 10), repsGood: 1, repsTotal: 3 }),
    "users/p1/exerciseSessions/c": session(1, { repsGood: 9, repsTotal: 10 }),
    "users/p1/exerciseSessions/zero": session(2, { repsGood: 0, repsTotal: 0, mode: "timer" }),
  });
  assert.deepEqual(c.db.data("patientSummaries/t1_p1").formQuality, [
    { date: "2026-12-07", goodRepRate: 0.9 }, { date: "2026-12-08", goodRepRate: 0.33 },
  ]);
});

test("form quality leaves out timer and logged sessions, whose reps are typed in", async (t) => {
  const c = await run(t, {
    "therapistLinks/t1_p1": link({ sharedCategories: share("formQuality") }),
    "users/p1/exerciseSessions/live": session(1, { repsGood: 8, repsTotal: 10 }),
    "users/p1/exerciseSessions/timer": session(0, { repsGood: 0, repsTotal: 4, mode: "timer" }),
    "users/p1/exerciseSessions/manual": session(0, { repsGood: 0, repsTotal: 4, mode: "manual" }),
  });
  assert.deepEqual(c.db.data("patientSummaries/t1_p1").formQuality, [{ date: "2026-12-07", goodRepRate: 0.8 }]);
});

test("the pain trend lists date and level only, oldest first, from the last 30 days", async (t) => {
  const c = await run(t, { ...rich(), "therapistLinks/t1_p1": link({ sharedCategories: share("painTrend") }), "users/p1/painLogs/old": pain(60, 9) });
  assert.deepEqual(c.db.data("patientSummaries/t1_p1").painTrend, [{ date: "2026-12-06", level: 6 }, { date: "2026-12-08", level: 4 }]);
});

test("adherence counts the days with a session, the planned days of this therapist's plan and the streak", async (t) => {
  // The plan started Tuesday 1 December with Sunday as the rest day: planned 1 to 8 December without Sunday the 6th = 7 days; sessions on the 8th, 7th and 5th make a streak of 3 across the rest day.
  const c = await run(t, { ...rich(), "therapistLinks/t1_p1": link({ sharedCategories: share("adherence") }) });
  assert.deepEqual(c.db.data("patientSummaries/t1_p1").adherence, { plannedDays: 7, completedDays: 3, streak: 3 });
});

test("a planned rest day does not break a streak; a missed training day does", async (t) => {
  // Sessions on Mon 7th, Sat 5th and Fri 4th; Sunday the 6th is the rest day, so the streak is 3. Without Saturday it is 1.
  const docs = {
    "therapistLinks/t1_p1": link({ sharedCategories: share("adherence") }), "users/p1/enrollments/en1": plan(),
    "users/p1/exerciseSessions/a": session(1), "users/p1/exerciseSessions/b": session(3), "users/p1/exerciseSessions/c": session(4),
  };
  assert.equal((await run(t, docs)).db.data("patientSummaries/t1_p1").adherence.streak, 3);
  delete docs["users/p1/exerciseSessions/b"];
  assert.equal((await run(t, docs)).db.data("patientSummaries/t1_p1").adherence.streak, 1);
});

test("adherence ignores another therapist's plan and a self-started plan", async (t) => {
  const c = await run(t, {
    "therapistLinks/t1_p1": link({ sharedCategories: share("adherence") }),
    "users/p1/exerciseSessions/a": session(0),
    "users/p1/enrollments/other": plan({ assignedBy: "t2" }), "users/p1/enrollments/mine": plan({ source: "self", assignedBy: undefined }),
  });
  assert.equal(c.db.data("patientSummaries/t1_p1").adherence.plannedDays, 0);
});

test("rebuilding twice gives the same document", async (t) => {
  const c = await run(t, rich());
  const first = structuredClone(c.db.data("patientSummaries/t1_p1"));
  await rebuild(c);
  assert.deepEqual(c.db.data("patientSummaries/t1_p1"), first);
});

test("turning a category off removes it from the document", async (t) => {
  const c = await run(t, rich());
  assert.ok(c.db.data("patientSummaries/t1_p1").painTrend);
  c.db.docs.set("therapistLinks/t1_p1", link({ sharedCategories: share("adherence", "formQuality", "sessionHistory") }));
  await rebuild(c);
  assert.equal("painTrend" in c.db.data("patientSummaries/t1_p1"), false);
});

test("ending the link deletes the summary at once", async (t) => {
  const c = await run(t, rich());
  assert.ok(c.db.has("patientSummaries/t1_p1"));
  const ended = link({ status: "ended", endedAt: NOW, endedBy: "p1", sharedCategories: share("adherence") });
  c.db.docs.set("therapistLinks/t1_p1", ended);
  await idx.summaryFromLink(h.change(c.db, "therapistLinks/t1_p1", link(), ended, { linkId: "t1_p1" }));
  assert.equal(c.db.has("patientSummaries/t1_p1"), false);
});

test("a deleted link document also clears its summary", async (t) => {
  const c = await run(t, rich());
  c.db.docs.delete("therapistLinks/t1_p1");
  await idx.summaryFromLink(h.change(c.db, "therapistLinks/t1_p1", link(), undefined, { linkId: "t1_p1" }));
  assert.equal(c.db.has("patientSummaries/t1_p1"), false);
});

test("saving or deleting a session refreshes every link of that patient and no one else's", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: {
    ...rich(),
    "therapistLinks/t2_p1": link({ therapistUid: "t2", sharedCategories: share("sessionHistory") }),
    "therapistLinks/t1_p2": link({ patientUid: "p2", sharedCategories: share("sessionHistory") }),
    "users/p2/exerciseSessions/x": session(0),
  } });
  const sessionEvent = (before, after) => idx.summaryFromSession(h.change(c.db, "users/p1/exerciseSessions/s1", before, after, { uid: "p1", sessionId: "s1" }));
  await sessionEvent(undefined, session(0));
  assert.ok(c.db.has("patientSummaries/t1_p1"));
  assert.equal(c.db.data("patientSummaries/t2_p1").recentSessions.length, 3);
  assert.equal(c.db.has("patientSummaries/t1_p2"), false, "another patient's link is untouched");

  c.db.docs.delete("users/p1/exerciseSessions/s1");
  await sessionEvent(session(0), undefined);
  assert.equal(c.db.data("patientSummaries/t2_p1").recentSessions.length, 2);
});

test("an update to a session (neither created nor deleted) does no work", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: rich() });
  await idx.summaryFromSession(h.change(c.db, "users/p1/exerciseSessions/s1", session(0), session(0, { repsGood: 1 }), { uid: "p1", sessionId: "s1" }));
  assert.equal(c.db.has("patientSummaries/t1_p1"), false);
  assert.equal(c.db.reads.length, 0);
});

test("a pain log created or deleted refreshes the summary", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: { ...rich(), "therapistLinks/t1_p1": link({ sharedCategories: share("painTrend") }) } });
  await idx.summaryFromPainLog(h.change(c.db, "users/p1/painLogs/l1", undefined, pain(0, 4), { uid: "p1", logId: "l1" }));
  assert.equal(c.db.data("patientSummaries/t1_p1").painTrend.length, 2);
  c.db.docs.delete("users/p1/painLogs/l2");
  await idx.summaryFromPainLog(h.change(c.db, "users/p1/painLogs/l2", pain(2, 6), undefined, { uid: "p1", logId: "l2" }));
  assert.equal(c.db.data("patientSummaries/t1_p1").painTrend.length, 1);
});

test("building a summary never reads another patient's data", async (t) => {
  const c = await run(t, { ...rich(), "users/p2/exerciseSessions/x": session(0), "users/p2/painLogs/x": pain(0, 9) });
  assert.equal(JSON.stringify(c.db.data("patientSummaries/t1_p1")).includes('"level":9'), false);
  assert.deepEqual(c.db.reads.filter((p) => p.startsWith("users/p2")), []);
});
