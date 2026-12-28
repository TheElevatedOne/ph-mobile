package red.elevated.phmobile.ui.screens

import androidx.annotation.StringRes
import red.elevated.phmobile.R
import red.elevated.phmobile.extractor.model.PhotoSegment
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.extractor.model.SiteSection
import java.util.concurrent.ConcurrentHashMap

/** Which kinds of albums Photos shows: any of the site's, in any combination, but at least one. */
internal object PhotoKinds {
    /** The last choice in each part of the site, until the app closes: Photos starts with it again. */
    private val chosen = ConcurrentHashMap<Segment, Set<PhotoSegment>>()

    /** What a part starts with. The site's own search looks through the albums without a kind as well. */
    fun shown(part: Segment, searching: Boolean): Set<PhotoSegment> = chosen[part] ?: run {
        val here = part.effective(SiteSection.PHOTOS)
        PhotoSegment.defaults(here) + if (searching && here == Segment.STRAIGHT) setOf(PhotoSegment.UNCATEGORIZED) else emptySet()
    }

    fun choose(part: Segment, kinds: Set<PhotoSegment>) { chosen[part] = kinds }

    /** [shown] with [kind] turned on or off; null for turning off the last one, which stays. */
    fun toggle(shown: Set<PhotoSegment>, kind: PhotoSegment): Set<PhotoSegment>? =
        if (kind !in shown) shown + kind else (shown - kind).ifEmpty { null }

    @StringRes
    fun label(kind: PhotoSegment): Int = when (kind) {
        PhotoSegment.SOLO_FEMALE -> R.string.photo_kind_female
        PhotoSegment.STRAIGHT -> R.string.photo_kind_straight
        PhotoSegment.SAPPHIC -> R.string.photo_kind_lesbian
        PhotoSegment.SOLO_MALE -> R.string.photo_kind_male
        PhotoSegment.GAY -> R.string.photo_kind_gay
        PhotoSegment.TRANS -> R.string.photo_kind_transgender
        PhotoSegment.MISC -> R.string.photo_kind_misc
        PhotoSegment.UNCATEGORIZED -> R.string.photo_kind_uncategorized
    }
}
