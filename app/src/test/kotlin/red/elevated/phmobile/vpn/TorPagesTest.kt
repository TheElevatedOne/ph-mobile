package red.elevated.phmobile.vpn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TorPagesTest {
    @Test fun hintsToLookUpServersGo() {
        val page = """<head><link rel="dns-prefetch" href="//ei.example.com"><LINK href='//b.example' REL='preconnect dns-prefetch' /><link rel=dns-prefetch href=//c.example>""" +
            """<link rel="stylesheet" href="/dns-prefetch.css"><link rel="preconnect" href="https://d.example"></head>"""
        assertEquals("""<head><link rel="stylesheet" href="/dns-prefetch.css"><link rel="preconnect" href="https://d.example"></head>""", TorPages.withoutHints(page))
    }

    @Test fun anAddressCannotBreakOutOfTheForwardingPage() {
        val page = TorPages.forward("https://example.org/?a=\"</script><script>alert(1)</script>")
        assertEquals(1, Regex("</script>").findAll(page).count())
        assertTrue(page.contains("location.replace(\"https://example.org/?a=\\\""))
    }

    /** A picture or a file goes on to the web view as it is: as a page it would be shown as letters. */
    @Test fun onlyPagesAreSearchedForHints() {
        listOf(null, "html", "HTML", "xhtml+xml").forEach { assertTrue(it, TorPages.isPage(it)) }
        listOf("json", "jpeg", "mp4", "plain").forEach { assertFalse(it, TorPages.isPage(it)) }
    }

    @Test fun countryOfAnAddress() {
        val list = listOf("# made up", "16777216,16777471,AU", "16777472,16778239,CN", "3221225985,3221226000,??", "3221226001,3221226111,NL")
        fun of(address: String) = Countries.of(address, list.asSequence())
        assertEquals("AU", of("1.0.0.255"))
        assertEquals("CN", of("1.0.1.0"))
        assertEquals("NL", of("192.0.2.100"))
        listOf("1.0.9.0", "192.0.2.5", "255.1.1.1", "2a02::1", "", "vpn.example.org").forEach { assertEquals(it, null, of(it)) }
    }

    @Test fun torOnlyLeavesWhereNothingIsWrong() {
        assertFalse(Countries.FOR_TOR.any { Countries.problem(it) != null })
        assertTrue((Countries.CHECKED intersect Countries.FORBIDDEN).isEmpty())
        assertTrue((Countries.CHECKED + Countries.FORBIDDEN + Countries.FOR_TOR).all { it.matches(Regex("[A-Z]{2}")) })
    }
}
