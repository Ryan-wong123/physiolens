#!/usr/bin/env node
// Grants the admin custom claim to one account. Run once by the project owner,
// from functions/, with owner credentials:
//
//   GOOGLE_APPLICATION_CREDENTIALS=<credentials.json> node scripts/bootstrap-admin.js <uid>
//
// Add --revoke to remove the claim again. The user must sign out and in (or
// refresh their ID token) before the claim shows up. This script never runs
// from the app or from a deployed function.
const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { setClaims, bootstrapAdmin } = require("../roles");

async function main() {
  const args = process.argv.slice(2);
  const revoke = args.includes("--revoke");
  const uid = args.find((a) => !a.startsWith("--"));
  if (!uid) {
    console.error("Usage: node scripts/bootstrap-admin.js <uid> [--revoke]");
    process.exit(2);
  }
  initializeApp({ projectId: process.env.GCLOUD_PROJECT || "chorevo-dea05" });
  const auth = getAuth();
  const claims = revoke ? await setClaims(auth, uid, { admin: false }) : await bootstrapAdmin(auth, uid);
  console.log(`${revoke ? "Revoked" : "Granted"} admin for ${uid}. Claims now: ${JSON.stringify(claims)}`);
}

main().catch((err) => {
  console.error(err.message || err);
  process.exit(1);
});
