package red.elevated.phmobile.extractor.parser

import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.filter.ContentFilter
import red.elevated.phmobile.extractor.model.Category
import red.elevated.phmobile.extractor.model.Channel
import red.elevated.phmobile.extractor.model.CurrentUser
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.Performer
import org.jsoup.nodes.Document

/** `GET /categories` */
/**
 * The include filter menu on listing pages (`ul.searchCategoryList li.categoryItem`): `data-value` = id,
 * `data-name` = slug used in `/video/incategories/…`, label = display name.
 */
object FilterCategoriesParser {
    fun parse(doc: Document): List<red.elevated.phmobile.extractor.model.FilterCategory> {
        val items = doc.select("li.categoryItem[data-value][data-name]")
        if (items.isEmpty()) throw ExtractorException.ParseFailure("browse", "li.categoryItem[data-value][data-name]")
        return items.mapNotNull { li ->
            val id = li.attr("data-value").toIntOrNull() ?: return@mapNotNull null
            val slug = li.attr("data-name").ifBlank { return@mapNotNull null }
            val name = Text.clean(li.selectFirst("label")?.text()) ?: slug
            red.elevated.phmobile.extractor.model.FilterCategory(id, slug, name)
        }.distinctBy { it.id }.sortedBy { it.name.lowercase() }
    }
}

object CategoriesParser {
    fun parse(doc: Document): List<Category> {
        val items = doc.select("li.catPic[data-category]")
        if (items.isEmpty()) throw ExtractorException.ParseFailure("categories", "li.catPic[data-category]")
        return items.mapNotNull { li ->
            val a = li.selectFirst(".categoryTitleWrapper a, a[href]") ?: return@mapNotNull null
            val path = a.attr("href").takeUnless { it.isBlank() || ContentFilter.isExternalUrl(it) } ?: return@mapNotNull null
            val name = Text.clean(li.selectFirst(".categoryTitleWrapper strong")?.text())
                ?: Text.clean(li.selectFirst("a[alt]")?.attr("alt"))
                ?: return@mapNotNull null
            val img = li.selectFirst("img")
            Category(
                id = li.attr("data-category").toIntOrNull(),
                name = name,
                path = path,
                imageUrl = (img?.attr("src")?.takeIf { it.startsWith("http") } ?: img?.attr("data-path"))?.ifEmpty { null },
                videoCount = Text.parseCount(li.selectFirst(".videoCount var")?.text()),
            )
        }.distinctBy { it.path }
    }
}

/** `GET /pornstars?page=N` (models and pornstars), `/pornstars/search`, `/pornstar/<slug>/costars`. */
object PerformersParser {
    fun parse(doc: Document, page: Int): Page<Performer> {
        val list = doc.selectFirst("#popularPornstars, ul.popular-pornstar, #pornstarsSearchResult, #costarsSection")
            ?: throw ExtractorException.ParseFailure("pornstars", "#popularPornstars")
        // The search results are plain `li` with `a.title`, between them an advertisement.
        val items = list.select("li.performerCard, li.modelLi, li:has(> .wrap a.title)").mapNotNull { li ->
            val a = li.selectFirst("a[href]") ?: return@mapNotNull null
            val path = a.attr("href").takeUnless { ContentFilter.isExternalUrl(it) } ?: return@mapNotNull null
            val img = li.selectFirst("img")
            Performer(
                name = Text.clean(li.selectFirst(".performerCardName, .modelName")?.ownText()?.let { first ->
                    val last = li.selectFirst(".lastName")?.ownText().orEmpty()
                    "$first $last"
                }) ?: Text.clean(li.selectFirst("a.title")?.text()) ?: Text.clean(img?.attr("alt")) ?: return@mapNotNull null,
                path = path,
                imageUrl = img?.attr("src")?.takeIf { it.startsWith("http") } ?: img?.attr("data-thumb_url"),
                rank = li.selectFirst(".rank_number")?.text()?.trim()?.toIntOrNull()?.takeIf { it > 0 },
                videoCountText = Text.clean(li.selectFirst(".videosNumber")?.text()),
                viewsText = Text.clean(li.selectFirst(".viewsNumber, .pstarViews")?.text()),
                verified = li.selectFirst(".verified-icon") != null,
            )
        }
        return Page(items, page, VideoListParser.nextPage(doc, page))
    }
}

/** What the site suggests beside a search: the pills over the results, in both layouts. */
object RelatedSearches {
    fun parse(doc: Document): List<String> = doc.select("a.gtm-event-related-searches[href*=search=]")
        .mapNotNull { a -> Text.clean(a.ownText().ifBlank { a.text() }) }.distinctBy { it.lowercase() }
}

/** `GET /channels/<slug>` and `/channels/<slug>/videos`. */
object ChannelParser {
    fun parse(doc: Document, path: String, page: Int): Channel {
        val name = Text.clean(doc.selectFirst(".titleWrapper h1")?.ownText())
            // Plain user profiles (/users/<name>/…): `.profileUserName > a` (captured 2026-12-16).
            ?: Text.clean(doc.selectFirst(".profileUserName > a")?.text())
            ?: Text.clean(doc.selectFirst("h1")?.ownText())
            ?: throw ExtractorException.ParseFailure("channel", ".titleWrapper h1")
        val btn = doc.selectFirst(".js-channelSubscribe button[data-subscribe-url], button[data-subscribe-url]")
        val videos = runCatching { VideoListParser.parse(doc, "channel", page) }.getOrNull()
        return Channel(
            name = name,
            path = path.substringBefore("/videos").substringBefore('?'),
            id = btn?.attr("data-id")?.toLongOrNull(),
            subscribed = btn?.attr("data-subscribed") == "1",
            videos = videos,
            actionToken = Text.queryParam(btn?.attr("data-subscribe-url"), "token"),
            subscription = SubscriptionParser.parse(btn),
            avatarUrl = doc.selectFirst("img#getAvatar")?.absUrl("src")?.ifEmpty { null },
            coverUrl = doc.selectFirst("img#coverPictureDefault")?.absUrl("src")?.ifEmpty { null },
            subscriberCount = subscribers(doc),
            videoViews = views(doc),
            about = about(doc, name),
            facts = doc.select(".infoPiece").mapNotNull { Text.clean(it.text())?.takeIf { t -> ':' in t && t.length < 120 } }.distinct(),
            // (sic) The "More of Me" button beside them leads to a partner's shop.
            links = doc.select("a.js-ckeckExternalSource[href^=http]").mapNotNull { a -> Text.clean(a.text())?.let { red.elevated.phmobile.extractor.model.LinkRef(it, a.attr("href")) } }
                .filter { ownLink(it.path) }.distinctBy { it.path },
            sections = sections(doc, path.substringBefore("/videos").substringBefore('?')),
            // A pornstar's subscribe button has a pornstar id, so the user id comes from elsewhere on the page.
            userId = doc.selectFirst("[data-user-id]")?.attr("data-user-id")?.toLongOrNull()
                ?: btn?.attr("data-id")?.toLongOrNull()?.takeIf { path.startsWith("/model/") || path.startsWith("/users/") },
        )
    }

    /** Addresses that only count clicks for somebody are not the person's own. */
    private fun ownLink(url: String): Boolean {
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?').lowercase()
        return !host.startsWith("track.") && !host.startsWith("landing.")
    }

    /** Sub-pages of this profile the page links to: "/gifs", "/photos", "/videos/upload"… */
    private fun sections(doc: Document, root: String): Set<String> =
        doc.select("a[href]").mapNotNullTo(LinkedHashSet()) { a ->
            val href = a.attr("href").substringAfter("pornhub.com")
            href.takeIf { it.startsWith("$root/", ignoreCase = true) }?.drop(root.length)?.substringBefore('?')?.substringBefore('#')?.trimEnd('/')?.ifEmpty { null }
        }

    /** `.aboutMeSection` starts with an "About <name>" heading; channels have `.cdescriptions`. Links are left as text. */
    private fun about(doc: Document, name: String): String? {
        val bio = doc.selectFirst("section.aboutMeSection, .aboutMeSection")?.let { sec ->
            sec.select("script, style, .title, h2, h3").remove()
            Text.clean(sec.text())?.removePrefix("About $name")?.trim()
        } ?: Text.clean(doc.selectFirst(".cdescriptions")?.text())
        return bio?.takeIf { it.isNotBlank() }
    }

    /**
     * Exact counts, found by place: the labels come in the site's language. Channels: `#stats .info` =
     * `602,206,754 <br><span>VIDEO VIEWS</span>`, then subscribers, videos and rank; pornstars and models:
     * `.infoBox.videoViews[data-title="Video views: 4,307,283,350"]`, and the other titled box is the subscribers.
     */
    private fun views(doc: Document): Long? = digits(doc.selectFirst("#stats .info")?.ownText()) ?: titled(doc.selectFirst(".infoBox.videoViews[data-title]"))

    private fun subscribers(doc: Document): Long? = digits(doc.select("#stats .info").getOrNull(1)?.ownText())
        ?: titled(doc.selectFirst(".infoBox[data-title]:not(.videoViews)"))
        // User profiles.
        ?: digits(doc.selectFirst(".subViewsInfoContainer a[href$=/subscribers] .number")?.text())

    private fun titled(e: org.jsoup.nodes.Element?) = digits(e?.attr("data-title")?.substringAfterLast(':'))
    private fun digits(s: String?) = s?.filter(Char::isDigit)?.toLongOrNull()
}

/** `button[data-subscribe-url]` on channel and video pages. */
object SubscriptionParser {
    fun parse(btn: org.jsoup.nodes.Element?): red.elevated.phmobile.extractor.model.Subscription? {
        btn ?: return null
        val sub = btn.attr("data-subscribe-url").ifEmpty { return null }
        val unsub = btn.attr("data-unsubscribe-url").ifEmpty { return null }
        if (ContentFilter.isExternalUrl(sub) || ContentFilter.isExternalUrl(unsub)) return null
        return red.elevated.phmobile.extractor.model.Subscription(
            id = btn.attr("data-id").toLongOrNull() ?: return null,
            subscribed = btn.attr("data-subscribed") == "1",
            subscribeUrl = sub,
            unsubscribeUrl = unsub,
        )
    }
}

/** Logged-in user from the header profile menu. */
object CurrentUserParser {
    fun parse(doc: Document): CurrentUser? {
        val a = doc.selectFirst("#profileMenuDropdownScroll a.username[href^=/users/], a.username[href^=/users/]") ?: return null
        val path = a.attr("href")
        val name = Text.clean(a.selectFirst(".js_userName")?.text()) ?: path.removePrefix("/users/").substringBefore('/')
        return CurrentUser(name, path)
    }
}
