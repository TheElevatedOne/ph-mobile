package red.elevated.phmobile.ui.screens

import red.elevated.phmobile.extractor.model.HomemadeRule
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.paging.compose.collectAsLazyPagingItems
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.ui.components.TextAndActions
import red.elevated.phmobile.ui.components.VideoGrid
import red.elevated.phmobile.extractor.model.Period
import red.elevated.phmobile.extractor.model.Production
import red.elevated.phmobile.extractor.model.SearchFilters
import red.elevated.phmobile.extractor.model.SearchSort
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.ui.components.mirroredInRtl
import red.elevated.phmobile.ui.labelRes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    settings: Settings,
    initialQuery: String?,
    onOpen: (VideoSummary) -> Unit,
    onPerformer: (path: String, name: String) -> Unit,
    onBack: () -> Unit,
) {
    val vm: SearchViewModel = viewModel()
    val query by vm.query.collectAsState()
    val submitted by vm.submitted.collectAsState()
    val suggestions by vm.suggestions.collectAsState()
    val history by vm.history.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    val filters by vm.filters.collectAsState()
    var showFilters by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    // Opened to type something: the cursor is in the field and the keyboard is up, as in YouTube.
    val field = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { if (initialQuery.isNullOrBlank() && vm.submitted.value == null) field.requestFocus() }

    androidx.compose.runtime.LaunchedEffect(initialQuery) { if (!initialQuery.isNullOrBlank() && submitted?.first != initialQuery) vm.submit(initialQuery) }

    Column(Modifier.fillMaxSize()) {
        // No statusBarsPadding: the app scaffold already insets the content (it doubled into an empty bar).
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (submitted != null) vm.clearResults() else onBack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.common_back)) }
            androidx.compose.material3.TextField(
                value = query,
                shape = androidx.compose.foundation.shape.CircleShape,
                colors = androidx.compose.material3.TextFieldDefaults.colors(
                    focusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                ),
                onValueChange = { vm.query.value = it },
                placeholder = { Text(stringResource(R.string.search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = true,
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { vm.query.value = "" }) { Icon(Icons.Default.Close, stringResource(R.string.common_clear)) } },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.submit(); focus.clearFocus() }),
                modifier = Modifier.weight(1f).focusRequester(field),
            )
            // Accent-coloured while any filter differs from the defaults.
            val filtered = filters != red.elevated.phmobile.extractor.model.SearchFilters()
            IconButton(onClick = { showFilters = true }) {
                Icon(Icons.Default.Tune, stringResource(if (filtered) R.string.search_filters_active else R.string.search_filters),
                    tint = if (filtered) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current)
            }
        }

        if (submitted != null) {
            val matched by vm.suggestions.collectAsState()
            val related by vm.related.collectAsState()
            VideoGrid(vm.results.collectAsLazyPagingItems(), settings, onOpen, header = { androidx.compose.foundation.layout.Column {
                // Matching pornstars/models first, like YouTube's channel card at the top of results.
                matched?.models?.takeIf { it.isNotEmpty() }?.let { models ->
                    androidx.compose.foundation.lazy.LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(16.dp),
                    ) {
                        items(models.take(10), key = { it.path }) { m ->
                            androidx.compose.foundation.layout.Column(
                                Modifier.width(72.dp).clickable { onPerformer(m.path, m.name) },
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                red.elevated.phmobile.ui.components.InitialAvatar(m.name, 56.dp, c.avatars.get(m.path))
                                Text(m.name, style = MaterialTheme.typography.labelMedium, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                }
                // Quick sort chips above the results (the full filter set stays in the ⚙ sheet).
                androidx.compose.foundation.layout.Row(
                    Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        red.elevated.phmobile.extractor.model.SearchSort.RELEVANCE to stringResource(R.string.sort_all),
                        red.elevated.phmobile.extractor.model.SearchSort.MOST_RECENT to stringResource(R.string.sort_newest),
                        red.elevated.phmobile.extractor.model.SearchSort.MOST_VIEWED to stringResource(R.string.sort_most_viewed),
                        red.elevated.phmobile.extractor.model.SearchSort.TOP_RATED to stringResource(R.string.sort_top_rated),
                        red.elevated.phmobile.extractor.model.SearchSort.LONGEST to stringResource(R.string.sort_longest),
                    ).forEach { (sort, label) ->
                        androidx.compose.material3.FilterChip(
                            selected = filters.sort == sort,
                            onClick = { vm.applyFilters(filters.copy(sort = sort)) },
                            label = { Text(label) },
                            border = null,
                            colors = red.elevated.phmobile.ui.theme.tabChipColors(),
                        )
                    }
                }
                RelatedSearchChips(related) { vm.submit(it); focus.clearFocus() }
            } })
        } else {
            LazyColumn(Modifier.fillMaxSize()) {
                val s = suggestions
                if (query.isNotBlank() && s != null) {
                    items(s.queries) { q ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.weight(1f)) { SuggestionRow(Icons.Default.Search, q) { vm.submit(q); focus.clearFocus() } }
                            IconButton(onClick = { vm.query.value = "$q " }) { Icon(Icons.Default.NorthWest, stringResource(R.string.search_use), Modifier.mirroredInRtl()) }
                        }
                    }
                    items(s.models) { m -> SuggestionRow(Icons.Default.Person, m.name) { onPerformer(m.path, m.name) } }
                } else {
                    if (history.isNotEmpty()) {
                        item {
                            TextAndActions(Modifier.padding(horizontal = 16.dp), actions = {
                                TextButton(onClick = { vm.clearHistory() }) { Text(stringResource(R.string.common_clear)) }
                            }) { Text(stringResource(R.string.search_recent), style = MaterialTheme.typography.titleSmall) }
                        }
                    }
                    items(history) { q ->
                        Row(Modifier.fillMaxWidth().clickable { vm.submit(q) }.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.History, null)
                            Text(q, modifier = Modifier.padding(start = 16.dp).weight(1f))
                            IconButton(onClick = {
                                vm.removeHistory(q)
                                // Undo puts the query back (at the top of the list).
                                c.playback.undoable(resources.getString(R.string.search_removed, q)) { c.settings.addSearch(red.elevated.phmobile.data.AccountKey.of(c.accounts.active.value), q) }
                            }) { Icon(Icons.Default.Close, stringResource(R.string.common_remove)) }
                            IconButton(onClick = { vm.query.value = "$q " }) { Icon(Icons.Default.NorthWest, stringResource(R.string.search_use), Modifier.mirroredInRtl()) }
                        }
                    }
                    item { TrendingSearches(onSearch = { vm.submit(it); focus.clearFocus() }, onPerformer) }
                }
            }
        }
    }

    if (showFilters) {
        // Opens in full: every filter is visible, and one "back" closes it.
        ModalBottomSheet(onDismissRequest = { showFilters = false }, sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            FiltersSheet(filters, settings.homemade) { vm.applyFilters(it) }
        }
    }
}

@Composable
private fun SuggestionRow(icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null)
        Text(text, modifier = Modifier.padding(start = 16.dp))
    }
}

/** One line of searches the site suggests beside this one. */
@Composable
private fun RelatedSearchChips(searches: List<String>, onSearch: (String) -> Unit) {
    if (searches.isEmpty()) return
    Text(stringResource(R.string.search_related), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 16.dp, top = 4.dp))
    androidx.compose.foundation.lazy.LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(searches, key = { it }) { q -> androidx.compose.material3.SuggestionChip(onClick = { onSearch(q) }, label = { Text(q) }) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FiltersSheet(f: SearchFilters, rule: HomemadeRule, onChange: (SearchFilters) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.search_filters_title), style = MaterialTheme.typography.titleLarge, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        Text(stringResource(R.string.search_sort), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(SearchSort.RELEVANCE to R.string.sort_relevance, SearchSort.MOST_RECENT to R.string.sort_newest, SearchSort.MOST_VIEWED to R.string.sort_most_viewed,
                SearchSort.TOP_RATED to R.string.sort_top_rated, SearchSort.LONGEST to R.string.sort_longest).forEach { (s, l) ->
                FilterChip(selected = f.sort == s, onClick = { onChange(f.copy(sort = s)) }, label = { Text(stringResource(l)) })
            }
        }
        if (f.sort.supportsPeriod) PeriodChoice(f.period) { onChange(f.copy(period = it)) }
        ProductionChoice(f.production, rule) { onChange(f.copy(production = it)) }
        DurationChoice(f.minDuration, f.maxDuration) { min, max -> onChange(f.copy(minDuration = min, maxDuration = max)) }
        Text(stringResource(R.string.search_quality), style = MaterialTheme.typography.titleSmall)
        FilterChip(selected = f.hd, onClick = { onChange(f.copy(hd = !f.hd)) }, label = { Text(stringResource(R.string.search_quality_hd)) })
    }
}

// ---- Choices the lists of FilteredVideosScreen have as well ----

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PeriodChoice(period: Period, onPick: (Period) -> Unit) {
    Text(stringResource(R.string.search_date), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Period.entries.forEach { p -> FilterChip(selected = period == p, onClick = { onPick(p) }, label = { Text(stringResource(p.labelRes)) }) }
    }
}

/** [rule]: what the app itself leaves out of "Homemade", said below the chips. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProductionChoice(production: Production, rule: HomemadeRule, onPick: (Production) -> Unit) {
    Text(stringResource(R.string.search_production), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Production.ALL to R.string.search_production_all, Production.PROFESSIONAL to R.string.search_production_professional,
            Production.HOMEMADE to R.string.search_production_homemade).forEach { (p, l) ->
            FilterChip(selected = production == p, onClick = { onPick(p) }, label = { Text(stringResource(l)) })
        }
    }
    if (production == Production.HOMEMADE && rule != HomemadeRule.AS_LISTED) {
        Text(stringResource(if (rule == HomemadeRule.VERIFIED_ONLY) R.string.search_production_homemade_verified else R.string.search_production_homemade_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** From [min] to [max] minutes; null: no limit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DurationChoice(min: Int?, max: Int?, onPick: (min: Int?, max: Int?) -> Unit) {
    Text(stringResource(R.string.search_duration), style = MaterialTheme.typography.titleSmall)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(Triple(null, null, stringResource(R.string.search_duration_any)), Triple(null, 10, "< 10"), Triple(10, 20, "10–20"), Triple(20, 30, "20–30"), Triple(30, null, "30+")).forEach { (from, to, l) ->
            FilterChip(selected = min == from && max == to, onClick = { onPick(from, to) }, label = { Text(l) })
        }
    }
}
