package app.hybridreading

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ColorPickerTest {
    @Test
    fun rgbAcceptsFullRangeAndProducesOpaqueColor() {
        assertEquals(0xFF000000.toInt(), pickerRgb("0", "0", "0"))
        assertEquals(0xFFFFFFFF.toInt(), pickerRgb("255", "255", "255"))
        assertEquals(0xFF0C2238.toInt(), pickerRgb("12", "34", "56"))
    }

    @Test
    fun invalidChannelCannotBeUsed() {
        for (invalid in listOf("", "256", "-1", "1.5", "red")) {
            assertNull(pickerRgb(invalid, "0", "0"))
            assertNull(pickerRgb("0", invalid, "0"))
            assertNull(pickerRgb("0", "0", invalid))
        }
    }

    @Test
    fun hsvCornersProduceExpectedColors() {
        assertEquals(0xFFFFFFFF.toInt(), pickerColor(275f, 0f, 1f))
        assertEquals(0xFF000000.toInt(), pickerColor(275f, 1f, 0f))
        assertEquals(0xFFFF0000.toInt(), pickerColor(0f, 1f, 1f))
        assertEquals(0xFF00FF00.toInt(), pickerColor(120f, 1f, 1f))
        assertEquals(0xFF00FFFF.toInt(), pickerColor(180f, 1f, 1f))
    }

    @Test
    fun blackAndGreyRetainSelectedHue() {
        assertEquals(275f, pickerHsv(0xFF000000.toInt(), 275f)[0], 0f)
        assertEquals(275f, pickerHsv(0xFF808080.toInt(), 275f)[0], 0f)
        assertEquals(120f, pickerHsv(0xFF00FF00.toInt(), 275f)[0], 0.01f)
    }

    @Test
    fun paletteCoordinatesClampToColorArea() {
        assertEquals(0f to 1f, saturationValueAt(-20f, -20f, 100f, 100f))
        assertEquals(1f to 0f, saturationValueAt(120f, 120f, 100f, 100f))
        assertEquals(0.5f to 0.5f, saturationValueAt(50f, 50f, 100f, 100f))
        assertEquals(1f to 1f, saturationValueAt(100f, 0f, 100f, 100f))
    }
}
