package com.example.physiolens.therapist

import com.example.physiolens.testing.MainDispatcherRule
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * A physiotherapist an administrator has just verified sees it without pressing "Check status": the sign-in
 * token only gets the new claim when it is refreshed, so My Content refreshes it when the server disagrees (FR-090).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MyContentVerificationTest {
    @get:Rule val mainDispatcherRule = MainDispatcherRule()

    /** A token whose claim only changes when it is refreshed, like the real one. */
    private class TokenClaims(var cached: Boolean, var server: Boolean) : TherapistClaims {
        var refreshes = 0
        override suspend fun isVerifiedTherapist(refresh: Boolean): Boolean {
            if (refresh) { refreshes++; cached = server }
            return cached
        }
    }

    private class Backend(var status: VerificationStatus, var failRead: Boolean = false) : VerificationBackend {
        override suspend fun read(uid: String): VerificationRecord {
            if (failRead) error("offline")
            return VerificationRecord(status)
        }
        override suspend fun uploadDocument(uid: String, document: VerificationDocument): String = error("unused")
        override suspend fun submit(body: String, licenceRef: String, documentPath: String?) = error("unused")
    }

    private fun vm(backend: Backend, claims: TokenClaims): MyContentViewModel {
        val store = FakeContentStore()
        return MyContentViewModel(
            ExerciseRepository(store, FakeMediaUploader(), FakeClaims(true)) { 1L },
            ProgramRepository(store, FakeClaims(true)) { 1L },
            backend, claims
        )
    }

    @Test
    fun verifiedOnTheServerWithAStaleTokenIsFixedOnOpen() = runTest {
        val claims = TokenClaims(cached = false, server = true)
        val vm = vm(Backend(VerificationStatus.VERIFIED), claims)
        vm.bind("t1"); advanceUntilIdle()
        assertTrue(vm.state.value.verifiedClaim)
        assertEquals(VerificationStatus.VERIFIED, vm.state.value.verification)
        assertEquals(1, claims.refreshes)
    }

    @Test
    fun comingBackToTheScreenPicksUpALaterDecision() = runTest {
        val claims = TokenClaims(cached = false, server = false)
        val backend = Backend(VerificationStatus.PENDING)
        val vm = vm(backend, claims)
        vm.bind("t1"); advanceUntilIdle()
        assertFalse(vm.state.value.verifiedClaim)
        assertEquals(0, claims.refreshes) // still pending and the token agrees: no extra network call

        backend.status = VerificationStatus.VERIFIED; claims.server = true // the administrator decides
        vm.recheckVerification(); advanceUntilIdle()
        assertTrue(vm.state.value.verifiedClaim)
        assertEquals(VerificationStatus.VERIFIED, vm.state.value.verification)
    }

    @Test
    fun aSuspensionIsPickedUpToo() = runTest {
        val claims = TokenClaims(cached = true, server = false)
        val vm = vm(Backend(VerificationStatus.SUSPENDED), claims)
        vm.bind("t1"); advanceUntilIdle()
        assertFalse(vm.state.value.verifiedClaim)
    }

    @Test
    fun whenTheTokenAlreadyAgreesNothingIsRefreshed() = runTest {
        val claims = TokenClaims(cached = true, server = true)
        val vm = vm(Backend(VerificationStatus.VERIFIED), claims)
        vm.bind("t1"); advanceUntilIdle()
        assertTrue(vm.state.value.verifiedClaim)
        assertEquals(0, claims.refreshes)
    }

    @Test
    fun offlineKeepsTheCachedValue() = runTest {
        val claims = TokenClaims(cached = true, server = true)
        val vm = vm(Backend(VerificationStatus.VERIFIED, failRead = true), claims)
        vm.bind("t1"); advanceUntilIdle()
        assertTrue(vm.state.value.verifiedClaim)
        assertEquals(0, claims.refreshes)
    }
}
