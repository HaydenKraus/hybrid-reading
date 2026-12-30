package app.hybridreading

import java.net.IDN
import java.net.InetAddress
import java.util.Locale

/** Registrable domains from the bundled ICANN and PRIVATE Public Suffix List; no network lookups. */
internal object SiteDomains {
    private class Rules(
        val exact: Set<String>,
        val wildcard: Set<String>,
        val exceptions: Set<String>,
    )

    private const val CACHE_LIMIT = 512
    private val cache =
        object : LinkedHashMap<String, String>(CACHE_LIMIT, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > CACHE_LIMIT
        }

    private val rules: Rules by lazy {
        val exact = HashSet<String>()
        val wildcard = HashSet<String>()
        val exceptions = HashSet<String>()
        checkNotNull(SiteDomains::class.java.getResourceAsStream("/public_suffix_list.dat")) {
            "Bundled Public Suffix List is missing"
        }.bufferedReader(Charsets.UTF_8).useLines { lines ->
            lines.forEach { raw ->
                val line = raw.trim().takeWhile { !it.isWhitespace() }
                if (line.isNotEmpty() && !line.startsWith("//")) {
                    when {
                        line.startsWith("!") -> exceptions += ascii(line.substring(1))
                        line.startsWith("*.") -> wildcard += ascii(line.substring(2))
                        else -> exact += ascii(line)
                    }
                }
            }
        }
        Rules(exact.toSet(), wildcard.toSet(), exceptions.toSet())
    }

    /** IP literals and hosts without a registrable parent retain their complete identity. */
    fun registrableDomain(host: String): String {
        synchronized(cache) { cache[host]?.let { return it } }
        val domain = computeRegistrableDomain(host)
        synchronized(cache) { cache[host] = domain }
        return domain
    }

    private fun computeRegistrableDomain(host: String): String {
        val name = normalize(host)
        if (name.isEmpty() || ':' in name || isIpv4(name)) return name
        val labels = name.split('.')
        if (labels.size < 2 || labels.any { it.isEmpty() }) return name
        val list = rules
        var suffixLabels = 1 // The PSL prevailing rule for an unknown TLD is '*'.
        for (index in labels.indices) {
            val suffix = labels.subList(index, labels.size).joinToString(".")
            val count = labels.size - index
            if (suffix in list.exceptions) {
                suffixLabels = count - 1
                break
            }
            if (suffix in list.exact) suffixLabels = maxOf(suffixLabels, count)
            if (index > 0 && suffix in list.wildcard) suffixLabels = maxOf(suffixLabels, count + 1)
        }
        return labels.takeLast(minOf(labels.size, suffixLabels + 1)).joinToString(".")
    }

    fun sameSite(
        first: String,
        second: String,
    ): Boolean {
        val firstSite = registrableDomain(first)
        return firstSite.isNotEmpty() && firstSite == registrableDomain(second)
    }

    private fun normalize(host: String): String {
        val name = host.trim().removeSurrounding("[", "]").trimEnd('.').lowercase(Locale.ROOT)
        if (':' in name) {
            // A colon forces Java's numeric IPv6 parser; a DNS hostname is never passed here.
            return runCatching { InetAddress.getByName(name).hostAddress?.lowercase(Locale.ROOT) ?: name }
                .getOrDefault(name)
        }
        val asciiName =
            if (name.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' || it == '_' }) {
                name
            } else {
                ascii(name)
            }
        return runCatching { asciiName.trimEnd('.') }.getOrDefault(name)
    }

    // Java/Android IDN uses an older Unicode table; newer valid PSL labels need ALLOW_UNASSIGNED.
    private fun ascii(host: String): String = IDN.toASCII(host, IDN.ALLOW_UNASSIGNED).lowercase(Locale.ROOT)

    private fun isIpv4(host: String): Boolean {
        val parts = host.split('.')
        return parts.size == 4 &&
            parts.all { part ->
                part.isNotEmpty() && part.all { it in '0'..'9' } && (part.toIntOrNull() ?: -1) in 0..255
            }
    }
}
