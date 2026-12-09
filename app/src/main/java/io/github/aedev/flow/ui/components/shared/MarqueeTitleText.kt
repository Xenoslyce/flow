package io.github.aedev.flow.ui.components.shared

import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

private const val START_DELAY_MILLIS = 1200
private const val SPACING_FRACTION = 1f / 3f
private const val PASS_SLACK_MILLIS = 250L
private val MarqueeVelocity: Dp = 30.dp

/**
 * A one-line title that rests with an ellipsis and scrolls only while a marquee pass runs, so it is
 * never left cut off mid-word (OMEGA 3.5, 7.7). A plain marquee measures its text unbounded, which
 * turns an ellipsis off for as long as the modifier is there, pauses included. Here the marquee is
 * on only for the pass itself: one after [initialDelayMillis], then one every [repeatDelayMillis]
 * when that is set. Type never shrinks to fit, and a title that fits never moves.
 */
@Composable
fun MarqueeTitleText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    textAlign: TextAlign? = null,
    animate: Boolean = true,
    initialDelayMillis: Int = START_DELAY_MILLIS,
    repeatDelayMillis: Int? = null,
) {
    val enabled = animate && LocalMarqueeEnabled.current
    var overflows by remember(text) { mutableStateOf(false) }
    var scrolling by remember(text) { mutableStateOf(false) }
    var widthPx by remember { mutableIntStateOf(0) }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    if (enabled && overflows && widthPx > 0) {
        LaunchedEffect(text, style, widthPx, initialDelayMillis, repeatDelayMillis) {
            val textPx =
                measurer
                    .measure(
                        text,
                        style.copy(fontWeight = fontWeight ?: style.fontWeight),
                        maxLines = 1,
                        softWrap = false,
                    ).size.width
            val velocityPx = with(density) { MarqueeVelocity.toPx() }
            val passMillis = ((textPx + widthPx * SPACING_FRACTION) / velocityPx * 1000f).toLong() + PASS_SLACK_MILLIS
            try {
                delay(initialDelayMillis.toLong())
                while (true) {
                    scrolling = true
                    delay(passMillis)
                    scrolling = false
                    delay(repeatDelayMillis?.toLong() ?: break)
                }
            } finally {
                scrolling = false
            }
        }
    }
    val marquee = enabled && scrolling
    Text(
        text = text,
        style = style,
        color = color,
        fontWeight = fontWeight,
        textAlign = textAlign,
        maxLines = 1,
        overflow = if (marquee) TextOverflow.Clip else TextOverflow.Ellipsis,
        // Under the marquee the text is laid out unbounded, so only the resting layout says whether it fits.
        onTextLayout = { if (!marquee) overflows = it.hasVisualOverflow },
        modifier =
            modifier
                .onSizeChanged { widthPx = it.width }
                .then(
                    if (marquee) {
                        Modifier.basicMarquee(
                            iterations = 1,
                            initialDelayMillis = 0,
                            spacing = MarqueeSpacing.fractionOfContainer(SPACING_FRACTION),
                            velocity = MarqueeVelocity,
                        )
                    } else {
                        Modifier
                    },
                ),
    )
}
