// Roles and custom claims (specs/001-physio-self-guided-rehab, research R1 and R2).
//
// Authorization never reads a client-written profile field. A verified
// therapist has the custom claim `therapist: true`, an admin has `admin: true`.
// Only Cloud Functions (and the admin bootstrap script) set claims. The claims
// travel in the ID token, so Firestore rules and callable functions can check
// them without a database read.
const { HttpsError } = require("firebase-functions/v2/https");

/** The only claims this module manages. Any other claim on a user is preserved untouched. */
const MANAGED_CLAIMS = Object.freeze(["therapist", "admin"]);

/**
 * Sets the managed claims on a user and keeps every other custom claim.
 *
 * @param {{getUser: Function, setCustomUserClaims: Function}} auth Firebase Admin Auth (or a fake in tests).
 * @param {string} uid The user to change.
 * @param {{therapist?: boolean, admin?: boolean}} changes Only booleans for managed claims are accepted.
 * @returns {Promise<object>} The full claim set after the change.
 */
async function setClaims(auth, uid, changes) {
  if (typeof uid !== "string" || uid.length === 0) {
    throw new HttpsError("invalid-argument", "A user id is required.");
  }
  if (!changes || typeof changes !== "object" || Array.isArray(changes)) {
    throw new HttpsError("invalid-argument", "Claim changes must be an object.");
  }
  const keys = Object.keys(changes);
  if (keys.length === 0) {
    throw new HttpsError("invalid-argument", "No claim changes were given.");
  }
  for (const key of keys) {
    if (!MANAGED_CLAIMS.includes(key)) {
      throw new HttpsError("invalid-argument", `Claim "${key}" cannot be set here.`);
    }
    if (typeof changes[key] !== "boolean") {
      throw new HttpsError("invalid-argument", `Claim "${key}" must be true or false.`);
    }
  }

  const user = await auth.getUser(uid);
  const next = { ...(user.customClaims || {}) };
  for (const key of keys) {
    // A false claim is removed instead of stored, which keeps the token small.
    if (changes[key]) next[key] = true;
    else delete next[key];
  }
  await auth.setCustomUserClaims(uid, next);
  return next;
}

/** Grants the first admin. Run only from the admin bootstrap script by the project owner. */
async function bootstrapAdmin(auth, uid) {
  return setClaims(auth, uid, { admin: true });
}

function tokenOf(request) {
  if (!request || !request.auth) {
    throw new HttpsError("unauthenticated", "Sign in first.");
  }
  return request.auth.token || {};
}

/** Throws unless the caller is signed in. Returns the uid. */
function requireSignedIn(request) {
  tokenOf(request);
  return request.auth.uid;
}

/** Throws unless the caller holds the admin claim. Returns the uid. */
function requireAdmin(request) {
  const token = tokenOf(request);
  if (token.admin !== true) {
    throw new HttpsError("permission-denied", "Administrator access is required.");
  }
  return request.auth.uid;
}

/**
 * Throws unless the caller holds the verified-therapist claim. An admin is not
 * treated as a therapist: publishing and assigning stay tied to a verified person.
 */
function requireTherapist(request) {
  const token = tokenOf(request);
  if (token.therapist !== true) {
    throw new HttpsError("permission-denied", "A verified physiotherapist account is required.");
  }
  return request.auth.uid;
}

module.exports = {
  MANAGED_CLAIMS,
  setClaims,
  bootstrapAdmin,
  requireSignedIn,
  requireAdmin,
  requireTherapist,
};
