package red.elevated.phmobile.ui

import androidx.annotation.StringRes
import red.elevated.phmobile.R
import red.elevated.phmobile.extractor.model.ChannelListSort
import red.elevated.phmobile.extractor.model.PerformerGender
import red.elevated.phmobile.extractor.model.PerformerSort
import red.elevated.phmobile.extractor.model.PerformerType
import red.elevated.phmobile.extractor.model.PlaylistPeriod
import red.elevated.phmobile.extractor.model.PlaylistSort
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.extractor.model.SiteSection
import red.elevated.phmobile.extractor.model.SubscriptionKind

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
    Segment.SAPPHIC to SiteSection.SHORTS -> R.string.segment_missing_sapphic_shorts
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
