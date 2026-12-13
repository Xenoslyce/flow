package io.github.aedev.flow.data.localmedia

import io.github.aedev.flow.data.model.Video
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.utils.foldForSearch

/** A video or song file on the device, as MediaStore describes it. */
data class LocalMediaItem(
    val id: Long,
    val isVideo: Boolean,
    val contentUri: String,
    val title: String,
    /** The file's name with its extension, as MediaStore stores it. */
    val fileName: String = "",
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedMs: Long,
    /** When the file was last written, from MediaStore. */
    val modifiedMs: Long = 0L,
    val width: Int = 0,
    val height: Int = 0,
    val mimeType: String = "",
    val folderId: String = "",
    val folderName: String = "",
    /** The folder path relative to the volume ("DCIM/Camera/"), for matching hidden folders. */
    val path: String = "",
    val artist: String = "",
    val album: String = "",
    /** Album artist from the file's tags; empty when it has none. */
    val albumArtist: String = "",
    val genre: String = "",
    val year: Int? = null,
    val trackNumber: Int = 0,
    val trackTotal: Int = 0,
    val discNumber: Int = 0,
    val artworkUri: String? = null,
    /** Fork: MediaStore's track number, disc × 1000 + track (1005 is disc 1, track 5); 0 when untagged. */
    val track: Int = 0,
    /** Fork: the credited artists in order when the file keeps them apart; empty for one artist tag. */
    val credits: List<String> = emptyList(),
    /** Fork: where [artist] was read; null for a plain artist tag. */
    val artistSource: LocalArtistSource? = null,
) {
    val mediaId: String get() = LocalMediaIds.of(id)

    val isPortrait: Boolean get() = height > width && width > 0

    /** Everything a search looks through, folded once per read rather than on every keystroke. */
    val searchText: String by lazy {
        listOf(title, fileName, folderName, artist, album, albumArtist, genre).joinToString("\n").foldForSearch()
    }
}

/** Everything the device holds, or [failed] when MediaStore could not be read. */
data class LocalLibrary(
    val videos: List<LocalMediaItem> = emptyList(),
    val music: List<LocalMediaItem> = emptyList(),
    val failed: Boolean = false,
)

/** The file as the video player's item: its embedded artist is the channel, or its folder without one. */
fun LocalMediaItem.toVideo(): Video =
    Video(
        id = mediaId,
        title = title,
        channelName = artist.ifBlank { folderName },
        channelId = "",
        thumbnailUrl = contentUri,
        duration = (durationMs / MILLIS_PER_SECOND).toInt(),
        viewCount = 0,
        uploadDate = "",
    )

/**
 * The file as the music player's track, named by the same tag chain the library uses. A caller that
 * already holds the parsed [title] passes it, so a queue of thousands skips parsing every name again.
 */
fun LocalMediaItem.toMusicTrack(title: String = localSongTitle(this).title): MusicTrack =
    MusicTrack(
        videoId = mediaId,
        title = title,
        artist = artist.ifBlank { albumArtist },
        thumbnailUrl = artworkUri.orEmpty(),
        duration = (durationMs / MILLIS_PER_SECOND).toInt(),
        album = album,
        genre = genre.takeIf { it.isNotBlank() },
    )

private const val MILLIS_PER_SECOND = 1_000L
