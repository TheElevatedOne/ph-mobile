package red.elevated.phmobile.extractor.parser

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import red.elevated.phmobile.extractor.ExtractorException
import red.elevated.phmobile.extractor.filter.ContentFilter
import red.elevated.phmobile.extractor.model.ChatMessage
import red.elevated.phmobile.extractor.model.ChatThread
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.Contest
import red.elevated.phmobile.extractor.model.ContestEntry
import red.elevated.phmobile.extractor.model.Conversation
import red.elevated.phmobile.extractor.model.FeedAlbum
import red.elevated.phmobile.extractor.model.FeedItem
import red.elevated.phmobile.extractor.model.FeedItemKind
import red.elevated.phmobile.extractor.model.GifSummary
import red.elevated.phmobile.extractor.model.HallOfFame
import red.elevated.phmobile.extractor.model.HallOfFamer
import red.elevated.phmobile.extractor.model.Inbox
import red.elevated.phmobile.extractor.model.LinkRef
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.PhotoSummary
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.SiteNotification
import red.elevated.phmobile.extractor.model.VideoSummary

private fun http(s: String?): String? = s?.takeIf { it.startsWith("http") }
private fun Element.backgroundOrSrc(): String? = http(attr("data-bkg")) ?: http(attr("data-src")) ?: http(attr("src"))

/** The text of an element with its line breaks. */
private fun Element.lines(): String? {
    val copy = clone()
    copy.select("br").forEach { it.replaceWith(TextNode("\n")) }
    copy.select("p, div").forEach { it.prependChild(TextNode("\n")) }
    return copy.wholeText().lines().joinToString("\n") { it.replace(Regex("[ \\t\\u00a0]+"), " ").trim() }
        .replace(Regex("\n{3,}"), "\n\n").trim().ifEmpty { null }
}

/** `section.feedItemSection[data-table]`, the same on `/feeds`, `/community` and a profile's stream. */
object FeedParser {
    private val RATE = Regex("""streamRate\('([^']+)',\s*'([^']+)'""")
    private val COMMENT_RATE = Regex("""commentRate\('([^']+)',\s*'([^']+)',\s*'[^']*',\s*'[^']*',\s*'([^']+)'""")

    /** [skip] entries were on earlier pages: `/feeds?page=3` starts from the first one again. */
    fun parse(doc: Document, page: Int, cumulative: Boolean): Page<FeedItem> {
        val sections = doc.select("section.feedItemSection[data-table]")
        if (sections.isEmpty() && doc.selectFirst("#moreData, .feedItems, #profileStream, .feedContent") == null) {
            throw ExtractorException.ParseFailure("feed", "section.feedItemSection")
        }
        val shown = if (cumulative && page > 1) sections.drop((page - 1) * PAGE_SIZE) else sections
        val more = doc.selectFirst("#moreDataBtnStream, #moreDataBtn")?.attr("data-maxpage")?.toIntOrNull() ?: 0
        // On a cumulative page the count of pages is in units of the longer page: any full page has more behind it.
        val next = (page + 1).takeIf { if (cumulative) shown.size >= PAGE_SIZE && page < MAX_CUMULATIVE else page < more && shown.isNotEmpty() }
        return Page(shown.mapNotNull(::item), page, next)
    }

    fun item(s: Element): FeedItem? {
        val table = s.attr("data-table")
        val info = s.selectFirst(".feedInfo") ?: return null
        val name = info.selectFirst(".usernameWrap a[href]") ?: return null
        val link = info.selectFirst(".timeIcon a[href]")
        val rate = s.selectFirst("[onclick*=streamRate]")?.attr("onclick")?.let { RATE.find(it) }
        val videos = s.select(VideoItemParser.ITEM_SELECTOR).filter { ContentFilter.check(it) == null }.mapNotNull { VideoItemParser.parse(it) } +
            s.select("a.videoPostTitle[href]").mapNotNull { embedded(it, s) }
        val remarks = s.select(".commentVideoGroup .paddingGroup").mapNotNull { g ->
            val v = embedded(g.selectFirst(".textGroupVideo > a[href]") ?: return@mapNotNull null, g) ?: return@mapNotNull null
            v to g.selectFirst(".userComment")?.lines()?.trim('"', ' ')
        }
        val up = s.selectFirst(".actionsWrap .voteNumUp")?.text()?.trim()?.toIntOrNull()
        val down = s.selectFirst(".actionsWrap .voteNumDown")?.text()?.trim()?.toIntOrNull()
        return FeedItem(
            kind = kind(table),
            table = rate?.groupValues?.get(2) ?: table,
            id = rate?.groupValues?.get(1) ?: s.attr("data-id").ifEmpty { null } ?: link?.attr("href")?.substringAfterLast('/')?.takeIf { it.toLongOrNull() != null },
            author = ProfileCard(
                name = Text.clean(name.text()) ?: name.attr("title"),
                path = name.attr("href").substringAfter("pornhub.com"),
                imageUrl = http(s.selectFirst(".feedLeft img.avatar")?.attr("src")),
                verified = info.selectFirst(".usernameWrap .verified-icon") != null,
            ),
            action = action(info, name),
            dateText = Text.clean(info.selectFirst(".timeIcon")?.text()),
            path = link?.attr("href"),
            text = (s.selectFirst(".feedBlogContent") ?: s.selectFirst(".feedCaption"))?.lines(),
            videos = (videos + remarks.map { it.first }).distinctBy { it.viewKey },
            remarks = remarks.mapNotNull { (v, t) -> t?.let { v.viewKey to it } }.toMap(),
            people = s.select("ul.js_navUserGroupings > li, ul.js_navPornstarGroupings > li, #streamSubsPornstarSection li").mapNotNull { ProfileParsers.card(it) }.distinctBy { it.path },
            album = album(s),
            playlist = playlist(s),
            gifs = gifs(s),
            votes = if (rate == null) null else (up ?: 0) - (down ?: 0),
            comments = s.select(".feedComments .commentBox[class*=commentId_]").mapNotNull(::comment),
            commentUrl = s.selectFirst("form.streamCommentFrom[action*=/comment/add]")?.attr("action")?.ifEmpty { null },
            removeUrl = s.attr("data-remove-item").ifEmpty { null },
        )
    }

    private fun kind(table: String): FeedItemKind = when {
        "comment" in table -> FeedItemKind.COMMENTS
        "achievement" in table -> FeedItemKind.ACHIEVEMENT
        "subscription" in table -> FeedItemKind.SUBSCRIPTIONS
        "playlist" in table -> FeedItemKind.PLAYLIST
        "album" in table || "photo" in table -> FeedItemKind.PHOTOS
        "gif" in table -> FeedItemKind.GIFS
        "posts" in table -> FeedItemKind.POST
        "video" in table || "favorite" in table || "favourite" in table || "compilation" in table -> FeedItemKind.VIDEOS
        else -> FeedItemKind.OTHER
    }

    /** What stands around the names in `.feedInfo`: "- uploaded 1 new video!", "commented on <b>tomkraft</b>'s playlist". */
    private fun action(info: Element, author: Element): String {
        val copy = info.clone()
        copy.select(".timeIcon, .avatarPosition, .achievementsStreamLogo, .flag").remove()
        copy.select(".usernameWrap").firstOrNull { it.selectFirst("a")?.attr("href") == author.attr("href") }?.remove()
        return Text.clean(copy.text()).orEmpty().removePrefix("-").trim().replace(Regex("""\s+(['’]s\b)"""), "$1")
    }

    private fun embedded(a: Element, around: Element): VideoSummary? {
        val key = Text.queryParam(a.attr("href"), "viewkey") ?: return null
        val poster = around.selectFirst("video-element[data-attributes]")?.attr("data-attributes")
            ?.let { runCatching { InlineJson.json.parseToJsonElement(it) }.getOrNull().obj() }?.get("poster").str()
        return VideoSummary(
            id = null, viewKey = key, title = Text.clean(a.text()) ?: return null,
            thumbnailUrl = http(poster) ?: http(around.selectFirst("img:not(.avatar)")?.attr("src")),
            previewUrl = null, durationSeconds = null, views = null, uploader = null,
        )
    }

    private fun album(s: Element): FeedAlbum? {
        val a = s.selectFirst(".titleGrey a[href*=/album/], a.titleLink[href*=/album/]") ?: return null
        val id = a.attr("href").substringAfter("/album/").takeWhile { it.isDigit() }.toLongOrNull() ?: return null
        val photos = s.select("li.photoAlbumListContainer").mapNotNull { li ->
            val photo = li.selectFirst("a[href*=/photo/]")?.attr("href")?.substringAfter("/photo/")?.takeWhile { it.isDigit() }?.toLongOrNull() ?: return@mapNotNull null
            PhotoSummary(photo, li.selectFirst("[data-bkg]")?.backgroundOrSrc(), li.selectFirst(".album-rating")?.text()?.filter { it.isDigit() }?.toIntOrNull(),
                Text.parseCount(li.selectFirst(".album-views")?.ownText()))
        }
        return FeedAlbum(id, Text.clean(a.text()).orEmpty(), photos, s.selectFirst(".feedBtnMore")?.text()?.let { Regex("""\d+""").find(it)?.value?.toIntOrNull() })
    }

    private fun playlist(s: Element): LinkRef? =
        (s.selectFirst("a.titleLink[href*=/playlist/]") ?: s.selectFirst(".thumbnail-info-wrapper a.title[href*=/playlist/]"))
            ?.let { a -> Text.clean(a.text())?.let { LinkRef(it, a.attr("href").substringAfter("pornhub.com")) } }

    private fun gifs(s: Element): List<GifSummary> = s.select("a[href*=/gif/]").mapNotNull { a ->
        val id = a.attr("href").substringAfter("/gif/").takeWhile { it.isDigit() }.toLongOrNull() ?: return@mapNotNull null
        val img = a.selectFirst("img, video") ?: return@mapNotNull null
        GifSummary(id, Text.clean(a.attr("title")) ?: Text.clean(img.attr("alt")).orEmpty(), img.backgroundOrSrc() ?: http(img.attr("poster")), http(img.attr("data-mp4")), http(img.attr("data-webm")))
    }.distinctBy { it.id }

    private fun comment(box: Element): Comment? {
        val rate = box.selectFirst("[onclick*=commentRate]")?.attr("onclick")?.let { COMMENT_RATE.find(it) }
        val a = box.selectFirst(".sectionFrom .usernameWrap a[href]")
        val up = box.selectFirst(".voteNumUp")?.text()?.trim()?.toIntOrNull() ?: 0
        val down = box.selectFirst(".voteNumDown")?.text()?.trim()?.toIntOrNull() ?: 0
        return Comment(
            author = Text.clean(a?.text()) ?: "?",
            authorPath = a?.attr("href"),
            dateText = Text.clean(box.selectFirst(".dateAdded")?.text()),
            message = box.selectFirst(".commentMsg")?.lines() ?: return null,
            votes = up - down,
            id = rate?.groupValues?.get(1),
            rateUrl = rate?.let { "/api/v1/comment/${it.groupValues[1]}/rate?token=${it.groupValues[3]}" },
            type = rate?.groupValues?.get(2),
        )
    }

    const val PAGE_SIZE = 15

    /** Each further page of `/feeds` is longer than the one before; past this the wait isn't worth it. */
    private const val MAX_CUMULATIVE = 12
}

/** Member grids: `/user/search`, `/user/discover/…`. */
object MembersParser {
    fun parse(doc: Document, page: Int): Page<ProfileCard> {
        val grids = doc.select("ul.userWidgetWrapperGrid")
        // Not every grid wraps its members in `<li>`: each member's name link is what counts, its picture stands before it.
        val people = grids.flatMap { g ->
            val pictures = g.select("a.userLink[href]").associateBy { it.attr("href") }
            g.select("a.usernameLink[href]").mapNotNull { a ->
                val path = a.attr("href").substringAfter("pornhub.com")
                val name = Text.clean(a.text()) ?: return@mapNotNull null
                val flag = pictures[a.attr("href")]
                ProfileCard(name, path, http(flag?.selectFirst("img")?.attr("src")), flag?.parent()?.hasClass("verified-user") == true || a.parent()?.selectFirst(".verified-icon") != null)
            }
        }.distinctBy { it.path }
        return Page(people, page, NumberedPagination.nextPage(doc, page))
    }
}

/** `/chat/index` and its calls. */
object ChatParser {
    private val THREADS = Regex("""jsonThreads\s*=""")

    fun inbox(html: String): Inbox {
        val threads = InlineJson.extract(html, THREADS) ?: throw ExtractorException.ParseFailure("messages", "jsonThreads")
        val list = conversations(threads.obj())
        return Inbox(list, list.size >= THREADS_PER_PAGE, 0)
    }

    fun more(body: String): Inbox {
        val o = InlineJson.json.parseToJsonElement(body).obj() ?: throw ExtractorException.ParseFailure("messages", "JSON")
        return Inbox(conversations(o["jsonThreads"].obj()), o["loadMore"].bool() ?: ((o["rawThreadsCount"].int() ?: 0) >= THREADS_PER_PAGE), 0)
    }

    private fun conversations(o: JsonObject?): List<Conversation> = o.orEmpty().values.mapNotNull { conversation(it.obj() ?: return@mapNotNull null) }
        .sortedByDescending { it.lastAt.orEmpty() }

    private fun conversation(t: JsonObject): Conversation? {
        val id = t["profileId"].str()?.substringBefore('.')?.toLongOrNull() ?: return null
        val received = t["lastMessageIdReceived"].long() ?: 0
        val sent = t["lastMessageIdSent"].long() ?: 0
        val message = if (sent > received) t["lastMessageSent"].str() else t["lastMessageReceived"].str()?.ifEmpty { null } ?: t["lastMessageSent"].str()
        return Conversation(
            userId = id,
            name = t["profileUsername"].str().orEmpty(),
            imageUrl = http(t["profileImage"].str()),
            profilePath = t["profileLink"].str(),
            verified = t["profileVerified"].bool() == true,
            lastMessage = plain(message),
            lastAt = t["lastAction"].str(),
            lastAtText = t["lastActionNice"].str(),
            unread = t["newMessages"].int() ?: 0,
            isRequest = t["isRequest"].bool() == true,
            isVideoNotice = t["isVideoNotification"].bool() == true,
            senderType = t["senderType"].int() ?: 0,
            muted = t["isMuted"].bool() == true,
        )
    }

    /** `/chat/getRequests`: people who may not write until they are let in. */
    fun requests(body: String): List<Conversation> {
        val o = InlineJson.json.parseToJsonElement(body).obj() ?: throw ExtractorException.ParseFailure("message requests", "JSON")
        val list = when (val r = o["requests"]) { is JsonArray -> r.toList(); is JsonObject -> r.values.toList(); else -> emptyList() }
        return list.mapNotNull { e ->
            val r = e.obj() ?: return@mapNotNull null
            conversation(r)?.copy(isRequest = true, requestId = r["id"].long() ?: r["listingsId"].long())
        }
    }

    fun requestCount(body: String): Int = runCatching { InlineJson.json.parseToJsonElement(body).obj()?.get("requestsTotal").int() }.getOrNull() ?: 0

    fun thread(body: String, conversation: Conversation, me: Long?): ChatThread {
        val o = InlineJson.json.parseToJsonElement(body).obj() ?: throw ExtractorException.ParseFailure("messages", "JSON")
        val messages = o["jsonListings"].obj().orEmpty().values.mapNotNull { message(it.obj() ?: return@mapNotNull null, conversation, me) }.sortedBy { it.id }
        return ChatThread(conversation, messages, o["loadMore"].bool() == true, o["canSendMessage"].str().equals("YES", true) || o["canSendMessage"].bool() == true)
    }

    private fun message(m: JsonObject, c: Conversation, me: Long?): ChatMessage? {
        val from = m["profileId"].str()?.substringBefore('.')?.toLongOrNull()
        val v = m["message"].obj()
        val video = v?.let {
            VideoSummary(
                id = null, viewKey = Text.queryParam(it["videoUrl"].str(), "viewkey") ?: return@let null, title = plain(it["videoTitle"].str()),
                thumbnailUrl = http(it["videoPoster"].str()), previewUrl = http(it["videoPreview"].str()), durationSeconds = null,
                views = Text.parseCount(it["videoViews"].str()),
                uploader = it["username"].str()?.let { n -> red.elevated.phmobile.extractor.model.UploaderRef(n, it["profileUrl"].str(), VideoItemParser.uploaderType(it["profileUrl"].str()), c.verified) },
            )
        }
        return ChatMessage(
            id = m["messageId"].long() ?: return null,
            mine = if (me != null) from == me else from != null && from != c.userId,
            text = if (video != null) null else plain(m["message"].str()),
            at = m["dateAdded"].str(), atText = m["dateAddedNice"].str(), video = video,
        )
    }

    /** Messages arrive as HTML: entities, `<br>`, links. */
    private fun plain(s: String?): String = org.jsoup.Jsoup.parseBodyFragment(s.orEmpty()).body().lines().orEmpty()

    const val THREADS_PER_PAGE = 40
}

/** `/api/v1/stream/notifications_mini` → `{stream: {html, count}, notifications: {html, count}}`. */
object NotificationsParser {
    fun parse(body: String): List<SiteNotification> {
        val o = InlineJson.json.parseToJsonElement(body).obj() ?: throw ExtractorException.ParseFailure("notifications", "JSON")
        return listOf("stream", "notifications").flatMap { k -> items(o[k].obj()?.get("html").str().orEmpty()) }
    }

    private fun items(html: String): List<SiteNotification> = org.jsoup.Jsoup.parseBodyFragment(html).select("li").mapNotNull { li ->
        // The "nothing new" line of an empty list has no box.
        if (li.hasClass("noNewItem") || li.selectFirst(".boxWrapper, .contentContainer, a[href]") == null) return@mapNotNull null
        val text = Text.clean((li.selectFirst(".message") ?: li).text()) ?: return@mapNotNull null
        val link = li.attr("data-link").ifEmpty { li.selectFirst("[data-link]")?.attr("data-link").orEmpty() }.ifEmpty { li.selectFirst(".message a[href], a[href]")?.attr("href").orEmpty() }
        SiteNotification(text, link.substringAfter("pornhub.com").takeIf { it.startsWith("/") }, http(li.selectFirst("img")?.attr("src")), Text.clean(li.selectFirst(".date")?.text()))
    }
}

/** `/contest_hub`, a month's entries and the hall of fame. */
object ContestParser {
    fun contests(doc: Document): List<Contest> = doc.select(".contestHub--viewersChoice, .contestHub--previousContests").mapNotNull { c ->
        val link = c.selectFirst("a[href*=viewers_choice]")?.attr("href")
        // `<p>Get Plowed | Holiday Edition <span>December 1st to 31st</span></p>`
        val about = c.selectFirst(".description p, p") ?: return@mapNotNull null
        Contest(Text.clean(about.ownText()) ?: return@mapNotNull null, Text.clean(about.selectFirst("span")?.text()), c.selectFirst("img")?.backgroundOrSrc(), Text.queryParam(link, "date"))
    }.distinctBy { it.date }

    fun entries(doc: Document, page: Int): Page<ContestEntry> = Page(
        doc.select(".contestEntry").mapNotNull { e ->
            val video = e.selectFirst(VideoItemParser.ITEM_SELECTOR)?.let { VideoItemParser.parse(it) } ?: return@mapNotNull null
            ContestEntry(video, Text.clean(e.selectFirst(".username")?.text()) ?: video.uploader?.name.orEmpty(), http(e.selectFirst("img.userAvatar")?.attr("src")),
                Text.clean(e.selectFirst(".position")?.text()), e.selectFirst(".contestEntry--header a[href]")?.attr("href"))
        }.distinctBy { it.video.viewKey },
        page, NumberedPagination.nextPage(doc, page),
    )

    fun hallOfFame(doc: Document): HallOfFame = HallOfFame(
        people = doc.select("li.modelBox").mapNotNull { b ->
            val a = b.selectFirst("a.modelBox--link[href]") ?: return@mapNotNull null
            fun t(css: String) = Text.clean(b.selectFirst(css)?.text())
            HallOfFamer(t(".modelBox--username") ?: return@mapNotNull null, a.attr("href"), http(b.selectFirst("img")?.attr("src")), t(".modelBox--title"),
                t(".modelBox--prize"), t(".js-viewsCount"), t(".js-videosCount"), t(".js-subscribersCount"))
        },
        videos = doc.select(VideoItemParser.ITEM_SELECTOR).filter { it.closest("#headerWrapper, header") == null && ContentFilter.check(it) == null }.mapNotNull { VideoItemParser.parse(it) }.distinctBy { it.viewKey },
    )
}
