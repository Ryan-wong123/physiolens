package com.example.physiolens.progress

import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.PainEvent
import com.example.physiolens.exercise.SessionMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T091: trend figures and the pain-upward rule (FR-041, FR-043; spec Assumptions: 2 points over 3 sessions). */
class TrendsTest {

    private val day = 24L * 60 * 60 * 1000
    private val now = 100 * day + 12 * 60 * 60 * 1000 // midday UTC on day 100

    private fun session(
        id: String, daysAgo: Int, reps: Int = 10, good: Int = 8, pain: List<Int> = emptyList(), hourOfDay: Int = 9
    ) = ExerciseSessionRecord.create(
        ownerUid = "u1", exerciseId = "ex", exerciseVersion = 1,
        startedAt = (100 - daysAgo) * day + hourOfDay * 60 * 60 * 1000L, durationMs = 60_000,
        mode = SessionMode.LIVE, repsTotal = reps, repsGood = good, formScore = 0.8, romDegrees = null,
        painEvents = pain.mapIndexed { i, l -> PainEvent(i + 1, l) }, sessionId = id, tzOffsetMinutes = 0
    )

    private fun log(daysAgo: Int, level: Int, sessionId: String? = null) = PainLogRecord.create(
        ownerUid = "u1", level = level, note = null, createdAt = (100 - daysAgo) * day + 18 * 60 * 60 * 1000L, sessionId = sessionId
    )

    // ── The pain-upward rule ──────────────────────────────────────────────────

    @Test
    fun `pain rising by exactly 2 over three sessions triggers the suggestion`() {
        val sessions = listOf(session("a", 3, pain = listOf(2)), session("b", 2, pain = listOf(3)), session("c", 1, pain = listOf(4)))
        assertTrue(Trends.painRising(sessions, emptyList()))
    }

    @Test
    fun `a rise of less than 2 does not`() {
        val sessions = listOf(session("a", 3, pain = listOf(2)), session("b", 2, pain = listOf(3)), session("c", 1, pain = listOf(3)))
        assertFalse(Trends.painRising(sessions, emptyList()))
    }

    @Test
    fun `fewer than three sessions with a pain figure never triggers it`() {
        val sessions = listOf(session("a", 3, pain = listOf(1)), session("b", 2, pain = listOf(9)))
        assertFalse(Trends.painRising(sessions, emptyList()))
    }

    @Test
    fun `pain that fell or stayed the same does not trigger it`() {
        val sessions = listOf(session("a", 3, pain = listOf(6)), session("b", 2, pain = listOf(4)), session("c", 1, pain = listOf(2)))
        assertFalse(Trends.painRising(sessions, emptyList()))
    }

    @Test
    fun `a session's figure is the average of its pain reports and the logs entered for it`() {
        // a: (2 + 4) / 2 = 3 ; b: 3 ; c: log 5 and event 7 -> 6. Rise of 3.
        val sessions = listOf(session("a", 3, pain = listOf(2, 4)), session("b", 2, pain = listOf(3)), session("c", 1, pain = listOf(7)))
        assertTrue(Trends.painRising(sessions, listOf(log(1, 5, sessionId = "c"))))
        // Without the log, c is 7 which is also a rise: check the average really uses the log by lowering it.
        assertFalse(Trends.painRising(sessions, listOf(log(1, 0, sessionId = "c"), log(1, 0, sessionId = "c"))))
    }

    @Test
    fun `sessions with no pain information are skipped, not counted as no pain`() {
        val sessions = listOf(
            session("a", 5, pain = listOf(1)), session("quiet1", 4), session("b", 3, pain = listOf(2)),
            session("quiet2", 2), session("c", 1, pain = listOf(3))
        )
        assertTrue(Trends.painRising(sessions, emptyList()))
    }

    @Test
    fun `only the latest three sessions count so the suggestion clears once pain settles`() {
        val sessions = listOf(
            session("a", 6, pain = listOf(1)), session("b", 5, pain = listOf(3)), session("c", 4, pain = listOf(5)),
            session("d", 3, pain = listOf(5)), session("e", 2, pain = listOf(4)), session("f", 1, pain = listOf(4))
        )
        assertFalse(Trends.painRising(sessions, emptyList()))
    }

    @Test
    fun `the order of the input list does not matter`() {
        val sessions = listOf(session("c", 1, pain = listOf(4)), session("a", 3, pain = listOf(2)), session("b", 2, pain = listOf(3)))
        assertTrue(Trends.painRising(sessions, emptyList()))
    }

    // ── Pain series ───────────────────────────────────────────────────────────

    @Test
    fun `pain is averaged per day from logs and in-session reports`() {
        val sessions = listOf(session("a", 1, pain = listOf(2)))
        val logs = listOf(log(1, 4), log(0, 6))
        val series = Trends.painSeries(sessions, logs, TrendPeriod.WEEK, now, tzOffsetMinutes = 0)
        assertEquals(listOf(99L to 3.0, 100L to 6.0), series.map { it.day to it.value })
    }

    @Test
    fun `a day with no pain report has no point`() {
        val series = Trends.painSeries(emptyList(), listOf(log(5, 3), log(0, 3)), TrendPeriod.WEEK, now, tzOffsetMinutes = 0)
        assertEquals(listOf(95L, 100L), series.map { it.day })
    }

    @Test
    fun `week month and all time choose different spans`() {
        val logs = listOf(log(2, 3), log(20, 5), log(60, 7))
        fun days(p: TrendPeriod) = Trends.painSeries(emptyList(), logs, p, now, 0).map { it.day }
        assertEquals(listOf(98L), days(TrendPeriod.WEEK))
        assertEquals(listOf(80L, 98L), days(TrendPeriod.MONTH))
        assertEquals(listOf(40L, 80L, 98L), days(TrendPeriod.ALL))
    }

    @Test
    fun `the oldest day of a period is included and the day before is not`() {
        val logs = listOf(log(6, 3), log(7, 9)) // a 7-day week is today and the 6 days before
        assertEquals(listOf(94L), Trends.painSeries(emptyList(), logs, TrendPeriod.WEEK, now, 0).map { it.day })
    }

    @Test
    fun `empty input gives empty trends`() {
        assertTrue(Trends.painSeries(emptyList(), emptyList(), TrendPeriod.ALL, now, 0).isEmpty())
        assertTrue(Trends.formSeries(emptyList(), TrendPeriod.ALL, now, 0).isEmpty())
        assertEquals(AdherenceTrend(0, 0), Trends.adherence(emptyList(), TrendPeriod.ALL, now, 0))
        assertEquals(AdherenceTrend(0, 7), Trends.adherence(emptyList(), TrendPeriod.WEEK, now, 0))
    }

    // ── Form quality and adherence ────────────────────────────────────────────

    @Test
    fun `form quality is good reps over all reps for each day`() {
        val sessions = listOf(session("a", 1, reps = 10, good = 5), session("b", 1, reps = 10, good = 10), session("c", 0, reps = 4, good = 1))
        val series = Trends.formSeries(sessions, TrendPeriod.WEEK, now, 0)
        assertEquals(listOf(99L to 0.75, 100L to 0.25), series.map { it.day to it.value })
    }

    @Test
    fun `sessions that counted no reps are left out of form quality`() {
        val sessions = listOf(session("timer", 0, reps = 0, good = 0), session("a", 1, reps = 10, good = 9))
        assertEquals(listOf(99L), Trends.formSeries(sessions, TrendPeriod.WEEK, now, 0).map { it.day })
    }

    @Test
    fun `typed-in reps from a timer or logged session are not form quality`() {
        fun other(id: String, mode: SessionMode) = ExerciseSessionRecord.create(
            ownerUid = "u1", exerciseId = "ex", exerciseVersion = 1, startedAt = 99 * day + 9 * 3_600_000L, durationMs = 60_000,
            mode = mode, repsTotal = 4, repsGood = 0, formScore = 0.0, romDegrees = null, painEvents = emptyList(), sessionId = id, tzOffsetMinutes = 0
        )
        val sessions = listOf(other("t", SessionMode.TIMER), other("m", SessionMode.MANUAL), session("live", 1, reps = 10, good = 9))
        val series = Trends.formSeries(sessions, TrendPeriod.WEEK, now, 0)
        assertEquals(listOf(99L to 0.9), series.map { it.day to it.value })
    }

    @Test
    fun `adherence counts days with a session, not sessions`() {
        val sessions = listOf(session("a", 0, hourOfDay = 8), session("b", 0, hourOfDay = 17), session("c", 2), session("d", 40))
        assertEquals(AdherenceTrend(2, 7), Trends.adherence(sessions, TrendPeriod.WEEK, now, 0))
        assertEquals(AdherenceTrend(2, 30), Trends.adherence(sessions, TrendPeriod.MONTH, now, 0))
        assertEquals(AdherenceTrend(3, 41), Trends.adherence(sessions, TrendPeriod.ALL, now, 0))
    }

    @Test
    fun `a session near midnight lands on the day of the zone it was done in`() {
        // 23:30 UTC on day 99 is 07:30 on day 100 in a +8 zone.
        val late = ExerciseSessionRecord.create(
            ownerUid = "u1", exerciseId = "ex", exerciseVersion = 1, startedAt = 99 * day + (23 * 60 + 30) * 60_000L,
            durationMs = 60_000, mode = SessionMode.TIMER, repsTotal = 0, repsGood = 0, formScore = 0.0, romDegrees = null, painEvents = emptyList(),
            sessionId = "late", tzOffsetMinutes = 480
        )
        assertEquals(100L, Trends.epochDay(late.startedAt, late.tzOffsetMinutes))
        assertEquals(99L, Trends.epochDay(late.startedAt, 0))
        assertEquals(1, Trends.adherence(listOf(late), TrendPeriod.WEEK, now, 480).activeDays)
    }

    // ── Pain log records ──────────────────────────────────────────────────────

    @Test
    fun `a pain log is clamped to 0 to 10 and a blank note is dropped`() {
        assertEquals(10, PainLogRecord.create("u", 15, null, 1L).level)
        assertEquals(0, PainLogRecord.create("u", -3, null, 1L).level)
        assertEquals(null, PainLogRecord.create("u", 4, "   ", 1L).note)
        assertEquals("sore", PainLogRecord.create("u", 4, "  sore ", 1L).note)
    }

    @Test
    fun `a long note is cut to 500 characters`() {
        assertEquals(500, PainLogRecord.create("u", 4, "x".repeat(900), 1L).note!!.length)
    }

    @Test
    fun `the cloud document holds only the fields the rules allow`() {
        val full = PainLogMapper.toFirestore(PainLogMapper.toEntity(PainLogRecord.create("u", 4, "sore", 5L, sessionId = "s1")))
        assertEquals(setOf("level", "note", "sessionId", "createdAt"), full.keys)
        val bare = PainLogMapper.toFirestore(PainLogMapper.toEntity(PainLogRecord.create("u", 4, null, 5L)))
        assertEquals(setOf("level", "createdAt"), bare.keys)
    }
}
