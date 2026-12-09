package com.example.physiolens.core

import com.example.physiolens.notification.ReminderScheduler
import com.example.physiolens.notification.PushTokens
import android.app.AlarmManager
import android.content.Context
import com.example.physiolens.core.viewmodel.AppViewModel
import com.example.physiolens.core.viewmodel.Screen
import com.example.physiolens.core.viewmodel.ThemeMode
import com.example.physiolens.firebase.AutoRetryUploaderService
import com.example.physiolens.firebase.repository.FirebaseAuthRepository
import com.example.physiolens.firebase.UserProfile
import com.example.physiolens.firebase.UserRole
import com.example.physiolens.notification.NotificationPreferencesDataStore
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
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

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var context: Context
    private lateinit var alarmManager: AlarmManager
    private lateinit var authRepository: FirebaseAuthRepository
    private lateinit var retryUploader: AutoRetryUploaderService
    private lateinit var settings: NotificationPreferencesDataStore
    private lateinit var pushTokens: PushTokens
    private lateinit var vm: AppViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)

        context = mockk(relaxed = true)
        alarmManager = mockk(relaxed = true)
        authRepository = mockk(relaxed = true)
        retryUploader = mockk(relaxed = true)
        settings = mockk(relaxed = true)
        pushTokens = mockk(relaxed = true)

        // The real ReminderScheduler is used — provide AlarmManager
        every { context.getSystemService(Context.ALARM_SERVICE) } returns alarmManager

        // Default: no signed-in user
        coEvery { authRepository.getCurrentUserProfile() } returns null
        every { settings.pushEnabledFlow } returns flowOf(false)
        every { settings.notificationTimeFlow } returns flowOf(9 to 0)
        every { settings.themeModeFlow } returns flowOf(null)
        every { settings.onboardingSeenFlow } returns flowOf(false)

        vm = AppViewModel(context, authRepository, retryUploader, settings, ReminderScheduler(context, settings), pushTokens)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private fun makeProfile(
        uid: String = "uid1",
        displayName: String? = "Alice",
        email: String? = "alice@example.com"
    ) = UserProfile(uid = uid, email = email, displayName = displayName)

    // ── Init: auth check ──────────────────────────────────────────────────────

    @Test
    fun init_withNullProfile_setsDidAuthCheck_andScreenToAuth() = runTest {
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue(state.didAuthCheck)
        assertEquals(Screen.AUTH, state.screen)
        assertNull(state.profile)
    }

    @Test
    fun init_withProfile_setsScreenToHome_andStoresProfile() = runTest {
        val profile = makeProfile()
        coEvery { authRepository.getCurrentUserProfile() } returns profile

        val newVm = AppViewModel(context, authRepository, retryUploader, settings, ReminderScheduler(context, settings), pushTokens)
        advanceUntilIdle()

        val state = newVm.uiState.value
        assertTrue(state.didAuthCheck)
        assertEquals(Screen.HOME, state.screen)
        assertEquals(profile, state.profile)
    }

    // ── onAuthed ──────────────────────────────────────────────────────────────

    @Test
    fun onAuthed_setsScreenToHome_andStoresProfile() {
        val profile = makeProfile()

        vm.onAuthed(profile)

        assertEquals(Screen.HOME, vm.uiState.value.screen)
        assertEquals(profile, vm.uiState.value.profile)
    }

    @Test
    fun onAuthed_overwritesPreviousProfile() {
        vm.onAuthed(makeProfile(uid = "uid1", displayName = "Alice"))
        val newProfile = makeProfile(uid = "uid2", displayName = "Bob")

        vm.onAuthed(newProfile)

        assertEquals(newProfile, vm.uiState.value.profile)
        assertEquals(Screen.HOME, vm.uiState.value.screen)
    }

    // ── logout ────────────────────────────────────────────────────────────────

    @Test
    fun logout_clearsProfile_andSetsScreenToAuth() {
        vm.onAuthed(makeProfile())

        vm.logout()

        assertEquals(Screen.AUTH, vm.uiState.value.screen)
        assertNull(vm.uiState.value.profile)
    }

    @Test
    fun logout_fromAnyScreen_alwaysGoesToAuth() {
        vm.onAuthed(makeProfile())
        vm.openProfile()
        assertEquals(Screen.PROFILE, vm.uiState.value.screen)

        vm.logout()

        assertEquals(Screen.AUTH, vm.uiState.value.screen)
    }

    // ── backToHome ────────────────────────────────────────────────────────────

    @Test
    fun backToHome_fromAnyTab_goesHome_andKeepsTheProfile() {
        val profile = makeProfile()
        vm.onAuthed(profile)
        vm.openProfile()

        vm.backToHome()

        assertEquals(Screen.HOME, vm.uiState.value.screen)
        assertEquals(profile, vm.uiState.value.profile)
    }

    @Test
    fun screens_noLongerIncludeTheRetiredDanceScreens() {
        // T134 / FR-070: dance practice, uploads and weekly challenges are gone.
        val names = Screen.entries.map { it.name }
        assertTrue(names.none { it in listOf("DANCE_PRACTICE", "UPLOAD", "WEEKLY_CHALLENGES") })
    }

    // ── openProfile ───────────────────────────────────────────────────────────

    @Test
    fun openProfile_setsScreenToProfile() {
        vm.openProfile()
        assertEquals(Screen.PROFILE, vm.uiState.value.screen)
    }

    // ── openSettings ──────────────────────────────────────────────────────────

    @Test
    fun openSettings_setsScreenToSettings() {
        vm.openSettings()
        assertEquals(Screen.SETTINGS, vm.uiState.value.screen)
    }

    // ── Navigation sequences ──────────────────────────────────────────────────

    @Test
    fun multipleTabSwitches_lastOneWins() {
        vm.onAuthed(makeProfile())
        vm.openCommunity()
        vm.openProfile()
        vm.openCommunity()

        assertEquals(Screen.COMMUNITY, vm.uiState.value.screen)
    }

    // ── Group invites (QR codes / links) ──────────────────────────────────────

    @Test
    fun openGroupInvite_whenSignedIn_opensGroupsWithTheCode() = runTest {
        coEvery { authRepository.getCurrentUserProfile() } returns makeProfile()
        vm = AppViewModel(context, authRepository, retryUploader, settings, ReminderScheduler(context, settings), pushTokens)
        advanceUntilIdle()

        vm.openGroupInvite("ABCD2345")

        assertEquals(Screen.COMMUNITY, vm.uiState.value.screen)
        assertEquals("ABCD2345", vm.uiState.value.pendingGroupInvite)
        vm.clearGroupInvite()
        assertNull(vm.uiState.value.pendingGroupInvite)
    }

    @Test
    fun openGroupInvite_whileSignedOut_waitsForSignIn() = runTest {
        advanceUntilIdle()

        vm.openGroupInvite("ABCD2345")
        assertEquals(Screen.AUTH, vm.uiState.value.screen)
        assertNull(vm.uiState.value.pendingGroupInvite)

        vm.onAuthed(makeProfile())
        assertEquals(Screen.COMMUNITY, vm.uiState.value.screen)
        assertEquals("ABCD2345", vm.uiState.value.pendingGroupInvite)
    }

    @Test
    fun openGroupInvitations_fromAPush_opensGroups_evenBeforeSignIn() = runTest {
        advanceUntilIdle()
        vm.openGroupInvitations()
        assertEquals(Screen.AUTH, vm.uiState.value.screen)

        vm.onAuthed(makeProfile())
        assertEquals(Screen.COMMUNITY, vm.uiState.value.screen)
    }

    @Test
    fun onUsernameSaved_updatesTheProfile() = runTest {
        vm.onAuthed(makeProfile())
        vm.onUsernameSaved("ryan_w")
        assertEquals("ryan_w", vm.uiState.value.profile?.username)
    }

    // ── navigateBack (system back gesture) ────────────────────────────────────

    @Test
    fun navigateBack_fromTabs_goesHome() {
        vm.onAuthed(makeProfile())
        listOf<() -> Unit>(vm::openCommunity, vm::openProfile).forEach { open ->
            open()
            assertTrue(vm.navigateBack())
            assertEquals(Screen.HOME, vm.uiState.value.screen)
        }
    }

    @Test
    fun navigateBack_fromSettingsAndMyTherapist_goesToProfile() {
        vm.onAuthed(makeProfile())

        vm.openSettings()
        assertTrue(vm.navigateBack())
        assertEquals(Screen.PROFILE, vm.uiState.value.screen)
    }

    @Test
    fun onAuthed_patientStartsOnHome_therapistOnMyContent() {
        vm.onAuthed(makeProfile())
        assertEquals(Screen.HOME, vm.uiState.value.screen)

        vm.onAuthed(makeProfile().copy(role = UserRole.THERAPIST))
        assertEquals(Screen.MY_CONTENT, vm.uiState.value.screen)
    }

    @Test
    fun patientTabs_exercisesAndProgress_goBackToHome() {
        vm.onAuthed(makeProfile())
        listOf<() -> Unit>(vm::openExercises, vm::openProgress).forEach { open ->
            open()
            assertTrue(vm.navigateBack())
            assertEquals(Screen.HOME, vm.uiState.value.screen)
        }
    }

    @Test
    fun therapistTabs_goBackToMyContent_andMyContentLeavesTheApp() {
        vm.onAuthed(makeProfile().copy(role = UserRole.THERAPIST))
        listOf<() -> Unit>(vm::openMyPatients, vm::openProfile).forEach { open ->
            open()
            assertTrue(vm.navigateBack())
            assertEquals(Screen.MY_CONTENT, vm.uiState.value.screen)
        }
        assertFalse(vm.navigateBack())
    }

    @Test
    fun therapistSettings_goToProfile_thenToMyContent() {
        vm.onAuthed(makeProfile().copy(role = UserRole.THERAPIST))
        vm.openSettings()
        assertTrue(vm.navigateBack())
        assertEquals(Screen.PROFILE, vm.uiState.value.screen)
        assertTrue(vm.navigateBack())
        assertEquals(Screen.MY_CONTENT, vm.uiState.value.screen)
    }

    @Test
    fun navigateBack_onHomeOrAuth_returnsFalse_soSystemCanExit() {
        vm.onAuthed(makeProfile())
        assertFalse(vm.navigateBack())
        assertEquals(Screen.HOME, vm.uiState.value.screen)

        vm.logout()
        assertFalse(vm.navigateBack())
        assertEquals(Screen.AUTH, vm.uiState.value.screen)
    }

    // ── Theme ─────────────────────────────────────────────────────────────────

    @Test
    fun themeMode_defaultsToDark_whenNothingSaved() = runTest {
        advanceUntilIdle()
        assertEquals(ThemeMode.DARK, vm.uiState.value.themeMode)
    }

    @Test
    fun themeMode_loadsSavedChoice() = runTest {
        every { settings.themeModeFlow } returns flowOf("light")

        val newVm = AppViewModel(context, authRepository, retryUploader, settings, ReminderScheduler(context, settings), pushTokens)
        advanceUntilIdle()

        assertEquals(ThemeMode.LIGHT, newVm.uiState.value.themeMode)
    }

    @Test
    fun setThemeMode_updatesState_andSaves() = runTest {
        vm.setThemeMode(ThemeMode.SYSTEM)
        advanceUntilIdle()

        assertEquals(ThemeMode.SYSTEM, vm.uiState.value.themeMode)
        coVerify { settings.setThemeMode("system") }
    }

    @Test
    fun themeMode_fromKey_unknownFallsBackToDark() {
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey(null))
        assertEquals(ThemeMode.DARK, ThemeMode.fromKey("purple"))
        assertEquals(ThemeMode.LIGHT, ThemeMode.fromKey("light"))
    }

    // ── Onboarding ────────────────────────────────────────────────────────────

    @Test
    fun onboarding_notSeen_isLoadedAsFalse() = runTest {
        advanceUntilIdle()
        assertEquals(false, vm.uiState.value.onboardingSeen)
    }

    @Test
    fun completeOnboarding_marksSeen_andSaves() = runTest {
        advanceUntilIdle()

        vm.completeOnboarding()
        advanceUntilIdle()

        assertEquals(true, vm.uiState.value.onboardingSeen)
        coVerify { settings.setOnboardingSeen() }
    }

    @Test
    fun physiotherapist_cannotOpenCommunity_byTabInviteOrNotification() = runTest {
        vm.onAuthed(makeProfile().copy(role = UserRole.THERAPIST))

        vm.openCommunity()
        assertEquals(Screen.MY_CONTENT, vm.uiState.value.screen)
        vm.openGroupInvite("ABCD2345")
        assertEquals(Screen.MY_CONTENT, vm.uiState.value.screen)
        assertNull(vm.uiState.value.pendingGroupInvite)
        vm.openGroupInvitations()
        assertEquals(Screen.MY_CONTENT, vm.uiState.value.screen)
    }
}

