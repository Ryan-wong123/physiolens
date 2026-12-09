package com.example.physiolens.therapist

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * The review screen used to say "Analysing…" for any unfinished job, so work that was queued but
 * never started (or had stalled) looked like a very long analysis. It now tells queued from
 * running, shows progress, flags a stall and offers a retry.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AnalysisProgressTest {

    @get:Rule val tmp = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun info(state: WorkInfo.State, progress: Float? = null): WorkInfo = mockk {
        every { this@mockk.state } returns state
        every { this@mockk.progress } returns
            (if (progress == null) workDataOf() else workDataOf(ExerciseReferenceWorker.KEY_PROGRESS to progress))
        every { outputData } returns workDataOf()
    }

    private class Harness(val vm: ReferenceReviewViewModel, val work: MutableSharedFlow<List<WorkInfo>>, val manager: WorkManager, val cache: File)

    private fun harness(): Harness {
        val cache = tmp.newFolder("cache")
        val context = mockk<Context>(relaxed = true) { every { cacheDir } returns cache; every { filesDir } returns tmp.newFolder("files") }
        val work = MutableSharedFlow<List<WorkInfo>>(replay = 1)
        val manager = mockk<WorkManager>(relaxed = true) {
            every { getWorkInfosForUniqueWorkFlow(any()) } returns work
        }
        val repo = ExerciseRepository(FakeContentStore(), FakeMediaUploader(), FakeClaims(true)) { 1L }
        val vm = ReferenceReviewViewModel(context, repo, manager, dispatcher)
        vm.stallMs = 1_000
        return Harness(vm, work, manager, cache)
    }

    @Test
    fun everyWorkStateMapsToWhatThePersonShouldSee() {
        assertEquals(AnalysisState.QUEUED, analysisFor(WorkInfo.State.ENQUEUED))
        assertEquals(AnalysisState.QUEUED, analysisFor(WorkInfo.State.BLOCKED))
        assertEquals(AnalysisState.RUNNING, analysisFor(WorkInfo.State.RUNNING))
        assertEquals(AnalysisState.FAILED, analysisFor(WorkInfo.State.FAILED))
        assertEquals(AnalysisState.FAILED, analysisFor(WorkInfo.State.CANCELLED))
    }

    @Test
    fun queuedWorkIsNotShownAsAnalysing() = runTest(dispatcher) {
        val h = harness()
        h.vm.bind("t1", "ex1")
        h.work.emit(listOf(info(WorkInfo.State.ENQUEUED)))
        runCurrent()
        assertEquals(AnalysisState.QUEUED, h.vm.state.value.analysis)
        assertNull(h.vm.state.value.progress)
    }

    @Test
    fun runningWorkShowsItsProgress() = runTest(dispatcher) {
        val h = harness()
        h.vm.bind("t1", "ex1")
        h.work.emit(listOf(info(WorkInfo.State.RUNNING, 0.4f)))
        runCurrent()
        assertEquals(AnalysisState.RUNNING, h.vm.state.value.analysis)
        assertEquals(0.4f, h.vm.state.value.progress!!, 0.001f)
    }

    @Test
    fun workThatDoesNotMoveIsFlaggedAsStalled() = runTest(dispatcher) {
        val h = harness()
        h.vm.bind("t1", "ex1")
        h.work.emit(listOf(info(WorkInfo.State.ENQUEUED)))
        runCurrent()
        advanceTimeBy(999); runCurrent()
        assertEquals(AnalysisState.QUEUED, h.vm.state.value.analysis)
        advanceTimeBy(2); runCurrent()
        assertEquals(AnalysisState.STALLED, h.vm.state.value.analysis)
    }

    @Test
    fun anyProgressRestartsTheStallTimer() = runTest(dispatcher) {
        val h = harness()
        h.vm.bind("t1", "ex1")
        h.work.emit(listOf(info(WorkInfo.State.RUNNING, 0.1f))); runCurrent()
        advanceTimeBy(800); runCurrent()
        h.work.emit(listOf(info(WorkInfo.State.RUNNING, 0.2f))); runCurrent()
        advanceTimeBy(800); runCurrent()
        assertEquals(AnalysisState.RUNNING, h.vm.state.value.analysis)
        advanceTimeBy(300); runCurrent()
        assertEquals(AnalysisState.STALLED, h.vm.state.value.analysis)
    }

    @Test
    fun failedWorkOffersARetryState() = runTest(dispatcher) {
        val h = harness()
        h.vm.bind("t1", "ex1")
        h.work.emit(listOf(info(WorkInfo.State.FAILED))); runCurrent()
        assertEquals(AnalysisState.FAILED, h.vm.state.value.analysis)
        assertTrue(h.vm.state.value.failure!!.isNotBlank())
    }

    @Test
    fun retryRestartsTheAnalysisFromTheKeptVideo() = runTest(dispatcher) {
        val h = harness()
        h.vm.bind("t1", "ex1")
        val video = File(h.cache, "demo.mp4").apply { writeText("x") }
        ExerciseReferenceWorker.sourceNote(h.cache, "ex1").writeText(video.absolutePath)
        h.work.emit(listOf(info(WorkInfo.State.ENQUEUED))); runCurrent()
        advanceTimeBy(1_500); runCurrent()
        assertEquals(AnalysisState.STALLED, h.vm.state.value.analysis)

        h.vm.retryAnalysis()
        assertEquals(AnalysisState.QUEUED, h.vm.state.value.analysis)
        verify { h.manager.enqueueUniqueWork(ExerciseReferenceWorker.workName("ex1"), any(), any<androidx.work.OneTimeWorkRequest>()) }
    }

    @Test
    fun retryWithoutTheVideoSaysWhatToDo() = runTest(dispatcher) {
        val h = harness()
        h.vm.bind("t1", "ex1")
        h.vm.retryAnalysis()
        assertEquals(AnalysisState.FAILED, h.vm.state.value.analysis)
        assertTrue(h.vm.state.value.failure!!.contains("Generate from demo"))
    }
}
