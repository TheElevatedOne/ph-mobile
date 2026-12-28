package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.model.ChannelSearchSort
import red.elevated.phmobile.extractor.model.ChannelSummary
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.Performer
import red.elevated.phmobile.extractor.model.PerformerSearchSort
import red.elevated.phmobile.extractor.model.SiteSection
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.extractor.parser.ChannelsDirectoryParser
import red.elevated.phmobile.extractor.parser.ClipListParser
import red.elevated.phmobile.extractor.parser.PerformersParser

/** Looking people and channels up by name, and who appears with whom. */
interface DirectoryApi {
    suspend fun searchPerformers(query: String, sort: PerformerSearchSort = PerformerSearchSort.RELEVANCE, page: Int = 1): Page<Performer> = unsupported("Search")
    suspend fun searchChannels(query: String, sort: ChannelSearchSort = ChannelSearchSort.RELEVANCE, page: Int = 1): Page<ChannelSummary> = unsupported("Search")

    /** Who a pornstar has made videos with. */
    suspend fun coStars(profilePath: String, page: Int = 1): Page<Performer> = unsupported("Co-stars")

    /** Clips other members made from a pornstar's videos. */
    suspend fun communityClips(profilePath: String, page: Int = 1): Page<VideoSummary> = unsupported("Clips")
}

internal class SiteDirectory(private val core: SiteCore) : DirectoryApi {
    /** A search that finds nobody has no list on its page. */
    private inline fun <T> orNone(page: Int, read: () -> Page<T>): Page<T> =
        try { read() } catch (e: ExtractorException.ParseFailure) { Page(emptyList(), page, null) }

    override suspend fun searchPerformers(query: String, sort: PerformerSearchSort, page: Int): Page<Performer> {
        val q = Query().add("search", query.trim()).add("o", sort.param).page(page)
        return orNone(page) { PerformersParser.parse(core.fetchDoc(core.segment.effective(SiteSection.PORNSTARS).prefix + "/pornstars/search$q", "pornstar search").first, page) }
    }

    override suspend fun searchChannels(query: String, sort: ChannelSearchSort, page: Int): Page<ChannelSummary> {
        val q = Query().add("channelSearch", query.trim()).add("o", sort.param).page(page)
        return orNone(page) { ChannelsDirectoryParser.parse(core.fetchDoc(core.segment.effective(SiteSection.CHANNELS).prefix + "/channels/search$q", "channel search").first, page) }
    }

    override suspend fun coStars(profilePath: String, page: Int): Page<Performer> = try {
        PerformersParser.parse(core.fetchDoc(profileRoot(profilePath) + "/costars" + Query().page(page), "co-stars").first, page)
    } catch (e: ExtractorException.NotFound) {
        Page(emptyList(), page, null) // nobody known
    }

    override suspend fun communityClips(profilePath: String, page: Int): Page<VideoSummary> =
        ClipListParser.parse(core.fetchDoc(profileRoot(profilePath) + "/clips/by-community" + Query().page(page), "clips").first, page)
}
