package io.github.aedev.flow.ui.components.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer

private const val LINE_SAMPLE = "Ag"
private const val BONE_HEIGHT_FRACTION = 0.7f

/**
 * A loading bone standing in for one line of [style] text: exactly as tall as that line, so a
 * value filling in later never moves anything around it. [widthFraction] is of the space offered.
 */
@Composable
fun TextLineSkeleton(
    style: TextStyle,
    modifier: Modifier = Modifier,
    widthFraction: Float = 0.5f,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val lineHeight =
        remember(style, density) {
            with(density) {
                measurer
                    .measure(LINE_SAMPLE, style, softWrap = false, maxLines = 1)
                    .size.height
                    .toDp()
            }
        }
    Box(
        modifier = modifier.fillMaxWidth(widthFraction).height(lineHeight),
        contentAlignment = Alignment.CenterStart,
    ) {
        ShimmerBone(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(BONE_HEIGHT_FRACTION),
            shape = MaterialTheme.shapes.extraSmall,
        )
    }
}
