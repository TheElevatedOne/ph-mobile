package red.elevated.phmobile.extractor.model

import kotlinx.serialization.Serializable

// ---- GIFs (`/gifs`, `/gifs/search`, `/gif/<id>`) ----

/** One GIF tile. The clips are short muted loops; [mp4Url]/[webmUrl] are signed (`validto`, a few hours). */
@Serializable
data class GifSummary(
    val id: Long,
    val title: String,
    /** Still frame (`data-jpg` / `img src`). */
    val posterUrl: String?,
    val mp4Url: String?,
    val webmUrl: String?,
) {
    val path: String get() = "/gif/$id"
}

/** `/gifs?o=`, with [usualPeriod] as in [BrowseSort]. */
@Serializable
enum class GifSort(val param: String?, val usualPeriod: Period? = null) {
    NEWEST(null), MOST_VIEWED("mv", Period.WEEK), TOP_RATED("tr", Period.MONTH);

    val supportsPeriod: Boolean get() = usualPeriod != null
}

/** `/gifs/search?o=`. */
@Serializable
enum class GifSearchSort(val param: String?, val usualPeriod: Period? = null) {
    RELEVANCE(null), NEWEST("mr"), MOST_VIEWED("mv", Period.WEEK), TOP_RATED("tr", Period.MONTH);

    val supportsPeriod: Boolean get() = usualPeriod != null
}

/** What GIFs can be narrowed to. The site doesn't know this year here: `t=y` shows today's. */
val GIF_PERIODS: List<Period> = Period.entries - Period.YEAR

@Serializable
data class GifDetail(
    val id: Long,
    val title: String,
    val posterUrl: String?,
    val mp4Url: String?,
    val webmUrl: String?,
    val views: Long?,
    val ratingPercent: Int?,
    val likes: Int?,
    val dislikes: Int?,
    val addedText: String?,
    /** The video the GIF was cut from (`From: …`), and where in it (`16:25`). */
    val sourceVideo: LinkRef?,
    val sourceTimestamp: String?,
    /** Tags link to GIF searches; [LinkRef.path] is the search term. */
    val tags: List<LinkRef>,
    val creator: UploaderRef?,
    val isFavourite: Boolean,
    /** `data-vote-url` / `GIF_VIEW.favUrl`: carry the page token. Secret. */
    val voteUrl: String?,
    val favouriteUrl: String?,
    val related: List<GifSummary>,
    /** The real `.gif` file; much larger than [mp4Url]. */
    val gifUrl: String? = null,
) {
    val sourceSeconds: Int? get() = red.elevated.phmobile.extractor.parser.Text.parseDuration(sourceTimestamp)
}

// ---- Photos (`/albums`, `/album/<id>`, `/photo/<id>`) ----

@Serializable
data class AlbumSummary(
    val id: Long,
    val title: String,
    val coverUrl: String?,
    val photoCount: Int?,
    val ratingPercent: Int?,
) {
    val path: String get() = "/album/$id"
}

@Serializable
enum class AlbumSort(val param: String?) { FEATURED(null), MOST_RECENT("mr"), MOST_VIEWED("mv"), TOP_RATED("tr") }

/** Kinds of photo albums; any of them can be shown together (`/albums/female-gay-straight`). */
@Serializable
enum class PhotoSegment(internal val slug: String) {
    SOLO_FEMALE("female"), STRAIGHT("straight"), SAPPHIC("lesbian"), SOLO_MALE("male"), GAY("gay"), TRANS("transgender"), MISC("misc"), UNCATEGORIZED("uncategorized");

    companion object {
        /** What a part of the site starts with, as its own menu links it. */
        fun defaults(segment: Segment): Set<PhotoSegment> = when (segment) {
            Segment.STRAIGHT -> setOf(SOLO_FEMALE, STRAIGHT)
            Segment.GAY -> setOf(GAY)
            Segment.SAPPHIC -> setOf(SOLO_FEMALE, SAPPHIC)
            Segment.TRANS -> setOf(SOLO_FEMALE, STRAIGHT, TRANS)
        }
    }
}

/** A photo tile in an album or a favourites list. */
@Serializable
data class PhotoSummary(
    val id: Long,
    val imageUrl: String?,
    val ratingPercent: Int?,
    val views: Long?,
) {
    val path: String get() = "/photo/$id"
}

@Serializable
data class Album(
    val id: Long,
    val title: String,
    val owner: UploaderRef?,
    val ratingPercent: Int?,
    val views: Long?,
    val tags: List<LinkRef>,
    val photos: Page<PhotoSummary>,
)

@Serializable
data class PhotoDetail(
    val id: Long,
    val imageUrl: String?,
    val albumId: Long?,
    val albumTitle: String?,
    /** Neighbouring photos in the album (`.navArrow`). */
    val previousId: Long?,
    val nextId: Long?,
    val views: Long?,
    val ratingPercent: Int?,
    val addedText: String?,
    val owner: UploaderRef?,
    val likes: Int?,
    val dislikes: Int?,
    val isFavourite: Boolean,
    /** From `ALBUM_SHOW_IMAGE`; carry the page token. Secret. */
    val rateUrl: String?,
    val favouriteUrl: String?,
    val removeFavouriteUrl: String?,
)

// ---- Shorts (`/shorties`) ----

/** A Shorts tag pill: `type` is `category` or `tag`, as the site's `/shorties/tag/<slug>?type=` takes it. */
@Serializable
data class ShortTag(val name: String, val slug: String, val type: String)

@Serializable
data class Short(
    val videoId: Long,
    val viewKey: String,
    val title: String,
    val posterUrl: String?,
    /** HLS variants (`mediaDefinitions`). Signed, short-lived. */
    val streams: List<StreamVariant>,
    val likes: Int?,
    val dislikes: Int?,
    val commentCount: Int?,
    val isFavourite: Boolean,
    /** `userVoteDetail`: 1 liked, 0 disliked, -1 none. */
    val userVote: Int,
    val uploaderName: String?,
    val uploaderPath: String?,
    val uploaderAvatar: String?,
    val tags: List<ShortTag>,
    /** Where playback starts, in ms: the action, not the beginning (see ShortsParser.startMs). */
    val startMs: Long = 0,
    /** Length of the branded intro at the start of the stream, skipped when the Short loops. 0 = none. */
    val introMs: Long = 0,
    val durationSeconds: Int? = null,
    /** The uploader's numeric id (`entityId`), for subscribing from the Short. */
    val uploaderId: Long? = null,
    val isSubscribed: Boolean = false,
    /** `entityType`: "Mpp" (model or pornstar), "Cpp" (channel) or "User". */
    val uploaderType: String? = null,
    val uploaderVerified: Boolean = false,
)

/** One batch of the Shorts feed. Pass [offset] and [seed] back to get the next batch. */
@Serializable
data class ShortsPage(val items: List<Short>, val offset: Int?, val seed: Long?)
