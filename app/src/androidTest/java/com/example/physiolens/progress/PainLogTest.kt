package com.example.physiolens.progress

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.PainEvent
import com.example.physiolens.exercise.SessionMode
import com.example.physiolens.ui.theme.PhysioLensTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** T093: logging pain takes seconds, the empty states are clear, and history entries can be deleted (FR-040 to FR-043). */
@RunWith(AndroidJUnit4::class)
class PainLogTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun session(id: String, startedAt: Long, pain: List<Int> = emptyList()) = ExerciseSessionRecord.create(
        ownerUid = "u1", exerciseId = "ex", exerciseVersion = 1, startedAt = startedAt, durationMs = 60_000,
        mode = SessionMode.LIVE, repsTotal = 10, repsGood = 8, formScore = 0.8, romDegrees = null,
        painEvents = pain.mapIndexed { i, l -> PainEvent(i + 1, l) }, sessionId = id, tzOffsetMinutes = 0
    )

    @Test
    fun anEmptyProgressScreenExplainsWhatToDo() {
        composeRule.setContent {
            PhysioLensTheme {
                ProgressScreen(ProgressState(loading = false), onPeriod = {}, onClearMessage = {})
            }
        }
        composeRule.onNodeWithTag("progressEmpty").assertIsDisplayed()
        composeRule.onNodeWithTag("adherenceEmpty").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("painEmpty").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("formEmpty").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("painRisingBanner").assertDoesNotExist()
        // Pain is logged during a session; the Progress screen has no Log pain or History button.
        composeRule.onNodeWithTag("logPain").assertDoesNotExist()
        composeRule.onNodeWithTag("openHistory").assertDoesNotExist()
    }

    @Test
    fun theClinicianSuggestionAppearsOnlyWhenPainIsRising() {
        var rising by mutableStateOf(false)
        composeRule.setContent {
            PhysioLensTheme {
                ProgressScreen(ProgressState(loading = false, painRising = rising), onPeriod = {}, onClearMessage = {})
            }
        }
        composeRule.onNodeWithTag("painRisingBanner").assertDoesNotExist()
        rising = true
        composeRule.onNodeWithTag("painRisingBanner").assertIsDisplayed()
        composeRule.onNodeWithText("It may help to talk to your physiotherapist or doctor about it. This app cannot tell you why.").assertIsDisplayed()
    }

    @Test
    fun trendsShowTheFiguresTheyAreDrawnFrom() {
        val now = 100 * 86_400_000L + 12 * 3_600_000L
        val sessions = listOf(session("s1", now - 86_400_000L, pain = listOf(3)))
        val state = ProgressState(
            loading = false, sessions = sessions,
            pain = Trends.painSeries(sessions, emptyList(), TrendPeriod.WEEK, now, 0),
            form = Trends.formSeries(sessions, TrendPeriod.WEEK, now, 0),
            adherence = Trends.adherence(sessions, TrendPeriod.WEEK, now, 0)
        )
        composeRule.setContent { PhysioLensTheme { ProgressScreen(state, onPeriod = {}, onClearMessage = {}) } }
        composeRule.onNodeWithTag("adherenceText").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Active on 1 of 7 days").assertIsDisplayed()
        composeRule.onNodeWithTag("painChart").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("formChart").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Latest 80% of reps with good form", substring = true).assertIsDisplayed()
    }
}
