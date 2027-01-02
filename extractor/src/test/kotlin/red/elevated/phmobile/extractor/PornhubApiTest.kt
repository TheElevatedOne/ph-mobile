package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.http.HttpConfig
import red.elevated.phmobile.extractor.http.HttpEngine
import red.elevated.phmobile.extractor.http.InMemoryCookieJar
import red.elevated.phmobile.extractor.model.BrowseFilters
import red.elevated.phmobile.extractor.model.BrowseSort
import red.elevated.phmobile.extractor.model.Period
import red.elevated.phmobile.extractor.model.SearchFilters
import red.elevated.phmobile.extractor.model.SearchSort
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Cookie
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import red.elevated.phmobile.extractor.model.VideoSummary

/** End-to-end through OkHttp with a local server: URLs, headers, cookies, retries, typed errors. */
class PornhubApiTest {
    private val server = MockWebServer()
    private val jar = InMemoryCookieJar()
    private lateinit var api: PornhubApi

    @Before
    fun setUp() {
        server.start()
        val base = server.url("/").toString().trimEnd('/')
        api = PornhubApi(HttpEngine(jar, HttpConfig(minRequestIntervalMs = 0, baseBackoffMs = 1), sleeper = {}), SiteConfig(baseUrl = base))
    }

    @After
    fun tearDown() = server.close()

    private fun login() {
        // The test server is not on pornhub.com, so put the login cookie on both hosts.
        val host = server.hostName
        jar.replaceAll(listOf(
            Cookie.Builder().name("il").value("x").domain("pornhub.com").path("/").build(),
            Cookie.Builder().name("il").value("x").hostOnlyDomain(host).path("/").build(),
        ))
    }

    private fun html(name: String, code: Int = 200) =
        server.enqueue(MockResponse.Builder().code(code).body(Fixtures.text(name)).addHeader("Content-Type", "text/html").build())

    @Test
    fun notLoggedInWithoutCookie() = runTest {
        val e = runCatching { api.home() }.exceptionOrNull()
        assertTrue(e is ExtractorException.NotLoggedIn)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun browseBuildsQueryAndSendsHeaders() = runTest {
        login()
        html("mobile_video_list.html")
        val p = api.browse(BrowseFilters(sort = BrowseSort.TOP_RATED, period = Period.WEEK, categoryId = 35), page = 2)
        assertTrue(p.items.size >= 20)
        val req = server.takeRequest()
        assertEquals("/video?c=35&o=tr&t=w&page=2", req.target)
        // Public lists come from the mobile layout (480×270 thumbnails).
        assertTrue(req.headers["Cookie"]!!.contains("platform=mobile"))
        assertTrue(req.headers["User-Agent"]!!.contains("Chrome"))
        assertTrue(req.headers["Cookie"]!!.contains("il=x"))
    }

    @Test
    fun searchQuery() = runTest {
        login()
        html("mobile_search.html")
        api.search("anal squirt", SearchFilters(sort = SearchSort.MOST_RECENT, period = Period.WEEK, maxDuration = 20))
        // period only applies to mv/tr
        assertEquals("/video/search?search=anal+squirt&o=mr&max_duration=20", server.takeRequest().target)
        // A search without `t` is about all time, unlike the lists.
        html("mobile_search.html"); api.search("x", SearchFilters(sort = SearchSort.MOST_VIEWED))
        assertEquals("/video/search?search=x&o=mv", server.takeRequest().target)
        html("mobile_search.html"); api.search("x", SearchFilters(sort = SearchSort.TOP_RATED, period = Period.YEAR))
        assertEquals("/video/search?search=x&o=tr&t=y", server.takeRequest().target)
    }

    @Test
    fun expiredSession() = runTest {
        login()
        server.enqueue(MockResponse.Builder().body(Fixtures.text("home.html").replaceFirst("class=\"logged-in\"", "class=\"\"")).build())
        val e = runCatching { api.home() }.exceptionOrNull()
        assertTrue(e is ExtractorException.SessionExpired)
    }

    @Test
    fun rateLimitRetriesThenFails() = runTest {
        login()
        repeat(4) { html("maintenance_429.html", 429) }
        val e = runCatching { api.home() }.exceptionOrNull()
        assertTrue(e is ExtractorException.RateLimited)
        assertEquals(4, server.requestCount) // 1 + 3 retries
    }

    @Test
    fun unknownMobileLayoutFallsBackToDesktop() = runTest {
        login()
        html("search.html") // desktop markup served to the mobile request
        html("search.html")
        assertTrue(api.search("anal squirt", SearchFilters()).items.isNotEmpty())
        assertTrue(server.takeRequest().headers["Cookie"]!!.contains("platform=mobile"))
        assertTrue(server.takeRequest().headers["Cookie"]!!.contains("platform=mobile").not())
    }

    @Test
    fun publicPlaylistsUseMobileMarkup() = runTest {
        login()
        html("playlists_directory.html")
        val p = api.publicPlaylists(red.elevated.phmobile.extractor.model.PlaylistSort.DEFAULT, red.elevated.phmobile.extractor.model.PlaylistPeriod.WEEK, 1)
        assertEquals(36, p.items.size)
        val req = server.takeRequest()
        assertEquals("/playlists?o=mv&t=w", req.target)
        assertTrue(req.headers["Cookie"]!!.contains("platform=mobile"))
        // Without a period the site shows this month's most viewed.
        html("playlists_directory.html"); api.publicPlaylists(red.elevated.phmobile.extractor.model.PlaylistSort.DEFAULT, red.elevated.phmobile.extractor.model.PlaylistPeriod.ALL)
        assertEquals("/playlists?o=mv&t=a", server.takeRequest().target)
        html("playlists_directory.html"); api.publicPlaylists(red.elevated.phmobile.extractor.model.PlaylistSort.MOST_RECENT, red.elevated.phmobile.extractor.model.PlaylistPeriod.WEEK)
        assertEquals("/playlists?o=mr", server.takeRequest().target)
        html("playlists_favorites.html")
        assertEquals(1, api.favouritePlaylists("testuser").items.size)
        assertTrue(server.takeRequest().headers["Cookie"]!!.contains("platform=mobile"))
    }

    @Test
    fun segmentSectionsFallBackToStraight() = runTest {
        login()
        api.segment = red.elevated.phmobile.extractor.model.Segment.TRANS
        // Trans pages its own landing page; its pornstars are the straight list.
        html("mobile_home.html"); api.home(2)
        assertEquals("/transgender?page=2", server.takeRequest().target)
        html("pornstars.html"); api.performers(1)
        assertEquals("/pornstars", server.takeRequest().target)
        api.segment = red.elevated.phmobile.extractor.model.Segment.SAPPHIC
        html("pornstars.html"); api.performers(1)
        assertEquals("/lesbian/pornstars", server.takeRequest().target)
        html("gifs_list.html"); api.gifs(red.elevated.phmobile.extractor.model.GifSort.NEWEST, 1)
        assertEquals("/lesbian/gifs", server.takeRequest().target)
        // Sapphic Shorts are a category, asked for with the token of the Shorts page.
        html("shorties.html"); server.enqueue(MockResponse.Builder().body("""{"seed":7,"offset":48,"shortiesWatchPageData":[]}""").build()); api.shorts()
        assertEquals("/shorties", server.takeRequest().target)
        assertTrue(server.takeRequest().target.startsWith("/shorties/tag/Lesbian?"))
        api.segment = red.elevated.phmobile.extractor.model.Segment.STRAIGHT
    }

    @Test
    fun retryRecovers() = runTest {
        login()
        html("maintenance_429.html", 429)
        html("mobile_home.html")
        assertTrue(api.home().items.isNotEmpty())
    }

    @Test
    fun longPlaylistLoadsTheRestInChunks() = runTest {
        login()
        // The playlist page shows the first chunk and says more exist (as on the site: lazyloadUrl + video_count).
        val page = Fixtures.text("playlist.html").replaceFirst("</body>",
            """<script>var lazyloadUrl = "/playlist/viewChunked?id=485434153&token=x"; var p = {"video_count":57};</script></body>""")
        server.enqueue(MockResponse.Builder().body(page).addHeader("Content-Type", "text/html").build())
        val first = api.playlistVideos(485434153, 1)
        assertTrue(first.items.isNotEmpty())
        assertEquals(2, first.nextPage)
        server.takeRequest()
        // A chunk is the bare list of cards.
        val cards = Fixtures.doc("playlist_owner.html").select("li.pcVideoListItem").outerHtml()
        server.enqueue(MockResponse.Builder().body(cards).addHeader("Content-Type", "text/html").build())
        val rest = api.playlistVideos(485434153, 2)
        assertEquals("/playlist/viewChunked?id=485434153&token=x&page=2", server.takeRequest().target)
        assertEquals(3, rest.nextPage)
        assertTrue(rest.items.isNotEmpty() && rest.items.all { it.uploader != null && it.views != null })
        // The site goes on until a chunk is empty.
        html("playlist_chunk.html")
        assertEquals(null, api.playlistVideos(485434153, 3).nextPage)
        assertEquals("/playlist/viewChunked?id=485434153&token=x&page=3", server.takeRequest().target)
        // Play queues take the whole list in one answer.
        server.enqueue(MockResponse.Builder().body(Fixtures.text("playlist_videos.json")).addHeader("Content-Type", "application/json").build())
        assertTrue(api.playlistQueue(485434153).size > 20)
        assertTrue(server.takeRequest().target!!.startsWith("/api/v2/playlist/485434153/videos?token="))
        // A short playlist (everything on the page) asks for nothing more.
        html("playlist.html")
        assertEquals(null, api.playlistVideos(1, 1).nextPage)
    }

    @Test
    fun favouriteSendsTheWantedState() = runTest {
        login()
        html("video_channel.html")
        val v = api.video("6accc083dcd86")
        // Captured: toggle "1" → action "remove" (the button's next action: the video is now a favourite).
        server.enqueue(MockResponse.Builder().body("""{"action":"remove","message":"","url":"","success":"true"}""").build())
        assertTrue(api.setFavourite(v, true))
        server.takeRequest()
        val post = server.takeRequest()
        assertEquals("/video/favourite", post.target)
        val body = post.body!!.utf8()
        assertTrue(body.contains("\"toggle\":\"1\""))
        assertTrue(body.contains("\"id\":492730915"))
        assertEquals("XMLHttpRequest", post.headers["X-Requested-With"])
        // Removing is sent even though the page object still says "not a favourite" (it was loaded earlier).
        server.enqueue(MockResponse.Builder().body("""{"action":"add","message":"","url":"","success":"true"}""").build())
        assertFalse(api.setFavourite(v, false))
        assertTrue(server.takeRequest().body!!.utf8().contains("\"toggle\":\"0\""))
    }

    @Test
    fun playlistCreateSendsCapturedPayload() = runTest {
        login()
        html("video_channel.html")
        val v = api.video("12b827b38db67")
        server.enqueue(MockResponse.Builder().body(Fixtures.text("playlist_create.json")).build())
        val p = api.createPlaylist("playlist", listOf("one", "two"), "notes", isPrivate = true, firstVideo = v)
        assertEquals(830384942L, p.id)
        server.takeRequest()
        val post = server.takeRequest()
        assertEquals("/api/v2/playlist/create", post.target)
        val body = post.body!!.utf8()
        assertTrue(body.contains("\"tags\":[\"one\",\"two\"]"))
        assertTrue(body.contains("\"status\":\"private\""))
        assertTrue(body.contains("\"vid\":492730915"))
    }

    private fun json(name: String) =
        server.enqueue(MockResponse.Builder().body(Fixtures.text(name)).addHeader("Content-Type", "application/json").build())

    @Test
    fun loginPostsTheFormFieldsAndReadsTheResult() = runTest {
        html("login_home.html")
        json("login_response.json")
        login() // the real site sets `il` on .pornhub.com; the mock server's host can't
        val r = api.login("user@example.invalid", "pw & secret")
        assertEquals(red.elevated.phmobile.extractor.parser.LoginResult.Success("testuser"), r)
        assertEquals("/", server.takeRequest().target)
        val post = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("/front/authenticate", post.target)
        val form = post.body!!.utf8()
        assertTrue(form, form.startsWith("redirect="))
        assertTrue(form, form.contains("&token=REDACTED_TOKEN&from=pc_login_modal_%3Aindex&email=user%40example.invalid&password=pw+%26+secret"))
    }

    @Test
    fun loginRejectionAndTwoFactor() = runTest {
        html("login_home.html")
        server.enqueue(MockResponse.Builder().body("""{"success":"0","message":"Invalid username\/password."}""").build())
        val r = api.login("a", "b")
        assertEquals(red.elevated.phmobile.extractor.parser.LoginResult.Rejected("Invalid username/password."), r)
        html("login_home.html")
        server.enqueue(MockResponse.Builder().body("""{"success":"0","twoStepVerification":true}""").build())
        assertTrue(api.login("a", "b") is red.elevated.phmobile.extractor.parser.LoginResult.NeedsBrowser)
    }

    @Test
    fun renamePlaylistUsesThePageUrlsAndKeepsOtherFields() = runTest {
        login()
        html("playlist_owner.html")
        json("playlist_update.json")
        api.renamePlaylist(830384942, "New title")
        server.takeRequest()
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/api/v2/playlist/830384942/update?token=REDACTED", put.target)
        val body = put.body!!.utf8()
        assertTrue(body, body.contains("\"title\":\"New title\""))
        assertTrue(body, body.contains("\"tags\":\"teen|trans\""))
        assertTrue(body, body.contains("\"status\":\"private\""))
        assertTrue(body, body.contains("\"description\":\"notes\""))
    }

    @Test
    fun anOddPlaylistPageStillListsItsVideos() = runTest {
        login()
        server.enqueue(MockResponse.Builder().body(Fixtures.text("playlist.html").replace("playlistUpdateUrl", "x").replace("js-editPlaylistId", "x")).build())
        assertTrue(api.playlistVideos(1, 1).items.isNotEmpty())
    }

    @Test
    fun aPlaylistIsEditedAsAWhole() = runTest {
        login()
        html("playlist_owner.html")
        json("playlist_update.json")
        api.editPlaylist(830384942, " Evening ", listOf("calm", "long "), "For later", isPrivate = false)
        server.takeRequest()
        val body = server.takeRequest().body!!.utf8()
        for (part in listOf("\"title\":\"Evening\"", "\"tags\":\"calm|long\"", "\"description\":\"For later\"", "\"status\":\"public\"")) assertTrue("$part in $body", part in body)
        assertTrue(runCatching { api.editPlaylist(830384942, "Evening", listOf("calm"), "", isPrivate = true) }.isFailure)
    }

    @Test
    fun aPlaylistIsEmptiedWithThePagesOwnLink() = runTest {
        login()
        fun page(own: Boolean) = """<html><body class="logged-in" data-token="T0KEN">${if (own) """<button id="js-editPlaylistTrigger"></button><input id="js-editPlaylistTitle" value="Mine"><input id="js-editPlaylistId" value="7"><input id="js-status" value="private">""" else """<input id="js-editPlaylistTitle" value="Theirs">"""}
            <script>playlistUpdateUrl = "/api/v2/playlist/7/update?token=T0KEN"; removeAllVideosFromPlaylist = "/api/v1/playlist/7/playlist_empty?token=T0KEN";
            removeAllVideosFromPlaylist = "/api/v2/playlist/7/playlist_empty?token=T0KEN";
            var PLAYLIST_EDIT = {"ajaxRemoveWatched":"\/api\/v2\/playlist\/7\/playlist_empty_watched?token=T0KEN"};</script></body></html>"""
        for ((watched, link) in listOf(true to "/api/v2/playlist/7/playlist_empty_watched?token=T0KEN", false to "/api/v2/playlist/7/playlist_empty?token=T0KEN")) {
            server.enqueue(MockResponse.Builder().body(page(own = true)).build()); json("playlist_update.json")
            api.emptyPlaylist(7, watched)
            assertEquals("/playlist/7", server.takeRequest().target)
            val r = server.takeRequest()
            assertEquals("DELETE $link", r.method + " " + r.target)
            assertEquals("""{"pid":"7","token":"T0KEN"}""", r.body?.utf8())
        }
        // Somebody else's page: nothing is sent.
        server.enqueue(MockResponse.Builder().body(page(own = false)).build())
        assertTrue(runCatching { api.emptyPlaylist(7, false) }.exceptionOrNull() is ExtractorException.ActionFailed)
        assertEquals(5, server.requestCount)
    }

    @Test
    fun removeAndDeletePlaylist() = runTest {
        login()
        html("playlist_owner.html")
        json("playlist_update.json")
        api.removeFromPlaylist(830384942, 493253205)
        server.takeRequest()
        val del = server.takeRequest()
        assertEquals("DELETE", del.method)
        assertTrue(del.target!!, del.target!!.startsWith("/api/v2/playlist/830384942/video_remove/493253205?token="))
        html("playlist_owner.html")
        json("playlist_update.json")
        api.deletePlaylist(830384942)
        server.takeRequest()
        val d2 = server.takeRequest()
        assertEquals("DELETE", d2.method)
        assertTrue(d2.target!!, d2.target!!.matches(Regex("/api/v[12]/playlist/830384942/delete\\?token=.*")))
    }

    @Test
    fun removeFromWatchLater() = runTest {
        login()
        html("categories.html") // token source
        json("playlist_update.json")
        api.removeFromWatchLater(493253205)
        server.takeRequest()
        val del = server.takeRequest()
        assertEquals("DELETE", del.method)
        assertTrue(del.target!!, del.target!!.matches(Regex("/api/v2/playlist/video_remove_watchlater\\?token=[^&]+&vid=493253205&vtype=1")))
    }

    @Test
    fun editingSomeoneElsesPlaylistFails() = runTest {
        login()
        // Without the owner's edit form (someone else's playlist) nothing is sent.
        server.enqueue(MockResponse.Builder().body(Fixtures.text("playlist_owner.html").replace("js-editPlaylistTrigger", "x")).build())
        assertTrue(runCatching { api.renamePlaylist(1, "abc") }.exceptionOrNull() is ExtractorException.ActionFailed)
        assertEquals(1, server.requestCount)
    }

    // ---- GIFs / photos / Shorts ----

    private fun jsonBody(body: String) =
        server.enqueue(MockResponse.Builder().code(200).body(body).addHeader("Content-Type", "application/json").build())

    /** The phone pages have larger pictures, the desktop pages have previews that still work ([DesktopLists]). */
    @Test
    fun listsCanComeFromTheDesktopPages() = runTest {
        login()
        suspend fun asked(get: suspend () -> List<VideoSummary>): Pair<Boolean, List<VideoSummary>> {
            html("video_list_category.html")
            val videos = kotlinx.coroutines.withContext(DesktopLists) { get() }
            return server.takeRequest().headers["Cookie"]!!.contains("platform=mobile") to videos
        }
        for (get in listOf<suspend () -> List<VideoSummary>>({ api.browse(BrowseFilters()).items }, { api.hottest("sk").videos.items }, { api.subscriptionFeed().items })) {
            val (phonePage, videos) = asked(get)
            assertFalse(phonePage)
            assertTrue(videos.count { it.previewUrl != null } > 20)
        }
        html("mobile_video_list.html")
        api.browse(BrowseFilters())
        assertTrue(server.takeRequest().headers["Cookie"]!!.contains("platform=mobile"))
    }

    /** The answer to the site's 18+ question is the app's, whatever an earlier version or a page has stored: an outdated one blurs every page. */
    @Test
    fun theAgeAnswerIsAlwaysThePresentOne() {
        fun cookie(name: String, value: String) = Cookie.Builder().name(name).value(value).domain("pornhub.com").path("/").build()
        jar.replaceAll(listOf(cookie("il", "x"), cookie("accessAgeDisclaimerPH", "1"), cookie("platform", "mobile")))
        val sent = red.elevated.phmobile.extractor.http.DefaultingCookieJar(jar).loadForRequest("https://www.pornhub.com/video".toHttpUrl()).groupBy({ it.name }, { it.value })
        assertEquals(mapOf("il" to listOf("x"), "platform" to listOf("pc"), "accessAgeDisclaimerPH" to listOf("2"), "cookieConsent" to listOf("1")), sent)
    }

    @Test
    fun mediaPagesAskForMobileMarkupAndPlatformIsNeverStored() = runTest {
        login()
        server.enqueue(MockResponse.Builder().code(200).body(Fixtures.text("gifs_list.html"))
            .addHeader("Content-Type", "text/html").addHeader("Set-Cookie", "platform=mobile; Path=/").build())
        val p = api.gifs(red.elevated.phmobile.extractor.model.GifSort.TOP_RATED, 2)
        assertEquals(33, p.items.size)
        val req = server.takeRequest()
        assertEquals("/gifs?o=tr&t=a&page=2", req.target)
        assertTrue(req.headers["Cookie"]!!.contains("platform=mobile"))
        assertEquals(null, req.headers[red.elevated.phmobile.extractor.http.RequestOverrides.PLATFORM])
        // The site's platform cookie must not leak into the jar (it would switch every page to mobile).
        assertTrue(jar.all().none { it.name == "platform" })
        html("liked_videos.html")
        api.likedVideos()
        assertTrue(server.takeRequest().headers["Cookie"]!!.contains("platform=mobile").not())
    }

    @Test
    fun gifFavouritePostsToggle() = runTest {
        login()
        html("gif.html")
        val g = api.gif(55374991)
        server.takeRequest()
        jsonBody("""{"toggle":1}""")
        assertTrue(api.setGifFavourite(g, true))
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertTrue(req.target.startsWith("/api/v1/gif/55374991/favourite?token="))
        assertEquals("toggle=1", req.body!!.utf8())
        jsonBody(Fixtures.text("gif_rate.json"))
        assertEquals(48, api.rateGif(g, true).likes)
        assertEquals("value=1&current=48", server.takeRequest().body!!.utf8())
    }

    @Test
    fun photoFavouriteUsesAddOrRemoveUrl() = runTest {
        login()
        html("photo.html")
        val ph = api.photo(830707451)
        server.takeRequest()
        jsonBody(Fixtures.text("photo_favourite.json"))
        api.setPhotoFavourite(ph, true)
        assertTrue(server.takeRequest().target.startsWith("/api/v1/album/photo/830707451/favourite?token="))
        jsonBody("""{"success":1}""")
        api.setPhotoFavourite(ph.copy(isFavourite = true), false)
        assertTrue(server.takeRequest().target.startsWith("/api/v1/album/photo/830707451/remove_favourite?ajax=1&token="))
    }

    @Test
    fun aVisitorHasNoFavouritePhotos() = runTest {
        // Without a login the site sends "isFavorite":true with every photo.
        val page = Fixtures.text("photo.html").replaceFirst("\"isFavorite\":false", "\"isFavorite\":true")
        fun answer() = server.enqueue(MockResponse.Builder().body(page).addHeader("Content-Type", "text/html").build())
        val visitor = PornhubApi(HttpEngine(InMemoryCookieJar(), HttpConfig(minRequestIntervalMs = 0), sleeper = {}), SiteConfig(baseUrl = server.url("/").toString().trimEnd('/'), requireLogin = false))
        answer()
        assertFalse(visitor.photo(830707451).isFavourite)
        login()
        answer()
        assertTrue(api.photo(830707451).isFavourite)
    }

    @Test
    fun albumSearchUsesTheSitesPhotoSearchPath() = runTest {
        login()
        html("albums_search.html")
        api.albums("anal", red.elevated.phmobile.extractor.model.AlbumSort.MOST_VIEWED, 1)
        assertEquals("/albums/female-straight-uncategorized?search=anal&o=mv", server.takeRequest().target)
    }

    @Test
    fun shortsFeedUsesPageTokenSeedAndOffset() = runTest {
        login()
        html("shorties.html")
        // The first batch is the 10 Shorts in the page itself; the feed request continues after them.
        val first = api.shorts()
        assertTrue(first.items.isNotEmpty())
        assertEquals(10, first.offset)
        assertEquals("/shorties", server.takeRequest().target)
        jsonBody("""{"seed":4221175786,"offset":20,"videos":[]}""")
        val p = api.shorts(first.offset, first.seed)
        assertEquals(20, p.offset)
        val feed = server.takeRequest()
        assertEquals("/shorties/get?token=REDACTED_TOKEN&offset=10&orientation=straight&seed=4221175786", feed.target)
        assertEquals("REDACTED_TOKEN", feed.headers["X-Request-Token"])
        jsonBody(Fixtures.text("shorties_tag.json"))
        val t = api.shortsByTag(red.elevated.phmobile.extractor.model.ShortTag("Orgasm", "orgasm", "tag"), 0, p.seed)
        assertTrue(t.items.isNotEmpty())
        assertEquals("/shorties/tag/orgasm?orientation=straight&offset=0&type=tag&token=REDACTED_TOKEN&seed=4221175786", server.takeRequest().target)
        assertEquals(128454, t.total)
        server.enqueue(MockResponse.Builder().code(200).body("{}").build())
        api.setShortFavourite(t.items.first(), true)
        val fav = server.takeRequest()
        assertEquals("/shorties/favourite", fav.target)
        assertTrue(fav.headers["Content-Type"]!!.startsWith("multipart/form-data"))
        assertTrue(fav.body!!.utf8().contains("name=\"toggle\"\r\n\r\n1"))
        assertEquals("1", fav.headers["X-SVVT"])
    }

    @Test
    fun emptyOwnListsAreEmptyNotErrors() = runTest {
        // An account with nothing favourited / liked gets the page without any list: that is an empty list.
        login()
        var page = Fixtures.text("home.html")
        red.elevated.phmobile.extractor.parser.VideoListParser.CONTAINERS.forEach { page = page.replace("id=\"${it.removePrefix("#")}\"", "id=\"none\"") }
        page = page.replace("videoList", "noList")
        repeat(2) { server.enqueue(MockResponse.Builder().body(page).addHeader("Content-Type", "text/html").build()) }
        assertTrue(api.favorites("testuser", 1).items.isEmpty())
        assertTrue(api.likedVideos(1).items.isEmpty())
    }

    @Test
    fun publicListsStillReportAChangedSite() = runTest {
        login()
        var page = Fixtures.text("home.html")
        red.elevated.phmobile.extractor.parser.VideoListParser.CONTAINERS.forEach { page = page.replace("id=\"${it.removePrefix("#")}\"", "id=\"none\"") }
        page = page.replace("videoList", "noList")
        repeat(3) { server.enqueue(MockResponse.Builder().body(page).addHeader("Content-Type", "text/html").build()) }
        val e = runCatching { api.categoryVideos("/categories/x", 1) }.exceptionOrNull()
        assertTrue("got $e", e is ExtractorException.ParseFailure)
    }
}
