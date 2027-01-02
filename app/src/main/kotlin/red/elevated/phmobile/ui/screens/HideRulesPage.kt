package red.elevated.phmobile.ui.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.HideMatcher
import red.elevated.phmobile.data.HideRule
import red.elevated.phmobile.data.UploaderKind
import red.elevated.phmobile.data.hideRules
import red.elevated.phmobile.ui.theme.accentBorder
import red.elevated.phmobile.ui.theme.accentButtonColors

/** What the settings page says about one kind of rule. */
private enum class KindTexts(val kind: HideRule.Kind, @param:StringRes val label: Int, @param:StringRes val heading: Int, @param:StringRes val field: Int, @param:StringRes val hint: Int) {
    WORD(HideRule.Kind.WORD, R.string.hide_kind_word, R.string.hide_words, R.string.hide_field_word, R.string.hide_hint_word),
    TAG(HideRule.Kind.TAG, R.string.hide_kind_tag, R.string.hide_tags, R.string.hide_field_tag, R.string.hide_hint_tag),
    UPLOADER(HideRule.Kind.UPLOADER, R.string.hide_kind_uploader, R.string.hide_uploaders, R.string.hide_field_uploader, R.string.hide_hint_uploader),
}

/** The switch of one kind of uploader. */
private enum class SourceTexts(val kind: UploaderKind, @param:StringRes val label: Int) {
    VERIFIED(UploaderKind.VERIFIED_AMATEUR, R.string.sources_verified),
    UNVERIFIED(UploaderKind.AMATEUR, R.string.sources_unverified),
    PORNSTARS(UploaderKind.PORNSTAR, R.string.sources_pornstars),
    CHANNELS(UploaderKind.CHANNEL, R.string.sources_channels),
}

/** Settings → Hidden videos: kinds of uploaders, words, tags and uploaders whose videos the lists leave out ([red.elevated.phmobile.data.HideRules]). */
@Composable
internal fun HideRulesPage() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val c = context.container
    val rules = context.hideRules
    val state by rules.state.collectAsState()
    var texts by rememberSaveable { mutableStateOf(KindTexts.WORD) }
    var text by rememberSaveable { mutableStateOf("") }

    Text(stringResource(R.string.hide_intro), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    Label(stringResource(R.string.sources_title))
    Text(stringResource(R.string.sources_about), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SourceTexts.entries.forEach { s ->
        val on = s.kind in state.kinds
        val usable = on || state.mayHideMoreKinds
        // The one switch that is left says why it can't be used.
        SwitchRow(stringResource(s.label), if (usable) null else stringResource(R.string.sources_limit), on, usable) { rules.setKind(s.kind, it) }
    }
    if (!state.mayHideMoreKinds && UploaderKind.AMATEUR !in state.kinds) {
        Text(stringResource(R.string.sources_unverified_left), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    HorizontalDivider(Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
    SwitchRow(stringResource(R.string.hide_watched), stringResource(R.string.hide_watched_about), state.watched) { rules.setWatched(it) }
    SwitchRow(stringResource(R.string.hide_switch), null, state.on) { rules.setOn(it) }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        val outline = accentBorder()
        KindTexts.entries.forEach { k ->
            FilterChip(
                selected = k == texts, onClick = { texts = k }, label = { Text(stringResource(k.label)) },
                border = if (outline != null && k == texts) outline else FilterChipDefaults.filterChipBorder(true, k == texts),
            )
        }
    }
    val usable = HideMatcher.needle(text) != null
    fun add() {
        if (!usable) return
        rules.add(texts.kind, text)
        text = ""
    }
    OutlinedTextField(
        value = text, onValueChange = { text = it }, label = { Text(stringResource(texts.field)) }, singleLine = true, shape = RoundedCornerShape(12.dp),
        supportingText = { Text(stringResource(texts.hint)) }, modifier = Modifier.fillMaxWidth(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }),
    )
    Button(onClick = { add() }, enabled = usable, border = accentBorder(), colors = accentButtonColors()) { Text(stringResource(R.string.hide_add)) }

    if (state.rules.isEmpty()) Text(stringResource(R.string.hide_empty), color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
    KindTexts.entries.forEach { k ->
        val mine = state.rules.filter { it.kind == k.kind }
        if (mine.isEmpty()) return@forEach
        Label(stringResource(k.heading))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            mine.forEach { rule ->
                fun remove() {
                    val index = state.rules.indexOf(rule)
                    rules.remove(rule)
                    c.playback.undoable(resources.getString(R.string.hide_removed, rule.text)) { rules.restore(rule, index) }
                }
                InputChip(
                    selected = false, onClick = ::remove, label = { Text(rule.text) },
                    trailingIcon = { Icon(Icons.Default.Close, stringResource(R.string.hide_remove, rule.text), Modifier.size(18.dp)) },
                )
            }
        }
    }
}

/** A setting that is on or off. The whole row is the switch. */
@Composable
internal fun SwitchRow(label: String, description: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(label, color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(
            checked = checked, onCheckedChange = null, enabled = enabled,
            colors = SwitchDefaults.colors(checkedBorderColor = accentBorder()?.let { MaterialTheme.colorScheme.onBackground } ?: Color.Transparent),
        )
    }
}
