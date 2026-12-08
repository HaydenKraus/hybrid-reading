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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
    var blockedTotal by mutableStateOf(0)
        private set

    var stats by mutableStateOf<AdBlockEngine.Stats?>(null)
        private set

    @Volatile
    private var engineRef: AdBlockEngine? = null

    @Volatile
    private var loading = false

    private val blocked = AtomicInteger(0)
    private val firstLoad = CountDownLatch(1)
    private val cssCache =
        object : LinkedHashMap<String?, String>(16, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String?, String>): Boolean = size > 16
        }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val publish = Runnable { publishCounter() }

    @Volatile private var networkEnabled = true

    fun init(context: Context) {
        val stored = prefs(context)
        enabled = stored.getBoolean(KEY_ENABLED, true)
        networkEnabled = enabled
        cosmetic = stored.getBoolean(KEY_COSMETIC, true)
        if (enabled || cosmetic) prepare(context)
        // Service workers have their own process-wide request callback, independent of WebViewClient.
        runCatching {
            ServiceWorkerController.getInstance().setServiceWorkerClient(
                object : ServiceWorkerClient() {
                    override fun shouldInterceptRequest(request: WebResourceRequest): WebResourceResponse? =
                        intercept(request, null)
                },
            )
        }
    }

    fun setEnabled(
        context: Context,
        value: Boolean,
    ) {
        if (enabled == value) return
        enabled = value
        networkEnabled = value
        prefs(context).edit().putBoolean(KEY_ENABLED, value).apply()
        if (value) prepare(context)
    }

    fun setCosmetic(
        context: Context,
        value: Boolean,
    ) {
        if (cosmetic == value) return
        cosmetic = value
        prefs(context).edit().putBoolean(KEY_COSMETIC, value).apply()
        if (value) prepare(context)
    }

    /** Разбор правил в фоне: один раз за запуск. */
    @Synchronized
    fun prepare(context: Context) {
        if (engineRef != null || loading) return
        loading = true
        val assets = context.applicationContext.assets
        thread(name = "adblock-load", isDaemon = true) {
            runCatching {
                // Bundled advertising and tracking filters share one immutable engine.
                val files = assets.list(DIR).orEmpty().filter { it.endsWith(".txt") }.sorted()
                val lines =
                    files.flatMap { name ->
                        assets.open("$DIR/$name").bufferedReader().useLines { it.toList() }
                    }
                SiteDomains.registrableDomain("example.com")
                AdBlockEngine.parse(lines.asSequence())
            }.onSuccess { parsed ->
                engineRef = parsed
                mainHandler.post {
                    stats = parsed.stats
                    ready = true
                }
            }
            firstLoad.countDown()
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
    ): Boolean {
        if (!networkEnabled) return false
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
        val initiator = referrer?.let { UrlTools.host(it) }?.takeIf { it.isNotEmpty() } ?: pageHost
        val path = (uri.encodedPath ?: "/") + (uri.encodedQuery?.let { "?$it" } ?: "")
        if (!shouldBlock(host, path, initiator, AdBlockRequest.resourceType(headers), uri.toString())) return null
        return WebResourceResponse(
            "text/plain",
            "utf-8",
            204,
            "No Content",
            mapOf("Cache-Control" to "no-store"),
            ByteArrayInputStream(ByteArray(0)),
        )
    }

    /** Опубликовать счётчик в интерфейс: вызывается по окончании загрузки страницы. */
    fun publishCounter() {
        val value = blocked.get()
        if (blockedTotal != value) blockedTotal = value
    }

    fun resetCounter() {
        blocked.set(0)
        publishCounter()
    }

    /** Косметический CSS для страницы этого сайта; пусто, если галочка снята. */
    fun cosmeticCss(host: String?): String {
        if (!cosmetic) return ""
        val engine = engineRef ?: return ""
        return synchronized(cssCache) { cssCache.getOrPut(host) { engine.cosmeticCss(host) } }
    }

    private fun prefs(context: Context): SharedPreferences =
        prefs ?: context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .also { prefs = it }
}
