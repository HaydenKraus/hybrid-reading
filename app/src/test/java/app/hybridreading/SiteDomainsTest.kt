package app.hybridreading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.IDN

class SiteDomainsTest {
    @Test
    fun normalizesCaseTrailingDotAndIdn() {
        assertEquals("example.com", SiteDomains.registrableDomain("CDN.Example.COM."))
        assertTrue(SiteDomains.sameSite("www.пример.рф", "xn--e1afmkfd.xn--p1ai"))
        assertEquals("xn--e1afmkfd.xn--p1ai", SiteDomains.registrableDomain("пример.рф"))
    }

    @Test
    fun supportsPslLabelsNewerThanJavaIdnUnicodeTable() {
        val suffix = "ᬩᬮᬶ"
        val asciiSuffix = IDN.toASCII(suffix, IDN.ALLOW_UNASSIGNED)
        assertEquals("example.$asciiSuffix", SiteDomains.registrableDomain("www.example.$suffix"))
        assertTrue(SiteDomains.sameSite("example.$suffix", "example.$asciiSuffix"))
        // Every bundled rule must remain representable on the Java IDNA2003 implementation.
        val stream = checkNotNull(SiteDomains::class.java.getResourceAsStream("/public_suffix_list.dat"))
        stream.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith("//") }.forEach { rule ->
                IDN.toASCII(rule.trim().removePrefix("!").removePrefix("*."), IDN.ALLOW_UNASSIGNED)
            }
        }
    }

    @Test
    fun usesIcannSuffixesInsteadOfLastTwoLabels() {
        assertEquals("example.co.uk", SiteDomains.registrableDomain("a.b.example.co.uk"))
        assertFalse(SiteDomains.sameSite("first.co.uk", "second.co.uk"))
        assertTrue(SiteDomains.sameSite("www.example.co.uk", "cdn.example.co.uk"))
    }

    @Test
    fun privateSuffixesSeparateIndependentTenants() {
        assertFalse(SiteDomains.sameSite("first.github.io", "second.github.io"))
        assertEquals("first.github.io", SiteDomains.registrableDomain("cdn.first.github.io"))
        assertFalse(SiteDomains.sameSite("first.blogspot.com", "second.blogspot.com"))
    }

    @Test
    fun wildcardRulesAndExceptionsFollowPslAlgorithm() {
        assertEquals("a.b.ck", SiteDomains.registrableDomain("x.a.b.ck"))
        assertEquals("www.ck", SiteDomains.registrableDomain("x.www.ck"))
        assertFalse(SiteDomains.sameSite("first.b.ck", "second.b.ck"))
        assertTrue(SiteDomains.sameSite("a.www.ck", "b.www.ck"))
        assertEquals("city.kawasaki.jp", SiteDomains.registrableDomain("www.city.kawasaki.jp"))
    }

    @Test
    fun ipv4AddressesDoNotShareTheirLastTwoOctets() {
        assertEquals("192.168.1.1", SiteDomains.registrableDomain("192.168.1.1"))
        assertFalse(SiteDomains.sameSite("192.168.1.1", "10.0.1.1"))
        assertTrue(SiteDomains.sameSite("192.168.1.1", "192.168.1.1"))
    }

    @Test
    fun normalizesIpv6WithoutDnsLookup() {
        assertTrue(SiteDomains.sameSite("[2001:DB8::1]", "2001:db8:0:0:0:0:0:1"))
        assertFalse(SiteDomains.sameSite("2001:db8::1", "2001:db8::2"))
        assertTrue(SiteDomains.sameSite("[::1]", "::1"))
    }

    @Test
    fun handlesBareSuffixLocalhostUnknownTldAndEmptyHost() {
        assertEquals("co.uk", SiteDomains.registrableDomain("co.uk"))
        assertEquals("github.io", SiteDomains.registrableDomain("github.io"))
        assertEquals("localhost", SiteDomains.registrableDomain("localhost"))
        assertEquals("example.unknown-tld", SiteDomains.registrableDomain("cdn.example.unknown-tld"))
        assertEquals("", SiteDomains.registrableDomain(""))
        assertFalse(SiteDomains.sameSite("", ""))
    }
}
