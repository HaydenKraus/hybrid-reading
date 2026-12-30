package app.hybridreading

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    /** Ссылка из внешнего intent: WebView создаётся позже, поэтому адрес запоминаем. */
    private var pendingUrl by mutableStateOf<String?>(null)
    private var pendingUpdates by mutableStateOf(false)

    private val ui = Handler(Looper.getMainLooper())
    private val pauseTimers = Runnable { WebHolder.pauseTimers() }

    /** Один фоновый поток на сброс кук: не создаём новый Thread на каждый уход в фон. */
    private companion object {
        val cookieFlush: ExecutorService =
            Executors.newSingleThreadExecutor { task ->
                Thread(task, "cookie-flush").apply { isDaemon = true }
            }
    }

    /** Экран погас — гасим WebView целиком; включился — возвращаем к жизни. */
    private val screenReceiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context?,
                intent: Intent?,
            ) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        WebHolder.engineRef?.savePosition()
                        WebHolder.onScreenOff()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        val started = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                        WebHolder.onScreenOn(started)
                    }
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingUrl = if (savedInstanceState == null) safeWebUrl(intent?.dataString) else null
        pendingUpdates = savedInstanceState == null && intent?.action == UpdateMonitor.ACTION_SHOW_UPDATES
        ContextCompat.registerReceiver(
            this,
            screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_SCREEN_ON)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        enableEdgeToEdge()
        setContent {
            InkTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxSize().systemBarsPadding()) {
                        val context = LocalContext.current
                        val notifications =
                            rememberLauncherForActivityResult(
                                ActivityResultContracts.RequestPermission(),
                            ) { granted ->
                                if (granted) UpdateMonitor.setEnabled(context, true)
                                UiState.resumeTick++
                            }
                        LaunchedEffect(Unit) {
                            if (UpdateMonitor.shouldRequestPermission(context)) {
                                UpdateMonitor.markPermissionRequested(context)
                                notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                        // Утром открываем ту страницу, где остановились, а не корень сайта.
                        val startUrl =
                            remember {
                                val active = SitesStore.active.value
                                ReadingState.resumeUrl(context, active?.id, active?.url)
                            }
                        val browseUrl = remember { ReadingState.browseUrl(context) }
                        AppRoot(
                            pendingUrl = pendingUrl,
                            startUrl = startUrl,
                            startAtHome = remember { ReadingState.wasHome(context) },
                            browseUrl = browseUrl,
                            onPendingHandled = { pendingUrl = null },
                            onExit = { finish() },
                            showUpdates = pendingUpdates,
                            onUpdatesHandled = { pendingUpdates = false },
                        )
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        UiState.resumeTick++
        ui.removeCallbacks(pauseTimers)
        WebHolder.resumeTimers()
        WebHolder.webView?.onResume()
        WebHolder.engineRef?.resumePopup()
    }

    override fun onPause() {
        WebHolder.engineRef?.savePosition()
        super.onPause()
    }

    // Куки сбрасываем на диск в фоне: синхронный flush() в onStop — это дисковый I/O в главном потоке.
    override fun onStop() {
        // Запоминаем место чтения и последнюю страницу одной транзакцией:
        // если систему ночью всё-таки выгрузит, откроем ту же страницу.
        WebHolder.engineRef?.savePosition(withRecent = !UiState.atHome)
        // И то, где пользователь был: на главной странице или на сайте.
        ReadingState.saveHome(this, UiState.atHome)
        // История чтения для домашней страницы: адрес, заголовок и сайт.
        // При открытой главе в новом окне активна именно она, а не скрытая под ней страница.
        val engine = WebHolder.engineRef
        val page =
            engine?.activePage()
                ?: WebHolder.webView?.url?.takeIf(::isWebUrl)?.let { it to UiState.pageTitle }
        if (!UiState.atHome && page != null) {
            val (url, title) = page
            val siteId =
                engine?.site?.id
                    ?.takeIf { id -> SitesStore.sites.value.any { it.id == id } }.orEmpty()
            History.add(this, url, title, siteId)
        }
        cookieFlush.execute { runCatching { CookieManager.getInstance().flush() } }
        WebHolder.webView?.onPause()
        WebHolder.engineRef?.pausePopup()
        // Короткие переходы (OAuth-попап, выбор файла) не рвём: таймеры гасим через 10 секунд в фоне.
        ui.postDelayed(pauseTimers, 10_000)
        super.onStop()
    }

    override fun onDestroy() {
        ui.removeCallbacks(pauseTimers)
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == UpdateMonitor.ACTION_SHOW_UPDATES) pendingUpdates = true
        safeWebUrl(intent.dataString)?.let { pendingUrl = it }
    }

    /**
     * Ссылку из внешнего intent отдаём WebView только если это http/https.
     * Activity экспортирована, а loadUrl("javascript:...") выполнил бы чужой код в контексте сайта.
     */
    private fun safeWebUrl(raw: String?): String? = raw?.let { UrlTools.normalize(it) }
}

/** Что показывать при следующем запуске: главную или сайт. Живёт вне композиции. */
object UiState {
    @Volatile
    var atHome: Boolean = false

    /** Счётчик возвратов в приложение: по нему домашняя страница перечитывает историю чтения. */
    var resumeTick by mutableIntStateOf(0)

    /** Заголовок открытой страницы — для списка «Продолжить чтение». */
    @Volatile
    var pageTitle: String = ""
}

@Composable
private fun AppRoot(
    pendingUrl: String?,
    startUrl: String?,
    startAtHome: Boolean,
    browseUrl: String?,
    onPendingHandled: () -> Unit,
    onExit: () -> Unit,
    showUpdates: Boolean,
    onUpdatesHandled: () -> Unit,
) {
    val site by SitesStore.active.collectAsState()
    val sites by SitesStore.sites.collectAsState()
    val context = LocalContext.current
    var browseSite by remember {
        mutableStateOf(browseUrl?.let { Site("browse:0", "Поиск", it) })
    }
    val currentSite = browseSite ?: site
    var addPage by remember { mutableStateOf<Pair<String, String>?>(null) }

    var drawer by remember { mutableStateOf(false) }
    var historyScreen by remember { mutableStateOf(false) }
    var settingsRequest by remember { mutableStateOf(false) }
    var home by remember { mutableStateOf(startAtHome || currentSite == null) }
    var reloadToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(showUpdates) {
        if (showUpdates) {
            home = true
            historyScreen = false
            drawer = false
        }
    }

    // Сайтов нет — показывать нечего, кроме домашней страницы.
    LaunchedEffect(currentSite) { if (currentSite == null) home = true }

    // Какое состояние показывать при следующем запуске (главная или сайт).
    LaunchedEffect(home) {
        UiState.atHome = home
        ReadingState.saveHome(context, home)
    }

    fun showHome() {
        if (!home) {
            WebHolder.engineRef?.savePosition(withRecent = true)
        }
        home = true
    }

    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

    BackHandler(enabled = true) {
        when {
            historyScreen -> historyScreen = false
            drawer -> drawer = false
            home -> if (currentSite == null) onExit() else home = false
            WebHolder.goBack() -> Unit
            browseSite != null -> {
                showHome()
                browseSite = null
            }
            else -> onExit()
        }
    }

    var loadRequest by remember { mutableStateOf<String?>(null) }
    var browseSequence by remember { mutableIntStateOf(0) }

    fun openBrowse(url: String) {
        browseSequence++
        browseSite = Site("browse:$browseSequence", "Поиск", url)
        home = false
        drawer = false
        historyScreen = false
        loadRequest = null
    }
    LaunchedEffect(loadRequest) {
        val target = loadRequest ?: return@LaunchedEffect
        withFrameNanos { }
        WebHolder.webView?.let { if (it.url != target) it.loadUrl(target) }
        loadRequest = null
    }

    // Внешняя ссылка: грузим после того, как WebView создан.
    LaunchedEffect(pendingUrl) {
        val target = pendingUrl ?: return@LaunchedEffect
        openBrowse(target)
        onPendingHandled()
    }

    Box(Modifier.fillMaxSize()) {
        currentSite?.let { current ->
            WebScreen(
                site = current,
                active = !drawer && !home && !historyScreen,
                behindDrawer = drawer && !home && !historyScreen,
                reloadToken = reloadToken,
                startUrl = if (browseSite == null) startUrl else null,
                showBrowserBar = browseSite != null,
                onAddCurrentPage = { url, title -> addPage = url to title },
                onOpenSites = { drawer = true },
                onHome = { showHome() },
                onSettings = {
                    settingsRequest = true
                    historyScreen = false
                    drawer = false
                    showHome()
                },
                onPageSeen = { url, title ->
                    History.add(context, url, title, current.id.takeIf { id -> sites.any { it.id == id } }.orEmpty())
                },
                onHistory = { historyScreen = true },
                onPageTitle = { UiState.pageTitle = it },
            )
        }

        if (home || currentSite == null) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                HomeScreen(
                    sites = sites,
                    activeId = site?.id,
                    recents =
                        remember(home, sites, UiState.resumeTick) {
                            ReadingState.recentPages(context)
                        },
                    versionName = BuildConfig.VERSION_NAME,
                    checkUpdatesOnOpen = showUpdates,
                    onUpdatesOpened = onUpdatesHandled,
                    openSettings = settingsRequest,
                    onSettingsOpened = { settingsRequest = false },
                    onOpenSite = {
                        browseSite = null
                        SitesStore.select(it.id)
                        home = false
                    },
                    onContinue = { recent ->
                        val saved = sites.firstOrNull { it.id == recent.siteId }
                        if (saved == null) {
                            openBrowse(recent.url)
                        } else {
                            browseSite = null
                            SitesStore.select(saved.id)
                            home = false
                            loadRequest = recent.url
                        }
                    },
                    onAddSite = { url, title, limit, zoom, dark ->
                        val error = SitesStore.add(url, title, limit, zoom, dark).exceptionOrNull()?.message
                        // Добавили — сразу открываем сайт, чтобы не искать его в списке.
                        if (error == null) {
                            browseSite = null
                            home = false
                        }
                        error
                    },
                    onMenu = { drawer = true },
                    onHistory = { historyScreen = true },
                    onBrowse = { openBrowse(it) },
                )
            }
        }

        if (historyScreen) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                HistoryScreen(
                    onBack = { historyScreen = false },
                    onOpen = { url, siteId ->
                        val saved = sites.firstOrNull { it.id == siteId }
                        if (saved == null) {
                            openBrowse(url)
                        } else {
                            browseSite = null
                            SitesStore.select(saved.id)
                            historyScreen = false
                            home = false
                            loadRequest = url
                        }
                    },
                )
            }
        }

        AnimatedVisibility(
            visible = drawer,
            enter = fadeIn(tween(190)),
            exit = fadeOut(tween(170)),
        ) {
            SitesDrawerContent(
                sites = sites,
                activeId = site?.id,
                onSelect = {
                    browseSite = null
                    SitesStore.select(it.id)
                    drawer = false
                    home = false
                },
                onAdd = { url, title, limit, zoom, dark ->
                    val error = SitesStore.add(url, title, limit, zoom, dark).exceptionOrNull()?.message
                    // Добавили — сразу открываем сайт: меню закрываем, чтобы не искать его в списке.
                    if (error == null) {
                        browseSite = null
                        drawer = false
                        home = false
                    }
                    error
                },
                onUpdate = { target, url, title, limit, zoom, dark ->
                    SitesStore.update(target.id, url, title, limit, zoom, dark).exceptionOrNull()?.message
                },
                onDelete = { target, wipeData ->
                    SitesStore.remove(target.id)
                    SiteCache.clearStats(context, target.id)
                    if (wipeData) {
                        SiteCache.clearAll(context, target.url) { count ->
                            val what = if (count >= 0) "Сайт удалён, данных удалено: $count" else "Сайт удалён"
                            toast(what)
                        }
                    } else {
                        toast("Сайт удалён, данные оставлены")
                    }
                },
                onMeasureSiteCache = { target, force, callback ->
                    SiteCache.measure(context, target.url, target.id, force = force, onDone = callback)
                },
                onRecountResult = { target, bytes ->
                    toast(
                        if (bytes != null) {
                            "Кэш «${target.title}»: ${formatBytes(bytes)}"
                        } else {
                            "Не удалось измерить кэш"
                        },
                    )
                },
                onPreviewHiddenBlock = { _, selector -> WebHolder.previewHidden(selector) },
                onClearSiteCache = { target, full ->
                    val done: (Int) -> Unit = { count ->
                        val what = if (full) "Сайт очищен" else "Кэш глав очищен"
                        toast(if (count >= 0) "$what, объектов: $count" else "$what")
                        if (full) WebHolder.reload()
                    }
                    if (full) {
                        SiteCache.clearAll(context, target.url, done)
                    } else {
                        SiteCache.clearChapters(context, target.url, done)
                    }
                },
                onReload = {
                    drawer = false
                    reloadToken++
                },
                onRefreshSite = { target ->
                    browseSite = null
                    SitesStore.select(target.id)
                    drawer = false
                    home = false
                    reloadToken++
                },
                onHome = {
                    drawer = false
                    showHome()
                },
                onClose = { drawer = false },
                onBrowse = { openBrowse(it) },
            )
        }
        addPage?.let { (url, title) ->
            SiteEditorDialog(
                initial = null,
                initialUrl = url,
                initialTitle = title,
                onDismiss = { addPage = null },
                onSave = { address, name, limit, zoom, dark ->
                    val normalized = UrlTools.normalize(address)
                    val existing = sites.firstOrNull { it.id == normalized?.let(UrlTools::idFor) }
                    if (existing != null) {
                        "Этот сайт уже добавлен. Его настройки сохранены."
                    } else {
                        val result = SitesStore.add(address, name, limit, zoom, dark)
                        if (result.isSuccess) {
                            browseSite = null
                            addPage = null
                            home = false
                            loadRequest = normalized
                        }
                        result.exceptionOrNull()?.message
                    }
                },
            )
        }
    }
}
