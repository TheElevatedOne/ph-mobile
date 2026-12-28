package red.elevated.phmobile.ui.screens.community

import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.ThumbDown
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.FeedAlbum
import red.elevated.phmobile.extractor.model.FeedItem
import red.elevated.phmobile.extractor.model.ProfileCard
import red.elevated.phmobile.extractor.model.VideoSummary
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.InitialAvatar
import red.elevated.phmobile.ui.components.UploaderBadges
import red.elevated.phmobile.ui.components.VideoCard
import red.elevated.phmobile.ui.components.countForPlural
import red.elevated.phmobile.ui.components.formatCount
import red.elevated.phmobile.ui.components.inOneLine
import red.elevated.phmobile.ui.screens.GifTile
import red.elevated.phmobile.ui.theme.ThumbShape

private val EDGE = 16.dp

/** One entry of a feed: who did what, what came with it, votes and comments. */
@Composable
internal fun FeedEntryView(e: FeedEntry, settings: Settings, actions: FeedActions, modifier: Modifier = Modifier) {
    val item = e.item
    Column(modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        EntryHead(e, actions)
        item.text?.let { FoldedText(it, Modifier.padding(horizontal = EDGE)) }
        if (item.videos.isNotEmpty()) item.videosByRemark().forEach { (remark, videos) ->
            if (remark != null) Remark(remark)
            Videos(videos, settings)
        }
        item.album?.let { AlbumPhotos(it) }
        item.playlist?.let { p ->
            val id = p.path.substringAfter("/playlist/").takeWhile { it.isDigit() }.toLongOrNull()
            val nav = LocalAppNav.current
            TitleRow(Icons.AutoMirrored.Filled.PlaylistPlay, p.name, enabled = id != null) { id?.let { nav.playlist(it, p.name) } }
        }
        if (item.gifs.isNotEmpty()) {
            val nav = LocalAppNav.current
            val opened = LocalContext.current.container.openedFrom
            LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(item.gifs, key = { _, g -> g.id }) { i, g -> Box(Modifier.width(168.dp)) { GifTile(g) { opened.gifs(item.gifs, i); nav.gif(g.id, g.title) } } }
            }
        }
        if (item.people.isNotEmpty()) People(item.people)
        EntryFoot(e, actions)
    }
}

@Composable
private fun EntryHead(e: FeedEntry, actions: FeedActions) {
    val nav = LocalAppNav.current
    val item = e.item
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    Row(Modifier.fillMaxWidth().padding(start = EDGE, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(ThumbShape).clickable { nav.profile(item.author.path, item.author.name) }.padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            InitialAvatar(item.author.name, 40.dp, item.author.imageUrl)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.author.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false))
                    UploaderBadges(item.author.uploader())
                }
                val about = listOfNotNull(item.action.ifBlank { null }, item.dateText).inOneLine()
                if (about.isNotEmpty()) Text(about, style = MaterialTheme.typography.bodySmall, color = dim)
            }
        }
        EntryMenu(item) { actions.delete(e) }
    }
}

@Composable
private fun EntryMenu(item: FeedItem, onDelete: () -> Unit) {
    if (item.path == null && item.text == null && item.removeUrl == null) return
    val nav = LocalAppNav.current
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var ask by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.common_more)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            item.path?.let { DropdownMenuItem(text = { Text(stringResource(R.string.feed_open_site)) }, onClick = { open = false; nav.sitePage(it, item.author.name) }) }
            item.text?.let {
                DropdownMenuItem(text = { Text(stringResource(R.string.feed_copy_text)) }, onClick = { open = false; copyText(context, it) })
            }
            if (item.removeUrl != null) DropdownMenuItem(text = { Text(stringResource(R.string.common_delete)) }, onClick = {
                open = false
                if (context.container.mayChange()) ask = true
            })
        }
    }
    if (ask) AskFirst(stringResource(R.string.feed_delete_title), stringResource(R.string.feed_delete_text), stringResource(R.string.common_delete), { ask = false }, onDelete)
}

/** What somebody wrote under a video. */
@Composable
private fun Remark(text: String) = Row(Modifier.padding(horizontal = EDGE)) {
    Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.padding(top = 2.dp, end = 10.dp).size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    FoldedText(text, Modifier.weight(1f), lines = 4)
}

@Composable
private fun Videos(videos: List<VideoSummary>, settings: Settings) {
    val nav = LocalAppNav.current
    val single = videos.singleOrNull()
    if (single != null) VideoCard(single, settings, nav.video, Modifier.padding(horizontal = EDGE).widthIn(max = 480.dp).clip(ThumbShape))
    else LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(videos, key = { it.viewKey }) { VideoCard(it, settings, nav.video, Modifier.width(272.dp).clip(ThumbShape)) }
    }
}

@Composable
private fun TitleRow(icon: ImageVector, title: String, enabled: Boolean = true, onClick: () -> Unit) = Row(
    Modifier.padding(horizontal = EDGE).fillMaxWidth().clip(ThumbShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
        .clickable(enabled = enabled, onClick = onClick).heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
}

/** Two rows of an album's photos; the rest is a tap away. */
@Composable
private fun AlbumPhotos(a: FeedAlbum) {
    val nav = LocalAppNav.current
    val total = maxOf(a.total ?: 0, a.photos.size)
    TitleRow(Icons.Outlined.PhotoLibrary, a.title.ifBlank { stringResource(R.string.title_album) }) { nav.album(a.id, a.title) }
    if (a.photos.isEmpty()) return
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = EDGE)) {
        val columns = (maxWidth / 130.dp).toInt().coerceIn(3, 6)
        val shown = a.photos.take(columns * 2)
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            shown.chunked(columns).forEachIndexed { r, row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEachIndexed { i, p ->
                        AsyncImage(
                            p.imageUrl, stringResource(R.string.feed_photo, formatCount(r * columns + i + 1L), formatCount(total.toLong())), contentScale = ContentScale.Crop,
                            modifier = Modifier.weight(1f).aspectRatio(1f).clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .clickable { nav.photo(p.id) },
                        )
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            if (total > shown.size) TextButton(onClick = { nav.album(a.id, a.title) }) {
                Text(pluralStringResource(R.plurals.feed_all_photos, countForPlural(total.toLong()), formatCount(total.toLong())))
            }
        }
    }
}

@Composable
private fun People(people: List<ProfileCard>) {
    val nav = LocalAppNav.current
    LazyRow(contentPadding = PaddingValues(horizontal = EDGE), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(people, key = { it.path }) { p ->
            Column(Modifier.width(84.dp).clip(ThumbShape).clickable { nav.profile(p.path, p.name) }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                InitialAvatar(p.name, 60.dp, p.imageUrl)
                Text(p.name, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

/** Votes and comments, where the site has them for this kind of entry. */
@Composable
private fun EntryFoot(e: FeedEntry, actions: FeedActions) {
    val item = e.item
    val talk = item.commentUrl != null || item.comments.isNotEmpty()
    if (!item.canVote && !talk) return
    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (item.canVote) Votes(item.votes ?: 0, e.myVote, 20) { actions.vote(e, it) }
        if (talk) TextButton(onClick = { open = !open }) {
            Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurface)
            val n = item.comments.size
            Text(if (n == 0) stringResource(R.string.feed_comment) else pluralStringResource(R.plurals.feed_comment_count, countForPlural(n.toLong()), formatCount(n.toLong())),
                color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 8.dp))
        }
    }
    if (open && talk) Column(Modifier.padding(horizontal = EDGE), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (item.commentUrl != null) CommentField(e) { actions.comment(e, it) }
        item.comments.forEach { c -> CommentView(c, { actions.voteComment(e, c, it) }) { actions.deleteComment(e, c) } }
    }
}

@Composable
private fun Votes(votes: Int, mine: Int?, icon: Int, enabled: Boolean = true, onVote: (up: Boolean) -> Unit) {
    val dim = MaterialTheme.colorScheme.onSurfaceVariant
    val strong = MaterialTheme.colorScheme.onSurface
    IconButton(onClick = { onVote(true) }, enabled = enabled) {
        Icon(if (mine == 1) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, stringResource(R.string.common_like), Modifier.size(icon.dp), tint = if (mine == 1) strong else dim)
    }
    if (votes != 0) Text(formatCount(votes.toLong()), style = MaterialTheme.typography.labelLarge, color = dim)
    IconButton(onClick = { onVote(false) }, enabled = enabled) {
        Icon(if (mine == 0) Icons.Filled.ThumbDown else Icons.Outlined.ThumbDown, stringResource(R.string.common_dislike), Modifier.size(icon.dp), tint = if (mine == 0) strong else dim)
    }
}

/** The extractor calls the author of a comment that was just posted "You" (without a page) and its time "now". */
private fun Comment.justPosted() = authorPath == null && author == "You" && dateText == "now"

@Composable
private fun CommentView(c: Comment, onVote: (Boolean) -> Unit, onDelete: () -> Unit) {
    val nav = LocalAppNav.current
    val own = c.justPosted()
    val name = if (own) stringResource(R.string.comments_you) else c.author
    Row(Modifier.fillMaxWidth()) {
        InitialAvatar(name, 28.dp)
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(listOfNotNull(name, if (own) stringResource(R.string.comments_now) else c.dateText).inOneLine(), style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = c.authorPath?.let { p -> Modifier.clickable { nav.profile(p, c.author) } } ?: Modifier)
            FoldedText(c.message, Modifier.padding(top = 2.dp), lines = 4)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (c.rateUrl != null) Votes(c.votes, c.myVote, 16, onVote = onVote)
                if (c.deleteUrl != null) IconButton(onClick = onDelete) {
                    Icon(Icons.Outlined.Delete, stringResource(R.string.comments_delete), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun CommentField(e: FeedEntry, onSend: (String) -> Unit) {
    val c = LocalContext.current.container
    val private by c.privateMode.on.collectAsState()
    if (private) {
        Text(stringResource(R.string.error_private_mode), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        return
    }
    val draft = rememberDraft(e.draft)
    // Until it has arrived the text stays in the field.
    LaunchedEffect(e.sent) { if (e.sent != null && draft.text.trim() == e.sent) draft.text = "" }
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(
            draft.text, { draft.text = it.take(500) }, Modifier.weight(1f), enabled = !e.sending, maxLines = 4, textStyle = MaterialTheme.typography.bodyMedium,
            placeholder = { Text(stringResource(R.string.comments_hint)) },
        )
        if (e.sending) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
        else IconButton(onClick = { onSend(draft.text) }, enabled = draft.text.isNotBlank()) { Icon(Icons.AutoMirrored.Filled.Send, stringResource(R.string.comments_send)) }
    }
}
