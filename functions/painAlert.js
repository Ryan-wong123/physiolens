// Severe-pain alerts to linked therapists (spec FR-104; research R13;
// contracts/cloud-functions.md `painAlert`).
//
// When a patient records severe pain (level 8 or more, in a pain log or as an event during a
// session) and has opted in on an active link, the therapist gets a neutral push. The push never
// carries the level, the exercise or anything about the body (constitution II: a notification can
// appear on a lock screen). At most 3 alerts per patient per day.
const { pushToUser } = require("./links");

const SEVERE_LEVEL = 8;
const MAX_PER_DAY = 3;

/** A pain log is severe at level 8 or more. */
const isSevereLog = (log) => !!log && Number.isFinite(log.level) && log.level >= SEVERE_LEVEL;

/** A session is severe when any of its pain events is at level 8 or more. */
const hasSeverePainEvent = (session) =>
  !!session && Array.isArray(session.painEvents) && session.painEvents.some((e) => e && Number.isFinite(e.level) && e.level >= SEVERE_LEVEL);

const dayKey = (now) => new Date(now).toISOString().slice(0, 10).replace(/-/g, "");

/**
 * Alerts the patient's opted-in, active therapists. Returns how many pushes were sent and why
 * nothing was, for the log (ids and counts only).
 */
async function sendPainAlert(db, messaging, patientUid, now) {
  const links = await db.collection("therapistLinks").where("patientUid", "==", patientUid).get();
  const targets = links.docs.map((d) => ({ id: d.id, ...d.data() })).filter((l) => l.status === "active" && l.alertsOptIn === true);
  if (targets.length === 0) return { sent: 0, reason: "no-opted-in-link" };

  const counter = db.doc(`painAlertCounts/${patientUid}_${dayKey(now)}`);
  const allowed = await db.runTransaction(async (tx) => {
    const snap = await tx.get(counter);
    const count = snap.exists ? snap.get("count") || 0 : 0;
    if (count >= MAX_PER_DAY) return false;
    tx.set(counter, { count: count + 1, patientUid, updatedAt: now });
    return true;
  });
  if (!allowed) return { sent: 0, reason: "rate-limited" };

  let sent = 0;
  for (const link of targets) {
    const who = link.patientUsername ? `A linked patient (@${link.patientUsername})` : "A linked patient";
    sent += await pushToUser(db, messaging, link.therapistUid, {
      title: "PhysioLens",
      body: `${who} reported a pain alert.`,
      data: { type: "pain_alert", linkId: link.id },
    });
  }
  return { sent, reason: "sent" };
}

module.exports = { SEVERE_LEVEL, MAX_PER_DAY, isSevereLog, hasSeverePainEvent, sendPainAlert };
