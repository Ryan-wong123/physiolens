// Leaderboard stats are computed here, from the opt-in choice and the consistency record, so
// clients can't write their own rank (leaderboardStats is read-only in firestore.rules). The dance
// leaderboard entry (leaderboardEntry: name, photo, sessions, score) was removed in T135.

function clampCount(value) {
  const n = Math.floor(Number(value));
  return Number.isFinite(n) && n > 0 ? n : 0;
}

// ── Consistency leaderboard (spec FR-114, FR-110; contracts/cloud-functions.md) ──────────
// Joined by default, and a person can leave at any time. It ranks the habit (days in a row, planned days done this week), never form, reps,
// pain or anything about the body. Others see only the username, never a real name or photo.

/** True unless the person left the leaderboard (leaderboardOptIn === false), and they have a username to show. */
function isOptedIn(user) {
  return !!user && user.leaderboardOptIn !== false && typeof user.username === "string" && user.username.trim() !== "";
}

/**
 * The `leaderboardStats/{uid}` document for a person who is on the board: username and consistency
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

module.exports = { isOptedIn, consistencyEntry, syncEntry, syncFromProfile, syncFromConsistency };
