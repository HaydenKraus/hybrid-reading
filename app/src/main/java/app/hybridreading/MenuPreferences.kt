package app.hybridreading

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject

internal data class MenuOptions(
    val order: List<String> = MenuPreferences.defaultOrder,
    val leftSide: Boolean = false,
    val locked: Boolean = false,
    val hideDelayMillis: Long = 4500,
)

internal object MenuPreferences {
    val defaultOrder = listOf("home", "sites", "protection", "find", "hide", "reload", "settings", "history")
    val hideDelays = listOf(0L, 4500L, 8000L, 15000L)
    val captions =
        mapOf(
            "home" to "Главная",
            "sites" to "Сайты",
            "protection" to "Защита сайта",
            "find" to "Найти на странице",
            "hide" to "Скрыть блок",
            "reload" to "Перезагрузить",
            "settings" to "Настройки",
            "history" to "История",
        )
    var revision by mutableIntStateOf(0)
        private set

    private fun prefs(context: Context) = context.getSharedPreferences("menu_button_v2", Context.MODE_PRIVATE)

    fun read(context: Context): MenuOptions {
        val prefs = prefs(context)
        return normalized(
            MenuOptions(
                prefs.getString("order", "").orEmpty().split(','),
                prefs.getBoolean("left", false),
                prefs.getBoolean("locked", false),
                prefs.getLong("hideDelay", 4500),
            ),
        )
    }

    fun normalized(options: MenuOptions): MenuOptions =
        options.copy(
            order =
                options.order.filter { it in defaultOrder }.distinct().let { selected ->
                    selected + defaultOrder.filterNot(selected::contains)
                },
            hideDelayMillis = options.hideDelayMillis.takeIf { it in hideDelays } ?: 4500,
        )

    fun save(
        context: Context,
        options: MenuOptions,
    ) {
        val value = normalized(options)
        prefs(context).edit {
            putString("order", value.order.joinToString(","))
            putBoolean("left", value.leftSide)
            putBoolean("locked", value.locked)
            putLong("hideDelay", value.hideDelayMillis)
        }
        revision++
    }

    fun exportJson(context: Context): JSONObject {
        val value = read(context)
        return JSONObject().put("order", JSONArray(value.order)).put("left", value.leftSide)
            .put("locked", value.locked).put("hideDelay", value.hideDelayMillis)
    }

    fun restoreJson(
        context: Context,
        json: JSONObject,
    ) {
        val list = json.optJSONArray("order")
        save(
            context,
            MenuOptions(
                (0 until (list?.length() ?: 0)).map { list!!.optString(it) },
                json.optBoolean("left", false),
                json.optBoolean("locked", false),
                json.optLong("hideDelay", 4500),
            ),
        )
    }
}
