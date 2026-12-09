#!/usr/bin/env node
// Applies an administrator's decision to a hidden item (FR-113, T150): show it again (restore) or
// remove it (delete). It uses the same logic as the `moderateContent` callable
// (functions/moderation.js). Its reports are cleared and the queue item is closed.
//
//   node scripts/admin/moderate.js <path> <restore|delete> --reviewer <adminUid>
//
// <path> is the item's path from the queue, such as exercises/<id>/comments/<id> or groups/<id>/posts/<id>.
// The reviewer must hold the admin claim.
const { adminServices, moderationLogic } = require("./adminContext");

const USAGE = "Usage: node scripts/admin/moderate.js <path> <restore|delete> --reviewer <adminUid>";

function parseArgs(argv) {
  const positional = [];
  let reviewer = null;
  for (let i = 0; i < argv.length; i += 1) {
    const a = argv[i];
    if (a === "--reviewer") {
      if (i + 1 >= argv.length) throw new Error(`--reviewer needs a value.\n${USAGE}`);
      reviewer = argv[i + 1];
      i += 1;
    } else if (a.startsWith("--")) {
      throw new Error(`Unknown option ${a}.\n${USAGE}`);
    } else {
      positional.push(a);
    }
  }
  const [targetPath, action] = positional;
  if (positional.length !== 2) throw new Error(USAGE);
  if (!moderationLogic().isTargetPath(targetPath)) throw new Error(`That path cannot be moderated.\n${USAGE}`);
  if (action !== "restore" && action !== "delete") throw new Error(`Action must be restore or delete.\n${USAGE}`);
  if (!reviewer) throw new Error(`--reviewer <adminUid> is required.\n${USAGE}`);
  return { targetPath, action, reviewer };
}

async function run({ db, auth }, args, nowMs = Date.now()) {
  const reviewer = await auth.getUser(args.reviewer);
  if (!reviewer.customClaims || reviewer.customClaims.admin !== true) {
    throw new Error(`${args.reviewer} does not hold the admin claim (see functions/scripts/bootstrap-admin.js).`);
  }
  return moderationLogic().moderateContent(db, { targetPath: args.targetPath, action: args.action }, { adminUid: args.reviewer, now: nowMs });
}

if (require.main === module) {
  let args;
  try {
    args = parseArgs(process.argv.slice(2));
  } catch (err) {
    console.error(err.message);
    process.exit(2);
  }
  run(adminServices(), args)
    .then((out) => console.log(`${args.targetPath}: ${out.action}${out.existed ? "" : " (the item no longer existed)"}, ${out.reportsCleared} report${out.reportsCleared === 1 ? "" : "s"} cleared`))
    .catch((err) => {
      console.error(err.code ? `${err.code}: ${err.message}` : err.message || err);
      process.exit(1);
    });
}

module.exports = { parseArgs, run, USAGE };
