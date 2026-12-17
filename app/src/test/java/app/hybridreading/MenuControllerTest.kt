package app.hybridreading

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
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
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MenuControllerTest {
    private fun controller(): Triple<MenuController, FrameLayout, Activity> {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val parent = FrameLayout(activity)
        // Keep the explicitly measured viewport independent of Activity window traversal during idleFor.
        parent.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
        )
        parent.layout(0, 0, 1080, 1920)
        return Triple(MenuController(activity, parent), parent, activity)
    }

    private fun buttons(parent: ViewGroup): Map<String, ImageButton> {
        val result = mutableMapOf<String, ImageButton>()

        fun walk(group: ViewGroup) {
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (child is ImageButton) result[child.contentDescription.toString()] = child
                if (child is ViewGroup) walk(child)
            }
        }
        walk(parent)
        return result
    }

    private fun targetPosition(icon: ImageButton): Pair<Int, Int> {
        val params = (icon.parent as View).layoutParams as FrameLayout.LayoutParams
        return params.leftMargin to params.topMargin
    }

    @Test
    fun shapeChangesInPlaceAndCaptionMetricsAreReusedUntilFontChanges() {
        val (menu, parent, _) = controller()
        menu.restore()
        menu.expand(true)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        val before = buttons(parent)
        val target = before.getValue("Настройки").parent as ViewGroup
        val caption = target.getChildAt(1) as TextView
        val metrics = caption.layoutParams
        val textSize = caption.textSize
        menu.refreshLayout()
        assertSame(metrics, caption.layoutParams)
        menu.applyAppearance(AppAppearance(buttonShape = ButtonShape.SQUARE))
        assertTrue(menu.isExpanded())
        before.forEach { (name, icon) ->
            assertSame(icon, buttons(parent).getValue(name))
            assertEquals(GradientDrawable.RECTANGLE, (icon.background as GradientDrawable).shape)
            assertTrue((icon.background as GradientDrawable).cornerRadius > 0)
        }
        org.robolectric.RuntimeEnvironment.setFontScale(1.5f)
        menu.refreshLayout()
        assertTrue(caption.textSize > textSize)
        assertTrue(metrics !== caption.layoutParams)
        menu.dispose()
    }

    @Test
    fun allEightActionsExistIncludingSettingsWithoutBookmarks() {
        val (menu, parent, _) = controller()
        menu.restore()
        assertEquals(
            setOf(
                "Меню", "Главная", "Сайты", "Защита сайта", "Найти на странице",
                "Скрыть блок", "Перезагрузить", "Настройки", "История",
            ),
            buttons(parent).keys,
        )
        menu.dispose()
    }

    @Test
    fun mainAndOutsideClickOpenAndCloseRingWithOneStateNotification() {
        val (menu, parent, _) = controller()
        val changes = mutableListOf<Boolean>()
        menu.onExpandedChanged = { changes += it }
        menu.restore()
        assertEquals(View.GONE, buttons(parent).getValue("Главная").visibility)
        buttons(parent).getValue("Меню").performClick()
        menu.expand(true)
        assertTrue(menu.isExpanded())
        assertEquals(View.VISIBLE, buttons(parent).getValue("Главная").visibility)
        assertTrue(buttons(parent).containsKey("Закрыть меню"))
        parent.getChildAt(0).performClick()
        assertFalse(menu.isExpanded())
        assertEquals(listOf(true, false), changes)
        menu.dispose()
    }

    @Test
    fun settingsAndOtherActionsInvokeTheirCallbacksAndCollapse() {
        val (menu, parent, _) = controller()
        val calls = mutableListOf<String>()
        menu.bind(
            onHome = { calls += "home" },
            onSites = { calls += "sites" },
            onHide = { calls += "hide" },
            onHistory = { calls += "history" },
            onReload = { calls += "reload" },
            onProtection = { calls += "protection" },
            onFind = { calls += "find" },
            onSettings = { calls += "settings" },
        )
        menu.restore()
        listOf(
            "Главная",
            "Сайты",
            "Скрыть блок",
            "История",
            "Перезагрузить",
            "Защита сайта",
            "Найти на странице",
            "Настройки",
        ).forEach { caption ->
            menu.expand(true)
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
            buttons(parent).getValue(caption).performClick()
            assertFalse(menu.isExpanded())
        }
        assertEquals(listOf("home", "sites", "hide", "history", "reload", "protection", "find", "settings"), calls)
        menu.dispose()
    }

    @Test
    fun fullTouchTargetAndIconPerformTheSameActionAndExposeLabels() {
        val (menu, parent, _) = controller()
        var calls = 0
        menu.bind(onHome = { calls++ }, onSites = {}, onHide = {})
        menu.restore()
        menu.expand(true)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        val icon = buttons(parent).getValue("Главная")
        val target = icon.parent as View
        assertEquals("Главная", target.contentDescription)
        assertEquals("Главная", target.tooltipText)
        assertEquals("Главная", icon.tooltipText)
        target.performClick()
        menu.expand(true)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        icon.performClick()
        assertEquals(2, calls)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, icon.importantForAccessibility)
        menu.dispose()
    }

    @Test
    fun openingMovesTheCentreInsideAndCollapsingRestoresDockedAnchor() {
        val (menu, parent, _) = controller()
        menu.restore()
        val icon = buttons(parent).getValue("Меню")
        val docked = targetPosition(icon)
        menu.expand(true)
        assertFalse(docked == targetPosition(icon))
        menu.expand(false)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertEquals(1080, parent.width)
        assertEquals(1920, parent.height)
        assertEquals(docked, targetPosition(icon))
        menu.dispose()
    }

    @Test
    fun resizeRepositionsOpenRingWithoutClosingOrRecreatingActions() {
        val (menu, parent, activity) = controller()
        menu.restore()
        menu.expand(true)
        val before = buttons(parent)
        val scale = activity.resources.displayMetrics.density
        val width = (640 * scale).toInt()
        val height = (312 * scale).toInt()
        parent.layout(0, 0, width, height)
        assertTrue("Viewport ${parent.width}x${parent.height}, density=$scale", menu.isExpanded())
        before.forEach { (name, icon) ->
            assertSame(icon, buttons(parent).getValue(name))
            val params = (icon.parent as View).layoutParams as FrameLayout.LayoutParams
            assertTrue(params.leftMargin >= 0 && params.topMargin >= 0)
            assertTrue(params.leftMargin + params.width <= width)
            assertTrue(params.topMargin + params.height <= height)
        }
        menu.dispose()
    }

    @Test
    fun larger48dpCirclesHaveReadableCaptionsBelowAndIndependentTouchTargets() {
        val (menu, parent, activity) = controller()
        menu.restore()
        menu.expand(true)
        val scale = activity.resources.displayMetrics.density
        buttons(parent).values.forEach { icon ->
            assertEquals((48 * scale).toInt(), icon.layoutParams.width)
            assertEquals((48 * scale).toInt(), icon.layoutParams.height)
            assertEquals((12 * scale).toInt(), icon.paddingLeft)
            assertEquals(GradientDrawable.OVAL, (icon.background as GradientDrawable).shape)
            val target = icon.parent as View
            assertTrue(target.layoutParams.width >= (48 * scale).toInt())
            assertTrue(target.layoutParams.height >= (48 * scale).toInt())
            if (icon.contentDescription != "Закрыть меню") {
                val caption = (target as ViewGroup).getChildAt(1) as TextView
                assertTrue(caption.text.isNotBlank())
                assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO, caption.importantForAccessibility)
                val labelParams = caption.layoutParams as FrameLayout.LayoutParams
                assertTrue(labelParams.topMargin >= icon.layoutParams.height)
                assertTrue(labelParams.topMargin + caption.measuredHeight <= target.layoutParams.height)
                assertTrue(caption.measuredWidth <= target.layoutParams.width)
            }
        }
        menu.dispose()
    }

    @Test
    fun selectedSolidAndGradientAppearancesDoNotRecreateActionsOrCloseRing() {
        val (menu, parent, _) = controller()
        menu.restore()
        menu.expand(true)
        val before = buttons(parent)
        val colours = listOf(0xFF35DFCE.toInt(), 0xFFAD7DF4.toInt(), 0xFFFF6464.toInt())
        for (count in 1..3) {
            val appearance = AppAppearance(0xFF101014.toInt(), colours.take(count))
            menu.applyAppearance(appearance)
            assertTrue(menu.isExpanded())
            before.forEach { (name, icon) ->
                assertSame(icon, buttons(parent).getValue(name))
                assertEquals(appearance.accentForegroundColor, icon.imageTintList?.defaultColor)
                val background = icon.background as GradientDrawable
                if (count == 1) {
                    assertEquals(colours[0], background.color?.defaultColor)
                } else {
                    assertArrayEquals(colours.take(count).toIntArray(), background.colors)
                }
            }
            val backgrounds = before.mapValues { it.value.background }
            menu.applyAppearance(appearance)
            before.forEach { (name, icon) -> assertSame(backgrounds.getValue(name), icon.background) }
        }
        menu.dispose()
    }

    @Test
    fun hidesAndRevealsAndKeepsHiddenStateWhenAppearanceChanges() {
        val (menu, parent, _) = controller()
        menu.restore()
        menu.hide()
        assertTrue(menu.isHidden())
        menu.applyAppearance(AppAppearance(0xFF000000.toInt(), listOf(0xFFAD7DF4.toInt())))
        assertTrue(menu.isHidden())
        menu.reveal()
        assertFalse(menu.isHidden())
        menu.expand(true)
        assertEquals(View.VISIBLE, buttons(parent).getValue("Настройки").visibility)
        menu.dispose()
    }

    @Test
    fun reorderedPreferencesMoveActionsClockwiseAndDisabledAutohideStaysVisible() {
        val (menu, parent, activity) = controller()
        menu.restore()
        val before = buttons(parent)
        MenuPreferences.save(
            activity,
            MenuOptions(order = MenuPreferences.defaultOrder.reversed(), hideDelayMillis = 0),
        )
        menu.applyPreferences()
        menu.expand(true)
        val history = targetPosition(before.getValue("История"))
        val main = targetPosition(before.getValue("Меню"))
        assertTrue(history.first < main.first)
        assertTrue(history.second < main.second)
        menu.expand(false)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        assertFalse(menu.isHidden())
        assertSame(before.getValue("Главная"), buttons(parent).getValue("Главная"))
        menu.dispose()
    }

    @Test
    fun transparentRootAndRapidTogglesLeaveNoStaleTransformsOrInvisibleTargets() {
        val (menu, parent, _) = controller()
        menu.restore()
        val root = parent.getChildAt(0) as ViewGroup
        assertEquals(10, root.childCount)
        assertEquals(null, root.background)
        repeat(5) {
            menu.expand(true)
            shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(30))
            menu.expand(false)
        }
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertEquals(null, root.background)
        buttons(parent).filterKeys { it != "Меню" }.values.forEach { icon ->
            val target = icon.parent as View
            assertEquals(View.GONE, target.visibility)
            assertFalse(target.isEnabled)
            assertEquals(0f, target.translationX, 0.001f)
            assertEquals(0f, target.translationY, 0.001f)
            assertEquals(1f, target.alpha, 0.001f)
            assertEquals(1f, target.scaleX, 0.001f)
        }
        menu.expand(true)
        assertTrue(root.background != null)
        val openingTarget = buttons(parent).getValue("Главная").parent as View
        assertFalse(openingTarget.isEnabled)
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, openingTarget.importantForAccessibility)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        buttons(parent).values.forEach { icon ->
            val target = icon.parent as View
            assertEquals(View.VISIBLE, target.visibility)
            assertEquals(0f, target.translationX, 0.001f)
            assertEquals(0f, target.translationY, 0.001f)
            assertEquals(1f, target.alpha, 0.001f)
        }
        menu.dispose()
    }

    @Test
    fun disabledAnimationsOpenAndCloseImmediately() {
        val previous = android.animation.ValueAnimator.getDurationScale()
        val setter =
            android.animation.ValueAnimator::class.java.getDeclaredMethod(
                "setDurationScale",
                Float::class.javaPrimitiveType,
            )
        setter.invoke(null, 0f)
        try {
            val (menu, parent, _) = controller()
            menu.restore()
            menu.expand(true)
            val target = buttons(parent).getValue("Главная").parent as View
            assertEquals(1f, target.alpha, 0.001f)
            assertEquals(0f, target.translationX, 0.001f)
            menu.expand(false)
            assertEquals(View.GONE, target.visibility)
            assertFalse(target.isEnabled)
            menu.dispose()
        } finally {
            setter.invoke(null, previous)
        }
    }

    @Test
    fun pageScrollHidesImmediatelyEvenWithoutTimerAndCancelsOpeningActions() {
        val (menu, parent, activity) = controller()
        MenuPreferences.save(activity, MenuOptions(hideDelayMillis = 0))
        val changes = mutableListOf<Boolean>()
        menu.onExpandedChanged = { changes += it }
        menu.restore()
        menu.expand(true)
        menu.onPageScroll()
        assertFalse(menu.isExpanded())
        assertTrue(menu.isHidden())
        assertFalse(parent.getChildAt(0).isClickable)
        buttons(parent).filterKeys { it != "Меню" }.values.forEach { icon ->
            assertEquals(View.GONE, (icon.parent as View).visibility)
            assertFalse((icon.parent as View).isEnabled)
        }
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofSeconds(30))
        assertTrue(menu.isHidden())
        assertEquals(listOf(true, false), changes)
        menu.onPageScroll()
        assertEquals(listOf(true, false), changes)
        menu.reveal()
        assertFalse(menu.isHidden())
        menu.dispose()
    }

    @Test
    fun controlHitTestIncludesCaptionButNotTransparentGaps() {
        val (menu, parent, _) = controller()
        menu.restore()
        menu.expand(true)
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        val target = buttons(parent).getValue("Настройки").parent as View
        val params = target.layoutParams as FrameLayout.LayoutParams
        val captionX = (params.leftMargin + 1).toFloat()
        val captionY = (params.topMargin + params.height - 1).toFloat()
        assertTrue(menu.isControlAt(captionX, captionY))
        assertFalse(menu.isControlAt(0f, 0f))
        menu.onPageScroll()
        assertFalse(menu.isControlAt(captionX, captionY))
        menu.dispose()
    }

    @Test
    fun draggingDoesNotClickAndLockedOrExpandedCentreDoesNotMove() {
        val (menu, parent, activity) = controller()
        menu.restore()
        val main = buttons(parent).getValue("Меню")

        fun drag() {
            listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP).forEachIndexed {
                    index, action ->
                val event = MotionEvent.obtain(0, index * 100L, action, 100f + index * 100f, 100f, 0)
                main.dispatchTouchEvent(event)
                event.recycle()
            }
        }
        drag()
        assertFalse(menu.isExpanded())
        MenuPreferences.save(activity, MenuOptions(locked = true, hideDelayMillis = 0))
        menu.applyPreferences()
        val locked = targetPosition(main)
        drag()
        assertFalse(menu.isExpanded())
        assertEquals(locked, targetPosition(main))
        menu.expand(true)
        val open = targetPosition(main)
        drag()
        assertTrue(menu.isExpanded())
        assertEquals(open, targetPosition(main))
        menu.dispose()
    }
}
