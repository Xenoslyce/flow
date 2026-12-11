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
 * learns YouTube songs, so the like goes to the same song's YouTube copy: one the app has already
 * seen, else a YouTube Music search hit that is the same song, the download's own song first when
 * its tags name one. With no such copy the like still lands in Liked music and the station, and
 * the engine learns nothing rather than learning a guess.
 */
@Singleton
class OffYouTubeLikes
    @Inject
    constructor(
        private val origins: LocalSongOrigins,
        private val graph: MusicGraphStore,
        private val brain: MusicBrainEngine,
    ) {
        suspend fun learn(track: MusicTrack) {
            if (!MusicIds.isOffYouTube(track.videoId)) return
            youTubeCopy(track)?.let { brain.onExplicitLike(it) }
        }

        /** The YouTube song [track] is the same song as, or null when none is sure. */
        suspend fun youTubeCopy(track: MusicTrack): MusicTrack? {
            graph.youTubeCopy(track)?.let { return it }
            val title = track.title.takeIf(String::isNotBlank) ?: return null
            val hits =
                try {
                    YouTubeMusicService.searchMusic(listOf(track.artist, title).filter(String::isNotBlank).joinToString(" "), SEARCH_HITS)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
            val same = hits.filter { SongIdentity.sameSong(it.title, it.artist, title, track.artist) }
            val named = origins.youTubeId(track.videoId)
            return same.firstOrNull { it.videoId == named } ?: same.firstOrNull()
        }
    }
