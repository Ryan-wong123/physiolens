package com.example.physiolens.core.share

import android.net.Uri
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.net.URLEncoder

class ShareLinksTest {

    @Before
    fun setup() {
        // android.net.Uri is a stub on the JVM; mimic Uri.encode (percent-encoding, spaces as %20).
        mockkStatic(Uri::class)
        every { Uri.encode(any()) } answers {
            URLEncoder.encode(firstArg<String>(), "UTF-8").replace("+", "%20")
        }
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    private fun fakeUri(scheme: String?, host: String?, vararg segments: String, text: String = ""): Uri {
        val uri = mockk<Uri>()
        every { uri.scheme } returns scheme
        every { uri.host } returns host
        every { uri.pathSegments } returns segments.toList()
        every { uri.toString() } returns text
        return uri
    }

    // ── constants ─────────────────────────────────────────────────────────────

    @Test
    fun constants_matchHostingSiteAndScheme() {
        assertEquals("chorevo-dea05.web.app", ShareLinks.WEB_HOST)
        assertEquals("chorevo", ShareLinks.APP_SCHEME)
    }

    // ── building links ────────────────────────────────────────────────────────

    @Test
    fun groupInviteLink_buildsJoinLinkWithCode() {
        assertEquals("https://chorevo-dea05.web.app/join/ABCD2345", ShareLinks.groupInviteLink("ABCD2345"))
    }

    // ── parseInviteCode ───────────────────────────────────────────────────────

    @Test
    fun parseInviteCode_httpsInviteLink_returnsNormalizedCode() {
        val uri = fakeUri("https", "chorevo-dea05.web.app", "join", "abcd2345",
            text = "https://chorevo-dea05.web.app/join/abcd2345")

        assertEquals("ABCD2345", ShareLinks.parseInviteCode(uri))
    }

    @Test
    fun parseInviteCode_customSchemeLink_returnsCode() {
        val uri = fakeUri("chorevo", "join", "abcd2345", text = "chorevo://join/abcd2345")

        assertEquals("ABCD2345", ShareLinks.parseInviteCode(uri))
    }

    @Test
    fun parseInviteCode_linkBuiltByGroupInviteLink_roundTrips() {
        val link = ShareLinks.groupInviteLink("ABCD2345")
        val uri = fakeUri("https", ShareLinks.WEB_HOST, "join", "ABCD2345", text = link)

        assertEquals("ABCD2345", ShareLinks.parseInviteCode(uri))
    }

    @Test
    fun parseInviteCode_danceLink_isNotAnInvite() {
        val uri = fakeUri("https", "chorevo-dea05.web.app", "dance", "abc",
            text = "https://chorevo-dea05.web.app/dance/abc")

        assertNull(ShareLinks.parseInviteCode(uri))
    }

    @Test
    fun parseInviteCode_wrongLengthCode_isRejected() {
        val uri = fakeUri("https", "chorevo-dea05.web.app", "join", "ABC",
            text = "https://chorevo-dea05.web.app/join/ABC")

        assertNull(ShareLinks.parseInviteCode(uri))
    }
}
