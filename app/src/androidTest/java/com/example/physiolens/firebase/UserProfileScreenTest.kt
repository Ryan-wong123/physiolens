package com.example.physiolens.firebase

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The PhysioLens profile (T134): header, the person's own consistency card
 * (FR-051, FR-052), the consistency board entry (FR-114) and, for patients,
 * "My therapist" (US9). The dance profile's points, levels, badges, weekly
 * challenges and video tabs are gone (FR-070).
 */
@RunWith(AndroidJUnit4::class)
class UserProfileScreenTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val alice = UserProfile(
        uid = "u1", email = "alice@example.com", displayName = "Alice Tan", username = "alice"
    )

    private fun setScreen(
        profile: UserProfile = alice,
        onLogout: () -> Unit = {},
        onOpenSettings: () -> Unit = {},
        onOpenMyTherapist: (() -> Unit)? = null,
        onOpenBoard: (() -> Unit)? = null
    ) {
        composeRule.setContent {
            UserProfileScreen(
                profile = profile,
                onLogout = onLogout,
                onOpenSettings = onOpenSettings,
                onOpenMyTherapist = onOpenMyTherapist,
                onOpenBoard = onOpenBoard,
                // The real card takes its view model from Hilt; a stand-in shows where it goes.
                consistency = { modifier ->
                    Box(modifier.testTag("consistencySlot")) { Text("consistency for ${profile.uid}") }
                }
            )
        }
    }

    // ── Header ───────────────────────────────────────────────────────────────

    @Test
    fun header_showsNameUsernameEmailSettingsAndLogout() {
        setScreen()

        composeRule.onNodeWithText("Alice Tan").assertIsDisplayed()
        composeRule.onNodeWithText("@alice").assertIsDisplayed()
        composeRule.onNodeWithText("alice@example.com").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Settings").assertIsDisplayed()
        composeRule.onNodeWithText("Logout").assertIsDisplayed()
        composeRule.onNodeWithTag("profileAvatar").assertIsDisplayed()
    }

    @Test
    fun header_blankNameAndMissingEmail_fallBackToDefaults() {
        setScreen(profile = UserProfile(uid = "u2", email = null, displayName = "  "))

        composeRule.onNodeWithText("User").assertIsDisplayed()
        composeRule.onNodeWithText("-").assertIsDisplayed()
    }

    @Test
    fun clickSettings_invokesOnOpenSettings() {
        var opened = 0
        setScreen(onOpenSettings = { opened++ })

        composeRule.onNodeWithContentDescription("Settings").performClick()

        assertEquals(1, opened)
    }

    @Test
    fun clickLogout_invokesOnLogout() {
        var loggedOut = 0
        setScreen(onLogout = { loggedOut++ })

        composeRule.onNodeWithText("Logout").performClick()

        assertEquals(1, loggedOut)
    }

    // ── Consistency, board and therapist ─────────────────────────────────────

    @Test
    fun consistencyCard_isShownForTheProfileOwner() {
        setScreen()

        composeRule.onNodeWithTag("consistencySlot").assertIsDisplayed()
        composeRule.onNodeWithText("consistency for u1").assertIsDisplayed()
    }

    @Test
    fun boardButton_opensTheConsistencyBoard() {
        var opened = 0
        setScreen(onOpenBoard = { opened++ })

        composeRule.onNodeWithTag("openConsistencyBoard").performClick()

        assertEquals(1, opened)
    }

    @Test
    fun myTherapist_isOfferedToPatientsOnly() {
        var opened = 0
        setScreen(onOpenMyTherapist = { opened++ })
        composeRule.onNodeWithTag("openMyTherapist").performClick()
        assertEquals(1, opened)
    }

    @Test
    fun myTherapist_isHiddenForTherapists() {
        setScreen(profile = alice.copy(role = UserRole.THERAPIST), onOpenMyTherapist = {})

        composeRule.onAllNodesWithTag("openMyTherapist").assertCountEquals(0)
    }

    @Test
    fun retiredDanceProfileParts_areGone() {
        setScreen(onOpenBoard = {})

        listOf("Points", "Achievement", "Weekly challenges", "View all", "Liked", "Uploads").forEach {
            composeRule.onAllNodesWithText(it, substring = true, ignoreCase = true).assertCountEquals(0)
        }
        composeRule.onAllNodesWithTag("streakRingAvatar").assertCountEquals(0)
    }
}
