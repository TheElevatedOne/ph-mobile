package red.elevated.phmobile.extractor.parser

import red.elevated.phmobile.extractor.model.CaptionCue

/**
 * Reads a file of captions. The site calls its files WebVTT but sends them in the SubRip form (numbered captions,
 * a comma before the milliseconds); this reads both.
 */
object CaptionParser {
    private val TIMES = Regex("""((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})\s*-->\s*((?:\d+:)?\d{1,2}:\d{2}[.,]\d{1,3})""")
    private val TAG = Regex("<[^>]*>")
    private val BRACES = Regex("""\{\\[^}]*\}""")

    fun parse(text: String): List<CaptionCue> = text.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split(Regex("\n[ \t]*\n")).mapNotNull { block ->
        val lines = block.lines()
        val at = lines.indexOfFirst { "-->" in it }.takeIf { it >= 0 } ?: return@mapNotNull null
        val times = TIMES.find(lines[at]) ?: return@mapNotNull null
        val start = millis(times.groupValues[1]) ?: return@mapNotNull null
        val end = millis(times.groupValues[2])?.takeIf { it > start } ?: return@mapNotNull null
        val words = lines.drop(at + 1).mapNotNull { line -> plain(line).ifEmpty { null } }.joinToString("\n")
        if (words.isEmpty()) null else CaptionCue(start, end, words)
    }.sortedBy { it.startMs }

    /** "00:01:02,500", "01:02.5": hours are left out in short files. */
    private fun millis(time: String): Long? {
        val whole = time.substringBeforeLast('.').substringBeforeLast(',')
        val fraction = time.substring(whole.length + 1).padEnd(3, '0').toLongOrNull() ?: return null
        val parts = whole.split(':').map { it.toLongOrNull() ?: return null }
        return parts.fold(0L) { sum, part -> sum * 60 + part } * 1000 + fraction
    }

    /** Without the marks for colour, voice and place, which the app doesn't follow. */
    private fun plain(line: String) = line.replace(TAG, "").replace(BRACES, "")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ").replace("&lrm;", "").replace("&rlm;", "").trim()
}

/** The caption to show at [ms], or null between two. */
fun List<CaptionCue>.at(ms: Long): CaptionCue? {
    var low = 0
    var high = size - 1
    while (low <= high) {
        val mid = (low + high) ushr 1
        if (this[mid].startMs <= ms) low = mid + 1 else high = mid - 1
    }
    return getOrNull(high)?.takeIf { ms < it.endMs }
}
