package com.example.physiolens.therapist

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import com.example.physiolens.exercise.PoseSkeleton
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.ExerciseDetail
import com.example.physiolens.exercise.LandmarkName
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.posedetection.PoseFrame
import com.example.physiolens.program.Program
import com.example.physiolens.ui.theme.PhysioLensTheme
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * On-screen checks for US8 (T056, T060, T062, T064, T065, T066). Screens are driven with real
 * ViewModels over in-memory backends, or with prepared state; nothing reaches Firebase.
 * Screenshots go to the app's external files folder (`ui-shots/`) for a visual check.
 */
@RunWith(AndroidJUnit4::class)
class TherapistContentUiTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private fun shot(name: String) {
        rule.waitForIdle()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        val dir = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "ui-shots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(content: @Composable () -> Unit) = rule.setContent { PhysioLensTheme { content() } }

    // ---- fakes ----

    private class Store : ContentStore {
        val docs = mutableMapOf<String, MutableMap<String, Any?>>()
        private var n = 0
        override fun newId(collection: String) = "id${++n}"
        override suspend fun get(collection: String, id: String) = docs["$collection/$id"]?.toMap()
        override suspend fun create(collection: String, id: String, data: Map<String, Any?>) { docs["$collection/$id"] = data.toMutableMap() }
        override suspend fun merge(collection: String, id: String, data: Map<String, Any?>) { docs.getOrPut("$collection/$id") { mutableMapOf() }.putAll(data) }
        override suspend fun delete(collection: String, id: String) { docs.remove("$collection/$id") }
        override suspend fun byAuthor(collection: String, authorUid: String) =
            docs.filterKeys { it.startsWith("$collection/") }.filterValues { it["authorUid"] == authorUid }.map { (k, v) -> k.substringAfter('/') to v.toMap() }
        override suspend fun publicPublished(collection: String, limit: Long) =
            docs.filterKeys { it.startsWith("$collection/") }.filterValues { it["visibility"] == "public" && it["status"] == "published" && it["hidden"] == false }
                .map { (k, v) -> k.substringAfter('/') to v.toMap() }
    }

    private class Claims(var therapist: Boolean) : TherapistClaims {
        override suspend fun isVerifiedTherapist(refresh: Boolean) = therapist
    }

    private class Backend(var record: VerificationRecord) : VerificationBackend {
        val submitted = mutableListOf<Triple<String, String, String?>>()
        override suspend fun read(uid: String) = record
        override suspend fun uploadDocument(uid: String, document: VerificationDocument) = "verification/$uid/x.pdf"
        override suspend fun submit(body: String, licenceRef: String, documentPath: String?) {
            submitted += Triple(body, licenceRef, documentPath)
            record = VerificationRecord(VerificationStatus.PENDING)
        }
    }

    // ---- T056 verification ----

    @Test
    fun verificationFormValidatesThenSendsAndShowsPending() {
        val backend = Backend(VerificationRecord(VerificationStatus.NONE))
        val vm = VerificationViewModel(backend, Claims(false))
        show {
            val state by vm.state.collectAsState()
            VerificationScreen(state, vm::setBody, vm::setLicence, {}, { vm.setDocument(null) }, vm::submit, vm::refresh, {})
        }
        rule.runOnIdle { vm.bind("t1") }
        rule.onNodeWithTag("verificationStatus").assertTextContains("Not verified yet", substring = true)
        shot("t056_verification_form")
        rule.onNodeWithTag("verificationSubmit").performScrollTo().performClick()
        rule.onNodeWithTag("verificationProblems").assertTextContains("Enter your registration body.", substring = true)
        rule.onNodeWithTag("verificationBody").performScrollTo().performTextInput("Allied Health Professions Council")
        rule.onNodeWithTag("verificationLicence").performScrollTo().performTextInput("PT-12345")
        rule.onNodeWithTag("verificationSubmit").performScrollTo().performClick()
        rule.waitUntil(5_000) { backend.submitted.isNotEmpty() }
        assertEquals(Triple("Allied Health Professions Council", "PT-12345", null), backend.submitted.single())
        rule.waitUntil(5_000) { vm.state.value.record.status == VerificationStatus.PENDING }
        rule.onNodeWithTag("verificationStatus").assertTextContains("Waiting for review", substring = true)
        rule.onNodeWithTag("verificationSubmit").assertDoesNotExist()
        shot("t056_verification_pending")
    }

    @Test
    fun aRejectionShowsTheReasonAndAllowsANewRequest() {
        val vm = VerificationViewModel(Backend(VerificationRecord(VerificationStatus.REJECTED, reviewNote = "Licence number not found")), Claims(false))
        show {
            val state by vm.state.collectAsState()
            VerificationScreen(state, vm::setBody, vm::setLicence, {}, {}, vm::submit, vm::refresh, {})
        }
        rule.runOnIdle { vm.bind("t1") }
        rule.onNodeWithTag("verificationStatus").assertTextContains("Licence number not found", substring = true)
        rule.onNodeWithTag("verificationSubmit").performScrollTo().assertIsDisplayed()
    }

    // ---- T065 My Content ----

    private val exercises = listOf(
        Exercise(id = "e1", authorUid = "t1", title = "Sit to stand", status = PublishStatus.PUBLISHED, visibility = Visibility.PUBLIC, version = 2),
        Exercise(id = "e2", authorUid = "t1", title = "Heel raise", hidden = true, hiddenReason = "suspension",
            status = PublishStatus.PUBLISHED, visibility = Visibility.PUBLIC)
    )

    @Test
    fun myContentListsItemsWithStatusWordsAndConfirmsDelete() {
        var deleted: String? = null
        show {
            MyContentScreen(
                state = MyContentState(loading = false, exercises = exercises,
                    programs = listOf(Program(id = "p1", authorUid = "t1", title = "Knee basics", durationWeeks = 4)),
                    verification = VerificationStatus.VERIFIED, verifiedClaim = true),
                onVerify = {}, onNewExercise = {}, onOpenExercise = {}, onReviewReference = {}, onPublishExercise = { _, _ -> },
                onDeleteExercise = { deleted = it.id }, onNewProgram = {}, onOpenProgram = {}, onPublishProgram = { _, _ -> },
                onDeleteProgram = {}, onRetry = {}, onDismissMessage = {}
            )
        }
        rule.onNodeWithText("Version 2").assertIsDisplayed()
        rule.onNodeWithText("Hidden: account suspended").assertIsDisplayed()
        rule.onNodeWithTag("contentSummary").assertIsDisplayed()
        shot("t065_my_content")
        rule.onNodeWithTag("moreMenu_exerciseCard_e1").performClick()
        rule.onNodeWithTag("delete_exerciseCard_e1").performClick()
        rule.onNodeWithText("Delete \"Sit to stand\"?").assertIsDisplayed()
        rule.onNodeWithTag("confirmDelete").performClick()
        rule.runOnIdle { assertEquals("e1", deleted) }
        rule.onNodeWithTag("contentTab_PROGRAMS").performClick()
        rule.onNodeWithTag("newProgram").assertIsEnabled()
        rule.onNodeWithTag("programCard_p1").assertIsDisplayed()
        rule.onNodeWithTag("newExercise").assertDoesNotExist()
        shot("t065_my_content_programs")
    }

    @Test
    fun anUnverifiedTherapistCannotStartAProgram() {
        show {
            MyContentScreen(
                state = MyContentState(loading = false, verification = VerificationStatus.PENDING, verifiedClaim = false),
                onVerify = {}, onNewExercise = {}, onOpenExercise = {}, onReviewReference = {}, onPublishExercise = { _, _ -> },
                onDeleteExercise = {}, onNewProgram = {}, onOpenProgram = {}, onPublishProgram = { _, _ -> },
                onDeleteProgram = {}, onRetry = {}, onDismissMessage = {}
            )
        }
        rule.onNodeWithTag("contentTab_PROGRAMS").performClick()
        rule.onNodeWithTag("newProgram").assertIsNotEnabled()
        rule.onNodeWithText("Verification pending", substring = true).assertIsDisplayed()
        shot("t065_my_content_unverified")
    }

    // ---- T060 wizard ----

    @Test
    fun wizardWalksTheStepsAndListsWhatPublishingNeeds() {
        var state by mutableStateOf(ExerciseEditorState(exercise = Exercise(id = "e1", authorUid = "t1", title = "", bodyArea = "KNEE")))
        show {
            ExerciseAuthoringWizard(
                state = state,
                onEdit = { change -> state = state.copy(exercise = state.exercise?.change()) },
                onStep = { state = state.copy(step = it) },
                onPickVideo = {}, onChangeNote = {}, onSave = {}, onGenerate = {}, onReviewReference = {}, onClose = {}
            )
        }
        rule.onNodeWithTag("wizardStep").assertTextContains("Step 1 of 5", substring = true)
        rule.onNodeWithTag("fieldTitle").performTextInput("Sit to stand")
        shot("t060_wizard_basics")
        rule.onNodeWithTag("wizardNext").performClick()
        rule.onNodeWithTag("steps_add").performClick()
        rule.onNodeWithTag("steps_0").performTextInput("Sit near the edge of a chair")
        rule.onNodeWithTag("wizardNext").performClick()
        rule.onNodeWithTag("precautions_add").performScrollTo().performClick()
        rule.onNodeWithTag("precautions_0").performScrollTo().performTextInput("Stop if you feel sharp pain")
        rule.onNodeWithTag("wizardNext").performClick()
        rule.onNodeWithTag("visibilityPublic").performScrollTo().performClick()
        rule.onNodeWithText("Published, it appears in every patient's exercise library.").assertIsDisplayed()
        shot("t060_wizard_demo")
        rule.onNodeWithTag("wizardNext").performClick()
        rule.onNodeWithText("• a demo video is required").assertIsDisplayed()
        rule.runOnIdle {
            val ex = state.exercise!!
            assertEquals("Sit to stand", ex.title)
            assertEquals(listOf("Sit near the edge of a chair"), ex.instructions)
            assertEquals(listOf("Stop if you feel sharp pain"), ex.precautions)
            assertEquals(Visibility.PUBLIC, ex.visibility)
        }
        shot("t060_wizard_review")
    }

    @Test
    fun editingAPublishedExerciseAsksWhatChanged() {
        show {
            ExerciseAuthoringWizard(
                state = ExerciseEditorState(exercise = Exercise(id = "e1", authorUid = "t1", title = "Squat", status = PublishStatus.PUBLISHED),
                    isNew = false, wasPublished = true, step = AuthoringStep.REVIEW),
                onEdit = {}, onStep = {}, onPickVideo = {}, onChangeNote = {}, onSave = {}, onGenerate = {}, onReviewReference = {}, onClose = {}
            )
        }
        rule.onNodeWithTag("fieldChangeNote").performScrollTo().assertIsDisplayed()
    }

    // ---- T062 reference review ----

    private fun squatFrames(): List<PoseFrame> = (0 until 330).map { i ->
        val t = i * 100L
        val cycle = 3_000L
        val knee = if (t < 1_000 || t >= 31_000) 170.0 else {
            val u = (t - 1_000) % cycle
            170.0 - 80.0 * (1 - cos(2 * PI * u / cycle)) / 2
        }
        val v = MutableList(LandmarkName.COUNT * LandmarkName.STRIDE) { 0f }
        fun put(n: LandmarkName, x: Float, y: Float) { val b = n.ordinal * 4; v[b] = x; v[b + 1] = y; v[b + 3] = 0.95f }
        val r = Math.toRadians(knee)
        put(LandmarkName.LEFT_HIP, 0.45f, 0.5f); put(LandmarkName.LEFT_KNEE, 0.45f, 0.65f)
        put(LandmarkName.LEFT_ANKLE, 0.45f + (0.15 * sin(r)).toFloat(), 0.65f - (0.15 * cos(r)).toFloat())
        PoseFrame(t, v)
    }

    /** A standing figure for the person cards; [shift] moves it sideways so two people differ. */
    private fun standing(shift: Float): List<Float> {
        val v = MutableList(LandmarkName.COUNT * LandmarkName.STRIDE) { 0f }
        fun put(n: LandmarkName, x: Float, y: Float) { val b = n.ordinal * 4; v[b] = x + shift; v[b + 1] = y; v[b + 3] = 0.95f }
        put(LandmarkName.NOSE, 0.5f, 0.12f)
        put(LandmarkName.LEFT_SHOULDER, 0.4f, 0.25f); put(LandmarkName.RIGHT_SHOULDER, 0.6f, 0.25f)
        put(LandmarkName.LEFT_ELBOW, 0.34f, 0.40f); put(LandmarkName.RIGHT_ELBOW, 0.66f, 0.40f)
        put(LandmarkName.LEFT_WRIST, 0.32f, 0.54f); put(LandmarkName.RIGHT_WRIST, 0.68f, 0.54f)
        put(LandmarkName.LEFT_HIP, 0.44f, 0.55f); put(LandmarkName.RIGHT_HIP, 0.56f, 0.55f)
        put(LandmarkName.LEFT_KNEE, 0.44f, 0.74f); put(LandmarkName.RIGHT_KNEE, 0.56f, 0.74f)
        put(LandmarkName.LEFT_ANKLE, 0.44f, 0.92f); put(LandmarkName.RIGHT_ANKLE, 0.56f, 0.92f)
        return v.toList()
    }

    @Test
    fun aDemoWithAHelperAsksWhoThePatientIsAndReportsTheChoice() {
        val proposal = (ReferenceProposer.propose(squatFrames()) as ProposalResult.Proposed).proposal
        val people = listOf(
            DemoPerson("p1", "Person 1", 33, PoseSkeleton.fitToUnitBox(standing(0f))),
            DemoPerson("p2", "Person 2", 21, PoseSkeleton.fitToUnitBox(standing(0.1f)))
        )
        var state by mutableStateOf(ReferenceReviewState(analysis = AnalysisState.READY, proposal = proposal,
            model = proposal.repModel, previewReps = proposal.previewReps, people = people, chosenPersonId = "p1", peopleFound = 2))
        var picked: String? = null
        show {
            ReferenceReviewScreen("Sit to stand", state, onAdjust = {}, onChooseJoint = {},
                onChoosePerson = { picked = it; state = state.copy(chosenPersonId = it) },
                onRuleCue = { _, _ -> }, onRuleRange = { _, _, _ -> }, onRemoveRule = {}, onHumanCount = {},
                onCameraHint = {}, onApprove = {}, onTimerOnly = {}, onBack = {})
        }
        rule.onNodeWithTag("peopleFound").assertTextContains("2 people found", substring = true)
        rule.onNodeWithTag("demoPeople").assertIsDisplayed()
        rule.onNodeWithText("Who is the patient?").assertIsDisplayed()
        rule.onNodeWithTag("personCard_p1").assertIsSelected()
        rule.onNodeWithTag("personCard_p2").assertIsNotSelected()
        shot("demo_people_picker")
        rule.onNodeWithTag("personCard_p2").performClick()
        rule.runOnIdle { assertEquals("p2", picked) }
        rule.onNodeWithTag("personCard_p2").assertIsSelected()
        rule.onNodeWithTag("personCard_p1").assertIsNotSelected()
    }

    @Test
    fun aDemoWithOnePersonShowsNoPicker() {
        val proposal = (ReferenceProposer.propose(squatFrames()) as ProposalResult.Proposed).proposal
        show {
            ReferenceReviewScreen("Sit to stand", ReferenceReviewState(analysis = AnalysisState.READY, proposal = proposal,
                model = proposal.repModel, previewReps = proposal.previewReps, peopleFound = 1),
                onAdjust = {}, onChooseJoint = {}, onRuleCue = { _, _ -> }, onRuleRange = { _, _, _ -> }, onRemoveRule = {},
                onHumanCount = {}, onCameraHint = {}, onApprove = {}, onTimerOnly = {}, onBack = {})
        }
        rule.onNodeWithTag("peopleFound").assertTextContains("1 person found", substring = true)
        rule.onAllNodesWithTag("demoPeople").assertCountEquals(0)
    }

    @Test
    fun approvalNeedsTenHumanCountedRepsWithinTenPercent() {
        val proposal = (ReferenceProposer.propose(squatFrames()) as ProposalResult.Proposed).proposal
        var state by mutableStateOf(ReferenceReviewState(analysis = AnalysisState.READY, proposal = proposal,
            model = proposal.repModel, previewReps = proposal.previewReps))
        var timerOnly = false
        show {
            ReferenceReviewScreen("Sit to stand", state, onAdjust = {}, onChooseJoint = {}, onRuleCue = { _, _ -> },
                onRuleRange = { _, _, _ -> }, onRemoveRule = {}, onHumanCount = { state = state.copy(humanCount = it) },
                onCameraHint = {}, onApprove = {}, onTimerOnly = { timerOnly = true }, onBack = {})
        }
        rule.onNodeWithTag("previewReps").assertTextContains("counts 10 repetitions", substring = true)
        rule.onNodeWithTag("approveReference").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("humanCount").performScrollTo().performTextInput("0")
        rule.onNodeWithTag("approvalVerdict").assertTextContains("at least 1", substring = true)
        rule.onNodeWithTag("approveReference").assertIsNotEnabled()
        // Below 10 repetitions the counts must match exactly: the app counts 10, so 9 is not enough.
        rule.onNodeWithTag("humanCount").performTextReplacement("9")
        rule.onNodeWithTag("approvalVerdict").assertTextContains("match exactly", substring = true)
        rule.onNodeWithTag("approveReference").assertIsNotEnabled()
        rule.onNodeWithTag("humanCount").performTextReplacement("13")
        rule.onNodeWithTag("approvalVerdict").assertTextContains("more than 10%", substring = true)
        rule.onNodeWithTag("humanCount").performTextReplacement("10")
        rule.onNodeWithTag("approveReference").performScrollTo().assertIsEnabled()
        shot("t062_reference_review")
        rule.onNodeWithTag("timerOnly").performScrollTo().performClick()
        rule.runOnIdle { assertTrue(timerOnly) }
    }

    // ---- T154 choose the joint, edit and remove form checks ----

    /** Lying knee hug: right hip 175 -> 70, left elbow 170 -> 40 (moves more), left leg still. */
    private fun kneeHugFrames(): List<PoseFrame> = (0 until 320).map { i ->
        val t = i * 100L
        fun smooth(rest: Double, peak: Double) = if (t < 1_000) rest else rest + (peak - rest) * (1 - cos(2 * PI * ((t - 1_000) % 3_000) / 3_000)) / 2
        fun rot(ax: Double, ay: Double, bx: Double, by: Double, deg: Double, len: Double): Pair<Double, Double> {
            val r = Math.atan2(ay - by, ax - bx) - Math.toRadians(deg)
            return (bx + len * cos(r)) to (by + len * sin(r))
        }
        val p = mutableMapOf<LandmarkName, Pair<Double, Double>>()
        p[LandmarkName.RIGHT_SHOULDER] = 0.75 to 0.55; p[LandmarkName.LEFT_SHOULDER] = 0.75 to 0.56
        p[LandmarkName.RIGHT_HIP] = 0.45 to 0.55; p[LandmarkName.LEFT_HIP] = 0.45 to 0.56
        val knee = rot(0.75, 0.55, 0.45, 0.55, smooth(175.0, 70.0), 0.18)
        p[LandmarkName.RIGHT_KNEE] = knee
        p[LandmarkName.RIGHT_ANKLE] = rot(0.45, 0.55, knee.first, knee.second, smooth(165.0, 60.0), 0.18)
        val lKnee = rot(0.75, 0.56, 0.45, 0.56, 176.0, 0.18)
        p[LandmarkName.LEFT_KNEE] = lKnee
        p[LandmarkName.LEFT_ANKLE] = rot(0.45, 0.56, lKnee.first, lKnee.second, 177.0, 0.18)
        val elbow = rot(0.45, 0.56, 0.75, 0.56, 40.0, 0.14)
        p[LandmarkName.LEFT_ELBOW] = elbow
        p[LandmarkName.LEFT_WRIST] = rot(0.75, 0.56, elbow.first, elbow.second, smooth(170.0, 40.0), 0.13)
        val v = MutableList(LandmarkName.COUNT * LandmarkName.STRIDE) { 0f }
        for (n in LandmarkName.entries) {
            val b = n.ordinal * 4; val q = p[n]
            v[b] = (q?.first ?: 0.5).toFloat(); v[b + 1] = (q?.second ?: 0.5).toFloat(); v[b + 3] = if (q != null) 0.95f else 0.2f
        }
        PoseFrame(t, v)
    }

    @Test
    fun therapistChoosesTheHipThenEditsAndRemovesAFormCheck() {
        val first = (ReferenceProposer.propose(kneeHugFrames()) as ProposalResult.Proposed).proposal
        var state by mutableStateOf(ReferenceReviewState(analysis = AnalysisState.READY, proposal = first,
            model = first.repModel, previewReps = first.previewReps, rules = first.formRules))
        show {
            ReferenceReviewScreen("Lying knee to chest", state, onAdjust = {},
                onChooseJoint = { j -> state.proposal?.withPrimary(j)?.let { n ->
                    state = state.copy(proposal = n, model = n.repModel, previewReps = n.previewReps, rules = n.formRules) } },
                onRuleCue = { id, t -> state = state.copy(rules = state.rules.map { if (it.id == id) it.copy(cue = t) else it }) },
                onRuleRange = { _, _, _ -> },
                onRemoveRule = { id -> state = state.copy(rules = RuleEdits.remove(state.rules, id)) },
                onHumanCount = { state = state.copy(humanCount = it) }, onCameraHint = {}, onApprove = {}, onTimerOnly = {}, onBack = {})
        }
        rule.onNodeWithTag("primaryJoint").assertTextContains("Left elbow", substring = true)
        val ruleId = state.rules.single().id
        rule.onNodeWithTag("ruleCue_$ruleId").performScrollTo().performTextReplacement("Keep your other leg flat")
        rule.runOnIdle { assertEquals("Keep your other leg flat", state.rules.single().cue) }
        rule.onNodeWithTag("removeRule_$ruleId").performScrollTo().performClick()
        rule.onNodeWithTag("noRules").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("joint_RIGHT_HIP").performScrollTo().performClick()
        rule.onNodeWithTag("primaryJoint").performScrollTo().assertTextContains("Right hip", substring = true)
        rule.onNodeWithTag("previewReps").performScrollTo().assertTextContains("counts 10 repetitions", substring = true)
        rule.onNodeWithTag("humanCount").performScrollTo().performTextInput("10")
        rule.onNodeWithTag("approveReference").performScrollTo().assertIsEnabled()
        shot("t154_joint_choice")
    }

    // ---- T064 program builder ----

    @Test
    fun programBuilderAddsAnExerciseWithTargetsAndSaves() {
        val store = Store()
        store.docs["exercises/e1"] = ExerciseMapper.toMap(
            Exercise(id = "e1", authorUid = "t1", title = "Sit to stand", status = PublishStatus.PUBLISHED, version = 2), forCreate = true
        ).toMutableMap()
        val vm = ProgramBuilderViewModel(ProgramRepository(store, Claims(true)) { 1_000L })
        show {
            val state by vm.state.collectAsState()
            ProgramBuilderScreen(state, vm::edit, vm::setDuration, vm::selectWeek, vm::copyPreviousWeek, vm::addDay, vm::removeDay,
                vm::toggleRestDay, vm::addItem, vm::removeItem, vm::updateItem, vm::setChangeNote, vm::save, {})
        }
        rule.runOnIdle { vm.bind("t1", "physio_amy", null) }
        rule.waitUntil(5_000) { vm.state.value.program != null }
        rule.onNodeWithTag("programTitle").performTextInput("Knee basics")
        rule.onNodeWithTag("addItem_0").performScrollTo().performClick()
        rule.onNodeWithTag("pick_e1").performClick()
        rule.onNodeWithContentDescription("More Sets").performScrollTo().performClick()
        rule.onNodeWithText("Sun").performScrollTo().performClick()
        shot("t064_program_builder")
        rule.onNodeWithTag("saveProgram").performClick()
        rule.waitUntil(5_000) { store.docs.keys.any { it.startsWith("programs/") } }
        val saved = ProgramMapper.fromMap("x", store.docs.entries.first { it.key.startsWith("programs/") }.value)!!
        assertEquals("Knee basics", saved.title)
        val item = saved.weeks[0].days[0].items.single()
        assertEquals("e1", item.exerciseId)
        assertEquals(2, item.exerciseVersion)
        assertEquals(3, item.sets)
        assertEquals(listOf(6), saved.weeks[0].restDays)
    }

    // ---- T066 change note on the patient's exercise page ----

    @Test
    fun patientSeesWhatChangedSinceTheyLastDidTheExercise() {
        var notice by mutableStateOf<String?>("Added a precaution about knee pain")
        show {
            ExerciseDetail(
                exercise = Exercise(id = "e1", authorUid = "t1", authorUsername = "physio_amy", title = "Sit to stand",
                    precautions = listOf("Stop if you feel sharp pain"), version = 2),
                changeNotice = notice, onLive = {}, onTimer = {}, onBack = {}
            )
        }
        rule.onNodeWithTag("exerciseChangeNotice").assertTextContains("Added a precaution about knee pain", substring = true)
        rule.onNodeWithText("By physio_amy, physiotherapist").assertIsDisplayed()
        shot("t066_change_notice")
        notice = null
        rule.onNodeWithTag("exerciseChangeNotice").assertDoesNotExist()
    }
}
