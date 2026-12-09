package app.hybridreading

import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Pixel geometry for eight independent square touch targets around a central target. */
internal object RadialMenuLayout {
    data class Target(val left: Int, val top: Int, val size: Int) {
        val right get() = left + size
        val bottom get() = top + size
    }

    data class Layout(
        val centerX: Int,
        val centerY: Int,
        val radius: Int,
        val center: Target,
        val actions: List<Target>,
    )

    fun calculate(
        width: Int,
        height: Int,
        anchorX: Int,
        anchorY: Int,
        targetSize: Int,
        preferredRadius: Int,
    ): Layout? {
        if (targetSize <= 0) return null
        val half = (targetSize + 1) / 2
        // A chord distance alone is insufficient: diagonally neighbouring squares must not overlap.
        val minimumRadius = ceil(targetSize * sqrt(2.0)).toInt() + 1
        val radius = min(preferredRadius, min(width, height) / 2 - half)
        if (radius < minimumRadius) return null
        val extent = radius + half
        val centerX = anchorX.coerceIn(extent, width - extent)
        val centerY = anchorY.coerceIn(extent, height - extent)
        val center = Target(centerX - targetSize / 2, centerY - targetSize / 2, targetSize)
        val actions =
            (0 until 8).map { index ->
                val angle = -PI / 2 + index * PI / 4
                Target(
                    centerX + (cos(angle) * radius).roundToInt() - targetSize / 2,
                    centerY + (sin(angle) * radius).roundToInt() - targetSize / 2,
                    targetSize,
                )
            }
        return Layout(centerX, centerY, radius, center, actions)
    }
}
