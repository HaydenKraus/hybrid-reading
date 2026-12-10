package app.hybridreading

import android.graphics.Color
import androidx.core.graphics.ColorUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppearanceColorsTest {
    @Test
    fun amoledKeepsBlackBackgroundAndReadableSurfaces() {
        val appearance = AppAppearance(background = Color.BLACK, mode = AppearanceMode.CUSTOM)
        assertEquals(Color.BLACK, appearance.background)
        assertEquals(Color.WHITE, appearance.foregroundColor)
        assertNotEquals(appearance.background, appearance.surfaceColor)
        assertEquals(Color.BLACK, appearance.accentForegroundColor)
    }

    @Test
    fun customLightBackgroundUsesDarkText() {
        val appearance = AppAppearance(background = Color.WHITE)
        assertEquals(Color.BLACK, appearance.foregroundColor)
        assertNotEquals(appearance.background, appearance.borderColor)
    }

    @Test
    fun darkGradientUsesLightIcons() {
        val appearance = AppAppearance(accents = listOf(0xFF112233.toInt(), 0xFF331122.toInt(), Color.BLACK))
        assertEquals(Color.WHITE, appearance.accentForegroundColor)
    }

    @Test
    fun brightGradientUsesDarkIcons() {
        val appearance = AppAppearance(accents = listOf(0xFF35DFCE.toInt(), 0xFFAD7DF4.toInt(), 0xFFFF626E.toInt()))
        assertEquals(Color.BLACK, appearance.accentForegroundColor)
    }

    @Test
    fun solidForegroundAndLinksStayReadableWithExtremeGradient() {
        val appearance = AppAppearance(accents = listOf(Color.BLACK, Color.WHITE))
        assertEquals(Color.WHITE, readableTextColor(listOf(appearance.accents.first())))
        assertEquals(Color.BLACK, readableTextColor(listOf(appearance.accents.last())))
        assertTrue(appearance.accentContrast < 4.5)
        assertTrue(ColorUtils.calculateContrast(legibleAccent(Color.BLACK, Color.BLACK), Color.BLACK) >= 4.5)
    }
}
