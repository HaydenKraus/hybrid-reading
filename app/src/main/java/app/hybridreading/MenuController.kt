package app.hybridreading

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.Toast

/** A docked draggable button expands into a ring without changing its saved anchor. */
class MenuController(private val context: Context, private val parent: FrameLayout) {
    private var visualSize = dp(36)
    private var size = dp(48)
    private var peek = dp(16)
    private val root = FrameLayout(context)
    private val disc = View(context)
    private val handler = Handler(Looper.getMainLooper())
    private val hideTask = Runnable { if (!expanded) hide() }

    private data class Action(val id: String, val icon: Int, val caption: String, val click: () -> Unit)

    private data class Item(val id: String, val target: FrameLayout, val icon: ImageButton)

    private var items: List<Item> = emptyList()
    private var main: ImageButton? = null
    private var mainTarget: FrameLayout? = null
    private var handle: View? = null
    private var built = false
    private var disposed = false
    private var appearance = AppAppearance()
    private var options = MenuOptions()
    private var edgeMargin = 0
    private var bottomMargin = 0
    private var leftSide = false
    private var hidden = false
    private var expanded = false
    private var animator: ValueAnimator? = null
    private var dragging = false
    private var moved = false
    private var dragAllowed = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var startEdge = 0
    private var startBottom = 0
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var onHome: () -> Unit = {}
    private var onSites: () -> Unit = {}
    private var onHide: () -> Unit = {}
    private var onHistory: () -> Unit = {}
    private var onReload: () -> Unit = {}
    private var onProtection: () -> Unit = {}
    private var onFind: () -> Unit = {}
    private var onSettings: () -> Unit = {}
    var onExpandedChanged: (Boolean) -> Unit = {}
    private val parentLayoutListener =
        View.OnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (built && (r - l != oldR - oldL || b - t != oldB - oldT)) apply()
        }

    init {
        parent.addOnLayoutChangeListener(parentLayoutListener)
    }

    fun bind(
        onHome: () -> Unit,
        onSites: () -> Unit,
        onHide: () -> Unit,
        onHistory: () -> Unit = {},
        onReload: () -> Unit = {},
        onProtection: () -> Unit = {},
        onFind: () -> Unit = {},
        onSettings: () -> Unit = {},
    ) {
        this.onHome = onHome
        this.onSites = onSites
        this.onHide = onHide
        this.onHistory = onHistory
        this.onReload = onReload
        this.onProtection = onProtection
        this.onFind = onFind
        this.onSettings = onSettings
    }

    fun applyPreferences() {
        val next = MenuPreferences.read(context)
        if (next == options) return
        options = next
        leftSide = next.leftSide
        if (built) {
            items = items.sortedBy { next.order.indexOf(it.id) }
            reveal()
            apply()
            scheduleHide()
        }
    }

    fun applyAppearance(appearance: AppAppearance) {
        if (this.appearance == appearance) return
        this.appearance = appearance
        if (built) updateAppearance()
    }

    fun refreshLayout() {
        if (built) apply()
    }

    fun restore() {
        if (disposed) return
        if (!built) build()
        if (parent.width == 0 || parent.height == 0) {
            parent.post { restore() }
            return
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        options = MenuPreferences.read(context)
        leftSide = options.leftSide
        items = items.sortedBy { options.order.indexOf(it.id) }
        edgeMargin = prefs.getInt("edge", dp(16))
        bottomMargin = prefs.getInt("bottom", dp(24))
        apply()
        scheduleHide()
    }

    fun dispose() {
        disposed = true
        parent.removeOnLayoutChangeListener(parentLayoutListener)
        handler.removeCallbacksAndMessages(null)
        animator?.cancel()
        main?.animate()?.cancel()
        items.forEach { it.target.animate().cancel() }
        parent.removeView(root)
    }

    private fun build() {
        built = true
        root.layoutParams = FrameLayout.LayoutParams(-1, -1)
        root.clipChildren = true
        root.setOnClickListener { setExpanded(false) }
        root.addView(disc)
        val actions =
            listOf(
                Action("home", R.drawable.ic_home, "Главная") { onHome() },
                Action("sites", R.drawable.ic_globe, "Сайты") { onSites() },
                Action("protection", R.drawable.ic_shield, "Защита сайта") { onProtection() },
                Action("find", R.drawable.ic_search, "Найти на странице") { onFind() },
                Action("hide", R.drawable.ic_hide, "Скрыть блок") { onHide() },
                Action("reload", R.drawable.ic_reload, "Перезагрузить") { onReload() },
                Action("settings", R.drawable.ic_settings, "Настройки") { onSettings() },
                Action("history", R.drawable.ic_history, "История") { onHistory() },
            )
        items =
            actions.map { action ->
                val icon = button(action.icon, action.caption)
                icon.tooltipText = action.caption
                val target =
                    target(icon, action.caption) {
                        setExpanded(false)
                        action.click()
                    }
                target.tooltipText = action.caption
                root.addView(target)
                Item(action.id, target, icon)
            }
        main = button(R.drawable.ic_dots, "Меню").apply { setOnTouchListener(DragListener()) }
        mainTarget =
            target(main!!, "Меню") { setExpanded(!expanded) }.apply {
                setOnTouchListener(DragListener())
            }
        root.addView(mainTarget)
        handle =
            View(context).apply {
                contentDescription = "Открыть меню"
                setOnClickListener { setExpanded(true) }
            }
        root.addView(handle)
        parent.addView(root)
        updateAppearance()
        apply()
    }

    private fun target(
        icon: ImageButton,
        description: String,
        click: () -> Unit,
    ): FrameLayout =
        FrameLayout(context).apply {
            layoutParams = FrameLayout.LayoutParams(size, size)
            contentDescription = description
            isFocusable = true
            setOnClickListener { click() }
            icon.setOnClickListener { performClick() }
            icon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(icon, FrameLayout.LayoutParams(visualSize, visualSize, Gravity.CENTER))
        }

    private fun button(
        icon: Int,
        description: String,
    ): ImageButton =
        ImageButton(context).apply {
            setImageResource(icon)
            contentDescription = description
            setPadding(dp(9), dp(9), dp(9), dp(9))
            elevation = dp(1).toFloat()
            layoutParams = FrameLayout.LayoutParams(visualSize, visualSize, Gravity.CENTER)
        }

    private fun updateAppearance() {
        (items.map { it.icon } + listOfNotNull(main)).forEach { button ->
            button.background =
                GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    if (appearance.accents.size > 1) {
                        orientation = GradientDrawable.Orientation.TL_BR
                        colors = appearance.accents.toIntArray()
                    } else {
                        setColor(appearance.accents.first())
                    }
                    setStroke(dp(1), appearance.borderColor)
                }
            button.imageTintList = ColorStateList.valueOf(appearance.accentForegroundColor)
        }
        disc.background =
            GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(appearance.surfaceColor)
                setStroke(dp(1), appearance.borderColor)
            }
    }

    private fun apply() {
        if (!built) return
        val newSize = dp(48)
        if (newSize != size) {
            size = newSize
            visualSize = dp(36)
            peek = dp(16)
            (items.map { it.icon } + listOfNotNull(main)).forEach { icon ->
                icon.layoutParams = FrameLayout.LayoutParams(visualSize, visualSize, Gravity.CENTER)
                icon.setPadding(dp(9), dp(9), dp(9), dp(9))
            }
            updateAppearance()
        }
        edgeMargin = edgeMargin.coerceIn(-(size - peek), (parent.width - size).coerceAtLeast(0))
        bottomMargin = bottomMargin.coerceIn(dp(8), (parent.height - size).coerceAtLeast(dp(8)))
        val anchorX = if (leftSide) edgeMargin + size / 2 else parent.width - edgeMargin - size / 2
        val anchorY = parent.height - bottomMargin - size / 2
        val ring =
            if (expanded) {
                RadialMenuLayout.calculate(parent.width, parent.height, anchorX, anchorY, size, dp(82))
            } else {
                null
            }
        mainTarget?.layoutParams =
            position(
                ring?.center?.left ?: anchorX - size / 2, ring?.center?.top ?: anchorY - size / 2,
            )
        items.forEachIndexed { index, item ->
            val slot = ring?.actions?.get(index)
            item.target.visibility = if (slot != null) View.VISIBLE else View.GONE
            item.icon.visibility = item.target.visibility
            if (slot != null) item.target.layoutParams = position(slot.left, slot.top)
        }
        disc.visibility = if (ring != null) View.VISIBLE else View.GONE
        if (ring != null) {
            val extent = ring.radius + (size + 1) / 2
            disc.layoutParams =
                FrameLayout.LayoutParams(extent * 2, extent * 2).apply {
                    gravity = Gravity.TOP or Gravity.LEFT
                    leftMargin = ring.centerX - extent
                    topMargin = ring.centerY - extent
                }
        }
        handle?.visibility = if (hidden && !expanded) View.VISIBLE else View.GONE
        handle?.layoutParams =
            FrameLayout.LayoutParams(size, size + dp(28)).apply {
                gravity = Gravity.TOP or if (leftSide) Gravity.LEFT else Gravity.RIGHT
                topMargin = anchorY - (size + dp(28)) / 2
            }
        root.isClickable = expanded
        root.requestLayout()
    }

    private fun position(
        left: Int,
        top: Int,
    ) = FrameLayout.LayoutParams(size, size).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        leftMargin = left
        topMargin = top
    }

    private fun setExpanded(value: Boolean) {
        if (expanded == value) return
        animator?.cancel()
        if (value) {
            hidden = false
            if (edgeMargin < 0) edgeMargin = dp(8)
            main?.alpha = 1f
            cancelHide()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.hideSoftInputFromWindow(parent.windowToken, 0)
        }
        expanded = value
        main?.setImageResource(if (value) R.drawable.ic_close else R.drawable.ic_dots)
        main?.contentDescription = if (value) "Закрыть меню" else "Меню"
        main?.tooltipText = main?.contentDescription
        mainTarget?.contentDescription = main?.contentDescription
        mainTarget?.tooltipText = main?.contentDescription
        apply()
        if (value) {
            items.forEach {
                it.target.alpha = 0f
                it.target.animate().alpha(1f).setDuration(140).start()
            }
            handler.postDelayed({
                if (expanded && RadialMenuLayout.calculate(parent.width, parent.height, 0, 0, size, dp(82)) == null) {
                    Toast.makeText(
                        context,
                        "Для меню нужно больше места. " +
                            "Скройте клавиатуру или разверните окно.",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }, 350)
        } else {
            scheduleHide()
        }
        onExpandedChanged(value)
    }

    internal fun expand(value: Boolean) = setExpanded(value)

    internal fun isExpanded(): Boolean = expanded

    internal fun isHidden(): Boolean = hidden

    internal fun hide() {
        val accessibility = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        if (hidden || expanded || options.hideDelayMillis == 0L || root.findFocus() != null ||
            accessibility?.isTouchExplorationEnabled == true || mainTarget?.isAccessibilityFocused == true
        ) {
            return
        }
        hidden = true
        slideTo(-(size - peek))
        main?.animate()?.alpha(0.75f)?.setDuration(260)?.start()
    }

    internal fun reveal() {
        if (!hidden) return
        hidden = false
        slideTo(dp(8))
        main?.animate()?.alpha(1f)?.setDuration(200)?.start()
    }

    private fun slideTo(target: Int) {
        animator?.cancel()
        animator =
            ValueAnimator.ofInt(edgeMargin, target).apply {
                duration = 260
                interpolator = DecelerateInterpolator()
                addUpdateListener {
                    edgeMargin = it.animatedValue as Int
                    apply()
                }
                start()
            }
    }

    private fun scheduleHide() {
        cancelHide()
        if (hidden || expanded || options.hideDelayMillis == 0L) return
        val accessibility = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        if (accessibility?.isTouchExplorationEnabled == true) return
        val delay =
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                accessibility?.getRecommendedTimeoutMillis(
                    options.hideDelayMillis.toInt(), AccessibilityManager.FLAG_CONTENT_CONTROLS,
                )?.toLong() ?: options.hideDelayMillis
            } else {
                options.hideDelayMillis
            }
        handler.postDelayed(hideTask, delay)
    }

    private fun cancelHide() = handler.removeCallbacks(hideTask)

    private fun save() {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean("left", leftSide).putInt("edge", if (hidden) dp(8) else edgeMargin)
            .putInt("bottom", bottomMargin).apply()
    }

    @SuppressLint("ClickableViewAccessibility")
    private inner class DragListener : View.OnTouchListener {
        override fun onTouch(
            view: View,
            event: MotionEvent,
        ): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelHide()
                    downRawX = event.rawX
                    downRawY = event.rawY
                    dragging = false
                    moved = false
                    dragAllowed = !expanded
                    startEdge = edgeMargin
                    startBottom = bottomMargin
                    if (hidden) reveal()
                    parent.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop) moved = true
                    if (dragAllowed && !options.locked && !dragging && moved) dragging = true
                    if (dragging) {
                        edgeMargin = startEdge + dx.toInt() * if (leftSide) 1 else -1
                        bottomMargin = startBottom - dy.toInt()
                        apply()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        val leftPx = if (leftSide) edgeMargin else parent.width - size - edgeMargin
                        leftSide = leftPx + size / 2 < parent.width / 2
                        edgeMargin = if (leftSide) leftPx else parent.width - size - leftPx
                        if (edgeMargin < dp(40) && options.hideDelayMillis != 0L) {
                            hidden = true
                            slideTo(-(size - peek))
                            main?.animate()?.alpha(0.75f)?.setDuration(260)?.start()
                        } else {
                            slideTo(dp(8))
                            scheduleHide()
                        }
                        apply()
                        save()
                    } else if (event.actionMasked == MotionEvent.ACTION_UP && !moved) {
                        view.performClick()
                    }
                    dragging = false
                    parent.requestDisallowInterceptTouchEvent(false)
                }
            }
            return true
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val PREFS = "menu_button_v2"
    }
}
