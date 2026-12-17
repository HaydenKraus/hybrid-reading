package app.hybridreading

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast

/** Native address controls remain above the WebView on devices where Compose overlays do not. */
internal class BrowserBar(
    context: Context,
    private val page: WebView?,
    private val onAdd: (String, String) -> Unit,
) : LinearLayout(context) {
    constructor(context: Context) : this(context, null, { _, _ -> })

    private val address =
        EditText(context).apply {
            hint = "Поиск или адрес"
            contentDescription = "Поиск или адрес страницы"
            textSize = 14f
            setSingleLine()
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            imeOptions = EditorInfo.IME_ACTION_GO or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_GO) {
                    navigate()
                    true
                } else {
                    false
                }
            }
        }
    private val buttons = mutableListOf<Button>()
    private var appearanceKey: Triple<AppAppearance, Float, Int>? = null

    init {
        orientation = VERTICAL
        val inset = (8 * resources.displayMetrics.density).toInt()
        setPadding(inset, 0, inset, 0)
        addView(
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                addView(address, LayoutParams(0, -2, 1f))
                addView(action("Открыть") { navigate() }, actionParams(-2))
            },
            LayoutParams(-1, -2),
        )
        addView(
            LinearLayout(context).apply {
                addView(
                    action("Копировать адрес") {
                        currentAddress()?.let { url ->
                            context.getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("Адрес страницы", url))
                            Toast.makeText(context, "Адрес скопирован", Toast.LENGTH_SHORT).show()
                        }
                    },
                    actionParams(0, 1f),
                )
                addView(
                    action("Добавить в сайты") {
                        currentAddress()?.let { onAdd(it, page?.title.orEmpty()) }
                    },
                    actionParams(0, 1f),
                )
            },
            LayoutParams(-1, -2),
        )
    }

    private fun actionParams(
        width: Int,
        weight: Float = 0f,
    ) = LayoutParams(width, -2, weight).apply {
        val gap = (2 * resources.displayMetrics.density).toInt()
        setMargins(gap, gap, gap, gap)
    }

    private fun action(
        label: String,
        click: () -> Unit,
    ): Button =
        Button(context).apply {
            text = label
            textSize = 12f
            isAllCaps = false
            minWidth = 0
            setOnClickListener { click() }
            buttons += this
        }

    private fun currentAddress(): String? = page?.url?.takeIf { UrlTools.normalize(it) != null }

    private fun navigate() {
        val target = SearchAddress.resolve(address.text.toString())
        if (target == null) {
            address.error = "Введите запрос или ссылку http/https"
            return
        }
        address.error = null
        address.clearFocus()
        (context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(windowToken, 0)
        page?.loadUrl(target)
    }

    fun showAddress(url: String?) {
        if (!address.hasFocus() && url != null && address.text.toString() != url) address.setText(url)
        val available = UrlTools.normalize(url.orEmpty()) != null
        buttons.drop(1).forEach { it.isEnabled = available }
    }

    fun applyAppearance(appearance: AppAppearance) {
        val config = resources.configuration
        val nextKey = Triple(appearance, config.fontScale, config.densityDpi)
        if (appearanceKey == nextKey) return
        appearanceKey = nextKey
        setBackgroundColor(appearance.surfaceColor)
        address.textSize = 14f
        address.setTextColor(appearance.foregroundColor)
        address.setHintTextColor(appearance.foregroundColor)
        buttons.forEach {
            it.textSize = 12f
            it.backgroundTintList = null
            it.background = appearance.buttonBackground(resources.displayMetrics.density)
            it.setTextColor(appearance.accentForegroundColor)
        }
    }
}
