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
class AdBlockSitePolicyInterceptTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private var previousEngine: Any? = null
    private val engineField get() = AdBlock::class.java.getDeclaredField("engineRef").apply { isAccessible = true }

    @Before
    fun setup() {
        previousEngine = engineField.get(AdBlock)
        engineField.set(AdBlock, AdBlockEngine.parse(sequenceOf("||ads.example^", "##.policy-ad-slot")))
        AdBlockSiteStore.replacePolicies(context, emptyMap())
        AdBlock.setEnabled(context, true)
        AdBlock.setCosmetic(context, true)
        AdBlock.resetCounter()
    }

    @After
    fun restore() {
        AdBlockSiteStore.replacePolicies(context, emptyMap())
        AdBlock.setEnabled(context, true)
        AdBlock.setCosmetic(context, true)
        engineField.set(AdBlock, previousEngine)
    }

    @Test
    fun disabledTopLevelSiteAlsoAllowsItsCrossOriginFrameRequests() {
        val request = Request(mapOf("Referer" to "https://embedded.other/chapter"))
        AdBlockSiteStore.setPolicy(context, "reader.example", AdBlockSiteStore.Policy(network = false))
        assertNull(AdBlock.intercept(request, "reader.example"))
        assertNotNull(AdBlock.intercept(request, "other.example"))
        assertEquals(1, AdBlock.siteBlocked("other.example"))
        assertEquals(0, AdBlock.siteBlocked("reader.example"))
    }

    @Test
    fun globalSwitchRemainsMasterAndCosmeticsAreIndependent() {
        AdBlock.setEnabled(context, false)
        assertNull(AdBlock.intercept(Request(), "reader.example"))
        assertEquals(".policy-ad-slot{display:none!important}", AdBlock.cosmeticCss("cosmetic-policy.example"))
        AdBlockSiteStore.setPolicy(context, "cosmetic-policy.example", AdBlockSiteStore.Policy(cosmetic = false))
        assertEquals("", AdBlock.cosmeticCss("cosmetic-policy.example"))
        AdBlockSiteStore.reset(context, "cosmetic-policy.example")
        AdBlock.setCosmetic(context, false)
        assertEquals("", AdBlock.cosmeticCss("cosmetic-policy.example"))
    }

    @Test
    fun workerUsesReferrerPolicyOnlyWhenNoTopLevelContextIsAvailable() {
        AdBlockSiteStore.setPolicy(context, "reader.example", AdBlockSiteStore.Policy(network = false))
        assertNull(AdBlock.intercept(Request(mapOf("Referer" to "https://reader.example/chapter")), null))
        assertNotNull(AdBlock.intercept(Request(), null))
    }

    private class Request(private val headers: Map<String, String> = emptyMap()) : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse("https://ads.example/banner?private=not-recorded")

        override fun isForMainFrame(): Boolean = false

        override fun isRedirect(): Boolean = false

        override fun hasGesture(): Boolean = false

        override fun getMethod(): String = "GET"

        override fun getRequestHeaders(): Map<String, String> = headers
    }
}
