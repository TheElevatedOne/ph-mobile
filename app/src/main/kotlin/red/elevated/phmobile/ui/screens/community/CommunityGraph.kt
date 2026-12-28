package red.elevated.phmobile.ui.screens.community

import androidx.annotation.StringRes
import androidx.compose.runtime.remember
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import kotlinx.serialization.KSerializer
import red.elevated.phmobile.R
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.siteSegment
import red.elevated.phmobile.extractor.model.Contest
import red.elevated.phmobile.extractor.model.Conversation
import red.elevated.phmobile.ui.SegmentScoped
import red.elevated.phmobile.ui.bottomTabs

private fun <T> NavBackStackEntry.argument(name: String, of: KSerializer<T>): T? = decoded(of, arguments?.getString(name))

/** The pages of the community. "community" is also a button of the bottom bar. */
fun NavGraphBuilder.communityPages(settings: Settings) {
    val segment = settings.siteSegment
    composable("community") { SegmentScoped(segment) { CommunityScreen(named = bottomTabs(settings.bottomTabs).any { it.id == "community" }) } }
    composable("community_messages") { SegmentScoped(segment) { MessagesPage() } }
    composable("community_requests") { SegmentScoped(segment) { RequestsPage() } }
    composable("community_chat?with={with}", arguments = listOf(navArgument("with") { defaultValue = "" })) { entry ->
        val with = remember(entry) { entry.argument("with", Conversation.serializer()) } ?: return@composable
        // Outside of what starts anew when privacy mode is switched: typed text stays.
        val draft = rememberDraft(with.draft)
        SegmentScoped(segment) { ChatPage(with, draft) }
    }
    composable("community_notifications") { SegmentScoped(segment) { NotificationsPage() } }
    composable("community_post") { WritePostPage() }
    composable("community_contests") { SegmentScoped(segment) { ContestsPage() } }
    composable(
        "community_contest?contest={contest}&title={title}",
        arguments = listOf(navArgument("contest") { defaultValue = "" }, navArgument("title") { defaultValue = "" }),
    ) { entry ->
        val contest = remember(entry) { entry.argument("contest", Contest.serializer()) } ?: return@composable
        SegmentScoped(segment) { ContestPage(contest) }
    }
    composable("community_fame") { SegmentScoped(segment) { HallOfFamePage() } }
}

/** Titles of those pages for the top bar; the name of a page comes from its "title" argument if it has one. */
@StringRes
fun communityTitle(route: String): Int? = when (route) {
    "community" -> R.string.nav_community
    "community_messages", "community_chat" -> R.string.community_messages
    "community_requests" -> R.string.messages_requests
    "community_notifications" -> R.string.community_notifications
    "community_post" -> R.string.community_write
    "community_contests", "community_contest" -> R.string.community_contests
    "community_fame" -> R.string.contest_fame
    else -> null
}
