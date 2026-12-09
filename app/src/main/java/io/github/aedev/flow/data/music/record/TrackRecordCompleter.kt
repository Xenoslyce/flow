package io.github.aedev.flow.data.music.record

import android.os.SystemClock
import android.util.Log
import io.github.aedev.flow.data.local.LikedVideosRepository
import io.github.aedev.flow.data.model.withDetailsOf
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.video.downloader.work.DownloadDetailsKeeper
import io.github.aedev.flow.di.ApplicationScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/** Ids asked of the queue endpoint in one request. */
internal const val COMPLETION_BATCH = 20

/** Ids per batch the queue left out that are asked of the music watch page instead, two at a time. */
internal const val COMPLETION_FALLBACKS = 2

internal const val COMPLETION_TIMEOUT_MS = 15_000L

/** Waits after the first, second and third request that brought nothing; a fourth gives up. */
internal val COMPLETION_BACKOFF_MS = listOf(30_000L, 120_000L, 480_000L)

/**
 * Fills [TrackRecords.pending]: every song a surface is showing without its title, artist or
 * length. One worker asks [TrackDetailsLookup] about up to [COMPLETION_BATCH] ids at a time. An id
 * YouTube Music answers for settles with what it said; one it does not waits [COMPLETION_BACKOFF_MS]
 * and settles after the last, so a missing fact then shows as absent rather than loading forever.
 * A batch whose ids all leave the screen before it returns is cancelled. What it learns for a liked
 * song is written to the like, so the next open shows it at once.
 */
@Singleton
class TrackRecordCompleter
    @Inject
    constructor(
        private val likes: LikedVideosRepository,
        private val downloads: DownloadDetailsKeeper,
        @ApplicationScope private val scope: CoroutineScope,
    ) {
        private val started = AtomicBoolean(false)
        private val wake = Channel<Unit>(Channel.CONFLATED)

        // Touched only by the worker coroutine.
        private val misses = HashMap<String, Int>()
        private val retryAt = HashMap<String, Long>()

        fun start() {
            if (!started.compareAndSet(false, true)) return
            scope.launch { TrackRecords.pending.collect { wake.trySend(Unit) } }
            scope.launch(Dispatchers.IO) { for (signal in wake) drain() }
        }

        private suspend fun drain() {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                val batch =
                    TrackRecords.pending.value
                        .filter { (retryAt[it] ?: 0L) <= now }
                        .take(COMPLETION_BATCH)
                if (batch.isEmpty()) return
                complete(batch)
            }
        }

        private suspend fun complete(batch: List<String>) {
            val answered =
                coroutineScope {
                    val fetch = async { TrackDetailsLookup.fetch(batch) }
                    val abandon =
                        launch {
                            TrackRecords.pending.first { pending -> batch.none(pending::contains) }
                            fetch.cancel()
                        }
                    try {
                        fetch.await()
                    } catch (e: CancellationException) {
                        ensureActive()
                        null
                    } finally {
                        abandon.cancel()
                    }
                } ?: return
            val at = System.currentTimeMillis()
            TrackRecords.write(answered.map { it.toTrackRecord(TrackConfidence.AUTHORITATIVE, at) })
            val answeredIds = answered.mapTo(HashSet()) { it.videoId }
            // An answered song gets nothing more from asking again; an unanswered one waits, then settles.
            val settled = answeredIds.toMutableList()
            batch.filterNot(answeredIds::contains).forEach { id ->
                val missed = (misses[id] ?: 0) + 1
                misses[id] = missed
                val wait = COMPLETION_BACKOFF_MS.getOrNull(missed - 1)
                if (wait == null) {
                    settled += id
                } else {
                    retryAt[id] = SystemClock.elapsedRealtime() + wait
                    scope.launch {
                        delay(wait)
                        wake.trySend(Unit)
                    }
                }
            }
            answeredIds.forEach {
                misses.remove(it)
                retryAt.remove(it)
            }
            TrackRecords.settle(settled)
            keep(answered)
        }

        /**
         * Writes the answers where they outlive the process: the likes and the download rows. A store
         * that fails is logged and left for the next answer; it never stops the worker.
         */
        private suspend fun keep(answered: List<MusicTrack>) {
            try {
                keepOnLikes(answered)
                answered.forEach { track ->
                    downloads.keep(
                        track.videoId,
                        DetailValues(title = track.title, artist = track.artist, durationSeconds = track.duration),
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Keeping ${answered.size} answers failed", e)
            }
        }

        /** Keeps what YouTube Music said on the likes it answered for, filling or correcting only. */
        private suspend fun keepOnLikes(answered: List<MusicTrack>) {
            if (answered.isEmpty()) return
            val byId = answered.associateBy { it.videoId }
            val updates =
                likes
                    .getAllLikedVideos()
                    .first()
                    .mapNotNull { like -> byId[like.videoId]?.let(like::withDetailsOf)?.takeIf { it != like } }
            if (updates.isNotEmpty()) likes.updateDetails(updates)
        }
    }

private const val TAG = "TrackRecordCompleter"
