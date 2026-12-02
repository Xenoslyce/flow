package io.github.aedev.flow.ui.screens.settings.scrobbling

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.data.scrobble.override.MusicOverrides
import io.github.aedev.flow.ui.components.settings.SettingsListScope
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.FlowSwitchRow
import io.github.aedev.flow.ui.components.shared.musicoverride.MusicOverrideViewModel

/**
 * Every video and channel marked "treat as music", newest first, each with its switch on: turning
 * one off unmarks it. Marking happens in a video's menu and the player settings.
 */
internal fun SettingsListScope.musicOverrideGroup(
    marks: MusicOverrides,
    viewModel: MusicOverrideViewModel,
) {
    group(key = "scrobbling.overrides", header = R.string.scrobbling_override_group, footer = R.string.scrobbling_override_group_footer) {
        if (marks.isEmpty) {
            row("scrobbling.overrides.empty") { shape ->
                FlowNavRow(
                    title = stringResource(R.string.scrobbling_override_empty),
                    supportingText = stringResource(R.string.scrobbling_override_empty_summary),
                    leadingIcon = Icons.Outlined.MusicNote,
                    showChevron = false,
                    shape = shape,
                    onClick = {},
                )
            }
        }
        marks.channels.asReversed().forEach { channel ->
            row("scrobbling.overrides.channel.${channel.id}") { shape ->
                FlowSwitchRow(
                    title = channel.name.ifBlank { channel.id },
                    supportingText = stringResource(R.string.scrobbling_override_channel_entry),
                    checked = true,
                    leadingIcon = Icons.Outlined.LibraryMusic,
                    shape = shape,
                    onCheckedChange = { on -> viewModel.setChannel(channel, on) },
                )
            }
        }
        marks.videos.asReversed().forEach { video ->
            row("scrobbling.overrides.video.${video.id}") { shape ->
                FlowSwitchRow(
                    title = video.title.ifBlank { video.id },
                    supportingText = video.channel.takeIf { it.isNotBlank() },
                    checked = true,
                    leadingIcon = Icons.Outlined.MusicNote,
                    shape = shape,
                    onCheckedChange = { on -> viewModel.setVideo(video, on) },
                )
            }
        }
    }
}
