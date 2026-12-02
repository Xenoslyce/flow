package io.github.aedev.flow.ui.components.shared.musicoverride

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.LibraryMusic
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.scrobble.override.MusicOverrides
import io.github.aedev.flow.player.GlobalPlayerState
import io.github.aedev.flow.ui.components.shared.FlowRowGroup
import io.github.aedev.flow.ui.components.shared.FlowSectionHeader
import io.github.aedev.flow.ui.components.shared.FlowSwitchRow
import io.github.aedev.flow.ui.components.shared.flowRowGroupShape
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionRow

/** Shorts and live streams are never a listen of a song, so they offer no switch. */
private fun Video.canScrobbleAsMusic(): Boolean = id.isNotBlank() && !isShort && !isLive

/** The two "treat as music" switches as rows of a video's menu; empty where they don't apply. */
@Composable
fun musicOverrideRows(
    video: Video,
    viewModel: MusicOverrideViewModel = hiltViewModel(),
): List<QuickActionRow> {
    if (!video.canScrobbleAsMusic()) return emptyList()
    val marks by viewModel.overrides.collectAsStateWithLifecycle()
    return listOfNotNull(
        QuickActionRow("music_override_video") { shape -> VideoSwitch(video, marks, viewModel, shape) },
        if (video.channelId.isNotBlank()) {
            QuickActionRow("music_override_channel") { shape -> ChannelSwitch(video, marks, viewModel, shape) }
        } else {
            null
        },
    )
}

/**
 * The same switches as a section of the player settings, for the video that is playing. The view
 * model is asked for only once there is a video to show, so a sheet with none needs no Hilt host.
 */
@Composable
fun MusicOverrideSection(video: Video?) {
    if (video == null || !video.canScrobbleAsMusic()) return
    MusicOverrideGroup(video)
}

@Composable
private fun MusicOverrideGroup(
    video: Video,
    viewModel: MusicOverrideViewModel = hiltViewModel(),
) {
    val marks by viewModel.overrides.collectAsStateWithLifecycle()
    val rows = if (video.channelId.isNotBlank()) 2 else 1
    FlowSectionHeader(stringResource(R.string.scrobbling_override_section))
    FlowRowGroup {
        VideoSwitch(video, marks, viewModel, flowRowGroupShape(0, rows))
        if (rows == 2) ChannelSwitch(video, marks, viewModel, flowRowGroupShape(1, rows))
    }
}

/** [MusicOverrideSection] for the video the player has open, once its details have loaded. */
@Composable
fun PlayingVideoMusicOverrideSection(playingVideoId: String?) {
    val video by GlobalPlayerState.currentVideo.collectAsStateWithLifecycle()
    MusicOverrideSection(video?.takeIf { it.id == playingVideoId })
}

@Composable
private fun VideoSwitch(
    video: Video,
    marks: MusicOverrides,
    viewModel: MusicOverrideViewModel,
    shape: Shape,
) {
    val byChannel = marks.marksChannel(video.channelId)
    FlowSwitchRow(
        title = stringResource(R.string.scrobbling_override_video),
        supportingText =
            stringResource(
                if (byChannel) R.string.scrobbling_override_video_by_channel else R.string.scrobbling_override_video_summary,
            ),
        checked = byChannel || marks.marksVideo(video.id),
        enabled = !byChannel,
        leadingIcon = Icons.Outlined.MusicNote,
        shape = shape,
        onCheckedChange = { viewModel.setVideo(video, it) },
    )
}

@Composable
private fun ChannelSwitch(
    video: Video,
    marks: MusicOverrides,
    viewModel: MusicOverrideViewModel,
    shape: Shape,
) {
    FlowSwitchRow(
        title = stringResource(R.string.scrobbling_override_channel),
        supportingText = stringResource(R.string.scrobbling_override_channel_summary, video.channelName),
        checked = marks.marksChannel(video.channelId),
        leadingIcon = Icons.Outlined.LibraryMusic,
        shape = shape,
        onCheckedChange = { viewModel.setChannel(video, it) },
    )
}
