package app.hybridreading

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Native controls stay interactive above WebView on devices that reject Compose overlays. */
internal class PageFindBar(context: Context, private val webView: WebView) : LinearLayout(context) {
    private val searchHandler = Handler(Looper.getMainLooper())
    private val query = EditText(context)
    private val count = TextView(context)
    private val previous = Button(context)
    private val next = Button(context)
    private val close = Button(context)
    private val search = Runnable { searchNow() }
    private var layoutConfiguration: Triple<Float, Int, Int>? = null
    var onOpenChanged: (Boolean) -> Unit = {}

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = context.dp(56)
        setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
        query.apply {
            hint = "Найти на странице"
            contentDescription = "Текст для поиска на странице"
            setSingleLine(true)
            textSize = 16f
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setSelectAllOnFocus(true)
            addTextChangedListener(
                object : TextWatcher {
                    override fun beforeTextChanged(
                        s: CharSequence?,
                        start: Int,
                        count: Int,
                        after: Int,
                    ) = Unit

                    override fun onTextChanged(
                        s: CharSequence?,
                        start: Int,
                        before: Int,
                        count: Int,
                    ) {
                        searchHandler.removeCallbacks(search)
                        updateCount(0, 0)
                        if (visibility == View.VISIBLE && this@PageFindBar.visibility == View.VISIBLE) {
                            searchHandler.postDelayed(search, 180)
                        }
                    }

                    override fun afterTextChanged(s: Editable?) = Unit
                },
            )
            setOnEditorActionListener { _, action, _ ->
                if (action != EditorInfo.IME_ACTION_SEARCH) return@setOnEditorActionListener false
                searchHandler.removeCallbacks(search)
                searchNow()
                true
            }
        }
        count.apply {
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(context.dp(4), 0, context.dp(4), 0)
            accessibilityLiveRegion = View.ACCESSIBILITY_LIVE_REGION_POLITE
        }

        fun setup(
            button: Button,
            caption: String,
            description: String,
            action: () -> Unit,
        ) {
            button.text = caption
            button.textSize = 20f
            button.contentDescription = description
            button.minimumWidth = 0
            button.minWidth = 0
            button.setPadding(0, 0, 0, 0)
            button.setOnClickListener { action() }
        }
        setup(previous, "↑", "Предыдущее совпадение") { webView.findNext(false) }
        setup(next, "↓", "Следующее совпадение") { webView.findNext(true) }
        setup(close, "×", "Закрыть поиск") { close() }
        updateConfiguration(resources.configuration)
        updateCount(0, 0)
        visibility = View.GONE
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateConfiguration(newConfig)
    }

    fun updateConfiguration(config: Configuration) {
        val signature = Triple(config.fontScale, config.densityDpi, config.screenWidthDp)
        if (signature == layoutConfiguration) return
        layoutConfiguration = signature
        arrangeControls(config)
    }

    private fun arrangeControls(config: Configuration) {
        val hadFocus = query.hasFocus()
        listOf(query, count, previous, next, close).forEach { (it.parent as? ViewGroup)?.removeView(it) }
        removeAllViews()
        query.textSize = 16f
        count.textSize = 12f
        listOf(previous, next, close).forEach { it.textSize = 20f }
        setPadding(context.dp(4), context.dp(4), context.dp(4), context.dp(4))
        minimumHeight = context.dp(56)
        if (config.fontScale > 1.3f || config.screenWidthDp < 360) {
            orientation = VERTICAL
            addView(query, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            val controls =
                LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.END or Gravity.CENTER_VERTICAL
                    addView(count, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                    listOf(previous, next, close).forEach { addView(it, LayoutParams(context.dp(48), context.dp(48))) }
                }
            addView(controls, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        } else {
            orientation = HORIZONTAL
            addView(query, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            addView(count, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            listOf(previous, next, close).forEach { addView(it, LayoutParams(context.dp(48), context.dp(48))) }
        }
        if (hadFocus) query.requestFocus()
    }

    fun open() {
        visibility = View.VISIBLE
        webView.setFindListener { active, total, finished ->
            if (finished && visibility == View.VISIBLE) updateCount(active, total)
        }
        onOpenChanged(true)
        query.requestFocus()
        post {
            if (visibility == View.VISIBLE) {
                (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                    .showSoftInput(query, InputMethodManager.SHOW_IMPLICIT)
                searchNow()
            }
        }
    }

    fun close() {
        searchHandler.removeCallbacks(search)
        visibility = View.GONE
        webView.setFindListener(null)
        webView.clearMatches()
        query.clearFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager)
            .hideSoftInputFromWindow(windowToken, 0)
        onOpenChanged(false)
    }

    fun refreshDocument() {
        if (visibility == View.VISIBLE) {
            searchHandler.removeCallbacks(search)
            searchHandler.post(search)
        }
    }

    fun dispose() {
        searchHandler.removeCallbacksAndMessages(null)
        webView.setFindListener(null)
    }

    fun applyAppearance(appearance: AppAppearance) {
        setBackgroundColor(appearance.surfaceColor)
        query.setTextColor(appearance.foregroundColor)
        query.setHintTextColor(appearance.foregroundColor)
        count.setTextColor(appearance.foregroundColor)
        listOf(previous, next, close).forEach { button ->
            button.setTextColor(appearance.foregroundColor)
            button.background =
                GradientDrawable().apply {
                    setColor(appearance.surfaceColor)
                    cornerRadius = context.dp(8).toFloat()
                }
        }
    }

    private fun searchNow() {
        if (visibility != View.VISIBLE) return
        val text = query.text.toString()
        if (text.isEmpty()) {
            webView.clearMatches()
            updateCount(0, 0)
        } else {
            webView.findAllAsync(text)
        }
    }

    private fun updateCount(
        active: Int,
        total: Int,
    ) {
        count.text = if (total == 0) "0/0" else "${active + 1}/$total"
        count.contentDescription = if (total == 0) "Совпадений нет" else "Совпадение ${active + 1} из $total"
        previous.isEnabled = total > 0
        next.isEnabled = total > 0
    }
}
