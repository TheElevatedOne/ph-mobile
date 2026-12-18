package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.filter.FilterEngine
import red.elevated.phmobile.extractor.filter.FilterEngine.Type
import red.elevated.phmobile.extractor.filter.RequestFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class FilterEngineTest {
    private val page = "www.pornhub.com"

    @Test
    fun hostRulesAndHostsFile() {
        val e = FilterEngine.fromLists("||trafficjunky.net^\n0.0.0.0 ads.example.org\n127.0.0.1 localhost")
        assertTrue(e.shouldBlock("https://static.trafficjunky.net/x.js", page))
        assertTrue(e.shouldBlock("https://trafficjunky.net/", page))
        assertTrue(e.shouldBlock("https://ads.example.org/a.gif", page))
        assertFalse(e.shouldBlock("https://nottrafficjunky.net/", page))
        assertFalse(e.shouldBlock("https://localhost/", page))
    }

    @Test
    fun pathRulesWithEntities() {
        val e = FilterEngine.fromLists("||pornhub.*/_xa/ads\n/banner/*/ad_\n|https://exact.example/path|")
        assertTrue(e.shouldBlock("https://www.pornhub.com/_xa/ads_batch?x=1", page))
        assertTrue(e.shouldBlock("https://www.pornhub.org/_xa/ads?zone=1", page))
        assertFalse(e.shouldBlock("https://www.pornhub.com/video?c=1", page))
        assertTrue(e.shouldBlock("https://cdn.example/banner/big/ad_1.png", page))
        assertTrue(e.shouldBlock("https://exact.example/path", page))
        assertFalse(e.shouldBlock("https://exact.example/path/more", page))
    }

    @Test
    fun separatorAndWildcard() {
        val e = FilterEngine.fromLists("||ads.example.com^\$script\n-advert-*.gif^")
        assertTrue(e.shouldBlock("https://ads.example.com/x.js", page, Type.SCRIPT))
        assertFalse(e.shouldBlock("https://ads.example.com/x.png", page, Type.IMAGE))
        assertTrue(e.shouldBlock("https://cdn.example/a-advert-1.gif?x", page))
    }

    @Test
    fun exceptionsAndImportant() {
        val e = FilterEngine.fromLists("||cdn.example^\n@@||cdn.example/ok/\n||bad.example^\$important\n@@||bad.example^")
        assertTrue(e.shouldBlock("https://cdn.example/ad.js", page))
        assertFalse(e.shouldBlock("https://cdn.example/ok/lib.js", page))
        assertTrue(e.shouldBlock("https://bad.example/x", page))
    }

    @Test
    fun domainAndPartyOptions() {
        val e = FilterEngine.fromLists("/track.js\$domain=pornhub.com|~sub.pornhub.com\n||tp.example^\$third-party")
        assertTrue(e.shouldBlock("https://cdn.x/track.js", "www.pornhub.com"))
        assertFalse(e.shouldBlock("https://cdn.x/track.js", "sub.pornhub.com"))
        assertFalse(e.shouldBlock("https://cdn.x/track.js", "other.com"))
        assertTrue(e.shouldBlock("https://tp.example/x", "www.pornhub.com"))
        assertFalse(e.shouldBlock("https://tp.example/x", "www.tp.example"))
    }

    @Test
    fun dangerousOrUnsupportedRulesAreSkipped() {
        // An empty pattern limited to websockets must not block normal pages; popup/redirect rules are skipped.
        val e = FilterEngine.fromLists("\$websocket,domain=pornhub.com\n.com./\$popup,domain=pornhub.com\n||x.example^\$redirect=noop.js\n/^https?:\\/\\/re\\.gex/")
        assertFalse(e.shouldBlock("https://www.pornhub.com/", page, Type.DOCUMENT))
        assertTrue(e.shouldBlock("wss://www.pornhub.com/socket", page))
        assertFalse(e.shouldBlock("https://x.example/a.js", page))
    }

    @Test
    fun cosmeticRulesForSite() {
        val e = FilterEngine.fromLists(
            """
            pornhub.com,pornhub.org##.js_promoItem
            pornhub.*##div[id^="customSkin"]
            pornhub.com##.sectionWrapper:has(> #bottomVideos > .wrapVideoBlock)
            pornhub.*##div.container:style(margin-top: 0px !important)
            pornhub.com##+js(set, foo, 1)
            ##.generic-ad
            example.com##.other
            pornhub.com##.keep
            pornhub.com#@#.keep
            """.trimIndent(),
        )
        val css = e.cosmeticCss("www.pornhub.com")
        assertTrue(css.contains(".js_promoItem"))
        assertTrue(css.contains("div[id^=\"customSkin\"]"))
        assertTrue(css.contains(":has(> #bottomVideos"))
        assertFalse(css.contains(":style("))
        assertFalse(css.contains("+js"))
        assertFalse(css.contains(".generic-ad"))
        assertFalse(css.contains(".other"))
        assertFalse(css.contains(".keep"))
    }

    @Test
    fun guessType() {
        assertEquals(Type.SCRIPT, FilterEngine.guessType("https://a/b.js?v=1"))
        assertEquals(Type.IMAGE, FilterEngine.guessType("https://a/b.jpg"))
        assertEquals(Type.MEDIA, FilterEngine.guessType("https://a/master.m3u8?e=1"))
        assertEquals(Type.OTHER, FilterEngine.guessType("https://a/api/v1/x"))
    }

    @Test
    fun requestFilterAllowlist() {
        assertFalse(RequestFilter.shouldBlock("https://www.pornhub.com/"))
        assertFalse(RequestFilter.shouldBlock("https://ei.phncdn.com/www-static/js/x.js"))
        assertFalse(RequestFilter.shouldBlock("https://www.google.com/recaptcha/api2/bframe?k=1"))
        assertFalse(RequestFilter.shouldBlock("https://www.gstatic.com/recaptcha/x.js"))
        assertTrue(RequestFilter.shouldBlock("https://static.trafficjunky.com/ab/ads_test.js"))
        assertTrue(RequestFilter.shouldBlock("https://ht-cdn2.adtng.com/a.mp4"))
        assertTrue(RequestFilter.shouldBlock("https://afterreel04.com/x"))
        assertTrue(RequestFilter.shouldBlock("https://www.pornhub.com/_xa/ads_batch?x"))
        assertTrue(RequestFilter.shouldBlock("https://www.pornhub.com/interstitial?viewkey=abc"))
        assertTrue(RequestFilter.shouldBlock("https://i.pornhub.com/_i?event=x"))
        assertTrue(RequestFilter.shouldBlock("https://pornhub.mainhub.com/authenticate/login_auto"))
        assertTrue(RequestFilter.shouldBlock("https://www.googletagmanager.com/gtm.js"))
        assertFalse(RequestFilter.shouldBlock("data:image/png;base64,AA"))
    }

    /**
     * Runs the real uBO default lists when they are available:
     * `./gradlew :extractor:test -PfilterLists=/path/to/dir` (dir with downloaded *.txt lists).
     */
    @Test
    fun realLists() {
        val dir = System.getProperty("filterLists").orEmpty()
        assumeTrue("set -PfilterLists to run", dir.isNotEmpty() && File(dir).isDirectory)
        val t0 = System.nanoTime()
        val e = FilterEngine.fromLists(*File(dir).listFiles { f -> f.name.endsWith(".txt") }!!.map { it.readText() }.toTypedArray())
        val buildMs = (System.nanoTime() - t0) / 1_000_000
        println("rules=${e.ruleCount} build=${buildMs}ms buckets=${e.bucketStats()}")
        // Ads / trackers from the HAR captures
        listOf(
            "https://www.pornhub.com/_xa/ads_batch?ads=1",
            "https://static.trafficjunky.com/invocation/embeddedads/production/embeddedads.es6.min.js?v=1",
            "https://www.googletagmanager.com/gtm.js?id=GTM-1",
            "https://region1.analytics.google.com/g/collect?v=2",
            "https://ht-cdn2.adtng.com/a7/creatives/1/1.mp4",
            "https://stats.g.doubleclick.net/g/collect",
        ).forEach { assertTrue("should block $it", e.shouldBlock(it, page)) }
        // Things the site and login need
        listOf(
            "https://www.pornhub.com/" to Type.DOCUMENT,
            "https://www.pornhub.com/front/authenticate" to Type.XHR,
            "https://ei.phncdn.com/www-static/js/lib/ph-functions.js?cache=1" to Type.SCRIPT,
            "https://hv-h.phncdn.com/hls/c6541/videos/202611/05/1/720P_4000K_1.mp4/master.m3u8?h=x&e=1&f=1" to Type.MEDIA,
            "https://www.google.com/recaptcha/api2/anchor?k=x" to Type.SUBDOCUMENT,
            "https://www.gstatic.com/recaptcha/releases/x/recaptcha__en.js" to Type.SCRIPT,
        ).forEach { (u, type) -> assertFalse("must not block $u", e.shouldBlock(u, page, type)) }
        val css = e.cosmeticCss(page)
        println("cosmetic selectors for $page: ${css.lines().size}")
        assertTrue(css.contains(".js_promoItem"))
        // speed: first pass compiles the lazily-built regexes, second pass is steady state
        val urls = (0 until 10_000).map { "https://ei.phncdn.com/videos/202410/24/$it/thumbs_12/x$it.jpg" }
        val t1 = System.nanoTime()
        urls.forEach { e.shouldBlock(it, page) }
        val t2 = System.nanoTime()
        urls.forEach { e.shouldBlock(it, page) }
        println("10k lookups cold=${(t2 - t1) / 1_000_000}ms warm=${(System.nanoTime() - t2) / 1_000_000}ms")
    }
}
