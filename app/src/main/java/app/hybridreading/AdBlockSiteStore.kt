package app.hybridreading

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONObject
import java.net.IDN
import java.util.Locale

/** Host-only preferences. No browsing URLs, cookies or temporary exceptions enter the profile. */
internal object AdBlockSiteStore {
    data class Policy(val network: Boolean = true, val cosmetic: Boolean = true)

    private const val PREFS = "adblock_sites"
    private const val KEY_POLICIES = "policies"
    private const val CACHE_LIMIT = 512
    private val defaults = Policy()
    private val main = Handler(Looper.getMainLooper())
    private val hostCache =
        object : LinkedHashMap<String, String?>(CACHE_LIMIT, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String?>?): Boolean =
                size > CACHE_LIMIT
        }

    @Volatile private var saved: Map<String, Policy> = emptyMap()

    @Volatile private var temporary: Map<String, Policy> = emptyMap()

    var revision by mutableIntStateOf(0)
        private set

    fun init(context: Context) {
        val raw =
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_POLICIES, null)
        val values = LinkedHashMap<String, Policy>()
        runCatching { JSONObject(raw ?: "{}") }.getOrNull()?.let { json ->
            json.keys().forEach { key ->
                val host = normalizeHost(key) ?: return@forEach
                val item = json.optJSONObject(key) ?: return@forEach
                val policy = Policy(item.optBoolean("network", true), item.optBoolean("cosmetic", true))
                if (policy != defaults) values[host] = policy
            }
        }
        synchronized(this) {
            saved = values.toMap()
            temporary = emptyMap()
        }
        changed()
    }

    fun policy(host: String?): Policy {
        val key = normalizeHost(host) ?: return defaults
        return temporary[key] ?: saved[key] ?: defaults
    }

    fun isTemporary(host: String?): Boolean = normalizeHost(host)?.let { temporary.containsKey(it) } == true

    /** A snapshot containing permanent deviations only, for ProfileBackup. */
    fun policies(): Map<String, Policy> = saved.toMap()

    @Synchronized
    fun setPolicy(
        context: Context,
        host: String,
        policy: Policy,
    ) {
        val key = normalizeHost(host) ?: return
        saved =
            saved.toMutableMap().apply {
                if (policy == defaults) remove(key) else put(key, policy)
            }.toMap()
        temporary = temporary - key
        persist(context)
        changed()
    }

    fun reset(
        context: Context,
        host: String,
    ) = setPolicy(context, host, defaults)

    @Synchronized
    fun replacePolicies(
        context: Context,
        policies: Map<String, Policy>,
    ) {
        saved =
            buildMap {
                policies.forEach { (host, policy) ->
                    val key = normalizeHost(host)
                    if (key != null && policy != defaults) put(key, policy)
                }
            }
        temporary = emptyMap()
        persist(context)
        changed()
    }

    @Synchronized
    fun disableTemporarily(host: String) {
        val key = normalizeHost(host) ?: return
        temporary = temporary + (key to Policy(network = false, cosmetic = false))
        changed()
    }

    @Synchronized
    fun leaveSite(host: String?) {
        val key = normalizeHost(host)
        val remaining = temporary.filterKeys { it == key }
        if (remaining == temporary) return
        temporary = remaining
        changed()
    }

    @Synchronized
    fun clearTemporaryOverrides() {
        if (temporary.isEmpty()) return
        temporary = emptyMap()
        changed()
    }

    internal fun normalizeHost(host: String?): String? {
        if (host == null) return null
        synchronized(hostCache) {
            if (hostCache.containsKey(host)) return hostCache[host]
        }
        val normalized = computeNormalizedHost(host)
        synchronized(hostCache) { hostCache[host] = normalized }
        return normalized
    }

    private fun computeNormalizedHost(host: String): String? {
        val raw = host.trim().removeSurrounding("[", "]").trimEnd('.').lowercase(Locale.ROOT)
        if (raw.isEmpty() || raw.any { it.isWhitespace() || it in "/?#@\\" }) return null
        if (':' in raw) return raw.takeIf { it.all { ch -> ch in "0123456789abcdef:." } }
        val ascii =
            if (raw.all { it in 'a'..'z' || it in '0'..'9' || it == '.' || it == '-' || it == '_' }) {
                raw
            } else {
                runCatching { IDN.toASCII(raw, IDN.ALLOW_UNASSIGNED).lowercase(Locale.ROOT) }.getOrNull()
                    ?: return null
            }
        if (ascii.length > 253 ||
            ascii.split('.').any { label ->
                label.isEmpty() || label.length > 63 || label.startsWith('-') || label.endsWith('-') ||
                    label.any { it !in 'a'..'z' && it !in '0'..'9' && it != '-' && it != '_' }
            }
        ) {
            return null
        }
        return ascii.removePrefix("www.")
    }

    private fun persist(context: Context) {
        val json = JSONObject()
        saved.forEach { (host, policy) ->
            json.put(host, JSONObject().put("network", policy.network).put("cosmetic", policy.cosmetic))
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit { putString(KEY_POLICIES, json.toString()) }
    }

    private fun changed() {
        if (Looper.myLooper() == Looper.getMainLooper()) revision++ else main.post { revision++ }
    }
}
