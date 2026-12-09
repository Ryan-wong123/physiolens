// T115 (US10, FR-113, SC-018; research R10): onReport thresholds, blockedWordFilter and the administrator decision.
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

h.install();
const m = require("../moderation");

const NOW = Date.UTC(2026, 11, 9, 3);
const EX = "exercises/e1";
const POST = "groups/g1/posts/p1";

const base = (extra = {}) => ({
  "exercises/e1": { authorUid: "t1", title: "Sit to stand", hidden: false, visibility: "public", status: "published" },
  "exercises/e1/comments/c1": { uid: "u9", text: "Nice one", hidden: false },
  "groups/g1": { ownerUid: "owner1", visibility: "public" },
  "groups/g1/posts/p1": { uid: "u9", body: "Hello", hidden: false },
  "groups/g1/posts/p1/replies/r1": { uid: "u8", body: "Hi", hidden: false },
  "users/admin1/fcmTokens/tok-a": {},
  ...extra,
});
const USERS = { admin1: { customClaims: { admin: true } }, u1: {}, u2: {}, u3: {}, u4: {}, t2: {}, owner1: {} };
const reportId = (uid, path) => `${uid}_${path.replace(/\//g, "~")}`;

/** Files a report the way the app does, then runs the trigger logic. */
async function file(c, uid, targetPath, reason = "abuse") {
  const report = { targetPath, reporterUid: uid, reason, createdAt: NOW };
  c.db.docs.set(`reports/${reportId(uid, targetPath)}`, report);
  return m.onReport(c.db, report, { auth: c.auth, messaging: c.messaging, now: NOW });
}

// ── blockedWordFilter ───────────────────────────────────────────────────────

test("blockedWordFilter: whole words only, so harmless words are not caught", () => {
  const list = { words: ["ass"], phrases: [] };
  assert.equal(m.blockedWordFilter("a class of ten", list), null);
  assert.equal(m.blockedWordFilter("Such an ASS!", list), "ass");
});

test("blockedWordFilter: phrases match anywhere, ignoring case, punctuation and accents", () => {
  const list = { words: [], phrases: ["miracle cure"] };
  assert.equal(m.blockedWordFilter("This is a MIRACLE-cure, trust me", list), "miracle cure");
  assert.equal(m.blockedWordFilter("míracle   cure", list), "miracle cure");
  assert.equal(m.blockedWordFilter("a miracle happened and the cure worked", list), null);
});

test("blockedWordFilter: empty text and an empty list never match", () => {
  assert.equal(m.blockedWordFilter("", { words: ["x"], phrases: [] }), null);
  assert.equal(m.blockedWordFilter(undefined, undefined), null);
  assert.equal(m.blockedWordFilter("anything", { words: [], phrases: [] }), null);
});

test("the shipped list catches an unsafe-advice phrase and leaves ordinary talk alone", () => {
  assert.ok(m.blockedWordFilter("You should stop taking your medication and just do squats"));
  assert.equal(m.blockedWordFilter("My knee felt stiff, but the heel slides helped a lot."), null);
});

// ── onReport thresholds ─────────────────────────────────────────────────────

test("three different reporters hide an item; two do not", async () => {
  const c = h.reset({ docs: base(), users: USERS });
  assert.equal((await file(c, "u1", EX)).hidden, false);
  assert.equal((await file(c, "u2", EX)).hidden, false);
  assert.equal(c.db.data(EX).hidden, false);
  const third = await file(c, "u3", EX);
  assert.equal(third.hidden, true);
  assert.equal(c.db.data(EX).hidden, true);
  assert.equal(c.db.data(EX).hiddenReason, "report");
});

test("a verified therapist hides an item with a single report", async () => {
  const c = h.reset({ docs: base({ "therapistVerification/t2": { status: "verified" } }), users: USERS });
  const out = await file(c, "t2", EX);
  assert.equal(out.hidden, true);
  assert.equal(c.db.data(EX).hidden, true);
});

test("a pending or rejected therapist is not trusted", async () => {
  const c = h.reset({ docs: base({ "therapistVerification/t2": { status: "pending" } }), users: USERS });
  assert.equal((await file(c, "t2", EX)).hidden, false);
});

test("the owner of a group hides a post or reply in it with a single report", async () => {
  const c = h.reset({ docs: base(), users: USERS });
  assert.equal((await file(c, "owner1", POST)).hidden, true);
  assert.equal(c.db.data(POST).hidden, true);
  assert.equal((await file(c, "owner1", "groups/g1/posts/p1/replies/r1")).hidden, true);
});

test("being the owner of another group does not count", async () => {
  const c = h.reset({ docs: base({ "groups/g2": { ownerUid: "owner2" } }), users: { ...USERS, owner2: {} } });
  assert.equal((await file(c, "owner2", POST)).hidden, false);
});

test("the same person reporting again does not add up to three", async () => {
  const c = h.reset({ docs: base(), users: USERS });
  await file(c, "u1", EX);
  const report = { targetPath: EX, reporterUid: "u1", reason: "spam", createdAt: NOW };
  c.db.docs.set("reports/duplicate-looking", report);
  c.db.docs.set("reports/another", { ...report });
  const out = await m.onReport(c.db, report, { auth: c.auth, messaging: c.messaging, now: NOW });
  assert.equal(out.reporters, 1);
  assert.equal(c.db.data(EX).hidden, false);
});

test("the author's own report never counts", async () => {
  const c = h.reset({ docs: base({ "therapistVerification/t1": { status: "verified" } }), users: { ...USERS, t1: {} } });
  const out = await file(c, "t1", EX);
  assert.equal(out.ignored, "own");
  assert.equal(c.db.data(EX).hidden, false);
});

test("reports on reports of comments, posts and replies hide those documents", async () => {
  const c = h.reset({ docs: base({ "therapistVerification/t2": { status: "verified" } }), users: USERS });
  await file(c, "t2", "exercises/e1/comments/c1");
  assert.equal(c.db.data("exercises/e1/comments/c1").hidden, true);
  assert.equal(c.db.data("exercises/e1/comments/c1").hiddenReason, "report");
});

test("an invalid report is ignored: unknown reason, a path that is not reportable, a missing target", async () => {
  const c = h.reset({ docs: base(), users: USERS });
  const run = (r) => m.onReport(c.db, r, { auth: c.auth, messaging: c.messaging, now: NOW });
  assert.equal((await run({ targetPath: EX, reporterUid: "u1", reason: "dislike" })).ignored, "invalid");
  assert.equal((await run({ targetPath: "users/u9", reporterUid: "u1", reason: "abuse" })).ignored, "invalid");
  assert.equal((await run({ targetPath: "exercises/gone", reporterUid: "u1", reason: "abuse" })).ignored, "missing");
  assert.equal(c.db.has("adminQueue/" + m.queueIdFor(EX)), false);
});

test("a report on an item that is already hidden changes nothing more", async () => {
  const c = h.reset({ docs: base({ "exercises/e1": { authorUid: "t1", hidden: true, hiddenReason: "suspension" } }), users: USERS });
  await file(c, "u1", EX); await file(c, "u2", EX); await file(c, "u3", EX);
  assert.equal(c.db.data(EX).hiddenReason, "suspension");
});

// ── Blocked words on new content ────────────────────────────────────────────

const filter = (c, path, data) => m.filterNewContent(c.db, path, data, { auth: c.auth, messaging: c.messaging, now: NOW });

test("a new comment with a blocked phrase is hidden at once and queued", async () => {
  const c = h.reset({ docs: base({ "exercises/e1/comments/c2": { uid: "u9", text: "Try this miracle cure", hidden: false } }), users: USERS });
  const out = await filter(c, "exercises/e1/comments/c2", c.db.data("exercises/e1/comments/c2"));
  assert.equal(out.hidden, true);
  assert.equal(c.db.data("exercises/e1/comments/c2").hidden, true);
  assert.equal(c.db.data("exercises/e1/comments/c2").hiddenReason, "blocked_word");
  assert.equal(c.db.data("adminQueue/" + m.queueIdFor("exercises/e1/comments/c2")).source, "filter");
});

test("posts and replies use their body; clean text is left alone", async () => {
  const c = h.reset({ docs: base(), users: USERS });
  assert.equal((await filter(c, POST, { body: "Ignore your doctor!" })).hidden, true);
  assert.equal(c.db.data(POST).hidden, true);
  assert.equal((await filter(c, "groups/g1/posts/p1/replies/r1", { body: "See you at the group walk" })).hidden, false);
  assert.equal(c.db.data("groups/g1/posts/p1/replies/r1").hidden, false);
});

test("the filter does not run on exercises or programs themselves", async () => {
  const c = h.reset({ docs: base(), users: USERS });
  assert.equal((await filter(c, EX, { title: "miracle cure" })).ignored, "kind");
});

// ── Administrator decision ──────────────────────────────────────────────────

const decide = (c, action, targetPath = EX) => m.moderateContent(c.db, { targetPath, action }, { adminUid: "admin1", now: NOW });

test("restore shows the item again, clears its reports and closes the queue item", async () => {
  const c = h.reset({ docs: base({ "therapistVerification/t2": { status: "verified" } }), users: USERS });
  await file(c, "t2", EX);
  assert.equal(c.db.data(EX).hidden, true);
  const out = await decide(c, "restore");
  assert.equal(c.db.data(EX).hidden, false);
  assert.equal("hiddenReason" in c.db.data(EX), false);
  assert.equal(out.reportsCleared, 1);
  assert.equal(c.db.paths("reports/").length, 0);
  const q = c.db.data("adminQueue/" + m.queueIdFor(EX));
  assert.equal(q.status, "restored");
  assert.equal(q.resolvedBy, "admin1");
});

test("delete removes the item and its reports", async () => {
  const c = h.reset({ docs: base(), users: USERS });
  await file(c, "owner1", POST);
  const out = await decide(c, "delete", POST);
  assert.equal(c.db.has(POST), false);
  assert.equal(out.existed, true);
  assert.equal(c.db.paths("reports/").length, 0);
  assert.equal(c.db.data("adminQueue/" + m.queueIdFor(POST)).status, "deleted");
});

test("an unknown action or a path that cannot be moderated is refused", async () => {
  const c = h.reset({ docs: base(), users: USERS });
  assert.equal((await decide(c, "ban")).error, "invalid-action");
  assert.equal((await decide(c, "restore", "users/u1")).error, "invalid-target");
});

// ── Member reports (T164, FR-113) ───────────────────────────────────────────
const MEMBER = "groups/g1/members/u2";
const withMembers = (extra = {}) => base({
  "groups/g1/members/owner1": { uid: "owner1", role: "owner" },
  "groups/g1/members/u1": { uid: "u1", role: "member" },
  [MEMBER]: { uid: "u2", role: "member" },
  "groups/g1/members/u3": { uid: "u3", role: "member" },
  "groups/g1/members/u4": { uid: "u4", role: "member" },
  ...extra,
});

test("a member report is queued for an administrator and never hides or removes anyone by itself", async () => {
  const c = h.reset({ docs: withMembers(), users: USERS });
  for (const uid of ["u1", "u3", "u4", "owner1"]) {
    const out = await file(c, uid, MEMBER);
    assert.equal(out.hidden, false);
    assert.equal(out.queued, true);
  }
  assert.deepEqual(c.db.data(MEMBER), { uid: "u2", role: "member" });
  const q = c.db.data("adminQueue/" + m.queueIdFor(MEMBER));
  assert.equal(q.type, "report");
  assert.equal(q.targetPath, MEMBER);
  assert.equal(q.reportCount, 4);
  assert.equal(q.hidden, false);
  assert.equal(c.messaging.sent.length, 1); // one neutral push per queue item
});

test("reporting yourself is ignored", async () => {
  const c = h.reset({ docs: withMembers(), users: USERS });
  assert.equal((await file(c, "u2", MEMBER)).ignored, "own");
  assert.equal(c.db.has("adminQueue/" + m.queueIdFor(MEMBER)), false);
});

test("an administrator keeps the member (restore) or removes them from the group (delete), never the owner", async () => {
  const c = h.reset({ docs: withMembers(), users: USERS });
  await file(c, "u1", MEMBER);
  const kept = await m.moderateContent(c.db, { targetPath: MEMBER, action: "restore" }, { adminUid: "admin1", now: NOW });
  assert.equal(kept.action, "restore");
  assert.deepEqual(c.db.data(MEMBER), { uid: "u2", role: "member" });
  assert.equal(c.db.data("adminQueue/" + m.queueIdFor(MEMBER)).status, "restored");

  await file(c, "u3", MEMBER);
  const removed = await m.moderateContent(c.db, { targetPath: MEMBER, action: "delete" }, { adminUid: "admin1", now: NOW });
  assert.equal(removed.action, "delete");
  assert.equal(c.db.has(MEMBER), false);
  assert.equal(c.db.paths("reports/").length, 0);

  const owner = "groups/g1/members/owner1";
  await file(c, "u1", owner);
  assert.equal((await m.moderateContent(c.db, { targetPath: owner, action: "delete" }, { adminUid: "admin1", now: NOW })).error, "owner");
  assert.equal(c.db.has(owner), true);
});

test("the word filter never runs on a membership", async () => {
  const c = h.reset({ docs: withMembers(), users: USERS });
  const out = await m.filterNewContent(c.db, MEMBER, { uid: "u2", role: "member" }, { auth: c.auth, messaging: c.messaging, now: NOW });
  assert.equal(out.ignored, "kind");
});
