#!/usr/bin/env node
// Owner-only smoke test of the therapist copilot against the REAL model (spec 002 quickstart
// scenarios 7 and 8, without the app). It sends the same prompts and runs the same safety and
// figure checks as the deployed functions, using made-up exercise notes and made-up patient
// figures. It reads and writes no Firestore data and stores nothing. Agents never run it.
//
// Needs, once: the Vertex AI API enabled on the project, and
//   gcloud auth application-default login
//   gcloud auth application-default set-quota-project chorevo-dea05
//
// Run from functions/:
//   node scripts/copilot-smoke.js            (both)
//   node scripts/copilot-smoke.js exercise   (exercise text only)
//   node scripts/copilot-smoke.js note       (progress note only)
// Optional: COPILOT_MODEL, COPILOT_LOCATION, GOOGLE_CLOUD_PROJECT environment variables.
const copilot = require("../copilot");
const { createModel } = require("../copilotModel");

const project = process.env.GOOGLE_CLOUD_PROJECT || process.env.GCLOUD_PROJECT || "chorevo-dea05";
const modelName = process.env.COPILOT_MODEL || "gemini-3.8-flash";
const location = process.env.COPILOT_LOCATION || "us";
const model = createModel({ model: modelName, location, project });
const LIMIT_MS = 15000; // spec 002 SC-002

async function timed(work) {
  const start = Date.now();
  const out = await work();
  return { out, ms: Date.now() - start };
}

function explain(err) {
  const cause = err && err.cause;
  const text = (cause && (cause.message || String(cause))) || (err && err.message) || String(err);
  console.log(`  FAILED (${err && err.kind ? err.kind : "error"}): ${text.slice(0, 600)}`);
  if (/not been used|disabled|SERVICE_DISABLED/i.test(text)) console.log("  -> Enable the Vertex AI API for the project (step 1).");
  if (/PERMISSION_DENIED|403/i.test(text)) console.log("  -> Your account needs the Vertex AI User role on the project.");
  if (/default credentials|Could not load|invalid_grant|reauth/i.test(text)) console.log("  -> Run: gcloud auth application-default login");
  if (/NOT_FOUND|404|was not found/i.test(text)) console.log(`  -> Model ${modelName} is not available at "${location}". Try COPILOT_MODEL=gemini-3.5-flash.`);
  if (/billing/i.test(text)) console.log("  -> The project needs billing (Blaze plan) for Vertex AI.");
}

function speed(ms) {
  return `${ms} ms ${ms <= LIMIT_MS ? "(within 15 s)" : "(SLOWER than 15 s)"}`;
}

async function exercise() {
  console.log("\n=== Exercise text draft (Draft with AI) ===");
  const req = copilot.parseExerciseRequest({
    title: "Mini squat",
    bodyArea: "KNEE",
    goal: "strength",
    notes: "knee rehab, keep knees behind toes, go down slowly over 3 seconds, small range only, hold a chair if wobbly, stop if sharp pain",
  });
  try {
    const { out: raw, ms } = await timed(() => model.generateJson({
      system: copilot.EXERCISE_SYSTEM, prompt: copilot.buildExercisePrompt(req), schema: copilot.exerciseSchema(req.sections),
    }));
    const checked = copilot.checkExerciseDraft(raw, req.sections);
    console.log(`  Model ${modelName} at ${location}: ${speed(ms)}`);
    console.log(JSON.stringify(checked.draft, null, 2));
    console.log(`  Withheld by the safety check: ${checked.withheld.length ? checked.withheld.join(", ") : "nothing"}`);
    console.log(`  Stop-if-pain line added by the server: ${checked.precautionAdded ? "yes" : "no (the model wrote one)"}`);
    if (checked.withheld.length) console.log("  Model's original text for comparison:", JSON.stringify(raw, null, 2));
    return true;
  } catch (err) {
    explain(err);
    return false;
  }
}

async function note() {
  console.log("\n=== Progress note (made-up patient sharing adherence and pain trend) ===");
  const now = Date.now();
  const day = (n) => new Date(now - n * 86400000).toISOString().slice(0, 10);
  const summary = {
    adherence: { plannedDays: 20, completedDays: 17, streak: 5 },
    painTrend: [{ date: day(25), level: 6 }, { date: day(14), level: 5 }, { date: day(2), level: 3 }],
    formQuality: [{ date: day(3), goodRepRate: 0.8 }], // not shared below: must not reach the model
    recentSessions: [{ date: day(1), exerciseId: "secretExerciseId", repsGood: 9, repsTotal: 10 }],
  };
  const shared = ["adherence", "painTrend"];
  const input = copilot.buildNoteInput(summary, shared, now);
  const categories = Object.keys(input.categories);
  try {
    const { out: raw, ms } = await timed(() => model.generateJson({
      system: copilot.NOTE_SYSTEM, prompt: copilot.buildNotePrompt(input), schema: copilot.noteSchema(categories),
    }));
    const checked = copilot.checkNoteDraft(raw, categories, copilot.allowedNumbers(input));
    console.log(`  Model ${modelName} at ${location}: ${speed(ms)}`);
    console.log("  Figures sent:", JSON.stringify(input.categories));
    console.log(JSON.stringify({ summary: checked.summary, sections: checked.sections, pointsToDiscuss: checked.pointsToDiscuss }, null, 2));
    console.log(`  Withheld (safety, or a figure not in the data): ${checked.withheld.length ? checked.withheld.join(", ") : "nothing"}`);
    if (checked.withheld.length) console.log("  Model's original text for comparison:", JSON.stringify(raw, null, 2));
    return true;
  } catch (err) {
    explain(err);
    return false;
  }
}

async function main() {
  const which = process.argv[2] || "both";
  console.log(`Project ${project}, model ${modelName}, location ${location}. Made-up data only; nothing is stored.`);
  const results = [];
  if (which === "both" || which === "exercise") results.push(await exercise());
  if (which === "both" || which === "note") results.push(await note());
  process.exitCode = results.every(Boolean) ? 0 : 1;
}

main();
