package com.example.physiolens.community

import com.example.physiolens.leaderboard.BoardRanking
import com.example.physiolens.leaderboard.BoardStat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** T123, T127: what can be reported, the report id, the warning text and the username-only identity. */
class ModerationTest {

    @Test fun reasons_matchTheStoredKeysInTheRules() {
        // firestore.rules and functions/moderation.js accept exactly these five (data-model.md Report.reason).
        assertEquals(
            listOf("spam", "abuse", "unsafe_advice", "personal_info", "other"),
            ReportReason.entries.map { it.key }
        )
        assertEquals(ReportReason.UNSAFE_ADVICE, ReportReason.fromKey("unsafe_advice"))
        assertNull(ReportReason.fromKey("dislike"))
        assertNull(ReportReason.fromKey(null))
    }

    @Test fun reportId_isReporterAndTargetWithSlashesReplaced() {
        assertEquals("u1_exercises~e1", ReportRules.reportId("u1", "exercises/e1"))
        assertEquals("u1_groups~g~posts~p", ReportRules.reportId("u1", "groups/g/posts/p"))
        // The same person and item always give the same id, so a second report is the same document.
        assertEquals(ReportRules.reportId("u1", "exercises/e1"), ReportRules.reportId("u1", "exercises/e1"))
    }

    @Test fun reportable_isTheFiveContentKindsAndAGroupMember() {
        val ok = listOf(
            "exercises/e1", "programs/p1", "exercises/e1/comments/c1", "programs/p1/comments/c1",
            "groups/g1/posts/p1", "groups/g1/posts/p1/replies/r1", "groups/g1/members/u2"
        )
        ok.forEach { assertTrue(it, ReportRules.isReportable(it)) }
        val bad = listOf(
            "users/u1", "users/u1/painLogs/p1", "groups/g1", "groups/g1/members", "groups/g1/bans/u2", "exercises/e1/likes/u1", "exercises/e1/", "exercises/a b",
            "leaderboardStats/u1", "", "exercises/" + "x".repeat(300)
        )
        bad.forEach { assertFalse(it, ReportRules.isReportable(it)) }
    }

    @Test fun note_isTrimmedCutAt300AndOptional() {
        assertNull(ReportRules.cleanNote("   "))
        assertEquals("rude", ReportRules.cleanNote("  rude  "))
        assertEquals(300, ReportRules.cleanNote("x".repeat(500))!!.length)
        assertEquals(300, ReportRules.NOTE_MAX)
    }

    @Test fun pathBuilders_matchTheReportableShapes() {
        assertTrue(ReportRules.isReportable(ReportRules.postPath("g", "p")))
        assertTrue(ReportRules.isReportable(ReportRules.replyPath("g", "p", "r")))
        assertTrue(ReportRules.isReportable(ReportRules.commentPath("exercises", "e", "c")))
        assertTrue(ReportRules.isReportable(ReportRules.commentPath("programs", "p", "c")))
        assertEquals("groups/g/members/u2", ReportRules.memberPath("g", "u2"))
        assertTrue(ReportRules.isReportable(ReportRules.memberPath("g", "u2")))
    }

    @Test fun warning_sayswhatNotToShareWithoutPromisingPrivacy() {
        // FR-116: names the kinds of detail to keep out, and says who can read the post.
        assertTrue(PostSafety.WARNING.contains("health", ignoreCase = true))
        assertTrue(PostSafety.WARNING.contains("pain", ignoreCase = true))
        assertTrue(PostSafety.WARNING.contains("Anyone in this group can read"))
        assertTrue(PostSafety.SHORT.isNotBlank())
    }

    @Test fun communityName_isTheUsernameAndNeverARealName() {
        assertEquals("knee_ann", communityName("knee_ann"))
        assertEquals("knee_ann", communityName("  knee_ann "))
        assertEquals("member", communityName(null))
        assertEquals("member", communityName("   "))
    }

    // ── Leaderboard ranking (T125, FR-114) ──────────────────────────────────

    private fun stat(uid: String, name: String, streak: Int, week: Int = 0) = BoardStat(uid, name, streak, streak, week, 5)

    @Test fun ranking_ordersByStreakThenWeekThenName_andSharesTies() {
        val ranked = BoardRanking.rank(
            listOf(stat("a", "ann", 3, 2), stat("b", "bob", 9, 1), stat("c", "cat", 3, 2), stat("d", "dan", 3, 4)),
            myUid = "c"
        )
        assertEquals(listOf("b", "d", "a", "c"), ranked.map { it.uid })
        assertEquals(listOf(1, 2, 3, 3), ranked.map { it.rank })
        assertTrue(ranked.single { it.uid == "c" }.isMe)
        assertFalse(ranked.single { it.uid == "a" }.isMe)
    }

    @Test fun ranking_byThisWeek_ordersByWeekThenStreakThenName_andSharesTies() {
        val ranked = BoardRanking.rank(
            listOf(stat("a", "ann", 9, 1), stat("b", "bob", 2, 4), stat("c", "cat", 5, 4), stat("d", "dan", 5, 4)),
            myUid = "a",
            metric = com.example.physiolens.leaderboard.BoardMetric.THIS_WEEK
        )
        assertEquals(listOf("c", "d", "b", "a"), ranked.map { it.uid })
        assertEquals(listOf(1, 1, 3, 4), ranked.map { it.rank })
    }

    @Test fun ranking_leavesOutEntriesWithoutAUsername() {
        val ranked = BoardRanking.rank(listOf(stat("a", "", 9), stat("b", "bob", 1)), myUid = "x")
        assertEquals(listOf("b"), ranked.map { it.uid })
    }

    @Test fun ranking_labelsAreAboutShowingUpOnly() {
        assertEquals("1 day in a row", BoardRanking.streakLabel(1))
        assertEquals("5 days in a row", BoardRanking.streakLabel(5))
        val e = BoardRanking.rank(listOf(stat("a", "ann", 2, 3)), "a").single()
        assertEquals("3 of 5 planned days this week", BoardRanking.weekLabel(e))
        assertEquals("No planned days this week", BoardRanking.weekLabel(e.copy(weekPlanned = 0)))
    }
}
