# Pose fixtures

Landmark sequences and expected rep counts per rep style (squat-like, raise-like, hold),
as required by `specs/001-physio-self-guided-rehab/contracts/exercise-reference-format.md`.

## What is here now: synthetic fixtures

| File | Rep style | Expected reps (good form) | What it exercises |
|---|---|---|---|
| `squat_like.json` | squat-like, side view, knee angle 172 -> 98 | 10 (8) | 2 reps with a forward lean (`chest-up` warn rule); a shallow dip and a rushed rep that must not count; a smaller second person at the left edge; ~2% single-frame dropouts; an unknown field in the reference |
| `raise_like.json` | raise-like, front view, arm abduction 12 -> 92 | 10 (9) | rep 6 with a bent elbow (warn rule); rep 9 too high (`info` rule: cue only, still good form); nobody in view for 1.5 s while resting after rep 3 |
| `hold.json` | hold, side view, knee 172 -> 112 held 3 s | 5 (5) | 6 holds, hold 3 released after 1.5 s (not counted); `side: either` |

**These are synthetic, not camera recordings.** `generate_synthetic.py` computes them from a 2D
stick figure with fixed segment lengths and smooth joint-angle curves, then adds seeded Gaussian
noise (sigma 0.003 in x and y), visibility jitter and dropouts. They run at 10 frames per second,
the rate measured for the live pipeline (`progress.md`, T003). Each file has `"synthetic": true`,
and `LiveSessionEngineTest` checks that flag so they are never mistaken for recordings.

Format: `{ synthetic, description, notes, fps, aspectRatio, expectedReps, expectedGoodReps,
reference, frames: [{ tms, people: [[33 x (x, y, z, visibility)], ...] }] }`. `reference` is a
complete reference file in the contract format; `people` is every person the detector returned
for that frame.

Regenerate (deterministic, fixed seeds):

```
python3 app/src/test/resources/pose-fixtures/generate_synthetic.py
```

## Still to do (T031 stays open until this is done)

SC-002 asks for a check against at least 10 recorded repetitions counted by a person. Record one
sequence per rep style on a phone:

1. Run a debug build with a temporary landmark dump in the live exercise screen (landmarks only,
   never images; FR-025), or run `VideoPoseTemplateGenerator` on a short clip of a team member.
2. Do at least 10 reps, including at least two with deliberately poor form.
3. Have a second person count the reps and the poor-form reps by watching, and write those
   numbers into `expectedReps` and `expectedGoodReps`, with `"synthetic": false`.
4. Add the file next to the synthetic ones; the fixture tests pick up any file passed to
   `PoseTestData.loadFixture`.
