package app.hybridreading

import java.net.URLEncoder

/** Resolves the shared address/search field without accepting executable or local URL schemes. */
internal object SearchAddress {
    private val scheme = Regex("^([A-Za-z][A-Za-z0-9+.-]*):")

    fun resolve(raw: String): String? {
        val input = raw.trim()
        if (input.isEmpty() || input.any { it.isISOControl() }) return null
        val prefix = scheme.find(input)?.groupValues?.get(1)
        val domainWithPort =
            prefix?.contains('.') == true && input.substringAfter(':').firstOrNull()?.isDigit() == true
        if (prefix != null && !domainWithPort && !prefix.equals("http", true) && !prefix.equals("https", true)) {
            return null
        }
        val address = UrlTools.normalize(input)
        if (address != null) {
            val fragment = input.substringAfter('#', "")
            return address + if (fragment.isEmpty()) "" else "#${fragment.replace(" ", "%20")}"
        }
        if (prefix != null || (!input.any { it.isWhitespace() } && input.substringBefore('/').contains('.'))) {
            return null
        }
        return "https://www.google.com/search?q=" + URLEncoder.encode(input, "UTF-8")
    }
}
