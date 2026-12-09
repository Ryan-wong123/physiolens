// Firestore jobs shared by the scheduled function (refreshDiscovery) and the one-off backfill
// script (scripts/backfill.js). The dance feed jobs (refreshAllDances, like-uid backfill,
// category counts) were removed with the dance data (T135, research R15).
const { FieldValue } = require("firebase-admin/firestore");

const BATCH_LIMIT = 400;

/**
 * Removes email addresses that older app versions stored on users/{uid}
 * (profiles are readable by other users; the app now gets the email from
 * Firebase Auth). Idempotent; returns how many profiles were cleaned.
 */
async function removeProfileEmails(db) {
  const snap = await db.collection("users").where("email", "!=", null).get();
  for (let i = 0; i < snap.docs.length; i += BATCH_LIMIT) {
    const batch = db.batch();
    for (const doc of snap.docs.slice(i, i + BATCH_LIMIT)) batch.update(doc.ref, { email: FieldValue.delete() });
    await batch.commit();
  }
  return { profilesWithoutEmail: snap.size };
}

module.exports = { removeProfileEmails };
