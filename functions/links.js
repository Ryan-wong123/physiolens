// Therapist-patient links and program assignment (specs/001-physio-self-guided-rehab:
// spec FR-100, FR-101, FR-103; research R4, R5; contracts/cloud-functions.md;
// data-model.md "Invite code", "Link", "Access record").
//
// A patient and a therapist are linked only when the patient accepts a code the therapist
// created (no linking by username). Either side may end the link; ending it removes the
// therapist's access at once because the rules and `summaryFromSession` re-check the link.
//
// Handlers take their dependencies as arguments (like therapist.js) so they are tested with
// the in-memory fakes. Error messages are generic: no names, programs or health detail.
const { HttpsError } = require("firebase-functions/v2/https");
const { randomInt, randomUUID } = require("node:crypto");

const DAY_MS = 24 * 60 * 60 * 1000;
const INVITE_LIFETIME_MS = 7 * DAY_MS;
const MAX_OPEN_INVITES = 20;
/** No 0, O, 1, I or L: a code is read out or typed from a screen. */
const CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";
const CODE_LENGTH = 8;
const CATEGORIES = Object.freeze(["adherence", "painTrend", "formQuality", "sessionHistory"]);
const NOTE_MAX = 500;
const MAX_ADJUSTMENTS = 100;
const TITLE_MAX = 80;
const ASSIGNMENT_STATUSES = Object.freeze(["active", "paused", "ended"]);
const START_PAST_DAYS = 30;
const START_FUTURE_DAYS = 90;

const linkId = (therapistUid, patientUid) => `${therapistUid}_${patientUid}`;

/** Upper-cases and strips spaces and dashes; null when the result is not a well-formed code. */
function normaliseCode(value) {
  if (typeof value !== "string") return null;
  const code = value.replace(/[\s-]/g, "").toUpperCase();
  return code.length === CODE_LENGTH && [...code].every((c) => CODE_ALPHABET.includes(c)) ? code : null;
}

function newCode() {
  let out = "";
  for (let i = 0; i < CODE_LENGTH; i++) out += CODE_ALPHABET[randomInt(CODE_ALPHABET.length)];
  return out;
}

async function usernameOf(db, uid) {
  const snap = await db.doc(`users/${uid}`).get();
  const name = snap.exists ? snap.get("username") : null;
  return typeof name === "string" && name ? name : null;
}

// ── Invitation codes ────────────────────────────────────────────────────────

/** A verified therapist creates a 7-day code (at most 20 open at a time). */
async function createInvite(db, therapistUid, now) {
  const mine = await db.collection("therapistInvites").where("therapistUid", "==", therapistUid).limit(200).get();
  const open = mine.docs.filter((d) => !d.get("usedBy") && d.get("expiresAt") > now).length;
  if (open >= MAX_OPEN_INVITES) throw new HttpsError("resource-exhausted", "Too many open invitation codes.");

  const therapistUsername = await usernameOf(db, therapistUid);
  for (let attempt = 0; attempt < 5; attempt++) {
    const code = newCode();
    if ((await db.doc(`therapistInvites/${code}`).get()).exists) continue;
    const expiresAt = now + INVITE_LIFETIME_MS;
    await db.doc(`therapistInvites/${code}`).set({
      therapistUid, therapistUsername, createdAt: now, expiresAt, usedBy: null,
    });
    return { code, expiresAt };
  }
  throw new HttpsError("internal", "Could not create a code. Try again.");
}

function parseChoices(data) {
  const raw = data && data.sharedCategories !== undefined ? data.sharedCategories : {};
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) throw new HttpsError("invalid-argument", "Sharing choices are not valid.");
  const sharedCategories = Object.fromEntries(CATEGORIES.map((c) => [c, false]));
  for (const [key, value] of Object.entries(raw)) {
    if (!CATEGORIES.includes(key) || typeof value !== "boolean") throw new HttpsError("invalid-argument", "Sharing choices are not valid.");
    sharedCategories[key] = value;
  }
  const alertsOptIn = data && data.alertsOptIn !== undefined ? data.alertsOptIn : false;
  if (typeof alertsOptIn !== "boolean") throw new HttpsError("invalid-argument", "Sharing choices are not valid.");
  // Spec 002 FR-026: whether the therapist may use AI on the shared categories. On by default
  // when something is shared (the patient can turn it off), and only possible while something is shared (data-model.md Therapist link.aiNotesAllowed).
  const aiNotesAllowed = data && data.aiNotesAllowed !== undefined ? data.aiNotesAllowed : Object.values(sharedCategories).some(Boolean);
  if (typeof aiNotesAllowed !== "boolean") throw new HttpsError("invalid-argument", "Sharing choices are not valid.");
  if (aiNotesAllowed && !Object.values(sharedCategories).some(Boolean)) {
    throw new HttpsError("invalid-argument", "Sharing choices are not valid.");
  }
  return { sharedCategories, alertsOptIn, aiNotesAllowed };
}

/**
 * The patient accepts a code with the categories they choose to share (default none),
 * whether to alert the therapist about severe pain (default off) and whether the therapist may
 * use AI on what is shared (default off; spec 002 FR-026). The link is active at once.
 */
async function acceptInvite(db, patientUid, data, now) {
  const code = normaliseCode(data && data.code);
  if (!code) throw new HttpsError("not-found", "That code was not found.");
  const choices = parseChoices(data);

  const inviteRef = db.doc(`therapistInvites/${code}`);
  const patientUsername = await usernameOf(db, patientUid);
  return db.runTransaction(async (tx) => {
    const invite = await tx.get(inviteRef);
    if (!invite.exists) throw new HttpsError("not-found", "That code was not found.");
    const { therapistUid, therapistUsername } = invite.data();
    if (invite.get("usedBy") || !(invite.get("expiresAt") > now)) {
      throw new HttpsError("failed-precondition", "That code has expired or was already used.");
    }
    if (therapistUid === patientUid) throw new HttpsError("invalid-argument", "You cannot link with yourself.");

    const verification = await tx.get(db.doc(`therapistVerification/${therapistUid}`));
    if (!verification.exists || verification.get("status") !== "verified") {
      throw new HttpsError("failed-precondition", "That code has expired or was already used.");
    }
    const id = linkId(therapistUid, patientUid);
    const existing = await tx.get(db.doc(`therapistLinks/${id}`));
    if (existing.exists && existing.get("status") === "active") {
      throw new HttpsError("already-exists", "You are already linked with this physiotherapist.");
    }

    tx.update(inviteRef, { usedBy: patientUid, usedAt: now });
    tx.set(db.doc(`therapistLinks/${id}`), {
      therapistUid, patientUid, status: "active",
      sharedCategories: choices.sharedCategories, alertsOptIn: choices.alertsOptIn, aiNotesAllowed: choices.aiNotesAllowed,
      therapistUsername: therapistUsername || null, patientUsername,
      createdAt: now, endedAt: null, endedBy: null,
    });
    return { linkId: id };
  });
}

// ── Assignments ─────────────────────────────────────────────────────────────

async function requireActiveLink(db, therapistUid, patientUid) {
  if (typeof patientUid !== "string" || !patientUid) throw new HttpsError("invalid-argument", "A patient is required.");
  const snap = await db.doc(`therapistLinks/${linkId(therapistUid, patientUid)}`).get();
  if (!snap.exists || snap.get("status") !== "active") throw new HttpsError("permission-denied", "You are not linked with this patient.");
  return snap.data();
}

const inRange = (v, lo, hi) => Number.isInteger(v) && v >= lo && v <= hi;

function parseNote(value) {
  if (value === undefined || value === null) return null;
  if (typeof value !== "string") throw new HttpsError("invalid-argument", "The note is not valid.");
  const note = value.trim();
  if (note.length > NOTE_MAX) throw new HttpsError("invalid-argument", "The note is too long.");
  return note || null;
}

/**
 * Applies per-patient adjustments to a copy of the weeks. Adjustment shapes:
 * `{week, day, exerciseId, sets?, reps?, holdSeconds?, restSeconds?}` changes one item and
 * `{week, restDays: [0-6, ...]}` replaces the rest weekdays of a week (0 = Monday).
 * The same limits as program authoring apply (sets 1-10, reps 1-50, hold 0-120 s, rest 0-600 s).
 */
function applyAdjustments(weeks, adjustments) {
  const out = structuredClone(weeks);
  if (adjustments === undefined || adjustments === null) return out;
  if (!Array.isArray(adjustments) || adjustments.length > MAX_ADJUSTMENTS) throw new HttpsError("invalid-argument", "The adjustments are not valid.");
  const bad = () => new HttpsError("invalid-argument", "The adjustments are not valid.");
  for (const adj of adjustments) {
    if (!adj || typeof adj !== "object" || !Number.isInteger(adj.week) || !out[adj.week]) throw bad();
    const week = out[adj.week];
    if (adj.restDays !== undefined) {
      if (!Array.isArray(adj.restDays) || adj.restDays.length > 7 || !adj.restDays.every((d) => inRange(d, 0, 6))) throw bad();
      week.restDays = [...new Set(adj.restDays)].sort();
    }
    if (adj.day === undefined && adj.exerciseId === undefined) continue;
    const day = Number.isInteger(adj.day) && Array.isArray(week.days) ? week.days[adj.day] : null;
    const item = day && Array.isArray(day.items) ? day.items.find((i) => i.exerciseId === adj.exerciseId) : null;
    if (!item) throw bad();
    if (adj.sets !== undefined) { if (!inRange(adj.sets, 1, 10)) throw bad(); item.sets = adj.sets; }
    if (adj.reps !== undefined) { if (!inRange(adj.reps, 1, 50)) throw bad(); item.reps = adj.reps; }
    if (adj.holdSeconds !== undefined) { if (!inRange(adj.holdSeconds, 0, 120)) throw bad(); item.holdSeconds = adj.holdSeconds; }
    if (adj.restSeconds !== undefined) { if (!inRange(adj.restSeconds, 0, 600)) throw bad(); item.restSeconds = adj.restSeconds; }
  }
  return out;
}

const dateKey = (ms) => new Date(ms).toISOString().slice(0, 10);

function parseStartDate(value, now) {
  if (value === undefined || value === null) return dateKey(now);
  if (typeof value !== "string" || !/^\d{4}-\d{2}-\d{2}$/.test(value)) throw new HttpsError("invalid-argument", "The start date is not valid.");
  const ms = Date.parse(`${value}T00:00:00Z`);
  if (Number.isNaN(ms) || dateKey(ms) !== value) throw new HttpsError("invalid-argument", "The start date is not valid.");
  if (ms < now - START_PAST_DAYS * DAY_MS - DAY_MS || ms > now + START_FUTURE_DAYS * DAY_MS) {
    throw new HttpsError("invalid-argument", "The start date is out of range.");
  }
  return value;
}

/** Everything in a program the patient needs, copied so later edits cannot change the plan silently (R5). */
async function snapshotExerciseTitles(db, weeks) {
  const ids = [...new Set(weeks.flatMap((w) => (w.days || []).flatMap((d) => (d.items || []).map((i) => i.exerciseId))))];
  const titles = {};
  for (const id of ids) {
    const snap = await db.doc(`exercises/${id}`).get();
    if (!snap.exists) throw new HttpsError("failed-precondition", "The program needs an exercise that no longer exists.");
    const title = snap.get("title");
    titles[id] = typeof title === "string" ? title.slice(0, TITLE_MAX) : "Exercise";
  }
  return titles;
}

/**
 * Assigns one of the therapist's published programs to a linked patient. The patient has one
 * open program at a time, so the patient's other open programs are ended (they stay as history).
 */
async function assignProgram(db, therapistUid, data, now) {
  const patientUid = data && data.patientUid;
  await requireActiveLink(db, therapistUid, patientUid);
  const programId = data && data.programId;
  if (typeof programId !== "string" || !programId) throw new HttpsError("invalid-argument", "A program is required.");
  const note = parseNote(data.note);
  const startDate = parseStartDate(data.startDate, now);

  const programSnap = await db.doc(`programs/${programId}`).get();
  if (!programSnap.exists || programSnap.get("authorUid") !== therapistUid || programSnap.get("status") !== "published") {
    throw new HttpsError("not-found", "That program is not available to assign.");
  }
  const program = programSnap.data();
  const weeks = applyAdjustments(program.weeks || [], data.adjustments);
  const exerciseTitles = await snapshotExerciseTitles(db, weeks);

  const open = await db.collection(`users/${patientUid}/enrollments`).get();
  const enrollmentId = randomUUID();
  const base = `users/${patientUid}/enrollments`;
  for (const d of open.docs) {
    if (d.get("status") === "active" || d.get("status") === "paused") await d.ref.update({ status: "ended", updatedAt: now });
  }
  const programTitle = String(program.title || "").slice(0, TITLE_MAX);
  await db.doc(`${base}/${enrollmentId}`).set({
    programId, programVersion: program.version, programTitle,
    source: "therapist", assignedBy: therapistUid, assignedByUsername: await usernameOf(db, therapistUid), therapistNote: note,
    durationWeeks: program.durationWeeks, weeks, exerciseTitles, startDate, status: "active",
    assignmentVersion: 1, createdAt: now, updatedAt: now,
  });
  // The therapist cannot read the patient's enrollments, so the link carries what they need to
  // follow up: which assignment is current and its state (no schedule, no health data).
  await db.doc(`therapistLinks/${linkId(therapistUid, patientUid)}`).update({
    assignment: { enrollmentId, programId, programTitle, startDate, status: "active", assignmentVersion: 1, note, updatedAt: now },
  });
  return { enrollmentId };
}

/** The therapist changes an assigned plan: adjustments, note and/or status. Records a new assignment version. */
async function updateAssignment(db, therapistUid, data, now) {
  const patientUid = data && data.patientUid;
  await requireActiveLink(db, therapistUid, patientUid);
  const enrollmentId = data && data.enrollmentId;
  if (typeof enrollmentId !== "string" || !enrollmentId || enrollmentId.includes("/")) throw new HttpsError("invalid-argument", "An assignment is required.");
  if (data.adjustments === undefined && data.note === undefined && data.status === undefined) {
    throw new HttpsError("invalid-argument", "Nothing to change.");
  }
  if (data.status !== undefined && !ASSIGNMENT_STATUSES.includes(data.status)) throw new HttpsError("invalid-argument", "The status is not valid.");
  const note = data.note === undefined ? undefined : parseNote(data.note);

  const ref = db.doc(`users/${patientUid}/enrollments/${enrollmentId}`);
  const snap = await ref.get();
  if (!snap.exists || snap.get("source") !== "therapist" || snap.get("assignedBy") !== therapistUid) {
    throw new HttpsError("permission-denied", "You are not linked with this patient.");
  }
  const current = snap.data();
  if (current.status === "ended" || current.status === "completed") throw new HttpsError("failed-precondition", "This assignment has ended.");

  const updates = { updatedAt: now, assignmentVersion: (Number.isInteger(current.assignmentVersion) ? current.assignmentVersion : 1) + 1 };
  if (data.adjustments !== undefined) updates.weeks = applyAdjustments(current.weeks || [], data.adjustments);
  if (note !== undefined) updates.therapistNote = note;
  if (data.status !== undefined) updates.status = data.status;
  await ref.update(updates);
  const linkRef = db.doc(`therapistLinks/${linkId(therapistUid, patientUid)}`);
  const linkSnap = await linkRef.get();
  const shown = linkSnap.get("assignment");
  if (shown && shown.enrollmentId === enrollmentId) {
    await linkRef.update({
      assignment: {
        ...shown, status: updates.status ?? shown.status, assignmentVersion: updates.assignmentVersion,
        note: note === undefined ? shown.note ?? null : note, updatedAt: now,
      },
    });
  }
  return { assignmentVersion: updates.assignmentVersion };
}

// ── Access records (R4) ─────────────────────────────────────────────────────

const OPEN = new Set(["active", "paused"]);

/** The program and exercise ids a therapist enrollment makes readable. */
function contentOf(enrollment) {
  const exerciseIds = new Set();
  (enrollment.weeks || []).forEach((w) => (w.days || []).forEach((d) => (d.items || []).forEach((i) => exerciseIds.add(i.exerciseId))));
  return { programId: enrollment.programId, exerciseIds: [...exerciseIds] };
}

/**
 * Keeps `programAccess` and `exerciseAccess` in step with a therapist assignment: records are
 * written when an open assignment appears and removed when it ends, unless the same therapist
 * still has another open assignment for that patient that needs the same content.
 */
async function syncAccess(db, patientUid, enrollmentId, before, after, now) {
  const wasOpen = !!before && before.source === "therapist" && OPEN.has(before.status);
  const isOpen = !!after && after.source === "therapist" && OPEN.has(after.status);
  if (!wasOpen && !isOpen) return { created: 0, removed: 0 };
  const source = isOpen ? after : before;
  const therapistUid = source.assignedBy;
  const { programId, exerciseIds } = contentOf(source);

  if (isOpen) {
    const put = (collection, key, field) => db.doc(`${collection}/${key}_${patientUid}`).set({
      [field]: key, patientUid, therapistUid, createdAt: now,
    });
    await put("programAccess", programId, "programId");
    for (const id of exerciseIds) await put("exerciseAccess", id, "exerciseId");
    return { created: 1 + exerciseIds.length, removed: 0 };
  }

  // The assignment ended or was deleted: keep what another open assignment still uses.
  const others = (await db.collection(`users/${patientUid}/enrollments`).get()).docs
    .filter((d) => d.id !== enrollmentId && d.get("source") === "therapist" && d.get("assignedBy") === therapistUid && OPEN.has(d.get("status")))
    .map((d) => contentOf(d.data()));
  let removed = 0;
  if (!others.some((o) => o.programId === programId)) {
    await db.doc(`programAccess/${programId}_${patientUid}`).delete();
    removed += 1;
  }
  for (const id of exerciseIds) {
    if (others.some((o) => o.exerciseIds.includes(id))) continue;
    await db.doc(`exerciseAccess/${id}_${patientUid}`).delete();
    removed += 1;
  }
  return { created: 0, removed };
}

// ── Neutral push (constitution II: nothing about health or the program) ────

const deadTokens = (tokens, responses) => tokens.filter((_, i) => {
  const r = responses[i];
  return r && !r.success && r.error && ["messaging/registration-token-not-registered", "messaging/invalid-registration-token"].includes(r.error.code);
});

/** Sends a short push to every device of a user; returns how many were delivered. */
async function pushToUser(db, messaging, uid, { title, body, data }) {
  const tokenDocs = await db.collection(`users/${uid}/fcmTokens`).limit(20).get();
  const tokens = tokenDocs.docs.map((d) => d.id);
  if (tokens.length === 0) return 0;
  const result = await messaging.sendEachForMulticast({ notification: { title, body }, data: data || {}, tokens });
  await Promise.all(deadTokens(tokens, result.responses).map((t) => db.doc(`users/${uid}/fcmTokens/${t}`).delete()));
  return result.successCount;
}

const ASSIGNMENT_PUSH = Object.freeze({
  title: "PhysioLens",
  body: "Your physiotherapist updated your plan.",
  data: { type: "assignment_update" },
});

module.exports = {
  CATEGORIES, CODE_ALPHABET, CODE_LENGTH, INVITE_LIFETIME_MS, MAX_OPEN_INVITES, ASSIGNMENT_PUSH,
  linkId, normaliseCode, createInvite, acceptInvite, assignProgram, updateAssignment,
  applyAdjustments, syncAccess, pushToUser, deadTokens,
};
