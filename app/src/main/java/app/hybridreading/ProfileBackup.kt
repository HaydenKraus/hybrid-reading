package app.hybridreading

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * Экспорт и импорт профиля: сайты, их названия, лимиты кэша и скрытые блоки.
 *
 * Куки и сессии сюда не попадают — вход на сайтах придётся выполнить заново, об этом
 * приложение честно пишет в диалоге импорта.
 */
object ProfileBackup {
    private const val VERSION = 1

    private const val MAX_BYTES = 4 * 1024 * 1024

    internal fun readProfile(input: InputStream): String {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            require(bytes.size() + count <= MAX_BYTES) { "Размер профиля превышает 4 МБ" }
            bytes.write(buffer, 0, count)
        }
        return bytes.toString("UTF-8")
    }

    internal fun exportBytes(context: Context): ByteArray {
        val data = buildJson(context).toByteArray()
        require(data.size <= MAX_BYTES) { "Размер профиля превышает 4 МБ" }
        return data
    }

    fun buildJson(context: Context): String {
        val sites = JSONArray()
        for (site in SitesStore.sites.value) {
            val hidden = JSONArray()
            HiddenBlocks.get(context, site.id).forEach { hidden.put(it) }
            sites.put(
                JSONObject().apply {
                    put("id", site.id)
                    put("title", site.title)
                    put("url", site.url)
                    put("limitMb", site.cacheLimitMb)
                    put("hidden", hidden)
                },
            )
        }
        val bookmarks = JSONArray()
        val protection = JSONObject()
        AdBlockSiteStore.policies().forEach { (host, policy) ->
            protection.put(host, JSONObject().put("network", policy.network).put("cosmetic", policy.cosmetic))
        }
        History.bookmarks(context).forEach { bookmark ->
            bookmarks.put(
                JSONObject().apply {
                    put("url", bookmark.url)
                    put("title", bookmark.title)
                },
            )
        }
        return JSONObject().apply {
            put("app", "Hybrid Reading")
            put("version", VERSION)
            put("exportedAt", System.currentTimeMillis())
            put("sites", sites)
            put("bookmarks", bookmarks)
            put("adBlock", AdBlock.enabled)
            put("adBlockCosmetic", AdBlock.cosmetic)
            put("siteProtection", protection)
            put("menu", MenuPreferences.exportJson(context))
            put(
                "appearance",
                JSONObject().apply {
                    val appearance = AppearanceStore.appearance.value
                    put("background", appearance.background)
                    put("accents", JSONArray(appearance.accents))
                    put("mode", appearance.mode.name)
                    put("buttonShape", appearance.buttonShape.name)
                },
            )
        }.toString(2)
    }

    /** Возвращает человекочитаемый итог или бросает исключение с понятным текстом. */
    fun restore(
        context: Context,
        json: String,
    ): String {
        val root =
            runCatching { JSONObject(json) }.getOrElse {
                throw IllegalArgumentException("Это не файл профиля Hybrid Reading")
            }
        val array =
            root.optJSONArray("sites")
                ?: throw IllegalArgumentException("В файле нет списка сайтов")
        if (array.length() == 0) throw IllegalArgumentException("В файле нет ни одного сайта")

        val restored = LinkedHashMap<String, Site>()
        val hiddenBySite = HashMap<String, List<String>>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val url = UrlTools.normalize(item.optString("url")) ?: continue
            val id = UrlTools.idFor(url) ?: continue
            val title = item.optString("title").trim().ifBlank { UrlTools.titleFor(url) }
            if (id in restored) continue
            restored[id] = Site(id, title, url, item.optInt("limitMb", 0).coerceAtLeast(0))
            val hidden = item.optJSONArray("hidden") ?: continue
            val list = ArrayList<String>()
            for (j in 0 until hidden.length()) {
                val selector = hidden.optString(j).trim()
                if (selector.isNotEmpty()) list += selector
            }
            hiddenBySite[id] = list.distinct()
        }
        if (restored.isEmpty()) throw IllegalArgumentException("Ни один сайт из файла не подошёл")

        SitesStore.replaceAll(restored.values.toList())
        HiddenBlocks.replaceForSites(context, hiddenBySite)
        val bookmarksArray = root.optJSONArray("bookmarks")
        if (bookmarksArray != null) {
            val bookmarks = ArrayList<History.Bookmark>()
            for (i in 0 until bookmarksArray.length()) {
                val item = bookmarksArray.optJSONObject(i) ?: continue
                val url = item.optString("url")
                if (!url.startsWith("http")) continue
                bookmarks += History.Bookmark(url, item.optString("title"))
            }
            History.replaceBookmarks(context, bookmarks)
        }
        if (root.has("adBlock")) AdBlock.setEnabled(context, root.optBoolean("adBlock", true))
        if (root.has("adBlockCosmetic")) AdBlock.setCosmetic(context, root.optBoolean("adBlockCosmetic", true))
        root.optJSONObject("siteProtection")?.let { protection ->
            val policies = HashMap<String, AdBlockSiteStore.Policy>()
            protection.keys().forEach { host ->
                protection.optJSONObject(host)?.let { item ->
                    policies[host] =
                        AdBlockSiteStore.Policy(
                            item.optBoolean("network", true), item.optBoolean("cosmetic", true),
                        )
                }
            }
            AdBlockSiteStore.replacePolicies(context, policies)
        }
        root.optJSONObject("menu")?.let { MenuPreferences.restoreJson(context, it) }
        root.optJSONObject("appearance")?.let { item ->
            val defaults = AppAppearance()
            val colors = item.optJSONArray("accents")
            val accents =
                if (colors != null && colors.length() in 1..3) {
                    (0 until colors.length()).map { colors.optInt(it, defaults.accents.first()) }
                } else {
                    defaults.accents
                }
            val fallbackMode =
                if (item.has("background") || item.has("accents")) AppearanceMode.CUSTOM else defaults.mode
            AppearanceStore.save(
                context,
                AppAppearance(
                    background = item.optInt("background", defaults.background),
                    accents = accents,
                    mode = AppearanceMode.entries.firstOrNull { it.name == item.optString("mode") } ?: fallbackMode,
                    buttonShape =
                        ButtonShape.entries.firstOrNull { it.name == item.optString("buttonShape") }
                            ?: defaults.buttonShape,
                ),
            )
        }
        val hiddenTotal = hiddenBySite.values.sumOf { it.size }
        return "Сайтов: ${restored.size}, скрытых блоков: $hiddenTotal"
    }

    /** Имя файла вида hybrid-reading-2026-11-25.json. */
    fun suggestedFileName(): String {
        val date = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
        return "hybrid-reading-$date.json"
    }
}
