package com.example.physiolens.exercise

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.ui.theme.PhysioLensTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T106 (US6, FR-010 to FR-013): the exercise detail shows the demonstration, numbered steps,
 * purpose, common mistakes, precautions, difficulty and author with date; the library narrows by
 * body area, goal, difficulty and name, and shows the education cards.
 */
@RunWith(AndroidJUnit4::class)
class ExerciseDetailTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val squat = Exercise(
        id = "e1", authorUid = "t1", authorUsername = "physio_amy", title = "Mini squat",
        bodyArea = "KNEE", goal = "strength", difficulty = 2,
        purpose = "Builds the muscles that support your knee.",
        instructions = listOf("Stand side on to the phone.", "Bend your knees a little.", "Come back to standing."),
        commonMistakes = listOf("Leaning far forward", "Rushing the movement"),
        precautions = listOf("Stop if you feel sharp pain in the knee."),
        demoVideoPath = "exerciseMedia/t1/e1/demo.mp4",
        updatedAt = 1_773_273_600_000L // 12 Mar 2026
    )

    private fun showDetail(exercise: Exercise = squat, demo: DemoState = DemoState.None) {
        rule.setContent {
            PhysioLensTheme { ExerciseDetail(exercise, changeNotice = null, onLive = {}, onTimer = {}, onBack = {}, demo = demo) }
        }
    }

    @Test
    fun detailShowsEveryPartOfTheExercise() {
        showDetail()
        rule.onNodeWithTag("exerciseByline").assertTextContains("By physio_amy, physiotherapist", substring = true)
        rule.onNodeWithTag("exerciseByline").assertTextContains("Updated 12 Mar 2026", substring = true)
        rule.onNodeWithTag("exerciseDifficulty").assertTextContains("Moderate", substring = true)
        rule.onNodeWithTag("exercisePurpose").assertTextContains("Builds the muscles", substring = true)
        rule.onNodeWithTag("exerciseStep_0").assertTextContains("1. Stand side on to the phone.")
        rule.onNodeWithTag("exerciseStep_2").assertTextContains("3. Come back to standing.")
        rule.onNodeWithTag("exerciseMistake_1").assertTextContains("Rushing the movement", substring = true)
        rule.onNodeWithTag("precautionsPanel").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("precaution_0").assertTextContains("sharp pain", substring = true)
    }

    @Test
    fun aPublicPublishedExerciseOffersShare() {
        // FR-117, T163: only items with a public share page offer a share button (private: ShareLinksTest).
        showDetail(exercise = squat.copy(visibility = Visibility.PUBLIC, status = PublishStatus.PUBLISHED))
        rule.onNodeWithTag("shareExercise").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun aHiddenExerciseOffersNoShare() {
        showDetail(exercise = squat.copy(visibility = Visibility.PUBLIC, status = PublishStatus.PUBLISHED, hidden = true))
        rule.onAllNodesWithTag("shareExercise").assertCountEquals(0)
    }

    @Test
    fun aReviewedAiAssistedExerciseShowsTheAttributionLine() {
        // Spec 002 T016, FR-015.
        showDetail(exercise = squat.copy(aiAssisted = true, aiReviewedAt = 1_773_273_600_000L))
        rule.onNodeWithTag("exerciseAiAttribution")
            .assertTextContains("Drafted with AI assistance, reviewed by @physio_amy on 12 Mar 2026")
    }

    @Test
    fun anExerciseWithoutAiTextShowsNoAttributionLine() {
        showDetail()
        rule.onAllNodesWithTag("exerciseAiAttribution").assertCountEquals(0)
    }

    @Test
    fun noDemoShowsTheWrittenStepsAndNoPlayer() {
        showDetail(demo = DemoState.None)
        rule.onAllNodesWithTag("demoPlayer").assertCountEquals(0)
        rule.onNodeWithTag("exerciseStep_0").assertIsDisplayed()
    }

    @Test
    fun anUnreachableDemoSaysSoAndKeepsTheSteps() {
        showDetail(demo = DemoState.Unavailable)
        rule.onNodeWithTag("demoUnavailable").assertIsDisplayed()
        rule.onNodeWithTag("exerciseStep_0").assertIsDisplayed()
    }

    @Test
    fun theDemoOffersReducedSpeedAndReplay() {
        showDetail(demo = DemoState.Ready("https://example.invalid/demo.mp4"))
        rule.onNodeWithTag("demoPlayer").assertIsDisplayed()
        rule.onNodeWithTag("demoSpeed_1.0").assertIsDisplayed()
        rule.onNodeWithTag("demoSpeed_0.5").performClick()
        rule.onNodeWithTag("demoSpeed_0.25").performClick()
        rule.onNodeWithTag("demoReplay").performScrollTo().assertIsDisplayed().performClick()
    }

    // ---- library ----

    private val library = listOf(
        squat,
        Exercise(id = "e2", authorUid = "t1", title = "Hip bridge", bodyArea = "HIP", goal = "mobility", difficulty = 1,
            precautions = listOf("p")),
        Exercise(id = "e3", authorUid = "t1", title = "Calf stretch", bodyArea = "KNEE", goal = "mobility", difficulty = 1,
            precautions = listOf("p"))
    )

    private fun showLibrary() {
        rule.setContent {
            PhysioLensTheme {
                var area by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
                var goal by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
                var difficulty by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Int?>(null) }
                ExerciseLibraryScreen(
                    state = ExerciseListState(loading = false, exercises = library),
                    audioOn = true, onAudio = {}, onRetry = {}, onOpen = {},
                    filter = LibraryFilter(bodyArea = area, goal = goal, difficulty = difficulty),
                    onArea = { area = it }, onGoal = { goal = it }, onDifficulty = { difficulty = it }
                )
            }
        }
    }

    private fun pick(dropdown: String, option: String) {
        rule.onNodeWithTag("${dropdown}Dropdown").performClick()
        rule.onNodeWithTag("${dropdown}Option_$option").performClick()
        rule.waitForIdle()
    }

    private fun nextPage() {
        rule.onNodeWithTag("exercisePager").performTouchInput { swipeUp() }
        rule.waitForIdle()
    }

    @Test
    fun libraryNarrowsByAreaGoalAndDifficultyDropdowns() {
        showLibrary()
        rule.onNodeWithTag("exercise_e1").assertIsDisplayed()

        pick("area", "HIP")
        rule.onNodeWithTag("exercise_e2").assertIsDisplayed()
        rule.onAllNodesWithTag("exercise_e1").assertCountEquals(0)

        pick("area", "KNEE")
        pick("goal", "mobility")
        rule.onNodeWithTag("exercise_e3").assertIsDisplayed()
        rule.onAllNodesWithTag("exercise_e1").assertCountEquals(0)

        pick("goal", "all")
        pick("area", "all")
        rule.onNodeWithTag("exercise_e1").assertIsDisplayed()

        pick("difficulty", "2")
        rule.onNodeWithTag("exercise_e1").assertIsDisplayed()
        rule.onAllNodesWithTag("exercise_e2").assertCountEquals(0)
    }

    @Test
    fun libraryExplainsAnEmptyResult_andTheFeedEndsWithTheEducationCards() {
        showLibrary()
        pick("area", "HIP")
        pick("difficulty", "2")
        rule.onNodeWithTag("libraryNoMatch").assertIsDisplayed()

        pick("difficulty", "all")
        pick("area", "all")
        repeat(library.size) { nextPage() }
        rule.onNodeWithTag("educationCards").assertIsDisplayed()
        rule.onNodeWithTag("educationCard_pain").assertIsDisplayed()
        rule.onNodeWithTag("educationFooter").assertTextContains("does not replace advice", substring = true)
    }
}
