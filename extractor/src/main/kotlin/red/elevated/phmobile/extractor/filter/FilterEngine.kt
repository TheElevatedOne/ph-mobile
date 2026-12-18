package red.elevated.phmobile.extractor.filter

/**
 * A small matcher for uBlock Origin / Adblock Plus filter lists (uBO's default list set, EasyList,
 * EasyPrivacy, Peter Lowe's hosts). The uBO extension itself can't run inside an Android WebView, so
 * the app downloads the same lists and evaluates them here.
 *
 * Supported: network rules (`||host^`, anchors `|`, wildcards `*`, separator `^`), exceptions (`@@`),
 * options `third-party`/`first-party`, `domain=`/`from=` (incl. `site.*` entities), resource types,
 * `important`; hosts-file lines; cosmetic `##` / `#@#` rules for the page's own domain (plain CSS and
 * `:has()`/`:not()`).
 * Skipped (needs uBO's runtime): scriptlets `+js()`, procedural cosmetics (`:has-text`, `:style`, …),
 * regex rules, `redirect`, `removeparam`, `csp`, `popup`, and generic `##` rules (too many to inject).
 *
 * Lookups use a token index like uBO's, so a URL is only tested against rules that share a token with it.
 */
class FilterEngine private constructor(
    private val blockHosts: Set<String>,
    private val allowHosts: Set<String>,
    private val block: Map<String, List<NetRule>>,
    private val important: Map<String, List<NetRule>>,
    private val allow: Map<String, List<NetRule>>,
    private val cosmetic: List<CosmeticRule>,
    val ruleCount: Int,
) {
    enum class Type { DOCUMENT, SUBDOCUMENT, SCRIPT, STYLESHEET, IMAGE, MEDIA, FONT, XHR, WEBSOCKET, PING, OTHER }

    /** @param pageHost host of the top-level page, for `domain=` and third-party checks. */
    fun shouldBlock(url: String, pageHost: String, type: Type = guessType(url)): Boolean {
        val lower = url.lowercase()
        val host = hostOf(lower) ?: return false
        val page = pageHost.lowercase()
        val thirdParty = baseDomain(host) != baseDomain(page)
        val tokens = tokenize(lower)
        fun find(index: Map<String, List<NetRule>>): NetRule? {
            if (index.isEmpty()) return null
            for (t in tokens) {
                val bucket = index[t] ?: continue
                for (r in bucket) if (r.matches(lower, host, page, thirdParty, type)) return r
            }
            return null
        }
        // $important blocks can't be overridden by exceptions.
        if (find(important) != null) return true
        val blocked = hostMatch(host, blockHosts) || find(block) != null
        if (!blocked) return false
        return !(hostMatch(host, allowHosts) || find(allow) != null)
    }

    /** Largest token buckets, for tuning. */
    internal fun bucketStats(n: Int = 8): List<Pair<String, Int>> = block.entries.sortedByDescending { it.value.size }.take(n).map { it.key to it.value.size }

    /** CSS hiding every element the lists target on [pageHost]. */
    fun cosmeticCss(pageHost: String): String {
        val host = pageHost.lowercase()
        val hidden = LinkedHashSet<String>()
        val excepted = HashSet<String>()
        for (r in cosmetic) {
            if (!r.appliesTo(host)) continue
            if (r.exception) excepted += r.selector else hidden += r.selector
        }
        hidden.removeAll(excepted)
        if (hidden.isEmpty()) return ""
        // One rule per selector: a single invalid selector must not void the others.
        return hidden.joinToString("\n") { "$it { display: none !important; }" }
    }

    class NetRule internal constructor(
        private val pattern: String,
        private val domains: DomainList?,
        private val thirdParty: Boolean?,
        private val types: Set<Type>?,
        private val notTypes: Set<Type>,
        val important: Boolean,
    ) {
        private val regex by lazy { Regex(toRegex(pattern)) }

        internal fun matches(url: String, host: String, pageHost: String, thirdParty: Boolean, type: Type): Boolean {
            if (this.thirdParty != null && this.thirdParty != thirdParty) return false
            if (types != null && type !in types) return false
            if (type in notTypes) return false
            if (domains != null && !domains.matches(pageHost.lowercase())) return false
            return regex.containsMatchIn(url)
        }
    }

    internal class DomainList(private val include: List<String>, private val exclude: List<String>) {
        fun matches(host: String): Boolean {
            if (exclude.any { domainMatches(host, it) }) return false
            return include.isEmpty() || include.any { domainMatches(host, it) }
        }
    }

    internal class CosmeticRule(val selector: String, private val domains: DomainList, val exception: Boolean) {
        fun appliesTo(host: String) = domains.matches(host)
    }

    class Builder {
        private val blockHosts = HashSet<String>()
        private val allowHosts = HashSet<String>()
        private val block = HashMap<String, MutableList<NetRule>>()
        private val important = HashMap<String, MutableList<NetRule>>()
        private val allow = HashMap<String, MutableList<NetRule>>()
        private val cosmetic = ArrayList<CosmeticRule>()
        private var count = 0

        fun addList(text: String): Builder {
            text.lineSequence().forEach { runCatching { addLine(it) } }
            return this
        }

        fun build() = FilterEngine(blockHosts, allowHosts, block, important, allow, cosmetic, count)

        private fun addLine(raw: String) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("[") || line.startsWith("#")) return
            HOSTS_LINE.matchEntire(line)?.let { m ->
                val h = m.groupValues[1].lowercase()
                if (h != "localhost" && h != "0.0.0.0" && '.' in h) { blockHosts += h; count++ }
                return
            }
            COSMETIC.find(line)?.let { m -> addCosmetic(line.substring(0, m.range.first), m.value, line.substring(m.range.last + 1)); return }
            addNetwork(line)
        }

        private fun addCosmetic(domainPart: String, sep: String, selector: String) {
            if (sep != "##" && sep != "#@#") return // #?#, #$#, #%#, #@?# … need uBO's runtime
            if (domainPart.isBlank()) return // generic rules: thousands of selectors, skipped
            if (selector.startsWith("+js(") || PROCEDURAL.any { it in selector } || selector.startsWith("^")) return
            val (inc, exc) = domainPart.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
                .partition { !it.startsWith("~") }
            if (inc.isEmpty()) return
            cosmetic += CosmeticRule(selector.trim(), DomainList(inc, exc.map { it.removePrefix("~") }), exception = sep == "#@#")
            count++
        }

        private fun addNetwork(line0: String) {
            var line = line0
            val exception = line.startsWith("@@")
            if (exception) line = line.substring(2)
            if (line.startsWith("/") && line.length > 2 && line.substringBefore("$").endsWith("/")) return // regex rule
            val dollar = line.lastIndexOf('$')
            val (pattern0, opts) = if (dollar >= 0 && !line.substring(dollar).contains('/')) line.substring(0, dollar) to line.substring(dollar + 1).split(',') else line to emptyList()
            val pattern = pattern0.lowercase()

            var thirdParty: Boolean? = null
            var important = false
            var domains: DomainList? = null
            val types = HashSet<Type>()
            val notTypes = HashSet<Type>()
            for (o0 in opts) {
                val o = o0.trim().lowercase()
                if (o.isEmpty()) continue
                val neg = o.startsWith("~")
                val name = o.removePrefix("~")
                when {
                    name == "third-party" || name == "3p" -> thirdParty = !neg
                    name == "first-party" || name == "1p" -> thirdParty = neg
                    name == "important" -> important = true
                    name == "match-case" -> Unit
                    name.startsWith("domain=") || name.startsWith("from=") -> {
                        val (inc, exc) = name.substringAfter('=').split('|').filter { it.isNotEmpty() }.partition { !it.startsWith("~") }
                        domains = DomainList(inc, exc.map { it.removePrefix("~") })
                    }
                    name in TYPE_NAMES -> (if (neg) notTypes else types) += TYPE_NAMES.getValue(name)
                    else -> return // popup, redirect, removeparam, csp, header, badfilter, … unsupported
                }
            }
            // An empty pattern with no type limit would block everything.
            if (pattern.isEmpty() || pattern == "*" || pattern == "|" || pattern == "||") { if (types.isEmpty()) return }

            // Fast path: plain hostname rules.
            val hostOnly = HOST_RULE_RX.matchEntire(pattern)
            if (hostOnly != null && opts.isEmpty()) {
                (if (exception) allowHosts else blockHosts) += hostOnly.groupValues[1]
                count++
                return
            }
            val rule = NetRule(pattern.ifEmpty { "*" }, domains, thirdParty, types.ifEmpty { null }, notTypes, important)
            val index = when {
                exception -> allow
                important -> this.important
                else -> block
            }
            index.getOrPut(bestToken(pattern)) { ArrayList(2) } += rule
            count++
        }
    }

    companion object {
        private const val WILDCARD = "*"
        private val HOSTS_LINE = Regex("""^(?:0\.0\.0\.0|127\.0\.0\.1|::1?)\s+([A-Za-z0-9.\-_]+)(?:\s+#.*)?$""")
        private val COSMETIC = Regex("""#@?[?$%]?#""")
        private val HOST_RULE_RX = Regex("""^\|\|([a-z0-9][a-z0-9.\-]*[a-z0-9])\^?$""")
        private val TOKEN_RX = Regex("""[a-z0-9%]{2,}""")
        private val PROCEDURAL = listOf(
            ":has-text(", ":style(", ":-abp-", ":matches-", ":upward(", ":xpath(", ":remove(", ":remove-attr(",
            ":remove-class(", ":watch-attr(", ":min-text-length(", ":others(", ":if(", ":if-not(", ":nth-ancestor(", ":contains(",
        )
        private val COMMON_TOKENS = setOf("http", "https", "www", "com", "net", "org", "js", "html")
        private val TYPE_NAMES = mapOf(
            "document" to Type.DOCUMENT, "doc" to Type.DOCUMENT, "subdocument" to Type.SUBDOCUMENT, "frame" to Type.SUBDOCUMENT,
            "script" to Type.SCRIPT, "stylesheet" to Type.STYLESHEET, "css" to Type.STYLESHEET, "image" to Type.IMAGE,
            "media" to Type.MEDIA, "font" to Type.FONT, "xmlhttprequest" to Type.XHR, "xhr" to Type.XHR,
            "websocket" to Type.WEBSOCKET, "ping" to Type.PING, "beacon" to Type.PING, "other" to Type.OTHER, "object" to Type.OTHER,
        )

        fun fromLists(vararg texts: String): FilterEngine = Builder().apply { texts.forEach { addList(it) } }.build()

        /** Guess the resource type from the URL (WebView doesn't tell us). Unknown → XHR-like OTHER. */
        fun guessType(url: String): Type {
            val l = url.lowercase()
            if (l.startsWith("ws:") || l.startsWith("wss:")) return Type.WEBSOCKET
            val path = l.substringBefore('?').substringBefore('#')
            return when (path.substringAfterLast('.', "").substringBefore('/')) {
                "js", "mjs" -> Type.SCRIPT
                "css" -> Type.STYLESHEET
                "png", "jpg", "jpeg", "gif", "webp", "svg", "ico", "avif", "jxl", "bmp" -> Type.IMAGE
                "mp4", "webm", "m3u8", "m4s", "ts", "mp3", "aac" -> Type.MEDIA
                "woff", "woff2", "ttf", "otf", "eot" -> Type.FONT
                "html", "htm", "php" -> Type.SUBDOCUMENT
                else -> Type.OTHER
            }
        }

        internal fun hostOf(url: String): String? {
            val rest = url.substringAfter("://", "").ifEmpty { return null }
            return rest.substringBefore('/').substringBefore('?').substringBefore('#').substringAfter('@').substringBefore(':')
        }

        /** eTLD+1 approximation: last two labels (three for common second-level ccTLDs). */
        internal fun baseDomain(host: String): String {
            val labels = host.split('.')
            if (labels.size <= 2) return host
            val sld = labels[labels.size - 2]
            val n = if (sld in setOf("co", "com", "org", "net", "ac", "gov") && labels.last().length == 2) 3 else 2
            return labels.takeLast(n).joinToString(".")
        }

        private fun hostMatch(host: String, set: Set<String>): Boolean {
            if (set.isEmpty()) return false
            var h = host
            while (true) {
                if (h in set) return true
                val dot = h.indexOf('.')
                if (dot < 0) return false
                h = h.substring(dot + 1)
            }
        }

        /** `site.*` entities match any public suffix. */
        internal fun domainMatches(host: String, rule: String): Boolean {
            if (rule.endsWith(".*")) {
                val base = rule.removeSuffix(".*")
                val labels = host.split('.')
                for (i in labels.indices) {
                    val tail = labels.drop(i)
                    if (tail.size >= 2 && tail.dropLast(if (tail.size >= 3 && tail[tail.size - 2].length <= 3) 2 else 1).joinToString(".") == base) return true
                }
                return false
            }
            return host == rule || host.endsWith(".$rule")
        }

        /** Distinct URL tokens plus the wildcard bucket, each bucket scanned once. */
        private fun tokenize(url: String): Collection<String> {
            val set = LinkedHashSet<String>()
            var start = -1
            for (i in 0..url.length) {
                val c = if (i < url.length) url[i] else ' '
                val tok = (c in 'a'..'z') || (c in '0'..'9') || c == '%'
                if (tok && start < 0) start = i
                if (!tok && start >= 0) {
                    if (i - start >= 2) set += url.substring(start, i)
                    start = -1
                }
            }
            set += WILDCARD
            return set
        }

        /** Longest complete token of the pattern (not touching a `*`), as uBO does. */
        internal fun bestToken(pattern: String): String {
            var best = WILDCARD
            for (m in TOKEN_RX.findAll(pattern)) {
                val before = pattern.getOrNull(m.range.first - 1)
                val after = pattern.getOrNull(m.range.last + 1)
                if (before == '*' || after == '*') continue
                // A token at the very start/end of an unanchored pattern may be a partial word.
                if (m.range.first == 0 && !pattern.startsWith("|")) continue
                if (m.range.last == pattern.lastIndex && !pattern.endsWith("|") && !pattern.endsWith("^")) continue
                if (m.value in COMMON_TOKENS) continue
                if (best == WILDCARD || m.value.length > best.length) best = m.value
            }
            return best
        }

        /** ABP pattern → regex. */
        internal fun toRegex(p: String): String {
            val sb = StringBuilder()
            var i = 0
            var s = p
            if (s.startsWith("||")) { sb.append("""^[a-z][a-z0-9+.\-]*://(?:[^/?#]*\.)?"""); s = s.substring(2) }
            else if (s.startsWith("|")) { sb.append('^'); s = s.substring(1) }
            val endAnchor = s.endsWith("|")
            if (endAnchor) s = s.dropLast(1)
            // Leading/trailing wildcards add nothing to a containment search but cost backtracking.
            if (sb.isEmpty()) s = s.trimStart('*')
            if (!endAnchor) s = s.trimEnd('*')
            while (i < s.length) {
                when (val c = s[i]) {
                    '*' -> sb.append(".*")
                    '^' -> sb.append("""(?:[^a-z0-9_.%\-]|$)""")
                    else -> if (c.isLetterOrDigit()) sb.append(c) else sb.append('\\').append(c)
                }
                i++
            }
            if (endAnchor) sb.append('$')
            return sb.toString()
        }
    }
}
