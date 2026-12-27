package red.elevated.phmobile.cast

/**
 * A small XML reader for what TVs answer: elements, text, CDATA and the standard entities. Attributes are skipped, nobody
 * here needs one. It knows no document types and refuses text that has one, so a device can neither make the phone open
 * another address or file nor blow up the memory with entities that contain each other.
 */
internal class Xml private constructor(
    /** Without its prefix: `Body` for `<s:Body>`. */
    val name: String,
    val children: List<Xml>,
    val text: String,
) {
    /** The first direct child called [name]. */
    fun child(name: String): Xml? = children.firstOrNull { it.name == name }

    /** Every element called [name] below this one, at any depth, in the order of the document. */
    fun all(name: String): Sequence<Xml> = sequence {
        for (c in children) {
            if (c.name == name) yield(c)
            yieldAll(c.all(name))
        }
    }

    /** The trimmed text of a direct child; null if it is missing or empty. */
    fun value(name: String): String? = child(name)?.text?.trim()?.takeIf { it.isNotEmpty() }

    private class Open(val name: String) {
        val children = ArrayList<Xml>()
        val text = StringBuilder()
        fun close() = Xml(name, children, text.toString())
    }

    companion object {
        private const val MAX_DEPTH = 40
        private const val MAX_ELEMENTS = 20_000

        /** The root element, or null when [source] is not well-formed enough to be read. */
        fun parse(source: String): Xml? {
            val open = ArrayDeque<Open>()
            var elements = 0
            var i = 0
            while (true) {
                val lt = source.indexOf('<', i)
                if (lt < 0) return null
                if (lt > i) open.lastOrNull()?.text?.append(unescape(source.substring(i, lt)))
                when {
                    source.startsWith("<!--", lt) -> i = source.after("-->", lt + 4) ?: return null
                    source.startsWith("<![CDATA[", lt) -> {
                        val end = source.after("]]>", lt + 9) ?: return null
                        open.lastOrNull()?.text?.append(source, lt + 9, end - 3)
                        i = end
                    }
                    source.startsWith("<?", lt) -> i = source.after("?>", lt + 2) ?: return null
                    source.startsWith("<!", lt) -> return null // a document type
                    source.startsWith("</", lt) -> {
                        val end = source.after(">", lt + 2) ?: return null
                        val done = open.removeLastOrNull() ?: return null
                        if (done.name != localName(source.substring(lt + 2, end - 1))) return null
                        val parent = open.lastOrNull() ?: return done.close()
                        parent.children += done.close()
                        i = end
                    }
                    else -> {
                        val end = source.endOfTag(lt + 1) ?: return null
                        if (++elements > MAX_ELEMENTS || open.size >= MAX_DEPTH) return null
                        val empty = source[end - 1] == '/'
                        val started = Open(localName(source.substring(lt + 1, if (empty) end - 1 else end)))
                        if (started.name.isEmpty()) return null
                        if (!empty) open += started
                        else (open.lastOrNull() ?: return started.close()).children += started.close()
                        i = end + 1
                    }
                }
            }
        }

        /** Text as it may stand between two tags or in an attribute. */
        fun escape(s: String): String = buildString(s.length + 16) {
            for (c in s) when {
                c == '&' -> append("&amp;")
                c == '<' -> append("&lt;")
                c == '>' -> append("&gt;")
                c == '"' -> append("&quot;")
                c == '\'' -> append("&apos;")
                c < ' ' && c != '\t' && c != '\n' && c != '\r' -> Unit // not allowed in XML at all
                else -> append(c)
            }
        }

        private fun String.after(mark: String, from: Int): Int? = indexOf(mark, from).takeIf { it >= 0 }?.plus(mark.length)

        /** The `>` that closes the tag beginning before [from]; one inside an attribute's quotes does not count. */
        private fun String.endOfTag(from: Int): Int? {
            var quote: Char? = null
            for (i in from until length) {
                val c = this[i]
                when {
                    quote != null -> if (c == quote) quote = null
                    c == '"' || c == '\'' -> quote = c
                    c == '>' -> return i
                }
            }
            return null
        }

        private fun localName(tag: String): String = tag.trimStart().takeWhile { !it.isWhitespace() }.substringAfter(':')

        private val ENTITY = Regex("&(#x[0-9a-fA-F]{1,6}|#[0-9]{1,7}|amp|lt|gt|quot|apos);")

        private fun unescape(s: String): String = if ('&' !in s) s else ENTITY.replace(s) { m ->
            when (val e = m.groupValues[1]) {
                "amp" -> "&"
                "lt" -> "<"
                "gt" -> ">"
                "quot" -> "\""
                "apos" -> "'"
                else -> {
                    val code = if (e[1] == 'x') e.substring(2).toInt(16) else e.substring(1).toInt()
                    if (Character.isValidCodePoint(code)) String(Character.toChars(code)) else ""
                }
            }
        }
    }
}
