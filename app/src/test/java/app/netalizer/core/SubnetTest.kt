package app.netalizer.core

import app.netalizer.core.net.Ipv4
import app.netalizer.core.net.Ipv4Subnet
import app.netalizer.core.net.Ipv6
import app.netalizer.core.net.ReverseName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress

class SubnetTest {

    @Test fun `ipv4 parse and format round trip`() {
        for (s in listOf("0.0.0.0", "10.0.0.1", "192.168.1.254", "255.255.255.255")) {
            assertEquals(s, Ipv4.format(Ipv4.parse(s)!!))
        }
    }

    @Test fun `ipv4 rejects malformed`() {
        listOf("", "1.2.3", "1.2.3.4.5", "256.1.1.1", "01.2.3.4", "1.2.3.-4", "a.b.c.d", "1..2.3").forEach {
            assertNull(it, Ipv4.parse(it))
        }
    }

    @Test fun `slash 24`() {
        val s = Ipv4Subnet.parse("192.168.1.77/24")!!
        assertEquals("192.168.1.0/24", s.toString())
        assertEquals(254L, s.hostCount)
        assertEquals("192.168.1.1", Ipv4.format(s.firstHost))
        assertEquals("192.168.1.254", Ipv4.format(s.lastHost))
        assertEquals("192.168.1.255", Ipv4.format(s.broadcast))
        assertEquals(254, s.hosts().count())
        assertTrue(Ipv4.parse("192.168.1.200")!! in s)
        assertFalse(Ipv4.parse("192.168.2.1")!! in s)
    }

    @Test fun `odd prefixes`() {
        val s22 = Ipv4Subnet.parse("10.1.5.9/22")!!
        assertEquals("10.1.4.0/22", s22.toString()); assertEquals(1022L, s22.hostCount)
        assertEquals("10.1.7.255", Ipv4.format(s22.broadcast))
        val s31 = Ipv4Subnet.parse("10.0.0.0/31")!!
        assertEquals(2L, s31.hostCount); assertEquals(listOf("10.0.0.0", "10.0.0.1"), s31.hosts().map(Ipv4::format).toList())
        val s32 = Ipv4Subnet.parse("10.0.0.5/32")!!
        assertEquals(1L, s32.hostCount); assertEquals(listOf("10.0.0.5"), s32.hosts().map(Ipv4::format).toList())
        val s0 = Ipv4Subnet.parse("1.2.3.4/0")!!
        assertEquals(0, s0.network); assertEquals(1L shl 32, s0.size)
    }

    @Test fun `high addresses do not overflow`() {
        val s = Ipv4Subnet.parse("255.255.255.252/30")!!
        assertEquals(listOf("255.255.255.253", "255.255.255.254"), s.hosts().map(Ipv4::format).toList())
    }

    @Test fun `prefix from netmask`() {
        assertEquals(24, Ipv4Subnet.prefixFromMask(Ipv4.parse("255.255.255.0")!!))
        assertEquals(20, Ipv4Subnet.prefixFromMask(Ipv4.parse("255.255.240.0")!!))
        assertNull(Ipv4Subnet.prefixFromMask(Ipv4.parse("255.0.255.0")!!))
    }

    @Test fun `private ranges`() {
        listOf("10.1.2.3", "172.16.0.1", "172.31.255.254", "192.168.0.1", "100.64.0.1", "169.254.1.1").forEach {
            assertTrue(it, Ipv4.isPrivate(Ipv4.parse(it)!!))
        }
        listOf("8.8.8.8", "172.32.0.1", "1.1.1.1").forEach { assertFalse(it, Ipv4.isPrivate(Ipv4.parse(it)!!)) }
    }

    @Test fun `ipv6 validation`() {
        listOf("::", "::1", "2001:db8::1", "fe80::1%wlan0", "2001:0db8:0000:0000:0000:ff00:0042:8329",
            "::ffff:192.168.1.1", "64:ff9b::1.2.3.4", "2606:4700:4700::1111").forEach { assertTrue(it, Ipv6.isValid(it)) }
        listOf("", ":", "1:2:3:4:5:6:7:8:9", "2001:db8:::1", "1::2::3", "gggg::1", "12345::1", "1:2:3:4:5:6:7", "fe80::1%",
            "::ffff:999.1.1.1").forEach { assertFalse(it, Ipv6.isValid(it)) }
    }

    @Test fun `reverse names`() {
        assertEquals("4.3.2.1.in-addr.arpa.", ReverseName.of(InetAddress.getByName("1.2.3.4")))
        assertEquals(
            "1.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.0.8.b.d.0.1.0.0.2.ip6.arpa.",
            ReverseName.of(InetAddress.getByName("2001:db8::1")),
        )
    }
}
