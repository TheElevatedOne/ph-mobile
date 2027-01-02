package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.http.HttpEngine
import red.elevated.phmobile.extractor.model.SubscriptionSort
import red.elevated.phmobile.extractor.model.SubscriptionKind
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.Achievement
import red.elevated.phmobile.extractor.model.Album
import red.elevated.phmobile.extractor.model.AlbumSort
import red.elevated.phmobile.extractor.model.AlbumSummary
import red.elevated.phmobile.extractor.model.GifDetail
import red.elevated.phmobile.extractor.model.GifSearchSort
import red.elevated.phmobile.extractor.model.GifSort
import red.elevated.phmobile.extractor.model.GifSummary
import red.elevated.phmobile.extractor.model.PhotoDetail
import red.elevated.phmobile.extractor.model.PlaylistDetail
import red.elevated.phmobile.extractor.model.PhotoSegment
import red.elevated.phmobile.extractor.model.PhotoSummary
import red.elevated.phmobile.extractor.model.Short
import red.elevated.phmobile.extractor.model.ShortTag
import red.elevated.phmobile.extractor.model.ShortsPage
import red.elevated.phmobile.extractor.parser.AlbumListParser
import red.elevated.phmobile.extractor.parser.AlbumPageParser
import red.elevated.phmobile.extractor.parser.GifListParser
import red.elevated.phmobile.extractor.parser.GifPageParser
import red.elevated.phmobile.extractor.parser.MediaRateParser
import red.elevated.phmobile.extractor.parser.PhotoGridParser
import red.elevated.phmobile.extractor.parser.PhotoPageParser
import red.elevated.phmobile.extractor.parser.ShortsParser
import red.elevated.phmobile.extractor.model.BrowseFilters
import red.elevated.phmobile.extractor.model.Category
import red.elevated.phmobile.extractor.model.ChannelListSort
import red.elevated.phmobile.extractor.model.ChannelSummary
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.CommentOn
import red.elevated.phmobile.extractor.model.RateResult
import red.elevated.phmobile.extractor.model.StreamVariant
import red.elevated.phmobile.extractor.parser.ChannelsDirectoryParser
import red.elevated.phmobile.extractor.parser.CaptionParser
import red.elevated.phmobile.extractor.parser.GetMediaParser
import red.elevated.phmobile.extractor.parser.LogoutLinkParser
import red.elevated.phmobile.extractor.parser.PlaylistActionParser
import red.elevated.phmobile.extractor.parser.PlaylistVideosJsonParser
import red.elevated.phmobile.extractor.parser.PlaylistsParser
import red.elevated.phmobile.extractor.parser.RateParser
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import red.elevated.phmobile.extractor.model.Channel
import red.elevated.phmobile.extractor.model.ChannelSort
import red.elevated.phmobile.extractor.model.CurrentUser
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.Performer
import red.elevated.phmobile.extractor.model.PerformerFilters
import red.elevated.phmobile.extractor.model.PerformerPeriod
import red.elevated.phmobile.extractor.model.PerformerSort
import red.elevated.phmobile.extractor.model.Period
import red.elevated.phmobile.extractor.model.Playlist
import red.elevated.phmobile.extractor.model.Production
import red.elevated.phmobile.extractor.model.SearchFilters
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.extractor.model.SiteLanguage
import red.elevated.phmobile.extractor.model.SiteSection
import red.elevated.phmobile.extractor.model.Suggestions
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.extractor.model.CaptionCue
import red.elevated.phmobile.extractor.model.VideoDetail
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.extractor.model.pagePath
import red.elevated.phmobile.extractor.parser.ActionResponseParser
import red.elevated.phmobile.extractor.parser.FilterCategoriesParser
import red.elevated.phmobile.extractor.model.FavouritePlaylistSort
import red.elevated.phmobile.extractor.model.FavouriteSort
import red.elevated.phmobile.extractor.model.FilterCategory
import red.elevated.phmobile.extractor.model.HomemadeRule
import red.elevated.phmobile.extractor.parser.LoginFormParser
import red.elevated.phmobile.extractor.parser.LoginResponseParser
import red.elevated.phmobile.extractor.parser.LoginResult
import red.elevated.phmobile.extractor.parser.PlaylistEditInfo
import red.elevated.phmobile.extractor.parser.PlaylistEditParser
import red.elevated.phmobile.extractor.parser.PlaylistEditResponseParser
import red.elevated.phmobile.extractor.parser.CommentResponseParser
import red.elevated.phmobile.extractor.parser.Text
import red.elevated.phmobile.extractor.parser.AutocompleteParser
import red.elevated.phmobile.extractor.parser.CategoriesParser
import red.elevated.phmobile.extractor.parser.ChannelParser
import red.elevated.phmobile.extractor.parser.ClipListParser
import red.elevated.phmobile.extractor.parser.CurrentUserParser
import red.elevated.phmobile.extractor.parser.PageGuard
import red.elevated.phmobile.extractor.parser.PerformersParser
import red.elevated.phmobile.extractor.parser.VideoListParser
import red.elevated.phmobile.extractor.parser.MobileVideoListParser
import red.elevated.phmobile.extractor.parser.PlaylistDirectoryParser
import red.elevated.phmobile.extractor.parser.ProfileParsers
import red.elevated.phmobile.extractor.parser.RelatedSearches
import red.elevated.phmobile.extractor.parser.VideoPageParser
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import red.elevated.phmobile.extractor.model.CommentReport
import red.elevated.phmobile.extractor.parser.InlineJson
import red.elevated.phmobile.extractor.parser.bool
import red.elevated.phmobile.extractor.parser.str

/** Everything the app can ask the site for. One implementation per site layout. */
interface SiteApi : ClipsApi, CommunityApi, AccountSettingsApi, DiscoverApi, DirectoryApi {
    /** The signed-in account changed: forget everything tied to the old session (page tokens). */
    fun resetSession() {}

    /** The language titles, categories and dates come in. */
    var language: SiteLanguage
        get() = SiteLanguage.ENGLISH
        set(_) {}

    /** Whose videos the homemade lists and searches show. */
    var homemade: HomemadeRule
        get() = HomemadeRule.NO_PROFESSIONALS
        set(_) {}

    /** Which part of the site lists come from (Straight / Gay / Sapphic / Trans). */
    var segment: Segment
        get() = Segment.STRAIGHT
        set(_) {}

    suspend fun home(page: Int = 1): Page<VideoSummary>

    /** New videos from the user's subscriptions (`/subscriptions`, mobile layout). */
    suspend fun subscriptionFeed(page: Int = 1): Page<VideoSummary> = throw unsupported("subscriptions")

    // ---- Public playlists (`/playlists`, see PlaylistDirectoryParser) ----
    suspend fun publicPlaylists(sort: red.elevated.phmobile.extractor.model.PlaylistSort, period: red.elevated.phmobile.extractor.model.PlaylistPeriod, page: Int = 1): Page<red.elevated.phmobile.extractor.model.PlaylistCard> = throw unsupported("playlists")
    /** Playlists the user marked as favourite (`/users/<u>/playlists/favorites`). */
    suspend fun favouritePlaylists(username: String, page: Int = 1, sort: FavouritePlaylistSort = FavouritePlaylistSort.NEWEST): Page<red.elevated.phmobile.extractor.model.PlaylistCard> = throw unsupported("favourite playlists")
    /** `POST /api/v1/playlist/favourite_add {pid, token}` / `DELETE /api/v1/playlist/<id>/favourite_remove?token {pid, token}`. */
    suspend fun setPlaylistFavourite(playlistId: Long, favourite: Boolean): Boolean = throw unsupported("playlist favourite")
    /** `POST /api/v1/playlist/rate {pid, token, value}`: value true = like, false = dislike. */
    suspend fun ratePlaylist(playlistId: Long, like: Boolean): Boolean = throw unsupported("playlist rating")
    /** Personal recommendations (`/recommended`). */
    /** Picked for the account by what it watched. [newest]: most recent first instead of most relevant. */
    suspend fun recommended(page: Int = 1, newest: Boolean = false): Page<VideoSummary>
    /** [letter]: for [ChannelListSort.NAME], 'a' to 'z', or '#' for names that start with a digit. */
    suspend fun channels(page: Int = 1, sort: ChannelListSort = ChannelListSort.POPULAR, letter: Char = 'a'): Page<ChannelSummary>
    suspend fun browse(filters: BrowseFilters, page: Int = 1): Page<VideoSummary>
    /** The category list of the listing pages' include/exclude filter menu. */
    suspend fun filterCategories(): List<FilterCategory>
    suspend fun categoryVideos(categoryPath: String, page: Int = 1): Page<VideoSummary>
    suspend fun search(query: String, filters: SearchFilters = SearchFilters(), page: Int = 1): Page<VideoSummary>
    suspend fun suggestions(query: String): Suggestions
    suspend fun categories(): List<Category>
    suspend fun performers(page: Int = 1, filters: PerformerFilters = PerformerFilters()): Page<Performer>
    suspend fun performerVideos(performerPath: String, page: Int = 1): Page<VideoSummary>
    /** Pornstar/model page with its header (avatar, banner, stats, subscribe button) and videos. No sort options. */
    suspend fun performer(performerPath: String, page: Int = 1, sort: ChannelSort = ChannelSort.NEWEST): Channel
    suspend fun channel(channelPath: String, sort: ChannelSort = ChannelSort.NEWEST, page: Int = 1): Channel
    suspend fun video(viewKey: String): VideoDetail
    /** Progressive MP4 variants via `get_media` (fallback when HLS fails, or for downloads). */
    suspend fun progressiveStreams(video: VideoDetail): List<StreamVariant>
    /** The closed captions of a video that has some ([VideoDetail.captions]), in the order of the video. */
    suspend fun captions(video: VideoDetail): List<CaptionCue> = emptyList()
    /** Re-fetches the comment block, sorted by popularity or newest first. */
    suspend fun comments(video: VideoDetail, popular: Boolean): List<Comment>
    /** A Short is a video like any other, so its comments are the video's. */
    suspend fun shortComments(short: Short, popular: Boolean): List<Comment> = unsupported("Shorts")
    /** Posts a comment, or a reply when [replyTo] is given (its Reply link). Returns the new comment as the site echoes it. */
    suspend fun postComment(video: VideoDetail, text: String, replyTo: Comment? = null): Comment
    /** The comments under a GIF, a photo or a playlist. */
    suspend fun commentsOn(on: CommentOn, id: Long, popular: Boolean): List<Comment> = unsupported("Comments")
    suspend fun postCommentOn(on: CommentOn, id: Long, text: String, replyTo: Comment? = null): Comment = unsupported("Comments")
    /** Up (true) or down vote; the same vote again takes it back (captured 2026-12-16). */
    suspend fun rateComment(comment: Comment, like: Boolean)
    /** Deletes one of the user's own comments (only those posted in this session carry a delete link). */
    suspend fun deleteComment(comment: Comment)
    /** Tells the site that a comment breaks its rules. Not for the comments in a feed. */
    suspend fun reportComment(comment: Comment, reason: CommentReport): Unit = unsupported("Comments")
    /** `value` 1 = like, 0 = dislike. */
    suspend fun rate(video: VideoDetail, like: Boolean): RateResult
    suspend fun currentUser(): CurrentUser
    suspend fun favorites(username: String, page: Int = 1, sort: FavouriteSort = FavouriteSort.NEWEST): Page<VideoSummary>
    suspend fun likedVideos(page: Int = 1): Page<VideoSummary>
    // ---- Profile tabs (captured 2026-12-16) ----
    /** A model's or pornstar's GIFs: `<root>/gifs` (pornstars: `<root>/gifs/video`, the full list). */
    suspend fun profileGifs(profilePath: String, page: Int = 1): Page<GifSummary>
    /** A pornstar's own uploads: `<root>/videos/upload`. */
    suspend fun profileUploads(profilePath: String, page: Int = 1): Page<VideoSummary>
    suspend fun profileStream(profilePath: String): List<red.elevated.phmobile.extractor.model.StreamItem>
    suspend fun profileAchievements(profilePath: String): List<red.elevated.phmobile.extractor.model.Achievement>
    /** Clips people cut from a pornstar's videos (`<root>/clips`); [video] opens them by their key. */
    suspend fun profileClips(profilePath: String, page: Int = 1): Page<VideoSummary> = unsupported("Clips")
    /** A model's or pornstar's public photo albums (`<root>/photos/public`). */
    suspend fun profileAlbums(profilePath: String, page: Int = 1): Page<AlbumSummary> = unsupported("Photos")
    /** What a user watched lately, as their profile shows it (`/users/<name>/videos/recent`); one's own list too. */
    suspend fun recentlyWatched(username: String, page: Int = 1, search: String = ""): Page<VideoSummary> = unsupported("Watch history")
    /** Takes a video out of the account's own list of what it watched. */
    suspend fun forgetWatched(viewKey: String): Unit = unsupported("History")
    /** A model's, pornstar's or channel's Shorts (at most 30, the site has no second page). */
    suspend fun uploaderShorts(userId: Long, channel: Boolean = false): List<VideoSummary> = unsupported("Shorts")
    /** A user's or pornstar's public playlists (`<root>/playlists`). */
    suspend fun userPlaylists(profilePath: String): List<red.elevated.phmobile.extractor.model.Playlist>
    /** Whom somebody follows; the site shows at most 100. [sort] is one of [kind]'s, null is the site's own order (newest first). */
    suspend fun userSubscriptions(profilePath: String, kind: SubscriptionKind, sort: SubscriptionSort? = null): List<ProfileCard>

    /** Removes a video from the liked list (`GET /likedvideos/delete?id=&type=video`, XHR → `{"success":true}`). */
    suspend fun removeLike(videoId: Long)

    /** Toggles favourite state; returns the new state (true = favourited). */
    suspend fun setFavourite(video: VideoDetail, favourite: Boolean): Boolean
    suspend fun addToWatchLater(video: VideoDetail): Int
    /** From a list item (no video page loaded): uses the most recent page token. */
    suspend fun addToWatchLater(videoId: Long, viewKey: String): Int
    suspend fun setSubscribed(channel: Channel, subscribed: Boolean): String
    /** Channels, models and users: posts to the URL the subscribe button carries. */
    suspend fun setSubscribed(subscription: red.elevated.phmobile.extractor.model.Subscription, subscribed: Boolean, referer: String): String
    suspend fun watchLaterVideos(): Page<VideoSummary>
    /** `DELETE /api/v2/playlist/video_remove_watchlater?token=&vid=&vtype=1` (captured 2026-12-16). */
    suspend fun removeFromWatchLater(videoId: Long)

    suspend fun playlists(username: String): List<Playlist>
    suspend fun playlistVideos(playlistId: Long, page: Int = 1): Page<VideoSummary>
    /** The whole playlist in one answer, without uploaders and view counts: for play queues. */
    suspend fun playlistQueue(playlistId: Long): List<VideoSummary>
    /** The site creates a playlist together with its first video. Title ≥ 3 chars, ≥ 2 tags of ≤ 20 chars. */
    suspend fun createPlaylist(title: String, tags: List<String>, description: String, isPrivate: Boolean, firstVideo: VideoDetail): Playlist
    suspend fun addToPlaylist(playlistId: Long, video: VideoDetail): Int
    /** Title ≥ 3 chars, no `<>`. Tags, description and privacy are kept as they are. */
    /** Known at once when the playlist's first page was loaded before. */
    suspend fun playlistDetail(playlistId: Long): PlaylistDetail = unsupported("Playlists")
    suspend fun renamePlaylist(playlistId: Long, title: String)
    suspend fun editPlaylist(playlistId: Long, title: String, tags: List<String>, description: String, isPrivate: Boolean): Unit = unsupported("Playlists")
    /** Takes all videos out of one of the own playlists, or only the watched ones. */
    suspend fun emptyPlaylist(playlistId: Long, watchedOnly: Boolean): Unit = unsupported("Playlists")
    suspend fun removeWatchedFromWatchLater(): Unit = unsupported("Watch later")
    suspend fun deletePlaylist(playlistId: Long)
    suspend fun removeFromPlaylist(playlistId: Long, videoId: Long)

    /**
     * Native sign-in: reads the hidden fields of the logged-out page's form and posts them with the
     * credentials to `/front/authenticate`, like the site's own login-form.js. The login cookie lands
     * in the cookie jar. The password is never stored or logged here.
     */
    suspend fun login(email: String, password: String): LoginResult

    /** Ends the session on the site (`/user/logout?token=…`). Local cookies must be cleared by the caller. */
    suspend fun logout()

    // ---- GIFs: `/gifs?o=`, `/gifs/search?search=`, `/gif/<id>` (gif-view-mobile.js for the actions) ----
    /** [period] counts for the orders that have one ([GifSort.supportsPeriod]), here and in the search. */
    suspend fun gifs(sort: GifSort = GifSort.NEWEST, page: Int = 1, period: Period = Period.ALL): Page<GifSummary> = unsupported("GIFs")
    suspend fun searchGifs(query: String, page: Int = 1, sort: GifSearchSort = GifSearchSort.RELEVANCE, period: Period = Period.ALL): Page<GifSummary> = unsupported("GIFs")
    suspend fun favouriteGifs(username: String, page: Int = 1): Page<GifSummary> = unsupported("GIFs")
    suspend fun gif(id: Long): GifDetail = unsupported("GIFs")
    suspend fun rateGif(gif: GifDetail, like: Boolean): RateResult = unsupported("GIFs")
    /** Returns the new state. */
    suspend fun setGifFavourite(gif: GifDetail, favourite: Boolean): Boolean = unsupported("GIFs")

    // ---- Photos: `/albums/…`, `/album/<id>`, `/photo/<id>` (album-show_image-mobile.js for the actions) ----
    /** Without [query]: the album directory; with it: the site's photo search (`/albums/female-straight-uncategorized?search=`). [verified]: only by verified members. */
    suspend fun albums(query: String? = null, sort: AlbumSort = AlbumSort.FEATURED, page: Int = 1, segments: Set<PhotoSegment> = emptySet(), verified: Boolean = false): Page<AlbumSummary> = unsupported("Photos")
    /** Tags the site offers for its albums. */
    suspend fun albumTags(): List<String> = unsupported("Photos")
    suspend fun album(id: Long, page: Int = 1): Album = unsupported("Photos")
    suspend fun photo(id: Long): PhotoDetail = unsupported("Photos")
    suspend fun ratePhoto(photo: PhotoDetail, like: Boolean): RateResult = unsupported("Photos")
    suspend fun setPhotoFavourite(photo: PhotoDetail, favourite: Boolean): Boolean = unsupported("Photos")
    suspend fun favouritePhotos(username: String, page: Int = 1): Page<PhotoSummary> = unsupported("Photos")

    // ---- Shorts: `/shorties` page token + the JSON API of shorties-mobile-base-external-link.js ----
    /** Main feed. First call: no [offset]/[seed] (they come from the `/shorties` page); then pass the last page's. */
    suspend fun shorts(offset: Int? = null, seed: Long? = null): ShortsPage = unsupported("Shorts")
    suspend fun shortsByTag(tag: ShortTag, offset: Int = 0, seed: Long? = null): ShortsPage = unsupported("Shorts")
    /** One Short by its key (a `/shorties/<vkey>` link, or one of [uploaderShorts]). */
    suspend fun short(viewKey: String): Short = unsupported("Shorts")
    /** `like` true = 1, false = 0 (dislike). Sending the current vote again removes it, as on the site. */
    suspend fun rateShort(short: Short, like: Boolean): Unit = unsupported("Shorts")
    suspend fun setShortFavourite(short: Short, favourite: Boolean): Unit = unsupported("Shorts")
    /** `POST /shorties/userSubscribeAdd|userSubscribeRemove?id=<entityId>&token=` (X-Request-Token) → `{"success":"PASS",…}`. */
    suspend fun setShortUploaderSubscribed(short: Short, subscribe: Boolean): Unit = unsupported("Shorts")
}

internal fun unsupported(feature: String): Nothing = throw ExtractorException.Unsupported(feature)

data class SiteConfig(
    /** Only tests change it: the real address follows [SiteApi.language]. */
    val baseUrl: String = DEFAULT_BASE_URL,
    /** The app is login-only: every page must come back logged in, which also detects expiry. Privacy mode reads without. */
    val requireLogin: Boolean = true,
) {
    companion object {
        const val DEFAULT_BASE_URL = "https://www.pornhub.com"
    }
}

class PornhubApi private constructor(
    private val http: HttpEngine,
    private val config: SiteConfig,
    private val core: SiteCore,
) : SiteApi, ClipsApi by SiteClips(core), CommunityApi by SiteCommunity(core), AccountSettingsApi by SiteAccountSettings(core), DiscoverApi by SiteDiscover(core),
    DirectoryApi by SiteDirectory(core) {
    constructor(http: HttpEngine, config: SiteConfig = SiteConfig()) : this(http, config, SiteCore(http, config))

    private val base get() = core.base
    private var lastToken by core::lastToken
    override var language by core::language
    @Volatile override var homemade = HomemadeRule.NO_PROFESSIONALS

    private companion object {
        /** `var … lazyloadUrl = "/playlist/viewChunked?id=…&token=…"` on a playlist page. */
        /** Shorts of the parts without a feed of their own are categories (`/shorties/incategories/<slug>`). */
        val SHORTS_CATEGORIES = mapOf(Segment.TRANS to ShortTag("Transgender", "Transgender", "category"), Segment.SAPPHIC to ShortTag("Lesbian", "Lesbian", "category"))
        /** A search for "homemade" in words. */
        val HOMEMADE = Regex("""\bhome[ -]?made\b""", RegexOption.IGNORE_CASE)
        val LAZY_URL = Regex("""lazyloadUrl["']?\s*[:=]\s*["']([^"']+)""")
    }

    override var segment: Segment
        get() = core.segment
        set(v) { if (core.segment != v) { core.segment = v; shortsToken = null } }

    override fun resetSession() { lastToken = null; shortsToken = null; playlistChunks.clear() }

    override suspend fun subscriptionFeed(page: Int): Page<VideoSummary> = ownList(page) {
        val path = "/subscriptions" + Query().page(page)
        if (DesktopLists.wanted()) list(path, "subscriptions", page)
        else MobileVideoListParser.parse(fetchDoc(path, "subscriptions", mobile = true).first, "subscriptions", page)
    }

    override suspend fun publicPlaylists(sort: red.elevated.phmobile.extractor.model.PlaylistSort, period: red.elevated.phmobile.extractor.model.PlaylistPeriod, page: Int): Page<red.elevated.phmobile.extractor.model.PlaylistCard> {
        // The period needs an explicit sort: the site's own links are `o=mv&t=…` and `o=tr&t=…`.
        val timed = sort != red.elevated.phmobile.extractor.model.PlaylistSort.MOST_RECENT
        val o = sort.param ?: "mv".takeIf { timed }
        val q = Query().add("o", o).add("t", period.param.takeIf { timed }).page(page)
        // The directory's cards are read from the mobile layout (the captures came from a phone browser).
        return PlaylistDirectoryParser.parse(fetchDoc(segment.effective(SiteSection.PLAYLISTS).playlistsPath + q, "playlists", mobile = true).first, page)
    }

    override suspend fun favouritePlaylists(username: String, page: Int, sort: FavouritePlaylistSort): Page<red.elevated.phmobile.extractor.model.PlaylistCard> = ownList(page) {
        PlaylistDirectoryParser.parse(fetchDoc("/users/${enc(username)}/playlists/favorites" + Query().add("o", sort.param).page(page), "favourite playlists", mobile = true).first, page, "favourite playlists")
    }

    private suspend fun playlistToken(playlistId: Long): String {
        val (doc, html) = fetchDoc("/playlist/$playlistId", "playlist")
        return PlaylistDirectoryParser.token(doc, html) ?: tokenFrom(doc)
    }

    override suspend fun setPlaylistFavourite(playlistId: Long, favourite: Boolean): Boolean {
        // Told to remove a playlist that wasn't a favourite, the site took another one off the list (2026-12-23), and the
        // playlist's page doesn't say whether it is one. So the list is looked at first.
        if (!favourite && !isFavouritePlaylist(playlistId)) return true
        val token = playlistToken(playlistId)
        // `pid` must be a number: the site refuses a string ("Wrong data format").
        val body = buildJsonObject { put("pid", playlistId); put("token", token) }.toString()
        val referer = "$base/playlist/$playlistId"
        val r = if (favourite) http.postJson("$base/api/v1/playlist/favourite_add", body, referer)
        else http.send("DELETE", "$base/api/v1/playlist/$playlistId/favourite_remove" + Query().add("token", token), body, referer)
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return Regex(""""success"\s*:\s*(1|true)""").containsMatchIn(r.body)
    }

    private suspend fun isFavouritePlaylist(playlistId: Long): Boolean {
        val me = currentUser().username
        var page: Int? = 1
        while (page != null && page <= 30) {
            val p = favouritePlaylists(me, page)
            if (p.items.any { it.id == playlistId }) return true
            page = p.nextPage
        }
        return false
    }

    override suspend fun ratePlaylist(playlistId: Long, like: Boolean): Boolean {
        val token = playlistToken(playlistId)
        val body = kotlinx.serialization.json.buildJsonObject {
            // playlists-common.js playlistRate: {token, pid: Number, value: Boolean}; the site keeps the vote state only in localStorage too.
            put("token", kotlinx.serialization.json.JsonPrimitive(token)); put("pid", kotlinx.serialization.json.JsonPrimitive(playlistId))
            put("value", kotlinx.serialization.json.JsonPrimitive(like))
        }.toString()
        val r = http.postJson("$base/api/v1/playlist/rate", body, "$base/playlist/$playlistId")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return r.body.contains("\"id\"")
    }

    /** Section path in the current segment: `/pornstars` → `/gay/pornstars`; straight where the part has no such section. */
    private fun seg(section: SiteSection, path: String) = segment.effective(section).prefix + path

    override suspend fun home(page: Int) =
        // Trans pages its own landing page (`/transgender?page=N`); the others continue on `<prefix>/video?page=N`.
        if (page <= 1) mobileList(segment.homePath, "home", 1)
        else if (segment == Segment.TRANS) mobileList(segment.homePath + Query().page(page), "home", page)
        else mobileList(seg(SiteSection.HOME, "/video?page=$page"), "home", page)

    override suspend fun recommended(page: Int, newest: Boolean): Page<VideoSummary> {
        val doc = fetchDoc(seg(SiteSection.VIDEOS, "/recommended") + Query().add("o", if (newest) "time" else null).page(page), "recommended").first
        core.personalized = doc.selectFirst("#recommendSwitch")?.hasAttr("checked")
        // Switched off for the account, the page has no list at all.
        return if (core.personalized == false) Page(emptyList(), page, null) else VideoListParser.parse(doc, "recommended", page)
    }

    override suspend fun channels(page: Int, sort: ChannelListSort, letter: Char): Page<ChannelSummary> {
        val q = Query().add("o", sort.param).add("l", (if (letter == '#') "number" else "$letter").takeIf { sort == ChannelListSort.NAME }).page(page)
        return ChannelsDirectoryParser.parse(fetchDoc(seg(SiteSection.CHANNELS, "/channels") + q, "channels").first, page)
    }

    override suspend fun browse(filters: BrowseFilters, page: Int): Page<VideoSummary> =
        mobileList(seg(SiteSection.VIDEOS, browsePath(filters, page)), "browse", page).homemadeIf(filters.production == Production.HOMEMADE)

    /** The filter menu of the listing page the results come from (`/gay/video` has the gay categories and ids). */
    override suspend fun filterCategories(): List<FilterCategory> {
        val own = seg(SiteSection.VIDEOS, "/video")
        return try {
            FilterCategoriesParser.parse(fetchDoc(own, "browse").first)
        } catch (e: ExtractorException.ParseFailure) {
            if (own == "/video") throw e
            FilterCategoriesParser.parse(fetchDoc("/video", "browse").first)
        }
    }

    override suspend fun categoryVideos(categoryPath: String, page: Int): Page<VideoSummary> {
        val sep = if ('?' in categoryPath) '&' else '?'
        return mobileList(if (page > 1) "$categoryPath${sep}page=$page" else categoryPath, "category", page).homemadeIf("p=homemade" in categoryPath)
    }

    override suspend fun search(query: String, filters: SearchFilters, page: Int): Page<VideoSummary> {
        val q = Query()
            .add("search", query.trim())
            .add("o", filters.sort.param)
            // Without `t` a search is about all time, unlike the lists.
            .add("t", filters.period.param.takeIf { filters.sort.supportsPeriod && filters.period != Period.ALL })
            .add("p", filters.production.param)
            .add("min_duration", filters.minDuration?.toString())
            .add("max_duration", filters.maxDuration?.toString())
            .add("hd", "1".takeIf { filters.hd })
            .page(page)
        return mobileList(seg(SiteSection.VIDEOS, "/video/search") + q, "search", page) { doc, found -> found.copy(related = RelatedSearches.parse(doc)) }.homemadeIf(
            filters.production == Production.HOMEMADE || filters.production == Production.ALL && HOMEMADE.containsMatchIn(query))
    }

    /** The site's "homemade" also lists videos made by studios and pornstars: [homemade] says who stays. */
    private fun Page<VideoSummary>.homemadeIf(wanted: Boolean): Page<VideoSummary> {
        if (!wanted) return this
        val kept = items.filter { homemade.allows(it.uploader) }
        return copy(items = kept, filtered = filtered + items.size - kept.size)
    }

    override suspend fun suggestions(query: String): Suggestions {
        // The autocomplete endpoint wants a page token: the last page's (tokens aren't page-specific), else a cheap page's.
        val token = core.token()
        val q = Query().add("pornstars", "true").add("token", token).add("orientation", segment.effective(SiteSection.VIDEOS).orientation).add("q", query).add("alt", "0")
        val r = http.get("$base/api/v1/video/search_autocomplete$q", referer = "$base/", xhr = true)
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return AutocompleteParser.parse(r.body)
    }

    override suspend fun categories(): List<Category> = CategoriesParser.parse(fetchDoc(seg(SiteSection.CATEGORIES, "/categories"), "categories").first)

    override suspend fun performers(page: Int, filters: PerformerFilters): Page<Performer> {
        val q = Query().add("performerType", filters.type.param).add("gender", filters.gender.param).add("o", filters.sort.param)
            // This month's most popular are what the page shows by itself.
            .add("t", filters.shownPeriod?.takeUnless { filters.sort == PerformerSort.POPULAR && it == PerformerPeriod.MONTH }?.param).add("ethnicity", filters.ethnicity?.param).add("hair", filters.hair?.param)
            .add("breasttype", filters.breasts?.param).add("cup", filters.cup?.param).add("tattoos", yesNo(filters.tattoos)).add("piercings", yesNo(filters.piercings))
            .page(page)
        return PerformersParser.parse(fetchDoc(seg(SiteSection.PORNSTARS, "/pornstars") + q, "pornstars").first, page)
    }

    private fun yesNo(v: Boolean?) = v?.let { if (it) "yes" else "no" }

    override suspend fun performerVideos(performerPath: String, page: Int): Page<VideoSummary> {
        val root = performerPath.trimEnd('/').removeSuffix("/videos")
        // A plain user has no uploads list: their profile's video list is their public favourites.
        if (root.startsWith("/users/")) return list("$root/videos/favorites" + Query().page(page), "user videos", page)
        return mobileList("$root/videos" + Query().page(page), "performer videos", page)
    }

    override suspend fun channel(channelPath: String, sort: ChannelSort, page: Int): Channel {
        val root = channelPath.trimEnd('/').removeSuffix("/videos")
        val (doc, _) = fetchDoc("$root/videos" + Query().add("o", sort.param.takeIf { sort != ChannelSort.LONGEST }).page(page), "channel")
        return ChannelParser.parse(doc, root, page)
    }

    override suspend fun performer(performerPath: String, page: Int, sort: ChannelSort): Channel {
        val root = performerPath.trimEnd('/').removeSuffix("/videos")
        val user = root.startsWith("/users/")
        val q = Query().add("o", sort.performerParam.takeIf { !user }).page(page)
        val (doc, _) = fetchDoc("$root/videos" + (if (user) "/favorites" else "") + q, "performer")
        return ChannelParser.parse(doc, root, page)
    }

    override suspend fun video(viewKey: String): VideoDetail {
        require(viewKey.matches(Regex("[A-Za-z0-9]+"))) { "bad viewkey" }
        val (doc, html) = fetchDoc(pagePath(viewKey), "video page")
        return VideoPageParser.parse(doc, html)
    }

    override suspend fun currentUser(): CurrentUser {
        val (doc, _) = fetchDoc("/categories", "categories")
        return CurrentUserParser.parse(doc) ?: throw ExtractorException.ParseFailure("header", "#profileMenuDropdownScroll a.username")
    }

    override suspend fun favorites(username: String, page: Int, sort: FavouriteSort) =
        ownList(page) { list("/users/${enc(username)}/videos/favorites" + Query().add("o", sort.param).page(page), "favorites", page) }

    override suspend fun likedVideos(page: Int) = ownList(page) { list("/likedvideos" + Query().page(page), "liked videos", page) }

    override suspend fun setFavourite(video: VideoDetail, favourite: Boolean): Boolean {
        val token = video.actionToken ?: throw ExtractorException.ParseFailure("video page", "WIDGET_RATINGS_LIKE_FAV.token")
        // `toggle` is the state being asked for: "1" adds, "0" removes (video-show-mobile.js sends
        // `isFavourite ? "0" : "1"`). It is always sent, so a page that was loaded before an earlier change still works.
        val body = buildJsonObject {
            put("toggle", if (favourite) "1" else "0")
            put("id", video.id)
            put("token", token)
        }.toString()
        val r = http.postJson("$base/video/favourite", body, referer = videoUrl(video.viewKey))
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return ActionResponseParser.favourite(r.body) == ActionResponseParser.FavouriteResult.ADDED
    }

    override suspend fun addToWatchLater(video: VideoDetail): Int {
        val token = video.actionToken ?: throw ExtractorException.ParseFailure("video page", "token")
        val body = buildJsonObject {
            put("vid", video.id.toString())
            put("vtype", 1)
            put("token", token)
        }.toString()
        val r = http.postJson("$base/api/v2/playlist/video_add_watchlater", body, referer = videoUrl(video.viewKey))
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return ActionResponseParser.watchLater(r.body)
    }

    override suspend fun addToWatchLater(videoId: Long, viewKey: String): Int {
        val token = core.token()
        val body = buildJsonObject {
            put("vid", videoId.toString())
            put("vtype", 1)
            put("token", token)
        }.toString()
        val r = http.postJson("$base/api/v2/playlist/video_add_watchlater", body, referer = "$base/")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return ActionResponseParser.watchLater(r.body)
    }

    override suspend fun setSubscribed(subscription: red.elevated.phmobile.extractor.model.Subscription, subscribed: Boolean, referer: String): String {
        val url = absolute((if (subscribed) subscription.subscribeUrl else subscription.unsubscribeUrl).replace("&amp;", "&"))
        val r = http.postEmpty(url, referer = absolute(referer))
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return ActionResponseParser.subscribe(r.body)
    }

    override suspend fun setSubscribed(channel: Channel, subscribed: Boolean): String {
        channel.subscription?.let { return setSubscribed(it, subscribed, channel.path) }
        val id = channel.id ?: throw ExtractorException.ParseFailure("channel", "button[data-id]")
        val token = channel.actionToken ?: throw ExtractorException.ParseFailure("channel", "data-subscribe-url token")
        val action = if (subscribed) "subscribe_add_json" else "subscribe_remove_json"
        val r = http.postEmpty("$base/channel/$action" + Query().add("id", id.toString()).add("token", token), referer = base + channel.path)
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return ActionResponseParser.subscribe(r.body)
    }

    override suspend fun progressiveStreams(video: VideoDetail): List<StreamVariant> {
        val src = video.progressiveSource ?: return emptyList()
        val r = http.get(absolute(src), referer = videoUrl(video.viewKey), xhr = true)
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return GetMediaParser.parse(r.body)
    }

    override suspend fun captions(video: VideoDetail): List<CaptionCue> {
        val path = video.captions?.path ?: return emptyList()
        val r = http.get(absolute(path), referer = videoUrl(video.viewKey))
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return CaptionParser.parse(r.body)
    }

    override suspend fun comments(video: VideoDetail, popular: Boolean) = comments(video.id, "video", videoUrl(video.viewKey), popular)

    override suspend fun shortComments(short: Short, popular: Boolean) = comments(short.videoId, "video", videoUrl(short.viewKey), popular)

    /** All comments in one answer; the video page itself only carries the first dozen. */
    private suspend fun comments(id: Long, what: String, page: String, popular: Boolean): List<Comment> {
        val q = Query().add("id", id.toString()).add("popular", if (popular) "1" else "0").add("what", what)
        val r = http.postForm("$base/comment/show$q", mapOf("isSortCommentsAjax" to "1"), referer = page)
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return VideoPageParser.parseComments(Jsoup.parse(r.body, base))
    }

    override suspend fun rate(video: VideoDetail, like: Boolean): RateResult {
        val token = video.actionToken ?: throw ExtractorException.ParseFailure("video page", "token")
        val body = buildJsonObject {
            put("id", video.id)
            put("vkey", video.viewKey)
            put("current", (if (like) video.likes else video.dislikes) ?: 0)
            put("value", if (like) 1 else 0)
            put("token", token)
        }.toString()
        val r = http.postJson("$base/api/v1/video/rate" + Query().add("token", token), body, referer = videoUrl(video.viewKey))
        // The site answers nearly every rating with its 429 "maintenance" page, in a browser too, and takes it anyway
        // (checked live 2026-12-23). So a like counts as done when the video is among the liked ones; a dislike shows
        // nowhere, and sending it over and over would only hold up everything else that waits to be sent.
        if (r.code == 429 && (!like || likedVideos(1).items.any { it.viewKey == video.viewKey })) return RateResult(null, null, null)
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return RateParser.parse(r.body)
    }

    override suspend fun profileGifs(profilePath: String, page: Int): Page<GifSummary> {
        val root = profileRoot(profilePath)
        val sub = if (root.startsWith("/pornstar/")) "/gifs/video" else "/gifs"
        return GifListParser.parse(fetchDoc(root + sub + Query().page(page), "profile gifs").first, "profile gifs", page)
    }

    override suspend fun profileUploads(profilePath: String, page: Int): Page<VideoSummary> =
        list(profileRoot(profilePath) + "/videos/upload" + Query().page(page), "uploads", page)

    override suspend fun profileStream(profilePath: String) =
        red.elevated.phmobile.extractor.parser.ProfileParsers.stream(fetchDoc(profileRoot(profilePath) + "/stream", "stream").first)

    override suspend fun profileAchievements(profilePath: String): List<Achievement> {
        val page = fetchDoc(profileRoot(profilePath) + "/achievements", "achievements").first
        // On the own profile this is a list of everything there is to achieve; what one has is on a page of its own.
        val own = page.selectFirst(".achieveNavi a[href$=/myachievements]") != null
        return ProfileParsers.achievements(if (own) fetchDoc(profileRoot(profilePath) + "/myachievements", "achievements").first else page)
    }

    override suspend fun profileClips(profilePath: String, page: Int): Page<VideoSummary> =
        ClipListParser.parse(fetchDoc(profileRoot(profilePath) + "/clips" + Query().page(page), "clips").first, page)

    override suspend fun profileAlbums(profilePath: String, page: Int): Page<AlbumSummary> = ownList(page) {
        try {
            AlbumListParser.parse(fetchDoc(profileRoot(profilePath) + "/photos/public" + Query().page(page), "photos", mobile = true).first, "photos", page)
        } catch (e: ExtractorException.NotFound) { Page(emptyList(), page, null) } // no albums: the site answers 404
    }

    override suspend fun recentlyWatched(username: String, page: Int, search: String): Page<VideoSummary> = ownList(page) {
        mobileList("/users/${enc(username)}/videos/recent" + Query().add("search", search.ifBlank { null }).page(page), "recently watched", page)
    }

    override suspend fun forgetWatched(viewKey: String) {
        val q = Query().add("vkey", viewKey).add("t", "p").add("token", core.token())
        val r = http.postForm("$base/api/v1/video/remove_box$q", emptyMap(), referer = "$base/")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        val no = runCatching { InlineJson.json.parseToJsonElement(r.body).jsonObject }.getOrNull()?.takeIf { it["success"].bool() == false } ?: return
        throw ExtractorException.ActionFailed(no["message"].str() ?: "Remove from history failed")
    }

    override suspend fun uploaderShorts(userId: Long, channel: Boolean): List<VideoSummary> {
        val token = shortsToken ?: shortsStart().first
        val body = buildJsonObject { put("id", userId); put("type", if (channel) "Cpp" else "Mpp"); put("token", token) }.toString()
        val r = http.postJson("$base/shorties/userProfile", body, referer = "$base/shorties")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return ShortsParser.uploaderList(r.body)
    }

    override suspend fun userPlaylists(profilePath: String) =
        PlaylistsParser.parse(fetchDoc(profileRoot(profilePath) + "/playlists", "playlists").first)

    override suspend fun userSubscriptions(profilePath: String, kind: SubscriptionKind, sort: SubscriptionSort?): List<ProfileCard> =
        ProfileParsers.subscriptions(fetchDoc(profileRoot(profilePath) + kind.pathSuffix + Query().add("orderby", sort?.param), "subscriptions").first)

    override suspend fun postComment(video: VideoDetail, text: String, replyTo: Comment?): Comment {
        val url = (if (replyTo != null) replyTo.replyUrl else video.commentAddUrl)
            ?: throw ExtractorException.ParseFailure("video page", if (replyTo != null) "reply link" else "mainCommentForm")
        val body = buildJsonObject { put("comment", text) }.toString()
        val r = http.postJson(absolute(url), body, referer = videoUrl(video.viewKey))
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return CommentResponseParser.parse(r.body, text, video.id.toString())
    }

    override suspend fun commentsOn(on: CommentOn, id: Long, popular: Boolean) = comments(id, on.what, "$base/${on.what}/$id", popular)

    override suspend fun postCommentOn(on: CommentOn, id: Long, text: String, replyTo: Comment?): Comment {
        val url = if (replyTo == null) "/api/v1/comment/add" + Query().add("id", id.toString()).add("type", on.type).add("token", core.token())
        else replyTo.replyUrl ?: throw ExtractorException.ParseFailure(on.what, "reply link")
        val r = http.postJson(absolute(url), buildJsonObject { put("comment", text) }.toString(), referer = "$base/${on.what}/$id")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return CommentResponseParser.parse(r.body, text, id.toString()).copy(type = on.type)
    }

    override suspend fun rateComment(comment: Comment, like: Boolean) {
        val url = comment.rateUrl ?: throw ExtractorException.ParseFailure("comment", "data-ratingurl")
        val token = Text.queryParam(url, "token") ?: throw ExtractorException.ParseFailure("comment", "token")
        if (comment.type != null && comment.inFeed) return rateFeedComment(url.substringBefore('?'), comment.type, like, token)
        val body = buildJsonObject {
            put("type", comment.type ?: "Video"); put("value", if (like) 1 else 0)
            comment.itemId?.let { put("itemId", it) }
            put("token", token)
        }.toString()
        val r = http.postJson(absolute(url), body, referer = "$base/")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        PlaylistEditResponseParser.check(r.body, "Comment vote")
    }

    /** Comments in a feed are voted on with a form, not JSON (`commentsModule.commentRate`). */
    private suspend fun rateFeedComment(path: String, type: String, like: Boolean, token: String) {
        val value = if (like) "1" else "0"
        val r = http.postForm(absolute(path), mapOf("current" to value, "type" to type, "value" to value, "token" to token), "$base/feeds")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
    }

    override suspend fun reportComment(comment: Comment, reason: CommentReport) {
        val id = comment.id ?: throw ExtractorException.ParseFailure("comment", "data-id")
        val token = Text.queryParam(comment.rateUrl, "token") ?: throw ExtractorException.ParseFailure("comment", "token")
        val form = mapOf("id" to id, "type" to (comment.type ?: "Video"), "report_type" to reason.id.toString(), "token" to token)
        val r = http.postForm("$base/api/v1/comment/report", form, referer = "$base/")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        // The site's own page takes any answer for a yes; only a plain no counts here.
        val no = runCatching { InlineJson.json.parseToJsonElement(r.body).jsonObject }.getOrNull()?.takeIf { it["success"].bool() == false } ?: return
        throw ExtractorException.ActionFailed(no["message"].str() ?: "Report failed")
    }

    override suspend fun deleteComment(comment: Comment) {
        val url = comment.deleteUrl ?: throw ExtractorException.ParseFailure("comment", "deleteLink")
        val r = http.send("DELETE", absolute(url), buildJsonObject { put("type", comment.type ?: "Video") }.toString(), referer = "$base/")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        PlaylistEditResponseParser.check(r.body, "Delete comment")
    }

    override suspend fun removeLike(videoId: Long) {
        // Captured 2026-12-16: rating the video again is refused (429), the liked page's delete link is what works.
        val r = http.get("$base/likedvideos/delete" + Query().add("id", videoId.toString()).add("type", "video"),
            referer = "$base/likedvideos", xhr = true)
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        PlaylistEditResponseParser.check(r.body, "Remove like")
    }

    override suspend fun watchLaterVideos(): Page<VideoSummary> {
        val token = core.token()
        val r = http.get("$base/api/v2/playlist/videos_watchlater" + Query().add("token", token), referer = "$base/", xhr = true)
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return PlaylistVideosJsonParser.parse(r.body, 1)
    }

    override suspend fun removeFromWatchLater(videoId: Long) {
        val token = core.token()
        val url = "$base/api/v2/playlist/video_remove_watchlater" + Query().add("token", token).add("vid", videoId.toString()).add("vtype", "1")
        val r = http.send("DELETE", url, null, referer = "$base/playlist/watchlater")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        PlaylistEditResponseParser.check(r.body, "Remove from Watch later")
    }

    override suspend fun playlists(username: String): List<Playlist> =
        ownList(1) { Page(PlaylistsParser.parse(fetchDoc("/users/${enc(username)}/playlists", "playlists").first), 1, null) }.items

    /** Where an opened playlist loads its next chunks from (`lazyloadUrl`, with the page's token), and when it was read. */
    private class Chunks(val url: String, val at: Long = System.currentTimeMillis()) {
        val fresh: Boolean get() = System.currentTimeMillis() - at < 30 * 60_000
    }
    private val playlistChunks = java.util.concurrent.ConcurrentHashMap<Long, Chunks>()
    /** What the page of each playlist opened so far said about it; loading the page again renews it. */
    private val playlistDetails = java.util.concurrent.ConcurrentHashMap<Long, PlaylistDetail>()

    private fun rememberChunks(playlistId: Long, html: String): Chunks? {
        val url = LAZY_URL.find(html)?.groupValues?.get(1)?.replace("\\/", "/")?.replace("&amp;", "&")?.takeIf { it.startsWith("/playlist/") }
        return if (url == null) { playlistChunks.remove(playlistId); null } else Chunks(url).also { playlistChunks[playlistId] = it }
    }

    /**
     * Page 1 is the playlist page: its first videos. The rest comes the way the site loads it while scrolling, in
     * chunks of 40 cards (`lazyloadUrl` = `/playlist/viewChunked?id=&token=` + `&page=N`) until one is empty.
     */
    override suspend fun playlistVideos(playlistId: Long, page: Int): Page<VideoSummary> = ownList(page) {
        if (page <= 1) {
            val (doc, html) = fetchDoc("/playlist/$playlistId", "playlist")
            val first = VideoListParser.parse(doc, "playlist", 1)
            // Only an extra here: the list counts, whatever the rest of the page looks like.
            runCatching { PlaylistDirectoryParser.detail(doc, html, playlistId) }.onSuccess { playlistDetails[playlistId] = it }
            val total = Regex(""""video_count"\s*:\s*(\d+)""").find(html)?.groupValues?.get(1)?.toIntOrNull()
            val more = rememberChunks(playlistId, html) != null && total != null && total > first.items.size + first.filtered
            first.copy(nextPage = if (more) 2 else null)
        } else {
            val chunks = playlistChunks[playlistId]?.takeIf { it.fresh }
                ?: rememberChunks(playlistId, fetchDoc("/playlist/$playlistId", "playlist").second)
                ?: return@ownList Page(emptyList(), page, null)
            val r = http.get("$base${chunks.url}&page=$page", referer = "$base/playlist/$playlistId", xhr = true)
            PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
            val (items, filtered) = VideoListParser.parseItems(Jsoup.parseBodyFragment(r.body, base).body())
            Page(items, page, if (items.isEmpty() && filtered == 0) null else page + 1, filtered)
        }
    }

    /** `/api/v2/playlist/<id>/videos?token=`: every video in one JSON answer. */
    override suspend fun playlistQueue(playlistId: Long): List<VideoSummary> {
        val token = lastToken ?: tokenFrom(fetchDoc("/playlist/$playlistId", "playlist").first)
        val r = http.get("$base/api/v2/playlist/$playlistId/videos" + Query().add("token", token), referer = "$base/playlist/$playlistId", xhr = true)
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return PlaylistVideosJsonParser.parse(r.body, 1).items
    }

    override suspend fun createPlaylist(title: String, tags: List<String>, description: String, isPrivate: Boolean, firstVideo: VideoDetail): Playlist {
        require(title.trim().length >= 3) { "Title must be at least 3 characters" }
        require(tags.size >= 2 && tags.all { it.length in 3..20 }) { "At least 2 tags of 3–20 characters" }
        val token = firstVideo.actionToken ?: throw ExtractorException.ParseFailure("video page", "token")
        val body = buildJsonObject {
            put("title", title.trim())
            put("tags", JsonArray(tags.map { JsonPrimitive(it.trim()) }))
            put("description", description)
            put("status", if (isPrivate) "private" else "public")
            put("token", token)
            put("vid", firstVideo.id)
            put("vtype", 1)
        }.toString()
        val r = http.postJson("$base/api/v2/playlist/create", body, referer = videoUrl(firstVideo.viewKey))
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return PlaylistActionParser.created(r.body)
    }

    override suspend fun addToPlaylist(playlistId: Long, video: VideoDetail): Int {
        val token = video.actionToken ?: throw ExtractorException.ParseFailure("video page", "token")
        val body = buildJsonObject {
            put("pid", playlistId.toString())
            put("vid", video.id.toString())
            put("vtype", 1)
            put("token", token)
        }.toString()
        val r = http.postJson("$base/api/v2/playlist/video", body, referer = videoUrl(video.viewKey))
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return ActionResponseParser.watchLater(r.body) // same {video_count, toaster} shape
    }

    // The site's mobile UI has no playlist editing; the desktop playlist page does (captured in
    // www.pornhub.com-mobile2.har). URLs come from the page itself, never built by guessing.
    private suspend fun editInfo(playlistId: Long): Pair<PlaylistEditInfo, String> {
        val (doc, html) = fetchDoc("/playlist/$playlistId", "playlist")
        val info = PlaylistEditParser.parse(doc, html) ?: throw ExtractorException.ActionFailed("Only your own playlists can be edited")
        return info to tokenFrom(doc)
    }

    override suspend fun playlistDetail(playlistId: Long): PlaylistDetail = playlistDetails[playlistId]
        ?: fetchDoc("/playlist/$playlistId", "playlist").let { (doc, html) -> PlaylistDirectoryParser.detail(doc, html, playlistId) }.also { playlistDetails[playlistId] = it }

    override suspend fun renamePlaylist(playlistId: Long, title: String) = updatePlaylist(playlistId, title) { it }

    override suspend fun editPlaylist(playlistId: Long, title: String, tags: List<String>, description: String, isPrivate: Boolean) {
        val names = tags.map { it.trim() }
        require(names.size >= 2 && names.all { it.length in 3..20 }) { "At least 2 tags of 3–20 characters" }
        updatePlaylist(playlistId, title) {
            // "unlisted" stays as it is unless the playlist becomes public.
            it.copy(tags = names.joinToString("|"), description = description.trim(), status = if (!isPrivate) "public" else if (it.status == "public") "private" else it.status)
        }
    }

    private suspend fun updatePlaylist(playlistId: Long, title: String, change: (PlaylistEditInfo) -> PlaylistEditInfo) {
        val t = title.trim()
        require(t.length >= 3) { "Title must be at least 3 characters" }
        require(!t.contains('<') && !t.contains('>')) { "Title must not contain < or >" }
        val (now, token) = editInfo(playlistId)
        val info = change(now)
        val body = buildJsonObject {
            put("id", info.id.toString())
            put("token", token)
            put("tags", info.tags)
            put("title", t)
            put("description", info.description)
            put("status", info.status)
        }.toString()
        val r = http.send("PUT", absolute(info.updateUrl), body, referer = "$base/playlist/$playlistId")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        PlaylistEditResponseParser.check(r.body, "Rename")
        playlistDetails.remove(playlistId)
    }

    override suspend fun emptyPlaylist(playlistId: Long, watchedOnly: Boolean) {
        val (doc, html) = fetchDoc("/playlist/$playlistId", "playlist")
        PlaylistEditParser.parse(doc, html) ?: throw ExtractorException.ActionFailed("Only your own playlists can be edited")
        clearList("/playlist/$playlistId", html, tokenFrom(doc), playlistId, watchedOnly)
    }

    override suspend fun removeWatchedFromWatchLater() {
        val (doc, html) = fetchDoc("/playlist/watchlater", "watch later")
        clearList("/playlist/watchlater", html, tokenFrom(doc), null, watchedOnly = true)
    }

    private suspend fun clearList(page: String, html: String, token: String, playlistId: Long?, watchedOnly: Boolean) {
        val url = PlaylistEditParser.emptyUrl(html, watchedOnly) ?: throw ExtractorException.ParseFailure("playlist", if (watchedOnly) "ajaxRemoveWatched" else "removeAllVideosFromPlaylist")
        val body = buildJsonObject { playlistId?.let { put("pid", it.toString()) }; put("token", token) }.toString()
        val r = http.send("DELETE", absolute(url), body, referer = "$base$page")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        PlaylistEditResponseParser.check(r.body, "Remove from playlist")
    }

    override suspend fun deletePlaylist(playlistId: Long) {
        val (info, _) = editInfo(playlistId)
        val url = info.deleteUrl ?: throw ExtractorException.ParseFailure("playlist", "playlistDeleteUrl")
        val r = http.send("DELETE", absolute(url), null, referer = "$base/playlist/$playlistId")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        PlaylistEditResponseParser.check(r.body, "Delete playlist")
    }

    /** `DELETE <actionBase><pid>/video_remove/<vid>?token=&vtype=1` → `{success:1, toaster}` (captured 2026-12-16). */
    override suspend fun removeFromPlaylist(playlistId: Long, videoId: Long) {
        val (info, token) = editInfo(playlistId)
        val url = absolute(info.actionBaseUrl.trimEnd('/') + "/$playlistId/video_remove/$videoId") + Query().add("token", token).add("vtype", "1")
        val r = http.send("DELETE", url, null, referer = "$base/playlist/$playlistId")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        PlaylistEditResponseParser.check(r.body, "Remove from playlist")
    }

    override suspend fun login(email: String, password: String): LoginResult {
        val home = http.get("$base/", referer = null)
        PageGuard.checkStatus(home.code, home.body, home.url, home.retryAfter)
        val form = LoginFormParser.parse(Jsoup.parse(home.body, home.url))
            ?: if (http.cookieJar.hasLoginCookie()) return LoginResult.NeedsBrowser("Already signed in on this session; sign out first.")
            else throw ExtractorException.ParseFailure("homepage", "form.js-loginForm")
        val fields = linkedMapOf(
            "redirect" to form.redirect,
            "user_id" to "",
            "intended_action" to "",
            "token" to form.token,
            "from" to form.from,
            "email" to email,
            "password" to password,
        )
        val r = http.postForm("$base/front/authenticate", fields, referer = "$base/")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        val result = LoginResponseParser.parse(r.body)
        if (result is LoginResult.Success && !http.cookieJar.hasLoginCookie()) {
            return LoginResult.NeedsBrowser("The site accepted the password but set no session cookie.")
        }
        return result
    }

    override suspend fun logout() {
        val link = LogoutLinkParser.parse(fetchDoc("/categories", "categories").first)
            ?: throw ExtractorException.ParseFailure("header", ".logOutOverlay a[href*=/user/logout]")
        val r = http.get(absolute(link), referer = "$base/")
        if (r.code >= 400) PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
    }

    // ---- GIFs ----

    private val gifRoot: String get() = if (segment == Segment.TRANS) "/transgender/gifs" else seg(SiteSection.GIFS, "/gifs")

    override suspend fun gifs(sort: GifSort, page: Int, period: Period): Page<GifSummary> {
        // Trans GIFs have no order options: `?o=tr` shows the newest too, and its second page doesn't exist.
        val order = if (segment == Segment.TRANS) GifSort.NEWEST else sort
        val q = Query().add("o", order.param).add("t", period.param.takeIf { order.supportsPeriod }).page(page)
        return GifListParser.parse(fetchDoc(gifRoot + q, "gifs", mobile = true).first, "gifs", page)
    }

    override suspend fun searchGifs(query: String, page: Int, sort: GifSearchSort, period: Period): Page<GifSummary> {
        val q = Query().add("search", query).add("o", sort.param).add("t", period.param.takeIf { sort.supportsPeriod }).page(page)
        return GifListParser.parse(fetchDoc("$gifRoot/search$q", "gif search", mobile = true).first, "gif search", page)
    }

    override suspend fun favouriteGifs(username: String, page: Int): Page<GifSummary> = ownList(page) {
        GifListParser.parse(fetchDoc("/users/${enc(username)}/gifs/favorites" + Query().page(page), "favourite gifs").first, "favourite gifs", page)
    }

    override suspend fun gif(id: Long): GifDetail {
        val (doc, html) = fetchDoc("/gif/$id", "gif page", mobile = true)
        return GifPageParser.parse(doc, html)
    }

    override suspend fun rateGif(gif: GifDetail, like: Boolean): RateResult {
        val url = gif.voteUrl ?: throw ExtractorException.ParseFailure("gif page", "data-vote-url")
        // gif-view-mobile.js: POST {value: 1|0, current: <that button's count>}.
        val current = (if (like) gif.likes else gif.dislikes) ?: 0
        val r = http.postForm(absolute(url), mapOf("value" to if (like) "1" else "0", "current" to current.toString()), referer = "$base/gif/${gif.id}")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return MediaRateParser.parse(r.body)
    }

    override suspend fun setGifFavourite(gif: GifDetail, favourite: Boolean): Boolean {
        val url = gif.favouriteUrl ?: throw ExtractorException.ParseFailure("gif page", "GIF_VIEW.favUrl")
        // gif-view-mobile.js: POST {toggle: isFav ? 0 : 1}; the answer's `toggle` is the new state.
        val r = http.postForm(absolute(url), mapOf("toggle" to if (favourite) "1" else "0"), referer = "$base/gif/${gif.id}")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return MediaRateParser.favourite(r.body) ?: favourite
    }

    // ---- Photos ----

    override suspend fun albums(query: String?, sort: AlbumSort, page: Int, segments: Set<PhotoSegment>, verified: Boolean): Page<AlbumSummary> {
        // `/albums/<names joined with "-", in alphabetical order>` takes `search`, `o` and `verified`; `/albums` alone is female-straight.
        val search = query?.trim()?.ifEmpty { null }
        val shown = segments.ifEmpty {
            val part = segment.effective(SiteSection.PHOTOS)
            // The site's search box looks through the uncategorized ones as well.
            PhotoSegment.defaults(part) + (if (search != null && part == Segment.STRAIGHT) setOf(PhotoSegment.UNCATEGORIZED) else emptySet())
        }
        val path = "/albums/" + shown.map { it.slug }.sorted().joinToString("-") +
            Query().add("search", search).add("o", sort.param).add("verified", "1".takeIf { verified }).page(page)
        val doc = fetchDoc(path, "albums", mobile = true).first
        AlbumListParser.tags(doc).takeIf { it.isNotEmpty() }?.let { albumTags = it }
        return AlbumListParser.parse(doc, "albums", page)
    }

    @Volatile private var albumTags: List<String> = emptyList()

    override suspend fun albumTags(): List<String> =
        albumTags.ifEmpty { AlbumListParser.tags(fetchDoc("/albums", "albums", mobile = true).first).also { albumTags = it } }

    override suspend fun album(id: Long, page: Int): Album =
        AlbumPageParser.parse(fetchDoc("/album/$id" + Query().page(page), "album", mobile = true).first, id, page)

    override suspend fun photo(id: Long): PhotoDetail {
        val (doc, html) = fetchDoc("/photo/$id", "photo page", mobile = true)
        val p = PhotoPageParser.parse(doc, html)
        // To a visitor without a login the site calls every photo a favourite.
        return if (http.cookieJar.hasLoginCookie()) p else p.copy(isFavourite = false)
    }

    override suspend fun ratePhoto(photo: PhotoDetail, like: Boolean): RateResult {
        val url = photo.rateUrl ?: throw ExtractorException.ParseFailure("photo page", "ALBUM_SHOW_IMAGE.rateUp")
        val current = (if (like) photo.likes else photo.dislikes) ?: 0
        val r = http.postForm(absolute(url), mapOf("value" to if (like) "1" else "0", "current" to current.toString()), referer = "$base/photo/${photo.id}")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return MediaRateParser.parse(r.body)
    }

    override suspend fun setPhotoFavourite(photo: PhotoDetail, favourite: Boolean): Boolean {
        // album-show_image-mobile.js: an empty POST to favoriteUrl, or to favoriteUrlRemove when already a favourite.
        val url = (if (favourite) photo.favouriteUrl else photo.removeFavouriteUrl)
            ?: throw ExtractorException.ParseFailure("photo page", "ALBUM_SHOW_IMAGE.favoriteUrl")
        val r = http.postEmpty(absolute(url), referer = "$base/photo/${photo.id}")
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        MediaRateParser.favourite(r.body)
        return favourite
    }

    override suspend fun favouritePhotos(username: String, page: Int): Page<PhotoSummary> = ownList(page) {
        PhotoGridParser.parse(fetchDoc("/users/${enc(username)}/photos/favorites" + Query().page(page), "favourite photos", mobile = true).first, page)
    }

    // ---- Shorts ----

    /** The Shorts API's own token (`/shorties` page `[data-token]`, renewed by `POST /shorties/token`). Secret. */
    @Volatile private var shortsToken: String? = null

    private suspend fun shortsStart(): Triple<String, Int?, Long?> {
        val (doc, html) = fetchDoc(if (segment.effective(SiteSection.SHORTS) == Segment.GAY) "/gay/shorties" else "/shorties", "shorts", mobile = true)
        val token = doc.selectFirst("#shorties[data-token]")?.attr("data-token")?.ifEmpty { null } ?: tokenFrom(doc)
        shortsToken = token
        embeddedShorts = ShortsParser.embedded(html)
        return Triple(token, ShortsParser.offset(html), ShortsParser.seed(html))
    }

    /** The Shorts the `/shorties` page itself carries (`JSON_SHORTIES`, the first 10): the feed's first batch. */
    private var embeddedShorts: List<Short> = emptyList()

    /** Headers of the site's `request()` helper. */
    private fun shortsHeaders(token: String) = mapOf(
        "Accept" to "application/json", "Content-Type" to "application/json", "X-Request-Token" to token,
    )

    /** GET with the Shorts token; on 403 the token is renewed once, like `fetchData`. */
    private suspend fun shortsGet(build: (String) -> String): String {
        var token = shortsToken ?: shortsStart().first
        var r = http.get(base + build(token), referer = "$base/shorties", extra = shortsHeaders(token))
        if (r.code == 403) {
            token = refreshShortsToken()
            r = http.get(base + build(token), referer = "$base/shorties", extra = shortsHeaders(token))
        }
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return r.body
    }

    private suspend fun refreshShortsToken(): String {
        val r = http.postEmpty("$base/shorties/token", referer = "$base/shorties", extra = mapOf("Accept" to "application/json"))
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return (ShortsParser.token(r.body) ?: throw ExtractorException.ParseFailure("shorts", "token")).also { shortsToken = it }
    }

    override suspend fun shorts(offset: Int?, seed: Long?): ShortsPage {
        SHORTS_CATEGORIES[segment]?.let { return shortsByTag(it, offset ?: 0, seed) }
        var o = offset
        var s = seed
        if (o == null) {
            val (_, po, ps) = shortsStart()
            // The page already holds the first batch; `/shorties/get` continues after it (ddOffset).
            val first = embeddedShorts
            if (first.isNotEmpty()) return ShortsPage(first, po ?: first.size, s ?: ps)
            o = po ?: 0; s = s ?: ps
        }
        val body = shortsGet { t -> "/shorties/get" + Query().add("token", t).add("offset", o.toString()).add("orientation", segment.effective(SiteSection.SHORTS).orientation).add("seed", s?.toString()) }
        return ShortsParser.parse(body, o, s)
    }

    override suspend fun shortsByTag(tag: ShortTag, offset: Int, seed: Long?): ShortsPage {
        require(tag.slug.matches(Regex("[A-Za-z0-9_-]+"))) { "bad tag" }
        // The site's request(): a 404 from /shorties/tag means "no such tag" → an empty feed.
        val body = try { shortsGet { t ->
            "/shorties/tag/${tag.slug}" + Query().add("orientation", segment.effective(SiteSection.SHORTS).orientation).add("offset", offset.toString())
                .add("type", tag.type).add("token", t).add("seed", seed?.toString())
        } } catch (e: ExtractorException.NotFound) { return ShortsPage(emptyList(), null, seed) }
        return ShortsParser.parse(body, offset, seed)
    }

    override suspend fun short(viewKey: String): Short {
        require(viewKey.matches(Regex("[A-Za-z0-9]+"))) { "bad viewkey" }
        suspend fun ask(token: String) = http.postJson("$base/shorties/getVideo",
            buildJsonObject { put("token", token); put("vkey", viewKey) }.toString(), referer = "$base/shorties")
        var r = ask(shortsToken ?: shortsStart().first)
        if (r.code == 403) r = ask(refreshShortsToken())
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
        return ShortsParser.single(r.body) ?: throw ExtractorException.NotFound("$base/shorties/$viewKey")
    }

    /** A Shorts write with the current token; on 403 (expired token) the token is renewed once and it is sent again. */
    private suspend fun shortsWrite(send: suspend (token: String) -> red.elevated.phmobile.extractor.http.FetchResult) {
        var r = send(shortsToken ?: shortsStart().first)
        if (r.code == 403) r = send(refreshShortsToken())
        PageGuard.checkStatus(r.code, r.body, r.url, r.retryAfter)
    }

    override suspend fun rateShort(short: Short, like: Boolean) = shortsWrite { token ->
        // likeDislikeAction: POST /shorties/rate?value&current&vkey&token, X-SVVT: 1.
        val current = (if (like) short.likes else short.dislikes) ?: 0
        val url = "$base/shorties/rate" + Query().add("value", if (like) "1" else "0").add("current", current.toString())
            .add("vkey", short.viewKey).add("token", token)
        http.postEmpty(url, referer = "$base/shorties", extra = shortsHeaders(token) + ("X-SVVT" to "1"))
    }

    override suspend fun setShortFavourite(short: Short, favourite: Boolean) = shortsWrite { token ->
        // favoriteAction: multipart {toggle: 1 add / 0 remove, vkey, token}, X-SVVT: 1.
        val fields = linkedMapOf("toggle" to if (favourite) "1" else "0", "vkey" to short.viewKey, "token" to token)
        val headers = shortsHeaders(token).filterKeys { it != "Content-Type" } + ("X-SVVT" to "1")
        http.postMultipart("$base/shorties/favourite", fields, referer = "$base/shorties", extra = headers)
    }

    override suspend fun setShortUploaderSubscribed(short: Short, subscribe: Boolean) = shortsWrite { token ->
        val id = short.uploaderId ?: throw ExtractorException.ParseFailure("short", "entityId")
        // The site's own script: channels ("Cpp") have their own pair of calls.
        val action = (if (short.uploaderType == "Cpp") "channelSubscribe" else "userSubscribe") + (if (subscribe) "Add" else "Remove")
        http.postEmpty("$base/shorties/$action" + Query().add("id", id.toString()).add("token", token), referer = "$base/shorties", extra = shortsHeaders(token))
    }

    // ---- helpers ----

    /**
     * The user's own lists (favourites, liked, subscriptions, playlists): when nothing has been added yet the site
     * sends the page without any list at all. A page that loaded (signed in, no error) but has no list is therefore
     * an empty list, not a changed site. Sign-in, network and rate-limit errors still come through.
     */
    private inline fun <T> ownList(page: Int, block: () -> Page<T>): Page<T> =
        try { block() } catch (e: ExtractorException.ParseFailure) { Page(emptyList(), page, null) }

    private fun videoUrl(vkey: String) = base + pagePath(vkey)

    private fun absolute(href: String) = core.absolute(href)

    private suspend fun list(pathAndQuery: String, pageName: String, page: Int): Page<VideoSummary> =
        VideoListParser.parse(fetchDoc(pathAndQuery, pageName).first, pageName, page)

    /**
     * Public video lists from the mobile layout, whose thumbnails are 480×270 (desktop: 320×180). If the mobile page
     * can't be read (a layout the parser doesn't know), or with [DesktopLists], the desktop page is used instead.
     */
    private suspend fun mobileList(pathAndQuery: String, pageName: String, page: Int, more: (Document, Page<VideoSummary>) -> Page<VideoSummary> = { _, found -> found }): Page<VideoSummary> =
        try {
            if (DesktopLists.wanted()) null
            else fetchDoc(pathAndQuery, pageName, mobile = true).first.let { more(it, MobileVideoListParser.parse(it, pageName, page)) }
        } catch (e: ExtractorException.ParseFailure) {
            null
        } ?: fetchDoc(pathAndQuery, pageName).first.let { more(it, VideoListParser.parse(it, pageName, page)) }

    /** [mobile]: fetch the site's mobile markup (GIF / photo / Shorts pages, see CookieOverrideInterceptor). */
    private suspend fun fetchDoc(pathAndQuery: String, pageName: String, mobile: Boolean = false, country: String? = null) =
        core.fetchDoc(pathAndQuery, pageName, mobile, country)

    private fun tokenFrom(doc: Document): String = core.tokenFrom(doc)

    private fun enc(s: String) = core.enc(s)
}

/**
 * Listing URL as the site's own filters script builds it (filters_core.js `_appendLegacyCategories`,
 * `_appendExcluded`, `_appendCommonParams`): two included categories → `/video/incategories/<slug>/<slug>`,
 * one → `c=<id>`; excluded → `exclude_category=<id>-<id>`; then `p`, `o`, `t`, durations.
 */
/** Categories that must all apply. `exclude_category` is the excluded categories' ids joined with "-" (13-35 = blowjob, anal). */
const val MAX_INCLUDE = 6

internal fun browsePath(f: BrowseFilters, page: Int): String {
    // The site's sidebar stops at 2, but /video/incategories/<a>/<b>/<c>… takes more (found by hand on the site).
    val include = f.include.take(MAX_INCLUDE)
    // The script sorts the slugs, but captured URLs keep the order they were picked (/incategories/anal/18-25),
    // and the site serves both; the picked order is used, like the captures.
    val path = if (include.size >= 2) "/video/incategories/" + include.joinToString("/") { it.slug } else "/video"
    val c = if (include.size == 1) include[0].id.toString() else f.categoryId?.takeIf { include.isEmpty() }?.toString()
    val q = Query()
        .add("c", c)
        .add("exclude_category", f.exclude.take(10).joinToString("-") { it.id.toString() }.ifEmpty { null })
        .add("p", f.production.param)
        .add("o", f.sort.param)
        .add("t", f.period.param.takeIf { f.sort.supportsPeriod })
        .add("min_duration", f.minDuration?.toString())
        .add("max_duration", f.maxDuration?.toString())
        .page(page)
    return path + q
}

/** Tiny ordered query builder; null values are skipped. */
internal class Query {
    private val parts = mutableListOf<Pair<String, String>>()

    fun add(key: String, value: String?): Query = apply { if (!value.isNullOrEmpty()) parts += key to value }
    fun page(page: Int): Query = add("page", page.takeIf { it > 1 }?.toString())

    override fun toString(): String =
        if (parts.isEmpty()) "" else parts.joinToString("&", prefix = "?") { (k, v) ->
            "${java.net.URLEncoder.encode(k, Charsets.UTF_8)}=${java.net.URLEncoder.encode(v, Charsets.UTF_8)}"
        }
}
