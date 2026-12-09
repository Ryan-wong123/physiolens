#!/usr/bin/env node
// Idempotent data backfill, run by the deploy job after functions are deployed. Run from functions/:
//
//   GOOGLE_APPLICATION_CREDENTIALS=<credentials.json> node scripts/backfill.js
//
// It removes email addresses that older app versions stored on profiles. The dance feed backfill
// (derived fields, like counts, meta/danceCategories, like uids) was removed with the dance data
// (T135, research R15). Safe to run more than once.
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { removeProfileEmails } = require("../maintenance");

async function main() {
  initializeApp({ projectId: process.env.GCLOUD_PROJECT || "chorevo-dea05" });
  const db = getFirestore();
  console.log(await removeProfileEmails(db));
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});
