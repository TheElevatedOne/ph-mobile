package red.elevated.phmobile.ui

import androidx.annotation.StringRes
import red.elevated.phmobile.R
import red.elevated.phmobile.extractor.model.ChannelListSort
import red.elevated.phmobile.extractor.model.ChannelSearchSort
import red.elevated.phmobile.extractor.model.FavouritePlaylistSort
import red.elevated.phmobile.extractor.model.FavouriteSort
import red.elevated.phmobile.extractor.model.HomemadeRule
import red.elevated.phmobile.extractor.model.PerformerGender
import red.elevated.phmobile.extractor.model.PerformerSearchSort
import red.elevated.phmobile.extractor.model.PerformerSort
import red.elevated.phmobile.extractor.model.PerformerType
import red.elevated.phmobile.extractor.model.Period
import red.elevated.phmobile.extractor.model.PlaylistPeriod
import red.elevated.phmobile.extractor.model.PlaylistSort
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.extractor.model.SiteSection
import red.elevated.phmobile.extractor.model.SubscriptionKind
import red.elevated.phmobile.extractor.model.SubscriptionSort

// Names for the choices of :extractor, which has no resources: its own labels are English and only for logs and demo data.

@get:StringRes
val Segment.labelRes: Int
    get() = when (this) {
        Segment.STRAIGHT -> R.string.segment_straight
        Segment.GAY -> R.string.segment_gay
        Segment.SAPPHIC -> R.string.segment_sapphic
        Segment.TRANS -> R.string.segment_trans
    }

/** Says that this part of the site has no [section] and the straight one is shown. */
@StringRes
fun Segment.missingRes(section: SiteSection): Int = when (this to section) {
    Segment.TRANS to SiteSection.VIDEOS -> R.string.segment_missing_trans_videos
    Segment.TRANS to SiteSection.CATEGORIES -> R.string.segment_missing_trans_categories
    Segment.TRANS to SiteSection.PORNSTARS -> R.string.segment_missing_trans_pornstars
    Segment.TRANS to SiteSection.CHANNELS -> R.string.segment_missing_trans_channels
    else -> R.string.segment_missing
}

@get:StringRes
val ChannelListSort.labelRes: Int
    get() = when (this) {
        ChannelListSort.POPULAR -> R.string.sort_most_popular
        ChannelListSort.TRENDING -> R.string.sort_trending
        ChannelListSort.NEWEST -> R.string.sort_most_recent
        ChannelListSort.NAME -> R.string.sort_name
    }

@get:StringRes
val PerformerType.labelRes: Int
    get() = when (this) {
        PerformerType.ALL -> R.string.performers_everyone
        PerformerType.PORNSTARS -> R.string.performers_pornstars
        PerformerType.AMATEURS -> R.string.performers_amateurs
    }

@get:StringRes
val PerformerSort.labelRes: Int
    get() = when (this) {
        PerformerSort.POPULAR -> R.string.sort_most_popular
        PerformerSort.TRENDING -> R.string.sort_trending
        PerformerSort.MOST_VIEWED -> R.string.sort_most_viewed
        PerformerSort.MOST_SUBSCRIBED -> R.string.sort_most_subscribed
        PerformerSort.MOST_VIDEOS -> R.string.sort_most_videos
        PerformerSort.NAME -> R.string.sort_name
        PerformerSort.RANDOM -> R.string.sort_random
    }

@get:StringRes
val PerformerGender.labelRes: Int
    get() = when (this) {
        PerformerGender.ANY -> R.string.gender_any
        PerformerGender.FEMALE -> R.string.gender_women
        PerformerGender.MALE -> R.string.gender_men
        PerformerGender.TRANS_WOMAN -> R.string.gender_trans_women
        PerformerGender.TRANS_MAN -> R.string.gender_trans_men
    }

@get:StringRes
val PlaylistSort.labelRes: Int
    get() = when (this) {
        PlaylistSort.DEFAULT -> R.string.sort_most_viewed
        PlaylistSort.MOST_RECENT -> R.string.sort_most_recent
        PlaylistSort.TOP_RATED -> R.string.sort_top_rated
    }

@get:StringRes
val Period.labelRes: Int
    get() = when (this) {
        Period.ALL -> R.string.period_all
        Period.DAY -> R.string.period_today
        Period.WEEK -> R.string.period_week
        Period.MONTH -> R.string.period_month
        Period.YEAR -> R.string.period_year
    }

@get:StringRes
val PlaylistPeriod.labelRes: Int
    get() = when (this) {
        PlaylistPeriod.ALL -> R.string.period_all
        PlaylistPeriod.DAY -> R.string.period_today
        PlaylistPeriod.WEEK -> R.string.period_week
        PlaylistPeriod.MONTH -> R.string.period_month
    }

@get:StringRes
val SubscriptionKind.labelRes: Int
    get() = when (this) {
        SubscriptionKind.USERS -> R.string.subscriptions_users
        SubscriptionKind.PORNSTARS -> R.string.subscriptions_pornstars
        SubscriptionKind.CHANNELS -> R.string.subscriptions_channels
    }

@get:StringRes
val SubscriptionSort.labelRes: Int
    get() = when (this) {
        SubscriptionSort.NEWEST_USERS, SubscriptionSort.NEWEST_PORNSTARS, SubscriptionSort.NEWEST_CHANNELS -> R.string.sort_last_subscribed
        SubscriptionSort.LAST_ONLINE -> R.string.sort_last_online
        SubscriptionSort.NEW_MEMBERS -> R.string.sort_new_members
        SubscriptionSort.NAME -> R.string.sort_name
        SubscriptionSort.MOST_VIDEOS -> R.string.sort_most_videos
        SubscriptionSort.RANK -> R.string.sort_rank
    }

@get:StringRes
val HomemadeRule.labelRes: Int
    get() = when (this) {
        HomemadeRule.NO_PROFESSIONALS -> R.string.homemade_no_professionals
        HomemadeRule.VERIFIED_ONLY -> R.string.homemade_verified_only
        HomemadeRule.AS_LISTED -> R.string.homemade_as_listed
    }

@get:StringRes
val PerformerSearchSort.labelRes: Int
    get() = when (this) {
        PerformerSearchSort.RELEVANCE -> R.string.sort_relevance
        PerformerSearchSort.POPULAR -> R.string.sort_most_popular
        PerformerSearchSort.MOST_VIEWED -> R.string.sort_most_viewed
        PerformerSearchSort.MOST_VIDEOS -> R.string.sort_most_videos
    }

@get:StringRes
val ChannelSearchSort.labelRes: Int
    get() = when (this) {
        ChannelSearchSort.RELEVANCE -> R.string.sort_relevance
        ChannelSearchSort.POPULAR -> R.string.sort_most_popular
        ChannelSearchSort.SUBSCRIBERS -> R.string.sort_most_subscribed
        ChannelSearchSort.MOST_VIEWED -> R.string.sort_most_viewed
        ChannelSearchSort.MOST_VIDEOS -> R.string.sort_most_videos
        ChannelSearchSort.TRENDING -> R.string.sort_trending
        ChannelSearchSort.UPDATED -> R.string.sort_recently_updated
        ChannelSearchSort.NEWEST -> R.string.sort_newest
    }

@get:StringRes
val FavouriteSort.labelRes: Int
    get() = when (this) {
        FavouriteSort.NEWEST -> R.string.sort_newest
        FavouriteSort.OLDEST -> R.string.sort_oldest
        FavouriteSort.MOST_VIEWED -> R.string.sort_most_viewed
        FavouriteSort.TOP_RATED -> R.string.sort_top_rated
        FavouriteSort.LONGEST -> R.string.sort_longest
    }

@get:StringRes
val FavouritePlaylistSort.labelRes: Int
    get() = when (this) {
        FavouritePlaylistSort.NEWEST -> R.string.sort_newest
        FavouritePlaylistSort.TOP_RATED -> R.string.sort_top_rated
        FavouritePlaylistSort.NAME -> R.string.sort_name
        FavouritePlaylistSort.NAME_DOWN -> R.string.sort_name_down
    }
