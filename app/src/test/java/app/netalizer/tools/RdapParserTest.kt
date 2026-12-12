package app.netalizer.tools

import app.netalizer.tools.portscan.PortPresets
import app.netalizer.tools.whois.RdapBootstrap
import app.netalizer.tools.whois.RdapParser
import app.netalizer.tools.whois.WhoisQuery
import app.netalizer.tools.whois.WhoisTextParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RdapParserTest {

    private val domainJson = """
    {
      "objectClassName": "domain", "handle": "2336799_DOMAIN_COM-VRSN", "ldhName": "EXAMPLE.COM",
      "status": ["client delete prohibited", "client transfer prohibited"],
      "events": [
        {"eventAction": "registration", "eventDate": "1995-08-14T04:00:00Z"},
        {"eventAction": "expiration", "eventDate": "2026-08-13T04:00:00Z"},
        {"eventAction": "last changed", "eventDate": "2025-08-14T07:01:39Z"},
        {"eventAction": "last update of RDAP database", "eventDate": "2026-12-03T10:00:00Z"}
      ],
      "entities": [{
        "objectClassName": "entity", "handle": "376", "roles": ["registrar"],
        "vcardArray": ["vcard", [["version", {}, "text", "4.0"], ["fn", {}, "text", "RESERVED-Internet Assigned Numbers Authority"]]],
        "entities": [{
          "objectClassName": "entity", "roles": ["abuse"],
          "vcardArray": ["vcard", [["version", {}, "text", "4.0"], ["fn", {}, "text", ""], ["email", {}, "text", "abuse@iana.org"]]]
        }]
      }],
      "nameservers": [{"objectClassName": "nameserver", "ldhName": "A.IANA-SERVERS.NET"}, {"objectClassName": "nameserver", "ldhName": "B.IANA-SERVERS.NET"}],
      "links": [{"rel": "related", "type": "application/rdap+json", "href": "https://rdap.example-registrar.test/domain/example.com"}]
    }
    """.trimIndent()

    @Test fun `domain summary`() {
        val s = RdapParser.parse(domainJson)
        assertEquals("example.com", s.name)
        assertEquals("RESERVED-Internet Assigned Numbers Authority", s.registrar)
        assertEquals("1995-08-14", s.created)
        assertEquals("2026-08-13", s.expires)
        assertEquals("2025-08-14", s.updated)
        assertEquals(listOf("client delete prohibited", "client transfer prohibited"), s.status)
        assertEquals(listOf("a.iana-servers.net", "b.iana-servers.net"), s.nameservers)
        assertEquals("abuse@iana.org", s.abuseEmail)
        assertEquals(listOf("https://rdap.example-registrar.test/domain/example.com"), RdapParser.relatedLinks(domainJson))
    }

    @Test fun `ip network summary`() {
        val json = """
        {"objectClassName":"ip network","handle":"NET-8-8-8-0-2","startAddress":"8.8.8.0","endAddress":"8.8.8.255",
         "ipVersion":"v4","name":"GOGL","type":"DIRECT ALLOCATION","country":"US",
         "cidr0_cidrs":[{"v4prefix":"8.8.8.0","length":24}],
         "entities":[{"roles":["registrant"],"vcardArray":["vcard",[["version",{},"text","4.0"],["fn",{},"text","Google LLC"],["org",{},"text",["Google LLC"]]]],
           "entities":[{"roles":["abuse"],"vcardArray":["vcard",[["fn",{},"text","Abuse"],["email",{},"text","network-abuse@google.com"]]]}]}]}
        """.trimIndent()
        val s = RdapParser.parse(json)
        assertEquals("GOGL", s.name); assertEquals("NET-8-8-8-0-2", s.handle)
        assertEquals("8.8.8.0 – 8.8.8.255", s.range); assertEquals(listOf("8.8.8.0/24"), s.cidr)
        assertEquals("Google LLC", s.registrant); assertEquals("US", s.country)
        assertEquals("network-abuse@google.com", s.abuseEmail)
    }

    @Test fun `autnum summary and tolerance of missing fields`() {
        val s = RdapParser.parse("""{"objectClassName":"autnum","handle":"AS13335","startAutnum":13335,"endAutnum":13335,"name":"CLOUDFLARENET"}""")
        assertEquals("AS13335", s.range); assertEquals("CLOUDFLARENET", s.name)
        assertNull(s.registrar); assertTrue(s.nameservers.isEmpty())
    }

    private val bootstrapJson = """
    {"version":"1.0","services":[
      [["com","net"],["https://rdap.verisign.com/com/v1/"]],
      [["uk"],["https://rdap.nominet.uk/uk/"]],
      [["8.0.0.0/9","8.128.0.0/10"],["https://rdap.arin.net/registry/","http://rdap.arin.net/registry/"]],
      [["8.8.8.0/24"],["https://rdap.more-specific.test/"]],
      [["2001:4800::/23"],["https://rdap.arin.net/registry"]],
      [["13312-18431"],["https://rdap.arin.net/registry/"]]
    ]}
    """.trimIndent()

    @Test fun `bootstrap matching`() {
        val svc = RdapBootstrap.parse(bootstrapJson)
        assertEquals("https://rdap.verisign.com/com/v1/", RdapBootstrap.forDomain(svc, "www.Example.COM"))
        assertEquals("https://rdap.nominet.uk/uk/", RdapBootstrap.forDomain(svc, "bbc.co.uk"))
        assertNull(RdapBootstrap.forDomain(svc, "example.zz"))
        assertEquals("https://rdap.more-specific.test/", RdapBootstrap.forIp(svc, "8.8.8.8")) // longest prefix wins
        assertEquals("https://rdap.arin.net/registry/", RdapBootstrap.forIp(svc, "8.1.2.3"))
        assertEquals("https://rdap.arin.net/registry/", RdapBootstrap.forIp(svc, "2001:4860:4860::8888")) // slash appended
        assertNull(RdapBootstrap.forIp(svc, "1.1.1.1"))
        assertEquals("https://rdap.arin.net/registry/", RdapBootstrap.forAsn(svc, 13335))
        assertNull(RdapBootstrap.forAsn(svc, 1))
    }

    @Test fun `classic whois text`() {
        val text = """
            Domain Name: EXAMPLE.COM
            Registry Domain ID: 2336799_DOMAIN_COM-VRSN
            Registrar WHOIS Server: whois.iana.org
            Updated Date: 2025-08-14T07:01:39Z
            Creation Date: 1995-08-14T04:00:00Z
            Registry Expiry Date: 2026-08-13T04:00:00Z
            Registrar: RESERVED-Internet Assigned Numbers Authority
            Domain Status: clientDeleteProhibited https://icann.org/epp#clientDeleteProhibited
            Domain Status: clientTransferProhibited https://icann.org/epp#clientTransferProhibited
            Name Server: A.IANA-SERVERS.NET
            Name Server: B.IANA-SERVERS.NET
            >>> Last update of whois database: 2026-12-03T10:00:00Z <<<
        """.trimIndent()
        val s = WhoisTextParser.parse(text)
        assertEquals("example.com", s.name); assertEquals("RESERVED-Internet Assigned Numbers Authority", s.registrar)
        assertEquals("1995-08-14", s.created); assertEquals("2026-08-13", s.expires); assertEquals("2025-08-14", s.updated)
        assertEquals(listOf("clientDeleteProhibited", "clientTransferProhibited"), s.status)
        assertEquals(listOf("a.iana-servers.net", "b.iana-servers.net"), s.nameservers)
        assertEquals("whois.iana.org", WhoisTextParser.referral(text))
    }

    @Test fun `ripe style and referrals`() {
        val ripe = """
            % This is the RIPE Database query service.
            inetnum:        193.0.0.0 - 193.0.7.255
            netname:        RIPE-NCC
            country:        NL
            org-name:       Reseaux IP Europeens Network Coordination Centre (RIPE NCC)
            abuse-mailbox:  abuse@ripe.net
            route:          193.0.0.0/21
        """.trimIndent()
        val s = WhoisTextParser.parse(ripe)
        assertEquals("193.0.0.0 - 193.0.7.255", s.range); assertEquals("ripe-ncc", s.name); assertEquals("NL", s.country)
        assertEquals(listOf("193.0.0.0/21"), s.cidr); assertEquals("abuse@ripe.net", s.abuseEmail)
        assertEquals("whois.ripe.net", WhoisTextParser.referral("refer:        whois.ripe.net\n"))
        assertEquals("rwhois.example.net", WhoisTextParser.referral("ReferralServer:  rwhois://rwhois.example.net:4321"))
        assertNull(WhoisTextParser.referral("nothing here"))
    }

    @Test fun `query detection`() {
        assertEquals(WhoisQuery.Asn(13335), WhoisQuery.parse("AS13335"))
        assertEquals(WhoisQuery.Asn(15169), WhoisQuery.parse(" as 15169 "))
        assertEquals(WhoisQuery.Ip("8.8.8.8", false), WhoisQuery.parse("8.8.8.8"))
        assertEquals(WhoisQuery.Ip("2001:db8::1", true), WhoisQuery.parse("2001:DB8::1"))
        assertEquals(WhoisQuery.Domain("example.com"), WhoisQuery.parse("https://Example.com/path"))
        assertNull(WhoisQuery.parse("localhost"))
        assertNull(WhoisQuery.parse("AS99999999999"))
        assertNull(WhoisQuery.parse(""))
    }

    @Test fun `port presets`() {
        assertEquals(100, PortPresets.TOP_100.size)
        assertEquals(100, PortPresets.TOP_100.toSet().size)
        assertEquals(1000, PortPresets.TOP_1000.size)
        assertTrue(PortPresets.TOP_1000.containsAll(PortPresets.TOP_100))
        assertTrue(PortPresets.TOP_1000.all { it in 1..65535 })
        assertEquals(PortPresets.TOP_1000.sorted(), PortPresets.TOP_1000)
    }
}
