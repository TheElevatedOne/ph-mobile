package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.parser.LoginFormParser
import red.elevated.phmobile.extractor.parser.LoginResponseParser
import red.elevated.phmobile.extractor.parser.LoginResult
import red.elevated.phmobile.extractor.parser.PlaylistEditParser
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoginParsersTest {
    @Test
    fun formFromCapturedHomepage() {
        val f = LoginFormParser.parse(Fixtures.doc("login_home.html"))
        assertNotNull(f)
        assertEquals("REDACTED_TOKEN", f!!.token)
        assertEquals("pc_login_modal_:index", f.from)
        assertTrue(f.redirect.isNotEmpty())
    }

    @Test
    fun noFormWithoutToken() {
        val doc = Jsoup.parse("""<form class="js-loginForm"><input name="email"></form>""")
        assertNull(LoginFormParser.parse(doc))
    }

    @Test
    fun capturedSuccess() {
        assertEquals(LoginResult.Success("testuser"), LoginResponseParser.parse(Fixtures.text("login_response.json")))
    }

    @Test
    fun capturedWrongPassword() {
        // Captured 2026-12-16 (7-wrong-password HAR); 2FA isn't offered for the account, so no such response exists.
        val body = """{"success":"0","message":"Invalid credentials.","redirect":"","remember_me":false,"oauth_authorize":false,"premium_redirect_cookie":"0","showExpiredModal":false}"""
        assertEquals(LoginResult.Rejected("Invalid credentials."), LoginResponseParser.parse(body))
    }

    @Test
    fun successAsBoolean() {
        assertEquals(LoginResult.Success("a"), LoginResponseParser.parse("""{"success":true,"username":"a"}"""))
    }

    @Test
    fun captchaAndTwoFactorNeedBrowser() {
        assertTrue(LoginResponseParser.parse("""{"success":"0","captcha":"1"}""") is LoginResult.NeedsBrowser)
        assertTrue(LoginResponseParser.parse("""{"success":"0","twoStepVerification":"1"}""") is LoginResult.NeedsBrowser)
    }

    @Test
    fun rejectionMessageHasTagsStripped() {
        assertEquals(LoginResult.Rejected("Wrong password"), LoginResponseParser.parse("""{"success":"0","message":"<b>Wrong password</b>"}"""))
        assertEquals(LoginResult.Rejected("Sign-in failed."), LoginResponseParser.parse("""{"success":"0"}"""))
    }

    @Test
    fun playlistEditInfo() {
        val html = Fixtures.text("playlist_owner.html")
        val info = PlaylistEditParser.parse(Jsoup.parse(html), html)!!
        assertEquals(830384942L, info.id)
        assertEquals("teen|trans", info.tags)
        assertEquals("private", info.status)
        assertTrue(info.updateUrl.startsWith("/api/v2/playlist/830384942/update"))
        assertEquals("/api/v2/playlist/", info.actionBaseUrl)
        assertNotNull(info.deleteUrl)
    }
}
