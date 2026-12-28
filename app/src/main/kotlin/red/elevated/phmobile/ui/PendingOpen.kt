package red.elevated.phmobile.ui

import red.elevated.phmobile.extractor.SiteLink

/** Something to show as soon as the app is past the lock, the age gate and login. */
sealed interface PendingOpen {
    /** A site link from another app. */
    data class Link(val link: SiteLink) : PendingOpen
    /** A site link the app has no page for; offered to the browser. */
    data class Unsupported(val url: String) : PendingOpen
    /** From a download notification; [playId] = the finished download to play. */
    data class Downloads(val playId: String?) : PendingOpen
    /** From the notification about new videos of subscriptions. */
    data object Subscriptions : PendingOpen
    /** Any page of the app, only from the test hooks of the debug build. */
    data class Page(val route: String) : PendingOpen
}
