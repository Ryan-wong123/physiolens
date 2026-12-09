package com.example.physiolens.therapist

import com.example.physiolens.exercise.LandmarkName
import com.example.physiolens.exercise.PoseSample
import com.example.physiolens.exercise.PoseSkeleton
import com.example.physiolens.exercise.PoseTestData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small person cards in the patient picker draw each figure fitted to a box. */
class PoseSkeletonFitTest {

    private fun figure() = PoseTestData.frame(
        mapOf(
            LandmarkName.LEFT_SHOULDER to PoseTestData.at(0.60f, 0.20f), LandmarkName.RIGHT_SHOULDER to PoseTestData.at(0.70f, 0.20f),
            LandmarkName.LEFT_HIP to PoseTestData.at(0.60f, 0.50f), LandmarkName.RIGHT_HIP to PoseTestData.at(0.70f, 0.50f),
            LandmarkName.LEFT_KNEE to PoseTestData.at(0.60f, 0.70f), LandmarkName.RIGHT_KNEE to PoseTestData.at(0.70f, 0.70f),
            LandmarkName.LEFT_ANKLE to PoseTestData.at(0.60f, 0.90f), LandmarkName.RIGHT_ANKLE to PoseTestData.at(0.70f, 0.90f)
        ),
        defaultVisibility = 0f
    )

    @Test
    fun aFigureIsFittedInsideTheUnitBoxWithItsShapeKept() {
        val fitted = PoseSample(PoseSkeleton.fitToUnitBox(figure()))
        assertTrue(fitted.isComplete)
        listOf(LandmarkName.LEFT_SHOULDER, LandmarkName.RIGHT_ANKLE).forEach {
            assertTrue(fitted.x(it) in 0f..1f && fitted.y(it) in 0f..1f)
        }
        // Centred, and the tall figure keeps its proportions (height 0.7 against width 0.1 in the original).
        assertEquals(0.5f, (fitted.y(LandmarkName.LEFT_SHOULDER) + fitted.y(LandmarkName.LEFT_ANKLE)) / 2f, 0.01f)
        assertEquals(0.5f, (fitted.x(LandmarkName.LEFT_SHOULDER) + fitted.x(LandmarkName.RIGHT_SHOULDER)) / 2f, 0.01f)
        val height = fitted.y(LandmarkName.LEFT_ANKLE) - fitted.y(LandmarkName.LEFT_SHOULDER)
        val width = fitted.x(LandmarkName.RIGHT_SHOULDER) - fitted.x(LandmarkName.LEFT_SHOULDER)
        assertEquals(7f, height / width, 0.05f)
    }

    @Test
    fun tooFewVisibleJointsGiveNothingToDraw() {
        assertTrue(PoseSkeleton.fitToUnitBox(PoseTestData.frame(mapOf(LandmarkName.NOSE to PoseTestData.at(0.5f, 0.5f)), defaultVisibility = 0f)).isEmpty())
        assertTrue(PoseSkeleton.fitToUnitBox(emptyList()).isEmpty())
    }
}
