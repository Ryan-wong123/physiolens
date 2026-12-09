package com.example.physiolens.exercise

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.ui.theme.PhysioLensTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The Exercises tab: three drop-down filters over a full-screen vertical feed (T107, FR-010, FR-011). */
@RunWith(AndroidJUnit4::class)
class ExerciseLibraryScreenTest {
    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun ex(id: String, title: String, area: String, goal: String, difficulty: Int) = Exercise(
        id = id, authorUid = "t1", authorUsername = "pat", title = title, bodyArea = area, goal = goal,
        difficulty = difficulty, purpose = "Purpose of $title"
    )

    private val list = ExerciseListState(
        loading = false,
        exercises = listOf(
            ex("a", "Knee bend", "KNEE", "Strength", 1),
            ex("b", "Hip bridge", "HIP", "Mobility", 3),
            ex("c", "Calf raise", "KNEE", "Mobility", 2)
        )
    )

    private var area by mutableStateOf<String?>(null)
    private var goal by mutableStateOf<String?>(null)
    private var difficulty by mutableStateOf<Int?>(null)
    private var opened: Exercise? = null
    private var audio by mutableStateOf(true)

    private fun show(state: ExerciseListState = list) {
        area = null; goal = null; difficulty = null; opened = null
        composeRule.setContent {
            PhysioLensTheme {
                ExerciseLibraryScreen(
                    state = state,
                    audioOn = audio,
                    onAudio = { audio = it },
                    onRetry = {},
                    onOpen = { opened = it },
                    filter = LibraryFilter(bodyArea = area, goal = goal, difficulty = difficulty),
                    onArea = { area = it },
                    onGoal = { goal = it },
                    onDifficulty = { difficulty = it }
                )
            }
        }
    }

    @Test fun threeDropdowns_sitInOneRowAtTheTop_andTheFeedShowsTheFirstExercise() {
        show()

        listOf("areaDropdown", "goalDropdown", "difficultyDropdown").forEach { composeRule.onNodeWithTag(it).assertIsDisplayed() }
        val tops = listOf("areaDropdown", "goalDropdown", "difficultyDropdown").map {
            composeRule.onNodeWithTag(it).fetchSemanticsNode().boundsInRoot
        }
        assertEquals("same row", tops[0].top, tops[1].top, 1f)
        assertEquals("same row", tops[1].top, tops[2].top, 1f)
        assert(tops[0].right <= tops[1].left + 1f && tops[1].right <= tops[2].left + 1f) { "side by side, not stacked" }
        composeRule.onNodeWithText("Knee bend").assertIsDisplayed()
        composeRule.onNodeWithTag("exercisePager").assertIsDisplayed()
    }

    @Test fun pickingABodyArea_narrowsTheFeed_andAllClearsIt() {
        show()

        composeRule.onNodeWithTag("areaDropdown").performClick()
        composeRule.onNodeWithTag("areaOption_HIP").performClick()
        composeRule.waitForIdle()
        assertEquals("HIP", area)
        composeRule.onNodeWithText("Hip bridge").assertIsDisplayed()

        composeRule.onNodeWithTag("areaDropdown").performClick()
        composeRule.onNodeWithTag("areaOption_all").performClick()
        composeRule.waitForIdle()
        assertNull(area)
        composeRule.onNodeWithText("Knee bend").assertIsDisplayed()
    }

    @Test fun goalAndDifficultyDropdowns_applyTogether_andNoMatchSaysSo() {
        show()

        composeRule.onNodeWithTag("goalDropdown").performClick()
        composeRule.onNodeWithTag("goalOption_Strength").performClick()
        composeRule.onNodeWithTag("difficultyDropdown").performClick()
        composeRule.onNodeWithTag("difficultyOption_3").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("libraryNoMatch").assertIsDisplayed()
        composeRule.onNodeWithTag("goalDropdown").assertIsDisplayed()
    }

    @Test fun swipingUp_movesToTheNextExercise() {
        show()

        composeRule.onNodeWithTag("exercisePager").performTouchInput { swipeUp() }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Hip bridge").assertIsDisplayed()
    }

    @Test fun openExercise_opensTheCurrentOne() {
        show()

        composeRule.onNodeWithTag("openExercise_a").performClick()

        assertEquals("a", opened?.id)
    }

    @Test fun spokenCuesToggle_isStillThere() {
        show()

        composeRule.onNodeWithTag("audioCuesSwitch").performClick()

        assertEquals(false, audio)
    }

    @Test fun emptyAndErrorStates_stillRead() {
        show(ExerciseListState(loading = false, exercises = emptyList()))
        composeRule.onNodeWithText("No exercises yet").assertIsDisplayed()
    }

    @Test fun loadError_offersRetry() {
        show(ExerciseListState(loading = false, exercises = emptyList(), loadFailed = true))
        composeRule.onNodeWithTag("exerciseLoadError").assertIsDisplayed()
        composeRule.onNodeWithText("Try again").assertIsDisplayed()
    }
}
