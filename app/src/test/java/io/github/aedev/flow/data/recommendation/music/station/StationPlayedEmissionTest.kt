package io.github.aedev.flow.data.recommendation.music.station

import com.google.common.truth.Truth.assertThat
import io.github.aedev.flow.data.local.dao.MusicStationDao
import io.github.aedev.flow.data.local.entity.MusicStationEntity
import io.github.aedev.flow.data.local.entity.MusicStationFeedbackEntity
import io.github.aedev.flow.data.recommendation.music.MusicBrainEngine
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Test

/**
 * Emitted advances at play time only (ULTRA-025 B): recordPlayedAsync moves a heard station
 * song from offered to emitted exactly once; an inactive station, and a song the station never
 * offered, record nothing.
 */
class StationPlayedEmissionTest {
    private val track = song("v1", "Artist", title = "Song")

    private class FakeStationDao(
        initial: StationState,
    ) : MusicStationDao() {
        var row: MusicStationEntity? = initial.toEntity()

        override suspend fun station(): MusicStationEntity? = row

        override fun activeFlow(): Flow<Boolean?> = flowOf(row?.active)

        override suspend fun upsertStation(station: MusicStationEntity) {
            row = station
        }

        override suspend fun bannedKeys(): List<String> = emptyList()

        override suspend fun feedbackChunk(keys: List<String>): List<MusicStationFeedbackEntity> = emptyList()

        override suspend fun feedbackFor(key: String): MusicStationFeedbackEntity? = null

        override suspend fun upsertFeedback(row: MusicStationFeedbackEntity) = Unit
    }

    private fun engine(dao: FakeStationDao): StationEngine {
        val sources = mockk<AppStationSources>(relaxed = true)
        coEvery { sources.localMusic() } returns emptyList()
        coEvery { sources.liked() } returns emptyList()
        coEvery { sources.history() } returns emptyList()
        coEvery { sources.related(any()) } returns null
        coEvery { sources.artist(any()) } returns null
        coEvery { sources.albumTracks(any()) } returns emptyList()
        coEvery { sources.search(any()) } returns emptyList()
        coEvery { sources.youTubeTwin(any()) } returns null
        every { sources.online() } returns false
        return StationEngine(
            brain = mockk<MusicBrainEngine>(relaxed = true),
            store = StationStore(dao),
            sources = sources,
        )
    }

    private fun activeState(
        emitted: List<String> = emptyList(),
        offered: List<StationTrack> = listOf(StationTrack.of(track, 0)),
    ) = StationState(
        seeds = listOf(StationSeed.track(track)),
        depth = StationDepth.THIS_ARTIST.hop,
        offered = offered,
        emitted = emitted,
        active = true,
    )

    @Test
    fun `a played station song becomes emitted exactly once`() =
        runBlocking {
            val dao = FakeStationDao(activeState())
            val engine = engine(dao)

            engine.recordPlayedAsync(track)
            engine.recordPlayedAsync(track)

            withTimeoutOrNull(5_000) {
                while (dao.row
                        ?.toState()
                        ?.emitted
                        ?.contains(track.stationSongKey()) != true
                ) {
                    delay(10)
                }
            }
            assertThat(
                dao.row
                    ?.toState()
                    ?.emitted
                    ?.count { it == track.stationSongKey() },
            ).isEqualTo(1)
            assertThat(dao.row?.toState()?.offered).isEmpty()
            Unit
        }

    @Test
    fun `a song the station never offered consumes no played history`() =
        runBlocking {
            val dao = FakeStationDao(activeState(offered = emptyList()))
            val engine = engine(dao)

            engine.recordPlayedAsync(track)
            delay(200)

            assertThat(dao.row?.toState()?.emitted).isEmpty()
            Unit
        }

    @Test
    fun `an offered but unplayed queue still claims as the station`() =
        runBlocking {
            val offeredEngine = engine(FakeStationDao(activeState()))
            val foreignEngine = engine(FakeStationDao(activeState(offered = emptyList())))

            assertThat(offeredEngine.owns(track, listOf(track))).isTrue()
            assertThat(foreignEngine.owns(track, listOf(track))).isFalse()
            Unit
        }

    @Test
    fun `an inactive station records no played emission`() =
        runBlocking {
            val dao = FakeStationDao(activeState().copy(active = false))
            val engine = engine(dao)

            engine.recordPlayedAsync(track)
            delay(200)

            assertThat(dao.row?.toState()?.emitted).isEmpty()
            Unit
        }
}
