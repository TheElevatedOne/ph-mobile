package red.elevated.phmobile.ui.screens.clips

import androidx.annotation.StringRes
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import red.elevated.phmobile.data.Settings

/** Clips: everybody's ("clips", also a button of the bottom bar), the account's own, and the clip maker. */
fun NavGraphBuilder.clipPages(settings: Settings) {
    composable("clips") { }
}

/** Titles of those pages for the top bar. */
@StringRes
fun clipTitle(route: String): Int? = null
