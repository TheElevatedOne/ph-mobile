package red.elevated.phmobile.extractor.parser

import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.filter.ContentFilter
import red.elevated.phmobile.extractor.model.Achievement
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.StreamItem
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

/** Profile sub-pages captured 2026-12-16 (13-model-pages-and-channel-pages.har, 14-other-user-pages.har). */
object ProfileParsers {
    private val PROFILE_PATH = Regex("^(?:https?://[^/]+)?(/(?:users|model|pornstar|channels)/[^/?#]+)")

    /** `ul#moreData` on the three subscription pages: users / pornstars (`.pornStarGrid`) / channels (`li.channelSubChannelWig`). */
    fun subscriptions(doc: Document): List<ProfileCard> {
        val list = doc.selectFirst("ul#moreData") ?: throw ExtractorException.ParseFailure("subscriptions", "ul#moreData")
        return list.children().filter { it.tagName() == "li" }.mapNotNull { li -> card(li) }.distinctBy { it.path }
    }

    internal fun card(li: Element): ProfileCard? {
        // Prefer the visible name link (usernameLink / .wtitle a / the plain text link), else any profile link.
        val a = li.selectFirst("a.usernameLink, .wtitle a, a:not(.pornStarLink):not(.userLink)[href]")
            ?.takeIf { PROFILE_PATH.containsMatchIn(it.attr("href")) }
            ?: li.selectFirst("a[href]")?.takeIf { PROFILE_PATH.containsMatchIn(it.attr("href")) } ?: return null
        val href = a.attr("href")
        if (ContentFilter.isExternalUrl(href) && !href.contains("pornhub.com")) return null
        val path = PROFILE_PATH.find(href)?.groupValues?.get(1) ?: return null
        val img = li.selectFirst("img")
        val name = Text.clean(a.text())?.takeIf { it.isNotEmpty() }
            ?: Text.clean(img?.attr("title"))
            ?: Text.clean(img?.attr("alt")?.removeSuffix(" avatar")) ?: return null
        val image = listOf("data-thumb_url", "data-src", "src").firstNotNullOfOrNull { k -> img?.absUrl(k)?.takeIf { it.startsWith("http") } }
        return ProfileCard(name, path, image, li.selectFirst(".verified-icon, .verifiedIcon") != null)
    }

    /** `ul.achievementsUl > li`: `.achievementTitle`, `.achievementBlurb`, a percentage. */
    fun achievements(doc: Document): List<Achievement> =
        doc.select("ul.achievementsUl > li").mapNotNull { li ->
            val title = Text.clean(li.selectFirst(".achievementTitle")?.text()) ?: return@mapNotNull null
            Achievement(
                title = title,
                description = Text.clean(li.selectFirst(".achievementBlurb")?.text())?.takeIf { it != title },
                progress = li.select(".hoverAchievement > div").map { it.ownText().trim() }.firstOrNull { it.endsWith("%") },
            )
        }

    /** `section.feedItemSection`: the line in `.feedInfo`, then uploaded videos or the people subscribed to. */
    fun stream(doc: Document): List<StreamItem> =
        doc.select("section.feedItemSection").mapNotNull { sec ->
            val info = sec.selectFirst(".feedInfo") ?: return@mapNotNull null
            val text = Text.clean(info.text()) ?: return@mapNotNull null
            val videos = sec.select(VideoItemParser.ITEM_SELECTOR).mapNotNull { li ->
                if (ContentFilter.check(li) != null) null else VideoItemParser.parse(li)
            }.distinctBy { it.viewKey }
            val people = sec.select("ul.js_navUserGroupings li, ul.js_navPornstarGroupings li, #streamSubsPornstarSection li")
                .mapNotNull { card(it) }.distinctBy { it.path }
            StreamItem(text, videos, people)
        }
}
