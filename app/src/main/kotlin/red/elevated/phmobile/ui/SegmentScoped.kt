package red.elevated.phmobile.ui

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.HasDefaultViewModelProviderFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.MutableCreationExtras
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import red.elevated.phmobile.container
import red.elevated.phmobile.extractor.model.Segment
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

/** Per navigation entry: one view-model store per site part, language and mode, so a page's lists reload when one of them changes. */
class SegmentStores : ViewModel() {
    val stores = HashMap<Any, ViewModelStore>()
    override fun onCleared() { stores.values.forEach { it.clear() }; stores.clear() }
}

/**
 * Wraps a page whose content depends on Straight / Gay / Sapphic / Trans. Switching keeps the user on the page (the
 * navigation stays as it is) and gives the page fresh view models, so it reloads for the new part of the site.
 */
@Composable
fun SegmentScoped(segment: Segment, section: red.elevated.phmobile.extractor.model.SiteSection? = null, content: @Composable () -> Unit) {
    val holder: SegmentStores = viewModel()
    val app = LocalContext.current.applicationContext as Application
    // The same goes for the language of the site and for privacy mode: other titles, or no account.
    val c = app.container
    val private by c.privateMode.on.collectAsState()
    val language by c.siteLanguage.collectAsState()
    val part: Any = Triple(segment, language, private)
    val owner = remember(part) {
        object : ViewModelStoreOwner, HasDefaultViewModelProviderFactory {
            override val viewModelStore: ViewModelStore = holder.stores.getOrPut(part) { ViewModelStore() }
            override val defaultViewModelProviderFactory: ViewModelProvider.Factory = ViewModelProvider.AndroidViewModelFactory.getInstance(app)
            override val defaultViewModelCreationExtras: CreationExtras =
                MutableCreationExtras().apply { set(ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY, app) }
        }
    }
    // Only the current part's view models are kept.
    LaunchedEffect(part) { holder.stores.keys.filter { it != part }.forEach { holder.stores.remove(it)?.clear() } }
    key(part) {
        CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
            if (section != null && !segment.supports(section)) {
                androidx.compose.foundation.layout.Column(androidx.compose.ui.Modifier.fillMaxSize()) {
                    SegmentNotice(segment, section)
                    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.weight(1f)) { content() }
                }
            } else content()
        }
    }
}

/**
 * A slim line above a page the chosen part of the site doesn't have, saying the straight one is shown instead
 * (e.g. Trans has no video, category, pornstar or channel lists; Sapphic has no Shorts).
 */
@Composable
fun SegmentNotice(segment: Segment, section: red.elevated.phmobile.extractor.model.SiteSection) {
    if (segment.supports(section)) return
    androidx.compose.foundation.layout.Row(
        androidx.compose.ui.Modifier.fillMaxWidth().background(androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(segmentIcon(Segment.STRAIGHT)), null, androidx.compose.ui.Modifier.size(18.dp))
        androidx.compose.material3.Text(
            stringResource(segment.missingRes(section)),
            style = androidx.compose.material3.MaterialTheme.typography.labelMedium,
            color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = androidx.compose.ui.Modifier.padding(start = 10.dp),
        )
    }
}
