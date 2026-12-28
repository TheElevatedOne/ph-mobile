package red.elevated.phmobile.extractor

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.junit.Assume.assumeTrue
import org.junit.Test
import red.elevated.phmobile.extractor.model.FeedItemKind
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.extractor.parser.*
import java.io.File
import java.net.URI

/**
 * Runs the parsers over pages recorded from the live site in a browser: `-Precordings=<dir>` with `*.jsonl` files, one
 * request per line (`url`, `type`, `status`, `body`, optional `layout`). Never runs by itself or in CI: recordings hold
 * account data and stay out of the repository. It prints addresses, counts and missing fields, never titles or names.
 * `-PrecordingsOnly=<regex>` limits it to matching addresses.
 */
class RecordingsTest {
    private val dir = File(System.getProperty("recordings").orEmpty())
    private val only = System.getProperty("recordingsOnly").orEmpty().takeIf { it.isNotEmpty() }?.let(::Regex)
    private val problems = mutableListOf<String>()

    private class Recorded(val url: String, val mobile: Boolean, val body: String) {
        val uri: URI = URI(url.substringBefore('#').replace("|", "%7C").replace(" ", "%20"))
        val path: String = uri.path.trimEnd('/').ifEmpty { "/" }
        val doc: Document by lazy { Jsoup.parse(body, url) }
    }

    @Test fun parsersReadTheRecordedPages() {
        assumeTrue("needs -Precordings=<dir>", dir.isDirectory)
        dir.listFiles { f -> f.extension == "jsonl" }.orEmpty().sorted().forEach { file ->
            println("== ${file.name}")
            file.useLines { lines -> lines.forEach { line -> read(line)?.let(::check) } }
        }
        println("\n${problems.size} problems"); problems.forEach(::println)
    }

    private fun read(line: String): Recorded? {
        if (line.isBlank() || "\"type\":\"Document\"" !in line && "\"type\": \"Document\"" !in line) return null
        val o = Json.parseToJsonElement(line).jsonObject
        fun s(k: String) = o[k].str()
        val url = s("url") ?: return null
        val host = runCatching { URI(url.substringBefore('?')).host }.getOrNull() ?: return null
        if (!host.endsWith("pornhub.com") || s("status") != "200") return null
        if (only?.containsMatchIn(url) == false) return null
        return Recorded(url, s("layout") == "mobile", s("body")?.takeIf { it.length > 1000 } ?: return null)
    }

    private fun check(r: Recorded) {
        val p = r.path
        when {
            p == "/view_video.php" -> report(r, "video") {
                val v = VideoPageParser.parse(r.doc, r.body)
                "streams ${v.streams.size} comments ${v.comments.size} related ${v.related.size} tags ${v.tags.size} cats ${v.categories.size} hot ${v.hotspots.size} clips ${v.clipSource?.earliestStart} " +
                    missing("uploader" to v.uploader, "likes" to v.likes, "views" to v.views, "date" to v.uploadDate, "duration" to v.durationSeconds)
            }
            Regex("/(gay/|lesbian/)?categories").matches(p) -> report(r, "categories") { "${CategoriesParser.parse(r.doc).size}" }
            Regex("/(gay/)?pornstars(/search)?|/pornstar/[^/]+/costars").matches(p) -> report(r, "performers") {
                val l = PerformersParser.parse(r.doc, page(r)); "${l.items.size} next ${l.nextPage} " + rates(l.items, "image" to { it.imageUrl }, "videos" to { it.videoCountText }, "views" to { it.viewsText }, "rank" to { it.rank })
            }
            p == "/channels" || p == "/channels/search" -> report(r, "channels") { val l = ChannelsDirectoryParser.parse(r.doc, page(r)); "${l.items.size} next ${l.nextPage} " + rates(l.items, "image" to { it.imageUrl }) }
            Regex("/channels/[^/]+(/videos)?|/(model|pornstar)/[^/]+(/videos)?").matches(p) -> report(r, "channel") {
                val c = ChannelParser.parse(r.doc, p, page(r))
                "videos ${c.videos?.items?.size} next ${c.videos?.nextPage} facts ${c.facts.size} " +
                    missing("subscription" to c.subscription, "avatar" to c.avatarUrl, "cover" to c.coverUrl, "subscribers" to c.subscriberCount, "views" to c.videoViews, "about" to c.about)
            }
            Regex("/users/[^/]+").matches(p) -> report(r, "user") { val c = ChannelParser.parse(r.doc, p, 1); "facts ${c.facts.size} " + missing("subscription" to c.subscription, "avatar" to c.avatarUrl, "subscribers" to c.subscriberCount, "about" to c.about) }
            Regex(".*/(gifs|gifs/video|gifs/search|gifs/public)").matches(p) -> report(r, "gifs") { val l = GifListParser.parse(r.doc, "gifs", page(r)); "${l.items.size} next ${l.nextPage}" }
            Regex("/gif/\\d+").matches(p) -> report(r, "gif") { val g = GifPageParser.parse(r.doc, r.body); g.toString().length.toString() }
            Regex("/(gay/)?albums(/.*)?|.*/photos/public").matches(p) -> report(r, "albums") { val l = AlbumListParser.parse(r.doc, "albums", page(r)); "${l.items.size} next ${l.nextPage}" }
            Regex("/album/\\d+").matches(p) -> report(r, "album") { val a = AlbumPageParser.parse(r.doc, p.substringAfterLast('/').toLong(), page(r)); "photos ${a.photos.items.size} next ${a.photos.nextPage}" }
            p == "/myclips" -> report(r, "my clips") { "${ClipListParser.mine(r.doc, 1).items.size}" }
            Regex("(/transgender)?/playlists|.*/playlists/favorites").matches(p) -> report(r, "playlists") { val l = PlaylistDirectoryParser.parse(r.doc, page(r)); "${l.items.size} next ${l.nextPage}" }
            Regex("/users/[^/]+/playlists").matches(p) -> report(r, "own playlists") { "${PlaylistsParser.parse(r.doc).size}" }
            p.endsWith("/stream") || p == "/feeds" || p == "/community" -> report(r, "feed") {
                val l = FeedParser.parse(r.doc, page(r), cumulative = p != "/community")
                "${l.items.size} of ${r.doc.select("section.feedItemSection").size} next ${l.nextPage} " + l.items.groupingBy { it.kind }.eachCount() +
                    " votes ${l.items.count { it.canVote }} comments ${l.items.sumOf { it.comments.size }} (${l.items.sumOf { i -> i.comments.count { it.rateUrl != null } }} rateable) " +
                    rates(l.items, "image" to { it.author.imageUrl }, "date" to { it.dateText }, "action" to { it.action.ifEmpty { null } }, "content" to { i ->
                        i.text ?: i.album ?: i.playlist ?: i.videos.firstOrNull() ?: i.people.firstOrNull() ?: i.gifs.firstOrNull() ?: i.action.takeIf { i.kind == FeedItemKind.ACHIEVEMENT }
                    })
            }
            p == "/user/search" || p.startsWith("/user/discover/") -> report(r, "members") { val l = MembersParser.parse(r.doc, page(r)); "${l.items.size} next ${l.nextPage} verified ${l.items.count { it.verified }} " + rates(l.items, "image" to { it.imageUrl }) }
            p == "/chat/index" -> report(r, "inbox") { val i = ChatParser.inbox(r.body); "${i.conversations.size} unread ${i.conversations.sumOf { it.unread }} notices ${i.conversations.count { it.isVideoNotice }} " + rates(i.conversations, "image" to { it.imageUrl }, "text" to { it.lastMessage.ifEmpty { null } }) }
            p == "/settings" -> report(r, "settings") {
                val a = AccountSettingsParser.parse(r.doc, r.body)
                "emails ${a.emails.size} privacy ${a.privacy.size} (choices ${(a.emails + a.privacy).count { !it.isSwitch }}) sessions ${a.sessions.size} current ${a.sessions.count { it.isCurrent }} blocked ${a.blocked.size} " + missing("email" to a.email, "name" to a.username, "preference" to a.contentPreference)
            }
            p == "/contest_hub" -> report(r, "contests") { val l = ContestParser.contests(r.doc); "${l.size} dated ${l.count { it.date != null }} " + rates(l, "period" to { it.period }, "image" to { it.imageUrl }) }
            p == "/contest_hub/viewers_choice" -> report(r, "contest") { val l = ContestParser.entries(r.doc, page(r)); "${l.items.size} next ${l.nextPage} " + rates(l.items, "place" to { it.place }, "image" to { it.imageUrl }, "path" to { it.path }) }
            p == "/contest_hub/hall-of-fame" -> report(r, "hall of fame") { val h = ContestParser.hallOfFame(r.doc); "people ${h.people.size} videos ${h.videos.size} " + rates(h.people, "image" to { it.imageUrl }, "title" to { it.title }, "prize" to { it.prize }, "views" to { it.views }) }
            p == "/view_clip.php" -> report(r, "clip") { val v = VideoPageParser.parse(r.doc, r.body); "streams ${v.streams.size} " + missing("full" to v.fullVideo, "uploader" to v.uploader) }
            p.endsWith("/achievements") -> report(r, "achievements") { "${ProfileParsers.achievements(r.doc).size}" }
            p.endsWith("subscriptions") && p.startsWith("/users/") -> report(r, "subscriptions") { "${ProfileParsers.subscriptions(r.doc).size}" }
            (p.endsWith("/clips") || p.endsWith("/by-community")) && p != "/myclips" -> report(r, "clips") { val l = ClipListParser.parse(r.doc, page(r)); "${l.items.size} next ${l.nextPage} ${videos(l)}" }
            Regex("/playlist/\\d+").matches(p) -> report(r, "playlist") { "token ${PlaylistDirectoryParser.token(r.doc, r.body) != null} " + videos(VideoListParser.parse(r.doc, "playlist", 1)) }
            Regex("/(gay/)?shorties(/.*)?").matches(p) -> report(r, "shorts") { "embedded ${ShortsParser.embedded(r.body).size} seed ${ShortsParser.seed(r.body) != null} token ${ShortsParser.token(r.body) != null}" }
            VIDEO_LIST.matches(p) -> report(r, "videos") {
                videos(if (r.mobile) MobileVideoListParser.parse(r.doc, "list", page(r)) else VideoListParser.parse(r.doc, "list", page(r))) +
                    if (p.endsWith("/search")) " related ${RelatedSearches.parse(r.doc).size}" else ""
            }
            p == "/gifgenerator" && "viewkey" in r.url -> report(r, "GIF maker") { val o = InlineJson.extract(r.body, Regex("""var\s+GIF_GENERATE\s*=""")).obj(); missing("config" to o, "upload" to o?.get("uploadUrl"), "length" to o?.get("videoDuration")) }
            else -> println("   -  ${short(r)}")
        }
    }

    private fun videos(l: Page<VideoSummary>) = "${l.items.size} next ${l.nextPage} filtered ${l.filtered} " + rates(
        l.items, "thumb" to { it.thumbnailUrl }, "preview" to { it.previewUrl }, "duration" to { it.durationSeconds },
        "views" to { it.views }, "uploader" to { it.uploader }, "id" to { it.id },
    )

    private fun report(r: Recorded, what: String, read: () -> String) {
        val out = runCatching(read).getOrElse { problems += "$what ${short(r)}: ${it.javaClass.simpleName} ${it.message?.take(160)}"; "FAILED ${it.message?.take(120)}" }
        println("${if (r.mobile) "m" else "d"} ${what.padEnd(13)} ${short(r).padEnd(62)} $out")
    }

    private fun short(r: Recorded) = (r.uri.host.substringBefore('.') + r.path + r.uri.query?.let { "?$it" }.orEmpty()).take(90)
    private fun page(r: Recorded) = Regex("[?&]page=(\\d+)").find(r.url)?.groupValues?.get(1)?.toIntOrNull() ?: 1
    private fun missing(vararg f: Pair<String, Any?>) = f.filter { it.second == null }.joinToString(",") { it.first }.ifEmpty { "" }.let { if (it.isEmpty()) "" else "MISSING $it" }
    private fun <T> rates(l: List<T>, vararg f: Pair<String, (T) -> Any?>) =
        f.mapNotNull { (n, g) -> l.count { g(it) == null }.takeIf { it > 0 }?.let { "$n $it" } }.joinToString(" ").let { if (it.isEmpty()) "" else "without: $it" }

    private companion object {
        val VIDEO_LIST = Regex(
            "/|/(gayporn|lesbian|transgender|recommended|hd|vr|interactive|popularwithwomen|subscriptions|likedvideos|described-video|sfw)" +
                "|/(gay|lesbian)/(video|recommended).*|/video(/search|/incategories/.*)?|/categories/.+|/language/.+" +
                "|/users/[^/]+/videos/(favorites|recent|public)|.*/videos/upload",
        )
    }
}
