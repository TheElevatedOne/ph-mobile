package red.elevated.phmobile.extractor

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cookie
import org.jsoup.Jsoup
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import red.elevated.phmobile.extractor.http.HttpConfig
import red.elevated.phmobile.extractor.http.HttpEngine
import red.elevated.phmobile.extractor.http.InMemoryCookieJar
import red.elevated.phmobile.extractor.model.HomeTag
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.extractor.parser.HomeTagsParser

/** The strip of tags above the videos of the front page. */
class HomeTagsTest {
    private val server = MockWebServer()
    private val jar = InMemoryCookieJar()
    private lateinit var api: PornhubApi

    @Before fun setUp() {
        server.start()
        jar.replaceAll(listOf("pornhub.com" to false, server.hostName to true).map { (host, only) ->
            Cookie.Builder().name("il").value("x").path("/").apply { if (only) hostOnlyDomain(host) else domain(host) }.build()
        })
        api = PornhubApi(HttpEngine(jar, HttpConfig(minRequestIntervalMs = 0, baseBackoffMs = 1), sleeper = {}), SiteConfig(baseUrl = server.url("/").toString().trimEnd('/')))
    }

    @After fun tearDown() = server.close()

    private fun html(body: String) = server.enqueue(MockResponse.Builder().code(200).body(body).addHeader("Content-Type", "text/html").build())

    private val expected = listOf(
        HomeTag("sunset", SiteLink.Search("sunset")), HomeTag("city lights", SiteLink.Search("city lights")),
        HomeTag("jane doe", SiteLink.Uploader("/pornstar/jane-doe", "Jane Doe")), HomeTag("some studio", SiteLink.Uploader("/channels/some-studio", "Some Studio")),
    )

    /** Without the button for Shorts, what leads off the site, and what is there twice. */
    @Test fun tagsOfTheStrip() = assertEquals(expected, HomeTagsParser.parse(Fixtures.doc("home_tags.html")))

    /** The desktop layout has the same list in another box; the gay and sapphic ones search in their part. */
    @Test fun otherLayoutAndOtherPart() {
        val doc = Jsoup.parse("""<div class="trendingPillsContainer"><div class="scrollableWrapper"><ul class="trendingNowWrapper">
            <li class="trendingNow"><a href="/gay/shorties">shorties</a></li><li class="trendingNow"><a href="/gay/video/search?search=red+boat">red boat</a></li></ul></div></div>""", "https://www.pornhub.com/gayporn")
        assertEquals(listOf(HomeTag("red boat", SiteLink.Search("red boat", Segment.GAY))), HomeTagsParser.parse(doc))
    }

    @Test fun aPageWithoutTheStripHasNoTags() = assertTrue(HomeTagsParser.parse(Jsoup.parse("<ul class=\"videos\"></ul>")).isEmpty())

    @Test fun theChosenPartIsAsked() = runTest {
        html(Fixtures.text("home_tags.html"))
        assertEquals(expected, api.homeTags())
        assertEquals("/", server.takeRequest().target)
        api.segment = Segment.TRANS
        html("<html><body class=\"logged-in\"><ul class=\"videos\"></ul></body></html>")
        assertTrue(api.homeTags().isEmpty())
        assertEquals("/transgender", server.takeRequest().target)
    }
}
