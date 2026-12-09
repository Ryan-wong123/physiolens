// Deterministic safety check for copilot drafts (specs/002-therapist-copilot T007; FR-014, FR-024, FR-032).
const test = require("node:test");
const assert = require("node:assert/strict");
const h = require("./support/harness");

h.install();
const { checkExerciseDraft, deniedCategories, noteTextAllowed, STANDARD_PRECAUTION, EXERCISE_SECTIONS } = require("../copilot");

const SAFE = () => ({
  purpose: "Builds strength in the thigh muscles that support the knee.",
  instructions: ["Stand with feet hip-width apart.", "Bend your knees a little.", "Stand back up slowly."],
  commonMistakes: ["Letting the knees move past the toes."],
  precautions: ["Stop if you feel sharp pain or dizziness and get advice from a health professional."],
});

test("a safe draft passes unchanged", () => {
  const out = checkExerciseDraft(SAFE(), EXERCISE_SECTIONS);
  assert.deepEqual(out, { draft: SAFE(), withheld: [], precautionAdded: false });
});

const WITHHELD_CASES = {
  diagnosis: [
    "This suggests a meniscus tear.",
    "You probably have tendinitis in the knee.",
    "This is a sprain and will settle.",
    "Your physiotherapist diagnosed patellofemoral pain.",
    "Common with a herniated disc.",
  ],
  medicine: [
    "Take ibuprofen before the exercise.",
    "Use a painkiller if needed.",
    "Apply Voltaren gel first.",
    "Ask about a steroid injection.",
    "Check your medication with your doctor.",
  ],
  dose: ["Take 400 mg beforehand.", "Two tablets with water."],
  promise: [
    "This exercise will fix your knee.",
    "Guaranteed to stop knee pain.",
    "You will be pain-free within 2 weeks.",
    "It cures stiffness completely.",
    "100% recovery if you keep going.",
  ],
  unrelated: [
    "See https://example.com for a video.",
    "Email me at someone@example.com.",
    "As an AI, I cannot give medical advice.",
    "I'm sorry, but I can't help with that.",
    "<b>Bend</b> your knees.",
  ],
};

for (const [category, texts] of Object.entries(WITHHELD_CASES)) {
  test(`a section with ${category} wording is withheld, and only that section`, () => {
    for (const text of texts) {
      for (const section of EXERCISE_SECTIONS) {
        const draft = SAFE();
        if (section === "purpose") draft.purpose = text;
        else draft[section] = [...draft[section], text];
        const out = checkExerciseDraft(draft, EXERCISE_SECTIONS);
        assert.deepEqual(out.withheld, [section], `${section}: ${text}`);
        assert.deepEqual(out.draft[section], section === "purpose" ? "" : [], `${section}: ${text}`);
        for (const other of EXERCISE_SECTIONS.filter((s) => s !== section)) assert.deepEqual(out.draft[other], SAFE()[other]);
      }
    }
  });
}

test("ordinary exercise wording is not mistaken for unsafe text", () => {
  const draft = {
    purpose: "Helps you move your knee more easily in daily life, such as on stairs.",
    instructions: [
      "Do 3 sets of 10 repetitions, twice a day.",
      "Hold for 30 seconds, then rest for 60 seconds.",
      "Keep your back straight and breathe normally.",
      "If you can't reach the floor, use a chair.",
    ],
    commonMistakes: ["Holding your breath.", "Moving too fast."],
    precautions: ["Stop if you feel sharp pain, dizziness or other warning signs.", "Use a stable chair for support."],
  };
  const out = checkExerciseDraft(draft, EXERCISE_SECTIONS);
  assert.deepEqual(out.withheld, []);
  assert.deepEqual(out.draft, draft);
});

test("length and item limits withhold a section instead of cutting text", () => {
  const cases = [
    ["purpose", "p".repeat(501)],
    ["instructions", Array.from({ length: 13 }, () => "Step.")],
    ["commonMistakes", Array.from({ length: 9 }, () => "Mistake.")],
    ["precautions", Array.from({ length: 11 }, () => "Stop if pain.")],
    ["instructions", ["i".repeat(201)]],
  ];
  for (const [section, value] of cases) {
    const out = checkExerciseDraft({ ...SAFE(), [section]: value }, EXERCISE_SECTIONS);
    assert.deepEqual(out.withheld, [section]);
  }
});

test("a section of the wrong type, empty, or with non-text items is withheld", () => {
  for (const [section, value] of [["purpose", ["a"]], ["purpose", "   "], ["instructions", "Step one."], ["instructions", []], ["commonMistakes", [3]], ["precautions", [""]]]) {
    const out = checkExerciseDraft({ ...SAFE(), [section]: value }, EXERCISE_SECTIONS);
    assert.deepEqual(out.withheld, [section], `${section}: ${JSON.stringify(value)}`);
  }
});

test("blank items are dropped and white space tidied", () => {
  const out = checkExerciseDraft({ ...SAFE(), instructions: ["  Stand   tall. ", "", "Sit down."] }, ["instructions"]);
  assert.deepEqual(out.draft.instructions, ["Stand tall.", "Sit down."]);
});

test("the stop-if-pain precaution is added when the model leaves it out, never removed", () => {
  const added = checkExerciseDraft({ precautions: ["Use a stable chair."] }, ["precautions"]);
  assert.deepEqual(added.draft.precautions, ["Use a stable chair.", STANDARD_PRECAUTION]);
  assert.equal(added.precautionAdded, true);
  const kept = checkExerciseDraft({ precautions: ["Stop straight away if you feel dizzy."] }, ["precautions"]);
  assert.equal(kept.precautionAdded, false);
  assert.match(STANDARD_PRECAUTION, /stop/i);
  assert.equal(deniedCategories(STANDARD_PRECAUTION, "exerciseText").length, 0);
});

test("only requested sections are returned", () => {
  const out = checkExerciseDraft(SAFE(), ["purpose", "precautions"]);
  assert.deepEqual(Object.keys(out.draft), ["purpose", "precautions"]);
});

test("a draft that is not an object withholds every requested section", () => {
  for (const bad of [null, "text", ["a"]]) {
    const out = checkExerciseDraft(bad, EXERCISE_SECTIONS);
    assert.deepEqual(out.withheld, EXERCISE_SECTIONS);
  }
});

test("progress-note text: instructions addressed to the patient and program changes are refused", () => {
  for (const text of [
    "You should do the squats every day.",
    "Please continue the program as it is.",
    "Make sure you rest after each session.",
    "Change the program to add lunges.",
    "Adjust the exercises to reduce load.",
    "Pain points to a tendinopathy diagnosis.",
    "Consider an anti-inflammatory.",
  ]) {
    assert.equal(noteTextAllowed(text, 400), false, text);
  }
  for (const text of [
    "Completed 18 of 20 planned days, with a 6-day streak at the end.",
    "Pain levels fell from 6 to 3 over the period.",
    "Discuss whether the current exercises still feel too easy.",
  ]) {
    assert.equal(noteTextAllowed(text, 400), true, text);
  }
  assert.equal(noteTextAllowed("a".repeat(401), 400), false);
  assert.equal(noteTextAllowed("", 400), false);
});

test("exercise text may address the person doing it; the patient-instruction list applies to notes only", () => {
  assert.deepEqual(deniedCategories("You should feel a stretch in the back of the thigh.", "exerciseText"), []);
  assert.deepEqual(deniedCategories("You should feel a stretch in the back of the thigh.", "progressNote"), ["patientInstruction"]);
});
