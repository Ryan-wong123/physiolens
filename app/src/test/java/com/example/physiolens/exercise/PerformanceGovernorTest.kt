package com.example.physiolens.exercise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T045: lowering the inference rate on slow phones instead of freezing. */
class PerformanceGovernorTest {

    private fun PerformanceGovernor.run(fromMs: Long, toMs: Long, latency: Long, stepMs: Long = 100): List<GovernorNotice> {
        val notices = mutableListOf<GovernorNotice>()
        var t = fromMs
        while (t < toMs) {
            if (shouldProcess(t)) onDetection(t, latency)?.let { notices += it }
            t += stepMs
        }
        return notices
    }

    @Test
    fun `the measured mid-range phone stays at full rate`() {
        val g = PerformanceGovernor(gpuAvailable = true)
        assertTrue(g.run(0, 30_000, latency = 80).isEmpty())
        assertEquals(InferenceLevel.FULL, g.level)
    }

    @Test
    fun `no gpu starts one level down`() {
        assertEquals(InferenceLevel.REDUCED, PerformanceGovernor(gpuAvailable = false).level)
    }

    @Test
    fun `slow detection steps down once and says so once`() {
        val g = PerformanceGovernor(gpuAvailable = true)
        val notices = g.run(0, 20_000, latency = 300)
        assertEquals(InferenceLevel.LOW, g.level)
        assertEquals(listOf(GovernorNotice.Slowed), notices)
    }

    @Test
    fun `hopeless phones get a timer-mode suggestion once`() {
        val g = PerformanceGovernor(gpuAvailable = false)
        val notices = g.run(0, 30_000, latency = 900)
        assertTrue(notices.contains(GovernorNotice.SuggestTimerMode))
        assertEquals(1, notices.count { it == GovernorNotice.SuggestTimerMode })
    }

    @Test
    fun `recovery steps back up and announces it`() {
        val g = PerformanceGovernor(gpuAvailable = true)
        g.run(0, 20_000, latency = 300)
        val notices = g.run(20_000, 60_000, latency = 50)
        assertEquals(InferenceLevel.FULL, g.level)
        assertEquals(listOf(GovernorNotice.Restored), notices)
    }

    @Test
    fun `frames are skipped at lower levels`() {
        val g = PerformanceGovernor(gpuAvailable = false)
        assertTrue(g.shouldProcess(0))
        assertFalse(g.shouldProcess(100))
        assertTrue(g.shouldProcess(150))
    }

    @Test
    fun `brief spikes do not change the level`() {
        val g = PerformanceGovernor(gpuAvailable = true)
        g.run(0, 5_000, latency = 80)
        assertNull(g.onDetection(5_000, 600))
        g.run(5_100, 10_000, latency = 80)
        assertEquals(InferenceLevel.FULL, g.level)
    }

    @Test
    fun `notice texts fit the 60 character limit`() {
        assertTrue(PerformanceGovernor.MSG_SLOWED.length <= 60)
        assertTrue(PerformanceGovernor.MSG_TIMER.length <= 60)
    }
}
