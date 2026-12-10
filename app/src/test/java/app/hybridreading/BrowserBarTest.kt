package app.hybridreading

import android.app.Activity
import android.content.ClipboardManager
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.Button
import android.widget.EditText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class BrowserBarTest {
    private val context = Robolectric.buildActivity(Activity::class.java).setup().get()
    private val page =
        object : WebView(context) {
            var address = "https://example.com/redirect?x=1#chapter"
            var requested: String? = null

            override fun getUrl(): String = address

            override fun getTitle(): String = "Найденная страница"

            override fun loadUrl(url: String) {
                requested = url
            }
        }
    private var added: Pair<String, String>? = null
    private val bar = BrowserBar(context, page) { url, title -> added = url to title }

    private fun descendants(view: View): List<View> =
        listOf(view) +
            if (view is ViewGroup) {
                (0 until view.childCount).flatMap { descendants(view.getChildAt(it)) }
            } else {
                emptyList()
            }

    private fun click(label: String) =
        descendants(bar).filterIsInstance<Button>().single {
            it.text == label
        }.performClick()

    @Test
    fun unchangedAppearanceReusesBackgroundButFontConfigurationStillUpdates() {
        val appearance = AppAppearance(buttonShape = ButtonShape.SQUARE).resolved(false)
        bar.applyAppearance(appearance)
        val button = descendants(bar).filterIsInstance<Button>().first()
        val background = button.background
        val textSize = button.textSize
        bar.applyAppearance(appearance.copy())
        assertSame(background, button.background)
        org.robolectric.RuntimeEnvironment.setFontScale(2f)
        bar.applyAppearance(appearance)
        assertTrue(button.textSize > textSize)
        assertEquals(
            android.graphics.drawable.GradientDrawable.RECTANGLE,
            (button.background as android.graphics.drawable.GradientDrawable).shape,
        )
        page.destroy()
    }

    @Test
    fun copyAndAddUseTheCurrentAddressIncludingFragmentAfterNavigation() {
        page.address = "https://example.org/found?q=1#section"
        click("Копировать адрес")
        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
        assertEquals(page.address, clip?.getItemAt(0)?.text.toString())
        click("Добавить в сайты")
        assertEquals(page.address to page.title, added)
    }

    @Test
    fun addressInputSearchesAndRejectsExecutableSchemes() {
        val input = descendants(bar).filterIsInstance<EditText>().single()
        input.setText("javascript:alert(1)")
        click("Открыть")
        assertNull(page.requested)
        input.setText("книга онлайн")
        click("Открыть")
        assertEquals(SearchAddress.resolve("книга онлайн"), page.requested)
        page.destroy()
    }
}
