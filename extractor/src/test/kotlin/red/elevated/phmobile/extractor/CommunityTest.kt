package red.elevated.phmobile.extractor

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import red.elevated.phmobile.extractor.model.*
import red.elevated.phmobile.extractor.parser.AccountSettingsParser
import red.elevated.phmobile.extractor.parser.AlbumListParser
import red.elevated.phmobile.extractor.parser.ChatParser
import red.elevated.phmobile.extractor.parser.ClipListParser
import red.elevated.phmobile.extractor.parser.ContestParser
import red.elevated.phmobile.extractor.parser.FeedParser
import red.elevated.phmobile.extractor.parser.InlineJson
import red.elevated.phmobile.extractor.parser.MembersParser
import red.elevated.phmobile.extractor.parser.NotificationsParser

/** Community, clips, account settings and discovery. The pages are recorded ones with made-up words (tools/make_samples.py). */
class CommunityTest {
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

    private fun page(name: String) = Jsoup.parse(Fixtures.text(name), "https://www.pornhub.com/")
    private fun html(body: String) = server.enqueue(MockResponse.Builder().code(200).body(body).addHeader("Content-Type", "text/html").build())
    private fun json(body: String, code: Int = 200) = server.enqueue(MockResponse.Builder().code(code).body(body).addHeader("Content-Type", "application/json").build())
    private fun signedIn(inner: String = "") = "<html><body class=\"logged-in\"><div id=\"profileMenuDropdown\" data-token=\"T0KEN\"></div>$inner</body></html>"
    private fun sent() = server.takeRequest()
    private fun body(r: mockwebserver3.RecordedRequest) = InlineJson.json.parseToJsonElement(r.body?.utf8().orEmpty()).jsonObject

    // ---- Feeds ----

    @Test fun feedEntriesOfEachKind() {
        val l = FeedParser.parse(page("feed.html"), 1, cumulative = true).items
        assertTrue(l.map { it.kind }.containsAll(listOf(FeedItemKind.VIDEOS, FeedItemKind.SUBSCRIPTIONS, FeedItemKind.ACHIEVEMENT)))
        assertTrue(l.all { it.author.path.startsWith("/") && it.author.imageUrl != null && it.dateText != null && it.action.isNotEmpty() })
        assertTrue(l.first { it.kind == FeedItemKind.VIDEOS }.videos.isNotEmpty())
        assertTrue(l.first { it.kind == FeedItemKind.SUBSCRIPTIONS }.people.isNotEmpty())
        val a = l.first { it.kind == FeedItemKind.ACHIEVEMENT }
        assertTrue(a.canVote && a.commentUrl != null)
        assertEquals(2, a.comments.size)
        assertTrue(a.comments.all { it.type != null && it.rateUrl != null && it.authorPath != null })
        // Only achievements and shared videos have votes.
        assertFalse(l.first { it.kind == FeedItemKind.SUBSCRIPTIONS }.canVote)
    }

    @Test fun commentedVideosKeepTheirComments() {
        val c = FeedParser.parse(page("feed_comments.html"), 1, cumulative = true).items.single()
        assertEquals(FeedItemKind.COMMENTS, c.kind)
        assertTrue(c.videos.isNotEmpty() && c.remarks.keys.all { k -> c.videos.any { it.viewKey == k } } && c.remarks.isNotEmpty())
    }

    @Test fun communityHasPagesOfItsOwnAndAlbums() {
        val p = FeedParser.parse(page("community.html"), 1, cumulative = false)
        assertEquals(2, p.nextPage)
        assertTrue(p.items.all { it.kind == FeedItemKind.PHOTOS && it.album != null })
    }

    /** `/feeds?page=2` starts from the first entry again. */
    @Test fun aLongerPageShowsOnlyWhatIsNew() {
        val one = page("feed.html").selectFirst("section.feedItemSection")!!.outerHtml()
        val doc = Jsoup.parse("<div class=\"feedItems\">" + (1..22).joinToString("") { one.replace("100000007", "20000$it") } + "</div>")
        assertEquals(22 - FeedParser.PAGE_SIZE, FeedParser.parse(doc, 2, cumulative = true).items.size)
        assertNull(FeedParser.parse(doc, 2, cumulative = true).nextPage)
    }

    @Test fun votesAndCommentsOnAnEntry() = runTest {
        val a = FeedParser.parse(page("feed.html"), 1, cumulative = true).items.first { it.canVote }
        html(signedIn()); json("{}")
        api.rateFeedItem(a, true)
        sent()
        val vote = sent()
        assertEquals("/api/v1/stream/${a.id}/rate", vote.target)
        assertTrue(vote.body?.utf8().orEmpty().let { "value=1" in it && "table=${a.table}" in it && "token=T0KEN" in it })
        json("{}")
        api.rateComment(a.comments.first(), false)
        assertTrue(sent().let { r -> r.target.matches(Regex("/api/v1/comment/[^/]+/rate")) && "type=${a.comments.first().type}" in r.body?.utf8().orEmpty() })
    }

    @Test fun aPostIsWrittenWithTheFormsOwnFields() = runTest {
        val form = signedIn("""<form id="streamSubmit"><input type="hidden" name="profile" value="42"><input type="hidden" name="token" value="T0KEN"></form>""")
        html(form); json("""{"status":"PASS"}""")
        api.writePost("me", "Title", "Text & more")
        assertEquals("/users/me/stream", sent().target)
        val r = sent()
        assertEquals("/api/v1/user/me/stream_submit", r.target)
        assertEquals("profile=42&token=T0KEN&table=stream_posts_users&title=Title&content=Text+%26+more", r.body?.utf8())
        html(form); json("""{"status":"BANNED_WORDS"}""")
        assertEquals(Refusal.BANNED_WORDS, (runCatching { api.writePost("me", "T", "x") }.exceptionOrNull() as ExtractorException.Refused).reason)
    }

    // ---- Members ----

    @Test fun membersAndTheirSearch() = runTest {
        val l = MembersParser.parse(page("members.html"), 1).items
        assertEquals(2, l.size)
        assertTrue(l.all { it.imageUrl != null && it.path.matches(Regex("/(users|model|pornstar)/[^/]+")) })
        html(signedIn("<ul class=\"userWidgetWrapperGrid\"></ul>"))
        api.searchMembers(MemberFilters(name = "anna", gender = MemberGender.WOMAN, ages = AgeRange(18, 30), online = true), 2)
        assertEquals("/user/search?username=anna&gender=2&orientation=0&relation=0&o=popular&age1=18&age2=30&online=1&page=2", sent().target)
    }

    // ---- Messages ----

    private val threads = """{"7.0":{"profileId":"7.0","profileUsername":"Ann","profileImage":"https://ei.phncdn.com/x/1.jpg","profileLink":"/model/ann","profileVerified":true,
        "lastMessageReceived":"see <b>you</b> &amp; me","lastMessageSent":"hi","lastMessageIdReceived":12,"lastMessageIdSent":11,"lastAction":"2026-12-25 06:26:21","lastActionNice":"2 days ago","newMessages":"3","isRequest":false},
        "9.1":{"profileId":"9.1","profileUsername":"Club","lastMessageReceived":"New video","lastMessageSent":"","lastAction":"2026-12-26 01:00:00","newMessages":1,"isVideoNotification":true,"senderType":1,"isMuted":true}}"""

    @Test fun inboxNewestFirst() {
        val i = ChatParser.inbox("<script>var x = 1; var jsonThreads = $threads;</script>")
        assertEquals(listOf("Club", "Ann"), i.conversations.map { it.name })
        assertEquals("see you & me", i.conversations[1].lastMessage)
        assertEquals(3, i.conversations[1].unread)
        assertTrue(i.conversations[0].let { it.isVideoNotice && it.muted && it.senderType == 1 && it.userId == 9L })
    }

    @Test fun aConversation() {
        val with = ChatParser.inbox("jsonThreads = $threads;").conversations.first { it.name == "Ann" }
        val t = ChatParser.thread("""{"canSendMessage":"YES","loadMore":true,"jsonListings":{"b":{"messageId":12,"profileId":"7.0","message":"two<br>lines","dateAdded":"2026-12-25 06:26:21","dateAddedNice":"2 days ago"},
            "a":{"messageId":11,"profileId":"42.0","message":"hi","dateAdded":"2026-12-24 06:26:21"},
            "c":{"messageId":13,"profileId":"7.0","message":{"videoUrl":"/view_video.php?viewkey=6abc1234","videoTitle":"A &amp; B","videoPoster":"https://ei.phncdn.com/x/2.jpg","videoViews":"1.2K","username":"Ann","profileUrl":"/model/ann"}}}}""", with, me = null)
        assertEquals(listOf(11L, 12L, 13L), t.messages.map { it.id })
        assertEquals(listOf(true, false, false), t.messages.map { it.mine })
        assertEquals("two\nlines", t.messages[1].text)
        assertEquals("A & B", t.messages[2].video?.title)
        assertTrue(t.canReply && t.hasOlder)
    }

    @Test fun sendingAndRefusals() = runTest {
        val t = ChatThread(ChatParser.inbox("jsonThreads = $threads;").conversations[1], listOf(ChatMessage(12, false, "x", null, null)), false, true)
        html(signedIn()); json("""{"status":"PASS","jsonListings":{}}""")
        api.sendMessage(t, "hello")
        sent()
        val r = sent()
        assertEquals("/api/v1/chat/7/send", r.target)
        assertTrue(r.body?.utf8().orEmpty().let { "message=hello" in it && "last_message_received=12" in it })
        json("""{"status":"LARGE"}""")
        assertEquals(Refusal.TOO_LONG, (runCatching { api.sendMessage(t, "x") }.exceptionOrNull() as ExtractorException.Refused).reason)
    }

    @Test fun requestsAreAnsweredByNumber() = runTest {
        val body = """{"requestsTotal":1,"requests":[{"id":77,"profileId":"5","profileUsername":"Bob","lastMessageReceived":"hey"}]}"""
        val r = ChatParser.requests(body).single()
        assertTrue(r.isRequest && r.requestId == 77L && r.userId == 5L)
        assertEquals(1, ChatParser.requestCount(body))
        json("""{"success":true}""")
        api.answerRequest(r, RequestAnswer.BLOCK)
        val b = body(sent())
        assertEquals("3", b["status"]?.jsonPrimitive?.content)
        assertEquals("77", b["requests"]?.jsonArray?.single()?.jsonPrimitive?.content)
    }

    @Test fun notifications() {
        val l = NotificationsParser.parse("""{"stream":{"count":1,"html":"<ul><li data-link=\"/users/bob/stream\"><div class=\"boxWrapper\"><img src=\"https://ei.phncdn.com/x/1.jpg\"><span class=\"message\">Bob wrote on your stream</span><span class=\"date\">1 day ago</span></div></li></ul>"},
            "notifications":{"count":0,"html":"<ul><li class=\"noNewItem\">Nothing new</li></ul>"}}""")
        assertEquals(SiteNotification("Bob wrote on your stream", "/users/bob/stream", "https://ei.phncdn.com/x/1.jpg", "1 day ago"), l.single())
    }

    // ---- Contests ----

    @Test fun contestsEntriesAndWinners() {
        val c = ContestParser.contests(page("contests.html"))
        assertEquals(listOf(null, "2026-10"), c.map { it.date })
        assertTrue(c.all { it.imageUrl != null && it.period != null && it.title.isNotEmpty() && it.period!! !in it.title })
        val e = ContestParser.entries(page("contest_entries.html"), 1).items
        assertEquals(2, e.size)
        assertTrue(e.all { it.imageUrl != null && it.place != null && it.path!!.startsWith("/contest_hub/viewers_choice/") })
        val h = ContestParser.hallOfFame(page("hall_of_fame.html"))
        assertTrue(h.people.isNotEmpty() && h.people.first().let { it.prize != null && it.title != null && it.path.startsWith("/pornstar/") })
    }

    // ---- Clips ----

    @Test fun clipsInBothLayouts() {
        val l = ClipListParser.parse(page("clips_list.html"), 1).items
        assertEquals(2, l.size)
        assertTrue(l.all { it.previewUrl != null && it.thumbnailUrl != null && it.durationSeconds != null && it.uploader != null })
    }

    private val source = ClipSource(5, "T", 600, isVertical = false, introSeconds = 3.0, token = "CLIPTOKEN")

    @Test fun cuttingAClip() = runTest {
        json("""{"clip_id":11}"""); json("""{"compilation_id":22}"""); json("""{"data":{"title":"Good title "}}""")
        val d = api.cutClip(source, ClipShape.PORTRAIT, 0.5f, 3.5, 63.449)
        assertEquals(ClipDraft("22", "11", "Good title"), d)
        val r = sent()
        assertEquals("/clips/create", r.target)
        assertEquals("CLIPTOKEN", r.headers["X-Token"])
        val b = body(r).mapValues { it.value.jsonPrimitive.content }
        assertEquals(mapOf("video_id" to "5", "coordinate_x" to "392", "coordinate_y" to "746", "width" to "354", "height" to "711", "start_time" to "3.5", "end_time" to "63.4"), b)
        assertEquals("[11]", body(sent())["clips"].toString())
    }

    @Test fun aClipThatExistsSaysSo() = runTest {
        json("""{"duplicate_compilation":{"title":"Mine","url":"/view_clip.php?viewkey=p1"}}""", 409)
        val e = runCatching { api.cutClip(source, ClipShape.LANDSCAPE, 0f, 4.0, 20.0) }.exceptionOrNull() as ExtractorException.DuplicateClip
        assertEquals("Mine", e.title)
    }

    // ---- Account settings ----

    private val settings = signedIn("""<v-settings-page token="SETTOKEN"></v-settings-page><script>var js_settingsData = [{"tab":"settings","settings":[],"children":[
        {"tab":"security","settings":[],"children":[{"tab":"email_address","settings":[{"setting":"change_email_address","value":"me@example.org"}],"children":[]},
          {"tab":"username","settings":[{"setting":"change_username","value":"me"}],"children":[]},
          {"tab":"sessions","settings":[{"setting":"sessions","value":[{"token":1,"country_iso2":"SK","posted_on":"2026-12-18 10:00:00.5","isCurrent":false},{"token":2,"country_iso2":"CZ","posted_on":"2026-12-27 21:20:19.1","isCurrent":true}]}],"children":[]}]},
        {"tab":"content_preference","settings":[{"setting":"change_content_preference","value":"straight","labeledValue":"Straight"}],"children":[]},
        {"tab":"email_notifications","settings":[{"setting":"email_language","label":"Email language","type":"string","value":"en","options":{"en":"English","de":"Deutsch"}},{"setting":"gif_comment","label":"GIF comment","type":"bool","value":true,"options":null}],"children":[]},
        {"tab":"privacy","settings":[{"setting":"stream_visibility","label":"Stream visibility","type":"int","value":0,"options":["Everyone","Subscribers"]}],"children":[]},
        {"tab":"blocked","settings":[{"setting":"blocked_users","value":[{"id":9,"username":"bob","avatar":"https://ei.phncdn.com/x/1.jpg","profile_link":"/users/bob"}]}],"children":[]}]}];</script>""")

    @Test fun accountSettingsAreReadAndSaved() = runTest {
        html(settings)
        val s = api.accountSettings()
        assertEquals(listOf("email_language", "gif_comment"), s.emails.map { it.key })
        assertEquals(listOf("0" to "Everyone", "1" to "Subscribers"), s.privacy.single().options)
        assertEquals(listOf(2L, 1L), s.sessions.map { it.id })
        assertEquals("bob", s.blocked.single().name)
        assertEquals(listOf("me@example.org", "me", "Straight"), listOf(s.email, s.username, s.contentPreference))
        sent()

        json("""{"success":true}"""); json("""{"success":true}"""); json("""{"success":true}"""); json("""{"success":true}""")
        api.saveAccountSetting(s, s.emails[1], "false")
        val r = sent()
        assertEquals("/api/v1/settings/save", r.target)
        assertEquals("SETTOKEN", r.headers["token"])
        assertEquals("""{"gif_comment":false}""", body(r)["settings"].toString())
        api.saveAccountSetting(s, s.privacy[0], "1")
        assertEquals("""{"stream_visibility":1}""", body(sent())["settings"].toString())
        // This device is never signed out by accident.
        api.endSessions(s, s.sessions)
        assertEquals("[1]", body(sent())["sessions"].toString())
        api.unblock(s, s.blocked.single())
        assertEquals("[9]", body(sent())["userIds"].toString())
    }

    // ---- Discovery ----

    @Test fun countryIsACookieOfOneRequest() = runTest {
        val menu = """<a class="hottestInCountry"><span class="roundFlagIcon round-flag-sk"></span></a>"""
        val page = signedIn(menu + Fixtures.text("mobile_video_list.html").substringAfter("<body").substringAfter(">"))
        html(page); html(page.replace("round-flag-sk", "round-flag-jp")); html(page)
        assertEquals("sk", api.hottest().country)
        assertEquals("sk", api.detectedCountry)
        assertFalse("overwriteCCVal" in sent().headers["Cookie"].orEmpty())
        assertEquals("jp", api.hottest("jp").country)
        assertTrue(sent().let { "overwriteCCVal=jp" in it.headers["Cookie"].orEmpty() && it.headers["X-Phm-Country"] == null && it.target == "/video?o=ht&cc=jp" })
        assertEquals("the country picked is not where we are", "sk", api.detectedCountry)
    }

    @Test fun trendingStandsInTheSearchBox() = runTest {
        html(signedIn("""<search-list type="trending" search-list='[{"id":1,"href":"/video/search?search=a","value":"a b"}]'></search-list>
            <search-list type="pornstar" search-list='[{"href":"/pornstar/x","value":"X Y","avatar":"https://ei.phncdn.com/x/1.jpg"}]'></search-list>"""))
        val t = api.trending()
        assertEquals(listOf("a b"), t.searches)
        assertEquals(ProfileCard("X Y", "/pornstar/x", "https://ei.phncdn.com/x/1.jpg"), t.performers.single())
    }

    @Test fun notInterestedAndBack() = runTest {
        html(signedIn()); json("""{"success":true}""")
        api.setNotInterested(5, true)
        sent()
        sent().let { assertEquals("/api/v1/recommended/ajax_video_not_interested", it.target); assertTrue("entityId=5" in it.body?.utf8().orEmpty()) }
        json("""{"data":{"videos":[{"id":5,"url":"/view_video.php?viewkey=6abc","name":"N","imgSrc":"https://ei.phncdn.com/x/1.jpg","actionType":2}],"creators":[]}}""")
        assertEquals(listOf(NotInterestedVideo(5, "6abc", "N", "https://ei.phncdn.com/x/1.jpg")), api.notInterestedVideos())
        assertEquals("T0KEN", sent().headers["X-Token"])
    }

    @Test fun photoSegmentsAreCombined() = runTest {
        html(signedIn("""<div class="albumTags"><a href="/albums/female-straight?search=beach">Beach</a></div><ul id="photosAlbumsSection"></ul>"""))
        runCatching { api.albums("x", AlbumSort.TOP_RATED, 1, setOf(PhotoSegment.TRANS, PhotoSegment.GAY, PhotoSegment.SOLO_FEMALE)) }
        assertEquals("/albums/female-gay-transgender?search=x&o=tr", sent().target)
        assertEquals(listOf("Beach"), AlbumListParser.tags(Jsoup.parse("""<div class="albumTags"><a href="/albums?search=beach">Beach</a><a href="/albums?search=beach">beach</a></div>""")))
    }

    @Test fun pornstarFilters() = runTest {
        html(signedIn("<ul id=\"popularPornstars\"></ul>"))
        val f = PerformerFilters(sort = PerformerSort.MOST_VIEWED, period = PerformerPeriod.WEEK, ethnicity = PerformerEthnicity.MIDDLE_EASTERN, cup = PerformerCup.F_AND_MORE, tattoos = false)
        assertEquals(3, f.active)
        api.performers(1, f)
        assertEquals("/pornstars?o=mv&t=w&ethnicity=middle%20eastern&cup=f-z&tattoos=no", sent().target.replace("+", "%20"))
    }

    @Test fun aProfilesOwnLinksWithoutPartners() {
        val doc = Jsoup.parse("""<h1 itemprop="name">N</h1><div class="infoBox" data-title="Abonnenten: 1.234.567"></div><div class="infoBox videoViews" data-title="Videoaufrufe: 9,876"></div>
            <div class="moreOfMeWrapper"><a class="externalLinkButton" href="https://track.example.org/x">More of Me</a></div>
            <ul><li><a class="js-ckeckExternalSource" href="https://example.org/me">Official Site</a></li><li><a class="js-ckeckExternalSource" href="https://x.com/me">Twitter</a></li>
            <li><a class="js-ckeckExternalSource" href="https://track.example.org/y">Shop</a></li></ul>""")
        val c = red.elevated.phmobile.extractor.parser.ChannelParser.parse(doc, "/model/n", 1)
        assertEquals(listOf("Official Site" to "https://example.org/me", "Twitter" to "https://x.com/me"), c.links.map { it.name to it.path })
        assertEquals("counts are read in any language", listOf(1_234_567L, 9_876L), listOf(c.subscriberCount, c.videoViews))
    }

    @Test fun settingsNeedTheirData() {
        assertTrue(runCatching { AccountSettingsParser.parse(Jsoup.parse("<p>x</p>"), "<p>x</p>") }.exceptionOrNull() is ExtractorException.ParseFailure)
    }
}
