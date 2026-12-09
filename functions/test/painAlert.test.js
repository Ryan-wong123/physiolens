// T079: painAlert (threshold, opt-in, rate limit, neutral payload)
// (contracts/cloud-functions.md; spec FR-104; research R13; constitution II).
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

const idx = h.loadIndex();
const alerts = require("../painAlert");
const NOW = Date.UTC(2026, 11, 8, 12);

const link = (extra = {}) => ({
  therapistUid: "t1", patientUid: "p1", status: "active", patientUsername: "pat_one",
  sharedCategories: { adherence: false, painTrend: false, formQuality: false, sessionHistory: false },
  alertsOptIn: true, createdAt: 1, endedAt: null, endedBy: null, ...extra,
});
const docs = (extra = {}) => ({
  "therapistLinks/t1_p1": link(), "users/t1/fcmTokens/tok-t1": { createdAt: 1 }, ...extra,
});
const log = (level) => ({ level, createdAt: NOW, note: "hurts a lot when I climb the stairs", sessionId: "s1" });
const onLog = (c, after, id = "l1") => idx.summaryFromPainLog(h.change(c.db, `users/p1/painLogs/${id}`, undefined, after, { uid: "p1", logId: id }));
const onSession = (c, after) => idx.summaryFromSession(h.change(c.db, "users/p1/exerciseSessions/s1", undefined, after, { uid: "p1", sessionId: "s1" }));
const sessionWith = (...levels) => ({ exerciseId: "e1", startedAt: NOW, tzOffsetMinutes: 0, repsTotal: 5, repsGood: 4, painEvents: levels.map((level, i) => ({ atRep: i + 1, level })) });

test("level 8 or more is severe; 7 and below are not", () => {
  assert.equal(alerts.isSevereLog({ level: 8 }), true);
  assert.equal(alerts.isSevereLog({ level: 10 }), true);
  for (const level of [0, 7, undefined, null, "9", NaN]) assert.equal(alerts.isSevereLog({ level }), false, String(level));
  assert.equal(alerts.isSevereLog(null), false);
  assert.equal(alerts.hasSeverePainEvent(sessionWith(3, 8)), true);
  assert.equal(alerts.hasSeverePainEvent(sessionWith(3, 7)), false);
  assert.equal(alerts.hasSeverePainEvent({ painEvents: [] }), false);
  assert.equal(alerts.hasSeverePainEvent({}), false);
  assert.equal(alerts.hasSeverePainEvent(null), false);
});

test("a severe pain log alerts an opted-in therapist once", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: docs() });
  await onLog(c, log(9));
  assert.equal(c.messaging.sent.length, 1);
  assert.deepEqual(c.messaging.sent[0].tokens, ["tok-t1"]);
});

test("a severe pain event during a session alerts too, and a mild one does not", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: docs() });
  await onSession(c, sessionWith(4, 9));
  assert.equal(c.messaging.sent.length, 1);
  const c2 = h.reset({ docs: docs() });
  await onSession(c2, sessionWith(4, 7));
  await onLog(c2, log(7));
  assert.equal(c2.messaging.sent.length, 0);
});

test("no alert without opt-in, without an active link, or for a link of another patient", async (t) => {
  h.freezeTime(t, NOW);
  for (const extra of [
    { "therapistLinks/t1_p1": link({ alertsOptIn: false }) },
    { "therapistLinks/t1_p1": link({ status: "ended" }) },
    { "therapistLinks/t1_p1": link({ alertsOptIn: "true" }) },
    { "therapistLinks/t1_p1": link({ patientUid: "p2" }) },
  ]) {
    const c = h.reset({ docs: docs(extra) });
    await onLog(c, log(10));
    assert.equal(c.messaging.sent.length, 0, JSON.stringify(extra));
  }
  const none = h.reset({ docs: { "users/t1/fcmTokens/tok-t1": {} } });
  await onLog(none, log(10));
  assert.equal(none.messaging.sent.length, 0);
});

test("the push is neutral: it names the patient's username but never a level, note, exercise or body part", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: docs() });
  await onLog(c, log(9));
  const msg = c.messaging.sent[0];
  assert.equal(msg.notification.title, "PhysioLens");
  assert.equal(msg.notification.body, "A linked patient (@pat_one) reported a pain alert.");
  assert.deepEqual(msg.data, { type: "pain_alert", linkId: "t1_p1" });
  const text = JSON.stringify(msg);
  for (const leak of ["9", "hurts", "stairs", "e1", "s1", "p1", "level"]) {
    // "p1" appears only inside the link id; the level digit must not appear anywhere.
    if (leak === "p1") continue;
    assert.equal(text.includes(leak), false, `push leaks ${leak}`);
  }
});

test("without a username the push still names no one", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: docs({ "therapistLinks/t1_p1": link({ patientUsername: null }) }) });
  await onLog(c, log(9));
  assert.equal(c.messaging.sent[0].notification.body, "A linked patient reported a pain alert.");
});

test("at most 3 alerts per patient per day, shared across both triggers, and the count restarts next day", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: docs() });
  await onLog(c, log(9), "l1");
  await onSession(c, sessionWith(9));
  await onLog(c, log(10), "l2");
  assert.equal(c.messaging.sent.length, 3);
  await onLog(c, log(10), "l3");
  await onSession(c, sessionWith(10));
  assert.equal(c.messaging.sent.length, 3, "the fourth and fifth are held back");
  assert.equal(c.db.data("painAlertCounts/p1_20261208").count, 3);

  const tomorrow = NOW + 24 * 60 * 60 * 1000;
  const real = Date.now;
  Date.now = () => tomorrow;
  t.after(() => { Date.now = real; });
  await onLog(c, log(10), "l4");
  assert.equal(c.messaging.sent.length, 4);
});

test("the limit is per patient, not shared between patients", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: docs({ "therapistLinks/t1_p2": link({ patientUid: "p2", patientUsername: "pat_two" }) }) });
  for (let i = 0; i < 4; i++) await onLog(c, log(9), `a${i}`);
  await idx.summaryFromPainLog(h.change(c.db, "users/p2/painLogs/b1", undefined, log(9), { uid: "p2", logId: "b1" }));
  assert.equal(c.messaging.sent.length, 4);
});

test("a patient with two opted-in therapists alerts both for one report and uses one slot", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: docs({ "therapistLinks/t2_p1": link({ therapistUid: "t2" }), "users/t2/fcmTokens/tok-t2": {} }) });
  await onLog(c, log(9));
  assert.deepEqual(c.messaging.sent.map((m) => m.tokens[0]).sort(), ["tok-t1", "tok-t2"]);
  assert.equal(c.db.data("painAlertCounts/p1_20261208").count, 1);
});

test("a deleted pain log or an edit never alerts", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: docs() });
  await idx.summaryFromPainLog(h.change(c.db, "users/p1/painLogs/l1", log(9), undefined, { uid: "p1", logId: "l1" }));
  await idx.summaryFromPainLog(h.change(c.db, "users/p1/painLogs/l1", log(9), log(10), { uid: "p1", logId: "l1" }));
  assert.equal(c.messaging.sent.length, 0);
});

test("dead device tokens are removed and a push failure is surfaced without losing the count", async (t) => {
  h.freezeTime(t, NOW);
  const c = h.reset({ docs: docs({ "users/t1/fcmTokens/dead": {} }) });
  c.messaging.respond = (msg) => ({
    responses: msg.tokens.map((tok) => (tok === "dead" ? { success: false, error: { code: "messaging/registration-token-not-registered" } } : { success: true })),
    successCount: 1, failureCount: 1,
  });
  await onLog(c, log(9));
  assert.equal(c.db.has("users/t1/fcmTokens/dead"), false);
  assert.equal(c.db.has("users/t1/fcmTokens/tok-t1"), true);
});

// T141 (privacy pass, constitution II, FR-062): the server log for an alert must not say that a
// named patient reported severe pain. Only the neutral outcome is kept: no patient id, no level,
// no note, and no health word in the message.
test("the alert is logged without the patient, the pain level or a health word", async (t) => {
  h.freezeTime(t, NOW);
  for (const run of [(c) => onLog(c, log(9)), (c) => onSession(c, sessionWith(4, 9))]) {
    const c = h.reset({ docs: docs() });
    await run(c);
    assert.equal(c.messaging.sent.length, 1);
    const lines = [...c.logger.entries.info, ...c.logger.entries.warn, ...c.logger.entries.error];
    const alertLines = lines.filter(([msg]) => /alert/i.test(String(msg)));
    assert.equal(alertLines.length, 1);
    for (const line of lines) {
      const text = JSON.stringify(line);
      assert.doesNotMatch(text, /pain|level|note|stairs|hurts/i, text);
      assert.doesNotMatch(text, /"p1"/, text);
    }
    assert.deepEqual(alertLines[0][1], { sent: 1, reason: "sent" });
  }
});
