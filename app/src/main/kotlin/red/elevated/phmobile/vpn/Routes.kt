package red.elevated.phmobile.vpn

/**
 * Which IPv4 addresses go through the tunnel. Android and WireGuard only know "these networks go in", so leaving out the
 * home network means listing everything around it.
 */
internal object Routes {
    /** Never on the internet: home networks, the phone itself, and what is sent to everybody in a network (the search for TVs). */
    private val HOME = listOf("10.0.0.0/8", "127.0.0.0/8", "169.254.0.0/16", "172.16.0.0/12", "192.168.0.0/16", "224.0.0.0/3").map(::range)

    private val INTERNET = minus(listOf(0L..0xFFFFFFFFL), HOME)

    /** All of the public IPv6 internet. Home networks use other numbers. */
    const val INTERNET_V6 = "2000::/3"

    /** Whether a file with [allowed] sends the whole internet through the VPN. A file for reaching an office network doesn't. */
    fun coverInternet(allowed: List<String>): Boolean = minus(INTERNET, allowed.map(::range)).isEmpty()

    /** [allowed] without home networks, but with [inside]: the VPN's own addresses, which often look like those of a home network. */
    fun withoutHome(allowed: List<String>, inside: List<String>): List<String> =
        merge(minus(allowed.map(::range), HOME) + inside.map(::range)).flatMap(::networks)

    private fun range(network: String): LongRange {
        val (address, bits) = network.split('/').let { it[0] to (it.getOrNull(1)?.toInt() ?: 32) }
        val number = address.split('.').fold(0L) { n, part -> n * 256 + part.toLong() }
        val size = 1L shl (32 - bits)
        val first = number / size * size
        return first until first + size
    }

    private fun merge(ranges: List<LongRange>): List<LongRange> = ranges.sortedBy { it.first }.fold(mutableListOf()) { all, r ->
        val last = all.lastOrNull()
        if (last != null && r.first <= last.last + 1) all[all.lastIndex] = last.first..maxOf(last.last, r.last) else all += r
        all
    }

    private fun minus(from: List<LongRange>, what: List<LongRange>): List<LongRange> = what.fold(merge(from)) { left, w ->
        left.flatMap { r ->
            if (w.last < r.first || w.first > r.last) listOf(r)
            else listOf(r.first until w.first, w.last + 1..r.last).filterNot { it.isEmpty() }
        }
    }

    /** A range as networks: the largest one that begins there and fits, then the rest. */
    private fun networks(range: LongRange): List<String> = buildList {
        var at = range.first
        while (at <= range.last) {
            var size = if (at == 0L) 1L shl 32 else at.takeLowestOneBit()
            while (at + size - 1 > range.last) size /= 2
            add("${at shr 24}.${at shr 16 and 255}.${at shr 8 and 255}.${at and 255}/${32 - size.countTrailingZeroBits()}")
            at += size
        }
    }
}
