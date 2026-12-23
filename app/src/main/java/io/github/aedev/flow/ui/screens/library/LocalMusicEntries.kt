package io.github.aedev.flow.ui.screens.library

import androidx.compose.runtime.Immutable
import io.github.aedev.flow.data.localmedia.FlowDownloadFiles
import io.github.aedev.flow.data.localmedia.LocalArtwork
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.LocalMediaSettings
import io.github.aedev.flow.data.localmedia.LocalSong
import io.github.aedev.flow.data.localmedia.UNKNOWN_ARTIST
import io.github.aedev.flow.data.localmedia.fileKey
import io.github.aedev.flow.data.localmedia.hiddenReason
import io.github.aedev.flow.data.localmedia.localSongMetadata
import io.github.aedev.flow.data.localmedia.localSortKey
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.music.DownloadedTrack
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.utils.foldForSearch
import io.github.aedev.flow.utils.searchWords

/** Which songs the music tab draws: the device's own files, Flow's downloads, or both. */
enum class LocalMusicSource { DEVICE, DOWNLOADS, MIXED }

/**
 * A song row on the music tab, whichever side it came from. A device file keeps its
 * [LocalMediaItem] for deleting, hiding and sharing; a Flow download has only its stored track.
 */
@Immutable
data class LocalMusicEntry(
    val id: String,
    val track: MusicTrack,
    val title: String,
    val artist: String,
    val album: String,
    val folderName: String,
    val fileName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedMs: Long,
    val artworkUri: String?,
    val trackNumber: Int,
    val localItem: LocalMediaItem?,
    val liked: Boolean,
    /** What the row's cover loads: a device song's album artwork where the library knows it, else [artworkUri]. */
    val artwork: Any? = artworkUri,
    /**
     * Artist text [searchText] still matches when [artist] shows the filed display artist instead:
     * the raw effective artist (album artist or first credit) the row used to show, so a search for
     * the album artist keeps hitting the song.
     */
    val searchArtist: String = "",
) {
    val isDownload: Boolean get() = localItem == null

    val searchText: String by lazy {
        listOf(title, artist, searchArtist, album, folderName, fileName).joinToString("\n").foldForSearch()
    }

    /** The title as names sort: accents, case, leading punctuation and a leading article ignored (OMEGA 7.12). */
    val sortKey: String by lazy { localSortKey(title) }
}

/** Device songs as rows, with Flow's downloads left out so they only show under Downloads or Mixed. */
internal fun buildMusicEntries(
    device: List<LocalMediaItem>,
    downloads: List<DownloadedTrack>,
    settings: LocalMediaSettings,
    source: LocalMusicSource,
    filters: LocalFilters,
    playback: LocalPlayback,
    likedIds: Set<String>,
    nowMs: Long,
    filedById: Map<Long, LocalSong> = emptyMap(),
    artworkOf: (LocalMediaItem) -> LocalArtwork? = { null },
): List<LocalMusicEntry> {
    val onDevice =
        visibleDeviceMusic(device, downloads, settings).map {
            it.toEntry(it.mediaId in likedIds, artworkOf(it), filedById[it.id])
        }
    val flowDownloads = downloadRows(downloads, likedIds)
    val entries =
        when (source) {
            LocalMusicSource.DEVICE -> onDevice
            LocalMusicSource.DOWNLOADS -> flowDownloads
            LocalMusicSource.MIXED -> onDevice + flowDownloads
        }
    val words = filters.query.searchWords()
    return entries
        .asSequence()
        .filter { entry -> words.all { it in entry.searchText } }
        .filter { filters.length.matches(it.durationMs) }
        .filter { entry ->
            !filters.unwatchedOnly ||
                entry.localItem?.let { it.watchState(playback, nowMs) in setOf(WatchState.NEW, WatchState.UNWATCHED) } ?: true
        }.sortedWith(entryOrder(filters.sort, playback))
        .toList()
}

/** A device song as a row, for one the filtered list doesn't hold; its liked mark is left to the caller. */
internal fun deviceRow(
    item: LocalMediaItem,
    filed: LocalSong?,
): LocalMusicEntry = item.toEntry(liked = false, artwork = null, filed = filed)

/** Flow's downloads as rows, once each, with no search or filter applied. */
internal fun downloadRows(
    downloads: List<DownloadedTrack>,
    likedIds: Set<String>,
): List<LocalMusicEntry> = downloads.distinctBy { it.track.videoId }.map { it.toEntry(it.track.videoId in likedIds) }

/**
 * What a music search on Downloads or Mixed looks through: every download in the list's order, with
 * the length and unwatched filters left off, as the device half of the search leaves them off too.
 */
internal fun searchableDownloads(
    downloads: List<DownloadedTrack>,
    likedIds: Set<String>,
    sort: LocalSort,
    playback: LocalPlayback,
): List<LocalMusicEntry> = downloadRows(downloads, likedIds).sortedWith(entryOrder(sort, playback))

/** How many songs [buildMusicEntries] lists with no filter, counted without building the rows. */
internal fun musicEntryCount(
    device: List<LocalMediaItem>,
    downloads: List<DownloadedTrack>,
    settings: LocalMediaSettings,
    source: LocalMusicSource,
): Int {
    val onDevice = if (source == LocalMusicSource.DOWNLOADS) 0 else visibleDeviceMusic(device, downloads, settings).size
    val flowDownloads = if (source == LocalMusicSource.DEVICE) 0 else downloads.distinctBy { it.track.videoId }.size
    return onDevice + flowDownloads
}

/** Device songs the viewer can see, with Flow's own downloaded files (and hidden folders) left out. */
internal fun visibleDeviceMusic(
    device: List<LocalMediaItem>,
    downloads: List<DownloadedTrack>,
    settings: LocalMediaSettings,
): List<LocalMediaItem> {
    val visible = device.filter { it.hiddenReason(settings) == null }
    return FlowDownloadFiles(downloads).viewersOwn(visible)
}

private fun entryOrder(
    sort: LocalSort,
    playback: LocalPlayback,
): Comparator<LocalMusicEntry> =
    when (sort) {
        LocalSort.DATE_ADDED -> {
            compareByDescending { it.dateAddedMs }
        }

        LocalSort.NAME -> {
            compareBy<LocalMusicEntry> { it.sortKey }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        }

        LocalSort.LENGTH -> {
            compareByDescending { it.durationMs }
        }

        LocalSort.SIZE -> {
            compareByDescending { it.sizeBytes }
        }

        LocalSort.RECENTLY_PLAYED -> {
            compareByDescending<LocalMusicEntry> { playback.lastPlayedMs[it.id] ?: 0L }
                .thenByDescending { it.dateAddedMs }
        }

        LocalSort.TRACK -> {
            compareBy<LocalMusicEntry> { it.folderName.lowercase() }
                .thenBy { it.trackNumber }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { it.title }
        }
    }

private fun LocalMediaItem.toEntry(
    liked: Boolean,
    artwork: LocalArtwork?,
    filed: LocalSong?,
): LocalMusicEntry {
    val song = LocalSong(this, localSongMetadata(this))
    val shownArtist = filed?.displayArtist ?: song.effectiveArtist
    return LocalMusicEntry(
        id = mediaId,
        track = toMusicTrack(),
        title = song.title,
        artist = shownArtist,
        searchArtist = if (filed != null && shownArtist != song.effectiveArtist) song.effectiveArtist else "",
        album = song.album,
        folderName = folderName,
        fileName = fileName,
        durationMs = durationMs,
        sizeBytes = sizeBytes,
        dateAddedMs = dateAddedMs,
        artworkUri = artworkUri,
        trackNumber = song.discNumber * 1_000 + song.trackNumber,
        localItem = this,
        liked = liked,
        artwork = artwork ?: artworkUri,
    )
}

private fun DownloadedTrack.toEntry(liked: Boolean): LocalMusicEntry =
    LocalMusicEntry(
        id = track.videoId,
        track = track,
        title = track.title,
        artist = track.artist.takeIf(String::isNotBlank) ?: UNKNOWN_ARTIST,
        album = track.album,
        folderName = "",
        fileName = fileKey()?.substringBefore(':').orEmpty(),
        durationMs = track.duration * 1_000L,
        sizeBytes = fileSize,
        dateAddedMs = downloadedAt,
        artworkUri = track.thumbnailUrl.takeIf(String::isNotBlank),
        trackNumber = 0,
        localItem = null,
        liked = liked,
    )

/**
 * How many device songs are Flow downloads whose file names no artist of its own: neither the file,
 * its sidecar nor MediaStore gave one (OMEGA 9.14). Matched to downloads by file name and size, the
 * way the lists join them.
 */
internal fun untaggedDownloadCount(
    music: List<LocalMediaItem>,
    downloads: List<DownloadedTrack>,
): Int {
    if (downloads.isEmpty()) return 0
    val keys = downloads.mapNotNullTo(HashSet()) { it.fileKey() }
    return music.count { it.artist.isBlank() && it.fileKey() in keys }
}
