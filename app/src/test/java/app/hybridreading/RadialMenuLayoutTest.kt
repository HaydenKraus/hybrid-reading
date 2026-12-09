package app.hybridreading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RadialMenuLayoutTest {
    @Test
    fun ringStaysInBoundsAndTouchTargetsNeverOverlapAtCornersAndDifferentDensities() {
        for (density in listOf(1f, 1.3f, 2f, 2.625f, 3.5f)) {
            for ((widthDp, heightDp) in listOf(360 to 640, 640 to 240, 240 to 320, 320 to 200)) {
                val width = (widthDp * density).toInt()
                val height = (heightDp * density).toInt()
                val size = (48 * density).toInt()
                for (x in listOf(0, width / 2, width)) for (y in listOf(0, height / 2, height)) {
                    val ring = RadialMenuLayout.calculate(width, height, x, y, size, (82 * density).toInt())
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
    fun orderStartsAtTopAndRunsClockwise() {
        val ring = RadialMenuLayout.calculate(360, 640, 180, 320, 48, 82)!!
        assertEquals(ring.center.left, ring.actions[0].left)
        assertTrue(ring.actions[0].top < ring.center.top)
        assertTrue(ring.actions[1].left > ring.center.left && ring.actions[1].top < ring.center.top)
        assertTrue(ring.actions[2].left > ring.center.left)
        assertEquals(ring.center.top, ring.actions[2].top)
    }

    @Test
    fun viewportTooSmallForFullSizedTargetsDefersRatherThanOverlapping() {
        assertNull(RadialMenuLayout.calculate(360, 120, 0, 0, 48, 82))
        assertNull(RadialMenuLayout.calculate(0, 0, 0, 0, 48, 82))
        assertNull(RadialMenuLayout.calculate(360, 640, 0, 0, 0, 82))
    }
}
