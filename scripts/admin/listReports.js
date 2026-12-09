#!/usr/bin/env node
// Lists the items waiting in the admin review queue (FR-113, T150): reported or filtered comments,
// posts, replies, exercises and programs, and therapist verification requests. Oldest first.
// The queue holds ids and paths only. Add --show to print the text of a reported item so you can
// judge it (this reads the item with your owner credentials; it is not sent anywhere).
//
//   node scripts/admin/listReports.js [--show] [--json]
const { adminServices } = require("./adminContext");

/** The readable text of a reported document, cut short; "" when there is none. */
function excerpt(data) {
  const text = data && (data.text || data.body || data.title || "");
  return String(text).replace(/\s+/g, " ").trim().slice(0, 200);
}

function format(rows) {
  if (rows.length === 0) return "The review queue is empty.";
  const lines = [`${rows.length} item${rows.length === 1 ? "" : "s"} waiting (oldest first):`];
  for (const r of rows) {
    const when = Number.isFinite(r.createdAt) ? new Date(r.createdAt).toISOString() : "unknown time";
    if (r.type === "verification") {
      lines.push(`- verification  ${r.subjectUid}  ${when}`, "    decide with: node scripts/admin/reviewTherapist.js <uid> <verify|reject> --reviewer <adminUid>");
      continue;
    }
    lines.push(`- ${r.targetPath}  ${when}  ${r.source === "filter" ? "caught by the word filter" : `${r.reportCount} report${r.reportCount === 1 ? "" : "s"}`}  ${r.hidden ? "HIDDEN" : "visible"}`);
    if (r.excerpt) lines.push(`    "${r.excerpt}"`);
  }
  lines.push("", "Decide with: node scripts/admin/moderate.js <path> <restore|delete> --reviewer <adminUid>");
  return lines.join("\n");
}

/** Open queue items, oldest first. */
async function run({ db }, { show = false, json = false } = {}) {
  const snap = await db.collection("adminQueue").where("status", "==", "open").get();
  const rows = snap.docs.map((d) => ({ id: d.id, ...d.data() })).sort((a, b) => (a.createdAt || 0) - (b.createdAt || 0));
  if (show) {
    for (const r of rows) {
      if (r.type !== "report" || !r.targetPath) continue;
      const target = await db.doc(r.targetPath).get();
      r.excerpt = target.exists ? excerpt(target.data()) : "(the item no longer exists)";
    }
  }
  return json ? JSON.stringify(rows, null, 2) : format(rows);
}

if (require.main === module) {
  const args = process.argv.slice(2);
  if (args.some((a) => a !== "--show" && a !== "--json")) {
    console.error("Usage: node scripts/admin/listReports.js [--show] [--json]");
    process.exit(2);
  }
  run(adminServices(), { show: args.includes("--show"), json: args.includes("--json") })
    .then((text) => console.log(text))
    .catch((err) => {
      console.error(err.code ? `${err.code}: ${err.message}` : err.message || err);
      process.exit(1);
    });
}

module.exports = { run, format, excerpt };
