// Therapist copilot core and draftExerciseText (specs/002-therapist-copilot T004, T009, T012).
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

h.install(); // stub firebase-admin so FieldValue matches the fake Firestore
const copilot = require("../copilot");
const { ModelError, createModel } = require("../copilotModel");

const NOW = Date.UTC(2026, 11, 9, 10, 30); // 2026-12-09 10:30 UTC
const USAGE = "copilotUsage/t1_20261209";
const therapist = (data, uid = "t1") => ({ auth: { uid, token: { therapist: true } }, data });

const REQUEST = () => ({
  title: "Mini squat",
  bodyArea: "knee",
  goal: "strength",
  notes: "knee rehab, keep knees behind toes, stop if sharp pain",
});

const GOOD_DRAFT = () => ({
  purpose: "Builds strength in the thigh muscles that support the knee.",
  instructions: ["Stand with feet hip-width apart.", "Bend your knees a little, keeping them behind your toes.", "Stand back up slowly."],
  commonMistakes: ["Letting the knees move past the toes."],
  precautions: ["Stop and get advice from a health professional if you feel sharp pain or dizziness."],
});

/** A fake model: returns `result` (or throws it if it is an Error) and records each call. */
function fakeModel(result = GOOD_DRAFT()) {
  const calls = [];
  return {
    name: "gemini-3.8-flash",
    calls,
    async generateJson(args) {
      calls.push(args);
      if (result instanceof Error) throw result;
      return typeof result === "function" ? result(args) : structuredClone(result);
    },
  };
}

const reasonOf = (err) => err && err.details && err.details.reason;
const rejectsWith = (promise, code, reason) =>
  assert.rejects(promise, (err) => {
    assert.equal(err.code, code);
    assert.equal(reasonOf(err), reason);
    return true;
  });

// ── Shared core (T004) ───────────────────────────────────────────────────────

test("an unverified caller is refused with not-verified, and nothing is counted", async () => {
  const c = h.reset();
  const model = fakeModel();
  const req = { auth: { uid: "p1", token: {} }, data: REQUEST() };
  await rejectsWith(copilot.draftExerciseText(c.db, req, NOW, { model }), "permission-denied", "not-verified");
  const admin = { auth: { uid: "a1", token: { admin: true } }, data: REQUEST() };
  await rejectsWith(copilot.draftExerciseText(c.db, admin, NOW, { model }), "permission-denied", "not-verified");
  assert.equal(model.calls.length, 0);
  assert.deepEqual(c.db.paths("copilotUsage/"), []);
});

test("a signed-out caller is refused", async () => {
  const c = h.reset();
  await assert.rejects(copilot.draftExerciseText(c.db, { data: REQUEST() }, NOW, { model: fakeModel() }), (e) => e.code === "unauthenticated");
});

test("the daily limit is 50: the 51st request fails with limit-reached and the next UTC midnight", async () => {
  const c = h.reset();
  const model = fakeModel();
  for (let i = 0; i < 50; i += 1) await copilot.draftExerciseText(c.db, therapist(REQUEST()), NOW, { model });
  await assert.rejects(copilot.draftExerciseText(c.db, therapist(REQUEST()), NOW, { model }), (err) => {
    assert.equal(err.code, "resource-exhausted");
    assert.equal(reasonOf(err), "limit-reached");
    assert.equal(err.details.resetsAt, Date.UTC(2026, 11, 10));
    return true;
  });
  assert.equal(model.calls.length, 50);
  assert.equal(c.db.data(USAGE).count, 50);
  assert.equal(c.db.data(USAGE).outcomes["limit-reached"], 1);
  // Every request is counted in a transaction.
  assert.ok(c.db.transactions >= 51);
});

test("the limit is per therapist and per UTC day", async () => {
  const c = h.reset({ docs: { [USAGE]: { uid: "t1", day: "2026-12-09", count: 50, byKind: { exerciseText: 50 }, outcomes: {}, updatedAt: NOW } } });
  const model = fakeModel();
  await rejectsWith(copilot.draftExerciseText(c.db, therapist(REQUEST()), NOW, { model }), "resource-exhausted", "limit-reached");
  await copilot.draftExerciseText(c.db, therapist(REQUEST(), "t2"), NOW, { model }); // another therapist
  await copilot.draftExerciseText(c.db, therapist(REQUEST()), Date.UTC(2026, 11, 10, 0, 0, 1), { model }); // next day
  assert.equal(c.db.data("copilotUsage/t2_20261209").count, 1);
  assert.equal(c.db.data("copilotUsage/t1_20261210").count, 1);
});

test("usage documents hold counts and outcome codes only, never request or draft text", async () => {
  const c = h.reset();
  const model = fakeModel();
  await copilot.draftExerciseText(c.db, therapist(REQUEST()), NOW, { model });
  const usage = c.db.data(USAGE);
  assert.deepEqual(Object.keys(usage).sort(), ["byKind", "count", "day", "outcomes", "uid", "updatedAt"]);
  assert.deepEqual(usage, {
    uid: "t1", day: "2026-12-09", count: 1, byKind: { exerciseText: 1, progressNote: 0 }, outcomes: { ok: 1 }, updatedAt: NOW,
  });
  const stored = JSON.stringify([...c.db.docs.values()]);
  for (const fragment of ["knees behind toes", "Mini squat", "thigh muscles", "hip-width"]) assert.ok(!stored.includes(fragment), fragment);
});

test("a model time-out maps to model-timeout, an error to model-error and bad JSON to bad-model-output", async () => {
  const cases = [
    [new ModelError("timeout"), "deadline-exceeded", "model-timeout"],
    [new ModelError("error"), "unavailable", "model-error"],
    [new ModelError("bad-output"), "unavailable", "bad-model-output"],
    [new Error("socket hang up"), "unavailable", "model-error"],
  ];
  for (const [thrown, code, reason] of cases) {
    const c = h.reset();
    await rejectsWith(copilot.draftExerciseText(c.db, therapist(REQUEST()), NOW, { model: fakeModel(thrown) }), code, reason);
    assert.equal(c.db.data(USAGE).count, 1, reason); // counted: the model was called
    assert.equal(c.db.data(USAGE).outcomes[reason], 1, reason);
  }
});

test("a model answer that is not a JSON object is bad-model-output", async () => {
  for (const answer of [null, "text", ["a"], 3]) {
    const c = h.reset();
    await rejectsWith(copilot.draftExerciseText(c.db, therapist(REQUEST()), NOW, { model: fakeModel(() => answer) }), "unavailable", "bad-model-output");
  }
});

test("no request or draft text reaches any logger call; logs carry kind, outcome and duration", async () => {
  const c = h.reset();
  const logger = h.ctx.logger;
  await copilot.draftExerciseText(c.db, therapist(REQUEST()), NOW, { model: fakeModel(), logger });
  await copilot.draftExerciseText(c.db, therapist(REQUEST()), NOW, { model: fakeModel(new ModelError("timeout")), logger }).catch(() => {});
  const all = [...logger.entries.info, ...logger.entries.warn, ...logger.entries.error];
  assert.equal(all.length, 2);
  for (const [message, meta] of all) {
    assert.equal(message, "Copilot request");
    assert.deepEqual(Object.keys(meta).sort(), ["durationMs", "kind", "outcome"]);
  }
  assert.deepEqual(all.map(([, m]) => m.outcome), ["ok", "model-timeout"]);
  const logged = JSON.stringify(all);
  for (const fragment of ["knees", "Mini squat", "thigh", "toes"]) assert.ok(!logged.includes(fragment), fragment);
});

test("takeQuota refuses an unknown kind and recordOutcome an unknown outcome", async () => {
  const c = h.reset();
  await assert.rejects(copilot.takeQuota(c.db, "t1", "chat", NOW), /Unknown copilot kind/);
  await assert.rejects(copilot.recordOutcome(c.db, "t1", "great", NOW), /Unknown copilot outcome/);
});

// ── Usage clean-up (T009) ────────────────────────────────────────────────────

test("purgeOldUsage removes usage documents older than 30 days and keeps the rest", async () => {
  const c = h.reset({
    docs: {
      "copilotUsage/t1_20261108": { uid: "t1", day: "2026-11-08", count: 3 },
      "copilotUsage/t1_20261109": { uid: "t1", day: "2026-11-09", count: 3 },
      "copilotUsage/t1_20261110": { uid: "t1", day: "2026-11-10", count: 3 },
      "copilotUsage/t2_20261209": { uid: "t2", day: "2026-12-09", count: 1 },
    },
  });
  const out = await copilot.purgeOldUsage(c.db, NOW);
  assert.deepEqual(out, { removed: 1 }); // 2026-11-09 is exactly 30 days old and stays one more day
  assert.deepEqual(c.db.paths("copilotUsage/"), ["copilotUsage/t1_20261109", "copilotUsage/t1_20261110", "copilotUsage/t2_20261209"]);
});

// ── draftExerciseText (T012) ─────────────────────────────────────────────────

test("draftExerciseText returns the four sections, no withheld sections, and the model name", async () => {
  const c = h.reset();
  const model = fakeModel();
  const out = await copilot.draftExerciseText(c.db, therapist(REQUEST()), NOW, { model });
  assert.deepEqual(out, { ...GOOD_DRAFT(), withheld: [], precautionAdded: false, model: "gemini-3.8-flash" });
  const [call] = model.calls;
  assert.equal(call.system, copilot.EXERCISE_SYSTEM);
  assert.ok(call.prompt.includes("knees behind toes"));
  assert.deepEqual(call.schema.required, ["purpose", "instructions", "commonMistakes", "precautions"]);
});

test("input limits: title 1-80, body area required, goal up to 60, notes 1-1,000, known sections only", async () => {
  const bad = [
    null, [], "notes",
    { ...REQUEST(), title: "" }, { ...REQUEST(), title: "x".repeat(81) }, { ...REQUEST(), title: 5 },
    { ...REQUEST(), bodyArea: undefined }, { ...REQUEST(), bodyArea: "" },
    { ...REQUEST(), goal: "g".repeat(61) }, { ...REQUEST(), goal: 1 },
    { ...REQUEST(), notes: "   " }, { ...REQUEST(), notes: "n".repeat(1001) }, { ...REQUEST(), notes: undefined },
    { ...REQUEST(), sections: [] }, { ...REQUEST(), sections: ["purpose", "diagnosis"] }, { ...REQUEST(), sections: "purpose" },
    { ...REQUEST(), sections: ["purpose", "purpose"] },
  ];
  for (const data of bad) {
    const c = h.reset();
    const model = fakeModel();
    await rejectsWith(copilot.draftExerciseText(c.db, therapist(data), NOW, { model }), "invalid-argument", "invalid-input");
    assert.equal(model.calls.length, 0);
    assert.deepEqual(c.db.paths("copilotUsage/"), [], JSON.stringify(data)); // not counted
  }
  const c = h.reset();
  const ok = { ...REQUEST(), title: "x".repeat(80), goal: "g".repeat(60), notes: "n".repeat(1000) };
  await copilot.draftExerciseText(c.db, therapist(ok), NOW, { model: fakeModel() });
  const noGoal = { ...REQUEST() };
  delete noGoal.goal;
  await copilot.draftExerciseText(c.db, therapist(noGoal), NOW, { model: fakeModel() });
});

test("notes with an email address or phone number are refused with personal-details and not counted", async () => {
  for (const notes of [
    "send to ann.lee@example.com after",
    "call him on +65 9123 4567",
    "phone 91234567 if worse",
    "(020) 7946 0958 for questions",
  ]) {
    const c = h.reset();
    const model = fakeModel();
    await rejectsWith(copilot.draftExerciseText(c.db, therapist({ ...REQUEST(), notes }), NOW, { model }), "invalid-argument", "personal-details");
    assert.equal(model.calls.length, 0, notes);
    assert.deepEqual(c.db.paths("copilotUsage/"), [], notes);
  }
  // Exercise numbers are not phone numbers.
  for (const notes of ["3 sets of 10-15 reps, 2-3 times a day", "hold 30 s, rest 60 s, 2 x 10", "knee bend 0-90 degrees"]) {
    const c = h.reset();
    await copilot.draftExerciseText(c.db, therapist({ ...REQUEST(), notes }), NOW, { model: fakeModel() });
  }
});

test("draft limits are enforced: purpose 500, 12 instructions, 8 mistakes, 10 precautions, items 200", async () => {
  const long = (n) => "a".repeat(n);
  const over = {
    purpose: long(501),
    instructions: Array.from({ length: 13 }, () => "Step."),
    commonMistakes: Array.from({ length: 9 }, () => "Mistake."),
    precautions: ["Stop if you feel sharp pain.", long(201)],
  };
  const c = h.reset();
  const out = await copilot.draftExerciseText(c.db, therapist(REQUEST()), NOW, { model: fakeModel(over) });
  assert.deepEqual(out.withheld, ["purpose", "instructions", "commonMistakes", "precautions"]);
  assert.equal(out.purpose, "");
  assert.deepEqual([out.instructions, out.commonMistakes, out.precautions], [[], [], []]);
  assert.equal(c.db.data(USAGE).outcomes["ok-withheld"], 1);

  const atLimit = {
    purpose: long(500),
    instructions: Array.from({ length: 12 }, () => long(200)),
    commonMistakes: Array.from({ length: 8 }, () => "Mistake."),
    precautions: [...Array.from({ length: 9 }, () => "Keep the movement slow."), "Stop if you feel sharp pain."],
  };
  const c2 = h.reset();
  const out2 = await copilot.draftExerciseText(c2.db, therapist(REQUEST()), NOW, { model: fakeModel(atLimit) });
  assert.deepEqual(out2.withheld, []);
  assert.equal(out2.instructions.length, 12);
  assert.equal(out2.precautions.length, 10);
});

test("the stop-if-pain precaution is appended when missing (precautionAdded), within the 10-item limit", async () => {
  const c = h.reset();
  const draft = { ...GOOD_DRAFT(), precautions: ["Keep your back straight."] };
  const out = await copilot.draftExerciseText(c.db, therapist(REQUEST()), NOW, { model: fakeModel(draft) });
  assert.equal(out.precautionAdded, true);
  assert.deepEqual(out.precautions, ["Keep your back straight.", copilot.STANDARD_PRECAUTION]);

  const full = { ...GOOD_DRAFT(), precautions: Array.from({ length: 10 }, (_, i) => `Keep it slow ${i}.`) };
  const out2 = await copilot.draftExerciseText(h.reset().db, therapist(REQUEST()), NOW, { model: fakeModel(full) });
  assert.equal(out2.precautions.length, 10);
  assert.equal(out2.precautions.at(-1), copilot.STANDARD_PRECAUTION);
  assert.equal(out2.precautionAdded, true);

  const present = await copilot.draftExerciseText(h.reset().db, therapist(REQUEST()), NOW, { model: fakeModel() });
  assert.equal(present.precautionAdded, false);
});

test("only the requested sections are drafted and returned", async () => {
  const c = h.reset();
  const model = fakeModel({ precautions: ["Stop if you feel sharp pain."], purpose: "Should not be returned." });
  const out = await copilot.draftExerciseText(c.db, therapist({ ...REQUEST(), sections: ["precautions"] }), NOW, { model });
  assert.deepEqual(Object.keys(out).sort(), ["model", "precautionAdded", "precautions", "withheld"]);
  assert.deepEqual(model.calls[0].schema.required, ["precautions"]);
  assert.deepEqual(Object.keys(model.calls[0].schema.properties), ["precautions"]);
  assert.ok(model.calls[0].prompt.startsWith("Draft these sections: precautions."));
});

test("a requested section missing from the model answer is withheld, not invented", async () => {
  const c = h.reset();
  const draft = GOOD_DRAFT();
  delete draft.commonMistakes;
  const out = await copilot.draftExerciseText(c.db, therapist(REQUEST()), NOW, { model: fakeModel(draft) });
  assert.deepEqual(out.withheld, ["commonMistakes"]);
  assert.deepEqual(out.commonMistakes, []);
});

// ── Wiring in index.js ───────────────────────────────────────────────────────

test("draftExerciseText is an App Check callable in us-central1 with a 30 s time-out", () => {
  const idx = h.loadIndex();
  assert.equal(typeof idx.draftExerciseText, "function");
  assert.deepEqual(
    { region: idx.draftExerciseText.options.region, appCheck: idx.draftExerciseText.options.enforceAppCheck, timeout: idx.draftExerciseText.options.timeoutSeconds },
    { region: "us-central1", appCheck: true, timeout: 30 }
  );
});

test("the copilot usage clean-up runs daily and removes old usage", async () => {
  const idx = h.loadIndex();
  assert.equal(idx.copilotUsageCleanup.options.schedule, "every 24 hours");
  const c = h.reset({ docs: { "copilotUsage/t1_20260101": { uid: "t1", day: "2026-01-01", count: 1 } } });
  h.freezeTime({ after: () => {} }, NOW);
  await idx.copilotUsageCleanup();
  assert.deepEqual(c.db.paths("copilotUsage/"), []);
});

// ── Model wrapper (T005) ─────────────────────────────────────────────────────

test("createModel asks for JSON at temperature 0.2 with the schema and no tools, and parses the answer", async () => {
  const seen = [];
  const client = { models: { generateContent: async (req) => { seen.push(req); return { text: '{"purpose":"x"}' }; } } };
  const model = createModel({ model: "gemini-3.8-flash", location: "us", client });
  const out = await model.generateJson({ system: "S", prompt: "P", schema: { type: "object" } });
  assert.deepEqual(out, { purpose: "x" });
  const [req] = seen;
  assert.equal(req.model, "gemini-3.8-flash");
  assert.equal(req.contents, "P");
  assert.equal(req.config.systemInstruction, "S");
  assert.equal(req.config.temperature, 0.2);
  assert.equal(req.config.responseMimeType, "application/json");
  assert.deepEqual(req.config.responseJsonSchema, { type: "object" });
  assert.equal(req.config.tools, undefined);
});

test("createModel maps a slow call to timeout, a failure to error and non-JSON to bad-output", async () => {
  const slow = { models: { generateContent: () => new Promise(() => {}) } };
  await assert.rejects(createModel({ model: "m", location: "us", client: slow }).generateJson({ system: "", prompt: "", schema: {}, timeoutMs: 20 }), (e) => e.kind === "timeout");
  const broken = { models: { generateContent: async () => { throw new Error("500"); } } };
  await assert.rejects(createModel({ model: "m", location: "us", client: broken }).generateJson({ system: "", prompt: "", schema: {} }),
    (e) => e.kind === "error" && e.cause.message === "500"); // kept for the owner's smoke test, never logged
  const prose = { models: { generateContent: async () => ({ text: "Sure! Here is" }) } };
  await assert.rejects(createModel({ model: "m", location: "us", client: prose }).generateJson({ system: "", prompt: "", schema: {} }), (e) => e.kind === "bad-output");
  const empty = { models: { generateContent: async () => ({}) } };
  await assert.rejects(createModel({ model: "m", location: "us", client: empty }).generateJson({ system: "", prompt: "", schema: {} }), (e) => e.kind === "bad-output");
});

test("createModel uses Vertex AI at the multi-region us host through the SDK (no API key)", () => {
  const { GoogleGenAI } = require("@google/genai");
  const ai = new GoogleGenAI({ vertexai: true, project: "demo-physiolens", location: "us" });
  assert.equal(ai.apiClient.getBaseUrl(), "https://aiplatform.us.rep.googleapis.com/");
  assert.equal(ai.vertexai, true);
});

// ── draftProgressNote (T031; FR-020 to FR-025, SC-004, SC-006) ────────────────

const NOTE_NOW = Date.UTC(2026, 11, 9, 10, 30);
const ALL = { adherence: true, painTrend: true, formQuality: true, sessionHistory: true };
const noteLink = (extra = {}) => ({
  therapistUid: "t1", patientUid: "p1", status: "active", sharedCategories: { ...ALL }, aiNotesAllowed: true,
  alertsOptIn: false, therapistUsername: "physio_amy", patientUsername: "pat_secret_name", createdAt: 1, endedAt: null, endedBy: null, ...extra,
});
const fullSummary = () => ({
  updatedAt: NOTE_NOW,
  adherence: { plannedDays: 20, completedDays: 18, streak: 6 },
  painTrend: [{ date: "2026-11-12", level: 6 }, { date: "2026-12-08", level: 3 }],
  formQuality: [{ date: "2026-11-20", goodRepRate: 0.71 }, { date: "2026-12-08", goodRepRate: 0.86 }],
  recentSessions: [{ date: "2026-12-08", exerciseId: "exSecretId", repsGood: 9, repsTotal: 10 }],
});
const noteDocs = (link = noteLink(), summary = fullSummary()) => ({
  "therapistLinks/t1_p1": link,
  ...(summary ? { "patientSummaries/t1_p1": summary } : {}),
});
const GOOD_NOTE = () => ({
  summary: "Completed 18 of 20 planned days with a 6-day streak; pain fell from 6 to 3 out of 10.",
  sections: [
    { category: "adherence", text: "18 of 20 planned days completed, streak of 6 days." },
    { category: "painTrend", text: "Pain was 6 on 2026-11-12 and 3 on 2026-12-08." },
    { category: "formQuality", text: "Good-rep rate rose from 71% to 86%." },
    { category: "sessionHistory", text: "Last session: 9 of 10 reps with good form." },
  ],
  pointsToDiscuss: ["Ask how the exercises feel now that pain is lower."],
});
const noteCall = (uid = "t1") => therapist({ linkId: "t1_p1" }, uid);

test("draftProgressNote returns a checked note with the categories and dates it covers", async () => {
  const c = h.reset({ docs: noteDocs() });
  const model = fakeModel(GOOD_NOTE());
  const out = await copilot.draftProgressNote(c.db, noteCall(), NOTE_NOW, { model });
  assert.deepEqual(out, {
    ...GOOD_NOTE(), coveredCategories: ["adherence", "painTrend", "formQuality", "sessionHistory"],
    from: "2026-11-10", to: "2026-12-09", withheld: [], model: "gemini-3.8-flash",
  });
  assert.equal(c.db.data(USAGE).byKind.progressNote, 1);
  assert.equal(c.db.data(USAGE).outcomes.ok, 1);
  // Nothing about the note is stored (FR-025).
  const stored = JSON.stringify([...c.db.docs.entries()].filter(([p]) => !p.startsWith("therapistLinks/") && !p.startsWith("patientSummaries/")));
  assert.ok(!stored.includes("streak of 6"));
});

test("refused without a link, for another therapist's link, or an ended link (no-link), and not counted", async () => {
  for (const docs of [{}, noteDocs(noteLink({ therapistUid: "t2" })), noteDocs(noteLink({ status: "ended" }))]) {
    const c = h.reset({ docs });
    const model = fakeModel(GOOD_NOTE());
    await rejectsWith(copilot.draftProgressNote(c.db, noteCall(), NOTE_NOW, { model }), "permission-denied", "no-link");
    assert.equal(model.calls.length, 0);
    assert.deepEqual(c.db.paths("copilotUsage/"), []);
  }
});

test("refused without the patient's AI permission (ai-not-allowed), including links without the field", async () => {
  const noField = noteLink();
  delete noField.aiNotesAllowed;
  for (const link of [noteLink({ aiNotesAllowed: false }), noField]) {
    const c = h.reset({ docs: noteDocs(link) });
    const model = fakeModel(GOOD_NOTE());
    await rejectsWith(copilot.draftProgressNote(c.db, noteCall(), NOTE_NOW, { model }), "failed-precondition", "ai-not-allowed");
    assert.equal(model.calls.length, 0);
  }
});

test("refused when nothing is shared (nothing-shared) or the summary is empty (nothing-to-summarise), not counted", async () => {
  const none = { adherence: false, painTrend: false, formQuality: false, sessionHistory: false };
  const c1 = h.reset({ docs: noteDocs(noteLink({ sharedCategories: none })) });
  await rejectsWith(copilot.draftProgressNote(c1.db, noteCall(), NOTE_NOW, { model: fakeModel() }), "failed-precondition", "nothing-shared");
  for (const summary of [null, { updatedAt: 1 }, { updatedAt: 1, painTrend: [], recentSessions: [] }]) {
    const c = h.reset({ docs: noteDocs(noteLink({ sharedCategories: { ...none, painTrend: true, sessionHistory: true } }), summary) });
    const model = fakeModel(GOOD_NOTE());
    await rejectsWith(copilot.draftProgressNote(c.db, noteCall(), NOTE_NOW, { model }), "failed-precondition", "nothing-to-summarise");
    assert.equal(model.calls.length, 0);
    assert.deepEqual(c.db.paths("copilotUsage/"), []);
  }
});

test("an unverified caller or a malformed link id is refused before any read", async () => {
  const c = h.reset({ docs: noteDocs() });
  await rejectsWith(copilot.draftProgressNote(c.db, { auth: { uid: "t1", token: {} }, data: { linkId: "t1_p1" } }, NOTE_NOW, { model: fakeModel() }), "permission-denied", "not-verified");
  for (const data of [{}, { linkId: "" }, { linkId: 5 }, { linkId: "../users/p1" }, { linkId: "a".repeat(301) }, null]) {
    await rejectsWith(copilot.draftProgressNote(c.db, therapist(data), NOTE_NOW, { model: fakeModel() }), "invalid-argument", "invalid-input");
  }
  assert.deepEqual(c.db.reads.filter((p) => p.startsWith("therapistLinks/") || p.startsWith("patientSummaries/")), []);
});

test("the model input holds no uid, username, link id or exercise id, and only shared categories, for every combination (SC-004)", async () => {
  for (let mask = 1; mask < 16; mask += 1) {
    const sharedCategories = {
      adherence: Boolean(mask & 1), painTrend: Boolean(mask & 2), formQuality: Boolean(mask & 4), sessionHistory: Boolean(mask & 8),
    };
    // The stored summary holds every category, as if sharing had just been narrowed: only shared ones may go out.
    const c = h.reset({ docs: noteDocs(noteLink({ sharedCategories }), fullSummary()) });
    const model = fakeModel(() => ({ summary: "Figures for the period.", sections: [], pointsToDiscuss: [] }));
    const out = await copilot.draftProgressNote(c.db, noteCall(), NOTE_NOW, { model });
    const sent = JSON.stringify(model.calls[0]);
    for (const secret of ["t1", "p1", "t1_p1", "physio_amy", "pat_secret_name", "exSecretId", "exerciseId", "uid"]) {
      assert.ok(!sent.includes(`"${secret}"`) && !sent.includes(secret === "t1" || secret === "p1" ? `${secret}_` : secret), `${mask}: ${secret}`);
    }
    const input = JSON.parse(model.calls[0].prompt.split("\n").at(-1));
    const expected = Object.keys(sharedCategories).filter((k) => sharedCategories[k]);
    assert.deepEqual(Object.keys(input.categories).sort(), expected.sort(), String(mask));
    assert.deepEqual(out.coveredCategories.sort(), expected.sort());
    assert.deepEqual(model.calls[0].schema.properties.sections.items.properties.category.enum.sort(), expected.sort());
  }
});

test("a link ended or AI permission withdrawn during the call returns access-ended and drops the draft", async () => {
  for (const change of [{ status: "ended" }, { aiNotesAllowed: false }, { sharedCategories: { adherence: false, painTrend: false, formQuality: false, sessionHistory: false } }]) {
    const c = h.reset({ docs: noteDocs() });
    const model = fakeModel(() => {
      c.db.docs.set("therapistLinks/t1_p1", { ...c.db.data("therapistLinks/t1_p1"), ...change });
      return GOOD_NOTE();
    });
    await rejectsWith(copilot.draftProgressNote(c.db, noteCall(), NOTE_NOW, { model }), "permission-denied", "access-ended");
    assert.equal(c.db.data(USAGE).outcomes["access-ended"], 1);
  }
});

test("a category the patient stopped sharing during the call is left out of the note", async () => {
  const c = h.reset({ docs: noteDocs() });
  const model = fakeModel(() => {
    c.db.docs.set("therapistLinks/t1_p1", { ...c.db.data("therapistLinks/t1_p1"), sharedCategories: { ...ALL, painTrend: false } });
    return GOOD_NOTE();
  });
  const out = await copilot.draftProgressNote(c.db, noteCall(), NOTE_NOW, { model });
  assert.deepEqual(out.coveredCategories, ["adherence", "formQuality", "sessionHistory"]);
  assert.ok(!out.sections.some((s) => s.category === "painTrend"));
});

test("a part with a number not in the figures sent is withheld (FR-023, SC-006)", async () => {
  const note = GOOD_NOTE();
  note.summary = "Average pain was 4.5 over the period."; // an average: not a figure the therapist can see
  note.sections[0].text = "19 of 20 planned days completed."; // wrong figure
  note.pointsToDiscuss = ["Ask about the 13 sessions missed."];
  const c = h.reset({ docs: noteDocs() });
  const out = await copilot.draftProgressNote(c.db, noteCall(), NOTE_NOW, { model: fakeModel(note) });
  assert.deepEqual(out.withheld, ["summary", "adherence", "pointsToDiscuss"]);
  assert.equal(out.summary, "");
  assert.deepEqual(out.sections.map((s) => s.category), ["painTrend", "formQuality", "sessionHistory"]);
  assert.deepEqual(out.pointsToDiscuss, []);
  assert.equal(c.db.data(USAGE).outcomes["ok-withheld"], 1);
});

test("a diagnosis, medicine, program change or instruction to the patient is withheld (FR-024)", async () => {
  const note = GOOD_NOTE();
  note.sections[1].text = "Pain of 6 suggests a tendinopathy.";
  note.sections[2].text = "Change the program to add lunges.";
  note.pointsToDiscuss = ["You should keep going with the squats."];
  const c = h.reset({ docs: noteDocs() });
  const out = await copilot.draftProgressNote(c.db, noteCall(), NOTE_NOW, { model: fakeModel(note) });
  assert.deepEqual(out.withheld, ["painTrend", "formQuality", "pointsToDiscuss"]);
});

test("note limits: summary 600, sections 400, at most 5 points of 200; extra or unknown sections are ignored", async () => {
  const note = GOOD_NOTE();
  note.summary = "a".repeat(601);
  note.sections = [...note.sections, { category: "recovery", text: "Recovery context." }, { category: "adherence", text: "Duplicate 18." }];
  note.sections[3].text = "b".repeat(401);
  note.pointsToDiscuss = ["One.", "Two.", "Three.", "Four.", "Five.", "Six."];
  const c = h.reset({ docs: noteDocs() });
  const out = await copilot.draftProgressNote(c.db, noteCall(), NOTE_NOW, { model: fakeModel(note) });
  assert.deepEqual(out.withheld, ["summary", "sessionHistory", "pointsToDiscuss"]);
  assert.equal(out.sections[0].text, "18 of 20 planned days completed, streak of 6 days.");
  assert.ok(!out.sections.some((s) => s.category === "recovery"));
});

test("progress notes share the daily limit and the model error mapping with exercise drafts", async () => {
  const c = h.reset({ docs: { ...noteDocs(), [USAGE]: { uid: "t1", day: "2026-12-09", count: 50, byKind: { exerciseText: 50 }, outcomes: {}, updatedAt: 1 } } });
  await rejectsWith(copilot.draftProgressNote(c.db, noteCall(), NOTE_NOW, { model: fakeModel() }), "resource-exhausted", "limit-reached");
  const c2 = h.reset({ docs: noteDocs() });
  await rejectsWith(copilot.draftProgressNote(c2.db, noteCall(), NOTE_NOW, { model: fakeModel(new ModelError("timeout")) }), "deadline-exceeded", "model-timeout");
  const c3 = h.reset({ docs: noteDocs() });
  await rejectsWith(copilot.draftProgressNote(c3.db, noteCall(), NOTE_NOW, { model: fakeModel(() => "prose") }), "unavailable", "bad-model-output");
});

test("progress-note logs carry kind, outcome and duration only", async () => {
  const c = h.reset({ docs: noteDocs() });
  const logger = h.ctx.logger;
  await copilot.draftProgressNote(c.db, noteCall(), NOTE_NOW, { model: fakeModel(GOOD_NOTE()), logger });
  const [message, meta] = logger.entries.info.at(-1);
  assert.equal(message, "Copilot request");
  assert.deepEqual(meta.kind, "progressNote");
  assert.deepEqual(Object.keys(meta).sort(), ["durationMs", "kind", "outcome"]);
});

test("draftProgressNote is an App Check callable in us-central1 with a 30 s time-out", () => {
  const idx = h.loadIndex();
  const o = idx.draftProgressNote.options;
  assert.deepEqual({ region: o.region, appCheck: o.enforceAppCheck, timeout: o.timeoutSeconds }, { region: "us-central1", appCheck: true, timeout: 30 });
});

test("allowedNumbers and figuresMatch: figures, whole percentages, dates, counts and the pain scale", () => {
  const input = copilot.buildNoteInput(fullSummary(), ["adherence", "painTrend", "formQuality"], NOTE_NOW);
  const allowed = copilot.allowedNumbers(input);
  assert.ok(copilot.figuresMatch("18 of 20 days, streak 6, pain 6 to 3 out of 10, 71% to 86%, 30 days, 2026-11-12", allowed));
  assert.ok(!copilot.figuresMatch("pain averaged 4.5", allowed));
  assert.ok(!copilot.figuresMatch("75% of reps", allowed));
});
