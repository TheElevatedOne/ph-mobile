package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.parser.ActionResponseParser
import red.elevated.phmobile.extractor.parser.AutocompleteParser
import red.elevated.phmobile.extractor.parser.CategoriesParser
import red.elevated.phmobile.extractor.parser.ChannelParser
import red.elevated.phmobile.extractor.parser.CurrentUserParser
import red.elevated.phmobile.extractor.parser.PageGuard
import red.elevated.phmobile.extractor.parser.PerformersParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtherParsersTest {
    @Test
    fun categories() {
        val cats = CategoriesParser.parse(Fixtures.doc("categories.html"))
        assertTrue(cats.size > 50)
        val p = cats.first { it.id == 30 }
        assertEquals("Pornstar", p.name)
        assertEquals("/categories/pornstar", p.path)
        assertEquals(197_335L, p.videoCount)
    }

    @Test
    fun performers() {
        val p = PerformersParser.parse(Fixtures.doc("pornstars.html"), 1)
        assertTrue(p.items.size > 20)
        val first = p.items.first()
        assertEquals("Sweetie Fox", first.name)
        assertEquals("/model/sweetie-fox", first.path)
        assertEquals(1, first.rank)
        assertTrue(first.verified)
        assertEquals(2, p.nextPage)
    }

    @Test
    fun channel() {
        val c = ChannelParser.parse(Fixtures.doc("channel_videos.html"), "/channels/futanari/videos", 1)
        assertEquals("Futanari", c.name)
        assertEquals("/channels/futanari", c.path)
        assertNotNull(c.id)
        assertFalse(c.subscribed)
        assertEquals(36, c.videos?.items?.size)
        assertTrue(c.avatarUrl!!.contains("avatar111775"))
        assertTrue(c.coverUrl!!.contains("cover322875"))
        assertNotNull(c.subscriberCount)
        assertNotNull(c.videoViews)
    }

    @Test
    fun performerHeader() {
        val c = ChannelParser.parse(Fixtures.doc("pornstar_videos.html"), "/pornstar/x/videos", 1)
        assertEquals("/pornstar/x", c.path)
        assertTrue(c.name.isNotBlank())
        assertNotNull(c.avatarUrl)
        assertNotNull(c.coverUrl)
        assertEquals(1_334_022L, c.subscriberCount)
        assertTrue((c.videos?.items?.size ?: 0) > 0)
        println("performer: ${c.name} sub=${c.subscription != null}")
    }

    @Test
    fun currentUser() {
        val u = CurrentUserParser.parse(Fixtures.doc("home.html"))!!
        assertEquals("testuser", u.username)
        assertEquals("/users/testuser", u.profilePath)
    }

    @Test
    fun autocomplete() {
        val s = AutocompleteParser.parse(Fixtures.text("search_autocomplete.json"))
        assertEquals("Anal Squirt", s.queries.first())
        assertTrue(s.models.isNotEmpty())
    }

    @Test
    fun actions() {
        // The answer to toggle=1: "remove" is the next action, so the video was added.
        assertEquals(ActionResponseParser.FavouriteResult.ADDED, ActionResponseParser.favourite(Fixtures.text("favourite_toggle_remove.json")))
        assertEquals(6, ActionResponseParser.watchLater(Fixtures.text("watchlater_add.json")))
        assertEquals("Subscription added.", ActionResponseParser.subscribe(Fixtures.text("subscribe_add.json")))
        assertEquals("Subscription removed.", ActionResponseParser.subscribe(Fixtures.text("subscribe_remove.json")))
        val e = runCatching { ActionResponseParser.favourite("""{"success":"false","message":"nope"}""") }.exceptionOrNull()
        assertTrue(e is ExtractorException.ActionFailed)
    }

    @Test
    fun pageGuard() {
        assertTrue(PageGuard.isLoggedIn(Fixtures.doc("home.html")))
        val loggedOut = Fixtures.text("home.html").replaceFirst("<body class=\"logged-in\"", "<body class=\"\"")
        val doc = org.jsoup.Jsoup.parse(loggedOut)
        assertTrue(runCatching { PageGuard.checkDocument(doc, true, true) }.exceptionOrNull() is ExtractorException.SessionExpired)
        assertTrue(runCatching { PageGuard.checkDocument(doc, true, false) }.exceptionOrNull() is ExtractorException.NotLoggedIn)
        PageGuard.checkDocument(doc, requireLogin = false, hadLoginCookie = false)

        val maint = Fixtures.text("maintenance_429.html")
        assertTrue(runCatching { PageGuard.checkStatus(429, maint, "u") }.exceptionOrNull() is ExtractorException.RateLimited)
        assertTrue(runCatching { PageGuard.checkStatus(404, "", "u") }.exceptionOrNull() is ExtractorException.NotFound)
    }
}
