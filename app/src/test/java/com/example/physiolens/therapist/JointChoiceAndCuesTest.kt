package com.example.physiolens.therapist

import com.example.physiolens.exercise.BodySide
import com.example.physiolens.exercise.FormRule
import com.example.physiolens.exercise.LandmarkName
import com.example.physiolens.exercise.LandmarkName.LEFT_ANKLE
import com.example.physiolens.exercise.LandmarkName.LEFT_ELBOW
import com.example.physiolens.exercise.LandmarkName.LEFT_HIP
import com.example.physiolens.exercise.LandmarkName.LEFT_KNEE
import com.example.physiolens.exercise.LandmarkName.LEFT_SHOULDER
import com.example.physiolens.exercise.LandmarkName.LEFT_WRIST
import com.example.physiolens.exercise.LandmarkName.RIGHT_ANKLE
import com.example.physiolens.exercise.LandmarkName.RIGHT_HIP
import com.example.physiolens.exercise.LandmarkName.RIGHT_KNEE
import com.example.physiolens.exercise.LandmarkName.RIGHT_SHOULDER
import com.example.physiolens.exercise.RulePhase
import com.example.physiolens.exercise.RuleSeverity
import com.example.physiolens.posedetection.PoseFrame
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * T154 (therapist chooses the primary joint and edits or removes proposed form rules) and
 * T155 (form-rule cues name the joint they measure; steadiness rules only on the moving side).
 * Reproduces the 2026-12-08 emulator finding: in a lying knee-to-chest demo the arms move more
 * than the hip, so the proposer's default is the elbow and the therapist must be able to pick the hip.
 */
class JointChoiceAndCuesTest {

    private val stepMs = 100L

    private fun smooth(t: Long, rest: Double, peak: Double, cycleMs: Long = 3_000L, leadInMs: Long = 1_000L): Double {
        if (t < leadInMs) return rest
        val u = (t - leadInMs) % cycleMs
        return rest + (peak - rest) * (1 - cos(2 * PI * u / cycleMs)) / 2
    }

    /** Point at [angleDeg] from the direction a->b, at distance [len] from b (image y grows downward). */
    private fun rotateFrom(ax: Double, ay: Double, bx: Double, by: Double, angleDeg: Double, len: Double): Pair<Double, Double> {
        val base = Math.atan2(ay - by, ax - bx)
        val r = base - Math.toRadians(angleDeg)
        return (bx + len * cos(r)) to (by + len * sin(r))
    }

    /**
     * A person lying on their back, head to the right. The right hip flexes 175 -> 70 and the right
     * knee 165 -> 60 (knee to chest); the left elbow bends 170 -> 40 (the hands pull the knee); the
     * left leg stays straight. Ten repetitions, three seconds each, at 10 frames per second.
     */
    private fun kneeHugTrack(reps: Int = 10): List<PoseFrame> {
        val total = 1_000L + reps * 3_000L + 1_000L
        return (0 until (total / stepMs).toInt()).map { i ->
            val t = i * stepMs
            val pts = mutableMapOf<LandmarkName, Pair<Double, Double>>()
            val shoulder = 0.75 to 0.55
            val hip = 0.45 to 0.55
            pts[RIGHT_SHOULDER] = shoulder; pts[LEFT_SHOULDER] = shoulder.first to 0.56
            pts[RIGHT_HIP] = hip; pts[LEFT_HIP] = hip.first to 0.56
            // Moving (right) leg.
            val knee = rotateFrom(shoulder.first, shoulder.second, hip.first, hip.second, smooth(t, 175.0, 70.0), 0.18)
            pts[RIGHT_KNEE] = knee
            pts[RIGHT_ANKLE] = rotateFrom(hip.first, hip.second, knee.first, knee.second, smooth(t, 165.0, 60.0), 0.18)
            // Resting (left) leg, straight on the bed.
            val lKnee = rotateFrom(shoulder.first, 0.56, hip.first, 0.56, 176.0, 0.18)
            pts[LEFT_KNEE] = lKnee
            pts[LEFT_ANKLE] = rotateFrom(hip.first, 0.56, lKnee.first, lKnee.second, 177.0, 0.18)
            // Left arm: upper arm steady, elbow bends a lot.
            val elbow = rotateFrom(0.45, 0.56, shoulder.first, 0.56, 40.0, 0.14)
            pts[LEFT_ELBOW] = elbow
            pts[LEFT_WRIST] = rotateFrom(shoulder.first, 0.56, elbow.first, elbow.second, smooth(t, 170.0, 40.0), 0.13)
            val v = MutableList(LandmarkName.COUNT * LandmarkName.STRIDE) { 0f }
            for (n in LandmarkName.entries) {
                val b = n.ordinal * LandmarkName.STRIDE
                val p = pts[n]
                v[b] = (p?.first ?: 0.5).toFloat(); v[b + 1] = (p?.second ?: 0.5).toFloat(); v[b + 3] = if (p != null) 0.95f else 0.2f
            }
            PoseFrame(t, v)
        }
    }

    private val rightHip = listOf(LandmarkName.RIGHT_SHOULDER, RIGHT_HIP, RIGHT_KNEE)
    private val rightKnee = listOf(RIGHT_HIP, RIGHT_KNEE, RIGHT_ANKLE)
    private val leftElbow = listOf(LEFT_SHOULDER, LEFT_ELBOW, LEFT_WRIST)

    private fun proposal(frames: List<PoseFrame>) =
        (ReferenceProposer.propose(frames) as ProposalResult.Proposed).proposal

    // ---- T154: choosing the primary joint ----

    @Test
    fun theDefaultIsTheJointThatMovesMostEvenIfItIsTheArm() {
        assertEquals(leftElbow, proposal(kneeHugTrack()).repModel.primaryJoints)
    }

    @Test
    fun everyJointThatMovesEnoughIsOfferedWithItsOwnPreview() {
        val p = proposal(kneeHugTrack())
        val offered = p.candidates.map { it.joints }
        assertTrue(offered.containsAll(listOf(leftElbow, rightHip, rightKnee)))
        assertFalse("a still joint is not offered", offered.contains(listOf(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE)))
        p.candidates.forEach { c ->
            assertTrue("${c.joints} range ${c.rangeDeg}", c.rangeDeg >= ReferenceProposer.MIN_RANGE_DEG)
            assertEquals(c.joints, c.model.primaryJoints)
        }
        assertEquals("largest range first", leftElbow, p.candidates.first().joints)
    }

    @Test
    fun choosingTheHipGivesAHipModelThatCountsTheDemo() {
        val p = proposal(kneeHugTrack())
        val hip = p.withPrimary(rightHip)
        assertNotNull(hip)
        hip!!
        assertEquals(rightHip, hip.repModel.primaryJoints)
        assertEquals(BodySide.RIGHT, hip.repModel.side)
        assertEquals(175.0, hip.repModel.startAngleDeg, 6.0)
        assertEquals(70.0, hip.repModel.peakAngleDeg, 6.0)
        assertEquals(10, hip.previewReps)
        assertEquals(10, ReferenceProposer.previewCount(hip.frames, hip.repModel))
        assertTrue("the chart follows the chosen joint", hip.angleSeries.maxOf { it.angleDeg } > 160 && hip.angleSeries.minOf { it.angleDeg } < 85)
        assertEquals("the same candidates stay available", p.candidates, hip.candidates)
    }

    @Test
    fun choosingAJointThatWasNotOfferedIsRefused() {
        assertNull(proposal(kneeHugTrack()).withPrimary(listOf(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE)))
    }

    @Test
    fun formRulesAreProposedAgainForTheChosenJoint() {
        val p = proposal(kneeHugTrack())
        val hip = p.withPrimary(rightHip)!!
        assertTrue("no rule may watch the new primary joint", hip.formRules.none { it.joints.toSet() == rightHip.toSet() })
        assertTrue("rules stay on the moving (right) side", hip.formRules.all { r -> r.joints.all { !it.name.startsWith("LEFT_") } })
    }

    // ---- T154: editing and removing proposed rules ----

    private val rule = FormRule("steady-left-hip", listOf(LEFT_SHOULDER, LEFT_HIP, LEFT_KNEE), 150.0, 180.0, RulePhase.DURING_REP,
        "Keep your left hip steady", RuleSeverity.WARN)

    @Test
    fun cuesAreTrimmedAndLimitedTo60Characters() {
        assertEquals("Keep your leg flat on the bed", RuleEdits.withCue(rule, "  Keep your leg flat on the bed  ").cue)
        assertEquals(60, RuleEdits.withCue(rule, "x".repeat(80)).cue.length)
    }

    @Test
    fun rangesStayWithin0To180WithMinBelowMax() {
        val r = RuleEdits.withRange(rule, -20.0, 400.0)
        assertEquals(0.0, r.minDeg, 0.0)
        assertEquals(180.0, r.maxDeg, 0.0)
        val swapped = RuleEdits.withRange(rule, 170.0, 120.0)
        assertTrue(swapped.minDeg < swapped.maxDeg)
        val pinched = RuleEdits.withRange(rule, 100.0, 100.0)
        assertTrue(pinched.maxDeg - pinched.minDeg >= 1.0)
    }

    @Test
    fun removingARuleAndApprovalNeedsEveryCueFilledIn() {
        val other = rule.copy(id = "steady-left-knee", joints = listOf(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE))
        assertEquals(listOf(other), RuleEdits.remove(listOf(rule, other), "steady-left-hip"))
        assertTrue(RuleEdits.problems(listOf(rule, other)).isEmpty())
        assertFalse(RuleEdits.problems(listOf(rule.copy(cue = " "))).isEmpty())
        assertTrue("no rules at all is allowed", RuleEdits.problems(emptyList()).isEmpty())
    }

    // ---- T155: cues name the measured joint; rules only on the moving side ----

    @Test
    fun cuesNameTheJointAndSideTheyMeasure() {
        assertEquals("Keep your left hip steady", ReferenceProposer.cueFor(listOf(LEFT_SHOULDER, LEFT_HIP, LEFT_KNEE)))
        assertEquals("Keep your right knee steady", ReferenceProposer.cueFor(listOf(RIGHT_HIP, RIGHT_KNEE, RIGHT_ANKLE)))
        assertEquals("Keep your left elbow steady", ReferenceProposer.cueFor(leftElbow))
        assertEquals("Keep your left shoulder steady", ReferenceProposer.cueFor(listOf(LEFT_HIP, LEFT_SHOULDER, LEFT_ELBOW)))
        assertEquals("Keep your right ankle steady", ReferenceProposer.cueFor(listOf(RIGHT_KNEE, RIGHT_ANKLE, LandmarkName.RIGHT_FOOT_INDEX)))
        for (c in listOf(rightHip, rightKnee, leftElbow)) {
            val cue = ReferenceProposer.cueFor(c)
            assertTrue(cue.length <= 60)
            assertFalse("no anatomy the angle does not measure: $cue", cue.contains("back", ignoreCase = true))
        }
    }

    @Test
    fun aSteadyJointOnTheOtherSideIsNotProposed() {
        // Default primary: left elbow. The still left leg is on the same side, so a left-side rule
        // may be proposed; nothing on the right side.
        val p = proposal(kneeHugTrack())
        assertTrue(p.formRules.all { r -> r.joints.all { !it.name.startsWith("RIGHT_") } })
        p.formRules.forEach { assertEquals(ReferenceProposer.cueFor(it.joints), it.cue) }
    }
}
