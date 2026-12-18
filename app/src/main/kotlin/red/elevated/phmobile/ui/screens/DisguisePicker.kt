package red.elevated.phmobile.ui.screens

import android.app.Activity
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import red.elevated.phmobile.privacy.CustomDisguise
import red.elevated.phmobile.privacy.Disguise
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings → Privacy → App name and icon. Pick a built-in disguise (fills in its name), an icon from an icon pack or
 * an image, and type any name. A built-in icon with its own name switches the app-list entry; anything else becomes
 * a home-screen shortcut (see [CustomDisguise]).
 */
@Composable
internal fun AppNameAndIcon() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = remember { CustomDisguise.active(context) }
    // With a custom shortcut, the app list should not show the real name either: default to the calculator.
    var listEntry by remember { mutableStateOf(Disguise.current(context).takeIf { it != Disguise.NONE } ?: Disguise.CALCULATOR) }
    // What the editor shows: a preset, or a bitmap from a pack/image.
    var preset by remember { mutableStateOf<Disguise?>(if (saved?.icon == null) Disguise.current(context) else null) }
    var bitmap by remember { mutableStateOf<Bitmap?>(saved?.icon) }
    var name by remember { mutableStateOf(saved?.name ?: context.getString(Disguise.current(context).label)) }
    var status by remember { mutableStateOf<String?>(null) }
    var showPacks by remember { mutableStateOf(false) }
    val packs = produceState<List<CustomDisguise.IconPack>?>(null) { value = withContext(Dispatchers.IO) { CustomDisguise.iconPacks(context) } }.value

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val bmp = withContext(Dispatchers.IO) { runCatching { CustomDisguise.imageBitmap(context, uri) }.getOrNull() }
            if (bmp == null) status = "That image couldn't be opened." else { bitmap = bmp; preset = null; status = null }
        }
    }

    val trimmed = name.trim()
    // A built-in icon under its own name needs no shortcut: the app-list entry itself changes.
    val needsShortcut = preset == null || trimmed != context.getString(preset!!.label)

    Text("Show the app under another name and icon. Tap a built-in icon, or use one from an icon pack or your own image, then type any name.",
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconPreview(preset, bitmap, 64)
        OutlinedTextField(name, { name = it.take(40); status = null }, Modifier.weight(1f).padding(start = 16.dp),
            label = { Text("App name") }, singleLine = true)
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Disguise.entries.forEach { d ->
            val selected = d == preset
            Column(
                Modifier.clip(MaterialTheme.shapes.medium).clickable {
                    preset = d; bitmap = null; name = context.getString(d.label); status = null
                }.padding(6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(56.dp).clip(CircleShape).background(Color(d.background))
                    .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)) {
                    Image(painterResource(d.foreground), null, Modifier.fillMaxSize())
                    if (selected) Icon(Icons.Default.Check, null, Modifier.align(Alignment.BottomEnd).size(18.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onSurface), tint = MaterialTheme.colorScheme.surface)
                }
                Text(stringResource(d.label), style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(top = 4.dp))
            }
        }
    }

    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { showPacks = true }, enabled = !packs.isNullOrEmpty()) {
            Icon(Icons.Default.Apps, null, Modifier.size(18.dp)); Text("Icon pack", Modifier.padding(start = 8.dp))
        }
        OutlinedButton(onClick = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
            Icon(Icons.Default.Image, null, Modifier.size(18.dp)); Text("Image", Modifier.padding(start = 8.dp))
        }
    }
    if (packs != null && packs.isEmpty()) {
        Text("No icon packs installed.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (needsShortcut) {
        Text("Android only lets an app list itself under the built-in names, so your name and icon go on a home-screen shortcut. The app list shows:",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Disguise.entries.forEach { d ->
                FilterChip(d == listEntry, { listEntry = d }, label = { Text(stringResource(d.label)) })
            }
        }
    }

    Button(
        onClick = {
            if (trimmed.isEmpty()) { status = "Type a name first."; return@Button }
            if (!needsShortcut) {
                CustomDisguise.clear(context)
                Disguise.apply(context, preset!!)
                listEntry = preset!!
                (context as? Activity)?.let(Disguise::applyTaskDescription)
                status = "Done. Some launchers take a moment to update. A home-screen shortcut to the app may disappear; add it again from the app list."
                return@Button
            }
            if (!CustomDisguise.isSupported(context)) { status = "This launcher doesn't accept shortcuts from apps."; return@Button }
            val p = preset
            scope.launch {
                val (icon, adaptive) = withContext(Dispatchers.Default) {
                    if (p != null) CustomDisguise.presetBitmap(context, p) to true else bitmap!! to false
                }
                val outcome = CustomDisguise.apply(context, trimmed, icon, adaptive, listEntry)
                (context as? Activity)?.let(Disguise::applyTaskDescription)
                status = when (outcome) {
                    CustomDisguise.Outcome.REFUSED -> "The launcher refused the shortcut."
                    CustomDisguise.Outcome.UPDATED -> "Updated the shortcut on your home screen."
                    CustomDisguise.Outcome.ASKED -> "Confirm adding it to your home screen. If nothing appears, allow \"Home screen shortcuts\" for this app in App info → Permissions (on Xiaomi: Other permissions), then tap Apply again."
                }
            }
        },
        enabled = preset != null || bitmap != null,
        modifier = Modifier.padding(top = 12.dp),
    ) { Text("Apply") }
    status?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }

    if (showPacks && !packs.isNullOrEmpty()) {
        IconPackDialog(packs, onDismiss = { showPacks = false }) { bmp ->
            bitmap = bmp; preset = null; status = null; showPacks = false
        }
    }
}

@Composable
private fun IconPreview(preset: Disguise?, bitmap: Bitmap?, sizeDp: Int) {
    when {
        bitmap != null -> Image(bitmap.asImageBitmap(), "Icon", Modifier.size(sizeDp.dp).clip(RoundedCornerShape(12.dp)))
        preset != null -> Box(Modifier.size(sizeDp.dp).clip(CircleShape).background(Color(preset.background))) {
            Image(painterResource(preset.foreground), "Icon", Modifier.fillMaxSize())
        }
        else -> Box(Modifier.size(sizeDp.dp))
    }
}

/** Pick a pack (if there are several), then one of its icons. */
@Composable
private fun IconPackDialog(packs: List<CustomDisguise.IconPack>, onDismiss: () -> Unit, onPick: (Bitmap) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pack by remember { mutableStateOf(packs.singleOrNull()) }
    var query by remember { mutableStateOf("") }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ if (pack != null && packs.size > 1) pack = null else onDismiss() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                    Text(pack?.label ?: "Icon packs", style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val p = pack
                if (p == null) {
                    LazyColumn {
                        items(packs, key = { it.pkg }) { ip ->
                            Row(Modifier.fillMaxWidth().clickable { pack = ip }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                val icon = produceState<Bitmap?>(null, ip.pkg) {
                                    value = withContext(Dispatchers.IO) {
                                        runCatching { CustomDisguise.drawableBitmap(context.packageManager.getApplicationIcon(ip.pkg), 96) }.getOrNull()
                                    }
                                }.value
                                Box(Modifier.size(40.dp)) { icon?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) } }
                                Text(ip.label, Modifier.padding(start = 16.dp))
                            }
                        }
                    }
                } else {
                    val all = produceState<List<String>?>(null, p.pkg) {
                        value = withContext(Dispatchers.IO) { runCatching { CustomDisguise.packIcons(context, p.pkg) }.getOrDefault(emptyList()) }
                    }.value
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text("Search icons") }, singleLine = true)
                    when {
                        all == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        all.isEmpty() -> Text("This pack doesn't list its icons.", Modifier.padding(16.dp))
                        else -> {
                            val q = query.trim().lowercase().replace(' ', '_')
                            val shown = remember(all, q) { if (q.isEmpty()) all else all.filter { q in it.lowercase() } }
                            LazyVerticalGrid(GridCells.Adaptive(72.dp), Modifier.fillMaxSize().padding(top = 8.dp)) {
                                items(shown, key = { it }) { drawable ->
                                    val icon = produceState<Bitmap?>(null, p.pkg, drawable) {
                                        value = withContext(Dispatchers.IO) { CustomDisguise.packIcon(context, p.pkg, drawable, 144) }
                                    }.value
                                    Column(
                                        Modifier.clip(MaterialTheme.shapes.small).clickable {
                                            scope.launch {
                                                withContext(Dispatchers.IO) { CustomDisguise.packIcon(context, p.pkg, drawable) }?.let(onPick)
                                            }
                                        }.padding(6.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Box(Modifier.size(52.dp)) { icon?.let { Image(it.asImageBitmap(), drawable, Modifier.fillMaxSize()) } }
                                        Text(CustomDisguise.prettyName(drawable), style = MaterialTheme.typography.labelSmall, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis, modifier = Modifier.height(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
