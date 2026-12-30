package app.hybridreading

import android.app.Application
import androidx.core.content.edit
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ReadingStateTest {
    private val context get() = ApplicationProvider.getApplicationContext<Application>()
    private val prefs get() = context.getSharedPreferences("reading_state", Application.MODE_PRIVATE)
    private val url = "https://example.com/chapter"

    @Before
    fun reset() {
        prefs.edit { clear() }
    }

    @Test
    fun progressUsesScrollableRangeAndHandlesShortPages() {
        assertNull(readingFraction(0, 100f, 200))
        assertNull(readingFraction(0, 1000f, 0))
        assertEquals(0.5f, readingFraction(400, 1000f, 200))
        assertEquals(1f, readingFraction(830, 1000f, 200))
        assertEquals(0f, readingFraction(-5, 1000f, 200))
    }

    @Test
    fun progressIsIndependentOfRestoredOffsetAndExpiresWithPage() {
        ReadingState.save(context, url, 40f, "site", 0.4f)
        ReadingState.save(context, url, 42f, "site")
        assertEquals(0.4f, ReadingState.progressFor(context, url))
        assertEquals(42f, ReadingState.scrollFor(context, url), 0f)
        repeat(12) { ReadingState.save(context, "$url/$it", 0f, "site") }
        assertNull(ReadingState.progressFor(context, url))
    }

    @Test
    fun legacyStateSurvivesFirstSaveWithoutExpiry() {
        prefs.edit {
            putString("url", url)
            putFloat("scroll", 41.5f)
            putLong("time", 1L)
            putString("recent", "$url\tChapter\texample.com\t1")
        }
        assertNull(ReadingState.browseUrl(context))
        assertNull(ReadingState.resumeUrl(context, "other", "https://other.com"))
        assertEquals(url, ReadingState.resumeUrl(context, "example.com", "https://www.example.com"))
        assertEquals(url, ReadingState.recentPages(context).single().url)
        assertEquals(41.5f, ReadingState.scrollFor(context, url), 0f)
        ReadingState.save(context, "$url/2", 5f, "example.com")
        assertEquals(41.5f, ReadingState.scrollFor(context, url), 0f)
    }

    @Test
    fun explicitBrowseAndSiteAreMutuallyExclusive() {
        ReadingState.save(context, url, 25f, "")
        assertEquals(url, ReadingState.browseUrl(context))
        assertNull(ReadingState.resumeUrl(context, "example.com", url))
        assertNull(ReadingState.resumeUrl(context, "", url))
        ReadingState.save(context, url, 0f, "site")
        assertNull(ReadingState.browseUrl(context))
        assertNull(ReadingState.resumeUrl(context, "other", url))
        assertEquals(url, ReadingState.resumeUrl(context, "site", "https://other.com"))
        assertEquals(0f, ReadingState.scrollFor(context, url), 0f)
    }

    @Test
    fun updatingPositionRefreshesRecencyBeforeEviction() {
        repeat(12) { ReadingState.save(context, "$url/$it", it.toFloat(), "site") }
        ReadingState.save(context, "$url/0", 73f, "site")
        ReadingState.save(context, "$url/12", 8f, "site")
        assertEquals(73f, ReadingState.scrollFor(context, "$url/0"), 0f)
        assertEquals(-1f, ReadingState.scrollFor(context, "$url/1"), 0f)
        assertEquals(8f, ReadingState.scrollFor(context, "$url/12"), 0f)
    }

    @Test
    fun saveWithTitleAtomicallyUpdatesPositionAndRecent() {
        ReadingState.save(context, url, 120f, "site", 0.5f, title = "Глава 5")
        assertEquals(120f, ReadingState.scrollFor(context, url), 0f)
        assertEquals(0.5f, ReadingState.progressFor(context, url))
        val recent = ReadingState.recentPages(context).single()
        assertEquals(url, recent.url)
        assertEquals("Глава 5", recent.title)
        assertEquals("site", recent.siteId)
    }

    @Test
    fun saveWithTitleReplacesRecentEntryWithoutDuplicates() {
        val other = "$url/other"
        ReadingState.rememberPage(context, other, "Другая", "site")
        ReadingState.rememberPage(context, url, "Старая глава", "site")
        ReadingState.save(context, url, 120f, "site", 0.5f, title = "Глава 5\tновая")
        val recent = ReadingState.recentPages(context)
        assertEquals(listOf(url, other), recent.map { it.url })
        assertEquals("Глава 5 новая", recent.first().title)
    }

    @Test
    fun saveWithoutTitleKeepsExistingRecentEntry() {
        ReadingState.rememberPage(context, url, "Старое название", "site")
        ReadingState.save(context, url, 30f, "site")
        assertEquals("Старое название", ReadingState.recentPages(context).single().title)
    }
}
