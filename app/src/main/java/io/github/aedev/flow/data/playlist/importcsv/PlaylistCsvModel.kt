package io.github.aedev.flow.data.playlist.importcsv

import io.github.aedev.flow.data.model.Video
import java.util.UUID

/** One row of a Spotify or Apple Music playlist export, with its metadata cleaned for import. */
data class ImportedPlaylistTrack(
    val title: String,
    val artist: String,
    val album: String,
    /** Canonical 12-character ISRC, or null when the export does not carry one. */
    val isrc: String? = null,
)

/** What reading an export found. */
sealed interface PlaylistCsvRead {
    /** [skippedRows] counts blank, malformed, incomplete and duplicate rows. */
    data class Read(
        val tracks: List<ImportedPlaylistTrack>,
        val skippedRows: Int,
    ) : PlaylistCsvRead

    /** No title and artist columns, so this is not a playlist export. */
    data object NotAPlaylist : PlaylistCsvRead

    data object Empty : PlaylistCsvRead

    data object Unreadable : PlaylistCsvRead

    data object TooLarge : PlaylistCsvRead
}

/**
 * A metadata row for [io.github.aedev.flow.data.local.PlaylistRepository], which stores videos by
 * id. Service exports carry no video id, so the id is derived from the ISRC or, failing that, from
 * the recording's metadata: the same export imported twice fills the same rows. ISRC stays on
 * [tags] in memory only; [ImportedPlaylistTrack.isrc] is the value to use for any later matching.
 */
fun ImportedPlaylistTrack.toVideo(): Video =
    Video(
        id = importKey,
        title = title,
        channelName = artist,
        channelId = "",
        thumbnailUrl = "",
        duration = 0,
        viewCount = 0L,
        uploadDate = "",
        description = album,
        isMusic = true,
        tags = isrc?.let { listOf(ISRC_TAG_PREFIX + it) }.orEmpty(),
    )

fun Iterable<ImportedPlaylistTrack>.toVideos(): List<Video> = map(ImportedPlaylistTrack::toVideo)

private const val ISRC_TAG_PREFIX = "isrc:"

/** Identifies a recording across exports, for both row deduplication and the stored video id. */
internal val ImportedPlaylistTrack.importKey: String
    get() =
        isrc?.let { ISRC_TAG_PREFIX + it }
            ?: "csv:" +
            UUID
                .nameUUIDFromBytes("$title\u0000$artist\u0000$album".toByteArray(Charsets.UTF_8))
                .toString()
