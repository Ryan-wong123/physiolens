const { onRequest, onCall, HttpsError } = require("firebase-functions/v2/https");
const { logger, describeError } = require("./logging"); // guarded: ids and counts only
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");

initializeApp();

// Cost guard: no function scales past 10 instances (abuse can't run up a bill).
const { setGlobalOptions } = require("firebase-functions/v2");
setGlobalOptions({ maxInstances: 10 });

const PUBLIC_HOST = "chorevo-dea05.web.app";

/**
 * Serves https://chorevo-dea05.web.app/exercise/<id> and /program/<id> (Hosting rewrites in
 * firebase.json): a link-preview page for a public exercise or programme. Private, draft, hidden or
 * missing items get the same neutral 404 page (spec FR-117). It replaced danceShare (removed in T135);
 * old /dance/ links now get the Hosting 404 page.
 */
exports.exerciseShare = onRequest({ region: "us-central1", maxInstances: 10 }, async (req, res) =>
  require("./exerciseShare").handleShare(getFirestore(), req, res, { log: logger, host: PUBLIC_HOST })
);

// ── Scheduled maintenance ────────────────────────────────────────────────────
const { onDocumentWritten, onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { onSchedule } = require("firebase-functions/v2/scheduler");
const { removeProfileEmails } = require("./maintenance");

/**
 * Every 6 hours: rebuilds the exercise and program discovery document and runs the
 * idempotent catch-ups (old group media, stored profile emails). The dance feed refresh,
 * like-uid backfill and private-dance link rotation were removed with the dance data (T135).
 * The name is kept so a deploy updates this function instead of replacing it.
 */
exports.refreshDiscovery = onSchedule(
  { schedule: "every 6 hours", region: "us-central1", timeoutSeconds: 540 },
  async () => {
    const db = getFirestore();
    // One-off catch-ups (each item once). A failure is logged and retried on
    // the next run, without stopping the rest of this job.
    const catchUp = async (name, work) => {
      try {
        logger.info(name, await work());
      } catch (err) {
        logger.error(`${name} failed`, { ...describeError(err) });
      }
    };
    await catchUp("Old group media", () => lockOldGroupMedia(db, getStorage().bucket(), { deleteField: FieldValue.delete, logger }));
    await catchUp("Exercise discovery", () => content.refreshExerciseDiscovery(db, Date.now()));
    logger.info("Profile email cleanup", await removeProfileEmails(db));
  }
);

// ── Groups ───────────────────────────────────────────────────────────────────
const { onDocumentDeleted, onDocumentCreated } = require("firebase-functions/v2/firestore");
const { getStorage } = require("firebase-admin/storage");
const { getMessaging } = require("firebase-admin/messaging");
const { FieldValue } = require("firebase-admin/firestore");
const {
  storagePathsOfPosts, isInviteCode, invitationMessage, deadTokens, invitePushAllowance,
  MEDIA_LINK_TTL_MS, parseGroupMediaRequest, canSeeGroup, groupPostMediaPaths, lockPostMedia, lockOldGroupMedia,
} = require("./groups");

/**
 * Short-lived links for group post videos and covers. Group media has no
 * permanent download link (see lockGroupPostMedia), so the app asks here for
 * links that expire after an hour, for people who can see the group (anyone
 * signed in for public groups, members for private ones).
 */
exports.groupMediaUrls = onCall({ region: "us-central1" }, async (request) => {
  const uid = request.auth && request.auth.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
  const req = parseGroupMediaRequest(request.data);
  if (!req) throw new HttpsError("invalid-argument", "Expected a group id and 1-50 post ids.");

  const db = getFirestore();
  const groupRef = db.doc(`groups/${req.groupId}`);
  const [group, membership] = await Promise.all([groupRef.get(), groupRef.collection("members").doc(uid).get()]);
  if (!group.exists || !canSeeGroup(group.data(), membership.exists)) {
    throw new HttpsError("permission-denied", "You can't see this group.");
  }

  const bucket = getStorage().bucket();
  const expiresAt = Date.now() + MEDIA_LINK_TTL_MS;
  const sign = async (path) => {
    const [url] = await bucket.file(path).getSignedUrl({ version: "v4", action: "read", expires: expiresAt });
    return url;
  };
  const posts = await db.getAll(...req.postIds.map((id) => groupRef.collection("posts").doc(id)));
  const urls = {};
  // Signed in parallel: each signature is a round trip to IAM.
  await Promise.all(posts.map(async (post) => {
    if (!post.exists) return;
    const paths = groupPostMediaPaths(post.id, post.data());
    if (!paths.video) return;
    const [videoUrl, thumbnailUrl] = await Promise.all([
      sign(paths.video),
      paths.thumbnail ? sign(paths.thumbnail) : Promise.resolve(null),
    ]);
    urls[post.id] = { videoUrl, thumbnailUrl, expiresAt };
  }));
  return { urls };
});

/**
 * When a video post is created, removes its files' permanent download links,
 * so the video can only be played through groupMediaUrls.
 */
exports.lockGroupPostMedia = onDocumentCreated(
  { document: "groups/{groupId}/posts/{postId}", region: "us-central1", retry: true },
  async (event) => {
    const post = event.data && event.data.data();
    if (!post || post.kind !== "video") return;
    // Also drops a permanent link an older app version stored, so nothing
    // tries to play a link that no longer works.
    await lockPostMedia(event.data.ref, event.params.postId, post, getStorage().bucket(), { deleteField: FieldValue.delete });
  }
);

/** Keeps groups/{id}.memberCount exact whenever someone joins or leaves. */
exports.groupMemberCount = onDocumentWritten(
  { document: "groups/{groupId}/members/{memberUid}", region: "us-central1" },
  async (event) => {
    const groupRef = getFirestore().doc(`groups/${event.params.groupId}`);
    const group = await groupRef.get();
    if (!group.exists) return; // group deleted; its members are being cleaned up
    const snap = await groupRef.collection("members").count().get();
    await groupRef.update({ memberCount: snap.data().count });
  }
);

/**
 * When a group is deleted, removes everything under it (members, posts,
 * replies), its invite code, and the group-only videos and thumbnails its
 * posts uploaded.
 */
/** Pushes a notification to the invited user's devices when they're invited to a group. */
exports.notifyGroupInvitation = onDocumentCreated(
  { document: "groupInvitations/{invitationId}", region: "us-central1" },
  async (event) => {
    const data = event.data?.data();
    if (!data?.inviteeUid || !data?.inviterUid || !data?.groupId) return;
    const db = getFirestore();

    // One push per invitation ID ever (deleting and re-sending doesn't notify
    // again), and at most a few per inviter per hour.
    const sentRef = db.doc(`pushLog/invite_${event.params.invitationId}`);
    const rateRef = db.doc(`pushRate/${data.inviterUid}`);
    const allowed = await db.runTransaction(async (tx) => {
      const [sent, rate] = await Promise.all([tx.get(sentRef), tx.get(rateRef)]);
      if (sent.exists) return false;
      const { allowed, counter } = invitePushAllowance(rate.exists ? rate.data() : null, Date.now());
      tx.set(rateRef, counter);
      if (allowed) tx.set(sentRef, { at: FieldValue.serverTimestamp() });
      return allowed;
    });
    if (!allowed) {
      logger.info("Invitation push skipped (duplicate or rate limit)", { inviterUid: data.inviterUid });
      return;
    }

    // Names come from the server's copy, not from what the inviter wrote.
    const [group, inviter, membership] = await Promise.all([
      db.doc(`groups/${data.groupId}`).get(),
      db.doc(`users/${data.inviterUid}`).get(),
      db.doc(`groups/${data.groupId}/members/${data.inviterUid}`).get(),
    ]);
    if (!group.exists || !membership.exists) return;
    const invitation = {
      groupId: data.groupId,
      inviteeUid: data.inviteeUid,
      groupName: group.get("name"),
      inviterName: inviter.get("displayName") || (inviter.get("username") ? `@${inviter.get("username")}` : "Someone"),
    };

    const tokenDocs = await db.collection(`users/${invitation.inviteeUid}/fcmTokens`).limit(20).get();
    const tokens = tokenDocs.docs.map((d) => d.id);
    if (tokens.length === 0) return;

    const result = await getMessaging().sendEachForMulticast({ ...invitationMessage(invitation), tokens });
    const dead = deadTokens(tokens, result.responses);
    await Promise.all(dead.map((t) => db.doc(`users/${invitation.inviteeUid}/fcmTokens/${t}`).delete()));
    logger.info("Group invitation push", { sent: result.successCount, failed: result.failureCount, removed: dead.length });
  }
);

exports.groupCleanup = onDocumentDeleted(
  { document: "groups/{groupId}", region: "us-central1", timeoutSeconds: 300 },
  async (event) => {
    const db = getFirestore();
    const groupRef = db.doc(`groups/${event.params.groupId}`);
    const posts = await groupRef.collection("posts").get();
    const paths = storagePathsOfPosts(posts.docs.map((d) => d.data()));

    const bucket = getStorage().bucket();
    await Promise.all(paths.map((p) => bucket.file(p).delete({ ignoreNotFound: true }).catch((err) =>
      logger.warn("Could not delete group file", { path: p, ...describeError(err) })
    )));

    // Only this group's own invite document (a group can't name someone else's code).
    const code = event.data?.get("inviteCode");
    if (isInviteCode(code)) {
      const inviteRef = db.doc(`groupInvites/${code}`);
      const invite = await inviteRef.get();
      if (invite.exists && invite.get("groupId") === event.params.groupId) await inviteRef.delete();
    }

    // Pending invitations by username to this group.
    const invitations = await db.collection("groupInvitations").where("groupId", "==", event.params.groupId).get();
    const writer = db.bulkWriter();
    invitations.docs.forEach((d) => writer.delete(d.ref));
    await writer.close();

    await db.recursiveDelete(groupRef);
  }
);

// ── Consistency leaderboard (server-computed) ───────────────────────────────
// leaderboardStats is written only here, from the opt-in choice and the consistency record;
// clients can only read it (firestore.rules). Logic: functions/leaderboard.js.
const leaderboard = require("./leaderboard");

/**
 * The leaderboard is joined by default and shows consistency only (spec FR-114). A person with a username
 * has an entry (username and habit numbers); leaving, or having no username, removes it. This replaces the
 * dance leaderboard's name-and-photo refresh (pointsFromSession was removed in T135).
 */
exports.leaderboardFromProfile = onDocumentWritten(
  { document: "users/{uid}", region: "us-central1" },
  async (event) => {
    const before = event.data.before.exists ? event.data.before.data() : undefined;
    const after = event.data.after.exists ? event.data.after.data() : undefined;
    const out = await leaderboard.syncFromProfile(getFirestore(), event.params.uid, before, after, Date.now());
    if (out === "written" || out === "removed") logger.info("Leaderboard entry changed", { uid: event.params.uid, out });
  }
);

/** The consistency record changed: refresh the entry of a person who opted in (and nobody else). */
exports.leaderboardFromConsistency = onDocumentWritten(
  { document: "users/{uid}/consistency/{docId}", region: "us-central1" },
  async (event) => {
    if (!event.data.after.exists) return;
    await leaderboard.syncFromConsistency(getFirestore(), event.params.uid, Date.now());
  }
);

// ── Account deletion ─────────────────────────────────────────────────────────
const functionsV1 = require("firebase-functions/v1");
const { userStoragePrefixes } = require("./account");

/**
 * When a user deletes their account (Firebase Auth), removes their data:
 * profile and everything under it (safety consent, recovery context, exercise
 * sessions, pain logs, enrollments, consistency), username, leaderboard entry,
 * any leftover legacy dances (with likes and comments), likes and comments anywhere, groups they
 * own, memberships, group posts and replies, invitations, exercises and
 * programs they authored (with their likes, comments, demo media and reference
 * files), therapist invites, the verification record and document, therapist
 * links and patient summaries in both roles, access records, reports they
 * filed, their pain-alert counter, their AI copilot usage counts (spec 002 FR-038), and their
 * Storage files (spec FR-061,
 * SC-008; research R18: a patient keeps the snapshot of an assigned program).
 */
exports.deleteUserData = functionsV1
  .region("us-central1")
  .runWith({ timeoutSeconds: 540, memory: "512MB" })
  .auth.user()
  .onDelete(async (user) => {
    const uid = user.uid;
    const db = getFirestore();
    const removeAll = async (query) => {
      const snap = await query.get();
      await Promise.all(snap.docs.map((d) => db.recursiveDelete(d.ref)));
      return snap.size;
    };

    // Groups they own (groupCleanup removes each group's posts and media).
    const memberships = await db.collectionGroup("members").where("uid", "==", uid).get();
    for (const m of memberships.docs) {
      const groupRef = m.ref.parent.parent;
      if (m.get("role") === "owner") await groupRef.delete();
      else await m.ref.delete();
    }

    const counts = {
      // Legacy dance data (R15): the migration deletes it, but a restore from its archive brings it back,
      // so account deletion still removes a person's dances. No client rule or function writes them now.
      dances: await removeAll(db.collection("danceLibrary").where("educatorUid", "==", uid)),
      likes: await removeAll(db.collectionGroup("likes").where("uid", "==", uid)),
      comments: await removeAll(db.collectionGroup("comments").where("uid", "==", uid)),
      posts: await removeAll(db.collectionGroup("posts").where("uid", "==", uid)),
      replies: await removeAll(db.collectionGroup("replies").where("uid", "==", uid)),
      invitationsReceived: await removeAll(db.collection("groupInvitations").where("inviteeUid", "==", uid)),
      invitationsSent: await removeAll(db.collection("groupInvitations").where("inviterUid", "==", uid)),
      usernames: await removeAll(db.collection("usernames").where("uid", "==", uid)),
    };

    // PhysioLens content and relationships (T133). Read the authored exercises first: their
    // reference files live under the exercise id, not the user's id.
    const authoredExercises = (await db.collection("exercises").where("authorUid", "==", uid).get()).docs.map((d) => d.id);
    counts.exercises = await removeAll(db.collection("exercises").where("authorUid", "==", uid));
    counts.programs = await removeAll(db.collection("programs").where("authorUid", "==", uid));
    counts.therapistInvites = await removeAll(db.collection("therapistInvites").where("therapistUid", "==", uid));
    const links = [
      ...(await db.collection("therapistLinks").where("therapistUid", "==", uid).get()).docs,
      ...(await db.collection("therapistLinks").where("patientUid", "==", uid).get()).docs,
    ];
    let summaries = 0;
    for (const link of links) {
      const summary = db.doc(`patientSummaries/${link.id}`);
      if ((await summary.get()).exists) summaries += 1;
      await summary.delete(); // before the link, so no trigger rebuilds it from a live link
    }
    counts.summaries = summaries;
    counts.links = await removeAll(db.collection("therapistLinks").where("therapistUid", "==", uid))
      + await removeAll(db.collection("therapistLinks").where("patientUid", "==", uid));
    let accessRecords = 0;
    for (const collection of ["exerciseAccess", "programAccess"]) {
      for (const field of ["patientUid", "therapistUid"]) accessRecords += await removeAll(db.collection(collection).where(field, "==", uid));
    }
    counts.accessRecords = accessRecords;
    counts.reports = await removeAll(db.collection("reports").where("reporterUid", "==", uid));
    // Logged as alertCounters: the logging guard drops key names that mention health data.
    counts.alertCounters = await removeAll(db.collection("painAlertCounts").where("patientUid", "==", uid));
    counts.copilotUsage = await removeAll(db.collection("copilotUsage").where("uid", "==", uid)); // spec 002 FR-038
    await db.recursiveDelete(db.doc(`therapistVerification/${uid}`));
    await db.doc(`adminQueue/verification_${uid}`).delete();

    await db.doc(`leaderboardStats/${uid}`).delete();
    await db.recursiveDelete(db.doc(`users/${uid}`));
    await db.doc(`pushRate/${uid}`).delete();

    const bucket = getStorage().bucket();
    for (const prefix of [...userStoragePrefixes(uid), ...authoredExercises.map((id) => `exerciseRefs/${id}/`)]) {
      await bucket.deleteFiles({ prefix }).catch((err) =>
        logger.warn("Could not delete user files", { prefix, ...describeError(err) })
      );
    }
    logger.info("Deleted user data", { uid, ...counts });
  });

// ── Physiotherapist verification and content (spec US8; T055, T059, T151) ───
const { getAuth } = require("firebase-admin/auth");
const { requireSignedIn, requireAdmin } = require("./roles");
const therapist = require("./therapist");
const content = require("./exercises");
const moderation = require("./moderation");

/** A therapist submits registration body, licence reference and an optional private document. */
exports.submitTherapistVerification = onCall({ region: "us-central1", enforceAppCheck: true }, async (request) => {
  const uid = requireSignedIn(request);
  const out = await therapist.submitVerification(getFirestore(), uid, request.data, Date.now());
  logger.info("Verification submitted", { uid });
  // The administrators are told something is waiting (no details); a failure here never fails the submission.
  await moderation.enqueueVerification(getFirestore(), { auth: getAuth(), messaging: getMessaging() }, uid, Date.now())
    .catch((err) => logger.warn("Could not queue the verification", { ...describeError(err) }));
  return out;
});

/** An administrator verifies, rejects, suspends or restores a therapist (research R1). */
exports.reviewTherapist = onCall({ region: "us-central1", enforceAppCheck: true }, async (request) => {
  const reviewerUid = requireAdmin(request);
  const out = await therapist.reviewVerification(
    { db: getFirestore(), auth: getAuth() }, reviewerUid, request.data, Date.now()
  );
  logger.info("Verification reviewed", { uid: request.data.uid, reviewerUid, status: out.status, contentChanged: out.contentChanged });
  return { status: out.status };
});

/** An administrator gets a five-minute link to a request's private document (research R1). */
exports.verificationDocumentUrl = onCall({ region: "us-central1", enforceAppCheck: true }, async (request) => {
  const reviewerUid = requireAdmin(request);
  const uid = request.data && request.data.uid;
  const out = await therapist.documentLink({ db: getFirestore(), bucket: getStorage().bucket() }, uid, Date.now());
  logger.info("Verification document opened", { uid, reviewerUid });
  return out;
});

/** Deletes the uploaded verification document once a decision is made (constitution II). */
exports.purgeVerificationDocs = onDocumentUpdated(
  { document: "therapistVerification/{uid}", region: "us-central1", retry: true },
  async (event) => {
    const before = event.data.before.exists ? event.data.before.data() : null;
    const after = event.data.after.exists ? event.data.after.data() : null;
    const purged = await therapist.purgeDecidedDocuments(getStorage().bucket(), event.data.after.ref, event.params.uid, before, after);
    if (purged) logger.info("Verification document removed after decision", { uid: event.params.uid });
  }
);

/** Deletes rejected verification records 30 days after the decision. */
exports.purgeRejectedVerifications = onSchedule(
  { schedule: "every 24 hours", region: "us-central1", timeoutSeconds: 300 },
  async () => {
    const out = await therapist.purgeRejected(getFirestore(), getStorage().bucket(), Date.now(), { logger });
    logger.info("Rejected verification purge", out);
    return out;
  }
);

/**
 * Keeps an exercise's server fields right: hidden and counter defaults, fixed author and
 * creation time, a version that never goes down and goes up on a published edit, and
 * hides public content of an author who is not verified. Cleans up after a delete.
 * Writes only fields that change, so its own update does not loop.
 */
exports.exerciseDerivedFields = onDocumentWritten(
  { document: "exercises/{exerciseId}", region: "us-central1" },
  async (event) => {
    const db = getFirestore();
    const before = event.data.before.exists ? event.data.before.data() : null;
    const after = event.data.after.exists ? event.data.after.data() : null;
    if (!after) {
      if (before) await content.cleanUpDeletedExercise(db, getStorage().bucket(), event.params.exerciseId, before);
      return;
    }
    const author = before && before.authorUid ? before.authorUid : after.authorUid;
    const updates = content.derivedFieldUpdates(before, after, await content.authorVerificationStatus(db, author));
    if (Object.keys(updates).length) {
      await event.data.after.ref.update(updates);
      if (updates.hiddenReason) logger.warn("Exercise hidden", { exerciseId: event.params.exerciseId, reason: updates.hiddenReason });
    }
  }
);

/** Same as exerciseDerivedFields for programs, plus the schedule check rules cannot do. */
exports.programDerivedFields = onDocumentWritten(
  { document: "programs/{programId}", region: "us-central1" },
  async (event) => {
    const db = getFirestore();
    const before = event.data.before.exists ? event.data.before.data() : null;
    const after = event.data.after.exists ? event.data.after.data() : null;
    if (!after) {
      if (before) await content.cleanUpDeletedProgram(db, event.params.programId);
      return;
    }
    const author = before && before.authorUid ? before.authorUid : after.authorUid;
    const { updates, problems } = await content.programUpdates(db, before, after, await content.authorVerificationStatus(db, author));
    if (Object.keys(updates).length) {
      await event.data.after.ref.update(updates);
      if (problems.length) logger.warn("Program hidden until fixed", { programId: event.params.programId, problems: problems.length });
    }
  }
);

exports.exerciseLikeCount = onDocumentWritten(
  { document: "exercises/{exerciseId}/likes/{likerUid}", region: "us-central1" },
  (event) => content.refreshLikeCount(getFirestore(), `exercises/${event.params.exerciseId}`, event)
);

exports.exerciseCommentCount = onDocumentWritten(
  { document: "exercises/{exerciseId}/comments/{commentId}", region: "us-central1" },
  (event) => content.refreshCommentCount(getFirestore(), `exercises/${event.params.exerciseId}`)
);

exports.programLikeCount = onDocumentWritten(
  { document: "programs/{programId}/likes/{likerUid}", region: "us-central1" },
  (event) => content.refreshLikeCount(getFirestore(), `programs/${event.params.programId}`, event)
);

exports.programCommentCount = onDocumentWritten(
  { document: "programs/{programId}/comments/{commentId}", region: "us-central1" },
  (event) => content.refreshCommentCount(getFirestore(), `programs/${event.params.programId}`)
);

// ── Moderation (spec FR-113, SC-018; T119, T150) ────────────────────────────
const moderationDeps = () => ({ auth: getAuth(), messaging: getMessaging(), now: Date.now() });

/** A report was filed: hide the item when enough people (or one trusted person) reported it, and queue it for review. */
exports.onReport = onDocumentCreated(
  { document: "reports/{reportId}", region: "us-central1" },
  async (event) => {
    const out = await moderation.onReport(getFirestore(), event.data.data(), moderationDeps());
    logger.info("Report handled", { reportId: event.params.reportId, ...out });
  }
);

/** An administrator restores or deletes a hidden item. */
exports.moderateContent = onCall({ region: "us-central1", enforceAppCheck: true }, async (request) => {
  const uid = requireAdmin(request);
  const data = request.data || {};
  const out = await moderation.moderateContent(getFirestore(), data, { adminUid: uid, now: Date.now() });
  if (out.error) throw new HttpsError("invalid-argument", "That target or action is not allowed.");
  logger.info("Moderation decision", { adminUid: uid, action: out.action });
  return out;
});

// New comments, posts and replies are checked against the blocked-word list (functions/blockedWords.json).
const filterOnCreate = (document) => onDocumentCreated(
  { document, region: "us-central1" },
  async (event) => {
    const out = await moderation.filterNewContent(getFirestore(), event.data.ref.path, event.data.data(), moderationDeps());
    if (out.hidden) logger.info("Content held for review", { path: event.data.ref.path });
  }
);
exports.filterExerciseComment = filterOnCreate("exercises/{exerciseId}/comments/{commentId}");
exports.filterProgramComment = filterOnCreate("programs/{programId}/comments/{commentId}");
exports.filterGroupPost = filterOnCreate("groups/{groupId}/posts/{postId}");
exports.filterGroupReply = filterOnCreate("groups/{groupId}/posts/{postId}/replies/{replyId}");

// ── Therapist links, assignments and consent-scoped summaries (spec US9; T083-T090) ──
const { requireTherapist } = require("./roles");
const links = require("./links");
const summaries = require("./summaries");
const consistency = require("./consistency");
const rewards = require("./rewards");
const painAlerts = require("./painAlert");

// ── Therapist AI copilot (specs/002-therapist-copilot) ───────────────────────
const copilot = require("./copilot");
const { createModel, COPILOT_MODEL, COPILOT_LOCATION } = require("./copilotModel");
let copilotModel = null;
/** The Gemini client, created on first use so parameters are read at run time, not at deploy. */
const getCopilotModel = () =>
  copilotModel || (copilotModel = createModel({ model: COPILOT_MODEL.value(), location: COPILOT_LOCATION.value() }));

/**
 * A verified physiotherapist drafts an exercise's purpose, instructions, common mistakes and
 * precautions from their notes (US1). Nothing is stored or logged except counts and outcome codes.
 */
exports.draftExerciseText = onCall(
  { region: "us-central1", enforceAppCheck: true, timeoutSeconds: 30 },
  async (request) => copilot.draftExerciseText(getFirestore(), request, Date.now(), { model: getCopilotModel(), logger })
);

/**
 * A verified physiotherapist drafts a 30-day progress note for a linked patient who allows
 * AI-assisted notes (US2). Built only from the shared summary; nothing is stored or logged.
 */
exports.draftProgressNote = onCall(
  { region: "us-central1", enforceAppCheck: true, timeoutSeconds: 30 },
  async (request) => copilot.draftProgressNote(getFirestore(), request, Date.now(), { model: getCopilotModel(), logger })
);

/** Removes copilot usage counts older than 30 days (spec 002 FR-038). */
exports.copilotUsageCleanup = onSchedule(
  { schedule: "every 24 hours", region: "us-central1", timeoutSeconds: 300 },
  async () => {
    const out = await copilot.purgeOldUsage(getFirestore(), Date.now());
    logger.info("Copilot usage clean-up", out);
    return out;
  }
);

/** A verified therapist creates a 7-day invitation code. */
exports.createTherapistInvite = onCall({ region: "us-central1", enforceAppCheck: true }, async (request) => {
  const uid = requireTherapist(request);
  const out = await links.createInvite(getFirestore(), uid, Date.now());
  logger.info("Invitation code created", { therapistUid: uid });
  return out;
});

/** A patient accepts a code, choosing what to share (default nothing) and whether to alert. */
exports.acceptTherapistLink = onCall({ region: "us-central1", enforceAppCheck: true }, async (request) => {
  const uid = requireSignedIn(request);
  const out = await links.acceptInvite(getFirestore(), uid, request.data, Date.now());
  logger.info("Therapist link accepted", { patientUid: uid });
  return out;
});

/** A verified therapist assigns one of their published programs to a linked patient. */
exports.assignProgram = onCall({ region: "us-central1", enforceAppCheck: true }, async (request) => {
  const uid = requireTherapist(request);
  const db = getFirestore();
  const out = await links.assignProgram(db, uid, request.data, Date.now());
  await links.pushToUser(db, getMessaging(), request.data.patientUid, links.ASSIGNMENT_PUSH).catch((e) => logger.warn("Assignment push failed", describeError(e)));
  logger.info("Program assigned", { therapistUid: uid, patientUid: request.data.patientUid });
  return out;
});

/** A verified therapist changes an assigned plan and the patient is told, in neutral words. */
exports.updateAssignment = onCall({ region: "us-central1", enforceAppCheck: true }, async (request) => {
  const uid = requireTherapist(request);
  const db = getFirestore();
  const out = await links.updateAssignment(db, uid, request.data, Date.now());
  await links.pushToUser(db, getMessaging(), request.data.patientUid, links.ASSIGNMENT_PUSH).catch((e) => logger.warn("Assignment push failed", describeError(e)));
  logger.info("Assignment updated", { therapistUid: uid, patientUid: request.data.patientUid });
  return out;
});

/** Private exercises and programs become readable to the assigned patient, and stop when the assignment ends. */
exports.accessOnAssignment = onDocumentWritten(
  { document: "users/{uid}/enrollments/{enrollmentId}", region: "us-central1" },
  async (event) => {
    const before = event.data.before.exists ? event.data.before.data() : null;
    const after = event.data.after.exists ? event.data.after.data() : null;
    const out = await links.syncAccess(getFirestore(), event.params.uid, event.params.enrollmentId, before, after, Date.now());
    if (out.created || out.removed) logger.info("Access records synced", { patientUid: event.params.uid, ...out });
  }
);

const createdOrDeleted = (event) => event.data.before.exists !== event.data.after.exists;

/**
 * Refreshes the signed-in person's consistency record for today: a new week starts with new planned
 * and completed counts, and a missed day ends the streak, even when no session was saved to trigger
 * `consistencyFromSession`. The app calls it when Progress opens (replaces `weeklyChallenges`).
 */
exports.weeklyGoals = onCall({ region: "us-central1", enforceAppCheck: true, invoker: "public" }, async (request) => {
  const uid = request.auth && request.auth.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
  const status = await consistency.recompute(getFirestore(), uid, Date.now());
  // The week's days and points follow the same clock, so a new week resets them here too.
  await rewards.recompute(getFirestore(), uid, Date.now());
  return { status };
});

/** A session was saved or deleted: recompute the streak and weekly counts (FR-051, FR-052). */
exports.consistencyFromSession = onDocumentWritten(
  { document: "users/{uid}/exerciseSessions/{sessionId}", region: "us-central1" },
  async (event) => {
    if (!createdOrDeleted(event)) return;
    const out = await consistency.recompute(getFirestore(), event.params.uid, Date.now());
    logger.info("Consistency recomputed", { patientUid: event.params.uid, out });
  }
);

/** A session was saved or deleted: rebuild the person's points, badges and week (T166). */
exports.pointsFromSession = onDocumentWritten(
  { document: "users/{uid}/exerciseSessions/{sessionId}", region: "us-central1" },
  async (event) => {
    if (!createdOrDeleted(event)) return;
    const out = await rewards.recompute(getFirestore(), event.params.uid, Date.now());
    logger.info("Rewards recomputed", { out });
  }
);

/** A session was saved or deleted: refresh what linked therapists may see. */
exports.summaryFromSession = onDocumentWritten(
  { document: "users/{uid}/exerciseSessions/{sessionId}", region: "us-central1" },
  async (event) => {
    if (!createdOrDeleted(event)) return;
    await summaries.rebuildForPatient(getFirestore(), event.params.uid, Date.now());
    if (event.data.after.exists && painAlerts.hasSeverePainEvent(event.data.after.data())) {
      const out = await painAlerts.sendPainAlert(getFirestore(), getMessaging(), event.params.uid, Date.now());
      // No patient id or health word: the log must not show who reported severe pain (constitution II, T141).
      logger.info("Therapist alert", { sent: out.sent, reason: out.reason });
    }
  }
);

/** A pain log was added or deleted: refresh the summary and, for a severe one, alert opted-in therapists. */
exports.summaryFromPainLog = onDocumentWritten(
  { document: "users/{uid}/painLogs/{logId}", region: "us-central1" },
  async (event) => {
    if (!createdOrDeleted(event)) return;
    await summaries.rebuildForPatient(getFirestore(), event.params.uid, Date.now());
    if (event.data.after.exists && painAlerts.isSevereLog(event.data.after.data())) {
      const out = await painAlerts.sendPainAlert(getFirestore(), getMessaging(), event.params.uid, Date.now());
      // No patient id or health word: the log must not show who reported severe pain (constitution II, T141).
      logger.info("Therapist alert", { sent: out.sent, reason: out.reason });
    }
  }
);

/** A link was created, changed (categories turned on or off) or ended: rebuild or delete its summary. */
exports.summaryFromLink = onDocumentWritten(
  { document: "therapistLinks/{linkId}", region: "us-central1" },
  async (event) => {
    const after = event.data.after.exists ? event.data.after.data() : null;
    await summaries.rebuildSummary(getFirestore(), after, event.params.linkId, Date.now());
  }
);
