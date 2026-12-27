package red.elevated.phmobile

import android.app.Application
import android.content.res.Configuration
import android.content.res.Resources
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import red.elevated.phmobile.data.AppLanguages

class PhApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    /** The texts of everything outside the activity (messages, notifications, workers) are in the app's language too. */
    override fun getResources(): Resources = AppLanguages.resources(baseContext, super.getResources())

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppLanguages.refresh(this)
    }

    override fun onCreate() {
        super.onCreate()
        instance = this
        AppLanguages.init(this)
        red.elevated.phmobile.data.AppLog.init(filesDir)
        container = AppContainer(this)
        // Every app-list entry is off in the manifest; this turns the right one on (first start, after an update).
        runCatching { red.elevated.phmobile.privacy.Disguise.ensureEntry(this) }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = container.imageLoader

    companion object {
        lateinit var instance: PhApp
            private set
    }
}

val android.content.Context.container: AppContainer get() = (applicationContext as PhApp).container
