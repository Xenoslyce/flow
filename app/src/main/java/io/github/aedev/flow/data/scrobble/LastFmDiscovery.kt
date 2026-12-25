package io.github.aedev.flow.data.scrobble

import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.newmusic.InnertubeMusicService
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.github.aedev.flow.innertube.YouTube
import io.github.aedev.flow.innertube.models.SongItem
import io.github.aedev.flow.utils.PerformanceDispatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/** One Last.fm listener pick and the actual seed songs it was paired with. */
data class LastFmDiscoveryPick(
    val track: MusicTrack,
    val seeds: List<MusicTrack>,
)

/**
 * Songs Last.fm's listeners pair with the viewer's recent, second and dormant favorite seeds: a
 * second opinion beside YouTube's own suggestions. Only for viewers signed in to Last.fm, fetched
 * when the shelf is first shown and kept for [LAST_FM_DISCOVERY_TTL_MS] while the seed plan holds.
 * Seeds stay on device except for the artist and title sent to Last.fm's similar-track lookup.
 */
@Singleton
class LastFmDiscovery
    @Inject
    constructor(
        private val scrobbler: Scrobbler,
        private val musicBrain: MusicBrainEngine,
    ) {
        private val lock = Mutex()
        private val cache = LastFmDiscoveryCache()

        suspend fun picks(): List<LastFmDiscoveryPick> =
            lock.withLock {
                withContext(PerformanceDispatcher.networkIO) {
                    val hidden = musicBrain.hiddenArtistKeysNow()
                    val seeds =
                        planLastFmSeeds(
                            recent = musicBrain.heavyRotationTracks(RECENT_CANDIDATES),
                            dormant = musicBrain.rediscoverTracks(DORMANT_CANDIDATES),
                            hiddenArtists = hidden,
                            limit = SEEDS,
                        )
                    if (seeds.isEmpty()) {
                        cache.clear()
                        return@withContext emptyList()
                    }
                    val seedKey = lastFmSeedKey(seeds)
                    val now = System.currentTimeMillis()
                    cache.get(seedKey, now)?.let { cached ->
                        val ids = cached.flatMap { pick -> listOf(pick.track.videoId) + pick.seeds.map { it.videoId } }.distinct()
                        val rested = musicBrain.restedTrackIds(ids, now)
                        return@withContext filterLastFmPicks(cached, hidden, rested)
                    }
                    val similarResults = seeds.map { seed -> scrobbler.similarTracks(seed.artist, seed.title, PER_SEED) }
                    if (similarResults.all { it.isFailure }) return@withContext emptyList()
                    val similar = similarResults.map { it.getOrDefault(emptyList()) }
                    val ranked =
                        rankLastFmPicks(
                            similar = similar,
                            seeds = seeds,
                            hiddenArtists = hidden,
                            limit = SHOWN,
                        )
                    resolve(ranked, seeds, hidden).also { cache.put(seedKey, now, it) }
                }
            }

        /** One bounded round of searches per chunk; a song is kept only when its artist matches. */
        private suspend fun resolve(
            ranked: List<RankedLastFmPick>,
            seeds: List<LastFmSeed>,
            hiddenArtists: Set<String>,
        ): List<LastFmDiscoveryPick> {
            if (ranked.isEmpty()) return emptyList()
            val hidden = hiddenArtists.mapTo(HashSet()) { it.matchKey() }
            val found =
                ranked
                    .chunked(PARALLEL_SEARCHES)
                    .flatMap { chunk ->
                        coroutineScope {
                            chunk
                                .map { pick ->
                                    async {
                                        val track = findSongSafely(pick.artist, pick.title)
                                        if (track == null) null else pick to track
                                    }
                                }.awaitAll()
                        }
                    }.filterNotNull()
            val rested = musicBrain.restedTrackIds(found.map { it.second.videoId }.distinct())
            val merged = LinkedHashMap<String, Pair<MusicTrack, LinkedHashSet<Int>>>()
            for ((pick, track) in found) {
                if (track.videoId in rested || track.hiddenBy(hidden)) continue
                val entry = merged.getOrPut(track.videoId) { track to LinkedHashSet() }
                pick.evidence.forEach { entry.second += it.seedIndex }
            }
            return merged.values.mapNotNull { (track, indices) ->
                val pickSeeds = lastFmPickSeeds(indices.map { LastFmSeedEvidence(seedIndex = it, rank = 0) }, seeds)
                if (pickSeeds.isEmpty()) null else LastFmDiscoveryPick(track = track, seeds = pickSeeds)
            }
        }

        private suspend fun findSongSafely(
            artist: String,
            title: String,
        ): MusicTrack? =
            try {
                findSong(artist, title)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

        private suspend fun findSong(
            artist: String,
            title: String,
        ): MusicTrack? {
            val wanted = artist.matchKey()
            return YouTube
                .search("$artist $title", YouTube.SearchFilter.FILTER_SONG)
                .getOrNull()
                ?.items
                ?.filterIsInstance<SongItem>()
                ?.firstOrNull { song -> song.artists.any { it.name.matchKey() == wanted } }
                ?.let(InnertubeMusicService::convertToMusicTrack)
        }

        private companion object {
            const val SEEDS = 3
            const val RECENT_CANDIDATES = 8
            const val DORMANT_CANDIDATES = 3
            const val PER_SEED = 15
            const val SHOWN = 12
            const val PARALLEL_SEARCHES = 4
        }
    }

internal const val LAST_FM_DISCOVERY_TTL_MS = 6L * 60 * 60 * 1000

internal fun lastFmSeedKey(seeds: List<LastFmSeed>): List<String> =
    seeds.map { seed -> "${seed.source.name}|${seed.track.videoId}|${seed.artist.matchKey()}|${seed.title.matchKey()}" }

internal class LastFmDiscoveryCache(
    private val ttlMs: Long = LAST_FM_DISCOVERY_TTL_MS,
) {
    private data class Entry(
        val seedKey: List<String>,
        val atMs: Long,
        val picks: List<LastFmDiscoveryPick>,
    )

    private var entry: Entry? = null

    fun get(
        seedKey: List<String>,
        nowMs: Long,
    ): List<LastFmDiscoveryPick>? {
        val cached = entry ?: return null
        if (cached.seedKey != seedKey) return null
        val age = nowMs - cached.atMs
        if (age < 0L || age >= ttlMs) return null
        return cached.picks
    }

    fun put(
        seedKey: List<String>,
        nowMs: Long,
        picks: List<LastFmDiscoveryPick>,
    ) {
        entry = Entry(seedKey, nowMs, picks)
    }

    fun clear() {
        entry = null
    }
}

internal fun filterLastFmPicks(
    picks: List<LastFmDiscoveryPick>,
    hiddenArtists: Set<String>,
    restedTrackIds: Set<String>,
): List<LastFmDiscoveryPick> {
    val hidden = hiddenArtists.mapTo(HashSet()) { it.matchKey() }
    return picks.mapNotNull { pick ->
        val track = pick.track
        if (track.videoId in restedTrackIds || track.hiddenBy(hidden)) return@mapNotNull null
        val seeds = pick.seeds.filterNot { seed -> seed.videoId in restedTrackIds || seed.hiddenBy(hidden) }
        if (seeds.isEmpty()) null else pick.copy(seeds = seeds)
    }
}

/**
 * Takes from each seed in turn, so one song's neighbourhood cannot fill the shelf, and leaves out
 * the seeds themselves and any artist the viewer hid.
 */
internal fun discoveryPicks(
    similar: List<List<Pair<String, String>>>,
    seeds: List<Pair<String, String>>,
    hiddenArtists: Set<String>,
    limit: Int,
): List<Pair<String, String>> {
    val seedKeys = seeds.mapTo(HashSet()) { (artist, title) -> artist.matchKey() to title.matchKey() }
    val hidden = hiddenArtists.mapTo(HashSet()) { it.matchKey() }
    val longest = similar.maxOfOrNull { it.size } ?: 0
    return (0 until longest)
        .flatMap { index -> similar.mapNotNull { it.getOrNull(index) } }
        .filterNot { (artist, title) -> (artist.matchKey() to title.matchKey()) in seedKeys || artist.matchKey() in hidden }
        .distinctBy { (artist, title) -> artist.matchKey() to title.matchKey() }
        .take(limit)
}
