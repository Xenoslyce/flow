package io.github.aedev.flow.data.music.record

import kotlin.math.abs

/** Where a resolved value came from, in the one order a song's details resolve in. */
enum class DetailSource { RECORD, EMBEDDED, FILENAME, NONE }

/** What one source says about a song: null where it says nothing. */
data class DetailValues(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val durationSeconds: Int? = null,
)

/** One resolved value and the source it came from; [value] is null when no source knew it. */
data class ResolvedValue<T : Any>(
    val value: T?,
    val source: DetailSource,
) {
    /** Read from the file name: a guess, written to a file only once the viewer agrees to it. */
    val isDerived: Boolean get() = source == DetailSource.FILENAME
}

/** A song's details after [resolveDetails]. */
data class ResolvedDetails(
    val title: ResolvedValue<String>,
    val artist: ResolvedValue<String>,
    val album: ResolvedValue<String>,
    val durationSeconds: ResolvedValue<Int>,
)

/**
 * The one order a downloaded song's details resolve in: the persisted details record (the download's
 * own row), then the file's tag, then the file name, marked derived, then nothing, which each surface
 * shows as its own fallback. A value counts only when it is known: a title that is only the song's id
 * is no title, and an auto-generated "- Topic" channel's name is no artist. The file name never gives
 * an album or a length.
 */
fun resolveDetails(
    videoId: String,
    record: DetailValues?,
    embedded: DetailValues?,
    fileName: String?,
): ResolvedDetails {
    val derived = fileName?.let { fileNameDetails(it, videoId) }

    fun <T : Any> pick(
        known: (T) -> Boolean,
        read: (DetailValues) -> T?,
    ): ResolvedValue<T> {
        record?.let(read)?.takeIf(known)?.let { return ResolvedValue(it, DetailSource.RECORD) }
        embedded?.let(read)?.takeIf(known)?.let { return ResolvedValue(it, DetailSource.EMBEDDED) }
        derived?.let(read)?.takeIf(known)?.let { return ResolvedValue(it, DetailSource.FILENAME) }
        return ResolvedValue(null, DetailSource.NONE)
    }

    return ResolvedDetails(
        title = pick({ isKnownTitle(it, videoId) }) { it.title?.trim() },
        artist = pick(::isKnownArtist) { it.artist?.trim() },
        album = pick(String::isNotBlank) { it.album?.trim() },
        durationSeconds = pick({ it > 0 }) { it.durationSeconds },
    )
}

/**
 * What a download's file name says. Flow names an album track `04 - Title`, and the old downloader
 * wrote `Artist - Title`; any other name says nothing, so a bare name is never taken as a title.
 */
fun fileNameDetails(
    fileName: String,
    videoId: String,
): DetailValues {
    val stem =
        fileName
            .substringAfterLast('/')
            .substringBeforeLast('.')
            .trim()
    val numbered = TrackNumberPrefix.find(stem)
    val rest = numbered?.let { stem.substring(it.range.last + 1).trim() } ?: stem
    val separator = rest.indexOf(SEPARATOR)
    if (separator > 0 && separator < rest.length - SEPARATOR.length) {
        val artist = rest.substring(0, separator).trim()
        val title = rest.substring(separator + SEPARATOR.length).trim()
        if (artist.isNotEmpty() && title.isNotEmpty()) {
            return DetailValues(title = title.takeIf { isKnownTitle(it, videoId) }, artist = artist)
        }
    }
    return DetailValues(title = rest.takeIf { numbered != null && isKnownTitle(it, videoId) })
}

/**
 * Whether a file's own length and the record's differ by more than a second, which says the file
 * may not be the recording the record describes. Unknown on either side is never a disagreement.
 */
fun durationsDisagree(
    fileMs: Long?,
    recordSeconds: Int?,
): Boolean {
    if (fileMs == null || fileMs <= 0 || recordSeconds == null || recordSeconds <= 0) return false
    return abs(fileMs - recordSeconds * MILLIS_PER_SECOND) > DURATION_TOLERANCE_MS
}

private const val SEPARATOR = " - "
private val TrackNumberPrefix = Regex("""^\d{1,3} - """)
private const val MILLIS_PER_SECOND = 1_000L
private const val DURATION_TOLERANCE_MS = 1_000L
