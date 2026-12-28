package red.elevated.phmobile.video

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.extractor.model.ClipSource
import red.elevated.phmobile.extractor.model.GifDetail
import red.elevated.phmobile.extractor.model.GifSource
import red.elevated.phmobile.extractor.model.MadeGif
import red.elevated.phmobile.playback.NowPlaying
import red.elevated.phmobile.ui.components.BackFirst
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.screens.ActionPill
import red.elevated.phmobile.ui.screens.GifDownload
import red.elevated.phmobile.ui.theme.tabChipColors

/** The GIF half of the clip maker, with the same timeline and [preview]. [choice]: the chips that lead back to clips. */
@Composable
internal fun ColumnScope.GifEditor(maker: GifMaker, source: ClipSource, now: NowPlaying, preview: Preview, close: () -> Unit, choice: @Composable () -> Unit) {
    val context = LocalContext.current
    val resources = LocalResources.current
    val s by maker.state.collectAsState()
    var asking by rememberSaveable { mutableStateOf(false) }
    val free = s.work == null
    LaunchedEffect(maker) { maker.load() }
    SideEffect { s.part?.let { preview.part = it } }
    LaunchedEffect(s.part == null) { s.part?.let { preview.playFrom(it.start) } }
    BackFirst { if (s.page == GifMaker.Page.DETAILS && free) maker.back() else close() }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.gif_ask_title)) },
        text = { Text(stringResource(R.string.gif_ask_text)) },
        confirmButton = { TextButton(onClick = { asking = false; maker.make() }) { Text(stringResource(R.string.gif_make)) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.common_cancel)) } },
    )

    when (s.page) {
        GifMaker.Page.PART -> EditorBar(R.string.gif_new, Icons.Default.Close, R.string.common_close, close) { MainButton(R.string.clip_next, free && s.part != null, maker::next) }
        GifMaker.Page.DETAILS -> EditorBar(R.string.gif_details, Icons.AutoMirrored.Filled.ArrowBack, R.string.common_back, { if (free) maker.back() else close() }) {
            MainButton(R.string.gif_make, free && s.titleFits && s.tagsFit) { asking = true }
        }
        GifMaker.Page.DONE -> EditorBar(R.string.gif_done, Icons.Default.Close, R.string.common_close, close) { }
    }
    if (s.work == GifMaker.Work.MAKING) Working(R.string.gif_making)
    s.error?.let { e -> Problem(e) }
    Halves(
        picture = { modifier -> PreviewPicture(preview, now, modifier) },
        controls = {
            when (s.page) {
                GifMaker.Page.PART -> {
                    choice()
                    val part = s.part
                    if (part != null) PartControls(part, source, 10, free, now, preview, maker::setPart)
                    else if (s.error == null) LoadingBox()
                    else TextButton(onClick = maker::load) { Text(stringResource(R.string.common_retry)) }
                    Hint(R.string.gif_about)
                }
                GifMaker.Page.DETAILS -> GifDetails(maker, s)
                GifMaker.Page.DONE -> s.made?.let { gif ->
                    MadeGifControls(gif, s.title, free) {
                        maker.delete { context.container.playback.message(resources.getString(R.string.gif_deleted)); close() }
                    }
                }
            }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.GifDetails(maker: GifMaker, s: GifMaker.State) {
    val free = s.work == null
    TitleField(s.title, s.titleFits, GifSource.TITLE_LENGTH, free, maker, maker::setTitle)
    Text(stringResource(R.string.video_tags), style = MaterialTheme.typography.titleSmall)
    Hint(stringResource(R.string.gif_tags_about, GifSource.MIN_TAGS))
    // Those of the video first, then what the user has added.
    val shown = maker.suggestedTags + s.tags.filterNot { t -> maker.suggestedTags.any { it.equals(t, true) } }
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
        shown.forEach { tag ->
            FilterChip(s.tags.any { it.equals(tag, true) }, { maker.toggleTag(tag) }, { Text(tag) }, shape = CircleShape, border = null, colors = tabChipColors(), enabled = free)
        }
    }
    var own by rememberSaveable(maker) { mutableStateOf(s.typed) } // its own copy, like the title
    val add = { maker.addTyped(); own = "" }
    OutlinedTextField(
        own, { own = it.take(40); maker.setTyped(own) }, Modifier.fillMaxWidth(), enabled = free, singleLine = true, label = { Text(stringResource(R.string.gif_tag_add)) },
        trailingIcon = { IconButton(onClick = add, enabled = free && own.isNotBlank()) { Icon(Icons.Default.Add, stringResource(R.string.gif_tag_add)) } },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
    )
    Hint(R.string.gif_public)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.MadeGifControls(gif: MadeGif, title: String, enabled: Boolean, onDelete: () -> Unit) {
    val context = LocalContext.current
    var asking by rememberSaveable { mutableStateOf(false) }
    Text(title, style = MaterialTheme.typography.titleMedium)
    Hint(R.string.gif_done_about)
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp)) {
        ActionPill(Icons.Default.Share, stringResource(R.string.common_share)) { shareGif(context, gif.id, title) }
        GifDownload(GifDetail(gif.id, title, gif.imageUrl, null, null, null, null, null, null, null, null, null, emptyList(), null, false, null, null, emptyList(), gif.gifUrl))
        if (gif.deleteUrl != null) ActionPill(Icons.Default.Delete, stringResource(R.string.common_delete)) { if (enabled) asking = true }
    }
    if (asking) AlertDialog(
        onDismissRequest = { asking = false },
        title = { Text(stringResource(R.string.gif_delete_title)) },
        text = { Text(stringResource(R.string.clip_delete_text, title)) },
        confirmButton = { TextButton(onClick = { asking = false; onDelete() }) { Text(stringResource(R.string.common_delete)) } },
        dismissButton = { TextButton(onClick = { asking = false }) { Text(stringResource(R.string.common_cancel)) } },
    )
}

private fun shareGif(context: Context, id: Long, title: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, title).putExtra(Intent.EXTRA_TEXT, "https://www.pornhub.com/gif/$id")
    context.startActivity(Intent.createChooser(send, null))
}
