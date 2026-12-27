package red.elevated.phmobile.login

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import red.elevated.phmobile.login.SignInFlow.Step
import java.util.Base64

class SignInFlowTest {
    private val login = "https://www.pornhub.com/login"
    private val google = "https://accounts.google.com/o/oauth2/v2/auth?client_id=x&redirect_uri=storagerelay"

    /** A flow whose button has just been pressed, one second in. */
    private fun pressed(provider: SignInProvider) = SignInFlow(provider, 0).apply {
        page(login, inWindow = false, 100)
        siteLoaded()
        assertTrue(wantsPress)
        pressed(1000)
        assertFalse(wantsPress)
    }

    @Test fun googleOpensAWindowAndComesBack() {
        val f = pressed(SignInProvider.GOOGLE)
        f.windowOpened()
        assertEquals("an empty window is not a page yet", Step.Opening, f.step)
        f.page(google, inWindow = true, 1500)
        assertEquals(Step.AtProvider("accounts.google.com"), f.step)
        f.tick(500_000) // typing takes as long as it takes
        f.page("https://accounts.google.sk/accounts/SetSID", inWindow = true, 500_000)
        assertEquals(Step.AtProvider("accounts.google.sk"), f.step)
        f.windowClosed(501_000)
        assertEquals(Step.Waiting, f.step)
        f.tick(505_000)
        assertEquals(Step.Waiting, f.step)
        f.tick(501_000 + SignInFlow.ANSWER_MS + 1)
        assertEquals("closed without a session", Step.Refused(), f.step)
    }

    @Test fun googleSaysNotInApps() {
        val f = pressed(SignInProvider.GOOGLE)
        f.windowOpened()
        f.page(google, inWindow = true, 1500)
        f.page("https://accounts.google.com/v3/signin/rejected?continue=x", inWindow = true, 2000)
        assertEquals(Step.Refused(notInApps = true), f.step)
        // Whatever still happens in that window changes nothing.
        f.windowClosed(2100)
        f.tick(99_999)
        assertEquals(Step.Refused(notInApps = true), f.step)
    }

    @Test fun googlesErrorPageNamesItsReason() {
        fun page(reason: String) = "https://accounts.google.com/signin/oauth/error/v2?authError=" +
            Base64.getUrlEncoder().encodeToString("\n\u0014$reason\u0012 text".toByteArray(Charsets.ISO_8859_1)) + "&flowName=GeneralOAuthFlow"
        assertEquals(SignInProvider.Refusal.NOT_IN_APPS, SignInProvider.GOOGLE.refusal(page("disallowed_useragent")))
        assertEquals(SignInProvider.Refusal.OTHER, SignInProvider.GOOGLE.refusal(page("redirect_uri_mismatch")))
        assertEquals(SignInProvider.Refusal.OTHER, SignInProvider.GOOGLE.refusal("https://accounts.google.com/signin/oauth/error?authError=***"))
        assertNull(SignInProvider.GOOGLE.refusal(google))
        assertNull(SignInProvider.X.refusal("https://x.com/signin/rejected"))
    }

    @Test fun theWordsOnGooglesPageAreEnough() {
        val f = pressed(SignInProvider.GOOGLE)
        f.windowOpened()
        f.page(google, inWindow = true, 1500)
        f.providerRefused(2000)
        assertEquals(Step.Refused(notInApps = true), f.step)
    }

    @Test fun xReplacesThePage() {
        val f = pressed(SignInProvider.X)
        f.page("https://api.twitter.com/oauth/authorize?oauth_token=1", inWindow = false, 1500)
        assertEquals(Step.AtProvider("api.twitter.com"), f.step)
        f.page("https://x.com/i/flow/login", inWindow = false, 2000)
        assertEquals(Step.AtProvider("x.com"), f.step)
        f.page("https://www.pornhub.com/sso/xcallback?oauth_token=1", inWindow = false, 9000)
        assertEquals(Step.Waiting, f.step)
    }

    @Test fun discordComesBackInsideItsWindow() {
        val f = pressed(SignInProvider.DISCORD)
        f.windowOpened()
        f.page("about:blank", inWindow = true, 1100)
        assertEquals(Step.Opening, f.step)
        f.page("https://discord.com/oauth2/authorize?client_id=1", inWindow = true, 1500)
        // The page behind the window does not count while the window is open.
        f.page(login, inWindow = false, 1600)
        assertEquals(Step.AtProvider("discord.com"), f.step)
        f.page("https://www.pornhub.com/sso/discord-callback?code=1", inWindow = true, 4000)
        assertEquals(Step.Waiting, f.step)
        f.windowClosed(4100)
        assertEquals(Step.Waiting, f.step)
    }

    @Test fun nothingOpensAfterThePress() {
        val f = pressed(SignInProvider.DISCORD)
        f.windowOpened()
        f.tick(1000 + SignInFlow.PRESS_MS + 1)
        assertEquals(Step.PressYourself, f.step)
        f.windowClosed(12_000)
        assertEquals(Step.PressYourself, f.step)
        // The user presses it: goes on as usual.
        f.windowOpened()
        f.page("https://discord.com/login", inWindow = true, 20_000)
        assertEquals(Step.AtProvider("discord.com"), f.step)
    }

    @Test fun thePageDoesNotLoad() {
        val f = SignInFlow(SignInProvider.X, 0)
        f.tick(SignInFlow.LOAD_MS + 1)
        assertEquals(Step.NotLoaded, f.step)
        val g = SignInFlow(SignInProvider.X, 0)
        g.failed(10)
        assertEquals(Step.NotLoaded, g.step)
    }

    @Test fun aPageWithoutTheButtonIsShown() {
        val f = SignInFlow(SignInProvider.DISCORD, 0)
        f.siteLoaded()
        f.tick(SignInFlow.LOAD_MS + 1)
        assertEquals(Step.PressYourself, f.step)
    }

    @Test fun theSiteSaysNo() {
        val f = pressed(SignInProvider.GOOGLE)
        f.windowOpened()
        f.page(google, inWindow = true, 1500)
        f.site(PageState(error = "too early"), 1600)
        assertEquals("the site's page doesn't matter now", Step.AtProvider("accounts.google.com"), f.step)
        f.windowClosed(2000)
        f.site(PageState(), 2100)
        assertEquals(Step.Waiting, f.step)
        f.site(PageState(error = "This account is disabled."), 2200)
        assertEquals(Step.Refused(words = "This account is disabled."), f.step)
    }

    @Test fun theSiteAsksForSomethingElse() {
        val f = pressed(SignInProvider.X)
        f.page("https://x.com/i/flow/login", inWindow = false, 1500)
        f.page(login, inWindow = false, 3000)
        f.site(PageState(question = true), 3100)
        assertEquals(Step.Asks(PageState(question = true)), f.step)
        // A wrong code stays on the page; there is no time limit while the user types.
        f.site(PageState(code = true, error = "Wrong code"), 5000)
        assertEquals(Step.Asks(PageState(code = true, error = "Wrong code")), f.step)
        f.site(PageState(error = "Wrong code"), 6000)
        f.tick(900_000)
        assertTrue(f.step is Step.Asks)
    }
}
