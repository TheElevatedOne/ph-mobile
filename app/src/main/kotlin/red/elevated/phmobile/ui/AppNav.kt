package red.elevated.phmobile.ui

import androidx.compose.runtime.staticCompositionLocalOf
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.VideoSummary

/** Everything a screen can open, in one piece: `LocalAppNav.current.video(v)`. */
class AppNav(
    val video: (VideoSummary) -> Unit,
    /** A video of which only the key is known. */
    val videoKey: (viewKey: String, title: String) -> Unit,
    /** A pornstar, model, member or channel: whoever the path belongs to. */
    val profile: (path: String, name: String) -> Unit,
    val category: (path: String, title: String) -> Unit,
    val search: (query: String) -> Unit,
    val gif: (id: Long, title: String) -> Unit,
    val album: (id: Long, title: String) -> Unit,
    val photo: (id: Long) -> Unit,
    /** Somebody's playlist. */
    val playlist: (id: Long, title: String) -> Unit,
    /** Shorts by view key; [thenFeed]: the feed goes on after them. */
    val shorts: (keys: List<String>, thenFeed: Boolean) -> Unit,
    /** Any page of the app by its route, such as "community" or "settings?cat=PRIVACY". */
    val page: (route: String) -> Unit,
    val back: () -> Unit,
) {
    fun uploader(u: UploaderRef) { u.path?.let { profile(it, u.name) } }
}

val LocalAppNav = staticCompositionLocalOf<AppNav> { error("no AppNav") }
