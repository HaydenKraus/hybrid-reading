package app.hybridreading

/** Use request metadata, never a filename guess: an XHR can fetch a .js or .png URL. */
internal object AdBlockRequest {
    fun resourceType(headers: Map<String, String>): String? {
        fun header(name: String) = headers.entries.firstOrNull { it.key.equals(name, true) }?.value?.lowercase()
        val destination = header("Sec-Fetch-Dest")
        if (destination != null) {
            return when (destination) {
                "script", "worker", "sharedworker", "serviceworker" -> "script"
                "image" -> "image"
                "style" -> "stylesheet"
                "font" -> "font"
                "audio", "video", "track" -> "media"
                "iframe", "frame" -> "subdocument"
                "empty" -> if (header("Sec-Fetch-Mode") in setOf("cors", "same-origin")) "xmlhttprequest" else null
                "object", "embed" -> "object"
                else -> null
            }
        }
        // Accept is caller-controlled by fetch/XHR; it cannot safely identify a resource type.
        return null
    }
}
