package com.example.physiolens.exercise

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T044 timer-only and manual-log sessions, and T048 summary content. */
class TimerSessionTest {

    private val exercise = Exercise(id = "ex-9", authorUid = "t", title = "Ankle circles", version = 4)

    @Test
    fun `active time excludes pauses`() {
        val s = TimerSession()
        s.start(1_000)
        s.pause(31_000)
        assertEquals(30_000, s.elapsedMs(100_000))
        s.start(200_000)
        assertEquals(40_000, s.elapsedMs(210_000))
        assertTrue(s.running)
    }

    @Test
    fun `reps never go below zero or above the limit`() {
        val s = TimerSession()
        s.removeRep()
        assertEquals(0, s.reps)
        repeat(600) { s.addRep() }
        assertEquals(500, s.reps)
    }

    @Test
    fun `timer record claims no form quality`() {
        val s = TimerSession()
        s.start(0)
        repeat(12) { s.addRep() }
        s.recordPain(4)
        val r = s.toRecord("u1", exercise, wallStartMs = 5_000, tMs = 90_000)
        assertEquals(SessionMode.TIMER, r.mode)
        assertEquals(12, r.repsTotal)
        assertEquals(0, r.repsGood)
        assertEquals(0.0, r.formScore, 0.0)
        assertNull(r.romDegrees)
        assertEquals(90_000L, r.durationMs)
        assertEquals(4, r.exerciseVersion)
        assertEquals(listOf(PainEvent(12, 4)), r.painEvents)
        assertFalse(s.running)
    }

    @Test
    fun `manual log uses the typed reps and minutes`() {
        val r = TimerSession.manualRecord("u1", exercise, reps = 15, minutes = 10, doneAtMs = 1_000_000_000L, painLevel = 2)
        assertEquals(SessionMode.MANUAL, r.mode)
        assertEquals(15, r.repsTotal)
        assertEquals(600_000L, r.durationMs)
        assertEquals(1_000_000_000L - 600_000L, r.startedAt)
        assertEquals(listOf(PainEvent(15, 2)), r.painEvents)
    }

    @Test
    fun `time format`() {
        assertEquals("0:00", TimerSession.format(0))
        assertEquals("1:05", TimerSession.format(65_400))
        assertEquals("61:00", TimerSession.format(3_660_000))
    }

    // ---- summary (T048) ----

    private fun live(reps: Int, good: Int, rom: Double?, pain: List<PainEvent> = emptyList()) = ExerciseSessionRecord.create(
        ownerUid = "u1", exerciseId = "ex", exerciseVersion = 1, startedAt = 1, durationMs = 125_000,
        mode = SessionMode.LIVE, repsTotal = reps, repsGood = good, formScore = if (reps == 0) 0.0 else good / reps.toDouble(),
        romDegrees = rom, painEvents = pain
    )

    @Test
    fun `live summary shows reps, good form, time and range`() {
        val rows = SummaryRows.from(SavedSession(live(10, 8, 74.6), synced = false, endedByPain = false))
        assertEquals(
            listOf("Reps" to "10", "Good form" to "8 of 10", "Time" to "2:05", "Range of motion" to "75°"),
            rows.rows
        )
        assertEquals("Nice work", rows.headline)
        assertTrue(rows.savedNote.contains("this phone"))
        assertNull(rows.painNote)
    }

    @Test
    fun `synced summary says so`() {
        assertEquals("Saved to your account", SummaryRows.from(SavedSession(live(3, 3, null), true, false)).savedNote)
    }

    @Test
    fun `timer summary does not show good form or range`() {
        val s = TimerSession().apply { start(0); addRep() }
        val rows = SummaryRows.from(SavedSession(s.toRecord("u", exercise, 0, 60_000), false, false))
        assertTrue(rows.rows.none { it.first == "Good form" || it.first == "Range of motion" })
        assertTrue(rows.rows.contains("Mode" to "Timer"))
    }

    @Test
    fun `pain in the session gives advice without diagnosing`() {
        val mild = SummaryRows.from(SavedSession(live(5, 5, null, listOf(PainEvent(3, 4))), false, false))
        assertTrue(mild.painNote!!.contains("level 4"))
        val severe = SummaryRows.from(SavedSession(live(5, 5, null, listOf(PainEvent(3, 9))), false, endedByPain = true))
        assertEquals("Session stopped", severe.headline)
        assertTrue(severe.painNote!!.contains("healthcare professional"))
    }
}
