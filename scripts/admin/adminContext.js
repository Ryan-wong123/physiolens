// Shared setup for the owner-run admin scripts in this folder (research R1).
//
// The scripts use the Firebase Admin SDK installed in functions/ (run `npm ci` there
// first) and the project owner's credentials through GOOGLE_APPLICATION_CREDENTIALS.
// They never run from the app or a deployed function. Nothing here holds a secret.
const path = require("node:path");
const { createRequire } = require("node:module");

const functionsDir = path.join(__dirname, "..", "..", "functions");
const requireFromFunctions = createRequire(path.join(functionsDir, "index.js"));

/** Admin SDK services for the project in GCLOUD_PROJECT (default: the app's project). */
function adminServices() {
  const { initializeApp } = requireFromFunctions("firebase-admin/app");
  const { getFirestore } = requireFromFunctions("firebase-admin/firestore");
  const { getAuth } = requireFromFunctions("firebase-admin/auth");
  const { getStorage } = requireFromFunctions("firebase-admin/storage");
  const projectId = process.env.GCLOUD_PROJECT || "chorevo-dea05";
  initializeApp({ projectId });
  // Outside Cloud Functions there is no default bucket, so it is named explicitly and only
  // created when a script needs it (the review and list scripts do not).
  const bucketName = process.env.FIREBASE_STORAGE_BUCKET || `${projectId}.firebasestorage.app`;
  return {
    db: getFirestore(),
    auth: getAuth(),
    get bucket() { return getStorage().bucket(bucketName); },
  };
}

/** The shared verification logic used by the deployed callables. */
function therapistLogic() {
  return require(path.join(functionsDir, "therapist.js"));
}

/** The shared moderation logic used by the deployed functions (reports, blocked words, decisions). */
function moderationLogic() {
  return require(path.join(functionsDir, "moderation.js"));
}

module.exports = { adminServices, therapistLogic, moderationLogic, functionsDir };
