package app.hybridreading

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import java.util.concurrent.Executors

/**
 * История посещений и закладки.
 *
 * История — строки «адрес \t заголовок \t сайт \t время», до 500 записей, без дублей по адресу.
 * Закладки — отдельный список «адрес \t заголовок», попадает в экспорт профиля.
 */
object History {
    private const val PREFS = "history"
    private const val KEY_HISTORY = "items"
    private const val KEY_BOOKMARKS = "bookmarks"
    private const val MAX = 500

    var bookmarkRevision by mutableIntStateOf(0)
        private set

    data class Entry(val url: String, val title: String, val siteId: String, val time: Long)

    private val lock = Any()
    private val cache = ArrayList<Entry>()
    private var loaded = false
    private var generation = 0L
    private val writer =
        Executors.newSingleThreadExecutor { task ->
            Thread(task, "history-writer").apply { isDaemon = true }
        }

    fun add(
        context: Context,
        url: String,
        title: String,
        siteId: String,
    ) {
        if (!url.startsWith("http")) return
        val cleanTitle = title.replace('\t', ' ').replace('\n', ' ').trim()
        val entry = Entry(url, cleanTitle, siteId, System.currentTimeMillis())
        val target: Context = context.applicationContext
        val entries: List<Entry>
        val writeGeneration: Long
        synchronized(lock) {
            ensureLoaded(target)
            val top = cache.firstOrNull()
            if (top != null && top.url == url && top.title == cleanTitle && top.siteId == siteId) return
            cache.removeAll { it.url == url }
            cache.add(0, entry)
            while (cache.size > MAX) cache.removeAt(cache.size - 1)
            entries = cache.toList()
            writeGeneration = ++generation
        }
        writer.execute {
            val snapshot = entries.joinToString("\n") { row(it) }
            synchronized(lock) {
                if (generation == writeGeneration) {
                    prefs(target).edit { putString(KEY_HISTORY, snapshot) }
                }
            }
        }
    }

    fun list(
        context: Context,
        query: String = "",
        limit: Int = 300,
    ): List<Entry> {
        val snapshot: List<Entry>
        synchronized(lock) {
            ensureLoaded(context.applicationContext)
            snapshot = cache.toList()
        }
        val needle = query.trim().lowercase()
        if (needle.isEmpty()) return snapshot.take(limit)
        return snapshot
            .filter { it.title.lowercase().contains(needle) || it.url.lowercase().contains(needle) }
            .take(limit)
    }

    fun clear(context: Context) {
        val target: Context = context.applicationContext
        val clearGeneration =
            synchronized(lock) {
                ensureLoaded(target)
                cache.clear()
                ++generation
            }
        // Удаление идёт через тот же writer, что и записи: иначе старый apply() мог бы завершиться позже очистки.
        writer.execute {
            synchronized(lock) {
                if (generation == clearGeneration) prefs(target).edit { remove(KEY_HISTORY) }
            }
        }
    }

    private fun ensureLoaded(context: Context) {
        if (loaded) return
        loaded = true
        val raw = prefs(context).getString(KEY_HISTORY, null).orEmpty()
        cache.clear()
        raw.lineSequence()
            .filter { it.isNotBlank() }
            .forEach { line ->
                val parts = line.split('\t')
                if (parts.size >= 4) {
                    cache.add(Entry(parts[0], parts[1], parts[2], parts[3].toLongOrNull() ?: 0L))
                }
            }
    }

    private fun row(entry: Entry): String =
        listOf(entry.url, entry.title, entry.siteId, entry.time.toString()).joinToString("\t")

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    // --- закладки

    data class Bookmark(val url: String, val title: String)

    fun bookmarks(context: Context): List<Bookmark> =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_BOOKMARKS, null)
            .orEmpty()
            .lineSequence()
            .filter { it.contains('\t') }
            .map { Bookmark(it.substringBefore('\t'), it.substringAfter('\t')) }
            .toList()

    fun isBookmarked(
        context: Context,
        url: String,
    ): Boolean = bookmarks(context).any { it.url == url }

    /** Возвращает true, если страница теперь в закладках. */
    fun toggleBookmark(
        context: Context,
        url: String,
        title: String,
    ): Boolean {
        if (!url.startsWith("http")) return false
        val current = bookmarks(context).toMutableList()
        val exists = current.any { it.url == url }
        if (exists) {
            current.removeAll { it.url == url }
        } else {
            val cleanTitle = title.replace('\t', ' ').replace('\n', ' ').trim()
            current.add(0, Bookmark(url, cleanTitle))
        }
        saveBookmarks(context, current)
        return !exists
    }

    fun removeBookmark(
        context: Context,
        url: String,
    ) {
        val current = bookmarks(context).filterNot { it.url == url }
        saveBookmarks(context, current)
    }

    fun replaceBookmarks(
        context: Context,
        items: List<Bookmark>,
    ) {
        saveBookmarks(context, items)
    }

    private fun saveBookmarks(
        context: Context,
        items: List<Bookmark>,
    ) {
        val text = items.joinToString("\n") { it.url + "\t" + it.title }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putString(KEY_BOOKMARKS, text) }
        bookmarkRevision++
    }
}
