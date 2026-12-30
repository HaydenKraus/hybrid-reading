package app.hybridreading

import android.webkit.WebView
import kotlin.math.roundToInt

/** Координаты WebView физические, а старые позиции из window.scrollY хранятся в CSS-пикселях. */
internal class ReadingPosition(
    private val view: WebView,
    /** Сохраняет только тот WebView, который сейчас действительно видит читатель. */
    private val active: () -> Boolean = { true },
    private val titleProvider: () -> String = { view.title.orEmpty() },
) {
    private var page: String? = null
    private var siteId = ""
    private var target = 0f
    private var retries = 0
    private var stableChecks = 0
    private val checkpoint = Runnable { save() }
    private val restore = Runnable { tryRestore() }

    fun clear() {
        view.removeCallbacks(checkpoint)
        view.removeCallbacks(restore)
        page = null
        target = 0f
    }

    fun ready(
        url: String,
        id: String,
    ) {
        if (page == url || url != view.url || !isWebUrl(url)) return
        clear()
        page = url
        siteId = if (id.startsWith("browse:")) "" else id
        target = ReadingState.scrollFor(view.context, url).coerceAtLeast(0f)
        if (target > 0) {
            retries = 60
            stableChecks = 0
            view.post(restore)
        }
        save()
    }

    fun userScroll() {
        target = 0f
        view.removeCallbacks(restore)
    }

    fun scrolled() {
        if (page == null || (target > 0f && retries > 0)) return
        target = 0f
        view.removeCallbacks(checkpoint)
        view.postDelayed(checkpoint, 400)
    }

    private fun tryRestore() {
        if (target <= 0f || page != view.url) return
        val y = (target * view.scale).roundToInt()
        // WebView может сдвинуть текст после первого кадра, когда применит стили и якоря.
        if (view.scrollY == y && y > 0) {
            if (++stableChecks >= 3) {
                target = 0f
                return
            }
        } else {
            stableChecks = 0
            view.scrollTo(0, y)
        }
        if (--retries > 0) {
            view.postDelayed(restore, 250)
        } else {
            target = 0f
        }
    }

    fun save(withRecent: Boolean = false) {
        val url = page ?: return
        if (!active() || view.url != url || view.windowToken == null) return
        // Не записываем ноль, пока картинки и текст ещё не создали достаточную высоту.
        val scroll = if (target > 0f) target else view.scrollY / view.scale
        val progress = if (target > 0f) null else view.chapterProgress()
        val shortPage = target <= 0f && view.contentHeight > 0 && view.height > 0 && progress == null
        val pageTitle = if (withRecent) titleProvider() else null
        ReadingState.save(view.context, url, scroll, siteId, progress, clearProgress = shortPage, title = pageTitle)
    }
}

internal fun WebView.chapterProgress(): Float? = readingFraction(scrollY, contentHeight * scale, height)

internal fun readingFraction(
    offset: Int,
    contentPixels: Float,
    viewport: Int,
): Float? {
    val range = contentPixels - viewport
    if (viewport <= 0 || !range.isFinite() || range <= 1f) return null
    return (offset / range).coerceIn(0f, 1f)
}
