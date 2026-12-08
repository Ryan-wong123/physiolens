# Contract: Exercise Reference File

Stored at `exerciseRefs/{exerciseId}/v{version}.json`. Produced by the template-generation worker, then edited and approved by the authoring therapist. Read by the live exercise screen. Must stay backward compatible with the existing pose template JSON (`PoseTemplateJson`), which is embedded under `poseTrack`.

```json
{
  "schemaVersion": 1,
  "exerciseId": "string",
  "exerciseVersion": 3,
  "approvedBy": "therapistUid",
  "approvedAt": 1765000000000,
  "poseTrack": { "...existing pose template, optional hand tracks..." },
  "repModel": {
    "primaryAngle": { "joints": ["LEFT_HIP", "LEFT_KNEE", "LEFT_ANKLE"] },
    "startAngleDeg": 170,
    "peakAngleDeg": 90,
    "toleranceDeg": 12,
    "minRepDurationMs": 1200,
    "holdMs": 0,
    "smoothingWindow": 5,
    "side": "left"
  },
  "formRules": [
    {
      "id": "back-straight",
      "joints": ["LEFT_SHOULDER", "LEFT_HIP", "LEFT_KNEE"],
      "minDeg": 160,
      "maxDeg": 185,
      "appliesTo": "throughout",
      "cue": "Keep your back straight",
      "severity": "warn"
    }
  ],
  "framing": {
    "requiredJoints": ["LEFT_HIP", "LEFT_KNEE", "LEFT_ANKLE"],
    "cameraHint": "Place the phone at hip height, about two metres away, showing your side"
  },
  "stopRules": [
    { "id": "asymmetry", "description": "Stop if the movement is very uneven", "maxAsymmetryDeg": 40 }
  ]
}
```

## Rules

- `schemaVersion` increases only for incompatible changes; readers ignore unknown fields.
- A rep is counted when the smoothed primary angle goes from within `toleranceDeg` of `startAngleDeg` to within `toleranceDeg` of `peakAngleDeg` and back, taking at least `minRepDurationMs`. With `holdMs > 0` the peak must be held that long.
- A rep has good form when no `formRules` of severity `warn` or `stop` were violated during it. `info` rules only show cues.
- Cues are plain language, at most 60 characters, never medical advice or diagnosis.
- Joint names are MediaPipe landmark names. Visibility below the configured threshold counts as missing; if `requiredJoints` are missing, counting pauses.
- Range of motion for a rep is the difference between the extreme angles measured on the primary joint.
- An exercise with `feedbackMode: "timer"` has no reference file.
- Minimum fixtures for tests: one reference per rep style (squat-like, raise-like, hold) with recorded landmark sequences and expected rep counts.

## Field values understood by the app (added 2026-12-08, T037)

- `repModel.side`: `left` (default), `right` (the listed joints are read on the right side), or `either` (the session uses the listed joints or their mirror image, whichever is better visible when counting starts, and keeps that side for the session).
- `formRules[].appliesTo`: `throughout` (default), `duringRep` (only while a repetition is under way, not while resting at the start), `atPeak` (only at or holding the peak).
- `formRules[].severity`: `info`, `warn` (default when missing) or `stop`.
- `framing.requiredJoints` defaults to the primary angle joints when missing.
- `stopRules[]`: only `maxAsymmetryDeg` is understood (primary angle compared with the same angle on the other side); other stop rules are ignored with a warning.
- Defaults when missing: `exerciseVersion` 1, `toleranceDeg` 10, `smoothingWindow` 5, `minRepDurationMs` 0, `holdMs` 0.
- A file that breaks these rules (unknown joint, unknown severity or phase, cue over 60 characters, start and peak angles not more than twice the tolerance apart, newer `schemaVersion`) is refused as a whole, and the exercise falls back to timer mode rather than giving weaker guidance than approved. Unknown *fields* are still ignored.
- Joint names follow the person's own left and right: the live screen analyses the camera image unmirrored (the preview is mirrored for display only).
