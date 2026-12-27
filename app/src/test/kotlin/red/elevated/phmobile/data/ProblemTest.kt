package red.elevated.phmobile.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import red.elevated.phmobile.extractor.ExtractorException
import java.io.File
import java.io.IOException
import java.net.UnknownHostException

class ProblemTest {
    private fun problem(e: Throwable) = readErrorCode(errorCode(e))

    @Test fun errorsBecomeCodesThatCanBeReadBack() {
        assertEquals(Problem.NOT_SIGNED_IN to "", problem(ExtractorException.NotLoggedIn()))
        assertEquals(Problem.HTTP to "503", problem(ExtractorException.Http(503, "https://example.org")))
        assertEquals(Problem.DOWNLOAD_LINK_EXPIRED to "403", problem(ProblemException(Problem.DOWNLOAD_LINK_EXPIRED, "403")))
        assertEquals(Problem.NETWORK_OFFLINE to "", problem(IOException("x", UnknownHostException("host"))))
        assertEquals(Problem.TITLE_SHORT to "", problem(IllegalArgumentException("Title must be at least 3 characters")))
    }

    @Test fun wordsOfTheSiteStay() {
        val said = "You can only add 10 videos a day"
        assertEquals(said, errorCode(ExtractorException.ActionFailed(said)))
        assertNull(readErrorCode(said))
        // What older versions stored with a failed download or change.
        assertNull(readErrorCode("The download folder is no longer accessible"))
        assertNull(readErrorCode("@someone else"))
    }

    /** `:extractor` has no resources: every reason it gives itself needs an entry in [Problem.EXTRACTOR]. */
    @Test fun theExtractorsOwnWordsAreKnown() {
        val sources = File("../extractor/src/main/kotlin").walk().filter { it.extension == "kt" }.toList()
        assertTrue("run from the app's folder", sources.isNotEmpty())
        val code = sources.joinToString("\n") { it.readText() }
        fun words(pattern: String) = Regex(pattern).findAll(code).map { it.groupValues[1] }
        val said = words("""(?:ActionFailed|GeoBlocked)\(.*"([^"$]+)"\)""") +
            words("""ResponseParser\.check\([^"\n]*"([^"$]+)"\)""").map { "$it failed" } +
            words("""require\(.*\) \{ "([^"$]+)" \}""").filterNot { it.startsWith("bad ") }
        assertEquals(emptySet<String>(), said.toSet() - Problem.EXTRACTOR.keys)
    }
}
