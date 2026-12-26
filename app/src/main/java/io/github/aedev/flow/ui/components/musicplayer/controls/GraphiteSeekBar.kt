package io.github.aedev.flow.ui.components.musicplayer.controls

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.player.EnhancedMusicPlayerManager
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/**
 * Fork (Milestone 2): Graphite's seek bar, drawn as the owner's launcher draws the Deck's: a row of bars every 5 dp,
 * 3 dp wide, their heights a pattern hashed from the song's title (the launcher's own formula), the played part in the
 * accent and the rest a faint grey, with a 2 dp playhead line. It's a pattern, not the song's real loudness, which Flow
 * doesn't measure. Drag across it to seek.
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
    val accent = colors.primary
    val rest = colors.onSurfaceVariant.copy(alpha = REST_ALPHA)
    val head = colors.onSurface
    val track by EnhancedMusicPlayerManager.currentTrack.collectAsStateWithLifecycle()
    val title = track?.title.orEmpty()
    val sliderState = remember(valueRange) { SliderState(value, trackRange = valueRange) }
    sliderState.value = value
    Slider(
        state = sliderState,
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        interactionSource = interactionSource,
        thumb = { Spacer(Modifier.width(HeadWidth).height(WaveHeight)) },
        track = { state ->
            Canvas(Modifier.fillMaxWidth().height(WaveHeight)) {
                val step = Step.toPx()
                val bar = Bar.toPx()
                val count = floor(size.width / step).toInt()
                val frac = state.coercedValueAsFraction
                val seed = titleHash(title, 1)
                val radius = CornerRadius(bar / 2f)
                for (i in 0 until count) {
                    val shape = (0.5 + 0.5 * sin(i * WAVE_RATE + seed * SEED_SPAN)) * (HASH_FLOOR + HASH_SPAN * titleHash(title, i))
                    val height = max(MinBar.toPx(), (size.height * (BASE + SPAN * shape)).toFloat())
                    drawRoundRect(
                        color = if (i.toFloat() / max(1, count) < frac) accent else rest,
                        topLeft = Offset(i * step, (size.height - height) / 2f),
                        size = Size(bar, height),
                        cornerRadius = radius,
                    )
                }
                val line = HeadWidth.toPx()
                drawRoundRect(
                    color = head,
                    topLeft = Offset(size.width * frac - line / 2f, 0f),
                    size = Size(line, size.height),
                    cornerRadius = CornerRadius(line / 2f),
                )
            }
        },
        modifier = modifier.fillMaxWidth().height(WaveHeight),
    )
}

/** The launcher's `hash(text, n)` in spirit: a steady 0..1 for a text and a number, the same every time. */
internal fun titleHash(
    text: String,
    n: Int,
): Double {
    var x = text.hashCode() * MIX_A + n * MIX_B
    x = x xor (x ushr SHIFT_A)
    x *= MIX_C
    x = x xor (x ushr SHIFT_B)
    x *= MIX_D
    x = x xor (x ushr SHIFT_A)
    return (x and LOW_BITS).toDouble() / (LOW_BITS + 1).toDouble()
}

private val WaveHeight = 40.dp
private val Step = 5.dp
private val Bar = 3.dp
private val MinBar = 2.dp
private val HeadWidth = 2.dp
private const val REST_ALPHA = 0.28f
private const val BASE = 0.22
private const val SPAN = 0.78
private const val HASH_FLOOR = 0.45
private const val HASH_SPAN = 0.55
private const val WAVE_RATE = 0.37
private const val SEED_SPAN = 6.3
private const val MIX_A = -0x61c88647
private const val MIX_B = 0x27d4eb2d
private const val MIX_C = -0x7a143595
private const val MIX_D = -0x3d4d51cb
private const val SHIFT_A = 16
private const val SHIFT_B = 13
private const val LOW_BITS = 0xFFFFFF
