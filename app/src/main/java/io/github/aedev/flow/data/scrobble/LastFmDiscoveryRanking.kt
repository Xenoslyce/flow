package io.github.aedev.flow.data.scrobble

import io.github.aedev.flow.data.music.model.MusicTrack

internal enum class LastFmSeedSource { RECENT, REDISCOVER }

internal data class LastFmSeed(
    val track: MusicTrack,
    val source: LastFmSeedSource,
) {
    val artist: String get() = seedArtist(track)
    val title: String get() = track.title.trim()
}

internal data class LastFmSeedEvidence(
    val seedIndex: Int,
    val rank: Int,
)

internal data class RankedLastFmPick(
    val artist: String,
    val title: String,
    val evidence: List<LastFmSeedEvidence>,
    val distinctSeedArtists: Int,
    val recentOlderOverlap: Boolean,
)

/**
 * Picks at most [limit] seeds without spending extra requests: the strongest recent anchor first,
 * a different recent artist for the second slot when one exists, one dormant rediscovered artist
 * when eligible, then deterministic rotation fallback for sparse histories.
 */
internal fun planLastFmSeeds(
    recent: List<MusicTrack>,
    dormant: List<MusicTrack>,
    hiddenArtists: Set<String>,
    restedTrackIds: Set<String> = emptySet(),
    limit: Int = 3,
): List<LastFmSeed> {
    if (limit <= 0) return emptyList()
    val hidden = hiddenArtists.mapTo(HashSet()) { it.matchKey() }

    fun eligible(track: MusicTrack) =
        track.videoId.isNotBlank() &&
            seedArtist(track).isNotBlank() &&
            track.title.isNotBlank() &&
            track.videoId !in restedTrackIds &&
            !track.hiddenBy(hidden)

    val recentEligible = recent.filter(::eligible)
    val dormantEligible = dormant.filter(::eligible)
    val anchor = recentEligible.firstOrNull() ?: return emptyList()
    val seeds = ArrayList<LastFmSeed>(limit)

    fun add(
        track: MusicTrack,
        source: LastFmSeedSource,
    ) {
        if (seeds.size >= limit) return
        if (seeds.any { it.track.videoId == track.videoId }) return
        seeds += LastFmSeed(track, source)
    }

    add(anchor, LastFmSeedSource.RECENT)

    if (seeds.size < limit) {
        val anchorArtist = seedArtist(anchor).matchKey()
        val differentArtist = recentEligible.drop(1).firstOrNull { seedArtist(it).matchKey() != anchorArtist }
        val second = differentArtist ?: recentEligible.drop(1).firstOrNull()
        second?.let { add(it, LastFmSeedSource.RECENT) }
    }

    if (seeds.size < limit) {
        val chosenTracks = seeds.mapTo(HashSet()) { it.track.videoId }
        val chosenArtists = seeds.mapTo(HashSet()) { seedArtist(it.track).matchKey() }
        dormantEligible
            .firstOrNull { track ->
                track.videoId !in chosenTracks && seedArtist(track).matchKey() !in chosenArtists
            }?.let { add(it, LastFmSeedSource.REDISCOVER) }
    }

    if (seeds.size < limit) {
        for (track in recentEligible) {
            if (seeds.size >= limit) break
            add(track, LastFmSeedSource.RECENT)
        }
    }
    return seeds
}

/**
 * Interleaves Last.fm's per-seed lists without losing which seeds support a song. Genuine
 * recent + older support surfaces early; same-artist duplicate seeds count once; comparable
 * alternatives of another artist are preferred in the first screen.
 */
internal fun rankLastFmPicks(
    similar: List<List<Pair<String, String>>>,
    seeds: List<LastFmSeed>,
    hiddenArtists: Set<String>,
    limit: Int,
): List<RankedLastFmPick> {
    if (limit <= 0 || similar.isEmpty() || seeds.isEmpty()) return emptyList()
    val hidden = hiddenArtists.mapTo(HashSet()) { it.matchKey() }
    val seedKeys = seeds.mapTo(HashSet()) { it.artist.matchKey() to it.title.matchKey() }

    data class Candidate(
        val artist: String,
        val title: String,
        val evidence: MutableMap<Int, Int>,
        val firstOrder: Int,
    )

    val candidates = LinkedHashMap<Pair<String, String>, Candidate>()
    var nextOrder = 0
    val longest = similar.maxOfOrNull { it.size } ?: 0
    for (rank in 0 until longest) {
        for (seedIndex in similar.indices) {
            val raw = similar[seedIndex].getOrNull(rank) ?: continue
            val artist = raw.first.trim()
            val title = raw.second.trim()
            if (artist.isEmpty() || title.isEmpty()) continue
            val artistKey = artist.matchKey()
            val titleKey = title.matchKey()
            val key = artistKey to titleKey
            if (key in seedKeys || artistKey in hidden) continue
            val candidate = candidates.getOrPut(key) { Candidate(artist, title, LinkedHashMap(), nextOrder++) }
            val previousRank = candidate.evidence[seedIndex]
            if (previousRank == null || rank < previousRank) candidate.evidence[seedIndex] = rank
        }
    }

    val seedArtistKeys = seeds.map { it.artist.matchKey() }
    val recentIndices = seeds.indices.filter { seeds[it].source == LastFmSeedSource.RECENT }.toSet()
    val olderIndices = seeds.indices.filter { seeds[it].source == LastFmSeedSource.REDISCOVER }.toSet()

    data class Scored(
        val candidate: Candidate,
        val evidence: List<LastFmSeedEvidence>,
        val distinctSupport: Int,
        val overlap: Boolean,
    )

    val scored =
        candidates
            .values
            .map { candidate ->
                val evidence =
                    candidate.evidence.entries
                        .sortedBy { it.key }
                        .map { LastFmSeedEvidence(it.key, it.value) }
                val seedArtists = evidence.mapNotNull { seedArtistKeys.getOrNull(it.seedIndex)?.takeIf(String::isNotEmpty) }
                val recentArtists =
                    evidence
                        .filter { it.seedIndex in recentIndices }
                        .mapNotNull { seedArtistKeys.getOrNull(it.seedIndex)?.takeIf(String::isNotEmpty) }
                        .toSet()
                val olderArtists =
                    evidence
                        .filter { it.seedIndex in olderIndices }
                        .mapNotNull { seedArtistKeys.getOrNull(it.seedIndex)?.takeIf(String::isNotEmpty) }
                        .toSet()
                Scored(
                    candidate = candidate,
                    evidence = evidence,
                    distinctSupport = seedArtists.toSet().size,
                    overlap = recentArtists.any { recent -> olderArtists.any { older -> older != recent } },
                )
            }.sortedWith(
                compareByDescending<Scored> { it.overlap }
                    .thenByDescending { it.distinctSupport }
                    .thenBy { it.candidate.firstOrder }
                    .thenBy { it.candidate.artist.matchKey() }
                    .thenBy { it.candidate.title.matchKey() },
            ).toMutableList()

    val anchorIndex =
        scored
            .withIndex()
            .filter { (_, item) -> item.evidence.any { it.seedIndex == 0 } }
            .minWithOrNull(
                compareBy<IndexedValue<Scored>> {
                    it.value.evidence
                        .first { evidence -> evidence.seedIndex == 0 }
                        .rank
                }.thenBy { it.index },
            )?.index
    if (anchorIndex != null && anchorIndex > 0) {
        scored.add(0, scored.removeAt(anchorIndex))
    }

    val ordered = ArrayList<Scored>(scored.size)
    val usedEarlyArtists = HashSet<String>()
    while (scored.isNotEmpty()) {
        var index = 0
        if (ordered.size < EARLY_ARTIST_WINDOW) {
            val first = scored[0]
            val firstArtist = first.candidate.artist.matchKey()
            if (firstArtist in usedEarlyArtists) {
                val alternative =
                    scored.indexOfFirst { other ->
                        val artist = other.candidate.artist.matchKey()
                        artist !in usedEarlyArtists &&
                            other.overlap == first.overlap &&
                            other.distinctSupport == first.distinctSupport
                    }
                if (alternative >= 0) index = alternative
            }
        }
        val chosen = scored.removeAt(index)
        ordered += chosen
        if (ordered.size <= EARLY_ARTIST_WINDOW) usedEarlyArtists += chosen.candidate.artist.matchKey()
    }

    return ordered
        .take(limit)
        .map { item ->
            RankedLastFmPick(
                artist = item.candidate.artist,
                title = item.candidate.title,
                evidence = item.evidence,
                distinctSeedArtists = item.distinctSupport,
                recentOlderOverlap = item.overlap,
            )
        }
}

internal fun seedArtist(track: MusicTrack): String =
    track.artists
        .firstOrNull()
        ?.name
        ?.trim()
        ?.takeIf { it.isNotEmpty() } ?: track.artist.trim()

internal fun lastFmPickSeeds(
    evidence: List<LastFmSeedEvidence>,
    seeds: List<LastFmSeed>,
): List<MusicTrack> =
    evidence
        .sortedBy { it.seedIndex }
        .mapNotNull { seeds.getOrNull(it.seedIndex)?.track }
        .distinctBy { it.videoId }

internal fun MusicTrack.hiddenBy(hiddenMatchKeys: Set<String>): Boolean {
    if (hiddenMatchKeys.isEmpty()) return false
    val keys =
        buildSet {
            artist.takeIf(String::isNotBlank)?.let { add(it.matchKey()) }
            channelId.takeIf(String::isNotBlank)?.let { add(it.matchKey()) }
            artists.forEach { credited ->
                credited.name.takeIf(String::isNotBlank)?.let { add(it.matchKey()) }
                credited.id?.takeIf(String::isNotBlank)?.let { add(it.matchKey()) }
            }
        }
    return keys.any { it in hiddenMatchKeys }
}

private const val EARLY_ARTIST_WINDOW = 5
