package red.elevated.phmobile.ui.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Between two buttons of Material's NavigationBar. */
private val GAP = 8.dp
/** Between a name and the edge of the screen. */
private val EDGE = 4.dp

/**
 * Whether the [names] all fit under their buttons in the bottom bar. Material wants a name on one line, neither cut nor
 * smaller, and Google's own bar only names the chosen button when there are more than three. The app does that as soon
 * as one name is too long, which depends on the language, the size of the text and the number of buttons.
 */
@Composable
fun namesFit(names: List<String>): Boolean {
    val density = LocalDensity.current
    val style = MaterialTheme.typography.labelMedium
    val measurer = rememberTextMeasurer(names.size)
    val insets = WindowInsets.navigationBars
    val direction = LocalLayoutDirection.current
    val bar = LocalWindowInfo.current.containerSize.width - insets.getLeft(density, direction) - insets.getRight(density, direction)
    return remember(names, bar, style, density) {
        val place = (bar - with(density) { GAP.roundToPx() } * (names.size - 1)) / names.size
        names.all { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width <= place }
    }
}

/** The name of button [index] of [count]. A long one goes over the free places beside its own, but not past the edge of the bar. */
@Composable
fun BarName(name: String, index: Int, count: Int) {
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    // Not read aloud: the button has the name already.
    Text(name, maxLines = 1, softWrap = false, modifier = Modifier.clearAndSetSemantics { }.layout { measurable, constraints ->
        val text = measurable.measure(Constraints())
        val place = constraints.maxWidth
        val gap = GAP.roundToPx()
        val left = (place + gap) * if (rtl) count - 1 - index else index
        val centered = left + (place - text.width) / 2
        val end = place * count + gap * (count - 1) - EDGE.roundToPx() - text.width
        val x = centered.coerceIn(EDGE.roundToPx(), end.coerceAtLeast(EDGE.roundToPx()))
        // The bar centers what this says it is wide; the text itself may be wider than that.
        val width = minOf(text.width, place)
        layout(width, text.height) { text.place(x - left - (place - width) / 2, 0) }
    })
}
