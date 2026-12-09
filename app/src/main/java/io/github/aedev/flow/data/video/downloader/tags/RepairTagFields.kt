package io.github.aedev.flow.data.video.downloader.tags

import java.io.File

/**
 * What a tag write leaves behind for one file, so the repair screen can say why it wrote nothing.
 * [NOTHING_TO_DO] means the file already carried every value the plan asked for.
 */
enum class TagWriteOutcome { TAGGED, NOTHING_TO_DO, UNSUPPORTED, FAILED }

/** The tag fields a repair sets, in the same unit the repair plan reports them. */
typealias RepairFields = Map<DownloadTagField, String>

/** The repair rule for one file: its planned values, put over the file's own tags. */
class TagRepair(
    val fields: RepairFields,
) {
    /**
     * [base] is what the file already says (its Flow tags, or the stored request). Only the planned
     * fields change; every other value stays as the file has it.
     */
    fun merge(base: DownloadTags): DownloadTags =
        base.copy(
            title = fields[DownloadTagField.TITLE] ?: base.title,
            artists = fields[DownloadTagField.ARTIST]?.let { listOf(it) } ?: base.artists,
            album = fields[DownloadTagField.ALBUM] ?: base.album,
            albumArtist = fields[DownloadTagField.ALBUM_ARTIST] ?: base.albumArtist,
            trackNumber = fields[DownloadTagField.TRACK_NUMBER]?.toIntOrNull() ?: base.trackNumber,
            trackTotal = fields[DownloadTagField.TRACK_TOTAL]?.toIntOrNull() ?: base.trackTotal,
            discNumber = fields[DownloadTagField.DISC_NUMBER]?.toIntOrNull() ?: base.discNumber,
            genre = fields[DownloadTagField.GENRE] ?: base.genre,
            releaseDate = fields[DownloadTagField.RELEASE_DATE] ?: base.releaseDate,
        )
}

/** The copy a repair writes into before it replaces the original, so a stop never leaves half a file. */
internal fun stagedCopyOf(file: File): File = File(file.parentFile, ".${file.name}$STAGED_SUFFIX")

internal const val STAGED_SUFFIX = ".flowrepair"
