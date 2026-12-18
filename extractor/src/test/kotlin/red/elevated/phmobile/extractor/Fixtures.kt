package red.elevated.phmobile.extractor

import org.jsoup.Jsoup
import org.jsoup.nodes.Document

object Fixtures {
    fun text(name: String): String =
        requireNotNull(javaClass.getResourceAsStream("/fixtures/$name")) { "missing fixture $name" }
            .bufferedReader().use { it.readText() }

    fun doc(name: String): Document = Jsoup.parse(text(name), "https://www.pornhub.com/")
}
