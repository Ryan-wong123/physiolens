#!/usr/bin/env python3
"""Generates the SYNTHETIC pose fixtures in this folder.

These are not camera recordings. They are landmark sequences computed from a simple 2D stick
figure (fixed segment lengths, joint angles following smooth curves), with seeded noise,
visibility flicker, short dropouts and, for the squat, a second smaller person off-centre.
They exercise the counting and form logic end to end; SC-002 still needs real recordings
(see README.md, "Still to do").

Run from the repository root:
    python3 app/src/test/resources/pose-fixtures/generate_synthetic.py
Output is deterministic (fixed seed), so re-running gives the same files.
"""
import json
import math
import os
import random

HERE = os.path.dirname(os.path.abspath(__file__))
FPS = 10                      # matches the measured live pipeline rate (progress.md, T003)
DT = 1000 // FPS

NAMES = [
    "NOSE", "LEFT_EYE_INNER", "LEFT_EYE", "LEFT_EYE_OUTER", "RIGHT_EYE_INNER", "RIGHT_EYE",
    "RIGHT_EYE_OUTER", "LEFT_EAR", "RIGHT_EAR", "MOUTH_LEFT", "MOUTH_RIGHT", "LEFT_SHOULDER",
    "RIGHT_SHOULDER", "LEFT_ELBOW", "RIGHT_ELBOW", "LEFT_WRIST", "RIGHT_WRIST", "LEFT_PINKY",
    "RIGHT_PINKY", "LEFT_INDEX", "RIGHT_INDEX", "LEFT_THUMB", "RIGHT_THUMB", "LEFT_HIP",
    "RIGHT_HIP", "LEFT_KNEE", "RIGHT_KNEE", "LEFT_ANKLE", "RIGHT_ANKLE", "LEFT_HEEL",
    "RIGHT_HEEL", "LEFT_FOOT_INDEX", "RIGHT_FOOT_INDEX",
]
IDX = {n: i for i, n in enumerate(NAMES)}


def rot(vx, vy, deg):
    """Rotates a vector by deg degrees (image coordinates, y down; positive = clockwise on screen)."""
    r = math.radians(deg)
    return vx * math.cos(r) - vy * math.sin(r), vx * math.sin(r) + vy * math.cos(r)


def angle(a, b, c):
    v1 = (a[0] - b[0], a[1] - b[1])
    v2 = (c[0] - b[0], c[1] - b[1])
    n1 = math.hypot(*v1)
    n2 = math.hypot(*v2)
    cos = max(-1.0, min(1.0, (v1[0] * v2[0] + v1[1] * v2[1]) / (n1 * n2)))
    return math.degrees(math.acos(cos))


def side_view(knee_deg, hip_deg, origin=(0.5, 0.88), scale=1.0):
    """Side view facing right. knee_deg is the hip-knee-ankle angle, hip_deg the shoulder-hip-knee angle."""
    ax, ay = origin
    shin, thigh, torso = 0.20 * scale, 0.20 * scale, 0.26 * scale
    lean = (180.0 - knee_deg) / 2.0                 # shin tilts forward as the knee bends
    ux, uy = rot(0.0, -1.0, lean)                   # ankle -> knee direction
    knee = (ax + shin * ux, ay + shin * uy)
    dx, dy = -ux, -uy                               # knee -> ankle
    tx, ty = rot(dx, dy, knee_deg)                  # knee -> hip, knee_deg away from the shin
    hip = (knee[0] + thigh * tx, knee[1] + thigh * ty)
    kx, ky = knee[0] - hip[0], knee[1] - hip[1]
    n = math.hypot(kx, ky)
    kx, ky = kx / n, ky / n
    sx, sy = rot(kx, ky, -hip_deg)                  # hip -> shoulder, hip_deg away from the thigh
    shoulder = (hip[0] + torso * sx, hip[1] + torso * sy)
    pts = {
        "LEFT_ANKLE": (ax, ay), "LEFT_KNEE": knee, "LEFT_HIP": hip, "LEFT_SHOULDER": shoulder,
        "LEFT_HEEL": (ax - 0.02 * scale, ay + 0.01 * scale), "LEFT_FOOT_INDEX": (ax + 0.06 * scale, ay + 0.01 * scale),
        "LEFT_ELBOW": (shoulder[0] + 0.03 * scale, shoulder[1] + 0.13 * scale),
        "LEFT_WRIST": (shoulder[0] + 0.12 * scale, shoulder[1] + 0.12 * scale),
        "NOSE": (shoulder[0] + 0.05 * scale, shoulder[1] - 0.10 * scale),
        "LEFT_EAR": (shoulder[0], shoulder[1] - 0.09 * scale),
    }
    return fill(pts, scale, far_side_visibility=0.55)


def front_view(abduction_deg, elbow_deg=178.0, origin=(0.5, 0.5), scale=1.0):
    """Front view. abduction_deg is the hip-shoulder-elbow angle of the subject's left arm (image right)."""
    cx, cy = origin
    hip = (cx + 0.07 * scale, cy + 0.18 * scale)
    shoulder = (cx + 0.09 * scale, cy - 0.10 * scale)
    down = (hip[0] - shoulder[0], hip[1] - shoulder[1])
    n = math.hypot(*down)
    down = (down[0] / n, down[1] / n)
    ux, uy = rot(down[0], down[1], -abduction_deg)  # arm swings out to the image right
    upper, fore = 0.15 * scale, 0.14 * scale
    elbow = (shoulder[0] + upper * ux, shoulder[1] + upper * uy)
    fx, fy = rot(-ux, -uy, -elbow_deg)
    wrist = (elbow[0] + fore * fx, elbow[1] + fore * fy)
    pts = {
        "LEFT_SHOULDER": shoulder, "LEFT_ELBOW": elbow, "LEFT_WRIST": wrist, "LEFT_HIP": hip,
        "RIGHT_SHOULDER": (cx - 0.09 * scale, cy - 0.10 * scale), "RIGHT_HIP": (cx - 0.07 * scale, cy + 0.18 * scale),
        "RIGHT_ELBOW": (cx - 0.11 * scale, cy + 0.05 * scale), "RIGHT_WRIST": (cx - 0.12 * scale, cy + 0.18 * scale),
        "LEFT_KNEE": (cx + 0.07 * scale, cy + 0.38 * scale), "RIGHT_KNEE": (cx - 0.07 * scale, cy + 0.38 * scale),
        "LEFT_ANKLE": (cx + 0.07 * scale, cy + 0.47 * scale), "RIGHT_ANKLE": (cx - 0.07 * scale, cy + 0.47 * scale),
        "NOSE": (cx, cy - 0.22 * scale),
    }
    return fill(pts, scale, far_side_visibility=0.95)


def fill(pts, scale, far_side_visibility):
    """Completes all 33 landmarks: missing left joints copy nearby ones, right joints mirror slightly behind."""
    out = {}
    for name in NAMES:
        if name in pts:
            out[name] = (pts[name][0], pts[name][1], 0.97)
    def near(name, base, dx=0.0, dy=0.0):
        if name not in out and base in out:
            out[name] = (out[base][0] + dx * scale, out[base][1] + dy * scale, out[base][2])
    for n in ["LEFT_EYE_INNER", "LEFT_EYE", "LEFT_EYE_OUTER", "MOUTH_LEFT", "LEFT_EAR"]:
        near(n, "NOSE", -0.01, 0.0)
    for n in ["RIGHT_EYE_INNER", "RIGHT_EYE", "RIGHT_EYE_OUTER", "MOUTH_RIGHT", "RIGHT_EAR"]:
        near(n, "NOSE", 0.01, 0.0)
    for n in ["LEFT_PINKY", "LEFT_INDEX", "LEFT_THUMB"]:
        near(n, "LEFT_WRIST", 0.01, 0.01)
    for n in ["LEFT_HEEL"]:
        near(n, "LEFT_ANKLE", -0.02, 0.01)
    for n in ["LEFT_FOOT_INDEX"]:
        near(n, "LEFT_ANKLE", 0.05, 0.01)
    for name in NAMES:
        if name.startswith("RIGHT_") and name not in out:
            left = "LEFT_" + name[len("RIGHT_"):]
            if left in out:
                x, y, _ = out[left]
                out[name] = (x - 0.015 * scale, y, far_side_visibility)
    for name in NAMES:
        if name.startswith("RIGHT_") and name in out and name.endswith(("PINKY", "INDEX", "THUMB")):
            pass
    for name in NAMES:
        if name not in out:
            near(name, "NOSE")
    return out


def flatten(pts, rng, noise=0.003, vis_jitter=0.03):
    flat = []
    for name in NAMES:
        x, y, v = pts[name]
        flat += [
            round(x + rng.gauss(0, noise), 4),
            round(y + rng.gauss(0, noise), 4),
            0.0,
            round(max(0.0, min(1.0, v - abs(rng.gauss(0, vis_jitter)))), 3),
        ]
    return flat


def ease(a, b, f):
    f = max(0.0, min(1.0, f))
    s = 0.5 - 0.5 * math.cos(math.pi * f)
    return a + (b - a) * s


def segments_to_frames(segments):
    """segments: list of (duration_ms, value_from, value_to, extra); returns per-frame (t, value, extra)."""
    frames = []
    t = 0
    for dur, a, b, extra in segments:
        steps = max(1, dur // DT)
        for i in range(steps):
            frames.append((t, ease(a, b, (i + 1) / steps), extra))
            t += DT
    return frames


def write(name, description, reference, expected_reps, expected_good, frames, notes):
    path = os.path.join(HERE, name)
    data = {
        "synthetic": True,
        "description": description,
        "notes": notes,
        "fps": FPS,
        "aspectRatio": 1.0,
        "expectedReps": expected_reps,
        "expectedGoodReps": expected_good,
        "reference": reference,
        "frames": frames,
    }
    with open(path, "w", encoding="utf-8") as fh:
        json.dump(data, fh, separators=(",", ":"))
        fh.write("\n")
    print(f"{name}: {len(frames)} frames, {expected_reps} reps ({expected_good} good)")


def squat_fixture():
    rng = random.Random(20261208)
    reference = {
        "schemaVersion": 1, "exerciseId": "fixture-mini-squat", "exerciseVersion": 1,
        "repModel": {"primaryAngle": {"joints": ["LEFT_HIP", "LEFT_KNEE", "LEFT_ANKLE"]},
                     "startAngleDeg": 170, "peakAngleDeg": 100, "toleranceDeg": 12,
                     "minRepDurationMs": 1200, "holdMs": 0, "smoothingWindow": 3, "side": "left"},
        "formRules": [{"id": "chest-up", "joints": ["LEFT_SHOULDER", "LEFT_HIP", "LEFT_KNEE"],
                       "minDeg": 75, "maxDeg": 200, "appliesTo": "duringRep",
                       "cue": "Keep your chest up", "severity": "warn"}],
        "framing": {"requiredJoints": ["LEFT_SHOULDER", "LEFT_HIP", "LEFT_KNEE", "LEFT_ANKLE"],
                    "cameraHint": "Side on, phone at hip height, about two metres away"},
        "futureField": {"ignored": True},
    }
    # Standing 2 s to pass the framing gate, then 10 reps (rep 4 and 8 lean forward = bad form),
    # one shallow dip (not counted) and one rushed rep (0.8 s, not counted).
    segs = [(2000, 172, 172, "good")]
    for i in range(1, 11):
        style = "bad" if i in (4, 8) else "good"
        segs += [(1200, 172, 98, style), (300, 98, 98, style), (1200, 98, 172, style), (700, 172, 172, "good")]
        if i == 5:
            segs += [(800, 172, 145, "good"), (800, 145, 172, "good"), (600, 172, 172, "good")]
        if i == 7:
            segs += [(400, 172, 98, "good"), (400, 98, 172, "good"), (700, 172, 172, "good")]
    frames = []
    for t, knee, style in segments_to_frames(segs):
        # Hip angle follows the knee in a good squat; leaning forward closes it further.
        hip = knee - 5 if style == "good" else knee - 45
        hip = max(40.0, hip)
        person = side_view(knee, hip)
        people = [flatten(person, rng)]
        # A second, smaller person in the background on the left edge.
        people.append(flatten(side_view(172, 167, origin=(0.12, 0.80), scale=0.55), rng))
        if rng.random() < 0.02:
            people = [people[1]]            # main person missed for one frame
        frames.append({"tms": t, "people": people})
    write("squat_like.json",
          "Side-view mini squat, 10 counted reps, 2 with forward lean, plus a shallow and a rushed rep",
          reference, 10, 8, frames,
          "Background person off-centre; ~2% single-frame dropouts of the main person; unknown field in reference")


def raise_fixture():
    rng = random.Random(1208)
    reference = {
        "schemaVersion": 1, "exerciseId": "fixture-arm-raise", "exerciseVersion": 2,
        "repModel": {"primaryAngle": {"joints": ["LEFT_HIP", "LEFT_SHOULDER", "LEFT_ELBOW"]},
                     "startAngleDeg": 15, "peakAngleDeg": 90, "toleranceDeg": 12,
                     "minRepDurationMs": 1500, "holdMs": 0, "smoothingWindow": 3, "side": "left"},
        "formRules": [{"id": "elbow-straight", "joints": ["LEFT_SHOULDER", "LEFT_ELBOW", "LEFT_WRIST"],
                       "minDeg": 150, "maxDeg": 200, "appliesTo": "throughout",
                       "cue": "Keep your elbow straight", "severity": "warn"},
                      {"id": "not-too-high", "joints": ["LEFT_HIP", "LEFT_SHOULDER", "LEFT_ELBOW"],
                       "minDeg": 0, "maxDeg": 115, "appliesTo": "atPeak",
                       "cue": "Stop at shoulder height", "severity": "info"}],
        "framing": {"requiredJoints": ["LEFT_HIP", "LEFT_SHOULDER", "LEFT_ELBOW", "LEFT_WRIST"],
                    "cameraHint": "Face the phone, upper body in view"},
    }
    segs = [(2000, 12, 12, 178)]
    gap_start = None
    t_end = 2000
    for i in range(1, 11):
        elbow = 120 if i == 6 else 178
        peak = 122 if i == 9 else 92          # rep 9 goes too high: info cue only, still good form
        rest = 3500 if i == 3 else 600        # a longer rest after rep 3, during which the user steps away
        segs += [(1400, 12, peak, elbow), (400, peak, peak, elbow), (1400, peak, 12, elbow), (rest, 12, 12, 178)]
        if i == 3:
            gap_start = t_end + 3200 + 300     # 300 ms into the rest
        t_end += 3200 + rest
    frames = []
    for t, abd, elbow in segments_to_frames(segs):
        frames.append({"tms": t, "people": [flatten(front_view(abd, elbow), rng)]})
    # Nobody in view for 1.5 s while resting after rep 3; the user is back 1.7 s before rep 4 starts.
    frames = [f if not (gap_start <= f["tms"] < gap_start + 1500) else {"tms": f["tms"], "people": []}
              for f in frames]
    write("raise_like.json",
          "Front-view arm raise to shoulder height, 10 reps, rep 6 with a bent elbow, rep 9 too high (info only)",
          reference, 10, 9, frames, "Nobody in view for 1.5 s while resting after rep 3")


def hold_fixture():
    rng = random.Random(87)
    reference = {
        "schemaVersion": 1, "exerciseId": "fixture-squat-hold", "exerciseVersion": 1,
        "repModel": {"primaryAngle": {"joints": ["LEFT_HIP", "LEFT_KNEE", "LEFT_ANKLE"]},
                     "startAngleDeg": 170, "peakAngleDeg": 115, "toleranceDeg": 12,
                     "minRepDurationMs": 0, "holdMs": 3000, "smoothingWindow": 3, "side": "either"},
        "formRules": [],
        "framing": {"requiredJoints": ["LEFT_HIP", "LEFT_KNEE", "LEFT_ANKLE"], "cameraHint": "Side on"},
    }
    segs = [(2000, 172, 172, 0)]
    for i in range(1, 7):
        hold = 1500 if i == 3 else 3800       # hold 3 is released too early
        segs += [(1000, 172, 112, 0), (hold, 112, 112, 0), (1000, 112, 172, 0), (1200, 172, 172, 0)]
    frames = []
    for t, knee, _ in segments_to_frames(segs):
        frames.append({"tms": t, "people": [flatten(side_view(knee, knee - 5), rng)]})
    write("hold.json", "Side-view squat hold, 6 holds of which hold 3 is too short (5 counted)",
          reference, 5, 5, frames, "side = either: the session picks the better visible side")


if __name__ == "__main__":
    # Self-check of the geometry: the angles we ask for are the angles the landmarks give.
    p = side_view(100, 95)
    k = angle(p["LEFT_HIP"][:2], p["LEFT_KNEE"][:2], p["LEFT_ANKLE"][:2])
    h = angle(p["LEFT_SHOULDER"][:2], p["LEFT_HIP"][:2], p["LEFT_KNEE"][:2])
    f = front_view(90, 178)
    a = angle(f["LEFT_HIP"][:2], f["LEFT_SHOULDER"][:2], f["LEFT_ELBOW"][:2])
    e = angle(f["LEFT_SHOULDER"][:2], f["LEFT_ELBOW"][:2], f["LEFT_WRIST"][:2])
    assert abs(k - 100) < 0.5 and abs(h - 95) < 0.5 and abs(a - 90) < 0.5 and abs(e - 178) < 0.5, (k, h, a, e)
    squat_fixture()
    raise_fixture()
    hold_fixture()
