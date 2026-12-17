package app.hybridreading

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class AppearanceMode { LIGHT, DARK, SYSTEM, CUSTOM, AMOLED }

enum class ButtonShape { ROUND, SQUARE }

data class AppAppearance(
    val background: Int = 0xFF151B23.toInt(),
    val accents: List<Int> = listOf(0xFF88B9CF.toInt()),
    val mode: AppearanceMode = AppearanceMode.SYSTEM,
    val buttonShape: ButtonShape = ButtonShape.ROUND,
)

/** Presets are resolved for rendering only; the saved personal palette stays intact. */
fun AppAppearance.resolved(systemDark: Boolean): AppAppearance =
    when (mode) {
        AppearanceMode.CUSTOM -> this
        AppearanceMode.LIGHT -> copy(background = 0xFFF5F7FA.toInt(), accents = listOf(0xFF3B6C8E.toInt()))
        AppearanceMode.DARK -> copy(background = 0xFF151B23.toInt(), accents = listOf(0xFF88B9CF.toInt()))
        AppearanceMode.AMOLED -> copy(background = 0xFF000000.toInt(), accents = listOf(0xFF88B9CF.toInt()))
        AppearanceMode.SYSTEM ->
            if (systemDark) {
                copy(background = 0xFF151B23.toInt(), accents = listOf(0xFF88B9CF.toInt()))
            } else {
                copy(background = 0xFFF5F7FA.toInt(), accents = listOf(0xFF3B6C8E.toInt()))
            }
    }

/** Оформление хранится отдельно от данных сайтов и не сбрасывается при обновлении APK. */
object AppearanceStore {
    private const val PREFS = "appearance"
    private val current = MutableStateFlow(AppAppearance())
    val appearance: StateFlow<AppAppearance> = current.asStateFlow()

    fun init(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val defaults = AppAppearance()
        val fallbackMode =
            if (prefs.contains("background") || prefs.contains("accents")) AppearanceMode.CUSTOM else defaults.mode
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
                mode = AppearanceMode.entries.firstOrNull { it.name == prefs.getString("mode", null) } ?: fallbackMode,
                buttonShape =
                    ButtonShape.entries.firstOrNull { it.name == prefs.getString("buttonShape", null) }
                        ?: defaults.buttonShape,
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
        if (opaque == current.value) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putInt("background", opaque.background)
            putString("accents", opaque.accents.joinToString(","))
            putString("mode", opaque.mode.name)
            putString("buttonShape", opaque.buttonShape.name)
        }
        current.value = opaque
    }
}
