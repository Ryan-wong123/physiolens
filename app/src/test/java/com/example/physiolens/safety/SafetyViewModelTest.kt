package com.example.physiolens.safety

import com.example.physiolens.firebase.UserRole
import com.example.physiolens.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** Safety gate ViewModel and pain-flow state machine (spec FR-002, FR-006, FR-007, SC-004, SC-005). */
@OptIn(ExperimentalCoroutinesApi::class)
class SafetyViewModelTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private class FakeRepo(var stored: Int? = null) : SafetyRepository {
        val acknowledged = mutableListOf<String>()
        var failAcknowledge = false
        override suspend fun acknowledgedVersion(uid: String): Int? = stored
        override suspend fun acknowledge(uid: String) {
            if (failAcknowledge) error("offline")
            acknowledged += uid
            stored = SAFETY_NOTICE_VERSION
        }
    }

    @Test
    fun aPhysiotherapistSeesTheirOwnNoticeAndHasNoReadinessCheck() = runTest {
        val vm = SafetyViewModel(FakeRepo(stored = null))
        vm.bind("t1", UserRole.THERAPIST)
        advanceUntilIdle()
        val s = vm.uiState.value
        assertEquals(SafetyStatus.NEEDED, s.status)
        assertFalse(s.asksReadiness)
        assertEquals(SafetyCopy.THERAPIST_NOTICE_POINTS, SafetyCopy.noticePoints(s.role))
        assertFalse(s.canAcknowledge)
        vm.setUnderstood(true) // no readiness answer is needed
        assertTrue(vm.uiState.value.canAcknowledge)
        vm.acknowledge()
        advanceUntilIdle()
        assertEquals(SafetyStatus.DONE, vm.uiState.value.status)
    }

    @Test
    fun aPatientStillNeedsTheReadinessAnswer() = runTest {
        val vm = SafetyViewModel(FakeRepo(stored = null))
        vm.bind("p1", UserRole.PATIENT)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.asksReadiness)
        assertEquals(SafetyCopy.NOTICE_POINTS, SafetyCopy.noticePoints(vm.uiState.value.role))
        vm.setUnderstood(true)
        assertFalse(vm.uiState.value.canAcknowledge)
        vm.setReadiness(Readiness.YES)
        assertTrue(vm.uiState.value.canAcknowledge)
    }

    @Test
    fun thePhysiotherapistAndPatientNoticesDiffer() {
        assertTrue(SafetyCopy.NOTICE_POINTS.intersect(SafetyCopy.THERAPIST_NOTICE_POINTS.toSet()).isEmpty())
        assertTrue(SafetyCopy.understandLabel(UserRole.THERAPIST) != SafetyCopy.understandLabel(UserRole.PATIENT))
    }

    // ── Gate ────────────────────────────────────────────────────────────────

    @Test
    fun newUserNeedsTheNotice() = runTest {
        val vm = SafetyViewModel(FakeRepo(stored = null))
        assertEquals(SafetyStatus.UNKNOWN, vm.uiState.value.status)
        vm.bind("u1")
        advanceUntilIdle()
        assertEquals(SafetyStatus.NEEDED, vm.uiState.value.status)
    }

    @Test
    fun acknowledgedUserPassesTheGate() = runTest {
        val vm = SafetyViewModel(FakeRepo(stored = SAFETY_NOTICE_VERSION))
        vm.bind("u1")
        advanceUntilIdle()
        assertEquals(SafetyStatus.DONE, vm.uiState.value.status)
    }

    @Test
    fun anOlderNoticeVersionNeedsReacknowledging() {
        assertTrue(SafetyGate.needsNotice(null))
        assertTrue(SafetyGate.needsNotice(0))
        assertFalse(SafetyGate.needsNotice(SAFETY_NOTICE_VERSION))
        assertTrue(SafetyGate.needsNotice(SAFETY_NOTICE_VERSION - 1))
        assertFalse(SafetyGate.canStartExercise(null))
        assertTrue(SafetyGate.canStartExercise(SAFETY_NOTICE_VERSION))
    }

    @Test
    fun aLookupFailureKeepsTheGateClosed() = runTest {
        val repo = object : SafetyRepository {
            override suspend fun acknowledgedVersion(uid: String): Int? = error("no network")
            override suspend fun acknowledge(uid: String) = Unit
        }
        val vm = SafetyViewModel(repo)
        vm.bind("u1")
        advanceUntilIdle()
        assertEquals(SafetyStatus.NEEDED, vm.uiState.value.status)
    }

    @Test
    fun cannotAcknowledgeUntilUnderstoodAndReadinessAnswered() = runTest {
        val repo = FakeRepo()
        val vm = SafetyViewModel(repo)
        vm.bind("u1")
        advanceUntilIdle()

        assertFalse(vm.uiState.value.canAcknowledge)
        vm.acknowledge()
        advanceUntilIdle()
        assertTrue(repo.acknowledged.isEmpty())

        vm.setUnderstood(true)
        assertFalse(vm.uiState.value.canAcknowledge)
        vm.acknowledge()
        advanceUntilIdle()
        assertTrue(repo.acknowledged.isEmpty())

        vm.setReadiness(Readiness.YES)
        assertTrue(vm.uiState.value.canAcknowledge)
        vm.acknowledge()
        advanceUntilIdle()
        assertEquals(listOf("u1"), repo.acknowledged)
        assertEquals(SafetyStatus.DONE, vm.uiState.value.status)
    }

    @Test
    fun notSureStillAllowedButShowsAdvice() = runTest {
        val repo = FakeRepo()
        val vm = SafetyViewModel(repo)
        vm.bind("u1")
        advanceUntilIdle()
        vm.setUnderstood(true)
        vm.setReadiness(Readiness.NOT_SURE)
        assertTrue(vm.uiState.value.showClearanceAdvice)
        assertTrue(vm.uiState.value.canAcknowledge)
        vm.setReadiness(Readiness.YES)
        assertFalse(vm.uiState.value.showClearanceAdvice)
    }

    @Test
    fun aFailedServerWriteDoesNotTrapTheUser() = runTest {
        val repo = FakeRepo().apply { failAcknowledge = true }
        val vm = SafetyViewModel(repo)
        vm.bind("u1")
        advanceUntilIdle()
        vm.setUnderstood(true)
        vm.setReadiness(Readiness.YES)
        vm.acknowledge()
        advanceUntilIdle()
        // The repository keeps the device copy and retries; the screen moves on.
        assertEquals(SafetyStatus.DONE, vm.uiState.value.status)
    }

    @Test
    fun changingAccountResetsTheGate() = runTest {
        val repo = FakeRepo(stored = SAFETY_NOTICE_VERSION)
        val vm = SafetyViewModel(repo)
        vm.bind("u1")
        advanceUntilIdle()
        repo.stored = null
        vm.bind("u2")
        advanceUntilIdle()
        assertEquals(SafetyStatus.NEEDED, vm.uiState.value.status)
        assertFalse(vm.uiState.value.understood)
    }

    @Test
    fun noticeCopyMakesNoDiagnosticClaim() {
        val text = (SafetyCopy.NOTICE_POINTS + SafetyCopy.NOT_CLEARED_ADVICE + SafetyCopy.PAIN_MILD_ADVICE + SafetyCopy.PAIN_SEVERE_ADVICE)
            .joinToString(" ").lowercase()
        assertTrue(text.contains("not medical advice"))
        assertTrue(text.contains("does not diagnose"))
        listOf("you have ", "you are diagnosed", "this will cure", "guaranteed", "we diagnose").forEach {
            assertFalse("copy must not say '$it'", text.contains(it))
        }
    }

    // ── Pain flow ───────────────────────────────────────────────────────────

    @Test
    fun theFirstTapPausesTheSessionAtOnce() {
        val flow = PainStopFlow()
        assertFalse(flow.isSessionPaused)
        flow.report()
        assertTrue(flow.state.value is PainStopState.Rating)
        assertTrue(flow.isSessionPaused)
    }

    @Test
    fun mildPainOffersStopRestAndContinue() {
        val flow = PainStopFlow()
        flow.report()
        flow.setLevel(4)
        flow.confirm()
        assertEquals(PainStopState.Advice(4, severe = false), flow.state.value)
        assertTrue(flow.continueSession())
        val done = flow.state.value as PainStopState.Finished
        assertEquals(PainOutcome.CONTINUE, done.outcome)
        assertFalse(flow.isSessionPaused)
    }

    @Test
    fun levelEightOrHigherIsSevereAndNeverContinues() {
        for (level in listOf(8, 9, 10)) {
            val flow = PainStopFlow()
            flow.report()
            flow.setLevel(level)
            flow.confirm()
            assertEquals(PainStopState.Advice(level, severe = true), flow.state.value)
            assertFalse("continue must be refused at $level", flow.continueSession())
            assertTrue(flow.state.value is PainStopState.Advice)
            assertTrue(flow.isSessionPaused)
        }
        assertFalse(PainStopFlow.isSevere(7))
        assertTrue(PainStopFlow.isSevere(8))
    }

    @Test
    fun theSevereSymptomChoiceIsSevereWithoutANumber() {
        val flow = PainStopFlow()
        flow.report()
        assertFalse((flow.state.value as PainStopState.Rating).canConfirm)
        flow.flagSevereSymptom()
        flow.confirm()
        val advice = flow.state.value as PainStopState.Advice
        assertTrue(advice.severe)
        assertFalse(flow.continueSession())
    }

    @Test
    fun confirmNeedsARatingOrASymptom() {
        val flow = PainStopFlow()
        flow.report()
        flow.confirm()
        assertTrue(flow.state.value is PainStopState.Rating)
    }

    @Test
    fun stopAndRestKeepTheSessionPaused() {
        val stop = PainStopFlow().apply { report(); setLevel(9); confirm(); stop() }
        assertEquals(PainOutcome.STOP, (stop.state.value as PainStopState.Finished).outcome)
        assertTrue(stop.isSessionPaused)

        val rest = PainStopFlow().apply { report(); setLevel(3); confirm(); rest() }
        assertEquals(PainOutcome.REST, (rest.state.value as PainStopState.Finished).outcome)
        assertTrue(rest.isSessionPaused)
    }

    @Test
    fun severePainStillAllowsStopAndRest() {
        val flow = PainStopFlow().apply { report(); setLevel(10); confirm() }
        flow.rest()
        assertEquals(PainOutcome.REST, (flow.state.value as PainStopState.Finished).outcome)
    }

    @Test
    fun ratingsAreClampedToZeroToTen() {
        val flow = PainStopFlow()
        flow.report()
        flow.setLevel(42)
        assertEquals(10, (flow.state.value as PainStopState.Rating).level)
        flow.setLevel(-5)
        assertEquals(0, (flow.state.value as PainStopState.Rating).level)
    }

    @Test
    fun anotherTapDuringAReportChangesNothing() {
        val flow = PainStopFlow()
        flow.report()
        flow.setLevel(6)
        flow.report()
        assertEquals(6, (flow.state.value as PainStopState.Rating).level)
    }

    @Test
    fun clearReturnsToNormalAndAllowsANewReport() {
        val flow = PainStopFlow().apply { report(); setLevel(2); confirm(); continueSession() }
        flow.clear()
        assertEquals(PainStopState.Inactive, flow.state.value)
        flow.report()
        assertTrue(flow.state.value is PainStopState.Rating)
    }

    @Test
    fun stepsOutOfOrderAreIgnored() {
        val flow = PainStopFlow()
        flow.setLevel(5)
        flow.confirm()
        flow.stop()
        assertEquals(PainStopState.Inactive, flow.state.value)
        assertNull((flow.state.value as? PainStopState.Finished))
        assertFalse(flow.continueSession())
    }
}
