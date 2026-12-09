package io.github.aedev.flow.data.localmedia

import kotlinx.serialization.Serializable

/** The tags a file's container carries, exactly as written; null where it has none. */
@Serializable
data class EmbeddedText(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val albumArtist: String? = null,
    val trackNumber: Int? = null,
    val trackTotal: Int? = null,
    val discNumber: Int? = null,
    val genre: String? = null,
    val year: Int? = null,
    /** True when these tags came from a download's sidecar, not from the file itself. */
    val fromSidecar: Boolean = false,
    /** Every credited artist in order, when the file keeps them apart; empty when it has one artist tag. */
    val artists: List<String> = emptyList(),
    /** Where the artist was read; null for a plain artist tag. */
    val artistSource: LocalArtistSource? = null,
) {
    val isEmpty: Boolean
        get() =
            title == null && artist == null && album == null && albumArtist == null &&
                genre == null && year == null
}

/**
 * The item as its own file describes it. MediaStore's copy of these fields comes from the
 * device's metadata reader, which some vendors' builds damage ("Snälla" stored as "Sn??lla"), so
 * whatever the file itself carries wins; fields it lacks keep MediaStore's value. A [titleless]
 * file is named by its file name: MediaStore copies the name into the title when it indexes the
 * file and never updates it on a rename (#1214).
 */
internal fun LocalMediaItem.withEmbeddedText(
    text: EmbeddedText,
    titleless: Boolean = false,
): LocalMediaItem {
    val untagged = if (titleless) fileTitle ?: title else title
    val taggedTrack =
        if (text.trackNumber != null || text.discNumber != null) {
            (text.discNumber ?: discNumber.coerceAtLeast(1)) * DISK_TRACK_BASE + (text.trackNumber ?: 0)
        } else {
            track
        }
    val updated =
        copy(
            title = text.title ?: untagged,
            artist = text.artist ?: artist,
            album = text.album ?: album,
            albumArtist = text.albumArtist ?: albumArtist,
            trackNumber = text.trackNumber ?: trackNumber,
            trackTotal = text.trackTotal ?: trackTotal,
            discNumber = text.discNumber ?: discNumber,
            genre = text.genre ?: genre,
            year = text.year ?: year,
            track = taggedTrack,
            credits = text.artists.ifEmpty { credits },
            artistSource = text.artistSource ?: artistSource,
        )
    return if (updated == this) this else updated
}

private const val DISK_TRACK_BASE = 1_000

/** The file's name without its extension, the title MediaStore gives a file that carries none. */
internal val LocalMediaItem.fileTitle: String? get() = fileNameTitle(fileName)

internal fun fileNameTitle(fileName: String?): String? = fileName?.substringBeforeLast('.')?.takeIf(String::isNotBlank)

/** Whether MediaStore's text looks damaged, so the file is read before the list is first shown. */
internal fun LocalMediaItem.looksDamaged(): Boolean = listOf(title, artist, album).any { field -> field.any { it == '?' || it == '�' } }

/** Changes whenever the file is rewritten, so a stored read is never applied to newer contents. */
internal val LocalMediaItem.fileStamp: String get() = "$modifiedMs:$sizeBytes"

/** A field's text with the padding writers leave around it removed, or null when nothing is left. */
internal fun embeddedField(value: CharSequence?): String? =
    value
        ?.toString()
        ?.trimEnd('\u0000')
        ?.trim()
        ?.ifEmpty { null }
