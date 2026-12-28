package red.elevated.phmobile.ui.screens

import android.app.Application
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Forum
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.extractor.model.Countries
import red.elevated.phmobile.extractor.model.NotInterestedVideo
import red.elevated.phmobile.extractor.model.PerformerBreasts
import red.elevated.phmobile.extractor.model.PerformerCup
import red.elevated.phmobile.extractor.model.PerformerEthnicity
import red.elevated.phmobile.extractor.model.PerformerFilters
import red.elevated.phmobile.extractor.model.PerformerGender
import red.elevated.phmobile.extractor.model.PerformerHair
import red.elevated.phmobile.extractor.model.PerformerPeriod
import red.elevated.phmobile.extractor.model.PerformerSort
import red.elevated.phmobile.extractor.model.PerformerType
import red.elevated.phmobile.extractor.model.SpecialList
import red.elevated.phmobile.extractor.model.SpokenLanguage
import red.elevated.phmobile.extractor.model.Trending
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.ErrorBox
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.VideoRow
import red.elevated.phmobile.ui.labelRes
import red.elevated.phmobile.ui.theme.tabChipColors
import java.util.Locale

// ---- Hottest videos of a country ----

/** The name of one of the site's countries in the app's language. */
@Composable
fun countryName(code: String): String =
    if (code == Countries.WORLD) stringResource(R.string.country_world)
    else Locale.Builder().setRegion(code.uppercase()).build().getDisplayCountry(AppLanguages.locale).ifEmpty { code.uppercase() }

/** Shows whose hottest videos the list has, and picks another country. [chosen] is empty for "where I am". */
@Composable
fun CountryChip(shown: String?, chosen: String, onPick: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    FilterChip(selected = chosen.isNotEmpty(), onClick = { open = true }, shape = CircleShape, border = null, colors = tabChipColors(),
        label = { Text(shown?.let { countryName(it) } ?: stringResource(R.string.country_here)) },
        trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) })
    if (open) CountrySheet(chosen, onDismiss = { open = false }) { open = false; onPick(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CountrySheet(chosen: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var filter by rememberSaveable { mutableStateOf("") }
    val named = Countries.CODES.map { it to countryName(it) }
    val collator = remember { java.text.Collator.getInstance(AppLanguages.locale) }
    val shown = named.filter { it.second.contains(filter.trim(), ignoreCase = true) }.sortedWith { a, b -> collator.compare(a.second, b.second) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Text(stringResource(R.string.country_title), style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp))
        OutlinedTextField(filter, { filter = it }, singleLine = true, leadingIcon = { Icon(Icons.Default.Search, null) },
            label = { Text(stringResource(R.string.country_find)) }, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp))
        LazyColumn(Modifier.weight(1f, fill = false), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (filter.isBlank()) {
                item { CountryRow(stringResource(R.string.country_here), chosen.isEmpty()) { onPick("") } }
                item { CountryRow(countryName(Countries.WORLD), chosen == Countries.WORLD) { onPick(Countries.WORLD) } }
                item { HorizontalDivider(Modifier.padding(horizontal = 24.dp)) }
            }
            items(shown, key = { it.first }) { (code, name) -> CountryRow(name, chosen == code) { onPick(code) } }
        }
    }
}

@Composable
private fun CountryRow(name: String, selected: Boolean, onClick: () -> Unit) = ListItem(
    headlineContent = { Text(name, fontWeight = if (selected) FontWeight.Bold else null) },
    trailingContent = { if (selected) Icon(Icons.Default.Check, stringResource(R.string.common_selected)) },
    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
    modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 8.dp),
)

// ---- Recommendations ----

/** Personal or the same for everybody, and in which order. [personal] is null until the site said it. */
@Composable
fun RecommendationChips(personal: Boolean?, newest: Boolean, onPersonal: (Boolean) -> Unit, onNewest: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        MenuChip(if (personal != false) R.string.recommend_personal else R.string.recommend_general, selected = personal == false) { close ->
            ChoiceItem(R.string.recommend_personal, R.string.recommend_personal_about, personal != false) { close(); if (personal == false) onPersonal(true) }
            ChoiceItem(R.string.recommend_general, R.string.recommend_general_about, personal == false) { close(); if (personal != false) onPersonal(false) }
        }
        if (personal != false) MenuChip(if (newest) R.string.sort_most_recent else R.string.sort_most_relevant, selected = newest) { close ->
            ChoiceItem(R.string.sort_most_relevant, null, !newest) { close(); onNewest(false) }
            ChoiceItem(R.string.sort_most_recent, null, newest) { close(); onNewest(true) }
        }
    }
}

@Composable
private fun MenuChip(@StringRes label: Int, selected: Boolean, items: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(selected = selected, onClick = { open = true }, shape = CircleShape, border = null, colors = tabChipColors(),
            label = { Text(stringResource(label)) }, trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) })
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) { items { open = false } }
    }
}

@Composable
private fun ChoiceItem(@StringRes label: Int, @StringRes about: Int?, selected: Boolean, onClick: () -> Unit) = DropdownMenuItem(
    text = {
        Column(Modifier.padding(vertical = if (about != null) 8.dp else 0.dp)) {
            Text(stringResource(label), fontWeight = if (selected) FontWeight.Bold else null)
            about?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    },
    trailingIcon = { if (selected) Icon(Icons.Default.Check, stringResource(R.string.common_selected)) },
    onClick = onClick,
)

// ---- Explore: lists that are neither a category nor a search ----

@get:StringRes
private val SpecialList.label: Int
    get() = when (this) {
        SpecialList.POPULAR_WITH_WOMEN -> R.string.list_women
        SpecialList.HD -> R.string.list_hd
        SpecialList.VR -> R.string.list_vr
        SpecialList.INTERACTIVE -> R.string.list_interactive
        SpecialList.DESCRIBED -> R.string.list_described
        SpecialList.SFW -> R.string.list_sfw
    }

private val SpecialList.icon: ImageVector
    get() = when (this) {
        SpecialList.POPULAR_WITH_WOMEN -> Icons.Default.Favorite
        SpecialList.HD -> Icons.Default.HighQuality
        SpecialList.VR -> Icons.Default.ViewInAr
        SpecialList.INTERACTIVE -> Icons.Default.TouchApp
        SpecialList.DESCRIBED -> Icons.Default.Subtitles
        SpecialList.SFW -> Icons.Default.Checkroom
    }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoreListsPane(onList: (path: String, title: String) -> Unit) {
    val context = LocalContext.current
    val c = context.container
    val nav = LocalAppNav.current
    var looking by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        ListRow(Icons.Default.Forum, stringResource(R.string.nav_community), stringResource(R.string.list_community_about)) { nav.page("community") }
        ListRow(Icons.Default.ContentCut, stringResource(R.string.nav_clips), stringResource(R.string.list_clips_about)) { nav.page("clips") }
        ListRow(Icons.Default.Shuffle, stringResource(R.string.list_random), if (looking) stringResource(R.string.list_random_looking) else stringResource(R.string.list_random_about)) {
            if (looking) return@ListRow
            looking = true
            c.userAction {
                runCatching { withContext(Dispatchers.IO) { c.api.randomVideo() } }
                    .onSuccess { nav.videoKey(it, "") }
                    .onFailure { c.report(it); c.playback.message(context.errorText(it)) }
                looking = false
            }
        }
        SpecialList.entries.forEach { l -> val title = stringResource(l.label); ListRow(l.icon, title, null) { onList(l.path, title) } }
        Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.RecordVoiceOver, null, Modifier.padding(end = 16.dp))
            Text(stringResource(R.string.list_spoken), style = MaterialTheme.typography.titleMedium)
        }
        FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val collator = remember { java.text.Collator.getInstance(AppLanguages.locale) }
            SpokenLanguage.entries.map { it to languageName(it) }.sortedWith { a, b -> collator.compare(a.second, b.second) }.forEach { (l, name) ->
                val title = stringResource(R.string.list_spoken_in, name)
                FilterChip(selected = false, onClick = { onList(l.path, title) }, label = { Text(name) }, border = null, shape = CircleShape, colors = tabChipColors())
            }
        }
    }
}

internal fun languageName(l: SpokenLanguage): String =
    Locale.forLanguageTag(l.code).getDisplayLanguage(AppLanguages.locale).replaceFirstChar { it.titlecase(AppLanguages.locale) }

@Composable
private fun ListRow(icon: ImageVector, title: String, about: String?, onClick: () -> Unit) = ListItem(
    headlineContent = { Text(title) }, supportingContent = about?.let { { Text(it) } }, leadingContent = { Icon(icon, null) },
    colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent), modifier = Modifier.clickable(onClick = onClick),
)

// ---- Pornstar filters ----

/** The chip that opens the filters, with how many are set. */
@Composable
fun PerformerFilterChip(filters: PerformerFilters, onChange: (PerformerFilters) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    FilterChip(selected = filters.active > 0, onClick = { open = true }, shape = CircleShape, border = null, colors = tabChipColors(),
        label = { Text(if (filters.active > 0) stringResource(R.string.filters_count, filters.active) else stringResource(R.string.search_filters)) },
        leadingIcon = { Icon(Icons.Default.Tune, null) })
    if (open) PerformerFilterSheet(filters, onDismiss = { open = false }) { open = false; if (it != filters) onChange(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PerformerFilterSheet(start: PerformerFilters, onDismiss: () -> Unit, onApply: (PerformerFilters) -> Unit) {
    var f by remember { mutableStateOf(start) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp)) {
            Text(stringResource(R.string.search_filters), style = MaterialTheme.typography.titleLarge)
            Choices(R.string.performer_type, PerformerType.entries, f.type, { it.labelRes }) { f = f.copy(type = it ?: PerformerType.ALL) }
            Choices(R.string.performer_gender, PerformerGender.entries, f.gender, { it.labelRes }) { f = f.copy(gender = it ?: PerformerGender.ANY) }
            if (f.sort.periods.isNotEmpty()) Choices(R.string.performer_period, f.sort.periods, f.shownPeriod, { it.label }) { f = f.copy(period = it ?: PerformerPeriod.MONTH) }
            Choices(R.string.performer_ethnicity, PerformerEthnicity.entries, f.ethnicity, { it.label }) { f = f.copy(ethnicity = it) }
            Choices(R.string.performer_hair, PerformerHair.entries, f.hair, { it.label }) { f = f.copy(hair = it) }
            Choices(R.string.performer_breasts, PerformerBreasts.entries, f.breasts, { if (it == PerformerBreasts.NATURAL) R.string.performer_natural else R.string.performer_fake }) { f = f.copy(breasts = it) }
            Heading(R.string.performer_cup)
            ChipRow { PerformerCup.entries.forEach { c -> Pick(c.label, f.cup == c) { f = f.copy(cup = c.takeIf { f.cup != c }) } } }
            YesNo(R.string.performer_tattoos, f.tattoos) { f = f.copy(tattoos = it) }
            YesNo(R.string.performer_piercings, f.piercings) { f = f.copy(piercings = it) }
        }
        FlowRow(Modifier.fillMaxWidth().navigationBarsPadding().padding(24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
            TextButton(onClick = { f = PerformerFilters(sort = f.sort) }) { Text(stringResource(R.string.filters_reset)) }
            Button(onClick = { onApply(f) }) { Text(stringResource(R.string.filters_apply)) }
        }
    }
}

@Composable
private fun Heading(@StringRes text: Int) = Text(stringResource(text), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 16.dp, bottom = 4.dp))

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChipRow(content: @Composable () -> Unit) = FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }

@Composable
private fun Pick(label: String, selected: Boolean, onClick: () -> Unit) = FilterChip(selected = selected, onClick = onClick, label = { Text(label) })

/** Tapping the chosen one again takes it back ([onPick] gets null). */
@Composable
private fun <T> Choices(@StringRes title: Int, options: List<T>, value: T?, label: (T) -> Int, onPick: (T?) -> Unit) {
    Heading(title)
    ChipRow { options.forEach { o -> Pick(stringResource(label(o)), o == value) { onPick(o.takeIf { it != value }) } } }
}

@Composable
private fun YesNo(@StringRes title: Int, value: Boolean?, onPick: (Boolean?) -> Unit) =
    Choices(title, listOf(true, false), value, { if (it) R.string.common_yes else R.string.common_no }, onPick)

@get:StringRes
private val PerformerPeriod.label: Int
    get() = when (this) {
        PerformerPeriod.DAY -> R.string.period_today
        PerformerPeriod.WEEK -> R.string.period_week
        PerformerPeriod.MONTH -> R.string.period_month
        PerformerPeriod.YEAR -> R.string.period_year
        PerformerPeriod.ALL_TIME -> R.string.period_all
    }

@get:StringRes
private val PerformerEthnicity.label: Int
    get() = when (this) {
        PerformerEthnicity.ASIAN -> R.string.ethnicity_asian
        PerformerEthnicity.BLACK -> R.string.ethnicity_black
        PerformerEthnicity.INDIAN -> R.string.ethnicity_indian
        PerformerEthnicity.LATIN -> R.string.ethnicity_latin
        PerformerEthnicity.MIDDLE_EASTERN -> R.string.ethnicity_middle_eastern
        PerformerEthnicity.WHITE -> R.string.ethnicity_white
        PerformerEthnicity.MIXED -> R.string.ethnicity_mixed
        PerformerEthnicity.OTHER -> R.string.common_other
    }

@get:StringRes
private val PerformerHair.label: Int
    get() = when (this) {
        PerformerHair.BLONDE -> R.string.hair_blonde
        PerformerHair.BRUNETTE -> R.string.hair_brunette
        PerformerHair.BLACK -> R.string.hair_black
        PerformerHair.RED -> R.string.hair_red
        PerformerHair.AUBURN -> R.string.hair_auburn
        PerformerHair.GREY -> R.string.hair_grey
        PerformerHair.BALD -> R.string.hair_bald
        PerformerHair.VARIOUS -> R.string.hair_various
        PerformerHair.OTHER -> R.string.common_other
    }

// ---- Search: what others look for ----

class TrendingViewModel(app: Application) : SiteViewModel(app) {
    private val _trending = MutableStateFlow<Trending?>(null)
    /** Null while loading, and when the site didn't answer: the search works without it. */
    val trending: StateFlow<Trending?> = _trending.asStateFlow()
    init {
        viewModelScope.launch {
            runCatching { withContext(Dispatchers.IO) { c.api.trending() } }
                .onSuccess { t -> c.avatars.putAll(t.performers.map { it.path to it.imageUrl }); _trending.value = t }
                .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it else red.elevated.phmobile.data.AppLog.w("search", "trending", it) }
        }
    }
}

/** Shown under the own searches while nothing is typed. */
@Composable
fun TrendingSearches(onSearch: (String) -> Unit, onPerformer: (path: String, name: String) -> Unit) {
    val trending by viewModel<TrendingViewModel>().trending.collectAsState()
    val t = trending ?: return
    Column(Modifier.padding(top = 8.dp)) {
        if (t.performers.isNotEmpty()) {
            Text(stringResource(R.string.trending_people), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                items(t.performers, key = { it.path }) { p ->
                    Column(Modifier.width(72.dp).clickable { onPerformer(p.path, p.name) }, horizontalAlignment = Alignment.CenterHorizontally) {
                        InitialAvatar(p.name, 56.dp, p.imageUrl)
                        Text(p.name, style = MaterialTheme.typography.labelMedium, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
        if (t.searches.isNotEmpty()) {
            Text(stringResource(R.string.trending_searches), style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp))
            Column(Modifier.padding(horizontal = 16.dp)) {
                ChipRow { t.searches.forEach { q -> FilterChip(selected = false, onClick = { onSearch(q) }, label = { Text(q) }, border = null, shape = CircleShape, colors = tabChipColors()) } }
            }
        }
    }
}

// ---- Not interested ----

class NotInterestedViewModel(app: Application) : SiteViewModel(app) {
    private val _videos = MutableStateFlow(LoadState<List<NotInterestedVideo>>(loading = true))
    val videos: StateFlow<LoadState<List<NotInterestedVideo>>> = _videos.asStateFlow()
    init { load() }

    fun load() {
        _videos.value = LoadState(loading = true)
        viewModelScope.launch {
            _videos.value = runCatching { withContext(Dispatchers.IO) { c.api.notInterestedVideos() } }.fold({ LoadState(it) }, { c.report(it); LoadState(error = it) })
        }
    }

    fun takeBack(v: NotInterestedVideo) {
        if (!c.mayChange()) return
        val before = _videos.value.data.orEmpty()
        _videos.value = LoadState(before - v)
        c.userAction {
            runCatching { withContext(Dispatchers.IO) { c.api.setNotInterested(v.id, false) } }
                .onSuccess { v.viewKey?.let { k -> c.notInterested.value -= k } }
                .onFailure { _videos.value = LoadState(before); c.report(it); c.playback.message(context.errorText(it)) }
        }
    }
}

/** What the account told the site not to recommend, with a way back. */
@Composable
fun NotInterestedScreen(onOpen: (VideoSummary) -> Unit) {
    val vm: NotInterestedViewModel = viewModel()
    val state by vm.videos.collectAsState()
    val list = state.data
    val error = state.error
    when {
        error != null -> ErrorBox(error, onRetry = vm::load)
        list == null -> LoadingBox()
        list.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), Alignment.Center) {
            Text(stringResource(R.string.not_interested_empty), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
            item { Text(stringResource(R.string.not_interested_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
            items(list, key = { it.id }) { v ->
                val video = VideoSummary(v.id, v.viewKey.orEmpty(), v.title, v.imageUrl, null, null, null, null)
                Column {
                    VideoRow(video, onOpen = { if (v.viewKey != null) onOpen(video) })
                    TextButton(onClick = { vm.takeBack(v) }, modifier = Modifier.align(Alignment.End).padding(end = 8.dp)) { Text(stringResource(R.string.not_interested_undo)) }
                }
            }
        }
    }
}
