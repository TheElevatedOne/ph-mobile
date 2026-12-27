package red.elevated.phmobile.ui.screens.community

import androidx.annotation.StringRes
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import red.elevated.phmobile.data.Settings

/** The pages of the community. "community" is also a button of the bottom bar. */
fun NavGraphBuilder.communityPages(settings: Settings) {
    composable("community") { }
}

/** Titles of those pages for the top bar; the name of a page comes from its "title" argument if it has one. */
@StringRes
fun communityTitle(route: String): Int? = null
