package com.example.physiolens.exercise

import com.example.physiolens.community.ReportReason
import com.example.physiolens.community.ReportSink
import com.example.physiolens.leaderboard.BoardStat
import com.example.physiolens.leaderboard.BoardStore
import com.example.physiolens.leaderboard.viewmodel.ConsistencyBoardViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** T121, T123, T125: likes, comments, reports and the opt-in board, against fakes. */
@OptIn(ExperimentalCoroutinesApi::class)
class ExerciseSocialViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() { kotlinx.coroutines.Dispatchers.setMain(dispatcher) }
    @After fun tearDown() { kotlinx.coroutines.Dispatchers.resetMain() }

    private class FakeStore : SocialStore {
        val liked = MutableStateFlow(false)
        val comments = MutableStateFlow<List<ItemComment>>(emptyList())
        var failLike = false
        var addError: String? = null
        val added = mutableListOf<String>()
        val deleted = mutableListOf<String>()
        override fun likedByMe(collection: String, itemId: String, uid: String): Flow<Boolean> = liked
        override fun comments(collection: String, itemId: String): Flow<List<ItemComment>> = comments
        override suspend fun setLiked(collection: String, itemId: String, uid: String, liked: Boolean): Result<Unit> =
            if (failLike) Result.failure(RuntimeException("x")) else { this.liked.value = liked; Result.success(Unit) }
        override suspend fun addComment(collection: String, itemId: String, uid: String, text: String): Result<Unit> =
            addError?.let { Result.failure(IllegalArgumentException(it)) } ?: run { added += text; Result.success(Unit) }
        override suspend fun deleteComment(collection: String, itemId: String, commentId: String): Result<Unit> {
            deleted += commentId; return Result.success(Unit)
        }
    }

    private class FakeReports : ReportSink {
        val sent = mutableListOf<Triple<String, ReportReason, String>>()
        var fail = false
        override suspend fun report(reporterUid: String, targetPath: String, reason: ReportReason, note: String): Result<Unit> =
            if (fail) Result.failure(RuntimeException("x")) else { sent += Triple(targetPath, reason, note); Result.success(Unit) }
    }

    private val store = FakeStore()
    private val reports = FakeReports()
    private fun vm() = ExerciseSocialViewModel(store, reports)

    @Test fun like_movesTheCountByOneAndBackWithoutDoubleCounting() = runTest(dispatcher) {
        val vm = vm()
        vm.bind("u1", "exercises", "e1", likeCount = 4)
        advanceUntilIdle()
        assertEquals(4, vm.state.value.likeCount)
        vm.toggleLike(); advanceUntilIdle()
        assertTrue(vm.state.value.liked); assertEquals(5, vm.state.value.likeCount)
        vm.toggleLike(); advanceUntilIdle()
        assertFalse(vm.state.value.liked); assertEquals(4, vm.state.value.likeCount)
    }

    @Test fun like_alreadyLikedBeforeOpeningDoesNotAddOneMore() = runTest(dispatcher) {
        store.liked.value = true
        val vm = vm()
        vm.bind("u1", "exercises", "e1", likeCount = 4) // the shared count already includes this person
        advanceUntilIdle()
        assertTrue(vm.state.value.liked); assertEquals(4, vm.state.value.likeCount)
        vm.toggleLike(); advanceUntilIdle()
        assertEquals(3, vm.state.value.likeCount)
    }

    @Test fun like_failureRollsBackAndSaysSo() = runTest(dispatcher) {
        store.failLike = true
        val vm = vm()
        vm.bind("u1", "exercises", "e1", 2); advanceUntilIdle()
        vm.toggleLike(); advanceUntilIdle()
        assertFalse(vm.state.value.liked); assertEquals(2, vm.state.value.likeCount)
        assertEquals("Could not save your like. Try again.", vm.state.value.message)
    }

    @Test fun comment_startsEmptyAndIsSentThenCleared() = runTest(dispatcher) {
        val vm = vm()
        vm.bind("u1", "exercises", "e1", 0); advanceUntilIdle()
        assertEquals("", vm.state.value.draft) // FR-115: nothing is prefilled
        assertFalse(vm.state.value.canSend)
        vm.onDraft("Helpful, thanks"); assertTrue(vm.state.value.canSend)
        vm.send(); advanceUntilIdle()
        assertEquals(listOf("Helpful, thanks"), store.added)
        assertEquals("", vm.state.value.draft)
    }

    @Test fun comment_failureKeepsTheDraftAndShowsTheReason() = runTest(dispatcher) {
        store.addError = CommentRules.NO_USERNAME
        val vm = vm()
        vm.bind("u1", "exercises", "e1", 0); advanceUntilIdle()
        vm.onDraft("Hello"); vm.send(); advanceUntilIdle()
        assertEquals("Hello", vm.state.value.draft)
        assertEquals(CommentRules.NO_USERNAME, vm.state.value.message)
        assertFalse(vm.state.value.sending)
    }

    @Test fun comment_isLimitedTo1000Characters() = runTest(dispatcher) {
        val vm = vm()
        vm.onDraft("x".repeat(1_500))
        assertEquals(1_000, vm.state.value.draft.length)
        assertEquals("  hi ".trim(), CommentRules.clean("  hi "))
    }

    @Test fun comments_showWhatTheStoreSendsAndDeleteGoesThrough() = runTest(dispatcher) {
        val vm = vm()
        vm.bind("u1", "programs", "p1", 0); advanceUntilIdle()
        store.comments.value = listOf(ItemComment("c1", "u2", "bob", "Nice", 1L))
        advanceUntilIdle()
        assertEquals(listOf("bob"), vm.state.value.comments.map { it.username })
        vm.deleteComment("c1"); advanceUntilIdle()
        assertEquals(listOf("c1"), store.deleted)
    }

    @Test fun report_itemAndCommentUseTheRightPaths() = runTest(dispatcher) {
        val vm = vm()
        vm.bind("u1", "exercises", "e1", 0); advanceUntilIdle()
        vm.report(null, ReportReason.UNSAFE_ADVICE, "bad"); advanceUntilIdle()
        vm.report("c9", ReportReason.SPAM, ""); advanceUntilIdle()
        assertEquals(
            listOf(
                Triple("exercises/e1", ReportReason.UNSAFE_ADVICE, "bad"),
                Triple("exercises/e1/comments/c9", ReportReason.SPAM, "")
            ),
            reports.sent
        )
        assertEquals(setOf("exercises/e1", "exercises/e1/comments/c9"), vm.state.value.reported)
    }

    @Test fun report_failureTellsThePersonToTryAgain() = runTest(dispatcher) {
        reports.fail = true
        val vm = vm()
        vm.bind("u1", "exercises", "e1", 0); advanceUntilIdle()
        vm.report(null, ReportReason.OTHER, ""); advanceUntilIdle()
        assertEquals("Could not send the report. Try again.", vm.state.value.message)
        assertTrue(vm.state.value.reported.isEmpty())
    }

    // ── The opt-in board ────────────────────────────────────────────────────

    private class FakeBoard : BoardStore {
        val opt = MutableStateFlow(false)
        val list = MutableStateFlow(listOf(BoardStat("u2", "bob", 4, 6, 2, 3)))
        var fail = false
        override fun entries(): Flow<List<BoardStat>> = list
        override fun optedIn(uid: String): Flow<Boolean> = opt
        override suspend fun setOptIn(uid: String, on: Boolean): Result<Unit> =
            if (fail) Result.failure(RuntimeException("x")) else { opt.value = on; Result.success(Unit) }
    }

    @Test fun board_isOffUntilThePersonJoinsAndTheyCanLeave() = runTest(dispatcher) {
        val board = FakeBoard()
        val vm = ConsistencyBoardViewModel(board)
        vm.bind("u1", hasUsername = true); advanceUntilIdle()
        assertFalse(vm.state.value.optedIn)
        assertEquals(listOf("bob"), vm.state.value.entries.map { it.username })
        assertNull(vm.state.value.me)
        vm.setOptIn(true); advanceUntilIdle()
        assertTrue(vm.state.value.optedIn)
        vm.setOptIn(false); advanceUntilIdle()
        assertFalse(vm.state.value.optedIn)
        assertFalse(board.opt.value)
    }

    @Test fun board_cannotBeJoinedWithoutAUsername() = runTest(dispatcher) {
        val board = FakeBoard()
        val vm = ConsistencyBoardViewModel(board)
        vm.bind("u1", hasUsername = false); advanceUntilIdle()
        vm.setOptIn(true); advanceUntilIdle()
        assertFalse(board.opt.value)
        assertTrue(vm.state.value.message!!.contains("username"))
    }

    @Test fun board_failureToSaveLeavesTheChoiceUnchanged() = runTest(dispatcher) {
        val board = FakeBoard().also { it.fail = true }
        val vm = ConsistencyBoardViewModel(board)
        vm.bind("u1", true); advanceUntilIdle()
        vm.setOptIn(true); advanceUntilIdle()
        assertFalse(vm.state.value.optedIn)
        assertEquals("Could not save your choice. Try again.", vm.state.value.message)
        assertFalse(vm.state.value.working)
    }
}
