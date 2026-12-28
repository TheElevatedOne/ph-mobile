package red.elevated.phmobile.video

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.R
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.LoadingBox
import red.elevated.phmobile.ui.components.ReportComment
import red.elevated.phmobile.ui.components.formatCount
import red.elevated.phmobile.ui.components.inOneLine
import red.elevated.phmobile.ui.screens.community.LinkedText

/** YouTube-style comments panel, for videos and Shorts: title + count, close, divider, Top / Newest chips, composer, list. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CommentsSheet(
    count: Int,
    comments: List<Comment>,
    loading: Boolean,
    popular: Boolean,
    canPost: Boolean,
    onSort: (popular: Boolean) -> Unit,
    onPost: (text: String, replyTo: Comment?, done: () -> Unit) -> Unit,
    onVote: (Comment, like: Boolean) -> Unit,
    onDelete: (Comment) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.common_comments), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text("$count", style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f).padding(start = 8.dp))
            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.common_close)) }
        }
        HorizontalDivider()
        Row(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(true to stringResource(R.string.comments_top), false to stringResource(R.string.sort_newest)).forEach { (p, label) ->
                FilterChip(
                    selected = popular == p, onClick = { onSort(p) }, label = { Text(label) }, border = null,
                    colors = red.elevated.phmobile.ui.theme.tabChipColors(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
            }
        }
        var replyTo by remember { mutableStateOf<Comment?>(null) }
        if (canPost) CommentComposer(replyTo, onCancelReply = { replyTo = null }) { text, done -> onPost(text, replyTo) { replyTo = null; done() } }
        if (comments.isEmpty() && !loading) Text(stringResource(R.string.comments_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(16.dp))
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 600.dp).imePadding()) {
            items(comments) { cm ->
                CommentRow(cm, onVote = { like -> onVote(cm, like) }, onReply = { replyTo = cm }, onDelete = { onDelete(cm) })
            }
            if (loading) item { LoadingBox() }
        }
    }
}

/** "Add a comment…" box (or "Reply to @name"), with a send button. */
@Composable
private fun CommentComposer(replyTo: Comment?, onCancelReply: () -> Unit, onSend: (String, () -> Unit) -> Unit) {
    var text by rememberSaveable(replyTo?.id) { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
        replyTo?.let { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.comments_replying, authorName(r)), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = onCancelReply) { Text(stringResource(R.string.common_cancel)) }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                text, { text = it.take(1000) }, Modifier.weight(1f),
                placeholder = { Text(stringResource(if (replyTo != null) R.string.comments_reply_hint else R.string.comments_hint)) }, maxLines = 4,
            )
            IconButton(
                onClick = { sending = true; onSend(text) { text = ""; sending = false } },
                enabled = text.isNotBlank() && !sending,
            ) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.comments_send)) }
        }
    }
    // A failed post leaves the text in place; let the button work again after a moment.
    if (sending) LaunchedEffect(Unit) { kotlinx.coroutines.delay(4000); sending = false }
}

/** The extractor calls the author of a comment that was just posted "You" (without a page) and its time "now". */
private fun justPosted(c: Comment) = c.authorPath == null && c.author == "You" && c.dateText == "now"

@Composable
private fun authorName(c: Comment): String = if (justPosted(c)) stringResource(R.string.comments_you) else c.author

@Composable
private fun CommentRow(c: Comment, onVote: (Boolean) -> Unit = {}, onReply: () -> Unit = {}, onDelete: () -> Unit = {}) {
    var expanded by remember { mutableStateOf(false) }
    // The site hides a comment you have reported; here it goes when the list is loaded again, until then it is dimmed.
    var reported by rememberSaveable(c.id) { mutableStateOf(false) }
    val nav = LocalAppNav.current
    // The author's page, when the site links it.
    val author = c.authorPath?.let { path -> Modifier.clickable(role = Role.Button) { nav.profile(path, c.author) } } ?: Modifier
    Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 16.dp, vertical = 12.dp).alpha(if (reported) 0.4f else 1f)) {
        Box(Modifier.clip(CircleShape).then(author)) { InitialAvatar(c.author, 32.dp) }
        Column(Modifier.padding(start = 12.dp)) {
            Text(listOfNotNull("@" + authorName(c), if (justPosted(c)) stringResource(R.string.comments_now) else c.dateText).inOneLine(), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = author)
            LinkedText(c.message, Modifier.padding(top = 2.dp), style = MaterialTheme.typography.bodyMedium, maxLines = if (expanded) Int.MAX_VALUE else 4)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                val dim = MaterialTheme.colorScheme.onSurfaceVariant
                val canVote = c.rateUrl != null
                IconButton(onClick = { onVote(true) }, enabled = canVote, modifier = Modifier.size(32.dp)) {
                    Icon(if (c.myVote == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, stringResource(R.string.comments_like), Modifier.size(16.dp),
                        tint = if (c.myVote == 1) MaterialTheme.colorScheme.onSurface else dim)
                }
                if (c.votes != 0) Text(formatCount(c.votes.toLong()), style = MaterialTheme.typography.labelSmall, color = dim)
                IconButton(onClick = { onVote(false) }, enabled = canVote, modifier = Modifier.padding(start = 8.dp).size(32.dp)) {
                    Icon(if (c.myVote == 0) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, stringResource(R.string.comments_dislike), Modifier.size(16.dp),
                        tint = if (c.myVote == 0) MaterialTheme.colorScheme.onSurface else dim)
                }
                if (c.replyUrl != null) TextButton(onClick = onReply, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Text(stringResource(R.string.comments_reply), style = MaterialTheme.typography.labelMedium)
                }
                if (c.deleteUrl != null) IconButton(onClick = onDelete, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Outlined.Delete, stringResource(R.string.comments_delete), Modifier.size(16.dp), tint = dim)
                }
                if (!reported) ReportComment(c) { reported = true }
            }
        }
    }
}
