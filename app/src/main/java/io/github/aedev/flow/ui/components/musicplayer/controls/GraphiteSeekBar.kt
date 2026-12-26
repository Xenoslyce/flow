package io.github.aedev.flow.ui.components.musicplayer.controls

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.ui.theme.keyFace

/**
 * Fork (Milestone 2): Graphite's seek bar, a fader as the owner's launcher draws one. The track is a well recessed into
 * the panel, with engraved steps every twentieth and a longer one at each quarter; the played part fills it in the
 * accent; the thumb is a small raised keycap with an accent line down its middle. No waveform is drawn, since Flow
 * has none for a song to draw truthfully.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GraphiteSeekBar(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    interactionSource: MutableInteractionSource,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val well = colors.surfaceContainerLowest
    val accent = colors.primary
    val cap = colors.surfaceContainerHighest
    val engraving = colors.onSurface.copy(alpha = ENGRAVING_ALPHA)
    val sliderState = remember(valueRange) { SliderState(value, trackRange = valueRange) }
    sliderState.value = value
    Slider(
        state = sliderState,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = interactionSource,
        thumb = {
            Box(
                Modifier
                    .size(ThumbWidth, ThumbHeight)
                    .clip(ThumbShape)
                    .keyFace(cap, ThumbShape, graphite = true)
                    .drawBehind {
                        val line = 1.dp.toPx()
                        val top = size.height * LINE_INSET
                        drawRect(accent, topLeft = Offset((size.width - line) / 2f, top), size = Size(line, size.height - 2 * top))
                    },
            )
        },
        track = { state ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(TrackHeight)
                    .drawBehind {
                        val radius = CornerRadius(TrackRadius.toPx())
                        // The well: darker at its top edge, as light falls into a slot.
                        drawRoundRect(Brush.verticalGradient(listOf(mixDown(well), well)), cornerRadius = radius)
                        drawRoundRect(Color.White.copy(alpha = HAIR_ALPHA), cornerRadius = radius, style = Stroke(1.dp.toPx()))
                        val inset = FillInset.toPx()
                        val fillWidth = (size.width - 2 * inset) * state.coercedValueAsFraction
                        if (fillWidth > 0f) {
                            drawRoundRect(
                                accent,
                                topLeft = Offset(inset, inset),
                                size = Size(fillWidth, size.height - 2 * inset),
                                cornerRadius = CornerRadius(TrackRadius.toPx() - inset),
                            )
                        }
                        val tick = 1.dp.toPx()
                        for (step in 1 until STEPS) {
                            val x = inset + (size.width - 2 * inset) * step / STEPS
                            val quarter = step % (STEPS / 4) == 0
                            val length = size.height * if (quarter) QUARTER_TICK else STEP_TICK
                            drawRect(engraving, topLeft = Offset(x - tick / 2f, (size.height - length) / 2f), size = Size(tick, length))
                        }
                    },
            )
        },
        modifier = modifier.fillMaxWidth().height(SeekHeight),
    )
}

private fun mixDown(color: Color): Color = Color(color.red * WELL_TOP, color.green * WELL_TOP, color.blue * WELL_TOP, color.alpha)

private val SeekHeight = 40.dp
private val TrackHeight = 12.dp
private val TrackRadius = 4.dp
private val FillInset = 2.dp
private val ThumbWidth = 10.dp
private val ThumbHeight = 26.dp
private val ThumbShape = RoundedCornerShape(3.dp)
private const val STEPS = 20
private const val STEP_TICK = 0.34f
private const val QUARTER_TICK = 0.6f
private const val LINE_INSET = 0.22f
private const val ENGRAVING_ALPHA = 0.14f
private const val HAIR_ALPHA = 0.07f
private const val WELL_TOP = 0.7f
