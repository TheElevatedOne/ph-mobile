package red.elevated.phmobile

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader

class PhApp : Application(), SingletonImageLoader.Factory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        red.elevated.phmobile.data.AppLog.init(filesDir)
        container = AppContainer(this)
        // Every app-list entry is off in the manifest; this turns the right one on (first start, after an update).
        runCatching { red.elevated.phmobile.privacy.Disguise.ensureEntry(this) }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader = container.imageLoader
}

val android.content.Context.container: AppContainer get() = (applicationContext as PhApp).container
