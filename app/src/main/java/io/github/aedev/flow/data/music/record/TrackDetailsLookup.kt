package io.github.aedev.flow.data.music.record

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.newmusic.InnertubeMusicService
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.innertube.models.WatchEndpoint
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The one way Flow asks YouTube Music what a song is called, shared by the on-screen completer and
 * the repair page. One call is one queue request for up to [COMPLETION_BATCH] ids, then the music
 * watch page for at most [COMPLETION_FALLBACKS] the queue left out, in parallel; each request gives
 * up after [COMPLETION_TIMEOUT_MS]. Only an answer with a real title counts: a stand-in such as
 * "Unknown Title" is a failed lookup, so the id stays missing and can be asked again (OMEGA 9.3).
 */
internal object TrackDetailsLookup {
    /** The most requests one [fetch] makes: the queue, then each watch page. */
    const val REQUESTS_PER_CALL = 1 + COMPLETION_FALLBACKS

    /** What one call learned, and how many requests it took. */
    data class Answer(
        val tracks: List<MusicTrack>,
        val requests: Int,
    )

    suspend fun fetch(ids: List<String>): List<MusicTrack> = lookUp(ids).tracks

    suspend fun lookUp(ids: List<String>): Answer {
        if (ids.isEmpty()) return Answer(emptyList(), 0)
        val queued =
            withTimeoutOrNull(COMPLETION_TIMEOUT_MS) { InnertubeMusicService.fetchQueue(videoIds = ids) }
                .orEmpty()
                .filter { it.videoId in ids && isKnownTitle(it.title, it.videoId) }
                .distinctBy { it.videoId }
        val left = ids.filterNot { id -> queued.any { it.videoId == id } }.take(COMPLETION_FALLBACKS)
        val watched =
            coroutineScope {
                left.map { id -> async { withTimeoutOrNull(COMPLETION_TIMEOUT_MS) { watchPageSong(id) } } }.awaitAll()
            }.filterNotNull()
        return Answer(queued + watched, requests = 1 + left.size)
    }

    /** The most requests [count] ids can cost, asked [COMPLETION_BATCH] at a time. */
    fun requestsFor(count: Int): Int = batchesFor(count) * REQUESTS_PER_CALL

    /** How many calls [count] ids take. */
    fun batchesFor(count: Int): Int = (count + COMPLETION_BATCH - 1) / COMPLETION_BATCH

    private suspend fun watchPageSong(id: String): MusicTrack? =
        YouTube
            .next(WatchEndpoint(videoId = id))
            .getOrNull()
            ?.items
            .orEmpty()
            .firstNotNullOfOrNull { item ->
                InnertubeMusicService.convertToMusicTrack(item)?.takeIf { it.videoId == id && isKnownTitle(it.title, id) }
            }
}
