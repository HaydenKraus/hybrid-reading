package app.hybridreading

import android.content.Context
import androidx.core.content.edit

/**
 * Где пользователь остановился: адрес страницы и позиция прокрутки.
 *
 * Зачем: ночью систему может выгрузить процесс, и утром страница открылась бы с корня сайта.
 * Здесь запоминается последняя страница, чтобы продолжить чтение с того же места.
 */
object ReadingState {
    private const val PREFS = "reading_state"
    private const val KEY_URL = "url"
    private const val KEY_SCROLL = "scroll"
    private const val KEY_SITE = "site"
    private const val KEY_POSITIONS = "positions"
    private const val POSITION_PREFIX = "scroll:"
    private const val PROGRESS_PREFIX = "progress:"
    private const val KEY_HOME = "was_home"
    private const val KEY_RECENT = "recent"
    private const val MAX_RECENT = 12

    /** Прокрутка в CSS-пикселях. Пустой siteId обозначает свободный просмотр. */
    fun save(
        context: Context,
        url: String,
        scroll: Float,
        siteId: String,
        progress: Float? = null,
        clearProgress: Boolean = false,
        title: String? = null,
    ) {
        if (!url.startsWith("https://") && !url.startsWith("http://")) return
        if ('\n' in url || '\r' in url || !scroll.isFinite() || scroll < 0f) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val previous = prefs.getString(KEY_URL, null)
        val migrate = previous != null && !prefs.contains(KEY_SITE)
        prefs.edit {
            if (previous != url || migrate) {
                val order =
                    prefs.getString(KEY_POSITIONS, null).orEmpty().lines().filter { it.isNotEmpty() }.toMutableList()
                if (migrate) {
                    val legacy = prefs.getFloat(KEY_SCROLL, -1f)
                    if (legacy >= 0f) {
                        order.add(previous)
                        putFloat(POSITION_PREFIX + previous, legacy)
                    }
                    remove(KEY_SCROLL)
                    remove("time")
                }
                order.remove(url)
                order.add(0, url)
                while (order.size > MAX_RECENT) {
                    val expired = order.removeAt(order.lastIndex)
                    remove(POSITION_PREFIX + expired)
                    remove(PROGRESS_PREFIX + expired)
                }
                putString(KEY_POSITIONS, order.joinToString("\n"))
            }
            putString(KEY_URL, url)
            putString(KEY_SITE, siteId)
            putFloat(POSITION_PREFIX + url, scroll)
            if (clearProgress) {
                remove(PROGRESS_PREFIX + url)
            } else if (progress != null && progress.isFinite()) {
                putFloat(PROGRESS_PREFIX + url, progress.coerceIn(0f, 1f))
            }
            if (title != null) {
                val current = prefs.getString(KEY_RECENT, null)
                putString(KEY_RECENT, updatedRecent(current, url, title, siteId))
            }
        }
    }

    /** Страница, на которой пользователь остановился — для списка «Продолжить чтение». */
    data class Recent(val url: String, val title: String, val siteId: String, val time: Long)

    /** Дописывает страницу в историю чтения (последние 12, без дублей по адресу). */
    fun rememberPage(
        context: Context,
        url: String,
        title: String,
        siteId: String,
    ) {
        if (!url.startsWith("http")) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val current = prefs.getString(KEY_RECENT, null)
        prefs.edit { putString(KEY_RECENT, updatedRecent(current, url, title, siteId)) }
    }

    /** Новая запись сверху; старые записи того же адреса заменяются, хвост обрезается до MAX_RECENT. */
    private fun updatedRecent(
        current: String?,
        url: String,
        title: String,
        siteId: String,
    ): String {
        val lines = current.orEmpty().lineSequence().filter { it.isNotBlank() }.toMutableList()
        val entry =
            listOf(url, title.replace('\t', ' ').replace('\n', ' '), siteId, System.currentTimeMillis().toString())
                .joinToString("\t")
        lines.removeAll { it.substringBefore('\t') == url }
        lines.add(0, entry)
        while (lines.size > MAX_RECENT) lines.removeAt(lines.size - 1)
        return lines.joinToString("\n")
    }

    /** Свежие страницы для домашней страницы, новые сверху. */
    fun recentPages(
        context: Context,
        limit: Int = 6,
    ): List<Recent> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_RECENT, null) ?: return emptyList()
        return raw.lineSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size < 4) return@mapNotNull null
                val time = parts[3].toLongOrNull() ?: return@mapNotNull null
                Recent(parts[0], parts[1], parts[2], time)
            }
            .take(limit)
            .toList()
    }

    fun forgetPage(
        context: Context,
        url: String,
    ) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val kept =
            prefs.getString(KEY_RECENT, null).orEmpty()
                .lineSequence()
                .filter { it.isNotBlank() && it.substringBefore('\t') != url }
                .joinToString("\n")
        prefs.edit { putString(KEY_RECENT, kept) }
    }

    /** Старые версии сохраняли URL без идентификатора сайта. */
    fun resumeUrl(
        context: Context,
        activeId: String?,
        activeUrl: String?,
    ): String? {
        if (activeId.isNullOrEmpty()) return null
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val url = prefs.getString(KEY_URL, null) ?: return null
        val siteId = prefs.getString(KEY_SITE, null)
        if (siteId != null) return url.takeIf { siteId == activeId }
        val host = activeUrl?.let(UrlTools::host) ?: return null
        return url.takeIf { UrlTools.host(it) == host }
    }

    fun browseUrl(context: Context): String? {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(KEY_SITE, null) != "") return null
        return prefs.getString(KEY_URL, null)
    }

    /** Сохранённая прокрутка для [url]; -1, если восстанавливать нечего. */
    fun scrollFor(
        context: Context,
        url: String,
    ): Float {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!prefs.contains(KEY_SITE) && prefs.getString(KEY_URL, null) == url) {
            return prefs.getFloat(KEY_SCROLL, -1f)
        }
        return prefs.getFloat(POSITION_PREFIX + url, -1f)
    }

    fun progressFor(
        context: Context,
        url: String,
    ): Float? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getFloat(PROGRESS_PREFIX + url, -1f)
            .takeIf { it in 0f..1f }

    /** Запоминает, был ли пользователь на домашней странице, а не на сайте. */
    fun saveHome(
        context: Context,
        atHome: Boolean,
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(KEY_HOME, atHome) }
    }

    fun wasHome(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_HOME, false)
}
