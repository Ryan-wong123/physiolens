package com.example.physiolens.community

/**
 * Why someone reports content (data-model.md `Report.reason`; firestore.rules `reports`). The keys are
 * what is stored and must match the rules and `functions/moderation.js`.
 */
enum class ReportReason(val key: String, val label: String) {
    SPAM("spam", "Spam or advertising"),
    ABUSE("abuse", "Rude, hateful or harassing"),
    UNSAFE_ADVICE("unsafe_advice", "Unsafe medical advice"),
    PERSONAL_INFO("personal_info", "Shares someone's personal or health information"),
    OTHER("other", "Something else");

    companion object {
        fun fromKey(key: String?): ReportReason? = entries.firstOrNull { it.key == key }
    }
}

/** What can be reported, and the document a report is stored under (FR-113). */
object ReportRules {
    /** `Report.note`: at most 300 characters (data-model.md). */
    const val NOTE_MAX = 300

    private val ID = "[A-Za-z0-9_-]+"
    private val TARGETS = listOf(
        Regex("^exercises/$ID$"),
        Regex("^programs/$ID$"),
        Regex("^(exercises|programs)/$ID/comments/$ID$"),
        Regex("^groups/$ID/posts/$ID$"),
        Regex("^groups/$ID/posts/$ID/replies/$ID$"),
        // A group member (FR-113, T164): reported to the administrators, never hidden automatically.
        Regex("^groups/$ID/members/$ID$")
    )

    fun isReportable(targetPath: String): Boolean = targetPath.length <= 300 && TARGETS.any { it.matches(targetPath) }

    /** One report per person per item: the same id means the same report (firestore.rules checks it). */
    fun reportId(reporterUid: String, targetPath: String): String = "${reporterUid}_${targetPath.replace('/', '~')}"

    /** A note trimmed and cut to [NOTE_MAX]; null when there is nothing to send. */
    fun cleanNote(raw: String): String? = raw.trim().take(NOTE_MAX).takeIf { it.isNotEmpty() }

    fun postPath(groupId: String, postId: String) = "groups/$groupId/posts/$postId"
    fun replyPath(groupId: String, postId: String, replyId: String) = "groups/$groupId/posts/$postId/replies/$replyId"
    fun commentPath(collection: String, itemId: String, commentId: String) = "$collection/$itemId/comments/$commentId"
    fun memberPath(groupId: String, memberUid: String) = "groups/$groupId/members/$memberUid"
}

/** Wording about what to keep out of posts (FR-116, SC-017). Shown before anything is posted. */
object PostSafety {
    const val WARNING =
        "Don't share personal or health details, such as your condition, pain scores, notes or test results. " +
            "Anyone in this group can read what you post."

    const val SHORT = "Don't post personal or health details."

    /** Shown when a post or comment is held back for review (word filter) instead of appearing. */
    const val HELD = "Your post is waiting for a review before others can see it."
}

/** The only name other people see on posts, replies and comments (FR-110): the username, never the real name. */
fun communityName(username: String?): String = username?.trim().takeUnless { it.isNullOrBlank() } ?: "member"
