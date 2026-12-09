// Consent-scoped patient summaries (spec FR-102, FR-103, FR-105; research R-summary;
// data-model.md "Patient summary"; contracts/cloud-functions.md `summaryFromSession`).
//
// A therapist never reads a patient's sessions or pain logs. They read one document,
// `patientSummaries/{linkId}`, that this module rebuilds from scratch for each active link and
// that holds ONLY the categories the patient agreed to share. The rules re-check the link on
// every read, so ending a link removes access at once; the function then deletes the document.
//
// Rebuilding from scratch (never patching) makes every run idempotent and means a category
// that is turned off disappears from the document instead of lingering.
const DAY_MS = 24 * 60 * 60 * 1000;
const WINDOW_DAYS = 30;
const MAX_RECENT = 30;
const MAX_SESSIONS_READ = 200;
const MAX_PAIN_READ = 100;

const round2 = (n) => Math.round(n * 100) / 100;

/** The patient's local calendar date of a session: its start plus the offset it was done in. */
function localDate(startedAt, tzOffsetMinutes) {
  const offset = Number.isFinite(tzOffsetMinutes) ? tzOffsetMinutes : 0;
  return new Date(startedAt + offset * 60_000).toISOString().slice(0, 10);
}

/** The patient's local time of day of a session, "14:30". */
function localTime(startedAt, tzOffsetMinutes) {
  const offset = Number.isFinite(tzOffsetMinutes) ? tzOffsetMinutes : 0;
  return new Date(startedAt + offset * 60_000).toISOString().slice(11, 16);
}

const dayNumber = (dateKey) => Math.floor(Date.parse(`${dateKey}T00:00:00Z`) / DAY_MS);
const dateOfDay = (n) => new Date(n * DAY_MS).toISOString().slice(0, 10);
/** 0 = Monday, matching the rest weekdays stored in a program. */
const weekday = (n) => (((n + 3) % 7) + 7) % 7;

/**
 * Whether `day` (a day number) is a planned training day for a therapist assignment: on or after
 * its start, inside the program, and not one of that week's rest weekdays.
 */
function plannedOn(enrollment, day, endDay) {
  const start = dayNumber(enrollment.startDate);
  if (day < start || day > endDay) return false;
  const week = (enrollment.weeks || [])[Math.floor((day - start) / 7)];
  if (!week) return false;
  return !(Array.isArray(week.restDays) ? week.restDays : []).includes(weekday(day));
}

/** Which therapist assignments count for a link, with the last day each one counts to. */
function assignmentsFor(link, enrollments, today) {
  return enrollments
    .filter((e) => e.source === "therapist" && e.assignedBy === link.therapistUid && typeof e.startDate === "string")
    .map((e) => ({ enrollment: e, endDay: e.status === "active" || e.status === "paused" ? today : Math.min(today, dayNumber(localDate(e.updatedAt || 0, 0))) }));
}

/**
 * @param {object} link The link document (status, therapistUid, sharedCategories).
 * @param {{sessions: object[], painLogs: object[], enrollments: object[], now: number}} source
 * @returns {object|null} The summary document, or null when nothing is shared or the link is not active.
 */
function buildSummary(link, { sessions, painLogs, enrollments, now }) {
  const shared = link.sharedCategories || {};
  if (link.status !== "active" || !Object.values(shared).some((v) => v === true)) return null;

  const today = dayNumber(dateOfDay(Math.floor(now / DAY_MS)));
  const windowStart = today - (WINDOW_DAYS - 1);
  const recent = sessions
    .filter((s) => Number.isFinite(s.startedAt))
    .map((s) => ({ ...s, date: localDate(s.startedAt, s.tzOffsetMinutes) }))
    .filter((s) => dayNumber(s.date) >= windowStart)
    .sort((a, b) => b.startedAt - a.startedAt);

  const out = { updatedAt: now };

  if (shared.adherence === true) {
    const assignments = assignmentsFor(link, enrollments, today);
    const doneDays = new Set(recent.map((s) => dayNumber(s.date)));
    let plannedDays = 0;
    for (let d = windowStart; d <= today; d++) {
      if (assignments.some((a) => plannedOn(a.enrollment, d, a.endDay))) plannedDays += 1;
    }
    // A streak counts back from today (or yesterday, if today is not done yet); a planned
    // rest day neither adds to it nor breaks it.
    const isRest = (d) => assignments.length > 0 && assignments.some((a) => {
      const start = dayNumber(a.enrollment.startDate);
      return d >= start && !plannedOn(a.enrollment, d, a.endDay) && (a.enrollment.weeks || [])[Math.floor((d - start) / 7)];
    });
    let streak = 0;
    let d = doneDays.has(today) ? today : today - 1;
    for (; d >= windowStart; d--) {
      if (doneDays.has(d)) streak += 1;
      else if (!isRest(d)) break;
    }
    out.adherence = { plannedDays, completedDays: doneDays.size, streak };
  }

  if (shared.painTrend === true) {
    out.painTrend = painLogs
      .filter((p) => Number.isFinite(p.createdAt) && Number.isFinite(p.level) && dayNumber(localDate(p.createdAt, 0)) >= windowStart)
      .sort((a, b) => a.createdAt - b.createdAt)
      .slice(-MAX_RECENT)
      .map((p) => ({ date: localDate(p.createdAt, 0), level: p.level }));
  }

  if (shared.formQuality === true) {
    const byDay = new Map();
    for (const s of recent) {
      // Only camera sessions: in a timer or logged session the reps are typed in, nothing judged them.
      if (s.mode !== "live" || !(s.repsTotal > 0)) continue;
      const row = byDay.get(s.date) || { good: 0, total: 0 };
      row.good += s.repsGood || 0;
      row.total += s.repsTotal;
      byDay.set(s.date, row);
    }
    out.formQuality = [...byDay.entries()].sort(([a], [b]) => (a < b ? -1 : 1)).slice(-MAX_RECENT)
      .map(([date, r]) => ({ date, goodRepRate: round2(Math.min(1, r.good / r.total)) }));
  }

  if (shared.sessionHistory === true) {
    out.recentSessions = recent.slice(0, MAX_RECENT).map((s) => {
      const row = { date: s.date, exerciseId: s.exerciseId, repsGood: s.repsGood || 0, repsTotal: s.repsTotal || 0 };
      // How it was done, how long it took and the range of motion are numbers about the session itself: they let the
      // physiotherapist open the same summary the patient sees (spec 001 T196). Pain events only with the pain trend (below), never notes or ids.
      row.time = localTime(s.startedAt, s.tzOffsetMinutes); // when it was done, so the physiotherapist sees date and time (T200)
      if (["live", "timer", "manual"].includes(s.mode)) row.mode = s.mode;
      if (Number.isFinite(s.durationMs) && s.durationMs >= 0) row.durationSec = Math.round(s.durationMs / 1000);
      if (Number.isFinite(s.romDegrees)) row.romDegrees = Math.round(s.romDegrees);
      // The breakdown over time of a camera session: segments of a few reps, and the cues shown (spec 001 T197).
      if (s.mode === "live") {
        const segments = (Array.isArray(s.segments) ? s.segments : [])
          .filter((g) => g && [g.startMs, g.endMs, g.reps, g.good].every(Number.isFinite) && g.reps > 0 && g.good >= 0 && g.good <= g.reps && g.endMs >= g.startMs && g.startMs >= 0)
          .slice(0, 12)
          .map((g) => ({ startMs: Math.round(g.startMs), endMs: Math.round(g.endMs), reps: Math.round(g.reps), good: Math.round(g.good) }));
        if (segments.length > 0) {
          row.segments = segments;
          const cues = (Array.isArray(s.cues) ? s.cues : [])
            .filter((c) => c && Number.isFinite(c.tMs) && c.tMs >= 0 && typeof c.text === "string" && c.text.trim().length > 0)
            .slice(0, 20)
            .map((c) => ({ tMs: Math.round(c.tMs), text: c.text.trim().slice(0, 60) }));
          if (cues.length > 0) row.cues = cues;
          // Where pain was logged is only added when the patient also shares the pain trend (spec 001 T199).
          if (shared.painTrend === true) {
            const pain = (Array.isArray(s.painEvents) ? s.painEvents : [])
              .filter((e) => e && Number.isFinite(e.atRep) && e.atRep >= 0 && Number.isFinite(e.level) && e.level >= 0 && e.level <= 10)
              .slice(0, 20)
              .map((e) => ({ atRep: Math.round(e.atRep), level: Math.round(e.level) }));
            if (pain.length > 0) row.pain = pain;
          }
        }
      }
      return row;
    });
  }
  return out;
}

/** Rebuilds (or deletes) the summary of one link from the patient's current data. */
async function rebuildSummary(db, linkSnapshotData, linkId, now) {
  const link = linkSnapshotData;
  const ref = db.doc(`patientSummaries/${linkId}`);
  if (!link || link.status !== "active" || !Object.values(link.sharedCategories || {}).some((v) => v === true)) {
    await ref.delete();
    return "deleted";
  }
  const base = `users/${link.patientUid}`;
  const [sessions, painLogs, enrollments] = await Promise.all([
    link.sharedCategories.adherence || link.sharedCategories.formQuality || link.sharedCategories.sessionHistory
      ? db.collection(`${base}/exerciseSessions`).orderBy("startedAt", "desc").limit(MAX_SESSIONS_READ).get() : { docs: [] },
    link.sharedCategories.painTrend ? db.collection(`${base}/painLogs`).orderBy("createdAt", "desc").limit(MAX_PAIN_READ).get() : { docs: [] },
    link.sharedCategories.adherence ? db.collection(`${base}/enrollments`).limit(50).get() : { docs: [] },
  ]);
  const summary = buildSummary(link, {
    sessions: sessions.docs.map((d) => d.data()),
    painLogs: painLogs.docs.map((d) => d.data()),
    enrollments: enrollments.docs.map((d) => d.data()),
    now,
  });
  await ref.set(summary);
  return "written";
}

/** Rebuilds every summary of a patient (a session or pain log was added or deleted). */
async function rebuildForPatient(db, patientUid, now) {
  const links = await db.collection("therapistLinks").where("patientUid", "==", patientUid).get();
  const results = [];
  for (const doc of links.docs) results.push(await rebuildSummary(db, doc.data(), doc.id, now));
  return results;
}

module.exports = { WINDOW_DAYS, MAX_RECENT, localDate, dayNumber, dateOfDay, weekday, plannedOn, buildSummary, rebuildSummary, rebuildForPatient };
