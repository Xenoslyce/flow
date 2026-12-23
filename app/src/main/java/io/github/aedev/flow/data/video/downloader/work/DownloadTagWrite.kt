package io.github.aedev.flow.data.video.downloader.work

import android.media.MediaMetadataRetriever
import android.util.Log
import io.github.aedev.flow.data.local.dao.DownloadDao
import io.github.aedev.flow.data.local.entity.DownloadItemStatus
import io.github.aedev.flow.data.music.record.DetailValues
import io.github.aedev.flow.data.music.record.ResolvedValue
import io.github.aedev.flow.data.music.record.TrackConfidence
import io.github.aedev.flow.data.music.record.TrackRecord
import io.github.aedev.flow.data.music.record.TrackRecords
import io.github.aedev.flow.data.music.record.durationsDisagree
import io.github.aedev.flow.data.music.record.isKnownArtist
import io.github.aedev.flow.data.music.record.isKnownTitle
import io.github.aedev.flow.data.music.record.resolveDetails
import io.github.aedev.flow.data.video.downloader.tags.DownloadTagField
import io.github.aedev.flow.data.video.downloader.tags.TagWriteOutcome
import io.github.aedev.flow.data.video.storage.DownloadFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** One field of a single song's tag write: what its file says beside what the details resolve to. */
data class TagWriteField(
    val field: DownloadTagField,
    val inFile: String?,
    val resolved: ResolvedValue<String>,
    /** The file already carries a known value here, which is never replaced unless the viewer asks. */
    val fileKnows: Boolean,
) {
    /** The resolved value is not what the file says. */
    val differs: Boolean get() = resolved.value != null && resolved.value != inFile?.trim()

    /**
     * Ticked when the page opens: the file does not know this value, the value is not a guess from
     * the file name, and the lengths agree. Anything else waits for the viewer to tick it.
     */
    fun preselected(lengthsDisagree: Boolean): Boolean = differs && !fileKnows && !resolved.isDerived && !lengthsDisagree
}

/** Why a downloaded song's file cannot be written. */
enum class TagWriteBlock {
    /** Saved into a folder picked through the system's folder picker. */
    PICKED_FOLDER,

    /** Kept as separate video and audio files. */
    SEVERAL_FILES,

    /** The record's file is no longer there. */
    FILE_MISSING,
}

/** Everything the "Write tags to file" page shows for one downloaded song. */
data class DownloadTagWriteDetails(
    val videoId: String,
    val fileName: String,
    val fields: List<TagWriteField>,
    val fileDurationMs: Long?,
    val recordDurationSeconds: Int?,
    val block: TagWriteBlock?,
    internal val candidate: DownloadRepairCandidate?,
) {
    /** The file is more than a second longer or shorter than the record says: it may be another recording. */
    val lengthsDisagree: Boolean get() = durationsDisagree(fileDurationMs, recordDurationSeconds)

    val preselected: Set<DownloadTagField>
        get() = fields.filter { it.preselected(lengthsDisagree) }.map { it.field }.toSet()
}

/**
 * Title, artist and album of one song as its file carries them beside what [resolveDetails] gives,
 * with the file's own values treated as the stored side. Pure, so it is unit tested.
 */
fun tagWriteFields(
    videoId: String,
    record: DetailValues,
    inFile: DetailValues,
    fileName: String,
): List<TagWriteField> {
    val resolved = resolveDetails(videoId, record = record, embedded = inFile, fileName = fileName)
    return listOf(
        TagWriteField(DownloadTagField.TITLE, inFile.title, resolved.title, isKnownTitle(inFile.title, videoId)),
        TagWriteField(DownloadTagField.ARTIST, inFile.artist, resolved.artist, isKnownArtist(inFile.artist)),
        TagWriteField(DownloadTagField.ALBUM, inFile.album, resolved.album, !inFile.album.isNullOrBlank()),
    )
}

/** What [record] learned from YouTube Music itself, the only values kept on a download row unasked. */
internal fun TrackRecord.authoritativeValues(): DetailValues =
    DetailValues(
        title = title?.takeIf { it.confidence == TrackConfidence.AUTHORITATIVE }?.value,
        artist = artist?.takeIf { it.confidence == TrackConfidence.AUTHORITATIVE }?.let { showableArtist },
        durationSeconds = durationSeconds?.takeIf { it.confidence == TrackConfidence.AUTHORITATIVE }?.value,
    )

/**
 * Reads one downloaded song for the "Write tags to file" page and writes the fields the viewer
 * picked, through the same tagged-copy path the repair pass uses.
 */
@Singleton
class DownloadTagWriteStore
    @Inject
    constructor(
        private val downloadDao: DownloadDao,
        private val repairStore: DownloadTagRepairStore,
        private val repairer: DownloadTagRepairer,
        private val keeper: DownloadDetailsKeeper,
    ) {
        /** The song's file beside its details, or null when the song has no finished download. */
        suspend fun load(videoId: String): DownloadTagWriteDetails? =
            withContext(Dispatchers.IO) {
                // What YouTube Music answered is kept on the row first, so the row is the record read below.
                TrackRecords.current(videoId)?.let { keeper.keep(videoId, it.authoritativeValues()) }
                val row = downloadDao.getDownloadWithItems(videoId) ?: return@withContext null
                if (row.overallStatus != DownloadItemStatus.COMPLETED) return@withContext null
                val record = row.download.detailValues()
                val item = row.items.singleOrNull()
                val block =
                    when {
                        item == null -> TagWriteBlock.SEVERAL_FILES
                        DownloadFiles.isDocument(item.filePath) -> TagWriteBlock.PICKED_FOLDER
                        !File(item.filePath).isFile -> TagWriteBlock.FILE_MISSING
                        else -> null
                    }
                val candidate = if (block == null) repairStore.inspect(row) else null
                val embedded = candidate?.embedded
                val inFile = DetailValues(title = embedded?.title, artist = embedded?.artist, album = embedded?.album)
                val fileName = item?.fileName.orEmpty()
                DownloadTagWriteDetails(
                    videoId = videoId,
                    fileName = fileName,
                    fields = tagWriteFields(videoId, record, inFile, fileName),
                    fileDurationMs = candidate?.file?.let(::durationOf),
                    recordDurationSeconds = record.durationSeconds,
                    block = if (block == null && candidate == null) TagWriteBlock.FILE_MISSING else block,
                    candidate = candidate,
                )
            }

        /**
         * Writes the [picked] fields' resolved values into the file. Once the file carries them, the
         * values the row did not know are kept on it too, so a guess the viewer confirmed is a fact.
         */
        suspend fun write(
            details: DownloadTagWriteDetails,
            picked: Set<DownloadTagField>,
        ): TagWriteOutcome {
            val candidate = details.candidate ?: return TagWriteOutcome.UNSUPPORTED
            val values =
                details.fields
                    .filter { it.field in picked }
                    .mapNotNull { field -> field.resolved.value?.let { field.field to it } }
                    .toMap()
            // The viewer picked these values, so they go in even over a field filled since the plan (ULTRA-033).
            val outcome = repairer.write(candidate, values, overridePopulated = true)
            if (outcome == TagWriteOutcome.TAGGED) {
                keeper.keep(
                    details.videoId,
                    DetailValues(title = values[DownloadTagField.TITLE], artist = values[DownloadTagField.ARTIST]),
                )
            }
            return outcome
        }

        private fun durationOf(file: File): Long? {
            val retriever = MediaMetadataRetriever()
            return try {
                retriever.setDataSource(file.absolutePath)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Could not read the length of ${file.name}", e)
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

        private companion object {
            const val TAG = "DownloadTagWriteStore"
        }
    }
