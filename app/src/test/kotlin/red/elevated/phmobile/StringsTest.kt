package red.elevated.phmobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import red.elevated.phmobile.data.AppLanguage
import red.elevated.phmobile.data.Problem
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

/** Every translation is complete and fits the English texts, and no text for people is left in the code. */
class StringsTest {
    private val res = File("src/main/res")
    private val code = File("src/main/kotlin/red/elevated/phmobile")

    /** A text, or the forms of a plural by quantity. */
    private class Entry(val plural: Boolean, val fixed: Boolean, val texts: Map<String, String>)

    /** Plural forms by language (CLDR). */
    private val quantities = mapOf(
        "en" to "one other", "de" to "one other", "nl" to "one other", "fil" to "one other",
        "fr" to "one many other", "it" to "one many other", "pt" to "one many other", "es" to "one many other",
        "ru" to "one few many other", "pl" to "one few many other", "cs" to "one few many other", "sk" to "one few many other",
        "ro" to "one few other", "ar" to "zero one two few many other", "ja" to "other", "zh-CN" to "other",
    ).mapValues { it.value.split(' ').toSet() }

    private fun read(file: File): Map<String, Entry> {
        val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).documentElement
        val elements = List(root.childNodes.length) { root.childNodes.item(it) }.filterIsInstance<Element>()
        val entries = elements.map { e ->
            val items = e.getElementsByTagName("item")
            val texts = when (e.tagName) {
                "string" -> mapOf("" to e.textContent)
                "plurals" -> List(items.length) { items.item(it) as Element }.associate { it.getAttribute("quantity") to it.textContent }
                else -> error("${file.path}: <${e.tagName}> is not checked by this test")
            }
            e.getAttribute("name") to Entry(e.tagName == "plurals", e.getAttribute("translatable") == "false", texts)
        }
        assertEquals("${file.path}: names used twice", entries.size, entries.toMap().size)
        return entries.toMap()
    }

    /** strings*.xml of one folder, by file name. */
    private fun folder(dir: File): Map<String, Map<String, Entry>> =
        dir.listFiles { f -> f.name.startsWith("strings") && f.extension == "xml" }.orEmpty().sorted().associate { it.name to read(it) }

    private fun placeholders(text: String) = Regex("""%\d+\$[sd]""").findAll(text).map { it.value }.toSortedSet()

    /** Checks that need no other file. */
    private fun problems(where: String, language: String, entry: Entry) = buildList {
        entry.texts.forEach { (quantity, text) ->
            if (text.isBlank()) add("$where $quantity: empty")
            // A single % breaks a text that is filled in; %% is one.
            if ('%' in text.replace(Regex("""%\d+\$[sd]|%%"""), "")) add("$where $quantity: a % that is neither %% nor a placeholder like %1\$s")
            if (Regex("""(?<!\\)'""").containsMatchIn(text) && !text.startsWith('"')) add("$where $quantity: ' needs a \\ before it")
        }
        if (entry.plural && entry.texts.keys != quantities[language]) add("$where: has ${entry.texts.keys}, $language needs ${quantities[language]}")
    }

    @Test fun translationsFitTheEnglishTexts() {
        val english = folder(File(res, "values"))
        assertTrue("run from the app's folder", english.isNotEmpty())
        val found = english.values.flatMap { entries -> entries.flatMap { (name, entry) -> problems("values/$name", "en", entry) } }.toMutableList()
        val languages = AppLanguage.entries.filter { it.tag.isNotEmpty() }.associate { "values-" + it.tag.replace("-", "-r") to it.tag }

        res.listFiles { f -> f.name.startsWith("values-") }.orEmpty().sorted().forEach { dir ->
            val translated = folder(dir).ifEmpty { return@forEach }
            val language = languages[dir.name]
            if (language == null) { found += "${dir.name}: no language of AppLanguage"; return@forEach }
            (translated.keys - english.keys).forEach { found += "${dir.name}/$it: there is no such file in values/" }
            english.forEach { (file, entries) ->
                val own = translated[file].orEmpty()
                (own.keys - entries.keys).forEach { found += "${dir.name}/$file: unknown $it" }
                entries.forEach { (name, original) ->
                    val where = "${dir.name}/$name"
                    val entry = own[name]
                    if (original.fixed) { if (entry != null) found += "$where: not to be translated"; return@forEach }
                    if (entry == null) { found += "$where: missing in $file"; return@forEach }
                    if (entry.plural != original.plural) { found += "$where: <string> and <plurals> mixed up"; return@forEach }
                    found += problems(where, language, entry)
                    entry.texts.forEach { (quantity, text) ->
                        val expected = placeholders(original.texts[quantity] ?: original.texts.getValue("other"))
                        val missing = expected - placeholders(text)
                        // Arabic has words for none, one and two things, without the number.
                        val inWords = language == "ar" && quantity in setOf("zero", "one", "two") && missing == setOf(expected.first())
                        if (placeholders(text) != expected && !inWords) found += "$where $quantity: has ${placeholders(text)} instead of $expected"
                    }
                }
            }
            val tag = translated.values.firstNotNullOfOrNull { it["language_shown"] }?.texts?.get("")
            if (tag != language) found += "${dir.name}/language_shown: \"$tag\" instead of \"$language\""
        }
        assertTrue(found.joinToString("\n", "\n"), found.isEmpty())
    }

    @Test fun noTextIsLeftInTheCode() {
        // Not for people: names of HTTP headers and components, stored values, the extractor's own words, the intro's
        // artwork, what a download writes into the file. "…" stands for what a template puts there.
        val allowed = setOf("Referer", "Origin", "Accept", "Range", "Cookie", "Location", "Launcher", "you paused it", "the site asked to wait … min", "You", "Porn", "… (viewkey …)",
            // Names of other sites and what the sign-in page is searched for.
            "Google", "Discord", "Instagram", "Reddit", "Facebook", "Snapchat", "Threads", "Bluesky", "Telegram", "Twitch", "Linktree", "Fansly", "Patreon",
            "too many", "try again later", "Blocked", "account-picture … …", "… not replaced")
        val found = code.walk().filter { it.extension == "kt" }.sorted().flatMap { file ->
            val path = file.relativeTo(code).path
            val source = file.readText()
            val lines = source.lines()
            KotlinLiterals(source).found.filter { (line, text) ->
                val here = lines[line - 1]
                looksLikeText(text) && !SCRIPT.containsMatchIn(text) && text !in allowed && text !in Problem.EXTRACTOR &&
                    listOf("AppLog.", "error(\"", "check(", "checkNotNull(", "require(").none { it in here }
            }.map { (line, text) -> "$path:$line: $text" }
        }.filterNot { found -> NOT_CHECKED.any { found.startsWith(it) } && !found.startsWith("cast/CastSheet.kt") }.toList()
        assertTrue(found.joinToString("\n", "Put these into strings.xml:\n"), found.isEmpty())
    }

    /** "Close", "Sign in", "… videos", but not keys, paths and patterns. */
    private fun looksLikeText(literal: String): Boolean {
        val text = literal.replace("…", "x")
        return Regex("""\p{Lu}\p{Ll}+""").matches(literal) ||
            Regex("""\p{L}{2,}[,.;:!?)]* +[("“]?\p{L}""").containsMatchIn(text) ||
            Regex("""^\p{Lu}\p{Ll}+[ .!?]""").containsMatchIn(text) ||
            Regex("""… \p{Ll}{3,}""").containsMatchIn(literal)
    }

    private companion object {
        /** The demo's made-up site, the log, the names of the languages, and streaming, whose words outside its sheet are for the log. */
        val NOT_CHECKED = listOf("demo/", "data/AppLog.kt", "data/AppLanguage.kt", "cast/")

        /** Scripts and styles for the site's pages, and the shaders. */
        val SCRIPT = Regex("""function ?\(|display: none|querySelector|^#\w+, |location\.replace|delete window\.|void main\(\)""")
    }
}

/** The string literals of a Kotlin file with their lines, without comments; "…" stands for a template in one. */
private class KotlinLiterals(private val source: String) {
    val found = mutableListOf<Pair<Int, String>>()

    init { code(0) }

    /** Reads code from [start] to the brace that closes a template, or to the end of the file. */
    private fun code(start: Int): Int {
        var i = start
        var depth = 1
        while (i < source.length) when {
            source.startsWith("//", i) -> i = source.indexOf('\n', i).takeIf { it >= 0 } ?: source.length
            source.startsWith("/*", i) -> i = source.indexOf("*/", i) + 2
            source.startsWith("'\\", i) -> i = source.indexOf('\'', i + 3) + 1
            source[i] == '\'' -> i += 3
            source[i] == '"' -> i = literal(i)
            source[i] == '}' && --depth == 0 -> return i + 1
            else -> { if (source[i] == '{') depth++; i++ }
        }
        return i
    }

    private fun literal(start: Int): Int {
        val quotes = if (source.startsWith("\"\"\"", start)) "\"\"\"" else "\""
        val text = StringBuilder()
        var i = start + quotes.length
        while (!source.startsWith(quotes, i)) when {
            quotes.length == 1 && source[i] == '\\' -> { text.append(source, i, i + 2); i += 2 }
            source.startsWith("\${", i) -> { i = code(i + 2); text.append('…') }
            source[i] == '$' && source[i + 1].isLetter() -> {
                do i++ while (source[i].isLetterOrDigit() || source[i] == '_')
                text.append('…')
            }
            else -> text.append(source[i++])
        }
        found += source.substring(0, start).count { it == '\n' } + 1 to text.toString()
        return i + quotes.length
    }
}
