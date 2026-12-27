package red.elevated.phmobile.extractor.parser

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

internal object Text {
    private val countRx = Regex("""([\d.,]+)\s*([KMB])?""", RegexOption.IGNORE_CASE)

    /** "1.4M" → 1_400_000, "512K" → 512_000, "197,335" → 197335. */
    fun parseCount(text: String?): Long? {
        val m = countRx.find(text?.trim() ?: return null) ?: return null
        val raw = m.groupValues[1]
        val mult = when (m.groupValues[2].uppercase()) {
            "K" -> 1_000.0
            "M" -> 1_000_000.0
            "B" -> 1_000_000_000.0
            else -> 1.0
        }
        val number = if (mult == 1.0) raw.replace(",", "").replace(".", "") else raw.replace(",", "")
        return number.toDoubleOrNull()?.let { (it * mult).toLong() }
    }

    /** "14:19" → 859, "1:02:03" → 3723. */
    fun parseDuration(text: String?): Int? {
        val parts = text?.trim()?.split(":")?.map { it.toIntOrNull() ?: return null } ?: return null
        if (parts.isEmpty() || parts.size > 3) return null
        return parts.fold(0) { acc, p -> acc * 60 + p }
    }

    /** Value of query parameter [name] in a (possibly relative, possibly &amp;-escaped) URL. */
    fun queryParam(url: String?, name: String): String? {
        val q = url?.replace("&amp;", "&")?.substringAfter('?', "") ?: return null
        return q.split('&').firstOrNull { it.substringBefore('=') == name }?.substringAfter('=', "")
    }

    /** Since 2026-12 the site dates many videos to 1970: "56 years ago", "Před 56 lety", "منذ 56 سنة". No video is that old. */
    fun isBogusAge(s: String): Boolean = Regex("""(?<!\d)[5-9]\d(?!\d)""").find(s)?.let { m ->
        val now = java.time.Year.now().value - 1970
        m.value.toInt() in now - 1..now + 1
    } == true && !s.any { it == ':' }

    fun clean(s: String?): String? = s?.replace(Regex("\\s+"), " ")?.trim()?.ifEmpty { null }
}

internal object InlineJson {
    val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * Finds `<marker>` followed by `=` or `:` and returns the balanced JSON object/array that follows,
     * honouring string literals. Null if the marker is absent.
     */
    fun extract(source: String, marker: Regex): JsonElement? = marker.find(source)?.let { extractAt(source, it) }

    /** Like [extract], for one particular match of the marker. */
    fun extractAt(source: String, m: MatchResult): JsonElement? {
        var i = m.range.last + 1
        while (i < source.length && source[i] != '{' && source[i] != '[') {
            if (!source[i].isWhitespace() && source[i] != '=' && source[i] != ':') return null
            i++
        }
        val end = matchingEnd(source, i) ?: return null
        return runCatching { json.parseToJsonElement(source.substring(i, end + 1)) }.getOrNull()
    }

    private fun matchingEnd(s: String, start: Int): Int? {
        var depth = 0
        var inString = false
        var quote = '"'
        var i = start
        while (i < s.length) {
            val c = s[i]
            if (inString) {
                if (c == '\\') i++ else if (c == quote) inString = false
            } else when (c) {
                '"', '\'' -> { inString = true; quote = c }
                '{', '[' -> depth++
                '}', ']' -> { depth--; if (depth == 0) return i }
            }
            i++
        }
        return null
    }
}

internal fun JsonElement?.obj(): JsonObject? = this as? JsonObject
internal fun JsonElement?.str(): String? = (this as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
internal fun JsonElement?.int(): Int? = (this as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
internal fun JsonElement?.double(): Double? = (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
internal fun JsonElement?.long(): Long? = (this as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }

/** Accepts true/false, "true"/"false", 1/0, "1"/"0". */
internal fun JsonElement?.bool(): Boolean? {
    val p = this as? JsonPrimitive ?: return null
    p.booleanOrNull?.let { return it }
    return when (p.contentOrNull?.lowercase()) {
        "1", "true" -> true
        "0", "false", "" -> false
        else -> null
    }
}
