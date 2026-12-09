package com.example.physiolens.exercise

import android.content.Context
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/**
 * After "Allow camera" the pose model can take close to a minute to load the first time after an
 * install. The screen used to stay on the permission panel the whole time, so it looked as if the
 * button did nothing; it now shows the loading stage straight away.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CameraPermissionStageTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun viewModel(): ExerciseSessionViewModel {
        val reference = mockk<ExerciseReference>(relaxed = true)
        val catalog = mockk<ExerciseCatalog> {
            coEvery { reference(any()) } returns ReferenceParseResult.Success(reference, emptyList())
        }
        return ExerciseSessionViewModel(
            mockk<Context>(relaxed = true), catalog, mockk(relaxed = true), mockk(relaxed = true), dispatcher
        )
    }

    @Test
    fun grantingTheCameraShowsLoadingAtOnce() = runTest(dispatcher) {
        val vm = viewModel()
        vm.bind("u1", mockk<Exercise>(relaxed = true))
        runCurrent()
        assertEquals(LiveStage.NEEDS_CAMERA, vm.state.value.stage)

        vm.onCameraPermissionResult(true)
        assertEquals("the model is loading; do not look unresponsive", LiveStage.LOADING, vm.state.value.stage)

        runCurrent() // the model cannot load in a unit test: the screen then offers the timer
        assertEquals(LiveStage.UNAVAILABLE, vm.state.value.stage)
    }

    @Test
    fun refusingTheCameraStaysOnThePermissionPanel() = runTest(dispatcher) {
        val vm = viewModel()
        vm.bind("u1", mockk<Exercise>(relaxed = true))
        runCurrent()
        vm.onCameraPermissionResult(false)
        runCurrent()
        assertEquals(LiveStage.NEEDS_CAMERA, vm.state.value.stage)
    }
}
