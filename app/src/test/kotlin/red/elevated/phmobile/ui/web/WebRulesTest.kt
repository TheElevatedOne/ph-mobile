package red.elevated.phmobile.ui.web

import okhttp3.Cookie
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import red.elevated.phmobile.extractor.filter.FilterEngine
import red.elevated.phmobile.extractor.filter.FilterEngine.Type
import red.elevated.phmobile.extractor.http.InMemoryCookieJar
import red.elevated.phmobile.login.SignInProvider

class WebRulesTest {
    private val lists = FilterEngine.fromLists("||x.com/i/api/jot^\n||pornhub.com/_i^")
    private fun guard(service: WebService? = null, path: String = "/") = WebGuard({ lists }, service, path)

    @Test fun onlyTheSiteOpensAsAPage() {
        val g = guard()
        assertTrue(g.allowsPage("https://www.pornhub.com/settings/password"))
        assertTrue(g.allowsPage("https://cz.pornhub.com/login"))
        assertFalse("ad page of the site", g.allowsPage("https://www.pornhub.com/interstitial?x=1"))
        assertFalse(g.allowsPage("https://www.google.com/search?q=1"))
        assertFalse(g.allowsPage("https://accounts.google.com/o/oauth2/auth"))
        assertFalse(g.allowsPage("https://ads.trafficjunky.net/ads"))
        assertFalse("not encrypted", g.allowsPage("http://www.pornhub.com/login"))
        assertFalse(g.allowsPage("intent://scan/#Intent;scheme=zxing;end"))
        assertFalse(g.allowsPage("https://pornhub.com.example.org/"))
        assertFalse(g.allowsPage("https://notpornhub.com/"))
        assertFalse("another site under the same name", g.allowsPage("https://help.pornhub.com/hc/en-us"))
    }

    @Test fun aServiceOnlyOpensItsOwnPages() {
        val google = guard(SignInProvider.GOOGLE)
        listOf("https://accounts.google.com/o/oauth2/v2/auth?x=1", "https://accounts.google.sk/accounts/SetSID", "https://accounts.google.co.uk/x", "https://accounts.youtube.com/accounts/SetSID")
            .forEach { assertTrue(it, google.allowsPage(it)) }
        listOf("https://www.google.com/", "https://accounts.google.com.evil.org/", "https://accounts.google.evil.org/", "https://discord.com/login", "https://x.com/")
            .forEach { assertFalse(it, google.allowsPage(it)) }
        assertTrue(guard(SignInProvider.X).allowsPage("https://api.twitter.com/oauth/authorize?oauth_token=1"))
        assertFalse(guard(SignInProvider.X).allowsPage("https://netflix.com/"))
        assertTrue(guard(SignInProvider.DISCORD).allowsPage("https://discord.com/oauth2/authorize"))
        assertFalse(guard(SignInProvider.DISCORD).allowsPage("https://hcaptcha.com/"))
    }

    @Test fun theWindowOnlyShowsTheWayBack() {
        val window = guard(SignInProvider.DISCORD, path = "/sso/")
        assertTrue(window.allowsPage("https://www.pornhub.com/sso/discord-callback?code=1"))
        assertFalse(window.allowsPage("https://www.pornhub.com/view_video.php?viewkey=1"))
    }

    @Test fun partsComeFromTheSiteTheCaptchaAndTheService() {
        val g = guard()
        assertTrue(g.allowsPart("https://ei.phncdn.com/www-static/js/x.js", Type.SCRIPT))
        assertTrue(g.allowsPart("https://www.google.com/recaptcha/enterprise.js", Type.SCRIPT))
        assertFalse(g.allowsPart("https://accounts.google.com/gsi/client", Type.SCRIPT))
        assertFalse(g.allowsPart("https://abs.twimg.com/x.js", Type.SCRIPT))
        assertTrue(guard(SignInProvider.GOOGLE).allowsPart("https://accounts.google.com/gsi/client", Type.SCRIPT))
        val x = guard(SignInProvider.X)
        assertTrue(x.allowsPart("https://abs.twimg.com/x.js", Type.SCRIPT))
        assertFalse("the filter lists still count", x.allowsPart("https://x.com/i/api/jot?d=1", Type.XHR))
        assertFalse(x.allowsPart("https://ads.trafficjunky.net/ads", Type.SCRIPT))
        assertTrue(g.allowsPart("data:image/png;base64,AAAA", Type.IMAGE))
    }

    @Test fun onlyTheSitesOwnPagesOpenInsideTheApp() {
        assertEquals("https://www.pornhub.com/contest_hub/viewers_choice/a-b?x=1", siteAddress("/contest_hub/viewers_choice/a-b?x=1"))
        assertEquals("https://de.pornhub.com/contest_hub", siteAddress("/contest_hub", "https://de.pornhub.com"))
        assertEquals("https://de.pornhub.com/contest_hub", siteAddress("http://de.pornhub.com/contest_hub"))
        for (other in listOf("https://example.org/contest_hub", "//example.org/x", "https://www.pornhub.com@example.org/", "https://help.pornhub.com/", "javascript:alert(1)", "intent://x", "http://"))
            assertEquals(other, null, siteAddress(other))
    }

    @Test fun logAddressHasNoQuery() {
        assertEquals("www.pornhub.com/sso/x", logAddress("https://www.pornhub.com/sso/x?token=secret#a"))
        assertEquals("intent", logAddress("intent://a?token=secret"))
    }

    @Test fun cookiesAreReadFromText() {
        assertEquals(mapOf("il" to "a=b", "x" to "", "y" to "1"), CookieText.parse("il=a=b; x=; platform=mobile; y=1;; =z; cookieConsent=10"))
        assertEquals(emptyMap<String, String>(), CookieText.parse(null))
    }

    @Test fun changedCookiesGoBackAndKeepTheirLifetime() {
        val now = 1_000_000_000_000L
        fun known(name: String, value: String, days: Int) = Cookie.Builder().name(name).value(value).domain("pornhub.com").path("/").expiresAt(now + days * 86_400_000L).secure().httpOnly().build()
        val jar = InMemoryCookieJar { now }
        jar.replaceAll(listOf(known("il", "old", 90), known("bs", "same", 10), known("cleared", "x", 10)))
        val changes = CookieText.changes(before = mapOf("il" to "old", "bs" to "same", "cleared" to "x"), after = mapOf("il" to "new", "bs" to "same", "fresh" to "1"))
        assertEquals("what the page cleared away is no change", CookieChanges(mapOf("il" to "new", "fresh" to "1"), emptySet()), changes)
        jar.saveFromResponse(WebCookies.storeUrl, CookieText.forStore(changes, jar.all(), now))
        val after = jar.all().associateBy { it.name }
        assertEquals(setOf("il", "bs", "cleared", "fresh"), after.keys)
        assertEquals("new", after.getValue("il").value)
        assertEquals("the lifetime stays", now + 90 * 86_400_000L, after.getValue("il").expiresAt)
        assertTrue(after.getValue("il").httpOnly)
        assertTrue(jar.hasLoginCookie())
        assertTrue(CookieText.changes(mapOf("a" to "1"), mapOf("a" to "1")).isEmpty)
    }

    @Test fun signingOutOnThePageEndsTheSession() {
        val now = System.currentTimeMillis()
        val jar = InMemoryCookieJar()
        jar.replaceAll(listOf(CookieText.cookie("il", "1", now)))
        jar.saveFromResponse(WebCookies.storeUrl, CookieText.forStore(CookieText.changes(mapOf("il" to "1"), emptyMap()), jar.all(), now))
        assertFalse(jar.hasLoginCookie())
    }

    @Test
    fun onePageAtATimeHasTheCookies() {
        val turns = Turns()
        val told = mutableListOf<String>()
        assertFalse("nobody has begun", turns.end(0))
        val first = turns.next { told += "first" }
        // The next page opens while the first one still slides out of sight.
        val second = turns.next { told += "second" }
        assertEquals(listOf("first"), told)
        assertFalse("the second one keeps its cookies", turns.end(first))
        assertTrue(turns.end(second))
        turns.next {}
        assertEquals("whoever has ended is not told", listOf("first"), told)
    }
}
