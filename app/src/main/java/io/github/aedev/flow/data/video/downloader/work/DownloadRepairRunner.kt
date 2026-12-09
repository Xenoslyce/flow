package io.github.aedev.flow.data.video.downloader.work

import android.util.Log
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.model.withDetailsOf
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.record.COMPLETION_BATCH
import io.github.aedev.flow.data.music.record.DetailValues
import io.github.aedev.flow.data.music.record.TrackConfidence
import io.github.aedev.flow.data.music.record.TrackDetailsLookup
import io.github.aedev.flow.data.music.record.TrackRecords
import io.github.aedev.flow.data.music.record.toTrackRecord
import io.github.aedev.flow.data.video.DownloadRecoveryScanner
import io.github.aedev.flow.data.video.downloader.request.DownloadRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

/**
 * What the viewer agreed to on the repair page: the counts its confirmation showed. A run never
 * does more of a tier than this, even when the downloads changed in between.
 */
data class RepairChoice(
    val adopt: Int,
    val joined: Int,
    val lookups: Int,
    val retag: Int,
    /** Zero unless the viewer ticked the expensive tier. */
    val redownload: Int,
    /** Debug builds only: every step but moving a checked copy over its file, and nothing kept or queued. */
    val dryRun: Boolean = false,
)

/** Where a run is: the tier, and how far through it. */
data class RepairProgress(
    val tier: RepairTier,
    val done: Int,
    val total: Int,
)

/** What a run did, tier by tier, for the finished page. */
data class RepairOutcome(
    val adopted: Int,
    val joined: Int,
    val answered: Int,
    val unanswered: Int,
    val requests: Int,
    val retag: RepairRunResult,
    val queued: Int,
    val dryRun: Boolean,
)

/**
 * Runs the tiers the viewer agreed to, cheapest first, on a worker thread. Each tier starts from
 * what the one before it changed: an adopted file can be tagged, a looked-up title can be written.
 * Cancelling stops between files and between requests; what was already written stays written.
 */
@Singleton
class DownloadRepairRunner
    @Inject
    constructor(
        private val planner: DownloadRepairPlanner,
        private val recovery: DownloadRecoveryScanner,
        private val likes: LikedVideosRepository,
        private val keeper: DownloadDetailsKeeper,
        private val repairer: DownloadTagRepairer,
        private val controller: DownloadController,
    ) {
        suspend fun run(
            choice: RepairChoice,
            onProgress: suspend (RepairProgress) -> Unit,
        ): RepairOutcome {
            val plan = planner.plan()

            val freeTotal = choice.adopt + choice.joined
            onProgress(RepairProgress(RepairTier.ADOPT, 0, freeTotal))
            val adopted =
                when {
                    choice.adopt == 0 || plan.adopt == 0 -> 0
                    choice.dryRun -> minOf(plan.adopt, choice.adopt)
                    else -> recovery.scanAndRecoverDownloads()
                }
            val joined = plan.joined.take(choice.joined)
            if (!choice.dryRun && joined.isNotEmpty()) likes.updateDetails(joined)
            onProgress(RepairProgress(RepairTier.ADOPT, freeTotal, freeTotal))

            val ids = plan.lookups.take(choice.lookups)
            val lookup = lookUp(ids, choice.dryRun) { done -> onProgress(RepairProgress(RepairTier.LOOKUP, done, ids.size)) }

            // The confirmed downloads, and any the lookup just named, which had no title to write before.
            val allowed = plan.retag.take(choice.retag).mapTo(HashSet()) { it.row.download.videoId } + lookup.answeredIds
            val candidates =
                planner
                    .retagCandidates()
                    .filter { it.row.download.videoId in allowed }
                    .take(DownloadTagRepairer.MAX_FILES)
            onProgress(RepairProgress(RepairTier.RETAG, 0, candidates.size))
            val retag =
                repairer.repair(candidates, choice.dryRun) { done, total ->
                    onProgress(RepairProgress(RepairTier.RETAG, done, total))
                }

            val queued = if (choice.redownload > 0) redownload(choice, onProgress) else 0
            return RepairOutcome(
                adopted = adopted,
                joined = joined.size,
                answered = lookup.answeredIds.size,
                unanswered = ids.size - lookup.answeredIds.size,
                requests = lookup.requests,
                retag = retag,
                queued = queued,
                dryRun = choice.dryRun,
            )
        }

        private class Lookup(
            val answeredIds: Set<String>,
            val requests: Int,
        )

        /**
         * Asks about [ids] [COMPLETION_BATCH] at a time, one call after another. A call that learns
         * nothing waits [LOOKUP_BACKOFF_MS] before the next; a third such call in a row ends the
         * tier, and the ids left count as unanswered. What it learns is kept on the likes, the
         * download rows and the in-memory records, exactly as the on-screen completer keeps it.
         */
        private suspend fun lookUp(
            ids: List<String>,
            dryRun: Boolean,
            onDone: suspend (Int) -> Unit,
        ): Lookup {
            val answered = HashSet<String>()
            var requests = 0
            var emptyInRow = 0
            var done = 0
            for (batch in ids.chunked(COMPLETION_BATCH)) {
                coroutineContext.ensureActive()
                val answer = TrackDetailsLookup.lookUp(batch)
                requests += answer.requests
                done += batch.size
                if (answer.tracks.isEmpty()) {
                    val wait = LOOKUP_BACKOFF_MS.getOrNull(emptyInRow++) ?: break
                    onDone(done)
                    delay(wait)
                    continue
                }
                emptyInRow = 0
                answer.tracks.mapTo(answered) { it.videoId }
                if (!dryRun) keep(answer.tracks)
                onDone(done)
            }
            return Lookup(answered, requests)
        }

        private suspend fun keep(tracks: List<MusicTrack>) {
            try {
                val at = System.currentTimeMillis()
                TrackRecords.write(tracks.map { it.toTrackRecord(TrackConfidence.AUTHORITATIVE, at) })
                val byId = tracks.associateBy { it.videoId }
                val updates =
                    likes
                        .getAllLikedVideos()
                        .first()
                        .mapNotNull { like -> byId[like.videoId]?.let(like::withDetailsOf)?.takeIf { it != like } }
                if (updates.isNotEmpty()) likes.updateDetails(updates)
                tracks.forEach {
                    keeper.keep(
                        it.videoId,
                        DetailValues(title = it.title, artist = it.artist, durationSeconds = it.duration),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Keeping ${tracks.size} looked-up songs failed", e)
            }
        }

        /** Queues each broken download again through the download queue, which replaces the old row and file. */
        private suspend fun redownload(
            choice: RepairChoice,
            onProgress: suspend (RepairProgress) -> Unit,
        ): Int {
            val rows = planner.redownloadCandidates().take(choice.redownload)
            var queued = 0
            onProgress(RepairProgress(RepairTier.REDOWNLOAD, 0, rows.size))
            rows.forEachIndexed { index, candidate ->
                coroutineContext.ensureActive()
                val request = DownloadRequest.decode(candidate.row.download.requestJson) ?: LegacyDownloadRequest.from(candidate.row)
                if (choice.dryRun || controller.enqueue(request, replaceExisting = true) == EnqueueOutcome.QUEUED) queued++
                onProgress(RepairProgress(RepairTier.REDOWNLOAD, index + 1, rows.size))
            }
            return queued
        }

        private companion object {
            const val TAG = "DownloadRepairRunner"

            /** Waits after the first and second lookup in a row that learned nothing. */
            val LOOKUP_BACKOFF_MS = listOf(30_000L, 120_000L)
        }
    }
