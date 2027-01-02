package red.elevated.phmobile.ui.screens

import android.app.Application
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.compose.collectAsLazyPagingItems
import red.elevated.phmobile.R
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.hideRules
import red.elevated.phmobile.data.videoPager
import red.elevated.phmobile.ui.components.VideoGrid
import red.elevated.phmobile.extractor.model.BrowseFilters
import red.elevated.phmobile.extractor.model.BrowseSort
import red.elevated.phmobile.extractor.model.FilterCategory
import red.elevated.phmobile.extractor.model.Period
import red.elevated.phmobile.extractor.model.Production
import red.elevated.phmobile.extractor.model.VideoSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class FilteredVideosViewModel(app: Application) : SiteViewModel(app) {
    private val _filters = MutableStateFlow(BrowseFilters())
    val filters: StateFlow<BrowseFilters> = _filters.asStateFlow()
    private val _categories = MutableStateFlow<List<FilterCategory>?>(null)
    val categories: StateFlow<List<FilterCategory>?> = _categories.asStateFlow()
    private var initialised = false

    @OptIn(ExperimentalCoroutinesApi::class)
    val videos: Flow<PagingData<VideoSummary>> = _filters.flatMapLatest { f -> videoPager(c.previewAddresses, c::report, context.hideRules.patient { c.api.browse(f, it) }) }.cachedIn(viewModelScope).withoutHidden()

    fun init(includeIds: List<Int>) {
        if (initialised) return
        initialised = true
        viewModelScope.launch {
            val cats = runCatching { withContext(Dispatchers.IO) { c.api.filterCategories() } }.onFailure(c::report).getOrNull().orEmpty()
            _categories.value = cats
            val inc = includeIds.mapNotNull { id -> cats.firstOrNull { it.id == id } }.take(red.elevated.phmobile.extractor.MAX_INCLUDE)
            if (inc.isNotEmpty()) _filters.value = _filters.value.copy(include = inc)
        }
    }

    fun set(f: BrowseFilters) { _filters.value = f }
}

/**
 * Category filtering like the site's sidebar: include up to MAX_INCLUDE categories (all must apply; the site's own sidebar stops at 2) and exclude up to 10,
 * and the sidebar's period, production and length, with the choices of the search.
 * URLs are built exactly like the site's own filter script (see `browsePath` in the extractor).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun FilteredVideosScreen(settings: Settings, includeIds: List<Int>, onOpen: (VideoSummary) -> Unit) {
    val vm: FilteredVideosViewModel = viewModel()
    vm.init(includeIds)
    val f by vm.filters.collectAsState()
    val cats by vm.categories.collectAsState()
    var picking by remember { mutableStateOf(includeIds.isEmpty()) }
    var filtering by rememberSaveable { mutableStateOf(false) }
    val chosen = (if (f.sort.supportsPeriod && f.period != Period.ALL) 1 else 0) + (if (f.production != Production.ALL) 1 else 0) +
        (if (f.minDuration != null || f.maxDuration != null) 1 else 0)
    val items = vm.videos.collectAsLazyPagingItems()

    VideoGrid(items, settings, onOpen, header = {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                AssistChip(onClick = { picking = true }, label = { Text(stringResource(R.string.nav_categories)) }, leadingIcon = { Icon(Icons.Default.Category, null) })
                FilterChip(
                    selected = chosen > 0, onClick = { filtering = true }, shape = CircleShape,
                    label = { Text(if (chosen > 0) stringResource(R.string.filters_count, chosen) else stringResource(R.string.search_filters)) },
                    leadingIcon = { Icon(Icons.Default.Tune, null) },
                )
                f.include.forEach { cat ->
                    FilterChip(selected = true, onClick = { vm.set(f.copy(include = f.include - cat)) }, label = { Text("+ ${cat.name}") }, shape = CircleShape)
                }
                f.exclude.forEach { cat ->
                    FilterChip(selected = false, onClick = { vm.set(f.copy(exclude = f.exclude - cat)) }, label = { Text("− ${cat.name}") }, shape = CircleShape)
                }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(BrowseSort.FEATURED to R.string.sort_featured, BrowseSort.MOST_VIEWED to R.string.sort_most_viewed, BrowseSort.TOP_RATED to R.string.sort_top_rated,
                    BrowseSort.NEWEST to R.string.sort_newest, BrowseSort.LONGEST to R.string.sort_longest).forEach { (s, l) ->
                    FilterChip(
                        selected = f.sort == s, onClick = { vm.set(f.copy(sort = s)) }, label = { Text(stringResource(l)) }, border = null,
                        colors = red.elevated.phmobile.ui.theme.tabChipColors(),
                    )
                }
            }
        }
    })

    if (filtering) ModalBottomSheet(onDismissRequest = { filtering = false },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.search_filters), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (f.sort.supportsPeriod) PeriodChoice(f.period) { vm.set(f.copy(period = it)) }
            ProductionChoice(f.production, settings.homemade) { vm.set(f.copy(production = it)) }
            DurationChoice(f.minDuration, f.maxDuration) { min, max -> vm.set(f.copy(minDuration = min, maxDuration = max)) }
        }
    }
    if (picking) ModalBottomSheet(onDismissRequest = { picking = false },
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        var query by remember { mutableStateOf("") }
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.main_filter_by_category), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(stringResource(R.string.filter_about, red.elevated.phmobile.extractor.MAX_INCLUDE),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedTextField(query, { query = it }, singleLine = true, label = { Text(stringResource(R.string.filter_find)) }, modifier = Modifier.fillMaxWidth())
            val list = cats
            if (list == null) red.elevated.phmobile.ui.components.LoadingBox()
            else FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                list.filter { query.isBlank() || it.name.contains(query, ignoreCase = true) }.forEach { cat ->
                    val included = cat in f.include
                    val excluded = cat in f.exclude
                    FilterChip(
                        selected = included || excluded,
                        onClick = {
                            vm.set(when {
                                included -> f.copy(include = f.include - cat, exclude = if (f.exclude.size < 10) f.exclude + cat else f.exclude)
                                excluded -> f.copy(exclude = f.exclude - cat)
                                f.include.size < red.elevated.phmobile.extractor.MAX_INCLUDE -> f.copy(include = f.include + cat)
                                f.exclude.size < 10 -> f.copy(exclude = f.exclude + cat)
                                else -> f
                            })
                        },
                        label = { Text((if (included) "+ " else if (excluded) "− " else "") + cat.name) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = if (excluded) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primary,
                            selectedLabelColor = if (excluded) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimary,
                        ),
                    )
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { vm.set(f.copy(include = emptyList(), exclude = emptyList())) }) { Text(stringResource(R.string.common_clear)) }
                TextButton(onClick = { picking = false }) { Text(stringResource(R.string.filter_show)) }
            }
        }
    }
}
