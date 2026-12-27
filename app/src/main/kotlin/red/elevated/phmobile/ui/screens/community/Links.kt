package red.elevated.phmobile.ui.screens.community

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import red.elevated.phmobile.R
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.extractor.SiteLink
import red.elevated.phmobile.extractor.SiteLinks
import red.elevated.phmobile.ui.AppNav
import red.elevated.phmobile.ui.LocalAppNav

internal const val SITE = "https://www.pornhub.com"

/** A web address in a text, from [start] until [end]. */
internal data class TextLink(val start: Int, val end: Int, val url: String)

private val ADDRESS = Regex("""\b(?:https?://|www\.|(?:[a-z]{2,3}\.)?pornhub\.com/)[^\s<>"“”]+""", RegexOption.IGNORE_CASE)

internal fun findLinks(text: String): List<TextLink> = ADDRESS.findAll(text).mapNotNull { m ->
    // The full stop or bracket behind an address belongs to the sentence.
    var a = m.value.trimEnd { it in ".,;:!?'’…*" }
    while (a.endsWith(')') && a.count { it == ')' } > a.count { it == '(' }) a = a.dropLast(1).trimEnd { it in ".,;:!?'’…*" }
    val url = if (a.startsWith("http", ignoreCase = true)) a else "https://$a"
    if (url.substringAfter("://").length < 4) null else TextLink(m.range.first, m.range.first + a.length, url)
}.toList()

/** The app's own page for an address of the community. */
internal fun communityRoute(path: String): String? = when {
    path.startsWith("/chat") -> "community_messages"
    path.startsWith("/contest_hub/hall-of-fame") -> "community_fame"
    path.startsWith("/contest_hub") -> "community_contests"
    path.startsWith("/notifications") -> "community_notifications"
    path.startsWith("/feeds") || path == "/community" || path.startsWith("/community?") -> "community"
    else -> null
}

/** One entry of somebody's stream: the app has the whole stream, but no page for a single entry. */
private val ENTRY = Regex("""/(?:users|model|pornstar|channels)/[^/]+/stream/.+""")

/** The site's own page, shown inside the app. */
internal fun AppNav.sitePage(address: String) = page("sitepage?url=" + Uri.encode(if (address.startsWith("/")) SITE + address else address))

/** Opens an [address] of the site (complete or without the host): on the app's page for it, else on the site's own. */
internal fun AppNav.site(address: String) {
    val url = if (address.startsWith("/")) SITE + address else address
    val path = url.substringAfter("://").let { a -> a.indexOf('/').let { if (it < 0) "/" else a.substring(it) } }
    communityRoute(path)?.let { return page(it) }
    if (ENTRY.containsMatchIn(path)) return sitePage(url)
    when (val l = SiteLinks.parse(url)) {
        is SiteLink.Video -> videoKey(l.viewKey, "")
        is SiteLink.Short -> shorts(listOf(l.viewKey), true)
        is SiteLink.Gif -> gif(l.id, "")
        is SiteLink.Album -> album(l.id, "")
        is SiteLink.Photo -> photo(l.id)
        is SiteLink.Uploader -> profile(l.path, l.name)
        is SiteLink.Playlist -> playlist(l.id, "")
        is SiteLink.Category -> category(l.path, l.name)
        is SiteLink.Search -> search(l.query)
        is SiteLink.GifSearch -> page("gifs?q=${Uri.encode(l.query)}&title=${Uri.encode(l.query)}")
        is SiteLink.PhotoSearch -> page("albums?q=${Uri.encode(l.query)}&title=${Uri.encode(l.query)}")
        SiteLink.Home, null -> sitePage(url)
    }
}

/** Gives what opens an address in a text. One that leads away from the site is asked about first. */
@Composable
internal fun rememberLinkOpener(): (String) -> Unit {
    val nav = LocalAppNav.current
    val context = LocalContext.current
    var outside by rememberSaveable { mutableStateOf<String?>(null) }
    outside?.let { url ->
        AlertDialog(
            onDismissRequest = { outside = null },
            title = { Text(stringResource(R.string.community_link_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(url, fontWeight = FontWeight.Medium, maxLines = 6, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.community_link_text))
                }
            },
            confirmButton = { TextButton(onClick = { outside = null; openOutside(context, url) }) { Text(stringResource(R.string.community_link_open)) } },
            dismissButton = { TextButton(onClick = { outside = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    // Read the way a browser reads it: "https://site@elsewhere" leads elsewhere.
    return { url -> if (SiteLinks.isSiteHost(url.toHttpUrlOrNull()?.host)) nav.site(url) else outside = url }
}

private fun openOutside(context: Context, url: String) {
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { AppLog.w("community", "no browser", it) }
}

/** Text in which web addresses can be tapped. [onCut] tells whether [maxLines] hides some of it. */
@Composable
internal fun LinkedText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    linkColor: Color = MaterialTheme.colorScheme.primary,
    maxLines: Int = Int.MAX_VALUE,
    onCut: (Boolean) -> Unit = {},
) {
    val open by rememberUpdatedState(rememberLinkOpener())
    val shown = remember(text, linkColor) {
        val look = TextLinkStyles(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
        buildAnnotatedString {
            append(text)
            findLinks(text).forEach { l -> addLink(LinkAnnotation.Clickable(l.url, look) { open(l.url) }, l.start, l.end) }
        }
    }
    Text(shown, modifier, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis, onTextLayout = { onCut(it.hasVisualOverflow) })
}
