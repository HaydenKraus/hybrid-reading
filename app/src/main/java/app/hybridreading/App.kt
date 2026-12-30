package app.hybridreading

import android.app.Application
import android.content.pm.ApplicationInfo
import android.webkit.WebView

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        SitesStore.init(this)
        AppearanceStore.init(this)
        // Правила блокировки рекламы читаются из ресурсов в фоне: к открытию сайта они готовы.
        AdBlock.init(this)
        UpdateMonitor.schedule(this)
        // Недельный бэкап профиля в «Загрузки» — страховка от потери данных.
        BackupWorker.schedule(this)
        // Отладка WebView — только в debug-сборке: в релизе чужая страница не должна получить CDP.
        val debuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (debuggable) WebView.setWebContentsDebuggingEnabled(true)
    }
}
