package io.github.aedev.flow.data.video.downloader.work

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import io.github.aedev.flow.data.local.dao.DownloadDao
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
}

/** One dry run: every candidate with its plan, and how many records were left out and why. */
data class RepairScan(
    val records: Int,
    val candidates: List<DownloadRepairCandidate>,
    val skipped: Map<RepairSkip, Int>,
) {
    /** The candidates a confirmed run writes, in the order it writes them. */
    val toWrite: List<DownloadRepairCandidate> get() = candidates.filter { it.willWrite }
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
 * Reads every download once and says what a repair would change. Nothing is written here, so the
 * viewer sees the full count before agreeing to anything.
 */
@Singleton
class DownloadTagRepairStore
    @Inject
    constructor(
        private val downloadDao: DownloadDao,
        private val tagReader: DownloadTagReader,
        private val enricher: DownloadMetadataEnricher,
    ) {
        suspend fun scan(): RepairScan {
            val rows = downloadDao.getAllDownloadsWithItemsOnce().filterNot { it.download.videoId.startsWith(RECOVERED_PREFIX) }
            val skipped = mutableMapOf<RepairSkip, Int>()
            val candidates =
                rows.mapNotNull { row ->
                    coroutineContext.ensureActive()
                    val skip = skipOf(row)
                    if (skip != null) {
                        skipped[skip] = (skipped[skip] ?: 0) + 1
                        return@mapNotNull null
                    }
                    inspect(row) ?: run {
                        skipped[RepairSkip.FILE_MISSING] = (skipped[RepairSkip.FILE_MISSING] ?: 0) + 1
                        null
                    }
                }
            return RepairScan(records = rows.size, candidates = candidates, skipped = skipped)
        }

        /** The one file of a finished download with a record, read and planned; null when the file is gone. */
        suspend fun inspect(row: DownloadWithItems): DownloadRepairCandidate? {
            val item = row.items.singleOrNull() ?: return null
            val file = File(item.filePath)
            if (!file.isFile) return null
            val embedded = DownloadSidecar.read(file) ?: tagReader.read(Uri.fromFile(file)) ?: emptyTags()
            val legacy = LegacyDownloadRequest.from(row)
            // The record comes first. Only a row that knows neither a title nor an artist asks the
            // saved watch page; one that does not load leaves the row as it is, then the file name.
            val stored =
                legacy.tags.takeIf { isKnownTitle(it.title, it.videoId) || isKnownArtist(it.displayArtist()) }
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

        /** Why a record cannot be repaired as a plain file, or null when it can. */
        private fun skipOf(row: DownloadWithItems): RepairSkip? {
            if (row.overallStatus != DownloadItemStatus.COMPLETED) return RepairSkip.UNFINISHED
            val item = row.items.singleOrNull() ?: return RepairSkip.SEVERAL_FILES
            if (DownloadFiles.isDocument(item.filePath)) return RepairSkip.PICKED_FOLDER
            return null
        }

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

        private companion object {
            const val RECOVERED_PREFIX = "recovered_"
        }
    }

/** What one bounded repair pass did. */
data class RepairRunResult(
    val total: Int,
    val tagged: Int,
    val unchanged: Int,
    val unsupported: Int,
    val failed: Int,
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
            onProgress: suspend (done: Int, total: Int) -> Unit,
        ): RepairRunResult {
            val targets = candidates.filter { it.willWrite }.take(MAX_FILES)
            var tagged = 0
            var unchanged = 0
            var unsupported = 0
            var failed = 0
            targets.forEachIndexed { index, candidate ->
                coroutineContext.ensureActive()
                when (write(candidate, candidate.plan.writes)) {
                    TagWriteOutcome.TAGGED -> tagged++
                    TagWriteOutcome.NOTHING_TO_DO -> unchanged++
                    TagWriteOutcome.UNSUPPORTED -> unsupported++
                    TagWriteOutcome.FAILED -> failed++
                }
                onProgress(index + 1, targets.size)
            }
            return RepairRunResult(total = targets.size, tagged = tagged, unchanged = unchanged, unsupported = unsupported, failed = failed)
        }

        /**
         * Writes [fields] into one file through the same path the pass uses: a tagged copy beside it,
         * read back and played through before it replaces the original, or a sidecar for a container
         * that cannot carry tags. The media index is told once the file changed.
         */
        suspend fun write(
            candidate: DownloadRepairCandidate,
            fields: RepairFields,
        ): TagWriteOutcome =
            withContext(Dispatchers.IO) {
                if (fields.isEmpty()) return@withContext TagWriteOutcome.NOTHING_TO_DO
                val file = candidate.file
                val base =
                    try {
                        DownloadSidecar.read(file)?.flow
                            ?: reader.read(Uri.fromFile(file))?.flow
                            ?: LegacyDownloadRequest.from(candidate.row).tags
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.w(TAG, "${candidate.row.download.videoId}: tags unreadable", e)
                        return@withContext TagWriteOutcome.FAILED
                    }
                val tags = TagRepair(fields).merge(base)
                if (!DownloadSidecar.isEmbeddable(file)) {
                    return@withContext sidecar(file, tags)
                }
                val copy = stagedCopyOf(file)
                try {
                    if ((file.parentFile?.usableSpace ?: 0L) < file.length() * 2) return@withContext TagWriteOutcome.FAILED
                    file.copyTo(copy, overwrite = true)
                    writer.write(copy, tags)
                    val written = reader.read(Uri.fromFile(copy))
                    if (written == null || !fields.all { (field, value) -> written.fieldValue(field) == value }) {
                        Log.w(TAG, "${candidate.row.download.videoId}: written tags did not read back")
                        return@withContext TagWriteOutcome.FAILED
                    }
                    val expectedMs = candidate.row.download.duration * 1000
                    if (!validator.isPlayable(copy, expectVideo = !candidate.row.isAudioOnly, expectedDurationMs = expectedMs)) {
                        Log.w(TAG, "${candidate.row.download.videoId}: repaired copy did not play")
                        return@withContext TagWriteOutcome.FAILED
                    }
                    if (!copy.renameTo(file)) return@withContext TagWriteOutcome.FAILED
                    MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
                    TagWriteOutcome.TAGGED
                } catch (e: CancellationException) {
                    throw e
                } catch (e: IOException) {
                    Log.w(TAG, "${candidate.row.download.videoId}: repair failed", e)
                    TagWriteOutcome.FAILED
                } finally {
                    if (copy.exists()) copy.delete()
                }
            }

        /** A container the app cannot tag is covered by a sidecar file beside it, written atomically. */
        private fun sidecar(
            file: File,
            tags: io.github.aedev.flow.data.video.downloader.tags.DownloadTags,
        ): TagWriteOutcome =
            try {
                DownloadSidecar.write(file, tags)
                TagWriteOutcome.TAGGED
            } catch (e: IOException) {
                Log.w(TAG, "${file.name}: sidecar not written", e)
                TagWriteOutcome.FAILED
            }

        companion object {
            private const val TAG = "DownloadTagRepairer"

            /** The most files one confirmed run writes. */
            const val MAX_FILES = 200
        }
    }

private fun EmbeddedTags.fieldValue(field: DownloadTagField): String? =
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
