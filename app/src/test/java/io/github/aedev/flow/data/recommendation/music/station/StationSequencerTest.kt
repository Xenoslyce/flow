package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.musicArtistKey
import kotlinx.coroutines.test.runTest
import org.junit.Test

class StationSequencerTest {
    @Test
    fun interleaveFollowsTheSharesAndKeepsEachRingInOrder() {
        val near = List(20) { "a$it" }
        val far = List(20) { "b$it" }

        val out = StationSequencer.interleave(listOf(near, far), listOf(0.25, 0.75))

        assertThat(out).hasSize(40)
        assertThat(out.take(8).count { it.startsWith("a") }).isEqualTo(2)
        assertThat(out.filter { it.startsWith("a") }).containsExactlyElementsIn(near).inOrder()
        assertThat(out.filter { it.startsWith("b") }).containsExactlyElementsIn(far).inOrder()
    }

    @Test
    fun aRingThatRunsDryGivesItsShareAway() {
        val out = StationSequencer.interleave(listOf(emptyList(), listOf("b0", "b1"), listOf("c0")), listOf(0.5, 0.25, 0.25))

        assertThat(out).containsExactly("b0", "c0", "b1")
    }

    @Test
    fun aBatchNeverHoldsMoreThanTwoByOneArtistInAnyTen() {
        val ordered = listOf("x", "y", "z", "u", "v", "w").flatMap { artist -> List(5) { stationTrack("$artist$it", artist) } }

        val batch = StationSequencer.takeBatch(ordered, recentArtists = emptyList(), emitted = emptySet(), limit = 20)

        assertThat(batch.picked).hasSize(20)
        assertThat(StationSequencer.holdsWindow(batch.picked.map { it.artistKey() })).isTrue()
        // Songs passed over stay behind, in the order they were ranked.
        assertThat(batch.rest.map { it.videoId }).isInOrder(compareBy<String> { ordered.indexOfFirst { t -> t.videoId == it } })
        assertThat(batch.picked + batch.rest).hasSize(ordered.size)
    }

    @Test
    fun theWindowCarriesAcrossBatches() {
        val ordered = listOf(stationTrack("x1", "x"), stationTrack("y1", "y"))

        val batch = StationSequencer.takeBatch(ordered, recentArtists = listOf("x", "x"), emitted = emptySet(), limit = 2)

        assertThat(batch.picked.map { it.videoId }).containsExactly("y1")
        assertThat(batch.rest.map { it.videoId }).containsExactly("x1")
        assertThat(batch.recentArtists).containsExactly("x", "x", "y").inOrder()
    }

    @Test
    fun aSongTheStationPlayedNeverComesBack() {
        val played = stationTrack("t1", "x")
        val ordered = listOf(played, stationTrack("t2", "y"), played.copy(videoId = "t1-video"))

        val batch = StationSequencer.takeBatch(ordered, recentArtists = emptyList(), emitted = setOf(played.songKey()), limit = 5)

        assertThat(batch.picked.map { it.videoId }).containsExactly("t2")
        assertThat(batch.rest).isEmpty()
    }

    @Test
    fun anExemptArtistFillsAThisArtistStation() {
        val ordered = List(10) { stationTrack("x$it", "x") }

        val capped = StationSequencer.takeBatch(ordered, emptyList(), emptySet(), limit = 10)
        val exempt = StationSequencer.takeBatch(ordered, emptyList(), emptySet(), limit = 10, exemptArtists = setOf(musicArtistKey("x")))

        assertThat(capped.picked).hasSize(2)
        assertThat(exempt.picked).hasSize(10)
    }

    @Test
    fun onlyASingleArtistSeedIsExemptAndOnlyAtThisArtist() {
        val trackSeed = StationSeed.track(song("v1", "Lantern"))

        assertThat(stationExemptArtists(listOf(trackSeed), StationDepth.THIS_ARTIST)).containsExactly(musicArtistKey("Lantern"))
        assertThat(stationExemptArtists(listOf(trackSeed), StationDepth.RELATED)).isEmpty()
        assertThat(stationExemptArtists(listOf(StationSeed.Liked), StationDepth.THIS_ARTIST)).isEmpty()
        assertThat(stationExemptArtists(listOf(StationSeed.genre("Shoegaze")), StationDepth.THIS_ARTIST)).isEmpty()
    }

    @Test
    fun aPoolHoldsOneWindowOnlyWithEnoughArtists() {
        val oneArtist = List(30) { stationTrack("x$it", "x") } + listOf("a", "b", "c", "d").map { stationTrack("${it}0", it) }

        assertThat(StationSequencer.windowCapacity(oneArtist)).isEqualTo(6)
        assertThat(StationSequencer.windowCapacity(oneArtist, exemptArtists = setOf("x"))).isEqualTo(34)
    }

    @Test
    fun anExhaustedStationKeepsPlayingWithoutBreakingItsRules() =
        runTest {
            val pool = listOf("a", "b", "c", "d", "e").flatMap { artist -> List(2) { stationTrack("$artist$it", artist) } }
            var reserve = emptyList<StationTrack>()
            var emitted = emptyList<String>()
            var recent = emptyList<String>()
            val played = mutableListOf<StationTrack>()
            val exhausted = mutableListOf<Boolean>()

            repeat(4) {
                val next = StationSequencer.refill(reserve, emitted, recent, limit = 25, exemptArtists = emptySet()) { pool }
                played += next.batch.picked
                exhausted += next.exhausted
                reserve = next.batch.rest
                // Emitted advances only as picks actually play (ULTRA-025 B): simulate the
                // played-list update recordPlayedAsync makes between refills (move-to-tail).
                next.batch.picked.map { it.songKey() }.forEach { key ->
                    emitted = (emitted.filterNot { it == key } + key).takeLast(StationParams.MAX_EMITTED)
                }
                recent = next.batch.recentArtists
            }

            assertThat(exhausted).containsExactly(false, true, true, true).inOrder()
            assertThat(played).hasSize(10 + 3 * 25)
            assertThat(played.take(10).map { it.songKey() }.toSet()).hasSize(10)
            assertThat(StationSequencer.holdsWindow(played.map { it.artistKey() })).isTrue()
            played.map { it.songKey() }.windowed(StationParams.WINDOW).forEach { window ->
                assertThat(window.toSet()).hasSize(window.size)
            }
        }

    @Test
    fun aFullReserveIsServedWithoutGatheringAgain() =
        runTest {
            val reserve = listOf("a", "b", "c", "d", "e", "f").flatMap { artist -> List(6) { stationTrack("$artist$it", artist) } }
            var gathered = 0

            val next =
                StationSequencer.refill(reserve, emptyList(), emptyList(), limit = 25, exemptArtists = emptySet()) {
                    gathered++
                    reserve
                }

            assertThat(gathered).isEqualTo(0)
            assertThat(next.batch.picked).hasSize(25)
            assertThat(next.exhausted).isFalse()
        }
}
