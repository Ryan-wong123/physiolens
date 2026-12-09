#!/usr/bin/env node
// One-off (Phase 12): adds `hidden: false` to group posts and replies written before moderation
// existed. The Firestore rules list only items with `hidden == false`, so older items without the field
// would disappear from the app until this has run. Safe to repeat. Dry run unless --apply is given.
//
//   node scripts/admin/backfillHidden.js          (counts what would change)
//   node scripts/admin/backfillHidden.js --apply  (writes it)
const { adminServices } = require("./adminContext");

async function run({ db }, { apply = false } = {}) {
  const missing = (d) => d.get("hidden") === undefined;
  let posts = 0;
  let replies = 0;
  let batch = db.batch();
  let pending = 0;
  const flush = async () => { if (pending > 0) { await batch.commit(); batch = db.batch(); pending = 0; } };
  const mark = async (ref) => {
    if (apply) { batch.update(ref, { hidden: false }); if (++pending >= 400) await flush(); }
  };

  const groups = await db.collection("groups").get();
  for (const g of groups.docs) {
    const postSnap = await g.ref.collection("posts").get();
    for (const p of postSnap.docs) {
      if (missing(p)) { posts += 1; await mark(p.ref); }
      const replySnap = await p.ref.collection("replies").get();
      for (const r of replySnap.docs) if (missing(r)) { replies += 1; await mark(r.ref); }
    }
  }
  await flush();
  return { apply, posts, replies };
}

if (require.main === module) {
  const args = process.argv.slice(2);
  if (args.some((a) => a !== "--apply")) {
    console.error("Usage: node scripts/admin/backfillHidden.js [--apply]");
    process.exit(2);
  }
  run(adminServices(), { apply: args.includes("--apply") })
    .then((r) => console.log(`${r.apply ? "Updated" : "Would update"} ${r.posts} post(s) and ${r.replies} reply(ies).`))
    .catch((err) => { console.error(err.message || err); process.exit(1); });
}

module.exports = { run };
