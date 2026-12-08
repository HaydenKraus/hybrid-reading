package app.hybridreading

import android.app.Application
import android.net.Uri
import android.webkit.WebResourceRequest
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AdBlockInterceptTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private var previousEngine: Any? = null
    private val engineField get() = AdBlock::class.java.getDeclaredField("engineRef").apply { isAccessible = true }

    @Before
    fun setup() {
        previousEngine = engineField.get(AdBlock)
        engineField.set(
            AdBlock,
            AdBlockEngine.parse(
                sequenceOf(
                    "||ads.example^",
                    "||cdn.example/banner\$script,domain=reader.example",
                    "||third.example^\$third-party",
                ),
            ),
        )
        AdBlock.setEnabled(context, true)
    }

    @After
    fun restore() {
        AdBlock.setEnabled(context, true)
        engineField.set(AdBlock, previousEngine)
    }

    @Test
    fun mainDocumentAlwaysLoadsAndDisabledNetworkPasses() {
        assertNull(AdBlock.intercept(Request("https://ads.example/", main = true), "reader.example"))
        assertNotNull(AdBlock.intercept(Request("https://ads.example/banner"), "reader.example"))
        AdBlock.setEnabled(context, false)
        assertNull(AdBlock.intercept(Request("https://ads.example/banner"), "reader.example"))
    }

    @Test
    fun resourceMetadataAndInitiatorReachEngine() {
        val request =
            Request(
                "https://cdn.example/banner",
                headers =
                    mapOf(
                        "Sec-Fetch-Dest" to "script",
                        "Referer" to "https://reader.example/chapter",
                    ),
            )
        assertEquals(204, AdBlock.intercept(request, "unrelated.example")?.statusCode)
        assertNull(AdBlock.intercept(Request("https://cdn.example/banner"), "reader.example"))
    }

    @Test
    fun workerWithoutInitiatorOnlyUsesUnconditionalRules() {
        assertNotNull(AdBlock.intercept(Request("https://ads.example/banner"), null))
        assertNull(AdBlock.intercept(Request("https://third.example/banner"), null))
        assertNotNull(
            AdBlock.intercept(
                Request("https://third.example/banner", headers = mapOf("Referer" to "https://reader.example/")),
                null,
            ),
        )
        assertNull(AdBlock.intercept(Request("file:///ads.example/banner"), "reader.example"))
    }

    private class Request(
        private val address: String,
        private val main: Boolean = false,
        private val headers: Map<String, String> = emptyMap(),
    ) : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(address)

        override fun isForMainFrame(): Boolean = main

        override fun isRedirect(): Boolean = false

        override fun hasGesture(): Boolean = false

        override fun getMethod(): String = "GET"

        override fun getRequestHeaders(): Map<String, String> = headers
    }
}
