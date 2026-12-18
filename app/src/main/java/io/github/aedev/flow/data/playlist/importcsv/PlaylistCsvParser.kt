package io.github.aedev.flow.data.playlist.importcsv

import io.github.aedev.flow.data.local.CsvRecordResult
import io.github.aedev.flow.data.local.TakeoutCsvReader
import io.github.aedev.flow.data.local.YouTubeTakeoutCsvBudget
import java.io.IOException
import java.io.Reader
import java.io.StringReader
import java.util.Locale

private const val MAX_FIELD_CHARACTERS = 1_000

private val WHITESPACE = Regex("\\s+")
private val IsrcPattern = Regex("[A-Z]{2}[A-Z0-9]{3}[0-9]{7}")

private val TITLE_COLUMNS =
    setOf("title", "track", "track name", "track title", "trackname", "song", "song name", "song title", "name")
private val ARTIST_COLUMNS =
    setOf(
        "artist",
        "artist name",
        "artist name(s)",
        "artist names",
        "artists",
        "album artist",
        "performer",
        "artistname",
    )
private val ALBUM_COLUMNS = setOf("album", "album name", "albumname", "collection")
private val ISRC_COLUMNS = setOf("isrc", "isrc code", "isrc id", "international standard recording code")

/**
 * Reads Spotify and Apple Music playlist CSVs by column meaning rather than column position, so a
 * renamed or reordered export still imports. Rows a service adds for other purposes are skipped.
 *
 * The app already ships a comma-aware reader that handles byte order marks, quoted separators,
 * doubled quotes and line endings, so this only adds the export-specific mapping and validation.
 */
object PlaylistCsvParser {
    fun parse(text: String): PlaylistCsvRead = parse(StringReader(text))

    fun parse(reader: Reader): PlaylistCsvRead {
        val csv = TakeoutCsvReader(reader.buffered(), YouTubeTakeoutCsvBudget())
        return try {
            val header = nextRow(csv) ?: return PlaylistCsvRead.Empty
            val columns = Columns.of(header) ?: return PlaylistCsvRead.NotAPlaylist
            val tracks = ArrayList<ImportedPlaylistTrack>()
            var skippedRows = 0
            while (true) {
                when (val result = csv.nextNonBlankRecord()) {
                    CsvRecordResult.End -> {
                        break
                    }

                    CsvRecordResult.Malformed -> {
                        skippedRows++
                    }

                    is CsvRecordResult.Record -> {
                        // Every readable row is an occurrence: a repeated song is the curator's
                        // sequencing, not a duplicate export row (ULTRA-037).
                        val track = columns.read(result.fields)
                        if (track == null) {
                            skippedRows++
                        } else {
                            tracks += track
                        }
                    }
                }
            }
            val rows = tracks.toList()
            if (rows.isEmpty()) PlaylistCsvRead.Empty else PlaylistCsvRead.Read(rows, skippedRows)
        } catch (_: IllegalArgumentException) {
            PlaylistCsvRead.TooLarge
        } catch (_: IOException) {
            PlaylistCsvRead.Unreadable
        }
    }

    /** The next row, with a malformed one skipped rather than ending the file. */
    private fun nextRow(csv: TakeoutCsvReader): List<String>? {
        while (true) {
            when (val result = csv.nextNonBlankRecord()) {
                is CsvRecordResult.Record -> return result.fields
                CsvRecordResult.End -> return null
                CsvRecordResult.Malformed -> Unit
            }
        }
    }
}

private class Columns(
    private val title: Int,
    private val artist: Int,
    private val album: Int,
    private val isrc: Int,
) {
    fun read(fields: List<String>): ImportedPlaylistTrack? {
        val title = fields.getOrNull(title)?.cleanField().orEmpty()
        val artist = fields.getOrNull(artist)?.cleanField().orEmpty()
        if (title.isEmpty() || artist.isEmpty()) return null
        return ImportedPlaylistTrack(
            title = title,
            artist = artist,
            album = fields.getOrNull(album)?.cleanField().orEmpty(),
            isrc = fields.getOrNull(isrc)?.let(::normalizeIsrc),
        )
    }

    companion object {
        fun of(header: List<String>): Columns? {
            val keys = header.map(::headerKey)
            val title = keys.indexOfFirst { it in TITLE_COLUMNS }
            val artist = keys.indexOfFirst { it in ARTIST_COLUMNS }
            if (title < 0 || artist < 0) return null
            return Columns(
                title = title,
                artist = artist,
                album = keys.indexOfFirst { it in ALBUM_COLUMNS },
                isrc = keys.indexOfFirst { it in ISRC_COLUMNS },
            )
        }
    }
}

private fun headerKey(field: String): String =
    field
        .cleanField()
        .lowercase(Locale.ROOT)
        .replace('_', ' ')
        .replace('-', ' ')
        .trim()

private fun String.cleanField(): String =
    filter { !it.isISOControl() || it.isWhitespace() }
        .replace(WHITESPACE, " ")
        .trim()
        .trimStart('\uFEFF')
        .take(MAX_FIELD_CHARACTERS)

private fun normalizeIsrc(raw: String): String? {
    val value =
        raw
            .cleanField()
            .uppercase(Locale.ROOT)
            .removePrefix("ISRC")
            .filter(Char::isLetterOrDigit)
    return value.takeIf { IsrcPattern.matches(it) }
}
