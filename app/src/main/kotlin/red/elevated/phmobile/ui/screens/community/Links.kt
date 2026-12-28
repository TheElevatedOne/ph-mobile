package red.elevated.phmobile.ui.screens.community

import android.content.Context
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
import androidx.compose.ui.platform.LocalResources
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
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.ui.AppNav
import red.elevated.phmobile.ui.LinkRules
import red.elevated.phmobile.ui.LinkTarget
import red.elevated.phmobile.ui.Links
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.web.WebGuard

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

/** The site's own page, shown inside the app under [title]. */
internal fun AppNav.sitePage(address: String, title: String = "") =
    page("sitepage?url=${Uri.encode(if (address.startsWith("/")) SITE + address else address)}&title=${Uri.encode(title)}")

/** Opens an [address] of the site (complete or without the host): on the app's page for it, else the site's own inside the app. */
internal fun AppNav.site(context: Context, address: String, title: String = "") {
    val url = if (address.startsWith("/")) SITE + address else address
    val path = url.substringAfter("://").let { a -> a.indexOf('/').let { if (it < 0) "/" else a.substring(it) } }
    communityRoute(path)?.let { return page(it) }
    val screen = !ENTRY.containsMatchIn(path) && LinkRules.target(url) is LinkTarget.Screen
    if (!screen || !Links.open(context, url)) sitePage(url, title.ifEmpty { context.getString(R.string.app_name) })
}

/** Gives what opens an address in a text. One that leads away from the site is asked about first. */
@Composable
internal fun rememberLinkOpener(): (LinkTarget) -> Unit {
    val nav = LocalAppNav.current
    val context = LocalContext.current
    val resources = LocalResources.current
    fun browser(url: String) { if (!Links.browser(context, url)) context.container.playback.message(resources.getString(R.string.links_no_browser)) }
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
            confirmButton = { TextButton(onClick = { outside = null; browser(url) }) { Text(stringResource(R.string.community_link_open)) } },
            dismissButton = { TextButton(onClick = { outside = null }) { Text(stringResource(R.string.common_cancel)) } },
        )
    }
    return { link ->
        when (link) {
            is LinkTarget.Web -> outside = link.url
            is LinkTarget.Screen -> nav.site(context, link.url)
            // The site's help is another site, which its pages inside the app don't show.
            is LinkTarget.Site -> if (WebGuard.isSite(Uri.parse(link.url).host.orEmpty())) nav.site(context, link.url) else browser(link.url)
        }
    }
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
            // Advertising and the site's partners aren't offered anywhere in the app: their addresses stay plain text.
            findLinks(text).forEach { l -> LinkRules.target(l.url)?.let { t -> addLink(LinkAnnotation.Clickable(l.url, look) { open(t) }, l.start, l.end) } }
        }
    }
    Text(shown, modifier, style = style, color = color, maxLines = maxLines, overflow = TextOverflow.Ellipsis, onTextLayout = { onCut(it.hasVisualOverflow) })
}
