package red.elevated.phmobile.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.CancellationException
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.HideRule
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.data.hideRules
import red.elevated.phmobile.extractor.model.Channel
import red.elevated.phmobile.ui.components.sharePage
import red.elevated.phmobile.ui.screens.community.AskFirst

/** The ⋮ of a profile: share it, leave its videos out on this phone, block the member on the site. [own]: the page of the account in use. */
@Composable
internal fun ProfileMenu(of: Channel, own: Boolean) {
    val context = LocalContext.current
    val c = context.container
    val resources = LocalResources.current
    var open by remember { mutableStateOf(false) }
    var asking by rememberSaveable { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Default.MoreVert, stringResource(R.string.common_more)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.common_share)) }, onClick = { open = false; sharePage(context, of.path, of.name) })
            if (!own) DropdownMenuItem(text = { Text(stringResource(R.string.hide_menu_uploader, of.name), maxLines = 2, overflow = TextOverflow.Ellipsis) }, onClick = {
                open = false
                context.hideRules.add(HideRule.Kind.UPLOADER, of.name, of.path)?.let { rule ->
                    c.playback.undoable(resources.getString(R.string.hide_added, of.name)) { context.hideRules.remove(rule) }
                }
            })
            // The site blocks members; a channel is none.
            if (!own && of.userId != null) DropdownMenuItem(text = { Text(stringResource(R.string.chat_block)) }, onClick = { open = false; if (c.mayChange()) asking = true })
        }
    }
    val id = of.userId
    if (asking && id != null) AskFirst(
        stringResource(R.string.chat_block_title, of.name), stringResource(R.string.chat_block_text, of.name), stringResource(R.string.chat_block), { asking = false },
    ) {
        c.userAction {
            try {
                c.api.blockMember(id)
                c.playback.message(resources.getString(R.string.chat_block_done, of.name))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                c.report(e)
                c.playback.message(context.errorText(e))
            }
        }
    }
}
