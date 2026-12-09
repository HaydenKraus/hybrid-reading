package app.hybridreading

/** Two inward-facing curved rows of four independent, labelled touch targets. */
internal object RadialMenuLayout {
    data class Target(val left: Int, val top: Int, val size: Int, val height: Int = size) {
        val width get() = size
        val right get() = left + width
        val bottom get() = top + height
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
        actionWidth: Int = targetSize,
        actionHeight: Int = targetSize,
    ): Layout? {
        if (targetSize <= 0 || actionWidth <= 0 || actionHeight <= 0 || actionHeight * 4 > height) return null
        val gap = maxOf(1, targetSize / 12)
        val minimumWidth = targetSize + actionWidth * 2 + gap * 2
        if (minimumWidth > width) return null
        val curve = minOf(targetSize / 2, preferredRadius / 8, width - minimumWidth).coerceAtLeast(0)
        val step = actionHeight + minOf(gap, (height - actionHeight * 4) / 3)
        val totalHeight = step * 3 + actionHeight
        val direction = if (leftSide) 1 else -1
        val firstDistance = targetSize / 2 + actionWidth / 2 + gap
        val offsets =
            (0..1).flatMap { arc ->
                (0..3).map { row ->
                    val bend = if (row == 1 || row == 2) curve else 0
                    val x = direction * (firstDistance + bend + arc * (actionWidth + gap)) - actionWidth / 2
                    Target(x, -totalHeight / 2 + row * step, actionWidth, actionHeight)
                }
            }
        val centerOffset = Target(-targetSize / 2, -targetSize / 2, targetSize)
        val all = offsets + centerOffset
        val minX = all.minOf { it.left }
        val maxX = all.maxOf { it.right }
        val minY = all.minOf { it.top }
        val maxY = all.maxOf { it.bottom }
        if (maxX - minX > width || maxY - minY > height) return null
        val centerX = anchorX.coerceIn(-minX, width - maxX)
        val centerY = anchorY.coerceIn(-minY, height - maxY)

        fun Target.placed() = copy(left = left + centerX, top = top + centerY)
        return Layout(centerX, centerY, firstDistance + curve, centerOffset.placed(), offsets.map { it.placed() })
    }
}
