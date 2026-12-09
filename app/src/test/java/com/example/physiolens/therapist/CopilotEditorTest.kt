package com.example.physiolens.therapist

import androidx.work.WorkManager
import com.example.physiolens.core.media.VideoCompressor
import com.example.physiolens.exercise.Exercise
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Spec 002 T014/T021: "Draft with AI" in the exercise editor (FR-012, FR-013, FR-016, FR-035). */
@OptIn(ExperimentalCoroutinesApi::class)
class CopilotEditorTest {

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private class FakeBackend : CopilotBackend {
        var answer: Map<String, Any?> = mapOf(
            "purpose" to "Builds strength around the knee.",
            "instructions" to listOf("Stand tall.", "Bend your knees a little."),
            "commonMistakes" to listOf("Knees past the toes."),
            "precautions" to listOf("Stop if you feel sharp pain."),
            "withheld" to emptyList<String>(),
            "precautionAdded" to false,
            "model" to "gemini-3.8-flash"
        )
        var error: Exception? = null
        val calls = mutableListOf<Map<String, Any?>>()
        override suspend fun call(name: String, data: Map<String, Any?>): Map<String, Any?> {
            calls += data
            error?.let { throw it }
            return answer
        }
    }

    private val backend = FakeBackend()

    private fun editor(verified: Boolean = true): ExerciseEditorViewModel {
        val vm = ExerciseEditorViewModel(
            ExerciseRepository(FakeContentStore(), FakeMediaUploader(), FakeClaims(verified)) { 1L },
            mockk<VideoCompressor>(relaxed = true), mockk<WorkManager>(relaxed = true),
            CopilotRepository(backend), FakeClaims(verified)
        )
        vm.clock = { 1_000L }
        vm.bind("t1", "amy", null, newSession = "s1")
        vm.edit { copy(title = "Mini squat") }
        return vm
    }

    private val ExerciseEditorViewModel.ex: Exercise get() = state.value.exercise!!

    @Test
    fun theOptionIsOnlyAvailableToVerifiedPhysiotherapists() {
        assertTrue(editor(verified = true).state.value.copilot.available)
        val unverified = editor(verified = false)
        assertFalse(unverified.state.value.copilot.available)
        unverified.setCopilotNotes("knees behind toes")
        unverified.requestDraft()
        assertTrue(backend.calls.isEmpty())
    }

    @Test
    fun aDraftFillsEmptySectionsAndIsLabelledUntilReviewed() {
        val vm = editor()
        vm.setCopilotNotes("knee rehab, keep knees behind toes")
        vm.requestDraft()
        assertEquals("knee rehab, keep knees behind toes", backend.calls.single()["notes"])
        assertEquals("Builds strength around the knee.", vm.ex.purpose)
        assertTrue(vm.ex.needsAiReview)
        assertEquals(CopilotSection.entries.toSet(), vm.state.value.copilot.aiSections)

        vm.setAiReviewed(true)
        assertEquals(1_000L, vm.ex.aiReviewedAt)
        assertFalse(vm.ex.needsAiReview)
        assertTrue(vm.state.value.copilot.aiSections.isEmpty())
    }

    @Test
    fun theTherapistChoosesBeforeTheirTextIsReplaced() {
        val vm = editor()
        vm.edit { copy(purpose = "My own purpose.") }
        vm.setCopilotNotes("knee rehab")
        vm.requestDraft()
        assertEquals(setOf(CopilotSection.PURPOSE), vm.state.value.copilot.conflicts)
        assertEquals("My own purpose.", vm.ex.purpose) // nothing changes before the choice
        assertTrue(vm.ex.instructions.isEmpty())

        vm.resolveDraftConflicts(replace = false) // Keep mine
        assertEquals("My own purpose.", vm.ex.purpose)
        assertEquals(2, vm.ex.instructions.size)
        assertNull(vm.state.value.copilot.pendingDraft)
        assertFalse(CopilotSection.PURPOSE in vm.state.value.copilot.aiSections)
    }

    @Test
    fun replacingTakesTheDraft() {
        val vm = editor()
        vm.edit { copy(purpose = "My own purpose.") }
        vm.setCopilotNotes("knee rehab")
        vm.requestDraft()
        vm.resolveDraftConflicts(replace = true)
        assertEquals("Builds strength around the knee.", vm.ex.purpose)
    }

    @Test
    fun anErrorKeepsEverythingTheTherapistTypedAndExplains() {
        val vm = editor()
        vm.edit { copy(purpose = "Mine.") }
        vm.setCopilotNotes("knee rehab")
        backend.error = CopilotBackendException("model-timeout")
        vm.requestDraft()
        assertEquals("Mine.", vm.ex.purpose)
        assertEquals("knee rehab", vm.state.value.copilot.notes)
        assertFalse(vm.ex.aiAssisted)
        assertEquals(CopilotMessages.UNAVAILABLE, vm.state.value.copilot.message)
        assertFalse(vm.state.value.copilot.drafting)
    }

    @Test
    fun contactDetailsAreNotSentAndADateAsksFirst() {
        val vm = editor()
        vm.setCopilotNotes("call 9123 4567 after")
        vm.requestDraft()
        assertTrue(backend.calls.isEmpty())
        assertEquals(CopilotMessages.PERSONAL_DETAILS, vm.state.value.copilot.message)

        vm.setCopilotNotes("born 3/4/1980, knee")
        vm.requestDraft()
        assertTrue(backend.calls.isEmpty())
        assertTrue(vm.state.value.copilot.dateWarning)
        vm.requestDraft(sendAnyway = true)
        assertEquals(1, backend.calls.size)
    }

    @Test
    fun withheldSectionsAreExplained() {
        backend.answer = backend.answer + mapOf("commonMistakes" to emptyList<String>(), "withheld" to listOf("commonMistakes"))
        val vm = editor()
        vm.setCopilotNotes("knee rehab")
        vm.requestDraft()
        assertTrue(vm.ex.commonMistakes.isEmpty())
        assertTrue(vm.state.value.copilot.message!!.endsWith(CopilotMessages.WITHHELD))
    }

    @Test
    fun aTitleAndNotesAreNeededFirst() {
        val vm = editor()
        vm.edit { copy(title = "") }
        vm.setCopilotNotes("knee rehab")
        vm.requestDraft()
        assertEquals("Add a title first, then draft with AI.", vm.state.value.copilot.message)
        vm.edit { copy(title = "Mini squat") }
        vm.setCopilotNotes("  ")
        vm.requestDraft()
        assertEquals("Write a few notes for the AI to work from.", vm.state.value.copilot.message)
        assertTrue(backend.calls.isEmpty())
    }

    @Test
    fun anUnreviewedAiDraftSavesAsADraftAndIsStoredForTheRules() {
        val store = FakeContentStore()
        val vm = ExerciseEditorViewModel(
            ExerciseRepository(store, FakeMediaUploader(), FakeClaims(true)) { 1L },
            mockk<VideoCompressor>(relaxed = true), mockk<WorkManager>(relaxed = true),
            CopilotRepository(backend), FakeClaims(true)
        )
        vm.bind("t1", "amy", null, newSession = "s1")
        vm.edit { copy(title = "Mini squat") }
        vm.setCopilotNotes("knee rehab")
        vm.requestDraft()
        vm.save()
        val doc = store.docs.values.single()
        assertEquals(true, doc["aiAssisted"])
        assertTrue(doc.containsKey("aiReviewedAt"))
        assertNull(doc["aiReviewedAt"])
    }
}
