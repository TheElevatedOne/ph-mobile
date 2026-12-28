package red.elevated.phmobile.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Flag
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.errorText
import red.elevated.phmobile.extractor.model.Comment
import red.elevated.phmobile.extractor.model.CommentReport

/** The flag beside a comment. It asks for the reason first; [onReported] when the site has taken the report. */
@Composable
fun ReportComment(comment: Comment, onReported: () -> Unit) {
    // Without the page's token there is nothing to send. A comment in a feed has no such call, an own one can be deleted.
    if (comment.rateUrl == null || comment.id == null || comment.inFeed || comment.deleteUrl != null) return
    val context = LocalContext.current
    val c = context.container
    val resources = LocalResources.current
    var asking by rememberSaveable(comment.id) { mutableStateOf(false) }
    IconButton(onClick = { if (c.mayChange()) asking = true }, modifier = Modifier.size(32.dp)) {
        Icon(Icons.Outlined.Flag, stringResource(R.string.comments_report), Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (asking) ReasonDialog({ asking = false }) { reason ->
        asking = false
        val done = resources.getString(R.string.comments_report_sent)
        c.userAction {
            try {
                c.api.reportComment(comment, reason)
                onReported()
                c.playback.message(done)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                c.report(e)
                c.playback.message(context.errorText(e))
            }
        }
    }
}

@StringRes
private fun CommentReport.text() = when (this) {
    CommentReport.SPAM -> R.string.comments_report_spam
    CommentReport.MINORS -> R.string.comments_report_minors
    CommentReport.HATE -> R.string.comments_report_hate
    CommentReport.HARASSMENT -> R.string.comments_report_harassment
    CommentReport.RULES -> R.string.comments_report_rules
}

@Composable
private fun ReasonDialog(onDismiss: () -> Unit, onReport: (CommentReport) -> Unit) {
    var chosen by rememberSaveable { mutableStateOf<CommentReport?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.comments_report)) },
        text = {
            Column(Modifier.selectableGroup().verticalScroll(rememberScrollState())) {
                CommentReport.entries.forEach { r ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(chosen == r, role = Role.RadioButton) { chosen = r },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(chosen == r, onClick = null)
                        Text(stringResource(r.text()), Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { chosen?.let(onReport) }, enabled = chosen != null) { Text(stringResource(R.string.player_report)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}
