package red.elevated.phmobile.extractor.filter

/**
 * Network-level ad blocking for anything that renders the real site (the login WebView).
 * It is an allowlist: only the site, its own CDN and the captcha provider may load.
 * Everything else is blocked: ad networks (trafficjunky, adtng, tsyndicate…), cam and affiliate
 * sites, sister/premium sites and analytics. On top of that the site's own ad, tracking and
 * interstitial endpoints are blocked.
 *
 * Hosts are from the HAR captures (docs/site-map.md §7).
 */
object RequestFilter {
    /** Registrable domains that may load (subdomains included). */
    private val ALLOWED_DOMAINS = listOf(
        "pornhub.com", "phncdn.com",
        // reCAPTCHA / sign-in challenges
        "google.com", "gstatic.com", "recaptcha.net", "googleapis.com",
    )

    /** Site paths that are ads, tracking or ad gates even though they are on an allowed host. */
    private val BLOCKED_PATHS = listOf(
        Regex("""^/_xa/"""), // ad server (ads_batch, ads, popunders)
        Regex("""^/_xd/"""), // cross-domain tracking
        Regex("""^/interstitial"""), // full-screen ad between videos (mobile)
        Regex("""^/front/menu_livesex"""),
        Regex("""^/svvt/"""), // view tracking
        Regex("""^/utils/reportTimeWatched"""),
        Regex("""^/api/v1/video/category_tracker"""),
        Regex("""^/authenticate/goToMainhub"""),
        Regex("""^/pornhubx/"""), // premium purchase flow
    )

    /** Tracking hosts that would otherwise pass the allowlist. */
    private val BLOCKED_HOSTS = listOf(
        "i.pornhub.com", // analytics beacons (/_i)
        "www.googletagmanager.com", "region1.analytics.google.com", "www.google-analytics.com",
        "region1.google-analytics.com", "stats.g.doubleclick.net", "accounts.google.com",
    )

    fun shouldBlock(url: String): Boolean {
        val noScheme = url.substringAfter("://", "")
        if (noScheme.isEmpty()) return !(url.startsWith("data:") || url.startsWith("blob:") || url.startsWith("about:"))
        val host = noScheme.substringBefore('/').substringBefore('?').substringBefore(':').lowercase()
        val path = "/" + noScheme.substringAfter('/', "").substringBefore('?')
        if (host in BLOCKED_HOSTS) return true
        if (ALLOWED_DOMAINS.none { host == it || host.endsWith(".$it") }) return true
        if (host.endsWith("pornhub.com") && BLOCKED_PATHS.any { it.containsMatchIn(path) }) return true
        return false
    }

    /**
     * Cosmetic filter for the WebView: hides ad slots, cam/live-sex links, premium upsells and
     * overlay popups that survive network blocking (empty slots, in-page promos).
     */
    const val HIDE_CSS = """
        ins.adsbytrafficjunky, .js_promoItem, .tjListItem, .videoSearchTjAd1, .js-nativeTjVideoGrid,
        [data-spot-id], [id^="tj-"], .adContainer, .adsRemoveButtonWrapper, .removeAdLink,
        .premiumWrapper, .gatewayWrapper, #gateway-modal, [class*="Modal_"][class*="_premium"],
        .gtm-event-header-paidtabs, .js-liveCam, .livesex, [href*="livesex"], [href*="cams."], [href*="/live"],
        [href*="mainhub.com"], [href*="pornhubpremium.com"], [href*="fancentro"], [href*="trafficjunky"],
        [onclick*="triggerGatewayModal"], .modelSignupCta-badge, #js-networkBar, .networkBarWrapper,
        #js-ageDisclaimerModal, #age-disclaimer-app, .ageDisclaimerModal
        { display: none !important; }
        html, body { overflow: auto !important; }
    """
}
