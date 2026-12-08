package com.example.physiolens.exercise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T037: reference file parsing per contracts/exercise-reference-format.md. */
class ExerciseReferenceTest {

    private fun ok(json: String): ExerciseReference {
        val result = ExerciseReferenceParser.parse(json)
        assertTrue("expected success but was $result", result is ReferenceParseResult.Success)
        return (result as ReferenceParseResult.Success).reference
    }

    private fun problems(json: String): List<String> {
        val result = ExerciseReferenceParser.parse(json)
        assertTrue("expected failure but was $result", result is ReferenceParseResult.Failure)
        return (result as ReferenceParseResult.Failure).problems
    }

    private fun squatWith(replace: String, with: String): String {
        val json = PoseTestData.SQUAT_REFERENCE_JSON
        assertTrue("test setup: '$replace' not in reference", json.contains(replace))
        return json.replace(replace, with)
    }

    @Test
    fun `contract example parses with every field`() {
        val ref = ok(PoseTestData.SQUAT_REFERENCE_JSON)
        assertEquals(1, ref.schemaVersion)
        assertEquals("ex-1", ref.exerciseId)
        assertEquals(3, ref.exerciseVersion)
        assertEquals("therapist-1", ref.approvedBy)
        assertEquals(1765000000000L, ref.approvedAt)
        val m = ref.repModel
        assertEquals(listOf(LandmarkName.LEFT_HIP, LandmarkName.LEFT_KNEE, LandmarkName.LEFT_ANKLE), m.primaryJoints)
        assertEquals(170.0, m.startAngleDeg, 0.0)
        assertEquals(90.0, m.peakAngleDeg, 0.0)
        assertEquals(12.0, m.toleranceDeg, 0.0)
        assertEquals(1200L, m.minRepDurationMs)
        assertEquals(0L, m.holdMs)
        assertEquals(5, m.smoothingWindow)
        assertEquals(BodySide.LEFT, m.side)
        val rule = ref.formRules.single()
        assertEquals("back-straight", rule.id)
        assertEquals(RulePhase.THROUGHOUT, rule.appliesTo)
        assertEquals(RuleSeverity.WARN, rule.severity)
        assertEquals("Keep your back straight", rule.cue)
        assertEquals(3, ref.framing.requiredJoints.size)
        assertTrue(ref.framing.cameraHint.startsWith("Place the phone"))
        assertEquals(40.0, ref.stopRules.single().maxAsymmetryDeg!!, 0.0)
    }

    @Test
    fun `embedded pose track is read with the existing template parser`() {
        val track = ok(PoseTestData.SQUAT_REFERENCE_JSON).poseTrack
        assertNotNull(track)
        assertEquals(2, track!!.fps)
        assertEquals(listOf(0.1f, 0.2f, 0.0f, 0.9f), track.frames.single().landmarks)
    }

    @Test
    fun `unknown fields are ignored`() {
        // SQUAT_REFERENCE_JSON carries "somethingNew"; also add one inside the rep model and a rule.
        val json = squatWith("\"side\": \"left\"", "\"side\": \"left\", \"newKnob\": 7")
            .replace("\"severity\": \"warn\"", "\"severity\": \"warn\", \"colour\": \"red\"")
        ok(json)
    }

    @Test
    fun `missing optional parts fall back to defaults`() {
        val json = """
            {"schemaVersion":1,"exerciseId":"e","repModel":{"primaryAngle":{"joints":["LEFT_HIP","LEFT_KNEE","LEFT_ANKLE"]},
             "startAngleDeg":170,"peakAngleDeg":100}}
        """.trimIndent()
        val ref = ok(json)
        assertEquals(1, ref.exerciseVersion)
        assertEquals(10.0, ref.repModel.toleranceDeg, 0.0)
        assertEquals(5, ref.repModel.smoothingWindow)
        assertTrue(ref.formRules.isEmpty())
        assertTrue(ref.stopRules.isEmpty())
        // Framing defaults to the primary joints.
        assertEquals(ref.repModel.primaryJoints, ref.framing.requiredJoints)
    }

    @Test
    fun `a newer schema version is refused`() {
        assertTrue(problems(squatWith("\"schemaVersion\": 1", "\"schemaVersion\": 2")).any { it.contains("newer") })
    }

    @Test
    fun `not json or not an object is refused`() {
        problems("not json")
        problems("[1,2,3]")
    }

    @Test
    fun `missing rep model is refused`() {
        problems("""{"schemaVersion":1,"exerciseId":"e"}""")
    }

    @Test
    fun `unknown joint name is refused`() {
        assertTrue(problems(squatWith("\"LEFT_KNEE\", \"LEFT_ANKLE\"]", "\"LEFT_KNEE\", \"LEFT_TOE\"]"))
            .any { it.contains("unknown joint") })
    }

    @Test
    fun `primary angle needs exactly three joints`() {
        problems(squatWith("[\"LEFT_HIP\", \"LEFT_KNEE\", \"LEFT_ANKLE\"] }", "[\"LEFT_HIP\", \"LEFT_KNEE\"] }"))
    }

    @Test
    fun `start and peak too close together are refused`() {
        problems(squatWith("\"peakAngleDeg\": 90", "\"peakAngleDeg\": 150"))
    }

    @Test
    fun `cue longer than 60 characters is refused`() {
        val long = "Keep your back straight and your chest lifted and your eyes forward"
        assertTrue(long.length > 60)
        assertTrue(problems(squatWith("\"Keep your back straight\"", "\"$long\"")).any { it.contains("60") })
    }

    @Test
    fun `unknown severity or phase is refused rather than weakened`() {
        problems(squatWith("\"severity\": \"warn\"", "\"severity\": \"critical\""))
        problems(squatWith("\"appliesTo\": \"throughout\"", "\"appliesTo\": \"sometimes\""))
    }

    @Test
    fun `rule with min above max is refused`() {
        problems(squatWith("\"minDeg\": 160", "\"minDeg\": 190"))
    }

    @Test
    fun `stop rule without a known check is ignored with a warning`() {
        val json = squatWith("\"maxAsymmetryDeg\": 40", "\"maxTiltDeg\": 40")
        val result = ExerciseReferenceParser.parse(json) as ReferenceParseResult.Success
        assertTrue(result.reference.stopRules.isEmpty())
        assertTrue(result.warnings.any { it.contains("asymmetry") })
    }

    @Test
    fun `side either and right are understood`() {
        assertEquals(BodySide.EITHER, ok(squatWith("\"side\": \"left\"", "\"side\": \"either\"")).repModel.side)
        assertEquals(BodySide.RIGHT, ok(squatWith("\"side\": \"left\"", "\"side\": \"right\"")).repModel.side)
        problems(squatWith("\"side\": \"left\"", "\"side\": \"up\""))
    }

    @Test
    fun `landmark names mirror left and right`() {
        assertEquals(LandmarkName.RIGHT_KNEE, LandmarkName.LEFT_KNEE.mirrored())
        assertEquals(LandmarkName.LEFT_FOOT_INDEX, LandmarkName.RIGHT_FOOT_INDEX.mirrored())
        assertEquals(LandmarkName.NOSE, LandmarkName.NOSE.mirrored())
        assertEquals(33, LandmarkName.entries.size)
        assertEquals(25, LandmarkName.LEFT_KNEE.ordinal)
    }
}
