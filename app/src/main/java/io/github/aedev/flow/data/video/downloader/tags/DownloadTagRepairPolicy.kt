package io.github.aedev.flow.data.video.downloader.tags

import io.github.aedev.flow.data.music.record.DetailSource
import io.github.aedev.flow.data.music.record.DetailValues
import io.github.aedev.flow.data.music.record.ResolvedValue
import io.github.aedev.flow.data.music.record.isKnownArtist
import io.github.aedev.flow.data.music.record.isKnownTitle
import io.github.aedev.flow.data.music.record.resolveDetails

/** A tag value the repair pass may write into an existing download. */
enum class DownloadTagField {
    TITLE,
    ARTIST,
    ALBUM,
    ALBUM_ARTIST,
    TRACK_NUMBER,
    TRACK_TOTAL,
    DISC_NUMBER,
    GENRE,
    RELEASE_DATE,
}

/** Where a repair value came from, so a derived filename value is never treated as embedded fact. */
enum class DownloadTagRepairSource { STORED, FILENAME }

/**
 * What one retrospective repair would write, without touching the file. A field already carrying a
 * valid embedded value is never in [writes]; it is listed in [conflicts] when a lower-confidence
 * value was available and deliberately rejected.
 */
data class DownloadTagRepairPlan(
    val videoId: String,
    val filePath: String,
    val writes: Map<DownloadTagField, String> = emptyMap(),
    val sources: Map<DownloadTagField, DownloadTagRepairSource> = emptyMap(),
    val conflicts: Set<DownloadTagField> = emptySet(),
    val needsNetwork: Boolean = false,
) {
    val isEmpty: Boolean get() = writes.isEmpty()
}

/**
 * Plans a repair for a file Flow downloaded. Only a row that still has its download record is
 * eligible. A title, artist or album the file already carries is never overwritten when it is known;
 * a title that is only the song's id, or an artist that is an auto-generated "- Topic" channel's
 * name, is not known, so the resolved value replaces it. Missing values follow [resolveDetails]:
 * the stored request first, then the file name, marked derived. Album is never guessed.
 */
fun planDownloadTagRepair(
    videoId: String,
    filePath: String,
    hasDownloadRecord: Boolean,
    stored: DownloadTags?,
    embedded: EmbeddedTags,
    fileName: String,
): DownloadTagRepairPlan? {
    if (!hasDownloadRecord) return null

    val writes = linkedMapOf<DownloadTagField, String>()
    val sources = linkedMapOf<DownloadTagField, DownloadTagRepairSource>()
    val conflicts = linkedSetOf<DownloadTagField>()
    val record = stored?.let { DetailValues(title = it.title, artist = it.displayArtist(), album = it.album) }
    val inFile = DetailValues(title = embedded.title, artist = embedded.artist, album = embedded.album)
    val resolved = resolveDetails(videoId, record = record, embedded = inFile, fileName = fileName)

    fun resolve(
        field: DownloadTagField,
        value: ResolvedValue<String>,
        known: Boolean,
        embeddedValue: String?,
    ) {
        when {
            known -> {
                if (value.source != DetailSource.EMBEDDED && value.value != null && value.value != embeddedValue?.trim()) conflicts += field
            }

            value.source == DetailSource.RECORD -> {
                writes[field] = value.value.orEmpty()
                sources[field] = DownloadTagRepairSource.STORED
            }

            value.source == DetailSource.FILENAME -> {
                writes[field] = value.value.orEmpty()
                sources[field] = DownloadTagRepairSource.FILENAME
            }
        }
    }

    fun repair(
        field: DownloadTagField,
        embeddedValue: String?,
        storedValue: String?,
    ) {
        if (!embeddedValue.isNullOrBlank()) {
            if (!storedValue.isNullOrBlank() && storedValue.trim() != embeddedValue.trim()) conflicts += field
            return
        }
        val storedText = storedValue?.trim().orEmpty()
        if (storedText.isEmpty()) return
        writes[field] = storedText
        sources[field] = DownloadTagRepairSource.STORED
    }

    resolve(DownloadTagField.TITLE, resolved.title, isKnownTitle(embedded.title, videoId), embedded.title)
    resolve(DownloadTagField.ARTIST, resolved.artist, isKnownArtist(embedded.artist), embedded.artist)
    resolve(DownloadTagField.ALBUM, resolved.album, !embedded.album.isNullOrBlank(), embedded.album)
    repair(DownloadTagField.ALBUM_ARTIST, embedded.albumArtist, stored?.albumArtist)
    repair(DownloadTagField.TRACK_NUMBER, embedded.trackNumber?.toString(), stored?.trackNumber?.toString())
    repair(DownloadTagField.TRACK_TOTAL, embedded.trackTotal?.toString(), stored?.trackTotal?.toString())
    repair(DownloadTagField.DISC_NUMBER, embedded.discNumber?.toString(), stored?.discNumber?.toString())
    repair(DownloadTagField.GENRE, embedded.genre, stored?.genre)
    repair(DownloadTagField.RELEASE_DATE, embedded.releaseDate, stored?.releaseDate)

    return DownloadTagRepairPlan(
        videoId = videoId,
        filePath = filePath,
        writes = writes,
        sources = sources,
        conflicts = conflicts,
        needsNetwork = stored == null && resolved.title.value == null,
    )
}
