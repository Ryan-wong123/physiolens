package com.example.physiolens.exercise

import com.example.physiolens.core.DemoSpeeds
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T107, T109, T110 (FR-010, FR-012, FR-013): the pure parts of the library, demo and education code. */
class ExerciseBrowseTest {

    private fun ex(
        id: String,
        title: String,
        area: String = "KNEE",
        goal: String = "strength",
        difficulty: Int = 1
    ) = Exercise(id = id, authorUid = "t", title = title, bodyArea = area, goal = goal, difficulty = difficulty)

    private val all = listOf(
        ex("a", "Mini squat", "KNEE", "Strength", 1),
        ex("b", "Hip bridge", "HIP", "strength", 2),
        ex("c", "Calf stretch", "ANKLE_FOOT", "Mobility", 1),
        ex("d", "Single leg balance", "knee", "Balance", 3),
        ex("e", "Untitled area", "", "", 2)
    )

    private fun ids(f: LibraryFilter) = ExerciseBrowse.filter(all, f).map { it.id }

    @Test
    fun noFilterKeepsEveryExerciseInOrder() {
        assertEquals(listOf("a", "b", "c", "d", "e"), ids(LibraryFilter()))
        assertFalse(LibraryFilter().isActive)
    }

    @Test
    fun searchMatchesNameWordsInAnyCaseAndOrder() {
        assertEquals(listOf("a"), ids(LibraryFilter(query = "MINI")))
        assertEquals(listOf("d"), ids(LibraryFilter(query = "leg single")))
        assertEquals(listOf("a", "b", "c", "d", "e").filter { it != "x" }, ids(LibraryFilter(query = "   ")))
        assertEquals(emptyList<String>(), ids(LibraryFilter(query = "shoulder")))
        assertTrue(LibraryFilter(query = "x").isActive)
    }

    @Test
    fun bodyAreaMatchesWhateverTheCaseOfTheStoredValue() {
        assertEquals(listOf("a", "d"), ids(LibraryFilter(bodyArea = "KNEE")))
        assertEquals(listOf("b"), ids(LibraryFilter(bodyArea = "hip")))
    }

    @Test
    fun goalMatchesWithoutCaseOrSpaces() {
        assertEquals(listOf("a", "b"), ids(LibraryFilter(goal = " STRENGTH ")))
        assertEquals(listOf("c"), ids(LibraryFilter(goal = "mobility")))
    }

    @Test
    fun difficultyMatchesExactly() {
        assertEquals(listOf("a", "c"), ids(LibraryFilter(difficulty = 1)))
        assertEquals(listOf("d"), ids(LibraryFilter(difficulty = 3)))
    }

    @Test
    fun filtersCombine() {
        assertEquals(listOf("a"), ids(LibraryFilter(query = "squat", bodyArea = "KNEE", goal = "strength", difficulty = 1)))
        assertEquals(emptyList<String>(), ids(LibraryFilter(bodyArea = "HIP", difficulty = 1)))
    }

    @Test
    fun optionsListWhatIsPresentWithoutDuplicates() {
        assertEquals(listOf("ANKLE_FOOT", "HIP", "KNEE"), ExerciseBrowse.bodyAreas(all))
        assertEquals(listOf("Balance", "Mobility", "Strength"), ExerciseBrowse.goals(all))
        assertEquals(listOf(1, 2, 3), ExerciseBrowse.difficulties(all))
        assertEquals(emptyList<String>(), ExerciseBrowse.bodyAreas(emptyList()))
    }

    @Test
    fun outOfRangeDifficultyIsNotOffered() {
        assertEquals(listOf(2), ExerciseBrowse.difficulties(listOf(ex("x", "X", difficulty = 0), ex("y", "Y", difficulty = 2), ex("z", "Z", difficulty = 9))))
    }

    @Test
    fun labelsAreReadable() {
        assertEquals("Ankle and foot", ExerciseBrowse.bodyAreaLabel("ANKLE_FOOT"))
        assertEquals("Knee", ExerciseBrowse.bodyAreaLabel("knee"))
        assertEquals("Shoulder", ExerciseBrowse.bodyAreaLabel("shoulder"))
        assertEquals("Ankle", ExerciseBrowse.bodyAreaLabel("ANKLE"))
        assertEquals("Elbow and wrist", ExerciseBrowse.bodyAreaLabel("ELBOW_WRIST"))
        assertEquals("Easy", ExerciseBrowse.difficultyLabel(1))
        assertEquals("Moderate", ExerciseBrowse.difficultyLabel(2))
        assertEquals("Hard", ExerciseBrowse.difficultyLabel(3))
    }

    @Test
    fun updatedTextIsADateOrNullWhenUnknown() {
        val zone = ZoneId.of("Asia/Singapore")
        // 2026-03-12 16:00 UTC is 13 Mar 00:00 in Singapore.
        val ms = java.time.ZonedDateTime.of(2026, 3, 12, 16, 0, 0, 0, ZoneId.of("UTC")).toInstant().toEpochMilli()
        assertEquals("Updated 13 Mar 2026", updatedText(ms, zone))
        assertEquals("Updated 12 Mar 2026", updatedText(ms, ZoneId.of("UTC")))
        assertNull(updatedText(0L, zone))
        assertNull(updatedText(-5L, zone))
    }

    @Test
    fun demoOffersNormalHalfAndQuarterSpeed() {
        assertEquals(listOf(1f, 0.5f, 0.25f), DemoSpeeds.options)
        assertEquals("Normal speed", DemoSpeeds.label(1f))
        assertEquals("Half speed", DemoSpeeds.label(0.5f))
        assertEquals("Quarter speed", DemoSpeeds.label(0.25f))
        assertTrue(DemoSpeeds.options.all { it in 0.25f..1f })
    }

    @Test
    fun educationCardsHaveUniqueIds() {
        val ids = EducationCards.all.map { it.id }
        assertEquals(ids.size, ids.toSet().size)
        assertTrue(EducationCards.all.size in 2..5)
    }
}
