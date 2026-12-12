package app.netalizer.tools

import app.netalizer.tools.ping.PingLine
import app.netalizer.tools.ping.PingParser
import app.netalizer.tools.ping.PingStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PingParserTest {

    @Test fun `header with resolved address`() {
        val l = PingParser.parse("PING one.one.one.one (1.1.1.1) 56(84) bytes of data.")
        assertEquals(PingLine.Header("one.one.one.one", "1.1.1.1"), l)
    }

    @Test fun `iputils reply`() {
        val l = PingParser.parse("64 bytes from 1.1.1.1: icmp_seq=3 ttl=57 time=12.3 ms") as PingLine.Reply
        assertEquals(3, l.seq); assertEquals(57, l.ttl); assertEquals(12.3, l.timeMs!!, 1e-9)
        assertEquals("1.1.1.1", l.from); assertEquals(64, l.bytes)
    }

    @Test fun `reply with hostname and parens`() {
        val l = PingParser.parse("64 bytes from fra16s52-in-f14.1e100.net (142.250.185.78): icmp_seq=1 ttl=117 time=9.87 ms") as PingLine.Reply
        assertEquals("142.250.185.78", l.from)
    }

    @Test fun `sub-millisecond and seconds units`() {
        assertEquals(0.045, (PingParser.parse("64 bytes from 127.0.0.1: icmp_seq=1 ttl=64 time=0.045 ms") as PingLine.Reply).timeMs!!, 1e-9)
        assertEquals(1200.0, (PingParser.parse("64 bytes from 10.0.0.1: icmp_seq=2 ttl=64 time=1.2 s") as PingLine.Reply).timeMs!!, 1e-9)
    }

    @Test fun `ipv6 reply uses hlim on some builds`() {
        val l = PingParser.parse("64 bytes from 2606:4700:4700::1111: icmp_seq=1 ttl=58 time=11.0 ms") as PingLine.Reply
        assertEquals("2606:4700:4700::1111", l.from); assertEquals(58, l.ttl)
        val bsd = PingParser.parse("16 bytes from 2001:db8::1, icmp_seq=0 hlim=57 time=10.1 ms")
        // BSD's comma separated form is not iputils; it must at least not crash.
        assertTrue(bsd == null || bsd is PingLine.Reply || bsd is PingLine.Unreachable)
    }

    @Test fun `ttl exceeded iputils`() {
        assertEquals(PingLine.TtlExceeded(1, "192.168.1.1"), PingParser.parse("From 192.168.1.1 icmp_seq=1 Time to live exceeded"))
    }

    @Test fun `ttl exceeded with hostname`() {
        assertEquals(PingLine.TtlExceeded(1, "10.10.0.1"), PingParser.parse("From router.lan (10.10.0.1) icmp_seq=1 Time to live exceeded"))
    }

    @Test fun `ttl exceeded BSD style`() {
        assertEquals(PingLine.TtlExceeded(null, "10.0.0.1"), PingParser.parse("92 bytes from 10.0.0.1: Time to live exceeded"))
    }

    @Test fun `destination unreachable`() {
        val l = PingParser.parse("From 192.168.1.20 icmp_seq=4 Destination Host Unreachable") as PingLine.Unreachable
        assertEquals(4, l.seq); assertEquals("192.168.1.20", l.from); assertEquals("Destination Host Unreachable", l.reason)
    }

    @Test fun `timeouts`() {
        assertEquals(PingLine.Timeout(5), PingParser.parse("no answer yet for icmp_seq=5"))
        assertEquals(PingLine.Timeout(7), PingParser.parse("Request timeout for icmp_seq 7"))
    }

    @Test fun `summary lines`() {
        assertEquals(PingLine.Summary(4, 3, 25.0), PingParser.parse("4 packets transmitted, 3 received, 25% packet loss, time 3004ms"))
        assertEquals(PingLine.Summary(5, 5, 0.0), PingParser.parse("5 packets transmitted, 5 packets received, 0.0% packet loss"))
        assertEquals(
            PingLine.Summary(3, 0, 100.0),
            PingParser.parse("3 packets transmitted, 0 received, +3 errors, 100% packet loss, time 2003ms"),
        )
        assertEquals(PingLine.RttSummary(11.1, 12.0, 13.2, 0.8), PingParser.parse("rtt min/avg/max/mdev = 11.1/12.0/13.2/0.8 ms"))
        assertEquals(PingLine.RttSummary(1.0, 2.0, 3.0, 0.5), PingParser.parse("round-trip min/avg/max/stddev = 1.0/2.0/3.0/0.5 ms"))
    }

    @Test fun `errors are classified`() {
        assertEquals(PingLine.ErrorKind.UNKNOWN_HOST, (PingParser.parse("ping: unknown host nope.invalid") as PingLine.Error).kind)
        assertEquals(PingLine.ErrorKind.UNKNOWN_HOST, (PingParser.parse("ping: nope.invalid: Name or service not known") as PingLine.Error).kind)
        assertEquals(PingLine.ErrorKind.NETWORK_UNREACHABLE, (PingParser.parse("connect: Network is unreachable") as PingLine.Error).kind)
        assertEquals(PingLine.ErrorKind.PERMISSION, (PingParser.parse("ping: socket: Permission denied") as PingLine.Error).kind)
        assertEquals(PingLine.ErrorKind.USAGE, (PingParser.parse("ping: invalid option -- 'm'") as PingLine.Error).kind)
        assertEquals(PingLine.ErrorKind.USAGE, (PingParser.parse("Usage: ping [-aAbBdDfhLnOqrRUvV64] [-c count]") as PingLine.Error).kind)
    }

    @Test fun `noise is ignored`() {
        assertNull(PingParser.parse(""))
        assertNull(PingParser.parse("--- 1.1.1.1 ping statistics ---"))
    }

    @Test fun `stats with loss and jitter`() {
        val s = PingStats.of(sent = 5, rtts = listOf(10.0, 12.0, 11.0, 15.0))
        assertEquals(4, s.received); assertEquals(1, s.lost); assertEquals(20.0, s.lossPercent, 1e-9)
        assertEquals(10.0, s.minMs!!, 1e-9); assertEquals(15.0, s.maxMs!!, 1e-9); assertEquals(12.0, s.avgMs!!, 1e-9)
        // |12-10| + |11-12| + |15-11| = 7 over 3 deltas
        assertEquals(7.0 / 3, s.jitterMs!!, 1e-9)
    }

    @Test fun `stats with no replies`() {
        val s = PingStats.of(3, emptyList())
        assertEquals(100.0, s.lossPercent, 1e-9); assertNull(s.avgMs); assertNull(s.jitterMs)
    }
}
