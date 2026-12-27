package red.elevated.phmobile.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AppLanguage
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.data.SITE_LANGUAGES
import red.elevated.phmobile.data.Settings
import red.elevated.phmobile.data.siteLanguage

/** Settings → Language: one list for the app's texts, one for the titles and categories that come from the site. */
@Composable
internal fun LanguagePage(settings: Settings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val shown by AppLanguages.shown.collectAsState()
    // Read again when the texts change: Android 13 and newer have the same choice in the phone's settings.
    var chosen by remember(shown) { mutableStateOf(AppLanguages.chosen(context)) }

    Label(stringResource(R.string.language_app))
    Chips(AppLanguage.entries.map { it to if (it == AppLanguage.PHONE) stringResource(R.string.language_phone) else it.ownName }, chosen) {
        chosen = it
        AppLanguages.choose(context, it)
    }
    Label(stringResource(R.string.language_site))
    Chips(listOf("" to stringResource(R.string.language_same)) + SITE_LANGUAGES.toList(), settings.siteLanguage) {
        scope.launch { context.container.settings.setSiteLanguage(it) }
    }
    val site = siteLanguage(settings, shown)
    if (settings.siteLanguage.isEmpty() && AppLanguage.of(site) != AppLanguage.of(shown)) Text(
        stringResource(R.string.language_site_other, SITE_LANGUAGES.getValue(site)),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
