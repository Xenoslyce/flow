package io.github.aedev.flow.data.recommendation.music.station

import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.localmedia.toMusicTrack
import io.github.aedev.flow.data.music.model.ArtistDetails
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.music.model.RelatedMusic
import io.github.aedev.flow.data.music.model.musicArtistKey
import io.github.aedev.flow.data.music.sources.MusicIds
import io.github.aedev.flow.data.recommendation.music.musicAlbumKey
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Everything a station may read (OMEGA 10.2). None of it needs a signed-in account: the device's
 * own library and index, likes and history kept on the device, the related graph and channel pages
 * YouTube Music serves to anyone, and its public search.
 */
interface StationSources {
    suspend fun localMusic(): List<LocalMediaItem>

    suspend fun liked(): List<MusicTrack>

    suspend fun history(): List<MusicTrack>

    /** The related graph for a song: the stored copy first, one shared fetch per song otherwise. */
    suspend fun related(videoId: String): RelatedMusic?

    /** An artist's channel listing: top songs and the artists its fans also like. */
    suspend fun artist(channelId: String): ArtistDetails?

    suspend fun albumTracks(albumId: String): List<MusicTrack>

    suspend fun search(query: String): List<MusicTrack>

    fun online(): Boolean

    /**
     * The YouTube song a device file or a SoundCloud or Bandcamp song is a copy of, for its related
     * graph: the one a download's tags name, else one the app has seen. Null when none is known.
     */
    suspend fun youTubeTwin(seed: StationSeed): String? = null

    /** Fork (Milestone 2, A9): how strongly the next-song model expects each song right after [seed], 0..1; null while it's off. */
    suspend fun nextSongOdds(seed: MusicTrack?): ((MusicTrack) -> Double)? = null

    /**
     * Fork (Milestone 2, A9): songs from anywhere in your listening history, Last.fm imports included, that the next-song
     * model expects after [seed], as playable YouTube songs: at most [limit], none whose song key is in [known].
     */
    suspend fun historyPicks(
        seed: MusicTrack?,
        known: Set<String>,
        limit: Int,
    ): List<MusicTrack> = emptyList()

    /** Fork (Milestone 2): how alike each song sounds to [seed], 0..1, from the mood model; null while it hasn't heard the seed. */
    suspend fun soundAlike(seed: MusicTrack?): ((MusicTrack) -> Double)? = null
}

/** A step a station could not fill, and why: what the UI names as needing something extra. */
enum class StationGap {
    /** The seed is a file on this device with no YouTube Music id, so it has no related graph. */
    NO_VIDEO_ID,

    /** No connection and nothing stored for this seed. */
    OFFLINE,

    /** Online, but the related graph came back empty or failed. */
    GRAPH_UNAVAILABLE,

    /** Explore reads genre tags, and nothing about this seed carries one. */
    NO_GENRE,
}

/** The gathered pool: every sighting, which rings it reached, and why the others stayed empty. */
data class StationPool(
    val sightings: List<StationSighting>,
    val facts: StationSeedFacts,
    val seedTracks: List<MusicTrack>,
    val localOnly: Boolean,
    val ringCounts: List<Int>,
    val gaps: Map<Int, StationGap>,
    /** The seeds as read: an album seed that named no artist carries the one its songs credit. */
    val seeds: List<StationSeed> = emptyList(),
) {
    /** The deepest ring, at or under [depth], that holds a song. */
    fun filledDepth(depth: StationDepth): Int = (0..depth.hop).lastOrNull { ringCounts.getOrElse(it) { 0 } > 0 } ?: 0
}

/** The seeds read into what the rings need: names, ids and the songs to start from. */
internal data class StationPlan(
    val facts: StationSeedFacts,
    val artistNames: List<String>,
    val channelIds: List<String>,
    val albumIds: List<String>,
    val anchors: List<String>,
    val seedTracks: List<MusicTrack>,
    val clusterTracks: List<MusicTrack>,
    val localOnly: Boolean,
    val seeds: List<StationSeed> = emptyList(),
)

internal class StationPoolBuilder(
    private val sources: StationSources,
) {
    private companion object {
        const val CLUSTER_ARTISTS = 6
        const val CLUSTER_ANCHORS = 4
        const val SIMILAR_ARTISTS = 3
        const val SEARCH_ARTISTS = 2
        const val ARTIST_ANCHORS = 2

        /** Fork (Jan 2, Milestone 2 A5, ULTRA-016): how many of a stage's reads run at once. */
        const val PARALLEL_READS = 4
    }

    /**
     * Fork (Jan 2, Milestone 2 A5, ULTRA-016): [read] for every key of one stage at once, at most [PARALLEL_READS] in
     * flight, each failure an empty answer as before; the answers come back in [keys]' order, so what the stage folds in is
     * exactly what the one-at-a-time loop made, only sooner. A cancel stops every read of the stage.
     */
    private suspend fun <K, T> readAll(
        keys: List<K>,
        read: suspend (K) -> T,
    ): List<T?> {
        if (keys.size <= 1) return keys.map { key -> runSuspendCatching { read(key) }.getOrNull() }
        val gate = Semaphore(PARALLEL_READS)
        return coroutineScope {
            keys.map { key -> async { gate.withPermit { runSuspendCatching { read(key) }.getOrNull() } } }.awaitAll()
        }
    }

    suspend fun gather(
        seeds: List<StationSeed>,
        depth: StationDepth,
    ): StationPool {
        val local = runSuspendCatching { sources.localMusic() }.getOrDefault(emptyList()).filterNot { it.isVideo }
        val liked = runSuspendCatching { sources.liked() }.getOrDefault(emptyList())
        val history = runSuspendCatching { sources.history() }.getOrDefault(emptyList())
        val online = sources.online()
        val plan = plan(seeds, local, liked, online)
        val sightings = ArrayList<StationSighting>()
        val gaps = HashMap<Int, StationGap>()

        // Ring 0: the seed artists' own songs, wherever they live.
        plan.clusterTracks.forEach { sightings += StationSighting(it, 0, StationSource.LIKED) }
        val seedArtists = plan.facts.artistKeys
        local.filter { item -> item.artistKeys().any { it in seedArtists } || item.inAlbum(plan.facts) }.forEach {
            sightings += StationSighting(it.toMusicTrack(), 0, StationSource.LOCAL_INDEX, genre = it.genre)
        }
        liked.filter { it.stationArtistKey() in seedArtists }.forEach { sightings += StationSighting(it, 0, StationSource.LIKED) }
        history.filter { it.stationArtistKey() in seedArtists }.forEach { sightings += StationSighting(it, 0, StationSource.HISTORY) }
        val ring1Artists = LinkedHashMap<String, String>()
        val anchors = plan.anchors.toMutableList()
        if (!plan.localOnly) {
            // The stored channel page answers offline too; only a page never fetched needs the network.
            val channelPages = readAll(plan.channelIds.toList()) { sources.artist(it) }
            val albumPages = readAll(plan.albumIds.toList()) { sources.albumTracks(it) }
            for ((channelId, page) in plan.channelIds.zip(channelPages)) {
                val details = page ?: continue
                details.topTracks.forEach { sightings += StationSighting(it, 0, StationSource.CHANNEL, via = channelId) }
                details.relatedArtists.filter { it.channelId.isNotBlank() }.forEach { ring1Artists.putIfAbsent(it.channelId, it.name) }
                // An artist seed has no song of its own, so its best-known songs anchor the related graph.
                if (plan.anchors.isEmpty()) details.topTracks.take(ARTIST_ANCHORS).forEach { anchors += it.videoId }
            }
            for ((albumId, tracks) in plan.albumIds.zip(albumPages)) {
                tracks.orEmpty().forEach {
                    sightings += StationSighting(it, 0, StationSource.CHANNEL, via = albumId)
                }
            }
            if (online && sightings.count { it.ring == 0 } < StationParams.MIN_VIABLE_POOL) {
                readAll(plan.artistNames.take(SEARCH_ARTISTS)) { sources.search(it) }.forEach { found ->
                    found
                        .orEmpty()
                        .filter { it.stationArtistKey() in seedArtists }
                        .forEach { sightings += StationSighting(it, 0, StationSource.ARTIST_SEARCH) }
                }
            }
        }

        // Fork (Milestone 2, A9): songs the next-song model expects after the seed join the first ring.
        if (depth.hop >= 1) sightings += nextSongSightings(sources, plan.seedTracks.firstOrNull(), liked, history, local)

        // Ring 1: what the seed's related graph lists directly, and the artists its fans also like.
        val ring1Anchors = ArrayList<String>()
        if (depth.hop >= 1) {
            when {
                plan.localOnly -> {
                    gaps[1] = StationGap.NO_VIDEO_ID
                }

                anchors.isEmpty() && ring1Artists.isEmpty() -> {
                    gaps[1] = if (online) StationGap.GRAPH_UNAVAILABLE else StationGap.OFFLINE
                }

                else -> {
                    var graphRead = false
                    val ring1Keys = anchors.distinct()
                    for ((anchor, answer) in ring1Keys.zip(readAll(ring1Keys) { sources.related(it) })) {
                        val related = answer ?: continue
                        graphRead = true
                        (related.tracks + related.radioTracks).forEach {
                            sightings += StationSighting(it, 1, StationSource.RELATED_GRAPH, via = anchor)
                            if (it.videoId !in anchors) ring1Anchors += it.videoId
                        }
                        related.similarArtists.filter { it.channelId.isNotBlank() }.forEach {
                            ring1Artists.putIfAbsent(
                                it.channelId,
                                it.name,
                            )
                        }
                    }
                    val similar = ring1Artists.keys.take(SIMILAR_ARTISTS)
                    for ((channelId, page) in similar.zip(readAll(similar) { sources.artist(it) })) {
                        val details = page ?: continue
                        graphRead = true
                        details.topTracks.forEach { sightings += StationSighting(it, 1, StationSource.CHANNEL, via = channelId) }
                    }
                    val names = ring1Artists.values.mapTo(HashSet()) { musicArtistKey(it) }
                    local.filter { item -> item.artistKeys().any { it in names } }.forEach {
                        sightings += StationSighting(it.toMusicTrack(), 1, StationSource.LOCAL_INDEX, genre = it.genre)
                    }
                    liked.filter { it.stationArtistKey() in names }.forEach { sightings += StationSighting(it, 1, StationSource.LIKED) }
                    history.filter { it.stationArtistKey() in names }.forEach { sightings += StationSighting(it, 1, StationSource.HISTORY) }
                    if (!graphRead) gaps[1] = if (online) StationGap.GRAPH_UNAVAILABLE else StationGap.OFFLINE
                }
            }
        }

        // Ring 2: the songs and artists that co-occur with the first ring.
        if (depth.hop >= 2) {
            val anchors = ring1Anchors.distinct().take(StationParams.SECOND_RING_ANCHORS)
            when {
                plan.localOnly -> {
                    gaps[2] = StationGap.NO_VIDEO_ID
                }

                anchors.isEmpty() -> {
                    gaps[2] = gaps[1] ?: if (online) StationGap.GRAPH_UNAVAILABLE else StationGap.OFFLINE
                }

                else -> {
                    var graphRead = false
                    for ((anchor, answer) in anchors.zip(readAll(anchors) { sources.related(it) })) {
                        val related = answer ?: continue
                        graphRead = true
                        (related.tracks + related.radioTracks).forEach {
                            sightings += StationSighting(it, 2, StationSource.RELATED_GRAPH, via = anchor)
                        }
                    }
                    if (!graphRead) gaps[2] = if (online) StationGap.GRAPH_UNAVAILABLE else StationGap.OFFLINE
                }
            }
        }

        // Ring 3: genre neighbours, from the index's tags and a genre search.
        if (depth.hop >= 3) {
            val genres = plan.facts.genres
            if (genres.isEmpty()) {
                gaps[3] = StationGap.NO_GENRE
            } else {
                local.filter { item -> genreKeys(item.genre).any { it in genres } }.forEach {
                    sightings += StationSighting(it.toMusicTrack(), 3, StationSource.LOCAL_INDEX, genre = it.genre)
                }
                if (online && !plan.localOnly) {
                    val searchGenres = genres.take(2)
                    for ((genre, found) in searchGenres.zip(readAll(searchGenres) { sources.search(it) })) {
                        found.orEmpty().forEach {
                            sightings += StationSighting(it, 3, StationSource.GENRE_SEARCH, genre = genre)
                        }
                    }
                }
            }
        }

        val kept = if (plan.localOnly) sightings.filter { it.track.isLocalFile } else sightings
        val merged = StationScoring.merge(kept, plan.facts, preferLocal = plan.localOnly)
        val counts = (0..StationDepth.EXPLORE.hop).map { ring -> merged.count { it.ring == ring } }
        (0..depth.hop).forEach { ring -> if (counts[ring] > 0) gaps.remove(ring) }
        return StationPool(kept, plan.facts, plan.seedTracks, plan.localOnly, counts, gaps, plan.seeds)
    }

    /** Reads the seeds into the names, ids and genres the rings start from. */
    suspend fun plan(
        seeds: List<StationSeed>,
        local: List<LocalMediaItem>,
        liked: List<MusicTrack>,
        online: Boolean,
    ): StationPlan {
        val artistNames = LinkedHashSet<String>()
        val channelIds = LinkedHashSet<String>()
        val albumIds = LinkedHashSet<String>()
        val albumKeys = HashSet<String>()
        val anchors = LinkedHashSet<String>()
        val genres = HashSet<String>()
        val seedTracks = ArrayList<MusicTrack>()
        val cluster = ArrayList<MusicTrack>()
        val read = ArrayList<StationSeed>()
        var anyStreaming = false

        fun addArtist(
            name: String,
            id: String,
        ) {
            if (name.isNotBlank()) artistNames += name.trim()
            if (id.isNotBlank() && !MusicIds.isOffYouTube(id)) channelIds += id
        }

        for (seed in seeds) {
            if (seed.kind != StationSeedKind.ALBUM) read += seed
            when (seed.kind) {
                StationSeedKind.TRACK -> {
                    addArtist(seed.artist, seed.artistId)
                    if (seed.album.isNotBlank()) albumKeys += musicAlbumKey(seed.albumId, seed.album)
                    if (seed.id.isNotBlank() && !MusicIds.isOffYouTube(seed.id)) {
                        anchors += seed.id
                        anyStreaming = true
                    } else if (seed.id.isNotBlank()) {
                        // A download or a web song follows the YouTube song it is a copy of.
                        runSuspendCatching { sources.youTubeTwin(seed) }.getOrNull()?.let { twin ->
                            anchors += twin
                            anyStreaming = true
                        }
                    }
                    if (seed.id.isNotBlank()) {
                        seedTracks +=
                            StationTrack(
                                videoId = seed.id,
                                title = seed.name,
                                artist = seed.artist,
                                artistId = seed.artistId,
                                album = seed.album,
                                albumId = seed.albumId,
                            ).toMusicTrack()
                    }
                }

                StationSeedKind.ARTIST -> {
                    addArtist(seed.name.ifBlank { seed.artist }, seed.id.ifBlank { seed.artistId })
                    if (seed.id.isNotBlank()) anyStreaming = true
                }

                StationSeedKind.ALBUM -> {
                    var artist = seed.artist
                    var artistId = seed.artistId
                    if (artist.isBlank() && online) {
                        // An album opened from its own menu names no artist; its songs do.
                        val first =
                            runSuspendCatching {
                                sources.albumTracks(
                                    seed.albumId.ifBlank { seed.id },
                                )
                            }.getOrDefault(emptyList()).firstOrNull()
                        artist = first?.artists?.firstOrNull()?.name ?: first?.artist.orEmpty()
                        artistId = first?.artists?.firstOrNull()?.id ?: first?.channelId.orEmpty()
                    }
                    addArtist(artist, artistId)
                    read += if (artist == seed.artist) seed else seed.copy(artist = artist, artistId = artistId)
                    albumKeys += musicAlbumKey(seed.albumId.ifBlank { seed.id }, seed.album.ifBlank { seed.name })
                    if (seed.albumId.isNotBlank() || seed.id.isNotBlank()) {
                        albumIds += seed.albumId.ifBlank { seed.id }
                        anyStreaming = true
                    }
                }

                StationSeedKind.GENRE -> {
                    val wanted = genreKeys(seed.genre.ifBlank { seed.name })
                    genres += wanted
                    // A genre's own artists: the ones the library files under it, else the ones its search lists.
                    val tagged = local.filter { item -> genreKeys(item.genre).any { it in wanted } }
                    tagged
                        .groupingBy { it.artist.ifBlank { it.albumArtist } }
                        .eachCount()
                        .entries
                        .filter { it.key.isNotBlank() }
                        .sortedByDescending { it.value }
                        .take(CLUSTER_ARTISTS)
                        .forEach { addArtist(it.key, "") }
                    if (tagged.isEmpty() && online) {
                        val found = runSuspendCatching { sources.search(seed.genre.ifBlank { seed.name }) }.getOrDefault(emptyList())
                        found.take(CLUSTER_ARTISTS).forEach { track ->
                            val primary = track.artists.firstOrNull()
                            addArtist(primary?.name ?: track.artist, primary?.id ?: track.channelId)
                            anchors += track.videoId
                        }
                        anyStreaming = anyStreaming || found.isNotEmpty()
                    }
                }

                StationSeedKind.LIKED -> {
                    cluster += liked
                    liked
                        .groupingBy { it.artists.firstOrNull()?.name ?: it.artist }
                        .eachCount()
                        .entries
                        .sortedByDescending { it.value }
                        .take(CLUSTER_ARTISTS)
                        .forEach { (name, _) ->
                            val id =
                                liked.firstOrNull { (it.artists.firstOrNull()?.name ?: it.artist) == name }?.let {
                                    it.artists.firstOrNull()?.id
                                        ?: it.channelId
                                }
                            addArtist(name, id.orEmpty())
                        }
                    liked.filterNot { MusicIds.isOffYouTube(it.videoId) }.take(CLUSTER_ANCHORS).forEach { anchors += it.videoId }
                    anyStreaming = anyStreaming || liked.any { !it.isLocalFile }
                }
            }
        }

        val artistKeys = artistNames.mapTo(HashSet()) { musicArtistKey(it) }
        // Genres the seeds' own files carry, so a song or artist seed can still explore by tag.
        local.filter { item -> item.artistKeys().any { it in artistKeys } }.forEach { genres += genreKeys(it.genre) }
        seedTracks.forEach { seed -> local.firstOrNull { it.mediaId == seed.videoId }?.let { genres += genreKeys(it.genre) } }
        return StationPlan(
            facts =
                StationSeedFacts(
                    songKeys = seedTracks.mapTo(HashSet()) { it.stationSongKey() },
                    artistKeys = artistKeys,
                    channelIds = channelIds,
                    albumKeys = albumKeys,
                    genres = genres,
                ),
            artistNames = artistNames.toList(),
            channelIds = channelIds.toList(),
            albumIds = albumIds.toList(),
            anchors = anchors.toList(),
            seedTracks = seedTracks,
            clusterTracks = cluster,
            localOnly = !anyStreaming,
            seeds = read,
        )
    }

    private fun LocalMediaItem.artistKeys(): List<String> =
        listOf(artist, albumArtist).filter { it.isNotBlank() }.map { musicArtistKey(it) }

    /** Same album only with the same artist: "Greatest Hits" is many albums. */
    private fun LocalMediaItem.inAlbum(facts: StationSeedFacts): Boolean =
        album.isNotBlank() && musicAlbumKey(null, album) in facts.albumKeys && artistKeys().any { it in facts.artistKeys }
}
