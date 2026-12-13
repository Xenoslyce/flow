package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.localmedia.LocalMediaItem
import io.github.aedev.flow.data.music.model.MusicTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException

class StationCancellationTest {
    @Test
    fun cancellationFromOneSourceStopsTheNextRead() =
        runTest {
            val cancelled = CancellationException("left sheet")
            var likedRead = false
            val sources =
                object : StationSources by FakeStationSources() {
                    override suspend fun localMusic(): List<LocalMediaItem> = throw cancelled

                    override suspend fun liked(): List<MusicTrack> {
                        likedRead = true
                        return emptyList()
                    }
                }
            try {
                StationPoolBuilder(sources).gather(listOf(StationSeed.Liked), StationDepth.THIS_ARTIST)
                error("Expected cancellation")
            } catch (caught: CancellationException) {
                assertThat(caught).isSameInstanceAs(cancelled)
            }
            assertThat(likedRead).isFalse()
        }

    @Test
    fun anEmptyResultFromACancelledClientCannotContinue() =
        runTest {
            var continued = false
            launch {
                stationRead {
                    cancel()
                    emptyList<String>()
                }
                continued = true
            }.join()
            assertThat(continued).isFalse()
        }

    @Test
    fun ordinarySourceFailureStillAllowsTheOtherSeeds() =
        runTest {
            val liked = listOf(song("a", "Ash"), song("b", "Birch"))
            val sources =
                object : StationSources by FakeStationSources(likedTracks = liked) {
                    override suspend fun localMusic(): List<LocalMediaItem> = throw IOException("media offline")
                }
            val pool = StationPoolBuilder(sources).gather(listOf(StationSeed.Liked), StationDepth.THIS_ARTIST)
            assertThat(pool.ringCounts[0]).isEqualTo(2)
        }
}
