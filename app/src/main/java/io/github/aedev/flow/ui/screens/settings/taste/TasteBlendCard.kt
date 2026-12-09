package io.github.aedev.flow.ui.screens.settings.taste

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.aedev.flow.R
import io.github.aedev.flow.ui.components.shared.FlowFilterChip
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The two dials behind the listening blend: how much of the shelf is new, and how
 * far the new part is allowed to wander. Presets cover the common tastes, the
 * sliders cover everything between them.
 */
@Composable
internal fun MusicBlendCard(
    music: MusicTaste,
    actions: TasteActions,
) {
    val auto = music.blendDiscovery < 0f
    val discovery = (if (auto) music.appetite else music.blendDiscovery).coerceIn(0f, 1f)
    val wild = music.blendWild.coerceIn(0f, 1f)
    val counts = blendPreview(discovery, wild)
    val preview =
        stringResource(
            R.string.taste_music_blend_preview,
            counts[0],
            counts[1],
            counts[2],
            BLEND_PREVIEW_SONGS,
        )

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringResource(R.string.taste_music_blend_detail),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BlendSlider(
                title = stringResource(R.string.taste_music_discovery),
                value = discovery,
                onChange = { actions.onBlendPreview(it, wild) },
                onFinished = actions.onBlendCommit,
            )
            BlendSlider(
                title = stringResource(R.string.taste_music_curveballs),
                value = wild,
                onChange = { actions.onBlendPreview(discovery, it) },
                onFinished = actions.onBlendCommit,
            )
            Text(
                text = preview,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FlowFilterChip(
                    label = stringResource(R.string.taste_music_blend_auto),
                    selected = auto,
                    onClick = { actions.onBlendPreset(BLEND_AUTO, wild) },
                )
                FlowFilterChip(
                    label = stringResource(R.string.taste_music_blend_comfort),
                    selected = !auto && discovery.near(BLEND_COMFORT) && wild.near(BLEND_COMFORT_WILD),
                    onClick = { actions.onBlendPreset(BLEND_COMFORT, BLEND_COMFORT_WILD) },
                )
                FlowFilterChip(
                    label = stringResource(R.string.taste_music_blend_balanced),
                    selected = !auto && discovery.near(BLEND_BALANCED) && wild.near(BLEND_BALANCED_WILD),
                    onClick = { actions.onBlendPreset(BLEND_BALANCED, BLEND_BALANCED_WILD) },
                )
                FlowFilterChip(
                    label = stringResource(R.string.taste_music_blend_wild),
                    selected = !auto && discovery.near(BLEND_ADVENTURE) && wild.near(BLEND_ADVENTURE_WILD),
                    onClick = { actions.onBlendPreset(BLEND_ADVENTURE, BLEND_ADVENTURE_WILD) },
                )
            }
        }
    }
}

@Composable
private fun BlendSlider(
    title: String,
    value: Float,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = value.percentLabel(),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(
            value = value,
            onValueChange = onChange,
            onValueChangeFinished = onFinished,
        )
    }
}

/** Known / fresh / wild counts in a ten-song stretch, the way the card explains itself. */
private fun blendPreview(
    discovery: Float,
    wild: Float,
): IntArray {
    val knownCount = songsOutOfTen(1f - discovery).coerceIn(0, BLEND_PREVIEW_SONGS)
    // Rounding each share separately can describe eleven songs; wild takes what is
    // left after the known share, and fresh is whatever remains of the ten.
    val wildCount =
        songsOutOfTen(discovery * wild)
            .coerceIn(0, BLEND_PREVIEW_SONGS - knownCount)
    val freshCount = BLEND_PREVIEW_SONGS - knownCount - wildCount
    return intArrayOf(knownCount, freshCount, wildCount)
}

/** 0.85f is a hair above 0.85, so its 15% share lands just under 1.5; round the shown share. */
private fun songsOutOfTen(share: Float): Int = (share * BLEND_PREVIEW_SONGS + COUNT_EPSILON).roundToInt()

private fun Float.near(target: Float): Boolean = abs(this - target) < PRESET_TOLERANCE

private const val BLEND_PREVIEW_SONGS = 10
private const val COUNT_EPSILON = 0.001f
private const val PRESET_TOLERANCE = 0.02f
private const val BLEND_AUTO = -1f
private const val BLEND_COMFORT = 0.15f
private const val BLEND_COMFORT_WILD = 0.20f
private const val BLEND_BALANCED = 0.45f
private const val BLEND_BALANCED_WILD = 0.40f
private const val BLEND_ADVENTURE = 0.85f
private const val BLEND_ADVENTURE_WILD = 0.80f
