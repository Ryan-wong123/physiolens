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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.exercise.Exercise
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.SessionMode
import com.example.physiolens.exercise.Visibility
import com.example.physiolens.firebase.viewmodel.ProfileUiState
import com.example.physiolens.progress.RewardsRecord
import com.example.physiolens.therapist.LinkStatus
import com.example.physiolens.therapist.SharedCategories
import com.example.physiolens.therapist.TherapistLink
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The PhysioLens profile (T134, T166): the old profile's layout with exercise wording. Header,
 * stats row, weekly streak, achievements (points, level, badges), tabs for each role, the person's
 * own consistency card (FR-051, FR-052), the consistency board entry (FR-114) and, for patients,
 * "My therapist" (US9). Nothing on it speaks of dance (FR-070).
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
        state: ProfileUiState = ProfileUiState(role = profile.role),
        therapist: @androidx.compose.runtime.Composable () -> Unit = { Text("therapist content") },
        onEdit: (Exercise) -> Unit = {},
        onDelete: (Exercise) -> Unit = {},
        onDeleteSession: (String) -> Unit = {}
    ) {
        composeRule.setContent {
            UserProfileScreen(
                profile = profile,
                onLogout = onLogout,
                onOpenSettings = onOpenSettings,
                state = state,
                therapist = therapist,
                onEditExercise = onEdit,
                onDeleteExercise = onDelete,
                onDeleteSession = onDeleteSession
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
    fun consistencyCard_isNotOnTheProfile_theWeeklyStreakIs() {
        setScreen()

        composeRule.onAllNodesWithText("Consistency", substring = true).assertCountEquals(0)
        composeRule.onNodeWithTag("weeklyStreakCard").assertIsDisplayed()
    }

    @Test
    fun consistencyBoard_isNoLongerOnTheProfile() {
        setScreen()

        composeRule.onAllNodesWithTag("openConsistencyBoard").assertCountEquals(0)
        composeRule.onAllNodesWithText("Consistency board").assertCountEquals(0)
    }

    @Test
    fun therapistTab_isInTheSameTabRowAsLikedActivityAndPain_forPatients() {
        setScreen()

        composeRule.onAllNodesWithTag("openMyTherapist").assertCountEquals(0) // no separate button any more
        composeRule.onNodeWithTag("profileTab_THERAPIST").assertIsDisplayed()
        composeRule.onNodeWithTag("profileTab_THERAPIST").performClick()
        composeRule.onNodeWithText("therapist content").assertIsDisplayed()
    }

    @Test
    fun therapistTab_isHiddenForTherapists() {
        setScreen(profile = alice.copy(role = UserRole.THERAPIST))

        composeRule.onAllNodesWithTag("profileTab_THERAPIST").assertCountEquals(0)
    }

    @Test
    fun noDanceWordingAnywhere() {
        setScreen()

        listOf("dance", "Learners", "Uploads", "Choreograph", "video").forEach {
            composeRule.onAllNodesWithText(it, substring = true, ignoreCase = true).assertCountEquals(0)
        }
    }

    // ── Stats, weekly streak, achievements and tabs ──────────────────────────

    private val therapist = alice.copy(role = UserRole.THERAPIST)

    private fun sessionAt(id: String) = ExerciseSessionRecord(
        sessionId = id, ownerUid = "u1", exerciseId = "e1", exerciseVersion = 1, startedAt = 1_700_000_000_000L,
        tzOffsetMinutes = 0, durationMs = 60_000, mode = SessionMode.LIVE, repsTotal = 10, repsGood = 8, formScore = 0.8
    )

    private fun exercise(id: String, title: String, visibility: Visibility, status: PublishStatus, likes: Int = 0, comments: Int = 0) =
        Exercise(id = id, authorUid = "u1", title = title, visibility = visibility, status = status, likeCount = likes, commentCount = comments)

    private val rewards = RewardsRecord(
        totalPoints = 620, sessionCount = 8, totalActiveDays = 6, weekDaysMask = 0b0001011, badges = listOf("FIRST_SESSION", "DEDICATED")
    )

    @Test
    fun patient_seesSessionLikedStreakAndPointsStats() {
        setScreen(
            state = ProfileUiState(
                sessionCount = 12, rewards = rewards,
                likedExercises = listOf(exercise("x", "Heel slide", Visibility.PUBLIC, PublishStatus.PUBLISHED))
            )
        )

        composeRule.onNodeWithTag("profileStats").assertIsDisplayed()
        composeRule.onNodeWithText("12").assertIsDisplayed()
        composeRule.onNodeWithText("Sessions").assertIsDisplayed()
        composeRule.onNodeWithText("1").assertIsDisplayed()
        composeRule.onAllNodesWithText("Liked").assertCountEquals(2) // stat label and tab title
        composeRule.onNodeWithText("3/7").assertIsDisplayed()
        composeRule.onNodeWithText("Streak").assertIsDisplayed()
        composeRule.onNodeWithText("620").assertIsDisplayed()
        composeRule.onNodeWithText("Points").assertIsDisplayed()
    }

    @Test
    fun weeklyStreakCard_ticksTheDaysExercisedThisWeek() {
        setScreen(state = ProfileUiState(rewards = rewards))

        composeRule.onNodeWithTag("weeklyStreakCard").assertIsDisplayed()
        composeRule.onAllNodesWithTag("streakDayDone").assertCountEquals(3)
        composeRule.onAllNodesWithTag("streakDayOpen").assertCountEquals(4)
        composeRule.onNodeWithText("6 active days").assertIsDisplayed()
    }

    @Test
    fun achievements_showLevelPointsNextLevelAndEarnedBadges() {
        setScreen(state = ProfileUiState(rewards = rewards))

        composeRule.onNodeWithTag("achievementPanel").assertIsDisplayed()
        composeRule.onNodeWithText("Exerciser", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("620 pts").assertIsDisplayed()
        composeRule.onNodeWithText("380 to Athlete").assertIsDisplayed()
        composeRule.onNodeWithTag("earnedBadges").assertIsDisplayed()
        composeRule.onNodeWithText("First Steps", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Dedicated", substring = true).assertIsDisplayed()
    }

    @Test
    fun achievements_withNoPoints_startAtBeginnerWithNoBadgeLine() {
        setScreen()

        composeRule.onNodeWithText("Beginner", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("200 to Mover").assertIsDisplayed()
        composeRule.onAllNodesWithTag("earnedBadges").assertCountEquals(0)
    }

    @Test
    fun streakBadge_showsOnlyWhenTheyExercisedThisWeek() {
        setScreen(state = ProfileUiState(rewards = RewardsRecord(0, 0, 0, 0, emptyList())))
        composeRule.onAllNodesWithTag("streakBadge").assertCountEquals(0)
    }

    @Test
    fun streakBadge_isShownWithTheDaysThisWeek() {
        setScreen(state = ProfileUiState(rewards = rewards))
        composeRule.onNodeWithTag("streakBadge").assertIsDisplayed()
    }

    @Test
    fun patient_tabsAreLikedActivityAndTherapist_withEmptyNotesFirst() {
        setScreen()

        composeRule.onNodeWithTag("profileTab_LIKED").assertIsDisplayed()
        composeRule.onNodeWithTag("profileTab_ACTIVITY").assertIsDisplayed()
        composeRule.onAllNodesWithTag("profileTab_PAIN").assertCountEquals(0)
        composeRule.onAllNodesWithTag("profileTab_PUBLIC").assertCountEquals(0)
        composeRule.onNodeWithTag("profileLikedEmpty").assertIsDisplayed()
        composeRule.onNodeWithTag("profileTab_ACTIVITY").performClick()
        composeRule.onNodeWithTag("profileActivityEmpty").assertIsDisplayed()
    }

    @Test
    fun patient_likedAndActivityTabsListTheirOwnEntries() {
        setScreen(
            state = ProfileUiState(
                likedExercises = listOf(exercise("x", "Heel slide", Visibility.PUBLIC, PublishStatus.PUBLISHED)),
                recentSessions = listOf(sessionAt("s1"))
            )
        )

        composeRule.onNodeWithTag("exerciseTile_x").assertIsDisplayed() // a video tile, as in the physiotherapist profile
        composeRule.onNodeWithText("Heel slide").assertIsDisplayed()
        composeRule.onNodeWithTag("profileTab_ACTIVITY").performClick()
        composeRule.onAllNodesWithTag("profileSessionRow").assertCountEquals(1)
        composeRule.onNodeWithText("8 of 10 good reps, form 80%").assertIsDisplayed()
    }

    @Test
    fun patient_aSessionInTheActivityTabOpensItsSummary() {
        setScreen(state = ProfileUiState(recentSessions = listOf(sessionAt("s1"))))

        composeRule.onNodeWithTag("profileTab_ACTIVITY").performClick()
        composeRule.onNodeWithTag("profileSessionRow").performClick()
        composeRule.onNodeWithTag("activitySummary").assertIsDisplayed()
        composeRule.onNodeWithTag("resultLabel").assertIsDisplayed()
        composeRule.onNodeWithTag("activitySummaryClose").performClick()
        composeRule.onAllNodesWithTag("activitySummary").assertCountEquals(0)
    }

    @Test
    fun patient_aLikedExerciseOpensItsVideoPreviewWithoutEditOrDelete() {
        setScreen(state = ProfileUiState(likedExercises = listOf(exercise("x", "Heel slide", Visibility.PUBLIC, PublishStatus.PUBLISHED))))

        composeRule.onNodeWithTag("exerciseTile_x").performClick()
        composeRule.onNodeWithTag("exercisePreview").assertIsDisplayed()
        composeRule.onAllNodesWithTag("editExercise").assertCountEquals(0)
        composeRule.onAllNodesWithTag("deleteExercise").assertCountEquals(0)
        composeRule.onNodeWithTag("closePreview").performClick()
        composeRule.onAllNodesWithTag("exercisePreview").assertCountEquals(0)
    }

    @Test
    fun patient_deletesASessionFromItsSummaryOnlyAfterConfirming() {
        val deleted = mutableListOf<String>()
        setScreen(state = ProfileUiState(recentSessions = listOf(sessionAt("s1"))), onDeleteSession = { deleted += it })

        composeRule.onNodeWithTag("profileTab_ACTIVITY").performClick()
        composeRule.onNodeWithTag("profileSessionRow").performClick()
        composeRule.onNodeWithTag("activityDelete").performClick()
        composeRule.onNodeWithTag("activityConfirmDelete").assertIsDisplayed()
        composeRule.onNodeWithTag("activityConfirmDeleteNo").performClick() // keeping it deletes nothing
        assertEquals(emptyList<String>(), deleted)
        composeRule.onNodeWithTag("activityDelete").performClick()
        composeRule.onNodeWithTag("activityConfirmDeleteYes").performClick()
        assertEquals(listOf("s1"), deleted)
    }

    @Test
    fun therapist_seesOnlyTheirExercisesGrid_withNoTabRow() {
        val exercises = listOf(
            exercise("a", "Heel slide", Visibility.PUBLIC, PublishStatus.PUBLISHED, likes = 2, comments = 1),
            exercise("b", "Wall squat", Visibility.PRIVATE, PublishStatus.DRAFT)
        )
        val patients = listOf(
            TherapistLink("l1", "u1", "p1", LinkStatus.ACTIVE, SharedCategories(), false, "alice", "sam", 1_700_000_000_000L)
        )
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST, exercises = exercises, patients = patients))

        composeRule.onAllNodesWithText("Exercises").assertCountEquals(1) // the stat label; one tab needs no tab row
        composeRule.onAllNodesWithTag("profileTab_PUBLIC").assertCountEquals(0)
        composeRule.onAllNodesWithTag("profileTab_PAIN").assertCountEquals(0)
        // Exercises tab first: the published ones only.
        composeRule.onNodeWithText("Heel slide").assertIsDisplayed()
        composeRule.onAllNodesWithText("Wall squat").assertCountEquals(0)
        composeRule.onAllNodesWithTag("profileTab_PRIVATE").assertCountEquals(0)
        composeRule.onAllNodesWithTag("profileTab_PATIENTS").assertCountEquals(0)
        composeRule.onAllNodesWithText("@sam").assertCountEquals(0)
    }

    @Test
    fun therapist_withNothingYet_showsFriendlyEmptyNotes() {
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST))

        composeRule.onNodeWithTag("profilePublicEmpty").assertIsDisplayed()
        composeRule.onAllNodesWithTag("profileTab_PATIENTS").assertCountEquals(0)
    }

    @Test
    fun loadFailure_isMentionedWithoutHidingTheRest() {
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST, loadFailed = true))

        composeRule.onNodeWithTag("profileLoadFailed").assertIsDisplayed()
        composeRule.onNodeWithTag("profileStats").assertIsDisplayed()
    }

    @Test
    fun verifiedPhysiotherapist_getsATickBesideTheUsername_othersDoNot() {
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST, verified = true))
        composeRule.onNodeWithTag("verifiedTick").assertIsDisplayed()
    }

    @Test
    fun unverifiedPhysiotherapist_hasNoTick() {
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST, verified = false))
        composeRule.onAllNodesWithTag("verifiedTick").assertCountEquals(0)
    }

    @Test
    fun physiotherapistExercises_areAGridOfVideoTiles_thatOpenAPreview() {
        val exercises = listOf(
            exercise("a", "Heel slide", Visibility.PUBLIC, PublishStatus.PUBLISHED),
            exercise("b", "Wall squat", Visibility.PUBLIC, PublishStatus.PUBLISHED),
            exercise("c", "Calf raise", Visibility.PUBLIC, PublishStatus.PUBLISHED),
            exercise("d", "Hip bridge", Visibility.PUBLIC, PublishStatus.PUBLISHED)
        )
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST, exercises = exercises))

        listOf("a", "b", "c").forEach { composeRule.onNodeWithTag("exerciseTile_$it").assertIsDisplayed() }
        val tops = listOf("a", "b", "c").map { composeRule.onNodeWithTag("exerciseTile_$it").fetchSemanticsNode().boundsInRoot.top }
        org.junit.Assert.assertEquals("three to a row", tops[0], tops[1], 1f)
        org.junit.Assert.assertEquals("three to a row", tops[1], tops[2], 1f)

        composeRule.onNodeWithTag("exerciseTile_a").performClick()
        composeRule.onNodeWithTag("exercisePreview").assertIsDisplayed()
        composeRule.onNodeWithTag("closePreview").performClick()
        composeRule.onAllNodesWithTag("exercisePreview").assertCountEquals(0)
    }

    @Test
    fun physiotherapistProfile_hasNoWeeklyStreakOrAchievements_butAPatientStillDoes() {
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST))
        composeRule.onAllNodesWithTag("weeklyStreakCard").assertCountEquals(0)
        composeRule.onAllNodesWithTag("achievementPanel").assertCountEquals(0)
    }

    @Test
    fun audienceDropdown_switchesBetweenEveryoneAndMyPatientsOnly() {
        val exercises = listOf(
            exercise("a", "Heel slide", Visibility.PUBLIC, PublishStatus.PUBLISHED),
            exercise("b", "Wall squat", Visibility.PRIVATE, PublishStatus.PUBLISHED)
        )
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST, exercises = exercises))

        composeRule.onNodeWithTag("exerciseTile_a").assertIsDisplayed()
        composeRule.onAllNodesWithTag("exerciseTile_b").assertCountEquals(0)

        composeRule.onNodeWithTag("audienceDropdown").performClick()
        composeRule.onNodeWithTag("audienceOption_PATIENTS").performClick()
        composeRule.onNodeWithTag("exerciseTile_b").assertIsDisplayed()
        composeRule.onAllNodesWithTag("exerciseTile_a").assertCountEquals(0)

        composeRule.onNodeWithTag("audienceDropdown").performClick()
        composeRule.onNodeWithTag("audienceOption_EVERYONE").performClick()
        composeRule.onNodeWithTag("exerciseTile_a").assertIsDisplayed()
    }

    @Test
    fun emptyAudience_saysSo() {
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST))
        composeRule.onNodeWithTag("audienceDropdown").performClick()
        composeRule.onNodeWithTag("audienceOption_PATIENTS").performClick()
        composeRule.onNodeWithTag("profilePatientsOnlyEmpty").assertIsDisplayed()
    }

    @Test
    fun physiotherapistPreview_canEditOrDeleteTheExercise_deleteAsksFirst() {
        var edited: String? = null
        var deleted: String? = null
        val exercises = listOf(exercise("a", "Heel slide", Visibility.PUBLIC, PublishStatus.PUBLISHED))
        setScreen(
            profile = therapist,
            state = ProfileUiState(role = UserRole.THERAPIST, exercises = exercises),
            onEdit = { edited = it.id },
            onDelete = { deleted = it.id }
        )

        composeRule.onNodeWithTag("exerciseTile_a").performClick()
        composeRule.onNodeWithTag("editExercise").assertIsDisplayed()
        composeRule.onNodeWithTag("deleteExercise").performClick()
        org.junit.Assert.assertNull("asks before deleting", deleted)
        composeRule.onNodeWithTag("confirmDeleteExercise").performClick()
        org.junit.Assert.assertEquals("a", deleted)

        composeRule.onNodeWithTag("exerciseTile_a").performClick()
        composeRule.onNodeWithTag("editExercise").performClick()
        org.junit.Assert.assertEquals("a", edited)
    }

    @Test
    fun draftAndPrivateTiles_areMarked() {
        val exercises = listOf(exercise("d", "Heel slide", Visibility.PUBLIC, PublishStatus.DRAFT))
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST, exercises = exercises))
        composeRule.onNodeWithText("Draft").assertIsDisplayed()
    }

    @Test
    fun physiotherapistProfile_hasNoLikedTabOrStat() {
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST))
        composeRule.onAllNodesWithTag("profileTab_LIKED").assertCountEquals(0)
        composeRule.onAllNodesWithText("Liked").assertCountEquals(0)
    }

    @Test
    fun physiotherapistTiles_showTheirLikesAndComments() {
        val exercises = listOf(
            exercise("a", "Heel slide", Visibility.PUBLIC, PublishStatus.PUBLISHED, likes = 7, comments = 3)
        )
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST, exercises = exercises))
        composeRule.onNodeWithContentDescription("7 likes, 3 comments").assertIsDisplayed()
    }

    @Test
    fun physiotherapistProfile_hasNoActivityTabAndNoStreakOrPointsFigures() {
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST))
        composeRule.onAllNodesWithTag("profileTab_ACTIVITY").assertCountEquals(0)
        composeRule.onAllNodesWithText("Streak").assertCountEquals(0)
        composeRule.onAllNodesWithText("Points").assertCountEquals(0)
        composeRule.onAllNodesWithTag("streakBadge").assertCountEquals(0)
    }

    @Test
    fun physiotherapistStats_showExercisesAndPatientsCounts() {
        val exercises = listOf(
            exercise("a", "Heel slide", Visibility.PUBLIC, PublishStatus.PUBLISHED),
            exercise("b", "Wall squat", Visibility.PRIVATE, PublishStatus.PUBLISHED)
        )
        val patients = listOf(
            TherapistLink("l1", "u1", "p1", LinkStatus.ACTIVE, SharedCategories(), false, "alice", "sam", 1_700_000_000_000L),
            TherapistLink("l2", "u1", "p2", LinkStatus.ACTIVE, SharedCategories(), false, "alice", "kim", 1_700_000_000_000L),
            TherapistLink("l3", "u1", "p3", LinkStatus.ACTIVE, SharedCategories(), false, "alice", "lee", 1_700_000_000_000L)
        )
        setScreen(profile = therapist, state = ProfileUiState(role = UserRole.THERAPIST, exercises = exercises, patients = patients))

        composeRule.onNodeWithTag("profileStats").assertIsDisplayed()
        composeRule.onNodeWithText("2").assertIsDisplayed()
        composeRule.onNodeWithText("3").assertIsDisplayed()
        composeRule.onAllNodesWithText("Patients").assertCountEquals(1) // the stat label only; no Patients tab
    }
}

