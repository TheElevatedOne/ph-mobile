package red.elevated.phmobile.extractor.parser

import org.jsoup.nodes.Document
import red.elevated.phmobile.extractor.SiteLink
import red.elevated.phmobile.extractor.SiteLinks
import red.elevated.phmobile.extractor.model.HomeTag

/**
 * The strip of tags above the videos of a front page, the same list in the desktop and the mobile layout. Not every
 * part of the site has one: no strip is an empty list, never an error.
 */
object HomeTagsParser {
    fun parse(doc: Document): List<HomeTag> =
        doc.select("ul.trendingNowWrapper li.trendingNow > a[href]").mapNotNull { a ->
            val href = a.attr("href")
            val link = when (val l = SiteLinks.parse(if (href.startsWith("/")) SITE + href else href)) {
                // The first one is not a tag but the site's own button for Shorts.
                null, is SiteLink.Section, is SiteLink.Place, SiteLink.Home -> return@mapNotNull null
                else -> l
            }
            HomeTag(Text.clean(a.text()) ?: return@mapNotNull null, link)
        }.distinctBy { it.name.lowercase() }

    private const val SITE = "https://www.pornhub.com"
}
