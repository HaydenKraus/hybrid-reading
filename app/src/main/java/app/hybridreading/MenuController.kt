package app.hybridreading

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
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
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.edit
import androidx.core.graphics.drawable.toDrawable

/** A docked draggable button opens two inward arcs without changing its saved anchor. */
class MenuController(private val context: Context, private val parent: FrameLayout) {
    private var visualSize = dp(48)
    private var actionWidth = dp(100)
    private var actionHeight = dp(76)

    private data class MetricsKey(
        val width: Int,
        val height: Int,
        val density: Int,
        val fontScale: Float,
        val fontWeight: Int,
    )

    private var metricsKey: MetricsKey? = null
    private var size = dp(48)
    private var peek = dp(16)
    private val shade = android.graphics.Color.BLACK.toDrawable().apply { alpha = 0 }
    private val root = FrameLayout(context)
    private val handler = Handler(Looper.getMainLooper())
    private val hideTask = Runnable { if (!expanded) hide() }

    private data class Action(val id: String, val icon: Int, val caption: String, val click: () -> Unit)

    private data class Item(val id: String, val target: FrameLayout, val icon: ImageButton, val caption: TextView)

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
    private var transition: ValueAnimator? = null
    private var closing = false
    private var activeLayout: RadialMenuLayout.Layout? = null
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
        cancelTransition()
        main?.animate()?.cancel()
        items.forEach { it.target.animate().cancel() }
        parent.removeView(root)
    }

    private fun build() {
        built = true
        root.layoutParams = FrameLayout.LayoutParams(-1, -1)
        root.clipChildren = true
        root.setOnClickListener { setExpanded(false) }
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
                        if (!expanded || transition != null) return@target
                        setExpanded(false)
                        action.click()
                    }
                target.tooltipText = action.caption
                val caption =
                    TextView(context).apply {
                        text =
                            when (action.id) {
                                "protection" -> "Защита"
                                "find" -> "Поиск"
                                "reload" -> "Обновить"
                                else -> action.caption
                            }
                        gravity = Gravity.CENTER
                        includeFontPadding = false
                        maxLines = 2
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        setPadding(dp(4), 0, dp(4), 0)
                    }
                target.addView(caption)
                root.addView(target)
                Item(action.id, target, icon, caption)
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
            setPadding(dp(12), dp(12), dp(12), dp(12))
            elevation = dp(1).toFloat()
            layoutParams = FrameLayout.LayoutParams(visualSize, visualSize, Gravity.CENTER)
        }

    private fun updateAppearance() {
        val tint = ColorStateList.valueOf(appearance.accentForegroundColor)
        (items.map { it.icon } + listOfNotNull(main)).forEach { button ->
            button.background = appearance.buttonBackground(context.resources.displayMetrics.density, icon = true)
            button.imageTintList = tint
        }
        val strokeWidth = dp(1).coerceAtLeast(1)
        items.forEach { item ->
            item.caption.setTextColor(appearance.foregroundColor)
            item.caption.background =
                GradientDrawable().apply {
                    cornerRadius = dp(4).toFloat()
                    setColor(appearance.background)
                    setStroke(strokeWidth, appearance.borderColor)
                }
        }
    }

    private fun updateActionMetrics() {
        val config = context.resources.configuration
        val fontWeight = if (android.os.Build.VERSION.SDK_INT >= 31) config.fontWeightAdjustment else 0
        val nextKey = MetricsKey(parent.width, parent.height, config.densityDpi, config.fontScale, fontWeight)
        if (metricsKey == nextKey) return
        metricsKey = nextKey
        val compact = parent.height < dp(420)
        val textSize = if (compact) 11f else 12f
        items.forEach { it.caption.textSize = textSize }
        val availableWidth = ((parent.width - size - dp(32)) / 2).coerceAtLeast(size)
        val fullLabelWidth =
            items.maxOfOrNull {
                kotlin.math.ceil(it.caption.paint.measureText(it.caption.text.toString())).toInt() + dp(8)
            } ?: dp(100)
        actionWidth = (if (compact) maxOf(dp(88), fullLabelWidth) else dp(100)).coerceAtMost(availableWidth)
        var captionHeight = 0
        items.forEach { item ->
            item.caption.maxWidth = actionWidth
            item.caption.measure(
                View.MeasureSpec.makeMeasureSpec(actionWidth, View.MeasureSpec.AT_MOST),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            )
            captionHeight = maxOf(captionHeight, item.caption.measuredHeight)
            item.caption.layoutParams =
                FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
                    topMargin = visualSize + dp(2)
                }
            item.icon.layoutParams =
                FrameLayout.LayoutParams(visualSize, visualSize, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        }
        actionHeight = maxOf(size, visualSize + dp(2) + captionHeight)
    }

    private fun layoutMenu(
        anchorX: Int,
        anchorY: Int,
    ) = RadialMenuLayout.calculate(
        parent.width, parent.height, anchorX, anchorY, size, dp(184), leftSide, actionWidth, actionHeight,
    )

    private fun apply(cancelAnimation: Boolean = true) {
        if (!built) return
        val wasClosing = closing
        if (cancelAnimation) cancelTransition()
        val newSize = dp(48)
        if (newSize != size) {
            size = newSize
            visualSize = dp(48)
            peek = dp(16)
            (items.map { it.icon } + listOfNotNull(main)).forEach { icon ->
                icon.layoutParams = FrameLayout.LayoutParams(visualSize, visualSize, Gravity.CENTER)
                icon.setPadding(dp(12), dp(12), dp(12), dp(12))
            }
            updateAppearance()
        }
        updateActionMetrics()
        edgeMargin = edgeMargin.coerceIn(-(size - peek), (parent.width - size).coerceAtLeast(0))
        bottomMargin = bottomMargin.coerceIn(dp(8), (parent.height - size).coerceAtLeast(dp(8)))
        val anchorX = if (leftSide) edgeMargin + size / 2 else parent.width - edgeMargin - size / 2
        val anchorY = parent.height - bottomMargin - size / 2
        val ring =
            if (expanded || closing) {
                layoutMenu(anchorX, anchorY)
            } else {
                null
            }
        activeLayout = ring
        if (expanded && ring == null) {
            setExpanded(false)
            return
        }
        mainTarget?.layoutParams =
            position(
                ring?.center?.left ?: anchorX - size / 2, ring?.center?.top ?: anchorY - size / 2,
            )
        items.forEachIndexed { index, item ->
            val slot = ring?.actions?.get(index)
            item.target.visibility = if (slot != null) View.VISIBLE else View.GONE
            item.icon.visibility = item.target.visibility
            item.target.isEnabled = expanded && slot != null
            item.icon.isEnabled = item.target.isEnabled
            item.target.importantForAccessibility =
                if (expanded) {
                    View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
                } else {
                    View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
            if (slot != null) item.target.layoutParams = position(slot.left, slot.top, slot.width, slot.height)
        }
        handle?.visibility = if (hidden && !expanded) View.VISIBLE else View.GONE
        handle?.layoutParams =
            position(
                left = if (leftSide) 0 else parent.width - size,
                top = anchorY - (size + dp(28)) / 2,
                height = size + dp(28),
            )
        if ((!expanded && !closing) || cancelAnimation || !ValueAnimator.areAnimatorsEnabled()) {
            shade.alpha = if (expanded) 102 else 0
        }
        root.background = if (expanded || closing) shade else null
        root.isClickable = expanded || closing
        root.requestLayout()
        if (cancelAnimation && wasClosing && !expanded) scheduleHide()
    }

    private fun position(
        left: Int,
        top: Int,
        width: Int = size,
        height: Int = size,
    ) = FrameLayout.LayoutParams(width, height).apply {
        // Drag and hit testing use physical coordinates measured from the left edge.
        gravity = Gravity.TOP or Gravity.getAbsoluteGravity(Gravity.START, View.LAYOUT_DIRECTION_LTR)
        leftMargin = left
        topMargin = top
    }

    private fun setExpanded(value: Boolean) {
        if (disposed || expanded == value) return
        animator?.cancel()
        cancelTransition()
        if (value) {
            hidden = false
            if (edgeMargin < 0) edgeMargin = dp(8)
            main?.alpha = 1f
            cancelHide()
            (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
                ?.hideSoftInputFromWindow(parent.windowToken, 0)
        }
        if (value) {
            val anchorX = if (leftSide) edgeMargin + size / 2 else parent.width - edgeMargin - size / 2
            val anchorY = parent.height - bottomMargin - size / 2
            updateActionMetrics()
            val layout = layoutMenu(anchorX, anchorY)
            if (layout == null) {
                Toast.makeText(
                    context,
                    "Для меню нужно больше места. Скройте клавиатуру или разверните окно.",
                    Toast.LENGTH_SHORT,
                ).show()
                apply()
                scheduleHide()
                return
            }
        }
        closing = !value && activeLayout != null && ValueAnimator.areAnimatorsEnabled()
        expanded = value
        main?.setImageResource(if (value) R.drawable.ic_close else R.drawable.ic_dots)
        main?.contentDescription = if (value) "Закрыть меню" else "Меню"
        main?.tooltipText = main?.contentDescription
        mainTarget?.contentDescription = main?.contentDescription
        mainTarget?.tooltipText = main?.contentDescription
        apply(false)
        if (ValueAnimator.areAnimatorsEnabled() && activeLayout != null) animateActions(value) else scheduleHide()
        onExpandedChanged(value)
    }

    private fun cancelTransition() {
        transition?.removeAllListeners()
        transition?.removeAllUpdateListeners()
        transition?.cancel()
        transition = null
        closing = false
        items.forEach { item ->
            item.target.apply {
                translationX = 0f
                translationY = 0f
                scaleX = 1f
                scaleY = 1f
                alpha = 1f
            }
        }
    }

    private fun animateActions(opening: Boolean) {
        val layout = activeLayout ?: return
        items.forEach { item ->
            item.target.isEnabled = false
            item.icon.isEnabled = false
            item.target.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        }
        val travel = if (opening) 210L else 150L
        val stagger = if (opening) 16L else 10L
        val total = travel + stagger * (items.size - 1)

        fun frame(elapsed: Float) {
            val fraction = (elapsed / total).coerceIn(0f, 1f)
            shade.alpha = (102 * if (opening) fraction else 1f - fraction).toInt()
            items.forEachIndexed { index, item ->
                val order = if (opening) index else items.lastIndex - index
                val progress = ((elapsed - order * stagger) / travel).coerceIn(0f, 1f)
                val eased = 1f - (1f - progress) * (1f - progress)
                val spread = if (opening) eased else 1f - eased
                val slot = layout.actions[index]
                item.target.apply {
                    translationX =
                        if (spread == 1f) 0f else (layout.centerX - slot.left - slot.width / 2) * (1f - spread)
                    translationY =
                        if (spread == 1f) 0f else (layout.centerY - slot.top - visualSize / 2) * (1f - spread)
                    scaleX = 0.35f + 0.65f * spread
                    scaleY = scaleX
                    alpha = spread
                }
            }
        }
        frame(0f)
        transition =
            ValueAnimator.ofFloat(0f, total.toFloat()).apply {
                duration = total
                interpolator = android.view.animation.LinearInterpolator()
                addUpdateListener { frame(it.animatedValue as Float) }
                addListener(
                    object : AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: Animator) {
                            cancelTransition()
                            apply(false)
                            if (!expanded) scheduleHide()
                        }
                    },
                )
                start()
            }
    }

    internal fun expand(value: Boolean) = setExpanded(value)

    internal fun isExpanded(): Boolean = expanded

    internal fun isHidden(): Boolean = hidden

    /** The reading gesture wins immediately over both the timer and a running menu animation. */
    internal fun onPageScroll() {
        if (disposed || !built) return
        val accessibility = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        if (accessibility?.isTouchExplorationEnabled == true ||
            mainTarget?.isAccessibilityFocused == true
        ) {
            return
        }
        cancelHide()
        animator?.cancel()
        cancelTransition()
        main?.animate()?.cancel()
        val changed = expanded
        expanded = false
        hidden = true
        edgeMargin = -(size - peek)
        main?.setImageResource(R.drawable.ic_dots)
        main?.contentDescription = "Меню"
        main?.tooltipText = "Меню"
        main?.alpha = 0.75f
        mainTarget?.contentDescription = "Меню"
        mainTarget?.tooltipText = "Меню"
        apply(false)
        if (changed) onExpandedChanged(false)
    }

    /** Hit-test only actual controls, including captions and animated positions, never the clear overlay. */
    internal fun isControlAt(
        x: Float,
        y: Float,
    ): Boolean {
        fun contains(view: View): Boolean {
            if (view.visibility != View.VISIBLE || view.alpha <= 0f) return false
            val params = view.layoutParams as FrameLayout.LayoutParams
            val width = params.width.toFloat()
            val height = params.height.toFloat()
            val left = params.leftMargin.toFloat()
            val top = params.topMargin.toFloat()
            val scaledLeft = left + view.translationX + width * (1f - view.scaleX) / 2
            val scaledTop = top + view.translationY + height * (1f - view.scaleY) / 2
            return x >= scaledLeft && x < scaledLeft + width * view.scaleX &&
                y >= scaledTop && y < scaledTop + height * view.scaleY
        }
        if (!expanded && !closing) {
            return mainTarget?.let { contains(it) } == true || handle?.let { contains(it) } == true
        }
        return items.any { contains(it.target) } || mainTarget?.let { contains(it) } == true ||
            handle?.let { contains(it) } == true
    }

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
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putBoolean("left", leftSide)
            putInt("edge", if (hidden) dp(8) else edgeMargin)
            putInt("bottom", bottomMargin)
        }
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
