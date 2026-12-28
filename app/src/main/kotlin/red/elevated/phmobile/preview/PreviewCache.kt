package red.elevated.phmobile.preview

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import java.io.File

/** The preview clips that stay on the phone, 256 MB at most. One for the whole app: its folder can only be opened once. */
@OptIn(UnstableApi::class)
class PreviewCache(private val context: Context) {
    private var opened: SimpleCache? = null

    @Synchronized
    fun open(): SimpleCache = opened ?: SimpleCache(
        File(context.cacheDir, FOLDER), LeastRecentlyUsedCacheEvictor(256L * 1024 * 1024), StandaloneDatabaseProvider(context),
    ).also { opened = it }

    /** Once open it stays open while the app runs, so it has to be emptied through its own functions. */
    @Synchronized
    fun clear() {
        opened?.run { keys.toList().forEach(::removeResource) }
    }

    companion object {
        /** In the app's cache folder. */
        const val FOLDER = "previews"
    }
}
