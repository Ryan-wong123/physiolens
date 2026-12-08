package com.example.physiolens.progress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

/** T105: what the consistency card says (FR-051, FR-052): own habit only, supportive, no ranking. */
class ConsistencyTest {

    @Test
    fun `the server record is read and bad values count as zero`() {
        val r = ConsistencyRecord.from(
            mapOf("streak" to 4L, "bestStreak" to 9L, "weekPlanned" to 5L, "weekCompleted" to 2.0, "milestones" to listOf("streak-3", 7, "streak-7"))
        )
        assertEquals(ConsistencyRecord(4, 9, 5, 2, listOf("streak-3", "streak-7")), r)
        assertEquals(ConsistencyRecord(0, 0, 0, 0, emptyList()), ConsistencyRecord.from(mapOf("streak" to "x", "weekPlanned" to -3L)))
    }

    @Test
    fun `the latest milestone is the longest streak reached`() {
        assertEquals(14, ConsistencyRecord(1, 14, 0, 0, listOf("streak-3", "streak-14", "streak-7")).latestMilestoneDays)
        assertNull(ConsistencyRecord(1, 1, 0, 0, emptyList()).latestMilestoneDays)
        assertNull(Consistency.daysOf("other-7"))
        assertEquals(7, Consistency.daysOf("streak-7"))
    }

    @Test
    fun `milestone messages are warm and make no comparison or health claim`() {
        for (days in listOf(3, 7, 14, 30, 60, 100)) {
            val text = Consistency.milestoneMessage(days)
            assertFalse("empty for $days", text.isBlank())
            for (banned in listOf("rank", "leaderboard", "beat", "better than", "cure", "heal", "recover")) {
                assertFalse("$banned in '$text'", text.contains(banned, ignoreCase = true))
            }
        }
        assertEquals("", Consistency.milestoneMessage(2))
    }

    @Test
    fun `streak and week wording`() {
        assertEquals("No streak yet", Consistency.streakText(0))
        assertEquals("1 day in a row", Consistency.streakText(1))
        assertEquals("5 days in a row", Consistency.streakText(5))
        assertEquals("This week: 2 of 5 planned days", Consistency.weekText(5, 2))
        assertEquals("This week: 1 day of exercise", Consistency.weekText(0, 1))
        assertEquals("This week: nothing yet", Consistency.weekText(0, 0))
    }
}
