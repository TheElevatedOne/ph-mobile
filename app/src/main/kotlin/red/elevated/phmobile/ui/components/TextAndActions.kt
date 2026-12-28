package red.elevated.phmobile.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints

/**
 * A [text] with its [actions], usually one or two buttons, at the end of the line. When a word of the text does not fit
 * beside them, or hardly any room is left for it, the actions stand below: that depends on the language, on the size of
 * the text and on names. In a plain row the text would get what the buttons leave, down to one letter per line.
 */
@Composable
fun TextAndActions(modifier: Modifier = Modifier, actions: @Composable () -> Unit, text: @Composable () -> Unit) {
    Layout(
        contents = listOf(text, { FlowRow(horizontalArrangement = Arrangement.End, itemVerticalAlignment = Alignment.CenterVertically) { actions() } }),
        modifier = modifier.fillMaxWidth(),
    ) { (texts, buttons), constraints ->
        val free = Constraints(maxWidth = constraints.maxWidth, maxHeight = constraints.maxHeight)
        val placedActions = buttons.map { it.measure(free) }
        val room = constraints.maxWidth - placedActions.maxOf { it.width }
        val longestWord = texts.maxOf { it.minIntrinsicWidth(Constraints.Infinity) }
        val beside = longestWord <= room && room >= constraints.maxWidth * LEAST_ROOM
        val placedTexts = texts.map { it.measure(if (beside) free.copy(maxWidth = room) else free) }
        val textHeight = placedTexts.maxOf { it.height }
        val actionsHeight = placedActions.maxOf { it.height }
        val height = maxOf(constraints.minHeight, if (beside) maxOf(textHeight, actionsHeight) else textHeight + actionsHeight)
        layout(constraints.maxWidth, height) {
            placedTexts.forEach { it.placeRelative(0, if (beside) (height - it.height) / 2 else 0) }
            placedActions.forEach { it.placeRelative(constraints.maxWidth - it.width, if (beside) (height - it.height) / 2 else textHeight) }
        }
    }
}

/** Part of the line a text gets at least, before the buttons go below it. */
private const val LEAST_ROOM = 0.38f
