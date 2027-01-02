package red.elevated.phmobile.extractor

import red.elevated.phmobile.extractor.model.CaptionCue
import red.elevated.phmobile.extractor.parser.CaptionParser
import red.elevated.phmobile.extractor.parser.at
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionParserTest {
    /** The form the site sends: numbered, a comma before the milliseconds, Windows line ends and a byte order mark. */
    @Test
    fun theSitesForm() {
        val cues = CaptionParser.parse("\uFEFF1\r\n00:00:17,475 --> 00:00:18,977\r\nGood morning.\r\n\r\n2\r\n00:00:19,100 --> 00:00:22,000\r\nThe harbour is quiet\r\nat this hour.\r\n\r\n")
        assertEquals(listOf(CaptionCue(17_475, 18_977, "Good morning."), CaptionCue(19_100, 22_000, "The harbour is quiet\nat this hour.")), cues)
    }

    @Test
    fun webVtt() {
        val cues = CaptionParser.parse(
            "WEBVTT\n\nNOTE made for the test\n\nfirst\n01:02.5 --> 01:04.000 align:start position:10%\n<v Ann>Tea &amp; cake</v>\n\n" +
                "1:00:00.000 --> 1:00:01.250\n<i>Later</i>\n\n00:10.000 --> 00:09.000\nbackwards\n\n00:20.000 --> 00:21.000\n\n",
        )
        assertEquals(listOf(CaptionCue(62_500, 64_000, "Tea & cake"), CaptionCue(3_600_000, 3_601_250, "Later")), cues)
    }

    @Test
    fun nothingToRead() {
        assertTrue(CaptionParser.parse("").isEmpty())
        assertTrue(CaptionParser.parse("<html><body>Not found</body></html>").isEmpty())
    }

    @Test
    fun theCaptionOfAMoment() {
        val cues = listOf(CaptionCue(1000, 2000, "a"), CaptionCue(2000, 3000, "b"), CaptionCue(5000, 6000, "c"))
        assertNull(cues.at(999))
        assertEquals("a", cues.at(1000)?.text)
        assertEquals("b", cues.at(2000)?.text)
        assertNull(cues.at(3000))
        assertEquals("c", cues.at(5999)?.text)
        assertNull(cues.at(6000))
        assertNull(emptyList<CaptionCue>().at(0))
    }
}
