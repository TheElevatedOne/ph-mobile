package red.elevated.phmobile.extractor

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cookie
import org.jsoup.Jsoup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import red.elevated.phmobile.extractor.http.HttpConfig
import red.elevated.phmobile.extractor.http.HttpEngine
import red.elevated.phmobile.extractor.http.InMemoryCookieJar
import red.elevated.phmobile.extractor.parser.PlaylistDirectoryParser
import red.elevated.phmobile.extractor.model.PlaylistCard
import red.elevated.phmobile.extractor.model.SubscriptionSort
import red.elevated.phmobile.extractor.model.SubscriptionKind
import red.elevated.phmobile.extractor.model.ChannelSearchSort
import red.elevated.phmobile.extractor.model.FavouritePlaylistSort
import red.elevated.phmobile.extractor.model.FavouriteSort
import red.elevated.phmobile.extractor.model.HomemadeRule
import red.elevated.phmobile.extractor.model.PerformerSearchSort
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.parser.RelatedSearches

/** Looking people and channels up, sorted lists and whose videos count as homemade. The pages here are made up. */
class DirectoryTest {
    private val server = MockWebServer()
    private val jar = InMemoryCookieJar()
    private lateinit var api: PornhubApi

    @Before fun setUp() {
        server.start()
        api = PornhubApi(HttpEngine(jar, HttpConfig(minRequestIntervalMs = 0, baseBackoffMs = 1), sleeper = {}), SiteConfig(baseUrl = server.url("/").toString().trimEnd('/')))
        jar.replaceAll(listOf(Cookie.Builder().name("il").value("x").domain("pornhub.com").path("/").build(), Cookie.Builder().name("il").value("x").hostOnlyDomain(server.hostName).path("/").build()))
    }

    @After fun tearDown() = server.close()

    private fun page(body: String, next: Boolean = false) = server.enqueue(MockResponse.Builder().addHeader("Content-Type", "text/html")
        .body("<html><body class=\"logged-in\">$body${if (next) "<div class=\"pagination3\"><li class=\"page_next\"><a href=\"?page=2\">2</a></li></div>" else ""}</body></html>").build())

    private fun found(slug: String, name: String, rank: Int) = """<li><div class="wrap"><a href="/pornstar/$slug"><span class="rank_number"> $rank </span>
        <img src="https://img.example/$slug.jpg" alt="$name"></a><div><a href="/pornstar/$slug" class="title">$name</a>
        <span class="videosNumber">12 Videos</span><span class="pstarViews">3.4M views </span></div></div></li>"""

    @Test fun pornstarSearch() = runTest {
        page("""<ul id="pornstarsSearchResult"><li class="ad"><div><button>Remove</button></div></li>${found("ada-test", "Ada Test", 0)}${found("bea-test", "Bea Test", 7)}</ul>""")
        val l = api.searchPerformers(" test ", PerformerSearchSort.MOST_VIEWED, 2).items
        assertEquals("/pornstars/search?search=test&o=mv&page=2", server.takeRequest().target)
        assertEquals(listOf("Ada Test", "Bea Test"), l.map { it.name })
        assertEquals(listOf("/pornstar/ada-test", "/pornstar/bea-test"), l.map { it.path })
        assertNull("rank 0 means none", l[0].rank)
        assertEquals(7, l[1].rank)
        assertEquals("12 Videos", l[0].videoCountText)
        assertEquals("3.4M views", l[0].viewsText)
        assertEquals("https://img.example/ada-test.jpg", l[0].imageUrl)
    }

    @Test fun nobodyFoundIsAnEmptyList() = runTest {
        page("<p>nothing</p>"); page("<p>nothing</p>")
        assertTrue(api.searchPerformers("zzz").items.isEmpty())
        assertTrue(api.searchChannels("zzz").items.isEmpty())
    }

    @Test fun channelSearch() = runTest {
        page("""<ul id="searchChannelsSection"><li class="wrap"><div class="rank"><span>Rank<br> 1 </span></div>
            <div class="avatar"><a href="/channels/one" class="usernameLink"><img src="https://img.example/one.jpg"></a></div>
            <ul><li><a href="/channels/one" class="usernameLink">Channel One</a></li><li><span>1,234</span> Subscribers</li></ul></li></ul>""")
        api.segment = Segment.GAY
        val c = api.searchChannels("one", ChannelSearchSort.SUBSCRIBERS).items.single()
        assertEquals("/gay/channels/search?channelSearch=one&o=sub", server.takeRequest().target)
        assertEquals("Channel One", c.name)
        assertEquals("/channels/one", c.path)
        assertEquals("https://img.example/one.jpg", c.imageUrl)
        assertEquals(1, c.rank)
    }

    @Test fun coStars() = runTest {
        page("""<ul id="costarsSection"><li class="performerCard"><a href="/pornstar/cara-test"><img src="https://img.example/c.jpg"></a>
            <span class="performerCardName">Cara Test</span></li></ul>""")
        assertEquals(listOf("Cara Test"), api.coStars("/pornstar/ada-test/videos").items.map { it.name })
        assertEquals("/pornstar/ada-test/costars", server.takeRequest().target)
        server.enqueue(MockResponse.Builder().code(404).build())
        assertTrue("somebody without any", api.coStars("/pornstar/bea-test").items.isEmpty())
    }

    private fun clip(key: String) = """<li class="verticalVideoBox"><a href="/view_clip.php?viewkey=$key"><img src="https://img.example/$key.jpg" alt="Clip $key"></a></li>"""

    @Test fun clipsByOthersAreNotThePornstarsOwn() = runTest {
        val others = """<div class="videoSection"><h2>Clips by members</h2><ul>${clip("c1")}</ul><a href="/pornstar/ada-test/clips/by-community">All</a></div>"""
        page("""<div class="videoSection"><h2>Uploaded</h2><ul>${clip("c0")}</ul></div>$others""")
        assertEquals(listOf("c0"), api.profileClips("/pornstar/ada-test").items.map { it.viewKey })
        assertEquals("/pornstar/ada-test/clips", server.takeRequest().target)
        page("""<div class="videoSection"><ul>${clip("c1")}${clip("c2")}</ul></div>""")
        assertEquals(listOf("c1", "c2"), api.communityClips("/pornstar/ada-test", 2).items.map { it.viewKey })
        assertEquals("/pornstar/ada-test/clips/by-community?page=2", server.takeRequest().target)
    }

    @Test fun playlistsUnderAVideo() {
        val card = """<li id="playlist_44"><span class="playlist-videos"><span class="number"><span>1,161</span> videos</span></span>
            <img src="data:image/png;base64,x" alt="Best ones" data-mediumthumb="https://img.example/44.jpg">
            <div class="playlistUploaderBlock"><a class="usernameLink" href="/users/ada">ada</a>
            <div class="playlistDetailBlock"><span class="views"><i></i><var>70.4K</var></span><span class="favorited"><i></i> 604 </span></div></div>
            <div class="playlistTitleBlock"><a href="/playlist/44">Best ones</a></div></li>"""
        val menu = """<ul class="playListHeaderSection"><li id="playlist_9"><div class="playlistTitleBlock"><a href="/playlist/9">From the menu</a></div></li></ul>"""
        val doc = org.jsoup.Jsoup.parse("""$menu<div class="under-player-playlists" id="under-player-playlists"><ul>$card</ul></div>""")
        assertEquals(listOf(PlaylistCard(44, "Best ones", "https://img.example/44.jpg", 1161, 70_400, 604, owner = "ada")), PlaylistDirectoryParser.underVideo(doc))
    }

    @Test fun subscriptionsCanBeSorted() = runTest {
        page("""<ul id="moreData"><li><a href="/pornstar/ada-test">Ada Test</a></li></ul>""")
        assertEquals(listOf("Ada Test"), api.userSubscriptions("/users/me", SubscriptionKind.PORNSTARS, SubscriptionSort.NAME).map { it.name })
        assertEquals("/users/me/pornstar_subscriptions?orderby=alphabetical", server.takeRequest().target)
        page("""<ul id="moreData"></ul>""")
        assertTrue(api.userSubscriptions("/users/me", SubscriptionKind.USERS).isEmpty())
        assertEquals("/users/me/subscriptions", server.takeRequest().target)
        assertTrue(SubscriptionKind.entries.all { SubscriptionSort.of(it).isNotEmpty() })
    }

    @Test fun ownAchievementsAreOnAnotherPage() = runTest {
        fun one(title: String) = """<ul class="achievementsUl"><li><div class="achievementTitle"><span>$title</span></div></li></ul>"""
        page("""<nav class="achieveNavi"><a href="/users/me/achievements">All</a><a href="/users/me/myachievements">Mine</a></nav>${one("Everything there is")}""")
        page(one("What I have"))
        assertEquals(listOf("What I have"), api.profileAchievements("/users/me").map { it.title })
        assertEquals(listOf("/users/me/achievements", "/users/me/myachievements"), List(2) { server.takeRequest().target })
        page(one("Theirs"))
        assertEquals(listOf("Theirs"), api.profileAchievements("/users/somebody").map { it.title })
        assertEquals("/users/somebody/achievements", server.takeRequest().target)
        assertEquals(3, server.requestCount)
    }

    @Test fun relatedSearches() {
        val doc = Jsoup.parse("""<div><a href="/video/search?o=mr" class="other">Newest</a>
            <a class="gtm-event-related-searches" href="/video/search?search=red+boat">red boat</a>
            <a class="gtm-event-related-searches" href="/video/search?search=old+boat"> old boat </a>
            <a class="gtm-event-related-searches" href="/video/search?search=Red+Boat">Red Boat</a></div>""")
        assertEquals(listOf("red boat", "old boat"), RelatedSearches.parse(doc))
    }

    @Test fun ownListsCanBeSorted() = runTest {
        repeat(4) { page("<p>empty</p>") }
        api.favorites("me")
        api.favorites("me", 2, FavouriteSort.LONGEST)
        api.favouritePlaylists("me")
        api.favouritePlaylists("me", 1, FavouritePlaylistSort.NAME)
        assertEquals(listOf("/users/me/videos/favorites", "/users/me/videos/favorites?o=lg&page=2", "/users/me/playlists/favorites", "/users/me/playlists/favorites?o=playlistsByTitleAsc"),
            List(4) { server.takeRequest().target })
    }

    @Test fun whoCountsAsHomemade() {
        fun by(type: UploaderType, verified: Boolean) = UploaderRef("x", "/x", type, verified)
        val studio = by(UploaderType.CHANNEL, false); val pornstar = by(UploaderType.PORNSTAR, true)
        val amateur = by(UploaderType.MODEL, true); val normal = by(UploaderType.MODEL, false)
        fun allowed(rule: HomemadeRule) = listOf(studio, pornstar, amateur, normal, null).map { rule.allows(it) }
        assertEquals(listOf(false, false, true, true, true), allowed(HomemadeRule.NO_PROFESSIONALS))
        assertEquals(listOf(false, false, true, false, false), allowed(HomemadeRule.VERIFIED_ONLY))
        assertEquals(listOf(true, true, true, true, true), allowed(HomemadeRule.AS_LISTED))
        // The marks beside a name: a badge for the amateur, a TV for the first two, nothing for the rest.
        assertTrue(amateur.isVerifiedAmateur)
        assertFalse(pornstar.isVerifiedAmateur)
        assertEquals(listOf(true, true, false, false), listOf(studio, pornstar, amateur, normal).map { it.type.isProfessional })
    }
}
