package com.example.physiolens.therapist

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.ui.theme.PhysioLensTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Spec 002 T015 (US1; FR-012, FR-013, FR-035, FR-036, FR-037): "Draft with AI" in the exercise
 * wizard, driven with prepared state. Publishing itself happens from My Content, which uses the
 * same `publishProblems()` list shown on the Review step; the rules refuse it too (T013).
 */
@RunWith(AndroidJUnit4::class)
class CopilotUiTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val exercise = Exercise(
        id = "e1", authorUid = "t1", authorUsername = "physio_amy", title = "Mini squat", bodyArea = "KNEE",
        demoVideoPath = "exerciseMedia/t1/e1/demo.mp4"
    )

    private val notesSent = mutableListOf<String>()
    private val draftRequests = mutableListOf<Boolean>()
    private val resolved = mutableListOf<Boolean>()

    private var setState: (ExerciseEditorState) -> Unit = {}

    private fun showWizard(initial: ExerciseEditorState, fontScale: Float? = null): () -> ExerciseEditorState {
        var state by mutableStateOf(initial)
        setState = { state = it }
        rule.setContent {
            val content: @Composable () -> Unit = {
                PhysioLensTheme {
                    ExerciseAuthoringWizard(
                        state = state,
                        onEdit = { change -> state = state.copy(exercise = state.exercise?.change()) },
                        onStep = { state = state.copy(step = it) },
                        onPickVideo = {}, onChangeNote = {}, onSave = {}, onGenerate = {}, onReviewReference = {}, onClose = {},
                        onCopilotNotes = { notesSent += it; state = state.copy(copilot = state.copilot.copy(notes = it)) },
                        onDraftWithAi = { draftRequests += it },
                        onResolveDraft = { resolved += it; state = state.copy(copilot = state.copilot.copy(pendingDraft = null)) },
                        onAiReviewed = { reviewed ->
                            state = state.copy(exercise = state.exercise?.let {
                                if (reviewed) CopilotDraft.confirmReview(it, 1_000L) else CopilotDraft.withdrawReview(it)
                            })
                        }
                    )
                }
            }
            if (fontScale == null) content()
            else CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { content() }
        }
        return { state }
    }

    @Test
    fun draftWithAiIsShownOnlyToVerifiedPhysiotherapists() {
        showWizard(ExerciseEditorState(exercise = exercise, copilot = CopilotUiState(available = false)))
        rule.onAllNodesWithTag("copilotCard").assertCountEquals(0)
        rule.onAllNodesWithTag("draftWithAi").assertCountEquals(0)
    }

    @Test
    fun aVerifiedPhysiotherapistWritesNotesAndAsksForADraft() {
        showWizard(ExerciseEditorState(exercise = exercise, copilot = CopilotUiState(available = true)))
        rule.onNodeWithTag("copilotNotes").performScrollTo().performTextInput("knee rehab, keep knees behind toes")
        rule.onNodeWithTag("draftWithAi").performScrollTo().performClick()
        rule.runOnIdle {
            assertEquals("knee rehab, keep knees behind toes", notesSent.last())
            assertEquals(listOf(false), draftRequests)
        }
    }

    @Test
    fun draftedSectionsCarryTheAiDraftLabel() {
        val drafted = CopilotDraft.apply(exercise, ExerciseTextDraft(
            purpose = "Builds strength.", instructions = listOf("Stand tall."),
            commonMistakes = listOf("Rushing."), precautions = listOf("Stop if you feel sharp pain.")
        )).first
        val state = showWizard(ExerciseEditorState(
            exercise = drafted, copilot = CopilotUiState(available = true, aiSections = CopilotSection.entries.toSet())
        ))
        rule.onNodeWithTag("aiLabel_purpose").assertTextContains("AI draft – check before use")
        rule.onNodeWithTag("wizardNext").performClick()
        rule.onNodeWithTag("aiLabel_steps").assertIsDisplayed()
        rule.onNodeWithTag("wizardNext").performClick()
        rule.onNodeWithTag("aiLabel_mistakes").assertIsDisplayed()
        rule.onNodeWithTag("aiLabel_precautions").performScrollTo().assertIsDisplayed()
        assertTrue(state().exercise!!.needsAiReview)
    }

    @Test
    fun theReviewTickRemovesTheLastThingBlockingPublishing() {
        val drafted = CopilotDraft.apply(exercise, ExerciseTextDraft(purpose = "Builds strength.", precautions = listOf("Stop if you feel sharp pain."))).first
        val state = showWizard(ExerciseEditorState(exercise = drafted, step = AuthoringStep.REVIEW, copilot = CopilotUiState(available = true)))
        rule.onNodeWithText("• ${Exercise.AI_REVIEW_PROBLEM}").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("aiReviewed").performScrollTo().assertIsOff().performClick()
        rule.onNodeWithTag("aiReviewed").assertIsOn()
        rule.onAllNodesWithText("• ${Exercise.AI_REVIEW_PROBLEM}").assertCountEquals(0)
        rule.runOnIdle {
            assertEquals(1_000L, state().exercise!!.aiReviewedAt)
            assertEquals(emptyList<String>(), state().exercise!!.publishProblems())
        }
    }

    @Test
    fun anExerciseWithoutAiTextHasNoReviewTick() {
        showWizard(ExerciseEditorState(exercise = exercise, step = AuthoringStep.REVIEW))
        rule.onAllNodesWithTag("aiReviewed").assertCountEquals(0)
    }

    @Test
    fun theTherapistIsAskedBeforeTheirTextIsReplaced() {
        val pending = ExerciseTextDraft(purpose = "Builds strength.")
        showWizard(ExerciseEditorState(
            exercise = exercise.copy(purpose = "Mine."),
            copilot = CopilotUiState(available = true, pendingDraft = pending, conflicts = setOf(CopilotSection.PURPOSE))
        ))
        rule.onNodeWithText("Replace your text?").assertIsDisplayed()
        rule.onNodeWithText("You already wrote: Purpose", substring = true).assertIsDisplayed()
        rule.onNodeWithTag("copilotKeep").performClick()
        rule.runOnIdle { assertEquals(listOf(false), resolved) }
    }

    @Test
    fun eachErrorShowsItsPlainLanguageMessageAndKeepsTheNotes() {
        val state = showWizard(ExerciseEditorState(exercise = exercise, copilot = CopilotUiState(available = true, notes = "kept")))
        for (error in listOf(CopilotError.LIMIT_REACHED, CopilotError.UNAVAILABLE, CopilotError.PERSONAL_DETAILS)) {
            val message = CopilotMessages.forError(error, resetsAt = 1_765_324_800_000L)
            rule.runOnIdle { setState(state().copy(copilot = state().copilot.copy(message = message))) }
            rule.onNodeWithTag("copilotMessage").performScrollTo().assertTextContains(message)
            rule.onNodeWithTag("copilotNotes").assertTextContains("kept", substring = true) // FR-035
        }
    }

    @Test
    fun aDateInTheNotesAsksBeforeSending() {
        showWizard(ExerciseEditorState(exercise = exercise, copilot = CopilotUiState(available = true, notes = "born 3/4/1980", dateWarning = true)))
        rule.onNodeWithTag("copilotDateWarning").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("copilotSendAnyway").performScrollTo().performClick()
        rule.runOnIdle { assertEquals(listOf(true), draftRequests) }
    }

    @Test
    fun readableAtDoubleFontSizeWithLabelsAndLargeTargets() {
        val drafted = CopilotDraft.apply(exercise, ExerciseTextDraft(purpose = "Builds strength.")).first
        showWizard(ExerciseEditorState(exercise = drafted, copilot = CopilotUiState(available = true)), fontScale = 2f)
        rule.onNodeWithTag("draftWithAi").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("wizardNext").performClick()
        rule.onNodeWithTag("wizardNext").performClick()
        rule.onNodeWithTag("wizardNext").performClick()
        rule.onNodeWithTag("wizardNext").performClick()
        rule.onNodeWithContentDescription("I have reviewed the AI-drafted text").performScrollTo()
            .assertIsDisplayed().assertHeightIsAtLeast(48.dp)
    }

    // ── Spec 002 T032: the progress note on a patient's page (FR-020 to FR-025) ──

    private fun patientLink(aiAllowed: Boolean) = TherapistLink(
        id = "t1_p1", therapistUid = "t1", patientUid = "p1", status = LinkStatus.ACTIVE,
        shared = SharedCategories(adherence = true, painTrend = true), alertsOptIn = false,
        therapistUsername = "physio_amy", patientUsername = "sam", createdAt = 1L, aiNotesAllowed = aiAllowed
    )

    private fun showPatient(state: MyPatientsState, onDraft: () -> Unit = {}, onClose: () -> Unit = {}, onEdit: (String) -> Unit = {}) =
        rule.setContent {
            PhysioLensTheme {
                PatientDetailScreen(
                    state = state, titles = emptyMap(), onBack = {}, onAssign = {}, onSaveNote = {}, onSetStatus = {},
                    onAskEnd = {}, onCancelEnd = {}, onEnd = {}, onRetrySummary = {}, onClearMessage = {},
                    onDraftNote = onDraft, onEditNote = onEdit, onCloseNote = onClose
                )
            }
        }

    @Test
    fun draftProgressNoteIsOfferedOnlyWhenThePatientAllowsAi() {
        var drafts = 0
        showPatient(MyPatientsState(loading = false, selected = patientLink(aiAllowed = true)), onDraft = { drafts++ })
        rule.onNodeWithTag("draftNote").performScrollTo().assertIsDisplayed().assertHeightIsAtLeast(48.dp).performClick()
        rule.runOnIdle { assertEquals(1, drafts) }
        rule.onAllNodesWithTag("noteNotAllowed").assertCountEquals(0)
    }

    @Test
    fun aPatientWhoHasNotAllowedAiShowsWhyAndNoButton() {
        showPatient(MyPatientsState(loading = false, selected = patientLink(aiAllowed = false)))
        rule.onNodeWithTag("noteNotAllowed").performScrollTo().assertTextContains("This patient hasn't allowed AI-assisted notes.")
        rule.onAllNodesWithTag("draftNote").assertCountEquals(0)
    }

    @Test
    fun theNoteSheetIsLabelledSaysWhatItCoversAndCanBeEditedCopiedSharedAndClosed() {
        var closed = 0
        val edits = mutableListOf<String>()
        val note = ProgressNoteUi(
            open = true, text = "Progress note, 10 Nov 2026 to 9 Dec 2026\nCovers: Adherence, Pain trend",
            covered = listOf(ShareCategory.ADHERENCE, ShareCategory.PAIN_TREND), from = "2026-11-10", to = "2026-12-09"
        )
        showPatient(MyPatientsState(loading = false, selected = patientLink(true), note = note), onClose = { closed++ }, onEdit = { edits += it })
        rule.onNodeWithTag("noteAiLabel").assertTextContains("AI draft – check before use")
        rule.onNodeWithTag("noteCovers").assertTextContains("Covers Adherence, Pain trend, 10 Nov 2026 to 9 Dec 2026.")
        rule.onNodeWithTag("noteText").performTextInput("Edited. ")
        rule.runOnIdle { assertTrue(edits.isNotEmpty()) }
        rule.onNodeWithTag("noteCopy").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("noteShare").assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        rule.onNodeWithTag("noteClose").performClick()
        rule.runOnIdle { assertEquals(1, closed) }
    }

    @Test
    fun withheldPartsAndErrorsAreSaid() {
        val note = ProgressNoteUi(open = true, text = "x", covered = listOf(ShareCategory.ADHERENCE), from = "2026-11-10", to = "2026-12-09",
            withheldMessage = CopilotMessages.WITHHELD)
        showPatient(MyPatientsState(loading = false, selected = patientLink(true), note = note))
        rule.onNodeWithTag("noteWithheld").assertTextContains(CopilotMessages.WITHHELD)
    }

    @Test
    fun aRefusedNoteShowsTheMessageAndNoSheet() {
        showPatient(MyPatientsState(loading = false, selected = patientLink(true), note = ProgressNoteUi(error = CopilotMessages.NO_ACCESS)))
        rule.onNodeWithTag("noteError").performScrollTo().assertTextContains(CopilotMessages.NO_ACCESS)
        rule.onAllNodesWithTag("noteSheet").assertCountEquals(0)
    }
}
