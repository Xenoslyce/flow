package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.musicArtistKey
import org.junit.Test

class StationScoringTest {
    private val now = 1_700_000_000_000L
    private val weights = StationWeights()
    private val facts =
        StationSeedFacts(
            songKeys = setOf(song("seed", "Lantern").stationSongKey()),
            artistKeys = setOf(musicArtistKey("Lantern")),
            channelIds = setOf("UClantern"),
            albumKeys = setOf("MPREalbum"),
            genres = setOf("shoegaze"),
        )

    private fun candidate(
        track: io.github.aedev.flow.data.music.model.MusicTrack,
        coListens: Int = 0,
        genres: Set<String> = emptySet(),
        ring: Int = 1,
    ) = StationCandidate(track, track.stationSongKey(), ring, setOf(StationSource.RELATED_GRAPH), coListens, genres)

    private fun score(
        candidate: StationCandidate,
        signals: StationSignals = StationSignals(),
    ) = StationScoring.score(candidate, facts, signals, weights, brainPosition = null, nowMs = now)

    @Test
    fun oneSongSeenUnderTwoListingsIsOneCandidateHeardTwice() {
        val stranger = song("s1", "Stranger")
        val sightings =
            listOf(
                StationSighting(stranger, 1, StationSource.RELATED_GRAPH, via = "a"),
                StationSighting(stranger.copy(videoId = "s1-video"), 2, StationSource.RELATED_GRAPH, via = "b"),
                StationSighting(song("seed", "Lantern"), 1, StationSource.RELATED_GRAPH, via = "a"),
                StationSighting(song("", "Nobody"), 1, StationSource.RELATED_GRAPH, via = "a"),
            )

        val merged = StationScoring.merge(sightings, facts, preferLocal = false)

        assertThat(merged).hasSize(1)
        assertThat(merged.single().coListens).isEqualTo(2)
        assertThat(merged.single().ring).isEqualTo(1)
    }

    @Test
    fun aSeedArtistsSongSitsInRingZeroWhereverItWasFound() {
        val own = song("o1", "Lantern", channelId = "UClantern")

        val merged =
            StationScoring.merge(
                listOf(StationSighting(own, 2, StationSource.RELATED_GRAPH, via = "x")),
                facts,
                preferLocal = false,
            )

        assertThat(merged.single().ring).isEqualTo(0)
    }

    @Test
    fun theWeightsAddUpAsReported() {
        val own = song("o1", "Lantern", channelId = "UClantern", album = "Album", albumId = "MPREalbum")

        val total = score(candidate(own, coListens = 4, genres = setOf("shoegaze")))

        // coListen 3 + same channel 1 + same artist 2 + same album 1.5 + same genre 1.
        assertThat(total).isWithin(1e-9).of(8.5)
    }

    @Test
    fun coListenSaturatesAtFourListings() {
        val stranger = song("s1", "Stranger")

        assertThat(score(candidate(stranger, coListens = 2))).isWithin(1e-9).of(1.5)
        assertThat(score(candidate(stranger, coListens = 9))).isWithin(1e-9).of(3.0)
    }

    @Test
    fun recencyHalvesOverThirtyDays() {
        val stranger = song("s1", "Stranger")
        val day = 86_400_000L

        val fresh = score(candidate(stranger), StationSignals(lastPlayedAt = mapOf("s1" to now)))
        val month = score(candidate(stranger), StationSignals(lastPlayedAt = mapOf("s1" to now - 30 * day)))

        assertThat(fresh).isWithin(1e-9).of(0.75)
        assertThat(month).isWithin(1e-9).of(0.375)
    }

    @Test
    fun oneSkipCountsOnceEvenWhenTheBrainAlsoRestedTheSong() {
        val stranger = song("s1", "Stranger")
        val key = stranger.stationSongKey()

        val total = score(candidate(stranger), StationSignals(restedTracks = setOf("s1"), stationSkips = mapOf(key to 1)))

        assertThat(total).isWithin(1e-9).of(-2.0)
    }

    @Test
    fun songAndArtistSkipsStackUpToTheCap() {
        val stranger = song("s1", "Stranger")
        val key = stranger.stationSongKey()

        val two =
            score(
                candidate(stranger),
                StationSignals(
                    stationSkips = mapOf(key to 1),
                    artistSkips =
                        mapOf(musicArtistKey("Stranger") to 1),
                ),
            )
        val many = score(candidate(stranger), StationSignals(stationSkips = mapOf(key to 5)))

        assertThat(two).isWithin(1e-9).of(-4.0)
        assertThat(many).isWithin(1e-9).of(-6.0)
    }

    @Test
    fun aLikeWhileTheStationPlayedLiftsTheSong() {
        val stranger = song("s1", "Stranger")

        val total = score(candidate(stranger), StationSignals(stationLikes = setOf(stranger.stationSongKey())))

        assertThat(total).isWithin(1e-9).of(1.5)
    }

    @Test
    fun bannedSongsHiddenArtistsAndBrainRefusalsNeverReachAStation() {
        val banned = candidate(song("b1", "Stranger"))
        val hidden = candidate(song("h1", "Blocked", channelId = "UCblocked"))
        val refused = candidate(song("r1", "Other"))
        val kept = candidate(song("k1", "Fine"))
        val signals = StationSignals(bannedSongs = setOf(banned.key), hiddenArtists = setOf("UCblocked"))
        val brainKept = setOf("b1", "h1", "k1")

        assertThat(StationScoring.excluded(banned, signals, brainKept)).isTrue()
        assertThat(StationScoring.excluded(hidden, signals, brainKept)).isTrue()
        assertThat(StationScoring.excluded(refused, signals, brainKept)).isTrue()
        assertThat(StationScoring.excluded(kept, signals, brainKept)).isFalse()
        // A cold brain refuses nothing.
        assertThat(StationScoring.excluded(refused, signals, brainKept = null)).isFalse()
    }

    @Test
    fun rankKeepsRingsWithinTheDepthAndOrdersEachRingBestFirst() {
        val weak = candidate(song("w1", "Weak"), coListens = 1, ring = 1)
        val strong = candidate(song("s1", "Strong"), coListens = 4, ring = 1)
        val far = candidate(song("f1", "Far"), coListens = 4, ring = 2)

        val ranked =
            StationScoring.rank(
                listOf(weak, strong, far),
                facts,
                StationSignals(),
                weights,
                StationDepth.RELATED,
                brainOrder = null,
                nowMs = now,
            )

        assertThat(ranked.map { it.track.videoId }).containsExactly("s1", "w1").inOrder()
    }

    @Test
    fun genreTagsSplitAndDropPlaceholders() {
        assertThat(genreKeys("Rock; Indie / Unknown")).containsExactly("rock", "indie")
        assertThat(genreKeys("Other")).isEmpty()
    }
}
