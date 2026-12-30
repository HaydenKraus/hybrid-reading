package app.hybridreading

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AdBlockSiteStoreTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()

    @Before
    fun setup() {
        context.getSharedPreferences("adblock_sites", Context.MODE_PRIVATE).edit().clear().commit()
        AdBlockSiteStore.init(context)
    }

    @Test
    fun permanentChoicesPersistAndDoNotAffectOtherHosts() {
        val selected = AdBlockSiteStore.Policy(network = false, cosmetic = true)
        AdBlockSiteStore.setPolicy(context, "WWW.Reader.Example.", selected)
        AdBlockSiteStore.init(context)
        assertEquals(selected, AdBlockSiteStore.policy("reader.example"))
        assertEquals(selected, AdBlockSiteStore.policy("www.reader.example"))
        assertEquals(AdBlockSiteStore.Policy(), AdBlockSiteStore.policy("other.example"))
        assertEquals(AdBlockSiteStore.Policy(), AdBlockSiteStore.policy("notreader.example"))
    }

    @Test
    fun idnAndAsciiIdentifyTheSameHost() {
        AdBlockSiteStore.setPolicy(context, "пример.рф", AdBlockSiteStore.Policy(false, false))
        assertFalse(AdBlockSiteStore.policy("xn--e1afmkfd.xn--p1ai").network)
        assertFalse(AdBlockSiteStore.policy("ПРИМЕР.РФ").cosmetic)
    }

    @Test
    fun temporaryChoiceEndsOnAnotherSiteAndIsNotExportedOrPersisted() {
        AdBlockSiteStore.disableTemporarily("reader.example")
        assertFalse(AdBlockSiteStore.policy("reader.example").network)
        assertTrue(AdBlockSiteStore.policies().isEmpty())
        AdBlockSiteStore.leaveSite("www.reader.example")
        assertTrue(AdBlockSiteStore.isTemporary("reader.example"))
        AdBlockSiteStore.leaveSite("other.example")
        assertTrue(AdBlockSiteStore.policy("reader.example").network)
        AdBlockSiteStore.disableTemporarily("reader.example")
        AdBlockSiteStore.init(context)
        assertFalse(AdBlockSiteStore.isTemporary("reader.example"))
    }

    @Test
    fun normalizeHostHandlesAsciiIdnAndInvalidInputs() {
        assertEquals("example.com", AdBlockSiteStore.normalizeHost("WWW.Example.COM."))
        assertEquals("example.com", AdBlockSiteStore.normalizeHost("www.example.com"))
        assertEquals("xn--e1afmkfd.xn--p1ai", AdBlockSiteStore.normalizeHost("ПРИМЕР.РФ"))
        assertEquals(null, AdBlockSiteStore.normalizeHost("https://example.com/path"))
        assertEquals(null, AdBlockSiteStore.normalizeHost("   "))
    }

    @Test
    fun restoringProfileAndResetKeepDefaultsSmall() {
        AdBlockSiteStore.replacePolicies(
            context,
            mapOf(
                "reader.example" to AdBlockSiteStore.Policy(false, true),
                "other.example" to AdBlockSiteStore.Policy(true, false),
                "default.example" to AdBlockSiteStore.Policy(),
                "https://bad.example/path?secret=1" to AdBlockSiteStore.Policy(false, false),
            ),
        )
        assertEquals(2, AdBlockSiteStore.policies().size)
        AdBlockSiteStore.reset(context, "reader.example")
        assertEquals(AdBlockSiteStore.Policy(), AdBlockSiteStore.policy("reader.example"))
        assertFalse(AdBlockSiteStore.policy("other.example").cosmetic)
        AdBlockSiteStore.init(context)
        assertEquals(1, AdBlockSiteStore.policies().size)
    }
}
