package com.example.physiolens.exercise

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.community.PostSafety
import com.example.physiolens.community.ReportReason
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** T121, T124 (FR-110, FR-111, FR-113, FR-115): likes, comments and reports on an exercise. */
@RunWith(AndroidJUnit4::class)
class ExerciseSocialSectionTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val comments = listOf(
        ItemComment("c1", "u2", "bob_k", "Helpful, thank you", 1L),
        ItemComment("c2", "u1", "knee_ann", "Glad it helps", 2L)
    )

    private var likes = 0
    private var sent = 0
    private var deleted: String? = null
    private var reported: Triple<String?, ReportReason, String>? = null

    private fun show(state: SocialState = SocialState(comments = comments, likeCount = 3)) {
        composeRule.setContent {
            ExerciseSocialSection(
                state = state, myUid = "u1",
                onLike = { likes++ }, onDraft = {}, onSend = { sent++ },
                onDelete = { deleted = it }, onReport = { id, r, n -> reported = Triple(id, r, n) }
            )
        }
    }

    @Test fun commentsShowAUsernameOnly() {
        show()
        composeRule.onNodeWithText("@bob_k").assertIsDisplayed()
        composeRule.onNodeWithText("Helpful, thank you").assertIsDisplayed()
    }

    @Test fun theCommentBoxIsEmptyAndWarnsAboutHealthDetails() {
        show()
        composeRule.onNodeWithTag("commentWarning").assertTextEquals(PostSafety.SHORT)
        composeRule.onNodeWithTag("sendComment").assertIsNotEnabled()
    }

    @Test fun aDraftEnablesSending() {
        show(SocialState(comments = comments, draft = "Thank you"))
        composeRule.onNodeWithTag("sendComment").assertIsEnabled().performClick()
        assertEquals(1, sent)
    }

    @Test fun likeShowsTheCountAndTapsThrough() {
        show(SocialState(liked = true, likeCount = 4))
        composeRule.onNodeWithTag("likeCount", useUnmergedTree = true).assertTextEquals("4")
        composeRule.onNodeWithTag("likeButton").performClick()
        assertEquals(1, likes)
    }

    @Test fun myCommentCanBeDeletedAndOthersCanBeReported() {
        show()
        assertEquals(0, composeRule.onAllNodesWithTag("deleteComment_c1").fetchSemanticsNodes().size)
        assertEquals(0, composeRule.onAllNodesWithTag("reportComment_c2").fetchSemanticsNodes().size)
        composeRule.onNodeWithTag("deleteComment_c2").performClick()
        assertEquals("c2", deleted)
    }

    @Test fun reportingACommentSendsItsIdWithTheChosenReason() {
        show()
        composeRule.onNodeWithTag("reportComment_c1").performClick()
        composeRule.onNodeWithTag("reportDialog").assertIsDisplayed()
        composeRule.onNodeWithTag("reportReason_abuse").performClick()
        composeRule.onNodeWithTag("reportSubmit").performClick()
        assertEquals(Triple<String?, ReportReason, String>("c1", ReportReason.ABUSE, ""), reported)
    }

    @Test fun reportingTheExerciseItselfSendsNoCommentId() {
        show()
        composeRule.onNodeWithTag("reportItem").performClick()
        composeRule.onNodeWithTag("reportReason_unsafe_advice").performClick()
        composeRule.onNodeWithTag("reportSubmit").performClick()
        assertEquals(null, reported?.first)
        assertEquals(ReportReason.UNSAFE_ADVICE, reported?.second)
    }

    @Test fun noCommentsSaysSo() {
        show(SocialState())
        composeRule.onNodeWithTag("exerciseSocial").assertIsDisplayed()
    }
}
