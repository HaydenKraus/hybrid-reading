package app.hybridreading

/** Подмножество ABP/AdGuard без исполнения кода из списков; неясные модификаторы пропускаются. */
internal class AdBlockEngine private constructor(
    private val hosts: Map<String, List<NetworkRule>>,
    private val tokens: Map<String, List<NetworkRule>>,
    private val unindexed: List<NetworkRule>,
    private val genericCosmetic: List<CosmeticRule>,
    private val domainCosmetic: Map<String, List<CosmeticRule>>,
    private val pageExceptions: List<PageException>,
    val stats: Stats,
) {
    private val asciiTokens: Map<Long, List<NetworkRule>> =
        buildMap {
            for ((token, rules) in tokens) {
                packToken(token)?.let { put(it, rules) }
            }
        }

    class Stats(
        val lines: Int,
        val hostRules: Int,
        val pathRules: Int,
        val cosmeticRules: Int,
        val skippedRules: Int,
    )

    private class Domains(val include: Set<String>, val exclude: Set<String>) {
        fun matches(host: String?): Boolean {
            if (include.isEmpty() && exclude.isEmpty()) return true
            if (host.isNullOrEmpty()) return false
            val suffixes = suffixes(host)
            return suffixes.none { it in exclude } && (include.isEmpty() || suffixes.any { it in include })
        }
    }

    private class NetworkRule(
        val pattern: Regex?,
        val priority: Int,
        val domains: Domains,
        val thirdParty: Boolean?,
        val types: Set<String>,
        val excludedTypes: Set<String>,
    ) {
        fun matches(
            url: String,
            page: String?,
            third: Boolean?,
            type: String?,
        ): Boolean {
            if (!domains.matches(page) || (thirdParty != null && thirdParty != third)) return false
            if (types.isNotEmpty() || excludedTypes.isNotEmpty()) {
                if (type == null || type in excludedTypes || (types.isNotEmpty() && type !in types)) return false
            }
            return pattern?.containsMatchIn(url) ?: true
        }
    }

    private class CosmeticRule(val selector: String, val domains: Domains, val exception: Boolean)

    /** Whole-host exceptions only: cosmeticCss has no URL or parent-frame context. */
    private class PageException(
        val host: String?,
        val domains: Domains,
        val options: Set<String>,
    ) {
        fun matches(page: String?): Boolean =
            !page.isNullOrEmpty() && domains.matches(page) &&
                (host == null || page == host || page.endsWith(".$host"))
    }

    /** resourceType берётся только из достоверных заголовков; null означает неизвестный тип. */
    fun shouldBlock(
        host: String,
        path: String,
        pageHost: String?,
        resourceType: String? = null,
        requestUrl: String? = null,
    ): Boolean {
        val request = host.lowercase().trimEnd('.')
        if (request.isEmpty()) return false
        val page = pageHost?.lowercase()?.trimEnd('.')
        val third = page?.takeIf { it.isNotEmpty() }?.let { !sameSite(request, it) }
        val url = requestUrl ?: "https://$request$path"
        val type = resourceType?.lowercase()?.let { TYPE_NAMES[it] ?: it }
        // $document disables URL filtering for the entire page, including $important rules.
        if (pageExceptions.any { "document" in it.options && it.matches(page) }) return false
        var priority = 0

        fun inspect(rules: List<NetworkRule>?) {
            rules?.forEach { rule ->
                if (rule.priority > priority && rule.matches(url, page, third, type)) priority = rule.priority
            }
        }
        suffixes(request).forEach { inspect(hosts[it]) }
        // Пять букв из обязательного литерала: URL проверяется без обхода всех общих правил.
        if (isPrintableAscii(url)) {
            val seen = PackedSet(url.length)
            var packed = 0L
            var windows = 0
            for (char in url) {
                val code = (if (char in 'A'..'Z') char.code + 32 else char.code).toLong()
                packed = ((packed shl 7) or code) and PACK_MASK
                windows++
                if (windows >= TOKEN_LENGTH && seen.add(packed)) inspect(asciiTokens[packed])
            }
        } else {
            val lower = url.lowercase()
            val seen = HashSet<String>()
            for (i in 0..lower.length - TOKEN_LENGTH) {
                val token = lower.substring(i, i + TOKEN_LENGTH)
                if (seen.add(token)) inspect(tokens[token])
            }
        }
        inspect(unindexed)
        return priority == 1 || priority == 3
    }

    private class PackedSet(expectedSize: Int) {
        private var table = LongArray(tableSize(expectedSize))
        private var size = 0

        fun add(value: Long): Boolean {
            if ((size + 1) * 4 >= table.size * 3) rehash()
            val mask = table.size - 1
            var index = slot(value, mask)
            while (true) {
                val current = table[index]
                if (current == 0L) {
                    table[index] = value
                    size++
                    return true
                }
                if (current == value) return false
                index = (index + 1) and mask
            }
        }

        private fun rehash() {
            val old = table
            table = LongArray(old.size * 2)
            size = 0
            for (value in old) {
                if (value != 0L) add(value)
            }
        }

        private fun slot(
            value: Long,
            mask: Int,
        ): Int {
            var x = value xor (value ushr 35)
            x *= -0x61c8864680b583ebL
            x = x xor (x ushr 32)
            return x.toInt() and mask
        }

        private fun tableSize(expected: Int): Int {
            var capacity = 8
            val needed = maxOf(8, expected * 2)
            while (capacity < needed) capacity = capacity shl 1
            return capacity
        }
    }

    /** Каждый селектор изолирован: неподдержанный CSS не отменяет остальные правила. */
    fun cosmeticCss(pageHost: String?): String {
        val page = pageHost?.lowercase()?.trimEnd('.')
        val pageOptions = pageExceptions.filter { it.matches(page) }.flatMap { it.options }.toSet()
        if ("document" in pageOptions || "elemhide" in pageOptions) return ""
        val selected = LinkedHashSet<String>()
        val exceptions = HashSet<String>()

        fun collect(rules: List<CosmeticRule>?) {
            rules?.forEach { rule ->
                if (rule.domains.matches(page)) {
                    if (rule.exception) exceptions += rule.selector else selected += rule.selector
                }
            }
        }
        if ("generichide" in pageOptions) {
            // Preserve generic #@# exceptions while skipping generic ## hiding rules.
            collect(genericCosmetic.filter { it.exception })
        } else {
            collect(genericCosmetic)
        }
        suffixes(page).forEach { collect(domainCosmetic[it]) }
        selected.removeAll(exceptions)
        return selected.joinToString("") { "$it{display:none!important}" }
    }

    companion object {
        private const val TOKEN_LENGTH = 5
        private const val PACK_MASK = (1L shl (7 * TOKEN_LENGTH)) - 1

        private fun isPrintableAscii(value: String): Boolean = value.all { it.code in 32..126 }

        private fun packToken(token: String): Long? {
            if (token.length != TOKEN_LENGTH) return null
            var packed = 0L
            for (char in token) {
                val code = char.code
                if (code !in 32..126) return null
                packed = (packed shl 7) or code.toLong()
            }
            return packed
        }

        private val TYPE_NAMES =
            mapOf(
                "script" to "script", "image" to "image", "stylesheet" to "stylesheet", "font" to "font",
                "media" to "media", "object" to "object", "object-subrequest" to "object",
                "subdocument" to "subdocument", "document" to "document", "xmlhttprequest" to "xmlhttprequest",
                "xhr" to "xmlhttprequest", "websocket" to "websocket", "ping" to "ping", "other" to "other",
            )
        private val UNSUPPORTED_SELECTOR =
            listOf(
                ":style(", ":remove(", ":has-text(", ":matches-", ":-abp-", ":xpath(", ":upward(",
                ":nth-ancestor(", ":remove-attr(", ":remove-class(", ":watch-attr(", ":contains(", "{{", "{%",
            )

        private fun suffixes(host: String?): List<String> {
            if (host.isNullOrEmpty()) return emptyList()
            val result = ArrayList<String>()
            var from = 0
            while (from < host.length) {
                result += host.substring(from)
                val dot = host.indexOf('.', from)
                if (dot < 0) break
                from = dot + 1
            }
            return result
        }

        fun registrableDomain(host: String): String = SiteDomains.registrableDomain(host)

        fun sameSite(
            a: String,
            b: String,
        ): Boolean = SiteDomains.sameSite(a, b)

        fun parse(lines: Sequence<String>): AdBlockEngine {
            // Preserve support for once-consumed sequences; production uses reopenable assets instead.
            val buffered = usefulLines(lines).toList()
            return parseSources { buffered.asSequence() }
        }

        /** Two bounded passes: collect only badfilter keys, then build rules directly from reopened files. */
        fun parseSources(openLines: () -> Sequence<String>): AdBlockEngine {
            val hosts = HashMap<String, MutableList<NetworkRule>>()
            val tokens = HashMap<String, MutableList<NetworkRule>>()
            val unindexed = ArrayList<NetworkRule>()
            val generic = ArrayList<CosmeticRule>()
            val cosmetic = HashMap<String, MutableList<CosmeticRule>>()
            val pageExceptions = ArrayList<PageException>()
            val disabled =
                usefulLines(openLines()).filter { it.contains("badfilter") }.mapNotNull { line ->
                    val dollar = line.lastIndexOf('$')
                    if (dollar < 0) return@mapNotNull null
                    val options = line.substring(dollar + 1).split(',')
                    if ("badfilter" !in options) return@mapNotNull null
                    val rest = options.filter { it != "badfilter" }
                    line.substring(0, dollar) + if (rest.isEmpty()) "" else "$" + rest.joinToString(",")
                }.toSet()
            var hostCount = 0
            var pathCount = 0
            var cosmeticCount = 0
            var skipped = 0
            var lineCount = 0
            for (line in usefulLines(openLines())) {
                lineCount++
                if (line in disabled) continue
                val marker = if (line.contains("#@#")) "#@#" else "##"
                val cut = line.indexOf(marker)
                if (cut >= 0) {
                    val selector = line.substring(cut + marker.length).trim()
                    val domains = parseDomains(line.substring(0, cut), ',')
                    if (domains == null || !usableSelector(selector)) {
                        skipped++
                        continue
                    }
                    val rule = CosmeticRule(selector, domains, marker == "#@#")
                    if (domains.include.isEmpty()) {
                        generic += rule
                    } else {
                        domains.include.forEach {
                            cosmetic.getOrPut(it) { ArrayList() } += rule
                        }
                    }
                    cosmeticCount++
                    continue
                }
                if (line.contains("#?#") || line.contains("#$#") || line.contains("#%#")) {
                    skipped++
                    continue
                }
                var body = line.removePrefix("@@")
                val exception = body != line
                var domains = Domains(emptySet(), emptySet())
                var third: Boolean? = null
                var important = false
                var matchCase = false
                val types = HashSet<String>()
                val excludedTypes = HashSet<String>()
                val pageOptions = HashSet<String>()
                var supported = true
                val dollar = body.lastIndexOf('$')
                if (dollar >= 0) {
                    val options = body.substring(dollar + 1).split(',')
                    body = body.substring(0, dollar)
                    for (rawOption in options) {
                        val option = rawOption.lowercase()
                        when {
                            option == "important" -> important = true
                            option == "match-case" -> matchCase = true
                            option in setOf("third-party", "3p", "~first-party", "~1p") -> third = true
                            option in setOf("~third-party", "~3p", "first-party", "1p") -> third = false
                            option == "all" -> Unit
                            exception && option in setOf("generichide", "elemhide", "document") -> pageOptions += option
                            option.startsWith("domain=") -> {
                                val parsed = parseDomains(option.substringAfter('='), '|')
                                if (parsed == null) supported = false else domains = parsed
                            }
                            option.removePrefix("~") in TYPE_NAMES -> {
                                val type = TYPE_NAMES.getValue(option.removePrefix("~"))
                                if (option.startsWith('~')) excludedTypes += type else types += type
                            }
                            else -> supported = false
                        }
                    }
                }
                if (pageOptions.isNotEmpty()) {
                    val pageHost =
                        body.takeIf { it.startsWith("||") && it.endsWith('^') }
                            ?.removePrefix("||")?.removeSuffix("^")?.lowercase()?.takeIf { validHost(it) }
                    val global = body.isEmpty() || body == "*"
                    // Never widen a path or third-party frame exception to the whole site.
                    if (supported && (global || pageHost != null) && third != true &&
                        types.isEmpty() && excludedTypes.isEmpty()
                    ) {
                        pageExceptions += PageException(pageHost, domains, pageOptions)
                        hostCount++
                    } else {
                        skipped++
                    }
                    continue
                }
                if (!supported || body.isEmpty() || (body.startsWith('/') && body.endsWith('/'))) {
                    skipped++
                    continue
                }
                val domainAnchor = body.startsWith("||")
                val startAnchor = !domainAnchor && body.startsWith('|')
                val endAnchor = body.endsWith('|')
                val patternBody =
                    body.removePrefix(
                        if (domainAnchor) {
                            "||"
                        } else if (startAnchor) {
                            "|"
                        } else {
                            ""
                        },
                    )
                        .removeSuffix("|")
                if (patternBody.contains('|')) {
                    skipped++
                    continue
                }
                val host =
                    if (domainAnchor) {
                        patternBody.takeWhile { it != '/' && it != '^' && it != ':' && it != '*' && it != '?' }
                            .lowercase().takeIf { candidate ->
                                validHost(candidate) && patternBody.length > candidate.length &&
                                    patternBody[candidate.length] in "/^:"
                            }
                    } else {
                        null
                    }
                val expression =
                    buildString {
                        if (domainAnchor) {
                            append("^[a-z][a-z0-9+.-]*://(?:[^/?#:.]+\\.)*")
                        } else if (startAnchor) {
                            append('^')
                        }
                        for (char in patternBody) {
                            when (char) {
                                '*' -> append(".*")
                                '^' -> append("(?:[^a-zA-Z0-9_.%\\-]|$)")
                                else -> append(Regex.escape(char.toString()))
                            }
                        }
                        if (endAnchor) append('$')
                    }
                val priority = (if (important) 2 else 0) + if (exception) 2 else 1
                // The host index already enforces hostname boundaries for these common rules.
                val hostOnly = host != null && patternBody == "$host^" && !endAnchor
                val rule =
                    NetworkRule(
                        if (hostOnly) {
                            null
                        } else {
                            Regex(expression, if (matchCase) emptySet() else setOf(RegexOption.IGNORE_CASE))
                        },
                        priority,
                        domains,
                        third,
                        types,
                        excludedTypes,
                    )
                if (host != null) {
                    hosts.getOrPut(host) { ArrayList() } += rule
                    if (patternBody == host || patternBody == "$host^") hostCount++ else pathCount++
                } else {
                    val literal = patternBody.split('*', '^').maxByOrNull { it.length }.orEmpty().lowercase()
                    if (literal.length >= TOKEN_LENGTH) {
                        val token = literal.substring(0, TOKEN_LENGTH)
                        tokens.getOrPut(token) { ArrayList() } += rule
                    } else {
                        unindexed += rule
                    }
                    pathCount++
                }
            }
            return AdBlockEngine(
                hosts,
                tokens,
                unindexed,
                generic,
                cosmetic,
                pageExceptions,
                Stats(lineCount, hostCount, pathCount, cosmeticCount, skipped),
            )
        }

        private fun usefulLines(lines: Sequence<String>): Sequence<String> =
            lines.map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith('!') && !it.startsWith('[') }

        private fun parseDomains(
            raw: String,
            separator: Char,
        ): Domains? {
            val include = HashSet<String>()
            val exclude = HashSet<String>()
            if (raw.isEmpty()) return Domains(include, exclude)
            for (part in raw.split(separator)) {
                val name = part.removePrefix("~").lowercase().trimEnd('.')
                if (!validHost(name)) return null
                if (part.startsWith('~')) exclude += name else include += name
            }
            return Domains(include, exclude)
        }

        private fun usableSelector(selector: String): Boolean =
            selector.isNotEmpty() && !selector.startsWith("+js(") &&
                selector.none { it == '{' || it == '}' || it == '\n' || it == '\r' } &&
                UNSUPPORTED_SELECTOR.none { selector.contains(it, ignoreCase = true) }

        private fun validHost(host: String): Boolean =
            host.isNotEmpty() && host.length <= 253 && !host.startsWith('.') && !host.endsWith('.') &&
                !host.contains("..") &&
                host.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' || it == '_' }
    }
}
