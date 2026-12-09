package com.example.physiolens.therapist

import androidx.work.WorkManager
import com.example.physiolens.exercise.BodySide
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.LandmarkName
import com.example.physiolens.exercise.RepModel
import com.example.physiolens.therapist.ReferenceReviewViewModel.Companion.sanitized
import com.example.physiolens.core.media.VideoCompressor
import android.net.Uri
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Regressions found in the second US8 emulator run (2026-12-08):
 * 1. A second "New exercise" (or "New program") in the same session reopened the previous one,
 *    because binding with no id was treated as "already bound".
 * 2. Dragging the start and peak lines together produced thresholds the reference format refuses.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class EditorSessionTest {

    @Before fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun tearDown() { Dispatchers.resetMain(); unmockkAll() }

    private val store = FakeContentStore()

    @Test
    fun eachNewExerciseStartsBlankButARecompositionKeepsTheDraft() {
        val vm = ExerciseEditorViewModel(ExerciseRepository(store, FakeMediaUploader(), FakeClaims(true)) { 1L },
            mockk<VideoCompressor>(relaxed = true), mockk<WorkManager>(relaxed = true),
            CopilotRepository(mockk<CopilotBackend>(relaxed = true)), FakeClaims(true))
        vm.bind("t1", "amy", null, newSession = "first")
        val firstId = vm.state.value.exercise!!.id
        vm.edit { copy(title = "Lying knee to chest") }
        vm.goTo(AuthoringStep.REVIEW)

        vm.bind("t1", "amy", null, newSession = "first") // same screen, recomposed
        assertEquals("Lying knee to chest", vm.state.value.exercise!!.title)

        vm.bind("t1", "amy", null, newSession = "second") // the user tapped New exercise again
        val s = vm.state.value
        assertNotEquals(firstId, s.exercise!!.id)
        assertEquals("", s.exercise!!.title)
        assertEquals(AuthoringStep.BASICS, s.step)
        assertTrue(s.isNew)
        assertNull(s.localDemo)
    }

    @Test
    fun eachNewProgramStartsBlank() {
        val vm = ProgramBuilderViewModel(ProgramRepository(store, FakeClaims(true)) { 1L })
        vm.bind("t1", "amy", null, newSession = "first")
        val firstId = vm.state.value.program!!.id
        vm.edit { copy(title = "Hip mobility starter") }
        vm.bind("t1", "amy", null, newSession = "first")
        assertEquals("Hip mobility starter", vm.state.value.program!!.title)
        vm.bind("t1", "amy", null, newSession = "second")
        assertNotEquals(firstId, vm.state.value.program!!.id)
        assertEquals("", vm.state.value.program!!.title)
    }

    private val model = RepModel(listOf(LandmarkName.RIGHT_SHOULDER, LandmarkName.RIGHT_HIP, LandmarkName.RIGHT_KNEE),
        94.0, 44.0, 8.0, 1800, 0, 5, BodySide.RIGHT)

    @Test
    fun thresholdsThatTheReferenceFormatRefusesAreRejected() {
        assertNull("start and peak on top of each other", model.copy(startAngleDeg = 180.0, peakAngleDeg = 180.0).sanitized())
        assertNull("2 degrees apart cannot hold any tolerance", model.copy(startAngleDeg = 100.0, peakAngleDeg = 98.0).sanitized())
        val ok = model.copy(startAngleDeg = 100.0, peakAngleDeg = 90.0, toleranceDeg = 30.0).sanitized()!!
        assertTrue(kotlin.math.abs(ok.startAngleDeg - ok.peakAngleDeg) > 2 * ok.toleranceDeg)
        assertEquals(model, model.sanitized())
    }

    private fun newEditor(workManager: WorkManager = mockk(relaxed = true), compressor: VideoCompressor = mockk(relaxed = true)) =
        ExerciseEditorViewModel(ExerciseRepository(store, FakeMediaUploader(), FakeClaims(true)) { 1L }, compressor, workManager,
            CopilotRepository(mockk<CopilotBackend>(relaxed = true)), FakeClaims(true)).also {
            it.bind("t1", "amy", null, newSession = "s")
        }

    @Test
    fun reviewOnANewExerciseSavesItAsADraftFirst() {
        val vm = newEditor()
        vm.edit { copy(title = "Lying knee to chest") }
        var opened: Exercise? = null
        vm.reviewReference { opened = it }
        assertFalse(vm.state.value.isNew)
        assertEquals("Lying knee to chest", opened?.title)
        assertEquals(PublishStatus.DRAFT, opened?.status)
    }

    @Test
    fun reviewOnANewExerciseWithoutATitleSaysWhyAndDoesNotOpen() {
        val vm = newEditor()
        var opened: Exercise? = null
        vm.reviewReference { opened = it }
        assertNull(opened)
        assertTrue(vm.state.value.isNew)
        assertTrue(vm.state.value.message != null)
    }

    @Test
    fun generateOnANewExerciseSavesThenStartsTheAnalysis() {
        mockkStatic(Uri::class)
        io.mockk.every { Uri.fromFile(any()) } returns mockk(relaxed = true)
        val work = mockk<WorkManager>(relaxed = true)
        val compressor = mockk<VideoCompressor>()
        coEvery { compressor.compressVideo(any(), any(), any()) } returns File.createTempFile("demo", ".mp4")
        val vm = newEditor(work, compressor)
        vm.edit { copy(title = "Sit to stand") }
        vm.pickVideo(mockk(relaxed = true))
        var opened: Exercise? = null
        vm.generateReference { opened = it }
        assertEquals("Sit to stand", opened?.title)
        assertFalse(vm.state.value.isNew)
        assertTrue(vm.state.value.analysisStarted)
        verify { work.enqueueUniqueWork(any<String>(), any(), any<androidx.work.OneTimeWorkRequest>()) }
    }
}
