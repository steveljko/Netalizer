package app.netalizer.tools.lan

import java.nio.ByteBuffer

data class NetBiosInfo(
    /** Workstation/server name (suffix 0x00 or 0x20, unique). */
    val name: String?,
    /** Workgroup/domain (suffix 0x00, group). */
    val group: String?,
    /** Adapter MAC from the node status "unit ID"; null when the host reports zeros. */
    val mac: String?,
)

/** NetBIOS Name Service node-status query (RFC 1002 §4.2.17/4.2.18) over UDP 137. */
object NetBios {
    const val PORT = 137

    /** NBSTAT query for the wildcard name "*". */
    fun nodeStatusRequest(transactionId: Int): ByteArray {
        val buf = ByteBuffer.allocate(50)
        buf.putShort(transactionId.toShort())
        buf.putShort(0)          // flags: query
        buf.putShort(1)          // QDCOUNT
        buf.putShort(0); buf.putShort(0); buf.putShort(0)
        buf.put(0x20)            // encoded name length (32)
        val name = ByteArray(16).also { it[0] = '*'.code.toByte() }
        for (b in name) {
            val v = b.toInt() and 0xFF
            buf.put(('A'.code + (v shr 4)).toByte())
            buf.put(('A'.code + (v and 0x0F)).toByte())
        }
        buf.put(0)               // root label
        buf.putShort(0x21)       // QTYPE NBSTAT
        buf.putShort(1)          // QCLASS IN
        return buf.array()
    }

    fun parseNodeStatus(data: ByteArray, length: Int = data.size): NetBiosInfo? {
        try {
            val buf = ByteBuffer.wrap(data, 0, length)
            buf.position(6)
            val answers = buf.short.toInt()
            if (answers < 1) return null
            buf.position(12)
            skipName(buf)
            val type = buf.short.toInt() and 0xFFFF
            if (type != 0x21) return null
            buf.short            // class
            buf.int              // TTL
            buf.short            // RDLENGTH
            val count = buf.get().toInt() and 0xFF
            var name: String? = null
            var group: String? = null
            repeat(count) {
                val raw = ByteArray(15).also { buf.get(it) }
                val suffix = buf.get().toInt() and 0xFF
                val flags = buf.short.toInt() and 0xFFFF
                val text = String(raw, Charsets.US_ASCII).trim { it <= ' ' }
                val isGroup = flags and 0x8000 != 0
                if (suffix == 0x00 && !isGroup && name == null) name = text
                if (suffix == 0x20 && !isGroup && name == null) name = text
                if (suffix == 0x00 && isGroup && group == null) group = text
            }
            val mac = if (buf.remaining() >= 6) {
                val bytes = ByteArray(6).also { buf.get(it) }
                if (bytes.all { it.toInt() == 0 }) null
                else bytes.joinToString(":") { "%02x".format(it.toInt() and 0xFF) }
            } else null
            return NetBiosInfo(name?.takeIf { it.isNotEmpty() }, group?.takeIf { it.isNotEmpty() }, mac)
        } catch (_: RuntimeException) {
            return null // BufferUnderflow etc.: malformed or truncated reply
        }
    }

    private fun skipName(buf: ByteBuffer) {
        while (true) {
            val len = buf.get().toInt() and 0xFF
            when {
                len == 0 -> return
                len and 0xC0 == 0xC0 -> { buf.get(); return } // compression pointer
                else -> buf.position(buf.position() + len)
            }
        }
    }
}
