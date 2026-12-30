package app.hybridreading

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONArray
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

// Для чтения, входа на сайты и Cache API нужен JS. Локальные данные Android ему недоступны.
@SuppressLint("SetJavaScriptEnabled")
internal fun WebView.configureWebContent() {
    settings.apply {
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        safeBrowsingEnabled = true
        javaScriptCanOpenWindowsAutomatically = false
        domStorageEnabled = true
        javaScriptEnabled = true
    }
}

internal class WebEngineState(private val context: Context) {
    @Volatile
    var site: Site? = null

    /** Масштаб текста и тёмная тема текущего сайта; применяются без пересоздания WebView. */
    @Volatile
    private var zoomPercent: Int = 100

    @Volatile
    private var darkForced: Boolean = false

    /** У основного окна и каждого попапа свой контекст сторонних запросов. */
    private val pageHosts = ConcurrentHashMap<WebView, String>()
    private val adBlockSignatures = mutableMapOf<WebView, Pair<String?, String>>()
    private val adBlockHandlers = mutableMapOf<WebView, ScriptHandler>()

    fun applyDisplay(
        preferences: Site?,
        view: WebView?,
    ) {
        val target = view ?: main ?: return
        val zoom = preferences?.textZoom ?: 100
        if (zoomPercent != zoom) {
            zoomPercent = zoom
            runCatching { target.settings.textZoom = zoom }
        }
        val dark = preferences?.darkMode ?: false
        if (darkForced != dark) {
            darkForced = dark
            runCatching {
                if (androidx.webkit.WebViewFeature.isFeatureSupported(
                        androidx.webkit.WebViewFeature.ALGORITHMIC_DARKENING,
                    )
                ) {
                    androidx.webkit.WebSettingsCompat.setAlgorithmicDarkeningAllowed(
                        target.settings,
                        dark,
                    )
                } else if (androidx.webkit.WebViewFeature.isFeatureSupported(
                        androidx.webkit.WebViewFeature.FORCE_DARK,
                    )
                ) {
                    @Suppress("DEPRECATION")
                    androidx.webkit.WebSettingsCompat.setForceDark(
                        target.settings,
                        if (dark) {
                            androidx.webkit.WebSettingsCompat.FORCE_DARK_ON
                        } else {
                            androidx.webkit.WebSettingsCompat.FORCE_DARK_OFF
                        },
                    )
                }
            }
        }
    }

    /**
     * Косметические правила: CSS прячет рекламные блоки. Ставим его на старте документа,
     * иначе реклама успевает мигнуть до onPageFinished; на старых WebView остаётся обычная
     * вставка после загрузки — она же страхует от пропущенного старта.
     */
    fun applyAdBlock(preferences: Site?) {
        main?.let { applyAdBlock(it, it.url ?: preferences?.url) }
        popup?.let { applyAdBlock(it, it.url) }
    }

    private fun applyAdBlock(
        target: WebView,
        url: String?,
        inject: Boolean = true,
        newDocument: Boolean = false,
    ) {
        val host = UrlTools.host(url.orEmpty())
        val css = AdBlock.cosmeticCss(host)
        val signature = host to css
        val changed = adBlockSignatures[target] != signature
        if (!changed && !newDocument) return
        val script = cosmeticJs(css, host)
        // Settings changes update this document; navigation gets one fallback at page finish.
        if (inject) target.evaluateJavascript(script, null)
        if (!changed) return
        adBlockSignatures[target] = signature
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) return
        adBlockHandlers.remove(target)?.remove()
        runCatching {
            WebViewCompat.addDocumentStartJavaScript(target, script, setOf("*"))
        }.getOrNull()?.let { adBlockHandlers[target] = it }
    }

    private fun clearAdBlock(view: WebView) {
        pageHosts.remove(view)
        adBlockSignatures.remove(view)
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            adBlockHandlers.remove(view)?.remove()
        }
    }

    /** Показать скрытый блок на 5 секунд: правило display:none перекрывается на время. */
    fun previewHidden(selector: String) {
        val view = main ?: return
        val safe = jsQuote(selector)
        val js =
            "(function(){var id='ink-preview';var old=document.getElementById(id);" +
                "if(old){old.remove();}var st=document.createElement('style');st.id=id;" +
                "st.textContent=$safe+'{display:revert!important;outline:2px dashed #7c5cff!important}';" +
                "(document.head||document.documentElement).appendChild(st);" +
                "setTimeout(function(){var s=document.getElementById(id);if(s){s.remove();}},5000);})();"
        runCatching { view.evaluateJavascript(js, null) }
    }

    var onReadingProgress: () -> Unit = {}

    var onTitle: (String) -> Unit = {}

    var currentUrl by mutableStateOf<String?>(null)
        private set

    var documentRevision by mutableIntStateOf(0)
        private set

    /** Заголовок текущей страницы: нужен истории, когда onReceivedTitle приходит с опозданием. */
    @Volatile
    private var titleText: String = ""

    /** Режим выбора действует только в текущем документе. */
    var picking: Boolean = false

    var onPicking: (Boolean) -> Unit = {}

    /** Страница открыта: адрес и заголовок — для истории и списка «Продолжить чтение». */
    var onPageSeen: (String, String) -> Unit = { _, _ -> }

    var loading by mutableStateOf(false)
        private set

    var progress by mutableIntStateOf(0)
        private set

    var error by mutableStateOf<String?>(null)

    var popup by mutableStateOf<WebView?>(null)
        private set

    /** Заголовок открытого окна: попап может быть чужого сайта, поэтому своё поле. */
    var popupTitle by mutableStateOf<String?>(null)
        private set

    var chooser by mutableStateOf<FileChooserRequest?>(null)
        private set

    var fullscreen by mutableStateOf<View?>(null)
        private set

    var jsDialog by mutableStateOf<JsDialogRequest?>(null)
        private set

    /** Номер поколения основного WebView: ++ после краша рендерера, композиция создаёт новый. */
    var generation by mutableIntStateOf(0)
        private set

    /** Попапы, которые уже уходили на чужой хост: только их возвращение переносим в основное окно. */
    private val popupLeftSite = mutableSetOf<WebView>()

    val media = MediaPermissions()

    private var position: ReadingPosition? = null

    /** Позиция чтения во всплывающем окне сайта (глава, открытая в новой вкладке). */
    private var popupPosition: ReadingPosition? = null

    /**
     * Идёт загрузка нового документа (onPageStarted…onPageFinished). Обновления истории
     * внутри SPA не открывают документ заново, хотя WebView тоже шлёт для них прогресс и doUpdateVisitedHistory.
     */
    private var documentLoading: Boolean = false
    private var popupDocumentLoading: Boolean = false

    /** Окно на том же сайте — это чтение, а не OAuth/оплата на чужом домене. */
    private fun isReadingPopup(url: String?): Boolean {
        if (url == null || !isWebUrl(url)) return false
        return sameHost(url, site?.url) || sameHost(url, main?.url)
    }

    private fun popupIsReading(): Boolean = isReadingPopup(popup?.url)

    /** Сохраняем тот WebView, который читатель видит сейчас: попап важнее скрытой под ним страницы. */
    fun savePosition(withRecent: Boolean = false) {
        if (popupIsReading()) {
            popupPosition?.save(withRecent)
        } else {
            position?.save(withRecent)
        }
    }

    /** Адрес и заголовок видимой страницы — для «Продолжить чтение» и истории. */
    fun activePage(): Pair<String, String>? {
        val popupView = popup
        if (popupView != null && isReadingPopup(popupView.url)) {
            val url = popupView.url?.takeIf(::isWebUrl) ?: return null
            return url to (popupTitle ?: titleText)
        }
        val view = main ?: return null
        val url = view.url?.takeIf(::isWebUrl) ?: return null
        return url to titleText
    }

    /** Назад в попапе закрывает его, а не листает скрытую под ним страницу. */
    fun goBack(): Boolean {
        val popupView = popup
        if (popupView != null) {
            if (popupView.canGoBack()) popupView.goBack() else closePopup()
            return true
        }
        val view = main ?: return false
        if (!view.canGoBack()) return false
        view.goBack()
        return true
    }

    private var main: WebView? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null
    private val jsQueue = ArrayDeque<JsDialogRequest>()
    private val handler = Handler(Looper.getMainLooper())

    /** На одну загрузку обходим HTTP-кэш, не удаляя куки и хранилища сайтов. */
    fun forceReload() {
        val view = main ?: return
        view.settings.cacheMode = WebSettings.LOAD_NO_CACHE
        error = null
        view.reload()
    }

    /** Освобождаем актуальный WebView, включая созданный после падения рендерера. */
    fun dispose() {
        position?.clear()
        position = null
        AdBlockSiteStore.clearTemporaryOverrides()
        closePopup()
        cancelChooser()
        media.activate(null)
        resetPicker()
        hideCustomView()
        jsDialog?.dismiss()
        jsDialog = null
        jsQueue.forEach { it.dismiss() }
        jsQueue.clear()
        main?.let { view ->
            main = null
            clearAdBlock(view)
            (view.parent as? ViewGroup)?.removeView(view)
            view.stopLoading()
            view.destroy()
        }
    }

    fun crashRenderer(view: WebView) {
        invalidatePage(view)
        clearAdBlock(view)
        (view.parent as? ViewGroup)?.removeView(view)
        handler.post {
            runCatching {
                view.stopLoading()
                view.destroy()
            }
        }
        if (view === main) {
            main = null
            documentLoading = false
            error = "Встроенный браузер перезапустился: страница упала (не хватило памяти)."
            generation++
        } else if (view === popup) {
            // Диалог попапа держит ссылку на WebView: без сброса он останется с мёртвым окном.
            media.activate(null)
            popupPosition = null
            popup = null
            popupTitle = null
            popupDocumentLoading = false
            popupLeftSite.remove(view)
            position?.save()
        }
    }

    /** Пауза/возобновление попапа вместе с основным WebView: иначе он продолжает жечь батарею. */
    fun pausePopup() {
        runCatching { popup?.onPause() }
    }

    fun resumePopup() {
        runCatching { popup?.onResume() }
    }

    private var pickerPort: WebMessagePort? = null
    private var pickerDialog: android.app.AlertDialog? = null

    private fun invalidatePage(view: WebView) {
        media.invalidate(view)
        chooser?.let { if (it.owner === view) it.invalidate() }
        if (view === main) {
            position?.clear()
            resetPicker()
        }
        if (view === popup) {
            popupPosition?.clear()
            popupDocumentLoading = true
        }
    }

    private fun resetPicker() {
        if (!picking) return
        picking = false
        pickerPort?.close()
        pickerPort = null
        pickerDialog?.dismiss()
        pickerDialog = null
        onPicking(false)
    }

    /** Подтверждение: режим выбора при этом не заканчивается. */
    private fun confirmHide(
        siteId: String,
        selector: String,
        label: String,
    ) {
        val view = main ?: return
        pickerDialog =
            android.app.AlertDialog.Builder(context)
                .setTitle("Скрыть этот блок?")
                .setMessage(label.ifBlank { selector })
                .setPositiveButton("Скрыть") { _, _ ->
                    if (HiddenBlocks.add(context, siteId, selector)) {
                        applyHiddenBlocks(view)
                        view.evaluateJavascript(PICK_CLEAR_JS, null)
                        Toast.makeText(context, "Блок скрыт на этом сайте", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, "Этот блок уже скрыт", Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton("Отмена") { _, _ ->
                    view.evaluateJavascript(PICK_CLEAR_JS, null)
                }
                .show()
    }

    /** Скрипт на загрузку страницы: собирает все правки в один вызов evaluateJavascript. */
    fun pageReadyScript(): String {
        val css = HiddenBlocks.css(context, site?.id.orEmpty())
        val limitMb = site?.cacheLimitMb ?: 0
        return buildString {
            append("(function(){")
            append("try{")
            append(smoothJs())
            append(persistJs())
            append(hiddenCssJs(css))
            if (limitMb > 0) append(trimJs(limitMb.toLong() * 1024 * 1024))
            append("}catch(e){}})();")
        }
    }

    private fun smoothJs(): String =
        "if(!window.__inkSmooth){window.__inkSmooth=true;var st=document.createElement('style');" +
            "st.textContent='html{scroll-behavior:smooth!important}'+" +
            "'html,body{overscroll-behavior:none}'+" +
            "'img,video,canvas{max-width:100%!important;height:auto}'+" +
            "'pre,table{max-width:100%;overflow-x:auto}'+" +
            "'body{overflow-x:clip;word-break:break-word}';" +
            "(document.head||document.documentElement).appendChild(st);}"

    private fun persistJs(): String = "if(navigator.storage&&navigator.storage.persist){navigator.storage.persist();}"

    private fun trimJs(bytes: Long): String =
        "if(navigator.storage&&navigator.storage.estimate){navigator.storage.estimate().then(" +
            "function(e){if(e&&e.usage>$bytes&&window.caches){caches.keys().then(function(k){" +
            "k.forEach(function(n){caches.delete(n)})})}});}"

    /**
     * Автоочистка: если у сайта задан лимит и хранилище его превысило, удаляем кэш глав.
     * Считаем и чистим прямо на странице сайта — тот же origin, без лишних WebView.
     */
    fun trimCacheIfNeeded(view: WebView) {
        val limitMb = site?.cacheLimitMb ?: 0
        if (limitMb <= 0) return
        val bytes = limitMb.toLong() * 1024 * 1024
        runCatching { view.evaluateJavascript("(function(){try{" + trimJs(bytes) + "}catch(e){}})();", null) }
    }

    /** Прячет сохранённые блоки сайта на загруженной странице. */
    fun applyHiddenBlocks(view: WebView?) {
        val target = site ?: return
        val css = HiddenBlocks.css(context, target.id)
        val js = if (css.isEmpty()) hiddenCssJs("") else hiddenCssJs(css)
        runCatching { view?.evaluateJavascript(js, null) }
    }

    /** Режим выбора блока: касание подсвечивает элемент и спрашивает подтверждение. */
    fun startPicker() {
        val view = main ?: return
        if (picking) return
        val origin = httpsOrigin(view.url) ?: return
        val siteId = site?.id ?: return
        val ports = view.createWebMessageChannel()
        pickerPort = ports[0]
        picking = true
        onPicking(true)
        ports[0].setWebMessageCallback(
            object : WebMessagePort.WebMessageCallback() {
                override fun onMessage(
                    port: WebMessagePort,
                    message: WebMessage,
                ) {
                    if (port !== pickerPort || !picking || pickerDialog?.isShowing == true) return
                    if (view !== main || site?.id != siteId || httpsOrigin(view.url) != origin) return
                    val data = parseSelection(message.data) ?: return
                    confirmHide(siteId, data.first, data.second)
                }
            },
        )
        view.evaluateJavascript(PICK_JS) {
            if (pickerPort === ports[0]) {
                view.postWebMessage(WebMessage("ink-pick", arrayOf(ports[1])), origin.toUri())
            }
        }
        Toast.makeText(context, "Коснитесь блока, который нужно скрыть", Toast.LENGTH_SHORT).show()
    }

    fun stopPicker() {
        resetPicker()
        runCatching { main?.evaluateJavascript(STOP_PICK_JS, null) }
    }

    fun createMain(): WebView {
        AdBlock.ensureServiceWorkerClient()
        val view =
            object : WebView(context) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    if (event.actionMasked == MotionEvent.ACTION_MOVE) position?.userScroll()
                    return super.dispatchTouchEvent(event)
                }
            }
        val reading = ReadingPosition(view, active = { !popupIsReading() }, titleProvider = { titleText })
        position = reading
        var lastProgressY = -1
        view.setOnScrollChangeListener { _, _, y, _, oldY ->
            if (y != oldY) {
                reading.scrolled()
                if (abs(y - lastProgressY) >= 4) {
                    lastProgressY = y
                    onReadingProgress()
                }
            }
        }
        applySettings(view)
        view.webViewClient = buildClient()
        view.webChromeClient = buildChrome(view)
        main = view
        return view
    }

    /** Общие настройки для основного WebView и для попапов. */
    fun applySettings(view: WebView) {
        view.setBackgroundColor(0xFF101014.toInt())
        // Плавное пролистывание: страница растеризуется заранее, бары не перерисовываются на ходу.
        // Резиновый отскок в сторону убираем совсем: при чтении он дёргает страницу по горизонтали.
        view.overScrollMode = View.OVER_SCROLL_NEVER
        view.isHorizontalScrollBarEnabled = false
        view.isVerticalScrollBarEnabled = true
        view.scrollBarStyle = WebView.SCROLLBARS_INSIDE_OVERLAY
        view.isScrollbarFadingEnabled = true
        view.configureWebContent()
        view.settings.apply {
            databaseEnabled = true
            loadsImagesAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            cacheMode = WebSettings.LOAD_DEFAULT
            mediaPlaybackRequiresUserGesture = false
            setSupportMultipleWindows(true)
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            textZoom = zoomPercent
            userAgentString = USER_AGENT
            setOffscreenPreRaster(true)
            // Страница не должна читать локальные файлы и content:// — доступны только http(s).
            allowFileAccessFromFileURLs = false
            allowUniversalAccessFromFileURLs = false
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(view, true)
        }
    }

    private fun buildClient(): WebViewClient =
        object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean {
                val uri = request.url ?: return false
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme != "http" && scheme != "https") {
                    if (canOpenExternal(scheme, request.isForMainFrame, request.hasGesture())) openExternal(uri)
                    return true
                }
                // http/https всегда внутри: никаких белых списков, иначе OAuth выкидывает из приложения.
                return false
            }

            /**
             * Сетевая блокировка: подчинённые запросы к рекламным доменам не уходят в сеть.
             * Главный документ не трогаем никогда — иначе страница просто не откроется.
             */
            override fun shouldInterceptRequest(
                view: WebView,
                request: WebResourceRequest,
            ): WebResourceResponse? {
                val uri = request.url ?: return null
                val scheme = uri.scheme?.lowercase().orEmpty()
                if (scheme != "http" && scheme != "https") return null
                val host = uri.host ?: return null
                if (request.isForMainFrame) {
                    pageHosts[view] = host
                    return null
                }
                return AdBlock.intercept(request, pageHosts[view])
            }

            override fun onPageStarted(
                view: WebView,
                url: String?,
                favicon: Bitmap?,
            ) {
                invalidatePage(view)
                UrlTools.host(url.orEmpty())?.let { pageHosts[view] = it }
                applyAdBlock(view, url, inject = false)
                if (view !== main) {
                    onPopupPage(view, url)
                    return
                }
                documentLoading = true
                currentUrl = url
                AdBlockSiteStore.leaveSite(UrlTools.host(url.orEmpty()))
                error = null
                progress = 0
                loading = true
            }

            override fun onPageFinished(
                view: WebView,
                url: String?,
            ) {
                UrlTools.host(url.orEmpty())?.let { pageHosts[view] = it }
                applyAdBlock(view, url, newDocument = true)
                if (view !== main) {
                    onPopupPage(view, url)
                    if (view === popup) {
                        popupDocumentLoading = false
                        if (url != null && isReadingPopup(url)) site?.let { popupPosition?.ready(url, it.id) }
                    }
                    return
                }
                documentLoading = false
                currentUrl = url
                documentRevision++
                loading = false
                progress = 100
                view.settings.cacheMode = WebSettings.LOAD_DEFAULT
                AdBlock.publishCounter()
                if (url != null && isWebUrl(url)) {
                    // Один вызов вместо четырёх: плавность, постоянное хранилище, скрытые блоки,
                    // автоочистка — всё в одном скрипте, меньше переходов в JS.
                    view.evaluateJavascript(pageReadyScript(), null)
                }
                if (url != null && error == null) site?.let { position?.ready(url, it.id) }
            }

            override fun doUpdateVisitedHistory(
                view: WebView,
                url: String?,
                isReload: Boolean,
            ) {
                if (view === main) {
                    currentUrl = url
                    // SPA меняет адрес через history.pushState/replaceState без onPageStarted и onPageFinished.
                    if (!documentLoading && url != null && error == null) site?.let { position?.ready(url, it.id) }
                } else if (view === popup) {
                    if (!popupDocumentLoading && url != null && isReadingPopup(url)) {
                        site?.let { popupPosition?.ready(url, it.id) }
                    }
                }
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?,
            ): Boolean {
                // Иначе система убивает процесс приложения целиком.
                view?.let { crashRenderer(it) }
                return true
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                failure: WebResourceError,
            ) {
                if (!request.isForMainFrame || view !== main) return
                view.settings.cacheMode = WebSettings.LOAD_DEFAULT
                documentLoading = false
                loading = false
                error = "Сайт не ответил (код ${failure.errorCode}). ${failure.description}"
            }

            override fun onReceivedSslError(
                view: WebView,
                handler: SslErrorHandler,
                sslError: SslError,
            ) {
                // Сертификат не подтверждён — соединение прерываем и говорим об этом прямо.
                handler.cancel()
                if (view === main) {
                    view.settings.cacheMode = WebSettings.LOAD_DEFAULT
                    documentLoading = false
                    loading = false
                    error = "Сертификат сайта недействителен, соединение прервано."
                }
            }
        }

    private fun buildChrome(owner: WebView): WebChromeClient =
        object : WebChromeClient() {
            override fun onProgressChanged(
                view: WebView,
                newProgress: Int,
            ) {
                if (view !== main) return
                progress = newProgress
                loading = newProgress < 100
            }

            override fun onReceivedIcon(
                view: WebView,
                icon: Bitmap?,
            ) {
                if (view === main) SiteIcons.save(view.context, view.url, icon)
            }

            override fun onReceivedTitle(
                view: WebView,
                title: String?,
            ) {
                if (title.isNullOrBlank()) return
                if (view === popup) {
                    popupTitle = title
                    if (isReadingPopup(view.url)) view.url?.let { url -> onPageSeen(url, title) }
                } else if (view === main) {
                    titleText = title
                    onTitle(title)
                    view.url?.takeIf { isWebUrl(it) }?.let { url -> onPageSeen(url, title) }
                }
            }

            override fun onCreateWindow(
                view: WebView,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message,
            ): Boolean {
                // Без жеста пользователя окна открывает только реклама — такие запросы игнорируем.
                if (!isUserGesture) return false
                val popupView =
                    object : WebView(context) {
                        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                            if (event.actionMasked == MotionEvent.ACTION_MOVE) popupPosition?.userScroll()
                            return super.dispatchTouchEvent(event)
                        }
                    }
                applySettings(popupView)
                popupView.webViewClient = buildClient()
                popupView.webChromeClient = buildChrome(popupView)
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                // Вложенный попап заменяет предыдущий: старый WebView надо освободить.
                val previous = popup
                media.activate(null)
                previous?.let { invalidatePage(it) }
                popupPosition?.clear()
                popupPosition =
                    ReadingPosition(
                        popupView,
                        active = { popup === popupView && isReadingPopup(popupView.url) },
                        titleProvider = { popupTitle ?: titleText },
                    )
                popupView.setOnScrollChangeListener { _, _, y, _, oldY ->
                    if (y != oldY) popupPosition?.scrolled()
                }
                popupView.addOnAttachStateChangeListener(
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            // Страница могла загрузиться до показа диалога — тогда save() пропустил скрытый WebView.
                            v.post { if (v === popup) savePosition() }
                        }

                        override fun onViewDetachedFromWindow(v: View) = Unit
                    },
                )
                popupDocumentLoading = false
                popup = popupView
                popupTitle = null
                if (previous != null && previous !== popupView) destroyLater(previous)
                transport.webView = popupView
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView) {
                if (window === popup) closePopup()
            }

            override fun onShowFileChooser(
                view: WebView,
                callback: ValueCallback<Array<Uri>>,
                params: WebChromeClient.FileChooserParams,
            ): Boolean {
                if (chooser != null || view !== (popup ?: main) || httpsOrigin(view.url) == null) {
                    callback.onReceiveValue(null)
                    return true
                }
                chooser = FileChooserRequest(view, callback, params)
                return true
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                if (owner === (popup ?: main)) media.request(owner, request) else request.deny()
            }

            override fun onPermissionRequestCanceled(request: PermissionRequest) {
                media.cancel(request)
            }

            override fun onGeolocationPermissionsShowPrompt(
                origin: String?,
                callback: GeolocationPermissions.Callback,
            ) {
                // Геолокации в приложении нет (и разрешения в манифесте тоже) — честно отказываем.
                callback.invoke(origin, false, false)
            }

            override fun onShowCustomView(
                view: View,
                callback: WebChromeClient.CustomViewCallback,
            ) {
                if (fullscreen != null) {
                    callback.onCustomViewHidden()
                    return
                }
                fullscreen = view
                customViewCallback = callback
            }

            override fun onHideCustomView() {
                hideCustomView()
            }

            override fun onJsAlert(
                view: WebView,
                url: String?,
                message: String?,
                result: JsResult,
            ): Boolean {
                enqueueDialog(JsDialogRequest(JsDialogRequest.Kind.ALERT, message.orEmpty(), null, result, null))
                return true
            }

            override fun onJsConfirm(
                view: WebView,
                url: String?,
                message: String?,
                result: JsResult,
            ): Boolean {
                enqueueDialog(JsDialogRequest(JsDialogRequest.Kind.CONFIRM, message.orEmpty(), null, result, null))
                return true
            }

            override fun onJsPrompt(
                view: WebView,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult,
            ): Boolean {
                enqueueDialog(
                    JsDialogRequest(JsDialogRequest.Kind.PROMPT, message.orEmpty(), defaultValue, result, result),
                )
                return true
            }
        }

    /**
     * Окно попапа: пока оно на своём сайте, это обычный target=_blank — оставляем как есть.
     * Ушло на чужой хост (OAuth) и вернулось на сайт — переносим результат в основное окно,
     * иначе вход обрывается на полпути.
     */
    private fun onPopupPage(
        view: WebView,
        url: String?,
    ) {
        val target = main ?: return
        val page = url ?: return
        if (!isWebUrl(page)) return
        val onSite = sameHost(page, site?.url) || sameHost(page, target.url)
        if (!onSite) {
            popupLeftSite.add(view)
            return
        }
        if (view !in popupLeftSite) return
        // destroy() внутри колбэка самого WebView небезопасен — откладываем на следующий цикл.
        view.post {
            closePopup()
            target.loadUrl(page)
        }
    }

    private fun openExternal(uri: Uri) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun closePopup() {
        val view = popup ?: return
        media.activate(null)
        invalidatePage(view)
        popupPosition = null
        popup = null
        popupTitle = null
        popupDocumentLoading = false
        popupLeftSite.remove(view)
        destroyLater(view)
        // Закрыли главу в новом окне — снова запоминаем страницу под ним.
        position?.save()
    }

    /**
     * Отцепляем сразу, destroy() — следующим циклом: внутри колбэка WebView это небезопасно.
     * Через Handler, а не view.post: у отвязанного View post() копит runnable до повторного attach,
     * которого уже не будет, — WebView с Activity-контекстом утёк бы навсегда.
     */
    private fun destroyLater(view: WebView) {
        clearAdBlock(view)
        (view.parent as? ViewGroup)?.removeView(view)
        handler.post {
            runCatching {
                view.stopLoading()
                view.destroy()
            }
        }
    }

    fun hideCustomView() {
        fullscreen = null
        customViewCallback?.onCustomViewHidden()
        customViewCallback = null
    }

    fun takeChooser(): FileChooserRequest? {
        val request = chooser ?: return null
        chooser = null
        return request
    }

    fun cancelChooser() {
        takeChooser()?.invalidate()
    }

    private fun enqueueDialog(dialog: JsDialogRequest) {
        // Диалогов может прилететь несколько подряд: показываем по одному, остальные в очередь.
        if (jsDialog == null) jsDialog = dialog else jsQueue.addLast(dialog)
    }

    fun finishDialog() {
        jsDialog = jsQueue.removeFirstOrNull()
    }
}

/** Запрос выбора файла из onShowFileChooser. */
internal class FileChooserRequest(
    val owner: WebView,
    private var callback: ValueCallback<Array<Uri>>?,
    private val params: WebChromeClient.FileChooserParams,
) {
    fun complete(result: Array<Uri>?) {
        val pending = callback ?: return
        callback = null
        pending.onReceiveValue(result)
    }

    fun invalidate() = complete(null)

    fun intent(): Intent {
        val types: List<String> = params.acceptTypes?.filter { it.contains("/") }.orEmpty()
        return Intent(Intent.ACTION_GET_CONTENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = if (types.size == 1) types.first() else "*/*"
            if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
            if (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
        }
    }
}

/** Один JS-диалог: alert/confirm/prompt. */
internal class JsDialogRequest(
    val kind: Kind,
    val message: String,
    val defaultValue: String?,
    private val result: JsResult,
    private val prompt: JsPromptResult?,
) {
    enum class Kind { ALERT, CONFIRM, PROMPT }

    fun accept(text: String? = null) {
        if (prompt != null) prompt.confirm(text.orEmpty()) else result.confirm()
    }

    fun dismiss() {
        result.cancel()
    }
}

internal fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

/** Схемы, которые отдаём другим приложениям. Остальные (file:, javascript:, content:) игнорируем. */
internal fun canOpenExternal(
    scheme: String,
    isMainFrame: Boolean,
    hasGesture: Boolean,
): Boolean = isMainFrame && hasGesture && scheme in EXTERNAL_SCHEMES

private val EXTERNAL_SCHEMES = setOf("mailto", "tel", "sms", "tg", "intent", "market", "whatsapp", "viber")

/** Отдаём странице только камеру и микрофон: остальное (MIDI, protected media) не разрешаем. */
internal fun grantSupported(request: PermissionRequest) {
    val allowed =
        request.resources.filter {
            it == PermissionRequest.RESOURCE_VIDEO_CAPTURE || it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
        }
    if (allowed.isEmpty()) request.deny() else request.grant(allowed.toTypedArray())
}

/** Разрешения, которые нужно спросить у системы под запрос страницы. */
internal fun requiredPermissions(request: PermissionRequest): List<String> =
    buildList {
        for (resource in request.resources) {
            when (resource) {
                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> add(android.Manifest.permission.CAMERA)
                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> add(android.Manifest.permission.RECORD_AUDIO)
            }
        }
    }.distinct()

internal fun allGranted(
    context: Context,
    request: PermissionRequest,
): Boolean =
    requiredPermissions(request).all {
        ContextCompat.checkSelfPermission(context, it) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

internal fun parseSelection(raw: String?): Pair<String, String>? {
    if (raw == null || raw.length > 4096) return null
    val values = runCatching { JSONArray(raw) }.getOrNull() ?: return null
    val selector = values.opt(0) as? String ?: return null
    val label = values.opt(1) as? String ?: return null
    if (selector.isBlank() || selector.length > 1024 || selector.any { it.isISOControl() || it in "{};" }) return null
    return selector to label.take(200)
}

internal fun safeUpload(uri: Uri?): Uri? {
    if (uri?.scheme != "content" || uri.host.isNullOrBlank()) return null
    if (uri.host == "${BuildConfig.APPLICATION_ID}.updates") return null
    return uri
}

internal fun collectUris(result: ActivityResult): Array<Uri>? {
    if (result.resultCode != android.app.Activity.RESULT_OK) return null
    val data = result.data ?: return null
    val clip = data.clipData
    if (clip != null && clip.itemCount > 0) {
        return Array(clip.itemCount) { index -> safeUpload(clip.getItemAt(index).uri) ?: return null }
    }
    return safeUpload(data.data)?.let { arrayOf(it) }
}

internal fun isWebUrl(url: String): Boolean = url.startsWith("http://") || url.startsWith("https://")

internal fun hostOf(url: String?): String? = url?.let { runCatching { URI(it).host?.lowercase() }.getOrNull() }

internal fun sameHost(
    a: String?,
    b: String?,
): Boolean {
    val hostA = hostOf(a) ?: return false
    val hostB = hostOf(b) ?: return false
    return hostA == hostB || hostA.endsWith(".$hostB") || hostB.endsWith(".$hostA")
}

internal fun sameUrl(
    a: String?,
    b: String?,
): Boolean {
    if (a.isNullOrBlank() || b.isNullOrBlank()) return false
    return a.trimEnd('/') == b.trimEnd('/')
}

internal fun jsQuote(value: String): String = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

/** Прячет все сохранённые блоки: одна таблица стилей на страницу. */
internal fun hiddenCssJs(css: String): String =
    "(function(){var s=document.getElementById('ink-hidden');" +
        "if(!s){s=document.createElement('style');s.id='ink-hidden';" +
        "(document.head||document.documentElement).appendChild(s);}" +
        "s.textContent=" + jsQuote(css) + ";})();"

/** Косметические правила EasyList: та же таблица стилей, отдельный id — свои блоки не задеваются. */
internal fun cosmeticJs(
    css: String,
    host: String? = null,
): String =
    "(function(){" +
        (host?.let { "if(location.hostname.toLowerCase()!==" + jsQuote(it.lowercase()) + "){return;}" } ?: "") +
        "var css=" + jsQuote(css) + ";" +
        "function apply(){var h=document.head||document.documentElement;if(!h){return false;}" +
        "var s=document.getElementById('ink-adblock');" +
        "if(!s){s=document.createElement('style');s.id='ink-adblock';h.appendChild(s);}" +
        "s.textContent=css;return true;}" +
        "if(!apply()){var o=new MutationObserver(function(){if(apply()){o.disconnect();}});" +
        "o.observe(document,{childList:true,subtree:true});}})();"

/**
 * Выбор блока: подсвечиваем элемент рамкой, отдаём селектор и описание в Kotlin и ждём решения.
 * Режим сам не выключается — пока пользователь не нажмёт «Отмена» в панели.
 */
internal const val PICK_JS = """
(function () {
  if (window.__inkPicker) { return; }
  window.__inkPicker = true;
  var port = null;
  function connect(e) {
    if (e.data !== 'ink-pick' || !e.ports.length || port) return;
    port = e.ports[0];
    window.removeEventListener('message', connect);
  }
  window.addEventListener('message', connect);
  window.__inkSel = null;

  // Короткий и устойчивый селектор: якорные атрибуты, иначе путь тег:nth-of-type.
  // Классы не используем: у современных сайтов их десятки на элемент, и такой селектор не совпадает.
  function selectorFor(el) {
    if (!el || el.nodeType !== 1) { return ''; }
    var anchors = ['data-testid', 'data-test', 'itemprop', 'aria-label', 'name'];
    for (var a = 0; a < anchors.length; a++) {
      var value = el.getAttribute && el.getAttribute(anchors[a]);
      if (value && value.length < 40) {
        return el.tagName.toLowerCase() + '[' + anchors[a] + '="' + value.replace(/"/g, '') + '"]';
      }
    }
    if (el.id && el.id.length < 40) { return '#' + CSS.escape(el.id); }
    var parts = [];
    var node = el;
    var depth = 0;
    while (node && node.nodeType === 1 && depth < 6 && node !== document.body) {
      var index = 1;
      var parent = node.parentElement;
      if (parent) {
        var same = [];
        for (var k = 0; k < parent.children.length; k++) {
          if (parent.children[k].tagName === node.tagName) { same.push(parent.children[k]); }
        }
        index = same.indexOf(node) + 1;
      }
      parts.unshift(node.tagName.toLowerCase() + ':nth-of-type(' + index + ')');
      node = parent;
      depth++;
    }
    return parts.join(' > ');
  }

  function describe(el) {
    if (!el) { return ''; }
    var text = (el.textContent || '').replace(/\\s+/g, ' ').trim();
    var tag = el.tagName ? el.tagName.toLowerCase() : '';
    if (text.length > 0) { return tag + ': ' + text.slice(0, 40); }
    return tag + (el.className ? '.' + String(el.className).split(' ')[0] : '');
  }

  function paint(el) {
    clearPaint();
    if (!el || !el.style) { return; }
    window.__inkSel = { el: el, outline: el.style.outline, offset: el.style.outlineOffset };
    el.style.outline = '2px solid #7c5cff';
    el.style.outlineOffset = '-2px';
  }

  function clearPaint() {
    var saved = window.__inkSel;
    if (!saved || !saved.el) { return; }
    saved.el.style.outline = saved.outline || '';
    saved.el.style.outlineOffset = saved.offset || '';
    window.__inkSel = null;
  }

  window.__inkClearSel = clearPaint;

  function onMove(e) { paint(e.target); }
  function onTouch(e) { paint(e.target); }
  function onClick(e) {
    e.preventDefault();
    e.stopPropagation();
    var el = e.target;
    paint(el);
    if (port && e.isTrusted) port.postMessage(JSON.stringify([selectorFor(el), describe(el)]));
  }

  document.addEventListener('mousemove', onMove, true);
  document.addEventListener('touchstart', onTouch, true);
  document.addEventListener('click', onClick, true);

  window.__inkPickStop = function () {
    document.removeEventListener('mousemove', onMove, true);
    document.removeEventListener('touchstart', onTouch, true);
    document.removeEventListener('click', onClick, true);
    clearPaint();
    window.removeEventListener('message', connect);
    if (port) port.close();
    window.__inkPicker = false;
  };
})();
"""

/** Снять подсветку с выбранного блока (пользователь отказался скрывать). */
internal const val PICK_CLEAR_JS = """
(function () { if (window.__inkClearSel) { window.__inkClearSel(); } })();
"""

/** Выйти из режима выбора. */
internal const val STOP_PICK_JS = """
(function () { if (window.__inkPickStop) { window.__inkPickStop(); } })();
"""
