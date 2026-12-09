package com.example.physiolens.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The points record and the level and badge wording on the profile (tasks.md T166). */
class RewardsTest {

    @Test
    fun record_readsNumbersAndTreatsMissingOrWrongTypesAsZero() {
        val r = RewardsRecord.from(
            mapOf("totalPoints" to 250L, "sessionCount" to 4, "totalActiveDays" to "x", "weekDaysMask" to 0b1010101, "badges" to listOf("FIRST_SESSION", 7))
        )
        assertEquals(250, r.totalPoints)
        assertEquals(4, r.sessionCount)
        assertEquals(0, r.totalActiveDays)
        assertEquals(4, r.weekDays)
        assertEquals(listOf("FIRST_SESSION"), r.badges)
    }

    @Test
    fun record_aNegativeNumberCountsAsZero() {
        assertEquals(0, RewardsRecord.from(mapOf("totalPoints" to -5)).totalPoints)
    }

    @Test
    fun weekDays_countsOnlyTheSevenDaysOfAWeek() {
        assertEquals(7, RewardsRecord(0, 0, 0, 0xFF, emptyList()).weekDays)
    }

    @Test
    fun levels_followThePointsAndEndAtTheTop() {
        assertEquals("Beginner", levelForPoints(0).title)
        assertEquals("Beginner", levelForPoints(199).title)
        assertEquals("Mover", levelForPoints(200).title)
        assertEquals("Exerciser", levelForPoints(500).title)
        assertEquals("Athlete", levelForPoints(1000).title)
        assertEquals("Champion", levelForPoints(99_999).title)
        assertEquals("Mover", nextLevelForPoints(0)?.title)
        assertNull(nextLevelForPoints(2000))
    }

    @Test
    fun wording_hasNoDanceTerms() {
        val words = ACHIEVEMENT_LEVELS.map { it.title } + ALL_BADGES.flatMap { listOf(it.name, it.description) }
        listOf("danc", "choreograph", "groove", "pose").forEach { term ->
            assertTrue("$term found", words.none { it.contains(term, ignoreCase = true) })
        }
    }

    @Test
    fun badges_matchTheIdsTheServerAwards() {
        assertEquals(
            listOf("FIRST_SESSION", "GOOD_FORM", "CLEAN_REPS", "HIGH_SCORER", "DEDICATED", "ELITE", "STREAK_STARTER", "WEEK_WARRIOR"),
            ALL_BADGES.map { it.id }
        )
    }
}
