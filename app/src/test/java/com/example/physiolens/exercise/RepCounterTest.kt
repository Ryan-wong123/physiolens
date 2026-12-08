package com.example.physiolens.exercise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** T032: rep counting (FR-021, SC-002) on angle sequences and on the pose fixtures. */
class RepCounterTest {

    private val squat = RepModel(
        primaryJoints = listOf(LandmarkName.LEFT_HIP, LandmarkName.LEFT_KNEE, LandmarkName.LEFT_ANKLE),
        startAngleDeg = 170.0, peakAngleDeg = 90.0, toleranceDeg = 12.0,
        minRepDurationMs = 1200, holdMs = 0, smoothingWindow = 1, side = BodySide.LEFT
    )

    /** Feeds a straight-line ramp of angles, one sample every [stepMs]. */
    private fun RepCounter.ramp(from: Double, to: Double, startMs: Long, durationMs: Long, stepMs: Long = 100): Pair<Long, List<RepEvent>> {
        val events = mutableListOf<RepEvent>()
        val steps = (durationMs / stepMs).toInt().coerceAtLeast(1)
        var t = startMs
        for (i in 1..steps) {
            t += stepMs
            events += onSample(t, from + (to - from) * i / steps)
        }
        return t to events
    }

    private fun RepCounter.rep(startMs: Long, downMs: Long = 800, upMs: Long = 800, peak: Double = 88.0, holdAtPeakMs: Long = 0): Pair<Long, List<RepEvent>> {
        val events = mutableListOf<RepEvent>()
        var (t, e) = ramp(170.0, peak, startMs, downMs)
        events += e
        if (holdAtPeakMs > 0) {
            val r = ramp(peak, peak, t, holdAtPeakMs); t = r.first; events += r.second
        }
        val r2 = ramp(peak, 170.0, t, upMs); t = r2.first; events += r2.second
        val r3 = ramp(170.0, 170.0, t, 300); t = r3.first; events += r3.second
        return t to events
    }

    @Test
    fun `a full repetition is counted when the user is back at the start`() {
        val c = RepCounter(squat)
        c.onSample(0, 170.0)
        assertEquals(RepPhase.AT_START, c.phase)
        val (_, events) = c.rep(0)
        val counted = events.filterIsInstance<RepEvent.Counted>()
        assertEquals(1, counted.size)
        assertEquals(1, c.count)
        assertTrue(counted.single().rep.romDeg > 75.0)
    }

    @Test
    fun `counting does not start until the start position is seen`() {
        val c = RepCounter(squat)
        // Starting half way down: going to the peak and up again is not a rep.
        var t = 0L
        listOf(120.0, 100.0, 88.0, 100.0, 130.0).forEach { c.onSample(t, it); t += 300 }
        assertEquals(RepPhase.WAITING_FOR_START, c.phase)
        assertEquals(0, c.count)
        c.onSample(t, 170.0)
        assertEquals(RepPhase.AT_START, c.phase)
    }

    @Test
    fun `ten reps give a count of ten`() {
        val c = RepCounter(squat)
        c.onSample(0, 170.0)
        var t = 0L
        repeat(10) { t = c.rep(t).first }
        assertEquals(10, c.count)
    }

    @Test
    fun `a shallow dip is not counted and is reported`() {
        val c = RepCounter(squat)
        c.onSample(0, 170.0)
        val (_, events) = c.rep(0, peak = 120.0)
        assertEquals(0, c.count)
        assertTrue(events.any { it is RepEvent.NotFarEnough })
    }

    @Test
    fun `a rushed rep under the minimum time is not counted`() {
        val c = RepCounter(squat)
        c.onSample(0, 170.0)
        val (_, events) = c.rep(0, downMs = 400, upMs = 400)
        assertEquals(0, c.count)
        assertTrue(events.any { it is RepEvent.TooFast })
    }

    @Test
    fun `overshooting the peak still counts`() {
        val c = RepCounter(squat)
        c.onSample(0, 170.0)
        c.rep(0, peak = 60.0)
        assertEquals(1, c.count)
    }

    @Test
    fun `works when the peak angle is above the start angle`() {
        val raise = squat.copy(startAngleDeg = 15.0, peakAngleDeg = 90.0, minRepDurationMs = 1000)
        val c = RepCounter(raise)
        var t = 0L
        c.onSample(t, 15.0)
        repeat(3) {
            t = c.ramp(15.0, 92.0, t, 800).first
            t = c.ramp(92.0, 15.0, t, 800).first
            t = c.ramp(15.0, 15.0, t, 300).first
        }
        assertEquals(3, c.count)
    }

    @Test
    fun `hold must last the required time`() {
        val hold = squat.copy(holdMs = 2000, minRepDurationMs = 0)
        val c = RepCounter(hold)
        c.onSample(0, 170.0)
        val (t1, short) = c.rep(0, holdAtPeakMs = 1000)
        assertEquals(0, c.count)
        assertTrue(short.any { it is RepEvent.HoldTooShort })
        val (_, long) = c.rep(t1, holdAtPeakMs = 2500)
        assertEquals(1, c.count)
        assertTrue(long.any { it is RepEvent.HoldComplete })
    }

    @Test
    fun `missing samples are skipped and a long gap clears the smoothing`() {
        val c = RepCounter(squat.copy(smoothingWindow = 5))
        c.onSample(0, 170.0)
        assertTrue(c.onSample(100, null).isEmpty())
        assertEquals(170.0, c.smoothedAngleDeg!!, 0.0)
        c.onSample(5_000, 100.0)
        // Window was cleared by the gap, so the smoothed angle is the new sample alone.
        assertEquals(100.0, c.smoothedAngleDeg!!, 0.0)
    }

    @Test
    fun `smoothing keeps a single-sample spike from becoming a rep`() {
        val c = RepCounter(squat.copy(smoothingWindow = 5))
        var t = 0L
        val events = mutableListOf<RepEvent>()
        repeat(5) { events += c.onSample(t, 170.0); t += 100 }
        // One wild sample 75 degrees toward the peak: smoothed it moves only 15 degrees.
        events += c.onSample(t, 95.0)
        assertTrue(c.smoothedAngleDeg!! > 150.0)
        repeat(6) { t += 100; events += c.onSample(t, 170.0) }
        assertEquals(0, c.count)
        assertTrue(events.none { it is RepEvent.Counted })
        assertEquals(RepPhase.AT_START, c.phase)
    }

    @Test
    fun `aborting forgets the half done rep but keeps the count`() {
        val c = RepCounter(squat)
        c.onSample(0, 170.0)
        c.rep(0)
        c.ramp(170.0, 95.0, 5_000, 800)
        assertEquals(RepPhase.AT_PEAK, c.phase)
        c.abortCurrentRep()
        assertEquals(RepPhase.WAITING_FOR_START, c.phase)
        c.ramp(95.0, 170.0, 6_000, 800)
        assertEquals(1, c.count)
    }

    @Test
    fun `the count updates on the sample that reaches the start`() {
        // FR-021: the counter must update within 1 s of rep completion. With samples every
        // 100 ms and a 3-sample window the lag is about 200 ms.
        val c = RepCounter(squat.copy(smoothingWindow = 3))
        var t = 0L
        repeat(3) { c.onSample(t, 170.0); t += 100 }
        t = c.ramp(170.0, 88.0, t, 800).first
        // Come back up sample by sample and note when the raw angle is back in the start zone.
        var rawAtStart = -1L
        var countedAt = -1L
        for (i in 1..20) {
            t += 100
            val raw = minOf(170.0, 88.0 + i * 8.2)
            if (rawAtStart < 0 && raw >= 170.0 - squat.toleranceDeg) rawAtStart = t
            if (c.onSample(t, raw).any { it is RepEvent.Counted }) countedAt = t
        }
        assertTrue("rep was not counted", countedAt > 0)
        assertTrue("counted ${countedAt - rawAtStart} ms after reaching the start", countedAt - rawAtStart <= 1_000)
    }

    // ---- fixtures (T031) ----

    private fun assertWithinTenPercent(expected: Int, actual: Int, name: String) {
        val allowed = maxOf(1.0, expected * 0.10)
        assertTrue("$name: counted $actual, expected $expected (±10%)", abs(actual - expected) <= allowed)
    }

    @Test
    fun `squat-like fixture is counted within ten percent`() {
        val f = PoseTestData.loadFixture("squat_like.json")
        val (engine, _) = PoseTestData.run(f)
        assertWithinTenPercent(f.expectedReps, engine.state.repsTotal, f.name)
        assertEquals("exact count on the synthetic squat", f.expectedReps, engine.state.repsTotal)
    }

    @Test
    fun `raise-like fixture is counted within ten percent`() {
        val f = PoseTestData.loadFixture("raise_like.json")
        val (engine, _) = PoseTestData.run(f)
        assertWithinTenPercent(f.expectedReps, engine.state.repsTotal, f.name)
        assertEquals(f.expectedReps, engine.state.repsTotal)
    }

    @Test
    fun `hold fixture counts only holds that lasted long enough`() {
        val f = PoseTestData.loadFixture("hold.json")
        val (engine, events) = PoseTestData.run(f)
        assertEquals(f.expectedReps, engine.state.repsTotal)
        assertEquals(1, events.count { it.second is SessionEvent.HoldTooShort })
    }
}
