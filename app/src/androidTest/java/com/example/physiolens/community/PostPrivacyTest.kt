package com.example.physiolens.community

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.physiolens.community.GroupsTestFixture.Companion.member
import com.example.physiolens.community.GroupsTestFixture.Companion.publicGroup
import com.example.physiolens.community.viewmodel.GroupsViewModel
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * T118 (FR-115, FR-116, SC-017): the posting warning is on screen before anything is typed, no post box
 * starts with any recovery data, and a post can be reported with a reason.
 */
@RunWith(AndroidJUnit4::class)
class PostPrivacyTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var fx: GroupsTestFixture
    private lateinit var vm: GroupsViewModel

    @Before
    fun setUp() {
        fx = GroupsTestFixture()
        vm = fx.newViewModel()
    }

    @After
    fun tearDown() = unmockkAll()

    private fun open(posts: List<GroupPost> = emptyList(), group: DanceGroup = publicGroup()) {
        val me = member("u1", "knee_ann")
        fx.group.value = group
        fx.membership.value = me
        fx.members.value = listOf(me)
        fx.posts.value = posts
        vm.bind("u1", "knee_ann", null)
        vm.openGroup(group.id)
        composeRule.setContent { GroupsScreen(profile = fx.profile, vm = vm, onOpenDance = {}) }
        composeRule.waitUntil(10_000) { composeRule.onAllNodesWithTag("groupPostList").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun post(id: String = "p1", uid: String = "u2") =
        GroupPost(id = id, groupId = "g1", uid = uid, displayName = "bob_k", body = "How is everyone's week?", kind = GroupPostKind.TEXT)

    @Test
    fun warningIsShownBeforeTypingAndNamesHealthDetails() {
        open()
        composeRule.onNodeWithTag("postingWarning").assertIsDisplayed()
        composeRule.onNodeWithTag("postingWarning").assertTextEquals(PostSafety.WARNING)
    }

    @Test
    fun postBoxStartsEmptyWithPostingDisabled() {
        open()
        composeRule.onNodeWithTag("postButton").assertIsNotEnabled()
        assertEquals("", vm.uiState.value.composer.text)
    }

    @Test
    fun typingEnablesPostingAndTheWarningStaysOnScreen() {
        open()
        composeRule.onNodeWithTag("groupComposerField").performTextInput("Does anyone have a tip for stairs?")
        composeRule.onNodeWithTag("postButton").assertIsEnabled()
        composeRule.onNodeWithTag("postingWarning").assertIsDisplayed()
    }

    @Test
    fun reportingAPostAsksForAReasonAndSendsItForThatPost() {
        open(posts = listOf(post()))
        composeRule.onNodeWithTag("reportPost_p1").performClick()
        composeRule.onNodeWithTag("reportDialog").assertIsDisplayed()
        composeRule.onNodeWithTag("reportSubmit").assertIsNotEnabled() // a reason first
        composeRule.onNodeWithTag("reportReason_personal_info").performClick()
        composeRule.onNodeWithTag("reportNote").performTextInput("Shares a pain score")
        composeRule.onNodeWithTag("reportSubmit").assertIsEnabled().performClick()
        composeRule.waitUntil(5_000) { composeRule.onAllNodesWithTag("reportDialog").fetchSemanticsNodes().isEmpty() }
        composeRule.waitUntil(5_000) { fx.reportsSent.isNotEmpty() }
        assertEquals(listOf(listOf<Any?>("u1", "groups/g1/posts/p1", ReportReason.PERSONAL_INFO, "Shares a pain score")), fx.reportsSent)
    }

    @Test
    fun anAuthorCannotReportTheirOwnPost() {
        open(posts = listOf(post(uid = "u1")))
        assertEquals(0, composeRule.onAllNodesWithTag("reportPost_p1").fetchSemanticsNodes().size)
    }

    @Test
    fun aGroupLedByAPhysiotherapistSaysSo() {
        open(group = publicGroup().copy(therapistOwned = true))
        composeRule.onNodeWithTag("therapistOwnedBadge").assertIsDisplayed()
    }

    @Test
    fun anOrdinaryGroupHasNoBadge() {
        open()
        assertEquals(0, composeRule.onAllNodesWithTag("therapistOwnedBadge").fetchSemanticsNodes().size)
    }
}
