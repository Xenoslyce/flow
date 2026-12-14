package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.player.MusicRadioPlanner
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * S3 fixture (ULTRA-025): emitted history advances only when a song actually plays (owner
 * ruling B). Generation alone never consumes history, so a batch the queue already holds is
 * dropped by admission without the songs becoming unavailable to the sequencer.
 */
class StationAdmissionFixtureTest {
    private val catalog =
        (1..5).flatMap { artist ->
            (1..2).map { n -> stationTrack("s$artist$n", "Artist $artist") }
        }

    @Test
    fun `a batch the queue already holds generates without advancing emitted`() =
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

            println("S3 counts: picked=${refill.batch.picked.size} admitted=${admitted.size} emittedAdvance=${refill.emitted.size}")
            assertThat(refill.batch.picked).hasSize(10)
            assertThat(admitted).isEmpty()
            // B: generation alone never consumes history; unadmitted songs stay offerable.
            assertThat(refill.emitted).isEmpty()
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
            // Generation alone writes no emitted history (B) — only real plays do; with no
            // plays simulated, the same catalog keeps being offered batch after batch.
            assertThat(generated.map { it.songKey() }.toSet()).hasSize(10)
            assertThat(emitted).isEmpty()
        }
}
