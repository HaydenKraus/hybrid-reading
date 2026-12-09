package app.hybridreading

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    }
}
