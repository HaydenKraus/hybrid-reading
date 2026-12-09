package app.hybridreading

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ScrollView
import android.widget.TextView
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Кнопка меню: три действия, раскрытие и колбэки. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MenuControllerTest {
    @Test
    fun parentResizeShrinksOpenActionListWithoutAnotherUserAction() {
        val (controller, parent, _) = controller()
        controller.restore()
        controller.expand(true)
        val root = parent.getChildAt(0) as ViewGroup
        val scroll = (0 until root.childCount).map { root.getChildAt(it) }.filterIsInstance<ScrollView>().single()
        val fullHeight = scroll.layoutParams.height
        parent.layout(0, 0, 1080, 250)
        assertTrue(controller.isExpanded())
        assertTrue(scroll.layoutParams.height in 1 until fullHeight)
        controller.dispose()
    }

    private fun controller(): Triple<MenuController, FrameLayout, Activity> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val parent = FrameLayout(activity)
        activity.setContentView(parent)
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, 1080, 1920)
        return Triple(MenuController(activity, parent), parent, activity)
    }

    private fun buttons(parent: ViewGroup): Map<String, ImageButton> {
        val found = HashMap<String, ImageButton>()

        fun walk(view: ViewGroup) {
            for (i in 0 until view.childCount) {
                val child = view.getChildAt(i)
                if (child is ImageButton) found[child.contentDescription?.toString().orEmpty()] = child
                if (child is ViewGroup) walk(child)
            }
        }
        walk(parent)
        return found
    }

    @Test
    fun allFourButtonsExist() {
        val (controller, parent, _) = controller()
        controller.restore()
        val names = buttons(parent).keys
        assertEquals(
            setOf(
                "Меню", "Главная", "Сайты", "Скрыть блок", "Перезагрузить", "Добавить закладку", "История",
                "Защита сайта", "Найти на странице",
            ),
            names,
        )
    }

    @Test
    fun actionsHiddenUntilExpanded() {
        val (controller, parent, _) = controller()
        controller.restore()
        val found = buttons(parent)

        assertFalse(controller.isExpanded())
        assertEquals(View.GONE, found.getValue("Главная").visibility)

        controller.expand(true)
        assertTrue(controller.isExpanded())
        assertEquals(View.VISIBLE, found.getValue("Главная").visibility)

        controller.expand(false)
        assertEquals(View.GONE, found.getValue("Сайты").visibility)
    }

    @Test
    fun hidesAndRevealsFromEdge() {
        val (controller, _, _) = controller()
        controller.restore()

        assertFalse(controller.isHidden())
        controller.hide()
        assertTrue(controller.isHidden())
        controller.reveal()
        assertFalse(controller.isHidden())
    }

    @Test
    fun actionsCallTheirCallbacks() {
        val (controller, parent, _) = controller()
        controller.restore()
        controller.expand(true)
        val found = buttons(parent)
        var homeCalls = 0
        var sitesCalls = 0
        var hideCalls = 0
        var bookmarkCalls = 0
        var historyCalls = 0
        var reloadCalls = 0
        controller.bind(
            onHome = { homeCalls++ },
            onSites = { sitesCalls++ },
            onHide = { hideCalls++ },
            onBookmark = { bookmarkCalls++ },
            onHistory = { historyCalls++ },
            onReload = { reloadCalls++ },
        )

        found.getValue("Главная").performClick()
        found.getValue("Сайты").performClick()
        found.getValue("Скрыть блок").performClick()
        found.getValue("Добавить закладку").performClick()
        found.getValue("История").performClick()
        found.getValue("Перезагрузить").performClick()

        assertEquals(1, homeCalls)
        assertEquals(1, sitesCalls)
        assertEquals(1, hideCalls)
        assertEquals(1, bookmarkCalls)
        assertEquals(1, historyCalls)
        assertEquals(1, reloadCalls)
        // После выбора действия меню сворачивается.
        assertFalse(controller.isExpanded())
    }

    @Test
    fun restoredPositionKeepsButtonsInsideScreen() {
        val (controller, parent, _) = controller()
        controller.restore()

        val found = buttons(parent)
        val main = found.getValue("Меню")
        assertTrue(main.left >= 0)
        assertTrue(main.top >= 0)
        assertTrue(main.right <= 1080)
        assertTrue(main.bottom <= 1920)
    }

    @Test
    fun actionsScrollInsideShortScreen() {
        val (controller, parent, activity) = controller()
        val height = (240 * activity.resources.displayMetrics.density).toInt()
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, 1080, height)
        controller.restore()
        controller.expand(true)
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, 1080, height)

        val root = parent.getChildAt(0) as ViewGroup
        val scroll =
            (0 until root.childCount).map { root.getChildAt(it) }.filterIsInstance<ScrollView>().single()
        assertTrue(scroll.height > 0)
        assertTrue(scroll.top >= 0)
        assertTrue(scroll.bottom <= height)
        assertTrue(scroll.getChildAt(0).height > scroll.height)
        val main = buttons(parent).getValue("Меню")
        assertTrue(main.top >= 0)
        assertTrue(main.bottom <= height)
    }

    @Test
    fun solidAppearanceCanBeAppliedBeforeMenuIsBuilt() {
        val (controller, parent, _) = controller()
        val appearance = AppAppearance(0xFFF4F4F4.toInt(), listOf(0xFF243E92.toInt()))
        controller.applyAppearance(appearance)
        controller.restore()

        val found = buttons(parent)
        val main = found.getValue("Меню")
        val background = main.background as GradientDrawable
        assertEquals(GradientDrawable.RECTANGLE, background.shape)
        assertTrue(background.cornerRadius > 0f)
        assertEquals(appearance.accents.single(), background.color?.defaultColor)
        assertEquals(appearance.accentForegroundColor, main.imageTintList?.defaultColor)
        assertEquals(
            appearance.accents.single(),
            (found.getValue("Главная").background as GradientDrawable).color?.defaultColor,
        )
        assertEquals(appearance.accentForegroundColor, found.getValue("Главная").imageTintList?.defaultColor)
    }

    @Test
    fun gradientAppearanceUpdatesExistingButtonsWithoutClosingMenu() {
        val (controller, parent, _) = controller()
        controller.restore()
        controller.expand(true)
        val main = buttons(parent).getValue("Меню")
        val layout = main.layoutParams
        val accents = listOf(0xFF35DFCE.toInt(), 0xFFAD7DF4.toInt(), 0xFFFF6464.toInt())
        val appearance = AppAppearance(0xFF101014.toInt(), accents)

        controller.applyAppearance(appearance)

        assertTrue(controller.isExpanded())
        assertSame(main, buttons(parent).getValue("Меню"))
        assertSame(layout, main.layoutParams)
        val background = main.background as GradientDrawable
        assertArrayEquals(accents.toIntArray(), background.colors)
        assertArrayEquals(
            accents.toIntArray(),
            (buttons(parent).getValue("Перезагрузить").background as GradientDrawable).colors,
        )
        controller.applyAppearance(appearance)
        assertSame(background, main.background)
    }

    @Test
    fun changingAppearanceKeepsMenuHiddenAtEdge() {
        val (controller, parent, _) = controller()
        controller.restore()
        controller.hide()
        val accents = listOf(0xFF35DFCE.toInt(), 0xFFAD7DF4.toInt())

        controller.applyAppearance(AppAppearance(0xFF000000.toInt(), accents))

        assertTrue(controller.isHidden())
        assertFalse(controller.isExpanded())
        assertArrayEquals(
            accents.toIntArray(),
            (buttons(parent).getValue("Меню").background as GradientDrawable).colors,
        )
        controller.reveal()
        assertFalse(controller.isHidden())
        controller.expand(true)
        assertEquals(View.VISIBLE, buttons(parent).getValue("Главная").visibility)
    }

    @Test
    fun allButtonsUseSelectedAccentAndCommonSizeWithoutRecreation() {
        val (controller, parent, _) = controller()
        controller.restore()
        controller.expand(true)
        val original = buttons(parent)
        val layouts = original.mapValues { it.value.layoutParams }
        val main = original.getValue("Меню")
        val accents = listOf(0xFF35DFCE.toInt(), 0xFFAD7DF4.toInt(), 0xFFFF6464.toInt())
        assertEquals(9, original.size)

        for (count in 1..3) {
            val appearance = AppAppearance(0xFF101014.toInt(), accents.take(count))
            controller.applyAppearance(appearance)
            val updated = buttons(parent)
            assertTrue(controller.isExpanded())
            updated.forEach { (name, button) ->
                assertSame(original.getValue(name), button)
                assertSame(layouts.getValue(name), button.layoutParams)
                assertEquals(main.layoutParams.width, button.layoutParams.width)
                assertEquals(main.layoutParams.height, button.layoutParams.height)
                assertEquals(main.paddingLeft, button.paddingLeft)
                assertEquals(main.paddingTop, button.paddingTop)
                assertEquals(appearance.accentForegroundColor, button.imageTintList?.defaultColor)
                val background = button.background as GradientDrawable
                if (count == 1) {
                    assertEquals(appearance.accents.single(), background.color?.defaultColor)
                } else {
                    assertArrayEquals(appearance.accents.toIntArray(), background.colors)
                }
            }
            val backgrounds = updated.mapValues { it.value.background }
            controller.applyAppearance(appearance)
            buttons(parent).forEach { (name, button) ->
                assertSame(backgrounds.getValue(name), button.background)
            }
        }
    }

    @Test
    fun captionAndWholeRowPerformTheSameActionAndMainHasAccessibleClick() {
        val (controller, parent, _) = controller()
        var calls = 0
        controller.bind(onHome = { calls++ }, onSites = {}, onHide = {})
        controller.restore()
        val main = buttons(parent).getValue("Меню")
        main.performClick()
        assertTrue(controller.isExpanded())
        val icon = buttons(parent).getValue("Главная")
        val row = icon.parent.parent as ViewGroup
        val caption = (0 until row.childCount).map { row.getChildAt(it) }.filterIsInstance<TextView>().single()
        caption.performClick()
        assertEquals(1, calls)
        controller.expand(true)
        row.performClick()
        assertEquals(2, calls)
        assertFalse(controller.isExpanded())
    }

    @Test
    fun visibleButtonsRemain36dpAndTheirContainersProvide48dpTargets() {
        val (controller, parent, activity) = controller()
        controller.restore()
        val scale = activity.resources.displayMetrics.density
        buttons(parent).values.forEach { button ->
            assertEquals((36 * scale).toInt(), button.layoutParams.width)
            assertEquals((36 * scale).toInt(), button.layoutParams.height)
            val target = button.parent as View
            assertTrue(target.layoutParams.width >= (48 * scale).toInt())
            assertTrue(target.layoutParams.height >= (48 * scale).toInt())
        }
    }

    @Test
    fun protectionAndFindCallbacksAndBookmarkStateAreAvailableWithoutRebuilding() {
        val (controller, parent, _) = controller()
        var protection = 0
        var find = 0
        controller.bind(onHome = {}, onSites = {}, onHide = {}, onProtection = { protection++ }, onFind = { find++ })
        controller.restore()
        val bookmark = buttons(parent).getValue("Добавить закладку")
        buttons(parent).getValue("Защита сайта").performClick()
        buttons(parent).getValue("Найти на странице").performClick()
        controller.setBookmarked(true)
        assertSame(bookmark, buttons(parent).getValue("Убрать закладку"))
        controller.setBookmarked(false)
        assertSame(bookmark, buttons(parent).getValue("Добавить закладку"))
        assertEquals(1, protection)
        assertEquals(1, find)
    }

    @Test
    fun disabledAutohideStaysVisibleAndReorderingKeepsViews() {
        val (controller, parent, activity) = controller()
        controller.restore()
        val before = buttons(parent)
        MenuPreferences.save(
            activity,
            MenuOptions(order = MenuPreferences.defaultOrder.reversed(), hideDelayMillis = 0),
        )
        controller.applyPreferences()
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        assertFalse(controller.isHidden())
        before.forEach { (name, button) -> assertSame(button, buttons(parent).getValue(name)) }
        val first = before.getValue("История").parent.parent as View
        val last = before.getValue("Главная").parent.parent as View
        assertEquals(0, (first.layoutParams as FrameLayout.LayoutParams).topMargin)
        assertTrue((last.layoutParams as FrameLayout.LayoutParams).topMargin > 0)
        controller.dispose()
    }

    @Test
    fun draggingDoesNotOpenTheMenuAndLockedMenuDoesNotMove() {
        val (controller, parent, activity) = controller()
        controller.restore()
        val main = buttons(parent).getValue("Меню")

        fun drag() {
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP).forEachIndexed {
                    index,
                    action,
                ->
                val event = MotionEvent.obtain(0, index * 100L, action, 100f + index * 100f, 100f, 0)
                main.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        drag()
        assertFalse(controller.isExpanded())
        MenuPreferences.save(activity, MenuOptions(locked = true, hideDelayMillis = 0))
        controller.applyPreferences()
        val layout = (main.parent as View).layoutParams as FrameLayout.LayoutParams
        val oldBottom = layout.bottomMargin
        val oldLeft = layout.leftMargin
        val oldRight = layout.rightMargin
        drag()
        assertFalse(controller.isExpanded())
        assertEquals(oldBottom, layout.bottomMargin)
        assertEquals(oldLeft, layout.leftMargin)
        assertEquals(oldRight, layout.rightMargin)
        controller.dispose()
    }
}
