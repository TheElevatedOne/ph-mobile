package red.elevated.phmobile.extractor.model

import kotlinx.serialization.Serializable

/** What a feed entry is about. */
@Serializable
enum class FeedItemKind { VIDEOS, POST, PHOTOS, GIFS, PLAYLIST, COMMENTS, ACHIEVEMENT, SUBSCRIPTIONS, OTHER }

/** One entry of a feed: who did what, when, and what came with it. */
@Serializable
data class FeedItem(
    val kind: FeedItemKind,
    /** The site's own name for the kind of entry (`stream_posts_users`); votes need it. */
    val table: String,
    val id: String?,
    val author: ProfileCard,
    /** "uploaded 1 new video!", without the name, in the site's language. */
    val action: String,
    val dateText: String?,
    /** The entry's own page on the site. */
    val path: String? = null,
    /** What a member wrote. */
    val text: String? = null,
    val videos: List<VideoSummary> = emptyList(),
    /** Comments left on [videos], by view key ("commented on 3 videos"). */
    val remarks: Map<String, String> = emptyMap(),
    val people: List<ProfileCard> = emptyList(),
    val album: FeedAlbum? = null,
    val playlist: LinkRef? = null,
    val gifs: List<GifSummary> = emptyList(),
    /** Null where the site shows no votes for this kind of entry. */
    val votes: Int? = null,
    val comments: List<Comment> = emptyList(),
    /** `/api/v1/comment/add?id=…&token=` (token-bearing: not persisted). Null where nobody can comment. */
    val commentUrl: String? = null,
    /** `/api/v1/stream/<id>/remove?…&token=` (token-bearing); takes an own entry away for everybody. */
    val removeUrl: String? = null,
) {
    val canVote: Boolean get() = votes != null && id != null
}

@Serializable
data class FeedAlbum(val id: Long, val title: String, val photos: List<PhotoSummary>, val total: Int?)

/** `/community?content=`. */
@Serializable
enum class CommunityContent(val param: String?) { ALL(null), VIDEOS("videos"), PHOTOS("albums"), PLAYLISTS("playlists"), POSTS("posts") }

/** `/community?member=`. */
@Serializable
enum class CommunityMembers(val param: String?) { ALL(null), VERIFIED("verified"), PARTNERS("partner"), MODELS("verifiedModel") }

/** `/community?section=`; the site calls gay "Gay (Bisexual, Solomale)". */
@Serializable
enum class CommunitySection(val param: String?) { STRAIGHT(null), GAY("gay"), TRANS("transgender"), ALL("all") }

@Serializable
data class CommunityFilters(
    val content: CommunityContent = CommunityContent.ALL,
    val members: CommunityMembers = CommunityMembers.ALL,
    val section: CommunitySection = CommunitySection.STRAIGHT,
    /** Newest first instead of the site's "top". */
    val newest: Boolean = false,
)

/** `/feeds?section=`: what the people and channels the account follows did. */
@Serializable
enum class FeedSection(val param: String?) {
    ALL(null), VIDEOS("videos"), PEOPLE_VIDEOS("pornstars_models"), CHANNEL_VIDEOS("channels"), PHOTOS("albums"), PLAYLISTS("playlists"),
    POSTS("posts"), COMMENTS("comments"), FAVOURITES("favourites"),
}

/** `/user/search?gender=`. */
@Serializable
enum class MemberGender(val param: Int) {
    ANY(0), MAN(1), WOMAN(2), COUPLE(3), TRANS_WOMAN(5), TRANS_MAN(9), WOMEN_COUPLE(6), MEN_COUPLE(7), NON_BINARY(11), GROUP(8), OTHER(10),
}

/** `/user/search?orientation=`. */
@Serializable
enum class MemberOrientation(val param: Int) { ANY(0), STRAIGHT(2), GAY(1), BISEXUAL(3), LESBIAN(7), TRANSGENDER(6) }

/** `/user/search?relation=`. */
@Serializable
enum class MemberRelation(val param: Int) { ANY(0), SINGLE(1), TAKEN(2), OPEN(3) }

/** The site's "Advanced Member Search". */
@Serializable
data class MemberFilters(
    val name: String = "",
    val gender: MemberGender = MemberGender.ANY,
    val orientation: MemberOrientation = MemberOrientation.ANY,
    val relation: MemberRelation = MemberRelation.ANY,
    /** Null: any age. */
    val ages: AgeRange? = null,
    val online: Boolean = false,
    val verified: Boolean = false,
    val withPicture: Boolean = false,
    val withVideos: Boolean = false,
    val withPhotos: Boolean = false,
    val withPlaylists: Boolean = false,
    /** Newest members first instead of the most popular. */
    val newest: Boolean = false,
)

@Serializable
data class AgeRange(val from: Int, val to: Int)

/** Lists of members the site keeps (`/user/discover/…`). */
@Serializable
enum class MemberList(val path: String) {
    POPULAR_VERIFIED("/user/discover/popular_verified_members"),
    MOST_VIEWED("/user/discover/most_viewed_users"),
    MOST_SUBSCRIBED_MODELS("/user/discover/most_subscribed_models"),
    MOST_SUBSCRIBED_USERS("/user/discover/most_subscribed_users"),
    HIGHEST_RATED_VIDEOS("/user/discover/highest_rated_videos"),
    BEST_ALBUMS("/user/discover/best_photo_albums"),
    TOP_COMMENTERS("/user/discover/top_commenters"),
    ACTIVE_POSTERS("/user/discover/active_posters"),
}

/** One conversation of the inbox, or the row of "uploaded a new video" notices from one person ([isVideoNotice]). */
@Serializable
data class Conversation(
    val userId: Long,
    val name: String,
    val imageUrl: String?,
    val profilePath: String?,
    val verified: Boolean,
    val lastMessage: String,
    /** `2026-12-25 06:26:21`, the site's clock (UTC). */
    val lastAt: String?,
    val lastAtText: String?,
    val unread: Int,
    val isRequest: Boolean = false,
    /** The request's own number, for answering it. */
    val requestId: Long? = null,
    val isVideoNotice: Boolean = false,
    /** 1 user or model, 2 channel…: the notice calls want it back. */
    val senderType: Int = 0,
    val muted: Boolean = false,
)

@Serializable
data class ChatMessage(
    val id: Long,
    val mine: Boolean,
    /** Plain text; null for a [video] notice. */
    val text: String?,
    val at: String?,
    val atText: String?,
    val video: VideoSummary? = null,
)

data class ChatThread(
    val conversation: Conversation,
    /** Oldest first. */
    val messages: List<ChatMessage>,
    /** Older messages exist. */
    val hasOlder: Boolean,
    /** False where the site takes no message: a request that isn't answered yet, or a list of notices. */
    val canReply: Boolean,
)

data class Inbox(val conversations: List<Conversation>, val hasMore: Boolean, val requests: Int)

/** One line of the notifications: [html]-free text, where it leads, and its picture. */
@Serializable
data class SiteNotification(val text: String, val path: String?, val imageUrl: String?, val dateText: String?)

/** A monthly contest of the site: its videos are voted on. [date] is `2026-10`, null for the running one. */
@Serializable
data class Contest(val title: String, val period: String?, val imageUrl: String?, val date: String?)

@Serializable
data class ContestEntry(val video: VideoSummary, val name: String, val imageUrl: String?, val place: String?, /** The entry's page, where it is voted for. */ val path: String?)

/** A winner on the hall of fame. */
@Serializable
data class HallOfFamer(val name: String, val path: String, val imageUrl: String?, val title: String?, val prize: String?, val views: String?, val videos: String?, val subscribers: String?)

data class HallOfFame(val people: List<HallOfFamer>, val videos: List<VideoSummary>)
