package red.elevated.phmobile.ui.components

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.em
import red.elevated.phmobile.R
import red.elevated.phmobile.ui.theme.Accent

/** A video title; when the downloaded copy is playing it starts with a download-arrow mark. */
@Composable
fun VideoTitle(
    title: String,
    downloaded: Boolean,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = Int.MAX_VALUE,
) {
    if (!downloaded) {
        Text(title, modifier, color = color, style = style, fontWeight = fontWeight, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        return
    }
    val copy = stringResource(R.string.video_downloaded_copy)
    val text = buildAnnotatedString { appendInlineContent("dl", copy); append(" "); append(title) }
    val mark = InlineTextContent(Placeholder(1.1.em, 1.1.em, PlaceholderVerticalAlign.TextCenter)) {
        Icon(Icons.Default.Download, copy, tint = Accent, modifier = Modifier.fillMaxSize())
    }
    Text(text, modifier, color = color, style = style, fontWeight = fontWeight, maxLines = maxLines,
        overflow = TextOverflow.Ellipsis, inlineContent = mapOf("dl" to mark))
}
