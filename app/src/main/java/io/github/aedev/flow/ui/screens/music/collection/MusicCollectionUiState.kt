package io.github.aedev.flow.ui.screens.music.collection

import io.github.aedev.flow.data.local.entity.PlaylistEntity
import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.music.YouTubeMusicService
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.PlaylistDetails
import io.github.aedev.flow.data.music.pages.SourceCollectionLabel
import io.github.aedev.flow.data.music.pages.SourcePageOrigin

/** What kind of collection a page shows, which decides what it can do. */
enum class MusicCollectionKind {
    ALBUM,
    PLAYLIST,
    OWN,
    SAVED,
    DAILY_MIX,
    LIKED,
}

data class MusicCollectionUiState(
    val kind: MusicCollectionKind? = null,
    val details: PlaylistDetails? = null,
    /** When each song was added, for stored collections; empty for YouTube pages. */
    val addedAt: Map<String, Long> = emptyMap(),
    val isLoading: Boolean = true,
    val failed: Boolean = false,
    val isLoadingMore: Boolean = false,
    val moreFailed: Boolean = false,
    val isSaved: Boolean = false,
    val isDeleted: Boolean = false,
    /** Fork: set when the page is a device, SoundCloud or Bandcamp album or playlist. */
    val source: SourceCollection? = null,
) {
    val isOwn: Boolean get() = kind == MusicCollectionKind.OWN

    /** Your own playlist or Liked music, where songs can be taken out. */
    val canRemove: Boolean get() = kind == MusicCollectionKind.OWN || kind == MusicCollectionKind.LIKED

    /** Collections kept on the device share and save as a file; YouTube's own share their link. */
    val sharesAsFile: Boolean get() =
        kind == MusicCollectionKind.OWN || kind == MusicCollectionKind.LIKED ||
            kind == MusicCollectionKind.DAILY_MIX

    val canExport: Boolean get() = kind == MusicCollectionKind.OWN || kind == MusicCollectionKind.SAVED || kind == MusicCollectionKind.LIKED

    val showsSuggestions: Boolean get() =
        kind != null && source == null && kind != MusicCollectionKind.ALBUM && kind != MusicCollectionKind.DAILY_MIX

    /** Only YouTube's songs download; a source page's are files already or play from their site. */
    val canDownload: Boolean get() = source == null
}

/** Where a source page's collection comes from, the link Share sends, and what its header calls it. */
data class SourceCollection(
    val origin: SourcePageOrigin,
    val pageUrl: String,
    val label: SourceCollectionLabel?,
)

internal fun remoteKind(id: String): MusicCollectionKind =
    if (id.startsWith("MPREb_") || id.startsWith("FEmusic_library_privately_owned_release_")) {
        MusicCollectionKind.ALBUM
    } else {
        MusicCollectionKind.PLAYLIST
    }

/**
 * Fork: this playlist with its other pages fetched, at most [maxPages] of them. A page that fails ends the
 * list where it got to, or gives null when the caller needs the [whole] of it.
 */
internal suspend fun PlaylistDetails.withEveryPage(
    whole: Boolean,
    maxPages: Int,
): PlaylistDetails? {
    var details = this
    var pages = 0
    while (details.continuation != null && pages < maxPages) {
        val (tracks, next) = YouTubeMusicService.fetchPlaylistContinuation(details.id, details.continuation.orEmpty())
        if (tracks.isEmpty() && next == null) return details.takeUnless { whole }
        details = details.appending(tracks, next)
        pages++
    }
    return details
}

internal fun PlaylistDetails.appending(
    more: List<MusicTrack>,
    next: String?,
): PlaylistDetails {
    val known = tracks.mapTo(HashSet()) { it.videoId }
    val added = more.filter { known.add(it.videoId) }
    return copy(tracks = tracks + added, continuation = next, trackCount = maxOf(trackCount, tracks.size + added.size))
}

internal class StoredCollection(
    val details: PlaylistDetails,
    val addedAt: Map<String, Long>,
)

internal fun storedCollection(
    entity: PlaylistEntity,
    videos: List<Video>,
    author: String,
): StoredCollection {
    val tracks = videos.map { it.toCollectionTrack() }
    return StoredCollection(
        details =
            PlaylistDetails(
                id = entity.id,
                title = entity.name,
                thumbnailUrl = entity.thumbnailUrl.ifBlank { tracks.firstOrNull()?.thumbnailUrl.orEmpty() },
                author = author,
                trackCount = tracks.size,
                description = entity.description.ifBlank { null },
                tracks = tracks,
            ),
        addedAt = videos.mapNotNull { video -> video.addedAtInPlaylist?.let { video.id to it } }.toMap(),
    )
}
