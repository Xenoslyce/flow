package io.github.aedev.flow.ui.components.shared

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp

private const val LINE_SAMPLE = "Ag"
private const val BONE_HEIGHT_FRACTION = 0.7f

// Above and below the bone, so it is as tall as BONE_HEIGHT_FRACTION of the line.
private const val BONE_INSET_FRACTION = (1f - BONE_HEIGHT_FRACTION) / 2f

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
    val lineHeight = rememberLineHeight(style)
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

/**
 * [TextLineSkeleton]'s bone as a modifier, for a text that keeps its own node while its value is
 * still coming: the same line height, width and bone, drawn on the text instead of beside it.
 */
@Composable
fun Modifier.textLineBone(
    style: TextStyle,
    widthFraction: Float = 0.5f,
): Modifier {
    val lineHeight = rememberLineHeight(style)
    return this
        .fillMaxWidth(widthFraction)
        .height(lineHeight)
        .padding(vertical = lineHeight * BONE_INSET_FRACTION)
        .shimmerEffect(shape = MaterialTheme.shapes.extraSmall)
        .clearAndSetSemantics {}
}

/** One line of [style] as tall as it lays out. */
@Composable
private fun rememberLineHeight(style: TextStyle): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(style, density) {
        with(density) {
            measurer
                .measure(LINE_SAMPLE, style, softWrap = false, maxLines = 1)
                .size.height
                .toDp()
        }
    }
}
