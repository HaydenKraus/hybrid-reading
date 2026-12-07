package app.hybridreading

/**
 * Движок блокировки рекламы: разбор правил EasyList и решение по каждому запросу.
 *
 * Android API здесь не используется, поэтому движок проверяется обычными JVM-тестами.
 *
 * Разбор намеренно узкий: поддерживаются только однозначные правила — `||домен^`,
 * `||домен/путь`, `@@`-исключения, `$third-party`, `домен##селектор`, `##селектор`
 * и `#@#селектор`. Правила с типами ресурсов, `$domain=`, регулярными выражениями и прочими
 * опциями пропускаются: применить правило неправильно хуже, чем не применить вовсе —
 * неверный разбор ломает сайты, а не только прячет рекламу.
 */
internal class AdBlockEngine private constructor(
    private val blockHosts: Set<String>,
    private val thirdPartyBlockHosts: Set<String>,
    private val allowHosts: Set<String>,
    private val thirdPartyAllowHosts: Set<String>,
    private val pathRules: Map<String, List<PathRule>>,
    private val genericCosmetic: List<String>,
    private val domainCosmetic: Map<String, List<String>>,
    private val cosmeticExceptions: Set<String>,
    private val domainCosmeticExceptions: Map<String, List<String>>,
    val stats: Stats,
) {
    /** Что получилось из файла правил: для интерфейса и тестов. */
    class Stats(
        val lines: Int,
        val hostRules: Int,
        val pathRules: Int,
        val cosmeticRules: Int,
        val skippedRules: Int,
    )

    private class PathRule(
        val pattern: Regex,
        val exception: Boolean,
        val thirdParty: Boolean,
    )

    private enum class Verdict { NONE, BLOCK, ALLOW }

    /**
     * Блокировать ли подчинённый запрос. Главный документ сюда не попадает: его отдаём всегда.
     *
     * @param host хост запроса, [path] — путь с query, [pageHost] — хост открытой страницы.
     */
    fun shouldBlock(
        host: String,
        path: String,
        pageHost: String?,
    ): Boolean {
        val request = host.lowercase().trimEnd('.')
        if (request.isEmpty()) return false
        val page = pageHost?.lowercase()?.trimEnd('.')
        val thirdParty = page.isNullOrEmpty() || !sameSite(request, page)
        if (suffixHit(allowHosts, request)) return false
        if (thirdParty && suffixHit(thirdPartyAllowHosts, request)) return false
        when (pathVerdict(request, path, thirdParty)) {
            Verdict.ALLOW -> return false
            Verdict.BLOCK -> return true
            Verdict.NONE -> Unit
        }
        if (suffixHit(blockHosts, request)) return true
        return thirdParty && suffixHit(thirdPartyBlockHosts, request)
    }

    /** CSS, который прячет рекламные блоки на странице этого хоста. Пусто — правил нет. */
    fun cosmeticCss(pageHost: String?): String {
        if (genericCosmetic.isEmpty() && domainCosmetic.isEmpty()) return ""
        val selectors = LinkedHashSet<String>(genericCosmetic.size + 16)
        selectors.addAll(genericCosmetic)
        eachSuffix(pageHost) { suffix ->
            domainCosmetic[suffix]?.let { selectors.addAll(it) }
            domainCosmeticExceptions[suffix]?.let { selectors.removeAll(it.toSet()) }
        }
        if (selectors.isEmpty()) return ""
        selectors.removeAll(cosmeticExceptions)
        if (selectors.isEmpty()) return ""
        return selectors.joinToString(",", postfix = "{display:none!important}")
    }

    private fun pathVerdict(
        host: String,
        path: String,
        thirdParty: Boolean,
    ): Verdict {
        if (pathRules.isEmpty()) return Verdict.NONE
        var blocked = false
        var from = 0
        while (from < host.length) {
            val rules = pathRules[host.substring(from)]
            if (rules != null) {
                for (rule in rules) {
                    if (rule.pattern.matches(path) && (!rule.thirdParty || thirdParty)) {
                        if (rule.exception) return Verdict.ALLOW
                        blocked = true
                    }
                }
            }
            val dot = host.indexOf('.', from)
            if (dot < 0) break
            from = dot + 1
        }
        return if (blocked) Verdict.BLOCK else Verdict.NONE
    }

    private fun suffixHit(
        set: Set<String>,
        host: String,
    ): Boolean {
        if (set.isEmpty()) return false
        var from = 0
        while (from < host.length) {
            if (host.substring(from) in set) return true
            val dot = host.indexOf('.', from)
            if (dot < 0) return false
            from = dot + 1
        }
        return false
    }

    private inline fun eachSuffix(
        host: String?,
        action: (String) -> Unit,
    ) {
        val name = host?.lowercase()?.trimEnd('.') ?: return
        if (name.isEmpty()) return
        var from = 0
        while (from < name.length) {
            action(name.substring(from))
            val dot = name.indexOf('.', from)
            if (dot < 0) return
            from = dot + 1
        }
    }

    companion object {
        /** Домены второго уровня, которые сами по себе не являются сайтом. */
        private val TWO_LEVEL =
            setOf("co", "com", "net", "org", "gov", "ac", "edu", "or", "ne", "go", "in", "ms")

        private val UNSUPPORTED_SELECTOR =
            listOf(
                ":style(",
                ":remove(",
                ":has-text(",
                ":matches-",
                ":-abp-",
                ":xpath(",
                ":upward(",
                ":nth-ancestor(",
                ":remove-attr(",
                ":remove-class(",
                ":watch-attr(",
                "{{",
                "{%",
            )

        private val HOST_END = setOf('^', '/', '*', '|', '?', ':')

        /** Регистрируемый домен по эвристике «последние две метки»: a.b.co.uk -> b.co.uk. */
        fun registrableDomain(host: String): String {
            val labels = host.trimEnd('.').split('.')
            if (labels.size <= 2) return labels.joinToString(".")
            val last = labels[labels.size - 1]
            val second = labels[labels.size - 2]
            val take = if (last.length == 2 && second.length <= 3 && second in TWO_LEVEL) 3 else 2
            return labels.subList(labels.size - take, labels.size).joinToString(".")
        }

        /** Один сайт ли это: сравниваем регистрируемые домены, иначе `id.example.com` — чужой. */
        fun sameSite(
            a: String,
            b: String,
        ): Boolean = registrableDomain(a) == registrableDomain(b)

        fun parse(lines: Sequence<String>): AdBlockEngine {
            val blockHosts = HashSet<String>()
            val thirdPartyBlockHosts = HashSet<String>()
            val allowHosts = HashSet<String>()
            val thirdPartyAllowHosts = HashSet<String>()
            val pathRules = HashMap<String, MutableList<PathRule>>()
            val genericCosmetic = ArrayList<String>()
            val domainCosmetic = HashMap<String, MutableList<String>>()
            val cosmeticExceptions = HashSet<String>()
            val domainCosmeticExceptions = HashMap<String, MutableList<String>>()
            var total = 0
            var hostRules = 0
            var pathCount = 0
            var cosmeticRules = 0
            var skipped = 0

            for (raw in lines) {
                val line = raw.trim()
                if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) continue
                total++
                if (line.contains("#@#")) {
                    val cut = line.indexOf("#@#")
                    val domains = line.substring(0, cut).trim()
                    val selector = line.substring(cut + 3).trim()
                    if (!usableSelector(selector)) {
                        skipped++
                        continue
                    }
                    if (domains.isEmpty()) {
                        cosmeticExceptions += selector
                    } else {
                        val clean = cleanDomains(domains)
                        if (clean == null) {
                            skipped++
                            continue
                        }
                        clean.forEach { domainCosmeticExceptions.getOrPut(it) { ArrayList() } += selector }
                    }
                    cosmeticRules++
                    continue
                }
                if (line.contains("##")) {
                    val cut = line.indexOf("##")
                    val domains = line.substring(0, cut).trim()
                    val selector = line.substring(cut + 2).trim()
                    if (!usableSelector(selector)) {
                        skipped++
                        continue
                    }
                    if (domains.isEmpty()) {
                        genericCosmetic += selector
                    } else {
                        val clean = cleanDomains(domains)
                        if (clean == null) {
                            skipped++
                            continue
                        }
                        clean.forEach { domainCosmetic.getOrPut(it) { ArrayList() } += selector }
                    }
                    cosmeticRules++
                    continue
                }
                if (line.contains("#?#") || line.contains("#$#") || line.contains("#%#")) {
                    skipped++
                    continue
                }

                var body = line
                var exception = false
                if (body.startsWith("@@")) {
                    exception = true
                    body = body.substring(2)
                }
                var thirdParty = false
                val dollar = body.lastIndexOf('$')
                if (dollar >= 0) {
                    val options = body.substring(dollar + 1).lowercase()
                    body = body.substring(0, dollar)
                    var supported = true
                    for (option in options.split(',')) {
                        when (option.trim()) {
                            // `$important` и `$all` не меняют смысла правила: приоритет нам не важен,
                            // «все типы ресурсов» — это и есть наше единственное поведение.
                            "", "important", "all" -> Unit
                            "third-party", "3p" -> thirdParty = true
                            else -> supported = false
                        }
                    }
                    if (!supported) {
                        skipped++
                        continue
                    }
                }
                if (!body.startsWith("||")) {
                    // Правила без привязки к домену (подстроки пути, регулярные выражения)
                    // требуют полноценного движка — такие пропускаем.
                    skipped++
                    continue
                }
                val rest = body.substring(2)
                var cut = rest.length
                for (i in rest.indices) {
                    if (rest[i] in HOST_END) {
                        cut = i
                        break
                    }
                }
                val hostPart = rest.substring(0, cut).lowercase()
                val tail = rest.substring(cut)
                if (!validHost(hostPart)) {
                    skipped++
                    continue
                }
                if (tail.isEmpty() || tail == "^") {
                    val target =
                        when {
                            exception && thirdParty -> thirdPartyAllowHosts
                            exception -> allowHosts
                            thirdParty -> thirdPartyBlockHosts
                            else -> blockHosts
                        }
                    target += hostPart
                    hostRules++
                } else {
                    pathRules.getOrPut(hostPart) { ArrayList() } +=
                        PathRule(pathRegex(tail), exception, thirdParty)
                    pathCount++
                }
            }

            return AdBlockEngine(
                blockHosts = blockHosts,
                thirdPartyBlockHosts = thirdPartyBlockHosts,
                allowHosts = allowHosts,
                thirdPartyAllowHosts = thirdPartyAllowHosts,
                pathRules = pathRules,
                genericCosmetic = genericCosmetic,
                domainCosmetic = domainCosmetic,
                cosmeticExceptions = cosmeticExceptions,
                domainCosmeticExceptions = domainCosmeticExceptions,
                stats =
                    Stats(
                        lines = total,
                        hostRules = hostRules,
                        pathRules = pathCount,
                        cosmeticRules = cosmeticRules,
                        skippedRules = skipped,
                    ),
            )
        }

        /** Список доменов правила; null — если в нём есть то, что мы не умеем (`~`, `*`). */
        private fun cleanDomains(raw: String): List<String>? {
            val domains = ArrayList<String>(2)
            for (part in raw.split(',')) {
                val domain = part.trim().lowercase()
                if (domain.isEmpty()) continue
                if (domain.startsWith("~") || domain.contains('*') || domain.contains('/')) return null
                if (!validHost(domain)) return null
                domains += domain
            }
            return domains.ifEmpty { null }
        }

        private fun usableSelector(selector: String): Boolean {
            if (selector.isEmpty()) return false
            // `##+js(...)` — скриптлеты uBlock Origin: это код, а не CSS, их мы не исполняем.
            if (selector.startsWith("+js(")) return false
            return UNSUPPORTED_SELECTOR.none { selector.contains(it, ignoreCase = true) }
        }

        private fun validHost(host: String): Boolean {
            if (host.isEmpty() || host.length > 253) return false
            if (host.startsWith('.') || host.endsWith('.') || host.contains("..")) return false
            return host.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' || it == '_' }
        }

        /**
         * Остаток правила после домена — префикс адреса: `^` в ABP значит «разделитель»
         * (слэш, вопросительный знак или конец адреса), `*` — любые символы.
         */
        private fun pathRegex(tail: String): Regex {
            val out = StringBuilder("^")
            for (ch in tail) {
                when (ch) {
                    '*' -> out.append(".*")
                    '^' -> out.append("[^a-z0-9._%-]")
                    else -> out.append(Regex.escape(ch.toString()))
                }
            }
            out.append(".*")
            return Regex(out.toString())
        }
    }
}
