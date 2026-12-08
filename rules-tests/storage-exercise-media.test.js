// Storage rules for exercise media, approved reference files and therapist
// verification documents (contracts/firestore-access-matrix.md; research R1, R4, R7).
const test = require("node:test");
const fs = require("node:fs");
const path = require("node:path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require("@firebase/rules-unit-testing");
const { doc, setDoc } = require("firebase/firestore");
const { ref, uploadBytes, getBytes, listAll, deleteObject } = require("firebase/storage");

let env;
const root = path.join(__dirname, "..");

// The Storage emulator resolves the cross-service Firestore lookups of
// storage.rules against the project given to `firebase emulators:exec
// --project` (demo-chorevo), so this file must use that project id.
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

test.beforeEach(async () => {
  await env.clearFirestore();
  await env.clearStorage();
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), "exercises/ex1"), { authorUid: "thera", title: "Bridge" });
  });
});

const storageAs = (uid, claims) => env.authenticatedContext(uid, claims).storage();
const anon = () => env.unauthenticatedContext().storage();
const bytes = (n) => new Uint8Array(n);
const MB = 1024 * 1024;
const THERAPIST = { therapist: true };
const video = { contentType: "video/mp4" };
const image = { contentType: "image/jpeg" };
const json = { contentType: "application/json" };

// ── exerciseMedia ───────────────────────────────────────────────────────────

test("a verified therapist uploads demo video and thumbnail into their own folder", async () => {
  const s = storageAs("thera", THERAPIST);
  await assertSucceeds(uploadBytes(ref(s, "exerciseMedia/thera/ex1/demo.mp4"), bytes(8), video));
  await assertSucceeds(uploadBytes(ref(s, "exerciseMedia/thera/ex1/thumb.jpg"), bytes(8), image));
  await assertSucceeds(uploadBytes(ref(s, "exerciseMedia/thera/ex1/cover.webp"), bytes(8), { contentType: "image/webp" }));
});

test("a signed-in user without the therapist claim cannot upload exercise media, whatever their profile role says", async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), "users/fake"), { uid: "fake", displayName: "Fake", role: "THERAPIST" });
  });
  const s = storageAs("fake");
  await assertFails(uploadBytes(ref(s, "exerciseMedia/fake/ex9/demo.mp4"), bytes(8), video));
  await assertFails(uploadBytes(ref(storageAs("fake", { therapist: false }), "exerciseMedia/fake/ex9/demo.mp4"), bytes(8), video));
  await assertFails(uploadBytes(ref(storageAs("fake", { therapist: "true" }), "exerciseMedia/fake/ex9/demo.mp4"), bytes(8), video));
  await assertFails(uploadBytes(ref(storageAs("fake", { admin: true }), "exerciseMedia/fake/ex9/demo.mp4"), bytes(8), video));
});

test("a therapist cannot write into another author's folder, and signed-out users cannot write", async () => {
  await assertFails(uploadBytes(ref(storageAs("other", THERAPIST), "exerciseMedia/thera/ex1/demo.mp4"), bytes(8), video));
  await assertFails(uploadBytes(ref(anon(), "exerciseMedia/thera/ex1/demo.mp4"), bytes(8), video));
});

test("exercise media must have a matching type, file name and size", async () => {
  const s = storageAs("thera", THERAPIST);
  await assertFails(uploadBytes(ref(s, "exerciseMedia/thera/ex1/demo.mp4"), bytes(8), image));
  await assertFails(uploadBytes(ref(s, "exerciseMedia/thera/ex1/thumb.jpg"), bytes(8), video));
  await assertFails(uploadBytes(ref(s, "exerciseMedia/thera/ex1/script.exe"), bytes(8), { contentType: "application/octet-stream" }));
  await assertFails(uploadBytes(ref(s, "exerciseMedia/thera/ex1/bad name.mp4"), bytes(8), video));
  // Images are capped at 5 MB, videos allow more.
  await assertFails(uploadBytes(ref(s, "exerciseMedia/thera/ex1/big.jpg"), bytes(5 * MB + 1), image));
  await assertSucceeds(uploadBytes(ref(s, "exerciseMedia/thera/ex1/ok.jpg"), bytes(5 * MB - 1), image));
  await assertSucceeds(uploadBytes(ref(s, "exerciseMedia/thera/ex1/long.mp4"), bytes(6 * MB), video));
});

test("exercise videos are capped at 100 MB", async () => {
  const s = storageAs("thera", THERAPIST);
  await assertFails(uploadBytes(ref(s, "exerciseMedia/thera/ex1/huge.mp4"), bytes(100 * MB + 1), video));
});

test("exercise media can be read by path only by its author and never listed", async () => {
  await uploadBytes(ref(storageAs("thera", THERAPIST), "exerciseMedia/thera/ex1/demo.mp4"), bytes(8), video);
  await assertSucceeds(getBytes(ref(storageAs("thera"), "exerciseMedia/thera/ex1/demo.mp4")));
  await assertFails(getBytes(ref(storageAs("patient"), "exerciseMedia/thera/ex1/demo.mp4")));
  await assertFails(getBytes(ref(anon(), "exerciseMedia/thera/ex1/demo.mp4")));
  await assertFails(listAll(ref(storageAs("thera"), "exerciseMedia/thera/ex1")));
  await assertFails(listAll(ref(storageAs("patient"), "exerciseMedia/thera/ex1")));
});

// A demo is watchable by whoever can read the exercise (US6, FR-012).
async function seedDemo(exerciseFields, withAccessFor) {
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), "exercises/ex1"), { authorUid: "thera", title: "Bridge", ...exerciseFields });
    if (withAccessFor) await setDoc(doc(ctx.firestore(), `exerciseAccess/ex1_${withAccessFor}`), { exerciseId: "ex1", patientUid: withAccessFor });
  });
  await uploadBytes(ref(storageAs("thera", THERAPIST), "exerciseMedia/thera/ex1/demo.mp4"), bytes(8), video);
}
const demo = (s) => ref(s, "exerciseMedia/thera/ex1/demo.mp4");

test("any signed-in user watches the demo of a public, published, visible exercise; nobody signed out does", async () => {
  await seedDemo({ visibility: "public", status: "published", hidden: false });
  await assertSucceeds(getBytes(demo(storageAs("patient"))));
  await assertFails(getBytes(demo(anon())));
});

test("the demo of a private exercise is watched only with an access record for that patient", async () => {
  await seedDemo({ visibility: "private", status: "published", hidden: false }, "assigned");
  await assertSucceeds(getBytes(demo(storageAs("assigned"))));
  await assertFails(getBytes(demo(storageAs("patient"))));
});

test("the demo of a hidden, draft or missing exercise is not watchable by others", async () => {
  await seedDemo({ visibility: "public", status: "published", hidden: true });
  await assertFails(getBytes(demo(storageAs("patient"))));
  await seedDemo({ visibility: "public", status: "draft", hidden: false });
  await assertFails(getBytes(demo(storageAs("patient"))));
  await env.withSecurityRulesDisabled(async (ctx) => {
    await setDoc(doc(ctx.firestore(), "exercises/ex1"), { authorUid: "thera", visibility: "public", status: "published" });
  });
  // `hidden` absent counts as not hidden.
  await assertSucceeds(getBytes(demo(storageAs("patient"))));
});

test("an author can delete their media even after the claim is gone; others cannot", async () => {
  await uploadBytes(ref(storageAs("thera", THERAPIST), "exerciseMedia/thera/ex1/demo.mp4"), bytes(8), video);
  await assertFails(deleteObject(ref(storageAs("other", THERAPIST), "exerciseMedia/thera/ex1/demo.mp4")));
  await assertSucceeds(deleteObject(ref(storageAs("thera"), "exerciseMedia/thera/ex1/demo.mp4")));
});

// ── exerciseRefs ────────────────────────────────────────────────────────────

test("the author therapist uploads a reference file for their own exercise", async () => {
  await assertSucceeds(uploadBytes(ref(storageAs("thera", THERAPIST), "exerciseRefs/ex1/v1.json"), bytes(64), json));
});

test("a reference file cannot be uploaded by a non-author, a non-therapist or for a missing exercise", async () => {
  await assertFails(uploadBytes(ref(storageAs("other", THERAPIST), "exerciseRefs/ex1/v1.json"), bytes(64), json));
  await assertFails(uploadBytes(ref(storageAs("thera"), "exerciseRefs/ex1/v1.json"), bytes(64), json));
  await assertFails(uploadBytes(ref(storageAs("thera", THERAPIST), "exerciseRefs/missing/v1.json"), bytes(64), json));
  await assertFails(uploadBytes(ref(anon(), "exerciseRefs/ex1/v1.json"), bytes(64), json));
});

test("reference files must be small JSON named by version", async () => {
  const s = storageAs("thera", THERAPIST);
  await assertFails(uploadBytes(ref(s, "exerciseRefs/ex1/v1.json"), bytes(2 * MB), json));
  await assertFails(uploadBytes(ref(s, "exerciseRefs/ex1/v1.json"), bytes(64), { contentType: "text/plain" }));
  await assertFails(uploadBytes(ref(s, "exerciseRefs/ex1/latest.json"), bytes(64), json));
  await assertFails(uploadBytes(ref(s, "exerciseRefs/ex1/v1.txt"), bytes(64), json));
  await assertSucceeds(uploadBytes(ref(s, "exerciseRefs/ex1/v2.json"), bytes(2 * MB - 1), json));
});

test("any signed-in user reads a reference file by path; signed-out users and listings are denied", async () => {
  await uploadBytes(ref(storageAs("thera", THERAPIST), "exerciseRefs/ex1/v1.json"), bytes(64), json);
  await assertSucceeds(getBytes(ref(storageAs("patient"), "exerciseRefs/ex1/v1.json")));
  await assertFails(getBytes(ref(anon(), "exerciseRefs/ex1/v1.json")));
  await assertFails(listAll(ref(storageAs("patient"), "exerciseRefs/ex1")));
});

test("only the exercise author deletes a reference file", async () => {
  await uploadBytes(ref(storageAs("thera", THERAPIST), "exerciseRefs/ex1/v1.json"), bytes(64), json);
  await assertFails(deleteObject(ref(storageAs("patient"), "exerciseRefs/ex1/v1.json")));
  await assertSucceeds(deleteObject(ref(storageAs("thera"), "exerciseRefs/ex1/v1.json")));
});

// ── verification documents ──────────────────────────────────────────────────

test("a user uploads their own verification document as an image or PDF", async () => {
  const s = storageAs("applicant");
  await assertSucceeds(uploadBytes(ref(s, "verification/applicant/licence.pdf"), bytes(8), { contentType: "application/pdf" }));
  await assertSucceeds(uploadBytes(ref(s, "verification/applicant/photo.jpg"), bytes(8), image));
});

test("verification documents have a type and size limit", async () => {
  const s = storageAs("applicant");
  await assertFails(uploadBytes(ref(s, "verification/applicant/a.mp4"), bytes(8), video));
  await assertFails(uploadBytes(ref(s, "verification/applicant/a.txt"), bytes(8), { contentType: "text/plain" }));
  await assertFails(uploadBytes(ref(s, "verification/applicant/big.pdf"), bytes(10 * MB), { contentType: "application/pdf" }));
  await assertFails(uploadBytes(ref(s, "verification/applicant/bad name.pdf"), bytes(8), { contentType: "application/pdf" }));
  await assertSucceeds(uploadBytes(ref(s, "verification/applicant/ok.pdf"), bytes(10 * MB - 1), { contentType: "application/pdf" }));
});

test("verification documents are private: nobody else reads, writes, lists or deletes them", async () => {
  await uploadBytes(ref(storageAs("applicant"), "verification/applicant/licence.pdf"), bytes(8), { contentType: "application/pdf" });
  await assertSucceeds(getBytes(ref(storageAs("applicant"), "verification/applicant/licence.pdf")));
  for (const ctx of [storageAs("other"), storageAs("other", THERAPIST), storageAs("boss", { admin: true }), anon()]) {
    await assertFails(getBytes(ref(ctx, "verification/applicant/licence.pdf")));
    await assertFails(uploadBytes(ref(ctx, "verification/applicant/evil.pdf"), bytes(8), { contentType: "application/pdf" }));
    await assertFails(listAll(ref(ctx, "verification/applicant")));
    await assertFails(deleteObject(ref(ctx, "verification/applicant/licence.pdf")));
  }
});

test("paths without a rule stay closed", async () => {
  await assertFails(uploadBytes(ref(storageAs("thera", THERAPIST), "exerciseMedia/thera/demo.mp4"), bytes(8), video));
  await assertFails(uploadBytes(ref(storageAs("thera", THERAPIST), "somethingElse/thera/a.mp4"), bytes(8), video));
});
