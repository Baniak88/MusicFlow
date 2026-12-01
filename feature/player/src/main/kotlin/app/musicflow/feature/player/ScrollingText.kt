package app.musicflow.feature.player

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.MarqueeAnimationMode
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * One line of text that, when it does not fit, slowly scrolls left (after a pause, then again
 * after each pass), so long song titles and radio "now playing" texts can be read in full.
 * Short texts stay still (centred when [center]).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ScrollingText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    center: Boolean = false,
) {
    Box(modifier, contentAlignment = if (center) Alignment.Center else Alignment.CenterStart) {
        Text(
            text, style = style, color = color, fontWeight = fontWeight, maxLines = 1, softWrap = false,
            modifier = Modifier.basicMarquee(
                iterations = Int.MAX_VALUE,
                animationMode = MarqueeAnimationMode.Immediately,
                repeatDelayMillis = 2_000,
                initialDelayMillis = 1_500,
                velocity = 30.dp,
            ),
        )
    }
}
