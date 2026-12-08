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
                ProgressScreen(ProgressState(loading = false), onPeriod = {}, onLogPain = {}, onOpenHistory = {}, onClearMessage = {})
            }
        }
        composeRule.onNodeWithTag("progressEmpty").assertIsDisplayed()
        composeRule.onNodeWithTag("adherenceEmpty").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("painEmpty").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("formEmpty").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("painRisingBanner").assertDoesNotExist()
        composeRule.onNodeWithTag("logPain").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun painCanBeLoggedWithTwoTapsInUnderFifteenSeconds() {
        var saved: Pair<Int, String?>? = null
        var logging by mutableStateOf(false)
        composeRule.setContent {
            PhysioLensTheme {
                ProgressScreen(ProgressState(loading = false), onPeriod = {}, onLogPain = { logging = true }, onOpenHistory = {}, onClearMessage = {})
                if (logging) PainLogSheet(onSave = { l, n -> saved = l to n; logging = false }, onSkip = { logging = false })
            }
        }
        val started = System.nanoTime()
        composeRule.onNodeWithTag("logPain").performScrollTo().performClick()
        composeRule.onNodeWithTag("painSave").assertIsNotEnabled() // a level has to be chosen first
        composeRule.onNodeWithTag("painLevel_4").performClick()
        composeRule.onNodeWithTag("painSave").assertIsEnabled().performClick()
        val seconds = (System.nanoTime() - started) / 1_000_000_000.0

        assertEquals(4 to "", saved)
        assertTrue("took $seconds s", seconds < 15.0)
        composeRule.onNodeWithTag("painSheet").assertDoesNotExist()
    }

    @Test
    fun aNoteCanBeAddedAndSkippingSavesNothing() {
        var saved: Pair<Int, String?>? = null
        var logging by mutableStateOf(true)
        composeRule.setContent {
            PhysioLensTheme {
                if (logging) PainLogSheet(onSave = { l, n -> saved = l to n; logging = false }, onSkip = { logging = false })
            }
        }
        composeRule.onNodeWithTag("painLevel_7").performClick()
        composeRule.onNodeWithTag("painNote").performTextInput("sore after stairs")
        composeRule.onNodeWithTag("painSkip").performClick()
        assertNull(saved)
        composeRule.onNodeWithTag("painSheet").assertDoesNotExist()
    }

    @Test
    fun theClinicianSuggestionAppearsOnlyWhenPainIsRising() {
        var rising by mutableStateOf(false)
        composeRule.setContent {
            PhysioLensTheme {
                ProgressScreen(ProgressState(loading = false, painRising = rising), onPeriod = {}, onLogPain = {}, onOpenHistory = {}, onClearMessage = {})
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
        composeRule.setContent { PhysioLensTheme { ProgressScreen(state, onPeriod = {}, onLogPain = {}, onOpenHistory = {}, onClearMessage = {}) } }
        composeRule.onNodeWithTag("adherenceText").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Active on 1 of 7 days").assertIsDisplayed()
        composeRule.onNodeWithTag("painChart").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("formChart").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Latest 80% of reps with good form", substring = true).assertIsDisplayed()
    }

    @Test
    fun historyEntriesCanBeOpenedAndDeletedAfterConfirming() {
        val deleted = mutableListOf<String>()
        val log = PainLogRecord.create("u1", 6, "knee", 2_000_000L, painId = "p1")
        composeRule.setContent {
            PhysioLensTheme {
                SessionHistoryScreen(
                    state = ProgressState(loading = false, sessions = listOf(session("s1", 1_000_000L, pain = listOf(2))), logs = listOf(log)),
                    onBack = {}, onDeleteSession = { deleted += "session:$it" }, onDeleteLog = { deleted += "log:$it" }, onClearMessage = {}
                )
            }
        }
        composeRule.onNodeWithTag("history_s_s1").performClick()
        composeRule.onNodeWithText("Pain reported: level 2 at rep 1").assertIsDisplayed()
        composeRule.onNodeWithTag("delete_s_s1").performClick()
        // Keeping it deletes nothing.
        composeRule.onNodeWithTag("confirmDeleteNo").performClick()
        assertTrue(deleted.isEmpty())
        composeRule.onNodeWithTag("delete_s_s1").performClick()
        composeRule.onNodeWithTag("confirmDeleteYes").performClick()
        assertEquals(listOf("session:s1"), deleted)

        composeRule.onNodeWithTag("history_p_p1").performClick()
        composeRule.onNodeWithTag("delete_p_p1").performClick()
        composeRule.onNodeWithTag("confirmDeleteYes").performClick()
        assertEquals(listOf("session:s1", "log:p1"), deleted)
    }

    @Test
    fun anEmptyHistoryIsExplained() {
        composeRule.setContent {
            PhysioLensTheme { SessionHistoryScreen(ProgressState(loading = false), {}, {}, {}, {}) }
        }
        composeRule.onNodeWithTag("historyEmpty").assertIsDisplayed()
    }
}
