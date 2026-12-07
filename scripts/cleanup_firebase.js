#!/usr/bin/env node
// Deletes the test accounts the agent testers created in the real Firebase project, and their data.
// Scope (on purpose narrow): Auth users whose e-mail is success+<name>@simulator.amazonses.com
// (the address briefs/chorevo.md tells the agents to use) AND created in the last MAX_AGE_HOURS.
// Per user: users/<uid> (recursive), leaderboardStats/<uid>, usernames/* owned by the uid,
// comments written by the uid, likes under danceLibrary/*/likes/<uid>, then the Auth user.
// Also sweeps comments whose text starts with QA- (the agents' prefix) made in the same window,
// even when their account is already gone. Per-dance queries only: no collection-group index.
// Prints counts only: the logs of a public repo are public.
// Env: FIREBASE_PROJECT (required), MAX_AGE_HOURS (default 48), DRY_RUN=1 (list counts, delete nothing).
// Credentials come from Application Default Credentials (google-github-actions/auth).
'use strict';
const path = require('path');
const { createRequire } = require('module');
const req = createRequire(path.join(__dirname, '..', 'functions', 'package.json'));
const { initializeApp } = req('firebase-admin/app');
const { getAuth } = req('firebase-admin/auth');
const { getFirestore } = req('firebase-admin/firestore');

const PROJECT = process.env.FIREBASE_PROJECT;
if (!PROJECT) { console.error('FIREBASE_PROJECT is required'); process.exit(1); }
const DRY = process.env.DRY_RUN === '1';
const MAX_AGE_MS = Number(process.env.MAX_AGE_HOURS || 48) * 3600 * 1000;
const TEST_EMAIL = /^success\+[a-z0-9._-]+@simulator\.amazonses\.com$/i;

initializeApp({ projectId: PROJECT });
const db = getFirestore();
const auth = getAuth();
let failures = 0;
const step = async (label, fn) => {
  try { return await fn(); } catch (e) { failures++; console.error(`::warning::${label} failed: ${e.code || e.message}`); return 0; }
};

async function testUsers() {
  const found = []; let token;
  do {
    const page = await auth.listUsers(1000, token);
    for (const u of page.users) {
      const age = Date.now() - Date.parse(u.metadata.creationTime);
      if (TEST_EMAIL.test(u.email || '') && age >= 0 && age <= MAX_AGE_MS) found.push(u.uid);
    }
    token = page.pageToken;
  } while (token);
  return found;
}

async function deleteRefs(refs) {
  for (let i = 0; i < refs.length; i += 400) {
    const batch = db.batch();
    refs.slice(i, i + 400).forEach((r) => batch.delete(r));
    await batch.commit();
  }
  return refs.length;
}

(async () => {
  const uids = await testUsers();
  const set = new Set(uids);
  console.log(`Test accounts to clean: ${uids.length}${DRY ? ' (dry run, nothing deleted)' : ''}`);
  const dances = (await step('list dances', async () => (await db.collection('danceLibrary').select().get()).docs.map((d) => d.id))) || [];
  // 1. comments: written by a test account, or QA- text made inside the window (orphans of deleted accounts)
  const comments = [];
  for (const id of dances) {
    const snap = await step('find comments', () => db.collection(`danceLibrary/${id}/comments`).where('text', '>=', 'QA-').where('text', '<', 'QA.').get());
    for (const d of (snap && snap.docs) || []) {
      const c = d.data();
      if (set.has(c.uid) || (Number(c.createdAt) >= Date.now() - MAX_AGE_MS)) comments.push(d.ref);
    }
  }
  console.log(`Comments to delete: ${comments.length}`);
  if (!DRY) await step('delete comments', () => deleteRefs(comments));
  if (!uids.length) return;
  let names = 0;
  for (const uid of uids) {
    const refs = await step('find usernames', async () => (await db.collection('usernames').where('uid', '==', uid).get()).docs.map((d) => d.ref)) || [];
    names += refs.length;
    if (DRY) continue;
    await step('delete usernames', () => deleteRefs(refs));
    await step('delete likes', () => deleteRefs(dances.map((id) => db.doc(`danceLibrary/${id}/likes/${uid}`))));
    await step('delete leaderboardStats', () => db.doc(`leaderboardStats/${uid}`).delete());
    await step('delete user data', () => db.recursiveDelete(db.doc(`users/${uid}`)));
  }
  console.log(`Usernames matched: ${names}`);
  if (!DRY) {
    const res = await auth.deleteUsers(uids);
    console.log(`Auth users deleted: ${res.successCount}, failed: ${res.failureCount}`);
    if (res.failureCount) failures++;
  }
})().then(() => process.exit(failures ? 1 : 0), (e) => { console.error(e.message); process.exit(1); });
