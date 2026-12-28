package red.elevated.phmobile.extractor

import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext

/**
 * While this is in the coroutine's context, lists of videos come from the site's desktop pages instead of its phone pages.
 *
 * Both show the same videos. The phone pages have the larger pictures, but the site keeps them for hours: most of the preview
 * addresses in them have ended before the page arrives (2026-12-28: 1 of 41 worked, on the desktop page all 43).
 */
data object DesktopLists : CoroutineContext.Element, CoroutineContext.Key<DesktopLists> {
    override val key: CoroutineContext.Key<*> get() = this

    internal suspend fun wanted(): Boolean = coroutineContext[this] != null
}
