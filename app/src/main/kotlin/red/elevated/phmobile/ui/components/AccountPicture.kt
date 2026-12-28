package red.elevated.phmobile.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import red.elevated.phmobile.R
import red.elevated.phmobile.container
import red.elevated.phmobile.data.AccountKey
import red.elevated.phmobile.data.AccountLook
import red.elevated.phmobile.data.AccountPictures
import red.elevated.phmobile.data.AppLog
import red.elevated.phmobile.data.accountPictures
import red.elevated.phmobile.ui.theme.accentBorder
import red.elevated.phmobile.ui.theme.accentButtonColors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * One of the user's own accounts as a circle: the picture or colour chosen in the app, else [siteImage] (accounts that
 * upload have a picture on the site), else the initials on the account's first colour. For other people's names there is
 * [InitialAvatar].
 */
@Composable
fun AccountPicture(username: String, size: Dp, modifier: Modifier = Modifier, siteImage: String? = null) {
    val looks by LocalContext.current.accountPictures.looks.collectAsState()
    val look = looks[remember(username) { AccountKey.of(username) }] ?: AccountLook()
    AccountPicture(username, look, size, modifier, siteImage)
}

@Composable
private fun AccountPicture(username: String, look: AccountLook, size: Dp, modifier: Modifier, siteImage: String?) {
    val context = LocalContext.current
    val background = Color(look.color ?: AccountPictures.defaultColor(username))
    Box(modifier.size(size).clip(CircleShape).background(background), contentAlignment = Alignment.Center) {
        val file = look.picture
        when {
            file != null -> {
                val request = remember(file, look.version) { ImageRequest.Builder(context).data(file).memoryCacheKey("account-picture ${file.name} ${look.version}").build() }
                AsyncImage(request, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            siteImage != null && look.color == null -> AsyncImage(siteImage, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else -> Text(
                remember(username) { AccountPictures.initials(username) },
                color = if (background.luminance() > 0.4f) Color(0xFF1A1A1A) else Color.White,
                // Belongs to the circle, not to the text around it: it doesn't grow with the phone's font size.
                fontSize = with(LocalDensity.current) { (size * 0.42f).toSp() }, lineHeight = with(LocalDensity.current) { (size * 0.5f).toSp() }, fontWeight = FontWeight.Medium, maxLines = 1,
            )
        }
    }
}

/** Changes how an account looks in the app: a picture from the phone, moved and zoomed under a circle, or a colour. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AccountPictureSheet(username: String, onDismiss: () -> Unit, siteImage: String? = null) {
    val context = LocalContext.current
    val c = context.container
    val pictures = context.accountPictures
    val looks by pictures.looks.collectAsState()
    val look = looks[remember(username) { AccountKey.of(username) }] ?: AccountLook()
    val scope = rememberCoroutineScope()
    var crop by remember { mutableStateOf<Bitmap?>(null) }
    var ownColor by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { crop = openPicture(context, uri); failed = crop == null }
    }
    // Written even if the sheet is closed right after the tap.
    fun save(block: AccountPictures.() -> Unit) = c.userAction { withContext(Dispatchers.IO) { runCatching { pictures.block() }.onFailure { AppLog.w("account", "picture not saved", it) } } }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = MaterialTheme.colorScheme.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).navigationBarsPadding().padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.account_picture_title, username), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            AccountPicture(username, look, 96.dp, Modifier.padding(vertical = 4.dp), siteImage)
            Text(stringResource(R.string.account_picture_hint), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Button(
                onClick = { pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                border = accentBorder(), colors = accentButtonColors(), modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(if (look.picture == null) R.string.account_picture_choose else R.string.account_picture_replace)) }
            if (failed) Text(stringResource(R.string.account_picture_error), color = MaterialTheme.colorScheme.error)
            if (look.picture != null) OutlinedButton(onClick = { save { remove(username) } }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.account_picture_remove)) }

            Text(stringResource(R.string.account_picture_color), style = MaterialTheme.typography.titleSmall, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            val shown = if (look.picture == null) look.color ?: AccountPictures.defaultColor(username) else null
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                AccountPictures.COLORS.forEachIndexed { i, color ->
                    ColorCircle(Color(color), color == shown, stringResource(R.string.account_picture_color_n, i + 1)) { save { setColor(username, color) } }
                }
                val own = shown?.takeIf { it !in AccountPictures.COLORS }
                ColorCircle(own?.let { Color(it) }, own != null, stringResource(R.string.account_picture_color_own)) { ownColor = true }
            }
            if (look.color != null) TextButton(onClick = { save { remove(username) } }) { Text(stringResource(R.string.account_picture_color_reset)) }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text(stringResource(R.string.account_picture_done)) }
        }
    }

    if (ownColor) ColorWheelDialog(look.color ?: AccountPictures.defaultColor(username), onDismiss = { ownColor = false }) { color ->
        ownColor = false
        save { setColor(username, color) }
    }
    crop?.let { bitmap ->
        CropDialog(bitmap, onDismiss = { crop = null }) { frame ->
            crop = null
            save { setPicture(username, cut(bitmap, frame)) }
        }
    }
}

/** [color] null: the circle for choosing one's own. */
@Composable
private fun ColorCircle(color: Color?, selected: Boolean, label: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(role = Role.RadioButton, onClick = onClick).semantics { contentDescription = label; this.selected = selected }.padding(4.dp)
            .clip(CircleShape).background(color ?: MaterialTheme.colorScheme.surfaceContainerHighest)
            .then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        if (color == null) Icon(Icons.Default.Colorize, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        else if (selected) Icon(Icons.Default.Check, null, tint = if (color.luminance() > 0.4f) Color.Black else Color.White)
    }
}

/**
 * How a picture lies under the round window it is cut out with. Lengths are in sides of the window; [x] and [y] move the
 * picture's middle away from the window's. The picture always covers the window.
 */
data class CropFrame(val width: Int, val height: Int, val zoom: Float = 1f, val x: Float = 0f, val y: Float = 0f) {
    /** Size of the whole picture. */
    val shownWidth: Float get() = width.toFloat() / min(width, height) * zoom
    val shownHeight: Float get() = height.toFloat() / min(width, height) * zoom

    fun moved(dx: Float, dy: Float): CropFrame = copy(x = x + dx, y = y + dy).inside()

    /** Zooms to [to] and keeps what lies at ([atX], [atY]), measured from the window's middle, where it is. */
    fun zoomed(to: Float, atX: Float = 0f, atY: Float = 0f): CropFrame {
        val z = to.coerceIn(1f, MAX_ZOOM)
        val by = z / zoom
        return copy(zoom = z, x = atX + (x - atX) * by, y = atY + (y - atY) * by).inside()
    }

    private fun inside(): CropFrame {
        val restX = max(0f, (shownWidth - 1) / 2)
        val restY = max(0f, (shownHeight - 1) / 2)
        return copy(x = x.coerceIn(-restX, restX), y = y.coerceIn(-restY, restY))
    }

    /** The part of the picture inside the window, in its pixels: left, top and side of a square. */
    fun cut(): Triple<Int, Int, Int> {
        val pixels = min(width, height) / zoom
        val side = pixels.roundToInt().coerceIn(1, min(width, height))
        val left = (width / 2f - (x + 0.5f) * pixels).roundToInt().coerceIn(0, width - side)
        val top = (height / 2f - (y + 0.5f) * pixels).roundToInt().coerceIn(0, height - side)
        return Triple(left, top, side)
    }

    companion object {
        const val MAX_ZOOM = 6f
    }
}

@Composable
private fun CropDialog(bitmap: Bitmap, onDismiss: () -> Unit, onUse: (CropFrame) -> Unit) {
    var frame by remember(bitmap) { mutableStateOf(CropFrame(bitmap.width, bitmap.height)) }
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val zoomLabel = stringResource(R.string.account_picture_zoom)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
                // Turned sideways, the picture leaves room for the slider and the buttons.
                val side = minOf(maxWidth, maxHeight * 0.6f, 420.dp)
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                ) {
                    Text(stringResource(R.string.account_picture_crop), style = MaterialTheme.typography.titleLarge)
                    Text(stringResource(R.string.account_picture_crop_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                    CropArea(image, frame, Modifier.size(side)) { zoom, at, by -> frame = frame.zoomed(frame.zoom * zoom, at.x, at.y).moved(by.x, by.y) }
                    Slider(
                        value = frame.zoom, onValueChange = { frame = frame.zoomed(it) }, valueRange = 1f..CropFrame.MAX_ZOOM,
                        modifier = Modifier.widthIn(max = 420.dp).semantics { contentDescription = zoomLabel },
                    )
                    FlowRow(Modifier.widthIn(max = 420.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        TextButton(onClick = onDismiss) { Text(stringResource(R.string.account_picture_cancel)) }
                        Button(onClick = { onUse(frame) }, border = accentBorder(), colors = accentButtonColors()) { Text(stringResource(R.string.account_picture_use)) }
                    }
                }
            }
        }
    }
}

/** The picture under the round window. [onGesture]: the change of the zoom, where, and how far the fingers moved, in sides of the window. */
@Composable
private fun CropArea(image: ImageBitmap, frame: CropFrame, modifier: Modifier, onGesture: (zoom: Float, at: Offset, by: Offset) -> Unit) {
    val shade = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f)
    val line = MaterialTheme.colorScheme.onSurface
    val gesture by rememberUpdatedState(onGesture)
    Canvas(
        modifier.clipToBounds().pointerInput(Unit) {
            detectTransformGestures { centre, pan, zoom, _ ->
                val side = size.width * WINDOW
                gesture(zoom, (centre - Offset(size.width / 2f, size.height / 2f)) / side, pan / side)
            }
        },
    ) {
        val side = size.width * WINDOW
        val w = frame.shownWidth * side
        val h = frame.shownHeight * side
        val left = size.width / 2 + frame.x * side - w / 2
        val top = size.height / 2 + frame.y * side - h / 2
        drawImage(image, dstOffset = IntOffset(left.roundToInt(), top.roundToInt()), dstSize = IntSize(w.roundToInt(), h.roundToInt()), filterQuality = FilterQuality.Medium)
        val hole = Path().apply { addOval(Rect(Offset((size.width - side) / 2, (size.height - side) / 2), Size(side, side))) }
        clipPath(hole, ClipOp.Difference) { drawRect(shade) }
        drawPath(hole, line, style = Stroke(2.dp.toPx()))
    }
}

/** The window's part of the crop area; the rest shows what is cut off. */
private const val WINDOW = 0.86f

/** Large photos are read smaller: more than the crop screen can show helps nobody and may not fit into memory. */
private suspend fun openPicture(context: Context, uri: Uri): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE // cut() draws from it
            val scale = MAX_SIDE.toFloat() / max(info.size.width, info.size.height)
            if (scale < 1f) decoder.setTargetSize(max(1, (info.size.width * scale).roundToInt()), max(1, (info.size.height * scale).roundToInt()))
        }
    }.onFailure { AppLog.w("account", "picture not opened", it) }.getOrNull()
}

private const val MAX_SIDE = 2048

private fun cut(bitmap: Bitmap, frame: CropFrame): Bitmap {
    val (left, top, side) = frame.cut()
    val out = Bitmap.createBitmap(AccountPictures.PICTURE_PX, AccountPictures.PICTURE_PX, Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(out).drawBitmap(
        bitmap, android.graphics.Rect(left, top, left + side, top + side), android.graphics.Rect(0, 0, out.width, out.height),
        android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG),
    )
    return out
}
