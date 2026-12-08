package com.example.physiolens.progress

import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.SessionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T091: trend computation and the pain-upward rule (FR-041, FR-043). */
class TrendsTest {

    private val dayMs = 24L * 3600_000

    private fun session(startedAt: Long, repsTotal: Int = 10, repsGood: Int = 8, durationMs: Long = 60_000) =
        ExerciseSessionRecord.create(
            ownerUid = "u1", exerciseId = "ex-1", exerciseVersion = 1, startedAt = startedAt,
            durationMs = durationMs, mode = SessionMode.LIVE, repsTotal = repsTotal, repsGood = repsGood,
            formScore = 0.8, romDegrees = null, painEvents = emptyList()
        )

    private fun painLog(createdAt: Long, level: Int) =
        PainLogRecord.create(ownerUid = "u1", level = level, note = null, sessionId = null, createdAt = createdAt)

    @Test
    fun `session count and good-form rate are scoped to the period`() {
        val now = 100 * dayMs
        val sessions = listOf(
            session(now - 2 * dayMs, repsTotal = 10, repsGood = 10), // in week
            session(now - 20 * dayMs, repsTotal = 10, repsGood = 0),  // in month, not week
            session(now - 60 * dayMs, repsTotal = 10, repsGood = 5)   // only in all-time
        )
        val week = computeTrends(sessions, emptyList(), TrendPeriod.WEEK, now)
        assertEquals(1, week.sessionCount)
        assertEquals(1.0, week.goodFormRate!!, 0.0001)

        val month = computeTrends(sessions, emptyList(), TrendPeriod.MONTH, now)
        assertEquals(2, month.sessionCount)
        assertEquals(0.5, month.goodFormRate!!, 0.0001)

        val all = computeTrends(sessions, emptyList(), TrendPeriod.ALL_TIME, now)
        assertEquals(3, all.sessionCount)
    }

    @Test
    fun `good-form rate is null with no reps in the period`() {
        val now = 100 * dayMs
        val trends = computeTrends(emptyList(), emptyList(), TrendPeriod.WEEK, now)
        assertEquals(0, trends.sessionCount)
        assertNull(trends.goodFormRate)
        assertEquals(0L, trends.totalPracticeMs)
    }

    @Test
    fun `sessions with zero reps do not count toward the good-form rate`() {
        val now = 100 * dayMs
        val sessions = listOf(session(now - dayMs, repsTotal = 0, repsGood = 0))
        val trends = computeTrends(sessions, emptyList(), TrendPeriod.WEEK, now)
        assertEquals(1, trends.sessionCount)
        assertNull(trends.goodFormRate)
    }

    @Test
    fun `pain trend groups logs by day and averages same-day levels`() {
        val now = 100 * dayMs
        val logs = listOf(
            painLog(now - 2 * dayMs, 4),
            painLog(now - 2 * dayMs + 3600_000, 6), // same day as the one above
            painLog(now - dayMs, 2)
        )
        val trends = computeTrends(emptyList(), logs, TrendPeriod.WEEK, now)
        assertEquals(2, trends.painTrend.size)
        assertEquals(5.0, trends.painTrend[0].averageLevel, 0.0001) // (4+6)/2
        assertEquals(2.0, trends.painTrend[1].averageLevel, 0.0001)
        assertTrue(trends.painTrend[0].epochDay < trends.painTrend[1].epochDay) // oldest first
    }

    @Test
    fun `pain upward rule needs at least 6 logs`() {
        val now = 100 * dayMs
        val fiveLogs = (0..4).map { painLog(now - it * dayMs, level = 8) }
        assertFalse(painUpwardRule(fiveLogs))
    }

    @Test
    fun `pain upward rule fires on a rise of 2 or more`() {
        val now = 100 * dayMs
        // Oldest -> newest: three logs around level 2, then three around level 5 (rise of 3).
        val logs = listOf(
            painLog(now - 6 * dayMs, 2), painLog(now - 5 * dayMs, 2), painLog(now - 4 * dayMs, 2),
            painLog(now - 3 * dayMs, 5), painLog(now - 2 * dayMs, 5), painLog(now - dayMs, 5)
        )
        assertTrue(painUpwardRule(logs))
    }

    @Test
    fun `pain upward rule does not fire for a small or downward change`() {
        val now = 100 * dayMs
        val steady = listOf(
            painLog(now - 6 * dayMs, 3), painLog(now - 5 * dayMs, 3), painLog(now - 4 * dayMs, 3),
            painLog(now - 3 * dayMs, 4), painLog(now - 2 * dayMs, 4), painLog(now - dayMs, 4)
        )
        assertFalse("a rise of only 1 should not trigger", painUpwardRule(steady))

        val improving = listOf(
            painLog(now - 6 * dayMs, 7), painLog(now - 5 * dayMs, 7), painLog(now - 4 * dayMs, 7),
            painLog(now - 3 * dayMs, 2), painLog(now - 2 * dayMs, 2), painLog(now - dayMs, 2)
        )
        assertFalse(painUpwardRule(improving))
    }

    @Test
    fun `pain upward rule uses the most recent 6 logs when more exist`() {
        val now = 100 * dayMs
        // Old spike far in the past should not matter; only the latest 6 logs count.
        val logs = listOf(
            painLog(now - 20 * dayMs, 10), painLog(now - 19 * dayMs, 10),
            painLog(now - 6 * dayMs, 3), painLog(now - 5 * dayMs, 3), painLog(now - 4 * dayMs, 3),
            painLog(now - 3 * dayMs, 3), painLog(now - 2 * dayMs, 3), painLog(now - dayMs, 3)
        )
        assertFalse(painUpwardRule(logs))
    }

    @Test
    fun `computeTrends wires the pain rule through unaffected by the period window`() {
        val now = 100 * dayMs
        val logs = listOf(
            painLog(now - 6 * dayMs, 2), painLog(now - 5 * dayMs, 2), painLog(now - 4 * dayMs, 2),
            painLog(now - 3 * dayMs, 5), painLog(now - 2 * dayMs, 5), painLog(now - dayMs, 5)
        )
        // WEEK period excludes the oldest 3 logs from painTrend, but the rule still sees all of them.
        val trends = computeTrends(emptyList(), logs, TrendPeriod.WEEK, now)
        assertTrue(trends.suggestClinicianContact)
    }
}
