package app.hybridreading

import android.app.Application

/** Unit fixtures initialise app stores without starting background Android workers. */
class UnitTestApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        SitesStore.init(this)
        AppearanceStore.init(this)
        AdBlock.init(this)
    }
}
