package app.hybridreading

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AppearanceStoreTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit().clear().commit()
        AppearanceStore.init(context)
    }

    @Test
    fun freshDefaultFollowsSystemWithSoftColors() {
        assertEquals(AppAppearance(), AppearanceStore.appearance.value)
        assertEquals(AppearanceMode.SYSTEM, AppearanceStore.appearance.value.mode)
        assertEquals(0xFF151B23.toInt(), AppearanceStore.appearance.value.background)
    }

    @Test
    fun savesAndReloadsThreeColorGradient() {
        val selected =
            AppAppearance(
                background = 0xFF101014.toInt(),
                accents = listOf(0xFF35DFCE.toInt(), 0xFFAD7DF4.toInt(), 0xFFFF626E.toInt()),
            )
        AppearanceStore.save(context, selected)
        assertEquals(selected, AppearanceStore.appearance.value)

        AppearanceStore.init(context)
        assertEquals(selected, AppearanceStore.appearance.value)
    }

    @Test
    fun savesSingleAndTwoColorAccents() {
        for (accents in listOf(listOf(0xFF35DFCE.toInt()), listOf(0xFF35DFCE.toInt(), 0xFFAD7DF4.toInt()))) {
            AppearanceStore.save(context, AppAppearance(accents = accents))
            AppearanceStore.init(context)
            assertEquals(accents, AppearanceStore.appearance.value.accents)
        }
    }

    @Test
    fun initReadsStoredColors() {
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit()
            .putInt("background", 0x00101014)
            .putString("accents", "${0x0035DFCE},${0x77AD7DF4}")
            .commit()

        AppearanceStore.init(context)

        assertEquals(0xFF101014.toInt(), AppearanceStore.appearance.value.background)
        assertEquals(listOf(0xFF35DFCE.toInt(), 0xFFAD7DF4.toInt()), AppearanceStore.appearance.value.accents)
        assertEquals(AppearanceMode.CUSTOM, AppearanceStore.appearance.value.mode)
        assertEquals(ButtonShape.ROUND, AppearanceStore.appearance.value.buttonShape)
    }

    @Test
    fun makesBackgroundAndAccentsOpaque() {
        AppearanceStore.save(context, AppAppearance(0x00101014, listOf(0x0035DFCE, 0x77AD7DF4)))
        AppearanceStore.init(context)
        assertEquals(0xFF101014.toInt(), AppearanceStore.appearance.value.background)
        assertEquals(listOf(0xFF35DFCE.toInt(), 0xFFAD7DF4.toInt()), AppearanceStore.appearance.value.accents)
    }

    @Test
    fun invalidCountDoesNotChangeSavedAppearance() {
        val selected = AppAppearance(accents = listOf(0xFFAD7DF4.toInt()))
        AppearanceStore.save(context, selected)
        for (invalid in listOf(emptyList(), List(4) { 0xFF35DFCE.toInt() })) {
            assertThrows(IllegalArgumentException::class.java) {
                AppearanceStore.save(context, AppAppearance(accents = invalid))
            }
        }
        AppearanceStore.init(context)
        assertEquals(selected, AppearanceStore.appearance.value)
    }

    @Test
    fun resetPersistsDefaults() {
        AppearanceStore.save(context, AppAppearance(0xFF17131D.toInt(), listOf(0xFFFF626E.toInt())))
        AppearanceStore.save(context, AppAppearance())
        AppearanceStore.init(context)
        assertEquals(AppAppearance(), AppearanceStore.appearance.value)
    }

    @Test
    fun corruptStoredAccentFallsBackToDefault() {
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit()
            .putString("accents", "1,broken,3").commit()
        AppearanceStore.init(context)
        assertEquals(AppAppearance().accents, AppearanceStore.appearance.value.accents)
    }

    @Test
    fun modesAndButtonShapesRoundTripWithoutLosingPersonalColors() {
        for (mode in AppearanceMode.entries) for (shape in ButtonShape.entries) {
            val selected = AppAppearance(0xFF231B2A.toInt(), listOf(0xFFD9AFFF.toInt()), mode, shape)
            AppearanceStore.save(context, selected)
            AppearanceStore.init(context)
            assertEquals(selected, AppearanceStore.appearance.value)
        }
    }

    @Test
    fun systemResolutionDoesNotOverwritePersonalPalette() {
        val saved = AppAppearance(0xFF281D18.toInt(), listOf(0xFFF9B880.toInt()), buttonShape = ButtonShape.SQUARE)
        val light = saved.resolved(false)
        val dark = saved.resolved(true)
        assertEquals(0xFFF5F7FA.toInt(), light.background)
        assertEquals(listOf(0xFF3B6C8E.toInt()), light.accents)
        assertEquals(0xFF151B23.toInt(), dark.background)
        assertEquals(listOf(0xFF88B9CF.toInt()), dark.accents)
        assertEquals(ButtonShape.SQUARE, light.buttonShape)
        assertEquals(0xFF281D18.toInt(), saved.background)
        assertEquals(listOf(0xFFF9B880.toInt()), saved.accents)
        val personal = saved.copy(mode = AppearanceMode.CUSTOM)
        assertSame(personal, personal.resolved(false))
        assertSame(personal, personal.resolved(true))
    }

    @Test
    fun explicitLightAndDarkIgnoreSystemModeAndHaveReadableText() {
        for (mode in listOf(AppearanceMode.LIGHT, AppearanceMode.DARK)) {
            val selected = AppAppearance(mode = mode)
            assertEquals(selected.resolved(false), selected.resolved(true))
            val preset = selected.resolved(false)
            assertTrue(
                androidx.core.graphics.ColorUtils.calculateContrast(preset.foregroundColor, preset.background) >= 7,
            )
            assertTrue(preset.accentContrast >= 4.5)
        }
    }

    @Test
    fun amoledKeepsBlackSurfacesAndPreservesCustomPaletteAfterRestart() {
        val custom = AppAppearance(0xFF253546.toInt(), listOf(0xFFB7DAF3.toInt()), AppearanceMode.CUSTOM)
        AppearanceStore.save(context, custom.copy(mode = AppearanceMode.AMOLED))
        AppearanceStore.init(context)
        val saved = AppearanceStore.appearance.value
        assertEquals(AppearanceMode.AMOLED, saved.mode)
        assertEquals(custom, saved.copy(mode = AppearanceMode.CUSTOM))
        for (systemDark in listOf(false, true)) {
            val preset = saved.resolved(systemDark)
            assertEquals(0xFF000000.toInt(), preset.background)
            assertEquals(0xFF000000.toInt(), preset.surfaceColor)
            assertEquals(0xFFFFFFFF.toInt(), preset.foregroundColor)
            assertTrue(preset.accentContrast >= 4.5)
        }
    }

    @Test
    fun unknownStoredOptionsKeepLegacyColorsAndSafeShape() {
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).edit()
            .putInt("background", 0xFF202030.toInt()).putString("accents", "${0xFFCCAADD.toInt()}")
            .putString("mode", "unknown").putString("buttonShape", "unknown").commit()
        AppearanceStore.init(context)
        assertEquals(AppearanceMode.CUSTOM, AppearanceStore.appearance.value.mode)
        assertEquals(ButtonShape.ROUND, AppearanceStore.appearance.value.buttonShape)
        assertEquals(0xFF202030.toInt(), AppearanceStore.appearance.value.background)
    }

    @Test
    fun applyingUnchangedSettingsKeepsCurrentStateObject() {
        val selected = AppAppearance(mode = AppearanceMode.DARK, buttonShape = ButtonShape.SQUARE)
        AppearanceStore.save(context, selected)
        val before = AppearanceStore.appearance.value
        AppearanceStore.save(context, selected.copy())
        assertSame(before, AppearanceStore.appearance.value)
    }

    @Test
    fun hexRequiresExactlySixDigits() {
        assertEquals(0xFF35DFCE.toInt(), parseAppearanceColor("#35dfce"))
        assertNull(parseAppearanceColor("35DFC"))
        assertNull(parseAppearanceColor("35DFCG"))
        assertNull(parseAppearanceColor("8035DFCE"))
    }
}
