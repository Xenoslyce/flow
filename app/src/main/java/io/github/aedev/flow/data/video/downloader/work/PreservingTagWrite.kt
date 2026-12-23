package io.github.aedev.flow.data.video.downloader.work

import androidx.media3.common.Metadata
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagField
import io.github.aedev.flow.data.video.downloader.tags.DownloadTags
import io.github.aedev.flow.data.video.downloader.tags.EmbeddedTags
import io.github.aedev.flow.data.video.downloader.tags.Mp4IlstSnapshot
import io.github.aedev.flow.data.video.downloader.tags.Mp4TagWriter
import io.github.aedev.flow.data.video.downloader.tags.RepairFields
import io.github.aedev.flow.data.video.downloader.tags.TagRepair
import java.io.File
import java.io.IOException

/**
 * The part of a repair write that decides what to write and proves nothing else changed (ULTRA-033).
 * A write used to rebuild the whole `ilst` from the plan with no picture, so every M4A it touched lost
 * its cover, and a file without Flow's own marker was refilled from the download record. Now:
 *
 * 1. Trust gate: the file's boxes are read first. A box walk that fails, or an `ilst` that holds tags
 *    Media3 returned nothing for (a timeout or a failed parse), stops the write; a file with no tags
 *    at all is a trusted absence and stays repairable.
 * 2. Recheck: a planned field the file has gained since the plan is left alone by the automatic pass;
 *    "Write tags to file" is the viewer's own ask and writes what they picked.
 * 3. Base: Flow's own tags when the file has them, else the record with every value the file already
 *    carries put back over it.
 * 4. Verify on the staged copy, before the caller renames it: the picture's bytes are the original's,
 *    the planned fields read back, and every field the file had and the plan did not touch reads the same.
 *
 * Media3 entries come through [entriesOf] so the checks run on the JVM in tests.
 */
internal class PreservingTagWrite(
    private val writer: Mp4TagWriter,
    private val entriesOf: suspend (File) -> List<Metadata.Entry>,
) {
    sealed interface Plan {
        data object NothingToDo : Plan

        data class Refused(
            val reason: String,
        ) : Plan

        class Write(
            val fields: RepairFields,
            val tags: DownloadTags,
            val cover: ByteArray?,
            val before: EmbeddedTags,
        ) : Plan
    }

    /** Reads [file] and decides the write; touches nothing. */
    suspend fun plan(
        file: File,
        planned: RepairFields,
        record: DownloadTags,
        overridePopulated: Boolean,
    ): Plan {
        if (planned.isEmpty()) return Plan.NothingToDo
        val snapshot = Mp4IlstSnapshot.read(file)
        if (snapshot == Mp4IlstSnapshot.Unreadable) return Plan.Refused("boxes unreadable")
        val entries = entriesOf(file)
        val tagged = snapshot as? Mp4IlstSnapshot.Tags
        if (tagged != null && tagged.hasMedia3Atoms && entries.isEmpty()) return Plan.Refused("tags present but not read")
        val before = EmbeddedTags.fromEntries(entries)
        val fields = if (overridePopulated) planned else recheckPlannedFields(planned, before)
        if (fields.isEmpty()) return Plan.NothingToDo
        val base = before.flow ?: preservingBase(before, record, tagged?.description)
        return Plan.Write(fields, TagRepair(fields).merge(base), tagged?.cover, before)
    }

    /**
     * Writes [plan] into [copy] and checks it; null when the copy is safe to move over the original,
     * else why it is not.
     */
    @Throws(IOException::class)
    suspend fun writeAndVerify(
        copy: File,
        plan: Plan.Write,
    ): String? {
        writer.write(copy, plan.tags, plan.cover)
        val staged = Mp4IlstSnapshot.read(copy) as? Mp4IlstSnapshot.Tags ?: return "staged copy has no tags"
        if (!sameCover(plan.cover, staged.cover)) return "picture did not survive"
        val after = EmbeddedTags.fromEntries(entriesOf(copy))
        if (!plan.fields.all { (field, value) -> after.fieldValue(field) == value }) return "written tags did not read back"
        if (!preservedFieldsMatch(plan.before, after, plan.fields.keys)) return "kept tags changed"
        return null
    }
}

/**
 * The planned fields still worth writing: a field the file has gained since planning is left as the
 * file has it, and one that already holds the planned value needs no write. Blank counts as missing,
 * as in the planner.
 */
internal fun recheckPlannedFields(
    planned: RepairFields,
    current: EmbeddedTags?,
): RepairFields =
    planned.filter { (field, _) ->
        val now = current?.fieldValue(field)?.trim()
        now.isNullOrEmpty()
    }

/** The record, with every value a file without Flow's marker already carries put back over it. */
internal fun preservingBase(
    file: EmbeddedTags?,
    record: DownloadTags,
    mp4Description: String? = null,
): DownloadTags {
    if (file == null) return record
    return record.copy(
        title = file.title?.takeIf(String::isNotBlank) ?: record.title,
        artists = file.artist?.takeIf(String::isNotBlank)?.let { listOf(it) } ?: record.artists,
        album = file.album?.takeIf(String::isNotBlank) ?: record.album,
        albumArtist = file.albumArtist?.takeIf(String::isNotBlank) ?: record.albumArtist,
        trackNumber = file.trackNumber ?: record.trackNumber,
        trackTotal = file.trackTotal ?: record.trackTotal,
        discNumber = file.discNumber ?: record.discNumber,
        genre = file.genre?.takeIf(String::isNotBlank) ?: record.genre,
        releaseDate = file.releaseDate?.takeIf(String::isNotBlank) ?: record.releaseDate,
        description = (mp4Description ?: file.description)?.takeIf(String::isNotBlank) ?: record.description,
        sourceUrl = file.comment?.takeIf(String::isNotBlank) ?: record.sourceUrl,
        lyrics = file.lyrics?.takeIf(String::isNotBlank) ?: record.lyrics,
    )
}

/** Every field [before] carried and the write did not set reads the same in [after], lyrics included. */
internal fun preservedFieldsMatch(
    before: EmbeddedTags,
    after: EmbeddedTags,
    written: Set<DownloadTagField>,
): Boolean {
    val fieldsKept =
        DownloadTagField.entries
            .filter { it !in written }
            .all { field ->
                val was = before.fieldValue(field)?.trim()
                was.isNullOrEmpty() || was == after.fieldValue(field)?.trim()
            }
    val lyricsKept = before.lyrics.isNullOrBlank() || before.lyrics == after.lyrics
    return fieldsKept && lyricsKept
}

/** Both absent, or the same bytes. */
internal fun sameCover(
    original: ByteArray?,
    staged: ByteArray?,
): Boolean =
    when {
        original == null -> staged == null
        staged == null -> false
        else -> original.contentEquals(staged)
    }

internal fun EmbeddedTags.fieldValue(field: DownloadTagField): String? =
    when (field) {
        DownloadTagField.TITLE -> title
        DownloadTagField.ARTIST -> artist
        DownloadTagField.ALBUM -> album
        DownloadTagField.ALBUM_ARTIST -> albumArtist
        DownloadTagField.TRACK_NUMBER -> trackNumber?.toString()
        DownloadTagField.TRACK_TOTAL -> trackTotal?.toString()
        DownloadTagField.DISC_NUMBER -> discNumber?.toString()
        DownloadTagField.GENRE -> genre
        DownloadTagField.RELEASE_DATE -> releaseDate
    }
