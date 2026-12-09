package com.example.physiolens.therapist

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.ui.theme.PhysioLensTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The administrator's review screen (FR-090). */
@RunWith(AndroidJUnit4::class)
class AdminReviewScreenTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val ann = PendingRequest("ann1", "ann_t", "Ann Tan", "Allied Health Professions Council", "PT-12345", 1_700_000_000_000, true)

    private fun show(onDecide: (String, ReviewDecision, String?) -> Unit, state: AdminReviewState = AdminReviewState(isAdmin = true, requests = listOf(ann))) {
        rule.setContent {
            PhysioLensTheme {
                AdminReviewScreen(state = state, onRefresh = {}, onOpenDocument = {}, onDecide = onDecide, onSignOut = {})
            }
        }
    }

    @Test
    fun showsTheRequestAndVerifiesOnlyAfterAConfirmation() {
        var decided: Triple<String, ReviewDecision, String?>? = null
        show({ u, d, n -> decided = Triple(u, d, n) })
        rule.onNodeWithText("Ann Tan").assertIsDisplayed()
        rule.onNodeWithText("Licence number: PT-12345").assertIsDisplayed()
        rule.onNodeWithTag("viewDocument_ann1").assertIsDisplayed()
        rule.onNodeWithTag("verify_ann1").performClick()
        assertEquals(null, decided)
        rule.onNodeWithTag("adminConfirm").performClick()
        assertEquals(Triple("ann1", ReviewDecision.VERIFY, null), decided)
    }

    @Test
    fun rejectingCanCarryAReason() {
        var decided: Triple<String, ReviewDecision, String?>? = null
        show({ u, d, n -> decided = Triple(u, d, n) })
        rule.onNodeWithTag("reject_ann1").performClick()
        rule.onNodeWithTag("adminNote").performTextInput("Licence not on the register")
        rule.onNodeWithTag("adminConfirm").performClick()
        assertEquals(Triple("ann1", ReviewDecision.REJECT, "Licence not on the register"), decided)
    }

    @Test
    fun theAdminHomeOffersSignOutAndNothingElse() {
        var signedOut = 0
        rule.setContent {
            PhysioLensTheme {
                AdminReviewScreen(state = AdminReviewState(isAdmin = true, requests = listOf(ann)), onRefresh = {},
                    onOpenDocument = {}, onDecide = { _, _, _ -> }, onSignOut = { signedOut++ })
            }
        }
        rule.onNodeWithTag("adminSignOut").performClick()
        assertEquals(1, signedOut)
        rule.onNodeWithText("Home").assertDoesNotExist()
        rule.onNodeWithText("Exercises").assertDoesNotExist()
        rule.onNodeWithText("Community").assertDoesNotExist()
    }

    @Test
    fun saysWhenNothingIsWaiting() {
        show({ _, _, _ -> }, AdminReviewState(isAdmin = true))
        rule.onNodeWithTag("adminEmpty").assertIsDisplayed()
    }
}
