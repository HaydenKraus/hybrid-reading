package app.hybridreading

/** Local, bounded diagnostics: domains and resource types only; never full browsing URLs. */
internal class AdBlockJournal(private val limit: Int = 100, private val siteLimit: Int = 64) {
    data class Entry(val pageHost: String?, val blockedHost: String, val resourceType: String?)

    private val entries = ArrayDeque<Entry>()
    private val counts = LinkedHashMap<String, Int>(16, 0.75f, true)

    @Synchronized
    fun record(
        pageHost: String?,
        blockedHost: String,
        resourceType: String?,
    ) {
        val page = AdBlockSiteStore.normalizeHost(pageHost)
        val host = AdBlockSiteStore.normalizeHost(blockedHost) ?: return
        if (page != null && siteLimit > 0) {
            counts[page] = (counts[page] ?: 0) + 1
            while (counts.size > siteLimit) counts.remove(counts.keys.first())
        }
        if (limit <= 0) return
        val type = resourceType?.takeIf { it in RESOURCE_TYPES }
        entries.addLast(Entry(page, host, type))
        while (entries.size > limit) entries.removeFirst()
    }

    @Synchronized
    fun count(host: String): Int {
        val key = AdBlockSiteStore.normalizeHost(host) ?: return 0
        return counts[key] ?: 0
    }

    @Synchronized
    fun recent(host: String): List<Entry> {
        val key = AdBlockSiteStore.normalizeHost(host) ?: return emptyList()
        return entries.filter { it.pageHost == key }.asReversed()
    }

    @Synchronized
    fun clear() {
        entries.clear()
        counts.clear()
    }

    companion object {
        private val RESOURCE_TYPES =
            setOf(
                "script", "image", "stylesheet", "font", "media", "object", "subdocument",
                "document", "xmlhttprequest", "websocket", "ping", "other",
            )
    }
}
