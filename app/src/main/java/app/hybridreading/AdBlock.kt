package app.hybridreading

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Состояние блокировки рекламы: галочки, разбор EasyList из ресурсов и счётчик заблокированного.
 *
 * Правила лежат в APK, приложение не скачивает списки из сети. Разбор занимает сотни
 * миллисекунд, поэтому идёт в фоновом потоке: до его окончания запросы пропускаются как есть.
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

    fun init(context: Context) {
        val stored = prefs(context)
        enabled = stored.getBoolean(KEY_ENABLED, true)
        cosmetic = stored.getBoolean(KEY_COSMETIC, true)
        if (enabled) prepare(context)
    }

    fun setEnabled(
        context: Context,
        value: Boolean,
    ) {
        if (enabled == value) return
        enabled = value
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
    }

    /** Разбор правил в фоне: один раз за запуск. */
    fun prepare(context: Context) {
        if (engineRef != null || loading) return
        loading = true
        val assets = context.applicationContext.assets
        thread(name = "adblock-load", isDaemon = true) {
            runCatching {
                // Списки лежат рядом в assets/adblock: EasyList — реклама западных сетей,
                // AdGuard Russian — русские сайты. Разбор один общий, правила складываются.
                val files = assets.list(DIR).orEmpty().filter { it.endsWith(".txt") }.sorted()
                val lines =
                    files.flatMap { name ->
                        assets.open("$DIR/$name").bufferedReader().useLines { it.toList() }
                    }
                AdBlockEngine.parse(lines.asSequence())
            }.onSuccess { parsed ->
                stats = parsed.stats
                engineRef = parsed
                ready = true
            }
            loading = false
        }
    }

    /**
     * Решение по запросу для [WebEngineState.shouldInterceptRequest]. Счётчик держим отдельно
     * от состояния Compose: при загрузке страницы счёт идёт сотнями, обновлять UI на каждый —
     * лишняя работа, публикуем один раз в конце загрузки.
     */
    fun shouldBlock(
        host: String,
        path: String,
        pageHost: String?,
    ): Boolean {
        if (!enabled) return false
        val engine = engineRef ?: return false
        if (!engine.shouldBlock(host, path, pageHost)) return false
        blocked.incrementAndGet()
        return true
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
        return engine.cosmeticCss(host)
    }

    private fun prefs(context: Context): SharedPreferences =
        prefs ?: context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .also { prefs = it }
}
