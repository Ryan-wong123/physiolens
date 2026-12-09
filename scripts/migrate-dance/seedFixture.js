#!/usr/bin/env node
// Production-shaped, synthetic fixture for rehearsing the dance migration (T132 preparation;
// quickstart scenario 15). Writes to the Firebase emulators only (same gates as a real run).
// Every value is made up and deterministic (--seed); no real person's data is used.
//
//   node scripts/migrate-dance/seedFixture.js --project demo-physiolens --apply --confirm-emulator [--users 40] [--seed 7]
//
// To rehearse on a real copy instead, load the owner's local copy of Storage files with
//   --storage-dir <folder>   (every file below the folder is uploaded under its relative path)
// and import the Firestore copy with the emulator's --import (README.md, "T132 procedure").
const fs = require("node:fs");
const path = require("node:path");
const safety = require("./safety");

function rng(seed) {
  let a = seed >>> 0;
  return () => {
    a = (a + 0x6d2b79f5) >>> 0;
    let t = a;
    t = Math.imul(t ^ (t >>> 15), t | 1);
    t ^= t + Math.imul(t ^ (t >>> 7), t | 61);
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

/** The fixture as { docs: {path: data}, files: {name: text} }. Pure, so it can be inspected. */
function buildFixture({ users = 40, seed = 7, nowMs = Date.UTC(2026, 11, 1) } = {}) {
  const r = rng(seed);
  const pick = (list) => list[Math.floor(r() * list.length)];
  const int = (lo, hi) => lo + Math.floor(r() * (hi - lo + 1));
  const day = 86_400_000;
  const docs = {};
  const files = {};
  const uids = Array.from({ length: users }, (_, i) => `user${String(i).padStart(3, "0")}`);
  const styles = ["Salsa", "Hip hop", "K-pop", "Ballet", "Contemporary"];

  uids.forEach((uid, i) => {
    const username = `member_${i}`;
    const optIn = i % 3 === 0;
    docs[`users/${uid}`] = {
      uid, username, role: i % 10 === 0 ? "THERAPIST" : "PATIENT", leaderboardOptIn: optIn,
      displayName: `Test Person ${i}`, photoUrl: i % 4 === 0 ? `https://example.invalid/p/${uid}.jpg` : null, createdAt: nowMs - int(30, 400) * day,
    };
    docs[`usernames/${username}`] = { uid };
    if (i % 4 === 0) files[`profilePhotos/${uid}/me.jpg`] = `photo ${uid}`;
    if (i % 2 === 0) docs[`users/${uid}/fcmTokens/tok${i}`] = { token: `tok${i}`, platform: "android", updatedAt: nowMs };
    if (i % 5 === 1) docs[`users/${uid}/friends/${uids[(i + 1) % users]}`] = { since: nowMs - day };

    // Dance-era practice and rewards (retired).
    const sessions = int(0, 6);
    for (let s = 0; s < sessions; s++) {
      docs[`users/${uid}/danceLearningSessions/s${s}`] = {
        tsStart: nowMs - int(1, 200) * day, alignmentScore: Math.round(r() * 100) / 100, tzOffsetMinutes: 480,
        analysis: { danceId: `dance${int(0, users - 1)}`, educatorUid: pick(uids) },
      };
      docs[`users/${uid}/sessionRewards/s${s}`] = { sessionId: `s${s}`, points: int(5, 60), createdAt: nowMs };
    }
    if (sessions > 0) {
      docs[`users/${uid}/points/current`] = { totalPoints: int(10, 900), level: int(1, 9), rewardedSessions: sessions, alignmentSum: sessions * 0.7 };
      docs[`users/${uid}/achievements/current`] = { badges: ["first_session", ...(sessions > 3 ? ["five_sessions"] : [])] };
      docs[`users/${uid}/streaks/current`] = { totalStreakActivities: int(1, sessions), weekStreak: int(0, 4) };
      docs[`users/${uid}/weeklyChallenges/2026-11-24`] = { weekStart: "2026-11-24", challenges: [{ id: "c1", progress: int(0, 3), target: 3 }] };
      docs[`leaderboardStats/${uid}`] = {
        uid, displayName: `Test Person ${i}`, photoUrl: null, totalPracticeSessions: sessions,
        avgSimilarityScore: 0.7, streakDays: 1, totalActiveDays: 1, updatedAt: nowMs,
      };
    }
    if (i % 17 === 0) docs[`users/${uid}/streak/current`] = { days: int(1, 5) };

    // PhysioLens data (kept).
    if (i % 2 === 1) {
      docs[`users/${uid}/consents/safety`] = { version: 1, acknowledgedAt: nowMs - 3 * day };
      docs[`users/${uid}/exerciseSessions/x${i}`] = { exerciseId: "ex1", exerciseVersion: 1, mode: "live", repsTotal: 10, repsGood: 8, formScore: 0.8 };
      docs[`users/${uid}/painLogs/p${i}`] = { level: int(0, 6), loggedAt: nowMs - day };
      docs[`users/${uid}/consistency/current`] = { streak: int(0, 9), bestStreak: 9, weekCompleted: int(0, 4), weekPlanned: 4 };
    }
  });

  // Dances with likes and comments (retired), and their media.
  uids.forEach((uid, i) => {
    if (i % 2 !== 0) return;
    const id = `dance${i}`;
    docs[`danceLibrary/${id}`] = {
      danceId: id, educatorUid: uid, educatorName: `Test Person ${i}`, title: `${pick(styles)} routine ${i}`,
      description: "Synthetic fixture", danceType: pick(styles), visibility: i % 6 === 0 ? "private" : "public",
      videoUrl: `https://example.invalid/v/${id}`, thumbnailUrl: `https://example.invalid/t/${id}`, createdAt: nowMs - int(10, 300) * day,
      likeCount: 0, feedReady: true, searchTokens: ["routine"],
    };
    files[`danceVideos/${uid}/${id}.mp4`] = `video ${id}`;
    files[`danceThumbnails/${uid}/${id}.jpg`] = `thumb ${id}`;
    files[`danceTemplates/${uid}/${id}.json`] = `{"frames":[]}`;
    for (let l = 0; l < int(0, 4); l++) {
      const liker = uids[(i + l + 1) % users];
      docs[`danceLibrary/${id}/likes/${liker}`] = { liked: true, uid: liker, createdAt: nowMs };
    }
    for (let c = 0; c < int(0, 3); c++) {
      docs[`danceLibrary/${id}/comments/c${c}`] = { commentId: `c${c}`, uid: uids[(i + c + 2) % users], username: `member_${(i + c + 2) % users}`, text: "Nice!", createdAt: nowMs };
    }
  });
  files["danceTemplates/legacy_template_1.json"] = `{"frames":[]}`;
  docs["meta/danceCategories"] = { counts: { salsa: 3, hiphop: 2 }, labels: { salsa: "Salsa", hiphop: "Hip hop" } };
  docs["meta/backfill"] = { likeUidsDone: true };
  docs["meta/exerciseDiscovery"] = { counts: { KNEE: 1 }, updatedAt: nowMs };

  // Groups, members, posts, replies, invites, legacy forum (kept).
  for (let g = 0; g < Math.max(1, Math.floor(users / 8)); g++) {
    const owner = uids[g * 8 % users];
    docs[`groups/g${g}`] = { name: `Recovery group ${g}`, ownerUid: owner, visibility: g % 2 ? "private" : "public", memberCount: 3, inviteCode: `CODE${g}AAA`, therapistOwned: false };
    docs[`groupInvites/CODE${g}AAA`] = { groupId: `g${g}` };
    [owner, uids[(g * 8 + 1) % users], uids[(g * 8 + 2) % users]].forEach((m, k) => {
      docs[`groups/g${g}/members/${m}`] = { uid: m, role: k === 0 ? "owner" : "member" };
    });
    docs[`groups/g${g}/posts/p0`] = { uid: owner, text: "Welcome", hidden: false, createdAt: nowMs, kind: g % 2 ? "video" : "text" };
    if (g % 2) {
      files[`groupVideos/${owner}/p0.mp4`] = `group video ${g}`;
      files[`groupThumbnails/${owner}/p0.jpg`] = `group thumb ${g}`;
    }
    docs[`groups/g${g}/posts/p0/replies/r0`] = { uid: uids[(g * 8 + 1) % users], text: "Thanks", hidden: false, createdAt: nowMs };
    docs[`groupInvitations/inv${g}`] = { groupId: `g${g}`, inviterUid: owner, inviteeUid: uids[(g * 8 + 3) % users] };
  }
  docs["communityPosts/legacy1"] = { uid: uids[0], text: "Old forum post" };
  docs["exercises/ex1"] = { title: "Heel slide", authorUid: uids[0], visibility: "public", status: "published", hidden: false, version: 1 };
  docs[`exercises/ex1/likes/${uids[1]}`] = { uid: uids[1], liked: true, createdAt: nowMs };
  files[`exerciseMedia/${uids[0]}/ex1/demo.mp4`] = "demo";
  files["exerciseRefs/ex1/v1.json"] = "{}";
  return { docs, files };
}

/** Writes a fixture (or a local Storage copy) to the emulators. */
async function load({ db, bucket }, fixture, storageDir) {
  const writer = db.bulkWriter();
  for (const [p, d] of Object.entries(fixture.docs)) writer.set(db.doc(p), d);
  await writer.close();
  for (const [name, text] of Object.entries(fixture.files)) await bucket.file(name).save(Buffer.from(text), { resumable: false });
  let copied = 0;
  if (storageDir) {
    const root = path.resolve(storageDir);
    const walk = async (dir) => {
      for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
        const full = path.join(dir, entry.name);
        if (entry.isDirectory()) await walk(full);
        else {
          const name = path.relative(root, full).split(path.sep).join("/");
          await bucket.file(name).save(fs.readFileSync(full), { resumable: false });
          copied += 1;
        }
      }
    };
    await walk(root);
  }
  return { documents: Object.keys(fixture.docs).length, files: Object.keys(fixture.files).length + copied };
}

async function main(argv, env = process.env) {
  let opts;
  let target;
  try {
    opts = safety.parseArgs(argv, { "--users": "value", "--seed": "value", "--storage-dir": "value", "--no-synthetic": "flag" });
    target = safety.checkTarget(opts, env);
    if (!target.apply || target.mode !== "emulator") throw new safety.RefusedError("Loading a fixture writes data: it needs --apply --confirm-emulator and the emulators.");
    if (opts.storageDir && !fs.existsSync(opts.storageDir)) throw new safety.UsageError("--storage-dir does not exist");
  } catch (err) {
    if (err instanceof safety.UsageError || err instanceof safety.RefusedError) {
      console.error(`Refused: ${err.message}`);
      return 2;
    }
    throw err;
  }
  const users = Math.min(Math.max(Number(opts.users || 40), 1), 5000);
  const fixture = opts.noSynthetic ? { docs: {}, files: {} } : buildFixture({ users, seed: Number(opts.seed || 7) });
  const out = await load(safety.adminServices(target), fixture, opts.storageDir);
  console.log(`Loaded ${out.documents} document(s) and ${out.files} file(s) into the emulators (project ${target.projectId}).`);
  return 0;
}

if (require.main === module) {
  main(process.argv.slice(2))
    .then((code) => { process.exitCode = code; })
    .catch((err) => { console.error(`Failed: ${err.message || err}`); process.exitCode = 1; });
}

module.exports = { buildFixture, load, main };
