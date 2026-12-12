package app.netalizer.core

import app.netalizer.core.validation.HostError
import app.netalizer.core.validation.HostType
import app.netalizer.core.validation.HostValidation
import app.netalizer.core.validation.InputValidator
import app.netalizer.core.validation.PortError
import app.netalizer.core.validation.PortsValidation
import app.netalizer.tools.wifi.WifiBand
import app.netalizer.tools.wifi.WifiChannels
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class InputValidatorTest {

    private fun valid(raw: String) = InputValidator.validateHost(raw) as HostValidation.Valid
    private fun error(raw: String) = (InputValidator.validateHost(raw) as HostValidation.Invalid).error

    @Test fun `plain hosts`() {
        assertEquals(HostValidation.Valid("example.com", HostType.HOSTNAME), InputValidator.validateHost(" Example.COM "))
        assertEquals(HostType.IPV4, valid("1.1.1.1").type)
        assertEquals(HostType.IPV6, valid("2606:4700:4700::1111").type)
        assertEquals(HostType.HOSTNAME, valid("router").type)
        assertEquals("_sip._tcp.example.com", valid("_sip._tcp.example.com").host)
    }

    @Test fun `pasted urls are unwrapped`() {
        assertEquals("example.com", valid("https://user@example.com:8443/path?q=1#x").host)
        assertEquals("::1", valid("http://[::1]:8080/").host)
        assertEquals("10.0.0.1", valid("10.0.0.1:22").host)
        assertEquals("example.com", valid("example.com.").host)
    }

    @Test fun `idn becomes punycode`() {
        assertEquals("xn--bcher-kva.example", valid("bücher.example").host)
    }

    @Test fun `errors`() {
        assertEquals(HostError.EMPTY, error("   "))
        assertEquals(HostError.INVALID_IP, error("300.1.1.1"))
        assertEquals(HostError.INVALID_IP, error("1.2.3"))
        assertEquals(HostError.INVALID_IP, error("2001:db8:::1"))
        assertEquals(HostError.INVALID_CHARACTERS, error("exa mple.com"))
        assertEquals(HostError.INVALID_LABEL, error("-bad.example"))
        assertEquals(HostError.INVALID_LABEL, error("a..b"))
        assertEquals(HostError.INVALID_LABEL, error("a".repeat(64) + ".com"))
        assertEquals(HostError.TOO_LONG, error((1..60).joinToString(".") { "abcd" }))
    }

    @Test fun `single ports`() {
        assertEquals(22, InputValidator.validatePort(" 22 "))
        assertNull(InputValidator.validatePort("0"))
        assertNull(InputValidator.validatePort("65536"))
        assertNull(InputValidator.validatePort("ssh"))
    }

    @Test fun `port lists and ranges`() {
        assertEquals(PortsValidation.Valid(listOf(22, 80, 443, 8000, 8001, 8002)), InputValidator.parsePorts("443, 80,22 8000-8002, 80"))
        assertEquals(65535, (InputValidator.parsePorts("1-65535") as PortsValidation.Valid).ports.size)
        assertEquals(PortsValidation.Invalid(PortError.EMPTY), InputValidator.parsePorts(" , "))
        assertEquals(PortsValidation.Invalid(PortError.BAD_RANGE, "100-10"), InputValidator.parsePorts("100-10"))
        assertEquals(PortsValidation.Invalid(PortError.OUT_OF_RANGE, "70000"), InputValidator.parsePorts("22,70000"))
        assertEquals(PortsValidation.Invalid(PortError.NOT_A_NUMBER, "http"), InputValidator.parsePorts("http"))
        assertEquals(PortsValidation.Invalid(PortError.TOO_MANY), InputValidator.parsePorts("1-2000", maxPorts = 1000))
    }

    @Test fun `wifi channel math`() {
        assertEquals(1, WifiChannels.channelOf(2412)); assertEquals(13, WifiChannels.channelOf(2472)); assertEquals(14, WifiChannels.channelOf(2484))
        assertEquals(36, WifiChannels.channelOf(5180)); assertEquals(165, WifiChannels.channelOf(5825)); assertEquals(177, WifiChannels.channelOf(5885))
        assertEquals(1, WifiChannels.channelOf(5955)); assertEquals(233, WifiChannels.channelOf(7115)); assertEquals(2, WifiChannels.channelOf(5935))
        assertEquals(WifiBand.GHZ_2_4, WifiChannels.bandOf(2437)); assertEquals(WifiBand.GHZ_5, WifiChannels.bandOf(5500)); assertEquals(WifiBand.GHZ_6, WifiChannels.bandOf(6115))
        assertEquals(5180, WifiChannels.frequencyOf(36, WifiBand.GHZ_5)); assertEquals(6115, WifiChannels.frequencyOf(33, WifiBand.GHZ_6))
        assertNull(WifiChannels.channelOf(1000))
    }
}
