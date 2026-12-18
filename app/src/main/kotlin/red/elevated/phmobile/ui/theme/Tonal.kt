package red.elevated.phmobile.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cbrt
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

/**
 * A Material 3 colour scheme from one seed colour, for phones without wallpaper colours (before Android 12) and for
 * people who'd rather keep their accent. Like Material's "tonal spot" scheme: five palettes (primary, secondary,
 * tertiary, neutral, neutral variant) that share the seed's hue and differ in colourfulness, each used at fixed
 * lightness steps ("tones", CIELAB L*). The hue and chroma are CIELAB's, not Material's CAM16, so the colours are close
 * to, not identical with, what Android itself would make from the same seed.
 */
internal object Tonal {
    private const val XN = 0.95047
    private const val ZN = 1.08883
    private const val E = 216.0 / 24389.0
    private const val K = 24389.0 / 27.0

    private fun linear(c: Float): Double = if (c <= 0.04045f) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    private fun gamma(c: Double): Double = if (c <= 0.0031308) 12.92 * c else 1.055 * c.pow(1 / 2.4) - 0.055
    private fun f(t: Double) = if (t > E) cbrt(t) else (K * t + 16) / 116
    private fun fInv(t: Double) = (t * t * t).let { if (it > E) it else (116 * t - 16) / K }

    /** Hue (radians) and chroma of a colour in CIELAB. */
    fun hueChroma(c: Color): Pair<Double, Double> {
        val r = linear(c.red); val g = linear(c.green); val b = linear(c.blue)
        val x = (0.4124564 * r + 0.3575761 * g + 0.1804375 * b) / XN
        val y = 0.2126729 * r + 0.7151522 * g + 0.0721750 * b
        val z = (0.0193339 * r + 0.1191920 * g + 0.9503041 * b) / ZN
        val a = 500 * (f(x) - f(y)); val bb = 200 * (f(y) - f(z))
        return atan2(bb, a) to hypot(a, bb)
    }

    /** Linear sRGB of an L*C*h colour; components outside 0..1 mean sRGB can't show it. */
    private fun rgb(tone: Double, chroma: Double, hue: Double): DoubleArray {
        val fy = (tone + 16) / 116
        val x = XN * fInv(fy + chroma * cos(hue) / 500); val y = fInv(fy); val z = ZN * fInv(fy - chroma * sin(hue) / 200)
        return doubleArrayOf(
            3.2404542 * x - 1.5371385 * y - 0.4985314 * z,
            -0.9692660 * x + 1.8760108 * y + 0.0415560 * z,
            0.0556434 * x - 0.2040259 * y + 1.0572252 * z,
        )
    }

    /** The colour of [hue] at lightness [tone] (0 black … 100 white) with as much of [chroma] as sRGB can show. */
    fun tone(hue: Double, chroma: Double, tone: Int): Color {
        if (tone <= 0) return Color.Black
        if (tone >= 100) return Color.White
        var lo = 0.0; var hi = chroma
        var best = rgb(tone.toDouble(), 0.0, hue)
        repeat(14) {
            val mid = (lo + hi) / 2
            val c = rgb(tone.toDouble(), mid, hue)
            if (c.all { it >= -0.0005 && it <= 1.0005 }) { best = c; lo = mid } else hi = mid
        }
        return Color(gamma(best[0].coerceIn(0.0, 1.0)).toFloat(), gamma(best[1].coerceIn(0.0, 1.0)).toFloat(), gamma(best[2].coerceIn(0.0, 1.0)).toFloat())
    }

    fun scheme(seed: Color, dark: Boolean): ColorScheme {
        val (hue, seedChroma) = hueChroma(seed)
        // A grey seed (black, white, grey accents) gives a grey scheme instead of an arbitrary hue.
        val k = (seedChroma / 30).coerceIn(0.0, 1.0)
        fun p(t: Int) = tone(hue, 52 * k, t)
        fun s(t: Int) = tone(hue, 18 * k, t)
        fun t3(t: Int) = tone(hue + PI / 3, 28 * k, t)
        fun n(t: Int) = tone(hue, 5 * k, t)
        fun nv(t: Int) = tone(hue, 10 * k, t)
        return if (dark) darkColorScheme(
            primary = p(80), onPrimary = p(20), primaryContainer = p(30), onPrimaryContainer = p(90), inversePrimary = p(40),
            secondary = s(80), onSecondary = s(20), secondaryContainer = s(30), onSecondaryContainer = s(90),
            tertiary = t3(80), onTertiary = t3(20), tertiaryContainer = t3(30), onTertiaryContainer = t3(90),
            background = n(6), onBackground = n(90), surface = n(6), onSurface = n(90),
            surfaceVariant = nv(30), onSurfaceVariant = nv(80), surfaceTint = p(80),
            inverseSurface = n(90), inverseOnSurface = n(20),
            outline = nv(60), outlineVariant = nv(30), scrim = Color.Black,
            surfaceBright = n(24), surfaceDim = n(6),
            surfaceContainerLowest = n(4), surfaceContainerLow = n(10), surfaceContainer = n(12),
            surfaceContainerHigh = n(17), surfaceContainerHighest = n(22),
        ) else lightColorScheme(
            primary = p(40), onPrimary = p(100), primaryContainer = p(90), onPrimaryContainer = p(10), inversePrimary = p(80),
            secondary = s(40), onSecondary = s(100), secondaryContainer = s(90), onSecondaryContainer = s(10),
            tertiary = t3(40), onTertiary = t3(100), tertiaryContainer = t3(90), onTertiaryContainer = t3(10),
            background = n(98), onBackground = n(10), surface = n(98), onSurface = n(10),
            surfaceVariant = nv(90), onSurfaceVariant = nv(30), surfaceTint = p(40),
            inverseSurface = n(20), inverseOnSurface = n(95),
            outline = nv(50), outlineVariant = nv(80), scrim = Color.Black,
            surfaceBright = n(98), surfaceDim = n(87),
            surfaceContainerLowest = n(100), surfaceContainerLow = n(96), surfaceContainer = n(94),
            surfaceContainerHigh = n(92), surfaceContainerHighest = n(90),
        )
    }

    /** "Pure black" dark mode: black behind everything, the raised surfaces halfway to black. */
    fun pureBlack(s: ColorScheme): ColorScheme = s.copy(
        background = Color.Black, surface = Color.Black, surfaceDim = Color.Black, surfaceContainerLowest = Color.Black,
        surfaceContainerLow = lerp(Color.Black, s.surfaceContainerLow, 0.5f),
        surfaceContainer = lerp(Color.Black, s.surfaceContainer, 0.6f),
        surfaceContainerHigh = lerp(Color.Black, s.surfaceContainerHigh, 0.7f),
        surfaceContainerHighest = lerp(Color.Black, s.surfaceContainerHighest, 0.8f),
    )
}
