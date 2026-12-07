package app.hybridreading

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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
    fun defaultIsAmoledAndAquamarine() {
        assertEquals(AppAppearance(), AppearanceStore.appearance.value)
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
    fun hexRequiresExactlySixDigits() {
        assertEquals(0xFF35DFCE.toInt(), parseAppearanceColor("#35dfce"))
        assertNull(parseAppearanceColor("35DFC"))
        assertNull(parseAppearanceColor("35DFCG"))
        assertNull(parseAppearanceColor("8035DFCE"))
    }
}
