package io.github.aedev.flow.data.video.downloader.tags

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
 * eligible. Embedded title, artist and album are authoritative and are never overwritten. Missing
 * values come from the stored request first, then an `Artist - Title` filename parse; album is never
 * guessed from a folder or a filename.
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

    val parsed = parseArtistTitleFileName(fileName)
    val writes = linkedMapOf<DownloadTagField, String>()
    val sources = linkedMapOf<DownloadTagField, DownloadTagRepairSource>()
    val conflicts = linkedSetOf<DownloadTagField>()

    fun repair(
        field: DownloadTagField,
        embeddedValue: String?,
        storedValue: String?,
        derivedValue: String? = null,
    ) {
        val embeddedText = embeddedValue?.trim().orEmpty()
        if (embeddedText.isNotEmpty()) {
            if (!storedValue.isNullOrBlank() || !derivedValue.isNullOrBlank()) conflicts += field
            return
        }
        val storedText = storedValue?.trim().orEmpty()
        if (storedText.isNotEmpty()) {
            writes[field] = storedText
            sources[field] = DownloadTagRepairSource.STORED
            return
        }
        val derivedText = derivedValue?.trim().orEmpty()
        if (derivedText.isNotEmpty()) {
            writes[field] = derivedText
            sources[field] = DownloadTagRepairSource.FILENAME
        }
    }

    repair(DownloadTagField.TITLE, embedded.title, stored?.title, parsed?.title)
    repair(DownloadTagField.ARTIST, embedded.artist, stored?.displayArtist(), parsed?.artist)
    repair(DownloadTagField.ALBUM, embedded.album, stored?.album)
    repair(DownloadTagField.ALBUM_ARTIST, embedded.albumArtist, stored?.albumArtist)
    repair(DownloadTagField.TRACK_NUMBER, embedded.trackNumber?.toString(), stored?.trackNumber?.toString())
    repair(DownloadTagField.TRACK_TOTAL, embedded.trackTotal?.toString(), stored?.trackTotal?.toString())
    repair(DownloadTagField.DISC_NUMBER, embedded.discNumber?.toString(), stored?.discNumber?.toString())
    repair(DownloadTagField.GENRE, embedded.genre, stored?.genre)
    repair(DownloadTagField.RELEASE_DATE, embedded.releaseDate, stored?.releaseDate)

    val missingCore =
        embedded.title.isNullOrBlank() &&
            stored?.title.isNullOrBlank() &&
            parsed?.title.isNullOrBlank()
    return DownloadTagRepairPlan(
        videoId = videoId,
        filePath = filePath,
        writes = writes,
        sources = sources,
        conflicts = conflicts,
        needsNetwork = stored == null && missingCore,
    )
}

/** `Artist - Title` as written by the old downloader; null when [fileName] has no such split. */
internal fun parseArtistTitleFileName(fileName: String): ArtistTitle? {
    val stem = fileName.substringAfterLast('/').substringBeforeLast('.')
    val separator = stem.indexOf(" - ")
    if (separator <= 0 || separator >= stem.length - 3) return null
    val artist = stem.substring(0, separator).trim()
    val title = stem.substring(separator + 3).trim()
    if (artist.isEmpty() || title.isEmpty()) return null
    return ArtistTitle(artist = artist, title = title)
}

internal data class ArtistTitle(
    val artist: String,
    val title: String,
)
