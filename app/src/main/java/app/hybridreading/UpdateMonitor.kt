package app.hybridreading

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Необязательные уведомления: проверяем релизы, но никогда не скачиваем и не устанавливаем APK. */
object UpdateMonitor {
    const val ACTION_SHOW_UPDATES = "app.hybridreading.SHOW_UPDATES"

    internal const val PREFS = "update_notifications"
    internal const val ENABLED = "enabled"
    private const val PERMISSION_REQUESTED = "permission_requested"
    private const val LAST_NOTIFIED_TAG = "last_notified_tag"
    private const val PERIODIC_WORK = "update-notifications-daily"
    private const val IMMEDIATE_WORK = "update-notifications-now"
    private const val CHANNEL_ID = "app_updates"
    private const val NOTIFICATION_ID = 214

    fun isEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ENABLED, true)

    /** Автоматически спрашиваем разрешение один раз; явное включение остаётся отдельным действием. */
    fun shouldRequestPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && isEnabled(context) &&
            !context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(PERMISSION_REQUESTED, false) &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

    fun markPermissionRequested(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(PERMISSION_REQUESTED, true) }
    }

    @Synchronized
    fun setEnabled(
        context: Context,
        enabled: Boolean,
    ) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean(ENABLED, enabled) }
        if (enabled) {
            schedule(context)
            val immediate =
                OneTimeWorkRequestBuilder<UpdateMonitorWorker>()
                    .setConstraints(constraints())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                    .build()
            WorkManager.getInstance(context).enqueueUniqueWork(IMMEDIATE_WORK, ExistingWorkPolicy.REPLACE, immediate)
        } else {
            val workManager = WorkManager.getInstance(context)
            workManager.cancelUniqueWork(PERIODIC_WORK)
            workManager.cancelUniqueWork(IMMEDIATE_WORK)
            NotificationManagerCompat.from(context).cancel(NOTIFICATION_ID)
        }
    }

    /** KEEP сохраняет расписание: открытие приложения не переносит следующую проверку. */
    @Synchronized
    fun schedule(context: Context) {
        if (!isEnabled(context)) return
        val daily =
            PeriodicWorkRequestBuilder<UpdateMonitorWorker>(24, TimeUnit.HOURS)
                .setInitialDelay(24, TimeUnit.HOURS)
                .setConstraints(constraints())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
                .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK,
            ExistingPeriodicWorkPolicy.KEEP,
            daily,
        )
    }

    private fun constraints(): Constraints =
        Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

    /** Учитываем и общее разрешение, и отдельный системный переключатель канала обновлений. */
    fun canNotify(context: Context): Boolean {
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return false
        }
        if (!NotificationManagerCompat.from(context).areNotificationsEnabled()) return false
        val channel = context.getSystemService(NotificationManager::class.java).getNotificationChannel(CHANNEL_ID)
        return channel?.importance != NotificationManager.IMPORTANCE_NONE
    }

    /** Проверяем настройку повторно под тем же lock, что и выключение: запоздалый worker не уведомит. */
    @Synchronized
    internal fun notifyIfNew(
        context: Context,
        release: UpdateChecker.Release,
    ): Boolean {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!isEnabled(context) || release.tag == prefs.getString(LAST_NOTIFIED_TAG, null)) return false
        if (!UpdateChecker.isNewer(release.version, BuildConfig.VERSION_NAME) || !canNotify(context)) return false
        val notifications = NotificationManagerCompat.from(context)
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Обновления приложения", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Уведомления о новых версиях Hybrid Reading без автоматической установки"
            },
        )
        if (manager.getNotificationChannel(CHANNEL_ID).importance == NotificationManager.IMPORTANCE_NONE) return false
        val intent =
            Intent(context, MainActivity::class.java).apply {
                action = ACTION_SHOW_UPDATES
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        val pendingIntent =
            PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_reload)
                .setContentTitle("Доступна версия ${release.version}")
                .setContentText("Нажмите, чтобы посмотреть изменения и обновить Hybrid Reading")
                .setContentIntent(pendingIntent)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build()
        return try {
            notifications.notify(NOTIFICATION_ID, notification)
            prefs.edit { putString(LAST_NOTIFIED_TAG, release.tag) }
            true
        } catch (_: SecurityException) {
            // Системное разрешение могло измениться между проверкой и notify; повторим в следующий раз.
            false
        }
    }
}

class UpdateMonitorWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        if (!UpdateMonitor.isEnabled(applicationContext)) return Result.success()
        if (!UpdateMonitor.canNotify(applicationContext)) return Result.success()
        val result =
            try {
                withContext(Dispatchers.IO) { UpdateChecker.check() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                return Result.retry()
            } catch (_: Exception) {
                return Result.failure()
            }
        if (!UpdateMonitor.isEnabled(applicationContext)) return Result.success()
        return when (result) {
            is UpdateChecker.Check.Newer -> {
                UpdateMonitor.notifyIfNew(applicationContext, result.release)
                Result.success()
            }
            is UpdateChecker.Check.Actual -> Result.success()
            is UpdateChecker.Check.Failed -> if (result.retryable) Result.retry() else Result.success()
        }
    }
}
