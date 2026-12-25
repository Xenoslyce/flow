package io.github.aedev.flow.data.recommendation.music.station

import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.music.identity.SongIdentity
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongName
import io.github.aedev.flow.data.recommendation.music.nextsong.NextSongPick
import io.github.aedev.flow.data.recommendation.music.songKey
import io.github.aedev.flow.utils.ThumbnailUrlResolver
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Fork (Milestone 2, A9): the first ring's next-song picks. Your own songs come first, the [StationParams.NEXT_SONG_PICKS]
 * the model rates highest after the seed; then up to [StationParams.HISTORY_PICKS] from the rest of your listening
 * history, Last.fm imports included, that Flow has no copy of yet.
 */
internal suspend fun nextSongSightings(
    sources: StationSources,
    seed: MusicTrack?,
    liked: List<MusicTrack>,
    history: List<MusicTrack>,
    local: List<LocalMediaItem>,
): List<StationSighting> {
    val odds = runSuspendCatching { sources.nextSongOdds(seed) }.getOrNull() ?: return emptyList()
    val own = (liked + history + local.map { it.toMusicTrack() }).distinctBy { it.videoId }
    val sightings =
        own
            .map { it to odds(it) }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(StationParams.NEXT_SONG_PICKS)
            .mapTo(ArrayList()) { StationSighting(it.first, 1, StationSource.NEXT_SONG) }
    val known = own.mapTo(HashSet()) { it.songKey() }
    runSuspendCatching { sources.historyPicks(seed, known, StationParams.HISTORY_PICKS) }
        .getOrDefault(emptyList())
        .forEach { sightings += StationSighting(it, 1, StationSource.NEXT_SONG) }
    return sightings
}

/**
 * Fork (Milestone 2, A9): YouTube copies of songs Flow knows only from your history. A song the ledger saw played or
 * matched keeps that id; any other is searched once, by artist and title, and kept only when [SongIdentity.sameSong]
 * agrees, so a station never plays a cover or a fan edit in its place. Answers stay for the app's run, misses too.
 */
internal class StationHistoryCopies(
    private val search: suspend (String) -> List<MusicTrack>,
) {
    private val found =
        object : LinkedHashMap<Long, MusicTrack?>(CAPACITY, LOAD, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, MusicTrack?>?): Boolean = size > CAPACITY
        }

    /** [picks] as playable songs, likeliest first, at most [limit]; searches only when [online], at most [LOOKUPS] at once. */
    suspend fun playable(
        picks: List<NextSongPick>,
        limit: Int,
        online: Boolean,
    ): List<MusicTrack> {
        if (online) {
            val missing = picks.filter { it.name.videoId == null && !seen(it.key) }.take(LOOKUPS)
            coroutineScope { missing.map { pick -> async { pick.key to lookUp(pick.name) } }.awaitAll() }
                .forEach { (key, answer) -> answer?.let { synchronized(found) { found[key] = it.getOrNull() } } }
        }
        return picks
            .mapNotNull { pick -> pick.name.videoId?.let { track(it, pick.name) } ?: synchronized(found) { found[pick.key] } }
            .distinctBy { it.videoId }
            .take(limit)
    }

    private fun seen(key: Long): Boolean = synchronized(found) { found.containsKey(key) }

    /** The search's answer: a match, or no match; null when the search itself failed, so it's tried again later. */
    private suspend fun lookUp(name: NextSongName): Result<MusicTrack?>? {
        val results =
            withTimeoutOrNull(LOOKUP_MS) { runSuspendCatching { search("${name.artist} ${name.title}") }.getOrNull() } ?: return null
        return Result.success(results.firstOrNull { SongIdentity.sameSong(name.title, name.artist, it.title, it.artist) })
    }

    private fun track(
        videoId: String,
        name: NextSongName,
    ) = MusicTrack(
        videoId = videoId,
        title = name.title,
        artist = name.artist,
        thumbnailUrl = ThumbnailUrlResolver.buildFallbackYoutubeThumbnail(videoId),
        duration = 0,
    )

    private companion object {
        const val CAPACITY = 512
        const val LOAD = 0.75f
        const val LOOKUPS = 3
        const val LOOKUP_MS = 6_000L
    }
}
