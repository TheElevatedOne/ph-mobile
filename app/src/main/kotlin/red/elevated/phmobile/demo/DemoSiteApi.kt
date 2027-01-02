package red.elevated.phmobile.demo

import red.elevated.phmobile.extractor.AccountSettingsApi
import red.elevated.phmobile.extractor.ClipsApi
import red.elevated.phmobile.extractor.CommunityApi
import red.elevated.phmobile.extractor.DiscoverApi
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.SiteApi
import red.elevated.phmobile.extractor.model.BrowseFilters
import red.elevated.phmobile.extractor.model.Category
import red.elevated.phmobile.extractor.model.Channel
import red.elevated.phmobile.extractor.model.ChannelSort
import red.elevated.phmobile.extractor.model.ChannelSummary
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.CurrentUser
import red.elevated.phmobile.extractor.model.LinkRef
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.Performer
import red.elevated.phmobile.extractor.model.Playlist
import red.elevated.phmobile.extractor.model.RateResult
import red.elevated.phmobile.extractor.model.SearchFilters
import red.elevated.phmobile.extractor.model.StreamFormat
import red.elevated.phmobile.extractor.model.StreamVariant
import red.elevated.phmobile.extractor.model.Subscription
import red.elevated.phmobile.extractor.model.Suggestions
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.model.VideoDetail
import red.elevated.phmobile.extractor.model.VideoSummary
import kotlinx.coroutines.delay

/**
 * Offline demo data for screenshots and UI testing (debug builds only, enabled with `--ez demo true`).
 * Neutral titles, abstract gradient thumbnails and a test-pattern video; the real site is never contacted.
 */
class DemoSiteApi private constructor(private val data: DemoData) : SiteApi, CommunityApi by DemoCommunity(data), ClipsApi by DemoClips(data),
    AccountSettingsApi by DemoAccount(data), DiscoverApi by DemoDiscover(data) {
    constructor(context: android.content.Context) : this(DemoData(context))

    private val words get() = data.words
    private val channels get() = data.channels
    private val models get() = data.models
    private fun thumb(i: Int) = data.thumb(i)
    private fun video(i: Int, seed: Int = 0) = data.video(i, seed)
    private fun page(seed: Int, page: Int) = data.page(seed, page)
    private suspend fun slow() = data.slow()

    override var segment: red.elevated.phmobile.extractor.model.Segment = red.elevated.phmobile.extractor.model.Segment.STRAIGHT

    override suspend fun home(page: Int) = slow().let { page(1, page) }
    override suspend fun subscriptionFeed(page: Int) = slow().let { page(7, page) }

    override suspend fun publicPlaylists(sort: red.elevated.phmobile.extractor.model.PlaylistSort, period: red.elevated.phmobile.extractor.model.PlaylistPeriod, page: Int) = slow().let {
        val base = (page - 1) * 12 + sort.ordinal * 100
        red.elevated.phmobile.extractor.model.Page(
            (0 until 12).map { i ->
                val n = base + i + 1
                red.elevated.phmobile.extractor.model.PlaylistCard(5000L + n, "Sample playlist #$n", thumb(n), 10 + n % 40, 1000L * (100 - i), 50L + n, listOf("Model One", "Model Two"))
            },
            page, if (page < 3) page + 1 else null,
        )
    }

    override suspend fun favouritePlaylists(username: String, page: Int, sort: red.elevated.phmobile.extractor.model.FavouritePlaylistSort) = slow().let {
        red.elevated.phmobile.extractor.model.Page(listOf(red.elevated.phmobile.extractor.model.PlaylistCard(5001L, "Sample playlist #1", thumb(1), 11, 99_000, 51)), page, null)
    }

    override suspend fun setPlaylistFavourite(playlistId: Long, favourite: Boolean) = slow().let { true }
    override suspend fun ratePlaylist(playlistId: Long, like: Boolean) = slow().let { true }
    override suspend fun recommended(page: Int, newest: Boolean) = slow().let { page(if (newest) 12 else 2, page) }
    override suspend fun channels(page: Int, sort: red.elevated.phmobile.extractor.model.ChannelListSort, letter: Char) = Page(
        (0 until 24).map {
            val byName = sort == red.elevated.phmobile.extractor.model.ChannelListSort.NAME
            val i = it + sort.ordinal * 5 + if (byName) letter.code else 0
            ChannelSummary(if (byName) "${if (letter == '#') "1" else letter.uppercase()} ${channels[i % channels.size]}" else "${channels[i % channels.size]} ${it + 1}",
                "/channels/demo$it", thumb(i), if (byName) null else (page - 1) * 24 + it + 1)
        },
        page, if (page < 3) page + 1 else null,
    )
    override suspend fun browse(filters: BrowseFilters, page: Int) =
        slow().let { page(3 + filters.sort.ordinal + (if (filters.sort.supportsPeriod) filters.period.ordinal * 5 else 0) + filters.include.sumOf { it.id } * 7 + filters.exclude.size * 13, page) }
    override suspend fun filterCategories() = listOf("Category A", "Category B", "Category C", "Category D", "Category E", "Category F", "Category G", "Category H", "Category I", "Category J")
        .mapIndexed { i, n -> red.elevated.phmobile.extractor.model.FilterCategory(i, "category-${'a' + i}", n) }
    override suspend fun categoryVideos(categoryPath: String, page: Int) = page(categoryPath.length, page)
    override var homemade = red.elevated.phmobile.extractor.model.HomemadeRule.NO_PROFESSIONALS
    override suspend fun search(query: String, filters: SearchFilters, page: Int) = slow().let {
        val found = page(query.length + 11, page).copy(related = listOf("$query at night", "$query from above", "slow $query", "$query 4k", "old $query"))
        if (filters.production != red.elevated.phmobile.extractor.model.Production.HOMEMADE) found
        else found.copy(items = found.items.filter { homemade.allows(it.uploader) })
    }
    override suspend fun searchPerformers(query: String, sort: red.elevated.phmobile.extractor.model.PerformerSearchSort, page: Int) = slow().let {
        performers(page, red.elevated.phmobile.extractor.model.PerformerFilters()).let { p -> Page(p.items.filter { query.lowercase() in it.name.lowercase() }, page, null) }
    }
    override suspend fun searchChannels(query: String, sort: red.elevated.phmobile.extractor.model.ChannelSearchSort, page: Int) = slow().let {
        channels(page, red.elevated.phmobile.extractor.model.ChannelListSort.POPULAR, 'a').let { p -> Page(p.items.filter { query.lowercase() in it.name.lowercase() }, page, null) }
    }
    override suspend fun coStars(profilePath: String, page: Int) = performers(page, red.elevated.phmobile.extractor.model.PerformerFilters())
    override suspend fun communityClips(profilePath: String, page: Int) = page(33, page)
    override suspend fun suggestions(query: String) = Suggestions(
        listOf("$query timelapse", "$query 4k", "$query compilation", "$query long"),
        listOf(LinkRef("${query.replaceFirstChar { it.uppercase() }} Model", "/model/demo")),
    )
    override suspend fun categories() = listOf("Category A", "Category B", "Category C", "Category D", "Category E", "Category F", "Category G", "Category H", "Category I", "Category J")
        .mapIndexed { i, n -> Category(i, n, "/video?c=$i", thumb(i + 3), 1000L + i * 12345) }
    override suspend fun performers(page: Int, filters: red.elevated.phmobile.extractor.model.PerformerFilters) = Page(
        (0 until 24).map { Performer("${models[it % models.size]} ${(page - 1) * 24 + it + 1}", if (it % 3 == 0) "/pornstar/demo$it" else "/model/demo$it", thumb(it + 5), it + 1, "${40 + it} Videos", "${it + 1}.2M Views", it % 3 == 0) },
        page, if (page < 3) page + 1 else null,
    )
    override suspend fun performerVideos(performerPath: String, page: Int) = page(performerPath.length + 5, page)
    override suspend fun performer(performerPath: String, page: Int, sort: ChannelSort) =
        Channel("Model Four", performerPath, 2, false, page(performerPath.length + 5, page), null, Subscription(2, false, "/x", "/y"),
            avatarUrl = thumb(5), coverUrl = thumb(10), subscriberCount = 1_334_022, videoViews = 1_842_945_865, userId = 2,
            about = "Sample profile text.", facts = listOf("Gender: Female", "Career Start: 2019"),
            links = listOf(LinkRef("Official Site", "https://example.com/"), LinkRef("Twitter", "https://example.org/")),
            sections = if (performerPath.startsWith("/users/")) setOf("/videos/recent", "/playlists", "/photos", "/subscriptions", "/stream", "/myachievements")
            else setOf("/videos/upload", "/clips", "/playlists", "/gifs", "/photos", "/stream", "/achievements"))
    override suspend fun channel(channelPath: String, sort: ChannelSort, page: Int) =
        Channel("Demo Studio", channelPath, 1, false, page(sort.ordinal + 7, page), null, Subscription(1, false, "/x", "/y"),
            avatarUrl = thumb(3), coverUrl = thumb(8), subscriberCount = 426_470, videoViews = 602_206_754)

    /** The sample video is 20 seconds long: a line every few seconds, one of them with two rows. */
    override suspend fun captions(video: VideoDetail): List<red.elevated.phmobile.extractor.model.CaptionCue> {
        delay(300)
        if (video.captions == null) return emptyList()
        return listOf("The sun comes up." to 0, "Clouds pass over the hills." to 4, "Boats leave the harbor,\nand the gulls follow them." to 9, "The city lights go on." to 14)
            .map { (text, at) -> red.elevated.phmobile.extractor.model.CaptionCue(at * 1000L + 300, at * 1000L + 3_800, text) }
    }

    override suspend fun video(viewKey: String): VideoDetail {
        delay(400)
        val clip = red.elevated.phmobile.extractor.model.isClipKey(viewKey)
        val n = if (clip) 4 else viewKey.removePrefix("demo").toIntOrNull() ?: 0
        val s = video(n)
        val vertical = n % 5 == 4
        return VideoDetail(
            id = s.id!!, viewKey = viewKey, title = s.title, durationSeconds = if (vertical) 12 else 20,
            views = s.views, likes = 812 + n, dislikes = 37, addedText = if (n % 11 == 0) "1 day ago" else "${n % 11 + 1} days ago", uploadDate = "2026-10-0${n % 9 + 1}T12:00:00+00:00",
            thumbnailUrl = s.thumbnailUrl, uploader = s.uploader, commentAddUrl = "/demo/comment?token=t",
            categories = listOf(LinkRef("Category A", "/video?c=0"), LinkRef("Category C", "/video?c=2")),
            tags = listOf(LinkRef("timelapse", "/video/search?search=timelapse"), LinkRef("4k", "/video/search?search=4k"), LinkRef("nature", "/video/search?search=nature")),
            pornstars = listOf(LinkRef("Model One", "/model/demo1"), LinkRef("Model Two", "/model/demo2"), LinkRef("Star Three", "/pornstar/demo3")),
            streams = listOf(StreamVariant(StreamFormat.MP4, if (vertical) 720 else 720, if (vertical) 720 else 1280, if (vertical) "asset:///demo_vertical.mp4" else "asset:///demo.mp4", true)),
            streamsExpireAt = null, isVertical = vertical, width = if (vertical) 720 else 1280, height = if (vertical) 1280 else 720,
            seekThumbnails = null, isFavourite = n % 4 == 0, commentCount = 4,
            comments = listOf(
                Comment("viewer_one", "/users/viewer_one", "2 days ago", "Great colors in this one.", 12, id = "c0", rateUrl = "/r?token=t", replyUrl = "/a?token=t"),
                Comment("someone", null, "5 days ago", "The pacing is perfect. Another good one: https://www.pornhub.com/view_video.php?viewkey=demo7", 4, id = "c1", rateUrl = "/r?token=t", replyUrl = "/a?token=t"),
                Comment("demo_user", null, "1 week ago", "Saved to my playlist.", 1, id = "c2", rateUrl = "/r?token=t", replyUrl = "/a?token=t"),
                Comment("tester", null, "2 weeks ago", "Works fine in the mini player too.", 0, id = "c3", rateUrl = "/r?token=t", replyUrl = "/a?token=t"),
            ),
            related = (1..10).map { video(n + it, 3) }, recommended = if (n % 2 == 0) (11..20).map { video(n + it, 5) } else emptyList(),
            captions = if (clip || vertical || n % 2 != 0) null else red.elevated.phmobile.extractor.model.CaptionTrack("/demo/captions"),
            inPlaylists = (1L..4L).map { p -> red.elevated.phmobile.extractor.model.PlaylistCard(p, "Sample playlist #$p", thumb((n + p).toInt()), 10 + p.toInt(), 100_000 / p, 50 + p, owner = "Member $p") },
            actionToken = "demo", uploaderAvatar = thumb(n + 7), subscription = Subscription(1, n % 2 == 0, "/x", "/y"),
            fullVideo = if (clip) LinkRef(s.title, "/view_video.php?viewkey=demo$n") else null,
            marks = if (clip || n % 3 == 2) emptyList() else listOf("Sunrise" to 0, "Clouds" to 4, "Harbor" to 9, "City lights" to 14).map { (name, at) -> red.elevated.phmobile.extractor.model.ActionMark(name, at) },
            vr = if (clip || n % 7 != 3) null else red.elevated.phmobile.extractor.model.VrFormat(180, red.elevated.phmobile.extractor.model.VrFormat.Eyes.LEFT_RIGHT),
            hotspots = if (clip) emptyList() else List(60) { (4_000 + 2_000 * kotlin.math.sin(it / 6.0 + n) + 1_500 * kotlin.math.sin(it / 2.3)).toInt() },
            languages = if (n % 3 == 0) listOf(red.elevated.phmobile.extractor.model.SpokenLanguage.ENGLISH, red.elevated.phmobile.extractor.model.SpokenLanguage.CZECH) else emptyList(),
            clipSource = if (clip) null else red.elevated.phmobile.extractor.model.ClipSource(s.id ?: 0, s.title, if (vertical) 12 else 20, vertical, 0.0, "demo"),
        )
    }

    override suspend fun progressiveStreams(video: VideoDetail) = video.streams
    override suspend fun comments(video: VideoDetail, popular: Boolean) = if (popular) video.comments else video.comments.reversed()
    override suspend fun rate(video: VideoDetail, like: Boolean) = RateResult((video.likes ?: 0) + if (like) 1 else 0, (video.dislikes ?: 0) + if (like) 0 else 1, "Thanks!")
    override suspend fun currentUser() = CurrentUser("demo_user", "/users/demo_user")
    override suspend fun favorites(username: String, page: Int, sort: red.elevated.phmobile.extractor.model.FavouriteSort) = page(21 + sort.ordinal, page)
    override suspend fun likedVideos(page: Int) = page(22, page)
    override suspend fun removeLike(videoId: Long) = Unit
    override suspend fun forgetWatched(viewKey: String) = Unit
    override suspend fun profileGifs(profilePath: String, page: Int) = gifs(red.elevated.phmobile.extractor.model.GifSort.NEWEST, page)
    override suspend fun profileUploads(profilePath: String, page: Int) = page(31, page)
    override suspend fun profileStream(profilePath: String) = listOf(
        red.elevated.phmobile.extractor.model.StreamItem("Demo uploaded 2 new videos! 3 days ago", page(33, 1).items.take(2), emptyList()),
        red.elevated.phmobile.extractor.model.StreamItem("Demo subscribed to 1 pornstars 1 week ago", emptyList(),
            listOf(red.elevated.phmobile.extractor.model.ProfileCard("Model Four", "/model/model-four", thumb(5)))),
    )
    override suspend fun profileAchievements(profilePath: String) = listOf(
        red.elevated.phmobile.extractor.model.Achievement("10 year old account", "Your account is 10 years old", "100%"),
        red.elevated.phmobile.extractor.model.Achievement("The Squire", "Upload 10 videos", "40%"),
    )
    override suspend fun userPlaylists(profilePath: String) = playlists("demo")
    override suspend fun profileClips(profilePath: String, page: Int) = Page((0 until 8).map { video(it, 34).copy(viewKey = "p000000${it}a", title = "Clip ${it + 1} of a sample video") }, 1, null)
    override suspend fun profileAlbums(profilePath: String, page: Int) = albums(null, red.elevated.phmobile.extractor.model.AlbumSort.FEATURED, page)
    override suspend fun recentlyWatched(username: String, page: Int, search: String) = page(35, page)
    override suspend fun uploaderShorts(userId: Long, channel: Boolean) = slow().let { (0 until 9).map { i -> shortItem(i).let { VideoSummary(null, it.viewKey, it.title, it.posterUrl, null, 20 + i, null, null) } } }
    override suspend fun playlistQueue(playlistId: Long) = (0 until 33).map { video(it, 30 + playlistId.toInt()) }
    override suspend fun shortComments(short: red.elevated.phmobile.extractor.model.Short, popular: Boolean) = comments(video("demo1"), popular)
    override suspend fun short(viewKey: String) = slow().let { shortItem(viewKey.removePrefix("short").toIntOrNull() ?: 0) }
    override suspend fun userSubscriptions(profilePath: String, kind: red.elevated.phmobile.extractor.model.SubscriptionKind, sort: red.elevated.phmobile.extractor.model.SubscriptionSort?) =
        (1..6).map { red.elevated.phmobile.extractor.model.ProfileCard("${kind.label} $it", if (kind == red.elevated.phmobile.extractor.model.SubscriptionKind.CHANNELS) "/channels/demo-$it" else "/model/demo-$it", thumb(it)) }
    override suspend fun postComment(video: VideoDetail, text: String, replyTo: red.elevated.phmobile.extractor.model.Comment?) =
        red.elevated.phmobile.extractor.model.Comment("You", null, "now", text, 0, id = "demo-${System.nanoTime()}", rateUrl = "/x?token=t", deleteUrl = "/d?token=t")
    override suspend fun rateComment(comment: red.elevated.phmobile.extractor.model.Comment, like: Boolean) = Unit
    override suspend fun deleteComment(comment: red.elevated.phmobile.extractor.model.Comment) = Unit
    override suspend fun reportComment(comment: red.elevated.phmobile.extractor.model.Comment, reason: red.elevated.phmobile.extractor.model.CommentReport) = Unit
    override suspend fun setFavourite(video: VideoDetail, favourite: Boolean) = favourite
    override suspend fun addToWatchLater(video: VideoDetail) = 7
    override suspend fun addToWatchLater(videoId: Long, viewKey: String) = 7
    override suspend fun setSubscribed(channel: Channel, subscribed: Boolean) = if (subscribed) "Subscription added." else "Subscription removed."
    override suspend fun setSubscribed(subscription: Subscription, subscribed: Boolean, referer: String) = if (subscribed) "Subscription added." else "Subscription removed."
    override suspend fun watchLaterVideos() = Page((0 until 7).map { video(it, 23) }, 1, null)
    override suspend fun playlists(username: String) = listOf(
        Playlist(1, "Evening favorites", 24, thumb(2), isPrivate = true),
        Playlist(2, "Timelapses", 11, thumb(6), isPrivate = false),
        Playlist(3, "Watch again", 5, thumb(9), isPrivate = true),
    )
    override suspend fun playlistVideos(playlistId: Long, page: Int) =
        Page((0 until 11).map { video((page - 1) * 11 + it, 30 + playlistId.toInt()) }, page, if (page < 3) page + 1 else null)
    override suspend fun createPlaylist(title: String, tags: List<String>, description: String, isPrivate: Boolean, firstVideo: VideoDetail) = Playlist(9, title, 1, firstVideo.thumbnailUrl, isPrivate)
    override suspend fun addToPlaylist(playlistId: Long, video: VideoDetail) = 2
    override suspend fun renamePlaylist(playlistId: Long, title: String) = Unit
    override suspend fun playlistDetail(playlistId: Long) = red.elevated.phmobile.extractor.model.PlaylistDetail(playlistId, null,
        red.elevated.phmobile.extractor.model.UploaderRef("Member $playlistId", "/users/member$playlistId", red.elevated.phmobile.extractor.model.UploaderType.USER), 12_400, 94,
        listOf("nature", "timelapse", "calm"), "Everything I like to watch in the evening, mostly slow landscapes with quiet sound.", isOwn = playlistId < 1000, isPrivate = playlistId == 1L)
    override suspend fun editPlaylist(playlistId: Long, title: String, tags: List<String>, description: String, isPrivate: Boolean) = Unit
    override suspend fun emptyPlaylist(playlistId: Long, watchedOnly: Boolean) = Unit
    override suspend fun removeWatchedFromWatchLater() = Unit
    override suspend fun commentsOn(on: red.elevated.phmobile.extractor.model.CommentOn, id: Long, popular: Boolean) = comments(video("demo1"), popular)
    override suspend fun postCommentOn(on: red.elevated.phmobile.extractor.model.CommentOn, id: Long, text: String, replyTo: red.elevated.phmobile.extractor.model.Comment?) =
        postComment(video("demo1"), text, replyTo)
    override suspend fun deletePlaylist(playlistId: Long) = Unit
    override suspend fun removeFromWatchLater(videoId: Long) = Unit
    override suspend fun removeFromPlaylist(playlistId: Long, videoId: Long) = Unit
    override suspend fun login(email: String, password: String) = red.elevated.phmobile.extractor.parser.LoginResult.Success("demo")
    override suspend fun logout() = Unit

    // ---- GIFs / Photos / Shorts (demo) ----
    private fun gifItem(n: Int) = red.elevated.phmobile.extractor.model.GifSummary(
        5000L + n, "${words[n % words.size]} loop #${n + 1}", thumb(n), "asset:///demo.mp4", null,
    )
    override suspend fun gifs(sort: red.elevated.phmobile.extractor.model.GifSort, page: Int, period: red.elevated.phmobile.extractor.model.Period) =
        Page((0 until 24).map { gifItem((page - 1) * 24 + it + sort.ordinal * 5 + if (sort.supportsPeriod) period.ordinal * 3 else 0) }, page, if (page < 3) page + 1 else null).also { delay(300) }
    override suspend fun searchGifs(query: String, page: Int, sort: red.elevated.phmobile.extractor.model.GifSearchSort, period: red.elevated.phmobile.extractor.model.Period) =
        Page((0 until 12).map { gifItem(it + query.length + sort.ordinal * 5 + if (sort.supportsPeriod) period.ordinal * 3 else 0) }, page, null).also { delay(300) }
    override suspend fun favouriteGifs(username: String, page: Int) = Page((0 until 7).map { gifItem(it * 3) }, 1, null)
    override suspend fun gif(id: Long): red.elevated.phmobile.extractor.model.GifDetail {
        delay(300)
        val n = (id - 5000).toInt().coerceAtLeast(0)
        return red.elevated.phmobile.extractor.model.GifDetail(
            id, gifItem(n).title, thumb(n), "asset:///demo.mp4", null, 12_345L + n, 92, 48, 4, "1 week ago",
            LinkRef("${words[n % words.size]} — sample video #${n + 1}", "/view_video.php?viewkey=demo$n"), "2:05",
            listOf(LinkRef("sunset", "sunset"), LinkRef("ocean", "ocean")),
            UploaderRef("Demo Uploader", "/users/demo", UploaderType.USER), false, "/demo/rate", "/demo/fav",
            (1..8).map { gifItem(n + it) }, gifUrl = thumb(n),
        )
    }
    override suspend fun rateGif(gif: red.elevated.phmobile.extractor.model.GifDetail, like: Boolean) =
        RateResult((gif.likes ?: 0) + if (like) 1 else 0, (gif.dislikes ?: 0) + if (like) 0 else 1, "Success!")
    override suspend fun setGifFavourite(gif: red.elevated.phmobile.extractor.model.GifDetail, favourite: Boolean) = favourite

    override suspend fun albums(query: String?, sort: red.elevated.phmobile.extractor.model.AlbumSort, page: Int, segments: Set<red.elevated.phmobile.extractor.model.PhotoSegment>, verified: Boolean) = Page(
        (0 until 18).map { i ->
            val n = (page - 1) * 18 + i + sort.ordinal * 3 + (query?.length ?: 0) + segments.sumOf { it.ordinal } + if (verified) 11 else 0
            red.elevated.phmobile.extractor.model.AlbumSummary(7000L + n, "${words[n % words.size]} album", thumb(n), 3 + n % 20, 80 + n % 20)
        }, page, if (page < 3) page + 1 else null,
    ).also { delay(300) }
    override suspend fun albumTags() = words.map { it.lowercase() }
    private fun photoItem(album: Long, i: Int) = red.elevated.phmobile.extractor.model.PhotoSummary(album * 100 + i, thumb(i + album.toInt()), 90, 400L + i)
    override suspend fun album(id: Long, page: Int): red.elevated.phmobile.extractor.model.Album {
        delay(300)
        val n = (id - 7000).toInt().coerceAtLeast(0)
        return red.elevated.phmobile.extractor.model.Album(
            id, "${words[n % words.size]} album", UploaderRef(models[n % models.size], "/model/demo$n", UploaderType.MODEL, true),
            95, 14_006L, listOf(LinkRef("sunset", "sunset")), Page((0 until 3 + n % 20).map { photoItem(id, it) }, 1, null),
        )
    }
    override suspend fun photo(id: Long): red.elevated.phmobile.extractor.model.PhotoDetail {
        delay(200)
        val album = id / 100
        val i = (id % 100).toInt()
        val count = 3 + (album - 7000).toInt().coerceAtLeast(0) % 20
        return red.elevated.phmobile.extractor.model.PhotoDetail(
            id, thumb(i + album.toInt()), album, "${words[(album - 7000).toInt().coerceAtLeast(0) % words.size]} album",
            if (i > 0) id - 1 else null, if (i < count - 1) id + 1 else null, 1_681L, 88, "3 years ago",
            UploaderRef("Demo Uploader", "/users/demo", UploaderType.USER), 7, 1, false, "/demo/rate", "/demo/fav", "/demo/unfav",
        )
    }
    override suspend fun ratePhoto(photo: red.elevated.phmobile.extractor.model.PhotoDetail, like: Boolean) =
        RateResult((photo.likes ?: 0) + if (like) 1 else 0, (photo.dislikes ?: 0) + if (like) 0 else 1, "Thanks!")
    override suspend fun setPhotoFavourite(photo: red.elevated.phmobile.extractor.model.PhotoDetail, favourite: Boolean) = favourite
    override suspend fun favouritePhotos(username: String, page: Int) = Page((0 until 5).map { photoItem(7003, it) }, 1, null)

    private fun shortItem(n: Int) = red.elevated.phmobile.extractor.model.Short(
        900L + n, "short$n", "${words[n % words.size]} short #${n + 1}", thumb(n),
        listOf(StreamVariant(StreamFormat.MP4, 720, 720, "asset:///demo_vertical.mp4", true)),
        500 + n * 7, 20 + n, n % 9, false, -1, models[n % models.size], "/model/demo$n", null,
        listOf(red.elevated.phmobile.extractor.model.ShortTag("Outdoors", "outdoors", "category"), red.elevated.phmobile.extractor.model.ShortTag(words[n % words.size], words[n % words.size].lowercase().replace(' ', '-'), "tag")),
    )
    override suspend fun shorts(offset: Int?, seed: Long?) =
        red.elevated.phmobile.extractor.model.ShortsPage((0 until 10).map { shortItem((offset ?: 0) + it) }, (offset ?: 0) + 10, 1L).also { delay(300) }
    override suspend fun shortsByTag(tag: red.elevated.phmobile.extractor.model.ShortTag, offset: Int, seed: Long?) =
        red.elevated.phmobile.extractor.model.ShortsPage((0 until 10).map { shortItem(offset + it + tag.slug.length * 3) }, offset + 10, 1L).also { delay(300) }
    override suspend fun rateShort(short: red.elevated.phmobile.extractor.model.Short, like: Boolean) = Unit
    override suspend fun setShortFavourite(short: red.elevated.phmobile.extractor.model.Short, favourite: Boolean) = Unit
}
