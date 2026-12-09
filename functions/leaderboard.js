// Leaderboard stats are computed here, from the user's synced sessions and
// streak, so clients can't write their own rank (leaderboardStats is
// read-only in firestore.rules).

function clampScore(value) {
  const n = Number(value);
  if (!Number.isFinite(n)) return 0;
  return Math.min(1, Math.max(0, n));
}

function clampCount(value) {
  const n = Math.floor(Number(value));
  return Number.isFinite(n) && n > 0 ? n : 0;
}

/**
 * The leaderboardStats document for a user.
 * @param {object} user users/{uid} data (displayName, photoUrl)
 * @param {number} sessions number of synced practice sessions
 * @param {number|null} avgScore average alignmentScore (0..1), null without sessions
 * @param {number} streakActivities streaks/current.totalStreakActivities
 */
function leaderboardEntry(uid, user, sessions, avgScore, streakActivities, nowMs) {
  const totalPracticeSessions = clampCount(sessions);
  // A practice day needs a practice session, so days can't exceed sessions.
  const totalActiveDays = Math.min(clampCount(streakActivities), totalPracticeSessions);
  const name = typeof user?.displayName === "string" ? user.displayName.trim().slice(0, 60) : "";
  const photo = typeof user?.photoUrl === "string" && /^https:\/\//.test(user.photoUrl) && user.photoUrl.length <= 1024
    ? user.photoUrl
    : null;
  return {
    uid,
    displayName: name || "User",
    photoUrl: photo,
    totalPracticeSessions,
    avgSimilarityScore: totalPracticeSessions ? clampScore(avgScore) : 0,
    // Legacy field kept equal to totalActiveDays.
    streakDays: totalActiveDays,
    totalActiveDays,
    updatedAt: nowMs,
  };
}

// ── Consistency leaderboard (spec FR-114, FR-110; contracts/cloud-functions.md) ──────────
// Opt-in only. It ranks the habit (days in a row, planned days done this week), never form, reps,
// pain or anything about the body. Others see only the username, never a real name or photo.

/** True when the person chose to be on the leaderboard and has a username to show. */
function isOptedIn(user) {
  return !!user && user.leaderboardOptIn === true && typeof user.username === "string" && user.username.trim() !== "";
}

/**
 * The `leaderboardStats/{uid}` document for a person who opted in: username and consistency
 * numbers only. [consistency] is `users/{uid}/consistency/current` (may be missing).
 */
function consistencyEntry(uid, user, consistency, nowMs) {
  const c = consistency || {};
  return {
    uid,
    username: String(user.username).trim().slice(0, 30),
    streak: clampCount(c.streak),
    bestStreak: Math.max(clampCount(c.bestStreak), clampCount(c.streak)),
    weekCompleted: clampCount(c.weekCompleted),
    weekPlanned: clampCount(c.weekPlanned),
    updatedAt: nowMs,
  };
}

/**
 * Brings the person's leaderboard entry in line with their choice: creates or refreshes it when they
 * are opted in, removes it when they are not (or have no username). Returns what happened.
 */
async function syncEntry(db, uid, user, nowMs) {
  const ref = db.doc(`leaderboardStats/${uid}`);
  if (!isOptedIn(user)) {
    const existing = await ref.get();
    if (!existing.exists) return "none";
    await ref.delete();
    return "removed";
  }
  const consistency = await db.doc(`users/${uid}/consistency/current`).get();
  await ref.set(consistencyEntry(uid, user, consistency.exists ? consistency.data() : null, nowMs));
  return "written";
}

/** A profile was written: react only when the opt-in or the username changed. */
async function syncFromProfile(db, uid, before, after, nowMs) {
  if (!after) return "ignored"; // account deleted: deleteUserData removes the entry
  const b = before || {};
  if (b.leaderboardOptIn === after.leaderboardOptIn && b.username === after.username) return "ignored";
  return syncEntry(db, uid, after, nowMs);
}

/** The consistency record changed: refresh the entry, but only for people who are opted in. */
async function syncFromConsistency(db, uid, nowMs) {
  const profile = await db.doc(`users/${uid}`).get();
  if (!profile.exists || !isOptedIn(profile.data())) return "none";
  return syncEntry(db, uid, profile.data(), nowMs);
}

module.exports = { leaderboardEntry, clampScore, isOptedIn, consistencyEntry, syncEntry, syncFromProfile, syncFromConsistency };
