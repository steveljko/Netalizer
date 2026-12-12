package app.netalizer.core.net

/** IPv4 helpers on packed 32-bit ints (network byte order, i.e. 192.168.1.1 = 0xC0A80101). */
object Ipv4 {

    /** Strict dotted-quad parse. Rejects leading zeros ("010") because some stacks read them as octal. */
    fun parse(text: String): Int? {
        val parts = text.split('.')
        if (parts.size != 4) return null
        var result = 0
        for (part in parts) {
            if (part.isEmpty() || part.length > 3 || !part.all { it in '0'..'9' }) return null
            if (part.length > 1 && part[0] == '0') return null
            val octet = part.toInt()
            if (octet > 255) return null
            result = (result shl 8) or octet
        }
        return result
    }

    fun isValid(text: String): Boolean = parse(text) != null

    fun format(address: Int): String =
        "${address ushr 24 and 0xFF}.${address ushr 16 and 0xFF}.${address ushr 8 and 0xFF}.${address and 0xFF}"

    fun fromBytes(bytes: ByteArray): Int {
        require(bytes.size == 4)
        return (bytes[0].toInt() and 0xFF shl 24) or (bytes[1].toInt() and 0xFF shl 16) or
            (bytes[2].toInt() and 0xFF shl 8) or (bytes[3].toInt() and 0xFF)
    }

    fun toBytes(address: Int): ByteArray = byteArrayOf(
        (address ushr 24).toByte(), (address ushr 16).toByte(), (address ushr 8).toByte(), address.toByte(),
    )

    /** RFC 1918 private ranges plus CGNAT 100.64/10 and link-local 169.254/16. */
    fun isPrivate(address: Int): Boolean =
        Ipv4Subnet(0x0A000000, 8).contains(address) ||
            Ipv4Subnet(0xAC100000.toInt(), 12).contains(address) ||
            Ipv4Subnet(0xC0A80000.toInt(), 16).contains(address) ||
            Ipv4Subnet(0x64400000, 10).contains(address) ||
            Ipv4Subnet(0xA9FE0000.toInt(), 16).contains(address)
}

/** An IPv4 network: [network] is always masked to [prefix]. */
data class Ipv4Subnet(val network: Int, val prefix: Int) {

    init {
        require(prefix in 0..32) { "prefix out of range: $prefix" }
        require(network and mask(prefix) == network) { "network has host bits set" }
    }

    val mask: Int get() = mask(prefix)
    val broadcast: Int get() = network or mask.inv()

    /** Total addresses in the block (2^(32-prefix)). */
    val size: Long get() = 1L shl (32 - prefix)

    /** Usable host addresses: /31 and /32 are special-cased per RFC 3021. */
    val hostCount: Long get() = when (prefix) {
        32 -> 1
        31 -> 2
        else -> size - 2
    }

    val firstHost: Int get() = if (prefix >= 31) network else network + 1
    val lastHost: Int get() = if (prefix >= 31) broadcast else broadcast - 1

    operator fun contains(address: Int): Boolean = address and mask == network

    /** All usable host addresses, in order. */
    fun hosts(): Sequence<Int> {
        val first = firstHost.toLong() and 0xFFFFFFFFL
        val last = lastHost.toLong() and 0xFFFFFFFFL
        return generateSequence(first) { if (it < last) it + 1 else null }.map { it.toInt() }
    }

    override fun toString(): String = "${Ipv4.format(network)}/$prefix"

    companion object {
        fun mask(prefix: Int): Int = if (prefix == 0) 0 else -1 shl (32 - prefix)

        /** The subnet that [address] belongs to with the given [prefix]. */
        fun containing(address: Int, prefix: Int): Ipv4Subnet = Ipv4Subnet(address and mask(prefix), prefix)

        /** Parses "a.b.c.d/n". Host bits are allowed and masked off. */
        fun parse(cidr: String): Ipv4Subnet? {
            val slash = cidr.indexOf('/')
            if (slash < 0) return null
            val address = Ipv4.parse(cidr.substring(0, slash)) ?: return null
            val prefix = cidr.substring(slash + 1).toIntOrNull()?.takeIf { it in 0..32 } ?: return null
            return containing(address, prefix)
        }

        /** Prefix length for a dotted netmask such as 255.255.255.0, or null if not contiguous. */
        fun prefixFromMask(mask: Int): Int? {
            val prefix = Integer.bitCount(mask)
            return if (mask(prefix) == mask) prefix else null
        }
    }
}

object Ipv6 {
    /** Validates an IPv6 literal, including "::" compression, embedded IPv4 and a %zone suffix. */
    fun isValid(text: String): Boolean {
        var s = text
        val zone = s.indexOf('%')
        if (zone >= 0) {
            if (zone == s.length - 1) return false
            s = s.substring(0, zone)
        }
        if (s.isEmpty() || s.count { it == ':' } < 2) return false

        // Embedded dotted IPv4 tail counts as two groups.
        var extraGroups = 0
        val lastColon = s.lastIndexOf(':')
        val tail = s.substring(lastColon + 1)
        if (tail.contains('.')) {
            if (!Ipv4.isValid(tail)) return false
            s = s.substring(0, lastColon + 1) + "0:0"
            extraGroups = 0
        }

        val doubleColons = s.windowed(2).count { it == "::" }
        if (doubleColons > 1 || s.contains(":::")) return false
        val compressed = doubleColons == 1

        val stripped = when {
            s == "::" -> ""
            s.startsWith("::") -> s.substring(2)
            s.endsWith("::") -> s.substring(0, s.length - 2)
            else -> s
        }
        if (!compressed && (s.startsWith(":") || s.endsWith(":"))) return false
        val groups = if (stripped.isEmpty()) emptyList() else stripped.split("::").flatMap { it.split(':') }
        if (groups.any { g -> g.isEmpty() || g.length > 4 || !g.all { it.isHexDigit() } }) return false
        val total = groups.size + extraGroups
        return if (compressed) total < 8 else total == 8
    }

    private fun Char.isHexDigit() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'
}

/** Builds the PTR query name for an IPv4 or IPv6 address literal (e.g. 4.3.2.1.in-addr.arpa.). */
object ReverseName {
    fun of(address: java.net.InetAddress): String {
        val bytes = address.address
        return if (bytes.size == 4) {
            bytes.reversed().joinToString(".") { (it.toInt() and 0xFF).toString() } + ".in-addr.arpa."
        } else {
            bytes.reversed().joinToString(".") { b ->
                val v = b.toInt() and 0xFF
                "${"%x".format(v and 0xF)}.${"%x".format(v shr 4)}"
            } + ".ip6.arpa."
        }
    }
}
