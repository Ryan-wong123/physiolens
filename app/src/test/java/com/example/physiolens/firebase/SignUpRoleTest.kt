package com.example.physiolens.firebase

import com.example.physiolens.firebase.repository.FirebaseAuthRepository
import com.example.physiolens.firebase.viewmodel.AuthViewModel
import com.example.physiolens.testing.MainDispatcherRule
import com.google.android.gms.tasks.Tasks
import com.google.firebase.auth.AuthResult
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import io.mockk.unmockkAll
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

/**
 * Patient or physiotherapist choice at sign-up (data-model.md, User profile.role).
 * The role is only a preference stored in the profile; it grants no abilities.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class SignUpRoleTest {

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    @After
    fun tearDown() = unmockkAll()

    private class Fixture(storedRole: String?) {
        val written = slot<Map<String, Any?>>()
        val repo: FirebaseAuthRepository

        init {
            val auth = mockk<FirebaseAuth>()
            val db = mockk<FirebaseFirestore>()
            val authResult = mockk<AuthResult>()
            val user = mockk<FirebaseUser>(relaxed = true)
            val users = mockk<CollectionReference>()
            val docRef = mockk<DocumentReference>()
            val snapshot = mockk<DocumentSnapshot>()
            every { authResult.user } returns user
            every { user.uid } returns "u1"
            every { user.email } returns "a@b.com"
            every { user.photoUrl } returns null
            every { auth.createUserWithEmailAndPassword(any(), any()) } returns Tasks.forResult(authResult)
            every { auth.signInWithEmailAndPassword(any(), any()) } returns Tasks.forResult(authResult)
            every { db.collection("users") } returns users
            every { users.document("u1") } returns docRef
            every { docRef.get() } returns Tasks.forResult(snapshot)
            every { docRef.set(capture(written), SetOptions.merge()) } returns Tasks.forResult(null)
            every { snapshot.getString("displayName") } returns "Ann"
            every { snapshot.getString("photoUrl") } returns null
            every { snapshot.getString("username") } returns null
            every { snapshot.getString("role") } returns storedRole
            repo = FirebaseAuthRepository(auth, db, mockk(relaxed = true), mockk(relaxed = true))
        }
    }

    @Test
    fun signUpAsPhysiotherapistStoresTheTherapistPreference() = runTest {
        val f = Fixture(storedRole = null)
        val profile = f.repo.signUp("a@b.com", "pass1234", "Ann", UserRole.THERAPIST).getOrThrow()
        advanceUntilIdle()
        assertEquals("THERAPIST", f.written.captured["role"])
        assertEquals(UserRole.THERAPIST, profile.role)
    }

    @Test
    fun signUpDefaultsToPatient() = runTest {
        val f = Fixture(storedRole = null)
        val profile = f.repo.signUp("a@b.com", "pass1234", "Ann").getOrThrow()
        assertEquals("PATIENT", f.written.captured["role"])
        assertEquals(UserRole.PATIENT, profile.role)
    }

    @Test
    fun signInNeverRewritesTheStoredRole() = runTest {
        val f = Fixture(storedRole = "THERAPIST")
        val profile = f.repo.signIn("a@b.com", "pass1234").getOrThrow()
        assertFalse(f.written.captured.containsKey("role"))
        assertEquals(UserRole.THERAPIST, profile.role)
    }

    @Test
    fun legacyOrMissingRolesReadAsPatient() {
        assertEquals(UserRole.PATIENT, UserRole.fromWire("USER"))
        assertEquals(UserRole.PATIENT, UserRole.fromWire(null))
        assertEquals(UserRole.PATIENT, UserRole.fromWire(""))
        assertEquals(UserRole.PATIENT, UserRole.fromWire("ADMIN"))
        assertEquals(UserRole.THERAPIST, UserRole.fromWire("THERAPIST"))
    }

    @Test
    fun theSignUpFormPassesTheChosenRoleToTheRepository() = runTest {
        val repo = mockk<FirebaseAuthRepository>()
        val profile = UserProfile("u1", "a@b.com", "Ann")
        coEvery { repo.signUp(any(), any(), any(), any()) } returns Result.success(profile)
        val vm = AuthViewModel(repo)
        assertEquals(UserRole.PATIENT, vm.uiState.value.role)
        vm.setMode(AuthMode.SIGNUP)
        vm.setEmail("a@b.com")
        vm.setPassword("password1")
        vm.setDisplayName("Ann")
        vm.setRole(UserRole.THERAPIST)
        vm.submit()
        advanceUntilIdle()
        coVerify(exactly = 1) { repo.signUp("a@b.com", "password1", "Ann", UserRole.THERAPIST) }
    }

    @Test
    fun loginDoesNotUseTheRoleChoice() = runTest {
        val repo = mockk<FirebaseAuthRepository>()
        coEvery { repo.signIn(any(), any()) } returns Result.success(UserProfile("u1", "a@b.com", "Ann"))
        val vm = AuthViewModel(repo)
        vm.setEmail("a@b.com")
        vm.setPassword("password1")
        vm.setRole(UserRole.THERAPIST)
        vm.submit()
        advanceUntilIdle()
        coVerify(exactly = 1) { repo.signIn("a@b.com", "password1") }
        coVerify(exactly = 0) { repo.signUp(any(), any(), any(), any()) }
    }
}
