package io.github.aedev.flow.data.scrobble.history

import io.github.aedev.flow.data.local.CsvRecordResult
import io.github.aedev.flow.data.local.TakeoutCsvReader
import io.github.aedev.flow.data.local.YouTubeTakeoutCsvBudget
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeToSequence
import kotlinx.serialization.json.longOrNull
import java.io.BufferedInputStream
import java.io.InputStream
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Reads Last.fm exports into one [HistoryBatch]: lastfm.ghan.nl's CSV or JSON, scrobbles or loved tracks,
 * and the older headerless "artist, album, track, date" CSV. A file is told apart by what it holds, so a
 * renamed export still reads.
 */
@OptIn(ExperimentalSerializationApi::class)
internal class LastFmHistoryReader(
    private val batch: HistoryBatch,
) {
    fun read(
        name: String,
        input: InputStream,
    ) {
        val stream = input as? BufferedInputStream ?: BufferedInputStream(input, BUFFER_SIZE)
        val before = batch.listens.size + batch.likes.size
        val loved = "loved" in name.lowercase(Locale.ROOT)
        when (firstCharacter(stream)) {
            '['.code, '{'.code -> readJson(stream, loved)
            -1 -> Unit
            else -> readCsv(stream, loved)
        }
        if (batch.listens.size + batch.likes.size == before) batch.unreadable++
    }

    /** One page from the Last.fm API (fork, Milestone 2 A0), shaped like the export files; false when it held nothing. */
    fun read(page: JsonElement): Boolean {
        val before = batch.listens.size + batch.likes.size
        walk(page, 0, loved = false)
        return batch.listens.size + batch.likes.size > before
    }

    fun finish() = batch.clearPool()

    /** The first character past a byte order mark and whitespace; the stream is left after the mark. */
    private fun firstCharacter(stream: BufferedInputStream): Int {
        stream.mark(PEEK_LIMIT)
        var offset = 0
        var bom = 0
        var found = -1
        while (offset < PEEK_LIMIT) {
            val byte = stream.read()
            if (byte == -1) break
            if (offset < BOM.size && byte == BOM[offset] && bom == offset) {
                bom++
            } else if (!Character.isWhitespace(byte)) {
                found = byte
                break
            }
            offset++
        }
        stream.reset()
        if (bom == BOM.size) stream.skip(BOM.size.toLong())
        return found
    }

    private fun readJson(
        stream: InputStream,
        loved: Boolean,
    ) {
        try {
            json.decodeToSequence(stream, JsonElement.serializer(), DecodeSequenceMode.AUTO_DETECT).forEach { walk(it, 0, loved) }
        } catch (_: SerializationException) {
            // A cut-off file keeps what was read before the break.
        } catch (_: IllegalArgumentException) {
        } catch (_: IllegalStateException) {
        }
    }

    private fun walk(
        element: JsonElement,
        depth: Int,
        loved: Boolean,
    ) {
        if (depth > MAX_DEPTH) return
        when (element) {
            is JsonArray -> {
                element.forEach { walk(it, depth + 1, loved) }
            }

            is JsonObject -> {
                if (isTrack(element)) {
                    readTrack(element, loved)
                } else {
                    element.forEach { (key, value) ->
                        val lovedHere = loved || key.equals(LOVED_KEY, ignoreCase = true)
                        if (value is JsonArray || value is JsonObject) walk(value, depth + 1, lovedHere)
                    }
                }
            }

            else -> {
                Unit
            }
        }
    }

    private fun isTrack(obj: JsonObject): Boolean = "artist" in obj && (obj["name"] ?: obj["track"]) is JsonPrimitive

    private fun readTrack(
        obj: JsonObject,
        lovedFile: Boolean,
    ) {
        val attr = obj["@attr"] as? JsonObject
        if (attr?.text("nowplaying").equals("true", ignoreCase = true)) return
        val artist = nameOf(obj["artist"])
        val title = (obj["name"] ?: obj["track"])?.let(::nameOf).orEmpty()
        val at = timeOf(obj) ?: return
        // A loved track comes without an album; a scrobble always names one, even an empty one.
        add(artist, title, at, loved = lovedFile || "album" !in obj)
    }

    private fun timeOf(obj: JsonObject): Long? {
        val date = obj["date"]
        if (date is JsonObject) {
            date.text("uts")?.toLongOrNull()?.let { return it * MS_PER_SECOND }
            date.text("#text")?.let(::parseTime)?.let { return it }
        }
        for (key in TIME_KEYS) {
            val value = (obj[key] as? JsonPrimitive)?.takeUnless { it is JsonNull } ?: continue
            value.longOrNull?.let { return epochMs(it) }
            parseTime(value.content)?.let { return it }
        }
        return (date as? JsonPrimitive)?.textOrNull()?.let(::parseTime)
    }

    private fun readCsv(
        stream: InputStream,
        lovedFile: Boolean,
    ) {
        val csv = TakeoutCsvReader(stream.bufferedReader(Charsets.UTF_8), YouTubeTakeoutCsvBudget(), MAX_ROWS, MAX_CSV_CHARACTERS)
        try {
            val first = nextRow(csv) ?: return
            val header = first.map { it.trim().lowercase(Locale.ROOT) }
            val artistColumn = header.indexOfFirst { it in ARTIST_COLUMNS }
            val titleColumn = header.indexOfFirst { it in TITLE_COLUMNS }
            if (artistColumn < 0 || titleColumn < 0) {
                readHeaderless(csv, first, lovedFile)
                return
            }
            val secondsColumn = header.indexOfFirst { it in EPOCH_COLUMNS }
            val textColumn = header.indexOfFirst { it in DATE_COLUMNS }
            val loved = lovedFile || "album" !in header
            while (true) {
                val row = nextRow(csv) ?: break
                val at =
                    row
                        .getOrNull(secondsColumn)
                        ?.trim()
                        ?.toLongOrNull()
                        ?.let(::epochMs)
                        ?: row.getOrNull(textColumn)?.let(::parseTime)
                        ?: continue
                add(row.getOrNull(artistColumn).orEmpty(), row.getOrNull(titleColumn).orEmpty(), at, loved)
            }
        } catch (_: IllegalArgumentException) {
        }
    }

    private fun readHeaderless(
        csv: TakeoutCsvReader,
        first: List<String>,
        loved: Boolean,
    ) {
        var row: List<String>? = first
        while (row != null) {
            if (row.size >= HEADERLESS_COLUMNS) parseTime(row[3])?.let { add(row[0], row[2], it, loved) }
            row = nextRow(csv)
        }
    }

    /** The next row; a malformed one is skipped rather than ending the file. */
    private fun nextRow(csv: TakeoutCsvReader): List<String>? {
        while (true) {
            when (val result = csv.nextNonBlankRecord()) {
                is CsvRecordResult.Record -> return result.fields
                CsvRecordResult.Malformed -> continue
                CsvRecordResult.End -> return null
            }
        }
    }

    private fun add(
        artist: String,
        title: String,
        at: Long,
        loved: Boolean,
    ) {
        val cleanArtist = artist.trim()
        val cleanTitle = title.trim()
        if (cleanArtist.isEmpty() || cleanTitle.isEmpty() || at <= 0L) return
        if (loved) {
            batch.likes += ImportedLike(batch.intern(cleanArtist), batch.intern(cleanTitle), at, HistorySource.LASTFM)
        } else {
            batch.listens += ImportedListen(batch.intern(cleanArtist), batch.intern(cleanTitle), at, HistorySource.LASTFM)
        }
    }

    /** A Last.fm field is either text or an object holding it as "#text" or "name". */
    private fun nameOf(value: JsonElement?): String =
        when (value) {
            is JsonObject -> (value.text("#text") ?: value.text("name")).orEmpty()
            is JsonPrimitive -> value.textOrNull().orEmpty()
            else -> ""
        }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        private const val BUFFER_SIZE = 64 * 1024
        private const val PEEK_LIMIT = 4096
        private const val MAX_DEPTH = 8
        private const val MS_PER_SECOND = 1000L
        private const val HEADERLESS_COLUMNS = 4
        private const val LOVED_KEY = "lovedtracks"

        // Twenty years of daily listening, about ten times the size Flow's Takeout reader allows.
        private const val MAX_ROWS = 1_000_000
        private const val MAX_CSV_CHARACTERS = 200 * 1024 * 1024

        /** Anything later than this is in milliseconds already. */
        private const val SECONDS_LIMIT = 100_000_000_000L
        private val BOM = intArrayOf(0xEF, 0xBB, 0xBF)
        private val TIME_KEYS = listOf("uts", "timestamp", "time")
        private val ARTIST_COLUMNS = setOf("artist", "artist name", "artist_name", "artistname")
        private val TITLE_COLUMNS = setOf("track", "title", "name", "track name", "track_name", "trackname", "song")
        private val EPOCH_COLUMNS = setOf("uts", "timestamp")
        private val DATE_COLUMNS = setOf("utc_time", "date", "time", "datetime", "scrobble time")
        private val DATE_FORMATS =
            listOf(
                "dd MMM yyyy, HH:mm",
                "d MMM yyyy, HH:mm",
                "dd MMM yyyy HH:mm",
                "d MMM yyyy HH:mm",
                "yyyy-MM-dd HH:mm:ss",
                "yyyy-MM-dd HH:mm",
                "dd/MM/yyyy HH:mm",
                "dd/MM/yyyy HH:mm:ss",
            ).map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

        private fun epochMs(value: Long): Long = if (value < SECONDS_LIMIT) value * MS_PER_SECOND else value

        /** A date as Last.fm exporters write it, read as UTC; null when it is none of the known forms. */
        internal fun parseTime(text: String): Long? {
            val value = text.trim()
            if (value.isEmpty()) return null
            value.toLongOrNull()?.let { return epochMs(it) }
            runCatching { return Instant.parse(value).toEpochMilli() }
            runCatching { return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC).toEpochMilli() }
            for (format in DATE_FORMATS) {
                runCatching { return LocalDateTime.parse(value, format).toInstant(ZoneOffset.UTC).toEpochMilli() }
            }
            return null
        }

        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.textOrNull()

        private fun JsonPrimitive.textOrNull(): String? = if (this is JsonNull) null else content
    }
}
