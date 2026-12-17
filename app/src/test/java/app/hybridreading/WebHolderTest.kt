package app.hybridreading

import android.app.Activity
import android.webkit.WebView
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WebHolderTest {
    @Test
    fun screenOnInBackgroundDoesNotResumeWebView() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val engine = WebEngineState(activity)
        val view =
            object : WebView(activity) {
                var resumes = 0

                override fun onResume() {
                    resumes++
                }
            }
        WebHolder.attach(view, engine)
        try {
            WebHolder.onScreenOff()
            WebHolder.onScreenOn(false)
            assertEquals(0, view.resumes)
            WebHolder.onScreenOn(true)
            assertEquals(1, view.resumes)
            WebHolder.detach(WebEngineState(activity))
            assertSame(view, WebHolder.webView)
        } finally {
            WebHolder.resumeTimers()
            WebHolder.detach(engine)
            view.destroy()
        }
        assertNull(WebHolder.webView)
        assertNull(WebHolder.engineRef)
    }
}
