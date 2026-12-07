package app.hybridreading

import android.graphics.Color
import androidx.core.graphics.ColorUtils

internal val AppAppearance.foregroundColor: Int
    get() = readableTextColor(listOf(background))

internal val AppAppearance.surfaceColor: Int
    get() = ColorUtils.blendARGB(background, foregroundColor, 0.06f)

internal val AppAppearance.borderColor: Int
    get() = ColorUtils.blendARGB(background, foregroundColor, 0.24f)

internal val AppAppearance.accentForegroundColor: Int
    get() = readableTextColor(accents)

internal val AppAppearance.accentContrast: Double
    get() = colorSamples(accents).minOf { ColorUtils.calculateContrast(accentForegroundColor, it) }

/** Текстовые ссылки должны оставаться видны даже при совпадении акцента с фоном. */
internal fun legibleAccent(
    accent: Int,
    background: Int,
): Int {
    val target = readableTextColor(listOf(background))
    return (0..10).map { ColorUtils.blendARGB(accent, target, it / 10f) }
        .first { ColorUtils.calculateContrast(it, background) >= 4.5 }
}

/** Подбираем текст по худшему контрасту, включая промежуточные оттенки градиента. */
internal fun readableTextColor(colors: List<Int>): Int {
    val samples = colorSamples(colors)
    val blackContrast = samples.minOf { ColorUtils.calculateContrast(Color.BLACK, it) }
    val whiteContrast = samples.minOf { ColorUtils.calculateContrast(Color.WHITE, it) }
    return if (blackContrast >= whiteContrast) Color.BLACK else Color.WHITE
}

private fun colorSamples(colors: List<Int>): List<Int> {
    val samples = colors.toMutableList()
    colors.zipWithNext().forEach { (start, end) ->
        (1..3).forEach { samples += ColorUtils.blendARGB(start, end, it / 4f) }
    }
    return samples
}
