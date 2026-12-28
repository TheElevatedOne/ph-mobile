package red.elevated.phmobile.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.lerp
import kotlin.math.max
import kotlin.math.min
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import red.elevated.phmobile.data.ThemeMode

/** The site's orange, used as the only accent colour. */
val Orange = Color(0xFFFF9000)
private val OrangeDim = Color(0xFFCC7300)

/** Current YouTube look: rounded chips (8dp), cards/thumbnails (12–16dp), pill buttons. */
private val YtShapes = Shapes(
    extraSmall = RoundedCornerShape(4.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp),
)
/** Material 3's own corner sizes. */
private val MaterialShapes = Shapes()
val ThumbShape = RoundedCornerShape(12.dp)

/** Pure black everywhere: pixels off on OLED screens. Surfaces step up only slightly for separation. */
private val Amoled = darkColorScheme(
    primary = Orange,
    onPrimary = Color.Black,
    primaryContainer = Color(0xFF2A1800),
    onPrimaryContainer = Orange,
    secondary = Orange,
    onSecondary = Color.Black,
    secondaryContainer = Color(0xFF1F1F1F),
    onSecondaryContainer = Color.White,
    tertiary = Orange,
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF1A1A1A),
    onSurfaceVariant = Color(0xFFAAAAAA),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0A),
    surfaceContainer = Color(0xFF121212),
    surfaceContainerHigh = Color(0xFF1A1A1A),
    surfaceContainerHighest = Color(0xFF242424),
    surfaceTint = Color.Transparent,
    outline = Color(0xFF3A3A3A),
    outlineVariant = Color(0xFF262626),
    error = Color(0xFFFF6B6B),
    inverseSurface = Color.White,
    inverseOnSurface = Color.Black,
    scrim = Color.Black,
)

private val DarkGrey = Amoled.copy(
    background = Color(0xFF0F0F0F),
    surface = Color(0xFF0F0F0F),
    surfaceContainerLowest = Color(0xFF0F0F0F),
    surfaceContainerLow = Color(0xFF161616),
    surfaceContainer = Color(0xFF1C1C1C),
    surfaceContainerHigh = Color(0xFF242424),
    surfaceContainerHighest = Color(0xFF2E2E2E),
)

private val Light = lightColorScheme(
    primary = OrangeDim,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE0B8),
    onPrimaryContainer = Color(0xFF3A2000),
    secondary = OrangeDim,
    onSecondary = Color.White,
    // Neutral greys throughout: roles left out here fall back to Material's violet ones.
    secondaryContainer = Color(0xFFE0E0E0),
    onSecondaryContainer = Color(0xFF0F0F0F),
    tertiary = OrangeDim,
    background = Color.White,
    onBackground = Color(0xFF0F0F0F),
    surface = Color.White,
    onSurface = Color(0xFF0F0F0F),
    surfaceVariant = Color(0xFFF0F0F0),
    onSurfaceVariant = Color(0xFF606060),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFAFAFA),
    surfaceContainer = Color(0xFFF5F5F5),
    surfaceContainerHigh = Color(0xFFEDEDED),
    surfaceContainerHighest = Color(0xFFE5E5E5),
    surfaceTint = Color.Transparent,
    outline = Color(0xFF8A8A8A),
    outlineVariant = Color(0xFFCFCFCF),
    inverseSurface = Color(0xFF1F1F1F),
    inverseOnSurface = Color.White,
)

private val Type = Typography().let { t ->
    t.copy(
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
        bodySmall = t.bodySmall.copy(fontSize = 12.sp),
        labelSmall = t.labelSmall.copy(fontSize = 11.sp),
    )
}

/**
 * For languages written from right to left: the first letter of a text decides about its direction, as everywhere in
 * Android. Otherwise names, tags and comments in Latin letters have their marks on the wrong side ("tag#", "?How are
 * you"). They still begin at the right, where the rest of the page does.
 */
private val RtlType = Type.each { it.copy(textDirection = TextDirection.Content, textAlign = TextAlign.Right) }

private fun Typography.each(change: (TextStyle) -> TextStyle) = copy(
    displayLarge = change(displayLarge), displayMedium = change(displayMedium), displaySmall = change(displaySmall),
    headlineLarge = change(headlineLarge), headlineMedium = change(headlineMedium), headlineSmall = change(headlineSmall),
    titleLarge = change(titleLarge), titleMedium = change(titleMedium), titleSmall = change(titleSmall),
    bodyLarge = change(bodyLarge), bodyMedium = change(bodyMedium), bodySmall = change(bodySmall),
    labelLarge = change(labelLarge), labelMedium = change(labelMedium), labelSmall = change(labelSmall),
)

fun typographyFor(direction: LayoutDirection): Typography = if (direction == LayoutDirection.Rtl) RtlType else Type

fun colorSchemeFor(mode: ThemeMode, systemDark: Boolean): ColorScheme = when (mode) {
    ThemeMode.AMOLED -> Amoled
    ThemeMode.DARK -> DarkGrey
    ThemeMode.LIGHT -> Light
    ThemeMode.SYSTEM -> if (systemDark) Amoled else Light
}

/** The accent exactly as chosen (fills: seek bar, progress, filled buttons, icon accents). */
val LocalAccent = staticCompositionLocalOf { Orange }

/** The current accent colour (Settings → Appearance); use this instead of the [Orange] default. */
val Accent: Color
    @Composable @ReadOnlyComposable get() = LocalAccent.current

private fun contrast(a: Color, b: Color): Float {
    val la = a.luminance() + 0.05f; val lb = b.luminance() + 0.05f
    return max(la, lb) / min(la, lb)
}

/**
 * The accent as the colour scheme's primary. Material also uses primary for text (text buttons, links, labels), so
 * a colour that is hard to read on the background (very dark on dark, very light on light) is moved towards the
 * text colour until it reaches 3:1. Fills keep the exact colour through [LocalAccent].
 */
fun ColorScheme.withAccent(accent: Color, light: Boolean): ColorScheme {
    // Only bright presets are darkened for the light theme; a custom colour is used as picked.
    val base = if (light && accent.luminance() > 0.35f) Color(red = accent.red * 0.8f, green = accent.green * 0.8f, blue = accent.blue * 0.8f) else accent
    val a = readable(base, background, onBackground, 3f)
    // Text and icons on the accent: black on light colours, white on dark ones.
    val on = if (a.luminance() > 0.4f) Color.Black else Color.White
    return copy(
        primary = a, secondary = a, tertiary = a, onPrimaryContainer = a,
        onPrimary = on, onSecondary = on, onTertiary = on,
        primaryContainer = if (light) a.copy(alpha = 0.18f) else a.copy(alpha = 0.16f),
        // The action of a message ("Undo") stands on the inverse surface.
        inversePrimary = readable(accent, inverseSurface, inverseOnSurface, 4.5f),
    )
}

/** [color], moved towards [text] until it can be read on [ground]. */
private fun readable(color: Color, ground: Color, text: Color, wanted: Float): Color {
    var a = color
    var t = 0f
    while (contrast(a, ground) < wanted && t < 1f) { t += 0.05f; a = lerp(color, text, t) }
    return a
}

/** The accent fill a [PhTheme] uses: presets are darkened a little on the light theme, custom colours stay as picked. */
private fun fillAccent(accent: Color, light: Boolean) =
    if (light && accent.luminance() > 0.35f) Color(red = accent.red * 0.8f, green = accent.green * 0.8f, blue = accent.blue * 0.8f) else accent

/** Settings → Appearance → "Outline accent controls". */
val LocalAccentOutline = staticCompositionLocalOf { false }

/** Text / icon colour on top of the [Accent] fill. */
@Composable @ReadOnlyComposable
fun onAccent(): Color = if (Accent.luminance() > 0.4f) Color.Black else Color.White

/** Filled buttons in the exact accent colour (with readable text on top). */
@Composable
fun accentButtonColors() = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Accent, contentColor = onAccent())

/** A thin outline (white on dark themes) for accent-filled controls when the user turned it on, else null. */
@Composable @ReadOnlyComposable
fun accentBorder(): BorderStroke? = if (LocalAccentOutline.current) BorderStroke(1.dp, MaterialTheme.colorScheme.onBackground) else null

/** [accentBorder] as a modifier, for hand-drawn accent shapes. */
fun Modifier.accentOutline(shape: Shape): Modifier = composed {
    accentBorder()?.let { border(it, shape) } ?: this
}

/** Settings → Appearance → Style: true while the Material 3 look is on (the app's own look is the default). */
val LocalMaterialStyle = staticCompositionLocalOf { false }

val isMaterialStyle: Boolean
    @Composable @ReadOnlyComposable get() = LocalMaterialStyle.current

/** The bottom bar: the app's own is 56dp with icons only, Material's is 80dp with labels. */
val bottomBarHeight: androidx.compose.ui.unit.Dp
    @Composable @ReadOnlyComposable get() = if (LocalMaterialStyle.current) 80.dp else 56.dp

/** Tab-like filter chips: white when selected in the app's own look, tonal (secondary container) in Material. */
@Composable
fun tabChipColors(container: Color = MaterialTheme.colorScheme.surfaceContainerHigh): androidx.compose.material3.SelectableChipColors {
    val c = MaterialTheme.colorScheme
    return if (LocalMaterialStyle.current) androidx.compose.material3.FilterChipDefaults.filterChipColors(
        containerColor = container, selectedContainerColor = c.secondaryContainer, selectedLabelColor = c.onSecondaryContainer)
    else androidx.compose.material3.FilterChipDefaults.filterChipColors(
        containerColor = container, selectedContainerColor = c.onSurface, selectedLabelColor = c.surface,
        selectedLeadingIconColor = c.surface, selectedTrailingIconColor = c.surface)
}

/** The strongest button fill (Subscribe): a white pill in the app's own look, the primary colour in Material. */
val emphasis: Color
    @Composable @ReadOnlyComposable get() = if (LocalMaterialStyle.current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface

val onEmphasis: Color
    @Composable @ReadOnlyComposable get() = if (LocalMaterialStyle.current) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.surface

@Composable
fun PhTheme(
    mode: ThemeMode, accent: Long = 0xFFFF9000, outline: Boolean = false,
    style: red.elevated.phmobile.data.UiStyle = red.elevated.phmobile.data.UiStyle.DEFAULT, wallpaperColors: Boolean = true,
    content: @Composable () -> Unit,
) {
    val dark = isSystemInDarkTheme()
    val light = mode == ThemeMode.LIGHT || (mode == ThemeMode.SYSTEM && !dark)
    val raw = Color(accent.toULong().toLong() and 0xFFFFFFFFL)
    // Both looks go through the same calls below, so switching the style keeps the app's state (open page, scroll).
    val material = style == red.elevated.phmobile.data.UiStyle.MATERIAL
    val context = androidx.compose.ui.platform.LocalContext.current
    val scheme = if (material) {
        // Material 3: colours from the wallpaper (Android 12+) or built from the accent.
        val fromAccent = androidx.compose.runtime.remember(raw, light) { Tonal.scheme(raw, dark = !light) }
        val base = if (wallpaperColors && android.os.Build.VERSION.SDK_INT >= 31) {
            if (light) androidx.compose.material3.dynamicLightColorScheme(context) else androidx.compose.material3.dynamicDarkColorScheme(context)
        } else fromAccent
        // "AMOLED black" keeps its meaning: black behind everything. "System" follows the phone with the plain dark scheme.
        if (mode == ThemeMode.AMOLED) Tonal.pureBlack(base) else base
    } else colorSchemeFor(mode, dark).withAccent(raw, light)
    MaterialTheme(colorScheme = scheme, shapes = if (material) MaterialShapes else YtShapes, typography = typographyFor(LocalLayoutDirection.current)) {
        CompositionLocalProvider(
            LocalMaterialStyle provides material, LocalAccentOutline provides outline,
            LocalAccent provides if (material) scheme.primary else fillAccent(raw, light), content = content,
        )
    }
}
