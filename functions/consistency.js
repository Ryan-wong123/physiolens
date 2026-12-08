// Consistency record: the streak and the week's completion (spec FR-051, FR-052; data-model.md
// "Consistency record"; contracts/cloud-functions.md `consistencyFromSession`).
//
// `users/{uid}/consistency/current` is rebuilt from scratch from the person's sessions and their
// enrollments each time a session is created or deleted. Rebuilding (never patching) makes a run
// idempotent and means deleting a session takes its day out of the streak. A scheduled rest day
// neither adds to the streak nor breaks it. No ranking is involved here.
const { dayNumber, dateOfDay, weekday, plannedOn, localDate } = require("./summaries");

const DAY_MS = 24 * 60 * 60 * 1000;
const MAX_SESSIONS_READ = 1000;
/** Streak lengths that earn a congratulation. */
const MILESTONES = [3, 7, 14, 30, 60, 100];
/** Sessions dated before this or more than a day ahead are treated as bad clock data and ignored. */
const EARLIEST = Date.UTC(2020, 0, 1);

/** `milestone-<days>` for each streak length reached. */
const milestoneId = (n) => `streak-${n}`;

/**
 * @param {{sessions: object[], enrollments: object[], now: number, previous?: object}} source
 * @returns {{streak:number,bestStreak:number,weekPlanned:number,weekCompleted:number,milestones:string[]}}
 */
function buildConsistency({ sessions, enrollments, now, previous }) {
  const valid = sessions.filter((s) => Number.isFinite(s.startedAt) && s.startedAt >= EARLIEST && s.startedAt <= now + DAY_MS);
  // The person's current zone is the one of their latest session; today follows it.
  const latest = valid.reduce((a, s) => (!a || s.startedAt > a.startedAt ? s : a), null);
  const offset = latest && Number.isFinite(latest.tzOffsetMinutes) ? latest.tzOffsetMinutes : 0;
  const today = dayNumber(localDate(now, offset));

  // A day is done or not: however many sessions it holds (even hundreds from a faulty client) it
  // counts once, so the contract's limit of 30 sessions a day cannot change any figure.
  const done = new Set(valid.map((s) => dayNumber(localDate(s.startedAt, s.tzOffsetMinutes))).filter((d) => d <= today));

  const open = enrollments.filter((e) => typeof e.startDate === "string" && Array.isArray(e.weeks));
  const spans = open.map((e) => ({
    e, endDay: e.status === "active" || e.status === "paused" ? Infinity : dayNumber(localDate(e.updatedAt || 0, 0)),
  }));
  const planned = (d) => spans.some((x) => plannedOn(x.e, d, x.endDay));
  const isRest = (d) => spans.some((x) => {
    const start = dayNumber(x.e.startDate);
    return d >= start && d <= x.endDay && !plannedOn(x.e, d, x.endDay) && x.e.weeks[Math.floor((d - start) / 7)];
  });

  // Streak counting back from today, or yesterday when today is not done yet.
  let streak = 0;
  const first = done.size ? Math.min(...done) : today;
  for (let d = done.has(today) ? today : today - 1; d >= first; d--) {
    if (done.has(d)) streak += 1;
    else if (!isRest(d)) break;
  }
  // Best streak: the same walk forward across the whole history.
  let best = 0;
  let run = 0;
  for (let d = first; d <= today; d++) {
    if (done.has(d)) { run += 1; best = Math.max(best, run); }
    else if (!isRest(d)) run = 0;
  }
  best = Math.max(best, streak);

  const weekStart = today - weekday(today);
  let weekPlanned = 0;
  let weekCompleted = 0;
  for (let d = weekStart; d < weekStart + 7; d++) {
    if (planned(d)) weekPlanned += 1;
    if (done.has(d)) weekCompleted += 1;
  }

  const earned = new Set(Array.isArray(previous && previous.milestones) ? previous.milestones : []);
  for (const m of MILESTONES) if (best >= m) earned.add(milestoneId(m));
  const milestones = MILESTONES.map(milestoneId).filter((id) => earned.has(id));
  return { streak, bestStreak: best, weekPlanned, weekCompleted, milestones };
}

const same = (a, b) => a && b && ["streak", "bestStreak", "weekPlanned", "weekCompleted"].every((k) => a[k] === b[k])
  && JSON.stringify(a.milestones) === JSON.stringify(b.milestones);

/** Rebuilds `users/{uid}/consistency/current`. Returns "written", "unchanged" or "no-user". */
async function recompute(db, uid, now) {
  const userRef = db.doc(`users/${uid}`);
  const ref = db.doc(`users/${uid}/consistency/current`);
  const [user, sessions, enrollments] = await Promise.all([
    userRef.get(),
    db.collection(`users/${uid}/exerciseSessions`).orderBy("startedAt", "desc").limit(MAX_SESSIONS_READ).get(),
    db.collection(`users/${uid}/enrollments`).limit(50).get(),
  ]);
  if (!user.exists) return "no-user"; // the account is being deleted
  const prev = await ref.get();
  const record = buildConsistency({
    sessions: sessions.docs.map((d) => d.data()),
    enrollments: enrollments.docs.map((d) => d.data()),
    now, previous: prev.exists ? prev.data() : undefined,
  });
  if (prev.exists && same(prev.data(), record)) return "unchanged";
  await ref.set({ ...record, updatedAt: now });
  return "written";
}

module.exports = { MILESTONES, buildConsistency, recompute, milestoneId, dateOfDay };
