package red.elevated.phmobile.extractor.parser

import red.elevated.phmobile.extractor.ExtractorException
import org.jsoup.nodes.Document

/** Checks every fetched page for the site-wide failure states before a parser runs. */
object PageGuard {
    /** Markup of the 429 "Down for Maintenance" page. */
    private const val MAINTENANCE = "maintenancePageResponsive"

    fun checkStatus(code: Int, body: String, url: String, retryAfter: Long? = null) {
        when {
            code == 429 || (code >= 400 && body.contains(MAINTENANCE)) -> throw ExtractorException.RateLimited(retryAfter)
            code == 404 || code == 410 -> throw ExtractorException.NotFound(url)
            code == 451 -> throw ExtractorException.GeoBlocked("Unavailable in your region")
            code >= 400 -> throw ExtractorException.Http(code, url)
        }
    }

    /**
     * @param requireLogin whether the page must show a logged-in state.
     * @param hadLoginCookie whether we sent a login cookie (distinguishes expiry from never-logged-in).
     */
    fun checkDocument(doc: Document, requireLogin: Boolean, hadLoginCookie: Boolean) {
        if (doc.getElementById(MAINTENANCE) != null) throw ExtractorException.RateLimited(null)
        // Real (ID-based) age verification required by the region: out of scope. Some states of the USA get a letter to the
        // users ("your elected officials in Texas are requiring us to verify your age") on every page instead.
        if (doc.getElementById("age-verification-wrapper") != null || doc.getElementById("mandatoryDobFlag") != null ||
            (doc.selectFirst("a.button-notice") != null && doc.selectFirst("[data-video-vkey]") == null)
        ) {
            throw ExtractorException.GeoBlocked("This region requires the site's own age verification")
        }
        if (requireLogin && !isLoggedIn(doc)) {
            throw if (hadLoginCookie) ExtractorException.SessionExpired() else ExtractorException.NotLoggedIn()
        }
    }

    fun isLoggedIn(doc: Document): Boolean = doc.body().hasClass("logged-in")
}
