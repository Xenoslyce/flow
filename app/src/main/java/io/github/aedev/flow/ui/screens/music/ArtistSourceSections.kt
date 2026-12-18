package io.github.aedev.flow.ui.screens.music

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import io.github.aedev.flow.R
import io.github.aedev.flow.data.localmedia.LocalAlbum
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.ui.components.music.header.MusicSectionAction
import io.github.aedev.flow.ui.components.music.item.MusicCollectionCard
import io.github.aedev.flow.ui.components.music.section.MusicShelf
import io.github.aedev.flow.ui.components.music.section.MusicShelfContentType
import io.github.aedev.flow.ui.components.music.section.MusicTrackCardShelf

/**
 * The artist's albums on this device, released or not, beside the ones a streaming page lists.
 * A card opens the device album when [onOpenAlbum] is given, and plays it otherwise. See all opens
 * the device artist when [onOpenArtist] is given.
 */
internal fun LazyListScope.deviceAlbumShelf(
    device: DeviceArtist,
    onOpenAlbum: ((String) -> Unit)?,
    onOpenArtist: ((String) -> Unit)?,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
) {
    if (device.albums.isEmpty()) return
    item(key = "device_albums", contentType = MusicShelfContentType.Collections) {
        MusicShelf(
            title = stringResource(R.string.artist_on_device),
            subtitle = stringResource(R.string.artist_on_device_subtitle),
            items = device.albums,
            key = { "device_album:${it.key}" },
            action = device.key?.let { key -> onOpenArtist?.let { open -> MusicSectionAction.SeeAll { open(key) } } },
        ) { album -> DeviceAlbumCard(album, onOpenAlbum, onTrackClick) }
    }
}

/** A streaming album's copies in the device library, on that album's page. */
internal fun LazyListScope.deviceCopiesShelf(
    copies: List<LocalAlbum>,
    onOpenAlbum: ((String) -> Unit)?,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
) {
    if (copies.isEmpty()) return
    item(key = "device_copies", contentType = MusicShelfContentType.Collections) {
        MusicShelf(
            title = stringResource(R.string.artist_on_device),
            subtitle = stringResource(R.string.album_on_device_subtitle),
            items = copies,
            key = { "device_copy:${it.key}" },
        ) { album -> DeviceAlbumCard(album, onOpenAlbum, onTrackClick) }
    }
}

/** The artist's device songs outside the albums above: features on other albums, and loose tracks. */
internal fun LazyListScope.deviceSongShelf(
    device: DeviceArtist,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
    onTrackMenu: (MusicTrack) -> Unit,
) {
    if (device.songs.isEmpty()) return
    item(key = "device_songs", contentType = MusicShelfContentType.TrackCards) {
        MusicTrackCardShelf(
            title = stringResource(R.string.artist_device_songs),
            subtitle = stringResource(R.string.artist_device_songs_subtitle),
            tracks = device.songs,
            keyNamespace = "device_songs",
            onTrackClick = { onTrackClick(it, device.songs) },
            onTrackMenu = onTrackMenu,
        )
    }
}

/** A web shelf for hits that carry this artist's name but could not prove this artist's account. */
internal enum class ArtistSameNameShelf {
    SoundCloud,
    Bandcamp,
}

/** The same-name shelves to show for [sources], SoundCloud first as on the main shelves. */
internal fun sameNameShelves(sources: ArtistSources): List<ArtistSameNameShelf> =
    listOfNotNull(
        ArtistSameNameShelf.SoundCloud.takeIf { sources.soundCloudSameName.isNotEmpty() },
        ArtistSameNameShelf.Bandcamp.takeIf { sources.bandcampSameName.isNotEmpty() },
    )

/**
 * The artist's SoundCloud uploads and Bandcamp tracks. Both sites are read the first time this
 * part of the page scrolls into view, so a visit that never gets this far reads neither; a site
 * with nothing credited to the artist shows no shelf. After the main shelves, whatever carried
 * the name without proving the account gets a same-name shelf of its own, likewise only when
 * there is anything to show in it.
 */
internal fun LazyListScope.artistWebShelves(
    sources: ArtistSources,
    onShown: () -> Unit,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
    onTrackMenu: (MusicTrack) -> Unit,
) {
    item(key = "artist_web", contentType = MusicShelfContentType.Discovery) {
        LaunchedEffect(Unit) { onShown() }
        Column {
            MusicTrackCardShelf(
                title = stringResource(R.string.artist_on_soundcloud),
                subtitle = stringResource(R.string.artist_on_soundcloud_subtitle),
                tracks = sources.soundCloud,
                keyNamespace = "artist_soundcloud",
                onTrackClick = { onTrackClick(it, sources.soundCloud) },
                onTrackMenu = onTrackMenu,
            )
            MusicTrackCardShelf(
                title = stringResource(R.string.artist_on_bandcamp),
                subtitle = stringResource(R.string.artist_on_bandcamp_subtitle),
                tracks = sources.bandcamp,
                keyNamespace = "artist_bandcamp",
                onTrackClick = { onTrackClick(it, sources.bandcamp) },
                onTrackMenu = onTrackMenu,
            )
            sameNameShelves(sources).forEach { shelf ->
                when (shelf) {
                    ArtistSameNameShelf.SoundCloud -> {
                        MusicTrackCardShelf(
                            title = stringResource(R.string.artist_same_name_on_soundcloud),
                            subtitle = stringResource(R.string.artist_same_name_on_soundcloud_subtitle),
                            tracks = sources.soundCloudSameName,
                            keyNamespace = "artist_soundcloud_same_name",
                            onTrackClick = { onTrackClick(it, sources.soundCloudSameName) },
                            onTrackMenu = onTrackMenu,
                        )
                    }

                    ArtistSameNameShelf.Bandcamp -> {
                        MusicTrackCardShelf(
                            title = stringResource(R.string.artist_same_name_on_bandcamp),
                            subtitle = stringResource(R.string.artist_same_name_on_bandcamp_subtitle),
                            tracks = sources.bandcampSameName,
                            keyNamespace = "artist_bandcamp_same_name",
                            onTrackClick = { onTrackClick(it, sources.bandcampSameName) },
                            onTrackMenu = onTrackMenu,
                        )
                    }
                }
            }
        }
    }
}

/** Every source beside YouTube on a YouTube Music artist page: the device first, then the web. */
internal fun LazyListScope.artistOtherSources(
    sources: ArtistSources,
    onOpenDeviceAlbum: ((String) -> Unit)?,
    onOpenDeviceArtist: ((String) -> Unit)?,
    onWebShown: () -> Unit,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
    onTrackMenu: (MusicTrack) -> Unit,
) {
    deviceAlbumShelf(sources.device, onOpenDeviceAlbum, onOpenDeviceArtist, onTrackClick)
    deviceSongShelf(sources.device, onTrackClick, onTrackMenu)
    artistWebShelves(sources, onWebShown, onTrackClick, onTrackMenu)
}

/** A device album's card: it opens the album when [onOpenAlbum] is given, and plays it otherwise. */
@Composable
private fun DeviceAlbumCard(
    album: LocalAlbum,
    onOpenAlbum: ((String) -> Unit)?,
    onTrackClick: (MusicTrack, List<MusicTrack>) -> Unit,
) {
    MusicCollectionCard(
        title = album.title,
        subtitle = album.cardSubtitle(),
        thumbnailUrl = album.artworkUri,
        onClick = {
            if (onOpenAlbum != null) {
                onOpenAlbum(album.key)
            } else {
                val tracks = album.songs.map(LocalSong::track)
                tracks.firstOrNull()?.let { onTrackClick(it, tracks) }
            }
        },
    )
}

@Composable
private fun LocalAlbum.cardSubtitle(): String {
    val songs = pluralStringResource(R.plurals.songs_count_template, songCount, songCount)
    return listOfNotNull(year?.toString(), songs).joinToString(stringResource(R.string.list_separator_dot))
}
