package com.example.physiolens.therapist

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.program.Program
import com.example.physiolens.program.ProgramDay
import com.example.physiolens.program.ProgramItem
import com.example.physiolens.program.ProgramWeek
import com.example.physiolens.ui.theme.PhysioLensTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T081: a patient links with a code and chooses what is shared; the therapist sees only that and
 * assigns a program (FR-100 to FR-105). The real view models and repository run against an
 * in-memory store; the screens are the ones the app shows.
 */
@RunWith(AndroidJUnit4::class)
class LinkAssignTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class MemoryLinks : LinkStore {
        val links = linkedMapOf<String, MutableMap<String, Any?>>()
        val invites = mutableMapOf<String, Map<String, Any?>>()
        val accepted = mutableListOf<Triple<String, Map<String, Boolean>, Boolean>>()
        val acceptedAiNotes = mutableListOf<Boolean>()

        override suspend fun linksWhere(field: String, uid: String) = links.filterValues { it[field] == uid }.map { (k, v) -> k to v.toMap() }
        override suspend fun invite(code: String) = invites[code]
        override suspend fun summary(linkId: String): Map<String, Any?>? = null
        override suspend fun updateLink(linkId: String, fields: Map<String, Any?>) { links[linkId]?.putAll(fields) }
        override suspend fun createInvite() = "ABCD2345" to System.currentTimeMillis() + 86_400_000L
        override suspend fun acceptLink(code: String, shared: Map<String, Boolean>, alertsOptIn: Boolean, aiNotesAllowed: Boolean): String {
            accepted += Triple(code, shared, alertsOptIn)
            acceptedAiNotes += aiNotesAllowed
            links["t1_p1"] = mutableMapOf(
                "therapistUid" to "t1", "patientUid" to "p1", "status" to "active", "sharedCategories" to shared,
                "alertsOptIn" to alertsOptIn, "aiNotesAllowed" to aiNotesAllowed, "createdAt" to 1L,
                "therapistUsername" to "physio_amy", "patientUsername" to "sam"
            )
            return "t1_p1"
        }
        override suspend fun assign(data: Map<String, Any?>) = "enr1"
        override suspend fun updateAssignment(data: Map<String, Any?>) = Unit
    }

    private fun patientScreen(vm: PatientLinkViewModel) = composeRule.setContent {
        PhysioLensTheme {
            val state by vm.state.collectAsState()
            PatientLinkScreen(
                state = state, onStartAccepting = vm::startAccepting, onCancelAccepting = vm::cancelAccepting,
                onCodeChange = vm::setCode, onLookUp = vm::lookUp, onScan = {}, onChoice = vm::setChoice,
                onAlertsChoice = vm::setAlertsChoice, onAccept = vm::accept, onShared = vm::setShared,
                onAlerts = vm::setAlerts, onAskEnd = vm::askEnd, onCancelEnd = vm::cancelEnd,
                onConfirmEnd = vm::confirmEnd, onRetry = vm::load, onClearMessage = vm::clearMessage,
                onAiChoice = vm::setAiChoice, onAiNotes = vm::setAiNotes
            )
        }
    }

    @Test
    fun aPatientLinksSharesOnlyWhatTheyTurnOnAndCanEndTheLink() {
        val store = MemoryLinks()
        store.invites["ABCD2345"] = mapOf("therapistUsername" to "physio_amy", "expiresAt" to System.currentTimeMillis() + 3_600_000L)
        val vm = PatientLinkViewModel(LinkRepository(store))
        vm.bind("p1")
        patientScreen(vm)

        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTagCount("noLinks") > 0 }
        composeRule.onNodeWithTag("linkWithTherapist").performClick()
        composeRule.onNodeWithTag("linkCodeField").performTextInput("abcd2345")
        composeRule.onNodeWithTag("linkLookUp").performClick()

        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTagCount("previewTherapist") > 0 }
        composeRule.onNodeWithTag("previewTherapist").assertTextContains("@physio_amy", substring = true)
        // Everything starts off.
        for (c in ShareCategory.entries) {
            composeRule.onNodeWithTag("choice_${c.wire}").performScrollTo().assertIsDisplayed()
        }
        composeRule.onNodeWithTag("choice_adherence").performClick()
        composeRule.onNodeWithTag("linkAccept").performScrollTo().performClick()

        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTagCount("link_t1_p1") > 0 }
        val (code, shared, alerts) = store.accepted.single()
        assertEquals("ABCD2345", code)
        assertEquals(true, shared["adherence"])
        assertEquals(false, shared["painTrend"])
        assertEquals(false, shared["formQuality"])
        assertEquals(false, shared["sessionHistory"])
        assertFalse(alerts)

        // Ending the link asks first, then removes it.
        composeRule.onNodeWithTag("endLink_t1_p1").performScrollTo().performClick()
        composeRule.onNodeWithTag("confirmEndLink").performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTagCount("noLinks") > 0 }
        assertEquals("ended", store.links["t1_p1"]!!["status"])
    }

    @Test
    fun aTherapistSeesOnlyTheCategoriesThePatientShares() {
        val link = TherapistLink(
            id = "t1_p1", therapistUid = "t1", patientUid = "p1", status = LinkStatus.ACTIVE,
            shared = SharedCategories(adherence = true), alertsOptIn = false,
            therapistUsername = "physio_amy", patientUsername = "sam", createdAt = 1L, assignment = null
        )
        val summary = PatientSummary(adherence = AdherenceSummary(plannedDays = 10, completedDays = 7, streak = 3))
        composeRule.setContent {
            PhysioLensTheme {
                PatientDetailScreen(
                    state = MyPatientsState(loading = false, links = listOf(link), selected = link, summary = summary),
                    titles = emptyMap(), onBack = {}, onAssign = {}, onSaveNote = {}, onSetStatus = {},
                    onAskEnd = {}, onCancelEnd = {}, onEnd = {}, onRetrySummary = {}, onClearMessage = {}
                )
            }
        }
        composeRule.onNodeWithTag("summaryAdherence").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Completed 7 of 10 planned days").assertIsDisplayed()
        composeRule.onNodeWithTag("summaryPain").assertDoesNotExist()
        composeRule.onNodeWithTag("summaryForm").assertDoesNotExist()
        composeRule.onNodeWithTag("summarySessions").assertDoesNotExist()
        composeRule.onNodeWithTag("adherenceBar").assertIsDisplayed()
        // The page no longer lists what the patient shares, and the name is shown without an "@".
        composeRule.onNodeWithTag("sharing_painTrend").assertDoesNotExist()
        composeRule.onNodeWithTag("sharing_adherence").assertDoesNotExist()
        composeRule.onNodeWithTag("sharing_alerts").assertDoesNotExist()
        composeRule.onNodeWithText("What sam shares").assertDoesNotExist()
        composeRule.onNodeWithText("sam").assertIsDisplayed()
        composeRule.onNodeWithText("@sam").assertDoesNotExist()
    }

    @Test
    fun aTherapistSeesGraphsAnAdherenceBarAndSessionsByNameWithDateAndTime() {
        val link = TherapistLink(
            id = "t1_p1", therapistUid = "t1", patientUid = "p1", status = LinkStatus.ACTIVE,
            shared = SharedCategories(adherence = true, painTrend = true, formQuality = true, sessionHistory = true), alertsOptIn = false,
            therapistUsername = "physio_amy", patientUsername = "sam", createdAt = 1L, assignment = null, aiNotesAllowed = true
        )
        val summary = PatientSummary(
            adherence = AdherenceSummary(plannedDays = 10, completedDays = 7, streak = 3),
            painTrend = listOf(PainPoint("2026-12-06", 3), PainPoint("2026-12-07", 5), PainPoint("2026-12-08", 2)),
            formQuality = listOf(FormPoint("2026-12-06", 0.6), FormPoint("2026-12-07", 0.8)),
            recentSessions = listOf(SessionRow("2026-12-08", "e1", 3, 3, mode = "live", time = "14:30"))
        )
        composeRule.setContent {
            PhysioLensTheme {
                PatientDetailScreen(
                    state = MyPatientsState(loading = false, links = listOf(link), selected = link, summary = summary),
                    titles = mapOf("e1" to "Squat"), onBack = {}, onAssign = {}, onSaveNote = {}, onSetStatus = {},
                    onAskEnd = {}, onCancelEnd = {}, onEnd = {}, onRetrySummary = {}, onClearMessage = {}
                )
            }
        }
        composeRule.onNodeWithTag("adherenceBar").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("painChart").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("formChart").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("8 Dec, 14:30: Squat").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("reps with good form", substring = true).assertDoesNotExist()
        // AI notes are available without the patient having been asked again.
        composeRule.onNodeWithTag("noteNotAllowed").assertDoesNotExist()
        composeRule.onNodeWithTag("draftNote").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aTherapistAdjustsAProgramForOnePatientAndAssignsIt() {
        val program = Program(
            id = "pg", authorUid = "t1", title = "Knee basics", durationWeeks = 1, bodyArea = "KNEE",
            weeks = listOf(ProgramWeek(listOf(ProgramDay(listOf(ProgramItem("e1", 1, sets = 2, reps = 10)))), restDays = listOf(6)))
        )
        val sets = mutableListOf<Int>()
        var assigned = false
        var state = AssignState(loading = false, programs = listOf(program), program = program, titles = mapOf("e1" to "Heel slide"))
        composeRule.setContent {
            PhysioLensTheme {
                AssignProgramScreen(
                    state = state, patientName = "@sam", onBack = {}, onChoose = {}, onBackToList = {},
                    onSets = { _, _, _, d -> sets += d }, onReps = { _, _, _, _ -> }, onToggleRest = { _, _ -> },
                    onNote = {}, onStartOffset = {}, onAssign = { assigned = true }, onRetry = {}, onClearMessage = {}
                )
            }
        }
        composeRule.onNodeWithText("Heel slide").assertIsDisplayed()
        composeRule.onNodeWithTag("sets_0_0_e1_plus").performScrollTo().performClick()
        assertEquals(listOf(1), sets)
        composeRule.onNodeWithText("Changes here apply to this patient only. Your program stays as you wrote it.").assertIsDisplayed()
        composeRule.onNodeWithTag("assignConfirm").performScrollTo().performClick()
        assertTrue(assigned)
    }

    @Test
    fun aTherapistSeesTheInviteCodeAndQrAndOnlyLinkedPatients() {
        val link = TherapistLink(
            id = "t1_p1", therapistUid = "t1", patientUid = "p1", status = LinkStatus.ACTIVE,
            shared = SharedCategories(adherence = true), alertsOptIn = false,
            therapistUsername = "physio_amy", patientUsername = "sam", createdAt = 1L
        )
        var opened: String? = null
        composeRule.setContent {
            PhysioLensTheme {
                MyPatientsScreen(
                    state = MyPatientsState(loading = false, links = listOf(link), invite = InviteInfo("ABCD2345", System.currentTimeMillis() + 86_400_000L)),
                    onInvite = {}, onCloseInvite = {}, onShareInvite = {}, onOpen = { opened = it.id }, onRetry = {}, onClearMessage = {}
                )
            }
        }
        composeRule.onNodeWithTag("inviteCode").assertTextEquals("ABCD-2345")
        composeRule.onNodeWithTag("inviteQr").assertIsDisplayed()
        composeRule.onNodeWithTag("patient_t1_p1").performScrollTo().performClick()
        assertEquals("t1_p1", opened)
    }

    // ── Spec 002 T026: AI-assisted notes (FR-026, FR-027) ──

    @Test
    fun aiNotesAreOnByDefaultWhenSomethingIsSharedExplainedAndCanBeTurnedOff() {
        val store = MemoryLinks()
        store.invites["ABCD2345"] = mapOf("therapistUsername" to "physio_amy", "expiresAt" to System.currentTimeMillis() + 3_600_000L)
        val vm = PatientLinkViewModel(LinkRepository(store))
        vm.bind("p1")
        patientScreen(vm)

        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTagCount("noLinks") > 0 }
        composeRule.onNodeWithTag("linkWithTherapist").performClick()
        composeRule.onNodeWithTag("linkCodeField").performTextInput("ABCD2345")
        composeRule.onNodeWithTag("linkLookUp").performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTagCount("previewTherapist") > 0 }

        // Off and unavailable while nothing is shared; explained.
        composeRule.onNodeWithTag("choice_ai").performScrollTo().assertIsOff().assertIsNotEnabled()
        composeRule.onNodeWithText(AiNotesConsent.EXPLANATION).assertIsDisplayed()
        composeRule.onNodeWithTag("choice_ai_hint").assertTextEquals(AiNotesConsent.NEEDS_SHARING)

        composeRule.onNodeWithTag("choice_painTrend").performScrollTo().performClick()
        composeRule.onNodeWithTag("choice_ai").performScrollTo().assertIsEnabled().assertIsOn() // on without being touched

        // Turning off the only shared category turns AI-assisted notes off too.
        composeRule.onNodeWithTag("choice_painTrend").performScrollTo().performClick()
        composeRule.onNodeWithTag("choice_ai").performScrollTo().assertIsOff().assertIsNotEnabled()

        composeRule.onNodeWithTag("choice_painTrend").performScrollTo().performClick()
        composeRule.onNodeWithTag("choice_ai").performScrollTo().assertIsOn() // the patient's setting comes back
        composeRule.onNodeWithTag("linkAccept").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTagCount("link_t1_p1") > 0 }
        assertEquals(listOf(true), store.acceptedAiNotes)
        composeRule.onNodeWithTag("ai_t1_p1").performScrollTo().assertIsOn().assertIsEnabled()
    }

    @Test
    fun aPatientChangesAiNotesInTheLinkSettings() {
        val store = MemoryLinks()
        store.links["t1_p1"] = mutableMapOf(
            "therapistUid" to "t1", "patientUid" to "p1", "status" to "active",
            "sharedCategories" to mapOf("adherence" to true, "painTrend" to false, "formQuality" to false, "sessionHistory" to false),
            "alertsOptIn" to false, "aiNotesAllowed" to false, "createdAt" to 1L, "therapistUsername" to "physio_amy", "patientUsername" to "sam"
        )
        val vm = PatientLinkViewModel(LinkRepository(store))
        vm.bind("p1")
        patientScreen(vm)
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTagCount("link_t1_p1") > 0 }

        composeRule.onNodeWithTag("ai_t1_p1").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { store.links["t1_p1"]!!["aiNotesAllowed"] == true }
        composeRule.onNodeWithTag("ai_t1_p1").assertIsOn()

        // Turning off the only shared category turns AI-assisted notes off in the same write.
        composeRule.onNodeWithTag("share_adherence_t1_p1").performScrollTo().performClick()
        composeRule.waitUntil(5_000) { store.links["t1_p1"]!!["aiNotesAllowed"] == false }
        composeRule.onNodeWithTag("ai_t1_p1").performScrollTo().assertIsOff().assertIsNotEnabled()
        composeRule.onNodeWithTag("ai_t1_p1_hint").assertIsDisplayed()
    }

    private fun androidx.compose.ui.test.junit4.AndroidComposeTestRule<*, *>.onAllNodesWithTagCount(tag: String): Int =
        onAllNodesWithTag(tag).fetchSemanticsNodes().size
}
