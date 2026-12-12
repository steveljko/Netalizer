package app.netalizer.tools

import app.netalizer.data.oui.OuiDatabase
import app.netalizer.tools.wifi.ScanThrottle
import app.netalizer.tools.wifi.Security
import app.netalizer.tools.wifi.WifiSecurityParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WifiSecurityTest {

    @Test fun `open network`() {
        val s = WifiSecurityParser.parse("[ESS]")
        assertEquals(emptyList<Security>(), s.protocols); assertEquals("Open", s.label); assertFalse(s.wps)
    }

    @Test fun `wep`() = assertEquals(listOf(Security.WEP), WifiSecurityParser.parse("[WEP][ESS]").protocols)

    @Test fun `legacy wpa wpa2 mixed with wps`() {
        val s = WifiSecurityParser.parse("[WPA-PSK-CCMP+TKIP][WPA2-PSK-CCMP+TKIP][ESS][WPS]")
        assertEquals(listOf(Security.WPA, Security.WPA2), s.protocols)
        assertTrue(s.wps); assertEquals("WPA/WPA2", s.label)
    }

    @Test fun `modern rsn psk is wpa2`() =
        assertEquals(listOf(Security.WPA2), WifiSecurityParser.parse("[RSN-PSK-CCMP][ESS]").protocols)

    @Test fun `sae is wpa3`() {
        val s = WifiSecurityParser.parse("[RSN-SAE-CCMP][ESS][MFPR][MFPC]")
        assertEquals(listOf(Security.WPA3), s.protocols); assertEquals(Security.WPA3, s.strongest)
    }

    @Test fun `wpa2 wpa3 transition`() =
        assertEquals(listOf(Security.WPA2, Security.WPA3), WifiSecurityParser.parse("[RSN-PSK+SAE-CCMP][ESS][MFPC]").protocols)

    @Test fun `enterprise`() {
        val s = WifiSecurityParser.parse("[WPA2-EAP/SHA1-CCMP][RSN-EAP/SHA1-CCMP][ESS]")
        assertTrue(s.enterprise); assertEquals("WPA2 Enterprise", s.label)
        val b = WifiSecurityParser.parse("[RSN-EAP_SUITE_B_192-GCMP-256][ESS]")
        assertEquals(Security.WPA3, b.strongest); assertTrue(b.enterprise)
    }

    @Test fun `owe`() = assertEquals(listOf(Security.OWE), WifiSecurityParser.parse("[RSN-OWE-CCMP][ESS][MFPR]").protocols)

    @Test fun `null capabilities`() = assertEquals("Open", WifiSecurityParser.parse(null).label)

    @Test fun `throttle allows four scans per two minutes`() {
        val t = ScanThrottle()
        repeat(4) { i -> assertEquals(0L, t.waitMs(1_000L + i)); t.record(1_000L + i) }
        assertEquals(0, t.remaining(2_000))
        assertEquals(119_000L, t.waitMs(2_000))
        assertEquals(0L, t.waitMs(121_000)) // first scan aged out
        assertEquals(1, t.remaining(121_000))
    }

    @Test fun `oui prefix and randomized macs`() {
        assertEquals(0xB827EB, OuiDatabase.prefixOf("b8:27:eb:12:34:56"))
        assertEquals(0xB827EB, OuiDatabase.prefixOf("B827EB123456"))
        assertNull(OuiDatabase.prefixOf("da:a1:19:00:00:01")) // locally administered
        assertTrue(OuiDatabase.isRandomized("da:a1:19:00:00:01"))
        assertFalse(OuiDatabase.isRandomized("b8:27:eb:12:34:56"))
        assertNull(OuiDatabase.prefixOf("zz"))
    }
}
