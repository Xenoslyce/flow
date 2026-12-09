package io.github.aedev.flow.data.video.downloader.work

import io.github.aedev.flow.data.local.LikedVideoInfo
import io.github.aedev.flow.data.local.entity.DownloadEntity
import io.github.aedev.flow.data.local.entity.DownloadWithItems
import io.github.aedev.flow.data.model.withDetailsOf
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.record.TrackDetailsLookup
import io.github.aedev.flow.data.music.record.TrackRecord
import io.github.aedev.flow.data.music.record.isKnownTitle
import io.github.aedev.flow.data.video.RecoveredDownload

/**
 * The four repairs, cheapest first (OMEGA 9.6). Every one is counted before anything runs, and a
 * run never does more of any tier than the confirmation showed.
 */
enum class RepairTier {
    /** Free: files Flow owns but has no record of are recorded, and likes take their download row's details. */
    ADOPT,

    /** Cheap: rows with no title anywhere are asked of YouTube Music, [TrackDetailsLookup] at a time. */
    LOOKUP,

    /** Moderate: finished downloads get the tags they are missing, copied, checked and moved into place. */
    RETAG,

    /** Expensive, and only when ticked: a finished download whose file is gone or will not open is fetched again. */
    REDOWNLOAD,
}

/** One media file in a download folder, as the check read it. */
data class FoundRepairFile(
    val path: String,
    val name: String,
    /** A Flow download record points at this path. */
    val hasRecord: Boolean,
    /** Its tags or its sidecar carry Flow's ownership marker. */
    val hasMarker: Boolean,
    /** The video it is a copy of: its Flow tag's id, or the watch link in its comment; null when neither says. */
    val videoId: String?,
)

/**
 * Whether the repair may write to this file (OMEGA 2.11, 9.11). A download record is Flow's own
 * word that it wrote the file. Without one the file was found inside a download folder, which is
 * the only place the check looks, and must also carry Flow's marker, or be audio with a video id
 * its comment names: a download from before Flow marked its files. Anything else in those folders
 * belongs to the viewer and is never written.
 */
val FoundRepairFile.isOwned: Boolean
    get() = hasRecord || hasMarker || (isAudioName(name) && videoId != null)

private fun isAudioName(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in RecoveredDownload.AUDIO_EXTENSIONS

/**
 * The counts the check reports side by side, so a gap between them is visible rather than a bare
 * zero (OMEGA 9.9). They overlap on purpose: a file can be marked and recorded at once.
 */
data class RepairInventory(
    /** Flow download records, finished or not. A file the Downloads page listed without one is not counted. */
    val records: Int,
    /** Files in the download folders whose tags or sidecar carry Flow's marker. */
    val markedFiles: Int,
    /** Files a record with a known title points at, that are where it says. */
    val describedFiles: Int,
    /** Files Flow owns with no record. The first repair records them. */
    val orphans: Int,
    /** Finished records whose file is not where they say. */
    val unresolved: Int,
    /** Media files in the download folders that Flow cannot call its own, left alone. */
    val notOwned: Int,
)

/** A finished download the expensive tier would fetch again, and roughly what that costs. */
data class RedownloadCandidate(
    val row: DownloadWithItems,
    /** The file is gone; otherwise it is there but will not open. */
    val missing: Boolean,
    val bytes: Long,
)

/** Everything one check found, by tier, before anything is written (OMEGA 9.6, 9.7). */
data class RepairPlan(
    val inventory: RepairInventory,
    /** Owned files with no record. */
    val adopt: Int,
    /** Likes without a title, filled from the download row that knows it. */
    val joined: List<LikedVideoInfo>,
    /** Ids with no title anywhere, liked or downloaded. */
    val lookups: List<String>,
    /** Downloads with tags to write. */
    val retag: List<DownloadRepairCandidate>,
    val redownload: List<RedownloadCandidate>,
    /** Records the retag tier left out, by reason. */
    val skipped: Map<RepairSkip, Int>,
    /** Liked songs stored without a title, the "Unknown Title" rows (OMEGA 9.3). */
    val untitledLikes: Int,
) {
    val free: Int get() = adopt + joined.size

    /** The most requests the lookup tier makes. */
    val lookupRequests: Int get() = TrackDetailsLookup.requestsFor(lookups.size)

    /** Of [retag], the files that already carry some tags, which the repair leaves alone. */
    val kept: Int get() = retag.count { it.keptFields.isNotEmpty() }

    val redownloadBytes: Long get() = redownload.sumOf { it.bytes }

    val redownloadSeconds: Long get() = redownloadSecondsFor(redownloadBytes)

    /** Everything the first three tiers would do; the fourth is offered separately. */
    val found: Int get() = free + lookups.size + retag.size

    val isEmpty: Boolean get() = found == 0 && redownload.isEmpty()
}

/** The prefix of a row the Downloads page made for a file it found with no video id: a listing, not a download. */
internal const val RECOVERED_ID_PREFIX = "recovered_"

/** The download speed the redownload estimate assumes, said beside it: one megabyte a second. */
internal const val ASSUMED_BYTES_PER_SECOND = 1_000_000L

private const val AUDIO_BYTES_PER_SECOND = 16_000L
private const val VIDEO_BYTES_PER_SECOND = 250_000L

/**
 * Likes stored without a title that a details record already names: the song's download row first,
 * then what this session already learned of it. Filling from either costs no request (OMEGA 9.4).
 */
internal fun likesFilledFromRows(
    likes: List<LikedVideoInfo>,
    rows: Map<String, DownloadEntity>,
    records: Map<String, TrackRecord> = emptyMap(),
): List<LikedVideoInfo> =
    likes.mapNotNull { like ->
        if (isKnownTitle(like.title, like.videoId)) return@mapNotNull null
        val track =
            rows[like.videoId]?.detailValues()?.let { values ->
                values.title?.takeIf { isKnownTitle(it, like.videoId) }?.let { title ->
                    MusicTrack(like.videoId, title, values.artist.orEmpty(), "", values.durationSeconds ?: 0)
                }
            } ?: records[like.videoId]?.let { record ->
                record.title?.value?.takeIf { isKnownTitle(it, like.videoId) }?.let { title ->
                    MusicTrack(like.videoId, title, record.showableArtist.orEmpty(), "", record.durationSeconds?.value ?: 0)
                }
            } ?: return@mapNotNull null
        like.withDetailsOf(track).takeIf { it != like }
    }

/**
 * The ids no store has a title for: likes the rows could not fill, and downloads with none. A row
 * with a real title is never asked again, whatever else it lacks (OMEGA 9.5).
 */
internal fun idsToLookUp(
    likes: List<LikedVideoInfo>,
    rows: List<DownloadEntity>,
    filled: Set<String>,
): List<String> =
    (
        likes.filter { !isKnownTitle(it.title, it.videoId) && it.videoId !in filled }.map { it.videoId } +
            rows.filter { !it.videoId.startsWith(RECOVERED_ID_PREFIX) && !isKnownTitle(it.title, it.videoId) }.map { it.videoId }
    ).distinct()

/** What fetching [row] again would download: its recorded size, else its length at a typical bitrate. */
internal fun redownloadBytesOf(row: DownloadWithItems): Long =
    row.totalSize.takeIf { it > 0 }
        ?: row.downloadedSize.takeIf { it > 0 }
        ?: (row.download.duration * if (row.isAudioOnly) AUDIO_BYTES_PER_SECOND else VIDEO_BYTES_PER_SECOND)

internal fun redownloadSecondsFor(bytes: Long): Long = (bytes + ASSUMED_BYTES_PER_SECOND - 1) / ASSUMED_BYTES_PER_SECOND
