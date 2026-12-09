package app.hybridreading

/** Bound both the number of origins and the retained UTF-16 character storage. */
internal class AdBlockCssCache(
    private val maxEntries: Int = 16,
    private val maxBytes: Long = 4L * 1024 * 1024,
) {
    private val values = LinkedHashMap<String?, String>(16, 0.75f, true)
    internal var retainedBytes: Long = 0
        private set
    internal val size: Int get() = values.size

    @Synchronized
    fun getOrPut(
        host: String?,
        create: () -> String,
    ): String {
        values[host]?.let { return it }
        val value = create()
        val bytes = value.length.toLong() * 2
        if (maxEntries <= 0 || bytes > maxBytes) return value
        while (values.isNotEmpty() && (values.size >= maxEntries || retainedBytes + bytes > maxBytes)) {
            val eldest = values.entries.iterator().next()
            retainedBytes -= eldest.value.length.toLong() * 2
            values.remove(eldest.key)
        }
        values[host] = value
        retainedBytes += bytes
        return value
    }
}
