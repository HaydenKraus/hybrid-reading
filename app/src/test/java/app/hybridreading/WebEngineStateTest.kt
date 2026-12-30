package app.hybridreading

import android.app.Activity
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowWebView

@Implements(WebView::class)
class ShadowWebViewScale : ShadowWebView() {
    @Implementation
    fun getScale(): Float = 1f
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [ShadowWebViewScale::class])
class WebEngineStateTest {
    @Test
    fun pickerRejectsInvalidOrOversizedPayloads() {
        assertEquals("#chapter" to "Text", parseSelection("""["#chapter","Text"]"""))
        assertNull(parseSelection("""["body{}","Text"]"""))
        assertNull(parseSelection("x".repeat(4097)))
        assertNull(parseSelection("[]"))
    }

    @Test
    fun uploadsRequireExternalContentProvider() {
        val document = Uri.parse("content://documents/item")
        assertEquals(document, safeUpload(document))
        assertNull(safeUpload(Uri.parse("file:///private")))
        assertNull(safeUpload(Uri.parse("content://app.hybridreading.updates/item")))
    }

    @Test
    fun externalNavigationRequiresAllowedSchemeAndMainFrameGesture() {
        assertTrue(canOpenExternal("tel", true, true))
        assertFalse(canOpenExternal("tel", true, false))
        assertFalse(canOpenExternal("tg", false, true))
        assertFalse(canOpenExternal("market", false, false))
        assertFalse(canOpenExternal("file", true, true))
    }

    @Test
    fun cosmeticScriptIsRestrictedToItsDocumentHost() {
        val script = cosmeticJs(".ad{display:none!important}", "news.example")
        assertTrue(script.contains("location.hostname.toLowerCase()!==" + jsQuote("news.example")))
        assertTrue(script.indexOf("location.hostname") < script.indexOf("function apply()"))
    }

    @Test
    fun pageReadyScriptDoesNotForceSmoothScrollOrImageHeight() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        val script = engine.pageReadyScript()
        // Виртуальные манга-читалки сами корректируют scrollY при подгрузке страниц:
        // плавный скролл и принудительный height:auto ломают их ленту.
        assertFalse(script.contains("scroll-behavior:smooth"))
        assertFalse(script.contains("height:auto"))
        assertTrue(script.contains("max-width:100%"))
        engine.dispose()
    }

    @Test
    fun navigationTracksActualDocumentAndSingleCosmeticFallback() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        val view = engine.createMain()
        view.webViewClient.onPageStarted(view, "https://first.example/page", null)
        assertEquals("https://first.example/page", engine.currentUrl)
        view.webViewClient.onPageStarted(view, "https://second.example/redirected", null)
        view.webViewClient.onPageFinished(view, "https://second.example/redirected")
        assertEquals("https://second.example/redirected", engine.currentUrl)
        assertEquals(1, engine.documentRevision)
        assertFalse(engine.pageReadyScript().contains("ink-adblock"))
        view.webViewClient.doUpdateVisitedHistory(view, "https://second.example/chapter#next", false)
        assertEquals("https://second.example/chapter#next", engine.currentUrl)
        engine.dispose()
    }

    @Test
    fun spaHistoryUpdateRestoresCurrentChapterEvenWhenProgressMarksLoading() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        engine.site = Site("example.com", "Book", "https://example.com/")
        val view = engine.createMain()
        activity.setContentView(view)
        view.loadUrl("https://example.com/spa")
        view.webViewClient.onPageStarted(view, "https://example.com/spa", null)
        view.webViewClient.onPageFinished(view, "https://example.com/spa")
        assertEquals("https://example.com/spa", ReadingState.resumeUrl(activity, "example.com", "https://example.com/"))

        // Так WebView сообщает о history.pushState у SPA: прогресс 10 уже ставит loading,
        // но новый документ не загружается, и адрес главы надо запомнить сразу.
        view.loadUrl("https://example.com/spa?ch=4")
        view.webChromeClient!!.onProgressChanged(view, 10)
        view.webViewClient.doUpdateVisitedHistory(view, "https://example.com/spa?ch=4", false)

        assertEquals(
            "https://example.com/spa?ch=4",
            ReadingState.resumeUrl(activity, "example.com", "https://example.com/"),
        )
        engine.dispose()
    }

    @Test
    fun fullPageLoadKeepsPreviousPageUntilNewDocumentFinishes() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        engine.site = Site("example.com", "Book", "https://example.com/")
        val view = engine.createMain()
        activity.setContentView(view)
        view.loadUrl("https://example.com/chapter1")
        view.webViewClient.onPageFinished(view, "https://example.com/chapter1")

        view.loadUrl("https://example.com/chapter2")
        view.webViewClient.onPageStarted(view, "https://example.com/chapter2", null)
        view.webChromeClient!!.onProgressChanged(view, 10)
        view.webViewClient.doUpdateVisitedHistory(view, "https://example.com/chapter2", false)
        assertEquals(
            "https://example.com/chapter1",
            ReadingState.resumeUrl(activity, "example.com", "https://example.com/"),
        )

        view.webViewClient.onPageFinished(view, "https://example.com/chapter2")
        assertEquals(
            "https://example.com/chapter2",
            ReadingState.resumeUrl(activity, "example.com", "https://example.com/"),
        )
        engine.dispose()
    }

    @Test
    fun savingPositionWithRecentStoresCurrentTitleAtomically() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        engine.site = Site("example.com", "Book", "https://example.com/")
        val view = engine.createMain()
        activity.setContentView(view)
        view.loadUrl("https://example.com/chapter7")
        view.webViewClient.onPageStarted(view, "https://example.com/chapter7", null)
        view.webViewClient.onPageFinished(view, "https://example.com/chapter7")
        view.webChromeClient!!.onReceivedTitle(view, "Chapter 7")
        engine.savePosition(withRecent = true)

        val recent = ReadingState.recentPages(activity).first()
        assertEquals("https://example.com/chapter7", recent.url)
        assertEquals("Chapter 7", recent.title)
        assertEquals("example.com", recent.siteId)
        assertEquals(
            "https://example.com/chapter7",
            ReadingState.resumeUrl(activity, "example.com", "https://example.com/"),
        )
        engine.dispose()
    }

    @Test
    fun unchangedSettingsDoNotResendCosmeticStyles() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        val view = engine.createMain()
        view.loadUrl("https://example.net/")
        engine.applyAdBlock(null)
        view.evaluateJavascript("sentinel", null)
        engine.applyAdBlock(null)
        assertEquals("sentinel", shadowOf(view).lastEvaluatedJavascript)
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
    fun popupRendererCrashClearsPopupAndKeepsMainPageActive() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        engine.site = Site("example.com", "Book", "https://example.com/")
        val main = engine.createMain()
        activity.setContentView(main)
        main.loadUrl("https://example.com/chapter1")
        main.webViewClient.onPageStarted(main, "https://example.com/chapter1", null)
        main.webViewClient.onPageFinished(main, "https://example.com/chapter1")

        val transport =
            WebView.WebViewTransport::class.java
                .getDeclaredConstructor(WebView::class.java)
                .newInstance(main)
        val message = Message.obtain(Handler(Looper.getMainLooper()), 0)
        message.obj = transport
        assertTrue(main.webChromeClient!!.onCreateWindow(main, false, true, message))
        val popup = transport.webView
        assertNotNull(popup)
        popup!!.loadUrl("https://example.com/chapter2")
        popup.webViewClient.onPageStarted(popup, "https://example.com/chapter2", null)
        popup.webViewClient.onPageFinished(popup, "https://example.com/chapter2")
        assertEquals("https://example.com/chapter2", engine.activePage()?.first)

        engine.crashRenderer(popup)
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals("https://example.com/chapter1", engine.activePage()?.first)
        assertEquals(0, engine.generation)
        assertTrue(shadowOf(popup).wasDestroyCalled())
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
