package red.elevated.phmobile.extractor

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import red.elevated.phmobile.extractor.http.FetchResult
import red.elevated.phmobile.extractor.http.HttpEngine
import red.elevated.phmobile.extractor.http.RequestOverrides
import red.elevated.phmobile.extractor.model.Segment
import red.elevated.phmobile.extractor.model.SiteLanguage
import red.elevated.phmobile.extractor.parser.PageGuard

/** What every part of the site access shares: the address, loading a page, and the token its requests need. */
internal class SiteCore(val http: HttpEngine, val config: SiteConfig) {
    private val fixedBase = config.baseUrl.trimEnd('/').takeIf { it != SiteConfig.DEFAULT_BASE_URL }

    /** The site has one address per language (`cz.pornhub.com`); the login counts on all of them. */
    @Volatile var language: SiteLanguage = SiteLanguage.ENGLISH
    val base: String get() = fixedBase ?: language.origin

    /** Which part of the site lists come from. */
    @Volatile var segment: Segment = Segment.STRAIGHT

    @Volatile var lastToken: String? = null

    /** Whether recommendations are personal, as the last page of them said. */
    @Volatile var personalized: Boolean? = null

    /** The country the site sees us in: its "Hottest in …" link names it on every page. */
    @Volatile var detectedCountry: String? = null
        private set

    /**
     * Loads and checks a page. [mobile] asks for the site's phone layout; [country] is the two-letter code its country
     * menu would set (only "hottest" lists look at it).
     */
    suspend fun fetchDoc(pathAndQuery: String, pageName: String, mobile: Boolean = false, country: String? = null): Pair<Document, String> {
        if (config.requireLogin && !http.cookieJar.hasLoginCookie()) throw ExtractorException.NotLoggedIn()
        val url = absolute(pathAndQuery)
        val r = http.get(url, referer = "$base/", extra = buildMap {
            if (mobile) put(RequestOverrides.PLATFORM, "mobile")
            if (country != null) put(RequestOverrides.COUNTRY, country)
        })
        PageGuard.checkStatus(r.code, r.body, url, r.retryAfter)
        // Parsing a large page takes tens of milliseconds: never on the caller's (possibly UI) thread.
        val doc = withContext(Dispatchers.Default) { Jsoup.parse(r.body, r.url) }
        PageGuard.checkDocument(doc, config.requireLogin, http.cookieJar.hasLoginCookie())
        doc.selectFirst("[data-token]")?.attr("data-token")?.ifEmpty { null }?.let { lastToken = it }
        if (country == null) countryOf(doc)?.let { detectedCountry = it }
        return doc to r.body
    }

    /** The token of the last page, or of a light page loaded for it. */
    suspend fun token(): String = lastToken ?: tokenFrom(fetchDoc("/categories", "categories").first)

    fun tokenFrom(doc: Document): String =
        doc.selectFirst("[data-token]")?.attr("data-token")?.ifEmpty { null }
            ?: Regex("""token=([A-Za-z0-9_\-.%]+)""").find(doc.html())?.groupValues?.get(1)
            ?: throw ExtractorException.ParseFailure(doc.location(), "page token")

    fun absolute(href: String) = when {
        href.startsWith("http") -> href
        href.startsWith("//") -> "https:$href"
        else -> base + (if (href.startsWith("/")) href else "/$href")
    }

    fun enc(s: String): String = java.net.URLEncoder.encode(s, Charsets.UTF_8)

    /** Throws what the status means, else gives the answer back. */
    fun checked(r: FetchResult): FetchResult = r.also { PageGuard.checkStatus(it.code, it.body, it.url, it.retryAfter) }

    companion object {
        fun countryOf(doc: Document): String? =
            doc.selectFirst(".hottestInCountry [class*=round-flag-]")?.classNames()?.firstOrNull { it.startsWith("round-flag-") }?.removePrefix("round-flag-")
    }
}
