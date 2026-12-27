package red.elevated.phmobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import red.elevated.phmobile.R

/** The app's own one-time 18+ confirmation, shown before the first login only. */
@Composable
fun AgeGateScreen(onConfirm: () -> Unit, onLeave: () -> Unit) {
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Wordmark()
            Text(stringResource(R.string.age_title), style = MaterialTheme.typography.headlineMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Text(
                stringResource(R.string.age_text),
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                stringResource(R.string.age_once),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(border = red.elevated.phmobile.ui.theme.accentBorder(), colors = red.elevated.phmobile.ui.theme.accentButtonColors(), onClick = onConfirm, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.age_confirm)) }
            OutlinedButton(onClick = onLeave, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.age_leave)) }
        }
    }
}
