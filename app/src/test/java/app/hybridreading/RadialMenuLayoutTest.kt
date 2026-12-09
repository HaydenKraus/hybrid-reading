package app.hybridreading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadialMenuLayoutTest {
    @Test
    fun ringStaysInBoundsAndTouchTargetsNeverOverlapAtCornersAndDifferentDensities() {
        for (density in listOf(1f, 1.03f, 1.3f, 2f, 2.625f, 3.5f)) {
            for ((widthDp, heightDp) in listOf(360 to 640, 640 to 312, 360 to 304, 240 to 320)) {
                val width = (widthDp * density).toInt()
                val height = (heightDp * density).toInt()
                val size = (48 * density).toInt()
                for (leftSide in listOf(
                    false,
                    true,
                )) for (x in listOf(0, width / 2, width)) for (y in listOf(0, height / 2, height)) {
                    val ring = RadialMenuLayout.calculate(width, height, x, y, size, (184 * density).toInt(), leftSide)
                    assertNotNull("${widthDp}x$heightDp density$density", ring)
                    val targets = ring!!.actions + ring.center
                    assertEquals(9, targets.size)
                    targets.forEach { target ->
                        assertEquals(size, target.size)
                        assertTrue(
                            target.left >= 0 && target.top >= 0 &&
                                target.right <= width && target.bottom <= height,
                        )
                    }
                    for (i in targets.indices) for (j in i + 1 until targets.size) {
                        val a = targets[i]
                        val b = targets[j]
                        assertTrue(
                            "overlap at density$density",
                            a.right <= b.left || b.right <= a.left ||
                                a.bottom <= b.top || b.bottom <= a.top,
                        )
                    }
                }
            }
        }
    }

    @Test
    fun twoArcsRunTopToBottomAndMirrorTowardTheScreenInterior() {
        val right = RadialMenuLayout.calculate(360, 640, 336, 320, 48, 184)!!
        val left = RadialMenuLayout.calculate(360, 640, 24, 320, 48, 184, true)!!
        right.actions.forEachIndexed { index, action ->
            assertTrue(action.right <= right.center.left)
            assertEquals(360 - action.right, left.actions[index].left)
            assertEquals(action.top, left.actions[index].top)
            if (index % 4 != 3) assertTrue(action.top < right.actions[index + 1].top)
            if (index < 4) {
                val outer = right.actions[index + 4]
                assertTrue(outer.left < action.left)
            }
        }
    }

    @Test
    fun rectangularLabelsStayDisjointAcrossDensitiesAndMirrorAtAllAnchors() {
        for (density in listOf(1f, 1.03f, 1.3f, 2f, 2.625f, 3.5f)) {
            for ((widthDp, heightDp, cellWidthDp, cellHeightDp) in listOf(
                listOf(360, 640, 100, 108),
                listOf(640, 312, 140, 76),
                listOf(320, 480, 100, 108),
            )) {
                val width = (widthDp * density).toInt()
                val height = (heightDp * density).toInt()
                val size = (48 * density).toInt()
                val cellWidth = (cellWidthDp * density).toInt()
                val cellHeight = (cellHeightDp * density).toInt()
                for (left in listOf(false, true)) for (x in listOf(0, width)) for (y in listOf(0, height)) {
                    val layout =
                        RadialMenuLayout.calculate(
                            width, height, x, y, size, (184 * density).toInt(), left, cellWidth, cellHeight,
                        )
                    assertNotNull("labelled ${widthDp}x$heightDp density$density", layout)
                    val targets = layout!!.actions + layout.center
                    layout.actions.forEach { target ->
                        assertEquals(cellWidth, target.width)
                        assertEquals(cellHeight, target.height)
                        assertTrue(if (left) target.left >= layout.center.right else target.right <= layout.center.left)
                    }
                    targets.forEach { a ->
                        assertTrue(a.left >= 0 && a.top >= 0 && a.right <= width && a.bottom <= height)
                    }
                    for (i in targets.indices) for (j in i + 1 until targets.size) {
                        val a = targets[i]
                        val b = targets[j]
                        assertTrue(a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top)
                    }
                }
            }
        }
        assertNull(RadialMenuLayout.calculate(360, 300, 330, 150, 48, 184, false, 100, 80))
    }

    @Test
    fun viewportTooSmallForFullSizedTargetsDefersRatherThanOverlapping() {
        assertNull(RadialMenuLayout.calculate(360, 120, 0, 0, 48, 82))
        assertNull(RadialMenuLayout.calculate(0, 0, 0, 0, 48, 82))
        assertNull(RadialMenuLayout.calculate(360, 640, 0, 0, 0, 82))
    }
}
