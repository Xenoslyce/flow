package io.github.aedev.flow.ui.screens.music

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalSearchState
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.shared.FlowConnectedToggleGroup
import io.github.aedev.flow.ui.components.shared.FlowToggleOption

/** The Music tab's source switch: YouTube, the songs already on this device, or SoundCloud and Bandcamp. */
@Composable
internal fun MusicSourceChips(
    source: MusicSource,
    onSelect: (MusicSource) -> Unit,
    modifier: Modifier = Modifier,
) {
    FlowConnectedToggleGroup(
        options =
            listOf(
                FlowToggleOption(MusicSource.YOUTUBE, stringResource(R.string.music_source_youtube)),
                FlowToggleOption(MusicSource.ON_DEVICE, stringResource(R.string.music_source_on_device)),
                FlowToggleOption(MusicSource.WEB, stringResource(R.string.music_source_web)),
            ),
        selected = source,
        onSelected = onSelect,
        modifier = modifier,
    )
}

/** The On this device hierarchy: sections with live counts, and one grouped search. */
@Composable
internal fun OnDeviceMusicPane(
    source: MusicSource,
    onSelectSource: (MusicSource) -> Unit,
    music: OnDeviceMusic?,
    query: String,
    onQueryChange: (String) -> Unit,
    search: LocalSearchState,
    onTrackPlay: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onLongPressTrack: (MusicTrack) -> Unit,
    topPadding: Dp,
    onOpenAlbum: (String) -> Unit,
    onOpenArtist: (String) -> Unit,
) {
    LocalMusicBrowser(
        source = source,
        onSelectSource = onSelectSource,
        music = music,
        query = query,
        onQueryChange = onQueryChange,
        search = search,
        onTrackPlay = onTrackPlay,
        onLongPressTrack = onLongPressTrack,
        onOpenAlbum = onOpenAlbum,
        onOpenArtist = onOpenArtist,
        topPadding = topPadding,
    )
}
