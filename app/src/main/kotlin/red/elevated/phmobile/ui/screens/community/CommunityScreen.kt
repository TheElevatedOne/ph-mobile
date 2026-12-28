package red.elevated.phmobile.ui.screens.community

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.extractor.model.CommunityContent
import red.elevated.phmobile.extractor.model.CommunityFilters
import red.elevated.phmobile.extractor.model.CommunityMembers
import red.elevated.phmobile.extractor.model.CommunitySection
import red.elevated.phmobile.extractor.model.FeedSection
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.countForPlural
import red.elevated.phmobile.ui.components.formatCount

internal enum class CommunityPart(@StringRes val label: Int) {
    FOLLOWING(R.string.community_following), EVERYONE(R.string.community_everyone), MEMBERS(R.string.community_members),
}

internal class CommunityViewModel(app: Application) : FeedViewModel(app) {
    fun following(section: FeedSection) = feed(section) { c.api.feed(section, it) }
    fun everyone(filters: CommunityFilters) = feed(filters) { c.api.community(filters, it) }
}

/** The community: what the followed people do, what everybody does, and a search for members. [named]: it says its name itself, as no title stands above it. */
@Composable
internal fun CommunityScreen(named: Boolean) {
    var part by rememberSaveable { mutableStateOf(CommunityPart.FOLLOWING) }
    val header: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth()) {
            CommunityBar(named)
            TabChips(CommunityPart.entries, part, label = { stringResource(it.label) }) { part = it }
        }
    }
    // Each part keeps its place while another one is looked at.
    rememberSaveableStateHolder().SaveableStateProvider(part) {
        when (part) {
            CommunityPart.FOLLOWING -> FollowingPane(header)
            CommunityPart.EVERYONE -> EveryonePane(header)
            CommunityPart.MEMBERS -> MembersPane(header)
        }
    }
}

/** The page's name, and the ways to messages, notifications, contests and an own post. */
@Composable
private fun CommunityBar(named: Boolean) {
    val nav = LocalAppNav.current
    val c = LocalContext.current.container
    val inbox = remember { Inboxes.of(c) }
    val messages by inbox.state.collectAsState()
    LifecycleStartEffect(inbox) {
        inbox.refreshAfter(2 * 60_000L)
        onStopOrDispose { }
    }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (!named) Spacer(Modifier.weight(1f))
        else Text(stringResource(R.string.nav_community), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(12.sp, MaterialTheme.typography.titleLarge.fontSize), modifier = Modifier.weight(1f).semantics { heading() })
        IconButton(onClick = { nav.page("community_messages") }) {
            val n = messages.unread
            BadgedBox(badge = { if (n > 0) Badge(Modifier.clearAndSetSemantics { }) { Text(formatCount(n.toLong())) } }) {
                Icon(Icons.AutoMirrored.Outlined.Chat,
                    if (n > 0) pluralStringResource(R.plurals.community_messages_unread, countForPlural(n.toLong()), formatCount(n.toLong())) else stringResource(R.string.community_messages))
            }
        }
        IconButton(onClick = { nav.page("community_notifications") }) { Icon(Icons.Outlined.Notifications, stringResource(R.string.community_notifications)) }
        IconButton(onClick = { nav.page("community_contests") }) { Icon(Icons.Outlined.EmojiEvents, stringResource(R.string.community_contests)) }
        IconButton(onClick = { if (c.mayChange()) nav.page("community_post") }) { Icon(Icons.Outlined.Edit, stringResource(R.string.community_write)) }
    }
}

@Composable
private fun FollowingPane(header: @Composable () -> Unit) {
    val vm: CommunityViewModel = viewModel()
    var section by rememberSaveable { mutableStateOf(FeedSection.ALL) }
    key(section) {
        FeedColumn(vm.following(section), R.string.feed_following_empty) {
            Column(Modifier.fillMaxWidth()) {
                header()
                Row(Modifier.padding(horizontal = 12.dp)) { MenuChip(FeedSection.entries, section, FeedSection.ALL, { stringResource(it.labelRes) }) { section = it } }
            }
        }
    }
}

@Composable
private fun EveryonePane(header: @Composable () -> Unit) {
    val vm: CommunityViewModel = viewModel()
    val c = LocalContext.current.container
    val normal = remember { CommunityFilters(section = c.api.segment.community()) }
    var filters by rememberSaveable(stateSaver = jsonSaver(CommunityFilters.serializer())) { mutableStateOf(normal) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    key(filters) {
        FeedColumn(vm.everyone(filters), R.string.feed_everyone_empty) {
            Column(Modifier.fillMaxWidth()) {
                header()
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val set = listOf(filters.content != normal.content, filters.members != normal.members, filters.section != normal.section).count { it }
                    FiltersChip(set) { choosing = true }
                    OrderChip(filters.newest, R.string.community_filters_order_top) { filters = filters.copy(newest = it) }
                }
            }
        }
    }
    if (choosing) {
        var draft by rememberSaveable(stateSaver = jsonSaver(CommunityFilters.serializer())) { mutableStateOf(filters) }
        FiltersSheet(onReset = { draft = normal.copy(newest = draft.newest) }, onDone = { filters = draft; choosing = false }) {
            FilterChoice(stringResource(R.string.community_filters_content), CommunityContent.entries, draft.content, { stringResource(it.labelRes) }) { draft = draft.copy(content = it) }
            FilterChoice(stringResource(R.string.community_filters_members), CommunityMembers.entries, draft.members, { stringResource(it.labelRes) }) { draft = draft.copy(members = it) }
            FilterChoice(stringResource(R.string.community_filters_section), CommunitySection.entries, draft.section, { stringResource(it.labelRes) }) { draft = draft.copy(section = it) }
            FilterChoice(stringResource(R.string.community_filters_order), listOf(false, true), draft.newest,
                { stringResource(if (it) R.string.sort_newest else R.string.community_filters_order_top) }) { draft = draft.copy(newest = it) }
        }
    }
}

/** Newest first, or the site's own order, which is called [other]. */
@Composable
internal fun OrderChip(newest: Boolean, @StringRes other: Int, onPick: (newest: Boolean) -> Unit) =
    MenuChip(listOf(false, true), newest, false, { stringResource(if (it) R.string.sort_newest else other) }, onPick)
