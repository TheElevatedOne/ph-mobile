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
import red.elevated.phmobile.extractor.model.AlbumSort
import red.elevated.phmobile.extractor.model.BrowseFilters
import red.elevated.phmobile.extractor.model.ChannelListSort
import red.elevated.phmobile.extractor.model.GifSort
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.PerformerFilters
import red.elevated.phmobile.extractor.model.PerformerGender
import red.elevated.phmobile.extractor.model.PerformerSort
import red.elevated.phmobile.extractor.model.PerformerType
import red.elevated.phmobile.extractor.model.Production
import red.elevated.phmobile.extractor.model.SearchFilters
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.extractor.model.Short
import red.elevated.phmobile.extractor.model.SiteSection
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.extractor.model.isClipKey
import red.elevated.phmobile.extractor.model.pagePath
import red.elevated.phmobile.extractor.parser.ChannelParser
import red.elevated.phmobile.extractor.parser.ChannelsDirectoryParser
import red.elevated.phmobile.extractor.parser.ClipListParser
import red.elevated.phmobile.extractor.parser.GifListParser
import red.elevated.phmobile.extractor.parser.GifPageParser
import red.elevated.phmobile.extractor.parser.MobileVideoListParser
import red.elevated.phmobile.extractor.parser.ShortsParser
import red.elevated.phmobile.extractor.parser.VideoPageParser

/**
 * Layouts and calls found on the live site on 2026-12-23. The markup is the site's, cut down to what the parsers read,
 * with invented names and ids.
 */
class December2026Test {
    private val server = MockWebServer()
    private val jar = InMemoryCookieJar()
    private lateinit var api: PornhubApi

    @Before fun setUp() {
        server.start()
        api = PornhubApi(HttpEngine(jar, HttpConfig(minRequestIntervalMs = 0, baseBackoffMs = 1, maxRetries = 0), sleeper = {}),
            SiteConfig(baseUrl = server.url("/").toString().trimEnd('/')))
        jar.replaceAll(listOf(Cookie.Builder().name("il").value("x").domain("pornhub.com").path("/").build(),
            Cookie.Builder().name("il").value("x").hostOnlyDomain(server.hostName).path("/").build()))
    }

    @After fun tearDown() = server.close()

    private fun doc(html: String, url: String = "https://www.pornhub.com/") = Jsoup.parse(html, url)
    private fun reply(body: String, code: Int = 200, type: String = "text/html") =
        server.enqueue(MockResponse.Builder().code(code).body(body).addHeader("Content-Type", type).build())
    private fun page(body: String, head: String = "") = "<html><head>$head</head><body class=\"logged-in\" data-token=\"T1\">$body</body></html>"

    // ---- lists ----

    private fun card(key: String, badge: String, duration: String) = """
        <li data-video-vkey="$key" data-video-id="11">
          <a class="imageLink" href="/view_video.php?viewkey=$key"><img class="videoThumb" src="https://ei.example/$key.jpg">
            <div class="duration">$duration</div></a>
          <div class="underThumb"><div class="leftAlignInfo"><div class="videoUploaderBlock"><a class="uploaderLink" href="/model/someone">Someone</a></div>$badge</div>
            <div class="rightAlignInfo"><div class="videoViews"><i class="ph-icon-view-on"></i>1.2K</div></div>
            <div class="title"><a href="/view_video.php?viewkey=$key">Title $key</a></div></div>
        </li>"""

    @Test fun mobileCardsWithTheNewClassNames() {
        val html = page("""<ul class="videoList">${card("aa11", "<span class='badgeIcon ph-icon-badge-verified'></span>", "<span class='lang'>EN</span><span class='time'>12:34</span>")}
            ${card("bb22", "", "0:45")}</ul><div class="greyButton page_next"><a href="/subscriptions?page=2" class="orangeButton">Next</a></div>""")
        val p = MobileVideoListParser.parse(doc(html), "subscriptions", 1)
        assertEquals(listOf(754, 45), p.items.map { it.durationSeconds })
        assertEquals(listOf(1200L, 1200L), p.items.map { it.views })
        assertEquals(listOf(true, false), p.items.map { it.uploader!!.verified })
        assertEquals(2, p.nextPage)
    }

    @Test fun profileWithoutGifsIsEmptyNotAnError() {
        val p = GifListParser.parse(doc(page("""<div class="emptyBoxWrapper"><span class="emptyIcon gifs"></span><p class="empty">There are no GIFs...</p></div>""")), "profile gifs", 1)
        assertTrue(p.items.isEmpty())
    }

    @Test fun gifPageListsTheStripUnderTheGif() {
        fun tile(id: Int) = """<a class="gifItem" href="/gif/$id"><img src="https://ei.example/${id}a.jpg" alt="gif $id"><div class="gifPreviewWrapper" data-mp4="https://ei.example/$id.mp4"></div></a>"""
        val html = page("""<input id="currentId" value="5"><div class="js-mainGif" data-mp4="https://ei.example/5.mp4" data-gif-title="Five"></div><div id="relatedBlock"></div>
            <div id="thumbSliderWrapper"><div class="imageNav">${tile(3)}${tile(4)}</div><div class="imageNav">${tile(6)}${tile(5)}</div></div>""")
        assertEquals(listOf(3L, 4L, 6L), GifPageParser.parse(doc(html), html).related.map { it.id })
    }

    @Test fun channelDirectoryTabs() {
        for (id in listOf("filterChannelsSection", "alphabeticChannelSection")) {
            val p = ChannelsDirectoryParser.parse(doc(page("""<ul id="$id"><li class="wrap"><div class="rank"><span>Rank<br/> 7</span></div>
                <div class="avatar"><a href="/channels/one"><img src="https://ei.example/1.jpg"></a></div><ul><li><a href="/channels/one" class="usernameLink">One</a></li></ul></li></ul>
                <div class="pagination3"><ul><li class="page_next"><a href="/channels?o=rk&amp;page=2">Next</a></li></ul></div>""")), 1)
            assertEquals("One" to 7, p.items.single().let { it.name to it.rank })
            assertEquals(2, p.nextPage)
        }
    }

    // ---- profiles and clips ----

    @Test fun profileKnowsItsOwnPagesAndUserId() {
        val html = page("""<h1>Star</h1><a href="/pornstar/star">Home</a><a href="/pornstar/star/clips">Clips</a><a href="https://www.pornhub.com/pornstar/star/videos/upload?o=mv">Uploads</a>
            <a href="/pornstar/other/gifs">Other</a><button data-user-id="77" data-id="8" data-subscribe-url="/api/v1/pornstar/8/subscribe_add_json?token=t" data-unsubscribe-url="/x" data-subscribed="0">Subscribe</button>""")
        val c = ChannelParser.parse(doc(html), "/pornstar/star", 1)
        assertEquals(setOf("/clips", "/videos/upload"), c.sections)
        assertEquals(77L, c.userId)
        // A model page without the marker: the subscribe button's id is the user id.
        val m = ChannelParser.parse(doc(html.replace(" data-user-id=\"77\"", "")), "/model/star", 1)
        assertEquals(8L, m.userId)
    }

    @Test fun clipKeys() {
        assertTrue(isClipKey("p6b00000000022"))
        for (video in listOf("ph5f3b2c1d0e9f8", "6b000000000bb", "1234567890")) assertFalse(video, isClipKey(video))
        assertEquals("/view_clip.php?viewkey=p6b00000000022", pagePath("p6b00000000022"))
        assertEquals("/view_video.php?viewkey=6b000000000bb", pagePath("6b000000000bb"))
    }

    @Test fun clipList() {
        val p = ClipListParser.parse(doc(page("""<ul class="videos verticalClipsListing">
            <li class="verticalVideoBox profileBoxClip"><div class="usernameWrap"><a href="https://www.pornhub.com/users/cutter">Cutter</a></div>
              <a href="https://www.pornhub.com/view_clip.php?viewkey=p6b00000000022"><img src="https://ei.example/c.jpg" alt="Clip 1"><div class="vertical-video-info"><span class="videoViews"><var>2</var></span><span class="bgEffect time">02:52</span></div></a>
              <span class="title"><a href="https://www.pornhub.com/view_clip.php?viewkey=p6b00000000022">Clip 1 of a video</a></span></li>
            <li class="profileBoxClip"><a href="https://www.pornhub.com/view_clip.php?viewkey=p6b00000000011"><img src="https://ei.example/d.jpg" alt="Clip 2"><var class="duration">00:28</var></a></li></ul>""")), 1)
        assertEquals(listOf("p6b00000000022", "p6b00000000011"), p.items.map { it.viewKey })
        assertEquals(listOf(172, 28), p.items.map { it.durationSeconds })
        assertEquals("/users/cutter", p.items[0].uploader!!.path)
    }

    @Test fun clipPagePlaysAndLinksTheFullVideo() {
        val html = page("""<h1 class="title">Clip 1 of a video</h1><script>var flashvars_42 = {"nextVideo":{"type":1}};</script>
            <script>var flashvars_42 = {"video_duration":172,"isVertical":"true","link_url":"https:\/\/www.pornhub.com\/view_video.php?viewkey=65000000000aa","video_title":"The full video",
            "mediaDefinitions":[{"format":"hls","quality":"1080","height":1,"width":0.5625,"videoUrl":"https:\/\/mux.example\/m.m3u8"}]};</script>
            <script>var WIDGET_RATINGS_LIKE_FAV = {"controller":"compilations","itemId":9,"vkey":null,"token":"secret"};</script>""",
            """<link rel="canonical" href="https://www.pornhub.com/view_clip.php?viewkey=p6b00000000022">""")
        val d = VideoPageParser.parse(doc(html), html)
        assertEquals("p6b00000000022", d.viewKey)
        assertTrue(d.isClip)
        assertEquals("Clip 1 of a video", d.title)
        assertEquals(listOf(1080), d.streams.map { it.height })
        assertEquals("/view_video.php?viewkey=65000000000aa", d.fullVideo!!.path)
        assertNull("the video calls don't take clips", d.actionToken)
    }

    // ---- Shorts ----

    @Test fun uploadersShortsAndOneShort() {
        val list = ShortsParser.uploaderList("""{"subscribersNumber":"147K Subscribers","videoCount":"8 Videos","entityType":"Mpp",
            "videoList":[{"title":"One","imageUrl":"https://ei.example/1.jpg","link":"/shorties/aa11","duration":"0:31","vkey":"aa11"}]}""")
        assertEquals("aa11" to 31, list.single().let { it.viewKey to it.durationSeconds })
        val s = ShortsParser.single("""{"videoId":5,"vkey":"aa11","videoTitle":"One","type":"video","entityType":"Cpp","entityId":4101,"userVoteDetail":-1,
            "mediaDefinitions":[{"format":"hls","videoUrl":"https://hls.example/m.m3u8","height":1280,"width":720}]}""")!!
        assertEquals("Cpp" to 4101L, s.uploaderType to s.uploaderId)
    }

    @Test fun subscribingToAChannelFromAShortUsesTheChannelCall() = runTest {
        val short = Short(5, "aa11", "One", null, emptyList(), 1, 0, 0, false, -1, "One", "/channels/one", null, emptyList(), uploaderId = 4101, uploaderType = "Cpp")
        reply(page("""<div id="shorties" data-token="ST"></div>""")); reply("""{"success":"PASS"}""", type = "application/json")
        api.setShortUploaderSubscribed(short, true)
        server.takeRequest()
        assertEquals("/shorties/channelSubscribeAdd?id=4101&token=ST", server.takeRequest().target)
        reply("""{"success":"PASS"}""", type = "application/json")
        api.setShortUploaderSubscribed(short.copy(uploaderType = "Mpp"), false)
        assertEquals("/shorties/userSubscribeRemove?id=4101&token=ST", server.takeRequest().target)
    }

    // ---- account actions ----

    @Test fun playlistFavouriteSendsANumber() = runTest {
        fun favourites(vararg ids: Int) = reply(page(ids.joinToString("") { """<div class="playlistWrapperUpdated"><span class="title"><a href="/playlist/$it">List $it</a></span></div>""" }))
        for (on in listOf(true, false)) {
            if (!on) { reply(Fixtures.text("home.html")); favourites(11, 12) }
            reply(page("<script>var playlistFavouriteRemoveUrl = \"/api/v1/playlist/12/favourite_remove?token=PT\";</script>"))
            reply("""{"success":1}""", type = "application/json")
            assertTrue(api.setPlaylistFavourite(12, on))
            repeat(if (on) 1 else 3) { server.takeRequest() }
            val r = server.takeRequest()
            assertTrue(r.body!!.utf8(), r.body!!.utf8().contains("\"pid\":12,"))
        }
    }

    @Test fun removingAPlaylistThatIsNoFavouriteSendsNothing() = runTest {
        reply(Fixtures.text("home.html"))
        reply(page("""<div class="playlistWrapperUpdated"><span class="title"><a href="/playlist/11">List 11</a></span></div>"""))
        assertTrue(api.setPlaylistFavourite(12, false))
        assertEquals(2, server.requestCount)
        repeat(2) { assertEquals("GET", server.takeRequest().method) }
    }

    private fun maintenance() = reply(Fixtures.text("maintenance_429.html"), 429)
    private fun likedPage(vararg keys: String) = reply(page("""<ul id="likedVideosSection">${keys.joinToString("") {
        """<li class="pcVideoListItem" data-video-vkey="$it"><a class="linkVideoThumb" title="T $it" href="/view_video.php?viewkey=$it"><img src="https://ei.example/$it.jpg"></a></li>""" }}</ul>"""))

    @Test fun aRatingTheSiteTookDespiteItsErrorPageIsDone() = runTest {
        val html = Fixtures.text("video_with_pornstars.html")
        val video = VideoPageParser.parse(doc(html), html)
        maintenance(); likedPage(video.viewKey)
        api.rate(video, true)
        maintenance(); likedPage("somethingelse")
        assertTrue(runCatching { api.rate(video, true) }.exceptionOrNull() is ExtractorException.RateLimited)
        // Nothing on the site shows a dislike, so it isn't sent again and again.
        maintenance()
        api.rate(video, false)
        assertEquals(5, server.requestCount)
    }

    // ---- where the parts of the site keep things ----

    @Test fun segmentsHaveTheirOwnGifsAndPhotos() = runTest {
        val gifs = page("""<ul class="gifs"><li id="gif1"><a href="/gif/1"><img src="https://ei.example/1.jpg" alt="one gif"></a></li></ul>""")
        val albums = page("""<ul class="albumList"><li id="albumphoto1"><a href="/album/1"><img src="https://ei.example/1.jpg"></a><a class="albumInfoTitle" href="/album/1">One</a></li></ul>""")
        suspend fun asked(body: String, call: suspend () -> Unit): String { reply(body); call(); return server.takeRequest().target }
        val expected = mapOf(
            Segment.STRAIGHT to listOf("/gifs?o=tr&t=a&page=2", "/gifs/search?search=dance", "/albums/female-straight?o=tr", "/albums/female-straight-uncategorized?search=beach"),
            Segment.GAY to listOf("/gay/gifs?o=tr&t=a&page=2", "/gay/gifs/search?search=dance", "/albums/gay-male?o=tr", "/albums/gay-male?search=beach"),
            Segment.SAPPHIC to listOf("/lesbian/gifs?o=tr&t=a&page=2", "/lesbian/gifs/search?search=dance", "/albums/female-lesbian?o=tr", "/albums/female-lesbian?search=beach"),
            // Trans GIFs can't be sorted.
            Segment.TRANS to listOf("/transgender/gifs?page=2", "/transgender/gifs/search?search=dance", "/albums/transgender?o=tr", "/albums/transgender?search=beach"),
        )
        for ((segment, paths) in expected) {
            api.segment = segment
            assertTrue(segment.supports(SiteSection.GIFS) && segment.supports(SiteSection.PHOTOS))
            assertEquals(paths, listOf(
                asked(gifs) { api.gifs(GifSort.TOP_RATED, 2) }, asked(gifs) { api.searchGifs("dance") },
                asked(albums) { api.albums(null, AlbumSort.TOP_RATED) }, asked(albums) { api.albums("beach") },
            ))
        }
        // Trans Shorts are a category; the token comes from the Shorts page.
        api.segment = Segment.TRANS
        reply(page("""<div id="shorties" data-token="ST"></div>""")); reply("""{"seed":7,"offset":48,"shortiesWatchPageData":[]}""", type = "application/json")
        assertEquals(48, api.shorts().offset)
        server.takeRequest()
        assertEquals("/shorties/tag/Transgender?orientation=straight&offset=0&type=category&token=ST", server.takeRequest().target)
        // Another part of the site asks for its token again.
        api.segment = Segment.SAPPHIC
        reply(page("""<div id="shorties" data-token="ST"></div>""")); reply("""{"seed":7,"offset":48,"shortiesWatchPageData":[]}""", type = "application/json")
        api.shorts()
        server.takeRequest()
        assertEquals("/shorties/tag/Lesbian?orientation=straight&offset=0&type=category&token=ST", server.takeRequest().target)
        assertFalse(Segment.TRANS.supports(SiteSection.VIDEOS))
    }

    @Test fun homemadeLeavesOutChannelsAndPornstars() = runTest {
        val by = listOf("/model/one", "/channels/studio", "/pornstar/star", "/users/someone")
        val list = page("""<ul class="videoList">${by.withIndex().joinToString("") { (i, path) -> card("k$i", "", "1:00").replace("/model/someone", path) }}</ul>
            <div class="page_next"><a href="/video/search?search=x&amp;page=2">Next</a></div>""")
        suspend fun uploaders(call: suspend () -> Page<VideoSummary>): List<String?> { reply(list); return call().also { assertEquals(2, it.nextPage) }.items.map { it.uploader?.path } }
        val amateurs = listOf("/model/one", "/users/someone")
        val homemade = SearchFilters(production = Production.HOMEMADE)
        assertEquals(amateurs, uploaders { api.search("beach", homemade) })
        assertTrue(server.takeRequest().target.contains("p=homemade"))
        assertEquals(amateurs, uploaders { api.browse(BrowseFilters(production = Production.HOMEMADE)) })
        assertEquals(amateurs, uploaders { api.categoryVideos("/video?p=homemade&o=tr") })
        for (typed in listOf("homemade", "beach Home-made", "home made couple")) assertEquals(typed, amateurs, uploaders { api.search(typed) })
        // Any other search keeps everybody, also when "Professional" is chosen on purpose.
        assertEquals(by, uploaders { api.search("beach") })
        assertEquals(by, uploaders { api.search("homemade", SearchFilters(production = Production.PROFESSIONAL)) })
    }

    @Test fun directoryFilters() = runTest {
        reply(page("""<ul id="popularPornstars"></ul>"""))
        api.performers(2, PerformerFilters(PerformerType.AMATEURS, PerformerSort.MOST_VIEWED, PerformerGender.TRANS_WOMAN))
        assertEquals("/pornstars?performerType=amateur&gender=m2f&o=mv&t=m&page=2", server.takeRequest().target)
        reply(page("""<ul id="alphabeticChannelSection"></ul>"""))
        api.channels(1, ChannelListSort.NAME, '#')
        assertEquals("/channels?o=al&l=number", server.takeRequest().target)
        reply(page("""<ul id="filterChannelsSection"></ul>"""))
        api.channels(3)
        assertEquals("/channels?o=rk&page=3", server.takeRequest().target)
    }

    /** What a word typed into the Shorts search asks the site for, per part of the site (live 2027-01-02). */
    @Test fun `a Shorts search stays in its part of the site`() {
        fun asked(segment: Segment, text: String) = red.elevated.phmobile.extractor.model.shortSearchTags(segment, text).map { "${it.type}:${it.slug}" }
        assertEquals(listOf("category:big-dick", "tag:big-dick"), asked(Segment.STRAIGHT, " Big Dick "))
        assertEquals(listOf("category:massage-gay", "tag:massage"), asked(Segment.GAY, "massage"))
        assertEquals(listOf("tag:trans-feet"), asked(Segment.TRANS, "Feet"))
        assertEquals(listOf("tag:transgender"), asked(Segment.TRANS, "transgender"))
        assertEquals(listOf("tag:lesbian-massage"), asked(Segment.SAPPHIC, "massage"))
        assertEquals(emptyList<String>(), asked(Segment.STRAIGHT, " ?! "))
        assertEquals("Feet", red.elevated.phmobile.extractor.model.shortSearchTags(Segment.TRANS, " Feet ").first().name)
    }
}
