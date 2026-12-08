package com.example.physiolens.exercise

import com.example.physiolens.exercise.LandmarkName.LEFT_ANKLE
import com.example.physiolens.exercise.LandmarkName.LEFT_HIP
import com.example.physiolens.exercise.LandmarkName.LEFT_KNEE
import com.example.physiolens.posedetection.CentralPersonSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T034: range of motion (FR-028) and the framing check with single-person selection (FR-020). */
class RangeOfMotionTest {

    private val legs = listOf(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE)

    @Test
    fun `range of motion is the largest counted range, rounded`() {
        val rom = RangeOfMotionTracker()
        assertNull(rom.sessionRomDegrees())
        rom.onRep(CountedRep(1, 0, 2000, minAngleDeg = 92.04, maxAngleDeg = 170.0))
        rom.onRep(CountedRep(2, 3000, 5000, minAngleDeg = 85.0, maxAngleDeg = 171.0))
        assertEquals(86.0, rom.sessionRomDegrees()!!, 0.0001)
        assertEquals((77.96 + 86.0) / 2, rom.averageDeg!!, 0.0001)
        assertEquals(2, rom.repCount)
    }

    @Test
    fun `impossible ranges are ignored`() {
        val rom = RangeOfMotionTracker()
        rom.onRep(CountedRep(1, 0, 1, minAngleDeg = 10.0, maxAngleDeg = Double.NaN))
        rom.onRep(CountedRep(2, 0, 1, minAngleDeg = 0.0, maxAngleDeg = 200.0))
        assertNull(rom.sessionRomDegrees())
    }

    @Test
    fun `joint angle maths`() {
        assertEquals(90.0, JointAngles.angleDeg(0f, 0f, 0f, 1f, 1f, 1f)!!, 1e-6)
        assertEquals(180.0, JointAngles.angleDeg(0f, 0f, 1f, 0f, 2f, 0f)!!, 1e-6)
        assertNull("zero-length segment", JointAngles.angleDeg(1f, 1f, 1f, 1f, 2f, 2f))
        val f = PoseSample(PoseTestData.angleFrame(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, 123.0))
        assertEquals(123.0, JointAngles.angleDeg(f, LEFT_HIP, LEFT_KNEE, LEFT_ANKLE)!!, 0.01)
    }

    @Test
    fun `aspect ratio is applied to x before measuring`() {
        // On a 2:1 image a 45-degree line in normalised units is not 45 degrees on screen.
        val square = JointAngles.angleDeg(0f, 0f, 0f, 1f, 1f, 1f)!!
        val f = PoseSample(PoseTestData.frame(mapOf(
            LEFT_HIP to PoseTestData.at(0.5f, 0.3f), LEFT_KNEE to PoseTestData.at(0.5f, 0.5f), LEFT_ANKLE to PoseTestData.at(0.6f, 0.6f))))
        val plain = JointAngles.angleDeg(f, LEFT_HIP, LEFT_KNEE, LEFT_ANKLE)!!
        val wide = JointAngles.angleDeg(f, LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, aspectRatio = 2f)!!
        assertEquals(90.0, square, 1e-6)
        assertTrue(wide < plain)
    }

    @Test
    fun `range of motion from the fixtures matches the movement`() {
        val squat = PoseTestData.run(PoseTestData.loadFixture("squat_like.json")).first.summary(60_000)
        // Knee goes 172 -> 98 -> 172: about 74 degrees; smoothing and noise shave a little off.
        assertTrue("squat rom ${squat.romDegrees}", squat.romDegrees!! in 64.0..80.0)
        val raise = PoseTestData.run(PoseTestData.loadFixture("raise_like.json")).first.summary(60_000)
        // Rep 9 goes to 122 degrees: best range about 110.
        assertTrue("raise rom ${raise.romDegrees}", raise.romDegrees!! in 95.0..115.0)
    }

    // ---- framing (FR-020) ----

    private val standing = PoseTestData.angleFrame(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, 170.0)

    @Test
    fun `ready when every required joint is visible`() {
        val r = FramingChecker(legs).check(listOf(standing))
        assertEquals(FramingStatus.READY, r.status)
        assertTrue(r.message.isEmpty())
        assertFalse(r.severalPeople)
    }

    @Test
    fun `nobody in view`() {
        val r = FramingChecker(legs).check(emptyList())
        assertEquals(FramingStatus.NO_PERSON, r.status)
        assertEquals(FramingChecker.MSG_NO_PERSON, r.message)
    }

    @Test
    fun `missing legs ask the user to step back`() {
        val noAnkle = standing.toMutableList().also { it[LEFT_ANKLE.ordinal * 4 + 3] = 0.2f }
        val r = FramingChecker(legs).check(listOf(noAnkle))
        assertEquals(FramingStatus.PARTLY_VISIBLE, r.status)
        assertEquals(listOf(LEFT_ANKLE), r.missingJoints)
        assertEquals(FramingChecker.MSG_LEGS, r.message)
    }

    @Test
    fun `joints outside the image count as missing`() {
        val offEdge = standing.toMutableList().also { it[LEFT_ANKLE.ordinal * 4 + 1] = 1.2f }
        assertEquals(FramingStatus.PARTLY_VISIBLE, FramingChecker(legs).check(listOf(offEdge)).status)
    }

    @Test
    fun `guidance names the body part`() {
        assertEquals(FramingChecker.MSG_ARMS, FramingChecker.guidance(listOf(LandmarkName.LEFT_WRIST)))
        assertEquals(FramingChecker.MSG_UPPER, FramingChecker.guidance(listOf(LandmarkName.LEFT_SHOULDER)))
        assertEquals(FramingChecker.MSG_HIPS, FramingChecker.guidance(listOf(LandmarkName.RIGHT_HIP)))
        assertEquals(FramingChecker.MSG_LEGS, FramingChecker.guidance(listOf(LandmarkName.LEFT_WRIST, LandmarkName.RIGHT_HEEL)))
        listOf(FramingChecker.MSG_NO_PERSON, FramingChecker.MSG_LEGS, FramingChecker.MSG_ARMS, FramingChecker.MSG_UPPER,
            FramingChecker.MSG_HIPS, FramingChecker.MSG_GENERIC).forEach { assertTrue(it.length <= 60) }
    }

    @Test
    fun `with several people the one nearest the centre is followed`() {
        val central = PoseTestData.angleFrame(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, 170.0, cx = 0.52f)
        val edge = PoseTestData.angleFrame(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, 90.0)
            .toMutableList().also { list ->
                // Move the whole edge person to the left edge so their box is off-centre.
                for (i in 0 until 33) list[i * 4] = list[i * 4] - 0.38f
            }
        assertEquals(1, CentralPersonSelector.select(listOf(edge, central)))
        val r = FramingChecker(legs).check(listOf(edge, central))
        assertTrue(r.severalPeople)
        assertEquals(170.0, JointAngles.angleDeg(r.sample!!, LEFT_HIP, LEFT_KNEE, LEFT_ANKLE)!!, 0.5)
    }

    @Test
    fun `a person with too few visible landmarks is not followed`() {
        val ghost = PoseTestData.frame(emptyMap(), defaultVisibility = 0.1f)
        assertNull(CentralPersonSelector.select(listOf(ghost)))
        assertNull(CentralPersonSelector.select(listOf(listOf(0.5f, 0.5f))))
    }

    @Test
    fun `either-side exercises use the better visible side`() {
        val leftHidden = standing.toMutableList().also { list ->
            legs.forEach { list[it.ordinal * 4 + 3] = 0.3f }
            legs.map { it.mirrored() }.forEach { list[it.ordinal * 4 + 3] = 0.95f }
        }
        val checker = FramingChecker(legs)
        assertTrue(checker.preferMirror(PoseSample(leftHidden), legs))
        assertFalse(checker.preferMirror(PoseSample(standing.toMutableList().also { list ->
            legs.map { it.mirrored() }.forEach { list[it.ordinal * 4 + 3] = 0.3f }
        }), legs))
    }
}
