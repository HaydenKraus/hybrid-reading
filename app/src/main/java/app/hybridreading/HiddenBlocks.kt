package app.hybridreading

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * Скрытые пользователем блоки: CSS-селекторы, которые прячутся на страницах конкретного сайта.
 * Хранится по одному ключу на сайт, селекторы разделены переводом строки.
 */
object HiddenBlocks {
    private const val PREFS = "hidden_blocks"
    private var prefs: SharedPreferences? = null
    private val cache = HashMap<String, Cached>()

    private class Cached(val selectors: List<String>, val css: String)

    private fun prefs(context: Context): SharedPreferences =
        prefs ?: context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .also { prefs = it }

    private fun cached(
        context: Context,
        siteId: String,
    ): Cached {
        synchronized(cache) { cache[siteId]?.let { return it } }
        val selectors =
            prefs(context).getString(siteId, null)
                ?.lineSequence()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toList()
                .orEmpty()
        val entry = Cached(selectors, cssOf(selectors))
        synchronized(cache) { cache[siteId] = entry }
        return entry
    }

    private fun cssOf(selectors: List<String>): String = selectors.joinToString("") { it + "{display:none!important}" }

    private fun store(
        siteId: String,
        selectors: List<String>,
    ) {
        synchronized(cache) { cache[siteId] = Cached(selectors, cssOf(selectors)) }
    }

    fun get(
        context: Context,
        siteId: String,
    ): List<String> = cached(context, siteId).selectors

    fun count(
        context: Context,
        siteId: String,
    ): Int = cached(context, siteId).selectors.size

    /** Возвращает false, если такой селектор уже скрыт. */
    @Synchronized
    fun add(
        context: Context,
        siteId: String,
        selector: String,
    ): Boolean {
        val clean = selector.trim()
        if (clean.isEmpty()) return false
        val current = get(context, siteId)
        if (clean in current) return false
        val updated = current + clean
        prefs(context).edit { putString(siteId, updated.joinToString("\n")) }
        store(siteId, updated)
        return true
    }

    @Synchronized
    fun remove(
        context: Context,
        siteId: String,
        selector: String,
    ) {
        val current = get(context, siteId)
        val updated = current.filterNot { it == selector.trim() }
        if (updated.size == current.size) return
        if (updated.isEmpty()) {
            prefs(context).edit { remove(siteId) }
        } else {
            prefs(context).edit { putString(siteId, updated.joinToString("\n")) }
        }
        store(siteId, updated)
    }

    @Synchronized
    internal fun replaceForSites(
        context: Context,
        rules: Map<String, List<String>>,
    ) {
        prefs(context).edit {
            // Импорт профиля заменяет весь набор: ключи сайтов, которых нет в файле, не должны оставаться.
            clear()
            for ((id, selectors) in rules) {
                if (selectors.isNotEmpty()) putString(id, selectors.joinToString("\n"))
            }
        }
        synchronized(cache) { cache.clear() }
    }

    @Synchronized
    fun clear(
        context: Context,
        siteId: String,
    ) {
        prefs(context).edit { remove(siteId) }
        synchronized(cache) { cache.remove(siteId) }
    }

    /** CSS, который прячет все сохранённые блоки сайта. */
    fun css(
        context: Context,
        siteId: String,
    ): String = cached(context, siteId).css
}
