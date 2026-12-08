package com.example.physiolens.therapist

import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.program.Program
import com.example.physiolens.program.ProgramDay
import com.example.physiolens.program.ProgramItem
import com.example.physiolens.program.ProgramWeek
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T064: program builder storage (FR-030, FR-033, FR-092, FR-094, FR-095; data-model.md Program). */
class ProgramRepositoryTest {

    private val store = FakeContentStore()
    private val claims = FakeClaims(therapist = true)
    private var now = 1_000L
    private val repo = ProgramRepository(store, claims) { now }

    private val twoExerciseWeek = ProgramWeek(
        days = listOf(ProgramDay(listOf(ProgramItem("e1", 1, sets = 2, reps = 10, restSeconds = 30), ProgramItem("e2", 3, sets = 1, reps = 8, holdSeconds = 5)))),
        restDays = listOf(5, 6)
    )

    private fun program(extra: Program.() -> Program = { this }) = Program(
        id = "p1", authorUid = "t1", authorUsername = "physio_amy", title = "Knee basics",
        targetAudience = "Adults after knee surgery who are cleared to exercise", bodyArea = "KNEE",
        durationWeeks = 2, weeks = listOf(twoExerciseWeek, twoExerciseWeek), progressionNote = "Add a set in week 2"
    ).extra()

    private fun doc() = store.docs["programs/p1"]!!

    @Test
    fun everyProgramWriteNeedsTheVerifiedClaim() = runTest {
        claims.therapist = false
        assertEquals(ContentResult.NeedsVerification, repo.save(program()))
        assertNull(store.docs["programs/p1"])
    }

    @Test
    fun aNewProgramIsADraftAtVersion1AndKeepsTheWholeSchedule() = runTest {
        val r = repo.save(program { copy(status = PublishStatus.PUBLISHED, version = 4) }) as ContentResult.Ok
        assertEquals(PublishStatus.DRAFT, r.value.status)
        assertEquals(1L, doc()["version"])
        assertEquals(false, doc()["hidden"])
        val back = ProgramMapper.fromMap("p1", doc())!!
        assertEquals(program().weeks, back.weeks)
        assertEquals(listOf(5, 6), back.weeks[0].restDays)
        assertEquals(3, back.weeks[0].days[0].items[1].exerciseVersion)
    }

    @Test
    fun limitsAreCheckedOnTheDevice() = runTest {
        val tooMany = ProgramWeek(days = listOf(ProgramDay(List(201) { ProgramItem("e1") })))
        for (bad in listOf(
            program { copy(durationWeeks = 0) },
            program { copy(durationWeeks = 27) },
            program { copy(durationWeeks = 1) }, // two weeks in a one-week program
            program { copy(targetAudience = "a".repeat(201)) },
            program { copy(title = "") },
            program { copy(weeks = listOf(ProgramWeek(days = listOf(ProgramDay(listOf(ProgramItem("e1", sets = 11))))))) },
            program { copy(weeks = listOf(ProgramWeek(days = listOf(ProgramDay(listOf(ProgramItem("e1", reps = 51))))))) },
            program { copy(weeks = listOf(ProgramWeek(days = listOf(ProgramDay(listOf(ProgramItem("e1", holdSeconds = 121))))))) },
            program { copy(weeks = listOf(tooMany)) },
            program { copy(weeks = listOf(ProgramWeek(restDays = listOf(7)))) }
        )) {
            assertTrue(bad.toString().take(80), repo.save(bad) is ContentResult.Invalid)
        }
        assertTrue(store.writes.isEmpty())
    }

    @Test
    fun publishingNeedsAtLeastOneExercise() = runTest {
        repo.save(program { copy(weeks = emptyList()) })
        assertTrue(repo.publish("p1", "t1") is ContentResult.Invalid)
        repo.save(program())
        assertTrue(repo.publish("p1", "t1") is ContentResult.Ok)
        assertEquals("published", doc()["status"])
    }

    @Test
    fun editingAPublishedProgramRaisesTheVersionAndNeedsANote() = runTest {
        repo.save(program())
        repo.publish("p1", "t1")
        val edited = program { copy(progressionNote = "Add a set every week") }
        assertEquals(ContentResult.NeedsChangeNote, repo.save(edited))
        val ok = repo.save(edited, "Faster progression") as ContentResult.Ok
        assertEquals(2, ok.value.version)
        assertEquals("Faster progression", doc()["changeNote"])
    }

    @Test
    fun publicOrPrivateIsTheAuthorsChoice() = runTest {
        repo.save(program())
        assertEquals(Visibility.PUBLIC, (repo.setVisibility("p1", "t1", Visibility.PUBLIC) as ContentResult.Ok).value.visibility)
        assertEquals("public", doc()["visibility"])
        assertEquals(ContentResult.NotAuthor, repo.setVisibility("p1", "t2", Visibility.PRIVATE))
    }

    @Test
    fun unpublishAndDelete() = runTest {
        repo.save(program())
        repo.publish("p1", "t1")
        assertEquals(PublishStatus.DRAFT, (repo.unpublish("p1", "t1") as ContentResult.Ok).value.status)
        claims.therapist = false
        assertEquals(ContentResult.Ok(Unit), repo.delete("p1", "t1"))
        assertNull(store.docs["programs/p1"])
    }

    @Test
    fun usableExercisesAreTheAuthorsOwnAndPublicPublishedOnes() = runTest {
        fun ex(id: String, author: String, vis: Visibility, status: PublishStatus, hidden: Boolean = false) {
            store.docs["exercises/$id"] = (ExerciseMapper.toMap(
                Exercise(id = id, authorUid = author, title = "Ex $id", visibility = vis, status = status), forCreate = true
            ) + ("hidden" to hidden)).toMutableMap()
        }
        ex("mineDraft", "t1", Visibility.PRIVATE, PublishStatus.DRAFT)
        ex("othersPublic", "t2", Visibility.PUBLIC, PublishStatus.PUBLISHED)
        ex("othersPrivate", "t2", Visibility.PRIVATE, PublishStatus.PUBLISHED)
        ex("othersHidden", "t2", Visibility.PUBLIC, PublishStatus.PUBLISHED, hidden = true)
        val ids = (repo.usableExercises("t1") as ContentResult.Ok).value.map { it.id }.toSet()
        assertEquals(setOf("mineDraft", "othersPublic"), ids)
    }
}
