package io.github.aedev.flow.ui.screens.music.collection

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.data.music.model.PlaylistDetails
import io.github.aedev.flow.ui.screens.music.DeviceAlbumCopiesViewModel
import io.github.aedev.flow.ui.screens.music.deviceCopiesShelf

/**
 * An album page's rows for the album's copies in the device library, so the files sit beside the
 * streaming release. Nothing for a playlist, and nothing while the page is being searched.
 */
@Composable
internal fun rememberDeviceCopiesRows(
    details: PlaylistDetails,
    kind: MusicCollectionKind?,
    isSearching: Boolean,
    callbacks: MusicCollectionCallbacks,
    copies: DeviceAlbumCopiesViewModel = hiltViewModel(),
): LazyListScope.() -> Unit {
    val isAlbum = kind == MusicCollectionKind.ALBUM
    LaunchedEffect(details.title, details.author, isAlbum) {
        if (isAlbum) copies.find(details.title, details.author)
    }
    val found by copies.copies.collectAsStateWithLifecycle()
    val shown = if (isAlbum && !isSearching) found else emptyList()
    return {
        deviceCopiesShelf(shown, callbacks.onOpenDeviceAlbum) { track, queue -> callbacks.onTrackClick(track, queue, details.title) }
    }
}
