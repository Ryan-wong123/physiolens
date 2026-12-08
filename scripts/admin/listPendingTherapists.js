#!/usr/bin/env node
// Lists therapist verification requests waiting for a decision, oldest first (FR-090, T149).
// Prints the registration body, licence reference and the private document path; it never
// downloads or prints the document itself. Open the document in the Firebase console
// (Storage, verification/<uid>/) while signed in as an owner. See scripts/admin/review-therapist.md.
//
//   node scripts/admin/listPendingTherapists.js [--json]
const { adminServices, therapistLogic } = require("./adminContext");

/** Human-readable lines for the pending list. */
function format(rows) {
  if (rows.length === 0) return "No pending verification requests.";
  const lines = [`${rows.length} pending verification request${rows.length === 1 ? "" : "s"} (oldest first):`];
  for (const r of rows) {
    const when = Number.isFinite(r.submittedAt) ? new Date(r.submittedAt).toISOString() : "unknown time";
    lines.push(`- ${r.uid}  submitted ${when}`);
    lines.push(`    body: ${r.body}`);
    lines.push(`    licence: ${r.licenceRef}`);
    lines.push(`    document: ${r.documentPath || "none"}`);
  }
  lines.push("", "Decide with: node scripts/admin/reviewTherapist.js <uid> <verify|reject> --reviewer <adminUid> [--note \"text\"]");
  return lines.join("\n");
}

async function run({ db }, { json = false } = {}) {
  const rows = await therapistLogic().listPending(db);
  return json ? JSON.stringify(rows, null, 2) : format(rows);
}

if (require.main === module) {
  const args = process.argv.slice(2);
  const unknown = args.filter((a) => a !== "--json");
  if (unknown.length) {
    console.error("Usage: node scripts/admin/listPendingTherapists.js [--json]");
    process.exit(2);
  }
  run(adminServices(), { json: args.includes("--json") })
    .then((text) => console.log(text))
    .catch((err) => {
      console.error(err.code ? `${err.code}: ${err.message}` : err.message || err);
      process.exit(1);
    });
}

module.exports = { run, format };
