package red.elevated.phmobile.ui.screens.community

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.UploaderRef
import red.elevated.phmobile.extractor.model.UploaderType
import red.elevated.phmobile.ui.components.formatCount
import red.elevated.phmobile.ui.theme.accentBorder
import red.elevated.phmobile.ui.theme.accentButtonColors
import red.elevated.phmobile.ui.theme.tabChipColors
import kotlin.math.roundToInt

internal val json = Json { ignoreUnknownKeys = true }

/** Keeps a choice over turning the screen and a restart of the app. */
internal fun <T : Any> jsonSaver(of: KSerializer<T>): Saver<T, String> =
    Saver({ json.encodeToString(of, it) }, { runCatching { json.decodeFromString(of, it) }.getOrNull() })

internal fun <T> decoded(of: KSerializer<T>, text: String?): T? = text?.let { runCatching { json.decodeFromString(of, it) }.getOrNull() }

internal fun ProfileCard.uploader() = UploaderRef(
    name, path,
    when (path.trimStart('/').substringBefore('/')) {
        "channels" -> UploaderType.CHANNEL
        "model" -> UploaderType.MODEL
        "pornstar" -> UploaderType.PORNSTAR
        else -> UploaderType.USER
    },
    verified,
)

@Composable
internal fun rememberSettings(): Settings {
    val c = LocalContext.current.container
    val settings by c.settings.settings.collectAsState(c.playback.settings)
    return settings
}

/**
 * Texts that were typed but not sent. Going back and coming again brings them back; they are forgotten when the app ends.
 */
private object Drafts {
    val texts = HashMap<String, String>()
}

@Stable
internal class Draft(private val key: String, private val state: MutableState<String>) {
    var text: String
        get() = state.value
        set(v) { state.value = v; keep() }

    fun keep() { if (state.value.isEmpty()) Drafts.texts.remove(key) else Drafts.texts[key] = state.value }
}

/** What is typed into a field of the page [name], for this account. */
@Composable
internal fun rememberDraft(name: String): Draft {
    val key = "${LocalContext.current.container.accounts.active.value}/$name"
    val state = rememberSaveable(key) { mutableStateOf(Drafts.texts[key].orEmpty()) }
    return remember(key, state) { Draft(key, state).also { it.keep() } }
}

/** Loads the next page when the end of the list comes near. [size] is how much there is now: every page asks once. */
@Composable
internal fun LoadMore(list: LazyListState, size: Int, enabled: Boolean, more: () -> Unit) {
    val current by rememberUpdatedState(more)
    LaunchedEffect(list, size, enabled) {
        if (!enabled) return@LaunchedEffect
        snapshotFlow { list.layoutInfo.run { (visibleItemsInfo.lastOrNull()?.index ?: -1) >= totalItemsCount - 4 } }.first { it }
        current()
    }
}

/**
 * Room for the keyboard on a page that ends above the bottom bar: only as much as the keyboard covers of the page itself.
 */
@Composable
internal fun Modifier.keyboardPadding(): Modifier {
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize.height
    val keyboard = WindowInsets.ime.getBottom(density)
    var below by remember { mutableIntStateOf(0) }
    return onGloballyPositioned { below = (window - it.boundsInWindow().bottom).roundToInt().coerceAtLeast(0) }
        .padding(bottom = with(density) { (keyboard - below).coerceAtLeast(0).toDp() })
}

/** A chip that opens a menu with [options]; it looks selected while another than [default] is chosen. */
@Composable
internal fun <T> MenuChip(options: List<T>, value: T, default: T, label: @Composable (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = value != default, onClick = { open = true }, label = { Text(label(value)) }, shape = CircleShape, border = null,
            trailingIcon = { Icon(Icons.Default.ArrowDropDown, null) }, colors = tabChipColors(),
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o ->
                DropdownMenuItem(
                    text = { Text(label(o), fontWeight = if (o == value) FontWeight.Bold else null) },
                    trailingIcon = if (o == value) ({ Icon(Icons.Default.Check, null) }) else null,
                    onClick = { open = false; onPick(o) },
                )
            }
        }
    }
}

/** Chips of which one is chosen, like tabs. */
@Composable
internal fun <T> TabChips(options: List<T>, value: T, modifier: Modifier = Modifier, label: @Composable (T) -> String, onPick: (T) -> Unit) {
    FlowRow(modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(selected = o == value, onClick = { onPick(o) }, label = { Text(label(o)) }, border = null, colors = tabChipColors()) }
    }
}

/** Opens the filters; [set] is how many of them are in use. */
@Composable
internal fun FiltersChip(set: Int, onClick: () -> Unit) = FilterChip(
    selected = set > 0, onClick = onClick, shape = CircleShape, border = null, colors = tabChipColors(),
    leadingIcon = { Icon(Icons.Default.Tune, null) },
    label = { Text(if (set > 0) stringResource(R.string.filters_count, formatCount(set.toLong())) else stringResource(R.string.filters_title)) },
)

/** Filters from the bottom of the screen. Nothing is asked of the site before the sheet is closed. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FiltersSheet(onReset: () -> Unit, onDone: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    // Opens in full: every filter can be reached, and one "back" closes it.
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(onDismissRequest = onDone, sheetState = sheet) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row {
                Text(stringResource(R.string.filters_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f).semantics { heading() })
                TextButton(onClick = onReset) { Text(stringResource(R.string.filters_reset)) }
            }
            content()
            Button(onClick = { scope.launch { sheet.hide() }.invokeOnCompletion { onDone() } }, colors = accentButtonColors(), border = accentBorder(), modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(stringResource(R.string.filters_show))
            }
        }
    }
}

@Composable
internal fun FilterTitle(title: String, modifier: Modifier = Modifier) =
    Text(title, style = MaterialTheme.typography.titleSmall, modifier = modifier.padding(top = 4.dp).semantics { heading() })

/** One filter of [FiltersSheet]: a headline and a chip for each choice. */
@Composable
internal fun <T> FilterChoice(title: String, options: List<T>, value: T, label: @Composable (T) -> String, onPick: (T) -> Unit) {
    FilterTitle(title)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(selected = o == value, onClick = { onPick(o) }, label = { Text(label(o)) }) }
    }
}

@Composable
internal fun AskFirst(title: String, text: String?, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = text?.let { { Text(it) } },
    confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(action) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
)

/** A text that shows its first lines until it is unfolded. */
@Composable
internal fun FoldedText(text: String, modifier: Modifier = Modifier, lines: Int = 6) {
    var open by rememberSaveable(text) { mutableStateOf(false) }
    var cut by remember(text) { mutableStateOf(false) }
    Column(modifier) {
        LinkedText(text, style = MaterialTheme.typography.bodyMedium, maxLines = if (open) Int.MAX_VALUE else lines, onCut = { if (!open) cut = it })
        if (cut || open) Text(
            stringResource(if (open) R.string.feed_show_less else R.string.feed_show_more), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.clickable { open = !open }.padding(vertical = 8.dp),
        )
    }
}

/** The phone shows by itself (from Android 13 on) that something was copied. */
internal fun copyText(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(null, text))
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) context.container.playback.message(context.getString(R.string.feed_copied))
}
