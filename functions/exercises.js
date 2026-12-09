// Server-maintained fields of therapist-authored exercises and programs
// (contracts/cloud-functions.md: exerciseDerivedFields, exerciseLikeCount / commentCount;
// data-model.md "Content"; spec FR-091, FR-095). Replaces the dance equivalents in
// functions/discovery.js, which stay registered until Phase 13.
//
// Firestore rules are the first line of defence (author fixed, version only increases,
// counters and `hidden` server-only). These functions are the second: they also catch
// writes made with admin credentials and tokens issued before a suspension.

/** Fields whose change on a published exercise is a new version patients are told about. */
const EXERCISE_CONTENT_FIELDS = Object.freeze([
  "title", "bodyArea", "goal", "difficulty", "purpose", "instructions", "commonMistakes",
  "precautions", "demoVideoPath", "thumbPath", "feedbackMode", "referencePath",
]);

const same = (a, b) => JSON.stringify(a === undefined ? null : a) === JSON.stringify(b === undefined ? null : b);

function contentChanged(before, after, fields) {
  return fields.some((f) => !same(before[f], after[f]));
}

const isCount = (v) => Number.isInteger(v) && v >= 0;

/**
 * The field updates that bring an exercise (or program) back in line, or {} when none are
 * needed. `authorStatus` is the author's verification status (null when there is none).
 */
function derivedFieldUpdates(before, after, authorStatus, contentFields = EXERCISE_CONTENT_FIELDS) {
  const updates = {};
  if (typeof after.hidden !== "boolean") updates.hidden = false;
  if (!isCount(after.likeCount)) updates.likeCount = 0;
  if (!isCount(after.commentCount)) updates.commentCount = 0;

  let version = Number.isInteger(after.version) && after.version >= 1 ? after.version : 1;
  if (before) {
    if (before.authorUid !== undefined && after.authorUid !== before.authorUid) updates.authorUid = before.authorUid;
    if (before.createdAt !== undefined && after.createdAt !== before.createdAt) updates.createdAt = before.createdAt;
    const previous = Number.isInteger(before.version) && before.version >= 1 ? before.version : 1;
    if (version < previous) version = previous;
    const wasPublished = before.status === "published";
    if (wasPublished && version === previous && contentChanged(before, after, contentFields)) version = previous + 1;
  }
  if (version !== after.version) updates.version = version;

  // Defence in depth: public published content of an author who is not (or no longer)
  // verified is hidden, even if it got past the rules with a token issued earlier.
  const visibleToAll = after.visibility === "public" && after.status === "published";
  const alreadyHidden = (updates.hidden ?? after.hidden) === true;
  if (visibleToAll && !alreadyHidden && authorStatus !== "verified") {
    updates.hidden = true;
    updates.hiddenReason = authorStatus === "suspended" ? "suspension" : "unverified";
  }
  return updates;
}

/** Fields whose change on a published program is a new version. */
const PROGRAM_CONTENT_FIELDS = Object.freeze([
  "title", "targetAudience", "bodyArea", "durationWeeks", "weeks", "progressionNote",
]);

const MAX_PROGRAM_ITEMS = 200;
const inRange = (v, lo, hi) => Number.isInteger(v) && v >= lo && v <= hi;

/**
 * Checks the nested program schedule that Firestore rules cannot loop over
 * (data-model.md Program.weeks; access matrix: items <= 200 total). Returns the problem
 * codes (no content) and the referenced exercise ids.
 */
function programScheduleProblems(program) {
  const problems = [];
  const exerciseIds = new Set();
  const weeks = Array.isArray(program.weeks) ? program.weeks : null;
  if (!weeks) return { problems: ["weeks"], exerciseIds: [] };
  let items = 0;
  weeks.forEach((week) => {
    if (!week || typeof week !== "object") { problems.push("week"); return; }
    const days = Array.isArray(week.days) ? week.days : null;
    if (!days || days.length > 7) problems.push("days");
    const rest = week.restDays === undefined ? [] : week.restDays;
    if (!Array.isArray(rest) || rest.length > 7 || !rest.every((d) => inRange(d, 0, 6))) problems.push("restDays");
    (days || []).forEach((day) => {
      const list = day && Array.isArray(day.items) ? day.items : null;
      if (!list) { problems.push("items"); return; }
      for (const item of list) {
        items += 1;
        if (!item || typeof item.exerciseId !== "string" || !item.exerciseId || item.exerciseId.length > 128 || item.exerciseId.includes("/")) {
          problems.push("exerciseId");
          continue;
        }
        exerciseIds.add(item.exerciseId);
        if (!inRange(item.exerciseVersion, 1, 1_000_000)) problems.push("exerciseVersion");
        if (!inRange(item.sets, 1, 10)) problems.push("sets");
        if (!inRange(item.reps, 1, 50)) problems.push("reps");
        if (!inRange(item.holdSeconds === undefined ? 0 : item.holdSeconds, 0, 120)) problems.push("holdSeconds");
        if (!Number.isInteger(item.restSeconds === undefined ? 0 : item.restSeconds) || (item.restSeconds || 0) < 0) problems.push("restSeconds");
      }
    });
  });
  if (items > MAX_PROGRAM_ITEMS) problems.push("tooManyItems");
  return { problems: [...new Set(problems)], exerciseIds: [...exerciseIds] };
}

/** Referenced exercise ids that do not exist. */
async function missingExercises(db, ids) {
  if (ids.length === 0) return [];
  const snaps = await db.getAll(...ids.map((id) => db.doc(`exercises/${id}`)));
  return snaps.filter((s) => !s.exists).map((s) => s.id);
}

/**
 * Program updates: the same derived fields as exercises, plus a server check of the
 * schedule. A program whose schedule breaks the limits or names a missing exercise is
 * hidden with reason "invalid" (only its author sees it) until it is fixed.
 */
async function programUpdates(db, before, after, authorStatus) {
  const updates = derivedFieldUpdates(before, after, authorStatus, PROGRAM_CONTENT_FIELDS);
  const { problems, exerciseIds } = programScheduleProblems(after);
  if (problems.length === 0 && (await missingExercises(db, exerciseIds)).length > 0) problems.push("missingExercise");
  const hidden = updates.hidden ?? after.hidden;
  const reason = updates.hiddenReason ?? after.hiddenReason;
  if (problems.length > 0 && hidden !== true) {
    updates.hidden = true;
    updates.hiddenReason = "invalid";
  } else if (problems.length === 0 && hidden === true && reason === "invalid") {
    updates.hidden = false;
    updates.hiddenReason = deleteField();
  }
  return { updates, problems };
}

let fieldValue = null;
function deleteField() {
  if (!fieldValue) fieldValue = require("firebase-admin/firestore").FieldValue;
  return fieldValue.delete();
}

/** Status of a therapist's verification record, or null. */
async function authorVerificationStatus(db, authorUid) {
  if (typeof authorUid !== "string" || !authorUid) return null;
  const snap = await db.doc(`therapistVerification/${authorUid}`).get();
  return snap.exists ? snap.get("status") || null : null;
}

/** Removes an exercise's likes, comments, demo media and reference files after it is deleted. */
async function cleanUpDeletedExercise(db, bucket, exerciseId, before) {
  const parent = db.doc(`exercises/${exerciseId}`);
  await db.recursiveDelete(parent.collection("likes"));
  await db.recursiveDelete(parent.collection("comments"));
  if (typeof before.authorUid === "string" && before.authorUid) {
    await bucket.deleteFiles({ prefix: `exerciseMedia/${before.authorUid}/${exerciseId}/` });
  }
  await bucket.deleteFiles({ prefix: `exerciseRefs/${exerciseId}/` });
}

/** Removes a program's likes and comments after it is deleted. */
async function cleanUpDeletedProgram(db, programId) {
  const parent = db.doc(`programs/${programId}`);
  await db.recursiveDelete(parent.collection("likes"));
  await db.recursiveDelete(parent.collection("comments"));
}

/** Exact like count of an exercise or program (recounted, so replayed events cannot drift). */
async function countLikes(parentRef) {
  const agg = await parentRef.collection("likes").count().get();
  return agg.data().count;
}

/** Comments that are not hidden. A missing `hidden` field counts as visible. */
async function countVisibleComments(parentRef) {
  const comments = parentRef.collection("comments");
  const [all, hidden] = await Promise.all([
    comments.count().get(),
    comments.where("hidden", "==", true).count().get(),
  ]);
  return Math.max(0, all.data().count - hidden.data().count);
}

/** Recounts likes on a like write; rewrites and writes after the parent was deleted do nothing. */
async function refreshLikeCount(db, parentPath, event) {
  if (event.data.before.exists === event.data.after.exists) return null;
  const ref = db.doc(parentPath);
  const parent = await ref.get();
  if (!parent.exists) return null;
  const likeCount = await countLikes(ref);
  if (parent.get("likeCount") !== likeCount) await ref.update({ likeCount });
  return likeCount;
}

/** Recounts comments on any comment write (a hide or un-hide changes the count too). */
async function refreshCommentCount(db, parentPath) {
  const ref = db.doc(parentPath);
  const parent = await ref.get();
  if (!parent.exists) return null;
  const commentCount = await countVisibleComments(ref);
  if (parent.get("commentCount") !== commentCount) await ref.update({ commentCount });
  return commentCount;
}

// ── Discovery (spec FR-111; contracts/cloud-functions.md refreshDiscovery) ────────────────

const DISCOVERY_AREAS = Object.freeze(["KNEE", "HIP", "ANKLE_FOOT", "SHOULDER", "ELBOW_WRIST", "BACK", "NECK", "OTHER"]);
const POPULAR_MAX = 10;

/** Shown to everyone: public, published and not hidden (a missing `hidden` counts as not shown). */
const isDiscoverable = (d) => !!d && d.visibility === "public" && d.status === "published" && d.hidden === false;

function discoverySection(rows) {
  const areas = Object.fromEntries(DISCOVERY_AREAS.map((a) => [a, 0]));
  for (const d of rows) areas[DISCOVERY_AREAS.includes(d.bodyArea) ? d.bodyArea : "OTHER"] += 1;
  const popular = [...rows]
    .sort((a, b) => (Number(b.likeCount) || 0) - (Number(a.likeCount) || 0) || String(a.id).localeCompare(String(b.id)))
    .slice(0, POPULAR_MAX)
    .map((d) => d.id);
  return { total: rows.length, areas, popular };
}

/** The discovery document from public exercises and programs (hidden ones never appear). Rows carry `id`. */
function buildDiscovery(exercises, programs, nowMs) {
  return {
    exercises: discoverySection(exercises.filter(isDiscoverable)),
    programs: discoverySection(programs.filter(isDiscoverable)),
    updatedAt: nowMs,
  };
}

/** Rebuilds `meta/exerciseDiscovery`: counts per body area and the most-liked ids, public items only. */
async function refreshExerciseDiscovery(db, nowMs) {
  const load = async (name) => (await db.collection(name).where("visibility", "==", "public").get())
    .docs.map((d) => ({ id: d.id, ...d.data() }));
  const doc = buildDiscovery(await load("exercises"), await load("programs"), nowMs);
  await db.doc("meta/exerciseDiscovery").set(doc);
  return { exercises: doc.exercises.total, programs: doc.programs.total };
}

module.exports = {
  isDiscoverable,
  buildDiscovery,
  refreshExerciseDiscovery,
  EXERCISE_CONTENT_FIELDS,
  PROGRAM_CONTENT_FIELDS,
  MAX_PROGRAM_ITEMS,
  derivedFieldUpdates,
  programScheduleProblems,
  programUpdates,
  authorVerificationStatus,
  cleanUpDeletedExercise,
  cleanUpDeletedProgram,
  countLikes,
  countVisibleComments,
  refreshLikeCount,
  refreshCommentCount,
};
