package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.MusicRadioPlanner
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * S3 fixture (ULTRA-025): the station sequencer records emitted history at generation time,
 * before session admission. When the queue already holds the batch (restored queue, manual
 * adds), admission drops every pick — yet emitted has still advanced, so those songs are
 * treated as played though they never reached the listener through the station.
 * Characterization of the current contract; the #25 design decides where history advances.
 */
class StationAdmissionFixtureTest {
    private val catalog =
        (1..5).flatMap { artist ->
            (1..2).map { n -> stationTrack("s$artist$n", "Artist $artist") }
        }

    @Test
    fun `a batch the queue already holds is generated and emitted but never admitted`() =
        runTest {
            // Restore: the queue already holds every catalog song (e.g. a saved station queue).
            val queue = catalog.map { it.toMusicTrack() }.toMutableList()

            val refill =
                StationSequencer.refill(
                    reserve = catalog,
                    emitted = emptyList(),
                    recentArtists = emptyList(),
                    limit = 10,
                    exemptArtists = emptySet(),
                ) { catalog }

            val admitted = MusicRadioPlanner.nextBatch(refill.batch.picked.map { it.toMusicTrack() }, queue, limit = 25)
            val pickedKeys = refill.batch.picked.map { it.songKey() }

            println("S3 counts: picked=${pickedKeys.size} admitted=${admitted.size} emittedAdvance=${refill.emitted.size}")
            assertThat(refill.batch.picked).hasSize(10)
            assertThat(admitted).isEmpty()
            // The defect in one line: emitted advanced for all ten picked songs.
            assertThat(refill.emitted).containsAtLeastElementsIn(pickedKeys)
        }

    @Test
    fun `replay over 85 picks keeps generating after the catalog is exhausted`() =
        runTest {
            var pending = catalog
            var emitted: List<String> = emptyList()
            var recentArtists: List<String> = emptyList()
            val generated = ArrayList<StationTrack>()
            var batches = 0

            while (generated.size < 85 && batches < 20) {
                val refill =
                    StationSequencer.refill(pending, emitted, recentArtists, limit = 10, exemptArtists = emptySet()) { catalog }
                batches++
                if (refill.batch.picked.isEmpty()) break
                generated += refill.batch.picked
                pending = refill.batch.rest
                emitted = refill.emitted
                recentArtists = refill.batch.recentArtists
            }

            println("S3 replay: batches=$batches generated=${generated.size} emitted=${emitted.size}")
            assertThat(generated.size).isAtLeast(85)
            // Ten songs generate at least 85 picks: the sequencer replays after the window,
            // which is exactly where session admission (queue dedupe) starts dropping picks
            // the emitted history has already recorded.
            assertThat(generated.map { it.songKey() }.toSet()).hasSize(10)
        }
}
