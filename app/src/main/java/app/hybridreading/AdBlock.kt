package app.hybridreading

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.webkit.ServiceWorkerClient
import android.webkit.ServiceWorkerController
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.io.ByteArrayInputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Состояние блокировки рекламы: галочки, разбор EasyList из ресурсов и счётчик заблокированного.
 *
 * Правила лежат в APK, приложение не скачивает списки из сети. Разбор занимает сотни
 * миллисекунд, поэтому идёт в фоне; первые сетевые запросы ждут правила до 5 секунд.
 */
internal object AdBlock {
    private const val PREFS = "adblock"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_COSMETIC = "cosmetic"
    private const val DIR = "adblock"

    private var prefs: SharedPreferences? = null

    /** Правила разобраны; до этого косметические правила не применяются. */
    var ready by mutableStateOf(false)
        private set

    /** Галочка «Блокировать рекламу»: сетевые правила. */
    var enabled by mutableStateOf(true)
        private set

    /** Галочка «Скрывать рекламные блоки»: косметические правила. */
    var cosmetic by mutableStateOf(true)
        private set

    /** Сколько запросов заблокировано за запуск: для строки на главной. */
    var blockedTotal by mutableIntStateOf(0)
        private set

    var stats by mutableStateOf<AdBlockEngine.Stats?>(null)
        private set

    var loadError by mutableStateOf<String?>(null)
        private set

    var journalRevision by mutableIntStateOf(0)
        private set

    @Volatile
    private var engineRef: AdBlockEngine? = null

    @Volatile
    private var loading = false

    private val blocked = AtomicInteger(0)
    private const val HOST_CACHE_LIMIT = 256
    private val hostCache =
        object : LinkedHashMap<String, String?>(HOST_CACHE_LIMIT, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String?>?): Boolean =
                size > HOST_CACHE_LIMIT
        }

    @Volatile private var firstLoad = CountDownLatch(1)
    private val cssCache = AdBlockCssCache()
    private val journal = AdBlockJournal()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val publish = Runnable { publishCounter() }

    @Volatile private var networkEnabled = true

    @Volatile private var serviceWorkerRegistered = false

    fun init(context: Context) {
        AdBlockSiteStore.init(context)
        val stored = prefs(context)
        enabled = stored.getBoolean(KEY_ENABLED, true)
        networkEnabled = enabled
        cosmetic = stored.getBoolean(KEY_COSMETIC, true)
        if (enabled || cosmetic) prepare(context)
    }

    /**
     * Service workers have their own process-wide request callback, independent of WebViewClient.
     * Регистрируем лениво при первом WebView, чтобы не поднимать Chromium на старте главной.
     */
    @Synchronized
    fun ensureServiceWorkerClient() {
        if (serviceWorkerRegistered) return
        runCatching {
            ServiceWorkerController.getInstance().setServiceWorkerClient(
                object : ServiceWorkerClient() {
                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                        intercept(request, null)
                },
            )
            serviceWorkerRegistered = true
        }
    }

    fun setEnabled(
        context: Context,
        value: Boolean,
    ) {
        if (enabled == value) return
        enabled = value
        networkEnabled = value
        prefs(context).edit { putBoolean(KEY_ENABLED, value) }
        if (value) prepare(context)
    }

    fun setCosmetic(
        context: Context,
        value: Boolean,
    ) {
        if (cosmetic == value) return
        cosmetic = value
        prefs(context).edit { putBoolean(KEY_COSMETIC, value) }
        if (value) prepare(context)
    }

    /** Разбор правил в фоне: один раз за запуск. */
    @Synchronized
    fun prepare(context: Context) {
        if (engineRef != null || loading) return
        loading = true
        loadError = null
        val latch = CountDownLatch(1)
        firstLoad = latch
        val assets = context.applicationContext.assets
        thread(name = "adblock-load", isDaemon = true) {
            runCatching {
                // Bundled advertising and tracking filters share one immutable engine.
                val files = assets.list(DIR).orEmpty().filter { it.endsWith(".txt") }.sorted()
                SiteDomains.registrableDomain("example.com")
                check(files.isNotEmpty()) { "Bundled filter files are missing" }
                AdBlockEngine.parseSources {
                    sequence {
                        for (name in files) {
                            assets.open("$DIR/$name").bufferedReader().use { reader ->
                                while (true) {
                                    val line = reader.readLine() ?: break
                                    yield(line)
                                }
                            }
                        }
                    }
                }
            }.onSuccess { parsed ->
                engineRef = parsed
                mainHandler.post {
                    stats = parsed.stats
                    ready = true
                }
            }.onFailure {
                mainHandler.post { loadError = "Не удалось загрузить правила. Попробуйте ещё раз." }
            }
            latch.countDown()
            loading = false
        }
    }

    /**
     * Решение по запросу для [WebEngineState.shouldInterceptRequest]. Счётчик держим отдельно
     * от состояния Compose: при загрузке страницы счёт идёт сотнями, обновлять UI на каждый —
     * лишняя работа, объединяем обновления и публикуем также в конце загрузки.
     */
    fun shouldBlock(
        host: String,
        path: String,
        pageHost: String?,
        resourceType: String? = null,
        requestUrl: String? = null,
        siteHost: String? = pageHost,
    ): Boolean {
        if (!networkEnabled || !AdBlockSiteStore.policy(siteHost).network) return false
        // Callbacks run off the UI thread: don't let a restored page bypass the first list load.
        if (engineRef == null && loading && Looper.myLooper() != Looper.getMainLooper()) {
            try {
                firstLoad.await(5, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return false
            }
        }
        val engine = engineRef ?: return false
        if (!engine.shouldBlock(host, path, pageHost, resourceType, requestUrl)) return false
        blocked.incrementAndGet()
        journal.record(siteHost, host, resourceType)
        // Coalesce updates, including ads loaded after onPageFinished and service-worker requests.
        mainHandler.removeCallbacks(publish)
        mainHandler.postDelayed(publish, 250)
        return true
    }

    fun intercept(
        request: WebResourceRequest,
        pageHost: String?,
    ): WebResourceResponse? {
        if (request.isForMainFrame || !networkEnabled) return null
        val uri = request.url ?: return null
        if (uri.scheme != "https" && uri.scheme != "http") return null
        val host = uri.host ?: return null
        val headers = request.requestHeaders.orEmpty()
        val referrer = headers.entries.firstOrNull { it.key.equals("Referer", true) }?.value
        // In subframes the Referer is a better initiator than the top-level page. SW may omit both.
        val initiator = referrer?.let { hostFromUrl(it) }?.takeIf { it.isNotEmpty() } ?: pageHost
        val path = (uri.encodedPath ?: "/") + (uri.encodedQuery?.let { "?$it" } ?: "")
        if (!shouldBlock(
                host,
                path,
                initiator,
                AdBlockRequest.resourceType(headers),
                uri.toString(),
                siteHost = pageHost ?: initiator,
            )
        ) {
            return null
        }
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            204,
            "No Content",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(ByteArray(0)),
        )
    }

    private fun hostFromUrl(url: String): String? {
        synchronized(hostCache) {
            if (hostCache.containsKey(url)) return hostCache[url]
        }
        val host = UrlTools.host(url)
        synchronized(hostCache) { hostCache[url] = host }
        return host
    }

    /** Опубликовать счётчик в интерфейс: вызывается по окончании загрузки страницы. */
    fun publishCounter() {
        val value = blocked.get()
        if (blockedTotal != value) blockedTotal = value
        journalRevision++
    }

    fun resetCounter() {
        blocked.set(0)
        journal.clear()
        publishCounter()
    }

    /** Косметический CSS для страницы этого сайта; пусто, если галочка снята. */
    fun cosmeticCss(host: String?): String {
        if (!cosmetic || !AdBlockSiteStore.policy(host).cosmetic) return ""
        val engine = engineRef ?: return ""
        val key = host?.lowercase()?.trimEnd('.')
        return cssCache.getOrPut(key) { engine.cosmeticCss(key) }
    }

    fun siteBlocked(host: String): Int = journal.count(host)

    fun recentBlocked(host: String): List<AdBlockJournal.Entry> = journal.recent(host)

    private fun prefs(context: Context): SharedPreferences =
        prefs ?: context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .also { prefs = it }
}
