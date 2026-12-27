package red.elevated.phmobile.ui.web

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import red.elevated.phmobile.extractor.filter.FilterEngine
import red.elevated.phmobile.extractor.filter.RequestFilter

/** A site other than the video site that a WebView may use for one purpose, such as Google while signing in with Google. */
interface WebService {
    /** Whose pages may be shown. */
    fun showsPagesOf(host: String): Boolean
    /** What those pages may load. */
    fun loadsFrom(host: String): Boolean
}

/**
 * What a WebView of the app may load. The app shows real pages in three places only: the sign-in (login/), "Forgot
 * password" and the site's own forms ([SitePage]).
 *
 * As a page: the site, and nothing else but the [service] it was opened for. Inside a page: the site, its CDN and the
 * captcha provider ([RequestFilter]), minus what uBlock Origin's lists block. So no ad, no partner site and no pop-up
 * can replace or cover the form.
 */
class WebGuard(
    private val lists: () -> FilterEngine?,
    private val service: WebService? = null,
    /** Only pages of the site below this address, for a window that has one purpose. */
    private val sitePath: String = "/",
) {
    /** Host of the page on the screen; some rules only hold on one site. Written on the main thread, read on WebView's own. */
    @Volatile var pageHost: String = SITE_HOST

    /** Whether [url] may be opened as a page. */
    fun allowsPage(url: String): Boolean {
        val u = url.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return false
        return if (isSite(u.host)) u.encodedPath.startsWith(sitePath) && !RequestFilter.shouldBlock(url) else service?.showsPagesOf(u.host) == true
    }

    /** Whether a page may load [url] as a part of itself. */
    fun allowsPart(url: String, type: FilterEngine.Type): Boolean {
        val u: HttpUrl? = url.toHttpUrlOrNull()
        val known = u != null && service != null && (service.showsPagesOf(u.host) || service.loadsFrom(u.host))
        if (!known && RequestFilter.shouldBlock(url)) return false
        return lists()?.shouldBlock(url, pageHost, type) != true
    }

    companion object {
        const val SITE_HOST = "www.pornhub.com"
        const val ORIGIN = "https://$SITE_HOST"

        /** Hosts with the site's own pages: any language (`cz.pornhub.com`) and the phone address. `help.` and the like are other sites. */
        private val SITE_PAGES = Regex("(?:(?:www|m|[a-z]{2,3})\\.)?pornhub\\.com")
        fun isSite(host: String): Boolean = SITE_PAGES.matches(host)
    }
}

/** True for `google.com` and `accounts.google.com` with the rule "google.com". */
internal fun String.isHostOf(domain: String): Boolean = this == domain || endsWith(".$domain")

/** Where a request went, for the log: never the query, which can carry tokens. */
internal fun logAddress(url: String): String = url.toHttpUrlOrNull()?.let { it.host + it.encodedPath.take(80) } ?: url.substringBefore(':')
