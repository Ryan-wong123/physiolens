package com.example.physiolens.therapist

import android.content.Context
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.example.physiolens.exercise.LandmarkName
import com.example.physiolens.exercise.LandmarkName.LEFT_ANKLE
import com.example.physiolens.exercise.LandmarkName.LEFT_ELBOW
import com.example.physiolens.exercise.LandmarkName.LEFT_HIP
import com.example.physiolens.exercise.LandmarkName.LEFT_KNEE
import com.example.physiolens.exercise.LandmarkName.LEFT_SHOULDER
import com.example.physiolens.exercise.PoseTestData
import com.example.physiolens.posedetection.PoseFrame
import com.example.physiolens.posedetection.PoseTemplate
import com.example.physiolens.posedetection.PoseTemplateJson
import com.example.physiolens.posedetection.PoseTrack
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** A helper in the demo video: the therapist says which person is the patient, and the reference follows that person. */
@OptIn(ExperimentalCoroutinesApi::class)
class DemoPeopleTest {

    @get:Rule val tmp = TemporaryFolder()
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun swing(tMs: Long, rest: Double, peak: Double, cycleMs: Long = 3_000L): Double {
        if (tMs < 1_000) return rest
        val t = (tMs - 1_000) % cycleMs
        val half = cycleMs / 2
        return if (t < half) rest + (peak - rest) * (1 - cos(PI * t / half)) / 2
        else peak + (rest - peak) * (1 - cos(PI * (t - half) / half)) / 2
    }

    private fun track(a: LandmarkName, b: LandmarkName, c: LandmarkName, rest: Double, peak: Double): List<PoseFrame> =
        (0 until 320).map { i ->
            val t = i * 100L
            PoseFrame(t, PoseTestData.angleFrame(a, b, c, swing(t, rest, peak)))
        }

    private fun writeDraft(files: File, vararg tracks: PoseTrack, default: String) {
        val file = ExerciseReferenceWorker.draftFile(mockk<Context> { every { filesDir } returns files }, "ex1")
        file.parentFile?.mkdirs()
        file.writeText(PoseTemplateJson.toJson(PoseTemplate(fps = 10, tracks = tracks.toList(), defaultTrackId = default)))
    }

    private class Harness(val vm: ReferenceReviewViewModel, val work: MutableSharedFlow<List<WorkInfo>>)

    private fun harness(draft: (File) -> Unit): Harness {
        val files = tmp.newFolder("files")
        draft(files)
        val context = mockk<Context>(relaxed = true) { every { cacheDir } returns tmp.newFolder("cache"); every { filesDir } returns files }
        val work = MutableSharedFlow<List<WorkInfo>>(replay = 1)
        val manager = mockk<WorkManager>(relaxed = true) { every { getWorkInfosForUniqueWorkFlow(any()) } returns work }
        val repo = ExerciseRepository(FakeContentStore(), FakeMediaUploader(), FakeClaims(true)) { 1L }
        return Harness(ReferenceReviewViewModel(context, repo, manager, dispatcher), work)
    }

    private fun succeeded(): WorkInfo = mockk {
        every { state } returns WorkInfo.State.SUCCEEDED
        every { progress } returns workDataOf()
        every { outputData } returns workDataOf()
    }

    private val squatter get() = PoseTrack("p1", "Person 1", track(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE, 170.0, 90.0))
    private val raiser get() = PoseTrack("p2", "Person 2", track(LEFT_HIP, LEFT_SHOULDER, LEFT_ELBOW, 20.0, 160.0))

    @Test
    fun aSinglePersonDemoShowsNoPicker() = runTest(dispatcher) {
        val h = harness { writeDraft(it, squatter, default = "p1") }
        h.vm.bind("t1", "ex1")
        h.work.emit(listOf(succeeded()))
        runCurrent()
        assertTrue(h.vm.state.value.proposal != null)
        assertTrue(h.vm.state.value.people.isEmpty())
        assertEquals(1, h.vm.state.value.peopleFound)
    }

    @Test
    fun twoPeopleAreListedWithTheDefaultChosen_andPickingTheOtherRebuildsTheReference() = runTest(dispatcher) {
        val h = harness { writeDraft(it, squatter, raiser, default = "p1") }
        h.vm.bind("t1", "ex1")
        h.work.emit(listOf(succeeded()))
        runCurrent()

        val first = h.vm.state.value
        assertEquals(listOf("p1", "p2"), first.people.map { it.trackId })
        assertEquals(2, first.peopleFound)
        assertEquals("p1", first.chosenPersonId)
        assertEquals(listOf(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE), first.model!!.primaryJoints)
        assertTrue("each person has a figure to draw", first.people.all { it.figure.isNotEmpty() })
        assertTrue(first.people.all { it.secondsInView > 0 })

        h.vm.choosePerson("p2")
        runCurrent()
        val second = h.vm.state.value
        assertEquals("p2", second.chosenPersonId)
        assertEquals(listOf(LEFT_HIP, LEFT_SHOULDER, LEFT_ELBOW), second.model!!.primaryJoints)
        assertNull(second.message)

        h.vm.choosePerson("p1")
        runCurrent()
        assertEquals(listOf(LEFT_HIP, LEFT_KNEE, LEFT_ANKLE), h.vm.state.value.model!!.primaryJoints)
    }

    @Test
    fun anUnknownPersonLeavesTheChoiceAlone() = runTest(dispatcher) {
        val h = harness { writeDraft(it, squatter, raiser, default = "p1") }
        h.vm.bind("t1", "ex1")
        h.work.emit(listOf(succeeded()))
        runCurrent()
        h.vm.choosePerson("nobody")
        runCurrent()
        assertEquals("p1", h.vm.state.value.chosenPersonId)
    }
}
