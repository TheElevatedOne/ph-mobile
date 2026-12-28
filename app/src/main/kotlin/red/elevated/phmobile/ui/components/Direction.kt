package red.elevated.phmobile.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import android.view.View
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
