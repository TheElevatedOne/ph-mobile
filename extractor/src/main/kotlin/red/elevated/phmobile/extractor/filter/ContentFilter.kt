package red.elevated.phmobile.extractor.filter

import org.jsoup.nodes.Element

enum class FilterReason {
    PREMIUM, PAID_GATEWAY, EXTERNAL_LINK, SPONSORED, AD, PAY_PER_VIEW
}

/**
 * The single place that decides which list items are paid, external or ads.
 * Each rule documents the marker it uses; keep docs/site-map.md §7 in sync when adding one.
 */
object ContentFilter {
    data class Rule(val reason: FilterReason, val marker: String, val matches: (Element) -> Boolean)

    val rules: List<Rule> = listOf(
        Rule(FilterReason.PREMIUM, "i.premiumIcon (\"Premium Video\" badge)") {
            it.selectFirst("i.premiumIcon, .premiumIcon, [data-title=Premium Video]") != null
        },
        Rule(FilterReason.PAID_GATEWAY, ".phimage[onclick*=triggerGatewayModal] (premium gateway)") {
            it.selectFirst("[onclick*=triggerGatewayModal]") != null
        },
        Rule(FilterReason.SPONSORED, "data-entrycode=VidPg-premVid-SearchPage (premium promo slot in search)") {
            it.attr("data-entrycode").endsWith("-SearchPage") ||
                it.selectFirst("[data-entrycode$=-SearchPage]") != null
        },
        Rule(FilterReason.EXTERNAL_LINK, "thumb link not on the site, or data-target=_blank/rel=nofollow wrapper") { el ->
            val link = el.selectFirst("a.linkVideoThumb, a.js-linkVideoThumb, a[href]")?.attr("href").orEmpty()
            isExternalUrl(link) || el.selectFirst(".phimage[data-target=_blank], .phimage[rel~=nofollow]") != null
        },
        Rule(FilterReason.AD, "li.js_promoItem / ins.adsbytrafficjunky ad slot, /interstitial ad-gate links (also .adContainer, iframe)") {
            it.selectFirst("a[href*=/interstitial], a[href*=/_xa/]") != null ||
            it.hasClass("js_promoItem") || it.hasClass("adContainer") || it.hasClass("emptyBlockSpace") ||
                it.selectFirst("ins.adsbytrafficjunky, .js_promoItem, .adContainer, [data-ad-slot], iframe, [src*=trafficjunky], [href*=trafficjunky]") != null
        },
        Rule(FilterReason.PAY_PER_VIEW, ".ppv / .fanOnly / .paidVideo / .priceTag markers") {
            it.selectFirst(".ppv, .fanOnly, .fan-only, .paidVideo, .priceTag, .price") != null ||
                it.classNames().any { c -> c.equals("ppv", true) || c.equals("fanOnly", true) || c.equals("paidVideo", true) }
        },
    )

    /** Returns why the item must be dropped, or null to keep it. */
    fun check(item: Element): FilterReason? = rules.firstOrNull { it.matches(item) }?.reason

    /** Links to other hosts (affiliate, live-cam, premium sister sites) are dropped. */
    fun isExternalUrl(href: String): Boolean {
        val h = href.trim()
        if (h.isEmpty() || h.startsWith("/") && !h.startsWith("//")) return false
        if (h.startsWith("javascript:") || h.startsWith("#")) return false
        val host = h.removePrefix("https:").removePrefix("http:").removePrefix("//").substringBefore('/').substringBefore('?').lowercase()
        return !(host == "pornhub.com" || host.endsWith(".pornhub.com"))
    }

    /** Video page level: paid/locked pages are not playable in the app. */
    fun isPaidVideoPage(isPremium: Boolean?, locked: Boolean?, saleVideo: Boolean?, isPurchased: Boolean?): Boolean =
        isPremium == true || locked == true || (saleVideo == true && isPurchased != true)
}
