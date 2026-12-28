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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import red.elevated.phmobile.R
import red.elevated.phmobile.privacy.CustomDisguise
import red.elevated.phmobile.privacy.Disguise
import red.elevated.phmobile.privacy.HelperApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings → Privacy → App name and icon. Pick a built-in disguise (fills in its name), an icon from an icon pack or
 * an image, and type any name. A built-in icon with its own name switches the app-list entry; anything else is put
 * on a helper app that takes this app's place in the app list (see [HelperApp]).
 */
@Composable
internal fun AppNameAndIcon() {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val saved = remember { CustomDisguise.active(context) }
    val helper by HelperApp.status.collectAsState()
    // What the editor shows: a preset, or a picture from a pack/image.
    var preset by remember { mutableStateOf<Disguise?>(if (saved?.icon == null) Disguise.current(context) else null) }
    var bitmap by remember { mutableStateOf<CustomDisguise.Picture?>(saved?.icon) }
    var name by remember { mutableStateOf(saved?.name ?: resources.getString(Disguise.current(context).label)) }
    var status by remember { mutableStateOf<Int?>(null) } // a string resource
    var showPacks by remember { mutableStateOf(false) }
    val packs = produceState<List<CustomDisguise.IconPack>?>(null) { value = withContext(Dispatchers.IO) { CustomDisguise.iconPacks(context) } }.value

    // Any change to the name or icon clears the last result.
    fun edited() { status = null; HelperApp.status.value = HelperApp.Status.Idle }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            val bmp = withContext(Dispatchers.IO) { runCatching { CustomDisguise.imageBitmap(context, uri) }.getOrNull() }
            if (bmp == null) status = R.string.disguise_image_unreadable else { bitmap = CustomDisguise.Picture(bmp, true); preset = null; edited() }
        }
    }

    val trimmed = name.trim()
    // A built-in icon under its own name is one of the app's own entries; anything else needs the helper app.
    val needsHelper = preset == null || trimmed != resources.getString(preset!!.label)
    // The recent-apps card follows the new name once Android has installed or removed the helper app.
    LaunchedEffect(helper) {
        if (helper is HelperApp.Status.Done || helper is HelperApp.Status.Removed) (context as? Activity)?.let(Disguise::applyTaskDescription)
    }

    Text(stringResource(R.string.disguise_about),
        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        IconPreview(preset, bitmap, 64)
        OutlinedTextField(name, { name = it.take(40); edited() }, Modifier.weight(1f).padding(start = 16.dp),
            label = { Text(stringResource(R.string.disguise_name)) }, singleLine = true)
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Disguise.entries.forEach { d ->
            val selected = d == preset
            Column(
                Modifier.clip(MaterialTheme.shapes.medium).clickable {
                    preset = d; bitmap = null; name = resources.getString(d.label); edited()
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

    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedButton(onClick = { showPacks = true }, enabled = !packs.isNullOrEmpty()) {
            Icon(Icons.Default.Apps, null, Modifier.size(18.dp)); Text(stringResource(R.string.disguise_icon_pack), Modifier.padding(start = 8.dp))
        }
        OutlinedButton(onClick = { pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) {
            Icon(Icons.Default.Image, null, Modifier.size(18.dp)); Text(stringResource(R.string.disguise_image), Modifier.padding(start = 8.dp))
        }
    }
    if (packs != null && packs.isEmpty()) {
        Text(stringResource(R.string.disguise_icon_packs_none), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (needsHelper) {
        Text(stringResource(R.string.disguise_helper_about),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 12.dp))
    }

    Button(
        onClick = {
            if (trimmed.isEmpty()) { status = R.string.disguise_name_missing; return@Button }
            edited()
            if (!needsHelper) {
                CustomDisguise.clear(context)
                Disguise.apply(context, preset!!)
                (context as? Activity)?.let(Disguise::applyTaskDescription)
                status = if (HelperApp.installed(context)) {
                    HelperApp.remove(context)
                    R.string.disguise_done_confirm
                } else {
                    R.string.disguise_done
                }
                return@Button
            }
            val p = preset
            scope.launch {
                val icon = withContext(Dispatchers.Default) {
                    if (p != null) CustomDisguise.Picture(CustomDisguise.presetBitmap(context, p), true) else bitmap!!
                }
                HelperApp.apply(context, trimmed, icon)
            }
        },
        enabled = (preset != null || bitmap != null) && helper != HelperApp.Status.Working,
        modifier = Modifier.padding(top = 12.dp),
    ) { Text(stringResource(R.string.disguise_apply)) }
    val message = when (val h = helper) {
        HelperApp.Status.Idle -> status?.let { stringResource(it) }
        HelperApp.Status.Working -> stringResource(R.string.disguise_working)
        HelperApp.Status.Confirm -> stringResource(R.string.disguise_confirm)
        is HelperApp.Status.Done -> stringResource(R.string.disguise_done_helper, h.name)
        HelperApp.Status.Removed -> stringResource(R.string.disguise_done_removed)
        is HelperApp.Status.Failed -> stringResource(h.text, h.detail.orEmpty())
    }
    message?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }

    if (showPacks && !packs.isNullOrEmpty()) {
        IconPackDialog(packs, onDismiss = { showPacks = false }) { picture ->
            bitmap = picture; preset = null; edited(); showPacks = false
        }
    }
}

@Composable
private fun IconPreview(preset: Disguise?, bitmap: CustomDisguise.Picture?, sizeDp: Int) {
    when {
        // A whole icon layer: round like the built-in ones, showing the middle that launchers show.
        bitmap != null && bitmap.adaptive -> Image(remember(bitmap) { bitmap.visible().asImageBitmap() }, stringResource(R.string.disguise_icon), Modifier.size(sizeDp.dp).clip(CircleShape))
        bitmap != null -> Image(bitmap.bitmap.asImageBitmap(), stringResource(R.string.disguise_icon), Modifier.size(sizeDp.dp).clip(RoundedCornerShape(12.dp)))
        preset != null -> Box(Modifier.size(sizeDp.dp).clip(CircleShape).background(Color(preset.background))) {
            Image(painterResource(preset.foreground), stringResource(R.string.disguise_icon), Modifier.fillMaxSize())
        }
        else -> Box(Modifier.size(sizeDp.dp))
    }
}

/** Pick a pack (if there are several), then one of its icons. */
@Composable
private fun IconPackDialog(packs: List<CustomDisguise.IconPack>, onDismiss: () -> Unit, onPick: (CustomDisguise.Picture) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pack by remember { mutableStateOf(packs.singleOrNull()) }
    var query by remember { mutableStateOf("") }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ if (pack != null && packs.size > 1) pack = null else onDismiss() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.common_back))
                    }
                    Text(pack?.label ?: stringResource(R.string.disguise_icon_packs), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
                    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.disguise_icon_search)) }, singleLine = true)
                    when {
                        all == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                        all.isEmpty() -> Text(stringResource(R.string.disguise_icon_pack_empty), Modifier.padding(16.dp))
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
                                                withContext(Dispatchers.IO) { CustomDisguise.packPicture(context, p.pkg, drawable) }?.let(onPick)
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
