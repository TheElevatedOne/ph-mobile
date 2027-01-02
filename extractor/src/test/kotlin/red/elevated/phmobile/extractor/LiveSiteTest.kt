package red.elevated.phmobile.extractor

import kotlinx.coroutines.runBlocking
import okhttp3.Cookie
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import red.elevated.phmobile.extractor.http.HttpConfig
import red.elevated.phmobile.extractor.http.HttpEngine
import red.elevated.phmobile.extractor.http.InMemoryCookieJar
import red.elevated.phmobile.extractor.model.*
import java.io.File

/**
 * Checks against the real site with a real account. Never runs by itself or in CI: it needs
 * `-PliveCookies=<file>` (tab-separated name, value, domain, path, expiry, secure, httpOnly) and
 * `-PliveStep=session|read|new|out|write|pages`. `pages` only loads the addresses of `-PliveExtra`, without the login. `new` reads the community, settings and clips, `out` goes without the login (privacy mode). `write` changes the account, one thing at a time, and takes each change back at
 * once (it only touches things that are not liked, saved or subscribed to yet, and posts nothing public).
 * Requests go one at a time with the app's own spacing. It prints counts and which fields
 * were found, never titles, names or cookie values. `-PliveDump=<dir>` keeps the pages for a closer look
 * (they hold account data: keep that directory out of the repository). `-PliveOnly=<regex>` runs only the
 * checks whose name matches.
 */
class LiveSiteTest {
    private val file = File(System.getProperty("liveCookies").orEmpty())
    private val step = System.getProperty("liveStep").orEmpty()
    private val dump = System.getProperty("liveDump").orEmpty().takeIf { it.isNotEmpty() }?.let(::File)
    private val only = System.getProperty("liveOnly").orEmpty().takeIf { it.isNotEmpty() }?.let(::Regex)
    private val jar = InMemoryCookieJar()
    private lateinit var api: PornhubApi
    private var label = "start"
    private var requests = 0
    private val problems = mutableListOf<String>()

    @Before fun setUp() {
        assumeTrue(file.isFile)
        jar.replaceAll(file.readLines().filter { it.isNotBlank() }.map { line ->
            val f = line.split('\t')
            val expiry = f[4].toLong()
            Cookie.Builder().name(f[0]).value(f[1]).domain(f[2].removePrefix(".")).path(f[3])
                .expiresAt(if (expiry > 100_000_000_000) expiry else expiry * 1000)
                .apply { if (f[5] == "1") secure(); if (f[6] == "1") httpOnly() }.build()
        })
        val base = OkHttpClient.Builder().addInterceptor { chain ->
            val r = chain.proceed(chain.request())
            val body = r.peekBody(20_000_000).string()
            requests++
            dump?.let { d -> d.mkdirs(); File(d, "%03d-%s-%d.body".format(requests, label.replace(Regex("[^A-Za-z0-9]+"), "_"), r.code)).writeText(body) }
            r
        }.build()
        val ua = System.getProperty("liveUserAgent").orEmpty().ifEmpty { HttpConfig.DEFAULT_USER_AGENT }
        api = PornhubApi(HttpEngine(jar, HttpConfig(userAgent = ua, maxRetries = 0), base))
    }

    private fun <T> check(name: String, describe: (T) -> String, block: suspend () -> T): T? {
        if (step != "write" && only != null && name != "current user" && !only.containsMatchIn(name)) return null
        label = name
        val start = System.nanoTime()
        return runCatching { runBlocking { block() } }.onSuccess {
            println("ok   %-34s %s (%d ms)".format(name, describe(it), (System.nanoTime() - start) / 1_000_000))
        }.onFailure {
            problems += name
            println("FAIL %-34s %s: %s".format(name, it.javaClass.simpleName, it.message?.replace(Regex("(token|username|user)=[^& ]*"), "$1=…")?.take(140)))
        }.getOrNull()
    }

    private fun shorts(p: ShortsPage) = "${p.items.size}, offset=${p.offset}, seed=${p.seed != null}, streams=${p.items.count { it.streams.isNotEmpty() }}, uploader=${p.items.count { it.uploaderId != null }}, tags=${p.items.count { it.tags.isNotEmpty() }}"
    private fun videos(p: Page<VideoSummary>) = with(p.items) {
        "$size videos, next=${p.nextPage}, no id=${count { it.id == null }}, thumb=${count { it.thumbnailUrl != null }}, " +
            "length=${count { it.durationSeconds != null }}, views=${count { it.views != null }}, uploader=${count { it.uploader != null }}, preview=${count { it.previewUrl != null }}"
    }

    @Test fun session() {
        assumeTrue(step == "session")
        val user = check<CurrentUser>("current user", { "signed in, profile path ${if (it.profilePath.startsWith("/users/")) "ok" else "odd"}" }) { api.currentUser() }
        println("requests: $requests")
        org.junit.Assert.assertNotNull("the site did not accept the session", user)
    }

    @Test fun read() {
        assumeTrue(step == "read")
        val user = check<CurrentUser>("current user", { "signed in" }) { api.currentUser() } ?: return
        val name = user.username

        val home = check("home", ::videos) { api.home() }
        check("home 2", ::videos) { api.home(2) }
        check("recommended", ::videos) { api.recommended() }
        check("browse hottest", ::videos) { api.browse(BrowseFilters(sort = BrowseSort.HOTTEST)) }
        check("browse filters", ::videos) { api.browse(BrowseFilters(sort = BrowseSort.MOST_VIEWED, period = Period.WEEK, production = Production.HOMEMADE, minDuration = 20)) }
        val cats = check<List<FilterCategory>>("filter categories", { "${it.size}" }) { api.filterCategories() }.orEmpty()
        if (cats.size > 3) check("browse include/exclude", ::videos) { api.browse(BrowseFilters(include = cats.take(2), exclude = cats.drop(2).take(1))) }
        val categories = check<List<Category>>("categories", { l -> "${l.size}, image=${l.count { it.imageUrl != null }}, count=${l.count { it.videoCount != null }}" }) { api.categories() }.orEmpty()
        categories.firstOrNull()?.let { c -> check("category videos", ::videos) { api.categoryVideos(c.path) } }
        check("search", ::videos) { api.search("massage") }
        check("search 2 + filters", ::videos) { api.search("massage", SearchFilters(sort = SearchSort.MOST_RECENT, minDuration = 10), 2) }
        check<Suggestions>("suggestions", { "${it.queries.size} queries, ${it.models.size} models" }) { api.suggestions("mass") }

        val people = check<Page<Performer>>("pornstars", { p -> "${p.items.size}, next=${p.nextPage}, image=${p.items.count { it.imageUrl != null }}" }) { api.performers() }
        fun channel(c: Channel) = "id=${c.id != null}, sub=${c.subscription != null}, avatar=${c.avatarUrl != null}, about=${c.about != null}, facts=${c.facts.size}, subs=${c.subscriberCount != null}; " +
            (c.videos?.let(::videos) ?: "no videos")
        people?.items?.firstOrNull { it.path.startsWith("/pornstar/") }?.path?.let { p ->
            check("pornstar", ::channel) { api.performer(p) }
            check("pornstar top rated 2", ::channel) { api.performer(p, 2, ChannelSort.TOP_RATED) }
            check("pornstar uploads", ::videos) { api.profileUploads(p) }
            check<Page<GifSummary>>("pornstar GIFs", { "${it.items.size}, next=${it.nextPage}" }) { api.profileGifs(p) }
            check<List<StreamItem>>("pornstar activity", { "${it.size}" }) { api.profileStream(p) }
            check<List<Achievement>>("pornstar achievements", { "${it.size}" }) { api.profileAchievements(p) }
        }
        val channels = check<Page<ChannelSummary>>("channels", { p -> "${p.items.size}, next=${p.nextPage}, image=${p.items.count { it.imageUrl != null }}" }) { api.channels() }
        channels?.items?.firstOrNull()?.path?.let { p -> check("channel", ::channel) { api.channel(p) }; check("channel most viewed 2", ::channel) { api.channel(p, ChannelSort.MOST_VIEWED, 2) } }

        val key = home?.items?.firstOrNull { it.uploader?.path?.startsWith("/model/") == true }?.viewKey ?: home?.items?.firstOrNull()?.viewKey
        val video = key?.let { k ->
            check<VideoDetail>("video page", { v -> "streams=${v.streams.map { it.height }}, progressive=${v.progressiveSource != null}, likes=${v.likes != null}, uploader=${v.uploader?.type}, avatar=${v.uploaderAvatar != null}, " +
                "sub=${v.subscription != null}, tags=${v.tags.size}, cats=${v.categories.size}, stars=${v.pornstars.size}, comments=${v.comments.size}/${v.commentCount}, add=${v.commentAddUrl != null}, " +
                "related=${v.related.size}, recommended=${v.recommended.size}, seek=${v.seekThumbnails != null}, token=${v.actionToken != null}" }) { api.video(k) }
        }
        fun comments(l: List<Comment>) = "${l.size}, author=${l.count { it.author.isNotEmpty() }}, rate=${l.count { it.rateUrl != null }}, reply=${l.count { it.replyUrl != null }}"
        if (video != null) {
            check<List<StreamVariant>>("MP4 streams", { l -> "${l.map { it.height }}" }) { api.progressiveStreams(video) }
            check("comments newest", ::comments) { api.comments(video, false) }
            check("comments popular", ::comments) { api.comments(video, true) }
            video.uploader?.path?.takeIf { it.startsWith("/model/") }?.let { p ->
                check("model", ::channel) { api.performer(p) }
                check<Page<GifSummary>>("model GIFs", { "${it.items.size}, next=${it.nextPage}" }) { api.profileGifs(p) }
                check<List<StreamItem>>("model activity", { "${it.size}" }) { api.profileStream(p) }
                check<List<Achievement>>("model achievements", { "${it.size}" }) { api.profileAchievements(p) }
            }
        }

        check("own favourites", ::videos) { api.favorites(name) }?.nextPage?.let { check("own favourites 2", ::videos) { api.favorites(name, it) } }
        check("own liked", ::videos) { api.likedVideos() }?.nextPage?.let { check("own liked 2", ::videos) { api.likedVideos(it) } }
        check("own watch later", ::videos) { api.watchLaterVideos() }
        check("own subscriptions feed", ::videos) { api.subscriptionFeed() }?.nextPage?.let { check("own subscriptions feed 2", ::videos) { api.subscriptionFeed(it) } }
        val lists = check<List<Playlist>>("own playlists", { l -> "${l.size}, counts=${l.map { it.videoCount }}, private=${l.count { it.isPrivate }}" }) { api.playlists(name) }.orEmpty()
        lists.maxByOrNull { it.videoCount ?: 0 }?.let { l -> check("own largest playlist", ::videos) { api.playlistVideos(l.id) }?.nextPage?.let { n -> check("own largest playlist 2", ::videos) { api.playlistVideos(l.id, n) } } }
        SubscriptionKind.entries.forEach { k -> check<List<ProfileCard>>("own subscriptions ${k.label}", { "${it.size}" }) { api.userSubscriptions("/users/$name", k) } }
        SubscriptionSort.entries.forEach { o -> check<List<ProfileCard>>("own subscriptions $o", { "${it.size}" }) { api.userSubscriptions("/users/$name", o.kind, o) } }
        fun cards(p: Page<PlaylistCard>) = "${p.items.size}, next=${p.nextPage}, count=${p.items.count { it.videoCount != null }}, thumb=${p.items.count { it.thumbnailUrl != null }}"
        check("own favourite playlists", ::cards) { api.favouritePlaylists(name) }
        check<Page<PhotoSummary>>("own favourite photos", { "${it.items.size}, next=${it.nextPage}" }) { api.favouritePhotos(name) }

        val publicLists = check("public playlists", ::cards) { api.publicPlaylists(PlaylistSort.DEFAULT, PlaylistPeriod.MONTH) }
        publicLists?.items?.firstOrNull { (it.videoCount ?: 0) > 60 }?.let { l -> check("long public playlist", ::videos) { api.playlistVideos(l.id) }?.nextPage?.let { n -> check("long public playlist 2 (of ${l.videoCount})", ::videos) { api.playlistVideos(l.id, n) } } }

        fun gifs(p: Page<GifSummary>) = "${p.items.size}, next=${p.nextPage}, mp4=${p.items.count { it.mp4Url != null }}"
        val gif = check("GIFs", ::gifs) { api.gifs() }?.items?.firstOrNull()
        check("GIF search", ::gifs) { api.searchGifs("dance") }
        check("GIF search, most viewed", ::gifs) { api.searchGifs("dance", 1, GifSearchSort.MOST_VIEWED) }
        check("own favourite GIFs", ::gifs) { api.favouriteGifs(name) }
        gif?.let { g -> check<GifDetail>("GIF page", { d -> "mp4=${d.mp4Url != null}, likes=${d.likes != null}, vote=${d.voteUrl != null}, fav=${d.favouriteUrl != null}, source=${d.sourceVideo != null}, related=${d.related.size}" }) { api.gif(g.id) } }
        fun albums(p: Page<AlbumSummary>) = "${p.items.size}, next=${p.nextPage}, cover=${p.items.count { it.coverUrl != null }}, count=${p.items.count { it.photoCount != null }}"
        val album = check("albums", ::albums) { api.albums() }?.items?.firstOrNull()
        check("photo search", ::albums) { api.albums("outdoor") }
        check("albums by verified members", ::albums) { api.albums(sort = AlbumSort.TOP_RATED, verified = true) }
        album?.let { a -> check<Album>("album", { d -> "${d.photos.items.size} photos, next=${d.photos.nextPage}, owner=${d.owner != null}" }) { api.album(a.id) }?.photos?.items?.firstOrNull()?.let { ph ->
            check<PhotoDetail>("photo", { d -> "image=${d.imageUrl != null}, next=${d.nextId != null}, rate=${d.rateUrl != null}, fav=${d.favouriteUrl != null}" }) { api.photo(ph.id) } } }

        val first = check("Shorts", ::shorts) { api.shorts() }
        first?.let { f -> check("Shorts next batch", { p: ShortsPage -> shorts(p) + ", repeated=${p.items.count { i -> f.items.any { it.viewKey == i.viewKey } }}" }) { api.shorts(f.offset, f.seed) } }
        first?.items?.firstNotNullOfOrNull { it.tags.firstOrNull() }?.let { t -> check("Shorts tag", ::shorts) { api.shortsByTag(t) } }

        for (seg in listOf(Segment.GAY, Segment.SAPPHIC, Segment.TRANS)) {
            api.segment = seg
            val n = seg.label
            check("$n home 2", ::videos) { api.home(2) }
            check("$n playlists", ::cards) { api.publicPlaylists(PlaylistSort.TOP_RATED, PlaylistPeriod.ALL) }
            if (seg == Segment.TRANS) continue
            check("$n recommended", ::videos) { api.recommended() }
            check("$n browse", ::videos) { api.browse(BrowseFilters(sort = BrowseSort.NEWEST)) }
            check("$n search", ::videos) { api.search("massage") }
            check<List<Category>>("$n categories", { "${it.size}" }) { api.categories() }
            check<Page<Performer>>("$n pornstars", { "${it.items.size}, next=${it.nextPage}" }) { api.performers() }
            if (seg == Segment.GAY) {
                check("$n GIFs", ::gifs) { api.gifs() }
                check("$n albums", ::albums) { api.albums() }
                check("$n Shorts", ::shorts) { api.shorts() }
            }
        }
        println("requests: $requests, failed: $problems")
    }

    /** Clips, community, messages, settings and discovery: reading only. */
    @Test fun new() {
        assumeTrue(step == "new")
        val me = check<CurrentUser>("current user", { "signed in" }) { api.currentUser() } ?: return
        fun clips(p: Page<VideoSummary>) = videos(p)
        check("clips", ::clips) { api.clips() }?.items?.firstOrNull()?.let { c -> check<VideoDetail>("clip", { "streams=${it.streams.size}, full=${it.fullVideo != null}" }) { api.video(c.viewKey) } }
        check("clips most viewed 2", ::clips) { api.clips(ClipSort.MOST_VIEWED, page = 2) }
        check<Page<*>>("my clips", { "${it.items.size}" }) { api.myClips() }
        check<HottestList>("hottest here", { "${it.country}: ${videos(it.videos)}" }) { api.hottest() }
        check<HottestList>("hottest jp 2", { "${it.country}: ${videos(it.videos)}" }) { api.hottest("jp", 2) }
        check<Trending>("trending", { "${it.searches.size} searches, ${it.performers.size} people" }) { api.trending() }
        check<String>("random video", { "key of ${it.length}" }) { api.randomVideo() }
        check<Boolean>("personalized", { "$it" }) { api.personalizedRecommendations() }
        check("recommended newest", ::videos) { api.recommended(1, newest = true) }
        check<List<*>>("not interested", { "${it.size}" }) { api.notInterestedVideos() }
        SpecialList.entries.forEach { l -> check("list ${l.path}", ::videos) { api.categoryVideos(l.path) } }
        check("spoken Czech", ::videos) { api.categoryVideos(SpokenLanguage.CZECH.path) }
        fun people(p: Page<Performer>) = "${p.items.size}, next=${p.nextPage}, no image=${p.items.count { it.imageUrl == null }}"
        val star = check("pornstar search", ::people) { api.searchPerformers("lana") }?.items?.maxByOrNull { it.videoCountText?.filter(Char::isDigit)?.toLongOrNull() ?: 0 }
        check("pornstar search, most viewed 2", ::people) { api.searchPerformers("lana", PerformerSearchSort.MOST_VIEWED, 2) }
        star?.let { s -> check("co-stars", ::people) { api.coStars(s.path) }; check("clips by members", ::clips) { api.communityClips(s.path) } }
        check<Page<ChannelSummary>>("channel search", { "${it.items.size}, next=${it.nextPage}" }) { api.searchChannels("studio", ChannelSearchSort.SUBSCRIBERS) }
        check<Page<VideoSummary>>("related searches", { "${it.related.size}" }) { api.search("massage") }
        val list = check("public playlist", { p: PlaylistCard? -> "${p != null}" }) { api.publicPlaylists(PlaylistSort.DEFAULT, PlaylistPeriod.ALL).items.firstOrNull() }
        list?.let { p ->
            check("its details", { d: PlaylistDetail -> "owner=${d.owner != null}, own=${d.isOwn}, tags=${d.tags.size}, rating=${d.ratingPercent}, views=${d.views}" }) { api.playlistDetail(p.id) }
            check("its comments", { l: List<Comment> -> "${l.size}, votes=${l.count { it.rateUrl != null }}, replies=${l.count { it.replyUrl != null }}" }) { api.commentsOn(CommentOn.PLAYLIST, p.id, true) }
        }
        check("comments on a GIF", { l: List<Comment> -> "${l.size}, type=${l.firstOrNull()?.type}" }) { api.gifs(GifSort.MOST_VIEWED).items.first().let { api.commentsOn(CommentOn.GIF, it.id, true) } }
        check("comments on a photo", { l: List<Comment> -> "${l.size}, type=${l.firstOrNull()?.type}" }) { api.albums(sort = AlbumSort.MOST_VIEWED).items.first().let { api.album(it.id).photos.items.first() }.let { api.commentsOn(CommentOn.PHOTO, it.id, false) } }
        for (o in FavouriteSort.entries) check("favourites $o", ::videos) { api.favorites(me.username, 1, o) }
        for (o in FavouritePlaylistSort.entries) check("favourite playlists $o", { p: Page<PlaylistCard> -> "${p.items.size}" }) { api.favouritePlaylists(me.username, 1, o) }
        api.segment = Segment.SAPPHIC
        check("sapphic Shorts", ::shorts) { api.shorts() }?.let { f -> check("sapphic Shorts, next", ::shorts) { api.shorts(f.offset, f.seed) } }
        api.segment = Segment.STRAIGHT
        check<Page<Performer>>("pornstars, red hair", { "${it.items.size}, next=${it.nextPage}" }) { api.performers(1, PerformerFilters(hair = PerformerHair.RED, tattoos = true)) }
        check<List<String>>("album tags", { "${it.size}" }) { api.albumTags() }
        check<Page<AlbumSummary>>("albums gay+male", { "${it.items.size}, next=${it.nextPage}" }) { api.albums(null, AlbumSort.TOP_RATED, 1, setOf(PhotoSegment.GAY, PhotoSegment.SOLO_MALE)) }
        fun feed(p: Page<FeedItem>) = "${p.items.size}, next=${p.nextPage}, " + p.items.groupingBy { it.kind }.eachCount()
        check("feed", ::feed) { api.feed() }
        check("feed posts 2", ::feed) { api.feed(FeedSection.POSTS, 2) }
        check("community", ::feed) { api.community() }?.items?.firstOrNull()?.author?.path?.let { p -> check("member feed", ::feed) { api.memberFeed(p) } }
        check("community albums 2", ::feed) { api.community(CommunityFilters(content = CommunityContent.PHOTOS), 2) }
        check<Page<ProfileCard>>("members", { "${it.items.size}, next=${it.nextPage}" }) { api.searchMembers(MemberFilters(name = "anna")) }
        MemberList.entries.forEach { l -> check<Page<ProfileCard>>("members ${l.path.substringAfterLast('/')}", { "${it.items.size}, next=${it.nextPage}" }) { api.memberList(l) } }
        check<Inbox>("inbox", { "${it.conversations.size}, more=${it.hasMore}, requests=${it.requests}" }) { api.inbox() }
            ?.conversations?.firstOrNull()?.let { c -> check<ChatThread>("chat", { "${it.messages.size} messages, older=${it.hasOlder}, can write=${it.canReply}" }) { api.chat(c) } }
        check<List<*>>("message requests", { "${it.size}" }) { api.messageRequests() }
        check<List<*>>("notifications", { "${it.size}" }) { api.notifications() }
        check<AccountSettings>("account settings", { "${it.emails.size} emails, ${it.privacy.size} privacy, ${it.sessions.size} sessions, ${it.blocked.size} blocked" }) { api.accountSettings() }
        check<List<Contest>>("contests", { "${it.size}" }) { api.contests() }?.firstOrNull()?.let { c -> check<Page<ContestEntry>>("contest entries", { "${it.items.size}, next=${it.nextPage}" }) { api.contestEntries(c) } }
        check<HallOfFame>("hall of fame", { "${it.people.size} people, ${it.videos.size} videos" }) { api.hallOfFame() }
        check<Page<StreamItem>>("own stream", { "" }) { Page(api.profileStream(me.profilePath), 1, null) }
        for (l in listOf(SiteLanguage.CZECH, SiteLanguage.ARABIC, SiteLanguage.JAPANESE)) {
            api.language = l
            check("${l.code} home", ::videos) { api.home() }?.items?.firstOrNull()?.let { v -> check<VideoDetail>("${l.code} video", { "streams=${it.streams.size}, tags=${it.tags.size}, cats=${it.categories.size}, add=${it.commentAddUrl != null}" }) { api.video(v.viewKey) } }
            check<List<Category>>("${l.code} categories", { c -> "${c.size}, count=${c.count { it.videoCount != null }}" }) { api.categories() }
            check("${l.code} search", ::videos) { api.search("massage") }
            check<Page<Performer>>("${l.code} pornstars", { "${it.items.size}, next=${it.nextPage}" }) { api.performers() }
        }
        println("requests: $requests, failed: $problems")
    }

    /** What privacy mode asks for: the same client without a login. */
    @Test fun out() {
        assumeTrue(step == "out")
        val base = OkHttpClient.Builder().addInterceptor { c -> c.proceed(c.request()).also { r -> requests++; if (r.code != 200) println("     ${r.code} ${r.request.url.encodedPath} ${r.header("Server")}") } }.build()
        val ua = System.getProperty("liveUserAgent").orEmpty().ifEmpty { HttpConfig.DEFAULT_USER_AGENT }
        api = PornhubApi(HttpEngine(InMemoryCookieJar(), HttpConfig(userAgent = ua, maxRetries = 0), base), SiteConfig(requireLogin = false))
        val home = check("home", ::videos) { api.home() }
        check("home 2", ::videos) { api.home(2) }
        home?.items?.firstOrNull()?.let { v -> check<VideoDetail>("video", { "streams=${it.streams.map { s -> s.height }}, comments=${it.comments.size}, related=${it.related.size}" }) { api.video(v.viewKey) }
            ?.let { d ->
                check<List<StreamVariant>>("MP4 streams", { l -> "${l.map { it.height }}" }) { api.progressiveStreams(d) }
            } }
        check<HottestList>("hottest here", { "${it.country}: ${videos(it.videos)}" }) { api.hottest() }
        check("browse", ::videos) { api.browse(BrowseFilters(sort = BrowseSort.MOST_VIEWED)) }
        // A video everybody has seen has comments, a new one may have none.
        check("most viewed ever", ::videos) { api.browse(BrowseFilters(sort = BrowseSort.MOST_VIEWED, period = Period.ALL)) }?.items?.firstOrNull()?.let { v ->
            check<VideoDetail>("old video", { "comments=${it.comments.size}/${it.commentCount}" }) { api.video(v.viewKey) }
                ?.let { d -> check<List<Comment>>("comments", { l -> "${l.size}" }) { api.comments(d, true) } }
        }
        check("search", ::videos) { api.search("massage") }
        check<List<Category>>("categories", { "${it.size}" }) { api.categories() }
        check("category", ::videos) { api.categoryVideos("/categories/teen") }
        check<Page<Performer>>("pornstars", { "${it.items.size}, next=${it.nextPage}" }) { api.performers() }
            ?.items?.firstOrNull()?.let { p -> check<Channel>("pornstar", { "videos=${it.videos?.items?.size}" }) { api.performer(p.path) } }
        check<Page<ChannelSummary>>("channels", { "${it.items.size}, next=${it.nextPage}" }) { api.channels() }?.items?.firstOrNull()?.let { c -> check<Channel>("channel", { "videos=${it.videos?.items?.size}" }) { api.channel(c.path) } }
        check<Page<PlaylistCard>>("playlists", { "${it.items.size}, next=${it.nextPage}" }) { api.publicPlaylists(PlaylistSort.DEFAULT, PlaylistPeriod.MONTH) }?.items?.firstOrNull()?.let { l -> check("playlist", ::videos) { api.playlistVideos(l.id) } }
        check<Page<GifSummary>>("GIFs", { "${it.items.size}, next=${it.nextPage}" }) { api.gifs() }?.items?.firstOrNull()?.let { g -> check<GifDetail>("GIF", { "mp4=${it.mp4Url != null}" }) { api.gif(g.id) } }
        check<Page<AlbumSummary>>("albums", { "${it.items.size}, next=${it.nextPage}" }) { api.albums() }?.items?.firstOrNull()?.let { a -> check<Album>("album", { "${it.photos.items.size}" }) { api.album(a.id) } }
        check<ShortsPage>("Shorts", { "${it.items.size}, streams=${it.items.count { i -> i.streams.isNotEmpty() }}" }) { api.shorts() }?.let { f -> check<ShortsPage>("Shorts 2", { "${it.items.size}" }) { api.shorts(f.offset, f.seed) } }
        check("clips", ::videos) { api.clips() }
        for (seg in listOf(Segment.GAY, Segment.SAPPHIC, Segment.TRANS)) { api.segment = seg; check("${seg.label} home", ::videos) { api.home() }; check("${seg.label} home 2", ::videos) { api.home(2) }; check("${seg.label} search", ::videos) { api.search("massage") } }
        println("requests: $requests, failed: $problems")
    }

    /**
     * Shorts tag feeds without a login: `-PliveExtra=segment:slug:type,…` (STRAIGHT:big-dick:tag). Prints how many Shorts
     * came, how many of them carry that pill, and the pills seen most. No titles.
     */
    @Test fun tags() {
        assumeTrue(step == "tags")
        val ua = System.getProperty("liveUserAgent").orEmpty().ifEmpty { HttpConfig.DEFAULT_USER_AGENT }
        val base = OkHttpClient.Builder().addInterceptor { chain ->
            val r = chain.proceed(chain.request())
            requests++
            dump?.let { d -> d.mkdirs(); File(d, "%03d-%s-%d.body".format(requests, label.replace(Regex("[^A-Za-z0-9]+"), "_"), r.code)).writeText(r.peekBody(20_000_000).string()) }
            r
        }.build()
        api = PornhubApi(HttpEngine(InMemoryCookieJar(), HttpConfig(userAgent = ua, maxRetries = 0), base), SiteConfig(requireLogin = false))
        for (probe in System.getProperty("liveExtra").orEmpty().split(',').filter { it.isNotBlank() }) {
            val (seg, slug, type) = probe.split(':').let { Triple(it[0], it.getOrElse(1) { "" }, it.getOrElse(2) { "tag" }) }
            api.segment = Segment.valueOf(seg)
            check<ShortsPage>(probe, { p ->
                val pills = p.items.flatMap { it.tags }.groupingBy { "${it.slug}/${it.type.take(1)}" }.eachCount().entries.sortedByDescending { it.value }.take(8)
                "${p.items.size} Shorts, with the pill ${p.items.count { i -> i.tags.any { it.slug.equals(slug, true) } }}, offset=${p.offset}; $pills"
            }) { if (slug.isEmpty()) api.shorts() else api.shortsByTag(ShortTag(slug, slug, type)) }
                ?.also { first ->
                    // A fourth field asks for more pages: the feed goes on from the offset and seed of the page before.
                    var page = first
                    repeat((probe.split(':').getOrNull(3)?.toIntOrNull() ?: 1) - 1) { n ->
                        val o = page.offset ?: return@repeat
                        page = check<ShortsPage>("$probe: page ${n + 2}", { "${it.items.size} Shorts, offset=${it.offset}" }) { api.shortsByTag(ShortTag(slug, slug, type), o, page.seed) } ?: return@repeat
                    }
                }
                ?.items?.firstOrNull()?.takeIf { slug.isEmpty() }?.let { first ->
                    check<red.elevated.phmobile.extractor.model.Short>("$probe: the first one alone", { "pills ${it.tags.map { t -> "${t.slug}/${t.type.take(1)}" }}" }) { api.short(first.viewKey) }
                }
        }
    }

    /**
     * Pages as they come without the login, three seconds apart, for a closer look with `-PliveDump`: `-PliveExtra` is a
     * list such as `/,/@mobile,/sitemap`. Stops at the first page the site refuses.
     */
    @Test fun pages() {
        assumeTrue(step == "pages")
        val ua = System.getProperty("liveUserAgent").orEmpty().ifEmpty { HttpConfig.DEFAULT_USER_AGENT }
        val core = SiteCore(HttpEngine(InMemoryCookieJar(), HttpConfig(userAgent = ua, maxRetries = 0, minRequestIntervalMs = 3_000)), SiteConfig(requireLogin = false))
        for (probe in System.getProperty("liveExtra").orEmpty().split(',').filter { it.isNotBlank() }) {
            val path = probe.substringBefore('@')
            check<Pair<org.jsoup.nodes.Document, String>>(probe, { (doc, body) ->
                dump?.let { d -> d.mkdirs(); File(d, probe.replace(Regex("[^A-Za-z0-9]+"), "_").trim('_').ifEmpty { "front" } + ".html").writeText(body) }
                "${body.length} characters, ended at ${doc.location().substringAfter(".com").substringBefore('?').take(40)}, ${doc.select("a[href]").size} links"
            }) { core.fetchDoc(path, probe, mobile = probe.endsWith("@mobile")) } ?: break
        }
    }

    /** What the site answers when something the app still wanted to change is gone. Makes a private playlist and deletes it. */
    @Test fun gone() {
        assumeTrue(step == "gone")
        val me = check<CurrentUser>("current user", { "signed in" }) { api.currentUser() }?.username ?: return
        val (video, second) = runBlocking { api.home().items.filter { it.id != null }.take(2).map { api.video(it.viewKey) } }
        val id = runBlocking { api.createPlaylist("test list", listOf("test", "sample"), "", true, video) }.id
        check(id > 0)
        fun tried(name: String, block: suspend () -> Any?) = println("$name → " + runBlocking { runCatching { block() } }.fold({ "went through: $it" }, { "${it.javaClass.simpleName}: ${it.message?.replace(Regex("\\d{5,}"), "#")}" }))
        runBlocking { api.deletePlaylist(id) }
        println("still listed: ${runBlocking { api.playlists(me).any { it.id == id } }}")
        tried("add to a deleted playlist") { api.addToPlaylist(id, second) }
        tried("remove from a deleted playlist") { api.removeFromPlaylist(id, second.id) }
        tried("open a deleted playlist") { api.playlistVideos(id).items.size }
        tried("open a video that doesn't exist") { api.video("ph000000000000") }
        println("listed again: ${runBlocking { api.playlists(me).any { it.id == id } }}")
    }

    // ---- Writes ----

    /** Turns something on, sees that the site shows it, turns it off again and sees that it is gone. */
    private fun toggle(name: String, isOn: suspend () -> Boolean, on: suspend () -> Unit, off: suspend () -> Unit) {
        val before = check("$name: before", { v: Boolean -> if (v) "already on, left alone" else "off" }) { isOn() } ?: return
        if (before) return
        val sent = check("$name: on", { _: Unit -> "sent" }) { on() } != null
        val shown = check("$name: on, shown by the site", { v: Boolean -> "$v" }) { isOn() }
        if (shown == false) problems += "$name (not applied)"
        // Nothing to take back: "off" for something that was never on can hit another entry of the user's list.
        if (!sent && shown == false) return
        check("$name: off", { _: Unit -> "sent" }) { off() }
        val after = check("$name: off, shown by the site", { v: Boolean -> "${!v}" }) { isOn() }
        if (after != false) { problems += "$name (NOT UNDONE)"; println("!!   $name was not taken back") }
    }

    private suspend fun counts(user: String) = listOf(
        api.favorites(user).items.size, api.likedVideos().items.size, api.watchLaterVideos().items.size, api.playlists(user).size,
        api.favouritePhotos(user).items.size, api.favouritePlaylists(user).items.size,
    ) + SubscriptionKind.entries.map { api.userSubscriptions("/users/$user", it).size }

    /** Only a private playlist of its own: made, changed in every way the app offers, deleted. */
    @Test fun playlist() {
        assumeTrue(step == "playlist")
        val me = check<CurrentUser>("current user", { "signed in" }) { api.currentUser() }?.username ?: return
        val before = check("own playlists", { l: List<Long> -> "${l.size}" }) { api.playlists(me).map { it.id } } ?: return
        val (a, b) = check("two videos", { l: List<VideoSummary> -> "${l.size}" }) { api.home(3).items.filter { it.id != null }.take(2) }?.takeIf { it.size == 2 } ?: return
        val first = check<VideoDetail>("first video", { "token=${it.actionToken != null}" }) { api.video(a.viewKey) } ?: return
        val id = check<Playlist>("create a private playlist", { "private=${it.isPrivate}" }) { api.createPlaylist("test list", listOf("test", "sample"), "", true, first) }?.id?.takeIf { it > 0 }
            ?: runBlocking { api.playlists(me).firstOrNull { it.id !in before }?.id } ?: return
        try {
            fun detail(d: PlaylistDetail) = "own=${d.isOwn}, private=${d.isPrivate}, title=${d.title}, tags=${d.tags}, text=${d.description}, owner=${d.owner != null}"
            fun size(p: Page<VideoSummary>) = "${p.items.size}"
            check("details", ::detail) { api.playlistDetail(id) }
            check("edit", { _: Unit -> "sent" }) { api.editPlaylist(id, "test list 3", listOf("test", "sample", "third"), "a note", isPrivate = true) }
            check("details after editing", ::detail) { api.playlistDetail(id) }
            check("remove the watched ones", { _: Unit -> "sent" }) { api.emptyPlaylist(id, watchedOnly = true) }
            check("videos left", ::size) { api.playlistVideos(id) }
            check("add a second video", { n: Int -> "count $n" }) { api.addToPlaylist(id, api.video(b.viewKey)) }
            check("remove all", { _: Unit -> "sent" }) { api.emptyPlaylist(id, watchedOnly = false) }
            check("videos left", ::size) { api.playlistVideos(id) }
        } finally {
            check("delete the playlist", { _: Unit -> "sent" }) { api.deletePlaylist(id) }
            if (runBlocking { api.playlists(me).map { it.id } } != before) { problems += "playlists differ (NOT DELETED)"; println("!!   the own playlists are not the same as before") }
            println("requests: $requests, failed: $problems")
        }
    }

    @Test fun write() {
        assumeTrue(step == "write")
        val me = check<CurrentUser>("current user", { "signed in" }) { api.currentUser() }?.username ?: return
        val before = check("favourites, liked, later, playlists, photos, fav. playlists, subscriptions", { l: List<Int> -> "$l" }) { counts(me) } ?: return
        val mine = runBlocking { (api.favorites(me).items + api.likedVideos().items + api.watchLaterVideos().items).map { it.viewKey }.toSet() }
        val free = check("two videos not in any of the lists", { l: List<VideoSummary> -> "${l.size}" }) { api.home(3).items.filter { it.viewKey !in mine && it.id != null }.take(2) }
        if (free == null || free.size < 2) return
        val video = check<VideoDetail>("video page", { "token=${it.actionToken != null}" }) { api.video(free[0].viewKey) } ?: return
        val second = check<VideoDetail>("second video page", { "token=${it.actionToken != null}" }) { api.video(free[1].viewKey) } ?: return
        fun List<VideoSummary>.has(v: VideoDetail) = any { it.viewKey == v.viewKey }

        toggle("not interested", { api.notInterestedVideos().any { it.id == video.id } }, { api.setNotInterested(video.id, true) }, { api.setNotInterested(video.id, false) })
        // On before: switched off and on again.
        if (check("personalized recommendations: before", { v: Boolean -> "$v" }) { api.personalizedRecommendations() } == true) {
            toggle("general recommendations", { !api.personalizedRecommendations() }, { api.setPersonalizedRecommendations(false) }, { api.setPersonalizedRecommendations(true) })
        }
        suspend fun mail() = api.accountSettings().let { a -> a to a.emails.first { it.key == "gif_comment" } }
        val mailOn = check("setting: before", { v: Boolean -> "$v" }) { mail().second.on }
        if (mailOn != null) {
            toggle("setting", { mail().second.on != mailOn }, { mail().let { (a, x) -> api.saveAccountSetting(a, x, "${!mailOn}") } }, { mail().let { (a, x) -> api.saveAccountSetting(a, x, "$mailOn") } })
        }

        toggle("like", { api.likedVideos().items.has(video) }, { api.rate(video, true) }, { api.removeLike(video.id) })
        toggle("favourite", { api.favorites(me).items.has(video) }, { check(api.setFavourite(video, true)) }, { check(!api.setFavourite(video, false)) })
        toggle("watch later", { api.watchLaterVideos().items.has(video) }, { api.addToWatchLater(video) }, { api.removeFromWatchLater(video.id) })

        // Channels, pornstars and models each have their own subscribe call.
        for ((kind, find) in listOf<Pair<String, suspend () -> String?>>(
            "channel" to { api.channels(3).items.firstOrNull()?.path },
            "pornstar" to { api.performers(3).items.firstOrNull { it.path.startsWith("/pornstar/") }?.path },
            "model" to { api.performers(3).items.firstOrNull { it.path.startsWith("/model/") }?.path },
        )) {
            val path = check("find a $kind", { p: String? -> "${p != null}" }) { find() } ?: continue
            suspend fun page() = if (kind == "channel") api.channel(path) else api.performer(path)
            toggle("subscribe to a $kind", { page().subscribed }, { api.setSubscribed(page(), true) }, { api.setSubscribed(page(), false) })
        }

        // A private playlist: create, rename, add, remove, delete.
        val made = check<Playlist>("create a private playlist", { "id=${it.id > 0}, private=${it.isPrivate}" }) { api.createPlaylist("test list", listOf("test", "sample"), "", true, video) }
        val id = made?.id?.takeIf { it > 0 } ?: runBlocking { api.playlists(me).firstOrNull { it.title == "test list" }?.id }
        if (id != null) {
            fun list(p: Playlist?) = "found=${p != null}, private=${p?.isPrivate}, videos=${p?.videoCount}, renamed=${p?.title == "test list 2"}"
            check("playlist in the list", ::list) { api.playlists(me).firstOrNull { it.id == id } }
            check("rename", { _: Unit -> "sent" }) { api.renamePlaylist(id, "test list 2") }
            check("add a second video", { n: Int -> "count $n" }) { api.addToPlaylist(id, second) }
            check("playlist after renaming and adding", ::list) { api.playlists(me).firstOrNull { it.id == id } }
            check("its videos", { p: Page<VideoSummary> -> "${p.items.size}, both=${p.items.has(video) && p.items.has(second)}" }) { api.playlistVideos(id) }
            check("its queue", { p: List<VideoSummary> -> "${p.size}" }) { api.playlistQueue(id) }
            check("remove the second video", { _: Unit -> "sent" }) { api.removeFromPlaylist(id, second.id) }
            check("its videos after removing", { p: Page<VideoSummary> -> "${p.items.size}, second gone=${!p.items.has(second)}" }) { api.playlistVideos(id) }
            check("delete the playlist", { _: Unit -> "sent" }) { api.deletePlaylist(id) }
            if (runBlocking { api.playlists(me).any { it.id == id } }) { problems += "playlist (NOT DELETED)"; println("!!   the test playlist is still there") }
        }

        check("find a GIF", { g: GifSummary? -> "${g != null}" }) { api.gifs(page = 2).items.firstOrNull() }?.let { g ->
            toggle("GIF favourite", { api.gif(g.id).isFavourite }, { api.setGifFavourite(api.gif(g.id), true) }, { api.setGifFavourite(api.gif(g.id), false) })
        }
        check("find a photo", { p: PhotoSummary? -> "${p != null}" }) { api.albums(page = 2).items.firstOrNull()?.let { api.album(it.id).photos.items.firstOrNull() } }?.let { p ->
            toggle("photo favourite", { api.favouritePhotos(me).items.any { it.id == p.id } }, { api.setPhotoFavourite(api.photo(p.id), true) }, { api.setPhotoFavourite(api.photo(p.id), false) })
        }
        check("find a playlist", { p: PlaylistCard? -> "${p != null}" }) { api.publicPlaylists(PlaylistSort.TOP_RATED, PlaylistPeriod.WEEK).items.firstOrNull() }?.let { p ->
            toggle("playlist favourite", { api.favouritePlaylists(me).items.any { it.id == p.id } }, { api.setPlaylistFavourite(p.id, true) }, { api.setPlaylistFavourite(p.id, false) })
        }
        check("find a Short", { s: red.elevated.phmobile.extractor.model.Short? -> "${s != null}" }) { api.shorts().items.firstOrNull { it.userVote == -1 && !it.isFavourite && !it.isSubscribed } }?.let { s ->
            suspend fun now() = api.short(s.viewKey)
            toggle("Short like", { now().userVote == 1 }, { api.rateShort(now(), true) }, { api.rateShort(now(), true) })
            check("Short still among the liked videos", { v: Boolean -> "$v" }) { api.likedVideos().items.any { it.viewKey == s.viewKey }.also { if (it) api.removeLike(s.videoId) } }
            toggle("Short favourite", { now().isFavourite }, { api.setShortFavourite(now(), true) }, { api.setShortFavourite(now(), false) })
            toggle("Short uploader", { now().isSubscribed }, { api.setShortUploaderSubscribed(now(), true) }, { api.setShortUploaderSubscribed(now(), false) })
        }

        val after = check("the same counts as before", { l: List<Int> -> "$l ${if (l == before) "same" else "DIFFERENT"}" }) { counts(me) }
        if (after != before) problems += "counts differ"
        println("requests: $requests, failed: $problems")
    }
}
