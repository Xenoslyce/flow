package io.github.aedev.flow.data.video.downloader.work

import android.net.Uri
import android.util.Log
import io.github.aedev.flow.data.local.dao.DownloadDao
import io.github.aedev.flow.data.local.entity.DownloadItemStatus
import io.github.aedev.flow.data.local.entity.DownloadWithItems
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
        suspend fun scan(): List<DownloadRepairCandidate> {
            val rows = downloadDao.getAllDownloadsWithItemsOnce().filter(::isCandidate)
            return rows.mapNotNull { row ->
                coroutineContext.ensureActive()
                inspect(row)
            }
        }

        private suspend fun inspect(row: DownloadWithItems): DownloadRepairCandidate? {
            val item = row.items.singleOrNull() ?: return null
            val file = File(item.filePath)
            if (!file.isFile) return null
            val embedded = DownloadSidecar.read(file) ?: tagReader.read(Uri.fromFile(file)) ?: emptyTags()
            val legacy = LegacyDownloadRequest.from(row)
            // A row from before the request was stored has no artist or album yet; the saved watch
            // page fills them, and a page that does not load leaves the row to the filename parse.
            val stored =
                legacy.tags.takeIf { it.artists.isNotEmpty() || it.album != null }
                    ?: runCatching { enricher.enrich(legacy).tags }.getOrNull()
            val plan =
                planDownloadTagRepair(
                    videoId = row.download.videoId,
                    filePath = item.filePath,
                    hasDownloadRecord = true,
                    stored = stored,
                    embedded = embedded,
                    fileName = item.fileName,
                ) ?: return null
            return DownloadRepairCandidate(row = row, file = file, plan = plan, keptFields = keptFields(embedded))
        }

        /** Whether the file should be offered at all: finished, single-file, under a real id. */
        private fun isCandidate(row: DownloadWithItems): Boolean {
            val item = row.items.singleOrNull() ?: return false
            return row.overallStatus == DownloadItemStatus.COMPLETED &&
                !row.download.videoId.startsWith(RECOVERED_PREFIX) &&
                !DownloadFiles.isDocument(item.filePath)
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
        private val reader: DownloadTagReader,
        private val writer: Mp4TagWriter,
        private val validator: DownloadValidator,
    ) {
        suspend fun repair(
            candidates: List<DownloadRepairCandidate>,
            onProgress: suspend (done: Int, total: Int) -> Unit,
        ): RepairRunResult {
            val targets =
                candidates
                    .filterNot { candidate -> candidate.plan.isEmpty }
                    .filterNot { candidate ->
                        candidate.plan.writes.keys
                            .all { it == DownloadTagField.TITLE } &&
                            candidate.plan.sources[DownloadTagField.TITLE] == DownloadTagRepairSource.FILENAME
                    }.take(MAX_FILES)
            var tagged = 0
            var unchanged = 0
            var unsupported = 0
            var failed = 0
            targets.forEachIndexed { index, candidate ->
                coroutineContext.ensureActive()
                when (write(candidate)) {
                    TagWriteOutcome.TAGGED -> tagged++
                    TagWriteOutcome.NOTHING_TO_DO -> unchanged++
                    TagWriteOutcome.UNSUPPORTED -> unsupported++
                    TagWriteOutcome.FAILED -> failed++
                }
                onProgress(index + 1, targets.size)
            }
            return RepairRunResult(tagged = tagged, unchanged = unchanged, unsupported = unsupported, failed = failed)
        }

        private suspend fun write(candidate: DownloadRepairCandidate): TagWriteOutcome =
            withContext(Dispatchers.IO) {
                val file = candidate.file
                val fields: RepairFields = candidate.plan.writes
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

        private companion object {
            const val TAG = "DownloadTagRepairer"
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
