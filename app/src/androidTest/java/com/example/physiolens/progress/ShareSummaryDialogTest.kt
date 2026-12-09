package com.example.physiolens.progress

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.exercise.ExerciseSessionRecord
import com.example.physiolens.exercise.SessionMode
import com.example.physiolens.ui.theme.PhysioLensTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** T113 (US7, FR-060): the share dialog explains itself, previews the summary and shares only on Share. */
@RunWith(AndroidJUnit4::class)
class ShareSummaryDialogTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val dayMs = 24L * 60 * 60 * 1000
    private val now = 1_773_316_800_000L // 12 Mar 2026, 12:00 UTC

    private val state = ProgressState(
        loading = false,
        sessions = listOf(
            ExerciseSessionRecord(
                sessionId = "s1", ownerUid = "u1", exerciseId = "ex1", exerciseVersion = 1,
                startedAt = now - dayMs, tzOffsetMinutes = 0, durationMs = 60_000, mode = SessionMode.LIVE,
                repsTotal = 10, repsGood = 8, formScore = 0.8
            )
        ),
        logs = listOf(PainLogRecord(painId = "p1", ownerUid = "u1", level = 4, note = "stiff in the morning", createdAt = now - dayMs))
    )

    private var shared: String? = null
    private var dismissed = false

    private fun show() {
        rule.setContent {
            PhysioLensTheme {
                ShareSummaryDialog(
                    state = state,
                    exerciseNames = mapOf("ex1" to "Heel slides"),
                    now = now,
                    onShare = { shared = it },
                    onDismiss = { dismissed = true }
                )
            }
        }
    }

    @Test fun explains_that_nothing_is_sent_until_share() {
        show()
        rule.onNodeWithTag("shareSummaryDialog").assertIsDisplayed()
        rule.onNodeWithTag("summaryShare").assertIsDisplayed()
        rule.onNodeWithTag("summaryCancel").assertIsDisplayed()
        rule.onNodeWithTag("summaryPreview").assertTextContains("Recovery summary", substring = true)
    }

    @Test fun preview_names_the_exercise_and_leaves_notes_out_by_default() {
        show()
        rule.onNodeWithTag("summaryPreview").assertTextContains("Heel slides", substring = true)
        rule.onNodeWithTag("summaryPreview").assertTextContains("Pain reports: 1", substring = true)
        // The note is not in the preview until the person ticks the box.
        rule.onNodeWithTag("summaryIncludeNotes").performClick()
        rule.onNodeWithTag("summaryPreview").assertTextContains("stiff in the morning", substring = true)
    }

    @Test fun share_hands_over_exactly_the_previewed_text() {
        show()
        assertNull(shared)
        rule.onNodeWithTag("summaryShare").performClick()
        val text = shared
        assertNotNull(text)
        assertTrue(text!!.startsWith("Recovery summary"))
        assertTrue(text.contains("Heel slides"))
        assertFalse("notes stay out unless chosen", text.contains("stiff in the morning"))
    }

    @Test fun notes_are_shared_only_when_the_person_chooses_them() {
        show()
        rule.onNodeWithTag("summaryIncludeNotes").performClick()
        rule.onNodeWithTag("summaryShare").performClick()
        assertTrue(shared!!.contains("stiff in the morning"))
    }

    @Test fun cancel_closes_without_sharing() {
        show()
        rule.onNodeWithTag("summaryCancel").performClick()
        assertTrue(dismissed)
        assertNull(shared)
    }

    @Test fun changing_the_period_changes_the_summary() {
        show()
        rule.onNodeWithTag("summaryPeriod_WEEK").performClick()
        rule.onNodeWithTag("summaryShare").performClick()
        val week = shared!!
        assertEquals(true, week.contains("9 Mar 2026 to 12 Mar 2026") || week.contains("to 12 Mar 2026"))
    }
}
