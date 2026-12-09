package com.example.physiolens.exercise

import androidx.compose.ui.geometry.Offset
import com.example.physiolens.exercise.LandmarkName.LEFT_HIP
import com.example.physiolens.exercise.LandmarkName.LEFT_KNEE
import com.example.physiolens.exercise.LandmarkName.LEFT_SHOULDER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The skeleton over the camera: colours follow the form rules, and it lines up with the preview. */
class PoseSkeletonOverlayTest {

    private fun rule(severity: RuleSeverity = RuleSeverity.WARN) =
        FormRule("back", listOf(LEFT_SHOULDER, LEFT_HIP, LEFT_KNEE), 160.0, 185.0, RulePhase.THROUGHOUT, "Keep your back straight", severity)

    private fun evaluator(r: FormRule) = FormRuleEvaluator(listOf(r), emptyList(), listOf(LEFT_HIP, LEFT_KNEE, LandmarkName.LEFT_ANKLE))

    private fun back(angle: Double) = PoseSample(PoseTestData.angleFrame(LEFT_SHOULDER, LEFT_HIP, LEFT_KNEE, angle))

    @Test
    fun `joints of a broken rule are flagged after a short moment and cleared when fixed`() {
        val e = evaluator(rule())
        e.evaluate(0, back(140.0), RepPhase.MOVING_TO_PEAK)
        assertTrue("not yet: one frame could be noise", e.flaggedJoints.isEmpty())
        e.evaluate(200, back(140.0), RepPhase.MOVING_TO_PEAK)
        assertEquals(setOf(LEFT_SHOULDER, LEFT_HIP, LEFT_KNEE), e.flaggedJoints.keys)
        assertEquals(RuleSeverity.WARN, e.flaggedJoints[LEFT_HIP])
        e.evaluate(300, back(172.0), RepPhase.MOVING_TO_PEAK)
        assertTrue(e.flaggedJoints.isEmpty())
    }

    @Test
    fun `a rule that does not apply in this phase flags nothing`() {
        val e = evaluator(rule().copy(appliesTo = RulePhase.AT_PEAK))
        e.evaluate(0, back(140.0), RepPhase.MOVING_TO_PEAK)
        e.evaluate(400, back(140.0), RepPhase.MOVING_TO_PEAK)
        assertTrue(e.flaggedJoints.isEmpty())
    }

    @Test
    fun `resetting forgets the flags`() {
        val e = evaluator(rule())
        e.evaluate(0, back(140.0), RepPhase.MOVING_TO_PEAK)
        e.evaluate(400, back(140.0), RepPhase.MOVING_TO_PEAK)
        e.resetTimers()
        assertTrue(e.flaggedJoints.isEmpty())
    }

    @Test
    fun `bones are neutral before counting, green when right and red or amber when a rule is broken`() {
        val landmarks = PoseTestData.angleFrame(LEFT_SHOULDER, LEFT_HIP, LEFT_KNEE, 170.0)
        fun tones(o: PoseOverlay) = PoseSkeleton.segments(o).map { it.tone }.toSet()

        assertEquals(setOf(SkeletonTone.NEUTRAL), tones(PoseOverlay(landmarks, 0.75f)))
        val judged = PoseOverlay(landmarks, 0.75f, judging = true)
        assertEquals(setOf(SkeletonTone.GOOD), tones(judged))

        val flagged = judged.copy(flagged = mapOf(LEFT_SHOULDER to RuleSeverity.WARN, LEFT_HIP to RuleSeverity.WARN, LEFT_KNEE to RuleSeverity.WARN))
        val wrong = PoseSkeleton.segments(flagged)
        assertTrue(wrong.any { it.tone == SkeletonTone.WRONG })
        assertTrue("bones elsewhere stay green", wrong.none { it.tone == SkeletonTone.NEUTRAL })

        val tip = judged.copy(flagged = mapOf(LEFT_SHOULDER to RuleSeverity.INFO, LEFT_HIP to RuleSeverity.INFO))
        assertTrue(PoseSkeleton.segments(tip).any { it.tone == SkeletonTone.WARNING })
    }

    @Test
    fun `an incomplete frame draws nothing`() {
        val o = PoseOverlay(listOf(0f, 0f), 1f, judging = true)
        assertTrue(PoseSkeleton.segments(o).isEmpty())
        assertTrue(PoseSkeleton.joints(o).isEmpty())
    }

    @Test
    fun `mapping mirrors x for the front camera and crops like fill-centre`() {
        // Same aspect: the image fills the view, x is flipped.
        val a = PoseSkeleton.toView(Offset(0.25f, 0.5f), aspect = 0.5f, viewW = 100f, viewH = 200f)
        assertEquals(75f, a.x, 0.01f); assertEquals(100f, a.y, 0.01f)
        assertEquals(25f, PoseSkeleton.toView(Offset(0.25f, 0.5f), 0.5f, 100f, 200f, mirror = false).x, 0.01f)

        // A wider image than the view (aspect 1 in a 100 x 200 view): scaled to the height, sides cropped equally.
        val centre = PoseSkeleton.toView(Offset(0.5f, 0.5f), aspect = 1f, viewW = 100f, viewH = 200f)
        assertEquals(50f, centre.x, 0.01f); assertEquals(100f, centre.y, 0.01f)
        val edge = PoseSkeleton.toView(Offset(0f, 0f), aspect = 1f, viewW = 100f, viewH = 200f, mirror = false)
        assertEquals(-50f, edge.x, 0.01f); assertEquals(0f, edge.y, 0.01f)

        // A taller image than the view (aspect 0.25 in 100 x 200): scaled to the width, top and bottom cropped.
        val top = PoseSkeleton.toView(Offset(0f, 0f), aspect = 0.25f, viewW = 100f, viewH = 200f, mirror = false)
        assertEquals(0f, top.x, 0.01f); assertEquals(-100f, top.y, 0.01f)
    }
}
