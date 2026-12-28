package red.elevated.phmobile.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import android.text.TextUtils
import android.view.View
import red.elevated.phmobile.data.AppLanguages
import red.elevated.phmobile.ui.theme.typographyFor

/** For what runs from left to right in every language: player controls, seek bars, sliders over a gradient, number pads. */
@Composable
fun LeftToRight(content: @Composable () -> Unit) = Direction(LayoutDirection.Ltr, content)

/** The text styles belong to it: where they begin depends on the direction. */
@Composable
private fun Direction(direction: LayoutDirection, content: @Composable () -> Unit) =
    CompositionLocalProvider(LocalLayoutDirection provides direction) { MaterialTheme(typography = typographyFor(direction), content = content) }

/** Flips an icon with a direction in languages written from right to left, for icons that have no AutoMirrored version. */
@Composable
fun Modifier.mirroredInRtl(): Modifier =
    if (LocalLayoutDirection.current == LayoutDirection.Rtl) scale(scaleX = -1f, scaleY = 1f) else this

/** The direction of the app's language again, for sheets and menus inside [LeftToRight]. */
@Composable
fun AppDirection(content: @Composable () -> Unit) {
    val rtl = LocalConfiguration.current.layoutDirection == View.LAYOUT_DIRECTION_RTL
    Direction(if (rtl) LayoutDirection.Rtl else LayoutDirection.Ltr, content)
}

/**
 * Joins what stands beside each other in one line: words of the app, numbers, names and dates from the site. In a language
 * written from right to left the line begins on the right, and what begins with a Latin letter is kept together: otherwise
 * "3 years ago" from the site reads "years ago 3" among Arabic words. Only such parts are isolated (U+2066), the others are
 * held apart by marks (U+200F), because Android puts numbers inside isolated Arabic words on the wrong side.
 */
fun List<String>.inOneLine(
    between: String = " · ",
    rightToLeft: Boolean = TextUtils.getLayoutDirectionFromLocale(AppLanguages.locale) == View.LAYOUT_DIRECTION_RTL,
): String =
    if (!rightToLeft) joinToString(between)
    else joinToString(between, prefix = "\u200F") { if (it.isLeftToRight()) "\u2066$it\u2069" else "\u200F$it\u200F" }

/** By the first letter. Digits and signs have no direction of their own. */
private fun String.isLeftToRight(): Boolean {
    for (letter in codePoints().toArray()) when (Character.getDirectionality(letter)) {
        Character.DIRECTIONALITY_LEFT_TO_RIGHT -> return true
        Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC -> return false
        else -> Unit
    }
    return false
}
