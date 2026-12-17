package app.hybridreading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URLDecoder

class SearchAddressTest {
    @Test
    fun searchOperatorsPreserveTheEntireQuery() {
        for (query in listOf("site:example.com book", "FILETYPE:pdf")) {
            val address = SearchAddress.resolve(query)!!
            assertTrue(address.startsWith("https://www.google.com/search?q="))
            assertEquals(query, URLDecoder.decode(address.substringAfter("?q="), "UTF-8"))
        }
    }

    @Test
    fun domainsAndHttpUrlsOpenDirectlyWithParametersAndFragments() {
        assertEquals("https://example.com/", SearchAddress.resolve(" example.com "))
        assertEquals(
            "http://example.com/a?q=one&sort=two#chapter",
            SearchAddress.resolve("HTTP://EXAMPLE.COM/a?q=one&sort=two#chapter"),
        )
        assertEquals("https://example.com:8443/a", SearchAddress.resolve("example.com:8443/a"))
        assertEquals("https://пример.рф/книга#глава%202", SearchAddress.resolve("пример.рф/книга#глава 2"))
    }

    @Test
    fun queriesBecomeUtf8GoogleSearchesWithoutLosingReservedCharacters() {
        val query = "книги читать & скачать + epub"
        val address = SearchAddress.resolve(query)!!
        assertEquals("https://www.google.com/search", address.substringBefore('?'))
        assertEquals(query, URLDecoder.decode(address.substringAfter("?q="), "UTF-8"))
        assertEquals("https://www.google.com/search?q=novel", SearchAddress.resolve("novel"))
    }

    @Test
    fun executableLocalAndUnsupportedSchemesAreRejectedInsteadOfSearched() {
        listOf(
            "javascript:alert(1)",
            "data:text/html,test",
            "file:///sdcard/book",
            "intent://example.com",
            "ftp://example.com",
            "about:blank",
        )
            .forEach { assertNull(it, SearchAddress.resolve(it)) }
    }

    @Test
    fun blankControlCharactersAndMalformedAddressesAreRejected() {
        listOf("", "   ", "https://", "http:///broken", "https://example.com:99999", "query\nnext")
            .forEach { assertNull(it, SearchAddress.resolve(it)) }
    }
}
