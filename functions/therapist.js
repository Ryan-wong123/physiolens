// Therapist verification (specs/001-physio-self-guided-rehab: research R1, spec FR-090,
// contracts/cloud-functions.md, data-model.md "Therapist verification").
//
// A user submits a `pending` request (registration body, licence reference, optional
// private document). An administrator decides with reviewTherapist, which is the only
// writer of the status and of the `therapist` custom claim. Rules and functions trust
// only the claim, never a profile field (research R2).
//
// Retention (constitution II, T151): the uploaded document is deleted as soon as a
// decision is made, and rejected records are deleted 30 days after the decision.
//
// The handlers take their dependencies as arguments so the admin scripts in
// scripts/admin/ use exactly the same logic as the deployed callables.
const { HttpsError } = require("firebase-functions/v2/https");
const { setClaims } = require("./roles");

const STATUSES = Object.freeze(["pending", "verified", "rejected", "suspended"]);
const BODY_MAX = 100;
const LICENCE_MAX = 60;
const NOTE_MAX = 300;
const DAY_MS = 24 * 60 * 60 * 1000;
const REJECTED_RETENTION_MS = 30 * DAY_MS;
const DOCUMENT_NAME = /^[A-Za-z0-9._-]{1,128}$/;

/** decision -> [the status it is allowed from, the status it sets, the therapist claim after it]. */
const DECISIONS = Object.freeze({
  verify: { from: "pending", to: "verified", therapist: true },
  reject: { from: "pending", to: "rejected", therapist: false },
  suspend: { from: "verified", to: "suspended", therapist: false },
  restore: { from: "suspended", to: "verified", therapist: true },
});

/** Marks content hidden because its author was suspended, so a restore un-hides only that. */
const SUSPENSION = "suspension";

function trimmedText(value, max, name) {
  if (typeof value !== "string") throw new HttpsError("invalid-argument", `${name} is required.`);
  const text = value.trim();
  if (text.length === 0 || text.length > max) {
    throw new HttpsError("invalid-argument", `${name} must be 1-${max} characters.`);
  }
  return text;
}

/** A document path is accepted only inside the caller's own private folder. */
function ownDocumentPath(value, uid) {
  if (value === undefined || value === null) return null;
  const prefix = `verification/${uid}/`;
  if (typeof value !== "string" || !value.startsWith(prefix) || !DOCUMENT_NAME.test(value.slice(prefix.length))) {
    throw new HttpsError("invalid-argument", "The document must be in your own verification folder.");
  }
  const name = value.slice(prefix.length);
  if (name === "." || name === ".." || name.includes("..")) {
    throw new HttpsError("invalid-argument", "The document must be in your own verification folder.");
  }
  return value;
}

/**
 * Writes `therapistVerification/{uid}` as a new `pending` request. Status and reviewer
 * fields sent by the caller are ignored. A pending or verified request cannot be
 * replaced (already-exists); a suspended account cannot clear its suspension this way.
 */
async function submitVerification(db, uid, data, nowMs) {
  if (!data || typeof data !== "object") throw new HttpsError("invalid-argument", "Verification details are required.");
  const body = trimmedText(data.body, BODY_MAX, "Registration body");
  const licenceRef = trimmedText(data.licenceRef, LICENCE_MAX, "Licence reference");
  const documentPath = ownDocumentPath(data.documentPath, uid);

  const ref = db.doc(`therapistVerification/${uid}`);
  await db.runTransaction(async (tx) => {
    const current = await tx.get(ref);
    const status = current.exists ? current.get("status") : null;
    if (status === "pending" || status === "verified") {
      throw new HttpsError("already-exists", "A verification request already exists for this account.");
    }
    if (status === "suspended") {
      throw new HttpsError("failed-precondition", "This account is suspended. Contact support.");
    }
    const record = { status: "pending", body, licenceRef, submittedAt: nowMs };
    if (documentPath) record.documentPath = documentPath;
    tx.set(ref, record); // replaces a rejected request completely
  });
  return { status: "pending" };
}

/** Hides (suspend) or un-hides (restore) an author's public exercises and programs. */
async function setPublicContentHidden(db, uid, hide) {
  let changed = 0;
  for (const collection of ["exercises", "programs"]) {
    const snap = await db.collection(collection).where("authorUid", "==", uid).get();
    let batch = db.batch();
    let inBatch = 0;
    for (const doc of snap.docs) {
      const d = doc.data();
      if (hide) {
        if (d.visibility !== "public" || d.hidden === true) continue; // keep moderation hides as they are
        batch.update(doc.ref, { hidden: true, hiddenReason: SUSPENSION });
      } else {
        if (d.hidden !== true || d.hiddenReason !== SUSPENSION) continue;
        batch.update(doc.ref, { hidden: false, hiddenReason: deleteField() });
      }
      changed += 1;
      inBatch += 1;
      if (inBatch === 400) {
        await batch.commit();
        batch = db.batch();
        inBatch = 0;
      }
    }
    if (inBatch > 0) await batch.commit();
  }
  return changed;
}

let fieldValue = null;
function deleteField() {
  if (!fieldValue) fieldValue = require("firebase-admin/firestore").FieldValue;
  return fieldValue.delete();
}

/**
 * Applies an administrator's decision. The claim is changed first, so a failure there
 * leaves the status untouched (no half-verified account); running the same decision
 * again after a later failure is safe.
 */
async function reviewVerification({ db, auth }, reviewerUid, data, nowMs) {
  if (!data || typeof data !== "object") throw new HttpsError("invalid-argument", "A decision is required.");
  const { uid, decision } = data;
  if (typeof uid !== "string" || uid.length === 0 || uid.length > 128) {
    throw new HttpsError("invalid-argument", "A user id is required.");
  }
  const rule = Object.prototype.hasOwnProperty.call(DECISIONS, decision) ? DECISIONS[decision] : null;
  if (!rule) throw new HttpsError("invalid-argument", "Decision must be verify, reject, suspend or restore.");
  let note = null;
  if (data.note !== undefined && data.note !== null) {
    if (typeof data.note !== "string" || data.note.trim().length > NOTE_MAX) {
      throw new HttpsError("invalid-argument", `The note must be at most ${NOTE_MAX} characters.`);
    }
    note = data.note.trim() || null;
  }

  const ref = db.doc(`therapistVerification/${uid}`);
  const snap = await ref.get();
  if (!snap.exists) throw new HttpsError("not-found", "No verification request for this user.");
  const status = snap.get("status");
  if (status !== rule.from) {
    throw new HttpsError("failed-precondition", `Cannot ${decision} a request that is ${STATUSES.includes(status) ? status : "unknown"}.`);
  }

  await setClaims(auth, uid, { therapist: rule.therapist });
  const update = { status: rule.to, reviewedAt: nowMs, reviewerUid };
  if (note) update.reviewNote = note;
  await ref.update(update);

  let contentChanged = 0;
  if (decision === "suspend") contentChanged = await setPublicContentHidden(db, uid, true);
  if (decision === "restore") contentChanged = await setPublicContentHidden(db, uid, false);
  return { status: rule.to, contentChanged };
}

/**
 * True when a pending request was just decided (verified or rejected). Suspend and
 * restore are not decisions about the submitted document.
 */
function becameDecided(before, after) {
  if (!after || !before || before.status !== "pending") return false;
  return after.status === "verified" || after.status === "rejected";
}

/**
 * After a decision: deletes every file under verification/{uid}/ and the stored path.
 * Throws when the files cannot be deleted, so the (retried) event runs again.
 */
async function purgeDecidedDocuments(bucket, ref, uid, before, after) {
  if (!becameDecided(before, after)) return false;
  await bucket.deleteFiles({ prefix: `verification/${uid}/` });
  if (Object.prototype.hasOwnProperty.call(after, "documentPath")) {
    await ref.update({ documentPath: deleteField() });
  }
  return true;
}

/** Deletes rejected records (and leftover files) 30 days after the decision. */
async function purgeRejected(db, bucket, nowMs, { logger } = {}) {
  const snap = await db.collection("therapistVerification").where("status", "==", "rejected").get();
  const out = { purged: 0, failed: 0, skippedWithoutDate: 0 };
  for (const doc of snap.docs) {
    const reviewedAt = doc.get("reviewedAt");
    if (typeof reviewedAt !== "number") {
      out.skippedWithoutDate += 1;
      continue;
    }
    if (nowMs - reviewedAt < REJECTED_RETENTION_MS) continue;
    try {
      await bucket.deleteFiles({ prefix: `verification/${doc.id}/` });
      await doc.ref.delete();
      out.purged += 1;
    } catch (err) {
      out.failed += 1;
      if (logger) logger.warn("Rejected verification purge failed", { uid: doc.id, code: err && err.code });
    }
  }
  return out;
}

/** Pending requests, oldest first, for the admin review script. No document contents. */
async function listPending(db) {
  const snap = await db.collection("therapistVerification").where("status", "==", "pending").get();
  return snap.docs
    .map((d) => ({
      uid: d.id,
      body: d.get("body"),
      licenceRef: d.get("licenceRef"),
      submittedAt: d.get("submittedAt"),
      documentPath: d.get("documentPath") || null,
    }))
    .sort((a, b) => (Number(a.submittedAt) || 0) - (Number(b.submittedAt) || 0));
}

/** How long a document link works. Short: it is opened once, on the reviewer's phone. */
const DOCUMENT_LINK_TTL_MS = 5 * 60 * 1000;

/**
 * A short-lived link to the private document of a request, for an administrator to open
 * (storage.rules lets only the owner read it, so administrators go through this function).
 * Only the path the request itself names, inside that user's own folder, is ever signed.
 */
async function documentLink({ db, bucket }, uid, nowMs) {
  if (typeof uid !== "string" || uid.length === 0 || uid.length > 128) {
    throw new HttpsError("invalid-argument", "A user id is required.");
  }
  const snap = await db.doc(`therapistVerification/${uid}`).get();
  if (!snap.exists) throw new HttpsError("not-found", "No verification request for this user.");
  const path = snap.get("documentPath");
  if (typeof path !== "string" || !path.startsWith(`verification/${uid}/`) || path.includes("..")) {
    throw new HttpsError("not-found", "This request has no document.");
  }
  const expiresAt = nowMs + DOCUMENT_LINK_TTL_MS;
  const [url] = await bucket.file(path).getSignedUrl({ version: "v4", action: "read", expires: expiresAt });
  return { url, expiresAt };
}

module.exports = {
  DOCUMENT_LINK_TTL_MS,
  documentLink,
  STATUSES,
  DECISIONS,
  SUSPENSION,
  REJECTED_RETENTION_MS,
  submitVerification,
  reviewVerification,
  setPublicContentHidden,
  becameDecided,
  purgeDecidedDocuments,
  purgeRejected,
  listPending,
};
