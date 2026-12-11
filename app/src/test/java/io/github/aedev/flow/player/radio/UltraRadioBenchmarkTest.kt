package io.github.aedev.flow.player.radio

import io.github.aedev.flow.data.music.model.MusicArtist
import io.github.aedev.flow.data.music.model.MusicTrack
import io.github.aedev.flow.data.recommendation.music.station.StationSeed
import io.github.aedev.flow.data.recommendation.music.station.StationSequencer
import io.github.aedev.flow.data.recommendation.music.station.StationState
import io.github.aedev.flow.data.recommendation.music.station.StationTrack
import io.github.aedev.flow.data.recommendation.music.station.toEntity
import io.github.aedev.flow.data.recommendation.music.station.toState
import io.github.aedev.flow.player.MusicRadioPlanner
import org.junit.Test
import java.io.File

/**
 * Flow Ultra (fork only, docs/ultra/benchmarks.md): JVM time of the radio's own work per batch, with
 * the network out of it. A 300-song queue, a 100-song pool, five lanes of 40 songs each, and a
 * station with 300 songs in reserve and 500 played. Writes
 * app/build/reports/ultra-benchmark/radio-cost.txt.
 */
class UltraRadioBenchmarkTest {
    @Test
    fun `radio cost - report`() {
        val queue = (0 until 300).map { track(it) }
        val pool = (300 until 400).map { track(it) }
        val incoming = (400 until 450).map { track(it) }
        val lanes =
            RadioLane.entries.associateWith { lane ->
                (0 until 40).map { RadioPick(track(1_000 + lane.ordinal * 40 + it), RadioWhy(lane, RadioSignal.RADIO)) }
            }
        val shares = RadioShares.decode(null)
        val reserve = (0 until 300).map { StationTrack.of(track(it, artists = 40), it % 3) }
        val played = (1_000 until 1_500).map { "k$it" }.toHashSet()
        val station =
            StationState(
                seeds = listOf(StationSeed.track(track(9_999))),
                depth = 1,
                filledDepth = 1,
                pending = reserve,
                emitted = (0 until 500).map { "a song called number $it|artist name ${it % 40}" },
                recentArtists = (0 until 9).map { "artist name $it" },
                active = true,
                startedAt = 1L,
                updatedAt = 2L,
            )
        val row = station.toEntity()

        val report =
            "RADIO COST (JVM, microseconds, median of 9 rounds)\n" +
                "  next batch from the pool us = %.1f\n".format(micros(200) { MusicRadioPlanner.nextBatch(pool, queue, 10) }) +
                "  grow the pool us = %.1f\n".format(
                    micros(200) { MusicRadioPlanner.growPool(pool.take(60), incoming, queue.last(), queue) },
                ) +
                "  mix five lanes into a batch us = %.1f\n".format(micros(200) { RadioBlend.mix(lanes, shares, limit = 10) }) +
                "  station take batch us = %.1f\n".format(micros(50) { StationSequencer.takeBatch(reserve, emptyList(), played, 25) }) +
                "  station row write us = %.1f\n".format(micros(50) { station.toEntity() }) +
                "  station row read us = %.1f\n".format(micros(50) { row.toState() }) +
                "  song key, first time us = %.3f\n".format(firstKeyMicros(queue))
        println(report)
        File("build/reports/ultra-benchmark").apply { mkdirs() }.resolve("radio-cost.txt").writeText(report)
    }

    private fun track(
        i: Int,
        artists: Int = 60,
    ): MusicTrack {
        val artist = "Artíst Name ${i % artists}"
        val credits =
            if (i % 5 == 0) {
                listOf(MusicArtist(artist, "UCa${i % artists}"), MusicArtist("Guest ${i % 11}"))
            } else {
                listOf(MusicArtist(artist, "UCa${i % artists}"))
            }
        return MusicTrack(
            videoId = "vid${i.toString().padStart(8, '0')}",
            title = "$artist - A Song Called Number $i (Official Music Video) [4K Remaster]",
            artist = artist,
            thumbnailUrl = "",
            duration = 200,
            artists = credits,
        )
    }

    /** A song's key the first time it is asked for, on tracks fresh from a feed: median per song. */
    private fun firstKeyMicros(queue: List<MusicTrack>): Double {
        val rounds =
            (0 until 10).map {
                val fresh = queue.map { it.copy() }
                val start = System.nanoTime()
                fresh.forEach { MusicRadioPlanner.keyOf(it) }
                (System.nanoTime() - start) / 1_000.0 / fresh.size
            }
        return rounds.drop(1).sorted()[4]
    }

    /** Median microseconds per call over nine rounds of [reps] calls, after one warm-up round. */
    private inline fun micros(
        reps: Int,
        block: () -> Unit,
    ): Double {
        repeat(reps) { block() }
        val rounds =
            (0 until 9).map {
                val start = System.nanoTime()
                repeat(reps) { block() }
                (System.nanoTime() - start) / 1_000.0 / reps
            }
        return rounds.sorted()[4]
    }
}
