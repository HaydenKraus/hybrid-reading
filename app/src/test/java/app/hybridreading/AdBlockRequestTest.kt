package app.hybridreading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AdBlockRequestTest {
    @Test
    fun usesFetchDestinationBeforeAccept() {
        assertEquals(
            "script",
            AdBlockRequest.resourceType(mapOf("sec-fetch-dest" to "script", "Accept" to "image/png")),
        )
        assertEquals("subdocument", AdBlockRequest.resourceType(mapOf("Sec-Fetch-Dest" to "iframe")))
        assertEquals(
            "xmlhttprequest",
            AdBlockRequest.resourceType(mapOf("Sec-Fetch-Dest" to "empty", "Sec-Fetch-Mode" to "cors")),
        )
        assertNull(AdBlockRequest.resourceType(mapOf("Sec-Fetch-Dest" to "empty")))
    }

    @Test
    fun missingMetadataStaysUnknown() {
        assertNull(AdBlockRequest.resourceType(emptyMap()))
        assertNull(AdBlockRequest.resourceType(mapOf("Accept" to "*/*")))
        assertNull(AdBlockRequest.resourceType(mapOf("accept" to "image/avif,image/webp,*/*")))
        assertNull(AdBlockRequest.resourceType(mapOf("Accept" to "text/css,*/*;q=0.1")))
    }
}
