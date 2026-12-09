package app.hybridreading

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Looper
import android.view.View
import android.webkit.WebView
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class PageFindBarTest {
    @Test
    fun fontScaleChangeReflowsTheExistingSearchWithoutLosingQuery() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = RecordingWebView(activity)
        val bar = PageFindBar(activity, view)
        val normal =
            android.content.res.Configuration(activity.resources.configuration).apply {
                fontScale = 1f
                screenWidthDp = 411
            }
        bar.updateConfiguration(normal)
        assertEquals(android.widget.LinearLayout.HORIZONTAL, bar.orientation)
        (bar.getChildAt(0) as EditText).setText("retained")
        bar.updateConfiguration(android.content.res.Configuration(normal).apply { fontScale = 2f })
        assertEquals(android.widget.LinearLayout.VERTICAL, bar.orientation)
        assertEquals("retained", (bar.getChildAt(0) as EditText).text.toString())
        bar.dispose()
        view.destroy()
    }

    @Test
    fun typingIsDebouncedAndClosingCancelsPendingQuery() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = RecordingWebView(activity)
        val bar = PageFindBar(activity, view)
        bar.open()
        shadowOf(Looper.getMainLooper()).idle()
        val query = bar.getChildAt(0) as EditText
        query.setText("one")
        query.setText("two")
        shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
        assertEquals(listOf("two"), view.queries)
        query.setText("cancelled")
        bar.close()
        shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
        assertEquals(listOf("two"), view.queries)
        assertEquals(View.GONE, bar.visibility)
        assertTrue(view.clears > 0)
        bar.dispose()
        view.destroy()
    }

    @Test
    fun matchesEnableNavigationAndCloseClearsIt() {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val view = RecordingWebView(activity)
        val bar = PageFindBar(activity, view)
        bar.open()
        val controls = arrayListOf<View>()
        bar.findViewsWithText(controls, "Предыдущее совпадение", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        val up = controls.single()
        controls.clear()
        bar.findViewsWithText(controls, "Следующее совпадение", View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION)
        val down = controls.single()
        assertFalse(up.isEnabled)
        view.listener!!.onFindResultReceived(1, 3, true)
        assertTrue(up.isEnabled)
        down.performClick()
        up.performClick()
        assertEquals(listOf(true, false), view.directions)
        controls.clear()
        bar.findViewsWithText(controls, "2/3", View.FIND_VIEWS_WITH_TEXT)
        assertEquals(1, controls.size)
        bar.close()
        assertEquals(null, view.listener)
        bar.dispose()
        view.destroy()
    }

    private class RecordingWebView(context: Context) : WebView(context) {
        val queries = mutableListOf<String>()
        val directions = mutableListOf<Boolean>()
        var clears = 0
        var listener: FindListener? = null

        override fun findAllAsync(find: String) {
            queries += find
        }

        override fun findNext(forward: Boolean) {
            directions += forward
        }

        override fun clearMatches() {
            clears++
        }

        override fun setFindListener(value: FindListener?) {
            listener = value
        }
    }
}
