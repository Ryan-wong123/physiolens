package com.example.physiolens.progress

import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.ui.theme.PhysioLensTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** T093: logging pain is a short flow (slide, save), and the Progress screen has an empty state. */
@RunWith(AndroidJUnit4::class)
class PainLogTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    // ── Logging pain is fast: one slide, one tap ────────────────────────────

    @Test
    fun loggingPain_needsOnlyASlideAndATap() {
        var savedLevel: Int? = null
        var savedNote: String? = null
        var skipped = false

        composeRule.setContent {
            PhysioLensTheme {
                PainLogSheet(
                    sessionId = "s1",
                    onSave = { level, note -> savedLevel = level; savedNote = note },
                    onSkip = { skipped = true }
                )
            }
        }

        composeRule.onNodeWithTag("painLevelSlider")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(7f) }
        composeRule.onNodeWithTag("painLogSave").performClick()

        assertTrue("a level should have been saved", savedLevel != null)
        assertTrue("setting the slider above 0 should raise the saved level", savedLevel!! > 0)
        assertNull("no note was typed, so none should be sent", savedNote)
        assertEquals(false, skipped)
    }

    @Test
    fun skip_savesNothing() {
        var saveCalled = false
        var skipped = false

        composeRule.setContent {
            PhysioLensTheme {
                PainLogSheet(
                    sessionId = null,
                    onSave = { _, _ -> saveCalled = true },
                    onSkip = { skipped = true }
                )
            }
        }

        composeRule.onNodeWithTag("painLogSkip").performClick()

        assertEquals(false, saveCalled)
        assertTrue(skipped)
    }

    // ── Progress screen empty state ─────────────────────────────────────────

    @Test
    fun progressScreen_showsEmptyState_whenNoSessionsOrPainLogs() {
        composeRule.setContent {
            PhysioLensTheme {
                ProgressScreen(
                    state = ProgressUiState(loading = false, sessions = emptyList(), trends = computeTrends(emptyList(), emptyList(), TrendPeriod.WEEK)),
                    onPeriodChange = {},
                    onDeleteSession = {}
                )
            }
        }

        composeRule.onNodeWithText("No progress yet").assertIsDisplayed()
    }
}
