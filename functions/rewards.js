// Points, badges and the weekly streak, rebuilt from the person's exercise sessions
// (owner request 2026-12-09, tasks.md T166). `users/{uid}/rewards/current` is rewritten from scratch
// each time a session is created or deleted, like the consistency record, so a run is idempotent and
// deleting a session takes its points out. Clients can read it and never write it (firestore.rules).
//
// Points are a personal tally, not a ranking: nothing here compares people (FR-052, FR-114). Badges
// once earned stay, so deleting a session never takes one away.
const { dayNumber, weekday, localDate } = require("./summaries");

const DAY_MS = 24 * 60 * 60 * 1000;
const MAX_SESSIONS_READ = 1000;
/** Sessions dated before this or more than a day ahead are treated as bad clock data and ignored. */
const EARLIEST = Date.UTC(2020, 0, 1);
/** Rewarded sessions per local day; more than this earns nothing (a faulty client cannot farm points). */
const MAX_REWARDED_SESSIONS_PER_DAY = 30;
/** Points for a session that has no rep count (timer or manual). */
const UNTRACKED_POINTS = 20;

const BADGE_IDS = [
  "FIRST_SESSION", "GOOD_FORM", "CLEAN_REPS", "HIGH_SCORER", "DEDICATED", "ELITE", "STREAK_STARTER", "WEEK_WARRIOR",
];

const clamp01 = (value) => {
  const n = Number(value);
  return Number.isFinite(n) ? Math.min(1, Math.max(0, n)) : 0;
};

const bitCount = (mask) => {
  let n = 0;
  for (let m = mask; m; m >>= 1) n += m & 1;
  return n;
};

/** Share of good reps, 0 when no reps were counted. */
function goodRate(session) {
  const total = Number(session.repsTotal);
  return Number.isFinite(total) && total > 0 ? clamp01(Number(session.repsGood) / total) : 0;
}

/** True when the session counted reps with the camera. */
const counted = (session) => Number.isFinite(Number(session.repsTotal)) && Number(session.repsTotal) > 0;

/** Form score x 50 plus good-rep share x 50 for a counted session (at most 100); a flat 20 otherwise. */
function sessionPoints(session) {
  if (!counted(session)) return UNTRACKED_POINTS;
  const raw = clamp01(session.formScore) * 50 + goodRate(session) * 50;
  return Math.min(100, Math.max(0, Math.floor(raw)));
}

/**
 * @param {{sessions: object[], now: number, previous?: object}} source
 * @returns {{totalPoints:number,sessionCount:number,totalActiveDays:number,weekStart:string,weekDaysMask:number,badges:string[]}}
 */
function buildRewards({ sessions, now, previous }) {
  const valid = sessions
    .filter((s) => Number.isFinite(s.startedAt) && s.startedAt >= EARLIEST && s.startedAt <= now + DAY_MS)
    .sort((a, b) => a.startedAt - b.startedAt);
  const latest = valid[valid.length - 1];
  const offset = latest && Number.isFinite(latest.tzOffsetMinutes) ? latest.tzOffsetMinutes : 0;
  const today = dayNumber(localDate(now, offset));
  const weekStart = today - weekday(today);

  const perDay = new Map();
  let totalPoints = 0;
  let best = 0;
  let bestForm = false;
  let bestClean = false;
  const days = new Set();
  for (const s of valid) {
    const d = dayNumber(localDate(s.startedAt, s.tzOffsetMinutes));
    if (d > today) continue;
    days.add(d);
    const n = (perDay.get(d) || 0) + 1;
    perDay.set(d, n);
    if (n > MAX_REWARDED_SESSIONS_PER_DAY) continue;
    const p = sessionPoints(s);
    totalPoints += p;
    best = Math.max(best, p);
    const reps = Number(s.repsTotal);
    if (counted(s) && reps >= 5 && clamp01(s.formScore) >= 0.95) bestForm = true;
    if (counted(s) && reps >= 8 && goodRate(s) === 1) bestClean = true;
  }

  let weekDaysMask = 0;
  for (let d = weekStart; d < weekStart + 7; d++) if (days.has(d)) weekDaysMask |= 1 << (d - weekStart);
  const weekDays = bitCount(weekDaysMask);

  const earned = new Set(Array.isArray(previous && previous.badges) ? previous.badges : []);
  if (valid.length) earned.add("FIRST_SESSION");
  if (bestForm) earned.add("GOOD_FORM");
  if (bestClean) earned.add("CLEAN_REPS");
  if (best >= 90) earned.add("HIGH_SCORER");
  if (totalPoints >= 500) earned.add("DEDICATED");
  if (totalPoints >= 1000) earned.add("ELITE");
  if (weekDays >= 3) earned.add("STREAK_STARTER");
  if (weekDays >= 7) earned.add("WEEK_WARRIOR");

  return {
    totalPoints,
    sessionCount: valid.length,
    totalActiveDays: days.size,
    weekStart: new Date(weekStart * DAY_MS).toISOString().slice(0, 10),
    weekDaysMask,
    badges: BADGE_IDS.filter((id) => earned.has(id)),
  };
}

const same = (a, b) => a && b
  && ["totalPoints", "sessionCount", "totalActiveDays", "weekStart", "weekDaysMask"].every((k) => a[k] === b[k])
  && JSON.stringify(a.badges) === JSON.stringify(b.badges);

/** Rebuilds `users/{uid}/rewards/current`. Returns "written", "unchanged" or "no-user". */
async function recompute(db, uid, now) {
  const user = await db.doc(`users/${uid}`).get();
  if (!user.exists) return "no-user"; // the account is being deleted
  const ref = db.doc(`users/${uid}/rewards/current`);
  const [sessions, prev] = await Promise.all([
    db.collection(`users/${uid}/exerciseSessions`).orderBy("startedAt", "desc").limit(MAX_SESSIONS_READ).get(),
    ref.get(),
  ]);
  const record = buildRewards({
    sessions: sessions.docs.map((d) => d.data()), now, previous: prev.exists ? prev.data() : undefined,
  });
  if (prev.exists && same(prev.data(), record)) return "unchanged";
  await ref.set({ ...record, updatedAt: now });
  return "written";
}

module.exports = { BADGE_IDS, MAX_REWARDED_SESSIONS_PER_DAY, UNTRACKED_POINTS, sessionPoints, buildRewards, recompute };
