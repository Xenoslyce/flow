package io.github.aedev.flow.ui.components.music.sheet

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalMediaIds
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.ExternalMusicIds
import io.github.aedev.flow.data.music.sources.MusicSourceKind
import io.github.aedev.flow.ui.components.shared.quickactions.QuickActionRow
import io.github.aedev.flow.ui.components.shared.quickactions.actionRow
import io.github.aedev.flow.ui.screens.music.MusicPlayerUiState
import io.github.aedev.flow.ui.screens.music.MusicPlayerViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Fork: the song menu's switch to a radio song's other copy, where its reason holds one: the
 * SoundCloud or Bandcamp song radio found when your file or YouTube Music's song plays instead,
 * and back again. Null for every other song.
 */
@Composable
internal fun radioCopyRow(
    track: MusicTrack,
    viewModel: MusicPlayerViewModel,
    onDismiss: () -> Unit,
): QuickActionRow? {
    val other by remember(viewModel, track.videoId) {
        viewModel.uiState.map { it.otherCopyOf(track.videoId) }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(viewModel.uiState.value.otherCopyOf(track.videoId))
    val copy = other ?: return null
    return actionRow(
        "radio_copy",
        Icons.Outlined.SwapHoriz,
        stringResource(copy.label),
        stringResource(R.string.radio_copy_switch_desc),
    ) {
        viewModel.playOtherRadioCopy(track)
        onDismiss()
    }
}

/** The other copy [videoId] can play, and which kind of copy it is. */
private data class OtherCopy(
    val track: MusicTrack,
    val downloaded: Boolean,
) {
    @get:StringRes
    val label: Int
        get() =
            when {
                ExternalMusicIds.kindOf(track.videoId) == MusicSourceKind.SOUNDCLOUD -> R.string.radio_play_soundcloud_copy
                ExternalMusicIds.kindOf(track.videoId) == MusicSourceKind.BANDCAMP -> R.string.radio_play_bandcamp_copy
                LocalMediaIds.isLocal(track.videoId) -> R.string.radio_play_file_copy
                downloaded -> R.string.radio_play_download_copy
                track.isVideoSong -> R.string.radio_play_video_copy
                else -> R.string.radio_play_youtube_music_copy
            }
}

private fun MusicPlayerUiState.otherCopyOf(videoId: String): OtherCopy? =
    radioReasons[videoId]?.original?.let { OtherCopy(it, it.videoId in downloadedTrackIds) }
