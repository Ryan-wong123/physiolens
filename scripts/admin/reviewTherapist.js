#!/usr/bin/env node
// Applies an administrator's decision to a therapist verification request (research R1, FR-090).
// Uses the same logic as the `reviewTherapist` callable (functions/therapist.js): it changes
// the `therapist` custom claim and the status, and on suspend or restore hides or shows the
// therapist's public content. See scripts/admin/review-therapist.md.
//
//   node scripts/admin/reviewTherapist.js <uid> <verify|reject|suspend|restore> --reviewer <adminUid> [--note "text"]
//
// The reviewer must hold the admin claim. The therapist's new claim reaches their app when
// their ID token refreshes (sign out and in, or within an hour).
const { adminServices, therapistLogic } = require("./adminContext");

const USAGE = 'Usage: node scripts/admin/reviewTherapist.js <uid> <verify|reject|suspend|restore> --reviewer <adminUid> [--note "text"]';

/** Parses the command line. Returns { uid, decision, reviewer, note } or throws with a usage message. */
function parseArgs(argv) {
  const positional = [];
  const flags = {};
  for (let i = 0; i < argv.length; i += 1) {
    const a = argv[i];
    if (a === "--reviewer" || a === "--note") {
      if (i + 1 >= argv.length) throw new Error(`${a} needs a value.\n${USAGE}`);
      flags[a.slice(2)] = argv[i + 1];
      i += 1;
    } else if (a.startsWith("--")) {
      throw new Error(`Unknown option ${a}.\n${USAGE}`);
    } else {
      positional.push(a);
    }
  }
  const [uid, decision] = positional;
  if (positional.length !== 2 || !uid || !decision) throw new Error(USAGE);
  if (!Object.prototype.hasOwnProperty.call(therapistLogic().DECISIONS, decision)) {
    throw new Error(`Decision must be verify, reject, suspend or restore.\n${USAGE}`);
  }
  if (!flags.reviewer) throw new Error(`--reviewer <adminUid> is required (it is recorded as reviewerUid).\n${USAGE}`);
  return { uid, decision, reviewer: flags.reviewer, note: flags.note ?? null };
}

/** Runs the decision with the given services. The reviewer must hold the admin claim. */
async function run({ db, auth }, args, nowMs = Date.now()) {
  const reviewer = await auth.getUser(args.reviewer);
  if (!reviewer.customClaims || reviewer.customClaims.admin !== true) {
    throw new Error(`${args.reviewer} does not hold the admin claim (see functions/scripts/bootstrap-admin.js).`);
  }
  const data = { uid: args.uid, decision: args.decision };
  if (args.note !== null) data.note = args.note;
  return therapistLogic().reviewVerification({ db, auth }, args.reviewer, data, nowMs);
}

async function main() {
  let args;
  try {
    args = parseArgs(process.argv.slice(2));
  } catch (err) {
    console.error(err.message);
    process.exit(2);
  }
  const out = await run(adminServices(), args);
  console.log(`${args.uid}: ${out.status}${out.contentChanged ? ` (${out.contentChanged} public items ${args.decision === "suspend" ? "hidden" : "shown again"})` : ""}`);
}

if (require.main === module) {
  main().catch((err) => {
    console.error(err.code ? `${err.code}: ${err.message}` : err.message || err);
    process.exit(1);
  });
}

module.exports = { parseArgs, run, USAGE };
