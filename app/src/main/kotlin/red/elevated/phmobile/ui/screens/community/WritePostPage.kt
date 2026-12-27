package red.elevated.phmobile.ui.screens.community

import android.app.Application
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import red.elevated.phmobile.R
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.ui.LocalAppNav
import red.elevated.phmobile.ui.components.formatCount
import red.elevated.phmobile.ui.screens.SiteViewModel
import red.elevated.phmobile.ui.theme.accentBorder
import red.elevated.phmobile.ui.theme.accentButtonColors

/** What the site takes for a title. */
private const val TITLE_LENGTH = 200

/** Names of the two fields, for [rememberDraft]. */
private const val TITLE = "post/title"
private const val TEXT = "post/text"

internal data class PostState(
    /** On whose stream the post will stand; null until it is known. */
    val name: String? = null,
    val sending: Boolean = false,
    val sent: Boolean = false,
)

internal class PostViewModel(app: Application) : SiteViewModel(app) {
    private val _state = MutableStateFlow(PostState(c.accounts.active.value))
    val state: StateFlow<PostState> = _state.asStateFlow()

    init {
        if (_state.value.name == null) viewModelScope.launch {
            try {
                val name = c.api.currentUser().username
                _state.update { it.copy(name = name) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                c.report(e)
            }
        }
    }

    /** Goes on when the page is left meanwhile. If it fails, title and text are still in their fields. */
    fun send(title: String, text: String) {
        if (_state.value.sending || !c.mayChange()) return
        _state.update { it.copy(sending = true) }
        c.userAction {
            try {
                c.api.writePost(_state.value.name ?: c.api.currentUser().username, title.trim(), text.trim())
                forgetDraft(c, TITLE, title.trim())
                forgetDraft(c, TEXT, text.trim())
                _state.update { it.copy(sending = false, sent = true) }
                c.playback.message(context.getString(R.string.post_sent))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(sending = false) }
                c.report(e)
                c.playback.message(context.errorText(e))
            }
        }
    }
}

/** An own post: a title and a text, public on the account's stream. */
@Composable
internal fun WritePostPage() {
    val nav = LocalAppNav.current
    val vm: PostViewModel = viewModel()
    val state by vm.state.collectAsState()
    val title = rememberDraft(TITLE)
    val text = rememberDraft(TEXT)
    LaunchedEffect(state.sent) {
        if (!state.sent) return@LaunchedEffect
        title.text = ""
        text.text = ""
        nav.back()
    }
    Box(Modifier.fillMaxSize().keyboardPadding().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                title.text, { title.text = it.replace('\n', ' ').take(TITLE_LENGTH) }, Modifier.fillMaxWidth(), readOnly = state.sending, maxLines = 3,
                label = { Text(stringResource(R.string.post_title_hint)) },
                supportingText = { Text(stringResource(R.string.post_title_count, formatCount(title.text.length.toLong()), formatCount(TITLE_LENGTH.toLong()))) },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            )
            OutlinedTextField(
                text.text, { text.text = it }, Modifier.fillMaxWidth(), readOnly = state.sending, minLines = 6,
                placeholder = { Text(stringResource(R.string.post_text_hint)) }, keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            )
            state.name?.let { name ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Public, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(stringResource(R.string.post_public, name), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 12.dp))
                }
            }
            Button(onClick = { vm.send(title.text, text.text) }, enabled = title.text.isNotBlank() && text.text.isNotBlank() && !state.sending,
                colors = accentButtonColors(), border = accentBorder(), modifier = Modifier.align(Alignment.End)) {
                if (state.sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Text(stringResource(R.string.post_send))
            }
        }
    }
}
