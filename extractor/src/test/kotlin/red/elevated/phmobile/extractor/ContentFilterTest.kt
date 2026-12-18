package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.filter.ContentFilter
import red.elevated.phmobile.extractor.filter.FilterReason
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentFilterTest {
    private fun item(inner: String, attrs: String = "") =
        Jsoup.parseBodyFragment("""<ul><li class="pcVideoListItem videoblock" data-video-vkey="abc" data-entrycode="VidPg-premVid" $attrs>$inner</li></ul>""")
            .selectFirst("li")!!

    private val normalThumb = """<div class="phimage"><a class="linkVideoThumb" href="/view_video.php?viewkey=abc" title="t"><img src="https://x"/></a></div>"""

    @Test
    fun normalItemIsKept() {
        assertNull(ContentFilter.check(item(normalThumb)))
    }

    @Test
    fun normalEntryCodeIsNotAMarker() {
        // Every normal item has data-entrycode="VidPg-premVid"; it must not be treated as premium.
        assertNull(ContentFilter.check(item(normalThumb, "")))
    }

    @Test
    fun premiumIcon() {
        assertEquals(FilterReason.PREMIUM, ContentFilter.check(item(normalThumb + """<i class="premiumIcon cl tooltipTrig" data-title="Premium Video"></i>""")))
    }

    @Test
    fun gatewayModal() {
        val thumb = """<div class="phimage" onclick="triggerGatewayModal(event, true, 'x');"><a class="linkVideoThumb" href="/view_video.php?viewkey=abc"></a></div>"""
        assertEquals(FilterReason.PAID_GATEWAY, ContentFilter.check(item(thumb)))
    }

    @Test
    fun searchPromoSlot() {
        assertEquals(FilterReason.SPONSORED, ContentFilter.check(item(normalThumb, "data-entrycode=\"VidPg-premVid-SearchPage\"").also {
            it.attr("data-entrycode", "VidPg-premVid-SearchPage")
        }))
    }

    @Test
    fun externalLink() {
        val thumb = """<div class="phimage"><a class="linkVideoThumb" href="https://www.example-cams.com/x" title="t"></a></div>"""
        assertEquals(FilterReason.EXTERNAL_LINK, ContentFilter.check(item(thumb)))
        val blank = """<div class="phimage" data-target="_blank" rel="nofollow"><a class="linkVideoThumb" href="/view_video.php?viewkey=abc"></a></div>"""
        assertEquals(FilterReason.EXTERNAL_LINK, ContentFilter.check(item(blank)))
    }

    @Test
    fun adSlot() {
        assertEquals(FilterReason.AD, ContentFilter.check(item(normalThumb + """<iframe src="https://ads.example"></iframe>""")))
        assertEquals(FilterReason.AD, ContentFilter.check(item("""<div class="adContainer"></div>""")))
        assertEquals(FilterReason.AD, ContentFilter.check(item("""<a class="linkVideoThumb" href="/interstitial?viewkey=abc"></a>""")))
    }

    @Test
    fun payPerView() {
        assertEquals(FilterReason.PAY_PER_VIEW, ContentFilter.check(item(normalThumb + """<span class="priceTag">$4.99</span>""")))
    }

    @Test
    fun externalUrlDetection() {
        assertFalse(ContentFilter.isExternalUrl("/view_video.php?viewkey=a"))
        assertFalse(ContentFilter.isExternalUrl("https://www.pornhub.com/x"))
        assertFalse(ContentFilter.isExternalUrl("https://de.pornhub.com/x"))
        assertFalse(ContentFilter.isExternalUrl("javascript:void(0)"))
        assertTrue(ContentFilter.isExternalUrl("https://pornhub.mainhub.com/x"))
        assertTrue(ContentFilter.isExternalUrl("//evil.example/x"))
        assertTrue(ContentFilter.isExternalUrl("https://notpornhub.com/x"))
    }

    @Test
    fun paidVideoPage() {
        assertTrue(ContentFilter.isPaidVideoPage(isPremium = true, locked = false, saleVideo = false, isPurchased = false))
        assertTrue(ContentFilter.isPaidVideoPage(isPremium = false, locked = false, saleVideo = true, isPurchased = false))
        assertFalse(ContentFilter.isPaidVideoPage(isPremium = false, locked = false, saleVideo = false, isPurchased = true))
    }

    @Test
    fun everyRuleHasADocumentedMarker() {
        assertTrue(ContentFilter.rules.all { it.marker.isNotBlank() })
        assertEquals(FilterReason.entries.toSet(), ContentFilter.rules.map { it.reason }.toSet())
    }
}
