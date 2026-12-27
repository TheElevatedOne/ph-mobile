package red.elevated.phmobile.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import red.elevated.phmobile.R

/** Hue (0–360), saturation and lightness (0–1) of a colour. */
fun Color.toHsl(): FloatArray {
    val r = red; val g = green; val b = blue
    val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
    val l = (mx + mn) / 2f
    if (mx == mn) return floatArrayOf(0f, 0f, l)
    val d = mx - mn
    val s = if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
    val h = when (mx) {
        r -> (g - b) / d + (if (g < b) 6f else 0f)
        g -> (b - r) / d + 2f
        else -> (r - g) / d + 4f
    } * 60f
    return floatArrayOf(h, s, l)
}

/**
 * HSL colour editor: hue around the wheel, saturation from the centre out, lightness on the slider, plus a hex field.
 * [onPick] gets an opaque ARGB value.
 */
@Composable
fun ColorWheelDialog(initial: Long, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val start = remember { Color(initial.toULong().toLong() and 0xFFFFFFFFL).toHsl() }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var sat by remember { mutableFloatStateOf(start[1]) }
    var light by remember { mutableFloatStateOf(start[2]) }
    val color = Color.hsl(hue.mod(360f), sat.coerceIn(0f, 1f), light.coerceIn(0f, 1f))
    var hex by remember { mutableStateOf(hexOf(color)) }
    var editingHex by remember { mutableStateOf(false) }
    if (!editingHex) hex = hexOf(color)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.color_editor)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Wheel(hue, sat, Modifier.fillMaxWidth().aspectRatio(1f)) { h, s -> hue = h; sat = s; editingHex = false }
                Text(stringResource(R.string.color_lightness), style = MaterialTheme.typography.labelMedium, modifier = Modifier.fillMaxWidth())
                val lightness = stringResource(R.string.color_lightness)
                LeftToRight { Box(Modifier.fillMaxWidth().height(36.dp), contentAlignment = Alignment.Center) {
                    // Track: black → the hue at full saturation → white.
                    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(
                        Brush.horizontalGradient(listOf(Color.Black, Color.hsl(hue.mod(360f), sat.coerceIn(0f, 1f), 0.5f), Color.White))))
                    Slider(value = light, onValueChange = { light = it; editingHex = false }, valueRange = 0f..1f,
                        colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = Color.Transparent, inactiveTrackColor = Color.Transparent),
                        modifier = Modifier.fillMaxWidth().semantics { contentDescription = lightness })
                } }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.width(72.dp).height(48.dp).clip(RoundedCornerShape(8.dp)).background(color)
                        .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp)))
                    OutlinedTextField(
                        value = hex, singleLine = true, label = { Text(stringResource(R.string.color_hex)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        onValueChange = { v ->
                            editingHex = true
                            hex = v.take(7)
                            parseHex(hex)?.toHsl()?.let { hue = it[0]; sat = it[1]; light = it[2] }
                        },
                        modifier = Modifier.width(140.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(color.toArgb().toLong() and 0xFFFFFFFFL or 0xFF000000L) }) { Text(stringResource(R.string.color_use)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) } },
    )
}

@Composable
private fun Wheel(hue: Float, sat: Float, modifier: Modifier, onChange: (Float, Float) -> Unit) {
    val hues = remember { (0..12).map { Color.hsl((it * 30f).mod(360f), 1f, 0.5f) } }
    fun pick(p: Offset, w: Float, h: Float) {
        val r = min(w, h) / 2f
        val dx = p.x - w / 2f; val dy = p.y - h / 2f
        val angle = Math.toDegrees(atan2(dy, dx).toDouble()).toFloat().let { if (it < 0) it + 360f else it }
        onChange(angle, (hypot(dx, dy) / r).coerceIn(0f, 1f))
    }
    val name = stringResource(R.string.color_wheel)
    Canvas(modifier
        .semantics { contentDescription = name }
        .pointerInput(Unit) { detectTapGestures { pick(it, size.width.toFloat(), size.height.toFloat()) } }
        .pointerInput(Unit) { detectDragGestures { change, _ -> pick(change.position, size.width.toFloat(), size.height.toFloat()) } },
    ) {
        val r = size.minDimension / 2f
        drawCircle(Brush.sweepGradient(hues, center), r, center)
        // Grey (no saturation) in the middle, fading out towards the rim.
        drawCircle(Brush.radialGradient(listOf(Color(0xFF808080), Color(0x00808080)), center, r), r, center)
        val rad = Math.toRadians(hue.toDouble())
        val p = Offset(center.x + (cos(rad) * sat * r).toFloat(), center.y + (sin(rad) * sat * r).toFloat())
        drawCircle(Color.Black, 11.dp.toPx(), p, style = Stroke(4.dp.toPx()))
        drawCircle(Color.White, 11.dp.toPx(), p, style = Stroke(2.dp.toPx()))
    }
}

private fun hexOf(c: Color) = "#%06X".format(c.toArgb() and 0xFFFFFF)

private fun parseHex(s: String): Color? {
    val h = s.trim().removePrefix("#")
    if (h.length != 6) return null
    return h.toLongOrNull(16)?.let { Color(0xFF000000 or it) }
}

/** A saved colour: a rounded rectangle, outlined when it is the current accent. */
@Composable
fun ColorSwatch(argb: Long, selected: Boolean, label: String, modifier: Modifier = Modifier) {
    val name = if (selected) stringResource(R.string.color_selected, label) else label
    Box(
        modifier.size(width = 56.dp, height = 40.dp).clip(RoundedCornerShape(8.dp))
            .background(Color(argb.toULong().toLong() and 0xFFFFFFFFL))
            .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .semantics { contentDescription = name },
    )
}
