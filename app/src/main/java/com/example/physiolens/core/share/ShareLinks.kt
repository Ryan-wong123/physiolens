package com.example.physiolens.core.share

import android.net.Uri
import com.example.physiolens.community.inviteCodeFromText
import com.example.physiolens.exercise.PublishStatus
import com.example.physiolens.exercise.Visibility

/**
 * Single source of truth for PhysioLens share links.
 *
 * Links are served by the project's Firebase Hosting site: /exercise/<id> and
 * /program/<id> go to the exerciseShare Cloud Function (functions/index.js),
 * which puts the title into the link preview, and /join/<code> to the invite
 * page. The pages open the app if it is installed (via the chorevo:// scheme).
 */
object ShareLinks {

    /** Firebase Hosting domain for the chorevo-dea05 project. */
    const val WEB_HOST = "chorevo-dea05.web.app"

    /** Custom scheme used by the landing page to hand off into the app. */
    const val APP_SCHEME = "chorevo"

    /**
     * Link to join a private group; group members show it as a QR code.
     * The Hosting page at /join/<code> hands off to chorevo://join/<code>.
     */
    fun groupInviteLink(code: String): String = "https://$WEB_HOST/join/$code"

    /** Link to one exercise; the Hosting page (exerciseShare function) puts its title into the preview and opens the app (FR-117, T163). */
    fun exerciseLink(exerciseId: String): String = "https://$WEB_HOST/exercise/${Uri.encode(exerciseId)}"

    /** Link to a public program's page, served by the exerciseShare function (FR-117, T163). */
    fun programLink(programId: String): String = "https://$WEB_HOST/program/${Uri.encode(programId)}"

    /**
     * Only public, published, visible items have a share page; anything else gets the neutral
     * not-found page, so the app offers no share for it.
     */
    fun canShare(visibility: Visibility, status: PublishStatus, hidden: Boolean): Boolean =
        visibility == Visibility.PUBLIC && status == PublishStatus.PUBLISHED && !hidden

    /** The shared text: the item's public title and its link, nothing about the person (FR-115). */
    fun shareText(title: String, link: String): String = "$title on PhysioLens: $link"

    /** The invite code in a group invite link (https or chorevo://join/), or null. */
    fun parseInviteCode(uri: Uri): String? = inviteCodeFromText(uri.toString())
}
