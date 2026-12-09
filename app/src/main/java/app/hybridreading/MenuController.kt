package app.hybridreading

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Кнопка меню: перетаскивание, прилипание к краю, уход за край и столбик подписанных действий.
 *
 * Поведение:
 * - кнопку можно тянуть, после отпускания она прилипает к ближнему краю;
 * - через несколько секунд бездействия прячется за край, оставляя видимую полоску;
 * - касание полоски возвращает кнопку и раскрывает действия;
 * - подписи всегда обращены к центру экрана.
 *
 * Позиция задаётся отступами от краёв (gravity + margin), а не координатами: так кнопка
 * остаётся на месте при повороте экрана и изменении размера окна, а спрятать её можно
 * отрицательным отступом — контейнер обрезает лишнее.
 */
class MenuController(
    private val context: Context,
    private val parent: FrameLayout,
) {
    private var visualSize = dp(BUTTON_DP)
    private var size = dp(TOUCH_DP)
    private var row = dp(ROW_DP)
    private var peek = dp(PEEK_DP)
    private var gap = dp(6)
    private var handleWidth = dp(HANDLE_DP)
    private var handleHeight = size + dp(28)

    private val root = FrameLayout(context)
    private val actionList = FrameLayout(context)
    private val actionScroll = ScrollView(context)
    private val handler = Handler(Looper.getMainLooper())

    private data class Action(
        val id: String,
        val icon: Int,
        val caption: String,
        val onClick: () -> Unit,
    )

    private class Row(
        val id: String,
        val view: LinearLayout,
        val params: FrameLayout.LayoutParams,
        val icon: ImageButton,
        val caption: TextView,
        val iconContainer: FrameLayout,
    )

    private var rows: List<Row> = emptyList()
    private var mainParams: FrameLayout.LayoutParams? = null
    private var main: ImageButton? = null
    private var mainContainer: FrameLayout? = null
    private var handle: View? = null
    private var handleParams: FrameLayout.LayoutParams? = null
    private var built = false
    private var appearance = AppAppearance()

    private var onHome: () -> Unit = {}
    private var onSites: () -> Unit = {}
    private var onHide: () -> Unit = {}
    private var onBookmark: () -> Unit = {}
    private var onHistory: () -> Unit = {}
    private var onReload: () -> Unit = {}
    private var onProtection: () -> Unit = {}
    private var onFind: () -> Unit = {}
    private var options = MenuOptions()
    private var bookmarked = false

    /** Отступ кнопки от ближнего края (справа или слева) и от низа экрана. */
    private var edgeMargin = 0
    private var bottomMargin = 0
    private var leftSide = false
    private var hidden = false
    private var expanded = false

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downRawX = 0f
    private var downRawY = 0f
    private var startEdge = 0
    private var startBottom = 0
    private var dragging = false
    private var moved = false
    private var animator: ValueAnimator? = null

    private val hideTask = Runnable { if (!expanded) hide() }

    private val parentLayoutListener =
        View.OnLayoutChangeListener { _, l, t, r, b, oldL, oldT, oldR, oldB ->
            if (built && (r - l != oldR - oldL || b - t != oldB - oldT)) apply()
        }

    init {
        parent.addOnLayoutChangeListener(parentLayoutListener)
    }

    fun refreshLayout() {
        if (built) apply()
    }

    fun bind(
        onHome: () -> Unit,
        onSites: () -> Unit,
        onHide: () -> Unit,
        onBookmark: () -> Unit = {},
        onHistory: () -> Unit = {},
        onReload: () -> Unit = {},
        onProtection: () -> Unit = {},
        onFind: () -> Unit = {},
    ) {
        this.onHome = onHome
        this.onSites = onSites
        this.onHide = onHide
        this.onBookmark = onBookmark
        this.onHistory = onHistory
        this.onReload = onReload
        this.onProtection = onProtection
        this.onFind = onFind
    }

    fun applyPreferences() {
        val next = MenuPreferences.read(context)
        if (options == next) return
        val sideChanged = leftSide != next.leftSide
        options = next
        leftSide = next.leftSide
        if (built) {
            rows = rows.sortedBy { next.order.indexOf(it.id) }
            if (sideChanged || next.hideDelayMillis == 0L) reveal()
            apply()
            scheduleHide()
        }
    }

    fun setBookmarked(value: Boolean) {
        if (bookmarked == value) return
        bookmarked = value
        updateBookmark()
    }

    fun dispose() {
        parent.removeOnLayoutChangeListener(parentLayoutListener)
        cancelHide()
        animator?.cancel()
        main?.animate()?.cancel()
        rows.forEach { it.view.animate().cancel() }
        parent.removeView(root)
    }

    private fun updateBookmark() {
        val bookmark = rows.firstOrNull { it.id == "bookmark" } ?: return
        val caption = if (bookmarked) "Убрать закладку" else "Добавить закладку"
        bookmark.caption.text = caption
        bookmark.icon.contentDescription = caption
        bookmark.view.contentDescription = caption
        bookmark.icon.setImageResource(if (bookmarked) R.drawable.ic_star_filled else R.drawable.ic_star)
    }

    /** Меняем только оформление существующих View, сохраняя положение и состояние меню. */
    fun applyAppearance(appearance: AppAppearance) {
        if (this.appearance == appearance) return
        this.appearance = appearance
        if (built) updateAppearance()
    }

    private fun updateAppearance() {
        rows.forEach { item ->
            styleButton(item.icon)
            item.caption.setTextColor(appearance.foregroundColor)
            item.caption.background =
                GradientDrawable().apply {
                    cornerRadius = dp(6).toFloat()
                    setColor(appearance.surfaceColor)
                    setStroke(dp(1), appearance.borderColor)
                }
        }
        main?.let { styleButton(it) }
    }

    private fun build() {
        built = true
        root.layoutParams =
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
            )
        root.isClickable = false
        root.clipChildren = true
        actionScroll.isVerticalScrollBarEnabled = false
        actionScroll.addView(actionList)
        root.addView(actionScroll)

        val list =
            listOf(
                Action("home", R.drawable.ic_home, "Главная") {
                    collapse()
                    onHome()
                },
                Action("sites", R.drawable.ic_globe, "Сайты") {
                    collapse()
                    onSites()
                },
                Action("protection", R.drawable.ic_shield, "Защита сайта") {
                    collapse()
                    onProtection()
                },
                Action("find", R.drawable.ic_search, "Найти на странице") {
                    collapse()
                    onFind()
                },
                Action("hide", R.drawable.ic_hide, "Скрыть блок") {
                    collapse()
                    onHide()
                },
                Action("reload", R.drawable.ic_reload, "Перезагрузить") {
                    collapse()
                    onReload()
                },
                Action("bookmark", R.drawable.ic_star, "Добавить закладку") {
                    collapse()
                    onBookmark()
                },
                Action("history", R.drawable.ic_history, "История") {
                    collapse()
                    onHistory()
                },
            )

        val builtRows = ArrayList<Row>()
        list.forEach { action ->
            val caption =
                TextView(context).apply {
                    text = action.caption
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(dp(10), dp(3), dp(10), dp(3))
                }
            val icon =
                actionButton(action.icon, action.caption).apply {
                    setOnClickListener { action.onClick() }
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                }
            val iconContainer =
                FrameLayout(context).apply {
                    layoutParams = LinearLayout.LayoutParams(size, size)
                    addView(icon, FrameLayout.LayoutParams(visualSize, visualSize, Gravity.CENTER))
                }
            val rowView =
                LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    contentDescription = action.caption
                    isFocusable = true
                    setOnClickListener { action.onClick() }
                    addView(iconContainer)
                    addView(caption)
                }
            caption.setOnClickListener { rowView.performClick() }
            caption.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            val params = FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, row)
            actionList.addView(rowView, params)
            builtRows += Row(action.id, rowView, params, icon, caption, iconContainer)
        }
        rows = builtRows.sortedBy { options.order.indexOf(it.id) }
        updateBookmark()

        val menuButton =
            actionButton(R.drawable.ic_dots, "Меню").apply {
                elevation = dp(2).toFloat()
                setOnTouchListener(DragListener())
                setOnClickListener { mainContainer?.performClick() }
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        val buttonContainer =
            FrameLayout(context).apply {
                contentDescription = "Меню"
                isFocusable = true
                setOnClickListener {
                    reveal()
                    setExpanded(!expanded)
                }
                setOnTouchListener(DragListener())
                addView(menuButton, FrameLayout.LayoutParams(visualSize, visualSize, Gravity.CENTER))
            }
        mainParams = FrameLayout.LayoutParams(size, size)
        root.addView(buttonContainer, mainParams)
        mainContainer = buttonContainer
        main = menuButton

        // Широкая невидимая зона у края: спрятанную кнопку проще достать.
        val touch =
            View(context).apply {
                isClickable = true
                visibility = View.GONE
                setOnClickListener {
                    reveal()
                    setExpanded(true)
                }
            }
        handleParams = FrameLayout.LayoutParams(handleWidth, handleHeight)
        root.addView(touch, handleParams)
        handle = touch

        updateAppearance()
        parent.addView(root)
        setExpanded(false)
    }

    /** Первое размещение: сохранённое место или правый нижний угол. */
    fun restore() {
        if (!built) build()
        if (parent.width == 0 || parent.height == 0) {
            parent.post { restore() }
            return
        }
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        options = MenuPreferences.read(context)
        leftSide = options.leftSide
        rows = rows.sortedBy { options.order.indexOf(it.id) }
        edgeMargin = prefs.getInt(KEY_EDGE, dp(16))
        bottomMargin = prefs.getInt(KEY_BOTTOM, dp(24))
        apply()
        scheduleHide()
    }

    /** Расставляет кнопку и подписи по текущим отступам. */
    private fun apply() {
        val newSize = dp(TOUCH_DP)
        if (size != newSize) {
            size = newSize
            visualSize = dp(BUTTON_DP)
            row = dp(ROW_DP)
            peek = dp(PEEK_DP)
            gap = dp(6)
            handleWidth = dp(HANDLE_DP)
            handleHeight = size + dp(28)
            mainParams?.let {
                it.width = size
                it.height = size
            }
            main?.layoutParams = FrameLayout.LayoutParams(visualSize, visualSize, Gravity.CENTER)
            handleParams?.let {
                it.width = handleWidth
                it.height = handleHeight
            }
            rows.forEach { item ->
                item.params.height = row
                item.iconContainer.layoutParams = LinearLayout.LayoutParams(size, size)
                item.icon.layoutParams = FrameLayout.LayoutParams(visualSize, visualSize, Gravity.CENTER)
                item.icon.setPadding(dp(9), dp(9), dp(9), dp(9))
            }
            updateAppearance()
        }
        rows.forEach { it.caption.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f) }
        val maxEdge = (parent.width - size).coerceAtLeast(0)
        edgeMargin = edgeMargin.coerceIn(-(size - peek), maxEdge)
        bottomMargin = bottomMargin.coerceIn(dp(8), (parent.height - size).coerceAtLeast(dp(8)))

        mainParams?.let { params ->
            params.gravity = Gravity.BOTTOM or if (leftSide) Gravity.START else Gravity.END
            params.leftMargin = if (leftSide) edgeMargin else 0
            params.rightMargin = if (leftSide) 0 else edgeMargin
            params.bottomMargin = bottomMargin
            mainContainer?.layoutParams = params
        }

        orientRows()
        // На низком экране действия прокручиваются, не выталкивая кнопку за край.
        val stackHeight = rows.size * row
        val roomAbove = (parent.height - bottomMargin - size - gap).coerceAtLeast(0)
        val roomBelow = (bottomMargin - gap).coerceAtLeast(0)
        val openDown = roomAbove < stackHeight && roomBelow > roomAbove
        val listHeight = minOf(stackHeight, if (openDown) roomBelow else roomAbove)
        actionScroll.layoutParams =
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, listHeight).apply {
                gravity = Gravity.BOTTOM or if (leftSide) Gravity.START else Gravity.END
                bottomMargin =
                    if (openDown) {
                        this@MenuController.bottomMargin - gap - listHeight
                    } else {
                        this@MenuController.bottomMargin + size + gap
                    }
                leftMargin = if (leftSide) size + gap else 0
                rightMargin = if (leftSide) 0 else size + gap
            }

        handleParams?.let { params ->
            params.gravity = Gravity.BOTTOM or if (leftSide) Gravity.START else Gravity.END
            params.leftMargin = if (leftSide) 0 else 0
            params.rightMargin = 0
            params.bottomMargin = bottomMargin - (handleHeight - size) / 2
            handle?.layoutParams = params
            handle?.visibility = if (hidden) View.VISIBLE else View.GONE
        }
        rows.forEachIndexed { index, item ->
            item.caption.maxWidth = (parent.width - size * 2 - gap).coerceAtLeast(dp(48))
            val params = item.params
            params.gravity = Gravity.TOP or if (leftSide) Gravity.START else Gravity.END
            params.topMargin = index * row
            item.view.layoutParams = params
        }
        root.requestLayout()
    }

    /** Иконка всегда рядом с кнопкой: справа от неё подпись левее иконки, слева — наоборот. */
    private fun orientRows() {
        rows.forEach { item ->
            val rowView = item.view
            if (rowView.childCount < 2) return@forEach
            val first = rowView.getChildAt(0)
            val second = rowView.getChildAt(1)
            val iconFirst = first === item.iconContainer
            if (iconFirst != leftSide) {
                rowView.removeAllViews()
                rowView.addView(second)
                rowView.addView(first)
            }
        }
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        actionScroll.visibility = if (value) View.VISIBLE else View.GONE
        rows.forEach { item ->
            item.view.visibility = if (value) View.VISIBLE else View.GONE
            item.icon.visibility = if (value) View.VISIBLE else View.GONE
            for (i in 0 until item.view.childCount) {
                item.view.getChildAt(i).visibility = if (value) View.VISIBLE else View.GONE
            }
        }
        if (value) {
            cancelHide()
            rows.forEach { item ->
                item.view.alpha = 0f
                item.view.animate().alpha(1f).setDuration(140).start()
            }
        } else {
            scheduleHide()
        }
    }

    private fun collapse() = setExpanded(false)

    /** Раскрыть/свернуть список действий (в приложении — по нажатию кнопки). */
    internal fun expand(value: Boolean) = setExpanded(value)

    internal fun isExpanded(): Boolean = expanded

    internal fun isHidden(): Boolean = hidden

    /** Уводит кнопку за ближний край: остаётся видимой полоска [PEEK_DP]. */
    internal fun hide() {
        val accessibility = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
        if (hidden || expanded || options.hideDelayMillis == 0L || root.findFocus() != null ||
            accessibility?.isTouchExplorationEnabled == true || mainContainer?.isAccessibilityFocused == true
        ) {
            return
        }
        hidden = true
        slideTo(-(size - peek))
        main?.animate()?.alpha(0.75f)?.setDuration(260)?.start()
    }

    /** Возвращает кнопку из-за края. */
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
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_LEFT, leftSide)
            .putInt(KEY_EDGE, if (hidden) dp(8) else edgeMargin)
            .putInt(KEY_BOTTOM, bottomMargin)
            .apply()
    }

    /** Статический фон: один цвет или градиент из двух/трёх цветов, без постоянной анимации. */
    private fun buttonBackground(): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(8).toFloat()
            if (appearance.accents.size > 1) {
                orientation = GradientDrawable.Orientation.TL_BR
                colors = appearance.accents.toIntArray()
            } else {
                setColor(appearance.accents.first())
            }
            setStroke(dp(1), appearance.borderColor)
        }

    private fun styleButton(button: ImageButton) {
        button.background = buttonBackground()
        button.imageTintList = ColorStateList.valueOf(appearance.accentForegroundColor)
    }

    private fun actionButton(
        icon: Int,
        description: String,
    ): ImageButton =
        ImageButton(context).apply {
            setImageResource(icon)
            contentDescription = description
            val pad = dp(9)
            setPadding(pad, pad, pad, pad)
            elevation = dp(1).toFloat()
            layoutParams = FrameLayout.LayoutParams(visualSize, visualSize)
        }

    /** Нажатие, перетаскивание, прилипание к краю. */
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
                    startEdge = edgeMargin
                    startBottom = bottomMargin
                    if (hidden) reveal()
                    view.animate().scaleX(0.96f).scaleY(0.96f).setDuration(100).start()
                    parent.requestDisallowInterceptTouchEvent(true)
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop) moved = true
                    if (!options.locked && !dragging &&
                        (kotlin.math.abs(dx) > slop || kotlin.math.abs(dy) > slop)
                    ) {
                        dragging = true
                        if (expanded) collapse()
                        view.animate().scaleX(1.02f).scaleY(1.02f).setDuration(100).start()
                    }
                    if (dragging) {
                        // Слева отступ растёт вправо, справа — наоборот.
                        edgeMargin = startEdge + dx.toInt() * if (leftSide) 1 else -1
                        bottomMargin = startBottom - dy.toInt()
                        apply()
                    }
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    if (dragging) {
                        // Пересчитываем отступ уже в системе нового края.
                        val leftPx = if (leftSide) edgeMargin else parent.width - size - edgeMargin
                        leftSide = leftPx + size / 2 < parent.width / 2
                        edgeMargin = if (leftSide) leftPx else parent.width - size - leftPx
                        if (edgeMargin < dp(SNAP_HIDE_DP)) {
                            // Подвели к краю — убираем за край, оставляя полоску.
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
                }
            }
            return true
        }
    }

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()

    companion object {
        private const val BUTTON_DP = 36
        private const val TOUCH_DP = 48
        private const val ROW_DP = 50
        private const val PEEK_DP = 16
        private const val HANDLE_DP = 48
        private const val SNAP_HIDE_DP = 40
        private const val PREFS = "menu_button_v2"
        private const val KEY_LEFT = "left"
        private const val KEY_EDGE = "edge"
        private const val KEY_BOTTOM = "bottom"
    }
}
