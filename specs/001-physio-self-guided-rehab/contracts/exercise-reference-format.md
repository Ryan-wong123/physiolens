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
