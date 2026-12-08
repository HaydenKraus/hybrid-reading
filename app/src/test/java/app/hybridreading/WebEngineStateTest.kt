package app.hybridreading

import android.app.Activity
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebEngineStateTest {
    @Test
    fun cosmeticScriptIsRestrictedToItsDocumentHost() {
        val script = cosmeticJs(".ad{display:none!important}", "news.example")
        assertTrue(script.contains("location.hostname.toLowerCase()!==" + jsQuote("news.example")))
        assertTrue(script.indexOf("location.hostname") < script.indexOf("function apply()"))
    }

    @Test
    fun navigationRefreshesCosmeticsForActualHost() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        val view = engine.createMain()
        view.webViewClient.onPageStarted(view, "https://first.example/page", null)
        assertTrue(shadowOf(view).lastEvaluatedJavascript.contains(jsQuote("first.example")))
        view.webViewClient.onPageStarted(view, "https://second.example/redirected", null)
        assertTrue(shadowOf(view).lastEvaluatedJavascript.contains(jsQuote("second.example")))
        assertFalse(shadowOf(view).lastEvaluatedJavascript.contains(jsQuote("first.example")))
        engine.dispose()
    }

    @Test
    fun cosmeticRefreshStillRunsForAlreadyRegisteredDocumentHost() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        val view = engine.createMain()
        view.loadUrl("https://example.net/")
        engine.applyAdBlock(null)
        view.evaluateJavascript("sentinel", null)
        engine.applyAdBlock(null)
        assertTrue(shadowOf(view).lastEvaluatedJavascript.contains("ink-adblock"))
        engine.dispose()
    }

    @Test
    fun forceReloadBypassesCacheForOneLoad() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        val view = engine.createMain()
        engine.error = "Previous error"

        engine.forceReload()

        assertEquals(1, shadowOf(view).reloadInvocations)
        assertEquals(WebSettings.LOAD_NO_CACHE, view.settings.cacheMode)
        assertEquals(null, engine.error)

        view.webViewClient.onPageFinished(view, "https://example.net/")
        assertEquals(WebSettings.LOAD_DEFAULT, view.settings.cacheMode)
        engine.dispose()
    }

    @Test
    fun finishingPopupDoesNotResetMainReloadMode() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        val view = engine.createMain()
        val popup = WebView(activity)

        engine.forceReload()
        view.webViewClient.onPageFinished(popup, "https://example.net/")

        assertEquals(WebSettings.LOAD_NO_CACHE, view.settings.cacheMode)
        popup.destroy()
        engine.dispose()
    }

    @Test
    fun disposeDestroysReplacementAfterRendererCrash() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        val parent = FrameLayout(activity)
        val first = engine.createMain()
        parent.addView(first)

        engine.crashRenderer(first)
        val replacement = engine.createMain()
        parent.addView(replacement)
        assertFalse(shadowOf(replacement).wasDestroyCalled())

        engine.dispose()
        shadowOf(android.os.Looper.getMainLooper()).idle()

        assertEquals(1, engine.generation)
        assertEquals(0, parent.childCount)
        assertTrue(shadowOf(first).wasDestroyCalled())
        assertTrue(shadowOf(replacement).wasDestroyCalled())
        engine.dispose()
    }
}
