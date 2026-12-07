package app.hybridreading

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppAppearance(
    val background: Int = 0xFF000000.toInt(),
    val accents: List<Int> = listOf(0xFF35DFCE.toInt()),
)

/** Оформление хранится отдельно от данных сайтов и не сбрасывается при обновлении APK. */
object AppearanceStore {
    private const val PREFS = "appearance"
    private val current = MutableStateFlow(AppAppearance())
    val appearance: StateFlow<AppAppearance> = current.asStateFlow()

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val defaults = AppAppearance()
        val saved = prefs.getString("accents", null)?.split(',')?.map { it.toIntOrNull() }
        val accents =
            if (saved != null && saved.size in 1..3 && saved.all { it != null }) {
                saved.map { it!! or 0xFF000000.toInt() }
            } else {
                defaults.accents
            }
        current.value =
            AppAppearance(
                background = prefs.getInt("background", defaults.background) or 0xFF000000.toInt(),
                accents = accents,
            )
    }

    fun save(
        context: Context,
        appearance: AppAppearance,
    ) {
        require(appearance.accents.size in 1..3) { "Нужен один, два или три акцентных цвета" }
        val opaque =
            appearance.copy(
                background = appearance.background or 0xFF000000.toInt(),
                accents = appearance.accents.map { it or 0xFF000000.toInt() },
            )
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putInt("background", opaque.background)
            .putString("accents", opaque.accents.joinToString(","))
            .apply()
        current.value = opaque
    }
}
