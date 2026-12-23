package io.github.aedev.flow.data.video.downloader.work

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.entity.DownloadItemStatus
import io.github.aedev.flow.data.local.entity.DownloadWithItems
import io.github.aedev.flow.data.music.record.isKnownArtist
import io.github.aedev.flow.data.music.record.isKnownTitle
import io.github.aedev.flow.data.video.downloader.tags.DownloadSidecar
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagField
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagReader
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagRepairPlan
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagRepairSource
import io.github.aedev.flow.data.video.downloader.tags.EmbeddedTags
import io.github.aedev.flow.data.video.downloader.tags.Mp4TagWriter
import io.github.aedev.flow.data.video.downloader.tags.RepairFields
import io.github.aedev.flow.data.video.downloader.tags.TagRepair
import io.github.aedev.flow.data.video.downloader.tags.TagWriteOutcome
import io.github.aedev.flow.data.video.downloader.tags.displayArtist
import io.github.aedev.flow.data.video.downloader.tags.planDownloadTagRepair
import io.github.aedev.flow.data.video.downloader.tags.stagedCopyOf
import io.github.aedev.flow.data.video.storage.DownloadFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * A download the repair may look at: one finished file with a plan for what it is missing.
 *
 * [keptFields] lists the fields the file already carries, so the confirmation can say what a repair
 * will leave alone.
 */
data class DownloadRepairCandidate(
    val row: DownloadWithItems,
    val file: File,
    val plan: DownloadTagRepairPlan,
    val keptFields: Set<DownloadTagField>,
    /** What the file carries now: its sidecar, else its own tags. */
    val embedded: EmbeddedTags,
)

/** Why a download record was not looked at, so a zero on the repair page always has a reason beside it. */
enum class RepairSkip {
    /** Still downloading, paused, failed or cancelled. */
    UNFINISHED,

    /** Saved into a folder picked through the system's folder picker; a provider's document cannot be tagged in place yet. */
    PICKED_FOLDER,

    /** Kept as separate video and audio files. */
    SEVERAL_FILES,

    /** The record points at a file that is no longer there. */
    FILE_MISSING,

    /** The file is there but carries no tags and does not open as audio or video. */
    UNREADABLE,
}

/** Why a record cannot be repaired as a plain file, or null when it can. */
internal fun repairSkipOf(row: DownloadWithItems): RepairSkip? {
    if (row.overallStatus != DownloadItemStatus.COMPLETED) return RepairSkip.UNFINISHED
    val item = row.items.singleOrNull() ?: return RepairSkip.SEVERAL_FILES
    if (DownloadFiles.isDocument(item.filePath)) return RepairSkip.PICKED_FOLDER
    return null
}

/**
 * Whether a confirmed run writes this file: it has something to write, and that is more than one
 * title read from the file name, which could replace a better title another player wrote.
 */
val DownloadRepairCandidate.willWrite: Boolean
    get() =
        !plan.isEmpty &&
            !(
                plan.writes.keys.all { it == DownloadTagField.TITLE } &&
                    plan.sources[DownloadTagField.TITLE] == DownloadTagRepairSource.FILENAME
            )

/**
 * Plans the tags one download is missing. [DownloadRepairPlanner] runs it over every download for
 * the repair page; the song menu's tag write runs it for one.
 */
@Singleton
class DownloadTagRepairStore
    @Inject
    constructor(
        private val tagReader: DownloadTagReader,
        private val enricher: DownloadMetadataEnricher,
    ) {
        /**
         * The one file of a finished download with a record, read and planned; null when the file is
         * gone. Only a row that knows neither a title nor an artist asks the saved watch page, and
         * only when [lookUp]: the repair page's check never asks, so counting costs no request. Its
         * lookup tier fills such rows first (OMEGA 9.4).
         */
        suspend fun inspect(
            row: DownloadWithItems,
            lookUp: Boolean = true,
        ): DownloadRepairCandidate? = inspect(row, lookUp) { readTags(it) }

        /**
         * [inspect] with the file's tags read by [embeddedOf], so the check reads each file once. An
         * overload rather than a default value: a suspend lambda as a default argument crashes the
         * compiler's coroutine lowering.
         */
        suspend fun inspect(
            row: DownloadWithItems,
            lookUp: Boolean,
            embeddedOf: suspend (File) -> EmbeddedTags?,
        ): DownloadRepairCandidate? {
            val item = row.items.singleOrNull() ?: return null
            val file = File(item.filePath)
            if (!file.isFile) return null
            val embedded = embeddedOf(file) ?: emptyTags()
            val legacy = LegacyDownloadRequest.from(row)
            // The record comes first; a lookup that does not load leaves the row as it is, then the file name.
            val stored =
                legacy.tags.takeIf { !lookUp || isKnownTitle(it.title, it.videoId) || isKnownArtist(it.displayArtist()) }
                    ?: runCatching { enricher.enrich(legacy).tags }.getOrNull()
                    ?: legacy.tags
            val plan =
                planDownloadTagRepair(
                    videoId = row.download.videoId,
                    filePath = item.filePath,
                    hasDownloadRecord = true,
                    stored = stored,
                    embedded = embedded,
                    fileName = item.fileName,
                ) ?: return null
            return DownloadRepairCandidate(row = row, file = file, plan = plan, keptFields = keptFields(embedded), embedded = embedded)
        }

        /** What a file carries now: its sidecar, else its own tags; null when it carries none. */
        suspend fun readTags(file: File): EmbeddedTags? = DownloadSidecar.read(file) ?: tagReader.read(Uri.fromFile(file))

        private fun emptyTags() = EmbeddedTags(flow = null, title = null, artist = null, album = null, cover = null)

        private fun keptFields(tags: EmbeddedTags): Set<DownloadTagField> =
            buildSet {
                if (!tags.title.isNullOrBlank()) add(DownloadTagField.TITLE)
                if (!tags.artist.isNullOrBlank()) add(DownloadTagField.ARTIST)
                if (!tags.album.isNullOrBlank()) add(DownloadTagField.ALBUM)
                if (tags.albumArtist != null) add(DownloadTagField.ALBUM_ARTIST)
                if (tags.trackNumber != null) add(DownloadTagField.TRACK_NUMBER)
                if (tags.trackTotal != null) add(DownloadTagField.TRACK_TOTAL)
                if (tags.discNumber != null) add(DownloadTagField.DISC_NUMBER)
                if (tags.genre != null) add(DownloadTagField.GENRE)
                if (tags.releaseDate != null) add(DownloadTagField.RELEASE_DATE)
            }
    }

/** One file a repair pass reached, and what became of it, for the page's per-file summary. */
data class RepairFileResult(
    val name: String,
    val outcome: TagWriteOutcome,
)

/** What one bounded repair pass did. */
data class RepairRunResult(
    val total: Int,
    val tagged: Int,
    val unchanged: Int,
    val unsupported: Int,
    val failed: Int,
    val files: List<RepairFileResult> = emptyList(),
) {
    val written: Int get() = tagged

    val hasFailure: Boolean get() = failed > 0
}

/**
 * Writes the plans from [DownloadTagRepairStore] one file at a time, never more than [MAX_FILES] per
 * run. An MP4 or M4A is tagged as a copy beside it and renamed over the original only after it still
 * reads as tagged; another container gets a sidecar file beside it. A failure on one file is
 * counted and the pass goes on, so a single unreadable file cannot stop the rest.
 */
@Singleton
class DownloadTagRepairer
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
        private val reader: DownloadTagReader,
        private val writer: Mp4TagWriter,
        private val validator: DownloadValidator,
    ) {
        suspend fun repair(
            candidates: List<DownloadRepairCandidate>,
            dryRun: Boolean = false,
            onProgress: suspend (done: Int, total: Int) -> Unit,
        ): RepairRunResult {
            val targets = candidates.filter { it.willWrite }.take(MAX_FILES)
            val files = ArrayList<RepairFileResult>(targets.size)
            targets.forEachIndexed { index, candidate ->
                coroutineContext.ensureActive()
                files += RepairFileResult(candidate.file.name, write(candidate, candidate.plan.writes, dryRun))
                onProgress(index + 1, targets.size)
            }
            return RepairRunResult(
                total = targets.size,
                tagged = files.count { it.outcome == TagWriteOutcome.TAGGED },
                unchanged = files.count { it.outcome == TagWriteOutcome.NOTHING_TO_DO },
                unsupported = files.count { it.outcome == TagWriteOutcome.UNSUPPORTED },
                failed = files.count { it.outcome == TagWriteOutcome.FAILED },
                files = files,
            )
        }

        /**
         * Writes [fields] into one file through the same path the pass uses: a tagged copy in the same
         * folder, read back and played through before it is moved over the original, or a sidecar for
         * a container that cannot carry tags. The media index is told about that one file, so the
         * library reads it again without indexing everything (OMEGA 9.12, 9.15).
         *
         * A process killed before the move leaves the original as it was and a stray copy, which the
         * next write of that file replaces; the move itself is one rename on the same file system.
         * [dryRun] does everything but the move: the checked copy is deleted and no sidecar is written.
         */
        suspend fun write(
            candidate: DownloadRepairCandidate,
            fields: RepairFields,
            dryRun: Boolean = false,
            overridePopulated: Boolean = false,
        ): TagWriteOutcome =
            withContext(Dispatchers.IO) {
                if (fields.isEmpty()) return@withContext TagWriteOutcome.NOTHING_TO_DO
                val file = candidate.file
                val id = candidate.row.download.videoId
                val plan =
                    try {
                        val record = LegacyDownloadRequest.from(candidate.row).tags
                        if (!DownloadSidecar.isEmbeddable(file)) {
                            return@withContext writeSidecar(file, id, fields, record, dryRun, overridePopulated)
                        }
                        preserving.plan(file, fields, record, overridePopulated)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "$id: tags unreadable", e)
                        return@withContext TagWriteOutcome.FAILED
                    }
                val write =
                    when (plan) {
                        PreservingTagWrite.Plan.NothingToDo -> {
                            return@withContext TagWriteOutcome.NOTHING_TO_DO
                        }

                        is PreservingTagWrite.Plan.Refused -> {
                            Log.w(TAG, "$id: left as it is, ${plan.reason}")
                            return@withContext TagWriteOutcome.FAILED
                        }

                        is PreservingTagWrite.Plan.Write -> {
                            plan
                        }
                    }
                val copy = stagedCopyOf(file)
                try {
                    if ((file.parentFile?.usableSpace ?: 0L) < file.length() * 2) return@withContext TagWriteOutcome.FAILED
                    file.copyTo(copy, overwrite = true)
                    preserving.writeAndVerify(copy, write)?.let { reason ->
                        Log.w(TAG, "$id: left as it is, $reason")
                        return@withContext TagWriteOutcome.FAILED
                    }
                    val expectedMs = candidate.row.download.duration * 1000
                    if (!validator.isPlayable(copy, expectVideo = !candidate.row.isAudioOnly, expectedDurationMs = expectedMs)) {
                        Log.w(TAG, "$id: repaired copy did not play")
                        return@withContext TagWriteOutcome.FAILED
                    }
                    if (dryRun) return@withContext TagWriteOutcome.TAGGED
                    if (!copy.renameTo(file)) return@withContext TagWriteOutcome.FAILED
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
                    TagWriteOutcome.TAGGED
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    Log.w(TAG, "$id: repair failed", e)
                    TagWriteOutcome.FAILED
                } finally {
                    if (copy.exists()) copy.delete()
                }
            }

        /**
         * A container the app cannot tag keeps its tags in a sidecar. A sidecar that exists but cannot
         * be read is left exactly as it is, the old sidecar's picture is carried into the new one, and
         * a field the file has gained since planning is kept unless the viewer asked for it.
         */
        private suspend fun writeSidecar(
            file: File,
            id: String,
            planned: RepairFields,
            record: io.github.aedev.flow.data.video.downloader.tags.DownloadTags,
            dryRun: Boolean,
            overridePopulated: Boolean,
        ): TagWriteOutcome {
            val old = DownloadSidecar.read(file)
            if (old == null && DownloadSidecar.fileFor(file).isFile) {
                Log.w(TAG, "$id: sidecar unreadable, left as it is")
                return TagWriteOutcome.FAILED
            }
            val current = old ?: reader.read(Uri.fromFile(file))
            val fields = if (overridePopulated) planned else recheckPlannedFields(planned, current)
            if (fields.isEmpty()) return TagWriteOutcome.NOTHING_TO_DO
            val tags = TagRepair(fields).merge(current?.flow ?: preservingBase(current, record))
            return if (dryRun) TagWriteOutcome.TAGGED else sidecar(file, tags, old?.cover)
        }

        /**
         * A container the app cannot tag is covered by a sidecar file beside it, written atomically.
         * The media file's date is touched and the index told, so the library sees the change and
         * reads that file again with its sidecar.
         */
        private fun sidecar(
            file: File,
            tags: io.github.aedev.flow.data.video.downloader.tags.DownloadTags,
            cover: ByteArray?,
        ): TagWriteOutcome =
            try {
                DownloadSidecar.write(file, tags, cover)
                file.setLastModified(System.currentTimeMillis())
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
                TagWriteOutcome.TAGGED
            } catch (e: IOException) {
                Log.w(TAG, "${file.name}: sidecar not written", e)
                TagWriteOutcome.FAILED
            }

        private val preserving = PreservingTagWrite(writer) { file -> reader.entries(Uri.fromFile(file)) }

        companion object {
            private const val TAG = "DownloadTagRepairer"

            /** The most files one confirmed run writes. */
            const val MAX_FILES = 200
        }
    }
