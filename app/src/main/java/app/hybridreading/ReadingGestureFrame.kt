package app.hybridreading

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.core.view.isVisible
import kotlin.math.abs

/** Observes reading gestures without treating restored/programmatic scroll positions as input. */
internal class ReadingGestureFrame(context: Context) : FrameLayout(context) {
    private lateinit var page: View
    private lateinit var menu: MenuController
    private var overlays: List<View> = emptyList()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var down: MotionEvent? = null
    private var readingGesture = false
    private var heldOutsideMenu = false
    private var scrolling = false

    fun bind(
        page: View,
        menu: MenuController,
        overlays: List<View>,
    ) {
        this.page = page
        this.menu = menu
        this.overlays = overlays
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!::page.isInitialized) return super.dispatchTouchEvent(event)
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            clearGesture(cancelPage = true)
            readingGesture = contains(page, event.x, event.y) &&
                overlays.none { contains(it, event.x, event.y) } && !menu.isControlAt(event.x, event.y)
            heldOutsideMenu = readingGesture && menu.isExpanded()
            if (readingGesture) down = MotionEvent.obtain(event)
        }
        if (readingGesture && event.actionMasked == MotionEvent.ACTION_MOVE && !scrolling) {
            val start = down
            if (start != null && (abs(event.x - start.x) > slop || abs(event.y - start.y) > slop)) {
                scrolling = true
                menu.onPageScroll()
                // The expanded overlay held DOWN so an outside tap cannot accidentally follow a page link.
                if (heldOutsideMenu) dispatchToPage(start)
            }
        }
        if (heldOutsideMenu && event.actionMasked == MotionEvent.ACTION_POINTER_DOWN && !scrolling) {
            scrolling = true
            menu.onPageScroll()
            down?.let { dispatchToPage(it) }
        }
        val held = heldOutsideMenu
        val handled =
            if (held) {
                if (scrolling) dispatchToPage(event) else true
            } else {
                super.dispatchTouchEvent(event)
            }
        if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (held && !scrolling && event.actionMasked == MotionEvent.ACTION_UP) menu.expand(false)
            clearGesture()
        }
        return handled
    }

    private fun dispatchToPage(event: MotionEvent): Boolean {
        val local = MotionEvent.obtain(event)
        local.offsetLocation(-page.left.toFloat(), -page.top.toFloat())
        return try {
            page.dispatchTouchEvent(local)
        } finally {
            local.recycle()
        }
    }

    private fun contains(
        view: View,
        x: Float,
        y: Float,
    ): Boolean = view.isVisible && x >= view.left && x < view.right && y >= view.top && y < view.bottom

    private fun clearGesture(cancelPage: Boolean = false) {
        if (cancelPage && heldOutsideMenu && scrolling) {
            down?.let {
                val cancel = MotionEvent.obtain(it)
                cancel.action = MotionEvent.ACTION_CANCEL
                dispatchToPage(cancel)
                cancel.recycle()
            }
        }
        down?.recycle()
        down = null
        readingGesture = false
        heldOutsideMenu = false
        scrolling = false
    }

    override fun onDetachedFromWindow() {
        clearGesture(cancelPage = true)
        super.onDetachedFromWindow()
    }
}
