package app.hybridreading

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ProfileSettingsTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setup() {
        SitesStore.init(context)
        SitesStore.replaceAll(emptyList())
        SitesStore.add("https://example.com", "Example", 0, 100, false).getOrThrow()
        AdBlockSiteStore.replacePolicies(context, emptyMap())
        MenuPreferences.save(context, MenuOptions())
        context.getSharedPreferences("appearance", Application.MODE_PRIVATE).edit().clear().commit()
        AppearanceStore.init(context)
    }

    @Test
    fun emptyRulesClearExistingSelectors() {
        val id = SitesStore.sites.value.single().id
        HiddenBlocks.clear(context, id)
        val profile = ProfileBackup.buildJson(context)
        HiddenBlocks.add(context, id, ".old")
        ProfileBackup.restore(context, profile)
        assertEquals(0, HiddenBlocks.count(context, id))
    }

    @Test
    fun duplicateSitesKeepFirstRulesAndCountOnlyUniqueSelectors() {
        val json =
            """{"sites":[
                {"url":"https://example.com/a","hidden":[".first",".first"]},
                {"url":"https://example.com/b","hidden":[".second"]}
            ]}"""
        assertEquals("Сайтов: 1, скрытых блоков: 1", ProfileBackup.restore(context, json))
        assertEquals(listOf(".first"), HiddenBlocks.get(context, SitesStore.sites.value.single().id))
    }

    @Test
    fun profileReadIsBounded() {
        assertEquals("текст", ProfileBackup.readProfile("текст".byteInputStream()))
        assertThrows(IllegalArgumentException::class.java) {
            ProfileBackup.readProfile(ByteArray(4 * 1024 * 1024 + 1).inputStream())
        }
    }

    @Test
    fun hiddenLegacyBookmarksSurviveProfileRoundTrip() {
        val legacy = listOf(History.Bookmark("https://example.com/chapter", "Legacy bookmark"))
        History.replaceBookmarks(context, legacy)
        val exported = ProfileBackup.buildJson(context)
        History.replaceBookmarks(context, emptyList())
        ProfileBackup.restore(context, exported)
        assertEquals(legacy, History.bookmarks(context))
        assertFalse(MenuPreferences.read(context).order.contains("bookmark"))
    }

    @Test
    fun profileRestoresPermanentProtectionAndMenuButNotTemporaryOverrides() {
        val policy = AdBlockSiteStore.Policy(network = false, cosmetic = true)
        AdBlockSiteStore.setPolicy(context, "example.com", policy)
        AdBlockSiteStore.disableTemporarily("temporary.example")
        val options =
            MenuOptions(
                order = MenuPreferences.defaultOrder.reversed(),
                leftSide = true,
                locked = true,
                hideDelayMillis = 8000,
            )
        MenuPreferences.save(context, options)
        val exported = ProfileBackup.buildJson(context)
        assertFalse(JSONObject(exported).getJSONObject("siteProtection").has("temporary.example"))
        AdBlockSiteStore.replacePolicies(context, emptyMap())
        MenuPreferences.save(context, MenuOptions())
        ProfileBackup.restore(context, exported)
        assertEquals(policy, AdBlockSiteStore.policy("www.example.com"))
        assertEquals(options, MenuPreferences.read(context))
        assertFalse(AdBlockSiteStore.isTemporary("temporary.example"))
    }

    @Test
    fun oldProfileKeepsNewSettingsAndStillImportsSites() {
        val options = MenuOptions(leftSide = true)
        MenuPreferences.save(context, options)
        AdBlockSiteStore.setPolicy(context, "example.com", AdBlockSiteStore.Policy(false, false))
        val appearance =
            AppAppearance(
                0xFF231B2A.toInt(),
                listOf(0xFFD9AFFF.toInt()),
                AppearanceMode.CUSTOM,
                ButtonShape.SQUARE,
            )
        AppearanceStore.save(context, appearance)
        val old =
            JSONObject().put("version", 1).put(
                "sites",
                JSONArray().put(
                    JSONObject().put("url", "https://example.org").put("title", "Old profile"),
                ),
            )
        ProfileBackup.restore(context, old.toString())
        assertEquals("https://example.org", SitesStore.sites.value.single().url.trimEnd('/'))
        assertEquals(options, MenuPreferences.read(context))
        assertEquals(AdBlockSiteStore.Policy(false, false), AdBlockSiteStore.policy("example.com"))
        assertEquals(appearance, AppearanceStore.appearance.value)
    }

    @Test
    fun profileRestoresThemeShapeAndPersonalPalette() {
        val appearance =
            AppAppearance(
                background = 0xFF231B2A.toInt(),
                accents = listOf(0xFFD9AFFF.toInt(), 0xFF88B9CF.toInt()),
                mode = AppearanceMode.SYSTEM,
                buttonShape = ButtonShape.SQUARE,
            )
        AppearanceStore.save(context, appearance)
        val exported = ProfileBackup.buildJson(context)
        val data = JSONObject(exported).getJSONObject("appearance")
        assertEquals("SYSTEM", data.getString("mode"))
        assertEquals("SQUARE", data.getString("buttonShape"))
        AppearanceStore.save(context, AppAppearance())
        ProfileBackup.restore(context, exported)
        AppearanceStore.init(context)
        assertEquals(appearance, AppearanceStore.appearance.value)
    }

    @Test
    fun oldAppearanceProfileIsPersonalAndUnknownOptionsDoNotCrash() {
        val profile = JSONObject(ProfileBackup.buildJson(context))
        profile.put(
            "appearance",
            JSONObject().put("background", 0xFF302030.toInt())
                .put("accents", JSONArray().put(0xFFE0AAFF.toInt())),
        )
        ProfileBackup.restore(context, profile.toString())
        assertEquals(AppearanceMode.CUSTOM, AppearanceStore.appearance.value.mode)
        assertEquals(0xFF302030.toInt(), AppearanceStore.appearance.value.background)
        assertEquals(listOf(0xFFE0AAFF.toInt()), AppearanceStore.appearance.value.accents)
        profile.getJSONObject("appearance").put("mode", "future-mode").put("buttonShape", "future-shape")
        ProfileBackup.restore(context, profile.toString())
        assertEquals(AppearanceMode.CUSTOM, AppearanceStore.appearance.value.mode)
        assertEquals(ButtonShape.ROUND, AppearanceStore.appearance.value.buttonShape)
    }
}
