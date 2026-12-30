package app.hybridreading

import android.annotation.SuppressLint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.core.view.isVisible
import java.lang.ref.WeakReference

/** Один WebView на всё приложение: из Activity к нему обращаются back-обработчик и intent'ы. */
object WebHolder {
    private var viewRef: WeakReference<WebView>? = null
    private var ownerRef: WeakReference<WebEngineState>? = null
    val webView: WebView? get() = viewRef?.get()
    internal val engineRef: WebEngineState? get() = ownerRef?.get()

    private var pausedForScreen = false

    internal fun attach(
        view: WebView,
        engine: WebEngineState,
    ) {
        viewRef = WeakReference(view)
        ownerRef = WeakReference(engine)
    }

    internal fun detach(engine: WebEngineState) {
        if (engineRef !== engine) return
        viewRef = null
        ownerRef = null
        pausedForScreen = false
    }

    /** Показать скрытый блок на несколько секунд из правки сайта. */
    fun previewHidden(selector: String) {
        webView?.let { WebHolder.engineRef?.previewHidden(selector) }
    }

    fun goBack(): Boolean = engineRef?.goBack() ?: false

    fun reload() {
        webView?.reload()
    }

    val currentUrl: String? get() = webView?.url

    val pageTitle: String? get() = webView?.title

    /**
     * Экран погас: останавливаем и рендеринг, и таймеры JS, чтобы страница не будила процесс
     * ночью. Без pauseTimers таймеры страницы (setTimeout, анимации, опросы) продолжают жечь батарею.
     */
    fun onScreenOff() {
        val view = webView
        val engine = engineRef
        if (view == null && engine == null) return
        pausedForScreen = true
        runCatching {
            view?.onPause()
            engine?.pausePopup()
            view?.pauseTimers()
        }
    }

    fun onScreenOn(started: Boolean) {
        if (!started) return
        val view = webView
        val engine = engineRef
        if (!pausedForScreen) return
        pausedForScreen = false
        runCatching {
            view?.resumeTimers()
            view?.onResume()
            engine?.resumePopup()
        }
    }

    /** Пауза таймеров в фоне (вызывается с задержкой, чтобы не рвать короткие переходы и OAuth). */
    fun pauseTimers() {
        runCatching { webView?.pauseTimers() }
    }

    fun resumeTimers() {
        pausedForScreen = false
        runCatching { webView?.resumeTimers() }
    }
}

/** «Чистый» Chrome без токена wv: с ним меньше отказов у Google и части сайтов. */
internal const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/131.0.0.0 Mobile Safari/537.36"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebScreen(
    site: Site,
    active: Boolean,
    behindDrawer: Boolean = false,
    reloadToken: Int,
    startUrl: String?,
    onOpenSites: () -> Unit,
    onHome: () -> Unit,
    onSettings: () -> Unit = {},
    onHistory: () -> Unit = {},
    onPageSeen: (url: String, title: String) -> Unit = { _, _ -> },
    onPageTitle: (String) -> Unit,
    showBrowserBar: Boolean = false,
    onAddCurrentPage: (String, String) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val appearance = LocalAppAppearance.current
    val engine = remember { WebEngineState(context) }

    MediaPermissionDialog(engine.media)

    // Номер поколения WebView: ++ после краша рендерера — композиция соберёт новый.
    val generation = engine.generation

    // WebView создаётся один раз: пересоздание рвёт историю, куки в памяти и OAuth-цепочки.
    val webView = remember(generation) { engine.createMain() }
    DisposableEffect(webView) {
        WebHolder.attach(webView, engine)
        onDispose { WebHolder.detach(engine) }
    }

    var findOpen by remember(generation) { mutableStateOf(false) }
    var protectionHost by remember { mutableStateOf<String?>(null) }
    val findBar = remember(generation) { PageFindBar(context, webView) }
    val addCurrentPage by rememberUpdatedState(onAddCurrentPage)
    val browserBar =
        remember(generation) {
            BrowserBar(context, webView) { url, title -> addCurrentPage(url, title) }
                .also { it.visibility = View.GONE }
        }
    var menuExpanded by remember(generation) { mutableStateOf(false) }

    // Кнопка меню — обычный View поверх WebView в том же контейнере: Compose-оверлей
    // поверх AndroidView не рисуется, а Popup на Android 16 не получает касания.
    val openSites by rememberUpdatedState(onOpenSites)
    val goHome by rememberUpdatedState(onHome)
    val openSettings by rememberUpdatedState(onSettings)
    val openHistory by rememberUpdatedState(onHistory)

    // Панель режима выбора блока: подсказка и выход. Обычный View — Compose поверх AndroidView не рисуется.
    val pickerBar =
        remember(generation) {
            android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(context.dp(16), context.dp(8), context.dp(4), context.dp(8))
                addView(
                    android.widget.TextView(context).apply {
                        text = "Выберите блок, который нужно скрыть"
                        textSize = 13f
                    },
                    android.widget.LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f,
                    ),
                )
                addView(
                    android.widget.Button(context).apply {
                        text = "Отмена"
                        setOnClickListener { engine.stopPicker() }
                    },
                    android.widget.LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
                visibility = View.GONE
            }
        }

    fun insetForSearch() {
        val params = webView.layoutParams as? FrameLayout.LayoutParams ?: return
        val browserHeight = if (browserBar.isVisible) browserBar.height else 0
        val searchParams = findBar.layoutParams as FrameLayout.LayoutParams
        if (searchParams.topMargin != browserHeight) {
            searchParams.topMargin = browserHeight
            findBar.layoutParams = searchParams
        }
        val margin = browserHeight + if (findBar.isVisible) findBar.height else 0
        val pickerParams = pickerBar.layoutParams as FrameLayout.LayoutParams
        if (pickerParams.topMargin != browserHeight + context.dp(8)) {
            pickerParams.topMargin = browserHeight + context.dp(8)
            pickerBar.layoutParams = pickerParams
        }
        if (params.topMargin != margin) {
            params.topMargin = margin
            webView.layoutParams = params
        }
    }

    val chapterBar =
        remember(generation) {
            View(context).apply {
                pivotX = 0f
                scaleX = 0f
                importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        }

    val (container, menu) =
        remember(generation) {
            val frame = ReadingGestureFrame(context)
            val controller =
                MenuController(context, frame).apply {
                    bind(
                        onHome = { goHome() },
                        onSites = { openSites() },
                        onHide = {
                            findBar.close()
                            engine.startPicker()
                        },
                        onSettings = { openSettings() },
                        onHistory = { openHistory() },
                        onReload = { engine.forceReload() },
                        onFind = { findBar.open() },
                        onProtection = {
                            val address = engine.currentUrl ?: webView.url ?: engine.site?.url.orEmpty()
                            protectionHost = UrlTools.host(address)
                        },
                    )
                }
            frame.bind(webView, controller, listOf(pickerBar, findBar, browserBar))
            frame.apply {
                addView(
                    webView,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    ),
                )
                addView(
                    pickerBar,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { topMargin = context.dp(8) },
                )
                addView(
                    findBar,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )
                addView(chapterBar, FrameLayout.LayoutParams(-1, context.dp(3), Gravity.BOTTOM))
                addView(browserBar, FrameLayout.LayoutParams(-1, -2))

                findBar.onOpenChanged = { opened ->
                    findOpen = opened
                    if (opened) engine.stopPicker()
                    insetForSearch()
                    findBar.post { insetForSearch() }
                }
                findBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> insetForSearch() }
                browserBar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> insetForSearch() }
                // Позицию кнопки восстанавливаем, когда контейнер уже измерился.
                post { controller.restore() }
            }
            frame to controller
        }

    BackHandler(enabled = active && (findOpen || menuExpanded)) {
        if (menuExpanded) menu.expand(false) else findBar.close()
    }

    SideEffect {
        insetForSearch()
        menu.onExpandedChanged = { menuExpanded = it }
        // Свежие значения из композиции — обычные поля, чтобы не пересобирать WebView.
        engine.onPicking = { picking ->
            pickerBar.visibility = if (picking) View.VISIBLE else View.GONE
        }
        if (!active && !behindDrawer && webView.isVisible) engine.savePosition()
        engine.site = site
        engine.applyDisplay(site, webView)
        engine.onTitle = onPageTitle
        engine.onPageSeen = onPageSeen
        engine.media.activate(if (active) engine.popup ?: webView else null)
        webView.visibility = if (active || behindDrawer) View.VISIBLE else View.INVISIBLE
    }

    DisposableEffect(webView) {
        engine.onReadingProgress = { chapterBar.scaleX = webView.chapterProgress() ?: 0f }
        webView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> engine.onReadingProgress() }
        onDispose { engine.onReadingProgress = {} }
    }

    LaunchedEffect(engine.documentRevision, engine.loading, active, appearance, generation) {
        chapterBar.setBackgroundColor(legibleAccent(appearance.accents.first(), appearance.background))
        chapterBar.isVisible = active && !engine.loading
        if (chapterBar.isVisible) engine.onReadingProgress()
    }

    // Разбор правил идёт в фоне: как только он закончился или галочки изменились,
    // косметический CSS переставляется без перезагрузки страницы.
    val adBlockReady = AdBlock.ready
    val adBlockOn = AdBlock.enabled
    val adBlockCosmetic = AdBlock.cosmetic
    val siteProtectionRevision = AdBlockSiteStore.revision

    LaunchedEffect(site.id, adBlockReady, adBlockOn, adBlockCosmetic, siteProtectionRevision, generation) {
        engine.applyAdBlock(site)
    }

    val menuPreferencesRevision = MenuPreferences.revision
    LaunchedEffect(menuPreferencesRevision, generation) { menu.applyPreferences() }
    val configuration = LocalConfiguration.current
    LaunchedEffect(appearance, generation) { menu.applyAppearance(appearance) }
    LaunchedEffect(
        showBrowserBar,
        active,
        engine.documentRevision,
        engine.loading,
        engine.currentUrl,
        appearance,
        configuration.densityDpi,
        generation,
    ) {
        val visible = showBrowserBar && active
        if (visible) {
            browserBar.showAddress(engine.currentUrl ?: webView.url)
            browserBar.applyAppearance(appearance)
        }
        browserBar.visibility = if (visible) View.VISIBLE else View.GONE
    }
    LaunchedEffect(configuration.fontScale, configuration.densityDpi, configuration.orientation, generation) {
        menu.refreshLayout()
        findBar.updateConfiguration(configuration)
    }
    LaunchedEffect(engine.documentRevision, generation) { findBar.refreshDocument() }

    LaunchedEffect(appearance, generation, configuration.densityDpi) {
        findBar.applyAppearance(appearance)
        pickerBar.setBackgroundColor(appearance.surfaceColor)
        (pickerBar.getChildAt(0) as android.widget.TextView).setTextColor(appearance.foregroundColor)
        (pickerBar.getChildAt(1) as android.widget.Button).apply {
            backgroundTintList = null
            background = appearance.buttonBackground(context.resources.displayMetrics.density)
            setTextColor(appearance.accentForegroundColor)
        }
    }

    // Приоритет рендерера меняем только при смене видимости, а не на каждой рекомпозиции.
    LaunchedEffect(active, generation) {
        if (!active) {
            findBar.close()
            menu.expand(false)
        }
        webView.setRendererPriorityPolicy(
            if (active) WebView.RENDERER_PRIORITY_IMPORTANT else WebView.RENDERER_PRIORITY_BOUND,
            !active,
        )
    }

    // Смена сайта в меню: закрываем чужой попап и грузим адрес, только если он действительно другой.
    // На самом первом запуске открываем не корень сайта, а страницу, где пользователь остановился.
    var lastGeneration by remember { mutableIntStateOf(generation) }
    var firstLoad by remember { mutableStateOf(true) }
    LaunchedEffect(site.id, generation) {
        engine.closePopup()
        val target =
            when {
                firstLoad -> startUrl ?: site.url
                generation != lastGeneration -> engine.currentUrl?.takeIf(::isWebUrl) ?: site.url
                else -> site.url
            }
        lastGeneration = generation
        firstLoad = false
        if (!sameUrl(webView.url, target)) {
            webView.loadUrl(target)
        }
    }

    // Токен перезагрузки: ++ в Activity -> reload текущей страницы.
    var seenToken by remember { mutableIntStateOf(reloadToken) }
    LaunchedEffect(reloadToken) {
        if (reloadToken != seenToken) {
            seenToken = reloadToken
            webView.reload()
        }
    }

    // Выбор файла: WebChromeClient положил запрос в состояние, здесь показываем системный пикер.
    val filePicker =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val request = engine.takeChooser() ?: return@rememberLauncherForActivityResult
            request.complete(collectUris(result))
        }

    LaunchedEffect(engine.chooser) {
        val request = engine.chooser ?: return@LaunchedEffect
        val started = runCatching { filePicker.launch(request.intent()) }.isSuccess
        if (!started) {
            // Нет приложения для выбора файлов — обязательно отвечаем null, иначе input зависнет.
            engine.takeChooser()?.invalidate()
        }
    }

    DisposableEffect(findBar) {
        onDispose { findBar.dispose() }
    }

    DisposableEffect(menu) {
        onDispose { menu.dispose() }
    }

    DisposableEffect(engine) {
        onDispose {
            engine.dispose()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        protectionHost?.let { host ->
            SiteProtectionDialog(
                host = host,
                onDismiss = { protectionHost = null },
                onReload = {
                    protectionHost = null
                    engine.forceReload()
                },
            )
        }
        // key(generation): после краша рендерера container новый, и AndroidView должен подхватить именно его.
        key(generation) {
            AndroidView(factory = { container }, modifier = Modifier.fillMaxSize())
        }

        // Compose не рисует поверх AndroidView, поэтому индикатор и кнопку держим в Popup-окнах.
        if (active && engine.loading && engine.error == null) {
            val screenWidth = LocalConfiguration.current.screenWidthDp.dp
            Popup(
                alignment = Alignment.TopStart,
                properties = PopupProperties(focusable = false, clippingEnabled = false),
            ) {
                LinearProgressIndicator(
                    progress = { engine.progress / 100f },
                    modifier = Modifier.width(screenWidth).height(3.dp),
                    trackColor = Color.Transparent,
                )
            }
        }

        // Ошибка главного фрейма или сертификата: без диалога пользователь видит пустой экран.
        val errorText = engine.error
        if (errorText != null) {
            AlertDialog(
                onDismissRequest = { engine.error = null },
                title = { Text("Не удалось открыть страницу") },
                text = { Text(errorText) },
                confirmButton = {
                    TextButton(onClick = {
                        engine.error = null
                        webView.reload()
                    }) { Text("Повторить") }
                },
                dismissButton = {
                    TextButton(onClick = {
                        engine.error = null
                        webView.loadUrl(site.url)
                    }) { Text("На главную сайта") }
                },
            )
        }

        // Попап window.open(): свой WebView в диалоге на весь экран.
        val popupView = engine.popup
        if (popupView != null) {
            Dialog(
                onDismissRequest = { engine.closePopup() },
                properties =
                    DialogProperties(
                        usePlatformDefaultWidth = false,
                        decorFitsSystemWindows = false,
                    ),
            ) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(Modifier.fillMaxSize().systemBarsPadding()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = engine.popupTitle ?: engine.site?.title ?: "Окно сайта",
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(onClick = { engine.closePopup() }) {
                                Icon(Icons.Filled.Close, contentDescription = "Закрыть окно")
                            }
                        }
                        // key(popupView): попап может смениться (вложенный window.open) — factory вызывается один раз
                        // и без ключа в диалоге остался бы старый, уже уничтоженный WebView.
                        key(popupView) {
                            AndroidView(factory = { popupView }, modifier = Modifier.fillMaxSize())
                        }
                    }
                }
            }
        }

        // Полноэкранное видео: view из onShowCustomView рисуем поверх всего.
        val customView = engine.fullscreen
        if (customView != null) {
            Dialog(
                onDismissRequest = { engine.hideCustomView() },
                properties =
                    DialogProperties(
                        usePlatformDefaultWidth = false,
                        decorFitsSystemWindows = false,
                    ),
            ) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    AndroidView(factory = { customView }, modifier = Modifier.fillMaxSize())
                }
            }
        }

        val jsDialog = engine.jsDialog
        if (jsDialog != null) {
            JsDialogUi(dialog = jsDialog, onDone = { engine.finishDialog() })
        }
    }
}

/** Состояние и клиенты WebView. Обычные поля вместо Compose-состояния — клиенты живут вне композиции. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun JsDialogUi(
    dialog: JsDialogRequest,
    onDone: () -> Unit,
) {
    var text by remember(dialog) { mutableStateOf(dialog.defaultValue.orEmpty()) }

    val finish: (Boolean) -> Unit = { ok ->
        if (ok) {
            if (dialog.kind == JsDialogRequest.Kind.PROMPT) dialog.accept(text) else dialog.accept()
        } else {
            dialog.dismiss()
        }
        onDone()
    }

    AlertDialog(
        onDismissRequest = { finish(false) },
        title = {
            Text(
                when (dialog.kind) {
                    JsDialogRequest.Kind.ALERT -> "Сообщение сайта"
                    JsDialogRequest.Kind.CONFIRM -> "Подтвердите действие"
                    JsDialogRequest.Kind.PROMPT -> "Сайт спрашивает"
                },
            )
        },
        text = {
            Column {
                Text(dialog.message)
                if (dialog.kind == JsDialogRequest.Kind.PROMPT) {
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { finish(true) }) { Text("OK") } },
        dismissButton = {
            if (dialog.kind != JsDialogRequest.Kind.ALERT) {
                TextButton(onClick = { finish(false) }) { Text("Отмена") }
            }
        },
    )
}

/** Кнопка меню в стиле темы: обычный View внутри контейнера WebView, поэтому касания доходят всегда. */
