package red.elevated.phmobile.ui.screens.clips

import android.app.Application
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.data.videoPager
import red.elevated.phmobile.extractor.model.ClipSort
import red.elevated.phmobile.extractor.model.MyClip
import red.elevated.phmobile.extractor.model.Page
import red.elevated.phmobile.extractor.model.Production
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.EmptyBox
import red.elevated.phmobile.ui.components.VideoGrid
import red.elevated.phmobile.ui.components.shareVideo
import red.elevated.phmobile.ui.screens.SiteViewModel
import red.elevated.phmobile.ui.theme.tabChipColors
import java.util.concurrent.ConcurrentHashMap

class ClipsViewModel(app: Application) : SiteViewModel(app) {
    private val lists = HashMap<Any, Flow<PagingData<VideoSummary>>>()
    fun all(sort: ClipSort, production: Production): Flow<PagingData<VideoSummary>> =
        lists.getOrPut(sort to production) { savedVideos("clips_${sort}_$production") { c.api.clips(sort, production, it) } }

    /** What the site wants to know to delete a clip, by view key. */
    private val mine = ConcurrentHashMap<String, MyClip>()

    /** The account's own clips; loaded again when the clip maker has published another one. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val own: Flow<PagingData<VideoSummary>> = c.playback.clipsPublished.flatMapLatest { videoPager(c.previewAddresses, c::report, ::myClips) }.cachedIn(viewModelScope)

    private suspend fun myClips(page: Int): Page<VideoSummary> {
        val found = c.api.myClips(page)
        found.items.forEach { mine[it.video.viewKey] = it }
        return Page(found.items.map { it.video }, found.page, found.nextPage)
    }

    private val _deleted = MutableStateFlow(emptySet<String>())
    val deleted: StateFlow<Set<String>> = _deleted.asStateFlow()

    fun canDelete(clip: VideoSummary) = mine[clip.viewKey]?.id != null

    fun delete(clip: VideoSummary) {
        if (!c.mayChange()) return
        val own = mine[clip.viewKey] ?: return
        _deleted.update { it + clip.viewKey }
        c.userAction {
            runCatching { withContext(Dispatchers.IO) { c.api.deleteClip(own) } }
                .onSuccess { c.playback.message(context.getString(R.string.clip_deleted)) }
                .onFailure { e -> _deleted.update { it - clip.viewKey }; c.report(e); c.playback.message(context.errorText(e)) }
        }
    }
}

private val ClipSort.label: Int
    get() = when (this) {
        ClipSort.NEWEST -> R.string.sort_newest
        ClipSort.MOST_VIEWED -> R.string.sort_most_viewed
        ClipSort.TOP_RATED -> R.string.sort_top_rated
    }

private val Production.label: Int
    get() = when (this) {
        Production.ALL -> R.string.search_production_all
        Production.PROFESSIONAL -> R.string.search_production_professional
        Production.HOMEMADE -> R.string.search_production_homemade
    }

/** [mine]: it opens with the account's own clips. */
@Composable
internal fun ClipsScreen(settings: Settings, mine: Boolean) {
    val c = LocalContext.current.container
    val nav = LocalAppNav.current
    val user = c.accounts.active.collectAsState().value ?: c.user
    val vm: ClipsViewModel = viewModel(key = "clips:$user")
    var own by rememberSaveable(mine) { mutableStateOf(mine) }
    var sort by rememberSaveable { mutableStateOf(ClipSort.NEWEST) }
    var production by rememberSaveable { mutableStateOf(Production.ALL) }
    val chips: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Choice(!own, R.string.clips_all) { own = false }
                Choice(own, R.string.clips_mine) { own = true }
                if (!own) {
                    VerticalDivider(Modifier.padding(horizontal = 4.dp, vertical = 12.dp))
                    MenuChoice(ClipSort.entries, sort, stringResource(sort.label), { it.label }) { sort = it }
                    MenuChoice(Production.entries, production, stringResource(if (production == Production.ALL) R.string.search_production else production.label), { it.label }) { production = it }
                }
            }
            if (own) Text(stringResource(R.string.clips_mine_about), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
    }
    when {
        !own -> VideoGrid(vm.all(sort, production).collectAsLazyPagingItems(), settings, nav.video, header = chips)
        user == null -> Column { chips(); EmptyBox(stringResource(R.string.clips_signed_out)) }
        else -> {
            val deleted by vm.deleted.collectAsState()
            VideoGrid(vm.own.collectAsLazyPagingItems(), settings, nav.video, compact = true, header = chips, hidden = deleted, rowTrailing = { OwnClipMenu(it, vm) })
        }
    }
}

@Composable
private fun OwnClipMenu(clip: VideoSummary, vm: ClipsViewModel) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.common_more)) }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.common_share)) }, onClick = { menu = false; shareVideo(context, clip.viewKey, clip.title) })
            DropdownMenuItem(text = { Text(stringResource(R.string.common_delete)) }, enabled = vm.canDelete(clip), onClick = { menu = false; if (context.container.mayChange()) asking = true })
        }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.clip_delete_title)) },
        text = { Text(stringResource(R.string.clip_delete_text, clip.title)) },
        confirmButton = { TextButton(onClick = { asking = false; vm.delete(clip) }) { Text(stringResource(R.string.common_delete)) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun Choice(selected: Boolean, label: Int, onClick: () -> Unit) =
    FilterChip(selected = selected, onClick = onClick, label = { Text(stringResource(label)) }, shape = CircleShape, border = null, colors = tabChipColors())

/** A chip that shows [shown] and opens a menu with [options]. It looks chosen while it isn't on the first one. */
@Composable
private fun <T> MenuChoice(options: List<T>, value: T, shown: String, label: (T) -> Int, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = value != options.first(), onClick = { open = true }, label = { Text(shown) }, shape = CircleShape, border = null, colors = tabChipColors(),
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(text = { Text(stringResource(label(o))) }, trailingIcon = if (o == value) ({ Icon(Icons.Default.Check, null) }) else null, onClick = { open = false; onPick(o) })
            }
        }
    }
}
