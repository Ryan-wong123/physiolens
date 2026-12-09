// T126 (FR-117) and T128 (FR-111): exerciseShare and exercise/program discovery.
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

const idx = h.loadIndex();
const share = require("../exerciseShare");
const content = require("../exercises");

const PUBLIC_EX = { title: "Mini squat", bodyArea: "KNEE", purpose: "Builds the muscles around your knee.", visibility: "public", status: "published", hidden: false, authorUid: "t1", authorUsername: "physio_amy" };
const PUBLIC_PROG = { title: "Knee basics", bodyArea: "KNEE", durationWeeks: 4, targetAudience: "After knee surgery", visibility: "public", status: "published", hidden: false, authorUid: "t1" };
const call = async (path) => {
  const res = h.fakeRes();
  await idx.exerciseShare({ path }, res);
  return res;
};

test("parseShareTarget accepts exercise and program ids and nothing else", () => {
  assert.deepEqual(share.parseShareTarget("/exercise/abc_1-2"), { kind: "exercise", id: "abc_1-2" });
  assert.deepEqual(share.parseShareTarget("/program/p9/"), { kind: "program", id: "p9" });
  for (const bad of ["/exercise/", "/exercise/a/b", "/dance/abc", "/exercise/a b", "/exercise/%2e%2e%2fx", "/exercise/" + "x".repeat(129), "", undefined]) {
    assert.equal(share.parseShareTarget(bad), null, String(bad));
  }
});

test("a public exercise renders its title and area with 200 and security headers", async () => {
  h.reset({ docs: { "exercises/e1": PUBLIC_EX } });
  const res = await call("/exercise/e1");
  assert.equal(res.statusCode, 200);
  assert.match(res.body, /Mini squat/);
  assert.match(res.body, /Knee exercise · Builds the muscles around your knee\./);
  assert.match(res.body, /https:\/\/chorevo-dea05\.web\.app\/exercise\/e1/);
  assert.match(res.body, /id="open"/);
  assert.equal(res.headers["X-Content-Type-Options"], "nosniff");
  assert.equal(res.headers["X-Frame-Options"], "DENY");
});

test("a public program renders with its length and audience", async () => {
  h.reset({ docs: { "programs/p1": PUBLIC_PROG } });
  const res = await call("/program/p1");
  assert.equal(res.statusCode, 200);
  assert.match(res.body, /Knee 4-week programme · After knee surgery/);
});

test("private, draft, hidden and missing items all get the same neutral 404 page", async () => {
  h.reset({ docs: {
    "exercises/priv": { ...PUBLIC_EX, visibility: "private" },
    "exercises/draft": { ...PUBLIC_EX, status: "draft" },
    "exercises/hid": { ...PUBLIC_EX, hidden: true },
    "exercises/nohide": { ...PUBLIC_EX, hidden: undefined },
    "programs/priv": { ...PUBLIC_PROG, visibility: "private" },
  } });
  const bodies = new Set();
  for (const p of ["/exercise/priv", "/exercise/draft", "/exercise/hid", "/exercise/nohide", "/exercise/missing", "/program/priv", "/program/missing"]) {
    const res = await call(p);
    assert.equal(res.statusCode, 404, p);
    assert.doesNotMatch(res.body, /Mini squat|Knee basics|physio_amy/, p);
    assert.doesNotMatch(res.body, /id="open"/, p);
    bodies.add(res.body.replace(/https:\/\/chorevo-dea05\.web\.app\/[^"]*/g, "URL"));
  }
  assert.equal(bodies.size, 1, "an unavailable item looks the same whether it is private or missing");
});

test("a bad path is a neutral 404 and a failing read does not leak anything", async () => {
  const c = h.reset();
  assert.equal((await call("/exercise/a/b")).statusCode, 404);
  c.db.onRead = () => { throw new Error("boom"); };
  const res = await call("/exercise/e1");
  assert.equal(res.statusCode, 404);
  assert.doesNotMatch(res.body, /boom/);
});

test("user-written text is escaped in the page", async () => {
  h.reset({ docs: { "exercises/x": { ...PUBLIC_EX, title: '<script>alert("x")</script>', purpose: "a & b <b>" } } });
  const res = await call("/exercise/x");
  assert.doesNotMatch(res.body, /<script>alert/);
  assert.match(res.body, /&lt;script&gt;/);
});

// ── Discovery ───────────────────────────────────────────────────────────────

test("discovery counts public, published, visible items per body area and lists the most liked", async () => {
  const c = h.reset({ docs: {
    "exercises/a": { ...PUBLIC_EX, likeCount: 5 },
    "exercises/b": { ...PUBLIC_EX, bodyArea: "HIP", likeCount: 9 },
    "exercises/hidden": { ...PUBLIC_EX, hidden: true, likeCount: 99 },
    "exercises/draft": { ...PUBLIC_EX, status: "draft" },
    "exercises/private": { ...PUBLIC_EX, visibility: "private" },
    "exercises/odd": { ...PUBLIC_EX, bodyArea: "WEIRD", likeCount: 1 },
    "programs/p": { ...PUBLIC_PROG, likeCount: 2 },
    "programs/ph": { ...PUBLIC_PROG, hidden: true },
  } });
  const out = await content.refreshExerciseDiscovery(c.db, 123);
  assert.deepEqual(out, { exercises: 3, programs: 1 });
  const doc = c.db.data("meta/exerciseDiscovery");
  assert.equal(doc.updatedAt, 123);
  assert.equal(doc.exercises.areas.KNEE, 1);
  assert.equal(doc.exercises.areas.HIP, 1);
  assert.equal(doc.exercises.areas.OTHER, 1);
  assert.deepEqual(doc.exercises.popular, ["b", "a", "odd"]);
  assert.deepEqual(doc.programs.popular, ["p"]);
  assert.equal(JSON.stringify(doc).includes("hidden"), false);
});

test("discovery with nothing public writes empty lists", async () => {
  const c = h.reset();
  await content.refreshExerciseDiscovery(c.db, 1);
  assert.equal(c.db.data("meta/exerciseDiscovery").exercises.total, 0);
  assert.deepEqual(c.db.data("meta/exerciseDiscovery").programs.popular, []);
});
