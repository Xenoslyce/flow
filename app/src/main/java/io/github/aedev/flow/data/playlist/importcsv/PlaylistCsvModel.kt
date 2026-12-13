package io.github.aedev.flow.data.playlist.importcsv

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
    /** [skippedRows] counts blank, malformed and incomplete rows; repeats are occurrences, kept. */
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

private const val ISRC_TAG_PREFIX = "isrc:"

/** Identifies a recording across exports; occurrences still stay separate rows. */
internal val ImportedPlaylistTrack.importKey: String
    get() =
        isrc?.let { ISRC_TAG_PREFIX + it }
            ?: "csv:" +
            UUID
                .nameUUIDFromBytes("$title\u0000$artist\u0000$album".toByteArray(Charsets.UTF_8))
                .toString()
