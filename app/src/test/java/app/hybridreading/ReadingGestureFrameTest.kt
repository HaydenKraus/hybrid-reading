package app.hybridreading

import android.app.Activity
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ReadingGestureFrameTest {
    private val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val events = mutableListOf<Int>()
    private val coordinates = mutableListOf<Pair<Float, Float>>()
    private val page =
        object : View(activity) {
            override fun onTouchEvent(event: MotionEvent): Boolean {
                events += event.actionMasked
                coordinates += event.x to event.y
                return true
            }
        }
    private val frame = ReadingGestureFrame(activity)
    private val menu: MenuController

    init {
        MenuPreferences.save(activity, MenuOptions(hideDelayMillis = 0))
        frame.addView(page, FrameLayout.LayoutParams(-1, -1))
        layout()
        menu = MenuController(activity, frame)
        menu.restore()
        frame.bind(page, menu, emptyList())
        layout()
    }

    private fun layout() {
        frame.measure(
            View.MeasureSpec.makeMeasureSpec(720, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1280, View.MeasureSpec.EXACTLY),
        )
        frame.layout(0, 0, 720, 1280)
    }

    private fun touch(
        action: Int,
        x: Float = 100f,
        y: Float = 200f,
    ) {
        val event = MotionEvent.obtain(0, 100, action, x, y, 0)
        frame.dispatchTouchEvent(event)
        event.recycle()
    }

    @Test
    fun pageSwipeHidesImmediatelyEvenWithTimerDisabledAndKeepsOriginalGesture() {
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_MOVE, y = 140f)
        assertTrue(menu.isHidden())
        touch(MotionEvent.ACTION_UP, y = 140f)
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP), events)
        menu.dispose()
    }

    @Test
    fun expandedOutsideSwipeReachesPageAndClosesAllActions() {
        menu.expand(true)
        touch(MotionEvent.ACTION_DOWN)
        assertTrue(events.isEmpty())
        touch(MotionEvent.ACTION_MOVE, y = 140f)
        assertFalse(menu.isExpanded())
        assertTrue(menu.isHidden())
        touch(MotionEvent.ACTION_UP, y = 140f)
        assertEquals(listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP), events)
        menu.dispose()
    }

    @Test
    fun outsideTapClosesWithoutClickingThePageAndTinyMovementDoesNotHide() {
        menu.expand(true)
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_MOVE, y = 201f)
        touch(MotionEvent.ACTION_UP, y = 201f)
        assertTrue(events.isEmpty())
        assertFalse(menu.isExpanded())
        assertFalse(menu.isHidden())
        menu.dispose()
    }

    @Test
    fun cancelledOutsideTapAndProgrammaticScrollDoNotHide() {
        page.scrollTo(0, 500)
        assertFalse(menu.isHidden())
        menu.expand(true)
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_CANCEL)
        assertTrue(menu.isExpanded())
        assertFalse(menu.isHidden())
        assertTrue(events.isEmpty())
        menu.dispose()
    }

    @Test
    fun replayUsesPageCoordinatesWithSearchInset() {
        page.layoutParams =
            FrameLayout.LayoutParams(-1, -1).apply {
                topMargin = 50
                leftMargin = 20
            }
        layout()
        menu.expand(true)
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_MOVE, y = 140f)
        touch(MotionEvent.ACTION_UP, y = 140f)
        assertEquals(listOf(80f to 150f, 80f to 90f, 80f to 90f), coordinates)
        menu.dispose()
    }

    @Test
    fun gesturesOnSearchOrPickerPanelDoNotHideOrReachThePage() {
        val overlay = View(activity).apply { isClickable = true }
        frame.addView(overlay, FrameLayout.LayoutParams(-1, 300))
        frame.bind(page, menu, listOf(overlay))
        layout()
        touch(MotionEvent.ACTION_DOWN)
        touch(MotionEvent.ACTION_MOVE, y = 140f)
        touch(MotionEvent.ACTION_UP, y = 140f)
        assertFalse(menu.isHidden())
        assertTrue(events.isEmpty())
        menu.dispose()
    }
}
