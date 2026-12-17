package app.hybridreading

import android.Manifest
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class UpdateMonitorTest {
    private lateinit var context: Context
    private lateinit var manager: NotificationManager
    private val release = UpdateChecker.Release("99.0.0", "v99.0.0", "https://example.org/update.apk", "Changes", 123L)

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(UpdateMonitor.PREFS, Context.MODE_PRIVATE).edit().clear().commit()
        manager = context.getSystemService(NotificationManager::class.java)
        manager.cancelAll()
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun enablePreference(enabled: Boolean) {
        context.getSharedPreferences(UpdateMonitor.PREFS, Context.MODE_PRIVATE)
            .edit().putBoolean(UpdateMonitor.ENABLED, enabled).commit()
    }

    @Test
    fun enabledByDefaultAndNotifiesWhenAndroidPermissionAllows() {
        assertTrue(UpdateMonitor.isEnabled(context))
        assertTrue(UpdateMonitor.notifyIfNew(context, release))
        assertEquals(1, manager.activeNotifications.size)
    }

    @Test
    fun explicitDisabledPreferenceIsPreservedAndDoesNotScheduleOrNotify() {
        enablePreference(false)
        assertFalse(UpdateMonitor.isEnabled(context.applicationContext))
        // No WorkManager is initialized in this fixture: disabled scheduling must return without accessing it.
        UpdateMonitor.schedule(context)
        assertFalse(UpdateMonitor.notifyIfNew(context, release))
        assertEquals(0, manager.activeNotifications.size)
    }

    @Test
    fun requestsMissingPermissionOnceWithoutChangingEnabledPreference() {
        shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(UpdateMonitor.shouldRequestPermission(context))
        UpdateMonitor.markPermissionRequested(context)
        assertFalse(UpdateMonitor.shouldRequestPermission(context.applicationContext))
        assertTrue(UpdateMonitor.isEnabled(context))
        assertFalse(UpdateMonitor.canNotify(context))
        assertFalse(UpdateMonitor.notifyIfNew(context, release))
    }

    @Test
    fun grantedPermissionOrExplicitlyDisabledUpdatesDoNotPrompt() {
        assertFalse(UpdateMonitor.shouldRequestPermission(context))
        shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        enablePreference(false)
        assertFalse(UpdateMonitor.shouldRequestPermission(context))
    }

    @Test
    @Config(sdk = [32])
    fun androidBefore13DoesNotNeedNotificationPermissionPrompt() {
        assertTrue(UpdateMonitor.isEnabled(context))
        assertFalse(UpdateMonitor.shouldRequestPermission(context))
    }

    @Test
    fun savedPreferenceIsReadFromApplicationContext() {
        enablePreference(true)
        assertTrue(UpdateMonitor.isEnabled(context.applicationContext))
        enablePreference(false)
        assertFalse(UpdateMonitor.isEnabled(context.applicationContext))
    }

    @Test
    fun notifiesOnlyOncePerReleaseAndOpensApplication() {
        enablePreference(true)
        assertTrue(UpdateMonitor.notifyIfNew(context, release))
        assertFalse(UpdateMonitor.notifyIfNew(context, release))
        val notification = manager.activeNotifications.single().notification
        val intent = shadowOf(notification.contentIntent).savedIntent
        assertEquals(UpdateMonitor.ACTION_SHOW_UPDATES, intent.action)
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertTrue(intent.flags and Intent.FLAG_ACTIVITY_CLEAR_TOP != 0)
    }

    @Test
    fun disabledAfterCheckDoesNotNotify() {
        enablePreference(true)
        enablePreference(false)
        assertFalse(UpdateMonitor.notifyIfNew(context, release))
        assertEquals(0, manager.activeNotifications.size)
    }

    @Test
    fun missingPermissionDoesNotConsumeRelease() {
        enablePreference(true)
        shadowOf(context as Application).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertFalse(UpdateMonitor.notifyIfNew(context, release))
        shadowOf(context as Application).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        assertTrue(UpdateMonitor.notifyIfNew(context, release))
    }

    @Test
    fun disabledChannelDoesNotConsumeRelease() {
        enablePreference(true)
        assertTrue(UpdateMonitor.canNotify(context))
        manager.createNotificationChannel(
            NotificationChannel("app_updates", "Обновления", NotificationManager.IMPORTANCE_NONE),
        )
        assertFalse(UpdateMonitor.canNotify(context))
        assertFalse(UpdateMonitor.notifyIfNew(context, release))
        assertEquals(0, manager.activeNotifications.size)

        // Имитируем включение канала пользователем в системных настройках Android.
        manager.getNotificationChannel("app_updates").importance = NotificationManager.IMPORTANCE_DEFAULT
        assertTrue(UpdateMonitor.canNotify(context))
        assertTrue(UpdateMonitor.notifyIfNew(context, release))
    }

    @Test
    fun currentVersionDoesNotNotify() {
        enablePreference(true)
        assertFalse(UpdateMonitor.notifyIfNew(context, release.copy(version = BuildConfig.VERSION_NAME)))
        assertEquals(0, manager.activeNotifications.size)
    }
}
