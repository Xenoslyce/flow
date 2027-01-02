package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.music.model.RelatedMusic
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * Jan 2, Milestone 2 A5 (ULTRA-016): a station's reads inside one stage run together, at most four at a time, and what
 * they find lands in the order the one-at-a-time loop would have put it, however the answers arrive.
 */
class StationParallelReadsTest {
    @Test
    fun `the second ring's related reads overlap and keep their order`() =
        runTest {
            val seed = song("s", "Seed Artist")
            val firstRing = (1..4).map { song("r$it", "Artist $it") }
            val graph =
                mapOf("s" to related(*firstRing.toTypedArray())) +
                    firstRing.associate { it.videoId to related(song("x${it.videoId}", "Other ${it.videoId}")) }
            // Earlier anchors answer later, so arrival order is the reverse of the list.
            val sources =
                object : StationSources by FakeStationSources(graph = graph) {
                    override suspend fun related(videoId: String): RelatedMusic? {
                        delay(if (videoId == "s") READ_MS else READ_MS * (5 - videoId.removePrefix("r").toInt()))
                        return graph[videoId]
                    }
                }

            val pool = StationPoolBuilder(sources).gather(listOf(StationSeed.track(seed)), StationDepth.WIDER)

            val secondRing = pool.sightings.filter { it.ring == 2 }.map { it.track.videoId }
            assertThat(secondRing).containsExactly("xr1", "xr2", "xr3", "xr4").inOrder()
            // One read for the seed, then the four overlap: the slowest takes four reads' time, not ten.
            assertThat(currentTime).isAtMost(READ_MS * 5)
        }

    private companion object {
        const val READ_MS = 300L
    }
}
