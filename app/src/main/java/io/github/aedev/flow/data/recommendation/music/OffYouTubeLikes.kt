package io.github.aedev.flow.data.recommendation.music

import io.github.aedev.flow.data.localmedia.LocalSongOrigins
import io.github.aedev.flow.data.music.YouTubeMusicService
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.recommendation.music.graph.MusicGraphStore
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

private const val SEARCH_HITS = 8

/**
 * Fork: teaches the music engine a like on a file or a SoundCloud or Bandcamp song. The engine
 * learns YouTube songs, so the like goes to the same song's YouTube copy, and only a copy that is
 * [SongIdentity.Equivalence.STRONG] against the liked song qualifies: strings naming one song
 * and lengths close enough to be one recording. Candidates rank tagged origin (the YouTube song
 * the download's own tags name), then the graph's seen copy, then search order; a candidate that
 * is not Strong never wins, even a tagged or graph one, so a Strong search hit beats a weak
 * tagged or graph copy rather than the tagged or most recent copy winning by recency alone.
 * With no Strong copy the like still lands in Liked music and the station, and the engine learns
 * nothing rather than learning a guess.
 */
@Singleton
class OffYouTubeLikes
    @Inject
    constructor(
        private val origins: LocalSongOrigins,
        private val graph: MusicGraphStore,
        private val brain: MusicBrainEngine,
    ) {
        /** YouTube Music search by query and hit count; swapped for fixtures in tests. */
        internal var searchHits: suspend (String, Int) -> List<MusicTrack> =
            { query, limit -> YouTubeMusicService.searchMusic(query, limit) }

        suspend fun learn(track: MusicTrack) {
            if (!MusicIds.isOffYouTube(track.videoId)) return
            youTubeCopy(track)?.let { brain.onExplicitLike(it) }
        }

        /** The YouTube song [track] is Strongly the same song as, or null when none qualifies. */
        suspend fun youTubeCopy(track: MusicTrack): MusicTrack? {
            val title = track.title.takeIf(String::isNotBlank) ?: return null
            val named = origins.youTubeId(track.videoId)
            val seen = graph.youTubeCopy(track)
            // A Strong seen copy already settles it unless a tagged origin outranks it.
            if (seen != null && (named == null || seen.videoId == named) && isStrong(track, seen)) return seen
            val query = listOf(track.artist, title).filter(String::isNotBlank).joinToString(" ")
            val hits =
                try {
                    searchHits(query, SEARCH_HITS)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            return selectStrongCopy(track, named, seen, hits)
        }

        /** The first Strong candidate by priority: tagged origin, graph copy, then search order. */
        internal fun selectStrongCopy(
            track: MusicTrack,
            namedId: String?,
            seen: MusicTrack?,
            hits: List<MusicTrack>,
        ): MusicTrack? {
            val tagged = hits.firstOrNull { it.videoId == namedId } ?: seen?.takeIf { it.videoId == namedId }
            if (tagged != null && isStrong(track, tagged)) return tagged
            if (seen != null && isStrong(track, seen)) return seen
            return hits.firstOrNull { isStrong(track, it) }
        }

        private fun isStrong(
            source: MusicTrack,
            candidate: MusicTrack,
        ): Boolean =
            SongIdentity.equivalence(
                candidate.title,
                candidate.artist,
                candidate.duration,
                source.title,
                source.artist,
                source.duration,
            ) == SongIdentity.Equivalence.STRONG
    }
