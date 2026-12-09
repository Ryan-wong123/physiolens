// Retired dance data is closed to the app (T136, research R15 step 4, FR-070).
// Replaces dance-privacy.test.js and the dance cases of firestore-gaps.test.js and
// security.test.js. The dance collections, user subcollections and Storage folders have no
// rule any more, so the default deny applies to everyone, owners included. The migration
// deletes the data; Cloud Functions (Admin SDK) are not bound by these rules.
// Uses the emulator's own project (demo-chorevo) so Storage rules can read Firestore.
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const {
  doc, getDoc, setDoc, updateDoc, deleteDoc, collection, collectionGroup, query, where, getDocs,
} = require("firebase/firestore");
const { ref, uploadBytes, getBytes, listAll, deleteObject } = require("firebase/storage");

let env;
const root = path.join(__dirname, "..");

test.before(async () => {
  env = await initializeTestEnvironment({
    projectId: "demo-chorevo",
    firestore: { rules: fs.readFileSync(path.join(root, "firestore.rules"), "utf8") },
    storage: { rules: fs.readFileSync(path.join(root, "storage.rules"), "utf8") },
  });
});

test.after(async () => {
  await env?.cleanup();
});

const as = (uid) => env.authenticatedContext(uid).firestore();
const anon = () => env.unauthenticatedContext().firestore();
const storageAs = (uid) => env.authenticatedContext(uid).storage();
const now = () => Date.now();

const REWARD_PATHS = [
  "points/current", "sessionRewards/s1", "achievements/current", "streaks/current",
  "streak/current", "weeklyChallenges/2026-W44",
];

test.beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, "users/alice"), { uid: "alice", displayName: "Alice" });
    await setDoc(doc(db, "danceLibrary/pub"), {
      danceId: "pub", educatorUid: "alice", visibility: "public", enabled: true, feedReady: true, title: "Salsa",
    });
    await setDoc(doc(db, "danceLibrary/pub/likes/bob"), { liked: true, uid: "bob" });
    await setDoc(doc(db, "danceLibrary/pub/comments/c1"), { commentId: "c1", uid: "bob", text: "hi" });
    await setDoc(doc(db, "users/alice/danceLearningSessions/s1"), {
      sessionId: "s1", alignmentScore: 0.7, analysis: { danceId: "pub", educatorUid: "alice" },
    });
    for (const p of REWARD_PATHS) await setDoc(doc(db, `users/alice/${p}`), { value: 1 });
    await setDoc(doc(db, "meta/exerciseDiscovery"), { byArea: {} });
  });
});

// ── Firestore ───────────────────────────────────────────────────────────────

test("dances can no longer be read, listed, created, edited or deleted, even by their uploader", async () => {
  for (const uid of ["alice", "bob"]) {
    await assertFails(getDoc(doc(as(uid), "danceLibrary/pub")));
    await assertFails(getDocs(query(collection(as(uid), "danceLibrary"), where("visibility", "==", "public"))));
  }
  await assertFails(getDoc(doc(anon(), "danceLibrary/pub")));
  await assertFails(getDocs(query(collection(as("alice"), "danceLibrary"), where("educatorUid", "==", "alice"))));
  await assertFails(setDoc(doc(as("alice"), "danceLibrary/new1"), {
    danceId: "new1", educatorUid: "alice", title: "x", visibility: "public", createdAt: now(),
  }));
  await assertFails(updateDoc(doc(as("alice"), "danceLibrary/pub"), { title: "Renamed" }));
  await assertFails(deleteDoc(doc(as("alice"), "danceLibrary/pub")));
});

test("likes and comments on dances are closed by path, and the likes query only ever returns your own", async () => {
  await assertFails(getDocs(collection(as("bob"), "danceLibrary/pub/likes")));
  // T166: a like document is readable by the person who gave it, wherever it is (the Liked tab's
  // query cannot be limited by path); nobody else can read it.
  await assertFails(getDoc(doc(as("alice"), "danceLibrary/pub/likes/bob")));
  await assertFails(setDoc(doc(as("bob"), "danceLibrary/pub/likes/bob"), { liked: true, uid: "bob", createdAt: now() }));
  await assertFails(deleteDoc(doc(as("bob"), "danceLibrary/pub/likes/bob")));
  await assertFails(deleteDoc(doc(as("alice"), "danceLibrary/pub/likes/bob")));
  await assertFails(getDocs(collection(as("bob"), "danceLibrary/pub/comments")));
  await assertFails(setDoc(doc(as("bob"), "danceLibrary/pub/comments/c2"), {
    commentId: "c2", uid: "bob", username: "Bob", text: "nice", createdAt: now(),
  }));
  await assertFails(deleteDoc(doc(as("bob"), "danceLibrary/pub/comments/c1")));
  // T166: the collection-group query is open only for the asker's own likes.
  await assertFails(getDocs(query(collectionGroup(as("bob"), "likes"), where("uid", "==", "alice"))));
  await assertFails(getDocs(collectionGroup(as("bob"), "likes")));
});

test("dance practice sessions are closed to their owner and to the dance's creator", async () => {
  await assertFails(getDoc(doc(as("alice"), "users/alice/danceLearningSessions/s1")));
  await assertFails(getDocs(collection(as("alice"), "users/alice/danceLearningSessions")));
  await assertFails(setDoc(doc(as("alice"), "users/alice/danceLearningSessions/s2"), {
    sessionId: "s2", tsStart: 1, tsEnd: 2, durationMs: 1, alignmentScore: 0.5,
  }));
  await assertFails(getDocs(query(collectionGroup(as("alice"), "danceLearningSessions"),
    where("analysis.educatorUid", "==", "alice"))));
});

test("points, session rewards, badges, streaks and weekly challenges are closed, even to their owner", async () => {
  for (const p of REWARD_PATHS) {
    await assertFails(getDoc(doc(as("alice"), `users/alice/${p}`)), p);
    await assertFails(setDoc(doc(as("alice"), `users/alice/${p}`), { value: 999 }), p);
    await assertFails(deleteDoc(doc(as("alice"), `users/alice/${p}`)), p);
    await assertFails(getDoc(doc(as("bob"), `users/alice/${p}`)), p);
  }
});

test("kept data next to the retired paths still works: profile, consistency, friends and meta", async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), "users/alice/consistency/current"), { streak: 2 });
  });
  await assertSucceeds(getDoc(doc(as("alice"), "users/alice")));
  await assertSucceeds(getDoc(doc(as("alice"), "users/alice/consistency/current")));
  await assertSucceeds(setDoc(doc(as("alice"), "users/alice/friends/bob"), { uid: "bob" }));
  await assertSucceeds(getDoc(doc(as("bob"), "meta/exerciseDiscovery")));
  await assertFails(setDoc(doc(as("bob"), "meta/exerciseDiscovery"), { byArea: { knee: 1 } }));
  await assertFails(setDoc(doc(as("bob"), "meta/danceCategories"), { counts: {} }));
});

test("a group post can no longer share a dance, even the poster's own", async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, "groups/g"), {
      id: "g", name: "Crew", nameLower: "crew", description: "", visibility: "public",
      ownerUid: "alice", ownerName: "Alice", createdAt: now(),
    });
    await setDoc(doc(db, "groups/g/members/alice"), { uid: "alice", displayName: "Alice", photoUrl: null, role: "owner", joinedAt: now() });
  });
  const post = { id: "p1", uid: "alice", displayName: "Alice", photoUrl: null, body: "", createdAt: now() };
  await assertFails(setDoc(doc(as("alice"), "groups/g/posts/p1"), { ...post, kind: "dance", danceId: "pub", danceTitle: "Salsa" }));
  // Dance fields are refused on a text post too.
  await assertFails(setDoc(doc(as("alice"), "groups/g/posts/p2"), { ...post, id: "p2", body: "hi", kind: "text", danceId: "pub" }));
  await assertSucceeds(setDoc(doc(as("alice"), "groups/g/posts/p3"), { ...post, id: "p3", body: "hi", kind: "text" }));
});

// ── Storage ─────────────────────────────────────────────────────────────────

test("dance videos, covers and pose templates can't be uploaded, read, listed or deleted", async () => {
  await env.clearStorage();
  const files = {
    "danceVideos/alice/pub.mp4": "video/mp4",
    "danceThumbnails/alice/pub.jpg": "image/jpeg",
    "danceTemplates/alice/pub.json": "application/json",
    "danceTemplates/pub.json": "application/json",
  };
  await env.withSecurityRulesDisabled(async (ctx) => {
    for (const [p, contentType] of Object.entries(files)) {
      await uploadBytes(ref(ctx.storage(), p), new Uint8Array([1]), { contentType });
    }
  });
  for (const [p, contentType] of Object.entries(files)) {
    for (const uid of ["alice", "bob"]) {
      await assertFails(getBytes(ref(storageAs(uid), p)), `${uid} get ${p}`);
    }
    await assertFails(uploadBytes(ref(storageAs("alice"), p.replace("pub", "new")), new Uint8Array([1]), { contentType }), p);
    await assertFails(deleteObject(ref(storageAs("alice"), p)), p);
  }
  for (const folder of ["danceVideos/alice", "danceThumbnails/alice", "danceTemplates/alice", "danceTemplates"]) {
    await assertFails(listAll(ref(storageAs("alice"), folder)), folder);
  }
});
