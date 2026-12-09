package com.example.physiolens.core.share

import android.net.Uri
import com.example.physiolens.community.inviteCodeFromText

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

    /** Link to one exercise; the Hosting page puts its title into the preview and opens the app. */
    fun exerciseLink(exerciseId: String): String = "https://$WEB_HOST/exercise/$exerciseId"

    /** The invite code in a group invite link (https or chorevo://join/), or null. */
    fun parseInviteCode(uri: Uri): String? = inviteCodeFromText(uri.toString())
}
