package com.example.physiolens.exercise

import com.example.physiolens.exercise.LandmarkName.LEFT_ANKLE
import com.example.physiolens.exercise.LandmarkName.LEFT_HIP
import com.example.physiolens.exercise.LandmarkName.LEFT_KNEE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** T197: a camera session records its reps over time as it runs (active time: pauses left out). */
class LiveSessionTimelineTest {

    private val reference = (ExerciseReferenceParser.parse(PoseTestData.SQUAT_REFERENCE_JSON) as ReferenceParseResult.Success)
        .reference.copy(formRules = emptyList(), stopRules = emptyList())

    private fun knee(angle: Double) = listOf(PoseTestData.angleFrame(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, angle))

    private class Clock(var t: Long = 0L)

    private fun LiveSessionEngine.feed(clock: Clock, people: List<List<Float>>, ms: Long) {
        val end = clock.t + ms
        while (clock.t < end) { clock.t += 100; onFrame(clock.t, people) }
    }

    private fun LiveSessionEngine.rep(clock: Clock) {
        for (i in 1..10) { clock.t += 100; onFrame(clock.t, knee(170.0 - i * 8.2)) }
        for (i in 1..10) { clock.t += 100; onFrame(clock.t, knee(88.0 + i * 8.2)) }
        feed(clock, knee(170.0), 600)
    }

    @Test
    fun `four counted reps become two segments of two, in active time`() {
        val e = LiveSessionEngine(reference)
        val c = Clock()
        e.feed(c, knee(170.0), 1_200)
        repeat(4) { e.rep(c) }
        val timeline = e.finish(c.t).timeline
        assertEquals(4, e.state.repsTotal)
        assertEquals(2, timeline.segments.size)
        assertEquals(listOf(2, 2), timeline.segments.map { it.reps })
        assertEquals(listOf(2, 2), timeline.segments.map { it.goodReps }) // no form rules: every rep is good
        assertTrue(timeline.segments.all { it.label == SegmentLabel.GOOD })
        assertEquals(0L, timeline.segments.first().startMs)
        assertTrue(timeline.spanMs in 1..c.t)
    }

    @Test
    fun `no reps give an empty timeline`() {
        val e = LiveSessionEngine(reference)
        val c = Clock()
        e.feed(c, knee(170.0), 1_200)
        assertTrue(e.finish(c.t).timeline.isEmpty)
    }

    @Test
    fun `a pause does not stretch the timeline`() {
        val e = LiveSessionEngine(reference)
        val c = Clock()
        e.feed(c, knee(170.0), 1_200)
        e.rep(c)
        e.pause(c.t)
        c.t += 60_000
        e.resume(c.t)
        e.feed(c, knee(170.0), 1_200)
        e.rep(c)
        val timeline = e.finish(c.t).timeline
        assertEquals(2, e.state.repsTotal)
        assertTrue("the minute spent paused must not be on the timeline: ${timeline.spanMs}", timeline.spanMs < 30_000)
    }
}
