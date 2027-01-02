package red.elevated.phmobile.extractor

import kotlinx.serialization.json.JsonArray
import org.jsoup.nodes.Document
import red.elevated.phmobile.extractor.model.HomeTag
import red.elevated.phmobile.extractor.model.HottestList
import red.elevated.phmobile.extractor.model.NotInterestedVideo
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.SiteSection
import red.elevated.phmobile.extractor.model.Trending
import red.elevated.phmobile.extractor.parser.HomeTagsParser
import red.elevated.phmobile.extractor.parser.InlineJson
import red.elevated.phmobile.extractor.parser.MobileVideoListParser
import red.elevated.phmobile.extractor.parser.VideoListParser
import red.elevated.phmobile.extractor.parser.PlaylistEditResponseParser
import red.elevated.phmobile.extractor.parser.Text
import red.elevated.phmobile.extractor.parser.long
import red.elevated.phmobile.extractor.parser.obj
import red.elevated.phmobile.extractor.parser.str

/** Lists by country, what is trending, and what the site recommends. */
interface DiscoverApi {
    /** Two-letter code of the country the site sees the phone in, once a page was loaded. */
    val detectedCountry: String? get() = null

    /** The hottest videos in [country], or where the phone is. */
    suspend fun hottest(country: String? = null, page: Int = 1): HottestList = unsupported("Hottest videos")

    suspend fun trending(): Trending = unsupported("Trending searches")

    /** The strip of tags above the videos of the front page; empty where the chosen part of the site has none. */
    suspend fun homeTags(): List<HomeTag> = unsupported("Tags")

    /** Any video: its view key. */
    suspend fun randomVideo(): String = unsupported("Random video")

    /** The same, as the last page of recommendations said; null before there was one. */
    val personalized: Boolean? get() = null

    /** Whether the site picks recommendations by what the account watched. */
    suspend fun personalizedRecommendations(): Boolean = unsupported("Recommendations")
    suspend fun setPersonalizedRecommendations(on: Boolean): Unit = unsupported("Recommendations")

    /** Tells the site not to recommend a video, or takes that back. */
    suspend fun setNotInterested(videoId: Long, notInterested: Boolean): Unit = unsupported("Not interested")
    suspend fun notInterestedVideos(): List<NotInterestedVideo> = unsupported("Not interested")
}

internal class SiteDiscover(private val core: SiteCore) : DiscoverApi {
    override val detectedCountry: String? get() = core.detectedCountry
    override val personalized: Boolean? get() = core.personalized

    override suspend fun hottest(country: String?, page: Int): HottestList {
        val path = core.segment.effective(SiteSection.VIDEOS).prefix + "/video" + Query().add("o", "ht").add("cc", country).page(page)
        val desktop = DesktopLists.wanted()
        val doc = core.fetchDoc(path, "hottest", mobile = !desktop, country = country).first
        val videos = if (desktop) VideoListParser.parse(doc, "hottest", page) else MobileVideoListParser.parse(doc, "hottest", page)
        return HottestList(country ?: SiteCore.countryOf(doc) ?: core.detectedCountry, videos)
    }

    /** Every page in the desktop layout carries both lists in its search box. */
    override suspend fun trending(): Trending {
        val doc = core.fetchDoc("/categories", "categories").first
        val searches = values(doc, "trending").mapNotNull { Text.clean(it["value"].str()) }
        val people = values(doc, "pornstar").mapNotNull { o ->
            val path = o["href"].str() ?: return@mapNotNull null
            ProfileCard(Text.clean(o["value"].str()) ?: return@mapNotNull null, path, o["avatar"].str())
        }
        return Trending(searches, people)
    }

    override suspend fun homeTags(): List<HomeTag> = HomeTagsParser.parse(core.fetchDoc(core.segment.homePath, "home", mobile = true).first)

    private fun values(doc: Document, type: String) = doc.selectFirst("search-list[type=$type]")?.attr("search-list")
        ?.let { runCatching { InlineJson.json.parseToJsonElement(it) as? JsonArray }.getOrNull() }.orEmpty().mapNotNull { it.obj() }

    override suspend fun randomVideo(): String {
        val r = core.checked(core.http.get("${core.base}/video/random", "${core.base}/"))
        return Text.queryParam(r.url, "viewkey") ?: throw ExtractorException.ParseFailure("random video", "viewkey")
    }

    override suspend fun personalizedRecommendations(): Boolean {
        val doc = core.fetchDoc("/recommended", "recommended").first
        val switch = doc.selectFirst("#recommendSwitch") ?: throw ExtractorException.ParseFailure("recommended", "#recommendSwitch")
        return switch.hasAttr("checked").also { core.personalized = it }
    }

    override suspend fun setPersonalizedRecommendations(on: Boolean) {
        core.checked(core.http.get("${core.base}/recommended/toggle_recommendations?hide_recommendations=" + (if (on) 0 else 1), "${core.base}/recommended", xhr = true))
        core.personalized = on
    }

    override suspend fun setNotInterested(videoId: Long, notInterested: Boolean) {
        val call = if (notInterested) "ajax_video_not_interested" else "ajax_video_interest"
        val form = mapOf("token" to core.token(), "actionType" to "2", "entityType" to "video", "entityId" to "$videoId")
        PlaylistEditResponseParser.check(core.checked(core.http.postForm("${core.base}/api/v1/recommended/$call", form, "${core.base}/recommended")).body, "Not interested")
    }

    override suspend fun notInterestedVideos(): List<NotInterestedVideo> {
        val r = core.http.get("${core.base}/notInterested/manage", "${core.base}/recommended", xhr = true, extra = mapOf("X-Token" to core.token()))
        val data = InlineJson.json.parseToJsonElement(core.checked(r).body).obj()?.get("data").obj() ?: throw ExtractorException.ParseFailure("not interested", "data")
        return (data["videos"] as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e.obj() ?: return@mapNotNull null
            NotInterestedVideo(o["id"].long() ?: return@mapNotNull null, Text.queryParam(o["url"].str(), "viewkey"), Text.clean(o["name"].str()).orEmpty(), o["imgSrc"].str())
        }
    }
}
