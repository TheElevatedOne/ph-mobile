package red.elevated.phmobile.cast

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.CastConnected
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import red.elevated.phmobile.R
import red.elevated.phmobile.ui.theme.accentBorder
import red.elevated.phmobile.ui.theme.accentButtonColors
import kotlin.math.roundToInt

/**
 * The list of devices, and the controls for the one that is connected. Devices are only searched for while this is on
 * the screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CastSheet(cast: CastManager, onDismiss: () -> Unit) {
    val connection by cast.connection.collectAsState()
    val notice by cast.notice.collectAsState()
    val memory by cast.memory.state.collectAsState()
    // What went wrong some time ago is no news when the sheet is opened; turning the screen does not count as opening it.
    var isNew by rememberSaveable { mutableStateOf(true) }
    var chosenHere by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (isNew) cast.clearNotice(); isNew = false }
    val step = connection?.step
    // The video plays over there: the sheet has done its work.
    LaunchedEffect(step) { if (chosenHere && step == CastManager.Step.CONNECTED) onDismiss() }

    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.cast_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Beside)
            notice?.let {
                Text(it.text(LocalContext.current), color = MaterialTheme.colorScheme.error, modifier = Beside.semantics { liveRegion = LiveRegionMode.Polite })
            }
            when (val c = connection) {
                null -> DeviceFinder(cast, onPick = { chosenHere = true }) {
                    AddressField(memory.address) { text -> chosenHere = true; cast.memory.setAddress(text); cast.connectTo(text) }
                }
                else -> if (c.step == CastManager.Step.CONNECTING) Connecting(c, cast::disconnect) else Connected(cast, c, onStop = onDismiss)
            }
        }
    }
}

/** Everything keeps this distance to the edge; the rows of the list can be touched up to the edge. */
private val EDGE = 16.dp
private val Beside = Modifier.padding(horizontal = EDGE)
/** For buttons without a border, so that their text lines up with the rest. */
private val BesideText = Modifier.padding(horizontal = 4.dp)
/** The part of a bar that is not filled; the theme's own colour for it cannot be seen on a dark sheet. */
private val emptyTrack: Color @Composable get() = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)

// ---- nothing is connected ----

/**
 * Searches while it is on the screen and lists what it finds; before that it asks for the permission Android 17 wants.
 * With [onPick], which is told when the user picks one, a tap connects to a device; without it the list only shows them.
 * [help]: says what to look at when nothing is found. [below] comes after the list, once the search is allowed.
 */
@Composable
internal fun DeviceFinder(cast: CastManager, edge: Dp = EDGE, help: Boolean = true, onPick: (() -> Unit)?, below: @Composable () -> Unit = {}) {
    var allowed by remember { mutableStateOf(cast.isNetworkAllowed) }
    LifecycleStartEffect(allowed) {
        allowed = cast.isNetworkAllowed // it may have been changed in Android's settings meanwhile
        if (allowed) cast.startSearch()
        onStopOrDispose { cast.stopSearch() }
    }
    val beside = Modifier.padding(horizontal = edge)
    if (!allowed) {
        Permission(beside, onAllowed = { allowed = true }, onPick = if (onPick != null && cast.canPickWithAndroid) ({ onPick(); cast.pickWithAndroid() }) else null)
        return
    }
    val found by cast.devices.collectAsState()
    val memory by cast.memory.state.collectAsState()
    val last = memory.device?.id
    val devices = remember(found, last) { found.sortedBy { it.id != last } } // the one used last comes first, the others stay as they are
    // Most devices answer within two seconds. When nobody has after ten, waiting longer does not help.
    var isLate by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { delay(10_000); isLate = true }
    Column(beside, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(if (devices.isEmpty()) R.string.cast_none else R.string.cast_searching), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val searching = stringResource(R.string.cast_searching)
        LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = searching }, trackColor = emptyTrack)
    }
    Column {
        devices.forEach { d ->
            key(d.id) {
                val kind = kindOf(d)
                DeviceRow(d, if (d.id == last) stringResource(R.string.cast_kind_and_model, kind, stringResource(R.string.cast_last)) else kind, edge, onClick = onPick?.let { { it(); cast.connect(d) } })
            }
        }
    }
    if (help && devices.isEmpty() && isLate) CastHelp(beside)
    below()
}

/** What to look at when the search finds nothing. */
@Composable
internal fun CastHelp(modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(stringResource(R.string.cast_help_title), style = MaterialTheme.typography.titleSmall)
        listOf(R.string.cast_help_wifi, R.string.cast_help_restart, R.string.cast_help_dlna, R.string.cast_help_vpn, R.string.cast_help_address).forEach {
            Row {
                Text("•", Modifier.padding(end = 8.dp), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(it), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/** "Chromecast · Google TV Streamer" */
@Composable
private fun kindOf(device: CastDevice): String {
    val kind = stringResource(device.kind.label)
    return device.model?.let { stringResource(R.string.cast_kind_and_model, kind, it) } ?: kind
}

@Composable
private fun DeviceRow(device: CastDevice, line: String, edge: Dp = EDGE, trailing: @Composable (() -> Unit)? = null, onClick: (() -> Unit)? = null) =
    DeviceRow(device.kind, device.name, line, edge, trailing, onClick)

@Composable
internal fun DeviceRow(kind: DeviceKind, name: String, line: String, edge: Dp = EDGE, trailing: @Composable (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).heightIn(min = 64.dp).padding(horizontal = edge, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(if (kind == DeviceKind.CHROMECAST) Icons.Default.Cast else Icons.Default.Tv, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(line, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing?.invoke()
    }
}

/** For networks that keep devices from finding each other. */
@Composable
private fun AddressField(last: String, onConnect: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(last.isNotEmpty()) }
    if (!open) {
        TextButton(onClick = { open = true }, modifier = BesideText) { Text(stringResource(R.string.cast_enter_address)) }
        return
    }
    var text by rememberSaveable { mutableStateOf(last) }
    fun connect() { if (text.isNotBlank()) onConnect(text.trim()) }
    OutlinedTextField(
        text, { text = it.take(200) }, modifier = Beside.fillMaxWidth(), singleLine = true,
        label = { Text(stringResource(R.string.cast_address)) }, supportingText = { Text(stringResource(R.string.cast_address_help)) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
        keyboardActions = KeyboardActions(onGo = { connect() }),
    )
    Button(border = accentBorder(), colors = accentButtonColors(), enabled = text.isNotBlank(), onClick = ::connect, modifier = Beside) { Text(stringResource(R.string.cast_connect)) }
}

/** Android 17 and later. The reason comes first, Android's own question after it. */
@Composable
private fun Permission(modifier: Modifier, onAllowed: () -> Unit, onPick: (() -> Unit)?) {
    val context = LocalContext.current
    var denied by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { yes -> if (yes) onAllowed() else denied = true }
    Text(stringResource(if (denied) R.string.cast_permission_denied else R.string.cast_permission_text), modifier)
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (denied) {
            // Android does not ask a third time, so from here on only its settings help.
            Button(border = accentBorder(), colors = accentButtonColors(), onClick = {
                runCatching { context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))) }
            }) { Text(stringResource(R.string.cast_permission_settings)) }
        } else {
            Button(border = accentBorder(), colors = accentButtonColors(), onClick = { ask.launch(CastManager.PERMISSION) }) { Text(stringResource(R.string.cast_permission_allow)) }
        }
        if (onPick != null) TextButton(onClick = onPick) { Text(stringResource(R.string.cast_permission_pick)) }
    }
}

// ---- a device was chosen ----

@Composable
private fun Connecting(connection: CastManager.Connection, onCancel: () -> Unit) {
    DeviceRow(connection.device, stringResource(R.string.cast_connecting), trailing = { CircularProgressIndicator(Modifier.size(24.dp)) })
    if (connection.askingThere) Text(stringResource(R.string.cast_allow_there), modifier = Beside.semantics { liveRegion = LiveRegionMode.Polite })
    TextButton(onClick = onCancel, modifier = BesideText) { Text(stringResource(R.string.cast_cancel)) }
}

@Composable
internal fun Connected(cast: CastManager, connection: CastManager.Connection, edge: Dp = EDGE, onStop: () -> Unit = {}) {
    val beside = Modifier.padding(horizontal = edge)
    val remote by cast.remote.collectAsState()
    val lost = connection.step == CastManager.Step.RECONNECTING
    DeviceRow(
        connection.device, stringResource(if (lost) R.string.cast_connecting_again else R.string.cast_connected), edge,
        trailing = if (lost) ({ CircularProgressIndicator(Modifier.size(24.dp)) }) else null,
    )
    if (connection.askingThere) Text(stringResource(R.string.cast_allow_there), modifier = beside.semantics { liveRegion = LiveRegionMode.Polite })
    remote.volume?.let { volume ->
        // The button is 12 dp wider than its icon on each side.
        Row(Modifier.padding(start = (edge - 12.dp).coerceAtLeast(0.dp), end = edge), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { cast.setDeviceMuted(!remote.deviceMuted) }) {
                Icon(
                    if (remote.deviceMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    stringResource(if (remote.deviceMuted) R.string.cast_unmute else R.string.cast_mute),
                )
            }
            val label = stringResource(R.string.cast_volume)
            Slider(
                volume.toFloat(), { cast.setVolume(it.roundToInt()) }, valueRange = 0f..100f, colors = SliderDefaults.colors(inactiveTrackColor = emptyTrack),
                modifier = Modifier.weight(1f).semantics { contentDescription = label },
            )
        }
    }
    Button(border = accentBorder(), colors = accentButtonColors(), onClick = { cast.disconnect(); onStop() }, modifier = beside) { Text(stringResource(R.string.cast_stop)) }
}

// ---- in the player and the settings ----

/** Opens the list of devices; filled while one is connected. */
@Composable
fun CastButton(cast: CastManager, tint: Color = Color.White, onClick: () -> Unit) {
    val connection by cast.connection.collectAsState()
    val connected = connection?.let { it.step != CastManager.Step.CONNECTING } == true
    IconButton(onClick = onClick) { Icon(if (connected) Icons.Default.CastConnected else Icons.Default.Cast, stringResource(R.string.cast_title), tint = tint) }
}

/** The device the video plays on, or null while the phone plays by itself (also while it still connects). */
@Composable
fun CastManager.playingOn(): CastDevice? = connection.collectAsState().value?.takeIf { it.step != CastManager.Step.CONNECTING }?.device

/** "Playing on Living room", or that the connection is being repaired; null while the phone plays by itself. */
@Composable
fun CastManager.placeText(): String? {
    val c = connection.collectAsState().value?.takeIf { it.step != CastManager.Step.CONNECTING } ?: return null
    return if (c.step == CastManager.Step.RECONNECTING) stringResource(R.string.cast_connecting_again) else stringResource(R.string.cast_playing_on, c.device.name)
}

/**
 * Takes the place of the picture on the phone while the video plays somewhere else: its [thumbnail], darkened, with a
 * [sign] and the [words] where it plays.
 */
@Composable
fun CastOverlay(cast: CastManager, thumbnail: Any?, sign: Boolean, words: Boolean, modifier: Modifier = Modifier) {
    val text = cast.placeText() ?: return
    Box(modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        AsyncImage(thumbnail, null, contentScale = ContentScale.Fit, alpha = 0.5f, modifier = Modifier.fillMaxSize())
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (sign) Icon(Icons.Default.CastConnected, if (words) null else text, tint = Color.White, modifier = Modifier.size(if (words) 40.dp else 24.dp))
            if (words) Text(text, color = Color.White, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Asked before "Stream to a device" is turned on in the settings. */
@Composable
fun CastConfirmDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) = AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.cast_confirm_title)) },
    text = { Text(stringResource(R.string.cast_confirm_text, stringResource(R.string.cast_neutral_title)), Modifier.verticalScroll(rememberScrollState())) },
    confirmButton = { TextButton(onClick = onConfirm) { Text(stringResource(R.string.cast_confirm_yes)) } },
    dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cast_cancel)) } },
)
