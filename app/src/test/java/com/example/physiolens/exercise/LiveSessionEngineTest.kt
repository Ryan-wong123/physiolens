package com.example.physiolens.exercise

import com.example.physiolens.exercise.LandmarkName.LEFT_ANKLE
import com.example.physiolens.exercise.LandmarkName.LEFT_HIP
import com.example.physiolens.exercise.LandmarkName.LEFT_KNEE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The live session logic used by the exercise screen: framing gate (US1 scenario 1), counting,
 * tracking lost and resumed (scenario 4), pauses (T046) and the saved summary (scenario 5).
 */
class LiveSessionEngineTest {

    private val reference = (ExerciseReferenceParser.parse(PoseTestData.SQUAT_REFERENCE_JSON) as ReferenceParseResult.Success)
        .reference.copy(formRules = emptyList(), stopRules = emptyList())

    private fun knee(angle: Double) = listOf(PoseTestData.angleFrame(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, angle))

    private class Clock(var t: Long = 0L)

    private fun LiveSessionEngine.feed(clock: Clock, people: List<List<Float>>, ms: Long): List<SessionEvent> {
        val out = mutableListOf<SessionEvent>()
        val end = clock.t + ms
        while (clock.t < end) {
            clock.t += 100
            out += onFrame(clock.t, people)
        }
        return out
    }

    private fun LiveSessionEngine.rep(clock: Clock): List<SessionEvent> {
        val out = mutableListOf<SessionEvent>()
        for (i in 1..10) { clock.t += 100; out += onFrame(clock.t, knee(170.0 - i * 8.2)) }
        for (i in 1..10) { clock.t += 100; out += onFrame(clock.t, knee(88.0 + i * 8.2)) }
        out += feed(clock, knee(170.0), 600)
        return out
    }

    @Test
    fun `counting starts only after the user has been in view for a moment`() {
        val e = LiveSessionEngine(reference)
        val c = Clock()
        assertTrue(e.feed(c, emptyList(), 500).isEmpty())
        assertEquals(SessionStatus.FRAMING, e.state.status)
        assertEquals(FramingChecker.MSG_NO_PERSON, e.state.framingMessage)
        val events = e.feed(c, knee(170.0), 1_200)
        assertTrue(events.contains(SessionEvent.ReadyToCount))
        assertEquals(SessionStatus.COUNTING, e.state.status)
        assertEquals("", e.state.framingMessage)
    }

    @Test
    fun `moving during the framing gate restarts it`() {
        val e = LiveSessionEngine(reference)
        val c = Clock()
        e.feed(c, knee(170.0), 600)
        e.feed(c, emptyList(), 100)
        e.feed(c, knee(170.0), 600)
        assertEquals(SessionStatus.FRAMING, e.state.status)
        e.feed(c, knee(170.0), 500)
        assertEquals(SessionStatus.COUNTING, e.state.status)
    }

    @Test
    fun `reps are counted and reported`() {
        val e = LiveSessionEngine(reference)
        val c = Clock()
        e.feed(c, knee(170.0), 1_200)
        val events = e.rep(c) + e.rep(c)
        val counted = events.filterIsInstance<SessionEvent.RepCounted>()
        assertEquals(listOf(1, 2), counted.map { it.total })
        assertEquals(2, e.state.repsTotal)
        assertEquals(2, e.state.repsGood)
    }

    @Test
    fun `losing the user pauses counting and tells them how to resume`() {
        val e = LiveSessionEngine(reference)
        val c = Clock()
        e.feed(c, knee(170.0), 1_200)
        e.rep(c)
        // Half way down, the user walks out of view.
        for (i in 1..5) { c.t += 100; e.onFrame(c.t, knee(170.0 - i * 15)) }
        val lost = e.feed(c, emptyList(), 1_000)
        assertTrue(lost.any { it is SessionEvent.TrackingLost })
        assertEquals(SessionStatus.TRACKING_LOST, e.state.status)
        assertTrue(e.state.framingMessage.isNotEmpty())
        // Coming back up into view does not finish the abandoned rep.
        val back = e.feed(c, knee(170.0), 800)
        assertTrue(back.contains(SessionEvent.TrackingResumed))
        assertEquals(SessionStatus.COUNTING, e.state.status)
        assertEquals(1, e.state.repsTotal)
        e.rep(c)
        assertEquals(2, e.state.repsTotal)
    }

    @Test
    fun `a single missed frame does not count as lost tracking`() {
        val e = LiveSessionEngine(reference)
        val c = Clock()
        e.feed(c, knee(170.0), 1_200)
        assertTrue(e.feed(c, emptyList(), 300).none { it is SessionEvent.TrackingLost })
        assertEquals(SessionStatus.COUNTING, e.state.status)
    }

    @Test
    fun `pause ignores frames and resume needs the user back in view`() {
        val e = LiveSessionEngine(reference)
        val c = Clock()
        e.feed(c, knee(170.0), 1_200)
        e.rep(c)
        e.pause(c.t)
        assertEquals(SessionStatus.PAUSED, e.state.status)
        // Frames during the pause (the phone may still be running the camera) do nothing.
        assertTrue(e.rep(c).isEmpty())
        assertEquals(1, e.state.repsTotal)
        e.resume(c.t)
        assertEquals(SessionStatus.FRAMING, e.state.status)
        e.feed(c, knee(170.0), 1_200)
        assertEquals(SessionStatus.COUNTING, e.state.status)
    }

    @Test
    fun `summary excludes paused time and reports form and range`() {
        val e = LiveSessionEngine(reference)
        val c = Clock()
        e.feed(c, knee(170.0), 1_200)
        e.rep(c)
        e.rep(c)
        val beforePause = c.t
        e.pause(c.t)
        c.t += 60_000
        e.resume(c.t)
        e.feed(c, knee(170.0), 1_000)
        val s = e.finish(c.t)
        assertEquals(SessionStatus.ENDED, e.state.status)
        assertEquals(2, s.repsTotal)
        assertEquals(2, s.repsGood)
        assertEquals(1.0, s.formScore, 0.0)
        assertEquals(beforePause - 100 + 1_000, s.activeDurationMs)
        assertTrue(s.romDegrees!! > 60.0)
        assertTrue(e.onFrame(c.t + 100, knee(100.0)).isEmpty())
    }

    @Test
    fun `no reps gives a zero form score and no range`() {
        val e = LiveSessionEngine(reference)
        val s = e.finish(0)
        assertEquals(0, s.repsTotal)
        assertEquals(0.0, s.formScore, 0.0)
        assertEquals(null, s.romDegrees)
        assertEquals(0L, s.activeDurationMs)
    }

    @Test
    fun `hold exercises show the time left`() {
        val hold = reference.copy(repModel = reference.repModel.copy(holdMs = 2_000, minRepDurationMs = 0, smoothingWindow = 1))
        val e = LiveSessionEngine(hold)
        val c = Clock()
        e.feed(c, knee(170.0), 1_200)
        for (i in 1..5) { c.t += 100; e.onFrame(c.t, knee(170.0 - i * 16.4)) }
        e.feed(c, knee(88.0), 500)
        val left = e.state.holdRemainingMs!!
        assertTrue("hold left $left", left in 1_000..1_700)
        val events = e.feed(c, knee(88.0), 1_600)
        assertTrue(events.contains(SessionEvent.HoldComplete))
    }

    @Test
    fun `either-side exercise follows the better visible side`() {
        val either = reference.copy(repModel = reference.repModel.copy(side = BodySide.EITHER, smoothingWindow = 1))
        val e = LiveSessionEngine(either)
        val c = Clock()
        // Only the right leg is visible.
        fun right(angle: Double) = listOf(
            PoseTestData.angleFrame(LandmarkName.RIGHT_HIP, LandmarkName.RIGHT_KNEE, LandmarkName.RIGHT_ANKLE, angle)
                .toMutableList().also { list -> listOf(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE).forEach { list[it.ordinal * 4 + 3] = 0.1f } }
        )
        e.feed(c, right(170.0), 1_200)
        assertEquals(SessionStatus.COUNTING, e.state.status)
        assertTrue(e.usesMirroredSide)
        for (i in 1..10) { c.t += 100; e.onFrame(c.t, right(170.0 - i * 8.2)) }
        for (i in 1..10) { c.t += 100; e.onFrame(c.t, right(88.0 + i * 8.2)) }
        e.feed(c, right(170.0), 300)
        assertEquals(1, e.state.repsTotal)
    }

    @Test
    fun `left-only exercise does not switch sides`() {
        val e = LiveSessionEngine(reference)
        assertFalse(e.usesMirroredSide)
    }

    @Test
    fun `raise fixture pauses while nobody is in view`() {
        val f = PoseTestData.loadFixture("raise_like.json")
        val (_, events) = PoseTestData.run(f)
        assertEquals(1, events.count { it.second is SessionEvent.TrackingLost })
        assertEquals(1, events.count { it.second == SessionEvent.TrackingResumed })
    }

    @Test
    fun `squat fixture follows the central person despite the background person`() {
        val f = PoseTestData.loadFixture("squat_like.json")
        val (engine, events) = PoseTestData.run(f)
        assertTrue(engine.state.severalPeople)
        assertEquals(f.expectedReps, engine.state.repsTotal)
        assertTrue(events.none { it.second is SessionEvent.TrackingLost })
    }

    @Test
    fun `fixtures are marked synthetic`() {
        // SC-002 needs recorded movement; these fixtures must never be mistaken for recordings.
        listOf("squat_like.json", "raise_like.json", "hold.json").forEach {
            assertTrue(it, PoseTestData.loadFixture(it).synthetic)
        }
    }
}
