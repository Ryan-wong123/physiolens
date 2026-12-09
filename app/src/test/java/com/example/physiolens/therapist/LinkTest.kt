package com.example.physiolens.therapist

import com.example.physiolens.program.Program
import com.example.physiolens.program.ProgramDay
import com.example.physiolens.program.ProgramItem
import com.example.physiolens.program.ProgramWeek
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** In-memory [LinkStore]. */
class FakeLinkStore : LinkStore {
    val links = mutableMapOf<String, MutableMap<String, Any?>>()
    val invites = mutableMapOf<String, Map<String, Any?>>()
    val summaries = mutableMapOf<String, Map<String, Any?>>()
    val updates = mutableListOf<Pair<String, Map<String, Any?>>>()
    val assigned = mutableListOf<Map<String, Any?>>()
    val assignmentUpdates = mutableListOf<Map<String, Any?>>()
    val accepted = mutableListOf<Triple<String, Map<String, Boolean>, Boolean>>()
    val acceptedAiNotes = mutableListOf<Boolean>()
    var failure: LinkFailure? = null

    private fun maybeFail() {
        failure?.let { failure = null; throw LinkBackendException(it) }
    }

    override suspend fun linksWhere(field: String, uid: String): List<Pair<String, Map<String, Any?>>> {
        maybeFail()
        return links.filterValues { it[field] == uid }.map { (k, v) -> k to v.toMap() }
    }

    override suspend fun invite(code: String): Map<String, Any?>? { maybeFail(); return invites[code] }
    override suspend fun summary(linkId: String): Map<String, Any?>? { maybeFail(); return summaries[linkId] }

    override suspend fun updateLink(linkId: String, fields: Map<String, Any?>) {
        maybeFail()
        updates += linkId to fields
        links[linkId]?.putAll(fields)
    }

    override suspend fun createInvite(): Pair<String, Long> { maybeFail(); return "ABCD2345" to 9_000L }

    override suspend fun acceptLink(code: String, shared: Map<String, Boolean>, alertsOptIn: Boolean, aiNotesAllowed: Boolean): String {
        maybeFail()
        accepted += Triple(code, shared, alertsOptIn)
        acceptedAiNotes += aiNotesAllowed
        return "t1_p1"
    }

    override suspend fun assign(data: Map<String, Any?>): String { maybeFail(); assigned += data; return "enr1" }
    override suspend fun updateAssignment(data: Map<String, Any?>) { maybeFail(); assignmentUpdates += data }
}

private fun linkDoc(
    therapist: String = "t1", patient: String = "p1", status: String = "active",
    shared: Map<String, Boolean> = emptyMap(), alerts: Boolean = false, createdAt: Long = 1L,
    assignment: Map<String, Any?>? = null
): MutableMap<String, Any?> = mutableMapOf<String, Any?>(
    "therapistUid" to therapist, "patientUid" to patient, "status" to status,
    "sharedCategories" to shared, "alertsOptIn" to alerts, "createdAt" to createdAt,
    "therapistUsername" to "physio_amy", "patientUsername" to "sam"
).also { if (assignment != null) it["assignment"] = assignment }

/** T080: link codes, mapping and the repository (FR-100 to FR-105). */
class LinkRepositoryTest {

    private val store = FakeLinkStore()
    private var now = 1_000L
    private val repo = LinkRepository(store) { now }

    @Test
    fun codesAreNormalisedAndMisreadCharactersRejected() {
        assertEquals("ABCD2345", LinkCodes.normalise(" abcd-2345 "))
        assertNull(LinkCodes.normalise("ABCD234"))
        assertNull(LinkCodes.normalise("ABCD234O")) // O is not in the alphabet
        assertNull(LinkCodes.normalise(null))
        assertEquals("ABCD-2345", LinkCodes.display("ABCD2345"))
    }

    @Test
    fun scannedCodesAcceptTheQrFormAndALinkButNothingElse() {
        assertEquals("ABCD2345", LinkCodes.fromScanned("physiolens-link:ABCD2345"))
        assertEquals("ABCD2345", LinkCodes.fromScanned("https://example.com/link/abcd2345"))
        assertEquals("ABCD2345", LinkCodes.fromScanned("ABCD2345"))
        assertNull(LinkCodes.fromScanned("https://example.com/hello"))
        assertNull(LinkCodes.fromScanned(null))
        assertEquals("physiolens-link:ABCD2345", LinkCodes.qrText("ABCD2345"))
    }

    @Test
    fun sharingDefaultsToNothingAndAnUnknownDocumentIsIgnored() {
        assertFalse(SharedCategories().any)
        assertFalse(LinkMapper.shared(null).any)
        assertFalse(LinkMapper.shared(mapOf("adherence" to "yes")).adherence)
        assertNull(LinkMapper.link("x", mapOf("status" to "active")))
    }

    @Test
    fun linksListActiveFirstAndEndedOnesAreNotActive() = runTest {
        store.links["t1_p1"] = linkDoc(status = "ended", createdAt = 9L)
        store.links["t2_p1"] = linkDoc(therapist = "t2", createdAt = 1L)
        val r = repo.patientLinks("p1") as LinkResult.Ok
        assertEquals(listOf("t2_p1", "t1_p1"), r.value.map { it.id })
        assertEquals(listOf(true, false), r.value.map { it.isActive })
    }

    @Test
    fun theAssignmentPointerIsReadFromTheLink() = runTest {
        store.links["t1_p1"] = linkDoc(
            assignment = mapOf("enrollmentId" to "e1", "programId" to "pg", "programTitle" to "Knee", "startDate" to "2026-12-08", "status" to "paused", "assignmentVersion" to 2L, "note" to "Slowly")
        )
        val a = (repo.therapistLinks("t1") as LinkResult.Ok).value.single().assignment!!
        assertEquals("Knee", a.programTitle)
        assertTrue(a.isOpen)
        assertEquals(2, a.assignmentVersion)
    }

    @Test
    fun previewTellsWhoTheCodeIsFromAndWhyAnUnusableOneFails() = runTest {
        store.invites["ABCD2345"] = mapOf("therapistUsername" to "physio_amy", "expiresAt" to 5_000L)
        assertEquals(InvitePreview("ABCD2345", "physio_amy"), (repo.preview("abcd-2345") as LinkResult.Ok).value)
        assertEquals(LinkResult.Invalid, repo.preview("nope"))
        assertEquals(LinkResult.NotFound, repo.preview("ZZZZ2222"))
        store.invites["USED2222"] = mapOf("expiresAt" to 5_000L, "usedBy" to "p9")
        assertEquals(LinkResult.Expired, repo.preview("USED2222"))
        now = 6_000L
        assertEquals(LinkResult.Expired, repo.preview("ABCD2345"))
    }

    @Test
    fun acceptSendsTheNormalisedCodeAndTheChoicesAsTheyAre() = runTest {
        val r = repo.accept("abcd-2345", SharedCategories(adherence = true), alertsOptIn = false)
        assertEquals("t1_p1", (r as LinkResult.Ok).value)
        val (code, shared, alerts) = store.accepted.single()
        assertEquals("ABCD2345", code)
        assertEquals(mapOf("adherence" to true, "painTrend" to false, "formQuality" to false, "sessionHistory" to false), shared)
        assertFalse(alerts)
        assertEquals(LinkResult.Invalid, repo.accept("bad", SharedCategories(), false))
        assertEquals(1, store.accepted.size)
    }

    @Test
    fun endingALinkWritesTheCallersIdAndTheTime() = runTest {
        store.links["t1_p1"] = linkDoc()
        assertTrue(repo.end("t1_p1", "p1") is LinkResult.Ok)
        assertEquals(mapOf("status" to "ended", "endedBy" to "p1", "endedAt" to 1_000L), store.updates.single().second)
    }

    @Test
    fun serverFailuresBecomeResultsWithoutDetail() = runTest {
        val cases = mapOf(
            LinkFailure.NOT_FOUND to LinkResult.NotFound, LinkFailure.FAILED_PRECONDITION to LinkResult.Expired,
            LinkFailure.ALREADY_EXISTS to LinkResult.AlreadyLinked, LinkFailure.PERMISSION_DENIED to LinkResult.Denied,
            LinkFailure.INVALID_ARGUMENT to LinkResult.Invalid, LinkFailure.RESOURCE_EXHAUSTED to LinkResult.Limit,
            LinkFailure.UNAVAILABLE to LinkResult.Unavailable, LinkFailure.OTHER to LinkResult.Failed
        )
        for ((failure, expected) in cases) {
            store.failure = failure
            assertEquals(failure.name, expected, repo.createInvite())
        }
    }

    @Test
    fun assignSendsOnlyWhatWasChosen() = runTest {
        repo.assign("p1", "pg", null, "  ", emptyList())
        assertEquals(mapOf<String, Any?>("patientUid" to "p1", "programId" to "pg"), store.assigned.last())
        repo.assign("p1", "pg", "2026-12-09", " Go slow ", listOf(Adjustment.Item(0, 1, "e1", sets = 3), Adjustment.RestDays(0, listOf(5, 6))))
        val sent = store.assigned.last()
        assertEquals("Go slow", sent["note"])
        assertEquals("2026-12-09", sent["startDate"])
        assertEquals(
            listOf(mapOf("week" to 0, "day" to 1, "exerciseId" to "e1", "sets" to 3), mapOf("week" to 0, "restDays" to listOf(5, 6))),
            sent["adjustments"]
        )
    }

    @Test
    fun theSummaryShowsOnlyWhatTheServerHolds() = runTest {
        assertNull((repo.summary("t1_p1") as LinkResult.Ok).value)
        store.summaries["t1_p1"] = mapOf(
            "adherence" to mapOf("plannedDays" to 10L, "completedDays" to 7L, "streak" to 3L),
            "painTrend" to listOf(mapOf("date" to "2026-12-07", "level" to 4L))
        )
        val s = (repo.summary("t1_p1") as LinkResult.Ok).value!!
        assertEquals(AdherenceSummary(10, 7, 3), s.adherence)
        assertEquals(listOf(PainPoint("2026-12-07", 4)), s.painTrend)
        assertNull(s.formQuality)
        assertNull(s.recentSessions)
    }

    // ── Spec 002 T029: AI-assisted notes on a link (FR-026) ──

    @Test
    fun aiNotesAreSentOnlyWhenChosenAndSomethingIsShared() = runTest {
        repo.accept("ABCD2345", SharedCategories(adherence = true), alertsOptIn = false, aiNotesAllowed = true)
        repo.accept("ABCD2345", SharedCategories(), alertsOptIn = false, aiNotesAllowed = true) // nothing shared
        repo.accept("ABCD2345", SharedCategories(painTrend = true), alertsOptIn = false) // default: on
        repo.accept("ABCD2345", SharedCategories(painTrend = true), alertsOptIn = false, aiNotesAllowed = false) // patient turned it off
        assertEquals(listOf(true, false, true, false), store.acceptedAiNotes)
    }

    @Test
    fun turningOffTheLastCategoryAlsoTurnsAiNotesOffInTheSameWrite() = runTest {
        store.links["t1_p1"] = linkDoc(shared = mapOf("adherence" to true)).also { it["aiNotesAllowed"] = true }
        repo.setShared("t1_p1", SharedCategories(painTrend = true))
        assertEquals(setOf("sharedCategories"), store.updates.last().second.keys)
        repo.setShared("t1_p1", SharedCategories())
        assertEquals(false, store.updates.last().second["aiNotesAllowed"])
        assertTrue(store.updates.last().second.containsKey("sharedCategories"))
    }

    @Test
    fun aiNotesSwitchWritesOnlyThatField() = runTest {
        store.links["t1_p1"] = linkDoc(shared = mapOf("adherence" to true))
        assertTrue(repo.setAiNotes("t1_p1", true) is LinkResult.Ok)
        assertEquals("t1_p1" to mapOf("aiNotesAllowed" to true), store.updates.single())
    }

    @Test
    fun aLinkWithoutTheFieldReadsAsNotAllowed() {
        assertFalse(LinkMapper.link("t1_p1", linkDoc())!!.aiNotesAllowed)
        assertTrue(LinkMapper.link("t1_p1", linkDoc().also { it["aiNotesAllowed"] = true })!!.aiNotesAllowed)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class LinkViewModelsTest {

    private val dispatcher = StandardTestDispatcher()
    private val store = FakeLinkStore()
    private val repo = LinkRepository(store) { 1_000L }

    @Before fun setUp() { Dispatchers.setMain(dispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    @Test
    fun acceptingSharesNothingUntilThePatientTurnsItOn() = runTest(dispatcher) {
        store.invites["ABCD2345"] = mapOf("therapistUsername" to "physio_amy", "expiresAt" to 5_000L)
        val vm = PatientLinkViewModel(repo)
        vm.bind("p1"); advanceUntilIdle()
        vm.startAccepting(); vm.setCode("abcd-2345"); vm.lookUp(); advanceUntilIdle()
        assertEquals("physio_amy", vm.state.value.preview?.therapistUsername)
        assertFalse(vm.state.value.choices.any)

        vm.setChoice(ShareCategory.PAIN_TREND, true)
        vm.accept(); advanceUntilIdle()
        val (_, shared, alerts) = store.accepted.single()
        assertEquals(true, shared["painTrend"])
        assertEquals(false, shared["adherence"])
        assertFalse(alerts)
        assertFalse(vm.state.value.accepting)
        assertEquals("You are now linked with your physiotherapist.", vm.state.value.message)
    }

    @Test
    fun anExpiredCodeSaysSoAndSharesNothing() = runTest(dispatcher) {
        store.invites["ABCD2345"] = mapOf("expiresAt" to 500L)
        val vm = PatientLinkViewModel(repo)
        vm.bind("p1"); advanceUntilIdle()
        vm.startAccepting(); vm.setCode("ABCD2345"); vm.lookUp(); advanceUntilIdle()
        assertNull(vm.state.value.preview)
        assertTrue(vm.state.value.message!!.contains("expired"))
        assertTrue(store.accepted.isEmpty())
    }

    @Test
    fun aSharingSwitchIsSavedAndRolledBackWhenSavingFails() = runTest(dispatcher) {
        store.links["t1_p1"] = linkDoc()
        val vm = PatientLinkViewModel(repo)
        vm.bind("p1"); advanceUntilIdle()
        val link = vm.state.value.activeLinks.single()

        vm.setShared(link, ShareCategory.ADHERENCE, true); advanceUntilIdle()
        assertTrue(vm.state.value.activeLinks.single().shared.adherence)

        store.failure = LinkFailure.UNAVAILABLE
        vm.setShared(vm.state.value.activeLinks.single(), ShareCategory.FORM_QUALITY, true); advanceUntilIdle()
        assertFalse(vm.state.value.activeLinks.single().shared.formQuality)
        assertTrue(vm.state.value.message!!.startsWith("Could not save"))
    }

    @Test
    fun endingALinkAsksFirstThenRemovesItFromTheActiveList() = runTest(dispatcher) {
        store.links["t1_p1"] = linkDoc()
        val vm = PatientLinkViewModel(repo)
        vm.bind("p1"); advanceUntilIdle()
        vm.askEnd(vm.state.value.activeLinks.single())
        assertTrue(store.updates.isEmpty())
        vm.confirmEnd(); advanceUntilIdle()
        assertTrue(vm.state.value.activeLinks.isEmpty())
        assertEquals("ended", store.links["t1_p1"]!!["status"])
    }

    @Test
    fun aTherapistOnlyFetchesTheSummaryWhenSomethingIsShared() = runTest(dispatcher) {
        store.links["t1_p1"] = linkDoc()
        store.links["t1_p2"] = linkDoc(patient = "p2", shared = mapOf("adherence" to true))
        store.summaries["t1_p2"] = mapOf("adherence" to mapOf("plannedDays" to 4L, "completedDays" to 2L, "streak" to 1L))
        val vm = MyPatientsViewModel(repo)
        vm.bind("t1"); advanceUntilIdle()

        vm.open(vm.state.value.activePatients.first { it.id == "t1_p1" }); advanceUntilIdle()
        assertFalse(vm.state.value.summaryLoading)
        assertNull(vm.state.value.summary)

        vm.open(vm.state.value.activePatients.first { it.id == "t1_p2" }); advanceUntilIdle()
        assertEquals(2, vm.state.value.summary?.adherence?.completedDays)
    }

    @Test
    fun aRefreshPicksUpNewLinksAndSharingChangesWithoutASpinner() = runTest(dispatcher) {
        store.links["t1_p1"] = linkDoc(shared = mapOf("adherence" to true))
        store.summaries["t1_p1"] = mapOf("adherence" to mapOf("plannedDays" to 4L, "completedDays" to 2L, "streak" to 1L))
        val vm = MyPatientsViewModel(repo)
        vm.bind("t1"); advanceUntilIdle()
        vm.open(vm.state.value.activePatients.single()); advanceUntilIdle()
        assertEquals(2, vm.state.value.summary?.adherence?.completedDays)

        // A second patient links, and the first turns sharing off.
        store.links["t1_p2"] = linkDoc(patient = "p2")
        store.links["t1_p1"]!!["sharedCategories"] = mapOf("adherence" to false)
        vm.refresh()
        assertFalse(vm.state.value.loading)
        advanceUntilIdle()

        assertEquals(2, vm.state.value.activePatients.size)
        assertFalse(vm.state.value.selected!!.shared.adherence)
        assertNull(vm.state.value.summary)
        assertFalse(vm.state.value.summaryLoading)
    }

    @Test
    fun aFailedRefreshKeepsWhatIsOnScreenAndShowsNoError() = runTest(dispatcher) {
        store.links["t1_p1"] = linkDoc()
        val vm = MyPatientsViewModel(repo)
        vm.bind("t1"); advanceUntilIdle()
        store.failure = LinkFailure.UNAVAILABLE
        vm.refresh(); advanceUntilIdle()
        assertEquals(1, vm.state.value.activePatients.size)
        assertFalse(vm.state.value.loadFailed)
    }

    @Test
    fun changingAnAssignmentSendsTheNoteOrTheStatus() = runTest(dispatcher) {
        store.links["t1_p1"] = linkDoc(
            assignment = mapOf("enrollmentId" to "e1", "programId" to "pg", "programTitle" to "Knee", "startDate" to "2026-12-08", "status" to "active", "assignmentVersion" to 1L)
        )
        val vm = MyPatientsViewModel(repo)
        vm.bind("t1"); advanceUntilIdle()
        vm.open(vm.state.value.activePatients.single()); advanceUntilIdle()
        vm.updateAssignment(status = "paused"); advanceUntilIdle()
        assertEquals(mapOf<String, Any?>("patientUid" to "p1", "enrollmentId" to "e1", "status" to "paused"), store.assignmentUpdates.single())
    }

    @Test
    fun anInviteIsShownOnceAndAFullQuotaIsExplained() = runTest(dispatcher) {
        val vm = MyPatientsViewModel(repo)
        vm.bind("t1"); advanceUntilIdle()
        vm.createInvite(); advanceUntilIdle()
        assertEquals("ABCD2345", vm.state.value.invite?.code)
        vm.closeInvite()
        assertNull(vm.state.value.invite)
        store.failure = LinkFailure.RESOURCE_EXHAUSTED
        vm.createInvite(); advanceUntilIdle()
        assertTrue(vm.state.value.message!!.contains("20 open codes"))
    }

    // ── Assigning ────────────────────────────────────────────────────────────

    private fun assignVm(): AssignProgramViewModel {
        val content = FakeContentStore()
        val program = Program(
            id = "pg", authorUid = "t1", title = "Knee", durationWeeks = 1, bodyArea = "KNEE",
            weeks = listOf(ProgramWeek(listOf(ProgramDay(listOf(ProgramItem("e1", 1, sets = 2, reps = 10)))), restDays = listOf(6)))
        )
        val programs = com.example.physiolens.therapist.ProgramRepository(content, FakeClaims(true)) { 1L }
        kotlinx.coroutines.runBlocking { programs.save(program) }
        content.docs["programs/pg"]!!["status"] = "published"
        return AssignProgramViewModel(repo, programs) { LocalDate.of(2026, 12, 8) }
    }

    @Test
    fun noChangeMeansNoAdjustmentsAndTheProgramStaysAsWritten() = runTest(dispatcher) {
        val vm = assignVm()
        vm.bind("t1", "p1"); advanceUntilIdle()
        vm.choose(vm.state.value.programs.single())
        vm.changeSets(0, 0, "e1", +1); vm.changeSets(0, 0, "e1", -1)
        assertTrue(vm.adjustments().isEmpty())
        vm.assign(); advanceUntilIdle()
        val sent = store.assigned.single()
        assertEquals("2026-12-08", sent["startDate"])
        assertFalse(sent.containsKey("adjustments"))
        assertTrue(vm.state.value.done)
    }

    @Test
    fun onlyTheChangedFieldsAreSentAndLimitsHold() = runTest(dispatcher) {
        val vm = assignVm()
        vm.bind("t1", "p1"); advanceUntilIdle()
        vm.choose(vm.state.value.programs.single())
        vm.changeSets(0, 0, "e1", +1)
        repeat(60) { vm.changeReps(0, 0, "e1", +1) }
        vm.toggleRestDay(0, 6); vm.toggleRestDay(0, 0)
        vm.setStartOffset(1); vm.setNote("x".repeat(600))
        assertEquals(500, vm.state.value.note.length)
        assertEquals(
            listOf<Adjustment>(Adjustment.Item(0, 0, "e1", sets = 3, reps = 50), Adjustment.RestDays(0, listOf(0))),
            vm.adjustments()
        )
        vm.assign(); advanceUntilIdle()
        assertEquals("2026-12-09", store.assigned.single()["startDate"])
    }

    @Test
    fun aRefusedAssignmentStaysOnTheScreenWithAReason() = runTest(dispatcher) {
        val vm = assignVm()
        vm.bind("t1", "p1"); advanceUntilIdle()
        vm.choose(vm.state.value.programs.single())
        store.failure = LinkFailure.PERMISSION_DENIED
        vm.assign(); advanceUntilIdle()
        assertFalse(vm.state.value.done)
        assertTrue(vm.state.value.message!!.contains("not linked"))
    }

    @Test
    fun onlyPublishedProgramsCanBeAssigned() = runTest(dispatcher) {
        val content = FakeContentStore()
        val programs = com.example.physiolens.therapist.ProgramRepository(content, FakeClaims(true)) { 1L }
        kotlinx.coroutines.runBlocking {
            programs.save(Program(id = "d", authorUid = "t1", title = "Draft", durationWeeks = 1, weeks = listOf(ProgramWeek(listOf(ProgramDay(listOf(ProgramItem("e1"))))))))
        }
        val vm = AssignProgramViewModel(repo, programs) { LocalDate.of(2026, 12, 8) }
        vm.bind("t1", "p1"); advanceUntilIdle()
        assertTrue(vm.state.value.programs.isEmpty())
    }

    // ── Spec 002 T029: AI-assisted notes (FR-026) ──

    @Test
    fun aiNotesAreOnByDefaultWhenSomethingIsSharedAndThePatientCanTurnThemOff() = runTest(dispatcher) {
        store.invites["ABCD2345"] = mapOf("therapistUsername" to "physio_amy", "expiresAt" to 5_000L)
        val vm = PatientLinkViewModel(repo)
        vm.bind("p1"); advanceUntilIdle()
        vm.startAccepting(); vm.setCode("ABCD2345"); vm.lookUp(); advanceUntilIdle()
        assertTrue(vm.state.value.aiChoice) // on by default; the switch shows on only while something is shared

        vm.setChoice(ShareCategory.FORM_QUALITY, true)
        vm.accept(); advanceUntilIdle()
        assertEquals(listOf(true), store.acceptedAiNotes)

        vm.startAccepting(); vm.setCode("ABCD2345"); vm.lookUp(); advanceUntilIdle()
        vm.setChoice(ShareCategory.FORM_QUALITY, true)
        vm.setAiChoice(false) // the patient turns it off
        vm.accept(); advanceUntilIdle()
        assertEquals(listOf(true, false), store.acceptedAiNotes)
    }

    @Test
    fun aPatientTurnsAiNotesOnAndOffOnAnActiveLink() = runTest(dispatcher) {
        store.links["t1_p1"] = linkDoc(shared = mapOf("adherence" to true))
        val vm = PatientLinkViewModel(repo)
        vm.bind("p1"); advanceUntilIdle()
        vm.setAiNotes(vm.state.value.activeLinks.single(), true); advanceUntilIdle()
        assertTrue(vm.state.value.activeLinks.single().aiNotesAllowed)
        assertEquals(true, store.links["t1_p1"]!!["aiNotesAllowed"])
        vm.setAiNotes(vm.state.value.activeLinks.single(), false); advanceUntilIdle()
        assertFalse(vm.state.value.activeLinks.single().aiNotesAllowed)
        assertEquals(false, store.links["t1_p1"]!!["aiNotesAllowed"])
    }

    @Test
    fun aiNotesCannotBeTurnedOnWithNothingSharedAndGoOffWithTheLastCategory() = runTest(dispatcher) {
        store.links["t1_p1"] = linkDoc()
        val vm = PatientLinkViewModel(repo)
        vm.bind("p1"); advanceUntilIdle()
        vm.setAiNotes(vm.state.value.activeLinks.single(), true); advanceUntilIdle()
        assertFalse(vm.state.value.activeLinks.single().aiNotesAllowed)
        assertTrue(store.updates.isEmpty())

        store.links["t1_p1"] = linkDoc(shared = mapOf("adherence" to true)).also { it["aiNotesAllowed"] = true }
        vm.load(); advanceUntilIdle()
        vm.setShared(vm.state.value.activeLinks.single(), ShareCategory.ADHERENCE, false); advanceUntilIdle()
        assertFalse(vm.state.value.activeLinks.single().aiNotesAllowed)
        assertEquals(false, store.links["t1_p1"]!!["aiNotesAllowed"])
    }

    @Test
    fun aFailedAiSwitchIsRolledBack() = runTest(dispatcher) {
        store.links["t1_p1"] = linkDoc(shared = mapOf("adherence" to true))
        val vm = PatientLinkViewModel(repo)
        vm.bind("p1"); advanceUntilIdle()
        store.failure = LinkFailure.UNAVAILABLE
        vm.setAiNotes(vm.state.value.activeLinks.single(), true); advanceUntilIdle()
        assertFalse(vm.state.value.activeLinks.single().aiNotesAllowed)
        assertTrue(vm.state.value.message!!.startsWith("Could not save"))
    }

    // ── Spec 002 T034: the AI progress note on a patient's page ──

    private class NoteBackend(var answer: Map<String, Any?>? = null, var error: CopilotBackendException? = null) : CopilotBackend {
        val calls = mutableListOf<Map<String, Any?>>()
        override suspend fun call(name: String, data: Map<String, Any?>): Map<String, Any?> {
            calls += data
            error?.let { throw it }
            return answer ?: emptyMap()
        }
    }

    private val note = mapOf(
        "summary" to "Completed 18 of 20 planned days.",
        "sections" to listOf(mapOf("category" to "adherence", "text" to "18 of 20 planned days.")),
        "pointsToDiscuss" to emptyList<String>(), "coveredCategories" to listOf("adherence"),
        "from" to "2026-11-10", "to" to "2026-12-09", "withheld" to emptyList<String>(), "model" to "m"
    )

    private fun aiLink(allowed: Boolean = true) = linkDoc(shared = mapOf("adherence" to true)).also { it["aiNotesAllowed"] = allowed }

    @Test
    fun aNoteIsDraftedEditedAndDiscardedOnClose() = runTest(dispatcher) {
        store.links["t1_p1"] = aiLink()
        val backend = NoteBackend(note)
        val vm = MyPatientsViewModel(repo, CopilotRepository(backend))
        vm.bind("t1"); advanceUntilIdle()
        vm.open(vm.state.value.activePatients.single()); advanceUntilIdle()

        vm.draftNote(); advanceUntilIdle()
        val n = vm.state.value.note
        assertTrue(n.open)
        assertEquals(listOf(ShareCategory.ADHERENCE), n.covered)
        assertTrue(n.text.startsWith("Progress note, 10 Nov 2026 to 9 Dec 2026"))
        assertEquals(mapOf<String, Any?>("linkId" to "t1_p1"), backend.calls.single())

        vm.editNote("My own words.")
        assertEquals("My own words.", vm.state.value.note.text)
        vm.closeNote()
        assertEquals(ProgressNoteUi(), vm.state.value.note)
        assertTrue(store.updates.isEmpty()) // nothing written anywhere (FR-025)
    }

    @Test
    fun leavingThePatientDiscardsTheNote() = runTest(dispatcher) {
        store.links["t1_p1"] = aiLink()
        val vm = MyPatientsViewModel(repo, CopilotRepository(NoteBackend(note)))
        vm.bind("t1"); advanceUntilIdle()
        vm.open(vm.state.value.activePatients.single()); advanceUntilIdle()
        vm.draftNote(); advanceUntilIdle()
        vm.close()
        assertEquals(ProgressNoteUi(), vm.state.value.note)
    }

    @Test
    fun withoutAiPermissionNothingIsRequested() = runTest(dispatcher) {
        store.links["t1_p1"] = aiLink(allowed = false)
        val backend = NoteBackend(note)
        val vm = MyPatientsViewModel(repo, CopilotRepository(backend))
        vm.bind("t1"); advanceUntilIdle()
        vm.open(vm.state.value.activePatients.single()); advanceUntilIdle()
        vm.draftNote(); advanceUntilIdle()
        assertTrue(backend.calls.isEmpty())
        assertEquals(CopilotMessages.AI_NOT_ALLOWED, vm.state.value.note.error)
    }

    @Test
    fun aRefusalShowsItsMessageAndNoNote() = runTest(dispatcher) {
        store.links["t1_p1"] = aiLink()
        val vm = MyPatientsViewModel(repo, CopilotRepository(NoteBackend(error = CopilotBackendException("access-ended"))))
        vm.bind("t1"); advanceUntilIdle()
        vm.open(vm.state.value.activePatients.single()); advanceUntilIdle()
        vm.draftNote(); advanceUntilIdle()
        assertFalse(vm.state.value.note.open)
        assertEquals(CopilotMessages.NO_ACCESS, vm.state.value.note.error)
    }

    @Test
    fun withheldPartsAreExplained() = runTest(dispatcher) {
        store.links["t1_p1"] = aiLink()
        val vm = MyPatientsViewModel(repo, CopilotRepository(NoteBackend(note + ("withheld" to listOf("summary")))))
        vm.bind("t1"); advanceUntilIdle()
        vm.open(vm.state.value.activePatients.single()); advanceUntilIdle()
        vm.draftNote(); advanceUntilIdle()
        assertEquals(CopilotMessages.WITHHELD, vm.state.value.note.withheldMessage)
    }
}
