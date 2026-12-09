package com.example.physiolens.safety

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.exercise.PrecautionsPanel
import com.example.physiolens.firebase.UserRole
import com.example.physiolens.exercise.NO_PRECAUTIONS_TEXT
import com.example.physiolens.ui.theme.PhysioLensTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Onboarding gating and the pain stop dialog on screen (spec FR-002, FR-003, FR-004, FR-005, FR-006, FR-007). */
@RunWith(AndroidJUnit4::class)
class SafetyFlowTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    // ── Safety notice gate ──────────────────────────────────────────────────

    /** A gate wired like AppRouter: the app content exists only once the status is DONE. */
    private fun setGate(vm: SafetyViewModel) {
        composeRule.setContent {
            PhysioLensTheme {
                val state by vm.uiState.collectAsState()
                if (state.status == SafetyStatus.DONE) {
                    androidx.compose.material3.Text("APP CONTENT", modifier = androidx.compose.ui.Modifier.testTag("appContent"))
                } else {
                    SafetyNoticeScreen(
                        state = state,
                        onUnderstood = vm::setUnderstood,
                        onReadiness = vm::setReadiness,
                        onAcknowledge = vm::acknowledge
                    )
                }
            }
        }
    }

    private class Repo : SafetyRepository {
        var acknowledged = 0
        override suspend fun acknowledgedVersion(uid: String): Int? = null
        override suspend fun acknowledge(uid: String) { acknowledged++ }
    }

    @Test
    fun noticeShowsNotMedicalAdviceAndBlocksTheApp() {
        val repo = Repo()
        val vm = SafetyViewModel(repo).also { it.bind("u1") }
        setGate(vm)
        composeRule.waitUntil(5_000) { vm.uiState.value.status == SafetyStatus.NEEDED }
        composeRule.onNodeWithTag("safetyNotice").assertIsDisplayed()
        composeRule.onNodeWithText(SafetyCopy.NOTICE_POINTS.first()).assertIsDisplayed()
        composeRule.onAllNodesWithTag("appContent").assertCountEquals(0)
        composeRule.onNodeWithTag("safetyAcknowledge").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun theAppOpensOnlyAfterTheCheckIsAnsweredAndConfirmed() {
        val repo = Repo()
        val vm = SafetyViewModel(repo).also { it.bind("u1") }
        setGate(vm)
        composeRule.waitUntil(5_000) { vm.uiState.value.status == SafetyStatus.NEEDED }

        composeRule.onNodeWithTag("safetyUnderstood").performScrollTo().performClick()
        composeRule.onNodeWithTag("safetyAcknowledge").performScrollTo().assertIsNotEnabled()

        composeRule.onNodeWithTag("readiness_YES").performScrollTo().performClick()
        composeRule.onNodeWithTag("readiness_YES").assertIsSelected()
        composeRule.onNodeWithTag("safetyAcknowledge").performScrollTo().assertIsEnabled().performClick()

        composeRule.waitUntil(5_000) { vm.uiState.value.status == SafetyStatus.DONE }
        composeRule.onNodeWithTag("appContent").assertIsDisplayed()
        assertEquals(1, repo.acknowledged)
    }

    @Test
    fun notSureShowsAdviceToCheckWithAProfessional() {
        val vm = SafetyViewModel(Repo()).also { it.bind("u1") }
        setGate(vm)
        composeRule.waitUntil(5_000) { vm.uiState.value.status == SafetyStatus.NEEDED }
        composeRule.onNodeWithTag("readiness_NOT_SURE").performScrollTo().performClick()
        composeRule.onNodeWithTag("clearanceAdvice").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun reviewModeShowsTheNoticeWithoutTheCheckAndCloses() {
        var closed = false
        composeRule.setContent {
            PhysioLensTheme {
                SafetyNoticeScreen(
                    state = SafetyUiState(), onUnderstood = {}, onReadiness = {}, onAcknowledge = {},
                    onClose = { closed = true }
                )
            }
        }
        composeRule.onNodeWithText(SafetyCopy.NOTICE_POINTS.first()).assertIsDisplayed()
        composeRule.onAllNodesWithTag("safetyAcknowledge").assertCountEquals(0)
        composeRule.onNodeWithTag("safetyClose").performScrollTo().performClick()
        assertTrue(closed)
    }

    // ── Pain stop dialog ────────────────────────────────────────────────────

    private fun setPain(flow: PainStopFlow, onFinished: (PainStopState.Finished) -> Unit = {}) {
        composeRule.setContent {
            PhysioLensTheme {
                androidx.compose.foundation.layout.Column {
                    ImInPainButton(onClick = flow::report)
                    PainStopHost(flow, onFinished)
                }
            }
        }
    }

    @Test
    fun tappingPainPausesAndShowsTheRatingStep() {
        val flow = PainStopFlow()
        setPain(flow)
        composeRule.onAllNodesWithTag("painRating").assertCountEquals(0)
        composeRule.onNodeWithTag("painButton").performClick()
        composeRule.waitForIdle()
        assertTrue(flow.isSessionPaused)
        composeRule.onNodeWithTag("painRating").assertIsDisplayed()
        composeRule.onNodeWithTag("painConfirm").assertIsNotEnabled()
    }

    @Test
    fun mildPainOffersStopRestAndContinue() {
        val flow = PainStopFlow()
        var result: PainStopState.Finished? = null
        setPain(flow) { result = it }
        composeRule.onNodeWithTag("painButton").performClick()
        composeRule.onNodeWithTag("painLevel_3").performClick()
        composeRule.onNodeWithTag("painConfirm").assertIsEnabled().performClick()
        composeRule.onNodeWithTag("painAdvice").assertIsDisplayed()
        composeRule.onNodeWithTag("painStop").assertIsDisplayed()
        composeRule.onNodeWithTag("painRest").assertIsDisplayed()
        composeRule.onNodeWithTag("painContinue").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(PainOutcome.CONTINUE, result?.outcome)
        assertFalse(flow.isSessionPaused)
    }

    @Test
    fun severePainShowsStopAdviceAndNoContinue() {
        val flow = PainStopFlow()
        var result: PainStopState.Finished? = null
        setPain(flow) { result = it }
        composeRule.onNodeWithTag("painButton").performClick()
        composeRule.onNodeWithTag("painLevel_9").performClick()
        composeRule.onNodeWithTag("painConfirm").performClick()
        composeRule.onNodeWithTag("painAdviceSevere").assertIsDisplayed()
        composeRule.onNodeWithText(SafetyCopy.PAIN_SEVERE_ADVICE).assertIsDisplayed()
        composeRule.onAllNodesWithTag("painContinue").assertCountEquals(0)
        composeRule.onNodeWithTag("painStop").performClick()
        composeRule.waitForIdle()
        assertEquals(PainOutcome.STOP, result?.outcome)
        assertTrue(flow.isSessionPaused)
    }

    @Test
    fun theSevereSymptomChoiceAlsoRemovesContinue() {
        val flow = PainStopFlow()
        setPain(flow)
        composeRule.onNodeWithTag("painButton").performClick()
        composeRule.onNodeWithTag("painSevereSymptom").performClick()
        composeRule.onNodeWithTag("painConfirm").assertIsEnabled().performClick()
        composeRule.onNodeWithTag("painAdviceSevere").assertIsDisplayed()
        composeRule.onAllNodesWithTag("painContinue").assertCountEquals(0)
    }

    // ── Precautions and recovery context ────────────────────────────────────

    @Test
    fun precautionsPanelShowsEachPrecautionAndWhoShouldNotDoIt() {
        composeRule.setContent {
            PhysioLensTheme { PrecautionsPanel(listOf("Stop if you feel sharp pain", "Keep your back straight")) }
        }
        composeRule.onNodeWithTag("precaution_0").assertTextContains("Stop if you feel sharp pain")
        composeRule.onNodeWithTag("precaution_1").assertTextContains("Keep your back straight")
        composeRule.onNodeWithTag("whoShouldNot").assertIsDisplayed()
    }

    @Test
    fun precautionsPanelWithNoPrecautionsTellsThemToAskAProfessional() {
        composeRule.setContent { PhysioLensTheme { PrecautionsPanel(emptyList()) } }
        composeRule.onNodeWithText(NO_PRECAUTIONS_TEXT).assertIsDisplayed()
        composeRule.onNodeWithTag("whoShouldNot").assertIsDisplayed()
    }

    @Test
    fun recoveryContextCanBeEditedSavedAndDeletedWithConfirmation() {
        var state by mutableStateOf(RecoveryUiState(loading = false, hasSaved = true,
            context = RecoveryContext(listOf(BodyArea.KNEE), "Knee replacement", true)))
        var saved = 0
        var deleted = 0
        composeRule.setContent {
            PhysioLensTheme {
                RecoveryContextScreen(
                    state = state,
                    onToggleArea = { a -> state = state.copy(context = state.context.copy(
                        bodyAreas = if (a in state.context.bodyAreas) state.context.bodyAreas - a else state.context.bodyAreas + a)) },
                    onLabel = { state = state.copy(context = state.context.copy(conditionLabel = it)) },
                    onCleared = {},
                    onSave = { saved++ },
                    onDelete = { deleted++ },
                    onClose = {}
                )
            }
        }
        composeRule.onNodeWithTag("area_KNEE").performScrollTo().assertIsSelected()
        composeRule.onNodeWithTag("area_HIP").performScrollTo().performClick()
        composeRule.onNodeWithTag("area_HIP").assertIsSelected()
        composeRule.onNodeWithTag("recoverySave").performScrollTo().performClick()
        assertEquals(1, saved)

        composeRule.onNodeWithTag("recoveryDelete").performScrollTo().performClick()
        composeRule.onNodeWithText("Delete recovery details?").assertIsDisplayed()
        assertEquals(0, deleted)
        composeRule.onNodeWithTag("recoveryDeleteConfirm").performClick()
        assertEquals(1, deleted)
    }

    @Test
    fun recoveryLabelOverTheLimitDisablesSave() {
        composeRule.setContent {
            PhysioLensTheme {
                RecoveryContextScreen(
                    state = RecoveryUiState(loading = false, context = RecoveryContext(conditionLabel = "x".repeat(101))),
                    onToggleArea = {}, onLabel = {}, onCleared = {}, onSave = {}, onDelete = {}, onClose = {}
                )
            }
        }
        composeRule.onNodeWithTag("recoverySave").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun aPhysiotherapistSeesTheirNoticeWithoutTheReadinessQuestion() {
        var state by mutableStateOf(SafetyUiState(role = UserRole.THERAPIST))
        composeRule.setContent {
            PhysioLensTheme {
                SafetyNoticeScreen(state = state, onUnderstood = { state = state.copy(understood = it) },
                    onReadiness = {}, onAcknowledge = {})
            }
        }
        composeRule.onNodeWithText(SafetyCopy.THERAPIST_NOTICE_POINTS.first()).assertIsDisplayed()
        composeRule.onAllNodesWithText(SafetyCopy.NOTICE_POINTS.first()).assertCountEquals(0)
        composeRule.onAllNodesWithText(SafetyCopy.READINESS_QUESTION).assertCountEquals(0)
        composeRule.onNodeWithTag("safetyAcknowledge").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithTag("safetyUnderstood").performScrollTo().performClick()
        composeRule.onNodeWithTag("safetyAcknowledge").assertIsEnabled()
    }

    @Test
    fun aPatientStillSeesThePatientNoticeAndReadinessQuestion() {
        composeRule.setContent {
            PhysioLensTheme {
                SafetyNoticeScreen(state = SafetyUiState(role = UserRole.PATIENT), onUnderstood = {}, onReadiness = {}, onAcknowledge = {})
            }
        }
        composeRule.onNodeWithText(SafetyCopy.NOTICE_POINTS.first()).assertIsDisplayed()
        composeRule.onNodeWithText(SafetyCopy.READINESS_QUESTION).assertIsDisplayed()
    }
}
