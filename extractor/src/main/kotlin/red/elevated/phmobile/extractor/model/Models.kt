package red.elevated.phmobile.extractor.model

import kotlinx.serialization.Serializable

/** One page of results. [nextPage] is null on the last page. [filtered] counts items dropped by ContentFilter. */
@Serializable
data class Page<T>(
    val items: List<T>,
    val page: Int,
    val nextPage: Int?,
    val filtered: Int = 0,
    /** Searches the site suggests beside a search; empty for every other list. */
    val related: List<String> = emptyList(),
)

@Serializable
enum class UploaderType { CHANNEL, MODEL, PORNSTAR, USER, UNKNOWN;
    /** Studios and pornstars, as opposed to people filming themselves. */
    val isProfessional: Boolean get() = this == CHANNEL || this == PORNSTAR
}

/** Whose videos count as homemade. The site's own "Homemade" also lists studios and pornstars. */
@Serializable
enum class HomemadeRule {
    /** Everybody but channels and pornstars. */
    NO_PROFESSIONALS,
    /** Only amateurs the site has verified. */
    VERIFIED_ONLY,
    /** Whatever the site lists. */
    AS_LISTED;

    fun allows(uploader: UploaderRef?): Boolean = when (this) {
        NO_PROFESSIONALS -> uploader?.type?.isProfessional != true
        VERIFIED_ONLY -> uploader?.isVerifiedAmateur == true
        AS_LISTED -> true
    }
}

@Serializable
data class UploaderRef(
    val name: String,
    /** Site-relative path, e.g. `/channels/futanari`, `/model/foo`, `/pornstar/bar`. */
    val path: String?,
    val type: UploaderType,
    val verified: Boolean = false,
) {
    /** Verified by the site, and neither a studio nor a pornstar. */
    val isVerifiedAmateur: Boolean get() = verified && !type.isProfessional
}

@Serializable
data class VideoSummary(
    val id: Long?,
    val viewKey: String,
    val title: String,
    val thumbnailUrl: String?,
    /** Muted looping preview clip (180p WebM), signed, valid ~1 h. */
    val previewUrl: String?,
    val durationSeconds: Int?,
    val views: Long?,
    val uploader: UploaderRef?,
    /** The site says the account has watched it. */
    val watched: Boolean = false,
) {
    val path: String get() = pagePath(viewKey)

    /** A clip someone cut from a video (see [isClipKey]). */
    val isClip: Boolean get() = isClipKey(viewKey)
}

/** Clips cut from a video have their own keys: `p` and hex digits (videos: hex, digits, or `ph…`). */
fun isClipKey(viewKey: String): Boolean = CLIP_KEY.matches(viewKey)
private val CLIP_KEY = Regex("p[0-9a-f]{8,}")

/** The page a key opens: `/view_video.php`, or `/view_clip.php` for clips. */
fun pagePath(viewKey: String): String = (if (isClipKey(viewKey)) "/view_clip.php" else "/view_video.php") + "?viewkey=$viewKey"

@Serializable
data class LinkRef(val name: String, val path: String)

/** Subscribe button state. The URLs carry the page token (secret). Channels use `/channel/…`, models/users `/user/…`. */
@Serializable
data class Subscription(
    val id: Long,
    val subscribed: Boolean,
    val subscribeUrl: String,
    val unsubscribeUrl: String,
)

@Serializable
enum class StreamFormat { HLS, MP4 }

@Serializable
data class StreamVariant(
    val format: StreamFormat,
    val height: Int,
    val width: Int?,
    val url: String,
    val isDefault: Boolean,
)

/** Seek-bar storyboard: each sprite is a [columns]×[rows] grid, one frame every [intervalSeconds]. */
@Serializable
data class SeekThumbnails(
    val sprites: List<String>,
    val intervalSeconds: Int,
    val frameWidth: Int,
    val frameHeight: Int,
    val columns: Int,
    val rows: Int,
)

/** Why a comment is reported; [id] is the site's number for it (`flagCommentTypes`). */
enum class CommentReport(val id: Int) { SPAM(1), MINORS(11), HATE(21), HARASSMENT(31), RULES(41) }

@Serializable
data class Comment(
    val author: String,
    val authorPath: String?,
    val dateText: String?,
    val message: String,
    val votes: Int,
    /** The site's comment id (a UUID). */
    val id: String? = null,
    /** `/api/v1/comment/<id>/rate?token=` (token-bearing: not persisted). */
    val rateUrl: String? = null,
    /** `/api/v1/comment/add?…&parent=<id>&token=` from the comment's Reply button (token-bearing). */
    val replyUrl: String? = null,
    /** The video's numeric id as the rate call wants it (`data-itemId`). */
    val itemId: String? = null,
    /** Only for the user's own new comments: `/api/v1/comment/<id>/delete?token=` (token-bearing). */
    val deleteUrl: String? = null,
    /** The user's vote in this session: 1 up, 0 down, null none. */
    val myVote: Int? = null,
    /** What the comment hangs on, as the vote call names it (`Gif`, `streamAchievementsComments`); null under videos. */
    val type: String? = null,
) {
    /** In a feed; these are voted on in another way than all others. */
    val inFeed: Boolean get() = type?.startsWith("stream") == true

    /** The copy that may be stored on disk: no token-bearing links. */
    fun withoutLinks() = copy(rateUrl = null, replyUrl = null, deleteUrl = null)
}

/** What happens from [atSeconds] on, in the site's words. */
@Serializable
data class ActionMark(val name: String, val atSeconds: Int)

/** The site's closed captions of a video: the file's address on the site, and whether a machine wrote them. Few videos have some. */
@Serializable
data class CaptionTrack(val path: String, val auto: Boolean = false)

/** One caption, shown from [startMs] until [endMs]; more than one line has line breaks. */
data class CaptionCue(val startMs: Long, val endMs: Long, val text: String)

/** How a VR video was filmed: how far around it goes and where in the picture the two eyes are. */
@Serializable
data class VrFormat(val degrees: Int, val eyes: Eyes) {
    enum class Eyes { ONE, LEFT_RIGHT, TOP_BOTTOM }
}

@Serializable
data class VideoDetail(
    val id: Long,
    val viewKey: String,
    val title: String,
    val durationSeconds: Int?,
    val views: Long?,
    val likes: Int?,
    val dislikes: Int?,
    val addedText: String?,
    /** ISO-8601 upload date from ld+json, if present. */
    val uploadDate: String?,
    val thumbnailUrl: String?,
    val uploader: UploaderRef?,
    val categories: List<LinkRef>,
    val tags: List<LinkRef>,
    val pornstars: List<LinkRef>,
    val streams: List<StreamVariant>,
    /** Unix seconds after which [streams] URLs stop working; re-fetch the page then. */
    val streamsExpireAt: Long?,
    val isVertical: Boolean,
    val width: Int?,
    val height: Int?,
    val seekThumbnails: SeekThumbnails?,
    val isFavourite: Boolean,
    val commentCount: Int?,
    val comments: List<Comment>,
    val related: List<VideoSummary>,
    val recommended: List<VideoSummary>,
    /** Per-page anti-CSRF token for write actions. Secret: never log or persist. */
    val actionToken: String?,
    /** `/video/get_media?…` indirection that lists progressive MP4s (see SiteApi.progressiveStreams). */
    val progressiveSource: String? = null,
    val uploaderAvatar: String? = null,
    val subscription: Subscription? = null,
    /** `form#mainCommentForm[action]`: `/api/v1/comment/add?id=&type=Video&vkey=&token=` (token-bearing). */
    val commentAddUrl: String? = null,
    /** Clips only: the full video the clip was cut from. */
    val fullVideo: LinkRef? = null,
    /** The languages spoken in it; mostly the site doesn't know. */
    val languages: List<SpokenLanguage> = emptyList(),
    /** Up to four playlists by others that contain the video. */
    val inPlaylists: List<PlaylistCard> = emptyList(),
    /** How often each five seconds of the video were watched (the site's own heat line); empty where it shows none. */
    val hotspots: List<Int> = emptyList(),
    /** Set where clips may be cut from this video. */
    val clipSource: ClipSource? = null,
    /** The site's "jump to" marks, in the order of the video; mostly studio videos have some. */
    val marks: List<ActionMark> = emptyList(),
    /** Set for a VR video. */
    val vr: VrFormat? = null,
    /** Set where the site has closed captions for the video. */
    val captions: CaptionTrack? = null,
) {
    /** A clip plays like a video, but the site's like, favourite, playlist and comment calls don't take it. */
    val isClip: Boolean get() = isClipKey(viewKey)

    val ratingPercent: Int?
        get() {
            val up = likes ?: return null
            val total = up + (dislikes ?: 0)
            return if (total == 0) null else (up * 100 / total)
        }
}

@Serializable
data class Category(
    val id: Int?,
    val name: String,
    val path: String,
    val imageUrl: String?,
    val videoCount: Long?,
)

@Serializable
data class Performer(
    val name: String,
    val path: String,
    val imageUrl: String?,
    val rank: Int?,
    val videoCountText: String?,
    val viewsText: String?,
    val verified: Boolean,
)

@Serializable
data class Channel(
    val name: String,
    val path: String,
    val id: Long?,
    val subscribed: Boolean,
    val videos: Page<VideoSummary>?,
    /** Token taken from the subscribe button; secret. */
    val actionToken: String?,
    val subscription: Subscription? = null,
    val avatarUrl: String? = null,
    /** Wide banner (`#coverPictureDefault`, ~1323×270). */
    val coverUrl: String? = null,
    val subscriberCount: Long? = null,
    val videoViews: Long? = null,
    /** Bio (`.aboutMeSection`) or a channel's description (`.cdescriptions`). */
    val about: String? = null,
    /** Profile facts as shown: "Gender: Female", "Height: 5 ft 1 in (155 cm)", … (`.infoPiece`). */
    val facts: List<String> = emptyList(),
    /** The profile's own sub-pages the page links to ("/gifs", "/clips", "/photos"…): the site only links what exists. */
    val sections: Set<String> = emptySet(),
    /** The site's user id behind a model, pornstar or user profile (`[data-user-id]`), which the Shorts API asks for. */
    val userId: Long? = null,
    /** The person's own site and social pages ("Official Site", "Twitter"), with full addresses. Partner links are left out. */
    val links: List<LinkRef> = emptyList(),
)

@Serializable
data class Suggestions(
    val queries: List<String>,
    val models: List<LinkRef>,
)

@Serializable
data class CurrentUser(val username: String, val profilePath: String)

@Serializable
data class Playlist(
    val id: Long,
    val title: String,
    val videoCount: Int?,
    val thumbnailUrl: String?,
    val isPrivate: Boolean = false,
)

@Serializable
data class ChannelSummary(val name: String, val path: String, val imageUrl: String?, val rank: Int?)

@Serializable
data class RateResult(val likes: Int?, val dislikes: Int?, val message: String?)

/** `/channels?o=`: the directory's own tabs (each pages, unlike the `/channels` landing page). A–Z goes by letter (`l=`). */
@Serializable
enum class ChannelListSort(val label: String, val param: String) {
    POPULAR("Most popular", "rk"), TRENDING("Trending", "tr"), NEWEST("Most recent", "mr"), NAME("A–Z", "al")
}

/** `/channels/search?o=`. */
@Serializable
enum class ChannelSearchSort(val param: String?) {
    RELEVANCE(null), POPULAR("rk"), SUBSCRIBERS("sub"), MOST_VIEWED("mv"), MOST_VIDEOS("nv"), TRENDING("tr"), UPDATED("mru"), NEWEST("mrj"),
}

/** `/pornstars/search?o=`. */
@Serializable
enum class PerformerSearchSort(val param: String?) { RELEVANCE(null), POPULAR("mp"), MOST_VIEWED("mv"), MOST_VIDEOS("nv") }

/** `/users/<name>/videos/favorites?o=`. */
@Serializable
enum class FavouriteSort(val param: String?) { NEWEST(null), OLDEST("oldest"), MOST_VIEWED("mv"), TOP_RATED("tr"), LONGEST("lg") }

/** `/users/<name>/playlists/favorites?o=`. */
@Serializable
enum class FavouritePlaylistSort(val param: String?) { NEWEST(null), TOP_RATED("tr"), NAME("playlistsByTitleAsc"), NAME_DOWN("playlistsByTitleDesc") }

/** `/pornstars?performerType=`: everyone, verified pornstars or verified amateur models. */
@Serializable
enum class PerformerType(val label: String, val param: String?) { ALL("All", null), PORNSTARS("Pornstars", "pornstar"), AMATEURS("Amateurs", "amateur") }

/** `/pornstars?o=`. [periods]: what the order can be narrowed to; the others take no `t`. */
@Serializable
enum class PerformerSort(val label: String, val param: String?, val periods: List<PerformerPeriod> = emptyList()) {
    POPULAR("Most popular", null, listOf(PerformerPeriod.WEEK, PerformerPeriod.MONTH, PerformerPeriod.YEAR)), TRENDING("Trending", "t"),
    MOST_VIEWED("Most viewed", "mv", listOf(PerformerPeriod.DAY, PerformerPeriod.WEEK, PerformerPeriod.MONTH, PerformerPeriod.ALL_TIME)),
    MOST_SUBSCRIBED("Most subscribed", "ms"), MOST_VIDEOS("Most videos", "nv"), NAME("A–Z", "a"), RANDOM("Random", "r"),
}

/** `/pornstars?gender=`. */
@Serializable
enum class PerformerGender(val label: String, val param: String?) {
    ANY("Any gender", null), FEMALE("Women", "female"), MALE("Men", "male"), TRANS_WOMAN("Trans women", "m2f"), TRANS_MAN("Trans men", "f2m")
}

@Serializable
data class PerformerFilters(
    val type: PerformerType = PerformerType.ALL,
    val sort: PerformerSort = PerformerSort.POPULAR,
    val gender: PerformerGender = PerformerGender.ANY,
    /** Only for the orders with [PerformerSort.periods]; see [shownPeriod]. */
    val period: PerformerPeriod = PerformerPeriod.MONTH,
    val ethnicity: PerformerEthnicity? = null,
    val hair: PerformerHair? = null,
    val breasts: PerformerBreasts? = null,
    val cup: PerformerCup? = null,
    /** Null: either. */
    val tattoos: Boolean? = null,
    val piercings: Boolean? = null,
) {
    /** How many filters narrow the list (the order doesn't). */
    val active: Int get() = listOf(ethnicity, hair, breasts, cup, tattoos, piercings).count { it != null } +
        (if (gender != PerformerGender.ANY) 1 else 0) + (if (type != PerformerType.ALL) 1 else 0)

    /** The period of the list: [period], or this month where the order has no such period. Null: it has none at all. */
    val shownPeriod: PerformerPeriod? get() = if (sort.periods.isEmpty()) null else period.takeIf { it in sort.periods } ?: PerformerPeriod.MONTH
}

/**
 * `/pornstars?t=`. Without it the most popular are this month's and the most viewed those of all time. `t=a` is this year for the
 * former and all time for the latter. (The site's menu also links `age=`, which changes nothing: tried 2026-12-27.)
 */
@Serializable
enum class PerformerPeriod(val param: String) { DAY("t"), WEEK("w"), MONTH("m"), YEAR("a"), ALL_TIME("a") }

/** `/pornstars?ethnicity=`. */
@Serializable
enum class PerformerEthnicity(val param: String) {
    ASIAN("asian"), BLACK("black"), INDIAN("indian"), LATIN("latin"), MIDDLE_EASTERN("middle eastern"), WHITE("white"), MIXED("mixed"), OTHER("other"),
}

/** `/pornstars?hair=`. */
@Serializable
enum class PerformerHair(val param: String) {
    BLONDE("blonde"), BRUNETTE("brunette"), BLACK("black"), RED("red"), AUBURN("auburn"), GREY("grey"), BALD("bald"), VARIOUS("various"), OTHER("other"),
}

/** `/pornstars?breasttype=`. */
@Serializable
enum class PerformerBreasts(val param: String) { NATURAL("natural"), FAKE("fake") }

/** `/pornstars?cup=`. */
@Serializable
enum class PerformerCup(val label: String, val param: String) { A("A", "a"), B("B", "b"), C("C", "c"), D("D", "d"), E("E", "e"), F_AND_MORE("F–Z", "f-z") }

/**
 * Sort orders for `/video`. `param` is the `o` query value (null = site default). [usualPeriod]: only the orders with a period have
 * one, it is what the site shows by itself, so that the list is not the same every day.
 */
@Serializable
enum class BrowseSort(val param: String?, val usualPeriod: Period? = null) {
    FEATURED(null), HOTTEST("ht"), MOST_VIEWED("mv", Period.WEEK), TOP_RATED("tr", Period.MONTH), NEWEST("cm"), LONGEST("lg");

    val supportsPeriod: Boolean get() = usualPeriod != null
}

@Serializable
enum class SearchSort(val param: String?, val supportsPeriod: Boolean = false) {
    RELEVANCE(null), MOST_RECENT("mr"), MOST_VIEWED("mv", true), TOP_RATED("tr", true), LONGEST("lg")
}

/** `t=`. Lists without it show this week (most viewed) or this month (top rated); only the video search shows all time then. */
@Serializable
enum class Period(val param: String) { ALL("a"), DAY("t"), WEEK("w"), MONTH("m"), YEAR("y") }

/** Homemade: the app also leaves out what channels and pornstars uploaded, which the site lists there too. */
@Serializable
enum class Production(val param: String?) { ALL(null), PROFESSIONAL("professional"), HOMEMADE("homemade") }

@Serializable
/**
 * Uploader video order. Channels: `/videos?o=vi|ra`; pornstars and models: `/videos?o=mv|tr|lg` (captured 2026-12-16).
 * Longest exists only for pornstars and models.
 */
enum class ChannelSort(val param: String?, val performerParam: String?) {
    NEWEST(null, null), MOST_VIEWED("vi", "mv"), TOP_RATED("ra", "tr"), LONGEST(null, "lg")
}

@Serializable
data class SearchFilters(
    val sort: SearchSort = SearchSort.RELEVANCE,
    val period: Period = Period.ALL,
    val production: Production = Production.ALL,
    /** Minutes. */
    val minDuration: Int? = null,
    /** Minutes. */
    val maxDuration: Int? = null,
    /** Only videos in HD. */
    val hd: Boolean = false,
)

@Serializable
data class BrowseFilters(
    val sort: BrowseSort = BrowseSort.FEATURED,
    val period: Period = Period.ALL,
    val production: Production = Production.ALL,
    val categoryId: Int? = null,
    val minDuration: Int? = null,
    val maxDuration: Int? = null,
    /** Categories that must all apply (up to MAX_INCLUDE; 2+ use /video/incategories/a/b/…). */
    val include: List<FilterCategory> = emptyList(),
    /** Up to 10 categories to leave out (`exclude_category`). */
    val exclude: List<FilterCategory> = emptyList(),
)

/** A category as the listing pages' filter menu describes it: id, URL slug, display name. */
@Serializable
data class FilterCategory(val id: Int, val slug: String, val name: String)

/**
 * The site's Straight / Gay / Sapphic / Trans switch. It is only the URL: gay pages live under `/gay/…` (home
 * `/gayporn`), sapphic under `/lesbian/…`; trans has its own landing page (`/transgender`) and otherwise uses the
 * default site. Gay photos are under `/albums/gay` (`/gay/albums` → 404); sapphic and trans Shorts are categories.
 */
enum class Segment(val label: String, val homePath: String, val prefix: String, val playlistsPath: String) {
    STRAIGHT("Straight", "/", "", "/playlists"),
    GAY("Gay", "/gayporn", "/gay", "/gay/playlists"),
    SAPPHIC("Sapphic", "/lesbian", "/lesbian", "/lesbian/playlists"),
    // Trans pages its own home page (/transgender?page=N) and has no `/transgender/video`.
    TRANS("Trans", "/transgender", "", "/transgender/playlists"),
    ;

    /** `orientation` for the Shorts API and autocomplete: "gay" on the gay site, "straight" everywhere else (site JS). */
    val orientation: String get() = if (this == GAY) "gay" else "straight"

    /**
     * Which parts of the site exist in this part. Straight and gay have everything (gay photos are `/albums/gay`, the
     * link in the gay menu), and so has sapphic (`/lesbian/gifs`, `/albums/female-lesbian`, a category of Shorts); trans has
     * its home page, playlist directory, GIFs (`/transgender/gifs`, newest first only), photos
     * (`/albums/female-straight-transgender`) and Shorts (a category of them, linked from its home page), but no video,
     * category, pornstar or channel lists of its own.
     */
    fun supports(section: SiteSection): Boolean = when (this) {
        STRAIGHT -> true
        GAY -> true
        SAPPHIC -> true
        TRANS -> section in setOf(SiteSection.HOME, SiteSection.PLAYLISTS, SiteSection.PHOTOS, SiteSection.GIFS, SiteSection.SHORTS)
    }

    /** The part a section is actually loaded from: this one, or straight where this part has no such section. */
    fun effective(section: SiteSection): Segment = if (supports(section)) this else STRAIGHT
}

/** Parts of the site that depend on Straight / Gay / Sapphic / Trans. */
enum class SiteSection(val label: String) {
    HOME("home page"), VIDEOS("videos"), CATEGORIES("categories"), PORNSTARS("pornstars"), CHANNELS("channels"),
    PLAYLISTS("playlists"), GIFS("GIFs"), PHOTOS("photos"), SHORTS("Shorts"),
}

/** What else than a video has comments. [what] names it when the list is loaded, [type] in all that is sent. */
enum class CommentOn(val what: String, val type: String) { GIF("gif", "Gif"), PHOTO("photo", "AlbumPhoto"), PLAYLIST("playlist", "Playlist") }

/** A playlist as its own page describes it. */
data class PlaylistDetail(
    val id: Long,
    val title: String?,
    val owner: UploaderRef?,
    val views: Long?,
    val ratingPercent: Int?,
    val tags: List<String>,
    val description: String?,
    /** The signed-in account made it and may change it. */
    val isOwn: Boolean,
    val isPrivate: Boolean,
)

/** A playlist made by someone else, as listed in the public directory (`/playlists`) or the user's favourites. */
@Serializable
data class PlaylistCard(
    val id: Long,
    val title: String,
    val thumbnailUrl: String?,
    val videoCount: Int?,
    val views: Long?,
    val favourites: Long?,
    /** Performers named under the card ("Anastasia Knight, Alex Adams…"). */
    val performers: List<String> = emptyList(),
    /** Who made it; only the playlists under a video say so. */
    val owner: String? = null,
)

/** `/playlists` sort: the site's default order, `o=mr` (most recent), `o=tr` (top rated). */
enum class PlaylistSort(val label: String, val param: String?) { DEFAULT("Most viewed"), MOST_RECENT("Most recent", "mr"), TOP_RATED("Top rated", "tr");
    constructor(label: String) : this(label, null)
}

/** `/playlists?o=mv|tr&t=` (captured 2026-12-16: t, w, m, a on every segment's most-viewed and on top rated). Without `t` the most viewed are this month's. */
enum class PlaylistPeriod(val label: String, val param: String) { ALL("All time", "a"), DAY("Today", "t"), WEEK("This week", "w"), MONTH("This month", "m") }

/** Someone in a profile's subscription lists (users, pornstars or channels). */
@Serializable
data class ProfileCard(val name: String, val path: String, val imageUrl: String?, val verified: Boolean = false)

/** An achievement badge on a model/pornstar profile (`ul.achievementsUl`); the badges are CSS sprites, so text only. */
@Serializable
data class Achievement(val title: String, val description: String?, val progress: String?)

/** One entry of a profile's activity stream: "<name> uploaded 1 new video! 5 months ago", and the videos or people. */
@Serializable
data class StreamItem(val text: String, val videos: List<VideoSummary>, val people: List<ProfileCard>)

/** `/users/<name>/subscriptions`, `/pornstar_subscriptions`, `/channel_subscriptions`. */
enum class SubscriptionKind(val label: String, val pathSuffix: String) {
    USERS("Users", "/subscriptions"), PORNSTARS("Pornstars", "/pornstar_subscriptions"), CHANNELS("Channels", "/channel_subscriptions")
}

/** The order of the lists of [SubscriptionKind] (`?orderby=`). The site has different ones for each kind. */
enum class SubscriptionSort(val kind: SubscriptionKind, val param: String) {
    NEWEST_USERS(SubscriptionKind.USERS, "recent_subscribers"), LAST_ONLINE(SubscriptionKind.USERS, "recent_logins"), NEW_MEMBERS(SubscriptionKind.USERS, "recent_users"),
    NEWEST_PORNSTARS(SubscriptionKind.PORNSTARS, "recent_subscriptions"), NAME(SubscriptionKind.PORNSTARS, "alphabetical"), MOST_VIDEOS(SubscriptionKind.PORNSTARS, "number_of_videos"),
    NEWEST_CHANNELS(SubscriptionKind.CHANNELS, "recent_subscribers"), RANK(SubscriptionKind.CHANNELS, "channel_rank");

    companion object {
        fun of(kind: SubscriptionKind) = entries.filter { it.kind == kind }
    }
}
