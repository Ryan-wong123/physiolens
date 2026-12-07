package com.example.physiolens.exercise

import com.example.physiolens.program.Program
import com.example.physiolens.program.ProgramDay
import com.example.physiolens.program.ProgramItem
import com.example.physiolens.program.ProgramWeek
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Limits from data-model.md `Exercise` and `Program`. */
class ExerciseModelsTest {
    private val base = Exercise(id = "e", authorUid = "t", title = "Bridge")

    @Test fun validDraftHasNoProblems() = assertTrue(base.draftProblems().isEmpty())

    @Test fun titleAndDifficultyLimits() {
        assertTrue(base.copy(title = "").draftProblems().isNotEmpty())
        assertTrue(base.copy(title = "x".repeat(81)).draftProblems().isNotEmpty())
        assertTrue(base.copy(title = "x".repeat(80)).draftProblems().isEmpty())
        assertTrue(base.copy(difficulty = 0).draftProblems().isNotEmpty())
        assertTrue(base.copy(difficulty = 4).draftProblems().isNotEmpty())
    }

    @Test fun listSizeLimits() {
        assertTrue(base.copy(instructions = List(13) { "s" }).draftProblems().isNotEmpty())
        assertTrue(base.copy(instructions = List(12) { "s" }).draftProblems().isEmpty())
        assertTrue(base.copy(commonMistakes = List(9) { "m" }).draftProblems().isNotEmpty())
    }

    @Test fun publishNeedsPrecautionAndDemo() {
        assertEquals(2, base.publishProblems().size)
        val ok = base.copy(precautions = listOf("Stop if sharp pain"), demoVideoPath = "exerciseMedia/t/e/demo.mp4")
        assertTrue(ok.publishProblems().isEmpty())
        assertTrue(ok.copy(precautions = listOf(" ")).publishProblems().isNotEmpty())
    }

    @Test fun liveFeedbackNeedsReference() {
        val live = base.copy(precautions = listOf("p"), demoVideoPath = "d", feedbackMode = FeedbackMode.LIVE)
        assertTrue(live.publishProblems().isNotEmpty())
        assertTrue(live.copy(referencePath = "exerciseRefs/e/v1.json").publishProblems().isEmpty())
    }

    @Test fun wireValuesRoundTrip() {
        assertEquals(FeedbackMode.LIVE, FeedbackMode.fromWire("live"))
        assertEquals(Visibility.PUBLIC, Visibility.fromWire("public"))
        assertEquals(PublishStatus.DRAFT, PublishStatus.fromWire("draft"))
        assertNull(FeedbackMode.fromWire("other"))
    }

    @Test fun programItemLimits() {
        assertTrue(ProgramItem("e").problems().isEmpty())
        assertTrue(ProgramItem("e", sets = 0).problems().isNotEmpty())
        assertTrue(ProgramItem("e", sets = 11).problems().isNotEmpty())
        assertTrue(ProgramItem("e", reps = 51).problems().isNotEmpty())
        assertTrue(ProgramItem("e", holdSeconds = 121).problems().isNotEmpty())
        assertTrue(ProgramItem("e", reps = 50, sets = 10, holdSeconds = 120).problems().isEmpty())
        assertTrue(ProgramItem("").problems().isNotEmpty())
    }

    @Test fun programLimits() {
        val p = Program(id = "p", authorUid = "t", title = "Knee", durationWeeks = 4)
        assertTrue(p.problems().isEmpty())
        assertTrue(p.copy(durationWeeks = 0).problems().isNotEmpty())
        assertTrue(p.copy(durationWeeks = 27).problems().isNotEmpty())
        assertTrue(p.copy(targetAudience = "a".repeat(201)).problems().isNotEmpty())
        val bad = p.copy(weeks = listOf(ProgramWeek(listOf(ProgramDay(listOf(ProgramItem("e", reps = 99)))))))
        assertTrue(bad.problems().isNotEmpty())
        assertTrue(p.copy(durationWeeks = 1, weeks = List(2) { ProgramWeek() }).problems().isNotEmpty())
    }
}
