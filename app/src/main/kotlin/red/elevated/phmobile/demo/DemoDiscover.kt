package red.elevated.phmobile.demo

import red.elevated.phmobile.extractor.DiscoverApi
import red.elevated.phmobile.extractor.SiteLink
import red.elevated.phmobile.extractor.model.HomeTag
import red.elevated.phmobile.extractor.model.HottestList
import red.elevated.phmobile.extractor.model.NotInterestedVideo
import red.elevated.phmobile.extractor.model.Trending

/** Demo data for the hottest videos of a country, trending searches and recommendations. */
internal class DemoDiscover(private val data: DemoData) : DiscoverApi {
    private var personal = true
    private val hidden = LinkedHashMap<Long, NotInterestedVideo>()

    override val personalized: Boolean get() = personal
    override val detectedCountry: String get() = "sk"
    override suspend fun hottest(country: String?, page: Int) = data.slow().let { HottestList(country ?: detectedCountry, data.page(11 + (country?.hashCode()?.rem(7) ?: 0), page)) }
    override suspend fun trending() = data.slow().let { Trending(data.words.take(8).map { it.lowercase() }, (0 until 6).map { data.member(it).copy(name = data.models[it % 4], path = "/model/demo$it") }) }
    override suspend fun homeTags() = data.slow().let { data.words.map { it.lowercase() }.map { HomeTag(it, SiteLink.Search(it)) } }
    override suspend fun randomVideo() = data.slow().let { "demo${(0..400).random()}" }
    override suspend fun personalizedRecommendations() = data.slow().let { personal }
    override suspend fun setPersonalizedRecommendations(on: Boolean) { data.slow(); personal = on }
    override suspend fun setNotInterested(videoId: Long, notInterested: Boolean) {
        data.slow()
        if (notInterested) hidden[videoId] = data.video((videoId - 1000).toInt()).let { NotInterestedVideo(videoId, it.viewKey, it.title, it.thumbnailUrl) } else hidden.remove(videoId)
    }
    override suspend fun notInterestedVideos() = data.slow().let { hidden.values.toList().asReversed() }
}
