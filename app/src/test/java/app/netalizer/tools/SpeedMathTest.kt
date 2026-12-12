package app.netalizer.tools

import app.netalizer.tools.speedtest.SpeedMath
import app.netalizer.tools.speedtest.SpeedMath.Sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeedMathTest {
    private val s = 1_000_000_000L

    @Test fun `mbps conversion`() {
        assertEquals(8.0, SpeedMath.mbps(1_000_000, s), 1e-9) // 1 MB in 1 s = 8 Mbps
        assertEquals(0.0, SpeedMath.mbps(100, 0), 0.0)
    }

    @Test fun `steady speed skips ramp-up`() {
        // Slow first 2 s (1 MB/s), then 10 MB/s for 8 s.
        val samples = (0..10).map { t -> Sample(t * s, if (t <= 2) t * 1_000_000L else 2_000_000L + (t - 2) * 10_000_000L) }
        assertEquals(80.0, SpeedMath.steadyMbps(samples, 2 * s)!!, 1e-6)
        assertNull(SpeedMath.steadyMbps(samples.take(1), 2 * s))
    }

    @Test fun `window speed uses trailing second`() {
        val samples = listOf(Sample(0, 0), Sample(s, 1_000_000), Sample(2 * s, 1_000_000), Sample(3 * s, 6_000_000))
        assertEquals(40.0, SpeedMath.windowMbps(samples, s), 1e-6)
        assertEquals(0.0, SpeedMath.windowMbps(samples.take(1), s), 0.0)
    }

    @Test fun `latency stats`() {
        assertEquals(15.0, SpeedMath.median(listOf(30.0, 10.0, 20.0, 10.0))!!, 1e-9)
        assertEquals(20.0, SpeedMath.median(listOf(30.0, 10.0, 20.0))!!, 1e-9)
        assertEquals(10.0, SpeedMath.jitter(listOf(10.0, 20.0, 10.0))!!, 1e-9)
        assertNull(SpeedMath.median(emptyList())); assertNull(SpeedMath.jitter(listOf(1.0)))
    }

    @Test fun `server timing and colo headers`() {
        assertEquals(12.5, SpeedMath.serverTimingMs("cfRequestDuration;dur=12.5")!!, 1e-9)
        assertEquals(21.0, SpeedMath.serverTimingMs("cfSpeedEdge;dur=4, cfSpeedWorker;dur=21,cfL4;desc=\"?rtt=13789\"")!!, 1e-9)
        assertNull(SpeedMath.serverTimingMs("cfL4;desc=x")); assertNull(SpeedMath.serverTimingMs(null))
        assertEquals("FRA", SpeedMath.colo("FRA", "abc-BEG"))
        assertEquals("BEG", SpeedMath.colo(null, "a644d5cc8e088e88-BEG"))
        assertNull(SpeedMath.colo(null, "a644d5cc8e088e88"))
    }

    @Test fun `gauge is monotonic log scale`() {
        assertEquals(0f, SpeedMath.gaugeFraction(0.0)); assertEquals(1f, SpeedMath.gaugeFraction(5000.0))
        val pts = listOf(1.0, 10.0, 100.0, 500.0, 1000.0).map { SpeedMath.gaugeFraction(it) }
        assertTrue(pts.zipWithNext().all { (a, b) -> b > a })
        assertTrue(SpeedMath.gaugeFraction(100.0) > 0.6f) // 100 Mbps sits past the middle
    }
}
