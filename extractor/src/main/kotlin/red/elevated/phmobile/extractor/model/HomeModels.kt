package red.elevated.phmobile.extractor.model

import red.elevated.phmobile.extractor.SiteLink

/** One tag of the strip above the videos of the front page: what it says and what it opens (mostly a search). */
data class HomeTag(val name: String, val link: SiteLink)
