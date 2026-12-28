package red.elevated.phmobile.ui.screens.clips

import androidx.annotation.StringRes
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import red.elevated.phmobile.R
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.siteSegment
import red.elevated.phmobile.ui.SegmentScoped

/** Clips: everybody's ("clips", also a button of the bottom bar) or the account's own ("clips?mine=true"). They are made in the player. */
fun NavGraphBuilder.clipPages(settings: Settings) {
    composable("clips?mine={mine}", arguments = listOf(navArgument("mine") { type = NavType.BoolType; defaultValue = false })) { entry ->
        SegmentScoped(settings.siteSegment) { ClipsScreen(settings, mine = entry.arguments?.getBoolean("mine") == true) }
    }
}

/** Titles of those pages for the top bar. */
@StringRes
fun clipTitle(route: String): Int? = if (route == "clips") R.string.nav_clips else null
