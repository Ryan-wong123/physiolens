package com.example.physiolens.therapist

import com.example.physiolens.exercise.BodySide
import com.example.physiolens.exercise.ExerciseReferenceParser
import com.example.physiolens.exercise.LandmarkName
import com.example.physiolens.exercise.LandmarkName.LEFT_ANKLE
import com.example.physiolens.exercise.LandmarkName.LEFT_ELBOW
import com.example.physiolens.exercise.LandmarkName.LEFT_HIP
import com.example.physiolens.exercise.LandmarkName.LEFT_KNEE
import com.example.physiolens.exercise.LandmarkName.LEFT_SHOULDER
import com.example.physiolens.exercise.LandmarkName.RIGHT_ANKLE
import com.example.physiolens.exercise.LandmarkName.RIGHT_HIP
import com.example.physiolens.exercise.LandmarkName.RIGHT_KNEE
import com.example.physiolens.exercise.ReferenceParseResult
import com.example.physiolens.exercise.RuleSeverity
import com.example.physiolens.posedetection.PoseFrame
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T054: the proposal step of reference generation (research R7, FR-093). From a demo video's pose
 * track it picks the primary joint and proposes start, peak and tolerance thresholds, a hold,
 * a minimum rep time and form rules; the therapist then reviews them (T062).
 */
class ReferenceProposalTest {

    // ---- synthetic demo tracks (10 frames per second, like the worker's default 5-10 fps) ----

    private val fps = 10
    private val stepMs = 1000L / fps

    /** Puts joint [b] at (cx, cy), [a] straight above it and [c] at [angleDeg] from a. */
    private fun place(out: MutableMap<LandmarkName, FloatArray>, a: LandmarkName, b: LandmarkName, c: LandmarkName,
                      angleDeg: Double, cx: Float, cy: Float, len: Float = 0.15f, vis: Float = 0.95f) {
        val r = Math.toRadians(angleDeg)
        out[a] = floatArrayOf(cx, cy - len, vis)
        out[b] = floatArrayOf(cx, cy, vis)
        out[c] = floatArrayOf(cx + (len * sin(r)).toFloat(), cy - (len * cos(r)).toFloat(), vis)
    }

    private fun frame(t: Long, joints: Map<LandmarkName, FloatArray>, defaultVis: Float = 0.2f): PoseFrame {
        val values = MutableList(LandmarkName.COUNT * LandmarkName.STRIDE) { 0f }
        for (name in LandmarkName.entries) {
            val base = name.ordinal * LandmarkName.STRIDE
            val j = joints[name]
            values[base] = j?.get(0) ?: 0.5f
            values[base + 1] = j?.get(1) ?: 0.5f
            values[base + 3] = j?.get(2) ?: defaultVis
        }
        return PoseFrame(t, values)
    }

    /** Smooth back-and-forth between [rest] and [peak]: [reps] cycles of [cycleMs], optional hold at the peak. */
    private fun cycleAngle(tMs: Long, rest: Double, peak: Double, cycleMs: Long, holdMs: Long = 0L, leadInMs: Long = 1_000L): Double {
        if (tMs < leadInMs) return rest
        val t = (tMs - leadInMs) % (cycleMs + holdMs)
        val half = cycleMs / 2
        return when {
            t < half -> rest + (peak - rest) * (1 - cos(PI * t / half)) / 2
            t < half + holdMs -> peak
            else -> {
                val u = t - half - holdMs
                peak + (rest - peak) * (1 - cos(PI * u / half)) / 2
            }
        }
    }

    /** A squat-like demo on the left side: knee 170 -> 90 -> 170, trunk nearly still at ~165. */
    private fun squatTrack(reps: Int = 10, cycleMs: Long = 3_000L, holdMs: Long = 0L, side: String = "left"): List<PoseFrame> {
        val total = 1_000L + reps * (cycleMs + holdMs) + 1_000L
        return (0 until (total / stepMs).toInt()).map { i ->
            val t = i * stepMs
            val knee = cycleAngle(t, 170.0, 90.0, cycleMs, holdMs).coerceIn(0.0, 180.0)
            val joints = mutableMapOf<LandmarkName, FloatArray>()
            if (side == "left") {
                place(joints, LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, knee, 0.45f, 0.65f)
                // Trunk: the shoulder-hip-knee angle stays almost straight (small sway around 165).
                // The knee is straight below the hip, so the shoulder sits at that angle from "down".
                val trunk = Math.toRadians(165.0 + 3 * sin(t / 700.0))
                joints[LEFT_SHOULDER] = floatArrayOf(0.45f + (0.15 * sin(trunk)).toFloat(), 0.5f + (0.15 * cos(trunk)).toFloat(), 0.95f)
            } else {
                place(joints, RIGHT_HIP, RIGHT_KNEE, RIGHT_ANKLE, knee, 0.55f, 0.65f)
                place(joints, LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, 170.0, 0.45f, 0.65f) // other leg still
            }
            frame(t, joints)
        }
    }

    /** A raise-like demo: shoulder (hip-shoulder-elbow) 20 -> 160 -> 20. */
    private fun raiseTrack(reps: Int = 10): List<PoseFrame> {
        val cycle = 2_500L
        val total = 1_000L + reps * cycle + 1_000L
        return (0 until (total / stepMs).toInt()).map { i ->
            val t = i * stepMs
            val joints = mutableMapOf<LandmarkName, FloatArray>()
            place(joints, LEFT_HIP, LEFT_SHOULDER, LEFT_ELBOW, cycleAngle(t, 20.0, 160.0, cycle), 0.5f, 0.35f, len = 0.2f)
            frame(t, joints)
        }
    }

    private fun proposed(frames: List<PoseFrame>): ReferenceProposal {
        val result = ReferenceProposer.propose(frames)
        assertTrue("expected a proposal, got $result", result is ProposalResult.Proposed)
        return (result as ProposalResult.Proposed).proposal
    }

    // ---- primary joint ----

    @Test
    fun squatDemoProposesTheKneeAsPrimaryJoint() {
        val p = proposed(squatTrack())
        assertEquals(listOf(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE), p.repModel.primaryJoints)
        assertEquals(BodySide.LEFT, p.repModel.side)
    }

    @Test
    fun raiseDemoProposesTheShoulderAsPrimaryJoint() {
        val p = proposed(raiseTrack())
        assertEquals(listOf(LEFT_HIP, LEFT_SHOULDER, LEFT_ELBOW), p.repModel.primaryJoints)
    }

    @Test
    fun theSideThatMovesIsChosen() {
        val p = proposed(squatTrack(side = "right"))
        assertEquals(listOf(RIGHT_HIP, RIGHT_KNEE, RIGHT_ANKLE), p.repModel.primaryJoints)
        assertEquals(BodySide.RIGHT, p.repModel.side)
        // T155: the still left leg is on the other side, so it is not a form rule for the right.
        assertTrue(p.formRules.isEmpty())
    }

    // ---- thresholds from the angle signal ----

    @Test
    fun startIsTheRestingAngleAndPeakTheOtherExtreme() {
        val squat = proposed(squatTrack()).repModel
        assertEquals(170.0, squat.startAngleDeg, 5.0)
        assertEquals(90.0, squat.peakAngleDeg, 5.0)
        val raise = proposed(raiseTrack()).repModel
        assertEquals(20.0, raise.startAngleDeg, 5.0)
        assertEquals(160.0, raise.peakAngleDeg, 5.0)
    }

    @Test
    fun toleranceIsSensibleAndThresholdsPassTheReferenceParserRule() {
        for (track in listOf(squatTrack(), raiseTrack(), squatTrack(holdMs = 3_000L))) {
            val m = proposed(track).repModel
            assertTrue("tolerance ${m.toleranceDeg}", m.toleranceDeg in 5.0..20.0)
            assertTrue(abs(m.startAngleDeg - m.peakAngleDeg) > 2 * m.toleranceDeg)
            assertEquals(5, m.smoothingWindow)
        }
    }

    @Test
    fun minimumRepTimeIsBelowTheDemoPaceSoNormalRepsCount() {
        val m = proposed(squatTrack(cycleMs = 3_000L)).repModel
        assertTrue("minRep ${m.minRepDurationMs}", m.minRepDurationMs in 500L..2_000L)
    }

    @Test
    fun aHeldPeakProposesAHoldShorterThanTheDemoHold() {
        val held = proposed(squatTrack(reps = 6, holdMs = 3_000L)).repModel
        assertTrue("hold ${held.holdMs}", held.holdMs in 1_500L..3_000L)
        assertEquals(0L, proposed(squatTrack()).repModel.holdMs)
    }

    @Test
    fun previewCountsTheDemoRepsWithTheProposedModel() {
        assertEquals(10, proposed(squatTrack()).previewReps)
        assertEquals(10, proposed(raiseTrack()).previewReps)
        assertEquals(6, proposed(squatTrack(reps = 6, holdMs = 3_000L)).previewReps)
    }

    @Test
    fun angleSeriesIsKeptForTheReviewChart() {
        val p = proposed(squatTrack())
        assertTrue(p.angleSeries.size > 100)
        assertTrue(p.angleSeries.zipWithNext().all { (a, b) -> b.tMs > a.tMs })
    }

    // ---- form rules ----

    @Test
    fun aSteadyJointBecomesAWarnRuleWithAShortPlainCue() {
        val rules = proposed(squatTrack()).formRules
        assertEquals(1, rules.size)
        val rule = rules.single()
        assertEquals(listOf(LEFT_SHOULDER, LEFT_HIP, LEFT_KNEE), rule.joints)
        assertEquals(RuleSeverity.WARN, rule.severity)
        assertTrue(rule.cue.isNotBlank() && rule.cue.length <= 60)
        assertEquals("T155: the cue names the joint it measures", "Keep your left hip steady", rule.cue)
        assertTrue("range ${rule.minDeg}-${rule.maxDeg} must contain the demo's 162-168", rule.minDeg < 160.0 && rule.maxDeg > 170.0)
        assertTrue(rule.minDeg >= 0.0 && rule.maxDeg <= 180.0)
    }

    @Test
    fun noRuleIsProposedWhenNoOtherJointIsSeenWell() {
        assertTrue(proposed(raiseTrack()).formRules.isEmpty())
    }

    // ---- unusable demos fall back to timer only ----

    @Test
    fun aStillDemoIsUnusable() {
        val still = (0 until 100).map { i ->
            val j = mutableMapOf<LandmarkName, FloatArray>()
            place(j, LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, 170.0, 0.45f, 0.65f)
            frame(i * stepMs, j)
        }
        val result = ReferenceProposer.propose(still)
        assertTrue(result is ProposalResult.Unusable)
    }

    @Test
    fun aDemoWhereTheBodyIsMostlyNotSeenIsUnusable() {
        val frames = squatTrack().mapIndexed { i, f ->
            if (i % 3 == 0) f else frame(f.tMs, emptyMap(), defaultVis = 0.1f)
        }
        assertTrue(ReferenceProposer.propose(frames) is ProposalResult.Unusable)
    }

    @Test
    fun emptyOrTinyTracksAreUnusable() {
        assertTrue(ReferenceProposer.propose(emptyList()) is ProposalResult.Unusable)
        assertTrue(ReferenceProposer.propose(squatTrack().take(5)) is ProposalResult.Unusable)
    }

    // ---- SC-002 approval gate and the reference file ----

    @Test
    fun approvalNeedsTheCountWithinTenPercentOfTheHumanCount() {
        assertTrue(RepCountCheck.passes(counted = 10, humanCount = 10))
        assertTrue(RepCountCheck.passes(counted = 9, humanCount = 10))
        assertTrue(RepCountCheck.passes(counted = 11, humanCount = 10))
        assertFalse(RepCountCheck.passes(counted = 8, humanCount = 10))
        assertFalse(RepCountCheck.passes(counted = 12, humanCount = 10))
        // The 10-repetition minimum was removed on the owner's instruction (2026-12-10): short demos
        // can be approved if the counts match; below 10 reps the counts must match exactly.
        assertEquals(1, RepCountCheck.MIN_HUMAN_REPS)
        assertTrue(RepCountCheck.passes(counted = 9, humanCount = 9))
        assertTrue(RepCountCheck.passes(counted = 3, humanCount = 3))
        assertTrue(RepCountCheck.passes(counted = 1, humanCount = 1))
        assertFalse("below 10 reps the counts must match exactly", RepCountCheck.passes(counted = 2, humanCount = 3))
        assertFalse("nothing counted by a person cannot approve", RepCountCheck.passes(counted = 0, humanCount = 0))
        assertFalse(RepCountCheck.passes(counted = 0, humanCount = 3))
        assertTrue(RepCountCheck.passes(counted = 18, humanCount = 20))
        assertFalse(RepCountCheck.passes(counted = 17, humanCount = 20))
    }

    @Test
    fun anApprovedProposalWritesAReferenceFileTheAppCanRead() {
        val p = proposed(squatTrack())
        val reference = p.toReference(
            exerciseId = "e1", exerciseVersion = 2, approvedBy = "t1", approvedAt = 1_765_000_000_000L,
            cameraHint = "Phone at hip height, side on"
        )
        val json = ExerciseReferenceJson.toJson(reference)
        val parsed = ExerciseReferenceParser.parse(json)
        assertTrue("$parsed", parsed is ReferenceParseResult.Success)
        val back = (parsed as ReferenceParseResult.Success).reference
        assertEquals("e1", back.exerciseId)
        assertEquals(2, back.exerciseVersion)
        assertEquals("t1", back.approvedBy)
        assertEquals(p.repModel, back.repModel)
        assertEquals(p.formRules, back.formRules)
        assertEquals(p.repModel.primaryJoints, back.framing.requiredJoints)
        assertEquals("Phone at hip height, side on", back.framing.cameraHint)
        assertNotNull(back.poseTrack)
    }

    @Test
    fun editedThresholdsAreUsedForThePreview() {
        val frames = squatTrack()
        val p = proposed(frames)
        // A therapist who drags the peak to 60 degrees (deeper than the demo) gets no reps.
        val tooDeep = p.repModel.copy(peakAngleDeg = 60.0)
        assertEquals(0, ReferenceProposer.previewCount(frames, tooDeep))
        assertEquals(10, ReferenceProposer.previewCount(frames, p.repModel))
    }
}
