package com.example.physiolens.exercise

import com.example.physiolens.exercise.LandmarkName.LEFT_ANKLE
import com.example.physiolens.exercise.LandmarkName.LEFT_HIP
import com.example.physiolens.exercise.LandmarkName.LEFT_KNEE
import com.example.physiolens.safety.PainStopState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T046 interruptions, the pain flow during a live session, audio planning and the governor wiring. */
class ExerciseSessionControllerTest {

    private val reference = (ExerciseReferenceParser.parse(PoseTestData.SQUAT_REFERENCE_JSON) as ReferenceParseResult.Success)
        .reference.copy(formRules = emptyList(), stopRules = emptyList())

    private fun knee(angle: Double) = listOf(PoseTestData.angleFrame(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, angle))

    private val spoken = mutableListOf<SpokenCue>()
    private val c = ExerciseSessionController(reference, gpuAvailable = true, onSpeak = { spoken += it })
    private var t = 0L

    private fun frames(angle: Double, ms: Long) {
        val end = t + ms
        while (t < end) {
            t += 100
            if (c.shouldAnalyse(t)) c.onDetection(t, knee(angle), 1f, latencyMs = 80)
        }
    }

    private fun rep() {
        for (i in 1..10) { t += 100; if (c.shouldAnalyse(t)) c.onDetection(t, knee(170.0 - i * 8.2), 1f, 80) }
        for (i in 1..10) { t += 100; if (c.shouldAnalyse(t)) c.onDetection(t, knee(88.0 + i * 8.2), 1f, 80) }
        frames(170.0, 500)
    }

    @Test
    fun `reps are counted and spoken`() {
        frames(170.0, 1_200)
        rep(); rep()
        assertEquals(2, c.state.value.session.repsTotal)
        assertTrue(spoken.any { it.text == AudioCuePlanner.SAY_READY })
        assertEquals(listOf("1", "2"), spoken.filter { it.text.all(Char::isDigit) }.map { it.text })
    }

    @Test
    fun `an interruption pauses and asks to resume or discard`() {
        frames(170.0, 1_200)
        rep()
        c.onInterrupted(t)
        assertEquals(PauseReason.INTERRUPTION, c.state.value.pausedFor)
        assertTrue(c.state.value.askResumeOrDiscard)
        assertFalse("no frames are analysed while paused", c.shouldAnalyse(t + 100))
        t += 30_000
        c.resume(t)
        assertNull(c.state.value.pausedFor)
        assertFalse(c.state.value.askResumeOrDiscard)
        frames(170.0, 1_200)
        rep()
        val result = c.finish(t)!!
        assertEquals(2, result.summary.repsTotal)
        // The 30 s away is not counted as exercise time.
        assertTrue(result.summary.activeDurationMs < 15_000)
    }

    @Test
    fun `discard keeps nothing`() {
        frames(170.0, 1_200)
        rep()
        c.onInterrupted(t)
        c.discard()
        assertTrue(c.state.value.discarded)
        assertNull(c.finish(t))
        assertFalse(c.shouldAnalyse(t + 500))
    }

    @Test
    fun `pain report pauses at once and continue resumes`() {
        frames(170.0, 1_200)
        rep()
        c.reportPain(t)
        assertEquals(PauseReason.PAIN, c.state.value.pausedFor)
        assertTrue(c.painFlow.isSessionPaused)
        // Resume is refused while the report is open.
        c.resume(t)
        assertEquals(PauseReason.PAIN, c.state.value.pausedFor)
        c.painFlow.setLevel(3)
        c.painFlow.confirm()
        assertTrue(c.painFlow.continueSession())
        c.onPainFinished(t, c.painFlow.state.value as PainStopState.Finished)
        assertNull(c.state.value.pausedFor)
        assertEquals(listOf(PainEvent(atRep = 1, level = 3)), c.state.value.painEvents)
    }

    @Test
    fun `severe pain ends the session with the event recorded`() {
        frames(170.0, 1_200)
        rep()
        c.reportPain(t)
        c.painFlow.setLevel(9)
        c.painFlow.confirm()
        assertFalse("severe pain never offers continue", c.painFlow.continueSession())
        c.painFlow.stop()
        c.onPainFinished(t, c.painFlow.state.value as PainStopState.Finished)
        val result = c.state.value.result
        assertNotNull(result)
        result!!
        assertTrue(result.endedByPain)
        assertEquals(listOf(PainEvent(1, 9)), result.painEvents)
        assertEquals(1, result.summary.repsTotal)
    }

    @Test
    fun `rest after pain stays paused until the user resumes`() {
        frames(170.0, 1_200)
        c.reportPain(t)
        c.painFlow.setLevel(5)
        c.painFlow.confirm()
        c.painFlow.rest()
        c.onPainFinished(t, c.painFlow.state.value as PainStopState.Finished)
        assertEquals(PauseReason.PAIN, c.state.value.pausedFor)
        c.resume(t + 60_000)
        assertNull(c.state.value.pausedFor)
    }

    @Test
    fun `finish twice returns the same result`() {
        frames(170.0, 1_200)
        rep()
        val a = c.finish(t)
        val b = c.finish(t + 5_000)
        assertEquals(a, b)
    }

    @Test
    fun `a slow phone gets a notice and frames are skipped`() {
        val slow = ExerciseSessionController(reference, gpuAvailable = true)
        var tt = 0L
        var analysed = 0
        repeat(200) {
            tt += 100
            if (slow.shouldAnalyse(tt)) {
                analysed++
                slow.onDetection(tt, knee(170.0), 1f, latencyMs = 350)
            }
        }
        assertEquals(PerformanceGovernor.MSG_SLOWED, slow.state.value.notice)
        assertTrue("frames skipped: analysed $analysed of 200", analysed < 150)
    }

    @Test
    fun `audio nudges are rate limited`() {
        val p = AudioCuePlanner(nudgeGapMs = 8_000)
        assertNotNull(p.plan(0, SessionEvent.TooFast))
        assertNull(p.plan(3_000, SessionEvent.NotFarEnough))
        assertNotNull(p.plan(9_000, SessionEvent.NotFarEnough))
        // Counts and cues are never dropped.
        assertNotNull(p.plan(9_100, SessionEvent.RepCounted(3, 3, true)))
        val stopCue = FormCue("stop:x", "Very uneven movement. Consider stopping.", RuleSeverity.STOP, 9_200)
        assertTrue(p.plan(9_200, SessionEvent.Cue(stopCue))!!.flush)
        listOf(AudioCuePlanner.SAY_READY, AudioCuePlanner.SAY_RESUMED, AudioCuePlanner.SAY_RELEASE,
            AudioCuePlanner.SAY_SLOWER, AudioCuePlanner.SAY_FURTHER, AudioCuePlanner.SAY_HOLD_LONGER)
            .forEach { assertTrue(it, it.length <= 60) }
    }
}
