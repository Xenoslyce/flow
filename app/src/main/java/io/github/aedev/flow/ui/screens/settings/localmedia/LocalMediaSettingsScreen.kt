package io.github.aedev.flow.ui.screens.settings.localmedia

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOff
import androidx.compose.material.icons.outlined.MicOff
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalMediaSettings
import io.github.aedev.flow.ui.components.settings.SettingsPage
import io.github.aedev.flow.ui.components.settings.choice
import io.github.aedev.flow.ui.components.settings.info
import io.github.aedev.flow.ui.components.settings.switch
import io.github.aedev.flow.ui.components.shared.FlowChoice
import io.github.aedev.flow.ui.components.shared.FlowChoiceDialog
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.screens.settings.index.LocalMediaIndex

/** What Local media leaves out, which folders the viewer hid, and the way to the tag repair and artist names pages. */
@Composable
internal fun LocalMediaSettingsScreen(
    onBack: (() -> Unit)?,
    highlight: String?,
    onOpenTagRepair: () -> Unit,
    onOpenArtistNames: () -> Unit,
    viewModel: LocalMediaSettingsViewModel = hiltViewModel(),
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val hidden by viewModel.hiddenFolders.collectAsStateWithLifecycle()
    var pickingMinimum by rememberSaveable { mutableStateOf(false) }
    val noHiddenFolders = stringResource(R.string.local_setting_no_hidden_folders)

    SettingsPage(
        title = stringResource(R.string.settings_local_media_title),
        onBack = onBack,
        highlight = highlight,
    ) {
        group(key = "local_media.rules", header = R.string.settings_local_media_title) {
            switch(LocalMediaIndex.hideAppAudio, settings.hideAppAudio, viewModel::setHideAppAudio, icon = Icons.Outlined.MicOff)
            choice(LocalMediaIndex.minAudio, onClick = { pickingMinimum = true }, icon = Icons.Outlined.Timer) {
                minimumLabel(settings.minAudioSeconds)
            }
        }
        group(key = "local_media.repair", header = R.string.local_repair_section) {
            row("local_media.repair_action") { shape ->
                FlowNavRow(
                    title = stringResource(R.string.local_repair_action),
                    supportingText = stringResource(R.string.local_repair_action_summary),
                    onClick = onOpenTagRepair,
                    shape = shape,
                )
            }
            row("local_media.artist_names") { shape ->
                FlowNavRow(
                    title = stringResource(R.string.settings_artist_names_title),
                    supportingText = stringResource(R.string.settings_artist_names_summary),
                    onClick = onOpenArtistNames,
                    shape = shape,
                )
            }
        }
        group(key = "local_media.folders", header = R.string.local_setting_hidden_folders) {
            if (hidden.isEmpty()) {
                info(LocalMediaIndex.hiddenFolders, value = noHiddenFolders)
            } else {
                hidden.forEach { folder ->
                    row("local_media.folder.${folder.id}") { shape ->
                        FlowNavRow(
                            title = folder.name,
                            onClick = { viewModel.showFolder(folder.id) },
                            leadingIcon = Icons.Outlined.FolderOff,
                            shape = shape,
                            trailingContent = {
                                TextButton(
                                    onClick = { viewModel.showFolder(folder.id) },
                                ) { Text(stringResource(R.string.local_setting_show_folder)) }
                            },
                        )
                    }
                }
            }
        }
    }

    if (pickingMinimum) {
        FlowChoiceDialog(
            title = stringResource(R.string.local_setting_min_audio),
            options = LocalMediaSettings.MIN_AUDIO_CHOICES.map { FlowChoice(it, minimumLabel(it)) },
            selected = settings.minAudioSeconds,
            onSelect = viewModel::setMinAudioSeconds,
            onDismiss = { pickingMinimum = false },
        )
    }
}

@Composable
private fun minimumLabel(seconds: Int): String =
    if (seconds <= 0) {
        stringResource(R.string.local_setting_min_audio_off)
    } else {
        pluralStringResource(R.plurals.local_setting_seconds, seconds, seconds)
    }
