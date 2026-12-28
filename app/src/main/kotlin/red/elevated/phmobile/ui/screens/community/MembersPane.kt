package red.elevated.phmobile.ui.screens.community

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable
import red.elevated.phmobile.R
import red.elevated.phmobile.data.sitePager
import red.elevated.phmobile.extractor.model.AgeRange
import red.elevated.phmobile.extractor.model.MemberFilters
import red.elevated.phmobile.extractor.model.MemberGender
import red.elevated.phmobile.extractor.model.MemberList
import red.elevated.phmobile.extractor.model.MemberOrientation
import red.elevated.phmobile.extractor.model.MemberRelation
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.UploaderBadges
import red.elevated.phmobile.ui.components.formatCount
import red.elevated.phmobile.ui.screens.SiteViewModel
import red.elevated.phmobile.ui.screens.pagingStates
import red.elevated.phmobile.ui.theme.ThumbShape
import kotlin.math.roundToInt

/** Which members are shown: a list of the site, or what fits the filters. */
@Serializable
internal data class MemberQuery(val list: MemberList? = null, val filters: MemberFilters = MemberFilters())

internal class MembersViewModel(app: Application) : SiteViewModel(app) {
    private val flows = HashMap<MemberQuery, Flow<PagingData<ProfileCard>>>()

    fun members(q: MemberQuery): Flow<PagingData<ProfileCard>> = flows.getOrPut(q) {
        sitePager(c::report) { page ->
            (if (q.list != null) c.api.memberList(q.list, page) else c.api.searchMembers(q.filters, page))
                .also { p -> c.avatars.putAll(p.items.map { it.path to it.imageUrl }) }
        }.cachedIn(viewModelScope)
    }
}

/** The ages the slider goes over. Its upper end means "and older". */
private const val YOUNGEST = 18
private const val OLDEST = 80
/** The highest age the site takes. */
private const val ANY_AGE = 99

/** How many of the filters are in use; the name and the order stand outside the filter sheet. */
internal fun MemberFilters.inUse(): Int = listOf(
    gender != MemberGender.ANY, orientation != MemberOrientation.ANY, relation != MemberRelation.ANY, ages != null, online, verified, withPicture, withVideos, withPhotos, withPlaylists,
).count { it }

@Composable
internal fun MembersPane(header: @Composable () -> Unit) {
    val vm: MembersViewModel = viewModel()
    var query by rememberSaveable(stateSaver = jsonSaver(MemberQuery.serializer())) { mutableStateOf(MemberQuery()) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    key(query) {
        MemberGrid(vm.members(query).collectAsLazyPagingItems()) {
            header()
            NameField(query.filters.name) { query = MemberQuery(null, query.filters.copy(name = it)) }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MenuChip(listOf(null) + MemberList.entries, query.list, null, { stringResource(it?.labelRes ?: R.string.members_all) }) { query = query.copy(list = it) }
                // The site's own lists can't be filtered.
                if (query.list == null) {
                    FiltersChip(query.filters.inUse()) { choosing = true }
                    OrderChip(query.filters.newest, R.string.sort_popular) { query = query.copy(filters = query.filters.copy(newest = it)) }
                }
            }
        }
    }
    if (choosing) MemberFilterSheet(query.filters) { query = query.copy(filters = it); choosing = false }
}

@Composable
private fun NameField(name: String, onSearch: (String) -> Unit) {
    var text by rememberSaveable(name) { mutableStateOf(name) }
    val focus = LocalFocusManager.current
    OutlinedTextField(
        text, { text = it.take(60) }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), singleLine = true, shape = CircleShape,
        placeholder = { Text(stringResource(R.string.members_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        trailingIcon = if (text.isEmpty()) null else ({
            IconButton(onClick = { text = ""; if (name.isNotEmpty()) onSearch("") }) { Icon(Icons.Default.Close, stringResource(R.string.common_clear)) }
        }),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); onSearch(text.trim()) }),
    )
}

@Composable
private fun MemberGrid(members: LazyPagingItems<ProfileCard>, header: @Composable () -> Unit) {
    val nav = LocalAppNav.current
    LazyVerticalGrid(GridCells.Adaptive(108.dp), Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") { Column { header() } }
        items(members.itemCount, key = { i -> "${members.peek(i)?.path}#$i" }, contentType = { "member" }) { i ->
            val m = members[i] ?: return@items
            Column(Modifier.clip(ThumbShape).clickable { nav.profile(m.path, m.name) }.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                InitialAvatar(m.name, 80.dp, m.imageUrl)
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(m.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.weight(1f, fill = false))
                    UploaderBadges(m.uploader())
                }
            }
        }
        pagingStates(members, R.string.members_empty)
    }
}

@Composable
private fun MemberFilterSheet(filters: MemberFilters, onDone: (MemberFilters) -> Unit) {
    var draft by rememberSaveable(stateSaver = jsonSaver(MemberFilters.serializer())) { mutableStateOf(filters) }
    FiltersSheet(onReset = { draft = MemberFilters(name = draft.name, newest = draft.newest) }, onDone = { onDone(draft) }) {
        FilterChoice(stringResource(R.string.members_gender), MemberGender.entries, draft.gender, { stringResource(it.labelRes) }) { draft = draft.copy(gender = it) }
        FilterChoice(stringResource(R.string.members_orientation), MemberOrientation.entries, draft.orientation, { stringResource(it.labelRes) }) { draft = draft.copy(orientation = it) }
        FilterChoice(stringResource(R.string.members_relationship), MemberRelation.entries, draft.relation, { stringResource(it.labelRes) }) { draft = draft.copy(relation = it) }
        Ages(draft.ages) { draft = draft.copy(ages = it) }
        FilterTitle(stringResource(R.string.members_more))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Only(R.string.members_online, draft.online) { draft = draft.copy(online = it) }
            Only(R.string.members_verified, draft.verified) { draft = draft.copy(verified = it) }
            Only(R.string.members_picture, draft.withPicture) { draft = draft.copy(withPicture = it) }
            Only(R.string.members_videos, draft.withVideos) { draft = draft.copy(withVideos = it) }
            Only(R.string.members_photos, draft.withPhotos) { draft = draft.copy(withPhotos = it) }
            Only(R.string.members_playlists, draft.withPlaylists) { draft = draft.copy(withPlaylists = it) }
        }
    }
}

@Composable
private fun Only(@StringRes label: Int, on: Boolean, onChange: (Boolean) -> Unit) =
    FilterChip(selected = on, onClick = { onChange(!on) }, label = { Text(stringResource(label)) })

@Composable
private fun Ages(ages: AgeRange?, onChange: (AgeRange?) -> Unit) {
    val from = ages?.from ?: YOUNGEST
    val to = (ages?.to ?: ANY_AGE).coerceAtMost(OLDEST)
    Row {
        FilterTitle(stringResource(R.string.members_age), Modifier.weight(1f))
        Text(
            when {
                ages == null -> stringResource(R.string.members_any)
                to >= OLDEST -> stringResource(R.string.members_ages_open, formatCount(from.toLong()))
                else -> stringResource(R.string.members_ages, formatCount(from.toLong()), formatCount(to.toLong()))
            },
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp),
        )
    }
    RangeSlider(
        value = from.toFloat()..to.toFloat(), valueRange = YOUNGEST.toFloat()..OLDEST.toFloat(), modifier = Modifier.padding(horizontal = 8.dp),
        onValueChange = { r ->
            val a = r.start.roundToInt()
            val b = r.endInclusive.roundToInt()
            onChange(if (a <= YOUNGEST && b >= OLDEST) null else AgeRange(a, if (b >= OLDEST) ANY_AGE else b))
        },
    )
}
