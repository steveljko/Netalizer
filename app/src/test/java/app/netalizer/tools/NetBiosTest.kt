package app.netalizer.tools

import app.netalizer.tools.lan.NetBios
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class NetBiosTest {

    private fun entry(out: DataOutputStream, name: String, suffix: Int, group: Boolean) {
        out.write(name.padEnd(15).toByteArray(Charsets.US_ASCII))
        out.writeByte(suffix)
        out.writeShort(if (group) 0x8400 else 0x0400)
    }

    private fun response(mac: ByteArray): ByteArray {
        val bytes = ByteArrayOutputStream()
        val out = DataOutputStream(bytes)
        out.writeShort(0x1234); out.writeShort(0x8400); out.writeShort(0); out.writeShort(1); out.writeShort(0); out.writeShort(0)
        // Question name echoed back: 0x20 + 32 encoded bytes + 0
        out.writeByte(0x20); repeat(32) { out.writeByte('A'.code) }; out.writeByte(0)
        out.writeShort(0x21); out.writeShort(1); out.writeInt(0)
        val rdata = ByteArrayOutputStream()
        DataOutputStream(rdata).apply {
            writeByte(3)
            entry(this, "DESKTOP-42", 0x00, false)
            entry(this, "WORKGROUP", 0x00, true)
            entry(this, "DESKTOP-42", 0x20, false)
            write(mac)
            write(ByteArray(40)) // rest of the statistics block
        }
        out.writeShort(rdata.size()); out.write(rdata.toByteArray())
        return bytes.toByteArray()
    }

    @Test fun `parses names and mac`() {
        val info = NetBios.parseNodeStatus(response(byteArrayOf(0x00, 0x1A, 0x11, 0x22, 0x33, 0x44)))!!
        assertEquals("DESKTOP-42", info.name)
        assertEquals("WORKGROUP", info.group)
        assertEquals("00:1a:11:22:33:44", info.mac)
    }

    @Test fun `zero mac is treated as unknown`() {
        assertNull(NetBios.parseNodeStatus(response(ByteArray(6)))!!.mac)
    }

    @Test fun `truncated packet is rejected`() {
        assertNull(NetBios.parseNodeStatus(response(ByteArray(6)).copyOf(40)))
    }

    @Test fun `request is well formed`() {
        val req = NetBios.nodeStatusRequest(0xBEEF)
        assertEquals(50, req.size)
        assertEquals(0xBE.toByte(), req[0]); assertEquals(0xEF.toByte(), req[1])
        assertEquals(0x20.toByte(), req[12])
        // '*' (0x2A) encodes as 'C','K'; padding NULs as 'A','A'.
        assertEquals('C'.code.toByte(), req[13]); assertEquals('K'.code.toByte(), req[14]); assertEquals('A'.code.toByte(), req[15])
        assertEquals(0x21.toByte(), req[47])
    }
}
