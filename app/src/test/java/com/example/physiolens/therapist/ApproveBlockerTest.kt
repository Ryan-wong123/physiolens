package com.example.physiolens.therapist

import com.example.physiolens.exercise.RepModel
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The reason shown beside a disabled "Approve live feedback" button always matches the real gate. */
class ApproveBlockerTest {

    private val model = RepModel(
        primaryJoints = listOf(
            com.example.physiolens.exercise.LandmarkName.LEFT_HIP,
            com.example.physiolens.exercise.LandmarkName.LEFT_KNEE,
            com.example.physiolens.exercise.LandmarkName.LEFT_ANKLE
        ),
        startAngleDeg = 170.0, peakAngleDeg = 90.0, toleranceDeg = 12.0,
        minRepDurationMs = 1_200L, holdMs = 0L, smoothingWindow = 3, side = com.example.physiolens.exercise.BodySide.LEFT
    )

    private fun state(human: String, preview: Int = 10) =
        ReferenceReviewState(analysis = AnalysisState.READY, model = model, previewReps = preview, humanCount = human)

    @Test
    fun noCountYet_saysToEnterOne() {
        val s = state("")
        assertTrue(s.approveBlocker!!.contains("Enter how many"))
        assertTrue(!s.canApprove)
    }

    @Test
    fun aCountOfZero_saysTheMinimum() {
        val s = state("0", preview = 0)
        assertTrue(s.approveBlocker!!.contains("at least 1"))
        assertTrue(!s.canApprove)
    }

    @Test
    fun aShortDemoThatMatchesCanBeApproved_butNotOneThatDoesNot() {
        val ok = state("6", preview = 6)
        assertNull(ok.approveBlocker)
        assertTrue(ok.canApprove)
        val off = state("6", preview = 5)
        assertTrue(off.approveBlocker!!.contains("must match exactly"))
        assertTrue(!off.canApprove)
    }

    @Test
    fun aCountMoreThanTenPercentAway_namesBothNumbers() {
        val s = state("13", preview = 10)
        val reason = s.approveBlocker!!
        assertTrue(reason.contains("13") && reason.contains("10%") && reason.contains("(10)"))
        assertTrue(!s.canApprove)
    }

    @Test
    fun anEmptyCueBlocks_andAnOkStateHasNoBlocker() {
        val bad = state("10").copy(
            rules = listOf(
                com.example.physiolens.exercise.FormRule(
                    "r1", listOf(
                        com.example.physiolens.exercise.LandmarkName.LEFT_SHOULDER,
                        com.example.physiolens.exercise.LandmarkName.LEFT_HIP,
                        com.example.physiolens.exercise.LandmarkName.LEFT_KNEE
                    ), 160.0, 185.0, com.example.physiolens.exercise.RulePhase.THROUGHOUT, "",
                    com.example.physiolens.exercise.RuleSeverity.WARN
                )
            )
        )
        assertNotNull(bad.approveBlocker)
        assertTrue(!bad.canApprove)

        val ok = state("10")
        assertNull(ok.approveBlocker)
        assertTrue(ok.canApprove)
    }

    @Test
    fun noModelOrSaving_showsNoBlocker() {
        assertNull(ReferenceReviewState().approveBlocker)
        assertNull(state("10").copy(saving = true).approveBlocker)
    }
}
