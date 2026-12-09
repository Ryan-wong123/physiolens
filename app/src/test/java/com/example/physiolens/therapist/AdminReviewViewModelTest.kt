package com.example.physiolens.therapist

import com.example.physiolens.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/** In-app review of physiotherapist requests (FR-090, research R1). */
@OptIn(ExperimentalCoroutinesApi::class)
class AdminReviewViewModelTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    private fun request(uid: String, at: Long = 1L, doc: Boolean = true) =
        PendingRequest(uid, username = "u_$uid", displayName = "Name $uid", body = "AHPC", licenceRef = "PT-$uid", submittedAt = at, hasDocument = doc)

    private class FakeBackend(
        var admin: Boolean = true,
        var waiting: MutableList<PendingRequest> = mutableListOf(),
        var failDecide: Throwable? = null
    ) : AdminReviewBackend {
        val decided = mutableListOf<Triple<String, ReviewDecision, String?>>()
        var pendingCalls = 0
        override suspend fun isAdmin() = admin
        override suspend fun pending(): List<PendingRequest> { pendingCalls++; return waiting.toList() }
        override suspend fun decide(uid: String, decision: ReviewDecision, note: String?) {
            failDecide?.let { throw it }
            decided += Triple(uid, decision, note)
            waiting.removeAll { it.uid == uid }
        }
        override suspend fun documentUrl(uid: String) = "https://signed.example/$uid"
    }

    @Test
    fun aNonAdministratorSeesNothingAndNothingIsLoaded() = runTest {
        val backend = FakeBackend(admin = false, waiting = mutableListOf(request("a")))
        val vm = AdminReviewViewModel(backend)
        vm.start("u1"); advanceUntilIdle()
        assertEquals(false, vm.state.value.isAdmin)
        assertEquals(0, backend.pendingCalls)
        assertTrue(vm.state.value.requests.isEmpty())
        vm.decide("a", ReviewDecision.VERIFY, null); advanceUntilIdle()
        assertTrue(backend.decided.isEmpty())
    }

    @Test
    fun theCheckIsRedoneWhenAnotherAccountSignsIn() = runTest {
        val backend = FakeBackend(admin = true, waiting = mutableListOf(request("a")))
        val vm = AdminReviewViewModel(backend)
        vm.start("admin1"); advanceUntilIdle()
        assertEquals(true, vm.state.value.isAdmin)
        backend.admin = false
        vm.start("admin1"); advanceUntilIdle() // same account: nothing is rechecked
        assertEquals(true, vm.state.value.isAdmin)
        vm.start("patient1"); advanceUntilIdle()
        assertEquals(false, vm.state.value.isAdmin)
        assertTrue(vm.state.value.requests.isEmpty())
    }

    @Test
    fun anAdministratorSeesTheWaitingRequests() = runTest {
        val vm = AdminReviewViewModel(FakeBackend(waiting = mutableListOf(request("a"), request("b"))))
        vm.start("u1"); advanceUntilIdle()
        assertEquals(true, vm.state.value.isAdmin)
        assertEquals(listOf("a", "b"), vm.state.value.requests.map { it.uid })
    }

    @Test
    fun verifyingSendsTheDecisionAndRemovesTheRequest() = runTest {
        val backend = FakeBackend(waiting = mutableListOf(request("a"), request("b")))
        val vm = AdminReviewViewModel(backend)
        vm.start("u1"); advanceUntilIdle()
        vm.decide("a", ReviewDecision.VERIFY, "checked the register"); advanceUntilIdle()
        assertEquals(listOf(Triple("a", ReviewDecision.VERIFY, "checked the register")), backend.decided)
        assertEquals(listOf("b"), vm.state.value.requests.map { it.uid })
        assertNotNull(vm.state.value.message)
        assertNull(vm.state.value.busyUid)
    }

    @Test
    fun aFailedDecisionKeepsTheRequestAndSaysWhy() = runTest {
        val backend = FakeBackend(waiting = mutableListOf(request("a")), failDecide = IllegalStateException("offline"))
        val vm = AdminReviewViewModel(backend)
        vm.start("u1"); advanceUntilIdle()
        vm.decide("a", ReviewDecision.REJECT, null); advanceUntilIdle()
        assertEquals(listOf("a"), vm.state.value.requests.map { it.uid })
        assertNotNull(vm.state.value.error)
        assertNull(vm.state.value.busyUid)
    }

    @Test
    fun theDocumentLinkIsHandedToTheCaller() = runTest {
        val vm = AdminReviewViewModel(FakeBackend(waiting = mutableListOf(request("a"))))
        vm.start("u1"); advanceUntilIdle()
        var link: String? = null
        vm.openDocument("a") { link = it }; advanceUntilIdle()
        assertEquals("https://signed.example/a", link)
        assertNull(vm.state.value.busyUid)
    }

    @Test
    fun aRequestIsNamedByTheNameThenTheUsername() {
        assertEquals("Name x", request("x").who)
        assertEquals("@u_y", request("y").copy(displayName = null).who)
        assertEquals("Unknown account", request("z").copy(displayName = null, username = null).who)
    }
}
