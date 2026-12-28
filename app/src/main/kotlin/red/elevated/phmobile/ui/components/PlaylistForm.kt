package red.elevated.phmobile.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.R

/** What the site wants to know about a playlist, while it is being typed. */
class PlaylistDraft(title: String = "", tags: String = "", description: String = "", private: Boolean = true) {
    var title by mutableStateOf(title)
    var tags by mutableStateOf(tags)
    var description by mutableStateOf(description)
    var private by mutableStateOf(private)
    val tagList: List<String> get() = tags.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    /** The site's own rules: a title of 3 characters, at least two tags of 3 to 20. */
    val valid: Boolean get() = title.trim().length >= 3 && title.none { it == '<' || it == '>' } && tagList.size >= 2 && tagList.all { it.length in 3..20 }

    companion object {
        val Saver = listSaver<PlaylistDraft, Any>({ listOf(it.title, it.tags, it.description, it.private) }, { PlaylistDraft(it[0] as String, it[1] as String, it[2] as String, it[3] as Boolean) })
    }
}

@Composable
fun PlaylistFields(draft: PlaylistDraft, modifier: Modifier = Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(draft.title, { draft.title = it.take(35) }, label = { Text(stringResource(R.string.post_title_hint)) }, supportingText = { Text(stringResource(R.string.playlist_new_title)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(draft.tags, { draft.tags = it }, label = { Text(stringResource(R.string.video_tags)) }, supportingText = { Text(stringResource(R.string.playlist_new_tags)) }, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(draft.description, { draft.description = it }, label = { Text(stringResource(R.string.playlist_new_description)) }, modifier = Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth().toggleable(draft.private, role = Role.Checkbox) { draft.private = it }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(draft.private, null, Modifier.padding(12.dp))
            Text(stringResource(R.string.playlist_new_private))
        }
    }
}
