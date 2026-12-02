package io.github.aedev.flow.ui.screens.settings.playback

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.player.audio.HiResOutputSetting
import io.github.aedev.flow.ui.components.musicplayer.sheet.ReplayGainSection
import io.github.aedev.flow.ui.components.settings.SettingsGroupScope
import io.github.aedev.flow.ui.components.settings.isNew
import io.github.aedev.flow.ui.components.shared.FlowModalSheetDefaults
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.FlowSheetHeader
import io.github.aedev.flow.ui.components.shared.FlowSwitchRow
import io.github.aedev.flow.ui.components.shared.rememberFlowSheetState
import io.github.aedev.flow.ui.screens.settings.index.PlaybackIndex
import kotlinx.coroutines.flow.StateFlow

/** Fork: the music player's hi-res and ReplayGain options, also here so Settings and its search find them. */
internal fun SettingsGroupScope.forkMusicRows(normalizeVolume: StateFlow<Boolean>) {
    entryRow(PlaybackIndex.musicHiResOutput) { shape -> HiResOutputRow(shape) }
    entryRow(PlaybackIndex.musicReplayGain) { shape -> ReplayGainRow(normalizeVolume, shape) }
    entryRow(PlaybackIndex.musicTitleSeeding) { shape -> MusicTitleSeedingSwitch(PlaybackIndex.musicTitleSeeding, shape) }
    entryRow(PlaybackIndex.odesliLinks) { shape -> OdesliLinksSwitch(PlaybackIndex.odesliLinks, shape) }
}

@Composable
private fun HiResOutputRow(shape: Shape) {
    val context = LocalContext.current
    val setting = remember { HiResOutputSetting(context) }
    var enabled by remember { mutableStateOf(setting.isEnabled()) }
    FlowSwitchRow(
        title = stringResource(R.string.music_hires_output_title),
        supportingText = stringResource(R.string.music_hires_output_desc),
        checked = enabled,
        onCheckedChange = { on ->
            enabled = on
            setting.setEnabled(on)
        },
        leadingIcon = Icons.Filled.HighQuality,
        shape = shape,
        titleBadge = PlaybackIndex.musicHiResOutput.isNew(),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReplayGainRow(
    normalizeVolume: StateFlow<Boolean>,
    shape: Shape,
) {
    val normalizing by normalizeVolume.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    FlowNavRow(
        title = stringResource(R.string.replaygain_title),
        supportingText = stringResource(if (normalizing) R.string.replaygain_desc else R.string.replaygain_needs_normalize),
        leadingIcon = Icons.Outlined.AudioFile,
        enabled = normalizing,
        shape = shape,
        titleBadge = PlaybackIndex.musicReplayGain.isNew(),
        onClick = { open = true },
    )
    if (!open) return
    ModalBottomSheet(
        onDismissRequest = { open = false },
        sheetState = rememberFlowSheetState(),
        modifier = FlowModalSheetDefaults.modifier,
        contentWindowInsets = FlowModalSheetDefaults.contentWindowInsets,
    ) {
        Column(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
        ) {
            FlowSheetHeader(title = stringResource(R.string.replaygain_title), onClose = { open = false }, showDragHandle = false)
            ReplayGainSection()
        }
    }
}
