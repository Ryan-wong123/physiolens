package com.example.physiolens.exercise

import com.example.physiolens.exercise.LandmarkName.LEFT_ELBOW
import com.example.physiolens.exercise.LandmarkName.LEFT_HIP
import com.example.physiolens.exercise.LandmarkName.LEFT_KNEE
import com.example.physiolens.exercise.LandmarkName.LEFT_SHOULDER
import com.example.physiolens.exercise.LandmarkName.LEFT_WRIST
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T033: form rules, cue timing (SC-003) and severity handling (FR-022, FR-023). */
class FormRuleEvaluatorTest {

    private fun rule(
        id: String = "back",
        min: Double = 160.0,
        max: Double = 185.0,
        phase: RulePhase = RulePhase.THROUGHOUT,
        severity: RuleSeverity = RuleSeverity.WARN,
        cue: String = "Keep your back straight"
    ) = FormRule(id, listOf(LEFT_SHOULDER, LEFT_HIP, LEFT_KNEE), min, max, phase, cue, severity)

    private fun back(angle: Double) = PoseTestData.angleFrame(LEFT_SHOULDER, LEFT_HIP, LEFT_KNEE, angle)

    private fun evaluator(vararg rules: FormRule, stops: List<StopRule> = emptyList()) =
        FormRuleEvaluator(rules.toList(), stops, listOf(LEFT_HIP, LEFT_KNEE, LandmarkName.LEFT_ANKLE))

    @Test
    fun `no cue while the angle is inside the range`() {
        val e = evaluator(rule())
        var t = 0L
        repeat(30) { assertTrue(e.evaluate(t, PoseSample(back(170.0)), RepPhase.MOVING_TO_PEAK).isEmpty()); t += 100 }
    }

    @Test
    fun `a sustained deviation gives a cue within two seconds`() {
        val e = evaluator(rule())
        var t = 0L
        val deviationStart = 1_000L
        var cueAt = -1L
        while (t < 5_000 && cueAt < 0) {
            val angle = if (t >= deviationStart) 140.0 else 170.0
            val cues = e.evaluate(t, PoseSample(back(angle)), RepPhase.MOVING_TO_PEAK)
            if (cues.isNotEmpty()) {
                cueAt = t
                assertEquals("Keep your back straight", cues.single().text)
                assertEquals(RuleSeverity.WARN, cues.single().severity)
            }
            t += 100
        }
        assertTrue("cue came ${cueAt - deviationStart} ms after the deviation", cueAt >= 0 && cueAt - deviationStart <= 2_000)
    }

    @Test
    fun `a one-sample flicker does not cue`() {
        val e = evaluator(rule())
        assertTrue(e.evaluate(0, PoseSample(back(170.0)), RepPhase.MOVING_TO_PEAK).isEmpty())
        assertTrue(e.evaluate(100, PoseSample(back(120.0)), RepPhase.MOVING_TO_PEAK).isEmpty())
        assertTrue(e.evaluate(200, PoseSample(back(170.0)), RepPhase.MOVING_TO_PEAK).isEmpty())
        assertTrue(e.evaluate(500, PoseSample(back(170.0)), RepPhase.MOVING_TO_PEAK).isEmpty())
        e.startRep()
        assertTrue(e.finishRep().goodForm)
    }

    @Test
    fun `the same cue is not repeated within the cooldown`() {
        val e = evaluator(rule())
        var t = 0L
        var cues = 0
        while (t <= 10_000) {
            cues += e.evaluate(t, PoseSample(back(140.0)), RepPhase.MOVING_TO_PEAK).size
            t += 100
        }
        // Continuous deviation for 10 s with a 4 s cooldown: cues at about 0.3 s, 4.3 s and 8.3 s.
        assertEquals(3, cues)
    }

    @Test
    fun `warn and stop rules spoil the rep, info rules only cue`() {
        val warn = evaluator(rule(severity = RuleSeverity.WARN))
        val info = evaluator(rule(severity = RuleSeverity.INFO))
        listOf(warn, info).forEach { it.startRep() }
        var t = 0L
        var infoCues = 0
        repeat(10) {
            warn.evaluate(t, PoseSample(back(140.0)), RepPhase.AT_PEAK)
            infoCues += info.evaluate(t, PoseSample(back(140.0)), RepPhase.AT_PEAK).size
            t += 100
        }
        val warnResult = warn.finishRep()
        assertFalse(warnResult.goodForm)
        assertEquals(setOf("back"), warnResult.brokenRuleIds)
        assertTrue(info.finishRep().goodForm)
        assertEquals(1, infoCues)

        val stop = evaluator(rule(severity = RuleSeverity.STOP))
        stop.startRep()
        t = 0L
        repeat(10) { stop.evaluate(t, PoseSample(back(140.0)), RepPhase.AT_PEAK); t += 100 }
        assertFalse(stop.finishRep().goodForm)
    }

    @Test
    fun `deviation while resting at the start does not spoil the next rep`() {
        val e = evaluator(rule())
        var t = 0L
        repeat(10) { e.evaluate(t, PoseSample(back(140.0)), RepPhase.AT_START); t += 100 }
        e.startRep()
        repeat(10) { e.evaluate(t, PoseSample(back(170.0)), RepPhase.MOVING_TO_PEAK); t += 100 }
        assertTrue(e.finishRep().goodForm)
    }

    @Test
    fun `rules only apply in their phase`() {
        val atPeak = evaluator(rule(phase = RulePhase.AT_PEAK))
        val duringRep = evaluator(rule(phase = RulePhase.DURING_REP))
        var t = 0L
        repeat(10) {
            assertTrue(atPeak.evaluate(t, PoseSample(back(140.0)), RepPhase.MOVING_TO_PEAK).isEmpty())
            assertTrue(duringRep.evaluate(t, PoseSample(back(140.0)), RepPhase.AT_START).isEmpty())
            t += 100
        }
        var cues = 0
        repeat(10) { cues += atPeak.evaluate(t, PoseSample(back(140.0)), RepPhase.AT_PEAK).size; t += 100 }
        assertEquals(1, cues)
    }

    @Test
    fun `invisible joints neither cue nor spoil`() {
        val e = evaluator(rule())
        e.startRep()
        val hidden = PoseTestData.frame(mapOf(LEFT_SHOULDER to PoseTestData.at(0.5f, 0.3f, 0.1f)))
        var t = 0L
        repeat(20) { assertTrue(e.evaluate(t, PoseSample(hidden), RepPhase.AT_PEAK).isEmpty()); t += 100 }
        assertTrue(e.finishRep().goodForm)
    }

    @Test
    fun `asymmetry stop rule cues when the two sides differ too much`() {
        val e = evaluator(stops = listOf(StopRule("asym", "Stop if uneven", 40.0)))
        // Left knee at 90 degrees, right knee nearly straight.
        val left = PoseTestData.angleFrame(LEFT_HIP, LEFT_KNEE, LandmarkName.LEFT_ANKLE, 90.0, cx = 0.6f)
        val both = left.toMutableList()
        val right = PoseTestData.angleFrame(LandmarkName.RIGHT_HIP, LandmarkName.RIGHT_KNEE, LandmarkName.RIGHT_ANKLE, 170.0, cx = 0.4f)
        for (name in listOf(LandmarkName.RIGHT_HIP, LandmarkName.RIGHT_KNEE, LandmarkName.RIGHT_ANKLE)) {
            for (k in 0 until 4) both[name.ordinal * 4 + k] = right[name.ordinal * 4 + k]
        }
        e.startRep()
        var t = 0L
        val cues = mutableListOf<FormCue>()
        repeat(15) { cues += e.evaluate(t, PoseSample(both), RepPhase.AT_PEAK); t += 100 }
        assertEquals(1, cues.size)
        assertEquals(RuleSeverity.STOP, cues.single().severity)
        assertEquals(FormRuleEvaluator.UNEVEN_CUE, cues.single().text)
        assertFalse(e.finishRep().goodForm)
    }

    @Test
    fun `mirrored evaluation reads the other side`() {
        val elbow = FormRule("elbow", listOf(LEFT_SHOULDER, LEFT_ELBOW, LEFT_WRIST), 150.0, 200.0,
            RulePhase.THROUGHOUT, "Keep your elbow straight", RuleSeverity.WARN)
        val e = FormRuleEvaluator(listOf(elbow), emptyList(), listOf(LEFT_HIP, LEFT_SHOULDER, LEFT_ELBOW))
        e.mirrored = true
        // Left elbow bent, right elbow straight: mirrored evaluation must stay quiet.
        val leftBent = PoseTestData.angleFrame(LEFT_SHOULDER, LEFT_ELBOW, LEFT_WRIST, 90.0, cx = 0.6f).toMutableList()
        val rightStraight = PoseTestData.angleFrame(LandmarkName.RIGHT_SHOULDER, LandmarkName.RIGHT_ELBOW, LandmarkName.RIGHT_WRIST, 175.0, cx = 0.4f)
        for (name in listOf(LandmarkName.RIGHT_SHOULDER, LandmarkName.RIGHT_ELBOW, LandmarkName.RIGHT_WRIST)) {
            for (k in 0 until 4) leftBent[name.ordinal * 4 + k] = rightStraight[name.ordinal * 4 + k]
        }
        var t = 0L
        repeat(10) { assertTrue(e.evaluate(t, PoseSample(leftBent), RepPhase.AT_PEAK).isEmpty()); t += 100 }
    }

    @Test
    fun `cue text is limited to 60 characters`() {
        val long = "Please keep your elbow completely straight during the whole of the movement"
        val limited = FormRuleEvaluator.limitCue(long)
        assertTrue(limited.length <= 60)
        assertTrue(limited.endsWith("…"))
        assertEquals("Short cue", FormRuleEvaluator.limitCue("  Short cue "))
    }

    @Test
    fun `fixtures mark exactly the bad reps as not good form`() {
        for (name in listOf("squat_like.json", "raise_like.json")) {
            val f = PoseTestData.loadFixture(name)
            val (engine, events) = PoseTestData.run(f)
            assertEquals("$name good reps", f.expectedGoodReps, engine.state.repsGood)
            assertTrue("$name gave cues", events.any { it.second is SessionEvent.Cue })
        }
    }

    @Test
    fun `fixture cues come within two seconds of the deviation`() {
        // In the squat fixture reps 4 and 8 lean forward from the start of the rep. Find each
        // bad rep's start (first frame after the previous count) and the first cue after it.
        val f = PoseTestData.loadFixture("squat_like.json")
        val (_, events) = PoseTestData.run(f)
        val cueTimes = events.filter { it.second is SessionEvent.Cue }.map { it.first }
        val counted = events.filter { it.second is SessionEvent.RepCounted }
        val badRepNumbers = counted.filter { !(it.second as SessionEvent.RepCounted).goodForm }
            .map { (it.second as SessionEvent.RepCounted).total }
        assertEquals(listOf(4, 8), badRepNumbers)
        for (rep in badRepNumbers) {
            val prevEnd = counted.first { (it.second as SessionEvent.RepCounted).total == rep - 1 }.first
            // The lean becomes visible once the knee bends a little (the hip angle drops below 75
            // about 0.4 s into the descent, which itself starts 0.7 s after the previous count).
            val firstCue = cueTimes.first { it > prevEnd }
            assertTrue("rep $rep: cue ${firstCue - prevEnd} ms after previous rep", firstCue - prevEnd <= 700 + 2_000 + 1_000)
        }
    }
}
