package red.elevated.phmobile.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.sin
import red.elevated.phmobile.R

private val IntroOrange = Color(0xFFFF9000)
private val EaseOut = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val EaseIn = CubicBezierEasing(0.4f, 0f, 1f, 1f)

/** Length of the intro in timeline seconds (the logo holds from ~2.2 s); the last [FADE] fades out over the app. */
private const val LENGTH = 3.4f
/** Real seconds per timeline second: a little slower than the site's clip, as asked. */
private const val SLOW = 1.15f
private const val FADE = 0.2f

/** 0..1 progress of t through [a, b], eased. */
private fun seg(t: Float, a: Float, b: Float, easing: (Float) -> Float = { it }): Float =
    easing(((t - a) / (b - a)).coerceIn(0f, 1f))

private fun lerp(a: Float, b: Float, f: Float) = a + (b - a) * f

/**
 * The opening animation, after the intro clip at the start of the site's community uploads (redrawn in code, no
 * video or image from the site): a blinking "REC", a laptop that drops in and uploads, the lid folds into a play
 * button that a cursor clicks, everything collapses to a dot and the wordmark types itself in with the "hub" tile
 * flying in. Black background like the clip; tap anywhere to skip. [onDone] runs when it ends.
 */
@Composable
fun IntroAnimation(onDone: () -> Unit) {
    val time = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        // Fixed real time: not sped up or skipped by the system's animation scale (developer options' 0.5×).
        kotlinx.coroutines.withContext(object : androidx.compose.ui.MotionDurationScale { override val scaleFactor = 1f }) {
            time.animateTo(LENGTH * SLOW, tween((LENGTH * SLOW * 1000).toInt(), easing = LinearEasing))
        }
        onDone()
    }
    val measurer = rememberTextMeasurer()
    // The logo's letterforms are Arial-like; Liberation Sans Bold has the same proportions (SIL OFL, notice in assets/licenses).
    val sans = remember { FontFamily(androidx.compose.ui.text.font.Font(red.elevated.phmobile.R.font.liberation_sans_bold, FontWeight.Bold)) }
    Box(
        Modifier.fillMaxSize()
            .graphicsLayer { alpha = 1f - seg((time.value / SLOW), LENGTH - FADE, LENGTH) }
            .background(Color.Black)
            .clickable(remember { MutableInteractionSource() }, indication = null, onClickLabel = stringResource(R.string.intro_skip)) { onDone() },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val t = (time.value / SLOW)
            val u = size.minDimension / 360f // one unit ≈ 1 dp on a phone in portrait
            val c = center
            if (t < 0.62f) rec(t, c, u, measurer, sans)
            if (t in 0.55f..1.2f) laptop(t, c, u)
            if (t in 1.05f..1.80f) playButton(t, c, u)
            if (t in 1.70f..1.86f) dot(t, c, u)
            if (t >= 1.82f) wordmark(t, c, u, measurer, sans)
        }
    }
}

/** "● REC" with a blinking dot, then it drops out of view with a motion smear. */
private fun DrawScope.rec(t: Float, c: Offset, u: Float, m: androidx.compose.ui.text.TextMeasurer, f: FontFamily) {
    val out = seg(t, 0.50f, 0.62f, EaseIn::transform)
    val layout = m.measure("REC", TextStyle(color = IntroOrange, fontSize = (30 * u / density).sp, fontWeight = FontWeight.Bold, fontFamily = f))
    val dotR = 11 * u
    val gap = 7 * u
    val w = dotR * 2 + gap + layout.size.width
    val dotOn = ((t / 0.2f).toInt() % 2 == 0) || t > 0.5f
    val ghosts = if (out > 0f) 4 else 1
    for (g in 0 until ghosts) {
        val dy = (out - g * 0.06f).coerceAtLeast(0f) * 160 * u
        val a = (if (g == 0) 1f else 0.35f) * (1f - out * 0.6f)
        translate(c.x - w / 2, c.y - layout.size.height / 2 + dy) {
            if (dotOn) drawCircle(IntroOrange.copy(alpha = a), dotR, Offset(dotR, layout.size.height / 2f))
            drawText(layout, topLeft = Offset(dotR * 2 + gap, 0f), alpha = a)
        }
    }
}

/** Laptop outline that drops in; a disc rises on its screen and an upload arrow cuts into it; then the lid folds. */
private fun DrawScope.laptop(t: Float, c: Offset, u: Float) {
    val drop = seg(t, 0.55f, 0.70f, EaseOut::transform)
    val fold = seg(t, 1.05f, 1.18f, EaseIn::transform)
    if (fold >= 1f) return
    val sw = 5 * u
    val screen = Size(112 * u, 72 * u)
    val baseW = 140 * u
    val top = c.y - screen.height / 2 - 6 * u + (1f - drop) * -140 * u
    val baseY = top + screen.height + 6 * u
    val ghosts = if (drop < 1f) 3 else 1
    for (g in 0 until ghosts) {
        val gy = if (g == 0) 0f else -g * 18 * u * (1f - drop)
        val a = if (g == 0) 1f else 0.3f
        translate(0f, gy) {
            // The lid folds down onto the base: the screen's height shrinks towards the hinge.
            val h = screen.height * (1f - fold)
            val r = Rect(Offset(c.x - screen.width / 2, baseY - 6 * u - h), Size(screen.width, h))
            drawRoundRect(IntroOrange.copy(alpha = a), r.topLeft, r.size, CornerRadius(4 * u), style = Stroke(sw))
            // Base: a flat bar a little wider than the screen, rounded underneath.
            drawRoundRect(IntroOrange.copy(alpha = a), Offset(c.x - baseW / 2, baseY - 2 * u), Size(baseW, 7 * u), CornerRadius(3.5f * u))
        }
    }
    if (drop < 1f || t >= 1.05f) return // from 1.05 s the play button draws the disc
    // Disc rising from the bottom of the screen, clipped to it.
    val rise = seg(t, 0.70f, 0.84f, EaseOut::transform)
    val discR = 24 * u
    val screenBottom = baseY - 6 * u - sw / 2
    val screenCentre = screenBottom - screen.height / 2
    val discY = lerp(screenBottom + discR, screenCentre, rise)
    val inner = Rect(c.x - screen.width / 2 + sw / 2, screenBottom - screen.height * (1f - fold) + sw, c.x + screen.width / 2 - sw / 2, screenBottom)
    clipRect(inner.left, inner.top, inner.right, inner.bottom) {
        drawCircle(IntroOrange, discR, Offset(c.x, discY))
        // Upload arrow cut out of the disc, growing up from its bottom edge.
        val grow = seg(t, 0.84f, 1.02f, EaseOut::transform)
        if (grow > 0f) {
            val ay = discY + discR - grow * discR * 1.55f
            val arrow = Path().apply {
                moveTo(c.x, ay)
                lineTo(c.x + 15 * u, ay + 15 * u)
                lineTo(c.x + 6 * u, ay + 15 * u)
                lineTo(c.x + 6 * u, discY + discR + 2 * u)
                lineTo(c.x - 6 * u, discY + discR + 2 * u)
                lineTo(c.x - 6 * u, ay + 15 * u)
                lineTo(c.x - 15 * u, ay + 15 * u)
                close()
            }
            drawPath(arrow, Color.Black)
        }
    }
}

/** The disc becomes a play button: the arrow turns into a play triangle, the disc hollows into a ring, and a cursor
 *  slides in from the corner and clicks it. Ends by collapsing to a point. */
private fun DrawScope.playButton(t: Float, c: Offset, u: Float) {
    val fold = seg(t, 1.05f, 1.18f, EaseIn::transform)
    val collapse = seg(t, 1.70f, 1.80f, EaseIn::transform)
    if (collapse >= 1f) return
    // The disc sits where the laptop screen's centre was and moves to the middle as the lid folds.
    val startY = c.y - 8.5f * u // the laptop screen's centre
    val y = lerp(startY, c.y, fold)
    val r = 24 * u * (1f - collapse)
    val centre = Offset(c.x, lerp(y, y + 12 * u, collapse))
    if (t < 1.05f) return // still drawn by the laptop
    val hollow = seg(t, 1.22f, 1.32f, EaseOut::transform)
    val ring = lerp(r, 2.5f * u, hollow)
    drawCircle(IntroOrange, r - ring / 2, centre, style = Stroke(ring))
    // Triangle: black cut-out while the disc is solid (rotating from "up" to "right"), orange once it's a ring.
    val turn = seg(t, 1.10f, 1.26f, EaseOut::transform)
    val tri = 11 * u * (1f - collapse)
    val cursorIn = seg(t, 1.30f, 1.60f, EaseOut::transform)
    val morph = seg(t, 1.38f, 1.58f, EaseOut::transform)
    rotate(lerp(-90f, 0f, turn), centre) {
        val p = Path().apply {
            moveTo(centre.x - tri * 0.7f, centre.y - tri)
            lineTo(centre.x + tri, centre.y)
            lineTo(centre.x - tri * 0.7f, centre.y + tri)
            close()
        }
        val col = if (hollow < 0.5f) Color.Black else IntroOrange.copy(alpha = 1f - morph)
        drawPath(p, col)
    }
    if (t >= 1.30f) {
        // Cursor: an arrow pointer, outlined while it travels, filled once it's over the button; it presses at the end.
        val press = 1f - 0.18f * sin(PI.toFloat() * seg(t, 1.60f, 1.70f))
        val from = Offset(centre.x + 30 * u, centre.y + 30 * u)
        val tip = Offset(lerp(from.x, centre.x - 4 * u, cursorIn), lerp(from.y, centre.y - 8 * u, cursorIn))
        val k = 17 * u * press * (1f - collapse)
        val cursor = Path().apply {
            moveTo(tip.x, tip.y)
            lineTo(tip.x, tip.y + k * 1.15f)
            lineTo(tip.x + k * 0.32f, tip.y + k * 0.85f)
            lineTo(tip.x + k * 0.55f, tip.y + k * 1.35f)
            lineTo(tip.x + k * 0.72f, tip.y + k * 1.27f)
            lineTo(tip.x + k * 0.5f, tip.y + k * 0.78f)
            lineTo(tip.x + k * 0.9f, tip.y + k * 0.75f)
            close()
        }
        if (morph < 1f) drawPath(cursor, IntroOrange, style = Stroke(1.6f * u))
        drawPath(cursor, IntroOrange.copy(alpha = morph))
    }
}

/** The small square everything collapses into, just before the wordmark. */
private fun DrawScope.dot(t: Float, c: Offset, u: Float) {
    val s = 5 * u
    drawRect(IntroOrange, Offset(c.x - s / 2, c.y + 12 * u - s / 2), Size(s, s), alpha = 1f - seg(t, 1.82f, 1.86f))
}

/** "Porn" wipes in left to right with an orange leading edge and the "hub" tile flies in tilted from the right.
 *  (The clip's "community" line is left out: it belongs to the videos, not the app.) */
private fun DrawScope.wordmark(t: Float, c: Offset, u: Float, m: androidx.compose.ui.text.TextMeasurer, f: FontFamily) {
    val big = (40 * u / density).sp
    val porn = m.measure("Porn", TextStyle(color = Color.White, fontSize = big, fontWeight = FontWeight.Bold, fontFamily = f, letterSpacing = (-0.02).em))
    val hub = m.measure("hub", TextStyle(color = Color.Black, fontSize = big, fontWeight = FontWeight.Bold, fontFamily = f, letterSpacing = (-0.02).em))
    val padX = 5 * u
    val gap = 4 * u
    val tileW = hub.size.width + padX * 2
    val tileH = hub.size.height * 0.92f
    val totalW = porn.size.width + gap + tileW
    val left = c.x - totalW / 2
    val top = c.y - porn.size.height / 2

    // "Porn": revealed by a clip that sweeps to the right, its edge marked by an orange bar.
    val wipe = seg(t, 1.82f, 2.06f)
    val edge = left + porn.size.width * wipe
    clipRect(left, top, edge, top + porn.size.height) { drawText(porn, topLeft = Offset(left, top)) }
    if (wipe in 0.01f..0.99f) drawRect(IntroOrange, Offset(edge - 4 * u, top + porn.size.height * 0.25f), Size(5 * u, porn.size.height * 0.55f))

    // "hub" tile: flies in from the right, tilted and a little larger, and settles.
    val fly = seg(t, 1.98f, 2.18f, EaseOut::transform)
    if (fly > 0f) {
        val tileX = left + porn.size.width + gap
        val tileY = top + (porn.size.height - tileH) / 2
        val ghosts = if (fly < 1f) 3 else 1
        for (g in ghosts - 1 downTo 0) {
            val gf = (fly - g * 0.12f).coerceIn(0f, 1f)
            val a = if (g == 0) 1f else 0.25f
            val pivot = Offset(tileX + tileW / 2 + (1f - gf) * 60 * u, tileY + tileH / 2)
            rotate(lerp(-28f, 0f, gf), pivot) {
                scale(lerp(1.25f, 1f, gf), pivot) {
                    translate((1f - gf) * 60 * u, 0f) {
                        drawRoundRect(IntroOrange.copy(alpha = a * gf.coerceAtLeast(0.4f)), Offset(tileX, tileY), Size(tileW, tileH), CornerRadius(6 * u))
                        drawText(hub, topLeft = Offset(tileX + padX, tileY + (tileH - hub.size.height) / 2), alpha = a)
                    }
                }
            }
        }
    }
}
