package app.hybridreading

import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Two inward-facing arcs of four full-sized square touch targets. */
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
        leftSide: Boolean = false,
    ): Layout? {
        if (targetSize <= 0) return null
        // Slightly narrower than 45 degrees so even a 304dp-high viewport fits 48dp targets.
        val radius = maxOf(preferredRadius, (targetSize * 184.0 / 48).roundToInt())
        val innerRadius = (radius * 114.0 / 184).roundToInt()
        val direction = if (leftSide) 1 else -1
        val offsets =
            listOf(innerRadius, radius).flatMap { distance ->
                listOf(-44.0, -14.0, 14.0, 44.0).map { degrees ->
                    val angle = Math.toRadians(degrees)
                    direction * (cos(angle) * distance).roundToInt() to (sin(angle) * distance).roundToInt()
                }
            }
        val half = targetSize / 2
        val minX = minOf(0, offsets.minOf { it.first }) - half
        val maxX = maxOf(0, offsets.maxOf { it.first }) + targetSize - half
        val minY = offsets.minOf { it.second } - half
        val maxY = offsets.maxOf { it.second } + targetSize - half
        if (maxX - minX > width || maxY - minY > height) return null
        val centerX = anchorX.coerceIn(-minX, width - maxX)
        val centerY = anchorY.coerceIn(-minY, height - maxY)
        val center = Target(centerX - half, centerY - half, targetSize)
        val actions = offsets.map { (x, y) -> Target(centerX + x - half, centerY + y - half, targetSize) }
        val targets = actions + center
        for (i in targets.indices) for (j in i + 1 until targets.size) {
            val a = targets[i]
            val b = targets[j]
            if (a.left < b.right && b.left < a.right && a.top < b.bottom && b.top < a.bottom) return null
        }
        return Layout(centerX, centerY, radius, center, actions)
    }
}
