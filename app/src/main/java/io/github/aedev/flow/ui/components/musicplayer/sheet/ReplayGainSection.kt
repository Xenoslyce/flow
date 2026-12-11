package io.github.aedev.flow.ui.components.musicplayer.sheet

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.player.audio.ReplayGain
import io.github.aedev.flow.player.audio.ReplayGainMode
import io.github.aedev.flow.ui.components.equalizer.PanelRow
import io.github.aedev.flow.ui.components.shared.FlowChoice
import io.github.aedev.flow.ui.components.shared.FlowChoiceDialog
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.FlowRowGroup
import io.github.aedev.flow.ui.components.shared.FlowSectionHeader
import io.github.aedev.flow.ui.components.shared.flowRowGroupShape
import kotlin.math.roundToInt

private val GainRowPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)

/** ReplayGain for files on this device: which gain to use, a preamp, and a level for untagged files until they are measured. */
@Composable
fun ReplayGainSection(viewModel: ReplayGainViewModel = hiltViewModel()) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    var choosingMode by rememberSaveable { mutableStateOf(false) }
    val rows = if (settings.mode == ReplayGainMode.OFF) 1 else 3

    FlowSectionHeader(stringResource(R.string.replaygain_section))
    FlowRowGroup {
        FlowNavRow(
            title = stringResource(R.string.replaygain_title),
            supportingText = modeDetail(settings.mode),
            trailingText = modeLabel(settings.mode),
            onClick = { choosingMode = true },
            leadingIcon = Icons.Outlined.AudioFile,
            shape = flowRowGroupShape(0, rows),
        )
        if (rows > 1) {
            GainSliderRow(
                title = R.string.replaygain_preamp,
                supportingText = stringResource(R.string.replaygain_preamp_lift_desc, ReplayGain.FILE_MAX_LIFT_DB.roundToInt()),
                db = settings.preampDb,
                range = ReplayGain.PREAMP_RANGE,
                onCommit = viewModel::setPreampDb,
                shape = flowRowGroupShape(1, rows),
            )
            GainSliderRow(
                title = R.string.replaygain_untagged,
                supportingText = stringResource(R.string.replaygain_untagged_unmeasured_desc),
                db = settings.untaggedDb,
                range = ReplayGain.UNTAGGED_RANGE,
                onCommit = viewModel::setUntaggedDb,
                shape = flowRowGroupShape(2, rows),
            )
        }
    }

    if (choosingMode) {
        FlowChoiceDialog(
            title = stringResource(R.string.replaygain_title),
            description = stringResource(R.string.replaygain_desc_measured),
            options = ReplayGainMode.entries.map { FlowChoice(it, modeLabel(it), modeDetail(it)) },
            selected = settings.mode,
            onSelect = viewModel::setMode,
            onDismiss = { choosingMode = false },
            searchable = false,
        )
    }
}

@Composable
private fun modeLabel(mode: ReplayGainMode): String =
    stringResource(
        when (mode) {
            ReplayGainMode.OFF -> R.string.replaygain_mode_off
            ReplayGainMode.AUTO -> R.string.replaygain_mode_auto
            ReplayGainMode.TRACK -> R.string.replaygain_mode_track
            ReplayGainMode.ALBUM -> R.string.replaygain_mode_album
        },
    )

@Composable
private fun modeDetail(mode: ReplayGainMode): String =
    stringResource(
        when (mode) {
            ReplayGainMode.OFF -> R.string.replaygain_mode_off_desc
            ReplayGainMode.AUTO -> R.string.replaygain_mode_auto_desc
            ReplayGainMode.TRACK -> R.string.replaygain_mode_track_desc
            ReplayGainMode.ALBUM -> R.string.replaygain_mode_album_desc
        },
    )

/** A whole-decibel slider that saves when it is let go, not on every step. */
@Composable
private fun GainSliderRow(
    @StringRes title: Int,
    supportingText: String,
    db: Float,
    range: ClosedFloatingPointRange<Float>,
    onCommit: (Float) -> Unit,
    shape: Shape,
) {
    var value by remember(db) { mutableFloatStateOf(db) }
    PanelRow(shape = shape) {
        Column(modifier = Modifier.fillMaxWidth().padding(GainRowPadding)) {
            Text(stringResource(title, signedDb(value)), style = MaterialTheme.typography.bodyLarge)
            Text(
                supportingText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
                value = value,
                onValueChange = { value = it.roundToInt().toFloat() },
                onValueChangeFinished = { onCommit(value) },
                valueRange = range,
                steps = (range.endInclusive - range.start).roundToInt() - 1,
            )
        }
    }
}

private fun signedDb(db: Float): String = db.roundToInt().let { if (it > 0) "+$it" else "$it" }
