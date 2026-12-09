// Moderation of community content (spec FR-113, SC-018; research R10; contracts/cloud-functions.md).
//
// People can report an exercise, a program, a comment, a group post, a reply or a group member (T164). A report is stored in
// `reports/{reporterUid}_{target with "/" as "~"}` (rules allow one per reporter per target). This module:
//   * hides the target when enough people reported it (one report from a trusted reporter, otherwise
//     three different reporters),
//   * hides new comments, posts and replies that match the blocked-word list,
//   * puts every hidden item in `adminQueue` for a person to review, with an admin push that says nothing
//     about the content (ids and paths only, constitution II),
//   * lets an administrator restore or delete a hidden item (`moderateContent`).
//
// Everything takes the database (and the other services) as arguments, so the tests run against fakes.
const crypto = require("node:crypto");
const { FieldValue } = require("firebase-admin/firestore");
const defaultWords = require("./blockedWords.json");

/** Why a person reported something (data-model.md Report.reason). */
const REPORT_REASONS = Object.freeze(["spam", "abuse", "unsafe_advice", "personal_info", "other"]);

const NOTE_MAX = 300;
const DISTINCT_REPORTERS_TO_HIDE = 3;
const TRUSTED_REPORTS_TO_HIDE = 1;

/** The documents that can be reported, hidden and moderated. Anything else is ignored. */
const TARGET_PATTERNS = Object.freeze([
  /^exercises\/[A-Za-z0-9_-]{1,128}$/,
  /^programs\/[A-Za-z0-9_-]{1,128}$/,
  /^(exercises|programs)\/[A-Za-z0-9_-]{1,128}\/comments\/[A-Za-z0-9_-]{1,128}$/,
  /^groups\/[A-Za-z0-9_-]{1,128}\/posts\/[A-Za-z0-9_-]{1,128}$/,
  /^groups\/[A-Za-z0-9_-]{1,128}\/posts\/[A-Za-z0-9_-]{1,128}\/replies\/[A-Za-z0-9_-]{1,128}$/,
  /^groups\/[A-Za-z0-9_-]{1,128}\/members\/[A-Za-z0-9_-]{1,128}$/,
]);

const isTargetPath = (p) => typeof p === "string" && TARGET_PATTERNS.some((re) => re.test(p));

/**
 * A group membership (T164, FR-113). A reported member is only queued for an administrator: nobody is
 * hidden or removed automatically, because a membership has no content to hide.
 */
const isMemberPath = (p) => /^groups\/[^/]+\/members\/[^/]+$/.test(p);

/** The same id for the same target, so one admin-queue item exists per hidden thing. */
const queueIdFor = (targetPath) => `report_${crypto.createHash("sha1").update(targetPath).digest("hex").slice(0, 24)}`;

// ── Blocked words ───────────────────────────────────────────────────────────

const normalise = (text) => String(text ?? "").toLowerCase().normalize("NFKD").replace(/[̀-ͯ]/g, "")
  .replace(/[^a-z0-9]+/g, " ").trim();

/**
 * The first entry of the list found in [text], or null. Words must match whole words (so "class" is not
 * caught by "ass"); phrases match anywhere. Case, accents and punctuation are ignored.
 */
function blockedWordFilter(text, list = defaultWords) {
  const body = ` ${normalise(text)} `;
  if (body.trim() === "") return null;
  for (const word of list.words || []) {
    const w = normalise(word);
    if (w && body.includes(` ${w} `)) return word;
  }
  for (const phrase of list.phrases || []) {
    const p = normalise(phrase);
    if (p && body.includes(p)) return phrase;
  }
  return null;
}

/** The text a new document carries, by kind: comments use `text`, posts and replies use `body`. */
function textOf(targetPath, data) {
  const kind = targetPath.split("/").slice(-2, -1)[0];
  return kind === "comments" ? data && data.text : data && data.body;
}

// ── Queue and push ──────────────────────────────────────────────────────────

/** Uids of the administrators (custom claim `admin`). The list is small, so a scan of users is fine. */
async function adminUids(auth) {
  const out = [];
  let pageToken;
  do {
    const page = await auth.listUsers(1000, pageToken);
    for (const u of page.users) if (u.customClaims && u.customClaims.admin === true) out.push(u.uid);
    pageToken = page.pageToken;
  } while (pageToken);
  return out;
}

const NEUTRAL_PUSH = Object.freeze({ title: "PhysioLens", body: "Something needs review.", data: { type: "admin_review" } });

/** Sends the neutral push to every device of every administrator. Returns how many deliveries succeeded. */
async function notifyAdmins(db, auth, messaging) {
  let delivered = 0;
  for (const uid of await adminUids(auth)) {
    const tokenDocs = await db.collection(`users/${uid}/fcmTokens`).limit(20).get();
    const tokens = tokenDocs.docs.map((d) => d.id);
    if (tokens.length === 0) continue;
    const result = await messaging.sendEachForMulticast({ notification: { title: NEUTRAL_PUSH.title, body: NEUTRAL_PUSH.body }, data: NEUTRAL_PUSH.data, tokens });
    delivered += result.successCount || 0;
    const dead = tokens.filter((_, i) => {
      const r = result.responses[i];
      return r && !r.success && r.error && ["messaging/registration-token-not-registered", "messaging/invalid-registration-token"].includes(r.error.code);
    });
    await Promise.all(dead.map((t) => db.doc(`users/${uid}/fcmTokens/${t}`).delete()));
  }
  return delivered;
}

/**
 * Creates or refreshes an item in `adminQueue` (ids and paths only: no health content). Returns
 * `created: true` when the item is new, so the admins are pushed once per item, not once per report.
 */
async function enqueue(db, id, fields, now) {
  const ref = db.doc(`adminQueue/${id}`);
  const snap = await ref.get();
  if (snap.exists && snap.get("status") === "open") {
    await ref.update({ ...fields, updatedAt: now });
    return { created: false };
  }
  await ref.set({ ...fields, status: "open", createdAt: now, updatedAt: now });
  return { created: true };
}

/** A therapist verification waiting for review (called after `submitTherapistVerification`). */
async function enqueueVerification(db, { auth, messaging }, uid, now) {
  const { created } = await enqueue(db, `verification_${uid}`, { type: "verification", subjectUid: uid }, now);
  if (created) await notifyAdmins(db, auth, messaging).catch(() => 0);
  return { created };
}

// ── Reports ─────────────────────────────────────────────────────────────────

/** The person who wrote the target (not known for every kind, so null is allowed). */
const authorOf = (data) => (data && (data.authorUid || data.uid)) || null;

/** True for a verified therapist, or the owner of the group the target is in. */
async function isTrustedReporter(db, reporterUid, targetPath) {
  const verification = await db.doc(`therapistVerification/${reporterUid}`).get();
  if (verification.exists && verification.get("status") === "verified") return true;
  const m = /^groups\/([^/]+)\//.exec(targetPath);
  if (m) {
    const group = await db.doc(`groups/${m[1]}`).get();
    if (group.exists && group.get("ownerUid") === reporterUid) return true;
  }
  return false;
}

/**
 * Handles a new report. Counts the different people who reported the target (the author's own
 * report does not count), hides it when the threshold is reached and keeps the admin queue current.
 *
 * Reading of research R10: one report from a *trusted reporter* (a verified therapist or the owner of the
 * group) hides the item at once; anyone else needs three different reporters.
 */
async function onReport(db, report, { auth, messaging, now }) {
  if (!report || !isTargetPath(report.targetPath) || !REPORT_REASONS.includes(report.reason) || typeof report.reporterUid !== "string") {
    return { ignored: "invalid" };
  }
  const targetRef = db.doc(report.targetPath);
  const target = await targetRef.get();
  if (!target.exists) return { ignored: "missing" };

  const author = authorOf(target.data());
  const all = await db.collection("reports").where("targetPath", "==", report.targetPath).get();
  const reporters = new Set(all.docs.map((d) => d.get("reporterUid")).filter((u) => typeof u === "string" && u !== author));
  if (report.reporterUid === author) return { ignored: "own" };

  if (isMemberPath(report.targetPath)) {
    const { created } = await enqueue(db, queueIdFor(report.targetPath), {
      type: "report", targetPath: report.targetPath, source: "report", reportCount: reporters.size, hidden: false,
    }, now);
    if (created) await notifyAdmins(db, auth, messaging).catch(() => 0);
    return { hidden: false, reporters: reporters.size, queued: true };
  }

  const trusted = await isTrustedReporter(db, report.reporterUid, report.targetPath);
  const enough = trusted ? reporters.size >= TRUSTED_REPORTS_TO_HIDE : reporters.size >= DISTINCT_REPORTERS_TO_HIDE;
  let hidden = target.get("hidden") === true;
  if (enough && !hidden) {
    await targetRef.update({ hidden: true, hiddenReason: "report" });
    hidden = true;
  }

  const { created } = await enqueue(db, queueIdFor(report.targetPath), {
    type: "report", targetPath: report.targetPath, source: "report", reportCount: reporters.size, hidden,
  }, now);
  if (created) await notifyAdmins(db, auth, messaging).catch(() => 0);
  return { hidden, reporters: reporters.size, queued: true };
}

// ── Blocked words on new content ────────────────────────────────────────────

/** Hides a new comment, post or reply that matches the blocked-word list and queues it for review. */
async function filterNewContent(db, targetPath, data, { auth, messaging, now, list }) {
  if (!isTargetPath(targetPath) || /^(exercises|programs)\/[^/]+$/.test(targetPath) || isMemberPath(targetPath)) return { ignored: "kind" };
  if (blockedWordFilter(textOf(targetPath, data), list) === null) return { hidden: false };
  await db.doc(targetPath).update({ hidden: true, hiddenReason: "blocked_word" });
  const { created } = await enqueue(db, queueIdFor(targetPath), { type: "report", targetPath, source: "filter", reportCount: 0, hidden: true }, now);
  if (created) await notifyAdmins(db, auth, messaging).catch(() => 0);
  return { hidden: true };
}

// ── Administrator decision ──────────────────────────────────────────────────

/**
 * An administrator's decision on a hidden item: `restore` shows it again, `delete` removes it (and what
 * hangs under it). For a reported member, `restore` keeps them and `delete` removes them from the group
 * (never the group's owner). Either way its reports are cleared and the queue item is closed.
 */
async function moderateContent(db, { targetPath, action }, { adminUid, now }) {
  if (!isTargetPath(targetPath)) return { error: "invalid-target" };
  if (action !== "restore" && action !== "delete") return { error: "invalid-action" };
  const ref = db.doc(targetPath);
  const target = await ref.get();
  const member = isMemberPath(targetPath);
  if (member && action === "delete" && target.exists && target.get("role") === "owner") return { error: "owner" };
  if (action === "restore") {
    if (target.exists && !member) await ref.update({ hidden: false, hiddenReason: FieldValue.delete() });
  } else if (target.exists) {
    await db.recursiveDelete(ref);
  }
  const reports = await db.collection("reports").where("targetPath", "==", targetPath).get();
  await Promise.all(reports.docs.map((d) => d.ref.delete()));
  const queueRef = db.doc(`adminQueue/${queueIdFor(targetPath)}`);
  if ((await queueRef.get()).exists) {
    await queueRef.update({ status: action === "restore" ? "restored" : "deleted", resolvedAt: now, resolvedBy: adminUid });
  }
  return { action, existed: target.exists, reportsCleared: reports.size };
}

module.exports = {
  REPORT_REASONS, NOTE_MAX, DISTINCT_REPORTERS_TO_HIDE, TRUSTED_REPORTS_TO_HIDE, NEUTRAL_PUSH,
  isTargetPath, isMemberPath, queueIdFor, blockedWordFilter, adminUids, notifyAdmins, enqueue, enqueueVerification,
  isTrustedReporter, onReport, filterNewContent, moderateContent,
};
