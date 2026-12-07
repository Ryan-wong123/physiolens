package com.example.physiolens.notification

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.core.viewmodel.AppViewModel
import com.example.physiolens.dancelibrarylist.repository.DanceLibraryRepository
import com.example.physiolens.firebase.AutoRetryUploaderService
import com.example.physiolens.firebase.UserProfile
import com.example.physiolens.firebase.repository.FirebaseAuthRepository
import com.example.physiolens.safety.SafetyCopy
import com.example.physiolens.ui.theme.PhysioLensTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.unmockkAll
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Settings has the safety notice review (FR-003) and the recovery details entry (FR-004). */
@RunWith(AndroidJUnit4::class)
class SettingsSafetyEntriesTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val profile = UserProfile(uid = "u1", email = "test@example.com", displayName = "Test User", username = "tester")

    @Before
    fun setUp() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val authRepo = mockk<FirebaseAuthRepository>(relaxed = true)
        val settings = mockk<NotificationPreferencesDataStore>(relaxed = true)
        coEvery { authRepo.getCurrentUserProfile() } returns profile
        every { settings.pushEnabledFlow } returns flowOf(false)
        every { settings.onboardingSeenFlow } returns flowOf(true)
        every { settings.themeModeFlow } returns flowOf("dark")
        every { settings.notificationTimeFlow } returns flowOf(9 to 0)
        val vm = AppViewModel(
            appContext = context,
            authRepository = authRepo,
            retryUploader = mockk<AutoRetryUploaderService>(relaxed = true),
            settings = settings,
            danceLibraryRepository = mockk<DanceLibraryRepository>(relaxed = true),
            reminderScheduler = mockk<ReminderScheduler>(relaxed = true),
            pushTokens = mockk<PushTokens>(relaxed = true)
        )
        composeRule.setContent { PhysioLensTheme { SettingsScreen(appViewModel = vm, profile = profile) } }
    }

    @After
    fun tearDown() = unmockkAll()

    @Test
    fun settingsListsTheSafetyAndRecoveryEntries() {
        composeRule.onNodeWithTag("reviewSafetyNotice").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("openRecoveryContext").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("deleteAccountButton").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun reviewSafetyNoticeShowsTheNoticeReadOnlyAndCloses() {
        composeRule.onNodeWithTag("reviewSafetyNotice").performScrollTo().performClick()
        composeRule.onNodeWithTag("safetyNotice").assertIsDisplayed()
        composeRule.onNodeWithText(SafetyCopy.NOTICE_POINTS.first()).assertIsDisplayed()
        composeRule.onAllNodesWithTag("safetyAcknowledge").assertCountEquals(0)
        composeRule.onNodeWithTag("safetyClose").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("safetyNotice").assertCountEquals(0)
    }
}
