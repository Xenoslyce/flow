package io.github.aedev.flow.ui.screens.music.collection

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.music.model.PlaylistDetails
import io.github.aedev.flow.data.music.pages.SourcePage
import io.github.aedev.flow.data.music.pages.SourcePageOrigin
import io.github.aedev.flow.ui.components.shared.ArtworkThumbnail
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.screens.library.LocalAlbumLinksViewModel
import io.github.aedev.flow.ui.screens.library.StreamingAlbum
import io.github.aedev.flow.ui.screens.music.DeviceAlbumCopiesViewModel
import io.github.aedev.flow.ui.screens.music.deviceCopiesShelf

/**
 * An album page's rows for the album's copies in the device library, so the files sit beside the
 * streaming release. A device album's own page gets the row to its YouTube Music release instead.
 * Nothing for a playlist, and nothing while the page is being searched.
 */
@Composable
internal fun rememberDeviceCopiesRows(
    details: PlaylistDetails,
    state: MusicCollectionUiState,
    isSearching: Boolean,
    callbacks: MusicCollectionCallbacks,
    copies: DeviceAlbumCopiesViewModel = hiltViewModel(),
    links: LocalAlbumLinksViewModel = hiltViewModel(),
): LazyListScope.() -> Unit {
    val isAlbum = state.kind == MusicCollectionKind.ALBUM
    val onDevice = state.source?.origin == SourcePageOrigin.DEVICE
    // A device album credits its artist in the author line and keeps its year in the description.
    val artist = details.author
    LaunchedEffect(details.title, artist, isAlbum, onDevice) {
        when {
            !isAlbum -> Unit

            onDevice -> links.find(details.title, artist)

            // Fork: an album with no artist credit (yet) matches no copies, never every album sharing its title.
            else -> if (artist.isNotBlank()) copies.find(details.title, artist)
        }
    }
    val found by copies.copies.collectAsStateWithLifecycle()
    val release by links.youTube.collectAsStateWithLifecycle()
    val shown = if (isAlbum && !onDevice && !isSearching) found else emptyList()
    val youTube = release.takeIf { isAlbum && onDevice && !isSearching }
    val openDeviceAlbum = callbacks.onOpenDeviceAlbum ?: { key -> callbacks.onCollectionClick(SourcePage.DeviceAlbum(key).id) }
    return {
        if (youTube != null) youTubeAlbumRow(youTube, callbacks.onCollectionClick)
        deviceCopiesShelf(shown, openDeviceAlbum) { track, queue -> callbacks.onTrackClick(track, queue, details.title) }
    }
}

private fun LazyListScope.youTubeAlbumRow(
    release: StreamingAlbum,
    onOpen: (String) -> Unit,
) {
    item(key = "youtube_album", contentType = "youtube_album") {
        FlowNavRow(
            title = stringResource(R.string.local_open_on_youtube_music),
            supportingText = release.artist.takeIf(String::isNotBlank)?.let { "${release.title} · $it" } ?: release.title,
            onClick = { onOpen(release.id) },
            leadingContent = { ArtworkThumbnail(thumbnailUrl = release.thumbnailUrl) },
        )
    }
}
