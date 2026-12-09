package app.hybridreading

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class MenuPreferencesTest {
    @Test
    fun previousBookmarkActionIsRemovedAndSettingsIsAppendedWithoutLosingOrder() {
        val oldOrder = listOf("history", "bookmark", "find", "home", "sites", "protection", "hide", "reload")
        val value = MenuPreferences.normalized(MenuOptions(order = oldOrder))
        assertEquals(oldOrder.filterNot { it == "bookmark" } + "settings", value.order)
        assertEquals("Настройки", MenuPreferences.captions.getValue("settings"))
    }

    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun normalizesUnknownDuplicatedAndMissingActionsWithoutLosingDefaults() {
        val value =
            MenuPreferences.normalized(
                MenuOptions(order = listOf("find", "find", "unknown"), hideDelayMillis = -1),
            )
        assertEquals("find", value.order.first())
        assertEquals(MenuPreferences.defaultOrder.toSet(), value.order.toSet())
        assertEquals(MenuPreferences.defaultOrder.size, value.order.size)
        assertEquals(4500L, value.hideDelayMillis)
    }

    @Test
    fun persistsOptionsAndRestoresProfile() {
        val options =
            MenuOptions(
                MenuPreferences.defaultOrder.reversed(),
                leftSide = true,
                locked = true,
                hideDelayMillis = 15000,
            )
        val before = MenuPreferences.revision
        MenuPreferences.save(context, options)
        assertEquals(options, MenuPreferences.read(context))
        val json = MenuPreferences.exportJson(context)
        MenuPreferences.save(context, MenuOptions())
        MenuPreferences.restoreJson(context, json)
        assertEquals(options, MenuPreferences.read(context))
        assertTrue(MenuPreferences.revision > before)
    }

    @Test
    fun legacyPositionSideIsRetainedAndIncompleteProfileIsSafe() {
        context.getSharedPreferences("menu_button_v2", 0).edit().clear().putBoolean("left", true).commit()
        assertTrue(MenuPreferences.read(context).leftSide)
        MenuPreferences.restoreJson(context, JSONObject().put("order", JSONArray().put("find").put("find")))
        val result = MenuPreferences.read(context)
        assertEquals("find", result.order.first())
        assertEquals(MenuPreferences.defaultOrder.size, result.order.size)
    }
}
