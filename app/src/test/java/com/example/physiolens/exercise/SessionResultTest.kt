package com.example.physiolens.exercise

import android.content.SharedPreferences
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T194: the exercise version of the old dance results screen: a form score, a phrase instead of a letter, a personal best. */
class SessionResultTest {

    private fun record(mode: SessionMode, reps: Int, good: Int, pain: List<PainEvent> = emptyList(), rom: Double? = null) =
        ExerciseSessionRecord.create(
            ownerUid = "u1", exerciseId = "ex", exerciseVersion = 1, startedAt = 1, durationMs = 95_000, mode = mode,
            repsTotal = reps, repsGood = good, formScore = if (reps == 0) 0.0 else good / reps.toDouble(),
            romDegrees = rom, painEvents = pain
        )

    @Test
    fun `the form score is good reps out of counted reps, only for camera sessions`() {
        assertEquals(80, SessionResult.percentOf(SessionMode.LIVE, 8, 10))
        assertEquals(67, SessionResult.percentOf(SessionMode.LIVE, 2, 3))
        assertEquals(100, SessionResult.percentOf(SessionMode.LIVE, 12, 10)) // never above 100
        assertNull(SessionResult.percentOf(SessionMode.LIVE, 0, 0))
        assertNull(SessionResult.percentOf(SessionMode.TIMER, 0, 10)) // typed-in reps are not judged
        assertNull(SessionResult.percentOf(SessionMode.MANUAL, 10, 10))
        assertNull(SessionResult.percentOf(null, 8, 10)) // a shared summary that does not say how it was done
    }

    @Test
    fun `the rating is a phrase with no letter grade`() {
        assertEquals("Great form", FormRating.label(100))
        assertEquals("Great form", FormRating.label(90))
        assertEquals("Good form", FormRating.label(89))
        assertEquals("Good form", FormRating.label(75))
        assertEquals("Getting there", FormRating.label(74))
        assertEquals("Getting there", FormRating.label(50))
        assertEquals("Keep practising", FormRating.label(49))
        assertEquals("Keep practising", FormRating.label(0))
        listOf(100, 90, 75, 50, 0).forEach { assertFalse(FormRating.label(it).matches(Regex("[SABC]"))) }
    }

    @Test
    fun `right after a session the headline and notes are the ones the old summary showed`() {
        val done = SessionResult.from(SavedSession(record(SessionMode.LIVE, 10, 8, rom = 74.6), synced = true, endedByPain = false), "Squat", false)
        assertEquals("Nice work", done.headline)
        assertEquals(80, done.formPercent)
        assertEquals("Good form", done.rating)
        assertEquals("Saved to your account", done.savedNote)
        assertEquals(74.6, done.romDegrees!!, 0.0)
        assertNull(done.whenLabel)

        val stopped = SessionResult.from(
            SavedSession(record(SessionMode.LIVE, 5, 5, listOf(PainEvent(3, 9))), synced = false, endedByPain = true), "Squat", false
        )
        assertEquals("Session stopped", stopped.headline)
        assertTrue(stopped.painNote!!.startsWith("You reported pain."))
    }

    @Test
    fun `a timer session has reps but no form score or rating`() {
        val timer = SessionResult.from(SavedSession(record(SessionMode.TIMER, 10, 0), synced = false, endedByPain = false), "Bridge", false)
        assertNull(timer.formPercent)
        assertNull(timer.rating)
        assertEquals(10, timer.repsTotal)
    }

    @Test
    fun `a past session shows when it was done and no headline`() {
        val past = SessionResult.fromRecord(record(SessionMode.LIVE, 10, 6), "Squat", "Mon 9 Dec, 14:05")
        assertEquals("Mon 9 Dec, 14:05", past.whenLabel)
        assertNull(past.headline)
        assertEquals("Getting there", past.rating)
    }

    // ---- personal best ----

    private fun prefs(): SharedPreferences {
        val store = mutableMapOf<String, Int>()
        val editor = mockk<SharedPreferences.Editor>(relaxed = true)
        every { editor.putInt(any(), any()) } answers { store[firstArg()] = secondArg(); editor }
        val prefs = mockk<SharedPreferences>()
        every { prefs.getInt(any(), any()) } answers { store[firstArg()] ?: secondArg() }
        every { prefs.edit() } returns editor
        return prefs
    }

    @Test
    fun `the first session is never a best, a better one later is`() {
        val best = PersonalBests(prefs())
        assertFalse(best.record("u1", "ex", SessionMode.LIVE, 10, 70)) // first: remembered, no banner
        assertFalse(best.record("u1", "ex", SessionMode.LIVE, 10, 70)) // equal is not better
        assertFalse(best.record("u1", "ex", SessionMode.LIVE, 10, 60))
        assertTrue(best.record("u1", "ex", SessionMode.LIVE, 10, 85))
        assertFalse(best.record("u1", "ex", SessionMode.LIVE, 10, 80)) // below the new best
    }

    @Test
    fun `bests are per patient and per exercise`() {
        val best = PersonalBests(prefs())
        best.record("u1", "ex", SessionMode.LIVE, 10, 90)
        assertFalse(best.record("u2", "ex", SessionMode.LIVE, 10, 95)) // first for this patient
        assertFalse(best.record("u1", "other", SessionMode.LIVE, 10, 95)) // first for this exercise
        assertTrue(best.record("u1", "ex", SessionMode.LIVE, 10, 95))
    }

    @Test
    fun `timer sessions, unscored sessions and very short sessions never count`() {
        val best = PersonalBests(prefs())
        best.record("u1", "ex", SessionMode.LIVE, 10, 50)
        assertFalse(best.record("u1", "ex", SessionMode.TIMER, 10, 100))
        assertFalse(best.record("u1", "ex", SessionMode.LIVE, 10, null))
        assertFalse(best.record("u1", "ex", SessionMode.LIVE, PersonalBests.MIN_REPS - 1, 100))
        assertTrue(best.record("u1", "ex", SessionMode.LIVE, PersonalBests.MIN_REPS, 100)) // still the earlier 50 to beat
    }
}
