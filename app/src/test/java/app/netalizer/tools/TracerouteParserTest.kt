package app.netalizer.tools

import app.netalizer.tools.traceroute.Hop
import app.netalizer.tools.traceroute.HopStatus
import app.netalizer.tools.traceroute.ProbeResult
import app.netalizer.tools.traceroute.TracerouteParser
import app.netalizer.ui.screens.traceroute.TracerouteViewModel.Companion.merge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TracerouteParserTest {

    @Test fun `intermediate hop`() {
        val out = """
            PING 8.8.8.8 (8.8.8.8) 56(84) bytes of data.
            From 192.168.1.1 icmp_seq=1 Time to live exceeded

            --- 8.8.8.8 ping statistics ---
            1 packets transmitted, 0 received, +1 errors, 100% packet loss, time 0ms
        """.trimIndent()
        assertEquals(ProbeResult.Hop("192.168.1.1"), TracerouteParser.parseProbe(out))
    }

    @Test fun `destination reached`() {
        val out = """
            PING 8.8.8.8 (8.8.8.8) 56(84) bytes of data.
            64 bytes from 8.8.8.8: icmp_seq=1 ttl=117 time=14.2 ms
            1 packets transmitted, 1 received, 0% packet loss, time 0ms
        """.trimIndent()
        assertEquals(ProbeResult.Reached("8.8.8.8", 14.2), TracerouteParser.parseProbe(out))
    }

    @Test fun `silent hop`() {
        val out = """
            PING 8.8.8.8 (8.8.8.8) 56(84) bytes of data.

            --- 8.8.8.8 ping statistics ---
            1 packets transmitted, 0 received, 100% packet loss, time 0ms
        """.trimIndent()
        assertEquals(ProbeResult.NoReply, TracerouteParser.parseProbe(out))
    }

    @Test fun `unreachable`() {
        assertEquals(
            ProbeResult.Unreachable("10.0.0.1"),
            TracerouteParser.parseProbe("From 10.0.0.1 icmp_seq=1 Destination Net Unreachable"),
        )
    }

    @Test fun `ipv6 hop limit exceeded`() {
        assertEquals(
            ProbeResult.Hop("2001:db8::1"),
            TracerouteParser.parseProbe("From 2001:db8::1 icmp_seq=1 Time exceeded: Hop limit"),
        )
    }

    @Test fun `usage error detection for ttl flag`() {
        assertTrue(TracerouteParser.isUsageError("ping: invalid option -- 't'\nUsage: ping [-c count]"))
        assertFalse(TracerouteParser.isUsageError("64 bytes from 127.0.0.1: icmp_seq=1 ttl=64 time=0.1 ms"))
    }

    @Test fun `hop merge keeps order and does not regress`() {
        var hops = emptyList<Hop>()
        hops = hops.merge(Hop(2))
        hops = hops.merge(Hop(1, HopStatus.RESPONDED, "10.0.0.1", rttMs = 3.0))
        hops = hops.merge(Hop(1)) // late "pending" must not overwrite
        hops = hops.merge(Hop(1, HopStatus.RESPONDED, "10.0.0.1", hostname = "gw.lan", rttMs = 3.0))
        assertEquals(listOf(1, 2), hops.map { it.number })
        assertEquals(HopStatus.RESPONDED, hops[0].status)
        assertEquals("gw.lan", hops[0].hostname)
    }
}
