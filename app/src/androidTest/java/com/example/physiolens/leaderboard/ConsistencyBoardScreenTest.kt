package com.example.physiolens.leaderboard

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.leaderboard.viewmodel.BoardUiState
import com.example.physiolens.ui.theme.PhysioLensTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The consistency board keeps the podium look of the original leaderboard (T167, FR-114, FR-110). */
@RunWith(AndroidJUnit4::class)
class ConsistencyBoardScreenTest {
    @get:Rule val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun stat(uid: String, name: String, streak: Int, week: Int = 1) = BoardStat(uid, name, streak, streak, week, 5)

    private fun show(
        state: BoardUiState,
        onMetric: (BoardMetric) -> Unit = {}
    ) {
        composeRule.setContent { PhysioLensTheme { ConsistencyBoardScreen(state, onMetric) } }
    }

    private fun state(me: String = "u3", metric: BoardMetric = BoardMetric.STREAK) = BoardUiState(
        loading = false,
        hasUsername = true,
        metric = metric,
        entries = BoardRanking.rank(
            listOf(stat("u1", "ann", 9), stat("u2", "bob", 6), stat("u3", "cat", 4), stat("u4", "dan", 2), stat("u5", "eve", 1)),
            me, metric
        )
    )

    @Test fun podiumShowsTheTopThree_andTheRestAreRows() {
        show(state())

        composeRule.onNodeWithTag("podium").assertIsDisplayed()
        listOf(1, 2, 3).forEach { composeRule.onNodeWithTag("podium_rank_$it").assertIsDisplayed() }
        composeRule.onNodeWithTag("boardEntry_u1").assertIsDisplayed()
        composeRule.onNodeWithTag("boardEntry_u4").assertIsDisplayed()
    }

    @Test fun yourPositionIsPinned_andNamesAreUsernamesOnly() {
        show(state(me = "u4"))

        composeRule.onNodeWithTag("myPositionCard").assertIsDisplayed()
        composeRule.onNodeWithText("Your position").assertIsDisplayed()
        composeRule.onAllNodesWithText("@dan (you)", useUnmergedTree = true).assertCountEquals(2) // the row and the pinned card
        composeRule.onAllNodesWithText("Photo", substring = true, ignoreCase = true).assertCountEquals(0)
    }

    @Test fun metricChips_reportTheChoice() {
        val chosen = mutableListOf<BoardMetric>()
        show(state(), onMetric = { chosen += it })

        composeRule.onNodeWithTag("boardMetric_THIS_WEEK").performClick()

        assertEquals(listOf(BoardMetric.THIS_WEEK), chosen)
    }

    @Test fun noDanceWordingAnywhere() {
        show(state())

        listOf("dance", "dancer", "similarity").forEach {
            composeRule.onAllNodesWithText(it, substring = true, ignoreCase = true).assertCountEquals(0)
        }
    }

    @Test fun thereIsNoWayToLeaveTheBoard() {
        show(state())

        composeRule.onAllNodesWithTag("leaveBoard").assertCountEquals(0)
        composeRule.onAllNodesWithTag("boardOptInCard").assertCountEquals(0)
        composeRule.onAllNodesWithText("Leave", substring = true).assertCountEquals(0)
    }

    @Test fun someoneWithoutAUsername_isToldHowToAppear() {
        show(state().copy(hasUsername = false))

        composeRule.onNodeWithTag("boardNeedsUsername").assertIsDisplayed()
    }

    @Test fun emptyBoard_showsTheEmptyState() {
        show(BoardUiState(loading = false, hasUsername = true))

        composeRule.onNodeWithTag("boardEmpty").assertIsDisplayed()
    }
}
