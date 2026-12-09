package com.example.physiolens.core.routes

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The one-time notice for discarded unsynced dance sessions (T153). */
@RunWith(AndroidJUnit4::class)
class LegacyDanceNoticeDialogTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun showsTheCount_andOkClosesItForGood() {
        var oks = 0
        var discarded by mutableStateOf(2)
        composeRule.setContent {
            if (discarded > 0) LegacyDanceNoticeDialog(discarded = discarded, onOk = { oks++; discarded = 0 })
        }

        composeRule.onNodeWithText(LegacyDanceNoticeCopy.TITLE).assertIsDisplayed()
        composeRule.onNodeWithText(LegacyDanceNoticeCopy.body(2)).assertIsDisplayed()
        composeRule.onNodeWithTag("legacyDanceNoticeOk").performClick()

        assertEquals(1, oks)
        composeRule.onAllNodesWithTag("legacyDanceNotice").assertCountEquals(0)
    }
}
