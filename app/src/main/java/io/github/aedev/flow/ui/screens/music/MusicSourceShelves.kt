package io.github.aedev.flow.ui.screens.music

import androidx.annotation.StringRes
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.music.header.MusicSectionAction
import io.github.aedev.flow.ui.components.music.section.MusicShelfContentType
import io.github.aedev.flow.ui.components.music.section.MusicTrackCardShelf

/**
 * What the Music page draws from the sources beside YouTube, already collected by the screen:
 * the device's newest songs and the SoundCloud and Bandcamp charts. [onOpenDevice] opens the whole
 * device library; null leaves the device shelf without a See all.
 */
@Immutable
internal class MusicSourceShelfState(
    val device: List<MusicTrack>,
    val soundCloud: List<MusicTrack>,
    val bandcamp: List<MusicTrack>,
    val onOpenDevice: (() -> Unit)?,
    val onSoundCloudShown: () -> Unit,
    val onBandcampShown: () -> Unit,
)

/** The device's newest songs, near the top of the page beside the rest of the viewer's own music. */
internal fun LazyListScope.deviceShelf(
    state: MusicSourceShelfState,
    downloaded: Set<String>,
    onSongClick: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onTrackMenu: (MusicTrack) -> Unit,
) {
    if (state.device.isEmpty()) return
    item(key = "source_device", contentType = MusicShelfContentType.TrackCards) {
        val title = stringResource(R.string.music_source_on_device)
        MusicTrackCardShelf(
            title = title,
            subtitle = stringResource(R.string.music_home_device_subtitle),
            tracks = state.device,
            keyNamespace = "source_device",
            downloadedTrackIds = downloaded,
            onTrackClick = { onSongClick(it, state.device, title) },
            onTrackMenu = onTrackMenu,
            action = state.onOpenDevice?.let { MusicSectionAction.SeeAll(it) },
        )
    }
}

/**
 * SoundCloud's New & hot and Bandcamp's best sellers. Each shelf asks for its songs the first time
 * it comes into view, so a visit that never scrolls this far reads neither site.
 */
internal fun LazyListScope.webSourceShelves(
    state: MusicSourceShelfState,
    onSongClick: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onTrackMenu: (MusicTrack) -> Unit,
) {
    webShelf(
        key = "source_soundcloud",
        titleRes = R.string.music_home_soundcloud,
        subtitleRes = R.string.music_home_soundcloud_subtitle,
        tracks = state.soundCloud,
        onShown = state.onSoundCloudShown,
        onSongClick = onSongClick,
        onTrackMenu = onTrackMenu,
    )
    webShelf(
        key = "source_bandcamp",
        titleRes = R.string.music_home_bandcamp,
        subtitleRes = R.string.music_home_bandcamp_subtitle,
        tracks = state.bandcamp,
        onShown = state.onBandcampShown,
        onSongClick = onSongClick,
        onTrackMenu = onTrackMenu,
    )
}

private fun LazyListScope.webShelf(
    key: String,
    @StringRes titleRes: Int,
    @StringRes subtitleRes: Int,
    tracks: List<MusicTrack>,
    onShown: () -> Unit,
    onSongClick: (MusicTrack, List<MusicTrack>, String?) -> Unit,
    onTrackMenu: (MusicTrack) -> Unit,
) {
    item(key = key, contentType = MusicShelfContentType.Discovery) {
        LaunchedEffect(Unit) { onShown() }
        val title = stringResource(titleRes)
        MusicTrackCardShelf(
            title = title,
            subtitle = stringResource(subtitleRes),
            tracks = tracks,
            keyNamespace = key,
            onTrackClick = { onSongClick(it, tracks, title) },
            onTrackMenu = onTrackMenu,
        )
    }
}
