package io.github.aedev.flow.data.recommendation.music.graph

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.RelatedMusic
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.newmusic.InnertubeMusicService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The related graph for a song, fetched at most once at a time per seed id. The stored copy
 * answers first; a miss starts one network read that every caller asking for the same seed shares,
 * and the result is written back to the graph so the next ask is a disk read.
 *
 * Home and the station both read through here, so a seed one of them is already fetching is never
 * fetched a second time by the other.
 */
@Singleton
class MusicRelatedGraph
    @Inject
    constructor(
        private val graph: MusicGraphStore,
    ) {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val inFlight = ConcurrentHashMap<String, Deferred<RelatedMusic?>>()

        /** Where the last answer came from, for the Quick Picks log line. */
        enum class Origin { GRAPH, NETWORK }

        suspend fun related(
            seedId: String,
            seed: MusicTrack? = null,
            onOrigin: (Origin) -> Unit = {},
        ): RelatedMusic? {
            if (seedId.isBlank() || MusicIds.isOffYouTube(seedId)) return null
            graph.relatedFor(seedId)?.let {
                onOrigin(Origin.GRAPH)
                return it
            }
            val fetch =
                inFlight.computeIfAbsent(seedId) {
                    scope.async {
                        InnertubeMusicService.getRelatedPage(seedId, audioOnly = true)?.also { graph.recordRelated(seedId, seed, it) }
                    }
                }
            // The fetch leaves the table when it ends, even after every caller stopped waiting, so a
            // miss during a network drop is not served to every later ask for the rest of the run
            // (ULTRA-029). Removing by value keeps a newer fetch for the same seed in place.
            fetch.invokeOnCompletion { inFlight.remove(seedId, fetch) }
            return try {
                fetch.await()?.also { onOrigin(Origin.NETWORK) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }
