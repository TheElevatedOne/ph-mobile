package red.elevated.phmobile.ui.components

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * The name of a person or a page. One long word gets smaller before it is cut, as it would break in the middle in a second
 * line; a name of several words has two lines, which come closer together when the letters get smaller.
 */
@Composable
fun NameText(name: String, style: TextStyle, modifier: Modifier = Modifier, fontWeight: FontWeight? = null) = Text(
    name, modifier, style = style.copy(lineHeight = (style.lineHeight.value / style.fontSize.value).em), fontWeight = fontWeight,
    maxLines = if (' ' in name.trim()) 2 else 1, overflow = TextOverflow.Ellipsis,
    autoSize = TextAutoSize.StepBased(minFontSize = 12.sp, maxFontSize = style.fontSize),
)
