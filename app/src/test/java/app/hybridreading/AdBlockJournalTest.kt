package app.hybridreading

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AdBlockJournalTest {
    @Test
    fun journalIsBoundedWhileSiteCounterIncludesEarlierRequests() {
        val journal = AdBlockJournal(limit = 3)
        repeat(5) { journal.record("reader.example", "ad$it.example", "script") }
        assertEquals(5, journal.count("www.reader.example"))
        assertEquals(3, journal.recent("reader.example").size)
        assertEquals("ad4.example", journal.recent("reader.example").first().blockedHost)
        assertEquals("ad2.example", journal.recent("reader.example").last().blockedHost)
        assertTrue(journal.recent("other.example").isEmpty())
    }

    @Test
    fun onlyDomainsAndKnownResourceTypesCanEnterJournal() {
        val journal = AdBlockJournal()
        journal.record("reader.example", "https://ads.example/path?token=secret", "script")
        assertTrue(journal.recent("reader.example").isEmpty())
        journal.record("reader.example", "WWW.ADS.EXAMPLE", "https://secret.example/?token=1")
        val entry = journal.recent("reader.example").single()
        assertEquals("ads.example", entry.blockedHost)
        assertEquals(null, entry.resourceType)
        assertFalse(entry.toString().contains("secret"))
        journal.clear()
        assertEquals(0, journal.count("reader.example"))
        assertTrue(journal.recent("reader.example").isEmpty())
    }
}
