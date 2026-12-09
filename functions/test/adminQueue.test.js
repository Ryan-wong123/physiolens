// T150 (US10, FR-113; research R10): the admin review queue, the neutral admin push and the owner-run
// scripts scripts/admin/listReports.js and moderate.js.
const test = require("node:test");
const assert = require("node:assert/strict");
const path = require("node:path");
const h = require("./support/harness");

h.install();
const m = require("../moderation");
const scripts = path.join(__dirname, "..", "..", "scripts", "admin");
const list = require(path.join(scripts, "listReports.js"));
const moderate = require(path.join(scripts, "moderate.js"));

const NOW = Date.UTC(2026, 11, 9, 3);
const EX = "exercises/e1";
const USERS = {
  boss: { customClaims: { admin: true } },
  boss2: { customClaims: { admin: true } },
  u1: {}, u2: {}, u3: {},
  t1: { customClaims: { therapist: true } },
};
const docs = (extra = {}) => ({
  "exercises/e1": { authorUid: "t1", title: "Sit to stand", hidden: false },
  "users/boss/fcmTokens/tok-1": {},
  "users/boss/fcmTokens/tok-2": {},
  "users/boss2/fcmTokens/tok-3": {},
  ...extra,
});
const report = (c, uid, targetPath = EX) => {
  const r = { targetPath, reporterUid: uid, reason: "abuse", createdAt: NOW };
  c.db.docs.set(`reports/${uid}_${targetPath.replace(/\//g, "~")}`, r);
  return m.onReport(c.db, r, { auth: c.auth, messaging: c.messaging, now: NOW });
};

test("the first report creates one queue item and pushes every admin device once", async () => {
  const c = h.reset({ docs: docs(), users: USERS });
  await report(c, "u1");
  const item = c.db.data("adminQueue/" + m.queueIdFor(EX));
  assert.deepEqual(item, { type: "report", targetPath: EX, source: "report", reportCount: 1, hidden: false, status: "open", createdAt: NOW, updatedAt: NOW });
  assert.equal(c.messaging.sent.length, 2); // boss (two devices in one send) and boss2
  assert.deepEqual(c.messaging.sent.map((s) => s.tokens.length).sort(), [1, 2]);
});

test("more reports update the same item and do not push again", async () => {
  const c = h.reset({ docs: docs(), users: USERS });
  await report(c, "u1");
  const pushes = c.messaging.sent.length;
  await report(c, "u2");
  await report(c, "u3");
  assert.equal(c.messaging.sent.length, pushes);
  assert.equal(c.db.paths("adminQueue/").length, 1);
  const item = c.db.data("adminQueue/" + m.queueIdFor(EX));
  assert.equal(item.reportCount, 3);
  assert.equal(item.hidden, true);
});

test("the push says nothing about the content, the reporter or the person", async () => {
  const c = h.reset({ docs: docs(), users: USERS });
  await report(c, "u1");
  for (const s of c.messaging.sent) {
    assert.deepEqual(s.notification, { title: "PhysioLens", body: "Something needs review." });
    assert.deepEqual(s.data, { type: "admin_review" });
    const text = JSON.stringify(s);
    for (const secret of ["Sit to stand", "u1", "t1", "e1", "abuse"]) assert.equal(text.includes(secret), false, secret);
  }
});

test("the queue item holds ids and paths only, never the text", async () => {
  const c = h.reset({ docs: docs({ "exercises/e1/comments/c1": { uid: "u2", text: "my knee hurts after surgery", hidden: false } }), users: USERS });
  await report(c, "u1", "exercises/e1/comments/c1");
  const text = JSON.stringify(c.db.data("adminQueue/" + m.queueIdFor("exercises/e1/comments/c1")));
  assert.equal(text.includes("knee"), false);
  assert.equal(text.includes("surgery"), false);
});

test("a verification submission is queued and the admins are pushed once", async () => {
  const c = h.reset({ docs: docs(), users: USERS });
  const deps = { auth: c.auth, messaging: c.messaging };
  assert.equal((await m.enqueueVerification(c.db, deps, "t1", NOW)).created, true);
  assert.equal((await m.enqueueVerification(c.db, deps, "t1", NOW + 1)).created, false);
  assert.deepEqual(c.db.data("adminQueue/verification_t1"), { type: "verification", subjectUid: "t1", status: "open", createdAt: NOW, updatedAt: NOW + 1 });
  assert.equal(c.messaging.sent.length, 2);
});

test("a failing push never stops the report from being handled", async () => {
  const c = h.reset({ docs: docs(), users: USERS });
  c.messaging.sendEachForMulticast = async () => { throw new Error("fcm down"); };
  const out = await report(c, "u1");
  assert.equal(out.queued, true);
  assert.equal(c.db.has("adminQueue/" + m.queueIdFor(EX)), true);
});

test("a dead device token is removed after the push", async () => {
  const c = h.reset({ docs: docs(), users: USERS });
  c.messaging.respond = (msg) => ({
    responses: msg.tokens.map((t) => (t === "tok-2" ? { success: false, error: { code: "messaging/registration-token-not-registered" } } : { success: true })),
    successCount: msg.tokens.length - 1, failureCount: 1,
  });
  await report(c, "u1");
  assert.equal(c.db.has("users/boss/fcmTokens/tok-2"), false);
  assert.equal(c.db.has("users/boss/fcmTokens/tok-1"), true);
});

test("adminUids finds only people with the admin claim", async () => {
  const c = h.reset({ users: USERS });
  assert.deepEqual((await m.adminUids(c.auth)).sort(), ["boss", "boss2"]);
});

// ── listReports.js ──────────────────────────────────────────────────────────

test("listReports shows open items oldest first and the way to decide", async () => {
  const c = h.reset({
    docs: docs({
      "adminQueue/a": { type: "report", targetPath: EX, source: "report", reportCount: 3, hidden: true, status: "open", createdAt: NOW + 5 },
      "adminQueue/b": { type: "verification", subjectUid: "t9", status: "open", createdAt: NOW },
      "adminQueue/c": { type: "report", targetPath: "groups/g/posts/p", source: "filter", reportCount: 0, hidden: true, status: "deleted", createdAt: NOW },
    }),
    users: USERS,
  });
  const out = await list.run(c, {});
  assert.match(out, /2 items waiting/);
  assert.ok(out.indexOf("verification  t9") < out.indexOf("exercises/e1"), "oldest first");
  assert.match(out, /3 reports {2}HIDDEN/);
  assert.doesNotMatch(out, /groups\/g\/posts\/p/, "closed items are not listed");
  assert.match(out, /moderate\.js <path> <restore\|delete>/);
});

test("listReports prints the text of an item only with --show", async () => {
  const c = h.reset({
    docs: docs({
      "exercises/e1/comments/c1": { uid: "u2", text: "  something\n  worrying  ", hidden: true },
      "adminQueue/a": { type: "report", targetPath: "exercises/e1/comments/c1", source: "filter", reportCount: 0, hidden: true, status: "open", createdAt: NOW },
    }),
    users: USERS,
  });
  assert.doesNotMatch(await list.run(c, {}), /worrying/);
  const shown = await list.run(c, { show: true });
  assert.match(shown, /"something worrying"/);
  assert.match(shown, /caught by the word filter/);
});

test("listReports on an empty queue says so, and --json is parseable", async () => {
  const c = h.reset({ users: USERS });
  assert.equal(await list.run(c, {}), "The review queue is empty.");
  assert.deepEqual(JSON.parse(await list.run(c, { json: true })), []);
});

// ── moderate.js ─────────────────────────────────────────────────────────────

test("moderate: arguments are checked", () => {
  assert.deepEqual(moderate.parseArgs([EX, "restore", "--reviewer", "boss"]), { targetPath: EX, action: "restore", reviewer: "boss" });
  for (const argv of [[], [EX], [EX, "restore"], [EX, "ban", "--reviewer", "boss"], ["users/u1", "delete", "--reviewer", "boss"], [EX, "delete", "--reviewer"], [EX, "delete", "--reviewer", "boss", "--force"]]) {
    assert.throws(() => moderate.parseArgs(argv), /Usage|cannot be moderated|must be|needs a value|Unknown option|required/, argv.join(" "));
  }
});

test("moderate restore: a hidden item is shown again and its queue item closed", async () => {
  const c = h.reset({
    docs: docs({ "exercises/e1": { authorUid: "t1", hidden: true, hiddenReason: "report" }, ["adminQueue/" + m.queueIdFor(EX)]: { type: "report", targetPath: EX, status: "open", createdAt: NOW } }),
    users: USERS,
  });
  const out = await moderate.run(c, { targetPath: EX, action: "restore", reviewer: "boss" }, NOW + 9);
  assert.equal(out.action, "restore");
  assert.equal(c.db.data(EX).hidden, false);
  assert.equal(c.db.data("adminQueue/" + m.queueIdFor(EX)).status, "restored");
});

test("moderate: only an administrator may decide", async () => {
  const c = h.reset({ docs: docs(), users: USERS });
  await assert.rejects(moderate.run(c, { targetPath: EX, action: "delete", reviewer: "u1" }), /admin claim/);
  assert.equal(c.db.has(EX), true);
});

test("backfillHidden adds hidden:false only where it is missing, and only with --apply", async () => {
  const backfill = require("../../scripts/admin/backfillHidden");
  const c = h.reset({ docs: {
    "groups/g1": { name: "G" },
    "groups/g1/posts/a": { body: "old" },
    "groups/g1/posts/b": { body: "new", hidden: true },
    "groups/g1/posts/a/replies/r1": { body: "old reply" },
    "groups/g1/posts/b/replies/r2": { body: "new reply", hidden: false },
  } });
  assert.deepEqual(await backfill.run({ db: c.db }, {}), { apply: false, posts: 1, replies: 1 });
  assert.equal("hidden" in c.db.data("groups/g1/posts/a"), false);
  assert.deepEqual(await backfill.run({ db: c.db }, { apply: true }), { apply: true, posts: 1, replies: 1 });
  assert.equal(c.db.data("groups/g1/posts/a").hidden, false);
  assert.equal(c.db.data("groups/g1/posts/b").hidden, true, "a hidden post stays hidden");
  assert.equal(c.db.data("groups/g1/posts/a/replies/r1").hidden, false);
});
