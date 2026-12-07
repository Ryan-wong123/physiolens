// functions/roles.js: custom-claim helpers and the guards callables use.
const test = require("node:test");
const assert = require("node:assert/strict");
const {
  MANAGED_CLAIMS, setClaims, bootstrapAdmin, requireSignedIn, requireAdmin, requireTherapist,
} = require("../roles");

/** Minimal Admin Auth fake that records claim writes. */
function fakeAuth(users = {}) {
  const store = new Map(Object.entries(users).map(([uid, claims]) => [uid, claims]));
  const writes = [];
  return {
    writes,
    claimsOf: (uid) => store.get(uid),
    async getUser(uid) {
      if (!store.has(uid)) throw Object.assign(new Error("no user"), { code: "auth/user-not-found" });
      return { uid, customClaims: store.get(uid) };
    },
    async setCustomUserClaims(uid, claims) {
      writes.push({ uid, claims });
      store.set(uid, claims);
    },
  };
}

const withToken = (token, uid = "u1") => ({ auth: { uid, token } });
const codeOf = (fn) => { try { fn(); } catch (e) { return e.code; } return null; };
const asyncCodeOf = async (p) => { try { await p; } catch (e) { return e.code; } return null; };

test("only the therapist and admin claims are managed", () => {
  assert.deepEqual([...MANAGED_CLAIMS].sort(), ["admin", "therapist"]);
});

test("setClaims adds a claim and keeps unrelated custom claims", async () => {
  const auth = fakeAuth({ u1: { betaTester: true } });
  const result = await setClaims(auth, "u1", { therapist: true });
  assert.deepEqual(result, { betaTester: true, therapist: true });
  assert.deepEqual(auth.claimsOf("u1"), { betaTester: true, therapist: true });
});

test("setClaims removes a claim set to false instead of storing false", async () => {
  const auth = fakeAuth({ u1: { therapist: true, admin: true } });
  const result = await setClaims(auth, "u1", { therapist: false });
  assert.deepEqual(result, { admin: true });
  assert.ok(!("therapist" in auth.claimsOf("u1")));
});

test("setClaims works for a user without any custom claims", async () => {
  const auth = fakeAuth({ u1: undefined });
  assert.deepEqual(await setClaims(auth, "u1", { admin: true }), { admin: true });
});

test("setClaims rejects unknown claim names, non-boolean values and bad input without writing", async () => {
  const auth = fakeAuth({ u1: {} });
  for (const bad of [{ superuser: true }, { therapist: "yes" }, { admin: 1 }, {}, null, [], "admin"]) {
    assert.equal(await asyncCodeOf(setClaims(auth, "u1", bad)), "invalid-argument", JSON.stringify(bad));
  }
  for (const uid of ["", null, undefined, 5]) {
    assert.equal(await asyncCodeOf(setClaims(auth, uid, { admin: true })), "invalid-argument", String(uid));
  }
  assert.equal(auth.writes.length, 0);
});

test("setClaims does not partially apply a change that contains one bad key", async () => {
  const auth = fakeAuth({ u1: {} });
  assert.equal(await asyncCodeOf(setClaims(auth, "u1", { therapist: true, other: true })), "invalid-argument");
  assert.equal(auth.writes.length, 0);
});

test("setClaims surfaces a missing user instead of creating claims", async () => {
  const auth = fakeAuth({});
  await assert.rejects(setClaims(auth, "ghost", { therapist: true }), /no user/);
  assert.equal(auth.writes.length, 0);
});

test("bootstrapAdmin grants admin only, never therapist", async () => {
  const auth = fakeAuth({ owner: {} });
  assert.deepEqual(await bootstrapAdmin(auth, "owner"), { admin: true });
  assert.ok(!("therapist" in auth.claimsOf("owner")));
});

test("requireSignedIn needs an authenticated request", () => {
  assert.equal(codeOf(() => requireSignedIn({})), "unauthenticated");
  assert.equal(codeOf(() => requireSignedIn(undefined)), "unauthenticated");
  assert.equal(requireSignedIn(withToken({}, "abc")), "abc");
});

test("requireAdmin allows only the admin claim", () => {
  assert.equal(codeOf(() => requireAdmin({})), "unauthenticated");
  assert.equal(codeOf(() => requireAdmin(withToken({}))), "permission-denied");
  assert.equal(codeOf(() => requireAdmin(withToken({ therapist: true }))), "permission-denied");
  assert.equal(codeOf(() => requireAdmin(withToken({ admin: "true" }))), "permission-denied");
  assert.equal(requireAdmin(withToken({ admin: true }, "boss")), "boss");
});

test("requireTherapist allows only the therapist claim and ignores a client role field", () => {
  assert.equal(codeOf(() => requireTherapist({})), "unauthenticated");
  assert.equal(codeOf(() => requireTherapist(withToken({}))), "permission-denied");
  assert.equal(codeOf(() => requireTherapist(withToken({ role: "THERAPIST" }))), "permission-denied");
  assert.equal(codeOf(() => requireTherapist(withToken({ admin: true }))), "permission-denied");
  assert.equal(codeOf(() => requireTherapist(withToken({ therapist: 1 }))), "permission-denied");
  assert.equal(requireTherapist(withToken({ therapist: true }, "t1")), "t1");
});
