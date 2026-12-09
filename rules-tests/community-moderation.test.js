// T117 (US10; FR-110, FR-111, FR-113, FR-114, SC-018; data-model.md Report.reason): reports, the admin
// queue, hidden content, exercise and programme likes and comments, and the opt-in leaderboard.
//
// SC-018 says reported content is hidden within a minute. The function that sets `hidden` is timed in
// functions/test/moderation.test.js; the rules half, tested here, is that once `hidden` is set nobody
// but the author, the person who answers for the place and administrators can read it, immediately.
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const {
  doc, getDoc, setDoc, updateDoc, deleteDoc, collection, query, where, getDocs,
} = require("firebase/firestore");

let env;

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo-community-moderation",
    firestore: { rules: fs.readFileSync(path.join(__dirname, "..", "firestore.rules"), "utf8") },
  });
});
test.after(async () => { await env?.cleanup(); });

const as = (uid, claims) => env.authenticatedContext(uid, claims).firestore();
const anon = () => env.unauthenticatedContext().firestore();
const seed = (p, data) => env.withSecurityRulesDisabled((ctx) => setDoc(doc(ctx.firestore(), p), data));
const now = Date.now();
const ADMIN = { admin: true };
const THERAPIST = { therapist: true };

const exercise = (extra = {}) => ({
  authorUid: "t1", authorUsername: "physio_amy", title: "Mini squat", bodyArea: "KNEE", goal: "strength", difficulty: 1,
  purpose: "Knee strength", instructions: ["Stand"], commonMistakes: [], precautions: ["Stop if sharp pain"],
  feedbackMode: "timer", version: 1, visibility: "public", status: "published", hidden: false, likeCount: 0, commentCount: 0,
  createdAt: now, updatedAt: now, ...extra,
});
const comment = (uid, extra = {}) => ({ id: "c1", uid, username: uid + "_name", text: "Helpful, thank you", hidden: false, createdAt: now, ...extra });
const reportId = (uid, target) => `${uid}_${target.replace(/\//g, "~")}`;
const report = (uid, target, extra = {}) => ({ targetPath: target, reporterUid: uid, reason: "abuse", createdAt: now, ...extra });

test.beforeEach(async () => {
  await env.clearFirestore();
  await seed("users/u1", { uid: "u1", username: "u1_name" });
  await seed("users/u2", { uid: "u2", username: "u2_name" });
  await seed("users/t1", { uid: "t1", username: "physio_amy" });
  await seed("exercises/pub", exercise());
  await seed("exercises/priv", exercise({ visibility: "private" }));
  await seed("exercises/gone", exercise({ hidden: true, hiddenReason: "report" }));
  await seed("programs/prog", { authorUid: "t1", title: "Knee basics", visibility: "public", status: "published", hidden: false, likeCount: 0, commentCount: 0, version: 1, createdAt: now, updatedAt: now });
  await seed("groups/g1", { id: "g1", name: "Knee group", visibility: "public", ownerUid: "owner", createdAt: now });
  await seed("groups/g1/members/owner", { uid: "owner", role: "owner" });
  await seed("groups/g1/members/u1", { uid: "u1", role: "member" });
  await seed("groups/g1/members/u2", { uid: "u2", role: "member" });
  await seed("groups/g1/posts/ok", { id: "ok", uid: "u1", displayName: "u1", body: "Hello", kind: "text", hidden: false, createdAt: now });
  await seed("groups/g1/posts/bad", { id: "bad", uid: "u1", displayName: "u1", body: "Held", kind: "text", hidden: true, hiddenReason: "report", createdAt: now });
  await seed("groups/g1/posts/ok/replies/rok", { id: "rok", postId: "ok", uid: "u2", displayName: "u2", body: "Hi", hidden: false, createdAt: now });
  await seed("groups/g1/posts/ok/replies/rbad", { id: "rbad", postId: "ok", uid: "u2", displayName: "u2", body: "Held", hidden: true, createdAt: now });
});

// ── Reports ─────────────────────────────────────────────────────────────────

test("a signed-in person can report an exercise, programme, comment, post or reply", async () => {
  await seed("exercises/pub/comments/c1", comment("u2"));
  const db = as("u1");
  for (const target of ["exercises/pub", "programs/prog", "exercises/pub/comments/c1", "groups/g1/posts/ok", "groups/g1/posts/ok/replies/rok"]) {
    await assertSucceeds(setDoc(doc(db, "reports/" + reportId("u1", target)), report("u1", target)), target);
  }
});

test("every reason in the list is accepted and anything else is refused (Report.reason)", async () => {
  const db = as("u1");
  for (const reason of ["spam", "abuse", "unsafe_advice", "personal_info", "other"]) {
    await assertSucceeds(setDoc(doc(db, "reports/" + reportId("u1", "exercises/pub")), report("u1", "exercises/pub", { reason })), reason);
    await env.clearFirestore();
    await seed("exercises/pub", exercise());
  }
  for (const reason of ["dislike", "", "ABUSE", 5, null]) {
    await assertFails(setDoc(doc(db, "reports/" + reportId("u1", "exercises/pub")), report("u1", "exercises/pub", { reason })), String(reason));
  }
});

test("a note is optional and at most 300 characters (Report.note)", async () => {
  const db = as("u1");
  await assertSucceeds(setDoc(doc(db, "reports/" + reportId("u1", "exercises/pub")), report("u1", "exercises/pub", { note: "x".repeat(300) })));
  await assertFails(setDoc(doc(db, "reports/" + reportId("u1", "programs/prog")), report("u1", "programs/prog", { note: "x".repeat(301) })));
  await assertFails(setDoc(doc(db, "reports/" + reportId("u1", "programs/prog")), report("u1", "programs/prog", { note: 12 })));
});

test("a report must be in the reporter's name, with the matching id, an existing target and a fresh time", async () => {
  const db = as("u1");
  const id = reportId("u1", "exercises/pub");
  await assertFails(setDoc(doc(db, "reports/" + id), report("u2", "exercises/pub")), "someone else's name");
  await assertFails(setDoc(doc(db, "reports/anything"), report("u1", "exercises/pub")), "wrong id");
  await assertFails(setDoc(doc(db, "reports/" + reportId("u1", "exercises/nope")), report("u1", "exercises/nope")), "target missing");
  await assertFails(setDoc(doc(db, "reports/" + id), report("u1", "exercises/pub", { createdAt: now - 2 * 3600 * 1000 })), "old time");
  await assertFails(setDoc(doc(db, "reports/" + id), { ...report("u1", "exercises/pub"), extra: true }), "extra field");
  await assertFails(setDoc(doc(anon(), "reports/" + id), report("u1", "exercises/pub")), "signed out");
});

test("only the listed kinds of item can be reported (no profiles, no private data)", async () => {
  const db = as("u1");
  for (const target of ["users/u2", "users/u1/painLogs/p1", "groups/g1", "leaderboardStats/u2", "exercises/pub/likes/u2"]) {
    await seed(target, { x: 1 });
    await assertFails(setDoc(doc(db, "reports/" + reportId("u1", target)), report("u1", target)), target);
  }
});

// T164 (FR-113): a member of a group can report another member of the same group.
test("a group member can report another member of the same group, but not themselves", async () => {
  const target = "groups/g1/members/u2";
  await assertSucceeds(setDoc(doc(as("u1"), "reports/" + reportId("u1", target)), report("u1", target)));
  const self = "groups/g1/members/u1";
  await assertFails(setDoc(doc(as("u1"), "reports/" + reportId("u1", self)), report("u1", self)), "self");
});

test("a member report needs the reporter to be in that group and the member to exist", async () => {
  // Outsiders cannot use reports to find out who is in a group.
  const target = "groups/g1/members/u2";
  await assertFails(setDoc(doc(as("t1"), "reports/" + reportId("t1", target)), report("t1", target)), "not a member");
  const missing = "groups/g1/members/nobody";
  await assertFails(setDoc(doc(as("u1"), "reports/" + reportId("u1", missing)), report("u1", missing)), "no such member");
  await assertFails(setDoc(doc(as("u1"), "reports/" + reportId("u1", "groups/g1/members")), report("u1", "groups/g1/members")), "collection");
});

test("the same person cannot report the same item twice, and reports cannot be edited or deleted", async () => {
  const db = as("u1");
  const ref = doc(db, "reports/" + reportId("u1", "exercises/pub"));
  await assertSucceeds(setDoc(ref, report("u1", "exercises/pub")));
  await assertFails(setDoc(ref, report("u1", "exercises/pub", { reason: "spam" })));
  await assertFails(updateDoc(ref, { reason: "spam" }));
  await assertFails(deleteDoc(ref));
});

test("reports are read by administrators only, not even by the reporter", async () => {
  await seed("reports/" + reportId("u1", "exercises/pub"), report("u1", "exercises/pub"));
  const path = "reports/" + reportId("u1", "exercises/pub");
  await assertFails(getDoc(doc(as("u1"), path)));
  await assertFails(getDoc(doc(as("t1", THERAPIST), path)));
  await assertSucceeds(getDoc(doc(as("boss", ADMIN), path)));
  await assertFails(getDocs(collection(as("u1"), "reports")));
});

// ── Admin queue ─────────────────────────────────────────────────────────────

test("the admin queue is readable by administrators and writable by nobody", async () => {
  await seed("adminQueue/a", { type: "report", targetPath: "exercises/pub", status: "open" });
  await assertSucceeds(getDoc(doc(as("boss", ADMIN), "adminQueue/a")));
  await assertSucceeds(getDocs(query(collection(as("boss", ADMIN), "adminQueue"), where("status", "==", "open"))));
  await assertFails(getDoc(doc(as("u1"), "adminQueue/a")));
  await assertFails(getDoc(doc(as("t1", THERAPIST), "adminQueue/a")));
  for (const who of [as("u1"), as("boss", ADMIN)]) {
    await assertFails(setDoc(doc(who, "adminQueue/new"), { type: "report" }));
    await assertFails(updateDoc(doc(who, "adminQueue/a"), { status: "closed" }));
    await assertFails(deleteDoc(doc(who, "adminQueue/a")));
  }
});

// ── Hidden group posts and replies (SC-018, T120) ───────────────────────────

test("a new post or reply cannot be created hidden, and 'hidden' is accepted only as false", async () => {
  const db = as("u1");
  const post = (id, extra = {}) => ({ id, uid: "u1", displayName: "u1", photoUrl: null, body: "Hi", kind: "text", createdAt: now, ...extra });
  await assertSucceeds(setDoc(doc(db, "groups/g1/posts/n1"), post("n1")));
  await assertSucceeds(setDoc(doc(db, "groups/g1/posts/n2"), post("n2", { hidden: false })));
  await assertFails(setDoc(doc(db, "groups/g1/posts/n3"), post("n3", { hidden: true })));
  await assertFails(setDoc(doc(db, "groups/g1/posts/n4"), post("n4", { hidden: false, hiddenReason: "report" })));
  const reply = (id, extra = {}) => ({ id, postId: "ok", uid: "u1", displayName: "u1", photoUrl: null, body: "Hi", createdAt: now, ...extra });
  await assertSucceeds(setDoc(doc(db, "groups/g1/posts/ok/replies/r1"), reply("r1", { hidden: false })));
  await assertFails(setDoc(doc(db, "groups/g1/posts/ok/replies/r2"), reply("r2", { hidden: true })));
});

test("a hidden post is not readable by other members, but is by its author, the group owner and administrators", async () => {
  await assertFails(getDoc(doc(as("u2"), "groups/g1/posts/bad")));
  await assertSucceeds(getDoc(doc(as("u1"), "groups/g1/posts/bad")));
  await assertSucceeds(getDoc(doc(as("owner"), "groups/g1/posts/bad")));
  await assertSucceeds(getDoc(doc(as("boss", ADMIN), "groups/g1/posts/bad")));
  await assertSucceeds(getDoc(doc(as("u2"), "groups/g1/posts/ok")));
});

test("a member's list of posts must ask for visible ones, and then never includes a hidden one", async () => {
  const posts = collection(as("u2"), "groups/g1/posts");
  await assertFails(getDocs(posts));
  const visible = await assertSucceeds(getDocs(query(posts, where("hidden", "==", false))));
  const ids = visible.docs.map((d) => d.id);
  if (!ids.includes("ok") || ids.includes("bad")) throw new Error(`unexpected posts: ${ids}`);
  await assertSucceeds(getDocs(collection(as("owner"), "groups/g1/posts")));
  await assertSucceeds(getDocs(collection(as("boss", ADMIN), "groups/g1/posts")));
});

test("a hidden reply follows the same rule", async () => {
  await assertFails(getDoc(doc(as("u1"), "groups/g1/posts/ok/replies/rbad")));
  await assertSucceeds(getDoc(doc(as("u2"), "groups/g1/posts/ok/replies/rbad")));
  await assertSucceeds(getDoc(doc(as("owner"), "groups/g1/posts/ok/replies/rbad")));
  const replies = collection(as("u1"), "groups/g1/posts/ok/replies");
  await assertFails(getDocs(replies));
  await assertSucceeds(getDocs(query(replies, where("hidden", "==", false))));
});

test("nobody can un-hide a post from the app", async () => {
  await assertFails(updateDoc(doc(as("u1"), "groups/g1/posts/bad"), { hidden: false }));
  await assertFails(updateDoc(doc(as("owner"), "groups/g1/posts/bad"), { hidden: false }));
  await assertFails(updateDoc(doc(as("boss", ADMIN), "groups/g1/posts/bad"), { hidden: false }));
});

// ── Exercise and programme likes ────────────────────────────────────────────

test("anyone signed in can like a public exercise and programme, once, in their own name", async () => {
  await assertSucceeds(setDoc(doc(as("u1"), "exercises/pub/likes/u1"), { uid: "u1", createdAt: now }));
  await assertSucceeds(setDoc(doc(as("u1"), "programs/prog/likes/u1"), { uid: "u1", createdAt: now }));
  await assertFails(setDoc(doc(as("u1"), "exercises/pub/likes/u2"), { uid: "u2", createdAt: now }), "someone else's like");
  await assertFails(setDoc(doc(as("u1"), "exercises/pub/likes/u1"), { uid: "u2", createdAt: now }), "wrong uid in body");
  await assertFails(setDoc(doc(anon(), "exercises/pub/likes/u1"), { uid: "u1", createdAt: now }), "signed out");
});

test("a like on a private or hidden exercise is refused, and likes are not editable", async () => {
  await assertFails(setDoc(doc(as("u1"), "exercises/priv/likes/u1"), { uid: "u1", createdAt: now }));
  await assertFails(setDoc(doc(as("u1"), "exercises/gone/likes/u1"), { uid: "u1", createdAt: now }));
  await assertFails(setDoc(doc(as("u1"), "exercises/missing/likes/u1"), { uid: "u1", createdAt: now }));
  await seed("exercises/pub/likes/u1", { uid: "u1", createdAt: now });
  await assertFails(updateDoc(doc(as("u1"), "exercises/pub/likes/u1"), { createdAt: now + 1 }));
});

test("a person removes their own like and nobody else's", async () => {
  await seed("exercises/pub/likes/u1", { uid: "u1", createdAt: now });
  await assertFails(deleteDoc(doc(as("u2"), "exercises/pub/likes/u1")));
  await assertSucceeds(deleteDoc(doc(as("u1"), "exercises/pub/likes/u1")));
});

test("a private exercise can be liked only by someone with an access record", async () => {
  await seed("exerciseAccess/priv_u1", { patientUid: "u1", therapistUid: "t1" });
  await assertSucceeds(setDoc(doc(as("u1"), "exercises/priv/likes/u1"), { uid: "u1", createdAt: now }));
  await assertFails(setDoc(doc(as("u2"), "exercises/priv/likes/u2"), { uid: "u2", createdAt: now }));
});

// ── Exercise and programme comments ─────────────────────────────────────────

test("a person comments on a public exercise and programme under their own username (FR-110)", async () => {
  await assertSucceeds(setDoc(doc(as("u1"), "exercises/pub/comments/c1"), comment("u1")));
  await assertSucceeds(setDoc(doc(as("u1"), "programs/prog/comments/c2"), comment("u1", { id: "c2" })));
});

test("a comment cannot use another name, another person's uid or a made-up username", async () => {
  const db = as("u1");
  await assertFails(setDoc(doc(db, "exercises/pub/comments/c1"), comment("u1", { username: "physio_amy" })), "impersonation");
  await assertFails(setDoc(doc(db, "exercises/pub/comments/c1"), comment("u2")), "someone else's uid");
  await assertFails(setDoc(doc(db, "exercises/pub/comments/c1"), comment("u1", { displayName: "Real Name" })), "extra field");
  await seed("users/u3", { uid: "u3" }); // no username yet
  await assertFails(setDoc(doc(as("u3"), "exercises/pub/comments/c1"), comment("u3", { username: "" })), "no username");
});

test("a comment is 1 to 1000 characters, never created hidden, id matches, and server fields stay server-side", async () => {
  const db = as("u1");
  await assertSucceeds(setDoc(doc(db, "exercises/pub/comments/c1"), comment("u1", { text: "x".repeat(1000) })));
  await assertFails(setDoc(doc(db, "exercises/pub/comments/c2"), comment("u1", { id: "c2", text: "x".repeat(1001) })));
  await assertFails(setDoc(doc(db, "exercises/pub/comments/c3"), comment("u1", { id: "c3", text: "" })));
  await assertFails(setDoc(doc(db, "exercises/pub/comments/c4"), comment("u1", { id: "c4", hidden: true })));
  await assertFails(setDoc(doc(db, "exercises/pub/comments/c5"), comment("u1", { id: "c5", hiddenReason: "report" })));
  await assertFails(setDoc(doc(db, "exercises/pub/comments/c6"), comment("u1", { id: "other" })));
  await assertFails(setDoc(doc(db, "exercises/pub/comments/c7"), comment("u1", { id: "c7", createdAt: now - 3 * 3600 * 1000 })));
});

test("comments cannot be added to a private, hidden or missing exercise", async () => {
  await assertFails(setDoc(doc(as("u1"), "exercises/priv/comments/c1"), comment("u1")));
  await assertFails(setDoc(doc(as("u1"), "exercises/gone/comments/c1"), comment("u1")));
  await assertFails(setDoc(doc(as("u1"), "exercises/missing/comments/c1"), comment("u1")));
});

test("a comment cannot be edited, and can be deleted by its author, the exercise's author or an administrator", async () => {
  await seed("exercises/pub/comments/c1", comment("u2"));
  await assertFails(updateDoc(doc(as("u2"), "exercises/pub/comments/c1"), { text: "edited" }));
  await assertFails(deleteDoc(doc(as("u1"), "exercises/pub/comments/c1")));
  await assertSucceeds(deleteDoc(doc(as("u2"), "exercises/pub/comments/c1")));
  await seed("exercises/pub/comments/c1", comment("u2"));
  await assertSucceeds(deleteDoc(doc(as("t1"), "exercises/pub/comments/c1")));
  await seed("exercises/pub/comments/c1", comment("u2"));
  await assertSucceeds(deleteDoc(doc(as("boss", ADMIN), "exercises/pub/comments/c1")));
});

test("a hidden comment is readable only by its writer, the exercise's author and administrators (SC-018)", async () => {
  await seed("exercises/pub/comments/h1", comment("u2", { id: "h1", hidden: true, hiddenReason: "report" }));
  await assertFails(getDoc(doc(as("u1"), "exercises/pub/comments/h1")));
  await assertSucceeds(getDoc(doc(as("u2"), "exercises/pub/comments/h1")));
  await assertSucceeds(getDoc(doc(as("t1"), "exercises/pub/comments/h1")));
  await assertSucceeds(getDoc(doc(as("boss", ADMIN), "exercises/pub/comments/h1")));
});

test("a comment list must ask for visible comments and never returns a hidden one", async () => {
  await seed("exercises/pub/comments/v1", comment("u2", { id: "v1" }));
  await seed("exercises/pub/comments/h1", comment("u2", { id: "h1", hidden: true }));
  const comments = collection(as("u1"), "exercises/pub/comments");
  await assertFails(getDocs(comments));
  const snap = await assertSucceeds(getDocs(query(comments, where("hidden", "==", false))));
  const ids = snap.docs.map((d) => d.id);
  if (!ids.includes("v1") || ids.includes("h1")) throw new Error(`unexpected comments: ${ids}`);
  await assertSucceeds(getDocs(collection(as("t1"), "exercises/pub/comments")));
});

test("likes and comments of an exercise cannot change its counters or flags", async () => {
  await assertFails(updateDoc(doc(as("u1"), "exercises/pub"), { likeCount: 99 }));
  await assertFails(updateDoc(doc(as("u1"), "exercises/pub"), { hidden: true }));
  await assertFails(updateDoc(doc(as("t1", THERAPIST), "exercises/pub"), { commentCount: 5 }));
  await assertFails(updateDoc(doc(as("t1", THERAPIST), "exercises/pub"), { hidden: false }));
});

// ── Leaderboard stays opt-in and server-written (FR-114) ────────────────────

test("nobody can write their own leaderboard entry, opted in or not", async () => {
  await seed("users/u1", { uid: "u1", username: "u1_name", leaderboardOptIn: true });
  await assertFails(setDoc(doc(as("u1"), "leaderboardStats/u1"), { uid: "u1", username: "u1_name", streak: 999 }));
  await seed("leaderboardStats/u1", { uid: "u1", username: "u1_name", streak: 2 });
  await assertFails(updateDoc(doc(as("u1"), "leaderboardStats/u1"), { streak: 999 }));
  await assertFails(deleteDoc(doc(as("u1"), "leaderboardStats/u1")));
  await assertSucceeds(getDoc(doc(as("u2"), "leaderboardStats/u1")));
  await assertFails(getDoc(doc(anon(), "leaderboardStats/u1")));
});

test("the opt-in is a boolean the person sets on their own profile only", async () => {
  await assertSucceeds(updateDoc(doc(as("u1"), "users/u1"), { leaderboardOptIn: true }));
  await assertFails(updateDoc(doc(as("u1"), "users/u1"), { leaderboardOptIn: "yes" }));
  await assertFails(updateDoc(doc(as("u2"), "users/u1"), { leaderboardOptIn: true }));
});
