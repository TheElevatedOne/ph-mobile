package red.elevated.phmobile.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import red.elevated.phmobile.extractor.SiteLink
import red.elevated.phmobile.extractor.filter.FilterEngine
import red.elevated.phmobile.extractor.model.LinkRef

class LinkRulesTest {
    private fun web(url: String) = LinkRules.target(url) as? LinkTarget.Web

    @Test fun pagesTheAppHasOpenInTheApp() {
        assertEquals(SiteLink.Video("ph5f0"), (LinkRules.target("https://www.pornhub.com/view_video.php?viewkey=ph5f0") as LinkTarget.Screen).link)
        assertTrue(LinkRules.target("https://cz.pornhub.com/playlist/12") is LinkTarget.Screen)
        assertTrue(LinkRules.target("//www.pornhub.com/model/fox") is LinkTarget.Screen)
        assertTrue(LinkRules.target("https://www.pornhub.com/information/terms") is LinkTarget.Site)
        assertTrue("help has no screen, whatever its address looks like", LinkRules.target("https://help.pornhub.com/hc/en-us") is LinkTarget.Site)
    }

    @Test fun othersAreWebPages() {
        assertEquals("instagram.com", web("https://www.instagram.com/fox/")?.host)
        assertEquals("foxofficial.com", web("http://foxofficial.com/ph")?.host)
    }

    @Test fun advertisingAndPartnersAreNotOffered() {
        listOf(
            "https://ads.trafficjunky.net/ads?zone_id=1", "https://a.neurogrid7.com/x", "https://livehdcams.com/?AFNO=1-1", "https://streamen.com/",
            "https://www.pornhubpremium.com/premium_signup?join=1", "https://pornhubapparel.com/", "https://www.fanhub.com/@fox", "https://track.aftrk5.com/abc",
            "https://landing.brazzersnetwork.com/?ats=1", "https://www.brazzers.ai/fantasy/", "https://foxofficial.com/join?aff_id=77",
            "https://www.pornhub.com/_xa/tabinfo?x=1", "https://www.pornhub.com/authenticate/goToMainhub",
        ).forEach { assertNull(it, LinkRules.target(it)) }
    }

    @Test fun theFilterListsHaveASayToo() {
        val lists = FilterEngine.fromLists("||new-ad-network.example^")
        assertNull(LinkRules.target("https://go.new-ad-network.example/x", lists))
        assertTrue(LinkRules.target("https://go.new-ad-network.example/x") is LinkTarget.Web)
    }

    @Test fun nothingButWebAddresses() {
        listOf("", "javascript:alert(1)", "intent://x#Intent;end", "file:///data/x", "mailto:a@b.c", "/model/fox").forEach { assertNull(it, LinkRules.target(it)) }
    }

    @Test fun linksAreNamedByWhereTheyLead() {
        val links = listOf(
            LinkRef("Official Site", "https://foxofficial.com/ph"), LinkRef("Twitter", "https://www.twitter.com/fox"), LinkRef("", "https://www.tiktok.com/@fox"),
            LinkRef("More of Me", "https://www.fanhub.com/@fox"), LinkRef("Twitter", "https://www.twitter.com/fox"), LinkRef(" ", "https://fox.example/"),
        )
        assertEquals(listOf("Official Site", "X", "TikTok", "fox.example"), LinkRules.offered(links).map { it.first })
    }
}
