package red.elevated.phmobile.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Link
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.data.ThemeMode
import red.elevated.phmobile.extractor.SiteLink
import red.elevated.phmobile.extractor.SiteLinks
import red.elevated.phmobile.extractor.filter.FilterEngine
import red.elevated.phmobile.extractor.filter.RequestFilter
import red.elevated.phmobile.extractor.model.LinkRef
import red.elevated.phmobile.ui.web.WebGuard

/** Where a link leads. */
sealed interface LinkTarget {
    val url: String

    /** A page of the site that the app has a screen for. */
    data class Screen(override val url: String, val link: SiteLink) : LinkTarget

    /** Any other page of the site: help, rules, sign-up. */
    data class Site(override val url: String) : LinkTarget

    /** Another web site. [host] is its address without "www.", to show where the link goes. */
    data class Web(override val url: String, val host: String) : LinkTarget
}

/** Says what a link is, and which links the app never offers: advertising, partners and the paid sister sites. */
object LinkRules {
    /** Ad networks, cam sites, shops and paid sites the site earns money with (seen on its pages in December 2026). */
    private val PARTNERS = setOf(
        "trafficjunky.net", "trafficjunky.com", "adtng.com", "genericlink.com", "aftrk5.com", "neurogrid7.com", "candyai.love", "candy.ai",
        "livehdcams.com", "streamen.com", "streamate.com", "pornhublive.com", "chaturbate.com", "stripchat.com", "bongacams.com", "livejasmin.com",
        "pornhubpremium.com", "pornhubapparel.com", "mainhub.com", "modelhub.com", "uviu.com", "spicevids.com", "fanhub.com", "fancentro.com",
        "brazzers.ai", "brazzersnetwork.com", "youporn.com", "redtube.com", "tube8.com", "gaytube.com", "xtube.com", "thumbzilla.com",
    )

    /** Query parameters that credit a visit to an advertiser or partner. */
    private val PARTNER_PARAMS = setOf(
        "afno", "ats", "atc", "ata", "nats", "aclid", "ad_id", "adid", "ban_id", "zone_id", "campaign_id", "aff", "affid", "aff_id", "affiliate",
        "affiliate_id", "clickid", "click_id",
    )

    /** Names people know better than the address. */
    private val NAMES = mapOf(
        "instagram.com" to "Instagram", "x.com" to "X", "twitter.com" to "X", "tiktok.com" to "TikTok", "onlyfans.com" to "OnlyFans",
        "reddit.com" to "Reddit", "youtube.com" to "YouTube", "facebook.com" to "Facebook", "snapchat.com" to "Snapchat", "threads.net" to "Threads",
        "threads.com" to "Threads", "bsky.app" to "Bluesky", "discord.gg" to "Discord", "discord.com" to "Discord", "t.me" to "Telegram",
        "twitch.tv" to "Twitch", "linktr.ee" to "Linktree", "fansly.com" to "Fansly", "patreon.com" to "Patreon",
    )

    /** Null for what the app must not offer. [filters]: uBlock Origin's lists, for the ad addresses not listed here. */
    fun target(url: String, filters: FilterEngine? = null): LinkTarget? {
        val u = url.trim().let { if (it.startsWith("//")) "https:$it" else it }.toHttpUrlOrNull() ?: return null
        val full = u.toString()
        if (SiteLinks.isSiteHost(u.host)) {
            if (RequestFilter.shouldBlock(full)) return null
            val link = if (WebGuard.isSite(u.host)) SiteLinks.parse(full) else null // help.pornhub.com has no screens
            return if (link != null) LinkTarget.Screen(full, link) else LinkTarget.Site(full)
        }
        if (isPartner(u) || filters?.shouldBlock(full, "www.pornhub.com", FilterEngine.Type.DOCUMENT) == true) return null
        return LinkTarget.Web(full, u.host.removePrefix("www."))
    }

    private fun isPartner(u: HttpUrl): Boolean =
        PARTNERS.any { u.host == it || u.host.endsWith(".$it") } || u.queryParameterNames.any { it.lowercase() in PARTNER_PARAMS }

    /** What to call a link: the service it leads to, else [name] as the page has it, else the address. */
    fun label(name: String, target: LinkTarget): String {
        val host = (target as? LinkTarget.Web)?.host ?: return name.ifBlank { target.url }
        return NAMES.entries.firstOrNull { (h, _) -> host == h || host.endsWith(".$h") }?.value ?: name.trim().ifEmpty { host }
    }

    /** The links that may be shown, each address once. */
    fun offered(links: List<LinkRef>, filters: FilterEngine? = null): List<Pair<String, LinkTarget>> =
        links.mapNotNull { l -> target(l.path, filters)?.let { label(l.name, it) to it } }.distinctBy { it.second.url }
}

/**
 * The one place that opens links. Pages the app has a screen for open in the app, everything else in a browser tab over
 * it (a Custom Tab), or in the default browser when it has no such tabs.
 */
object Links {
    /** False when the link is not offered (see [LinkRules]) or nothing on the phone can open it. */
    fun open(context: Context, url: String): Boolean {
        val c = context.container
        return when (val t = LinkRules.target(url, c.filters.engine.value)) {
            null -> { AppLog.w("links", "not offered: ${Uri.parse(url).host}"); false }
            is LinkTarget.Screen -> {
                // The video page covers the app: make room for the page behind it, unless the link is a video itself.
                if (t.link !is SiteLink.Video) c.playback.minimize()
                c.pendingOpen.value = PendingOpen.Link(t.link)
                true
            }
            else -> browser(context, t.url)
        }
    }

    /**
     * Shows [url] in a browser, never in this app, which can be the phone's choice for the site's links: the browser is
     * always named. The user's default browser comes first; without one, any browser, if possible one that has tabs.
     */
    fun browser(context: Context, url: String): Boolean {
        val uri = Uri.parse(url)
        if (uri.scheme != "https" && uri.scheme != "http") return false
        val pm = context.packageManager
        // An address without a host is only for real browsers, not for apps that open the links of one site.
        val web = Intent(Intent.ACTION_VIEW, Uri.fromParts("http", "", null)).addCategory(Intent.CATEGORY_BROWSABLE)
        val browsers = pm.queryIntentActivities(web, PackageManager.MATCH_ALL).map { it.activityInfo.packageName }.distinct() - context.packageName
        // Without a default this is the system's own chooser, which is none of them.
        val default = pm.resolveActivity(web, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.takeIf { it in browsers }
        val tabs = CustomTabsClient.getPackageName(context, if (default != null) listOf(default) else browsers, true)
        if (tabs != null) {
            val tab = tab(context).intent.setPackage(tabs).setData(uri)
            // Over the app, in its own task; only an activity can put it there.
            if (generateSequence(context) { (it as? ContextWrapper)?.baseContext }.none { it is Activity }) tab.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (start(context, tab)) return true
        }
        return (listOfNotNull(default) + browsers).distinct().any { name ->
            start(context, Intent(Intent.ACTION_VIEW, uri).setPackage(name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun start(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        AppLog.w("links", "${intent.`package`} did not take a page", e)
        false
    } catch (e: SecurityException) {
        AppLog.w("links", "${intent.`package`} refused a page", e)
        false
    }

    /** Light or dark like the app. */
    private fun tab(context: Context): CustomTabsIntent = CustomTabsIntent.Builder()
        .setColorScheme(when (context.container.playback.settings.theme) {
            ThemeMode.LIGHT -> CustomTabsIntent.COLOR_SCHEME_LIGHT
            ThemeMode.SYSTEM -> CustomTabsIntent.COLOR_SCHEME_SYSTEM
            else -> CustomTabsIntent.COLOR_SCHEME_DARK
        })
        .setShowTitle(true)
        .build()
}

/**
 * Somebody's own pages (official site, Instagram, X …) behind one small button that lists them with their addresses.
 * Draws nothing when no link is left after [LinkRules].
 */
@Composable
fun LinksButton(links: List<LinkRef>, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val c = context.container
    val filters by c.filters.engine.collectAsState()
    val offered = remember(links, filters) { LinkRules.offered(links, filters) }
    if (offered.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    val noBrowser = stringResource(R.string.links_no_browser)
    Box(modifier) {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.Link, stringResource(R.string.links_button)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            offered.forEach { (name, target) ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(name)
                            if (target is LinkTarget.Web && target.host != name) Text(target.host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    },
                    onClick = {
                        open = false
                        if (!Links.open(context, target.url)) c.playback.message(noBrowser)
                    },
                )
            }
        }
    }
}
