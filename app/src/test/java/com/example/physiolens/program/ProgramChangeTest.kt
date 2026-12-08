package com.example.physiolens.program

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** T075 (FR-034): the "what changed" lines shown before a session when a program's targets change. */
class ProgramChangeTest {

    private val titles = mapOf("squat" to "Knee bend", "bridge" to "Hip bridge", "raise" to "Heel raise")
    private fun title(id: String) = titles[id] ?: "Exercise unavailable"

    private fun weeks(vararg items: ProgramItem, rest: List<Int> = emptyList()) =
        listOf(ProgramWeek(days = listOf(ProgramDay(items.toList())), restDays = rest))

    private val squat = ProgramItem("squat", 1, sets = 3, reps = 10)
    private val bridge = ProgramItem("bridge", 1, sets = 2, reps = 8, holdSeconds = 5)

    @Test
    fun identicalSchedulesHaveNothingToReport() {
        assertFalse(ProgramChange.targetsChanged(weeks(squat, bridge), weeks(squat, bridge)))
        assertTrue(ProgramChange.describe(weeks(squat, bridge), weeks(squat, bridge), ::title).isEmpty())
    }

    @Test
    fun changedSetsAndRepsShowTheOldAndNewTarget() {
        val lines = ProgramChange.describe(weeks(squat), weeks(squat.copy(sets = 4, reps = 12)), ::title)
        assertEquals(listOf("Week 1, day 1: Knee bend 3 × 10 → 4 × 12"), lines)
    }

    @Test
    fun aChangedHoldIsShownInSeconds() {
        val lines = ProgramChange.describe(weeks(bridge), weeks(bridge.copy(holdSeconds = 10)), ::title)
        assertEquals(listOf("Week 1, day 1: Hip bridge 2 × 8, hold 5 s → 2 × 8, hold 10 s"), lines)
    }

    @Test
    fun anAddedAndARemovedExerciseAreNamed() {
        val lines = ProgramChange.describe(weeks(squat), weeks(squat, bridge), ::title)
        assertEquals(listOf("Week 1, day 1: Hip bridge added (2 × 8, hold 5 s)"), lines)
        val removed = ProgramChange.describe(weeks(squat, bridge), weeks(squat), ::title)
        assertEquals(listOf("Week 1, day 1: Hip bridge removed"), removed)
    }

    @Test
    fun anExerciseVersionBumpAloneIsNotATargetChange() {
        // The exercise change note covers new exercise versions (T066); the targets are the same.
        assertFalse(ProgramChange.targetsChanged(weeks(squat), weeks(squat.copy(exerciseVersion = 2))))
    }

    @Test
    fun aRestDayChangeIsReported() {
        val lines = ProgramChange.describe(weeks(squat, rest = listOf(6)), weeks(squat, rest = listOf(5, 6)), ::title)
        assertEquals(listOf("Week 1: rest days changed"), lines)
        assertTrue(ProgramChange.targetsChanged(weeks(squat, rest = listOf(6)), weeks(squat, rest = listOf(5, 6))))
    }

    @Test
    fun addedAndRemovedWeeksAreReported() {
        val one = weeks(squat)
        val two = one + one
        assertEquals(listOf("Week 2 added"), ProgramChange.describe(one, two, ::title))
        assertEquals(listOf("Week 2 removed"), ProgramChange.describe(two, one, ::title))
    }

    @Test
    fun aLongListIsShortenedWithACount() {
        val old = weeks(*Array(10) { ProgramItem("squat", 1, sets = 1, reps = it + 1) })
        val new = weeks(*Array(10) { ProgramItem("squat", 1, sets = 1, reps = it + 2) })
        val lines = ProgramChange.describe(old, new, ::title, maxLines = 4)
        assertEquals(5, lines.size)
        assertEquals("and 6 more changes", lines.last())
    }

    @Test
    fun anUnknownExerciseIsNamedPlainlyNotByItsId() {
        val lines = ProgramChange.describe(weeks(ProgramItem("zzz", 1, 1, 5)), weeks(ProgramItem("zzz", 1, 1, 6)), ::title)
        assertEquals(listOf("Week 1, day 1: Exercise unavailable 1 × 5 → 1 × 6"), lines)
    }
}
