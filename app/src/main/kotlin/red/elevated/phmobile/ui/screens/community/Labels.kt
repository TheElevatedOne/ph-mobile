package red.elevated.phmobile.ui.screens.community

import androidx.annotation.StringRes
import red.elevated.phmobile.R
import red.elevated.phmobile.extractor.model.CommunityContent
import red.elevated.phmobile.extractor.model.CommunityMembers
import red.elevated.phmobile.extractor.model.CommunitySection
import red.elevated.phmobile.extractor.model.FeedSection
import red.elevated.phmobile.extractor.model.MemberGender
import red.elevated.phmobile.extractor.model.MemberList
import red.elevated.phmobile.extractor.model.MemberOrientation
import red.elevated.phmobile.extractor.model.MemberRelation
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.ui.labelRes

@get:StringRes
internal val FeedSection.labelRes: Int
    get() = when (this) {
        FeedSection.ALL -> R.string.feed_all
        FeedSection.VIDEOS -> R.string.feed_videos
        FeedSection.PEOPLE_VIDEOS -> R.string.feed_people_videos
        FeedSection.CHANNEL_VIDEOS -> R.string.feed_channel_videos
        FeedSection.PHOTOS -> R.string.feed_photos
        FeedSection.PLAYLISTS -> R.string.feed_playlists
        FeedSection.POSTS -> R.string.feed_posts
        FeedSection.COMMENTS -> R.string.feed_comments
        FeedSection.FAVOURITES -> R.string.feed_favorites
    }

@get:StringRes
internal val CommunityContent.labelRes: Int
    get() = when (this) {
        CommunityContent.ALL -> R.string.community_filters_content_all
        CommunityContent.VIDEOS -> R.string.feed_videos
        CommunityContent.PHOTOS -> R.string.feed_photos
        CommunityContent.PLAYLISTS -> R.string.feed_playlists
        CommunityContent.POSTS -> R.string.feed_posts
    }

@get:StringRes
internal val CommunityMembers.labelRes: Int
    get() = when (this) {
        CommunityMembers.ALL -> R.string.community_everyone
        CommunityMembers.VERIFIED -> R.string.community_filters_members_verified
        CommunityMembers.PARTNERS -> R.string.community_filters_members_partners
        CommunityMembers.MODELS -> R.string.community_filters_members_models
    }

@get:StringRes
internal val CommunitySection.labelRes: Int
    get() = when (this) {
        CommunitySection.STRAIGHT -> Segment.STRAIGHT.labelRes
        CommunitySection.GAY -> Segment.GAY.labelRes
        CommunitySection.TRANS -> Segment.TRANS.labelRes
        CommunitySection.ALL -> R.string.sort_all
    }

/** The part of the community that belongs to the app's part of the site; there is no sapphic one. */
internal fun Segment.community(): CommunitySection = when (this) {
    Segment.GAY -> CommunitySection.GAY
    Segment.TRANS -> CommunitySection.TRANS
    Segment.STRAIGHT, Segment.SAPPHIC -> CommunitySection.STRAIGHT
}

@get:StringRes
internal val MemberList.labelRes: Int
    get() = when (this) {
        MemberList.POPULAR_VERIFIED -> R.string.members_popular_verified
        MemberList.MOST_VIEWED -> R.string.members_most_viewed
        MemberList.MOST_SUBSCRIBED_MODELS -> R.string.members_most_subscribed_models
        MemberList.MOST_SUBSCRIBED_USERS -> R.string.members_most_subscribed
        MemberList.HIGHEST_RATED_VIDEOS -> R.string.members_best_videos
        MemberList.BEST_ALBUMS -> R.string.members_best_albums
        MemberList.TOP_COMMENTERS -> R.string.members_top_commenters
        MemberList.ACTIVE_POSTERS -> R.string.members_active_posters
    }

@get:StringRes
internal val MemberGender.labelRes: Int
    get() = when (this) {
        MemberGender.ANY -> R.string.members_any
        MemberGender.MAN -> R.string.members_man
        MemberGender.WOMAN -> R.string.members_woman
        MemberGender.COUPLE -> R.string.members_couple
        MemberGender.TRANS_WOMAN -> R.string.members_trans_woman
        MemberGender.TRANS_MAN -> R.string.members_trans_man
        MemberGender.WOMEN_COUPLE -> R.string.members_couple_women
        MemberGender.MEN_COUPLE -> R.string.members_couple_men
        MemberGender.NON_BINARY -> R.string.members_non_binary
        MemberGender.GROUP -> R.string.members_group
        MemberGender.OTHER -> R.string.members_other
    }

@get:StringRes
internal val MemberOrientation.labelRes: Int
    get() = when (this) {
        MemberOrientation.ANY -> R.string.members_any
        MemberOrientation.STRAIGHT -> R.string.members_straight
        MemberOrientation.GAY -> R.string.members_gay
        MemberOrientation.BISEXUAL -> R.string.members_bisexual
        MemberOrientation.LESBIAN -> R.string.members_lesbian
        MemberOrientation.TRANSGENDER -> R.string.members_transgender
    }

@get:StringRes
internal val MemberRelation.labelRes: Int
    get() = when (this) {
        MemberRelation.ANY -> R.string.members_any
        MemberRelation.SINGLE -> R.string.members_single
        MemberRelation.TAKEN -> R.string.members_taken
        MemberRelation.OPEN -> R.string.members_open
    }
